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
        val uncertainAmount=parts.any{it.kind!="purchase"} || amount==null || amount<=0
        if(info?.payment_date==null && uncertainAmount){
            add("原件没写清这笔在哪天扣款、本期扣多少。" to "明細では、この利用分の引落日と今回の引落額が分かりません。")
        }else {
            if(info?.status!="confirmed")add("账单还没写明是否已确定。" to "請求が確定したか不明です。")
            if(info?.payment_date==null)add("原件没写哪天扣款。" to "引落日の記載がありません。")
            if(info?.scope !in setOf("whole_period","single_installment"))add("看不出这是整期账单还是其中一笔。" to "期間全体の請求か、今回分だけかが不明です。")
            if(uncertainAmount)add("原件没写这笔本期要扣多少。" to "この利用分の今回の引落額が不明です。")
        }
        if(methods.isNotEmpty()&&methods!=listOf("single"))add("请核实原件的付款方式" to "原本の支払方法を確認してください")
        if(methods.isEmpty())add("原件没写付款方式，暂按一次付计算，请核实" to "原本に支払方法の記載がないため一括払いとして計算しています。ご確認ください")
        if(info?.amount_basis=="remaining")add("需核实扣除还款前的应付金额" to "返済反映前の請求額を要確認")
        if(singleHeader && shares.isNotEmpty() && amount!=minor(info?.total))
            add("本行金额与单期合计不符" to "明細額とこの回の請求総額が不一致")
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
