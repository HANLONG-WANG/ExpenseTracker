package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import java.lang.Math.addExact
import java.lang.Math.subtractExact

fun BookSnapshot.appliedRepaymentAllocations(excludeEventId:String?=null):List<FinancialRepaymentAllocationEntity> {
    val ids=repayments.filter{it.clearingApplied&&it.eventId!=excludeEventId&&visibleEvents.any{e->e.id==it.eventId}}.map{it.eventId}.toSet()
    return repaymentAllocations.filter{it.eventId in ids}
}
data class FinancialBillOutstanding(val bill:FinancialBillEntity,val principalMinor:Long?,val feeMinor:Long?,val totalMinor:Long,val paidPrincipalMinor:Long,val paidFeeMinor:Long,val paidPlatformFeeMinor:Long,val feeUnknown:Boolean=bill.hasUnknownPredictedFee()) {
    val knownTotalMinor:Long?=totalMinor.takeUnless{feeUnknown}
    val hasUnpaidObligation:Boolean get()=knownTotalMinor?.let{it>0}?:true
    val settled:Boolean get()=!hasUnpaidObligation
}
fun BookSnapshot.billOutstanding(bill:FinancialBillEntity,excludeEventId:String?=null,feeUnknown:Boolean=bill.hasUnknownPredictedFee()):FinancialBillOutstanding {
    val payments=appliedRepaymentAllocations(excludeEventId).filter{it.billId==bill.id}
    val principal=payments.fold(0L){sum,p->addExact(sum,p.principalMinor!!)}
    val fee=payments.fold(0L){sum,p->addExact(sum,addExact(p.interestMinor!!,p.feeMinor!!))}
    val adjustments=billAdjustments.filter{it.billId==bill.id}
    val moved=adjustments.fold(0L){sum,a->addExact(sum,a.principalMinor)}
    val cancelled=adjustments.fold(0L){sum,a->addExact(sum,a.feeMinor)}
    val finalFee=payments.firstNotNullOfOrNull{it.finalBillFeeMinor}
    val remainingPrincipal=bill.principalMinor?.let{subtractExact(subtractExact(it,principal),moved)}
    val remainingFee=finalFee?.let{subtractExact(it,fee)}
        ?:bill.feeMinor?.takeUnless{feeUnknown}?.let{subtractExact(subtractExact(it,fee),cancelled)}
    val total=if(finalFee!=null)addExact(requireNotNull(remainingPrincipal),requireNotNull(remainingFee))
        else subtractExact(bill.totalMinor,addExact(addExact(principal,fee),addExact(moved,cancelled)))
    return FinancialBillOutstanding(bill,remainingPrincipal,remainingFee,total,principal,fee,payments.sumOf{it.feeMinor!!},feeUnknown&&finalFee==null)
}
fun BookSnapshot.contractRemaining(contract:DebtContractEntity,excludeEventId:String?=null):Long =
    appliedRepaymentAllocations(excludeEventId).filter{it.contractId==contract.id}.fold(contract.principalMinor){left,p->subtractExact(left,p.principalMinor!!)}
/** Before the dedicated repayment table, a confirmed debt posting was the only clearing fact. */
private fun BookSnapshot.legacyPrincipalPostings(accountId:String):List<PostingEntity> {
    val dedicated=repayments.map{it.eventId}.toSet()
    return postings.filter{it.accountId==accountId && it.deltaMinor<0 && it.eventId !in dedicated &&
        visibleById[it.eventId]?.kind=="REPAYMENT"}
}
fun BookSnapshot.unallocatedRepaymentPrincipal(accountId:String):Long {
    val legacy=legacyPrincipalPostings(accountId).fold(0L){n,p->subtractExact(n,p.deltaMinor)}
    return repayments.filter{it.clearingApplied&&it.debtAccountId==accountId&&visibleEvents.any{e->e.id==it.eventId}}.fold(legacy){sum,p->
        val allocated=repaymentAllocations.filter{it.eventId==p.eventId}.fold(0L){n,a->addExact(n,a.principalMinor!!)}
        addExact(sum,subtractExact(p.principalMinor!!,allocated))
    }
}
fun FinancialGraph.contractForBill(bill:FinancialBillEntity):String? = contractPlans.firstOrNull{it.planId==bill.planId}?.contractId
    ?:plans.firstOrNull{it.id==bill.planId}?.sourceEventId?.let{source->contracts.firstOrNull{it.fundingEventId==source}?.id}

fun BookSnapshot.planRepaymentAllocations(plan:FinancialPlanEntity,finance:FinancialGraph):List<FinancialRepaymentAllocationEntity> {
    val billIds=finance.bills.filter{it.planId==plan.id}.map{it.id}.toSet()
    val contractId=finance.contractPlans.firstOrNull{it.planId==plan.id}?.contractId
        ?:plan.sourceEventId?.let{id->contracts.firstOrNull{it.fundingEventId==id}?.id}
    return appliedRepaymentAllocations().filter{it.billId in billIds||it.billId==null&&contractId!=null&&it.contractId==contractId}
}

/** Display/action amount only. Callers supply staleness from financialPredictionStale,
 * which includes poolFacts' repaymentShare validation; raw shares remain available to editors. */
fun BookSnapshot.repaymentPrincipalNeedingAllocation(finance:FinancialGraph,accountId:String,stalePlanIds:Set<String>):Long {
    val repayments=repayments.filter{it.clearingApplied&&it.debtAccountId==accountId&&visibleEvents.any{e->e.id==it.eventId}}.map{it.eventId}.toSet()
    val applied=repayments+legacyPrincipalPostings(accountId).map{it.eventId}
    val assigned=finance.plans.filter{it.active&&it.origin=="POOL"&&it.accountId==accountId&&it.id !in stalePlanIds}
        .mapNotNull{poolInput(it)?.takeIf{pool->pool.facts!=null&&pool.facts.issues.isEmpty()}}
        .flatMap{it.unallocatedShares.entries}.filter{it.key in applied}.fold(0L){sum,share->addExact(sum,share.value)}
    return subtractExact(unallocatedRepaymentPrincipal(accountId),assigned)
}
