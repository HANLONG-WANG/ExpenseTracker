package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

/** Shared by local history and cloud command previews; all names/amounts are archived facts. */
@Composable internal fun FinancialBatchSummary(facts:BatchRestorationFacts) {
    val ordered=remember(facts){facts.inDisplayOrder()}
    val currency=Currency.valueOf(facts.currency);val t=LocalYohaku.current
    val count=ordered.restore.sumOf{it.bills.size}
    FinancialRepaymentSummary(word("撤销转换","一括変更の取消"),"finance-batch-undo-summary") {
        YText(word("撤销后恢复 ${ordered.transfers.size} 笔一次付，「${facts.poolName}」回到转换前。","取消すると一括払い ${ordered.transfers.size} 件が戻り、「${facts.poolName}」は変更前に戻ります。"),t.type.body+1)
        YText(word("只改本 App 的记录，不会通知平台。","このアプリの記録だけを戻します。返済先には通知されません。"),t.type.body+1)
        ordered.transfers.forEach{row->YText(row.name+" · "+Money(currency,row.principalMinor).display(),t.type.body,number=true)}
        RecordFacts(listOf(word("转入合计","移行合計") to Money(currency,facts.transfers.sumOf{it.principalMinor}).display(),word("原付款日","元の支払日") to facts.paymentDate))
        FinancialFullDetails("finance-batch-restore-${facts.undoGroupId}",word("恢复的付款","元に戻る支払"),word("$count 期","$count 回")) {
            ordered.restore.forEach{original->
                YText(original.name+if(original.complete)"" else " · "+word("只录了部分期次","一部の回のみ記録"),t.type.body)
                original.bills.forEach{bill->YText(bill.date+" · "+Money(currency,bill.totalMinor).display(),t.type.label,number=true)}
                if(original.bills.isEmpty())YText(word("当时没有待付","当時の未払いはありません"),t.type.label,color=t.muted)
            }
            ordered.transfers.forEach{row->FinancialTime(Instant.parse(row.appliedAt),ZoneId.of(row.zoneId),"batch-${row.id}",label=word("办理时间","手続き日時"))}
        }
    }
}

@Composable internal fun FinancialBatchHistoryList(bookId:String,accountId:String,vm:AppViewModel,onCurrent:(String)->Unit,planId:String?=null) {
    val finance by vm.financialState.collectAsStateWithLifecycle()
    var rows by remember(bookId,accountId){mutableStateOf<List<FinancialBatchHistory>?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    var attempt by remember{mutableIntStateOf(0)}
    var selected by remember{mutableStateOf<FinancialBatchHistory?>(null)}
    var blocked by remember{mutableStateOf<String?>(null)}
    val language=LocalLanguage.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(bookId,accountId,finance,attempt){runCatching{vm.repository.financialBatchHistory(bookId,accountId)}.onSuccess{rows=it;error=null}.onFailure{error=it.message.orEmpty()}}
    error?.let{ReadFailure(word("批量转换记录读取失败","一括変更の記録を読み込めませんでした"),it){attempt++}}
    rows?.filter{planId==null||it.archive.before.any{p->p.plan.id==planId}}?.forEach{item->
        val archive=item.archive
        val applied=Instant.parse(archive.arrangements.first().appliedAt).atZone(ZoneId.of(item.zones.values.first())).toLocalDate()
        Column(Modifier.testTag("finance-batch-history-${archive.undoGroupId}")) {
            FinancialCompactRow(word("批量转循环","リボへの一括変更")+if(item.undone)word(" · 已撤销"," ・取消済み")else "",
                Money(Currency.valueOf(archive.before.first().plan.currency),archive.arrangements.sumOf{it.principalMinor}).display(),
                applied.toString()+" · "+word("${archive.arrangements.size} 笔","${archive.arrangements.size} 件"),"finance-batch-open-${archive.undoGroupId}"){selected=item;blocked=null}
        }
    }
    selected?.let{item->YSheet(word("批量转换记录","一括変更の記録"),{selected=null},danger=!item.undone&&blocked==null) {
        if(item.undone)YStatusTag(word("已撤销，原计划已恢复","取消済み・元の予定に戻しました"))
        FinancialBatchSummary(batchRestorationFacts(item))
        blocked?.let{reason->
            YText(reason,LocalYohaku.current.type.body,Modifier.testTag("finance-batch-undo-blocked"),color=LocalYohaku.current.warm)
            YButton(word("查看当前计划","現在のプランを見る"),{selected=null;onCurrent(item.archive.before.first{it.plan.origin=="POOL"}.plan.id)},Modifier.testTag("finance-batch-current"))
        }
        if(!item.undone&&blocked==null)SheetDock{YButton(word("撤销这次批量转换","この一括変更を取り消す"),{vm.execute{
            try { vm.repository.undoBatchRevolving(bookId,item.archive.undoGroupId);vm.haptic(Haptic.Restored);selected=null }
            catch(e:IllegalArgumentException){vm.haptic(Haptic.Warning);blocked=e.message?.let{if(language=="ja")it.substringAfter(" / ",it)else it.substringBefore(" / ")}}
        }},Modifier.testTag("batch-revolving-undo-confirm"),primary=true,danger=true,enabled=!busy)}
    }}
}
