package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.FileProtocols
import com.yohaku.expensetracker.data.files.StatementRow
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** [confirmed]: this wording was already filed under the merchant before. Otherwise it only contains the merchant's name. */
data class StatementMerchant(val merchant:MerchantEntity,val confirmed:Boolean)

/**
 * What each statement wording turned out to be: normalized summary -> merchant id. Nothing extra is stored; saving a purchase under a
 * merchant is the confirmation. Rows linked to a purchase count, and so do older supplements, which kept the original wording as their note.
 * The most recent purchase decides when one wording was filed under two merchants.
 */
fun BookSnapshot.statementMerchantAliases(linked:List<Pair<StatementRow,String>>):Map<String,String> {
    val live=visibleEvents.filter{it.kind==EntryKind.EXPENSE.name&&merchantByEvent[it.id]!=null}.associateBy{it.id}
    val events=storedPostings.associate{it.id to it.eventId}
    val named=linked.mapNotNull{(row,postingId)->events[postingId]?.let(live::get)?.let{row.summary to it}}+live.values.filter{it.note.isNotBlank()}.map{it.note to it}
    return named.filter{it.first.isNotBlank()}.sortedBy{it.second.date}.associate{(summary,event)->normalizedMerchantName(summary) to merchantByEvent.getValue(event.id)}
}
suspend fun LedgerRepository.statementMerchantAliases(snapshot:BookSnapshot):Map<String,String> {
    val bookId=snapshot.book.id
    val decisions=db.fileWorkflowDao().decisions(bookId).first().filter{it.invalidatedAt==null}.groupBy{it.batchId}
    val linked=db.fileWorkflowDao().statements(bookId).first().flatMap{batch->
        val chosen=decisions[batch.id].orEmpty().associate{it.rowId to it.postingId}
        if(chosen.isEmpty())emptyList() else FileProtocols.statement(batch.originalJson).rows.mapNotNull{row->chosen[row.row_id]?.let{row to it}}
    }
    return snapshot.statementMerchantAliases(linked)
}
/** The saved merchant to offer for a statement wording, or null. A name inside the wording counts only when it points to one merchant. */
fun BookSnapshot.suggestStatementMerchant(summary:String,aliases:Map<String,String>):StatementMerchant? {
    val key=normalizedMerchantName(summary)
    if(key.isEmpty())return null
    aliases[key]?.let{id->merchants.find{it.id==id&&it.active}}?.let{return StatementMerchant(it,true)}
    val named=merchants.filter{m->m.active&&normalizedMerchantName(m.name).let{it.length>=2&&it in key}}
    val longest=named.maxOfOrNull{normalizedMerchantName(it.name).length}?:return null
    return named.filter{normalizedMerchantName(it.name).length==longest}.singleOrNull()?.let{StatementMerchant(it,false)}
}

/** How far a payment may be from the bill it settles: cards book a few days late, estimates are rough. */
private fun OccurrenceEntity.settledBy(accountId:String,currency:String,amountMinor:Long,date:String):Boolean {
    val expected=this.amountMinor?:return false
    val days=abs(ChronoUnit.DAYS.between(LocalDate.parse(scheduledDate),LocalDate.parse(date)))
    return accountId==this.accountId&&currency==this.currency&&days<=7&&if(estimated)abs(amountMinor-expected)<=expected/5 else amountMinor==expected
}
/** A recorded purchase that looks like this bill's payment, so the bill can be linked instead of recorded again. */
fun BookSnapshot.recordedPaymentFor(occurrence:OccurrenceEntity):EventEntity? {
    val taken=occurrences.filter{it.status=="COMPLETED"&&it.id!=occurrence.id}.mapNotNull{it.eventId}.toSet()
    return visibleEvents.filter{e->e.kind==EntryKind.EXPENSE.name&&e.id !in taken&&accountMoney(e).let{occurrence.settledBy(e.accountId,it.currency.name,it.minor,e.date)}}
        .minByOrNull{abs(ChronoUnit.DAYS.between(LocalDate.parse(occurrence.scheduledDate),LocalDate.parse(it.date)))}
}
/** The waiting bill an unrecorded statement row most likely pays; the row's own date decides between several. */
fun BookSnapshot.occurrenceForStatementRow(accountId:String,row:StatementRow):OccurrenceEntity? {
    if(row.direction!="out")return null
    val paid=Money.parse(row.settlement.amount,Currency.valueOf(row.settlement.currency))
    val date=row.occurred_date?:row.date
    return pendingOccurrences().filter{it.settledBy(accountId,paid.currency.name,paid.minor,date)}.minByOrNull{abs(ChronoUnit.DAYS.between(LocalDate.parse(it.scheduledDate),LocalDate.parse(date)))}
}
