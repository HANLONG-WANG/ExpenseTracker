package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot
import com.yohaku.expensetracker.domain.finance.FinancialCalculationBasis
import java.lang.Math.addExact
import java.lang.Math.subtractExact

/** Corrections revise the actual bill, never the original forecast used by its past validations. */
internal fun FinancialBillEntity.predictedFeeWasUnknown() = basisJson?.let{kotlinx.serialization.json.Json.decodeFromString<FinancialCalculationBasis>(it).additionalFeeUnknown}==true
internal fun FinancialBillEntity.hasUnknownPredictedFee() = !confirmed && predictedFeeWasUnknown()

/** Bill month follows its effective debit date, never the purchase's calendar month. */
data class FinancialStatementRow(val plan:FinancialPlanEntity,val bill:FinancialBillEntity,val outstanding:FinancialBillOutstanding,
    val pendingPrincipalMinor:Long?,val pendingFeeMinor:Long?,val pendingTotalMinor:Long?,val cashRequiredMinor:Long?,val pendingPlatformFeeMinor:Long?,
    val cashIssue:String?=null,val lowerBoundMinor:Long?=null,val paidTowardEstimateMinor:Long?=null,val comparableAmount:Boolean=true,val cashAccountId:String?=bill.paymentAccountId,val grossEstimateDifference:Long=0) {
    val rollingMinor:Long? get()=cashRequiredMinor?:paidTowardEstimateMinor?.let{0L}
}
data class FinancialStatementTotals(val principalMinor:Long?,val feeMinor:Long?,val totalMinor:Long?,val pendingMinor:Long?,val cashRequiredMinor:Long?,val confirmed:Int,val predicted:Int)
data class FinancialReconciliationRemainder(val planId:String,val principalMinor:Long)
data class FinancialAccountSummary(val rows:List<FinancialStatementRow>,val unplanned:List<EventEntity>,val unassignedOpeningMinor:Long?,val nextDate:String?,val next:List<FinancialStatementRow>,val debits:List<CashTimelineItem>,val reconciliationRemainders:List<FinancialReconciliationRemainder> = emptyList(),
    val requests:List<RequestFunding> = emptyList(),val cashRows:List<FinancialStatementRow> = rows) {
    val nextRequests get()=requests.filter{it.request.paymentDate==nextDate&&it.minor!=0L}
    val nextBillIds get()=(next.map{it.bill.id}+nextRequests.flatMap{it.covered}).toSet()
    val nextNeed get()=debits.filter{it.scheduledDate==nextDate && it.needsFunding}.map{it.amountMinor}.knownTotal()
}
internal fun FinancialAccountSummary.currentRemainders(finance:FinancialGraph,billId:String?=null):List<FinancialReconciliationRemainder> {
    if(reconciliationRemainders.isEmpty())return emptyList()
    val due=nextBillIds
    if(billId!=null&&billId !in due)return emptyList()
    val relevant=billId?.let{setOf(it)}?:due
    return reconciliationRemainders.filter{remainder->
        val target=finance.plans.first{it.id==remainder.planId}
        // A pool obligation shared with other arrangements needs a link to this particular review.
        finance.reconciliationTargetBills(target).any{bill->bill.id in relevant&&
            (bill.planId==target.id||target.reconciliation()?.input?.bills?.any{it.billId==bill.id}==true)}
    }
}

fun Iterable<Long?>.knownTotal():Long? {var value=0L;for(n in this)value=addExact(value,n?:return null);return value}
fun List<FinancialStatementRow>.statementTotals()=FinancialStatementTotals(map{r->r.outstanding.principalMinor.takeIf{r.comparableAmount}}.knownTotal(),map{r->r.outstanding.feeMinor.takeIf{r.comparableAmount}}.knownTotal(),map{r->r.outstanding.knownTotalMinor.takeIf{r.comparableAmount}}.knownTotal(),map{it.pendingTotalMinor}.knownTotal(),map{it.cashRequiredMinor}.knownTotal(),count{it.bill.confirmed},count{!it.bill.confirmed})
internal fun List<FinancialStatementRow>.nextCashPayment(asOf:String):List<FinancialStatementRow> {
    val unpaid=filter{it.bill.date>=asOf&&it.outstanding.hasUnpaidObligation&&it.cashRequiredMinor!=0L}
    val date=unpaid.minOfOrNull{it.bill.date}
    return unpaid.filter{it.bill.date==date}
}
fun BookSnapshot.financialAccountSummary(finance:FinancialGraph,accountId:String,asOf:String,stalePlanIds:Set<String> = emptySet(),rates:List<ReferenceRateSnapshot> = emptyList()):FinancialAccountSummary =
    buildFinancialAccountSummary(finance,accountId,asOf,stalePlanIds,rates,includeRequests=true)

