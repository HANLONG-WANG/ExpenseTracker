package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.files.StatementFile
import com.yohaku.expensetracker.data.files.StatementRow
import com.yohaku.expensetracker.domain.reconcile.*

// Picks for the batch buttons. They only fill the ordinary preview; nothing is written until the user confirms it,
// and every row can be left out there or undone on its own afterwards.

/** Same day, same amount and nothing that contradicts it. A guessed booking date on either side is not a contradiction. */
private fun StatementFile.identical(row:StatementRow,post:ReconcilePosting)=post.accountId==account_id && post.currency==row.settlement.currency &&
    post.direction==row.direction && postingDate(post)==row.date && post.amount.compareTo(row.settlement.amount.toBigDecimal())==0 &&
    (row.event_hint==null || post.kind==null || row.event_hint==post.kind) && !periodComponent(row) && !paymentConflict(row,post)

/** Open rows of [batchId] with exactly one identical free record, where that record is identical to no other open row of any original. */
internal fun List<StatementReviewProjection>.identicalPairs(batchId:String,postings:List<ReconcilePosting>):List<StatementAction.Associate> {
    val account=firstOrNull{it.batch.id==batchId}?.batch?.accountId?:return emptyList()
    val taken=flatMap{p->p.result.exact.map{it.postingId}+p.decisions.map{it.saved.postingId}}.toSet()
    val free=postings.filter{it.accountId==account&&it.postingId !in taken}
    val posted=free.groupBy{it.postedDate}
    val occurred=free.groupBy{it.occurredDate}
    val uses=mutableMapOf<String,Int>()
    val pairs=mutableListOf<StatementAction.Associate>()
    for(p in this){
        if(p.batch.accountId!=account)continue
        val reserved=p.batch.links().reservedOpeningRows(p.file)+p.result.exact.map{it.rowId}+p.decisions.map{it.saved.rowId}
        val dates=if(p.file.date_basis=="posted_date")posted else occurred
        for(row in p.rows){
            if(row.row_id in reserved)continue
            val matches=dates[row.date].orEmpty().filter{p.file.identical(row,it)}
            for(post in matches)uses[post.postingId]=(uses[post.postingId]?:0)+1
            if(p.batch.id==batchId&&matches.size==1)pairs+=StatementAction.Associate(row.row_id,matches.single().postingId)
        }
    }
    return pairs.filter{uses[it.posting]==1}
}

/** Unlinked purchases before the opening day that can be marked as part of the opening balance. A row with a record of its own is left alone,
 * and so is one in [billed], which belongs to a specific opening bill. */
internal fun StatementReviewProjection.openingMarks(account:AccountEntity,billed:Set<String> = emptySet()):List<StatementAction.Opening> {
    val used=billed+batch.links().reservedOpeningRows(file)+result.exact.map{it.rowId}+decisions.map{it.saved.rowId}+result.differences.map{it.rowId}
    return rows.filter{it.row_id !in used && account.openingEvidence(file,it)!=null}.map{StatementAction.Opening(it.row_id,true)}
}
