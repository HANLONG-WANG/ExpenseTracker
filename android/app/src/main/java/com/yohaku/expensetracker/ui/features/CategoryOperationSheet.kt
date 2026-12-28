package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.runtime.*
import androidx.room.withTransaction
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.CategoryEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/**
 * Moving or deleting a category. A move that changes no budget figure is applied at once; everything else shows its consequence first.
 * [also] runs in the same transaction, so a rename saved together with a move is never half applied.
 */
@Composable internal fun CategoryOperationSheet(s:BookSnapshot,c:CategoryEntity,vm:AppViewModel,operation:CategoryOperation,parentId:String?,onBack:()->Unit,onDone:()->Unit,onCreate:()->Unit={},also:(suspend ()->Unit)?=null) {
    val t=LocalYohaku.current
    val deleting=operation==CategoryOperation.MERGE_DELETE
    var target by remember(c.id){mutableStateOf<String?>(null)}
    var policy by remember(c.id){mutableStateOf(CategoryBudgetPolicy.KEEP_TARGET)}
    // Null until the first look: an unused category can simply be deleted, a used one needs somewhere to move to.
    var used by remember(c.id){mutableStateOf<CategoryOperationReview?>(null)}
    var review by remember(c.id){mutableStateOf<CategoryOperationReview?>(null)}
    var refreshed by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val scroll=rememberScrollState()
    LaunchedEffect(review){scroll.scrollTo(0)}
    val ids=setOf(c.id)+s.categories.filter{it.parentId==c.id}.map{it.id}
    val currency=Currency.valueOf(s.book.currency)
    @Composable fun money(n:Long?)=n?.let{Money(currency,it).display()}?:word("未设置","未設定")
    suspend fun preview(op:CategoryOperation) {
        val result=vm.repository.previewCategoryOperation(s.book.id,c.id,op,if(op==CategoryOperation.REPARENT)parentId else if(op==CategoryOperation.MERGE_DELETE)target else null,policy)
        if(op==CategoryOperation.DELETE_EMPTY&&result.deletionBlocked) {
            used=result
            review=null
        } else review=result
    }
    fun commit(value:CategoryOperationReview) {
        var saved=false
        vm.execute(onSuccess={if(saved){vm.haptic(if(value.operation==CategoryOperation.REPARENT)Haptic.Done else Haptic.Removed);onDone()}}) {
            saved=vm.repository.db.withTransaction{vm.repository.commitCategoryOperation(value).also{if(it)also?.invoke()}}
            if(!saved){preview(value.operation);refreshed=true;vm.haptic(Haptic.Warning)}
            else vm.reminders?.rebuildSafely(false)
        }
    }
    LaunchedEffect(c.id) {
        if(deleting)vm.execute{preview(CategoryOperation.DELETE_EMPTY)}
        else vm.execute(onSuccess={review?.takeIf{it.projections.isEmpty()&&it.budgetChanges.let{(a,b)->a.isEmpty()&&b.isEmpty()}}?.let(::commit)}){preview(operation)}
    }
    val value=review
    @Composable fun references(r:CategoryOperationReview)=listOfNotNull(
        if(r.operation==CategoryOperation.MERGE_DELETE)null else word("子分类","子カテゴリ") to r.sourceIds.size-1,
        word("旅行估算","旅の見積もり") to r.planRefs.size,word("分摊与同行消费","分担・同行者の支出") to r.sharedCount,word("记录（含回收站）","記録（ごみ箱を含む）") to r.recordCount,word("固定支出","固定費") to r.recurrenceCount,
        word("固定支出期次","固定費の予定") to r.occurrenceCount,word("记账模板","記録テンプレート") to r.templateCount,word("草稿","下書き") to r.draftCount).filter{it.second>0}.map{(label,n)->label to n.toString()}
    YSheet(if(deleting)word("删除「${c.name}」","「${c.name}」を削除")else word("移动「${c.name}」","「${c.name}」を移動"),{if(!busy){if(deleting&&used!=null&&review!=null)review=null else onBack()}},scrollState=scroll,danger=deleting) {
        val options=s.categories.filter{it.id !in ids&&it.kind==c.kind&&s.categoryEnabled(it.id)}
        val blocked=used
        if(refreshed)YText(word("资料已变化，请重新确认当前影响。","情報が変わりました。現在の影響を再確認してください。"),12,color=t.warm)
        if(value==null&&blocked!=null&&options.isEmpty()) {
            YText(word("「${c.name}」还在使用，要先把资料移到别的分类，但现在没有可以移入的分类。","「${c.name}」は使用中です。先に別のカテゴリへ移す必要がありますが、移せるカテゴリがありません。"),t.type.body,Modifier.testTag("category-operation-blocked"),lineHeightMultiplier=1.6f)
            references(blocked).takeIf{it.isNotEmpty()}?.let{RecordFacts(it,audit=true)}
            YButton(word("新建分类","カテゴリを作成"),onCreate,Modifier.testTag("category-operation-create"),primary=true,enabled=!busy)
            if(c.active)YButton(word("改为归档","代わりにアーカイブ"),{vm.archiveCategory(c,true);onDone()},Modifier.testTag("category-operation-archive"),enabled=!busy)
        } else if(value==null&&blocked!=null) {
            YSelect(word("记录移到","記録の移動先"),target,listOf(null to word("请选择","選択してください"))+options.map{it.id as String? to s.path(it.id)},{target=it},Modifier.testTag("category-operation-target"))
            if(s.budgets.any{it.categoryId in ids&&it.amountMinor!=null}||s.activityBudgets.any{it.categoryId in ids})
                YSelect(word("原有预算","元の予算"),policy,listOf(CategoryBudgetPolicy.KEEP_TARGET to word("不保留","残さない"),CategoryBudgetPolicy.COMBINE to word("并入目标预算","移動先に合算")),{policy=it},Modifier.testTag("category-budget-policy"))
            YButton(word("下一步","次へ"),{vm.execute{preview(CategoryOperation.MERGE_DELETE);refreshed=false}},Modifier.testTag("category-operation-preview"),primary=true,enabled=!busy&&target!=null)
        } else if(value!=null) {
            if(deleting) {
                val children=value.sourceIds.size-1
                val archived=value.before.categories.count{it.parentId==value.category.id&&!it.active}
                val source=buildString {
                    append("「${value.category.name}」")
                    if(children>0)append(word("和 $children 个子分类","と子カテゴリ $children 件"))
                    if(archived>0)append(word("（含 $archived 个已归档）","（うち $archived 件はアーカイブ済み）"))
                }
                val move=value.targetId?.let{targetId->
                    val moved=value.before.path(targetId)
                    if(value.recordCount>0)word("${value.recordCount} 条记录移到「$moved」。","記録 ${value.recordCount} 件を「$moved」へ移します。")
                    else word("合并到「$moved」。","「$moved」に統合します。")
                }.orEmpty()
                YText(move+word("${source}将被永久删除，不可撤销","${source}を完全に削除します。元に戻せません"),
                    t.type.section,Modifier.testTag("category-operation-consequence"),color=t.danger,lineHeightMultiplier=1.5f)
            } else {
                val root=word("一级分类","親なし")
                fun parent(id:String?)=id?.let{"「${value.before.path(it)}」"}?:root
                YText(word("归属","階層")+"   ${parent(value.category.parentId)} → ${parent(value.targetId)}",
                    t.type.section,Modifier.testTag("category-operation-consequence"),lineHeightMultiplier=1.5f)
            }
            val counts=references(value)
            if(value.operation!=CategoryOperation.DELETE_EMPTY&&counts.isNotEmpty())RecordFacts(counts,audit=true)
            value.projections.forEach{p->
                @Composable fun pending(snapshot:BookSnapshot,reserve:Long?):String {
                    if(reserve!=null)return money(reserve)
                    val headline=snapshot.budgetHeadline(p.month,p.categoryId)
                    return pendingLabel(currency,headline.knownReserveMinor,headline.unknownCount,LocalLanguage.current=="ja")
                }
                val changes=buildList {
                    if(p.before.spentMinor!=p.after.spentMinor)add(word("分类消费","カテゴリ支出") to "${money(p.before.spentMinor)} → ${money(p.after.spentMinor)}")
                    if(p.before.independentMinor!=p.after.independentMinor)add(word("不计入预算","予算に含めない支出") to "${money(p.before.independentMinor)} → ${money(p.after.independentMinor)}")
                    if(p.before.limitMinor!=p.after.limitMinor)add(word("预算","予算") to "${money(p.before.limitMinor)} → ${money(p.after.limitMinor)}")
                    if(p.before.reserveMinor!=p.after.reserveMinor)add(word("待付预留","支払い待ち") to "${pending(value.before,p.before.reserveMinor)} → ${pending(value.after,p.after.reserveMinor)}")
                    if(p.before.pendingCount!=p.after.pendingCount)add(word("待付笔数","支払い待ち件数") to "${p.before.pendingCount} → ${p.after.pendingCount}")
                }
                if(changes.isNotEmpty()) {
                    YText("${p.month} · ${value.before.path(p.categoryId)}",12)
                    RecordFacts(changes,audit=true)
                }
            }
            val (oldActivity,newActivity)=value.activityBudgetChanges
            (oldActivity.map{it.activityId}+newActivity.map{it.activityId}).distinct().forEach{id->
                YText(value.before.activities.first{it.id==id}.name,13)
                oldActivity.filter{it.activityId==id}.forEach{YText("− ${value.before.path(it.categoryId)} · ${money(it.amountMinor)}",12)}
                newActivity.filter{it.activityId==id}.forEach{YText("＋ ${value.after.path(it.categoryId)} · ${money(it.amountMinor)}",12)}
            }
            YButton(when(value.operation){CategoryOperation.MERGE_DELETE->if(value.recordCount>0)word("移动记录并删除","記録を移して削除")else word("合并后删除","統合して削除");CategoryOperation.DELETE_EMPTY->word("永久删除","完全に削除");else->word("移动","移動")},
                {commit(value)},Modifier.testTag("confirm-category-operation"),primary=true,enabled=!busy,danger=deleting)
        }
    }
}
