package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.Calculation
import com.yohaku.expensetracker.domain.finance.PredictedSchedulePeriod
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.LocalDate

/** Applied-arrangement snapshots describe obligations. Confirming identical values only
 * changes the confirmation timestamp and revision, which are retained in bill history. */
internal fun FinancialBillEntity.sameObligation(other:FinancialBillEntity?)=other!=null&&
    date==other.date&&totalMinor==other.totalMinor&&principalMinor==other.principalMinor&&feeMinor==other.feeMinor&&
    copy(confirmedDate=other.confirmedDate,confirmedTotalMinor=other.confirmedTotalMinor,
        confirmedPrincipalMinor=other.confirmedPrincipalMinor,confirmedFeeMinor=other.confirmedFeeMinor,
        confirmedAt=other.confirmedAt,revision=other.revision)==other

@Serializable data class ConfirmationPeriodImpact(val billId:String,val number:Int,val date:String,val reason:String,
    val previousMinor:Long?,val nextMinor:Long?,val planName:String,val previousDate:String?=null)
@Serializable data class ConfirmationRetainedFact(val id:String,val reason:String,val date:String,val name:String,val amountMinor:Long?,val currency:String)
internal data class ConfirmationPlanUpdate(val plan:FinancialPlanEntity,val bills:List<FinancialBillEntity>,
    val periods:List<ConfirmationPeriodImpact>,val issues:List<String>,val arrangementIds:List<String>,val amounts:Map<String,Long>)