internal fun BookSnapshot.buildFinancialAccountSummary(finance:FinancialGraph,accountId:String,asOf:String,stalePlanIds:Set<String>,
    rates:List<ReferenceRateSnapshot>,includeRequests:Boolean):FinancialAccountSummary {
    val account=accounts.first{it.id==accountId}
    val plans=finance.plans.filter{it.accountId==accountId&&it.active}
    val rows=statementRows(finance,plans,stalePlanIds,asOf,rates)
    val unplanned=visibleEvents.filter{it.isFinancialSource(account)&&!it.historicalIncluded&&!financialSourceOwned(finance,it.id)&&
        financialSourcePrincipal(it.id,accountId)?.minor?.let{n->n>0}==true}
    val unassigned=finance.allocatedOpeningPrincipal(accountId)?.let{subtractExact(account.openingMinor,it)}
    val cashRows=periodCashRows(finance,rows,periodRefunds(finance,rows))
    val requests=if(includeRequests)periodFunding(finance,cashRows,java.time.LocalDate.parse(asOf),accountId)else emptyList()
    val debits=repaymentTimelineItems(cashRows,requests,asOf,rates)
    val pending=debits.filter{it.needsFunding && it.scheduledDate>=asOf}
    val nextDate=pending.minOfOrNull{it.scheduledDate}
    val nextIds=pending.filter{it.scheduledDate==nextDate && it.kind!="REQUEST"}.flatMap{item->
        if(item.kind=="BILL")listOf(item.id.removePrefix("bill:")) else item.periodBillIds
    }.toSet()
    val next=cashRows.filter{it.bill.id in nextIds}
    val remainders=finance.plans.filter{it.accountId==accountId}.mapNotNull{p->p.reconciliation()?.unassignedOriginalMinor?.takeIf{it>0}?.let{FinancialReconciliationRemainder(p.id,it)}}
    return FinancialAccountSummary(rows,unplanned,unassigned,nextDate,next,debits,remainders,requests,cashRows)
}

/** The old amount must still describe the same source, currency and period. A changed
 * rule can change the estimate. A missing purchase or a reclassified pool cannot supply one. */
