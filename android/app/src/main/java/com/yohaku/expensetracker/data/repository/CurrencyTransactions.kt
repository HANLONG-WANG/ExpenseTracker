package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import java.time.LocalDate

/** Refund original amount is in the purchase currency; settlement and statistics are independent. */
data class RefundInput(val originalEventId:String,val originalAmount:Money,val accountId:String,
    val accountAmount:Money,val baseAmount:Money,val date:String,val confirmed:Boolean,
    val id:String?=null,val note:String="",val rateSource:String="manual",val rateDate:String=date,val settlementDate:String=date,val choice:RefundChoice?=null)

/** A price in the book currency is refunded at the share it was counted for, without any exchange rate. */
fun EventEntity.refundBase(refund:Money)=refund.copy(minor=baseMinor.toBigDecimal().multiply(refund.minor.toBigDecimal())
    .divide(amountMinor.toBigDecimal(),0,java.math.RoundingMode.HALF_UP).longValueExact())

data class SettlementConfirmation(val eventId:String,val revision:Int,val accountAmount:Money,
    val baseAmount:Money,val date:String,val source:String="manual",val rateDate:String=date)

fun SettlementEntity.accountMoney()=Money(Currency.valueOf(accountCurrency),accountMinor)
fun BookSnapshot.accountMoney(event:EventEntity)=settlementByEvent[event.id]?.accountMoney()?:Money(Currency.valueOf(event.currency),event.amountMinor)
fun SettlementEntity.expectedMoney()=Money(Currency.valueOf(expectedAccountCurrency.ifBlank{accountCurrency}),expectedAccountMinor)

data class SettlementImpact(val eventId:String,val revision:Int,val impact:EntryImpact)

/** Net statistics follow the purchase month; a pending refund contributes nothing. */
fun BookSnapshot.netExpense(event:EventEntity):Long {
    if(event.kind!=EntryKind.EXPENSE.name || event.deletedAt!=null)return 0
    return confirmedRefunds[event.id].orEmpty().fold(event.baseMinor){total,r->Math.subtractExact(total,r.baseMinor)}
}
/** Net spending per day: refunds reduce their original day, confirmed components use their own date.
 * budgetOnly applies the shared monthly/category exclusion to the original purchase and its fees. */
fun BookSnapshot.dailyExpense(events:Collection<EventEntity>,budgetOnly:Boolean=false):Map<String,Long> {
    val included=events.filter{it.id in visibleById&&(!budgetOnly||!excludedFromMonthly(it))}
    val ids=included.map{it.id}.toSet()
    val days=HashMap<String,Long>()
    included.filter{it.kind==EntryKind.EXPENSE.name}.forEach{e->days[e.date]=Math.addExact(days[e.date]?:0L,netExpense(e))}
    expenseComponents.filter{it.confirmed&&it.eventId in ids}.forEach{c->days[c.date]=Math.addExact(days[c.date]?:0L,c.baseMinor)}
    return days
}
fun BookSnapshot.visibleComponents()=expenseComponents.filter{c->c.confirmed&&c.eventId in visibleById}
fun BookSnapshot.monthExpense(month:String):Long {
    val consumption=visibleEvents.filter{it.date.startsWith(month)&&it.kind==EntryKind.EXPENSE.name}.fold(0L){total,e->Math.addExact(total,netExpense(e))}
    return visibleComponents().filter{it.date.startsWith(month)}.fold(consumption){total,c->Math.addExact(total,c.baseMinor)}
}

private fun BookSnapshot.changedImpact(event:EventEntity,next:BookSnapshot):EntryImpact {
    val month=settlements.find{it.eventId==event.id}?.originalEventId?.let{id->events.first{it.id==id}.date.take(7)} ?: event.date.take(7)
    fun income(s:BookSnapshot)=s.visibleEvents.filter{it.kind==EntryKind.INCOME.name&&it.date.startsWith(month)}.sumOf{it.baseMinor}
    val before=budgetHeadline(month);val after=next.budgetHeadline(month)
    return EntryImpact(month,Currency.valueOf(book.currency),monthExpense(month),next.monthExpense(month),income(this),income(next),
        accounts.mapNotNull{a->val b=balance(a);val n=next.balance(a);if(b==n)null else AccountBalanceChange(a,b,n)},before.spentMinor,after.spentMinor,before.knownReserveMinor,after.knownReserveMinor,unknownBefore=before.unknownCount,unknownAfter=after.unknownCount)
}

