package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class EntryCurrencyTest {
    private val rate=ReferenceRateSnapshot(Currency.USD,Currency.JPY,"150","2026-10-14","2026-10-14T00:00:00Z")
    private val foreign=EntryDraft(id="expense",originalCurrency=Currency.USD,amount="10",accountAmount="1500",
        settlementConfirmed=true,manualRate="150",referenceAccountLinked=true,referenceExpectedAccountMinor=1500,referenceRates=listOf(rate))

    @Test fun selectingCurrentCurrencyPreservesConfirmationAndConversionEvidence() {
        assertSame(foreign,changeEntryOriginalCurrency(foreign,Currency.JPY,Currency.USD))
        val implicit=EntryDraft(amount="1500")
        assertSame(implicit,changeEntryOriginalCurrency(implicit,Currency.JPY,Currency.JPY))
    }

    @Test fun recordedActualSettlementStaysTheFactWhenItsPriceCurrencyIsCorrected() {
        val same=changeEntryOriginalCurrency(foreign,Currency.JPY,Currency.JPY)
        assertTrue(same.settlementConfirmed)
        assertEquals("1500",same.amount);assertEquals("",same.accountAmount)
        assertEquals("",same.manualRate);assertTrue(same.referenceRates.isEmpty())
        assertNull(same.referenceExpectedAccountMinor);assertFalse(same.referenceAccountLinked)
        val changed=changeEntryOriginalCurrency(same,Currency.JPY,Currency.CNY)
        assertTrue(changed.settlementConfirmed)
        assertEquals("1500",changed.accountAmount);assertEquals("",changed.amount)
        // A saved pending record is never confirmed as a side effect.
        assertFalse(changeEntryOriginalCurrency(foreign.copy(settlementConfirmed=false),Currency.JPY,Currency.JPY).settlementConfirmed)
    }
    @Test fun newPriceKeepsItsNumberAndForeignSettlementStartsAsAnEstimate() {
        val yen=changeEntryOriginalCurrency(EntryDraft(amount="1000",accountId="cny"),Currency.CNY,Currency.JPY)
        assertEquals("1000",yen.amount);assertEquals("",yen.accountAmount);assertFalse(yen.settlementConfirmed);assertTrue(yen.currencyChosen)
        val back=changeEntryOriginalCurrency(yen.copy(accountAmount="41.6"),Currency.CNY,Currency.CNY)
        assertEquals("1000",back.amount);assertEquals("",back.accountAmount);assertTrue(back.settlementConfirmed)
    }
    @Test fun switchingAccountsLeavesNoConversionUnlessThePriceReallyUsesAnotherCurrency() {
        fun switch(d:EntryDraft,from:Currency,to:Currency,remembered:Currency?=null)=changeEntryAccount(d,"next",from,to,Currency.JPY,remembered)
        // Yen price paid from a yuan account, then moved back to a yen card.
        val yuan=switch(EntryDraft(amount="1000"),Currency.JPY,Currency.CNY)
        assertEquals(Currency.JPY,yuan.originalCurrency);assertEquals("1000",yuan.amount);assertFalse(yuan.settlementConfirmed)
        val card=switch(yuan.copy(accountAmount="41.6",referenceAccountLinked=true),Currency.CNY,Currency.JPY)
        assertEquals(Currency.JPY,card.originalCurrency);assertEquals("1000",card.amount);assertEquals("",card.accountAmount)
        assertTrue(card.settlementConfirmed);assertFalse(card.referenceAccountLinked)
        // An assumed yuan price does not survive leaving the yuan account; a chosen one does.
        val assumed=switch(EntryDraft(amount="1000"),Currency.CNY,Currency.JPY)
        assertEquals(Currency.JPY,assumed.originalCurrency);assertTrue(assumed.settlementConfirmed)
        val chosen=switch(EntryDraft(amount="1000",originalCurrency=Currency.CNY,currencyChosen=true),Currency.CNY,Currency.JPY)
        assertEquals(Currency.CNY,chosen.originalCurrency);assertFalse(chosen.settlementConfirmed)
        // Saved prices and preset amounts are facts, not assumptions.
        assertEquals(Currency.CNY,switch(EntryDraft(id="saved",amount="10",originalCurrency=Currency.CNY),Currency.CNY,Currency.JPY).originalCurrency)
        assertEquals(Currency.CNY,switch(EntryDraft(amount="10",fromTemplate=true),Currency.CNY,Currency.JPY).originalCurrency)
        // With no amount yet, the price follows the new account's last use, then its own currency.
        assertEquals(Currency.JPY,switch(EntryDraft(),Currency.JPY,Currency.CNY,Currency.JPY).originalCurrency)
        assertEquals(Currency.CNY,switch(EntryDraft(),Currency.JPY,Currency.CNY).originalCurrency)
        val saved=foreign.copy(accountId="old");assertEquals(saved.copy(accountId="next"),switch(saved,Currency.JPY,Currency.JPY))
    }
    @Test fun bookAmountIsNeverConvertedWhenPriceOrAccountUsesTheBookCurrency() {
        val d=EntryDraft(amount="1000",originalCurrency=Currency.JPY,accountAmount="41.6")
        assertEquals("1000",d.exactBaseText(Currency.CNY,Currency.JPY))
        assertEquals("1500",foreign.exactBaseText(Currency.JPY,Currency.JPY))
        assertNull(EntryDraft(amount="10").exactBaseText(Currency.CNY,Currency.JPY))
        assertNull(foreign.exactBaseText(Currency.CNY,Currency.JPY))
    }
}
