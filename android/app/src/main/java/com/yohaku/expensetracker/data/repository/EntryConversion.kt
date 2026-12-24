package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.FileProtocols
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.ledger.priceCurrency
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private val convertible=setOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name)

/** Why an expense or income cannot become a transfer; null when it can. */
fun BookSnapshot.transferConversionIssue(event:EventEntity):String? = when {
    event.kind !in convertible||event.deletedAt!=null->"只有收入或支出可以改为转账 / 振替にできるのは収入・支出のみです"
    event.historicalIncluded->"期初已包含的记录没有资金变动，不能改为转账 / 期首残高に含む記録は振替にできません"
    settlements.any{st->st.originalEventId==event.id&&visibleById[st.eventId]!=null}->"这笔支出已有退款，请先处理退款 / 返金がある支出です。先に返金を整理してください"
    occurrences.any{it.eventId==event.id&&it.status in listOf("PENDING","COMPLETED")}->"这笔记录关联了固定支出，请先解除关联 / 固定費に関連付いています。先に関連を解除してください"
    expectedIncomes.any{it.eventId==event.id&&it.status=="ARRIVED"}->"这笔收入已作为预计收入到账，不能改为转账 / 収入予定の入金として記録済みのため振替にできません"
    accounts.firstOrNull{it.id==event.accountId}?.type==AccountType.LOAN.name->"借款账户的记录不能改为转账 / ローン口座の記録は振替にできません"
    else->null
}

/** What a transfer cannot carry: friends' shares of a treat, reserve money used, and the activity. Saving the conversion deletes them. */
data class ConversionLoss(val shares:List<Pair<String,Money>>,val reserves:List<Pair<String,Money>>,val activities:List<String>)

fun BookSnapshot.conversionLoss(events:Set<String>):ConversionLoss {
    val treated=treats.filter{it.eventId in events&&it.deletedAt==null}.associateBy{it.id}
    return ConversionLoss(allocations.mapNotNull{a->treated[a.treatId]?.let{t->a.friendId?.let{it to Money(Currency.valueOf(t.currency),a.amountMinor)}}},
        reserveUses.filter{it.eventId in events}.map{it.reserveId to Money(Currency.valueOf(book.currency),it.amountMinor)},
        eventActivities.filter{it.eventId in events}.map{it.activityId}.distinct())
}

/** The money side already recorded stays as it is: an expense becomes the outgoing side, an income the incoming one. */
fun BookSnapshot.convertedTransferDraft(event:EventEntity,saved:EntryDraft=editingEntryDraft(event)):EntryDraft {
    transferConversionIssue(event)?.let{throw IllegalArgumentException(it)}
    val income=event.kind==EntryKind.INCOME.name;val accountId=saved.accountId?:event.accountId
    val currency=accounts.first{it.id==accountId}.currency
    val other=(if(income)transferSources()else transferTargets()).filter{it.id!=accountId}.let{all->all.firstOrNull{it.currency==currency}?:all.firstOrNull()}
    val same=other?.currency==currency
    val amount=if(saved.priceCurrency(Currency.valueOf(currency)).name==currency)saved.amount else saved.accountAmount
    // A card is billed by the day it was used, whatever day the purchase was posted.
    val day=if(accounts.first{it.id==accountId}.type==AccountType.CREDIT.name)saved.date else saved.settlementDate
    val draft=EntryDraft(id=event.id,kind=EntryKind.TRANSFER,accountId=if(income)other?.id else accountId,toAccountId=if(income)accountId else other?.id,
        amount=if(income&&!same)"" else amount,toAmount=if(!income&&!same)"" else amount,date=day,toDate=saved.settlementDate,rateDate=day,feeDate=day,
        fromConfirmed=if(income&&!same)false else saved.settlementConfirmed,toConfirmed=if(!income&&!same)false else saved.settlementConfirmed,
        merchant=event.merchant,merchantBaseline=MerchantBaseline(event.merchant,null),note=saved.note,estimateDirection=if(income)"FROM" else "TO",
        mediaSession=saved.mediaSession,mediaInitialized=saved.mediaInitialized,attachmentIds=saved.attachmentIds,receiptFileIds=saved.receiptFileIds)
    return if(income)withRememberedCardPayment(draft)else draft.withCardPaymentOf(saved)
}

/** Records that may be the other half of the same movement. The user chooses; nothing is merged by itself. */
fun BookSnapshot.transferCounterparts(draft:EntryDraft):List<EventEntity> {
    val source=draft.id?.let(eventById::get)?.takeIf{draft.kind==EntryKind.TRANSFER&&it.kind in convertible}?:return emptyList()
    val money=settlements.firstOrNull{it.eventId==source.id}?:return emptyList()
    val day=LocalDate.parse(money.settlementDate)
    fun distance(st:SettlementEntity)=kotlin.math.abs(ChronoUnit.DAYS.between(day,LocalDate.parse(st.settlementDate)))
    val settled=settlements.associateBy{it.eventId}
    return visibleEvents.filter{it.kind in convertible&&it.kind!=source.kind&&it.accountId!=source.accountId&&transferConversionIssue(it)==null}
        .mapNotNull{e->settled[e.id]?.takeIf{it.accountCurrency==money.accountCurrency&&it.accountMinor==money.accountMinor&&distance(it)<=7}?.let{e to it}}
        .sortedBy{distance(it.second)}.map{it.first}
}

