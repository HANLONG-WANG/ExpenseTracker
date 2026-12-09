package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.finance.FinanceMode
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.rowComponents
import com.yohaku.expensetracker.domain.reconcile.sourcePeriod

/** A whole-period total is never assigned to an individual purchase. */
internal data class StatementSingleBill(val input:KnownBillInput?,val missing:List<Pair<String,String>>)

internal fun StatementFile.singlePurchaseBill(row:StatementRow,account:AccountEntity,occurred:String):StatementSingleBill {
    val info=statement_info
    val parts=rowComponents(row)
    val purchase=parts.singleOrNull()?.takeIf{it.kind=="purchase"}
    val methods=(listOfNotNull(row.payment)+parts.mapNotNull{it.payment}).mapNotNull{it.method}.distinct()
    val currency=Currency.valueOf(account_currency)
    fun minor(m:FileMoney?)=m?.takeIf{it.currency==account_currency}?.let{Money.parse(it.amount,currency).minor}
    val shares=listOfNotNull(row.current_share,purchase?.amount)
    val amounts=shares.map(::minor).distinct()
    val singleHeader=rows.size==1 && singleBillEvidence()
    val amount=if(shares.isEmpty() && singleHeader)minor(info?.total)
        else amounts.singleOrNull()
    val missing=buildList {
        if(issues.isNotEmpty())add("原件疑点待核" to "原本の疑問点を要確認")
        if(info?.status!="confirmed")add("平台尚未明确账单已确定" to "請求確定の記載が必要")
        if(info?.payment_date==null)add("缺少实际扣款日期" to "引落日の記載が必要")
        if(info?.scope !in setOf("whole_period","single_installment"))add("缺少账单覆盖范围" to "請求対象の範囲が不明")
        if(methods!=listOf("single"))add("需核实本行的一次付方式" to "この明細の一括払いを要確認")
        if(info?.amount_basis=="remaining")add("需核实扣除还款前的应付金额" to "返済反映前の請求額を要確認")
        if(singleHeader && shares.isNotEmpty() && amount!=minor(info?.total))
            add("本行金额与单期合计不符" to "明細額とこの回の請求総額が不一致")
        if(parts.any{it.kind!="purchase"} || amount==null || amount<=0)
            add("缺少本行可归属的本期应付金额" to "この利用分に対応する当期請求額が不明")
        if(occurred<account.openingDate && account.openingMinor>0)
            add("消费早于期初，需核实是否已计入期初欠款" to "期首より前の利用です。期首債務との重複を要確認")
    }
    return StatementSingleBill(if(missing.isEmpty())KnownBillInput(requireNotNull(info?.payment_date),requireNotNull(amount),
        minor(info.principal).takeIf{singleHeader},minor(info.fees).takeIf{singleHeader}) else null,missing)
}

internal val EventEntity.ordinarySinglePurchase get()=kind=="EXPENSE" && cardPaymentMode=="SINGLE" &&
    cardPaymentChoice !in setOf("BONUS","DEFERRED")

internal suspend fun LedgerRepository.applySinglePurchaseBill(file:StatementFile,row:StatementRow,event:EventEntity):Boolean {
    if(!event.ordinarySinglePurchase || row.direction!="out")return false
    val state=financialReviewState(event.bookId)
    val account=state.ledger.accounts.single{it.id==event.accountId}
    if(account.type!="CREDIT" || account.id!=file.account_id)return false
    val input=file.singlePurchaseBill(row,account,event.date).input ?: return false
    val plan=state.finance.plans.singleOrNull{it.active && it.sourceEventId==event.id}
    if(plan!=null) {
        if(plan.origin!="CARD_ENTRY" || plan.mode!="SINGLE")return false
        val bill=state.finance.bills.singleOrNull{it.active && it.planId==plan.id} ?: return false
        if(bill.confirmed || state.finance.repaymentAllocations.any{it.billId==bill.id})return false
        val review=previewFinancialBillConfirmation(event.bookId,bill.id,input.copy(paymentAccountId=bill.paymentAccountId))
        check(commitFinancialBillConfirmation(review))
    }else if(!state.financialSourceOwned(event.id)){
        val month=file.sourcePeriod(row) ?: file.statement_info?.closing_date?.take(7)
        if(month!=null && event.cardBillingMonth!=month) {
            val original=state.ledger.visibleById.getValue(event.id)
            val updated=original.copy(cardBillingMonth=month,revision=Math.addExact(original.revision,1))
            val details=json.encodeToString(LedgerDetails.serializer(),state.ledger.entryDetails(event.id))
            dao.putEvent(updated)
            dao.putRevision(RevisionEntity(event.bookId,id(),event.id,updated.revision,clock.millis(),
                json.encodeToString(EventEntity.serializer(),original),json.encodeToString(EventEntity.serializer(),updated),details,details))
        }
        val payer=state.finance.rules.billingBase(account.id,event.date)?.definition()?.billing?.paymentAccountId
            ?.takeIf{id->state.ledger.accounts.any{it.id==id && it.active && !AccountType.valueOf(it.type).debt}}
        val review=previewManualFinancialPlan(event.bookId,ManualFinancialPlanInput(account.id,
            event.merchant.ifBlank{row.summary},FinanceMode.SINGLE,listOf(input.copy(paymentAccountId=payer)),sourceEventId=event.id))
        check(commitManualFinancialPlan(review)!=null)
    }else return false
    return true
}
