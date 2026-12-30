package com.yohaku.expensetracker.data.repository

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.ledger.changeEntryAccount
import com.yohaku.expensetracker.domain.ledger.sameCurrencyArrival
import com.yohaku.expensetracker.domain.ledger.sameCurrencyOutgoing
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
/** A new transfer is normally already done; only an amount still to be converted into another currency stays expected. */
fun BookSnapshot.newTransferDraft(date:String,fromId:String?=null,toAccountId:String?=null):EntryDraft {
    val sources=transferSources();val targets=transferTargets();val last=lastSavedEntry{it.kind==EntryKind.TRANSFER.name}
    val destination=targets.firstOrNull{it.id==toAccountId}
    val from=sources.firstOrNull{it.id==fromId}?:sources.firstOrNull{it.id==last?.accountId&&it.id!=destination?.id}?:sources.firstOrNull{it.id!=destination?.id}
    val previous=transfers.firstOrNull{it.eventId==last?.id}?.toAccountId
    val to=destination?.takeIf{it.id!=from?.id}?:targets.firstOrNull{it.id==previous&&it.id!=from?.id}?:targets.firstOrNull{it.id!=from?.id}
    return withRememberedCardPayment(EntryDraft(kind=EntryKind.TRANSFER,date=date,accountId=from?.id,toAccountId=to?.id,fromConfirmed=true,toConfirmed=from==null||to==null||from.currency==to.currency))
}
/** Every account change in a transfer goes through here: an amount in a currency that no longer applies is dropped with its confirmation. */
fun BookSnapshot.withTransferAccounts(d:EntryDraft,fromId:String?,toId:String?):EntryDraft {
    fun currency(id:String?)=accounts.firstOrNull{it.id==id}?.currency
    val fromChanged=currency(fromId)!=currency(d.accountId);val toChanged=currency(toId)!=currency(d.toAccountId)
    val incoming=d.id==null&&d.toAccountId!=null&&(d.statementOrigin?.accountId==d.toAccountId||d.accountId==null&&d.toConfirmed)
    val same=fromId!=null&&toId!=null&&currency(fromId)==currency(toId)
    var next=d.copy(accountId=fromId,toAccountId=toId)
    if(toId==null)next=next.copy(toAmount="")
    if(fromChanged||toChanged) {
        val payer=when(d.feePosition){TransferFeePosition.INCLUDED_FROM->d.accountId;TransferFeePosition.DEDUCTED_TO->d.toAccountId;TransferFeePosition.SEPARATE->d.feeAccountId}
        val feeMoved=d.feePosition==TransferFeePosition.INCLUDED_FROM&&fromChanged||d.feePosition==TransferFeePosition.DEDUCTED_TO&&toChanged
        next=next.copy(amount=if(fromChanged)"" else d.amount,toAmount=if(toChanged)"" else next.toAmount,manualRate="",rateSource="manual",referenceRates=emptyList(),
            referenceExpectedFromMinor=null,referenceExpectedToMinor=null,referenceExpectedAccountMinor=null,referenceExpectedBaseMinor=null,
            feeCurrency=d.feeCurrency?:currency(payer)?.takeIf{d.feeAmount.isNotBlank()}?.let(Currency::valueOf),
            feeAccountAmount=if(feeMoved)"" else d.feeAccountAmount,feeBaseAmount=if(feeMoved)"" else d.feeBaseAmount)
        // A statement can start on either side. Only the opposite side needs an estimate.
        next=when {
            d.id!=null->next.copy(fromConfirmed=d.fromConfirmed&&!fromChanged,toConfirmed=d.toConfirmed&&!toChanged)
            incoming->next.copy(fromConfirmed=same,toConfirmed=true)
            else->next.copy(toConfirmed=d.fromConfirmed&&same)
        }
    }
    if(same) {
        val unit=Currency.valueOf(requireNotNull(currency(fromId)))
        if(incoming&&next.amount.isBlank())next=next.copy(amount=sameCurrencyOutgoing(next,unit).orEmpty())
        else if(next.toAmount.isBlank())next=next.copy(toAmount=sameCurrencyArrival(next,unit).orEmpty())
    }
    return keepTransferCounterpart(next)
}
val cardPaymentDefaults=listOf("SINGLE","ACCOUNT_RULE","REVOLVING")
fun EntryDraft.clearCardPayment()=copy(cardBillingMonth=null,cardPaymentChoice=null,cardPaymentPeriods="",cardPaymentMonth="",cardPaymentFee="",cardPaymentRecheck=false)
internal fun EntryDraft.withCardPaymentOf(o:EntryDraft)=copy(cardBillingMonth=o.cardBillingMonth,cardPaymentChoice=o.cardPaymentChoice,cardPaymentPeriods=o.cardPaymentPeriods,cardPaymentMonth=o.cardPaymentMonth,cardPaymentFee=o.cardPaymentFee,cardPaymentRecheck=false)
fun BookSnapshot.withRememberedCardPayment(d:EntryDraft):EntryDraft {
    if(accounts.none{it.id==d.accountId&&it.type==AccountType.CREDIT.name}||d.kind !in listOf(EntryKind.EXPENSE,EntryKind.TRANSFER))return d.clearCardPayment()
    // A card purchase folded into this transfer brings its own payment facts.
    d.replacesEventId?.let(eventById::get)?.takeIf{it.kind==EntryKind.EXPENSE.name&&it.accountId==d.accountId}?.let{return d.withCardPaymentOf(editingEntryDraft(it))}
    // A saved record keeps its payment choice on another card, but not the month read from the old card's original.
    // A received payment being turned into a transfer never had a card side, so it starts like a new one.
    if(d.id!=null&&eventById[d.id]?.kind!=EntryKind.INCOME.name)return d.copy(cardBillingMonth=null)
    val last=lastSavedEntry{it.accountId==d.accountId&&it.kind in listOf(EntryKind.EXPENSE.name,EntryKind.TRANSFER.name)}
    // Templates and recurring rules can explicitly opt into the last payment method.
    val repeat=d.fromTemplate||d.occurrenceId!=null||d.accountId in repeatInstallmentCards
    val remembered=last?.takeUnless{it.cardPaymentChoice=="INSTALLMENT"&&!repeat}
    val choice=remembered?.cardPaymentChoice?:accounts.first{it.id==d.accountId}.defaultCardPayment
    return d.clearCardPayment().copy(cardPaymentChoice=choice,
        cardPaymentPeriods=remembered?.takeIf{it.cardPaymentChoice=="INSTALLMENT"}?.cardPaymentPeriods?.toString().orEmpty())
}
fun EntryDraft.canSwitchEntryKind()=id==null&&occurrenceId==null&&statementOrigin==null&&kind!=EntryKind.REFUND
fun EntryDraft.hasManualInput(baseline:EntryDraft?):Boolean {
    if(baseline==null)return kind==EntryKind.TRANSFER||categoryId!=null||note.isNotBlank()||attachmentIds.isNotEmpty()||receiptFileIds.isNotEmpty()||amount.isNotBlank()||accountAmount.isNotBlank()||merchantManuallyEdited||merchantPlace!=null
    fun EntryDraft.comparable()=copy(merchantBaseline=null,merchantSyncVersion=0,capturedPlace=null,categoryId=categoryId.takeIf{id!=null},merchant=if(merchantManuallyEdited)merchant else "",merchantId=if(merchantManuallyEdited)merchantId else null,merchantLocated=false)
    return comparable()!=baseline.comparable()
}
fun AccountBalanceChange.needsNegativeBalanceConfirmation()=!AccountType.valueOf(account.type).debt&&after<0&&after<before
fun LedgerChangeReview.negativeBalanceChanges()=impacts.flatMap{it.balances}.filter{it.needsNegativeBalanceConfirmation()}
fun normalizedMerchantName(value:String)=normalizedSearchText(value.trim())
fun List<MerchantEntity>.matchingMerchants(query:String)=filter{it.active&&normalizedMerchantName(it.name).contains(normalizedMerchantName(query))}
fun BookSnapshot.merchantInput(d:EntryDraft,value:String)=d.copy(merchant=value,merchantId=(resolveMerchant(book.id,d.kind,null,value,merchants) as? MerchantResolution.Resolved)?.merchant?.id,merchantManuallyEdited=true,merchantLocated=false)

