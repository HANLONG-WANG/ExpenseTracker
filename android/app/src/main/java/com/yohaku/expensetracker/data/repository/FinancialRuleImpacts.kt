package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.AccountType
import kotlinx.serialization.encodeToString

internal data class RulePlanImpact(
    val forecast:FinancialPredictionReview?, val periods:List<ConfirmationPeriodImpact>,
    val facts:List<ConfirmationRetainedFact>, val issues:List<String>, val backfill:Boolean=false,val existingPlanId:String?=null
)

internal fun FinancialPredictionReview.calculationIssues()=when(val result=calculation) {
    is Calculation.Ready->emptyList()
    is Calculation.Incomplete->result.fields
    is Calculation.Unsupported->listOf(result.reason)
    is Calculation.CannotSettle->listOf("prediction.cannotSettle")
}

internal fun LedgerRepository.rulePlanImpacts(before:FinancialReviewState,rule:FinancialRuleVersion,rows:List<FinancialRuleEntity>,
    until:String?,today:String):List<RulePlanImpact> = buildList {
    val ids=rows.map{it.id}.toSet()
    val f=before.finance.copy(storedRules=before.finance.storedRules.filterNot{it.id in ids}+rows)
    val state=before.copy(finance=f)
    val s=state.ledger
    val account=s.accounts.first{it.id==rule.accountId}
    fun overlaps(start:String,end:String)=end>=rule.effectiveFrom&&(until==null||start<until)
    val payments=f.repaymentAllocations.filter{it.eventId in s.visibleById}
    val paid=payments.mapNotNull{it.billId}.toSet()
    for(plan in f.plans.filter{it.active&&it.accountId==account.id&&it.mode==rule.mode.name}) {
        val input=plan.termsJson?.let{json.decodeFromString<FinancialPredictionInput>(it).copy(planId=plan.id)}
        val bills=f.bills.filter{it.planId==plan.id&&it.active}.sortedBy{it.number}
        val inScope=bills.filter{b->
            val window=b.basisJson?.let{raw->input?.ruleWindow(b,json.decodeFromString(raw))}
            overlaps(window?.start?:b.date,window?.end?:b.date)
        }
        if(inScope.isEmpty()&&input?.terms?.accrualWindows.orEmpty().none{overlaps(it.start,it.end)})continue
        val arranged=f.currentArrangements.filter{it.originalPlanId==plan.id||it.targetPlanId==plan.id}
        val adjusted=f.billAdjustments.map{it.billId}.toSet()+plan.reconciliation()?.input?.bills.orEmpty().map{it.billId}
        val facts=predictionFacts(s,f,plan.id,plan.sourceEventId,today)
        fun protected(b:FinancialBillEntity)=when {
            b.id in paid->"confirmation.paid"
            b.confirmed->"confirmation.confirmed"
            b.id in adjusted||plan.origin in setOf("POOL_MEMBER","POOL_RETAINED")||arranged.any{it.originalPlanId==plan.id}->"confirmation.arranged"
            b.date<today->"confirmation.overdue"
            else->null
        }
        val issues=mutableListOf<String>()
        var forecast:FinancialPredictionReview?=null
        if(input!=null&&(inScope.any{protected(it)==null}||input.pool!=null&&bills.isEmpty())) {
            val source=plan.sourceEventId?.let{s.visibleById[it]}
            val blocker=autoPredictionIssue(state,plan,input,facts)?.name
                ?:if(plan.origin=="POOL_MEMBER"||arranged.any{it.originalPlanId==plan.id})"confirmation.arranged" else null
            if(blocker!=null)issues+=blocker
            predictionIssue(s,before.finance,plan,includeConfirmation=false)?.takeUnless{it=="interest.ruleVersion"}?.let{issues+=it}
            if(input.pool!=null)issues+=poolFacts(s,f,input).issues
            if(source!=null&&arranged.isEmpty()&&(state.financialSourceOwned(source.id,plan.id)||source.cardPaymentMode?.let{it!=plan.mode}==true))issues+="plan.sourceChanged"
            var definition:FinancialPredictionInput=input
            if(plan.origin=="CARD_ENTRY"&&source!=null&&source.cardPaymentMode==plan.mode) {
                val schedule=cardEntrySchedule(source,s.accounts,f.rules)
                schedule.issue?.let{issues+=it}
                schedule.terms?.let{definition=input.copy(terms=it)}
            }
            if(issues.isEmpty()) {
                val completed=mutableListOf<PredictedSchedulePeriod>()
                val candidate=prepareFinancialPrediction(state,definition,completedPeriods=completed,
                    keepBefore=inScope.minOfOrNull{it.date}.takeIf{rule.mode in setOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)})
                issues+=candidate.calculationIssues()
                if(issues.isEmpty()||completed.any{p->inScope.any{b->protected(b)==null&&b.date==p.period.date.toString()}}) {
                    val done=completed.map{it.period.date.toString()}.toSet()
                    val byId=bills.associateBy{it.id}
                    val rebuilt=candidate.bills.filter{issues.isEmpty()||it.date in done}.map{b->
                        val prior=byId[b.id]
                        if(prior!=null&&(protected(prior)!=null||prior==b.copy(revision=prior.revision)))prior else b
                    }
                    var updated=candidate.plan.copy(reconciliationJson=plan.reconciliationJson)
                    if(issues.isNotEmpty()) {
                        val partial=json.decodeFromString<FinancialPredictionInput>(updated.termsJson!!)
                        val blocked=inScope.filter{protected(it)==null&&it.date !in done}.map{it.id}
                        val numbers=partial.projections.map{it.number}.toSet()
                        updated=updated.copy(complete=false,termsJson=json.encodeToString(partial.copy(
                            confirmationIssues=issues.toList(),confirmationBlockedBills=blocked,
                            projections=(partial.projections+input.projections.filter{it.number !in numbers}).sortedBy{it.number})))
                    }
                    forecast=FinancialPredictionReview(state,candidate.input,updated,
                        candidate.calculation,rebuilt,candidate.retainedConfirmed,candidate.retainedOther,candidate.facts,candidate.originalPrincipalMinor,candidate.withdrawn.takeIf{issues.isEmpty()}.orEmpty(),candidate.sourceEstimated)
                }
            }
        }
        val changes=forecast?.let{it.bills+it.withdrawn}.orEmpty().associateBy{it.id}
        val periods=(inScope+bills.filter{protected(it)!=null||changes[it.id]?.let{new->it!=new}==true}).distinctBy{it.id}.map{prior->
            val next=changes[prior.id]?:prior
            val reason=protected(prior)?:when {
                !next.active->"confirmation.withdrawn"
                next!=prior->"confirmation.rebuilt"
                issues.isNotEmpty()->issues.first()
                input==null->"MANUAL"
                else->"confirmation.unchanged"
            }
            ConfirmationPeriodImpact(prior.id,prior.number,next.date,reason,prior.totalMinor,next.totalMinor.takeIf{next.active},plan.name,prior.date.takeIf{it!=next.date})
        }+changes.values.filter{b->b.active&&bills.none{it.id==b.id}}.map{b->
            ConfirmationPeriodImpact(b.id,b.number,b.date,"confirmation.rebuilt",null,b.totalMinor,plan.name)
        }
        val retained=facts.repayments.map{p->
            val event=s.visibleById.getValue(p.eventId)
            ConfirmationRetainedFact(event.id,"confirmation.paid",event.date,s.accounts.first{it.id==event.accountId}.name,event.amountMinor,event.currency)
        }+arranged.map{ConfirmationRetainedFact(it.id,"confirmation.arranged",it.effectiveDate,plan.name,it.principalMinor,plan.currency)}+
            input?.pool?.paymentChanges.orEmpty().map{ConfirmationRetainedFact(it.id,"confirmation.poolPayment",it.effectiveDate,plan.name,it.setting.paymentMinor,plan.currency)}
        val blockedPlan=if(periods.isEmpty())issues.map{ConfirmationRetainedFact(plan.id,it,rule.effectiveFrom,plan.name,plan.principalMinor,plan.currency)}else emptyList()
        add(RulePlanImpact(forecast,periods,retained+blockedPlan,issues,existingPlanId=plan.id))
    }
    if(account.type!=AccountType.CREDIT.name||rule.mode !in setOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT))return@buildList
    for(event in s.visibleEvents.sortedBy{it.id}) {
        if(!event.isFinancialSource(account)||event.historicalIncluded||event.cardPaymentChoice==null||event.cardPaymentMode!=rule.mode.name||
            !overlaps(event.date,event.date)||state.financialSourceOwned(event.id))continue
        if((s.financialSourcePrincipal(event.id,account.id)?.minor?:0)<=0)continue
        val schedule=cardEntrySchedule(event,s.accounts,f.rules)
        val input=cardPredictionInput(state,event,account,schedule)
        val forecast=input?.let{prepareFinancialPrediction(state,it)}
        val issues=listOfNotNull(schedule.issue)+forecast?.calculationIssues().orEmpty()
        val ready=forecast?.takeIf{issues.isEmpty()}
        val reason=issues.firstOrNull()?:"rule.backfill"
        val source=ConfirmationRetainedFact(event.id,reason,event.date,event.merchant.ifBlank{event.note},s.accountMoney(event).minor,account.currency)
        val periods=ready?.bills.orEmpty().map{ConfirmationPeriodImpact(it.id,it.number,it.date,"rule.backfill",null,it.totalMinor,ready!!.plan.name)}
        add(RulePlanImpact(ready,periods,listOf(source),issues,backfill=true))
    }
}
