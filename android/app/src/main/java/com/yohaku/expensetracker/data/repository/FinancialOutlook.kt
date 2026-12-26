package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*

data class CashAccountRisk(val opening:CashAccountOpening,val nextDate:String?,val nextNeedMinor:Long?,val currentGapMinor:Long?,
    val maximumGapMinor:Long?,val includingIncomeGapMinor:Long?,val firstRiskDate:String?,val firstRiskItemId:String?,val incompleteDate:String?,
    val estimated:Boolean,val includingEstimated:Boolean,val firstGapMinor:Long?,val firstGapEstimated:Boolean,val firstGapLowerBoundMinor:Long?=null,val nextNeedEstimated:Boolean=false,
    val maximumGapDate:String?=null) {
    /** A shortage, a debit larger than the balance, or a balance that cannot be worked out. */
    val needsAttention get()=firstRiskDate!=null||(currentGapMinor?:0)>0||incompleteDate!=null
}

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
    // An archived account that nothing touches any more has no shortage to cover.
    val idle=!opening.account.active&&rows.isEmpty()
    val negative=opening.actualMinor<0&&!idle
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
    val maximum=gap(false)
    val maximumDate=maximum?.takeIf{it>0}?.let{amount->
        if(opening.actualMinor == -amount)asOf else rows.first{it.baselineAfterMinor == -amount}.item.date
    }
    CashAccountRisk(opening,next,need,need?.let{if(idle)0L else Math.subtractExact(it,opening.actualMinor).coerceAtLeast(0)},maximum,gap(true),
        if(negative)asOf else first?.item?.date,if(opening.actualMinor<0)null else firstDay?.singleOrNull()?.item?.id,rows.firstOrNull{it.baselineAfterMinor==null}?.item?.date,
        rows.any{it.baselineEstimated},rows.any{it.includingEstimated},
        (if(negative)opening.actualMinor else first?.baselineAfterMinor)?.let{Math.negateExact(it)},
        opening.actualMinor>=0&&first?.baselineEstimated==true,upper?.takeIf{it<0}?.let{Math.negateExact(it)},due.any{it.item.estimated},maximumDate)
}.sortedWith(compareBy<CashAccountRisk>({it.firstRiskDate==null},{it.firstRiskDate},{it.incompleteDate},{it.opening.account.name}))

/**
 * Plans the baseline cannot place: no known effect, or no fund account to take it from. The account risks only see
 * their own rows, so "enough money" holds only when this is empty. Expected income is never part of the baseline.
 */
fun CashTimeline.undeterminedItems():List<CashTimelineItem> {
    val funds=openings.map{it.account.id}.toSet()
    return steps.map{it.item}.filter{it.kind!="EXPECTED_INCOME"&&(it.accountDeltaMinor==null||it.accountDeltaMinor!=0L&&it.accountId !in funds)}
}

/** From [date] on, the account's balance cannot be worked out. */
data class UnknownBalance(val accountId:String,val date:String)
/** [count] is how many records, plans or bills one row stands for; [unknown] is what the missing fact does to the balances. */
data class FinancialAttention(val id:String,val kind:String,val accountId:String?,val sourceId:String,val reason:String,val scheduledDate:String?=null,val name:String?=null,
    val recurrenceId:String?=null,val count:Int=1,val unknown:List<UnknownBalance> = emptyList(),val ruleStartMode:String?=null)