suspend fun LedgerRepository.previewSettlement(bookId:String,input:SettlementConfirmation):SettlementImpact=db.withTransaction {
    val book=dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    val snapshot=snapshot(book).first()
    val event=snapshot.visibleEvents.first{it.id==input.eventId}
    require(event.revision==input.revision){"记录已变化，请重新预览 / 記録が変更されました。再確認してください"}
    require(event.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name,EntryKind.REFUND.name))
    val account=snapshot.accounts.first{it.id==event.accountId}
    require(input.accountAmount.currency.name==account.currency && input.baseAmount.currency.name==book.currency)
    require(input.accountAmount.minor>0 && input.baseAmount.minor>0){"金额应大于零 / 金額は0より大きくしてください"}
    require(account.currency!=book.currency||input.accountAmount.minor==input.baseAmount.minor)
    LocalDate.parse(input.date);LocalDate.parse(input.rateDate)
    val sign=if((event.kind==EntryKind.EXPENSE.name) xor AccountType.valueOf(account.type).debt)-1L else 1L
    val posting=PostingEntity(bookId,"preview",event.id,account.id,Math.multiplyExact(input.accountAmount.minor,sign),account.currency,input.date)
    val settlement=snapshot.settlements.find{it.eventId==event.id}
    val next=snapshot.copy(events=snapshot.events.map{if(it.id==event.id)it.copy(baseMinor=input.baseAmount.minor)else it},
        postings=snapshot.postings.filter{it.eventId!=event.id}+if(event.historicalIncluded)emptyList()else listOf(posting),
        settlements=snapshot.settlements.map{if(it.eventId==event.id)it.copy(confirmed=true)else it})
    require(settlement!=null){"缺少换算资料 / 換算情報がありません"}
    val original=next.eventById[settlement.originalEventId?:event.id]
    val checked=if(original?.kind=="EXPENSE")next.replay(next.source(original),clock.millis()) else next
    if(db.moneyDao().source(bookId,settlement.originalEventId?:event.id).isNotEmpty())
        previewDeclarationWrite(snapshot,validate=true){writeSettlement(bookId,input)}
    SettlementImpact(event.id,event.revision,snapshot.changedImpact(event,checked).copy(friendChanges=snapshot.friendChanges(checked)))
}

/** Revision checked again in the write transaction: a stale preview cannot confirm changed data. */
suspend fun LedgerRepository.confirmSettlement(bookId:String,input:SettlementConfirmation)=db.withTransaction {
    previewSettlement(bookId,input)
    writeSettlement(bookId,input)
}
private suspend fun LedgerRepository.writeSettlement(bookId:String,input:SettlementConfirmation){
    val old=dao.event(bookId,input.eventId)!!
    val settlement=dao.settlement(bookId,old.id)!!
    val account=dao.account(bookId,old.accountId)!!
    val merchant=if(old.kind in listOf("EXPENSE","INCOME"))resolveSavedMerchant(bookId,EntryKind.valueOf(old.kind),dao.eventMerchant(bookId,old.id)?.merchantId,old.merchant,dao.merchants(bookId))else null
    val event=old.copy(baseMinor=input.baseAmount.minor,revision=old.revision+1,merchant=merchant?.name?:old.merchant)
    dao.putEvent(event)
    merchant?.let{dao.putEventMerchant(EventMerchantEntity(bookId,event.id,it.id))}
    if(event.kind==EntryKind.EXPENSE.name)synchronizeRefundMerchant(event)
    dao.putSettlement(settlement.copy(accountMinor=input.accountAmount.minor,confirmed=true,settlementDate=input.date,rateSource=input.source,rateDate=input.rateDate))
    dao.clearPostings(bookId,event.id)
    if(!event.historicalIncluded){
        val sign=if((event.kind==EntryKind.EXPENSE.name) xor AccountType.valueOf(account.type).debt)-1L else 1L
        dao.putPostings(listOf(PostingEntity(bookId,event.id+":settlement",event.id,account.id,Math.multiplyExact(input.accountAmount.minor,sign),account.currency,input.date)))
    }
    dao.eventTreat(bookId,event.id)?.let{t->
        val rows=dao.allocations(bookId,t.id).sortedBy{it.participant!="ME"}
        val bases=com.yohaku.expensetracker.domain.activity.apportion(event.baseMinor,rows.map{it.amountMinor.toBigDecimal()})
        writeTreat(PreparedTreat(t.copy(baseMinor=event.baseMinor,revision=t.revision+1),rows.mapIndexed{i,row->row.copy(baseMinor=bases[i])}))
    }
    if(event.kind=="EXPENSE")refreshSharing(event,dao.eventActivity(bookId,event.id)?.activityId,false)
    reconcileEvents(bookId,setOf(event.id))
    recheckPayment(bookId,settlement.originalEventId?:event.id)
    dao.putRevision(RevisionEntity(bookId,id(),event.id,event.revision,clock.millis(),json.encodeToString(old),json.encodeToString(event)))
}

