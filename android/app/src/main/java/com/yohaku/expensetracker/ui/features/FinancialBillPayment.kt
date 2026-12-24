package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialBillPayment(s:BookSnapshot,row:FinancialStatementRow,onPay:(String)->Unit,onPayment:(EventEntity)->Unit,prefix:String="statement",docked:Boolean=false) {
    val bill=row.bill
    val allocated=s.repaymentAllocations.filter{it.billId==bill.id}.map{it.eventId}.toSet()
    val payments=s.visibleEvents.filter{it.id in allocated}
    val pending=s.repayments.any{it.eventId in allocated&&!it.clearingApplied&&payments.any{e->e.id==it.eventId}}
    val cleared=row.outstanding.paidPrincipalMinor+row.outstanding.paidFeeMinor
    val t=LocalYohaku.current
    val currency=Currency.valueOf(row.plan.currency)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(when {
            row.paidTowardEstimateMinor!=null->listOf(row).cashLabel(currency)
            row.outstanding.knownTotalMinor?.let{it<0}==true->word("付多了，请核对","請求額を超える支払・要確認")
            row.outstanding.settled->word("已还清","完済")
            pending->word("已付，欠款未减","支払済み・残債未反映")
            cleared>0->word("还了一部分","一部返済済み")
            else->word("未付","未払い")
        },t.type.body+1,Modifier.weight(1f,fill=false).testTag("$prefix-payment-status-${bill.id}"),color=t.accent)
        YText(if(bill.confirmed)word("平台已确认","返済先が確定")else word("预测金额","予測額"),t.type.label,Modifier.testTag("$prefix-amount-status-${bill.id}"),color=t.muted)
    }
    if(row.outstanding.feeUnknown)YText(cashIssue("FEE_PENDING"),t.type.body,color=t.warm)
    if(pending&&row.paidTowardEstimateMinor==null) {
        val unknown=word("未知，请先核对已有付款","不明・先に既存支払を確認")
        RecordFacts(listOf(word("已付，欠款未减","支払済み・残債未反映") to (row.pendingTotalMinor?.let{Money(currency,it).display()}?:unknown),word("还要付","これからの支払") to listOf(row).cashLabel(currency)))
    }
    payments.forEach{e->YLink(word("${md(e.date)} 的付款","${md(e.date)} の支払"),{onPayment(e)},Modifier.testTag("$prefix-payment-${bill.id}-${e.id}"),arrow=true)}
    if(row.outstanding.totalMinor>0&&row.cashRequiredMinor!=0L) {
        val record:@Composable ()->Unit={YButton(
            if(pending&&row.cashRequiredMinor==null)word("核对后记录其他还款","確認して別の返済を記録")else word("记录还款","返済を記録"),
            {onPay(bill.id)},Modifier.testTag(if(prefix=="statement")"statement-repay-${bill.id}"else"finance-pay-bill-${bill.id}"),primary=true)}
        if(docked)PageDock("finance-period-dock",record)else record()
    }
}
