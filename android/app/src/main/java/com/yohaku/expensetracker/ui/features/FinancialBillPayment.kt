package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** One bill's payment state: two labels, what is paid and still due, the payments themselves. A stale plan is recalculated before anything new is recorded against it. */
@Composable internal fun FinancialBillPayment(s:BookSnapshot,row:FinancialStatementRow,onPay:(String)->Unit,onPayment:(EventEntity)->Unit,prefix:String="statement",docked:Boolean=false,onRecalculate:(()->Unit)?=null) {
    val bill=row.bill
    val currency=Currency.valueOf(row.plan.currency)
    val allocated=s.repaymentAllocations.filter{it.billId==bill.id}.map{it.eventId}.toSet()
    val payments=s.visibleEvents.filter{it.id in allocated}
    val pending=s.repayments.any{it.eventId in allocated&&!it.clearingApplied&&payments.any{e->e.id==it.eventId}}
    val cleared=row.outstanding.paidPrincipalMinor+row.outstanding.paidFeeMinor
    val overpaid=row.outstanding.knownTotalMinor?.let{it<0}==true
    FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YStatusTag(if(bill.confirmed)word("平台已确认","返済先が確定")else word("预测金额","予測額"),Modifier.testTag("$prefix-amount-status-${bill.id}"))
        YStatusTag(when {
            row.paidTowardEstimateMinor!=null->word("已付，等平台确认金额","支払済み・返済先の金額確定待ち")
            overpaid->word("多付，请核对","過払い・要確認")
            row.outstanding.settled->word("已结清","精算済み")
            pending->word("已付，欠款未减","支払済み・残債未反映")
            cleared>0->word("部分已付","一部支払済み")
            else->word("未付","未払い")
        },Modifier.testTag("$prefix-payment-status-${bill.id}"),warning=pending||overpaid||row.paidTowardEstimateMinor!=null)
    }
    if(row.outstanding.feeUnknown)YText(cashIssue("FEE_PENDING"),12,color=LocalYohaku.current.warm)
    val paid=cleared+(row.pendingTotalMinor?:0)
    if(payments.isNotEmpty()&&!row.outstanding.settled)RecordFacts(listOfNotNull(
        (word("已付","支払済み") to Money(currency,paid).display()).takeIf{paid!=0L&&row.paidTowardEstimateMinor==null&&row.pendingTotalMinor!=null},
        (word("仍需付","今後の支払") to listOf(row).cashLabel(currency)).takeIf{row.cashRequiredMinor!=0L}))
    payments.forEach{e->FinancialCompactRow(md(e.date),s.accountMoney(e).display(),"","$prefix-payment-${bill.id}-${e.id}"){onPayment(e)}}
    val payTag=if(prefix=="statement")"statement-repay-${bill.id}"else "finance-pay-bill-${bill.id}"
    val due=row.outstanding.totalMinor>0&&row.cashRequiredMinor!=0L
    @Composable fun record() {
        if(due)YButton(if(pending&&row.cashRequiredMinor==null)word("记录另一笔还款","別の返済を記録")else word("记录还款","返済を記録"),{onPay(bill.id)},Modifier.testTag(payTag),primary=true)
    }
    @Composable fun actions(content:@Composable ()->Unit)=if(docked)PageDock("finance-period-dock",content)else content()
    if(onRecalculate!=null) {
        actions{YButton(word("重新计算","再計算"),onRecalculate,Modifier.testTag("$prefix-recalculate-${bill.id}"),primary=true)}
        if(due)YLink(word("记录还款","返済を記録"),{onPay(bill.id)},Modifier.testTag(payTag))
    }else if(due)actions{record()}
}