private fun BookSnapshot.comparableScope(f:FinancialGraph,plan:FinancialPlanEntity,input:FinancialPredictionInput):Boolean {
    if(accounts.none{it.id==plan.accountId&&it.currency==plan.currency}||input.mode.name!=plan.mode||
        input.accountId!=plan.accountId||input.sourceEventId!=plan.sourceEventId)return false
    val pool=input.pool
    if(pool!=null) {
        val saved=pool.facts?:return false
        val asOf=saved.asOf?:input.projections.firstNotNullOfOrNull{it.basis.forecastFrom}?:return false
        val now=currentPoolFacts(this,f,input,asOf){arrangementEvidenceIssue(this,f,it)}
        fun scope(facts:FinancialPoolFacts)=facts.sources.map{Triple(it.id,it.date,it.kind)}
        return now.issues.isEmpty()&&now.openingDate==saved.openingDate&&now.accountOpeningMinor==saved.accountOpeningMinor&&
            scope(now)==scope(saved)&&now.arrangementFees==saved.arrangementFees
    }
    val facts=input.facts?:return false
    if(f.arrangements.any{it.originalPlanId==plan.id})return false
    val applied=f.currentArrangements.firstOrNull{it.targetPlanId==plan.id}
    if(applied!=null) {
        if(arrangementEvidenceIssue(this,f,plan)!=null||input.terms.agreementDate!=applied.effectiveDate)return false
    }else if(input.sourceEventId!=null) {
        val source=visibleById[input.sourceEventId]?:return false
        if(source.accountId!=plan.accountId||source.historicalIncluded||source.date!=input.terms.agreementDate||
            accountMoney(source).currency.name!=plan.currency||source.cardPaymentMode?.let{it!=plan.mode}==true)return false
        if(financialSourcePrincipal(source.id,plan.accountId)?.minor?.let{it>0}!=true)return false
        if(plan.origin=="CARD_ENTRY"&&source.cardPaymentMode!=plan.mode)return false
        if(plan.origin=="CARD_ENTRY"&&source.cardPaymentPeriods?.let{it!=input.terms.paymentDates.size}==true)return false
        if(source.cardPaymentChoice=="DEFERRED"&&source.cardPaymentMonth!=input.terms.paymentDates.singleOrNull()?.let{f.rules.deferredMonth(source,it)})return false
    }else {
        val account=accounts.first{it.id==plan.accountId}
        val others=f.allocatedOpeningPrincipal(account.id,plan.id)?:return false
        if(plan.origin!="OPENING"||input.openingPrincipalMinor!=plan.principalMinor||plan.principalMinor==null||
            plan.principalMinor>account.openingMinor-others)return false
    }
    val current=predictionFacts(this,f,plan.id,input.sourceEventId,facts.asOf)
    // A contract linked since then owns the same debt; it does not make the old amounts another debt's.
    return (facts.contract==null||current.contract?.id==facts.contract.id)&&current.billAdjustments==facts.billAdjustments&&
        current.repayments.none{r->r.allocations.any{it.billId==null&&it.principalMinor==null}}
}

