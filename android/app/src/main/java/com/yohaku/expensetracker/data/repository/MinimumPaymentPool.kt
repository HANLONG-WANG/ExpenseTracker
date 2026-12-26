package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import java.time.LocalDate

internal fun FinancialRuleVersion.supportsMinimumPayment():Boolean {
    val percent=revolving?.percentagePayment?:return false
    return mode==FinanceMode.CREDIT_LINE&&percent.valid()&&revolving.tierBalanceDate!=null&&
        billing?.paymentDay in percent.allowedPaymentDays&&unsupportedReason==null&&billing?.shiftWeekend!=null
}

/** Predict the next contractual minimum. Its interest/principal split needs independent evidence. */
internal fun LedgerRepository.prepareMinimumPool(state:FinancialReviewState,input:FinancialPredictionInput,
    facts:FinancialPoolFacts,old:FinancialPlanEntity?,protected:List<PoolBillFact>):FinancialPredictionReview {
    val pool=requireNotNull(input.pool)
    val account=state.ledger.accounts.first{it.id==input.accountId}
    val today=LocalDate.now(clock).toString()
    val dates=input.terms.paymentDates
    val date=dates.firstOrNull{it>=today && protected.none{b->b.bill.date==it}}
    val row=state.finance.rules.cardRule(account.id,date?:dates.last(),input.mode.name)
    val rule=row?.definition()
    val payment=rule?.revolving
    val percent=payment?.percentagePayment
    val issues=facts.issues.toMutableList()
    if(rule?.supportsMinimumPayment()!=true)issues+="revolving.percentagePayment"
    if(protected.any{it.bill.date !in dates})issues+="pool.retainedDates"
    if(pool.paymentChanges.isNotEmpty() || facts.arrangementFees.isNotEmpty() || input.terms.additionalFees.isNotEmpty())issues+="pool.mergeFeeConfirmation"
    val reductions=facts.payments.map { p->PrincipalChange(LocalDate.parse(p.date),
        -Math.addExact(p.explicitMinor?:0,p.allocations.sumOf{it.principalMinor!!})) }
    val changes=facts.sources.map{PrincipalChange(LocalDate.parse(it.date),it.principalMinor)}+reductions
    var running=pool.openingMinor
    for(day in changes.groupBy{it.date}.toSortedMap().values){
        running=day.fold(running){n,c->Math.addExact(n,c.deltaMinor)}
        if(running<0)issues+="plan.clearedExceedsSource"
    }
    val through=LocalDate.parse(date?:dates.last())
    val lastDraw=facts.sources.filter{it.kind=="ADDITION" && it.date<=through.toString()}.maxOfOrNull{it.date}
    fun balance(asOf:String)=changes.filter{it.date.toString()<=asOf}.fold(pool.openingMinor){n,c->Math.addExact(n,c.deltaMinor)}
    val remaining=balance(through.toString())
    val basisDate=when(payment?.tierBalanceDate){
        TierBalanceDate.LAST_BORROWING->lastDraw
        TierBalanceDate.PAYMENT_DATE->through.toString()
        TierBalanceDate.BILL_CLOSING->input.terms.accrualWindows[dates.indexOf(date?:dates.last())].end
        null->null
    }
    if(payment?.tierBalanceDate==TierBalanceDate.LAST_BORROWING && lastDraw!=null &&
        (reductions.any{it.date.toString()==lastDraw && it.deltaMinor!=0L} ||
         facts.sources.any{it.date==lastDraw && it.kind!="ADDITION" && it.principalMinor!=0L}))issues+="pool.drawOrder"
    val basisMinor=basisDate?.let(::balance)
    if(remaining<0 || basisMinor!=null && basisMinor<0)issues+="plan.clearedExceedsSource"
    if(remaining>0 && basisMinor==null)issues+="pool.lastDraw"
    if(date!=null && remaining>0 && basisMinor!=null && percent!=null && basisMinor>=0 &&
        percent.minimum(basisMinor)>remaining && payment.tierPaymentIncludesFees==true)issues+="pool.finalAmount"
    if(date==null && remaining>0 && protected.none{it.bill.date>=today})issues+="pool.retainedDates"
    val existing=state.finance.bills.filter{it.planId==old?.id}
    val retained=protected.map{it.bill}.filter{it.planId==old?.id}
    val planId=old?.id?:id()
    val next=if(issues.isEmpty() && date!=null && remaining>0){
        val prev=existing.firstOrNull{it.date==date}
        val amount=requireNotNull(percent).minimum(requireNotNull(basisMinor))
        val basis=FinancialCalculationBasis(listOf(requireNotNull(row).id),remaining,listOf("payment.minimumOnly"),agreementDate=input.terms.agreementDate,forecastFrom=today,minimumBasisDate=basisDate,minimumBasisMinor=basisMinor)
        FinancialBillEntity(account.bookId,prev?.id?:id(),planId,prev?.number?:((existing.maxOfOrNull{it.number}?:input.terms.firstPeriodNumber-1)+1),
            input.paymentAccountId?:rule.billing?.paymentAccountId,row.id,date,null,null,amount,json.encodeToString(basis),null,null,null,null,null,(prev?.revision?:0)+1)
    }else null
    val bills=retained+listOfNotNull(next)
    val encoded=input.copy(planId=planId,pool=pool.copy(facts=facts),confirmationIssues=emptyList(),confirmationBlockedBills=emptyList(),projections=emptyList())
    val gross=facts.sources.filter{it.principalMinor>0}.fold(pool.openingMinor){n,s->Math.addExact(n,s.principalMinor)}
    val plan=FinancialPlanEntity(account.bookId,planId,account.id,input.name,input.mode.name,"POOL",null,account.currency,gross,false,
        old?.createdAt?:clock.millis(),(old?.revision?:0)+1,true,json.encodeToString(encoded))
    val archive=predictionFacts(state.ledger,state.finance,planId,null,today)
    return FinancialPredictionReview(state,encoded,plan,if(issues.isEmpty())Calculation.Ready(emptyList())else Calculation.Incomplete(issues.distinct()),
        bills,retained.filter{it.confirmed},retained.filterNot{it.confirmed},archive,gross,
        existing.filter{it.active && bills.none{b->b.id==it.id}}.map{it.copy(active=false,revision=it.revision+1)},false)
}
