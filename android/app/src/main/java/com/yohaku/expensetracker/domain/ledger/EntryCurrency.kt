package com.yohaku.expensetracker.domain.ledger

import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.EntryDraft
import com.yohaku.expensetracker.domain.model.EntryKind

/** The price the user pays or receives is the primary amount; account and book amounts follow from it. */
fun EntryDraft.priceCurrency(accountCurrency:Currency)=originalCurrency?:accountCurrency
/** Refunds can settle for less than the refunded amount even in one currency. */
fun EntryDraft.settlementText(accountCurrency:Currency)=if(kind!=EntryKind.REFUND&&priceCurrency(accountCurrency)==accountCurrency)amount else accountAmount
/**
 * The one rule for book amounts: an amount already in the book currency is exact and is never converted.
 * The account amount comes first, then the price; null means a third currency really needs a conversion.
 */
fun <C,T> exactBaseAmount(book:C,account:C,accountAmount:T,price:C,priceAmount:T):T?=when(book) {
    account->accountAmount
    price->priceAmount
    else->null
}
fun EntryDraft.exactBaseText(accountCurrency:Currency,bookCurrency:Currency):String?=
    exactBaseAmount(bookCurrency,accountCurrency,settlementText(accountCurrency),priceCurrency(accountCurrency),amount)

/** Keeps the price and drops every amount converted for the previous currency pair. */
private fun EntryDraft.withPriceCurrency(accountCurrency:Currency,price:Currency)=copy(originalCurrency=price,accountAmount="",baseAmount="",
    // The same currency leaves nothing to convert, while a new conversion is only an estimate.
    settlementConfirmed=price==accountCurrency,
    manualRate="",rateSource="manual",referenceAccountLinked=false,referenceBaseLinked=false,
    referenceExpectedAccountMinor=null,referenceExpectedBaseMinor=null,referenceRates=emptyList())

/**
 * Switches the paying account. A chosen or recorded price currency always stays. An assumed one follows the new account
 * while no amount is written ([remembered] is that account's or category's last price currency), and also when the new
 * account uses the book currency, so leaving a foreign account does not keep an unasked conversion.
 */
fun changeEntryAccount(d:EntryDraft,accountId:String?,from:Currency,to:Currency,book:Currency,remembered:Currency?=null):EntryDraft {
    val price=d.priceCurrency(from)
    val recorded=d.id!=null||d.currencyChosen
    val preset=d.occurrenceId!=null||d.fromTemplate||d.rateSource=="statement"
    val next=when {
        recorded->price
        d.amount.isBlank()->remembered?:if(from==to)price else to
        preset->price
        from!=to&&to==book->to
        else->price
    }
    val moved=d.copy(accountId=accountId)
    return if(from==to&&next==price)moved else moved.withPriceCurrency(to,next)
}

/** The number written stays the price. Only a recorded actual settlement keeps the account amount as the known fact. */
fun changeEntryOriginalCurrency(d:EntryDraft,accountCurrency:Currency,currency:Currency):EntryDraft {
    val price=d.priceCurrency(accountCurrency)
    if(currency==price)return d
    if(d.id==null||!d.settlementConfirmed)return d.withPriceCurrency(accountCurrency,currency)
        .copy(currencyChosen=true,settlementConfirmed=if(d.id==null)currency==accountCurrency else d.settlementConfirmed)
    val settled=d.settlementText(accountCurrency)
    return d.withPriceCurrency(accountCurrency,currency).copy(settlementConfirmed=true,currencyChosen=true,baseAmount=d.baseAmount,
        amount=if(currency==accountCurrency)settled else if(price==accountCurrency)"" else d.amount,
        accountAmount=if(currency==accountCurrency)"" else settled)
}
