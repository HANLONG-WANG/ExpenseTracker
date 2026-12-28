package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.YearMonth

@Composable internal fun EntryLifecycleSheet(s:BookSnapshot,vm:AppViewModel,eventId:String?,operation:EntryLifecycleOperation,onClose:()->Unit,onApplied:()->Unit) {
    var review by remember(s.book.id,eventId,operation){mutableStateOf<EntryLifecycleReview?>(null)}
    var refreshed by remember{mutableStateOf(false)}
    var categories by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(s.book.id,eventId,operation){vm.execute{review=vm.repository.previewEntryLifecycle(s.book.id,eventId,operation)}}
    val t=LocalYohaku.current
    val permanent=operation in listOf(EntryLifecycleOperation.PURGE,EntryLifecycleOperation.EMPTY)
    val title=when(operation){
        EntryLifecycleOperation.TRASH->word("移至回收站","ごみ箱に移動")
        EntryLifecycleOperation.RESTORE->word("恢复原记录","記録を復元")
        EntryLifecycleOperation.PURGE->word("永久删除记录","記録を完全削除")
        EntryLifecycleOperation.EMPTY->word("清空回收站","ごみ箱を空にする")
    }
    YSheet(title,{if(!busy)onClose()},danger=operation!=EntryLifecycleOperation.RESTORE,info=lifecycleScope(operation)) {
        val value=review
        if(value==null)YText(word("正在核对记录与关联…","記録と関連を確認中…"),12)else {
            if(refreshed)YText(word("资料已变化，请重新确认当前影响。","情報が変わりました。現在の影響を再確認してください。"),12)
            TravelChanges(s,value.travelImpacts)
            value.afterRefunds?.let{BenefitChanges(s,it)}
            val trash=operation==EntryLifecycleOperation.TRASH
            if(operation!=EntryLifecycleOperation.RESTORE)YText(if(trash)word("30 天内可恢复","30日以内なら復元できます")else word("无法恢复","復元できません"),t.type.section,Modifier.testTag("lifecycle-recovery"),color=if(permanent)t.danger else t.ink)
            value.event?.let{e->YText(if(trash)entryTitle(s,e)else trashTitle(s,s.trashGroup(e)),t.type.body+2)}
            val refunds=value.events.count{it.kind==EntryKind.REFUND.name&&it.id!=value.event?.id}
            val cards=value.events.any{e->e.cardPaymentMode in listOf("SINGLE","INSTALLMENT")}
            // Only what really happens to this record, one line each.
            val consequences=when(operation) {
                EntryLifecycleOperation.TRASH->listOfNotNull(
                    refunds.takeIf{it>0}?.let{word("连同 $it 笔退款一起移入","返金 $it 件も一緒に移動します")},
                    word("转出与到账两端一起移除","出金と入金の両側をまとめて移動します").takeIf{value.event?.kind==EntryKind.TRANSFER.name},
                    value.statementCount.takeIf{it>0}?.let{word("$it 份官方明细的核对关联会失效，恢复后需重新确认","公式明細 $it 件との照合が無効になり、復元後に再確認が必要です")},
                    word("未还款的扣款预测一并移除","未返済の引落予測も一緒に外れます").takeIf{cards},
                    value.fileCount.takeIf{it>0}?.let{word("$it 个附件或小票随记录保留","添付・レシート $it 件は記録と一緒に残ります")},
                    word("放弃正在编辑的草稿","編集中の下書きを破棄します").takeIf{value.draftCount>0})
                EntryLifecycleOperation.RESTORE->listOfNotNull(
                    word("核对关联需重新确认","明細との照合は再確認が必要です").takeIf{value.statementCount>0},
                    word("扣款预测按当前规则重新生成","引落予測は現在の条件で作り直します").takeIf{cards})
                else->listOfNotNull(
                    value.fileCount.takeIf{it>0}?.let{word("删除 $it 个只属于这些记录的附件或小票","これらの記録だけの添付・レシート $it 件を削除します")},
                    word("修改记录一并删除","変更履歴も削除します"),
                    word("放弃正在编辑的草稿","編集中の下書きを破棄します").takeIf{value.draftCount>0})
            }
            Column(Modifier.testTag("lifecycle-consequences"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                consequences.forEach{line->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){YText(if(t.id=="journal")"–" else "·",t.type.body,Modifier.clearAndSetSemantics{},color=if(operation==EntryLifecycleOperation.RESTORE)t.accent else t.danger);YText(line,t.type.body,Modifier.weight(1f),lineHeightMultiplier=1.5f)}}
            }
            if(value.events.size>1)LifecycleEvents(s,value.events,30)
            if(!permanent)value.event?.let{RefundLifecycleNotice(s,it,restoring=operation==EntryLifecycleOperation.RESTORE)}
            value.impacts.forEach{impact->value.event?.let{EntryImpactPreview(s,it,impact,YearMonth.now(vm.repository.clock).toString(),restoring=operation==EntryLifecycleOperation.RESTORE)}}
            if(value.categoryImpacts.isNotEmpty()) {
                YLink((if(categories)"− " else "＋ ")+word("分类预算变化","カテゴリ予算の変化"),{categories=!categories},Modifier.testTag("entry-lifecycle-category-impact"))
                if(categories)value.categoryImpacts.forEach{p->
                    YText(p.month+" · "+s.path(p.categoryId),12)
                    RecordFacts(listOf(word("预算消费","予算に含む支出") to "${Money(p.before.currency,p.before.spentMinor).display()} → ${Money(p.after.currency,p.after.spentMinor).display()}"),audit=true)
                }
            }
            YButton(if(permanent)word("永久删除 ${value.events.size} 条记录","${value.events.size} 件を完全に削除")else title,{
                var saved=false
                vm.execute(onSuccess={if(saved){vm.haptic(if(operation==EntryLifecycleOperation.RESTORE)Haptic.Restored else Haptic.Removed);onApplied()}}) {
                    saved=vm.repository.commitEntryLifecycle(value)
                    if(!saved){review=vm.repository.previewEntryLifecycle(s.book.id,eventId,operation);refreshed=true;vm.haptic(Haptic.Warning)}
                    else {vm.repository.collectUnusedMedia();vm.reminders?.rebuildSafely(false)}
                }
            },Modifier.testTag("confirm-entry-lifecycle"),primary=true,enabled=!busy,danger=operation!=EntryLifecycleOperation.RESTORE)
        }
    }
}

