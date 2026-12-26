package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.lang.Math.addExact
import java.lang.Math.subtractExact

/** Original currency is retained even when the debit-account conversion is not known. */
@kotlinx.serialization.Serializable data class CashTimelineItem(val id:String,val kind:String,val sourceId:String,val date:String,val name:String,
    val accountId:String?,val currency:String,val amountMinor:Long?,val incoming:Boolean,
    val accountDeltaMinor:Long?,val estimated:Boolean=false,val issue:String?=null,val scheduledDate:String=date,val referenceRate:ReferenceRateSnapshot?=null,
    val lowerBoundMinor:Long?=null,val paidTowardEstimateMinor:Long?=null,
    val requestCoverage:String?=null,val requestAmountSource:String?=null,val pendingRequestDetails:Boolean=false,val periodBillIds:List<String> = emptyList(),val planOrigin:String?=null,val recurrenceId:String?=null,
    val stalePlanIds:List<String> = emptyList(),val ruleStartMode:String?=null)
@kotlinx.serialization.Serializable data class CashTimelineStep(val item:CashTimelineItem,val baselineAfterMinor:Long?,val includingIncomeAfterMinor:Long?,val baselineEstimated:Boolean=false,val includingEstimated:Boolean=false)
@kotlinx.serialization.Serializable data class CashAccountOpening(val account:AccountEntity,val actualMinor:Long)
@kotlinx.serialization.Serializable data class CashTimeline(val asOf:String,val through:String,val openings:List<CashAccountOpening>,val steps:List<CashTimelineStep>)

/** Physical cash as of a date; confirmed future postings enter the timeline exactly once. */
fun BookSnapshot.cashBalanceAt(account:AccountEntity,date:String):Long = postings.filter{it.accountId==account.id&&it.date<=date}
    .fold(if(account.openingDate<=date)account.openingMinor else 0L){sum,p->addExact(sum,p.deltaMinor)}

