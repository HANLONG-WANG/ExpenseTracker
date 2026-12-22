package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.ledger.changeEntryAccount
import com.yohaku.expensetracker.domain.model.*

fun EventEntity.isFinancialSource(account:AccountEntity)=accountId==account.id&&if(account.type==AccountType.CREDIT.name)kind in listOf(EntryKind.EXPENSE.name,EntryKind.TRANSFER.name)else kind==EntryKind.BORROWING.name
/** Null when every save of this record came from a template, a statement or a bulk correction. */
private fun BookSnapshot.defaultSaveTime(e:EventEntity)=if(e.id in defaultSaveTimes)defaultSaveTimes[e.id] else e.createdAt
fun BookSnapshot.lastSavedEntry(predicate:(EventEntity)->Boolean)=visibleEvents.filter{defaultSaveTime(it)!=null&&predicate(it)}.maxWithOrNull(compareBy<EventEntity>{defaultSaveTime(it)}.thenBy{it.createdAt})
/** The last record this category would repeat: the category itself, then its parent group, then any category. */
fun BookSnapshot.rememberedEntry(kind:EntryKind,categoryId:String?=null):EventEntity? {
    val accounts=entryAccounts(kind).map{it.id}.toSet()
    fun last(categories:Set<String>?)=lastSavedEntry{it.kind==kind.name&&it.accountId in accounts&&(categories==null||it.categoryId in categories)}
    val category=categoryId?.let(categoryById::get)?:return last(null)
    val root=category.parentId?:category.id
    return last(setOf(category.id))?:last(categories.filter{it.id==root||it.parentId==root}.map{it.id}.toSet())?:last(null)
}
fun BookSnapshot.defaultEntryAccount(kind:EntryKind,categoryId:String?=null):String? = rememberedEntry(kind,categoryId)?.accountId?:entryAccounts(kind).firstOrNull()?.id
/** The price currency last used with this account, such as yen paid from a yuan account. */
private fun BookSnapshot.rememberedCurrency(kind:EntryKind,accountId:String?)=lastSavedEntry{it.kind==kind.name&&it.accountId==accountId}?.let{Currency.valueOf(it.currency)}
private fun BookSnapshot.accountCurrency(id:String?)=Currency.valueOf(accounts.firstOrNull{it.id==id}?.currency?:book.currency)
/** Every account switch in an ordinary entry goes through here, so amounts, currencies and card terms stay consistent. */
fun BookSnapshot.withEntryAccount(d:EntryDraft,accountId:String?,remembered:Currency?=rememberedCurrency(d.kind,accountId)):EntryDraft {
    val next=changeEntryAccount(d,accountId,accountCurrency(d.accountId),accountCurrency(accountId),Currency.valueOf(book.currency),remembered)
    return if(accountId==d.accountId)next else withRememberedCardPayment(next)
}
/** Applies the remembered account and price currency until the user, a template, a plan or a statement decides them. */
fun BookSnapshot.withRememberedAccount(d:EntryDraft):EntryDraft {
    if(d.id!=null||d.kind !in listOf(EntryKind.EXPENSE,EntryKind.INCOME)||d.accountChosen||d.currencyChosen||d.occurrenceId!=null||d.fromTemplate||d.rateSource=="statement")return d
    val last=rememberedEntry(d.kind,d.categoryId)
    return withEntryAccount(d,last?.accountId?:entryAccounts(d.kind).firstOrNull()?.id,last?.let{Currency.valueOf(it.currency)})
}
fun BookSnapshot.transferSources(originalAccountId:String?=null)=accounts.filter{(it.active||it.id==originalAccountId)&&it.type!=AccountType.LOAN.name}
fun BookSnapshot.transferTargets(originalAccountId:String?=null)=accounts.filter{(it.active||it.id==originalAccountId)&&!AccountType.valueOf(it.type).debt}
fun BookSnapshot.newTransferDraft(date:String,fromId:String?=null,toAccountId:String?=null):EntryDraft {
    val sources=transferSources();val targets=transferTargets();val last=lastSavedEntry{it.kind==EntryKind.TRANSFER.name}
    val destination=targets.firstOrNull{it.id==toAccountId}
    val from=sources.firstOrNull{it.id==fromId}?:sources.firstOrNull{it.id==last?.accountId&&it.id!=destination?.id}?:sources.firstOrNull{it.id!=destination?.id}
    val previous=transfers.firstOrNull{it.eventId==last?.id}?.toAccountId
    val to=destination?.takeIf{it.id!=from?.id}?:targets.firstOrNull{it.id==previous&&it.id!=from?.id}?:targets.firstOrNull{it.id!=from?.id}
    return withRememberedCardPayment(EntryDraft(kind=EntryKind.TRANSFER,date=date,accountId=from?.id,toAccountId=to?.id))
}
val cardPaymentDefaults=listOf("SINGLE","ACCOUNT_RULE","REVOLVING")
fun EntryDraft.clearCardPayment()=copy(cardBillingMonth=null,cardPaymentChoice=null,cardPaymentPeriods="",cardPaymentMonth="",cardPaymentFee="",cardPaymentRecheck=false)
fun BookSnapshot.withRememberedCardPayment(d:EntryDraft):EntryDraft {
    if(accounts.none{it.id==d.accountId&&it.type==AccountType.CREDIT.name}||d.kind !in listOf(EntryKind.EXPENSE,EntryKind.TRANSFER))return d.clearCardPayment()
    // A saved record keeps its payment choice on another card, but not the month read from the old card's original.
    if(d.id!=null)return d.copy(cardBillingMonth=null)
    val last=lastSavedEntry{it.accountId==d.accountId&&it.kind in listOf(EntryKind.EXPENSE.name,EntryKind.TRANSFER.name)}
    return d.clearCardPayment().copy(cardPaymentChoice=last?.cardPaymentChoice?:accounts.first{it.id==d.accountId}.defaultCardPayment,cardPaymentPeriods=last?.takeIf{it.cardPaymentChoice=="INSTALLMENT"}?.cardPaymentPeriods?.toString().orEmpty())
}
fun EntryDraft.hasManualInput(baseline:EntryDraft?):Boolean {
    if(baseline==null)return kind==EntryKind.TRANSFER||categoryId!=null||note.isNotBlank()||attachmentIds.isNotEmpty()||receiptFileIds.isNotEmpty()||amount.isNotBlank()||accountAmount.isNotBlank()||merchantManuallyEdited||merchantPlace!=null
    fun EntryDraft.comparable()=copy(merchantBaseline=null,merchantSyncVersion=0,capturedPlace=null,categoryId=null,merchant=if(merchantManuallyEdited)merchant else "",merchantId=if(merchantManuallyEdited)merchantId else null,merchantLocated=false)
    return comparable()!=baseline.comparable()
}
fun AccountBalanceChange.needsNegativeBalanceConfirmation()=!AccountType.valueOf(account.type).debt&&after<0&&after<before
fun LedgerChangeReview.negativeBalanceChanges()=impacts.flatMap{it.balances}.filter{it.needsNegativeBalanceConfirmation()}
fun normalizedMerchantName(value:String)=normalizedSearchText(value.trim())
fun List<MerchantEntity>.matchingMerchants(query:String)=filter{it.active&&normalizedMerchantName(it.name).contains(normalizedMerchantName(query))}
fun BookSnapshot.merchantInput(d:EntryDraft,value:String)=d.copy(merchant=value,merchantId=(resolveMerchant(book.id,d.kind,null,value,merchants) as? MerchantResolution.Resolved)?.merchant?.id,merchantManuallyEdited=true,merchantLocated=false)

/** The editor and command adapters share this policy; risk acceptance remains separate. */
suspend fun LedgerRepository.entryNeedsReview(bookId:String,d:EntryDraft):Boolean {
    val old=d.id?.let{dao.event(bookId,it)}
    val account=dao.account(bookId,d.accountId?:"")
    val linked=old?.let{dao.refunds(bookId,it.id)}.orEmpty()
    val settlement=old?.let{dao.settlement(bookId,it.id)}
    return d.occurrenceId!=null || d.activityId!=null || d.kind in listOf(EntryKind.REFUND,EntryKind.TRANSFER) ||
        old!=null&&(old.currency!=account?.currency || account?.currency!=dao.book(bookId)?.currency || linked.isNotEmpty() || settlement?.confirmed==false || dao.eventActivity(bookId,old.id)!=null)
}

internal fun validateEntryCategory(kind:String,category:CategoryEntity,enabled:Boolean,previous:String?) {
    require(category.kind==kind&&(enabled||previous==category.id)){"分类用途不符或已归档 / カテゴリの用途が異なるかアーカイブ済みです"}
}
