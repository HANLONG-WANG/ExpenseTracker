package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import java.lang.Math.addExact
import java.lang.Math.subtractExact

fun BookSnapshot.appliedRepaymentAllocations(excludeEventId:String?=null):List<FinancialRepaymentAllocationEntity> {
    val ids=repayments.filter{it.clearingApplied&&it.eventId!=excludeEventId&&it.eventId in visibleById}.map{it.eventId}.toSet()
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
/** Upper bound for new allocations that name this contract. For the balance to show, use [contractRemaining]. */
internal fun BookSnapshot.contractUnallocated(f:FinancialGraph,contract:DebtContractEntity,excludeEventId:String?=null):Long {
    val contractOf=f.allocationContracts()
    return appliedRepaymentAllocations(excludeEventId).filter{contractOf(it)==contract.id}.fold(contract.principalMinor){left,p->subtractExact(left,p.principalMinor!!)}
}

/** Principal still owed on a contract. Repayments of a common pool usually name no contract,
 * so their principal clears the pool's opening and borrowings oldest first. */
fun BookSnapshot.contractRemaining(f:FinancialGraph,contract:DebtContractEntity):Long =
    subtractExact(contractUnallocated(f,contract),f.poolOf(contract)?.let{poolContractRepayments(f,it)[contract.id]}?:0)

/** What would remain on [contract] once [planId] is linked to it: repayments already made on that plan's bills count from then on. */
fun BookSnapshot.contractRemainingLinked(f:FinancialGraph,contract:DebtContractEntity,planId:String):Long =
    contractRemaining(f.copy(contractPlans=f.contractPlans.filter{it.planId!=planId}+FinancialContractPlanEntity(contract.bookId,planId,contract.id)),contract)
internal fun contractLinkExcess(currency:String,minor:Long):String = Money(Currency.valueOf(currency),minor).display().let{
    "这份计划已还的本金比合同多 $it，请先核对还款或合同本金 / このプランの返済済み元金が契約より $it 多くなっています。返済または契約元金を先に確認してください"}

/** The account pool this contract's principal currently belongs to, directly or through a recorded merge. */
fun FinancialGraph.poolOf(contract:DebtContractEntity):FinancialPlanEntity? =
    plans.firstOrNull{it.active&&it.origin=="POOL"&&it.accountId==contract.accountId}?.takeIf{pool->
        contract.mode==pool.mode||poolArrangements(pool.id).any{
            kotlinx.serialization.json.Json.decodeFromString<FinancialArrangementBaseline>(it.baselineJson).contractId==contract.id
        }
    }

private class PoolPrincipal(val contractId:String?,val date:String,var left:Long) {
    fun take(minor:Long)=minOf(minor,left).also{left-=it}
}
private fun BookSnapshot.poolContractRepayments(f:FinancialGraph,pool:FinancialPlanEntity):Map<String,Long> {
    val input=pool.termsJson?.let{kotlinx.serialization.json.Json.decodeFromString<FinancialPredictionInput>(it)}?:return emptyMap()
    val definition=input.pool?:return emptyMap()
    val facts=currentPoolFacts(this,f,input,input.terms.agreementDate){null}
    val openings=contracts.filter{it.accountId==pool.accountId&&it.fundingEventId==null&&it.mode==pool.mode}
    val slots=mutableListOf(PoolPrincipal(null,facts.openingDate,(definition.openingMinor-openings.sumOf{it.principalMinor}).coerceAtLeast(0)))
    openings.sortedBy{it.date}.mapTo(slots){PoolPrincipal(it.id,facts.openingDate,it.principalMinor)}
    fun merged(id:String)=f.arrangements.firstOrNull{"arrangement:${it.id}"==id}?.let{
        kotlinx.serialization.json.Json.decodeFromString<FinancialArrangementBaseline>(it.baselineJson).contractId}
    facts.sources.filter{it.principalMinor>0}.sortedBy{it.date}.mapTo(slots){row->
        PoolPrincipal(merged(row.id)?:contracts.firstOrNull{it.fundingEventId==row.eventId}?.id,row.date,row.principalMinor)
    }
    // Amounts that name their target leave the queue first; the rest is only an attribution.
    fun target(contractId:String,minor:Long)=slots.filter{it.contractId==contractId}.fold(minor){left,slot->left-slot.take(left)}
    var freed=facts.sources.filter{it.principalMinor<0}.sumOf{row->
        val source=settlements.firstOrNull{it.eventId==row.eventId}?.originalEventId?:row.eventId
        val contract=merged(row.id)?:contracts.firstOrNull{it.fundingEventId==source}?.id
        if(contract==null)-row.principalMinor else target(contract,-row.principalMinor)
    }
    for(slot in slots)freed-=if(slot.contractId==null)slot.take(freed)else 0
    val contractOf=f.allocationContracts()
    facts.payments.forEach{p->p.allocations.forEach{a->contractOf(a)?.let{target(it,a.principalMinor?:0)}}}
    val exclusive=poolHoldsAllDebt(f,pool.accountId,pool.mode,definition.openingMinor)
    val repaid=mutableMapOf<String,Long>()
    for(p in facts.payments.sortedWith(compareBy({it.date},{it.eventId}))) {
        val declared=p.explicitMinor?:if(exclusive)p.unallocatedMinor else 0
        var left=p.allocations.filter{contractOf(it)==null}.fold(declared){n,a->addExact(n,a.principalMinor?:0)}
        for(slot in slots.filter{it.date<=p.date}) {
            val used=slot.take(left);left-=used
            if(used>0)slot.contractId?.let{repaid[it]=addExact(repaid[it]?:0,used)}
        }
    }
    return repaid
}

/** With nothing outside the pool, an unallocated repayment has only one place to go. */
fun BookSnapshot.poolHoldsAllDebt(f:FinancialGraph,accountId:String,mode:String,openingMinor:Long):Boolean {
    val pools=f.plans.filter{it.active&&it.origin=="POOL"&&it.accountId==accountId}.map{it.id}
    val merged=pools.flatMap{f.poolArrangements(it)}.map{it.originalPlanId}.toSet()
    return accounts.first{it.id==accountId}.openingMinor==openingMinor&&
        f.plans.none{it.accountId==accountId&&it.mode!=mode&&it.active&&it.id !in merged}&&
        contracts.none{c->c.accountId==accountId&&c.mode!=mode&&f.poolOf(c)==null}&&
        storedPostings.none{p->p.accountId==accountId&&p.deltaMinor>0&&visibleById[p.eventId]!=null&&
            poolMode(this,f,accountId,p.eventId)!=mode&&contracts.none{it.fundingEventId==p.eventId}}
}
/** Before the dedicated repayment table, a confirmed debt posting was the only clearing fact. */
private fun BookSnapshot.legacyPrincipalPostings(accountId:String):List<PostingEntity> {
    val dedicated=repayments.map{it.eventId}.toSet()
    return postings.filter{it.accountId==accountId && it.deltaMinor<0 && it.eventId !in dedicated &&
        visibleById[it.eventId]?.kind=="REPAYMENT"}
}
private fun FinancialGraph.contractForPlan(plan:FinancialPlanEntity):String? = contractPlans.firstOrNull{it.planId==plan.id}?.contractId
    ?:plan.sourceEventId?.let{source->contracts.firstOrNull{it.fundingEventId==source}?.id}
fun FinancialGraph.contractForBill(bill:FinancialBillEntity):String? = plans.firstOrNull{it.id==bill.planId}?.let(::contractForPlan)

/** The contract an allocation repays: the one it names, else the one its bill's plan belongs to now. A plan may be linked
 * after it was repaid, so anything that adds repayments up by contract asks here instead of reading contractId. */
internal fun FinancialGraph.allocationContracts():(FinancialRepaymentAllocationEntity)->String? {
    val byPlan=plans.associate{it.id to contractForPlan(it)}
    val byBill=bills.associate{it.id to byPlan[it.planId]}
    return {it.contractId?:byBill[it.billId]}
}

fun BookSnapshot.planRepaymentAllocations(plan:FinancialPlanEntity,finance:FinancialGraph):List<FinancialRepaymentAllocationEntity> {
    val billIds=finance.bills.filter{it.planId==plan.id}.map{it.id}.toSet()
    val contractId=finance.contractForPlan(plan)
    return appliedRepaymentAllocations().filter{it.billId in billIds||it.billId==null&&contractId!=null&&it.contractId==contractId}
}

/** Cleared principal that neither names a bill or contract nor was declared as the pool's, by payment.
 * A declaration holds while that payment itself is unchanged, whatever else makes the pool's forecast stale. */
internal fun BookSnapshot.unallocatedPrincipalByPayment(finance:FinancialGraph,accountId:String):Map<String,Long> {
    val declared=finance.plans.filter{it.active&&it.origin=="POOL"&&it.accountId==accountId}.mapNotNull(::poolInput)
    val legacy=legacyPrincipalPostings(accountId).groupBy{it.eventId}
    val dates=repayments.filter{it.clearingApplied&&it.debtAccountId==accountId&&visibleById[it.eventId]!=null}.associate{it.eventId to it.clearingDate}+
        legacy.mapValues{(_,rows)->rows.maxOf{it.date}}
    return dates.mapNotNull{(id,date)->
        val principal=repayments.firstOrNull{it.eventId==id}?.principalMinor?:legacy[id].orEmpty().fold(0L){n,p->subtractExact(n,p.deltaMinor)}
        val free=subtractExact(principal,repaymentAllocations.filter{it.eventId==id}.fold(0L){n,a->addExact(n,a.principalMinor!!)})
        val share=declared.sumOf{pool->
            val fact=pool.facts?.payments?.firstOrNull{it.eventId==id}
            if(fact!=null&&fact.date==date&&fact.principalMinor==principal&&fact.unallocatedMinor==free)pool.unallocatedShares[id]?:0 else 0
        }
        (id to subtractExact(free,share)).takeIf{it.second!=0L}
    }.toMap()
}
fun BookSnapshot.repaymentPrincipalNeedingAllocation(finance:FinancialGraph,accountId:String):Long =
    unallocatedPrincipalByPayment(finance,accountId).values.sum()
