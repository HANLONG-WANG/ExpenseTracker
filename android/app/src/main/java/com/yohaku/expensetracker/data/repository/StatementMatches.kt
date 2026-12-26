package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.StatementRow
import com.yohaku.expensetracker.domain.model.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** [confirmed]: this wording was already filed under the merchant before. Otherwise it only contains the merchant's name. */
data class StatementMerchant(val merchant:MerchantEntity,val confirmed:Boolean)

/** Only confirmed links to live purchases teach a wording. A free-form note is never an alias. */
fun BookSnapshot.statementMerchantAliases(reviews:List<StatementReviewProjection>):Map<String,String> {
    val linked=reviews.flatMap{review->
        val saved=review.decisions.filter{it.active}.associate{it.saved.rowId to it.original.eventId}
        if(saved.isEmpty())emptyList() else review.rows.mapNotNull{row->
            val event=saved[row.row_id]?.let(visibleById::get)?:return@mapNotNull null
            val merchant=merchantByEvent[event.id]?:return@mapNotNull null
            if(event.kind!=EntryKind.EXPENSE.name||row.summary.isBlank())return@mapNotNull null
            event.date to (normalizedMerchantName(row.summary) to merchant)
        }
    }
    return linked.sortedBy{it.first}.associate{it.second}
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
/** Similar dates and amounts only produce candidates. The user chooses which, if any, this payment settles. */
fun BookSnapshot.occurrencesForStatementRow(accountId:String,row:StatementRow,date:String=row.occurred_date?:row.date):List<OccurrenceEntity> {
    if(row.direction!="out")return emptyList()
    val paid=Money.parse(row.settlement.amount,Currency.valueOf(row.settlement.currency))
    return pendingOccurrences().filter{it.settledBy(accountId,paid.currency.name,paid.minor,date)}
        .sortedBy{abs(ChronoUnit.DAYS.between(LocalDate.parse(it.scheduledDate),LocalDate.parse(date)))}
}