/** A balance or plan that is already wrong comes before a forecast that cannot be worked out, a date to check last. */
private fun FinancialAttention.rank()=when(reason) {
    "RECORD_BEFORE_OPENING","OPENING_PLANS_EXCEED","SETTLED_WITH_REMAINDER","STATEMENT_ROWS_UNRECORDED","UNALLOCATED_CLEARING"->0
    "CLEARING_AFTER_DUE"->2
    else->1
}
fun BookSnapshot.financialAttention(f:FinancialGraph,asOf:String,timeline:CashTimeline,stalePlanIds:Set<String>):List<FinancialAttention> = buildList {
    val blocked=mutableSetOf<String>()
    for(a in accounts.filter{AccountType.valueOf(it.type).debt}) {
        val summary=financialAccountSummary(f,a.id,asOf,stalePlanIds)
        debtAttentionItems(a,f,summary,asOf).groupBy{it.reason}.forEach{(reason,rows)->
            add(FinancialAttention("debt:${a.id}:$reason","DEBT_ATTENTION",a.id,a.id,reason,count=rows.size))
            // These plans cannot be recalculated before the opening amounts agree.
            if(reason=="OPENING_PLANS_EXCEED")f.openingAllocations(a.id).mapTo(blocked){it.first.id}
        }
        val unallocated=unallocatedPrincipalByPayment(f,a.id).filterValues{it>0}
        if(repaymentPrincipalNeedingAllocation(f,a.id)>0)add(FinancialAttention("unallocated:${a.id}","RECORD",a.id,unallocated.keys.maxBy{visibleById.getValue(it).date},"UNALLOCATED_CLEARING",count=unallocated.size))
    }
    for(a in accounts.filterNot{AccountType.valueOf(it.type).debt}) {
        val early=recordsBeforeOpening(a).size
        if(early>0)add(FinancialAttention("early:${a.id}","RECORD_BEFORE_OPENING",a.id,a.id,"RECORD_BEFORE_OPENING",count=early))
    }
    expectedIncomes.filter{expectedIncomeNeedsReview(it)}.forEach{add(FinancialAttention("income-review:${it.id}","EXPECTED_INCOME",it.accountId,it.id,"INCOME_RECEIPT_CHANGED"))}
    timeline.steps.map{it.item}.filter{item->
        (item.accountId==null||item.accountDeltaMinor==null)&&
            !(item.kind=="BILL"&&(item.paidTowardEstimateMinor!=null||item.issue in setOf("PAYMENT_ACCOUNT_REQUIRED","PAYMENT_ACCOUNT_INACTIVE")))
    }.forEach{item->
        if(item.issue=="STALE_PLAN") {
            for(stale in item.stalePlanIds)if(stale !in blocked) {
                val plan=f.plans.first{it.id==stale}
                add(FinancialAttention("stale:$stale","STALE_PLAN",item.sourceId,stale,"STALE_PLAN",item.scheduledDate,plan.name))
            }
        }else add(FinancialAttention(item.id,item.kind,if(item.kind in setOf("REQUEST","CARD_RECURRENCE","BILL"))item.sourceId else item.accountId,item.sourceId,item.issue?:"UNKNOWN_AMOUNT",item.scheduledDate,item.name,item.recurrenceId,ruleStartMode=item.ruleStartMode))
    }
    for(row in appliedRepaymentAllocations().filter{it.billId!=null}) {
        val bill=f.bills.firstOrNull{it.id==row.billId}?:continue
        val payment=repayments.first{it.eventId==row.eventId}
        if(payment.clearingDate!!>asOf&&payment.clearingDate>bill.date)add(FinancialAttention("late:${row.id}","RECORD",payment.debtAccountId,payment.eventId,"CLEARING_AFTER_DUE"))
    }
}.distinctBy{it.id}.explainingUnknowns(timeline).bySeverity()

fun List<FinancialAttention>.bySeverity()=sortedBy{it.rank()}

/** Several of one kind on one account become one row, opening the earliest. */
fun List<FinancialAttention>.merged():List<FinancialAttention> = groupBy{if(it.accountId==null)it.id else "${it.accountId}/${it.kind}/${it.reason}/${it.ruleStartMode}"}.values.map{rows->
    // The same fixed cost in three months is still one thing to fix.
    if(rows.size==1)rows.single()else rows.minBy{it.scheduledDate.orEmpty()}.copy(count=rows.distinctBy{it.recurrenceId?:it.id}.size,unknown=rows.flatMap{it.unknown})
}

/** This attention row already explains why [item] has no usable amount. */
private fun FinancialAttention.covers(item:CashTimelineItem)=id==item.id||reason=="STALE_PLAN"&&sourceId in item.stalePlanIds

/** The first item an account's balance cannot get past belongs to one row, which then also tells from when. */
private fun List<FinancialAttention>.explainingUnknowns(timeline:CashTimeline):List<FinancialAttention> {
    val blocking=timeline.openings.mapNotNull{o->timeline.steps.firstOrNull{it.item.accountId==o.account.id&&it.baselineAfterMinor==null}?.item}
    val owners=blocking.mapNotNull{item->firstOrNull{it.covers(item)}?.let{it.id to UnknownBalance(item.accountId!!,item.date)}}.groupBy({it.first},{it.second})
    return map{row->owners[row.id]?.let{row.copy(unknown=it)}?:row}
}