internal fun BookSnapshot.statementRows(f:FinancialGraph,plans:List<FinancialPlanEntity>,stale:Set<String>,asOf:String,rates:List<ReferenceRateSnapshot> = emptyList()):List<FinancialStatementRow> {
    val byPlan=plans.associateBy{it.id}
    val pendingIds=repayments.filter{!it.clearingApplied&&it.eventId in visibleById}.map{it.eventId}.toSet()
    val pendingByBill=repaymentAllocations.filter{it.eventId in pendingIds}.groupBy{it.billId}
    val credits=pendingCredits()
    val definitions=plans.filter{it.id in stale}.associate{p->p.id to p.termsJson?.let{kotlinx.serialization.json.Json.decodeFromString<FinancialPredictionInput>(it)}}
    val comparable=definitions.filter{(id,input)->input!=null&&comparableScope(f,byPlan.getValue(id),input)}.keys
    val partial=definitions.filter{(id,definition)->definition!=null&&definition.confirmationIssues.isNotEmpty()&&
        predictionEvidenceIssue(this,f,byPlan.getValue(id),includeConfirmation=false)==null}
    return f.bills.filter{it.active&&it.planId in byPlan}.map{b->
        val plan=byPlan.getValue(b.planId)
        val pending=pendingByBill[b.id].orEmpty()
        val known=pending.all{credits[it.id]!=null}
        val splitKnown=known && pending.all{it.componentTotal()==credits[it.id]}
        val principal=if(splitKnown)pending.map{it.principalMinor}.knownTotal()else null
        val fee=if(splitKnown)pending.sumOf{addExact(it.interestMinor!!,it.feeMinor!!)} else null
        val paid=pending.fold(0L){sum,row->addExact(sum,credits[row.id]?:0L)}
        val basis=b.basisJson?.let{kotlinx.serialization.json.Json.decodeFromString<FinancialCalculationBasis>(it)}
        val outdated=!b.confirmed&&b.planId in stale&&(b.planId !in partial||b.id in partial[b.planId]!!.confirmationBlockedBills)
        val projection=definitions[b.planId]?.projections?.firstOrNull{it.number==b.number&&it.date==b.predictedDate}
        val usable=!outdated||b.planId in comparable&&basis!=null&&projection!=null
        val source=plan.sourceEventId?.let(visibleById::get)
        val deferral=source?.takeIf{it.cardPaymentChoice=="DEFERRED"&&!b.confirmed&&it.cardPaymentMonth==f.rules.deferredMonth(it,b.date)}
        val remaining=billOutstanding(b,feeUnknown=b.hasUnknownPredictedFee()||deferral!=null&&deferral.cardPaymentFeeMinor==null)
        val principalEvidenced=plan.sourceEventId?.let{settlementByEvent[it]?.confirmed}!=false&&
            (!outdated||deferral!=null&&financialSourcePrincipal(deferral.id,plan.accountId)?.minor==b.predictedPrincipalMinor)
        val lower=if(remaining.feeUnknown&&usable&&principalEvidenced)remaining.principalMinor?.let{p->subtractExact(p,principal?:paid).coerceAtLeast(0)} else null
        val priorFeeTotal=if(remaining.feeUnknown&&deferral!=null&&b.predictedPrincipalMinor!=null)
            basis?.previousFeeInclusiveTotalMinor?:legacyDeferredFees[DeferredFeePeriod(deferral.id,b.id,b.date,b.predictedPrincipalMinor,plan.currency)]
            else null
        val gross=if(remaining.feeUnknown)priorFeeTotal?:b.predictedTotalMinor else b.totalMinor
        val need=if(usable&&gross!=null)subtractExact(addExact(remaining.totalMinor,subtractExact(gross,b.totalMinor)),paid).coerceAtLeast(lower?:0L) else null
        val amountPaid=addExact(paid,addExact(remaining.paidPrincipalMinor,remaining.paidFeeMinor))
        val awaiting=amountPaid.takeIf{!b.confirmed&&!remaining.settled&&pending.isNotEmpty()&&it>0&&need==0L}
        val definition=definitions[b.planId]
        val rulePayerChanged=if(outdated&&definition!=null&&definition.paymentAccountId==null&&basis!=null&&usable) {
            val effective=f.rules.cardRule(plan.accountId,definition.ruleWindow(b,basis).end,plan.mode)
            effective!=null&&effective.id!=b.ruleVersionId&&kotlinx.serialization.json.Json
                .decodeFromString<com.yohaku.expensetracker.domain.finance.FinancialRuleVersion>(effective.json).billing?.paymentAccountId!=b.paymentAccountId
        }else false
        val cashAccountId=b.paymentAccountId.takeUnless{rulePayerChanged}
        val bank=accounts.firstOrNull{it.id==cashAccountId&&!AccountType.valueOf(it.type).debt}
        val issue=when {
            !known->"PENDING_CLEARING_AMOUNT"
            (b.confirmed||remaining.settled)&&need==0L->if(pending.isNotEmpty())"PENDING_CLEARING"else null
            bank==null->"PAYMENT_ACCOUNT_REQUIRED"
            !bank.active->"PAYMENT_ACCOUNT_INACTIVE"
            bank.currency!=plan.currency&&rates.none{it.base.name==plan.currency&&it.quote.name==bank.currency&&it.date<=asOf}->"UNKNOWN_CONVERSION"
            !usable->"STALE_PLAN"
            outdated&&definitions[plan.id]?.confirmationIssues?.contains("plan.confirmedPrincipal")==true->"PRINCIPAL_SPLIT_PENDING"
            remaining.feeUnknown->"FEE_PENDING"
            awaiting!=null->"AWAITING_ACTUAL_REQUEST"
            outdated->"PREVIOUS_ESTIMATE"
            pending.isNotEmpty()->"PENDING_CLEARING"
            else->null
        }
        FinancialStatementRow(plan,b,remaining,principal,fee,paid,need.takeUnless{awaiting!=null},if(splitKnown)pending.sumOf{it.feeMinor!!}else null,issue,lower,awaiting,usable,cashAccountId,gross?.let{subtractExact(it,b.totalMinor)}?:0)
    }.sortedWith(compareBy<FinancialStatementRow>{it.bill.date}.thenBy{it.plan.name}.thenBy{it.bill.number})
}