/** The form and save path agree about which transfers need a preview. */
fun EntryDraft.transferNeedsReview(sameCurrency:Boolean)=statementOrigin!=null||id!=null||!sameCurrency||
    feeAmount.isNotBlank()||amount.toBigDecimalOrNull()?.stripTrailingZeros()!=toAmount.toBigDecimalOrNull()?.stripTrailingZeros()

/** Changes the form cannot show by itself are previewed; merchant and balance checks are separate. */
suspend fun LedgerRepository.entryNeedsReview(bookId:String,d:EntryDraft):Boolean {
    if(d.statementOrigin!=null||d.cardPaymentChoice=="INSTALLMENT")return true
    if(d.kind==EntryKind.TRANSFER)return d.transferNeedsReview(
        dao.account(bookId,d.accountId?:"")?.currency==dao.account(bookId,d.toAccountId?:"")?.currency)
    val old=d.id?.let{dao.event(bookId,it)}
    val account=dao.account(bookId,d.accountId?:"")
    val linked=old?.let{dao.refunds(bookId,it.id)}.orEmpty()
    val settlement=old?.let{dao.settlement(bookId,it.id)}
    return d.occurrenceId!=null || d.activityId!=null || d.kind==EntryKind.REFUND ||
        old!=null&&(old.currency!=account?.currency || account?.currency!=dao.book(bookId)?.currency || linked.isNotEmpty() || settlement?.confirmed==false || dao.eventActivity(bookId,old.id)!=null)
}

internal fun validateEntryCategory(kind:String,category:CategoryEntity,enabled:Boolean,previous:String?) {
    require(category.kind==kind&&(enabled||previous==category.id)){"分类用途不符或已归档 / カテゴリの用途が異なるかアーカイブ済みです"}
}