fun BookSnapshot.cashTimeline(finance:FinancialGraph?,asOf:LocalDate,through:LocalDate,stalePlanIds:Set<String> = emptySet(),referenceRates:List<ReferenceRateSnapshot> = emptyList(),orderKey:(CashTimelineItem)->String = {it.id}):CashTimeline {
    val today=asOf.toString();val end=through.toString()
    val funds=accounts.filter{!AccountType.valueOf(it.type).debt}
    val fundIds=funds.map{it.id}.toSet();val live=visibleEvents.associateBy{it.id}
    val items=mutableListOf<CashTimelineItem>()
    fun add(item:CashTimelineItem){val next=item.copy(date=maxOf(item.date,today));if(next.date<=end)items+=next}
    for(a in funds.filter{it.openingDate>today})add(CashTimelineItem("opening:${a.id}","OPENING",a.id,a.openingDate,a.name,a.id,a.currency,kotlin.math.abs(a.openingMinor),a.openingMinor>=0,a.openingMinor))
    for(p in storedPostings.filter{it.eventId in live&&it.accountId in fundIds&&(it.date>today||!it.confirmed)}) {
        val e=live.getValue(p.eventId)
        add(CashTimelineItem("posting:${p.id}",if(transfers.any{it.eventId==e.id})"TRANSFER"else "ACTUAL",e.id,p.date,e.merchant.ifBlank{e.note.ifBlank{e.kind}},p.accountId,p.currency,kotlin.math.abs(p.deltaMinor),p.deltaMinor>0,p.deltaMinor,!p.confirmed,if(!p.confirmed)"PENDING_POSTING"else null))
    }
    val pending=copy(occurrences=forecastOccurrences(asOf,through)).pendingOccurrences()
    val occurrenceDebits=mutableMapOf<String,List<CashTimelineItem>>()
    for(o in pending) {
        val a=accounts.first{it.id==o.accountId}
        val forecast=if(a.type==AccountType.CREDIT.name)cardRecurrenceForecast(o,finance,asOf,referenceRates)
        else listOf(CashTimelineItem("occurrence:${o.id}","RECURRENCE",o.id,o.scheduledDate,o.name,o.accountId,o.currency,o.amountMinor,false,
            o.amountMinor?.takeIf{a.id in fundIds&&a.active&&a.currency==o.currency}?.let{Math.negateExact(it)},o.estimated,
            when{a.id !in fundIds->"DEBT_PAYMENT_UNSCHEDULED";!a.active->"PAYMENT_ACCOUNT_INACTIVE";o.amountMinor==null->"UNKNOWN_AMOUNT";a.currency!=o.currency->"UNKNOWN_CONVERSION";else->null},recurrenceId=o.recurrenceId))
        occurrenceDebits[o.id]=forecast.filter{it.date<=end}
        forecast.forEach(::add)
    }
    for(r in reserves.filter{it.active&&reserveRemaining(it)>0&&activities.any{a->a.id==it.activityId&&!a.ended}}) {
        val amount=reserveAccountRemaining(r)
        // The linked pending fixed payment already consumes this portion of this same cash pool.
        val debits=occurrenceDebits[r.occurrenceId].orEmpty().filter{it.accountId==r.accountId}
        val covered=debits.fold(0L){sum,item->subtractExact(sum,item.accountDeltaMinor?:0L)}
        val held=amount?.minor?.let{(it-covered).coerceAtLeast(0)}
        if(held==0L)continue
        val issue=when{r.accountId !in fundIds->"RESERVE_ACCOUNT_REQUIRED";accounts.first{it.id==r.accountId}.active.not()->"PAYMENT_ACCOUNT_INACTIVE";amount==null->"UNKNOWN_CONVERSION";debits.any{it.accountDeltaMinor==null}->"UNKNOWN_AMOUNT";else->null}
        add(CashTimelineItem("reserve:${r.id}","RESERVE",r.activityId,r.date,r.name,r.accountId,amount?.currency?.name?:book.currency,held?:reserveRemaining(r),false,if(issue==null)held?.let{Math.negateExact(it)}else null,true,issue))
    }
    val billRows=finance?.let{f->val raw=statementRows(f,f.plans.filter{p->p.active},stalePlanIds,today,referenceRates)
        periodCashRows(f,raw,periodRefunds(f,raw))}.orEmpty()
    val requests=finance?.let{periodFunding(it,billRows,asOf)}.orEmpty()
    repaymentTimelineItems(billRows,requests,today,referenceRates).forEach(::add)
    for(e in expectedIncomes.filter{it.status=="PENDING"}) {
        val a=accounts.first{it.id==e.accountId}
        val savedRate=e.accountEstimateJson?.let{Json.decodeFromString<List<ReferenceRateSnapshot>>(it).single()}
        val rate=if(e.accountMinor!=null)savedRate else referenceRates.filter{it.base.name==e.currency&&it.quote.name==a.currency&&it.date<=today}.maxByOrNull{it.date}
        val converted=e.accountMinor?:rate?.convert(Money(Currency.valueOf(e.currency),e.amountMinor))?.minor
        add(CashTimelineItem("income:${e.id}","EXPECTED_INCOME",e.id,e.date,e.name,e.accountId,e.currency,e.amountMinor,true,
            if(!a.active)null else if(e.currency==a.currency)e.amountMinor else converted,true,if(!a.active)"PAYMENT_ACCOUNT_INACTIVE"else if(e.currency!=a.currency&&converted==null)"UNKNOWN_CONVERSION"else if(rate!=null)"REFERENCE_CONVERSION"else null,referenceRate=rate))
    }
    val opening=funds.map{CashAccountOpening(it,cashBalanceAt(it,today))}
    val baseline=opening.associate{it.account.id to (it.actualMinor as Long?)}.toMutableMap()
    val including=baseline.toMutableMap()
    // Dates have no intra-day bank execution order. Debits precede credits conservatively.
    val sorted=items.sortedWith(compareBy<CashTimelineItem>{it.date}.thenBy{if(it.incoming)1 else 0}.thenBy(orderKey))
    val baseEstimated=mutableSetOf<String>();val includingEstimated=mutableSetOf<String>()
    val steps=sorted.map{item->
        if(item.accountId in fundIds) {
            val id=item.accountId!!
            if(item.estimated||item.referenceRate!=null){includingEstimated+=id;if(item.kind!="EXPECTED_INCOME")baseEstimated+=id}
            if(item.kind!="EXPECTED_INCOME")baseline[id]=baseline[id]?.let{n->item.accountDeltaMinor?.let{addExact(n,it)}}
            including[id]=including[id]?.let{n->item.accountDeltaMinor?.let{addExact(n,it)}}
        }
        CashTimelineStep(item,baseline[item.accountId],including[item.accountId],item.accountId in baseEstimated,item.accountId in includingEstimated)
    }
    return CashTimeline(today,end,opening,steps)
}


