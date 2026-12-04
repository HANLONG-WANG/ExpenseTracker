package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialBillPayment(s:BookSnapshot,row:FinancialStatementRow,onPay:(String)->Unit,onPayment:(EventEntity)->Unit,prefix:String="statement") {
    val bill=row.bill
    val allocated=s.repaymentAllocations.filter{it.billId==bill.id}.map{it.eventId}.toSet()
    val payments=s.visibleEvents.filter{it.id in allocated}
    val pending=s.repayments.any{it.eventId in allocated&&!it.platformConfirmed&&payments.any{e->e.id==it.eventId}}
    val cleared=row.outstanding.paidPrincipalMinor+row.outstanding.paidFeeMinor
    YText(if(bill.confirmed)word("金额已确认","金額確定")else word("金额未确认 · 规则预测","金額未確定・条件による予測"),12,Modifier.testTag("$prefix-amount-status-${bill.id}"),color=LocalYohaku.current.muted)
    YText(when {
        row.paidTowardEstimateMinor!=null->listOf(row).cashLabel(Currency.valueOf(row.plan.currency))
        row.outstanding.knownTotalMinor?.let{it<0}==true->word("已付超过账单，请核对","請求額を超える支払・要確認")
        row.outstanding.settled->word("已结清","精算済み")
        pending&&row.cashRequiredMinor==0L->word("已付款，待平台确认","支払済み・返済先の確認待ち")
        pending&&row.pendingTotalMinor==null->word("已有付款，清偿待确认","支払記録あり・返済確定待ち")
        pending->word("部分付款 / 清偿待确认","一部支払・返済確定待ち")
        cleared>0->word("部分清偿","一部返済済み")
        else->word("未付款","未払い")
    },13,Modifier.testTag("$prefix-payment-status-${bill.id}"),color=LocalYohaku.current.accent)
    if(row.outstanding.feeUnknown)YText(cashIssue("FEE_PENDING"),12)
    if(pending&&row.paidTowardEstimateMinor==null) {
        val currency=Currency.valueOf(row.plan.currency)
        val unknown=word("未知，请先核对已有付款","不明・先に既存支払を確認")
        fun value(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
        YText(word("已付待确认：","支払済み・確認待ち：")+value(row.pendingTotalMinor)+word("；仍需付款：","・今後の支払：")+listOf(row).cashLabel(currency),11)
    }
    payments.forEach{e->YButton(word("查看付款","支払を見る")+" · "+e.date,{onPayment(e)},Modifier.testTag("$prefix-payment-${bill.id}-${e.id}"),inline=true)}
    if(row.outstanding.totalMinor>0&&row.cashRequiredMinor!=0L)YButton(
        if(pending&&row.cashRequiredMinor==null)word("核对后记录其他还款","確認して別の返済を記録")else word("记录还款","返済を記録"),
        {onPay(bill.id)},Modifier.testTag(if(prefix=="statement")"statement-repay-${bill.id}"else"finance-pay-bill-${bill.id}"),primary=true)
}

@Composable internal fun DebitCheckSheet(s:BookSnapshot,row:FinancialStatementRow,rows:List<FinancialStatementRow>,onClose:()->Unit,onRepay:(CheckedDebit)->Unit,onBillAmount:(String)->Unit,onRecord:(EventEntity)->Unit,onActual:(String)->Unit) {
    YSheet(word("扣了吗？","引き落とされた？"),onClose) {
        YText(row.plan.name,16)
        YText(word("原约定日 ${row.bill.date} 已过","${row.bill.date} の引落予定日は過ぎています"),12,color=LocalYohaku.current.warm)
        val group=s.repaymentGroups(rows.filter{it.bill.date==row.bill.date}).values.firstOrNull{items->items.any{it.bill.id==row.bill.id}}.orEmpty()
        val bank=s.accounts.firstOrNull{it.id==row.cashAccountId}
        val checked=bank?.takeIf{it.active && it.currency==row.plan.currency && group.isNotEmpty() && group.all{item->item.bill.confirmed}}
            ?.let{payer->group.map{it.cashRequiredMinor}.knownTotal()?.takeIf{it>0}?.let{sum->
                CheckedDebit(row.bill.id,row.bill.date,payer.id,Money(Currency.valueOf(payer.currency),sum))
            }}
        RecordFacts(listOf(
            word("本期应扣金额","当期の引落予定額") to listOf(row).cashLabel(Currency.valueOf(row.plan.currency)),
            word("扣款账户","引落口座") to (bank?.name?:word("尚未确定","未定"))
        ))
        if(group.size>1)RecordFacts(listOf(word("同笔扣款（${group.size} 期）","同じ引落（${group.size} 回分）") to group.cashLabel(Currency.valueOf(row.plan.currency))))
        row.cashIssue?.let{YText(cashIssue(it),12)}
        val ids=s.repaymentAllocations.filter{it.billId==row.bill.id}.map{it.eventId}.toSet()
        val payments=s.visibleEvents.filter{it.id in ids}
        if(payments.isEmpty()&&checked!=null)YText(word("请核对银行实扣日、金额及有无付款端费用。与上列金额和日期相符且没有付款端费用时，可按已确认的账单组成清偿。","銀行の出金日・金額・出金側手数料を確認してください。表示どおりの日付・金額で手数料がなければ、確定した請求内訳で返済できます。"),12)
        if(payments.isEmpty()&&checked!=null)YButton(word("按所示日期及金额扣款，无付款端费用","表示どおりに引落済み・出金側手数料なし"),{onClose();onRepay(checked)},primary=true)
        else payments.forEach{e->YButton(word("已扣，查看原付款","引落済み・元の支払を見る")+" · "+e.date,{onClose();onRecord(e)},primary=true)}
        if(payments.isEmpty())YButton(if(checked!=null)word("填写其他实际扣款","別の実出金を入力")else word("已扣，记录实际付款","引落済み・実支払を記録"),{onClose();onActual(row.bill.id)})
        YButton(word("金额不同，核对实数","金額が異なる・実額を確認"),{onClose();onBillAmount(row.bill.id)})
        YButton(word("还没扣，保留待办","まだ・確認待ちに残す"),onClose)
    }
}
