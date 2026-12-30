package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.merchant.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*

private data class RecordedPlaceChoice(val keep:Boolean=true,val name:String,val latitude:Double,val longitude:Double,val radius:String="100")

@Composable internal fun merchantImpactFacts(c:MerchantImpactCounts)=listOf(
    word("记录","記録") to c.affectedRecords-c.trashedRecords,word("回收站里的记录","ごみ箱の記録") to c.trashedRecords,
    word("新关联的记录","新しく関連付く記録") to c.newlyLinkedRecords,word("改名的记录","名前が変わる記録") to c.renamedRecords,word("退款","返金") to c.linkedRefunds,
    word("模板","テンプレート") to c.templates,word("固定支出","固定費") to c.recurrenceRules,word("草稿","下書き") to c.drafts,
    word("保存地点","保存場所") to c.savedLocations,word("待确认的记账位置","未確認の記録場所") to c.pendingPlaces
).filter{it.second>0}.map{it.first to it.second.toString()}
/** "28 笔记录、1 个模板": what a rename or a merge reaches, without the breakdown. */
@Composable private fun merchantImpactLine(c:MerchantImpactCounts)=listOf(
    c.affectedRecords+c.linkedRefunds to word(" 笔记录"," 件の記録"),c.templates to word(" 个模板"," 件のテンプレート"),c.recurrenceRules to word(" 条固定支出"," 件の固定費"),c.drafts to word(" 份草稿"," 件の下書き")
).filter{it.first>0}.joinToString(word("、","、")){"${it.first}${it.second}"}
@Composable internal fun MerchantProblem(error:Throwable?) {
    if(error==null)return
    val message=error.message?:error.javaClass.simpleName
    Row(verticalAlignment=Alignment.CenterVertically) {
        val reason=errorReason(message,LocalLanguage.current)?:word("无法处理商户资料","お店の情報を処理できません")
        YText(reason,LocalYohaku.current.type.label,Modifier.weight(1f,false).testTag("merchant-problem"),color=LocalYohaku.current.warm)
        errorDetails(message)?.let{YInfo(word("技术详情","技術情報"),it)}
    }
}

@Composable internal fun MerchantEditor(s:BookSnapshot,old:MerchantEntity?,initialName:String,vm:AppViewModel,onDismiss:()->Unit,
    draftName:String=initialName,onMerged:(String)->Unit) {
    val t=LocalYohaku.current
    var name by rememberSaveable{mutableStateOf(old?.name?:draftName)}
    var note by rememberSaveable{mutableStateOf(old?.note.orEmpty())}
    var active by rememberSaveable{mutableStateOf(old?.active?:true)}
    GuardFormChanges(name,note,active)
    val createdId=remember{vm.repository.id()}
    var confirming by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val originalName=initialName.takeIf{old==null&&it.isNotBlank()}
    val matches=s.merchants.filter{it.id!=old?.id&&normalizedMerchantName(it.name)==normalizedMerchantName(name)}
    // A spelling-only update retains the selected identity, even with historical duplicates.
    val collision=(old==null||normalizedMerchantName(old.name)!=normalizedMerchantName(name))&&matches.isNotEmpty()
    val target=if(collision)matches.singleOrNull()else null
    val input=when {
        target!=null&&old!=null->MerchantOperationInput(MerchantOperationType.MERGE,old.id,target.id,note=note,createdId=createdId)
        target!=null&&originalName!=null->MerchantOperationInput(MerchantOperationType.ASSIGN_ORIGINAL_NAME,targetId=target.id,originalName=originalName,note=note,createdId=createdId)
        else->merchantSaveInput(name,note,old,active,originalName,createdId)
    }
    val calculated=runCatching{s.prepareMerchantOperation(input)}
    if(!confirming)YSheet(if(old==null)word("保存商户","お店を保存")else word("编辑商户","お店を編集"),onDismiss) {
        YField(word("商户名称","お店の名前"),name,{name=it})
        if(target!=null)YText(word("已有「${target.name}」，将归入它","「${target.name}」があるため、そこにまとめます"),t.type.label,Modifier.testTag("merchant-name-target"),color=t.warm)
        else calculated.getOrNull()?.preview?.counts?.let{merchantImpactLine(it)}?.takeIf{it.isNotEmpty()&&name.trim()!=old?.name}?.let{
            YText(word("将更新 ","更新：")+it,t.type.label,Modifier.testTag("merchant-name-impact"),color=t.muted)
        }
        YField(word("备注","メモ"),note,{note=it},multiline=true)
        if(target==null)YToggle(word("记账时可选","記録時に選べる"),active,{active=it})
        if(name.isNotBlank())MerchantProblem(calculated.exceptionOrNull())
        YButton(word("保存","保存"),{
            val prepared=calculated.getOrThrow()
            if(input.type in setOf(MerchantOperationType.MERGE,MerchantOperationType.ASSIGN_ORIGINAL_NAME)||prepared.preview.counts.newlyLinkedRecords>0||prepared.preview.counts.pendingPlaces>0||
                input.type==MerchantOperationType.RENAME&&(prepared.preview.counts.templates>0||prepared.preview.counts.recurrenceRules>0))confirming=true
            else vm.execute(onSuccess={vm.haptic(Haptic.Done);onDismiss()}){vm.repository.commitMerchantEdits(prepared)}
        },Modifier.testTag("merchant-save"),primary=true,enabled=!busy&&calculated.isSuccess)
    }
    if(confirming)MerchantOperationConfirmation(s,input,vm,
        if(input.type==MerchantOperationType.MERGE)word("合并商户","お店を統合")else if(input.type==MerchantOperationType.RENAME)word("更新商户名","お店の名前を更新")else word("归入同名记录","同名の記録をまとめる"),
        {confirming=false},{id->onDismiss();if(target!=null)onMerged(requireNotNull(id))},merge=input.type==MerchantOperationType.MERGE)
}

