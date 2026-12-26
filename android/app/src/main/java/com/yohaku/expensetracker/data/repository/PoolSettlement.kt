package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.lang.Math.addExact
import java.lang.Math.subtractExact

/** One bill cleared by paying the whole pool off. Its predicted charge gives way to the charge actually paid. */
internal data class PoolSettlementBill(val billId:String,val principalMinor:Long,val interestMinor:Long,val feeMinor:Long,val dueMinor:Long?) {
    val replacesCharge:Boolean get()=addExact(interestMinor,feeMinor)!=dueMinor
}
internal data class PoolSettlement(val principalMinor:Long,private val bills:List<Pair<FinancialStatementRow,RepaymentSuggestion>>) {
    fun includes(billId:String?)=bills.any{it.first.bill.id==billId}
    /** Earlier bills keep their own charge; the period in progress takes whatever else the platform collected. */
    fun split(interest:Long,fee:Long):List<PoolSettlementBill> {
        // A later draw can raise the forecast above the balance on the payoff date. Keep that principal
        // in the pool without marking an oversized period as paid or changing its charges.
        if(bills.sumOf{it.first.outstanding.principalMinor!!}>principalMinor)return emptyList()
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

private fun FinancialPredictionInput.withoutShare(eventId:String):FinancialPredictionInput {
    val definition=pool?:return this
    return copy(pool=definition.copy(unallocatedShares=definition.unallocatedShares-eventId,
        facts=definition.facts?.let{it.copy(payments=it.payments.filterNot{p->p.eventId==eventId})}))
}

/** The prior clearing must disappear as a unit. Keeping the event and postings would turn it into a legacy repayment. */
internal fun BookSnapshot.withoutRepayment(f:FinancialGraph,eventId:String?):Pair<BookSnapshot,FinancialGraph> {
    if(eventId==null||visibleById[eventId]?.kind!="REPAYMENT")return this to f
    val book=copy(events=events.filterNot{it.id==eventId},postings=postings.filterNot{it.eventId==eventId},
        storedPostings=storedPostings.filterNot{it.eventId==eventId},settlements=settlements.filterNot{it.eventId==eventId},
        expenseComponents=expenseComponents.filterNot{it.eventId==eventId},repayments=repayments.filterNot{it.eventId==eventId},
        repaymentAllocations=repaymentAllocations.filterNot{it.eventId==eventId})
    val plans=f.plans.map{plan->
        if(!plan.active||plan.origin!="POOL"||plan.termsJson==null)return@map plan
        val input=Json.decodeFromString<FinancialPredictionInput>(plan.termsJson)
        val open=input.withoutShare(eventId)
        if(open==input)plan else plan.copy(termsJson=Json.encodeToString(open))
    }
    return book to f.copy(plans=plans,repayments=book.repayments,repaymentAllocations=book.repaymentAllocations)
}

private fun FinancialPredictionInput.remainingAt(s:BookSnapshot,f:FinancialGraph,date:String,targets:PoolTargets=PoolTargets(s,f,accountId,mode.name)):Long? {
    val definition=pool?:return null
    val account=s.accounts.first{it.id==accountId}
    if(date<account.openingDate||poolOpeningChanged(account))return null
    val facts=poolPrincipalFacts(s,f,this,targets,date,through=date){null}
    if(facts.issues.isNotEmpty())return null
    return subtractExact(addExact(definition.openingMinor,facts.sources.sumOf{it.principalMinor}),
        facts.payments.sumOf{p->p.allocations.sumOf{it.principalMinor!!}+(p.explicitMinor?:0)})
}

/** What a settlement on [date] has to cover. [rows] must already leave out the payment being edited.
 * Null when the pool's principal is not fully known, so nothing is filled in on a guess. */
internal fun BookSnapshot.poolSettlement(f:FinancialGraph,accountId:String,rows:List<FinancialStatementRow>,date:String):PoolSettlement? {
    val pool=f.plans.firstOrNull{it.active&&it.origin=="POOL"&&it.accountId==accountId}?:return null
    val input=pool.termsJson?.let{Json.decodeFromString<FinancialPredictionInput>(it)}?:return null
    if(input.pool?.minimumPaymentOnly!=false)return null
    val principal=input.remainingAt(this,f,date)?.takeIf{it>0}?:return null
    val owed=rows.filter{it.plan.origin in setOf("POOL","POOL_RETAINED")&&it.plan.mode==pool.mode&&it.outstanding.hasUnpaidObligation}.sortedBy{it.bill.date}
    fun covers(row:FinancialStatementRow)=(row.bill.basisJson?.let{Json.decodeFromString<FinancialCalculationBasis>(it).end}?:row.bill.date)>=date
    val current=owed.indexOfFirst(::covers)
    val bills=if(current<0)owed else owed.take(current+1)
    if(bills.any{it.outstanding.principalMinor==null})return null
    return PoolSettlement(principal,bills.map{it to repaymentSuggestion(it,false)})
}

/** Assign only the untargeted part of an exact pool payoff on the effective date. */
internal fun FinancialPredictionInput.withSettlementShare(s:BookSnapshot,f:FinancialGraph,eventId:String):FinancialPredictionInput {
    val definition=pool?:return this
    val payment=s.repayments.firstOrNull{it.eventId==eventId&&it.clearingApplied&&it.debtAccountId==accountId}?:return this
    if(payment.paymentType!=RepaymentType.SETTLEMENT.name)return this
    val rows=s.repaymentAllocations.filter{it.eventId==eventId}
    val principal=payment.principalMinor?:return this
    val free=subtractExact(principal,rows.sumOf{it.principalMinor!!})
    val open=withoutShare(eventId)
    if(free==0L)return if(eventId in definition.unallocatedShares)open else this
    val targets=PoolTargets(s,f,accountId,mode.name)
    if(!rows.all(targets::includes))return this
    val (book,graph)=s.withoutRepayment(f,eventId)
    if(open.remainingAt(book,graph,requireNotNull(payment.clearingDate),targets)!=principal)return this
    val rest=requireNotNull(open.pool)
    return open.copy(pool=rest.copy(unallocatedShares=rest.unallocatedShares+(eventId to free)))
}
