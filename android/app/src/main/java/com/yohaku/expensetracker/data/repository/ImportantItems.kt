package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.json.Json

data class ImportantPayment(val item:CashTimelineItem,val outstandingMinor:Long?,val confirmed:Boolean)
data class ImportantBillGroupKey(val sourceId:String,val scheduledDate:String,val accountId:String?,val currency:String) {
    val stableKey:String get()="$sourceId:$scheduledDate:${accountId?:"none"}:$currency"
}
data class ImportantBillGroup(val key:ImportantBillGroupKey,val payments:List<ImportantPayment>) {
    val item:CashTimelineItem get()=payments.first().item
    val count:Int get()=payments.size
    val confirmedCount=payments.count{it.confirmed}
    val predictedCount=count-confirmedCount
    val hasUnconfirmed=predictedCount>0
    val outstandingMinor=payments.map{it.outstandingMinor}.knownTotal()
    val cashRequiredMinor=payments.map{p->p.item.amountMinor.takeIf{p.item.paidTowardEstimateMinor==null}}.knownTotal()
    val issues=payments.mapNotNull{it.item.issue}.distinct()
    val estimated=payments.any{it.item.estimated}||issues.isNotEmpty()
}

private fun List<Long?>.knownTotal():Long? = fold(0L as Long?){total,amount->
    if(total==null||amount==null)null else Math.addExact(total,amount)
}

/** Presentation/reminder groups only; the underlying obligations and cash timeline stay per bill. */
fun List<ImportantPayment>.billGroups():List<ImportantBillGroup> = filter{it.item.kind in setOf("BILL","REQUEST")}
    .groupBy{val i=it.item;ImportantBillGroupKey(i.sourceId,i.scheduledDate,i.accountId,i.currency)}
    .map{(key,payments)->ImportantBillGroup(key,payments)}

/**
 * Home "next payments": obligations that still need cash, one row per debt debit (card purchases share a row).
 * Paid-awaiting-clearing stays in important items; card recurrences without a resolved debit date stay with recurring/checks.
 */
fun List<ImportantPayment>.upcomingPaymentGroups():List<ImportantBillGroup> = filter{p->val i=p.item
        i.paidTowardEstimateMinor==null&&(i.amountMinor!=0L||i.issue=="FEE_PENDING")&&(i.kind!="CARD_RECURRENCE"||i.accountId!=null)}
    .groupBy{val i=it.item;if(i.kind=="RECURRENCE")ImportantBillGroupKey(i.id,i.scheduledDate,i.accountId,i.currency)
        else ImportantBillGroupKey(i.sourceId,i.scheduledDate,i.accountId,i.currency)}
    .map{(key,payments)->ImportantBillGroup(key,payments)}
    .sortedWith(compareBy<ImportantBillGroup>{it.key.scheduledDate}.thenBy{it.estimated}.thenBy{it.key.stableKey})

data class FinancialDeadline(val accountId:String,val accountName:String,val currency:String,val planName:String,
    val billDate:String,val outstandingMinor:Long,val deadline:ChangeDeadline)

/** Payment already recorded but awaiting clearing remains an obligation, even with no more cash needed. */
fun BookSnapshot.importantPayments(f:FinancialGraph,timeline:CashTimeline):List<ImportantPayment> = timeline.steps
    .map{it.item}.filter{it.kind in listOf("REQUEST","BILL","RECURRENCE","CARD_RECURRENCE")}.map{item->
        val bill=if(item.kind=="BILL")f.bills.first{it.id==item.id.removePrefix("bill:")}else null
        val outstanding=if(bill==null)item.amountMinor else billOutstanding(bill).knownTotalMinor
        ImportantPayment(item,outstanding,bill?.confirmed==true||item.kind=="REQUEST"&&!item.estimated)
    }

/** The effective version replaces its earlier deadlines; paid or retired obligations disappear. */
fun BookSnapshot.financialDeadlines(f:FinancialGraph,asOf:String,through:String):List<FinancialDeadline> {
    val latest=f.rules.filter{it.effectiveFrom<=asOf}.groupBy{it.accountId to it.mode}.values
        .map{it.maxWith(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenBy{it.version})}
        .sortedWith(compareByDescending<FinancialRuleEntity>{it.effectiveFrom}.thenByDescending{it.version})
    return latest.flatMap{row->
        val account=accounts.first{it.id==row.accountId}
        Json.decodeFromString<FinancialRuleVersion>(row.json).deadlines.mapNotNull{deadline->
            val bill=f.bills.firstOrNull{it.id==deadline.billId&&it.active&&f.plans.any{p->p.id==it.planId&&p.active&&p.accountId==row.accountId}}?:return@mapNotNull null
            val outstanding=billOutstanding(bill)
            if(outstanding.totalMinor<=0||outstanding.principalMinor==0L||deadline.date>through)return@mapNotNull null
            FinancialDeadline(account.id,account.name,account.currency,f.plans.first{it.id==bill.planId}.name,bill.date,outstanding.totalMinor,deadline)
        }
    }.distinctBy{it.deadline.billId to it.deadline.changeType}.sortedBy{it.deadline.instant()}
}