/** Keep the displayed preview fixed until confirmation; stale commits refresh instead of expanding scope. */
@Composable internal fun MerchantOperationConfirmation(s:BookSnapshot,initial:MerchantOperationInput,vm:AppViewModel,title:String,
    onDismiss:()->Unit,onSaved:(String?)->Unit,merge:Boolean=false,delete:Boolean=false) {
    val t=LocalYohaku.current
    val stable=remember(initial.type,initial.merchantId,initial.targetId,initial.name,initial.note){initial}
    var base by remember(stable){mutableStateOf(s.prepareMerchantOperation(stable))}
    val places=remember(base){base.after.recordedPlacesForEvents(base.pendingEventIds)}
    val defaults=places.map{RecordedPlaceChoice(name=word("${it.latestDate} 记账处","${it.latestDate} の記録場所"),latitude=it.latitude,longitude=it.longitude)}
    val choices=remember(base){mutableStateListOf<RecordedPlaceChoice>().apply{addAll(defaults)}}
    var adjusting by remember(base){mutableStateOf<Int?>(null)}
    var allImpacts by remember(base){mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val decisions=places.mapIndexed{index,p->val c=choices[index];MerchantPlaceDecision(p.eventIds,
        if(c.keep)MerchantPlaceInput(c.name,c.latitude,c.longitude,c.radius.toIntOrNull()?:0)else null)}
    val prepared=runCatching{base.before.prepareMerchantOperation(stable.copy(places=decisions))}
    if(adjusting==null)YSheet(title,onDismiss,danger=merge||delete) {
        val source=base.before.merchants.find{it.id==stable.merchantId}
        val target=base.after.merchants.find{it.id==base.targetId}
        val linked=base.before.placeMerchants.count{it.merchantId==stable.merchantId}
        if(linked>0 && (merge||delete))YText(if(merge)word("重连 $linked 项旅行地点关联，保留历史位置","旅の場所 $linked 件を付け替え、元の位置は保持します")
            else word("解除 $linked 项关联，保留旅行地点和历史位置","関連 $linked 件を解除し、旅の場所と位置履歴は保持します"))
        val counts=base.preview.counts
        val records=counts.affectedRecords+counts.linkedRefunds
        val owned=source?.let{m->base.before.merchantLocations.count{it.merchantId==m.id}}?:0
        if(delete) {
            // Records of a deleted merchant go to the one namesake that is left, if there is exactly one.
            val heir=source?.let{m->base.after.merchants.filter{normalizedMerchantName(it.name)==normalizedMerchantName(m.name)}.singleOrNull()}
            ConsequenceList(listOfNotNull(
                records.takeIf{it>0}?.let{if(heir==null)word("保留 $it 笔记录和商户名","$it 件の記録とお店の名前は残ります")else word("$it 笔记录改归同名的另一家「${heir.name}」","$it 件の記録は同名の別のお店「${heir.name}」に移ります")},
                owned.takeIf{it>0}?.let{word("删除 $it 个保存地点","保存した場所 $it 件を削除")},
                word("不能撤销","元に戻せません")))
        }else if(merge) {
            YText("${source?.name} → ${target?.name}",t.type.section,Modifier.testTag("merchant-merge-message"))
            ConsequenceList(listOfNotNull(
                records.takeIf{it>0}?.let{word("$it 笔记录改为「${target?.name}」","$it 件の記録を「${target?.name}」に変更")},
                word("地点和备注并入「${target?.name}」","場所とメモを「${target?.name}」に移動"),
                word("「${source?.name}」会被删除，不能撤销，也不能再拆开","「${source?.name}」は削除され、元に戻すことも分けることもできません"),
                if(target?.active==false)word("「${target.name}」已停用，合并后仍是停用","「${target.name}」は停止中のままです")else null))
        }else if(stable.type!=MerchantOperationType.ORGANIZE_LOCATIONS) {
            val line=merchantImpactLine(counts)
            YText(listOfNotNull(stable.originalName,target?.name).distinct().joinToString(" → "),t.type.section,Modifier.testTag("merchant-adoption-message"))
            if(line.isNotEmpty())YText(word("$line 归到「${target?.name}」","$line を「${target?.name}」にまとめます"),t.type.body)
            if(target?.active==false)YText(word("「${target.name}」已停用","「${target.name}」は停止中です"),t.type.label,color=t.warm)
        }
        places.forEachIndexed { index,p->val choice=choices[index]
            Panel(Modifier.testTag("recorded-place-$index")) {
                YText(base.after.merchants.find{it.id==p.merchantId}?.name.orEmpty()+word(" · 记了 ${p.count} 次"," · ${p.count} 回"),t.type.label,color=t.muted)
                YToggle(word("保留这个地点","この場所を保存"),choice.keep,{choices[index]=choice.copy(keep=it)})
                if(!choice.keep)YText(word("会清除这次暂存的位置，记录本身不变","一時保存した位置を消去します。記録は変わりません"),t.type.label,Modifier.testTag("recorded-place-cleared-$index"),color=t.warm)
                if(choice.keep) {
                    YField(word("地点名称","場所の名前"),choice.name,{choices[index]=choices[index].copy(name=it)})
                    YLink(word("在地图上调整","地図で調整"),{adjusting=index})
                }
            }
        }
        prepared.getOrNull()?.let{operation->
            val facts=merchantImpactFacts(operation.preview.counts)
            val same=operation.preview.duplicateLocationIds.size
            if(facts.isNotEmpty()||same>0)YDisclosure(word("全部影响","すべての影響"),allImpacts,{allImpacts=!allImpacts},toggleTag="merchant-all-impacts") {
                RecordFacts(facts+(if(same>0)listOf(word("完全相同、都会保留的地点","同じ内容で、すべて残る場所") to same.toString())else emptyList()),audit=true)
            }
        }
        MerchantProblem(prepared.exceptionOrNull())
        YButton(if(delete)word("删除商户","お店を削除")else if(merge)word("合并","統合")else if(stable.type==MerchantOperationType.ORGANIZE_LOCATIONS)word("完成","完了")else word("归入并保存","まとめて保存"),{
            val review=prepared.getOrThrow();var result:String?=null
            var refreshed:PreparedMerchantOperation?=null;var failed=false
            vm.execute(onSuccess={vm.haptic(Haptic.Done);onSaved(result)},onComplete={
                refreshed?.let{base=it}?:run{if(failed)onDismiss()}
            }){
                try { result=vm.repository.commitMerchantEdits(review) }
                catch(error:kotlinx.coroutines.CancellationException){throw error}
                catch(error:Exception) {
                    failed=true
                    refreshed=runCatching{vm.repository.previewMerchantOperation(s.book.id,stable)}.getOrNull()
                    throw error
                }
            }
        },Modifier.testTag(if(delete)"merchant-delete-confirm"else if(merge)"merchant-merge-confirm"else"merchant-adoption-confirm"),primary=true,enabled=!busy&&prepared.isSuccess,danger=merge||delete)
        YButton(word("取消","キャンセル"),onDismiss,Modifier.testTag(if(merge)"merchant-merge-cancel"else"merchant-adoption-cancel"))
    }
    adjusting?.let{index->val choice=choices[index]
        YSheet(word("调整地点","場所を調整"),{adjusting=null}) {
            PlacePicker(vm,choice.latitude,choice.longitude,choice.radius,{choices[index]=choices[index].copy(radius=it)}){lat,lon->choices[index]=choices[index].copy(latitude=lat,longitude=lon)}
            YButton(word("完成","完了"),{adjusting=null},primary=true)
        }
    }
}

@Composable internal fun LocationEditor(s:BookSnapshot,merchantId:String,old:MerchantLocationEntity?,vm:AppViewModel,onDismiss:()->Unit) {
    var name by rememberSaveable{mutableStateOf(old?.name.orEmpty())}
    var latitude by rememberSaveable{mutableStateOf(old?.latitude)}
    var longitude by rememberSaveable{mutableStateOf(old?.longitude)}
    var radius by rememberSaveable{mutableStateOf((old?.radiusMeters?:100).toString())}
    GuardFormChanges(name,latitude,longitude,radius)
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(if(old==null)word("添加地点","場所を追加")else word("编辑地点","場所を編集"),onDismiss) {
        YField(word("地点名称","場所の名前"),name,{name=it})
        PlacePicker(vm,latitude,longitude,radius,{radius=it},autoLocate=old==null){lat,lon->latitude=lat;longitude=lon}
        YButton(word("保存","保存"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);onDismiss()}){
            vm.repository.saveMerchantLocation(s.book.id,merchantId,name,latitude,longitude,radius.toIntOrNull()?:error("匹配半径请输入整数 / 選択範囲は整数で入力してください"),old?.id)
        }},Modifier.testTag("merchant-location-save"),primary=true,enabled=!busy&&name.isNotBlank())
    }
}

