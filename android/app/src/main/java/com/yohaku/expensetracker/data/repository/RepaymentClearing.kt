package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.serialization.json.Json

/** Suggestions describe saved obligations, never platform receipt or payment-side fees. Interest and fee are null when the bill's charge is unknown. */
internal data class RepaymentSuggestion(val paid:Long?,val principal:Long?,val interest:Long?,val fee:Long?) {
    val split:Boolean get()=interest!=null&&fee!=null
    fun differsFromPaid(value:String,currency:Currency):Boolean = paid!=null &&
        value.trim().toBigDecimalOrNull()?.let{it.compareTo(Money(currency,paid).decimal)!=0}==true
}
internal fun RepaymentSuggestion.contractSplit(credited:Long,order:AllocationOrder):RepaymentSuggestion? {
    val p=principal?:return null
    val i=interest?:return null
    val f=fee?:return null
    if(credited !in 1..Math.addExact(p,Math.addExact(i,f)))return null
    val principalPart=if(order==AllocationOrder.PRINCIPAL_FIRST)minOf(p,credited) else (credited-i-f).coerceAtLeast(0)
    val charges=credited-principalPart
    // The contract specifies principal vs charges, but may not prioritize interest vs a platform fee.
    val feePart=when{charges==i+f->f;f==0L||charges==0L->0L;i==0L->charges;else->null}
    return RepaymentSuggestion(credited,principalPart,feePart?.let{charges-it},feePart)
}
internal fun repaymentSuggestion(row:FinancialStatementRow,stale:Boolean):RepaymentSuggestion {
    if(stale&&!row.bill.confirmed)return RepaymentSuggestion(null,null,null,null)
    val paid=row.cashRequiredMinor?.takeIf{it>0}
    val principal=row.outstanding.principalMinor?.let{p->row.pendingPrincipalMinor?.let{p-it}}?.takeIf{it>=0}
    if(row.outstanding.feeUnknown)return RepaymentSuggestion(null,principal,null,null)
    val charges=row.outstanding.feeMinor?.let{f->row.pendingFeeMinor?.let{f-it}}?.takeIf{it>=0}
    // The charge is interest unless a calculation lists an additional fee; interest and fee are summed everywhere downstream.
    val basis=row.bill.basisJson?.let{Json.decodeFromString<FinancialCalculationBasis>(it)}
    val fee=charges?.let{remaining->
        row.pendingPlatformFeeMinor?.let{pending->
            val additional=(basis?.additionalFeeMinor?:0L)-row.outstanding.paidPlatformFeeMinor-pending
            val adjusted=row.bill.feeMinor?.minus(row.outstanding.paidFeeMinor)!=row.outstanding.feeMinor
            when {
                remaining==0L->0L
                basis?.additionalFeeUnknown==true||adjusted&&additional>0->null
                else->additional.takeIf{it in 0L..remaining}
            }
        }
    }
    return RepaymentSuggestion(paid,principal,fee?.let{charges!!-it},fee)
}

internal fun BookSnapshot.repaymentDebitCandidates(source:String?,date:String,paid:Money):List<EventEntity> =
    postings.filter{it.accountId==source && it.date==date && it.currency==paid.currency.name && it.deltaMinor== -paid.minor}
        .mapNotNull{visibleById[it.eventId]}.filter{it.kind in setOf("EXPENSE","REPAYMENT")}.distinctBy{it.id}

internal data class RepaymentClearing(val input:FinancialRepaymentInput,val source:ClearingSource,val missing:String?=null)

