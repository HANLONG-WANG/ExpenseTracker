package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*

data class CashAccountRisk(val opening:CashAccountOpening,val nextDate:String?,val nextNeedMinor:Long?,val currentGapMinor:Long?,
    val maximumGapMinor:Long?,val includingIncomeGapMinor:Long?,val firstRiskDate:String?,val firstRiskItemId:String?,val incompleteDate:String?,
    val estimated:Boolean,val includingEstimated:Boolean,val firstGapMinor:Long?,val firstGapEstimated:Boolean,val firstGapLowerBoundMinor:Long?=null,val nextNeedEstimated:Boolean=false)

/** A maximum needs the whole prefix to be known; an already observed deficit is still reported. */
fun CashTimeline.accountRisks():List<CashAccountRisk> = openings.map{opening->
    val rows=steps.filter{it.item.accountId==opening.account.id}
    val debits=rows.filter{!it.item.incoming&&it.item.accountDeltaMinor!=0L}
    val next=debits.firstOrNull()?.item?.date
    val due=debits.filter{it.item.date==next}
    val need=if(due.any{it.item.accountDeltaMinor==null})null else due.fold(0L){n,row->Math.subtractExact(n,row.item.accountDeltaMinor!!)}
    fun gap(income:Boolean):Long? {
        val values=rows.map{if(income)it.includingIncomeAfterMinor else it.baselineAfterMinor}
        if(values.any{it==null})return null
        return Math.negateExact(minOf(0L,opening.actualMinor,values.filterNotNull().minOrNull()?:opening.actualMinor))
    }
    // Dates carry no bank execution time. Measure each day's complete debit phase before credits.
    val debitDays=rows.filterNot{it.item.incoming}.groupBy{it.item.date}
    val firstDay=debitDays.values.firstOrNull{day->day.last().baselineAfterMinor?.let{it<0}==true}
    val first=firstDay?.last()
    // Upper bound on baseline cash at the first shortage. An estimated debit proves only
    // its evidenced minimum. An estimated credit has no evidenced upper bound.
    var upper:Long?=opening.actualMinor
    if(opening.actualMinor>=0&&first!=null)for(row in rows) {
        val item=row.item
        if(item.kind!="EXPECTED_INCOME")upper=upper?.let{balance->
            when {
                item.accountDeltaMinor==null->null
                !item.estimated->Math.addExact(balance,item.accountDeltaMinor)
                item.incoming->null
                else->Math.subtractExact(balance,item.lowerBoundMinor?.takeIf{item.currency==opening.account.currency}?:0L)
            }
        }
        if(row===first)break
    }
    CashAccountRisk(opening,next,need,need?.let{Math.subtractExact(it,opening.actualMinor).coerceAtLeast(0)},gap(false),gap(true),
        if(opening.actualMinor<0)asOf else first?.item?.date,if(opening.actualMinor<0)null else firstDay?.singleOrNull()?.item?.id,rows.firstOrNull{it.baselineAfterMinor==null}?.item?.date,
        rows.any{it.baselineEstimated},rows.any{it.includingEstimated},
        (if(opening.actualMinor<0)opening.actualMinor else first?.baselineAfterMinor)?.let{Math.negateExact(it)},
        opening.actualMinor>=0&&first?.baselineEstimated==true,upper?.takeIf{it<0}?.let{Math.negateExact(it)},due.any{it.item.estimated})
}.sortedWith(compareBy<CashAccountRisk>({it.firstRiskDate==null},{it.firstRiskDate},{it.incompleteDate},{it.opening.account.name}))

/**
 * Plans the baseline cannot place: no known effect, or no fund account to take it from. The account risks only see
 * their own rows, so "enough money" holds only when this is empty. Expected income is never part of the baseline.
 */
fun CashTimeline.undeterminedItems():List<CashTimelineItem> {
    val funds=openings.map{it.account.id}.toSet()
    return steps.map{it.item}.filter{it.kind!="EXPECTED_INCOME"&&(it.accountDeltaMinor==null||it.accountDeltaMinor!=0L&&it.accountId !in funds)}
}

data class FinancialAttention(val id:String,val kind:String,val accountId:String?,val sourceId:String,val reason:String,val scheduledDate:String?=null,val name:String?=null)
fun BookSnapshot.financialAttention(f:FinancialGraph,asOf:String,timeline:CashTimeline,stalePlanIds:Set<String>):List<FinancialAttention> = buildList {
    for(a in accounts.filter{AccountType.valueOf(it.type).debt}) {
        val summary=financialAccountSummary(f,a.id,asOf,stalePlanIds)
        debtAttentionItems(a,f,summary,asOf).groupBy{it.reason}.forEach{(reason,rows)->
            add(FinancialAttention("debt:${a.id}:$reason","DEBT_ATTENTION",a.id,a.id,reason,name=rows.size.toString()))
        }
        if(repaymentPrincipalNeedingAllocation(f,a.id,stalePlanIds)>0)add(FinancialAttention("unallocated:${a.id}","ACCOUNT",a.id,a.id,"UNALLOCATED_CLEARING"))
    }
    expectedIncomes.filter{expectedIncomeNeedsReview(it)}.forEach{add(FinancialAttention("income-review:${it.id}","EXPECTED_INCOME",it.accountId,it.id,"INCOME_RECEIPT_CHANGED"))}
    timeline.steps.map{it.item}.filter{item->
        (item.accountId==null||item.accountDeltaMinor==null)&&
            !(item.kind=="BILL"&&(item.paidTowardEstimateMinor!=null||item.issue in setOf("PAYMENT_ACCOUNT_REQUIRED","PAYMENT_ACCOUNT_INACTIVE")))
    }.forEach{item->
        val stale=if(item.issue=="STALE_PLAN")f.bills.firstOrNull{"bill:${it.id}"==item.id}?.planId else null
        if(stale!=null)add(FinancialAttention("stale:$stale","STALE_PLAN",item.sourceId,stale,"STALE_PLAN",item.scheduledDate,item.name))
        else add(FinancialAttention(item.id,item.kind,if(item.kind in setOf("REQUEST","CARD_RECURRENCE","BILL"))item.sourceId else item.accountId,item.sourceId,item.issue?:"UNKNOWN_AMOUNT",item.scheduledDate,item.name))
    }
    for(row in appliedRepaymentAllocations().filter{it.billId!=null}) {
        val bill=f.bills.firstOrNull{it.id==row.billId}?:continue
        val payment=repayments.first{it.eventId==row.eventId}
        if(payment.clearingDate!!>asOf&&payment.clearingDate>bill.date)add(FinancialAttention("late:${row.id}","RECORD",payment.debtAccountId,payment.eventId,"CLEARING_AFTER_DUE"))
    }
}.distinctBy{it.id}