/** A deleted place is gone for good, so it is never one tap away. */
@Composable internal fun LocationRemovalSheet(l:MerchantLocationEntity,vm:AppViewModel,onDismiss:()->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var ready by remember(l){mutableStateOf(false)}
    var link by remember(l){mutableStateOf<com.yohaku.expensetracker.data.travel.PlaceMerchant?>(null)}
    LaunchedEffect(l){link=vm.repository.db.placeDao().linked(l.bookId,l.id);ready=true}
    YSheet(word("删除地点「${l.name}」？","場所「${l.name}」を削除しますか？"),{if(!busy)onDismiss()},danger=true) {
        if(link!=null)YText(word("解除分店关联，保留旅行地点与历史位置","支店との関連を解除し、旅の場所と位置履歴は保持します"))
        ConsequenceList(listOf(word("记账时不再按此位置推荐","記録時にこの場所からお店を提案しなくなります"),word("已有记录不变","既存の記録は変わりません"),word("不能撤销","元に戻せません")))
        YButton(word("删除","削除"),{vm.execute(onSuccess=onDismiss){vm.repository.removeMerchantLocation(l.bookId,l.id,link);vm.haptic(Haptic.Removed)}},Modifier.testTag("merchant-location-remove-confirm"),primary=true,enabled=ready&&!busy,danger=true)
        YButton(word("取消","キャンセル"),{if(!busy)onDismiss()})
    }
}