internal fun BookSnapshot.repaymentTimelineItems(billRows:List<FinancialStatementRow>,requests:List<RequestFunding>,
    today:String,referenceRates:List<ReferenceRateSnapshot> = emptyList()):List<CashTimelineItem> {
    val funds=accounts.filter{!AccountType.valueOf(it.type).debt}
    val live=visibleById
    val items=mutableListOf<CashTimelineItem>()
    val coveredBills=requests.flatMap{it.covered}.toSet()
    for(funding in requests) {
        val r=funding.request
        val bank=funds.find{it.id==r.paymentAccountId}
        val rate=bank?.takeIf{it.currency!=r.currency}?.let{a->referenceRates.filter{it.base.name==r.currency&&it.quote.name==a.currency&&it.date<=today}.maxByOrNull{it.date}}
        val amount=funding.minor
        val debit=when {
            amount==0L->0L
            bank?.active!=true||amount==null->null
            bank.currency==r.currency->amount
            else->rate?.convert(Money(Currency.valueOf(r.currency),amount))?.minor
        }
        val issue=when {
            amount==0L->null
            bank==null->"PAYMENT_ACCOUNT_REQUIRED"
            !bank.active->"PAYMENT_ACCOUNT_INACTIVE"
            amount==null->"PENDING_CLEARING_AMOUNT"
            debit==null->"UNKNOWN_CONVERSION"
            rate!=null->"REFERENCE_CONVERSION"
            else->null
        }
        items.add(CashTimelineItem("request:"+r.requestId,"REQUEST",r.accountId,r.paymentDate,
            accounts.first{it.id==r.accountId}.name+" · "+r.originalPeriod,bank?.id,r.currency,amount,false,
            debit?.let(Math::negateExact),funding.estimated||rate!=null,issue,referenceRate=rate,requestCoverage=r.coverage,
            requestAmountSource=if(funding.platform)"platform" else "local",pendingRequestDetails=funding.pendingDetails,periodBillIds=funding.covered.sorted()))
    }
    for(row in billRows) {
        if(row.bill.id in coveredBills)continue
        // A fully refunded purchase is still charged first when its refund posts to a later statement.
        val chargedBeforeRefund=row.bill.totalMinor==0L&&row.bill.date>=today&&(row.rollingMinor?:0L)>0L
        if(!row.outstanding.hasUnpaidObligation&&!chargedBeforeRefund)continue
        val b=row.bill;val plan=row.plan
        val account=funds.firstOrNull{it.id==row.cashAccountId}
        val remaining=row.rollingMinor
        val rate=account?.takeIf{it.currency!=plan.currency}?.let{a->referenceRates.filter{it.base.name==plan.currency&&it.quote.name==a.currency&&it.date<=today}.maxByOrNull{it.date}}
        val covered=b.confirmed&&remaining==0L
        val issue=row.cashIssue?:rate?.let{"REFERENCE_CONVERSION"}
        val delta=when {
            covered->0L
            account?.active!=true||remaining==null->null
            account.currency==plan.currency->Math.negateExact(remaining)
            else->rate?.convert(Money(Currency.valueOf(plan.currency),remaining))?.minor?.let{Math.negateExact(it)}
        }
        items.add(CashTimelineItem("bill:${b.id}","BILL",plan.accountId,b.date,plan.name,row.cashAccountId,plan.currency,remaining,false,
            delta,!covered&&(!b.confirmed||rate!=null||row.cashIssue=="PENDING_CLEARING_AMOUNT"),issue,referenceRate=rate,lowerBoundMinor=row.lowerBoundMinor,paidTowardEstimateMinor=row.paidTowardEstimateMinor,planOrigin=plan.origin,
            stalePlanIds=if(issue=="STALE_PLAN")listOf(plan.id)else emptyList()))
    }
    // An explicitly period-only debit offsets the group once, without assigning any individual bill.
    val periodPayments=repayments.filter{it.periodCreditMinor!=null && it.requestId==null && it.eventId in live && requests.none{q->q.request.coverage=="period" && q.request.accountId==it.debtAccountId && q.request.paymentDate==it.periodPaymentDate && q.request.paymentAccountId==live[it.eventId]?.accountId}}
        .groupBy{Triple(it.debtAccountId,live.getValue(it.eventId).accountId,it.periodPaymentDate)}
    for((key,payments) in periodPayments){
        val bills=items.filter{it.kind=="BILL" && it.sourceId==key.first && it.accountId==key.second && it.scheduledDate==key.third}
        if(bills.isEmpty())continue
        val first=bills.first()
        val stale=bills.flatMap{it.stalePlanIds}.distinct()
        val due=bills.map{it.amountMinor}.knownTotal()?.let{(it-payments.sumOf{p->p.periodCreditMinor!!}).coerceAtLeast(0)}
        items.removeAll(bills.toSet())
        items+=first.copy(id="period:${key.first}:${key.second}:${key.third}",kind="BILL_GROUP",planOrigin=null,name=accounts.first{it.id==key.first}.name,
            amountMinor=due,accountDeltaMinor=due?.let(Math::negateExact),estimated=bills.any{it.estimated},paidTowardEstimateMinor=null,
            issue=if(stale.isNotEmpty())"STALE_PLAN"else first.issue,stalePlanIds=stale,
            periodBillIds=bills.map{it.id.removePrefix("bill:")})
    }
    return items
}
