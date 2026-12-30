package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.ActivityEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic

@Composable internal fun ActivityDeletionSheet(a:ActivityEntity,vm:AppViewModel,onClose:()->Unit,onDeleted:()->Unit) {
    var review by remember(a.id){mutableStateOf<ActivityDeletionReview?>(null)}
    var monthsOpen by remember(a.id){mutableStateOf(false)}
    var refreshed by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(a.id){vm.execute(onComplete={if(review==null)onClose()}){review=vm.repository.previewActivityDeletion(a.bookId,a.id)}}
    val value=review?:return
    val currency=value.months.first().first.currency
    fun money(n:Long)=Money(currency,n).display()
    @Composable fun change(before:Long,after:Long)=if(before==after)money(after) else money(before)+" → "+money(after)
    @Composable fun pending(h:BudgetHeadline,p:BudgetProjection)=pendingLabel(currency,h.knownReserveMinor-p.activityReserveMinor,h.unknownCount,LocalLanguage.current=="ja")
    @Composable fun left(h:BudgetHeadline)=(if(h.unknownCount>0)word("约 ","約 ")else "")+money(h.leftMinor!!)
    YSheet(word("删除「${a.name}」","「${a.name}」を削除"),{if(!busy)onClose()},danger=true) {
        if(refreshed)ActivityReviewRefreshed()
        val rules=value.before.recurrences.count{it.activityId==a.id&&it.active}
        // A trip already inside the monthly budget moves to everyday spending without changing any month.
        val recounted=value.months.any{(before,after)->before.spentMinor!=after.spentMinor}
        val records=value.records
        val trash=listOfNotNull(
            records.trashedExpenses.takeIf{it>0}?.let{word("消费 $it 笔","支出 $it 件")},
            records.trashedTreats.takeIf{it>0}?.let{word("互请与分摊 $it 笔","ごちそう・分担 $it 件")}
        )
        ConsequenceList(listOfNotNull(
            value.trip?.let{word("隐藏旅行并保留资料，恢复后可查看","旅を非表示にし、資料は復元後に確認できます")},
            value.recordCount.takeIf{it>0}?.let{if(recounted)word("$it 笔消费归入日常，并计入各月预算","支出 $it 件を日常に移し、各月の予算に含めます")else word("$it 笔消费归入日常","支出 $it 件を日常に移します")},
            value.treatCount.takeIf{it>0}?.let{word("$it 笔互请与分摊保留在本活动","ごちそう・分担 $it 件はこのシーンに残ります")},
            value.releasedMinor.takeIf{it>0}?.let{word("释放预留 ","確保を解放 ")+money(it)},
            listOfNotNull(rules.takeIf{it>0}?.let{word("停止 $it 条固定支出","固定費 $it 件を停止")},value.cancelledCount.takeIf{it>0}?.let{word("取消 $it 笔待付","支払予定 $it 件を取消")}).takeIf{it.isNotEmpty()}?.joinToString(word("，","、")),
            word("活动可恢复，预留和固定支出不会一起恢复","シーンは復元できますが、確保と固定費は一緒に戻りません")
        ))
        if(trash.isNotEmpty())RecordFacts(listOf(word("仍为已删除","削除済みのまま") to trash.joinToString(" · ")),audit=true)
        if(value.draftConverted)YText(word("没保存的那笔记录会改为日常，并清除活动、预留、固定支出和互请选择","未保存の記録は日常に変わり、シーン・確保・固定費・ごちそうの選択が消えます"),LocalYohaku.current.type.body,Modifier.testTag("activity-deletion-draft"),color=LocalYohaku.current.warm)
        val months=value.budgetMonths
        val added=months.sumOf{(before,after)->after.spentMinor-before.spentMinor}
        if(added!=0L)RecordFacts(listOf(word("月预算新增支出","月予算への追加支出") to money(added)),audit=true)
        else months.firstOrNull()?.let{(before,after)->
            val old=value.before.budgetHeadline(before.month)
            val next=value.after.budgetHeadline(after.month)
            val label=trendLabel(before.month)
            val change=when {
                old.leftMinor!=next.leftMinor->label+word("还能花","の使える額") to left(old)+" → "+left(next)
                old.knownReserveMinor!=next.knownReserveMinor||old.unknownCount!=next.unknownCount->
                    label+word("预算预留","の予算確保額") to pendingLabel(currency,old.knownReserveMinor,old.unknownCount,LocalLanguage.current=="ja")+" → "+pendingLabel(currency,next.knownReserveMinor,next.unknownCount,LocalLanguage.current=="ja")
                else->null
            }
            if(change!=null)RecordFacts(listOf(change),audit=true)
        }
        if(value.templateCount>0)RecordFacts(listOf(word("改为日常的模板","日常に変わるテンプレート") to value.templateCount.toString()),audit=true)
        if(months.isNotEmpty())YDisclosure(word("各月预算变化","各月の予算の変化"),monthsOpen,{monthsOpen=!monthsOpen},summary=word("${months.size} 个月","${months.size} か月"),toggleTag="activity-deletion-months") {
            months.forEach{(before,after)->
                YText(trendLabel(before.month),LocalYohaku.current.type.body)
                val planned=word("待付","支払予定")
                val old=value.before.budgetHeadline(before.month);val next=value.after.budgetHeadline(before.month)
                RecordFacts(listOfNotNull(
                    word("已花","支出").takeIf{before.spentMinor!=after.spentMinor}?.let{it to change(before.spentMinor,after.spentMinor)},
                    word("不计入预算","予算に含めない支出").takeIf{before.independentMinor!=after.independentMinor}?.let{it to change(before.independentMinor,after.independentMinor)},
                    planned.takeIf{before.pendingCount!=after.pendingCount||before.fixedReserveMinor!=after.fixedReserveMinor}?.let{it to pending(old,before)+" → "+pending(next,after)},
                    word("活动预留","シーンの確保").takeIf{before.activityReserveMinor!=after.activityReserveMinor}?.let{it to change(before.activityReserveMinor,after.activityReserveMinor)},
                    word("还能花","使える額").takeIf{old.limitMinor!=null&&(old.leftMinor!=next.leftMinor||old.unknownCount!=next.unknownCount)}?.let{it to left(old)+" → "+left(next)}
                )+value.categoryBudgets.filter{it.month==before.month}.flatMap{c->
                    val name=value.before.path(c.categoryId)
                    listOfNotNull(
                        (name to change(c.before.spentMinor,c.after.spentMinor)+" / "+money(c.after.limitMinor!!)).takeIf{c.before.spentMinor!=c.after.spentMinor},
                        (name+" · "+planned).takeIf{c.before.pendingCount!=c.after.pendingCount||c.before.fixedReserveMinor!=c.after.fixedReserveMinor}
                            ?.let{it to pending(value.before.budgetHeadline(c.month,c.categoryId),c.before)+" → "+pending(value.after.budgetHeadline(c.month,c.categoryId),c.after)})
                },audit=true)
            }
        }
        ActivityConfirmation(word("删除活动","シーンを削除"),"confirm-activity-deletion",busy,onClose){
            var saved=false
            vm.execute(onSuccess={if(saved){vm.haptic(Haptic.Removed);onDeleted()}else vm.haptic(Haptic.Warning)}) {
                saved=vm.repository.commitActivityDeletion(value)
                if(!saved){review=vm.repository.previewActivityDeletion(a.bookId,a.id);refreshed=true}
                else vm.reminders?.rebuildSafely(false)
            }
        }
    }
}