/** Targets without a supplied split use the current bill, excluding this payment's own allocations. */
internal fun deriveRepaymentClearing(input:FinancialRepaymentInput,debt:Currency,
    suggestions:Map<String,Pair<RepaymentSuggestion,AllocationOrder?>>):RepaymentClearing {
    fun cash(reason:String)=RepaymentClearing(input,ClearingSource.NONE,reason)
    val same=input.paid.currency==debt
    if(input.cashOnly)return cash("仅记录实扣 / 実出金のみ記録")
    if(!same && !input.platformConfirmed && (input.explainedInSource==null || input.paymentEvidence.isNullOrBlank()))
        return cash("请补充债务币种的组成和实际折算凭据 / 債務通貨の内訳と実際の換算根拠を入力してください")
    if(!same && !input.platformConfirmed && input.explainedInSource!!.minor>input.paid.minor-(input.sourceFee?.minor?:0))
        return cash("实际折合金额超过银行扣款 / 換算額が実出金額を超えています")
    val bound=if(same)input.paid.minor-(input.sourceFee?.minor?:0) else input.received?.minor
    val explicit=input.allocations.filter{a->listOf(a.principalMinor,a.interestMinor,a.feeMinor).all{it!=null}}
    fun RepaymentAllocationInput.total()=Math.addExact(principalMinor!!,Math.addExact(interestMinor!!,feeMinor!!))
    val unassigned=input.allocations.filter{it !in explicit && it.credited==null}
    val reserved=input.allocations.filter{it !in explicit}.sumOf{it.credited?.minor?:0}
    val available=bound?.minus(explicit.sumOf{it.total()})?.minus(reserved)
    val suggestionsTotal=unassigned.map{suggestions[it.billId]?.first?.paid}.knownTotal()
    val allocations=input.allocations.map{row->
        if(row in explicit)return@map row
        if(listOf(row.principalMinor,row.interestMinor,row.feeMinor).any{it!=null})
            return cash("请补齐目标的清偿组成 / 充当先の内訳を補ってください")
        val (proposal,order)=suggestions[row.billId]?:return cash("请补充账单或合同的本金与息费 / 請求・契約の元金と利息・手数料を入力してください")
        val due=proposal.paid
        val total=listOf(proposal.principal,proposal.interest,proposal.fee).knownTotal()
        if(!same || due==null || total!=due)
            return cash("本期组成或折算依据不足 / 当期の内訳または換算根拠が不足しています")
        val credit=row.credited?.minor?:when {
            available!=null && suggestionsTotal!=null && available>=suggestionsTotal->due
            unassigned.size==1 && available!=null->minOf(available,due)
            else->return cash("请指定这部分付款的归属，或只关联本期 / この支払分の充当先を指定するか、期間のみに関連付けてください")
        }
        val split=when {
            credit==due->proposal
            order!=null || proposal.interest==0L&&proposal.fee==0L || proposal.principal==0L->
                proposal.contractSplit(credit,order?:AllocationOrder.PRINCIPAL_FIRST)
            else->null
        }?:return cash("请补充部分付款的本金与息费分配 / 一部支払の元金・利息・手数料の充当額を入力してください")
        if(!split.split)return cash("请区分利息和手续费 / 利息と手数料の内訳を入力してください")
        row.copy(principalMinor=split.principal,interestMinor=split.interest,feeMinor=split.fee)
    }
    fun component(value:Money?,get:(RepaymentAllocationInput)->Long?)=value?:allocations.takeIf{it.isNotEmpty()}?.map(get)?.knownTotal()?.let{Money(debt,it)}
    val p=component(input.principal){it.principalMinor}
    val i=component(input.interest){it.interestMinor}
    val f=component(input.fee){it.feeMinor}
    if(p==null||i==null||f==null)return cash("请补充本金、利息及费用 / 元金・利息・手数料を入力してください")
    val total=Math.addExact(p.minor,Math.addExact(i.minor,f.minor))
    if(!input.platformConfirmed && (total<=0 || bound!=null&&total>bound || input.received?.minor?.let{it!=total}==true))
        return cash("实扣、实收和组成需要核对 / 実出金・受取額と内訳を確認してください")
    val normalized=input.copy(received=input.received?:Money(debt,total),principal=p,interest=i,fee=f,allocations=allocations,
        clearingDate=input.clearingDate?:input.date)
    return RepaymentClearing(normalized,if(input.platformConfirmed)ClearingSource.PLATFORM else ClearingSource.DERIVED)
}