/** Every record the operation covers, by name, so none of them seems to be missing. */
@Composable internal fun LifecycleEvents(s:BookSnapshot,events:List<EventEntity>,pageSize:Int) {
    var page by remember(events){mutableIntStateOf(0)}
    Column(Modifier.fillMaxWidth().testTag("lifecycle-events"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        events.drop(page*pageSize).take(pageSize).forEach{e->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                YText(e.date+" · "+entryTitle(s,e)+" · "+entryKindName(EntryKind.valueOf(e.kind)),12,Modifier.weight(1f))
                YText(Money(Currency.valueOf(e.currency),e.amountMinor).display(),12,number=true)
            }
        }
    }
    if(events.size>pageSize)YActionRow {
        YButton(word("上一页","前へ"),{page--},haptic=Haptic.Step,enabled=page>0)
        YText("${page+1} / ${(events.size+pageSize-1)/pageSize}",12)
        YButton(word("下一页","次へ"),{page++},haptic=Haptic.Step,enabled=(page+1)*pageSize<events.size)
    }
}

/** What the operation leaves alone; its consequences are listed on the sheet itself. */
@Composable private fun lifecycleScope(operation:EntryLifecycleOperation)=when(operation) {
    EntryLifecycleOperation.RESTORE->word("恢复的是原来那条记录，不会新增一笔。余额、预算和未完成的安排会重新计算。","元の記録をそのまま復元し、新しい記録は作りません。残高・予算・未完了の予定は計算し直します。")
    EntryLifecycleOperation.TRASH->word("独立记录的还款，以及已确认、已到期或已还款的账单不受影响。","別に記録した返済と、確定・期限超過・返済済みの請求には影響しません。")
    else->word("其他记录仍在使用的文件，以及独立还款、合同、已确认账单和官方明细都会保留。","他の記録が使うファイル、独立した返済・契約・確定済みの請求・公式明細は残ります。")
}
