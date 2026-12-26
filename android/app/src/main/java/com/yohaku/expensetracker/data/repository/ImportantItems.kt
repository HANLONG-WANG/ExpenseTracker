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
    val cashRequiredMinor=payments.map{it.item}.filter{it.needsFunding}.map{it.amountMinor.takeUnless{n->n==0L && it.issue=="FEE_PENDING"}}.knownTotal()
    val cashEstimated=payments.any{it.item.needsFunding&&it.item.estimated}
    val issues=payments.mapNotNull{it.item.issue}.distinct()
    val estimated=payments.any{it.item.estimated}||issues.isNotEmpty()
}

private fun List<Long?>.knownTotal():Long? = fold(0L as Long?){total,amount->
    if(total==null||amount==null)null else Math.addExact(total,amount)
}

/** One fixed cost: every month that lacks the same fact is one thing to fill in, so only the first is shown. */
data class RecurringRow(val payments:List<ImportantPayment>) {
    val payment get()=payments.minBy{it.item.scheduledDate}
    val count get()=payments.size
    val items get()=payments.map{it.item}
}
fun List<ImportantPayment>.recurringRows():List<RecurringRow> = filter{it.item.kind in setOf("RECURRENCE","CARD_RECURRENCE")}
    .groupBy{p->p.item.recurrenceId?.takeIf{p.item.accountDeltaMinor==null}?.let{it+"/"+p.item.issue}?:p.item.id}.values.map(::RecurringRow)

/** What is left to list below the payments: a row for the same item would repeat it with the same destination. */
fun List<FinancialAttention>.besides(payments:List<ImportantPayment>):List<FinancialAttention> = payments.map{it.item.id}.toSet().let{listed->filterNot{it.id in listed}}

/** Presentation/reminder groups only; the underlying obligations and cash timeline stay per bill. */
fun List<ImportantPayment>.billGroups():List<ImportantBillGroup> = filter{it.item.kind in setOf("BILL","BILL_GROUP","REQUEST")}
    .groupBy{it.item.debitKey()}
    .map{(key,payments)->ImportantBillGroup(key,payments)}

private val CashTimelineItem.awaitingConfirmation get()=paidTowardEstimateMinor!=null||amountMinor==0L&&issue=="PENDING_CLEARING"
/** Money still to be found; a payment already made ("PAID") only stays listed. */
internal val CashTimelineItem.needsFunding get()=kind!="PAID"&&!awaitingConfirmation&&(amountMinor!=0L||issue=="FEE_PENDING")
private fun CashTimelineItem.debitKey()=ImportantBillGroupKey(if(kind=="RECURRENCE")id else sourceId,scheduledDate,accountId,currency)
private fun CashTimelineItem.paymentKey()=when(kind) {
    "BILL","BILL_GROUP","REQUEST","RECURRENCE"->debitKey()
    "CARD_RECURRENCE"->if(accountId!=null)debitKey()else null
    else->null
}

sealed interface OutlookRow {
    data class Single(val item:CashTimelineItem):OutlookRow
    data class Group(val key:ImportantBillGroupKey,val members:List<CashTimelineItem>):OutlookRow {
        val funding=members.filter{it.needsFunding}
        val paid=members.filter{it.awaitingConfirmation}
        val cashRequiredMinor=funding.map{it.amountMinor}.knownTotal()
        val accountDeltaMinor=funding.map{it.accountDeltaMinor}.knownTotal()
        val cashEstimated=funding.any{it.estimated}
    }
}

fun List<CashTimelineItem>.outlookRows():List<OutlookRow> {
    val groups=filter{it.needsFunding||it.awaitingConfirmation}.groupBy{it.paymentKey()}
    val emitted=mutableSetOf<ImportantBillGroupKey>()
    return mapNotNull{item->
        val key=item.paymentKey()
        when {
            key!=null&&(item.needsFunding||item.awaitingConfirmation)->
                if(emitted.add(key))OutlookRow.Group(key,groups.getValue(key))else null
            item.accountDeltaMinor!=0L||item.kind=="REQUEST"||item.issue=="PENDING_POSTING"->OutlookRow.Single(item)
            else->null
        }
    }
}

fun CashTimeline.upcomingPaymentGroups(listedElsewhere:(CashTimelineItem)->Boolean={false})=steps.map{it.item}.filterNot(listedElsewhere).outlookRows().filterIsInstance<OutlookRow.Group>()
    .filter{it.funding.isNotEmpty()}
    .sortedWith(compareBy<OutlookRow.Group>{it.key.scheduledDate}.thenBy{g->g.funding.any{it.estimated||it.issue!=null}}.thenBy{it.key.stableKey})
    .take(3)