suspend fun LedgerRepository.saveRefund(bookId:String,input:RefundInput):String=db.withTransaction {
    writeChange(prepareRefund(bookId,input))
}
internal suspend fun LedgerRepository.prepareRefund(bookId:String,input:RefundInput):PreparedLedgerChange {
    val book=dao.book(bookId) ?: error("账本不存在 / 帳簿がありません")
    val original=dao.event(bookId,input.originalEventId) ?: error("原消费不存在 / 元の支出がありません")
    require(original.kind==EntryKind.EXPENSE.name&&original.deletedAt==null)
    val account=dao.account(bookId,input.accountId) ?: error("账户不属于本账本 / 別の帳簿の口座です")
    require(input.originalAmount.currency.name==original.currency && input.accountAmount.currency.name==account.currency && input.baseAmount.currency.name==book.currency)
    require(input.originalAmount.minor>0&&input.accountAmount.minor>0&&input.baseAmount.minor>0){"退款金额应大于零 / 返金額は0より大きくしてください"}
    require(account.currency!=book.currency||input.accountAmount.minor==input.baseAmount.minor)
    LocalDate.parse(input.date);LocalDate.parse(input.rateDate)
    val old=input.id?.let{dao.event(bookId,it) ?: error("退款不存在 / 返金がありません")}
    require(old==null||old.kind==EntryKind.REFUND.name&&old.deletedAt==null&&dao.settlement(bookId,old.id)?.originalEventId==original.id)
    require(account.active||account.id==old?.accountId)
    LocalDate.parse(input.settlementDate)
    val refunded=dao.refunds(bookId,original.id).filter{it.deletedAt==null&&it.id!=old?.id}.fold(0L){sum,e->Math.addExact(sum,e.amountMinor)}
    require(Math.addExact(refunded,input.originalAmount.minor)<=original.amountMinor){"累计退款不能超过原币消费 / 返金総額は元の支出額以下にしてください"}
    val event=EventEntity(bookId,old?.id?:id(),EntryKind.REFUND.name,account.id,original.categoryId,input.originalAmount.minor,original.currency,
        input.baseAmount.minor,input.date,original.merchant,input.note,revision=(old?.revision?:0)+1,createdAt=old?.createdAt?:clock.millis())
    val prior=old?.let{dao.settlement(bookId,it.id)}
    val settlement=SettlementEntity(bookId,event.id,input.accountAmount.minor,account.currency,input.confirmed,input.settlementDate,input.rateSource,input.rateDate,
        prior?.expectedAccountMinor?:input.accountAmount.minor,prior?.expectedBaseMinor?:input.baseAmount.minor,original.id,expectedAccountCurrency=prior?.expectedMoney()?.currency?.name?:account.currency)
    val delta=if(AccountType.valueOf(account.type).debt)-input.accountAmount.minor else input.accountAmount.minor
    val postings=listOf(PostingEntity(bookId,event.id+":settlement",event.id,account.id,delta,account.currency,input.settlementDate,input.confirmed))
    return PreparedLedgerChange(old,event,settlement,postings,refundChoice=input.choice,activityId=dao.eventActivity(bookId,original.id)?.activityId)
}
