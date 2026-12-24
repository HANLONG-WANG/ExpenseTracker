package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.StatementRow
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.postingDate

internal data class PeriodDifferenceRow(val name:String,val date:String,val minor:Long,val eventId:String?=null)
/** Why an original's total differs from the ledger's for the same debit. Amounts are signed as original minus ledger. */
internal data class PeriodDifference(val totalMinor:Long,val originalOnly:List<PeriodDifferenceRow>,val ledgerOnly:List<PeriodDifferenceRow>,
    val changed:List<PeriodDifferenceRow>,val openingMinor:Long) {
    val unexplainedMinor:Long get()=totalMinor-(originalOnly+ledgerOnly+changed).sumOf{it.minor}-openingMinor
}

/** [source] is the reviewed original of this debit; rows it already matched need no explanation. */
internal fun BookSnapshot.periodDifference(f:FinancialGraph,source:StatementReviewProjection,paymentDate:String,originalMinor:Long,ledgerMinor:Long):PeriodDifference {
    val file=source.file
    val account=accounts.first{it.id==file.account_id}
    val unit=Currency.valueOf(account.currency)
    val rows=file.rows.associateBy{it.row_id}
    val postings=reconciliationPostings().associateBy{it.postingId}
    fun minor(row:StatementRow)=Money.parse(row.settlement.amount,unit).minor*if(row.direction=="out")1 else -1
    fun posted(id:String)=postings.getValue(id).let{Money(unit,it.amount.movePointRight(unit.scale).longValueExact()).minor*if(it.direction=="out")1 else -1}
    fun line(row:StatementRow,minor:Long=minor(row))=PeriodDifferenceRow(row.summary,row.date,minor)
    val opening=openingCheck(account,source,f,paymentDate)
    val listed=opening.listed.keys
    val taken=mutableSetOf<String>()
    val changed=mutableListOf<PeriodDifferenceRow>()
    val missing=source.result.statementOnly.toMutableList()
    fun compare(rowId:String,postingId:String) {
        val row=rows.getValue(rowId);val delta=minor(row)-posted(postingId)
        if(delta!=0L)changed+=line(row,delta).copy(eventId=postings.getValue(postingId).eventId)
    }
    for(row in source.result.differences.filter{it.rowId !in listed}) {
        val candidate=row.candidatePostingIds.firstOrNull{it !in taken}
        if(candidate==null)missing+=row.rowId else {taken+=candidate;compare(row.rowId,candidate)}
    }
    source.decisions.filter{it.active&&it.saved.postingId in postings}.forEach{compare(it.saved.rowId,it.saved.postingId)}
    // Matched, but the ledger bills the purchase in another period.
    missing+=source.periodConflicts.keys
    return PeriodDifference(originalMinor-ledgerMinor,missing.distinct().filter{it !in listed}.map{line(rows.getValue(it))}.sortedBy{it.date},
        source.result.ledgerOnly.filter{postings.getValue(it).kind!="repayment"}.map{id->
            postings.getValue(id).let{PeriodDifferenceRow(it.merchant,file.postingDate(it),-posted(id),it.eventId)}}.sortedBy{it.date},
        changed.sortedBy{it.date},opening.expected?.let{it-(opening.bill?.principalMinor?:0)}?:0)
}