internal fun BookSnapshot.pendingPostingKind(item:CashTimelineItem,asOf:String)=
    if(item.kind in listOf("ACTUAL","TRANSFER")&&item.issue=="PENDING_POSTING"&&item.scheduledDate<=asOf)visibleById[item.sourceId]?.kind else null

internal fun BookSnapshot.paymentsFor(item:CashTimelineItem):List<EventEntity> {
    val bills=if(item.kind=="BILL")listOf(item.id.removePrefix("bill:")) else item.periodBillIds
    val allocated=repaymentAllocations.filter{it.billId in bills}.map{it.eventId}
    val period=repayments.filter{it.debtAccountId==item.sourceId &&
        (item.id=="request:"+it.requestId || it.periodPaymentDate==item.scheduledDate && visibleById[it.eventId]?.accountId==item.accountId)}.map{it.eventId}
    return (allocated+period).distinct().mapNotNull(visibleById::get)
}

/** Debt-currency credit attributed to these obligations, counted once per allocation or period. */
internal fun BookSnapshot.paidFor(items:List<CashTimelineItem>):Long? {
    if(items.none{it.kind in setOf("BILL","BILL_GROUP","REQUEST")})return null
    val ids=items.flatMap{if(it.kind=="BILL")listOf(it.id.removePrefix("bill:")) else it.periodBillIds}.toSet()
    val period=repayments.filter{p->p.periodCreditMinor!=null && items.any{i->i.sourceId==p.debtAccountId &&
        i.scheduledDate==p.periodPaymentDate && i.accountId==visibleById[p.eventId]?.accountId &&
        (i.id=="request:"+p.requestId || i.kind=="BILL_GROUP"&&p.requestId==null)}}
    return (allocatedPayments(ids).orEmpty().sumOf{it.minor}+period.sumOf{requireNotNull(it.periodCreditMinor)}).takeIf{it>0}
}

internal fun BookSnapshot.paidTimelineItem(event:EventEntity,debtId:String):CashTimelineItem {
    val amount=accountMoney(event)
    val date=storedPostingsByEvent[event.id].orEmpty().find{it.accountId==event.accountId&&it.deltaMinor<0}?.date?:event.date
    return CashTimelineItem("payment:"+event.id,"PAID",debtId,date,accounts.first{it.id==debtId}.name,event.accountId,
        amount.currency.name,amount.minor,false,0)
}

internal fun BookSnapshot.calendarRows(timeline:CashTimeline,month:String):List<OutlookRow>{
    val listed=timeline.steps.map{it.item}.filter{it.date.startsWith(month)&&pendingPostingKind(it,timeline.asOf) !in listOf("INCOME","EXPENSE")}
    val calendar=listed.outlookRows()
    val represented=calendar.flatMap{when(it){is OutlookRow.Single->listOf(it.item);is OutlookRow.Group->it.members}}.filter{it.kind in setOf("BILL","BILL_GROUP","REQUEST") && !it.needsFunding}
        .flatMap(::paymentsFor).map{it.id}.toSet()
    // A recorded repayment whose money has not left yet is already in the timeline as that movement; it is not "paid" as well.
    val leaving=listed.filter{it.kind=="ACTUAL"}.map{it.sourceId}.toSet()
    val payments=repayments.filterNot{it.eventId in represented||it.eventId in leaving}.mapNotNull{p->visibleById[p.eventId]?.let{paidTimelineItem(it,p.debtAccountId)}}.filter{it.date.startsWith(month)}
    return (calendar+payments.map{OutlookRow.Single(it)}).sortedBy{when(it){is OutlookRow.Single->it.item.scheduledDate;is OutlookRow.Group->it.key.scheduledDate}}
}

/** Only a payment with an actual due date can be overdue. An unscheduled card purchase still carries its purchase date. */
internal fun CashTimelineItem.overdueAsOf(asOf:String)=scheduledDate<asOf&&needsFunding&&when(kind) {
    "REQUEST","BILL","BILL_GROUP","RECURRENCE"->true
    "CARD_RECURRENCE"->accountId!=null
    else->false
}
internal fun BookSnapshot.isOverdue(row:OutlookRow,asOf:String)=when(row) {
    is OutlookRow.Single->row.item.overdueAsOf(asOf)
    is OutlookRow.Group->row.funding.any{it.overdueAsOf(asOf)}
}

data class FinancialDeadline(val accountId:String,val accountName:String,val currency:String,val planName:String,
    val billDate:String,val outstandingMinor:Long,val deadline:ChangeDeadline)

/** Payment already recorded but awaiting clearing remains an obligation, even with no more cash needed. */
fun BookSnapshot.importantPayments(f:FinancialGraph,timeline:CashTimeline):List<ImportantPayment> = timeline.steps
    .map{it.item}.filter{it.kind in listOf("REQUEST","BILL","BILL_GROUP","RECURRENCE","CARD_RECURRENCE")}.map{item->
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
