package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import java.lang.Math.addExact
import java.lang.Math.subtractExact

// Facts about one account that cannot all be true. A check that lacks a fact stays silent.

/** [deltaMinor] is what the record adds to or takes from this account. */
internal data class EarlyRecord(val event:EventEntity,val deltaMinor:Long)

/**
 * Records from before the account's opening day that still move its balance, so the opening amount counts them again.
 * An opening of zero contains nothing to count twice: that ledger was filled in from the start. A record posted on or
 * after the opening day was not in the opening amount either.
 */
internal fun BookSnapshot.recordsBeforeOpening(a:AccountEntity):List<EarlyRecord> {
    if(!a.active||a.openingMinor==0L)return emptyList()
    return postings.filter{it.accountId==a.id&&it.confirmed&&it.deltaMinor!=0L&&it.date<a.openingDate}
        .groupBy{it.eventId}.mapNotNull{(id,rows)->visibleById[id]?.let{EarlyRecord(it,rows.fold(0L){sum,p->addExact(sum,p.deltaMinor)})}}
        .filter{it.event.date<a.openingDate&&!it.event.historicalIncluded}.sortedBy{it.event.date}
}

/** Plans and contracts that still expect principal or charges after the account's own balance reached zero. */
internal fun BookSnapshot.settledRemainders(a:AccountEntity,f:FinancialGraph,summary:FinancialAccountSummary,asOf:String):List<DebtAttentionItem> {
    if(!a.active||a.openingDate>asOf)return emptyList()
    val entries=storedPostings.filter{it.accountId==a.id&&it.eventId in visibleById}
    // A purchase still being settled or dated later is owed all the same; a repayment counts once it has cleared.
    val owed=entries.filter{it.deltaMinor>0||it.confirmed&&it.date<=asOf}.fold(a.openingMinor){sum,p->addExact(sum,p.deltaMinor)}
    // A payment nobody allocated, or a plan waiting to be recalculated, is already listed as the cause.
    if(owed>0||repaymentPrincipalNeedingAllocation(f,a.id)!=0L||summary.rows.any{it.cashIssue=="STALE_PLAN"})return emptyList()
    // The issuer still collects a confirmed amount, and a refund can clear the balance before the bill it belongs to.
    val credits=entries.filter{it.confirmed&&it.deltaMinor<0&&visibleById.getValue(it.eventId).kind!="REPAYMENT"}.fold(0L){sum,p->subtractExact(sum,p.deltaMinor)}
    val planned=summary.rows.fold(0L){sum,row->addExact(sum,row.outstanding.principalMinor?.coerceAtLeast(0)?:0)}
    val covered=summary.requests.flatMap{it.covered}.toSet()
    val plans=summary.cashRows.filter{row->
        val principal=row.outstanding.principalMinor
        !row.bill.confirmed&&row.bill.id !in covered&&(row.rollingMinor?:0)>0&&principal!=null&&(principal==0L||planned>credits)
    }.groupBy{it.plan.id}.map{(id,rows)->DebtAttentionItem("SETTLED_WITH_REMAINDER",planId=id,principal=rows.fold(0L){sum,row->addExact(sum,row.rollingMinor!!)})}
    if(summary.rows.any{it.bill.confirmed&&it.outstanding.principalMinor!=0L})return plans
    val listed=plans.map{it.planId}.toSet()
    return plans+contracts.filter{c->c.accountId==a.id&&f.poolOf(c)?.id !in listed&&
        f.plans.none{it.id in listed&&(it.sourceEventId!=null&&it.sourceEventId==c.fundingEventId||f.contractPlans.any{link->link.contractId==c.id&&link.planId==it.id})}}
        .mapNotNull{c->contractRemaining(f,c).takeIf{it>credits}?.let{DebtAttentionItem("SETTLED_WITH_REMAINDER",contract=c,principal=it)}}
}

/** One account's rows that its originals show and the ledger does not have, with the latest cycle holding some. */
internal data class UnrecordedStatementRows(val period:StatementDuePeriod,val count:Int)

/** [periods] are the cycles the user is already reminded to check. A row with a possible record is a match to decide, not a missing record. */
internal fun StatementEvidence.unrecordedRows(periods:List<StatementDuePeriod>):List<UnrecordedStatementRows> {
    val byBatch=reviews.associateBy{it.batch.id}
    val opened=snapshot.accounts.filter{it.active}.associate{it.id to it.openingDate}
    return periods.filter{it.accountId in opened}.groupBy{it.accountId}.values.mapNotNull{own->
        val rows=own.flatMap{period->period.todos.rows.mapNotNull{key->
            val review=byBatch.getValue(key.batchId)
            // Before the opening day it belongs to the opening amount, which the statement itself asks about.
            review.rows.firstOrNull{it.row_id==key.rowId&&key.rowId in review.result.statementOnly&&it.date>=opened.getValue(period.accountId)}?.let{Triple(period,key.batchId,it)}
        }}
        if(rows.isEmpty())return@mapNotNull null
        // Overlapping originals repeat the same movement: count it as often as one of them lists it.
        val count=rows.groupBy{(_,_,row)->listOf(row.date,row.direction,row.settlement,row.summary)}.values.sumOf{same->same.groupingBy{it.second}.eachCount().values.max()}
        UnrecordedStatementRows(rows.first().first,count)
    }
}