internal fun LedgerRepository.confirmationUpdate(before:FinancialReviewState,after:FinancialReviewState,plan:FinancialPlanEntity,
    old:FinancialBillEntity,bill:FinancialBillEntity,unchanged:Boolean):ConfirmationPlanUpdate {
    val today=LocalDate.now(clock).toString()
    val finance=after.finance
    val rows=finance.bills.filter{it.planId==plan.id&&it.active}.sortedBy{it.number}
    val input=plan.termsJson?.let{json.decodeFromString<FinancialPredictionInput>(it)}
    val arrangements=finance.currentArrangements.filter{it.originalPlanId==plan.id||it.targetPlanId==plan.id||
        plan.origin=="POOL"&&finance.reconciliationPool(finance.plans.first{p->p.id==it.targetPlanId})?.id==plan.id}
    val payments=finance.repaymentAllocations.filter{it.eventId in after.ledger.visibleById}.mapNotNull{it.billId}.toSet()
    val adjusted=finance.billAdjustments.map{it.billId}.toSet()+plan.reconciliation()?.input?.bills.orEmpty().map{it.billId}
    val existingIssue=predictionIssue(before.ledger,before.finance,plan,includeConfirmation=false)
    var next=plan.copy(revision=Math.addExact(plan.revision,1))
    var changes=emptyList<FinancialBillEntity>()
    var calculatedDates=emptySet<String>()
    var issues=listOfNotNull(existingIssue)
    var amounts=emptyMap<String,Long>()
    val retainedPlan=plan.origin in setOf("POOL_MEMBER","POOL_RETAINED")||
        plan.origin!="POOL"&&arrangements.any{it.originalPlanId==plan.id}
    if(input!=null&&!retainedPlan&&existingIssue==null) {
        val pool=input.pool
        val facts=predictionFacts(after.ledger,finance,plan.id,plan.sourceEventId,input.facts?.asOf?:today)
        val poolFacts=pool?.let{poolFacts(after.ledger,finance,input,overdueAt=it.facts?.asOf?:input.projections.firstNotNullOfOrNull{p->p.basis.forecastFrom}?:today)}
        var definition=input.copy(facts=if(pool==null)facts else input.facts,pool=pool?.copy(facts=poolFacts))
        val needsCalculation=!unchanged||bill.principalMinor==null||input.confirmationIssues.isNotEmpty()
        if(needsCalculation) {
            val blocker=autoPredictionIssue(after,plan,input,facts)
            issues=when {
                bill.principalMinor==null && pool?.minimumPaymentOnly!=true->listOf("plan.confirmedPrincipal")
                blocker!=null->listOf(blocker.name)
                else->poolFacts?.issues.orEmpty()
            }
            val priorDate=input.projections.firstOrNull{it.number==old.number&&old.planId==plan.id}?.date?:old.date
            if(pool!=null&&priorDate!=bill.date&&priorDate in input.terms.paymentDates) {
                val dates=input.terms.paymentDates.map{if(it==priorDate)bill.date else it}
                if(dates.zipWithNext().any{(a,b)->a>=b})issues=issues+"plan.billDateOrder"
                else definition=definition.copy(terms=input.terms.copy(paymentDates=dates))
            }
            if(issues.isEmpty()) {
                val keepBefore=if(input.confirmationIssues.isEmpty())minOf(old.date,bill.date) else null
                val completed=mutableListOf<PredictedSchedulePeriod>()
                val forecast=prepareFinancialPrediction(after,definition.copy(planId=plan.id),keepBefore=keepBefore,completedPeriods=completed)
                issues=when(val result=forecast.calculation) {
                    is Calculation.Incomplete->{amounts=result.amounts;result.fields}
                    is Calculation.Unsupported->listOf(result.reason)
                    is Calculation.CannotSettle->listOf("prediction.cannotSettle")
                    is Calculation.Ready->emptyList()
                }
                val prepared=json.decodeFromString<FinancialPredictionInput>(forecast.plan.termsJson!!)
                calculatedDates=completed.map{it.period.date.toString()}.toSet()
                // A later unresolved split may stop the schedule after earlier dependent
                // periods have already been calculated. Keep the old projections beyond it.
                if(issues.isEmpty())next=forecast.plan.copy(reconciliationJson=plan.reconciliationJson)
                else if(completed.isNotEmpty()) {
                    val numbers=prepared.projections.map{it.number}.toSet()
                    definition=prepared.copy(projections=(prepared.projections+input.projections.filter{it.number !in numbers}).sortedBy{it.number})
                }
                val protected=(forecast.retainedConfirmed+forecast.retainedOther).map{it.id}.toSet()+adjusted+payments
                changes=(forecast.bills+forecast.withdrawn).filterNot{it.id in protected}.filter{candidate->
                    val previous=finance.bills.firstOrNull{it.id==candidate.id}
                    (issues.isEmpty()||candidate.active&&candidate.date in calculatedDates)&&
                        (previous==null||previous!=candidate.copy(revision=previous.revision))
                }
            }
        }
        if(!needsCalculation||issues.isNotEmpty()) {
            val blocked=if(issues.isEmpty())emptyList() else rows.filter{row->
                !row.confirmed&&row.id !in adjusted&&row.id !in payments&&row.date>=today&&row.date !in calculatedDates&&
                    (row.date>=minOf(bill.date,old.date)||row.id in input.confirmationBlockedBills)
            }.map{it.id}
            next=next.copy(termsJson=json.encodeToString(definition.copy(confirmationIssues=issues,confirmationBlockedBills=blocked)),
                complete=if(issues.isNotEmpty())false else plan.complete||input.additionalFeeUnknown&&rows.all{it.confirmed&&it.principalMinor!=null}
                    &&rows.sumOf{it.principalMinor!!}==plan.principalMinor)
        }
    }else if(input==null&&plan.complete&&rows.map{it.principalMinor}.knownTotal()!=plan.principalMinor)next=next.copy(complete=false)
    val memberRows=if(plan.origin=="POOL")finance.reconciliationSourceBills(plan).filter{it.planId!=plan.id} else emptyList()
    val effects=(memberRows+rows.map{row->changes.firstOrNull{it.id==row.id}?:row}+changes.filter{candidate->rows.none{it.id==candidate.id}})
        .filter{it.id!=bill.id}.map{row->
            val prior=before.finance.bills.firstOrNull{it.id==row.id&&it.active}
            val reason=when {
                row.id in payments->"confirmation.paid"
                row.confirmed->"confirmation.confirmed"
                row.id in adjusted||retainedPlan->"confirmation.arranged"
                row.date<today->"confirmation.overdue"
                prior!=null&&prior.date<minOf(old.date,bill.date)->"confirmation.earlier"
                row in changes->if(row.active)"confirmation.rebuilt" else "confirmation.withdrawn"
                issues.isNotEmpty()&&row.date !in calculatedDates->issues.first()
                input==null->"MANUAL"
                else->"confirmation.unchanged"
            }
            ConfirmationPeriodImpact(row.id,row.number,row.date,reason,prior?.totalMinor,row.totalMinor.takeIf{row.active},finance.plans.first{it.id==row.planId}.name)
        }
    return ConfirmationPlanUpdate(next,changes,effects,issues,arrangements.map{it.id},amounts)
}
