package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*

internal fun AppViewModel.startStatementSupplement(s:BookSnapshot,seed:StatementSupplementSeed) {
    val origin=seed.batchId?.let{StatementEntryOrigin(it,seed.row.row_id,seed.accountId,seed.kind,seed.occurredDate,seed.postedDate,seed.originalEventId)}
    val draft=s.statementSupplementDraft(seed).copy(statementOrigin=origin)
    selectedStatementBatch.value=seed.batchId
    statementReturn.value=seed
    entryReturnRoute.value=route.value
    entry.value=draft
    navigate(if(draft.kind in listOf(EntryKind.EXPENSE,EntryKind.INCOME))"category-picker"else "entry")
    persistDraft(s.book.id);markEntryBaseline()
}
internal fun AppViewModel.startStatementActual(s:BookSnapshot,seed:StatementActualSeed) {
    val event=s.visibleEvents.first{it.id==seed.eventId}
    if(event.kind==EntryKind.TRANSFER.name)editEntry(s,event)else confirmActual(s,event)
    val d=s.statementActualDraft(seed)
    changeEntry(s.book.id,d.copy(statementOrigin=seed.batchId?.let{StatementEntryOrigin(it,seed.row.row_id,seed.accountId,d.kind,d.date,seed.postedDate,
        d.originalEventId,requireNotNull(seed.postingId))}))
}
