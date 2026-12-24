package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.json.Json
import java.lang.Math.addExact
import java.lang.Math.subtractExact

/** One bill cleared by paying the whole pool off. Its predicted charge gives way to the charge actually paid. */
internal data class PoolSettlementBill(val billId:String,val principalMinor:Long,val interestMinor:Long,val feeMinor:Long,val dueMinor:Long?) {
    val replacesCharge:Boolean get()=addExact(interestMinor,feeMinor)!=dueMinor
}
internal data class PoolSettlement(val principalMinor:Long,private val bills:List<Pair<FinancialStatementRow,RepaymentSuggestion>>) {
    /** Earlier bills keep their own charge; the period in progress takes whatever else the platform collected. */
    fun split(interest:Long,fee:Long):List<PoolSettlementBill> {
        var interestLeft=interest;var feeLeft=fee
        return bills.mapIndexedNotNull{index,(row,due)->
            val last=index==bills.lastIndex
            val i=if(last)interestLeft else minOf(interestLeft,due.interest?:0)
            val f=if(last)feeLeft else minOf(feeLeft,due.fee?:0)
            interestLeft-=i;feeLeft-=f
            PoolSettlementBill(row.bill.id,row.outstanding.principalMinor!!,i,f,row.outstanding.feeMinor).takeIf{it.principalMinor+i+f>0}
        }
    }
}

private fun poolRemaining(definition:FinancialPoolInput,facts:FinancialPoolFacts):Long =
    addExact(definition.openingMinor,facts.sources.sumOf{it.principalMinor})-
        facts.payments.sumOf{p->p.allocations.sumOf{it.principalMinor?:0}+(p.explicitMinor?:0)}

/** What a settlement on [date] has to cover. [rows] must already leave out the payment being edited.
 * Null when the pool's principal is not fully known, so nothing is filled in on a guess. */
internal fun BookSnapshot.poolSettlement(f:FinancialGraph,accountId:String,rows:List<FinancialStatementRow>,date:String):PoolSettlement? {
    val pool=f.plans.firstOrNull{it.active&&it.origin=="POOL"&&it.accountId==accountId}?:return null
    val input=pool.termsJson?.let{Json.decodeFromString<FinancialPredictionInput>(it)}?:return null
    val definition=input.pool?.takeUnless{it.minimumPaymentOnly}?:return null
    val facts=currentPoolFacts(this,f,input,date){null}
    if(facts.issues.any{it !in setOf("pool.mergeFeeConfirmation","pool.paymentAccount")})return null
    val principal=poolRemaining(definition,facts).takeIf{it>0}?:return null
    val owed=rows.filter{it.plan.origin in setOf("POOL","POOL_RETAINED")&&it.plan.mode==pool.mode&&it.outstanding.hasUnpaidObligation}.sortedBy{it.bill.date}
    fun covers(row:FinancialStatementRow)=(row.bill.basisJson?.let{Json.decodeFromString<FinancialCalculationBasis>(it).end}?:row.bill.date)>=date
    val current=owed.indexOfFirst(::covers)
    val bills=if(current<0)owed else owed.take(current+1)
    if(bills.any{it.outstanding.principalMinor==null}||bills.sumOf{it.outstanding.principalMinor!!}>principal)return null
    return PoolSettlement(principal,bills.map{it to repaymentSuggestion(it,false)})
}

/** Principal of a settlement that names no bill clears the rest of the pool, if it is exactly that rest. */
internal fun FinancialPredictionInput.withSettlementShare(s:BookSnapshot,f:FinancialGraph,eventId:String,asOf:String):FinancialPredictionInput {
    val definition=pool?:return this
    val payment=s.repayments.firstOrNull{it.eventId==eventId&&it.clearingApplied&&it.debtAccountId==accountId}?:return this
    if(payment.paymentType!=RepaymentType.SETTLEMENT.name)return this
    val free=subtractExact(payment.principalMinor?:return this,s.repaymentAllocations.filter{it.eventId==eventId}.sumOf{it.principalMinor?:0})
    val open=copy(pool=definition.copy(unallocatedShares=definition.unallocatedShares-eventId,
        facts=definition.facts?.let{it.copy(payments=it.payments.filterNot{p->p.eventId==eventId})}))
    if(free==0L)return if(eventId in definition.unallocatedShares)open else this
    val rest=requireNotNull(open.pool)
    if(poolRemaining(rest,currentPoolFacts(s,f,open,asOf){null})!=free)return this
    return open.copy(pool=rest.copy(unallocatedShares=rest.unallocatedShares+(eventId to free)))
}
