package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.finance.FinanceMode
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.rowComponents

/** A whole-period total is never assigned to an individual purchase. */
internal data class StatementSingleBill(val input:KnownBillInput?,val missing:List<Pair<String,String>>)

internal fun CountedStatement.singlePurchaseBill(row:StatementRow,account:AccountEntity,occurred:String):StatementSingleBill {
    val info=file.statement_info
    val parts=file.rowComponents(row)
    val purchase=parts.singleOrNull()?.takeIf{it.kind=="purchase"}
    val methods=(listOfNotNull(row.payment)+parts.mapNotNull{it.payment}).mapNotNull{it.method}.distinct()
    val currency=Currency.valueOf(file.account_currency)
    fun minor(m:FileMoney?)=m?.takeIf{it.currency==file.account_currency}?.let{Money.parse(it.amount,currency).minor}
    val shares=listOfNotNull(row.current_share,purchase?.amount)
    val amounts=shares.map(::minor).distinct()
    val singleHeader=rows.size==1 && file.singleBillEvidence()
    val amount=if(shares.isEmpty() && singleHeader)minor(info?.total)
        else amounts.singleOrNull()
    val missing=buildList {
        if(file.issues.isNotEmpty())add("官方明细疑点待核" to "公式明細の疑問点を要確認")
        val uncertainAmount=parts.any{it.kind!="purchase"} || amount==null || amount<=0
        if(info?.payment_date==null && uncertainAmount){
            add("官方明细没写清这笔在哪天扣款、本期扣多少。" to "公式明細では、この利用分の引落日と今回の引落額が分かりません。")
        }else {
            if(info?.status!="confirmed")add("账单还没写明是否已确定。" to "請求が確定したか不明です。")
            if(info?.payment_date==null)add("官方明细没写哪天扣款。" to "引落日の記載がありません。")
            if(info?.scope !in setOf("whole_period","single_installment"))add("看不出这是整期账单还是其中一笔。" to "期間全体の請求か、今回分だけかが不明です。")
            if(uncertainAmount)add("官方明细没写这笔本期要扣多少。" to "この利用分の今回の引落額が不明です。")
        }
        if(methods.isNotEmpty()&&methods!=listOf("single"))add("请核实官方明细的付款方式" to "公式明細の支払方法を確認してください")
        if(methods.isEmpty())add("官方明细没写付款方式，暂按一次付计算，请核实" to "公式明細に支払方法の記載がないため一括払いとして計算しています。ご確認ください")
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

internal suspend fun LedgerRepository.applySinglePurchaseBill(original:CountedStatement,row:StatementRow,source:EventEntity):Boolean {
    val file=original.file
    if(!source.ordinarySinglePurchase || row.direction!="out")return false
    var state=financialReviewState(source.bookId)
    val event=state.ledger.visibleById.getValue(source.id)
    val account=state.ledger.accounts.single{it.id==event.accountId}
    if(account.type!="CREDIT" || account.id!=file.account_id)return false
    val input=original.singlePurchaseBill(row,account,event.date).input ?: return false
    fun plan()=state.finance.plans.singleOrNull{it.active && it.sourceEventId==event.id}
    fun bill()=plan()?.let{p->state.finance.bills.singleOrNull{it.active && it.planId==p.id}}
    plan()?.let{p->
        val bill=bill() ?: return false
        if(p.origin!="CARD_ENTRY" || p.mode!="SINGLE" || bill.confirmed || state.finance.repaymentAllocations.any{it.billId==bill.id})return false
    }
    // Take the original's period first: a confirmed bill no longer moves.
    val month=file.statedClosingMonth(state.ledger.cardRules)
    if(month!=null && month!=event.cardBillingMonth) {
        val move=billingMonthMove(state,event.id,month) as? BillingMonthMove.Allowed ?: return false
        writeBillingMonthMove(state.ledger,move)
        state=financialReviewState(event.bookId)
    }
    val bill=bill()
    if(bill!=null) {
        val review=previewFinancialBillConfirmation(event.bookId,bill.id,input.copy(paymentAccountId=bill.paymentAccountId))
        check(commitFinancialBillConfirmation(review))
    }else if(!state.financialSourceOwned(event.id)){
        val payer=state.finance.billingRules.billingBase(account.id,event.date)?.definition()?.billing?.paymentAccountId
            ?.takeIf{id->state.ledger.accounts.any{it.id==id && it.active && !AccountType.valueOf(it.type).debt}}
        val review=previewManualFinancialPlan(event.bookId,ManualFinancialPlanInput(account.id,
            event.merchant.ifBlank{row.summary},FinanceMode.SINGLE,listOf(input.copy(paymentAccountId=payer)),sourceEventId=event.id))
        check(commitManualFinancialPlan(review)!=null)
    }else return false
    return true
}