/** Uses the other record's account and date, and retires that record when the transfer is saved. Null keeps both. */
fun BookSnapshot.withTransferCounterpart(draft:EntryDraft,other:EventEntity?):EntryDraft {
    if(other==null)return draft.copy(replacesEventId=null)
    val st=settlements.first{it.eventId==other.id}
    val amount=Money(Currency.valueOf(st.accountCurrency),st.accountMinor).decimal.toPlainString()
    // Both halves are recorded amounts in one currency; a rate looked up for another account no longer applies.
    val merged=draft.copy(replacesEventId=other.id,manualRate="",rateSource="manual",referenceRates=emptyList(),referenceExpectedFromMinor=null,referenceExpectedToMinor=null)
    if(other.kind==EntryKind.INCOME.name)return merged.copy(toAccountId=other.accountId,toAmount=amount,toDate=st.settlementDate,toConfirmed=st.confirmed)
    val day=if(accounts.first{it.id==other.accountId}.type==AccountType.CREDIT.name)other.date else st.settlementDate
    return withRememberedCardPayment(merged.copy(accountId=other.accountId,amount=amount,date=day,fromConfirmed=st.confirmed))
}

/** Two records are one movement only while the transfer still runs between their accounts. */
fun BookSnapshot.keepTransferCounterpart(draft:EntryDraft):EntryDraft {
    val halves=listOfNotNull(draft.replacesEventId?.let(eventById::get)?:return draft,draft.id?.let(eventById::get))
    return if(halves.all{it.accountId==if(it.kind==EntryKind.INCOME.name)draft.toAccountId else draft.accountId})draft else draft.copy(replacesEventId=null)
}

/** The card purchase carries the bills, repayments and rule version already recorded for it. So when a received payment
 * is merged with one, the transfer is written onto the purchase and the received payment is the record that retires. */
internal fun BookSnapshot.keepCardPurchase(draft:EntryDraft):EntryDraft {
    val received=draft.id?.let(eventById::get)?.takeIf{draft.kind==EntryKind.TRANSFER&&it.kind==EntryKind.INCOME.name}?:return draft
    val purchase=draft.replacesEventId?.let(eventById::get)?.takeIf{it.kind==EntryKind.EXPENSE.name}?:return draft
    if(accounts.none{it.id==purchase.accountId&&it.type==AccountType.CREDIT.name}||keepTransferCounterpart(draft).replacesEventId==null)return draft
    return draft.copy(id=purchase.id,replacesEventId=received.id,merchantBaseline=MerchantBaseline(purchase.merchant,null),note=draft.note.ifBlank{purchase.note},
        attachmentIds=if(draft.mediaInitialized)(entryAttachments(purchase.id).map{it.id}+draft.attachmentIds).distinct()else draft.attachmentIds,
        receiptFileIds=if(draft.mediaInitialized)(entryReceiptImages(purchase.id).map{it.id}+draft.receiptFileIds).distinct()else draft.receiptFileIds)
}

internal suspend fun LedgerRepository.replacedTransferSide(snapshot:BookSnapshot,old:EventEntity,draft:EntryDraft):EventEntity? {
    snapshot.transferConversionIssue(old)?.let{throw IllegalArgumentException(it)}
    val other=draft.replacesEventId?.let{id->requireNotNull(snapshot.transferCounterparts(draft).firstOrNull{it.id==id}){"另一端记录已变化，请重新选择 / もう一方の記録が変わりました。選び直してください"}}
    require(other==null||snapshot.keepTransferCounterpart(draft).replacesEventId!=null){"另一端记录的账户与转账不一致 / もう一方の記録の口座が振替と一致しません"}
    snapshot.requireSettlementShares(setOfNotNull(old.id,other?.id))
    return other
}

internal fun PreparedLedgerChange.convertsToTransfer()=event.kind==EntryKind.TRANSFER.name&&before?.kind in convertible

/** Statement evidence follows the money side. Changed facts keep the original evidence and wait for a new review. */
internal suspend fun LedgerRepository.moveStatementLinks(before:BookSnapshot,change:PreparedLedgerChange) {
    val files=db.fileWorkflowDao();val bookId=change.event.bookId
    val sources=listOfNotNull(change.before,change.replaced).associateBy{it.id}
    val sides=before.storedPostings.filter{it.eventId in sources}.associate{it.id to change.event.id+if(sources.getValue(it.eventId).kind==EntryKind.EXPENSE.name)":from" else ":to"}
    val linked=files.decisions(bookId).first().filter{it.postingId in sides}
    if(linked.isEmpty())return
    val old=before.reconciliationPostings().associate{it.postingId to it.reviewFact()}
    val next=snapshot(before.book).first().reconciliationPostings().associate{it.postingId to it.reviewFact()}
    for(link in linked) {
        val target=sides.getValue(link.postingId)
        val saved=FileProtocols.json.decodeFromString<ReviewedPostingFact>(link.postingJson)
        fun ReviewedPostingFact.comparable()=(if(saved.cardFacts)this else copy(cardFacts=false,method=null,periods=null,month=null))
        val now=next[target]?.comparable()
        val same=link.invalidatedAt==null&&old[link.postingId]?.comparable()==saved&&now?.copy(postingId=saved.postingId,eventId=saved.eventId,occurredDate=saved.occurredDate)==saved
        files.putDecision(link.copy(postingId=target,postingJson=if(same)FileProtocols.json.encodeToString(now)else link.postingJson))
    }
}
