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
    YSheet(word("删除「${a.name}」","「${a.name}」を削除"),{if(!busy)onClose()},danger=true) {
        if(refreshed)ActivityReviewRefreshed()
        val rules=value.before.recurrences.count{it.activityId==a.id&&it.active}
        ConsequenceList(listOfNotNull(
            value.recordCount.takeIf{it>0}?.let{word("$it 笔消费归入日常，并重新计入各月预算","支出 $it 件を日常に移し、各月の予算に数え直します")},
            value.releasedMinor.takeIf{it>0}?.let{word("释放预留 ","確保を解放 ")+money(it)},
            listOfNotNull(rules.takeIf{it>0}?.let{word("停止 $it 条固定支出","固定費 $it 件を停止")},value.cancelledCount.takeIf{it>0}?.let{word("取消 $it 笔待付","支払予定 $it 件を取消")}).takeIf{it.isNotEmpty()}?.joinToString(word("，","、")),
            word("可以恢复活动；预留和固定支出不会一起恢复","シーンは復元できますが、確保と固定費は一緒に戻りません")
        ))
        if(value.draftConverted)YText(word("没保存的那笔记录会改为日常，并清除活动、预留、固定支出和互请选择","未保存の記録は日常に変わり、シーン・確保・固定費・ごちそうの選択が消えます"),LocalYohaku.current.type.body,Modifier.testTag("activity-deletion-draft"),color=LocalYohaku.current.warm)
        val months=value.months.filter{(before,after)->before.spentMinor!=after.spentMinor||before.independentMinor!=after.independentMinor}
        val kept=listOfNotNull(value.templateCount.takeIf{it>0}?.let{word("改为日常的模板","日常に変わるテンプレート") to it.toString()},value.treatCount.takeIf{it>0}?.let{word("保留的互请","残るごちそう") to it.toString()})
        if(months.isNotEmpty()||kept.isNotEmpty())YDisclosure(word("各月预算变化","各月の予算の変化"),monthsOpen,{monthsOpen=!monthsOpen},summary=if(months.isEmpty())"" else word("${months.size} 个月","${months.size} か月"),toggleTag="activity-deletion-months") {
            months.forEach{(before,after)->
                YText(before.month,LocalYohaku.current.type.body)
                RecordFacts(listOf(word("预算已用","予算の使用額") to change(before.spentMinor,after.spentMinor))+
                    (if(before.independentMinor!=after.independentMinor)listOf(word("不计入预算","予算に含めない支出") to change(before.independentMinor,after.independentMinor)) else emptyList())+
                    value.categoryBudgets.filter{it.month==before.month}.map{value.before.path(it.categoryId) to change(it.before.spentMinor,it.after.spentMinor)+" / "+money(it.after.limitMinor!!)},audit=true)
            }
            if(kept.isNotEmpty())RecordFacts(kept,audit=true)
        }
        YButton(word("删除活动","シーンを削除"),{
            var saved=false
            vm.execute(onSuccess={if(saved){vm.haptic(Haptic.Removed);onDeleted()}else vm.haptic(Haptic.Warning)}) {
                saved=vm.repository.commitActivityDeletion(value)
                if(!saved){review=vm.repository.previewActivityDeletion(a.bookId,a.id);refreshed=true}
                else vm.reminders?.rebuildSafely(false)
            }
        },Modifier.testTag("confirm-activity-deletion"),primary=true,enabled=!busy,danger=true)
        YButton(word("取消","キャンセル"),{if(!busy)onClose()})
    }
}