/** A contract without a named bill can identify its single scheduled debit on this date. */
internal fun FinancialReviewState.contractDebitTargets(input:FinancialRepaymentInput):FinancialRepaymentInput {
    if(input.cashOnly || input.allocations.none{it.contractId!=null && it.billId==null && it.principalMinor==null})return input
    return input.copy(allocations=input.allocations.map{row->
        if(row.contractId==null || row.billId!=null || row.principalMinor!=null)return@map row
        val bill=finance.bills.singleOrNull{it.active && it.date==input.date && finance.contractForBill(it)==row.contractId &&
            finance.plans.any{plan->plan.id==it.planId && plan.active && plan.accountId==input.debtAccountId}}
        if(bill==null)row else row.copy(billId=bill.id)
    })
}

internal fun FinancialReviewState.repaymentSuggestions(input:FinancialRepaymentInput,today:String):Map<String,Pair<RepaymentSuggestion,AllocationOrder?>> {
    val ids=input.allocations.filter{it.principalMinor==null||it.interestMinor==null||it.feeMinor==null}.mapNotNull{it.billId}.toSet()
    if(ids.isEmpty())return emptyMap()
    val s=if(input.eventId==null)ledger else ledger.copy(repayments=ledger.repayments.filterNot{it.eventId==input.eventId},
        repaymentAllocations=ledger.repaymentAllocations.filterNot{it.eventId==input.eventId})
    val graph=finance.copy(repayments=s.repayments,repaymentAllocations=s.repaymentAllocations)
    val planIds=graph.bills.filter{it.id in ids}.map{it.planId}.toSet()
    val plans=graph.plans.filter{it.id in planIds&&it.accountId==input.debtAccountId}
    val stale=plans.filter{predictionEvidenceIssue(ledger,finance,it,includeConfirmation=true)!=null}.map{it.id}.toSet()
    return s.statementRows(graph,plans,stale,today).filter{it.bill.id in ids}.associate{row->
        val rule=graph.rules.find{it.id==row.bill.ruleVersionId}?.definition()
        row.bill.id to (repaymentSuggestion(row,row.plan.id in stale) to (rule?.revolving?.allocation?:rule?.allocation))
    }
}

/** Use the same remaining cash obligation as the forecast. Surplus stays on the original debit. */
internal fun FinancialReviewState.periodCredit(input:FinancialRepaymentInput,today:java.time.LocalDate):Long? {
    val date=input.periodPaymentDate?:return null
    val debt=ledger.accounts.first{it.id==input.debtAccountId}
    require(debt.currency==input.paid.currency.name && input.allocations.all{it.principalMinor!=null && it.interestMinor!=null && it.feeMinor!=null})
    val book=if(input.eventId==null)ledger else ledger.copy(repayments=ledger.repayments.filterNot{it.eventId==input.eventId},
        repaymentAllocations=ledger.repaymentAllocations.filterNot{it.eventId==input.eventId})
    val graph=finance.copy(repayments=book.repayments,repaymentAllocations=book.repaymentAllocations)
    val stale=graph.plans.filter{it.accountId==debt.id && predictionEvidenceIssue(book,graph,it,true)!=null}.map{it.id}.toSet()
    val timeline=book.cashTimeline(graph,today,maxOf(today,java.time.LocalDate.parse(date)),stale)
    val targets=timeline.steps.map{it.item}.filter{item->
        item.scheduledDate==date && item.accountId==input.sourceAccountId && item.sourceId==debt.id &&
            (if(input.requestId==null)item.kind in setOf("BILL","BILL_GROUP") else item.id=="request:"+input.requestId)
    }
    require(targets.isNotEmpty()){"请核对本期扣款日与付款账户 / 今回の引落日と口座を確認してください"}
    val assigned=input.allocations.sumOf{it.principalMinor!!+it.interestMinor!!+it.feeMinor!!}
    val available=input.paid.minor-(input.sourceFee?.minor?:0)-assigned
    require(available>0){"本次实扣已全部分配 / 実出金の全額がすでに充当されています"}
    val due=targets.map{it.amountMinor}.knownTotal()
    return if(due==null)available else minOf(available,(due-assigned).coerceAtLeast(0))
}
