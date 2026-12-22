package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.domain.reconcile.periodComponent
import kotlinx.coroutines.flow.first

/** A card purchase listed by an original whose closing month is proven. */
internal data class StatementBillingLink(val batchId:String,val rowId:String,val postingId:String,val month:String)

/** Exact matches and valid saved associations. A later installment row says nothing about the purchase's own period. */
internal fun BookSnapshot.statementBillingLinks(reviews:List<StatementReviewProjection>):Set<StatementBillingLink> {
    val postings=reconciliationPostings().associateBy{it.postingId}
    return reviews.flatMap{p->
        val month=p.file.statedClosingMonth(cardRules)?:return@flatMap emptyList()
        val later=p.file.rows.filter(p.file::periodComponent).map{it.row_id}.toSet()
        (p.result.exact.map{it.rowId to it.postingId}+p.decisions.filter{it.active}.map{it.saved.rowId to it.saved.postingId})
            .filter{(row,posting)->row !in later && postings[posting]?.let{p->visibleById[p.eventId]?.let{p.credit&&it.accountId==p.accountId&&it.movableCardPurchase()}}==true}
            .map{(row,posting)->StatementBillingLink(p.batch.id,row,posting,month)}
    }.toSet()
}
internal suspend fun LedgerRepository.statementBillingLinks(s:BookSnapshot):Set<StatementBillingLink> {
    val files=db.fileWorkflowDao()
    val batches=files.statements(s.book.id).first()
    return if(batches.isEmpty())emptySet() else s.statementBillingLinks(s.reviewStatements(batches,files.decisions(s.book.id).first()))
}

/**
 * The original decides a card purchase's period: once a row lists it, the purchase records that closing month and its
 * forecast follows. Only links absent from [known] are applied, so handling one row never re-dates purchases settled
 * earlier; [events] narrows this to a just saved record and [except] keeps a month the user chose in this very save.
 * A purchase that may not move (see [billingMonthMove]) keeps its period and stays visible as a difference.
 */
internal suspend fun LedgerRepository.syncStatementBillingMonths(bookId:String,known:Set<StatementBillingLink> = emptySet(),
    events:Set<String>?=null,except:Set<String> = emptySet()) {
    val files=db.fileWorkflowDao()
    val batches=files.statements(bookId).first()
    if(batches.isEmpty())return
    val s=snapshot(requireNotNull(dao.book(bookId))).first()
    val reviews=s.reviewStatements(batches,files.decisions(bookId).first())
    val eventByPosting=s.storedPostings.associate{it.id to it.eventId}
    val byEvent=s.statementBillingLinks(reviews).groupBy{eventByPosting.getValue(it.postingId)}
    val targets=byEvent.mapNotNull{(event,links)->
        if(event in except || events!=null&&event !in events || links.all{it in known})return@mapNotNull null
        // Two originals naming different periods are a conflict for the user, not something to pick here.
        links.map{it.month}.distinct().singleOrNull()?.takeIf{it!=s.visibleById.getValue(event).cardBillingMonth}?.let{event to it}
    }
    if(targets.isEmpty())return
    val state=financialReviewState(bookId)
    val moved=mutableSetOf<String>()
    for((event,month) in targets) {
        val move=billingMonthMove(state,event,month) as? BillingMonthMove.Allowed ?: continue
        writeBillingMonthMove(state.ledger,move)
        if(s.cardRules.billingMonth(move.before)!=s.cardRules.billingMonth(move.event))moved+=event
    }
    // Saved associations froze the old billing month. Freeze the new one so they stay valid.
    val stale=reviews.flatMap{p->p.decisions.filter{it.active&&eventByPosting[it.saved.postingId] in moved}.map{p to it.saved}}
    if(stale.isEmpty())return
    val fresh=snapshot(requireNotNull(dao.book(bookId))).first()
    for((p,saved) in stale)bindStatementPosting(fresh,p.batch.id,p.file.rows.single{it.row_id==saved.rowId},saved.postingId,saved.note)
}

/** A purchase recorded after its original was imported takes that original's period, unless the form chose one. */
internal suspend fun LedgerRepository.followListedPeriods(bookId:String,saved:List<EventEntity>) {
    val events=saved.filter{it.cardBillingMonth==null&&it.movableCardPurchase()}.map{it.id}.toSet()
    if(events.isNotEmpty())syncStatementBillingMonths(bookId,events=events)
}
