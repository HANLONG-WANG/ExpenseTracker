package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class EntryDefaultsTest {
    private val bank=AccountEntity("b","bank","銀行","BANK","JPY",0,"2026-10-01")
    private val card=bank.copy(id="card",name="カード",type="CREDIT")
    private val cash=bank.copy(id="cash",name="現金",type="CASH")
    private fun event(id:String,account:String,kind:String="EXPENSE",created:Long=1)=EventEntity("b",id,kind,account,null,100,"JPY",100,"2026-10-10","","",createdAt=created)
    private fun snapshot(events:List<EventEntity> = emptyList())=BookSnapshot(BookEntity("b","生活","JPY","2026-10-01"),listOf(bank,card,cash),emptyList(),events,emptyList(),null)
    @Test fun accountDefaultsUseLastSaveNotTransactionDateAndFallbackWhenUnavailable() {
        val edited=event("edited","cash").copy(date="2025-01-01")
        val s=snapshot(listOf(edited,event("new","card",created=2),event("income","bank","INCOME",3))).copy(defaultSaveTimes=mapOf("edited" to 10L,"new" to 5L))
        assertEquals("cash",s.defaultEntryAccount(EntryKind.EXPENSE));assertEquals("bank",s.defaultEntryAccount(EntryKind.INCOME))
        // A disabled account gives way to the next most recent usable one, and to any usable one without history.
        assertEquals("card",s.copy(accounts=s.accounts.map{if(it.id=="cash")it.copy(active=false)else it}).defaultEntryAccount(EntryKind.EXPENSE))
        assertEquals("bank",snapshot().defaultEntryAccount(EntryKind.EXPENSE))
        val transfer=event("transfer","card","TRANSFER")
        val t=s.copy(events=s.events+transfer,transfers=listOf(TransferEntity("b","transfer","cash",100,"JPY","JPY","2026-10-10","2026-10-10",true,true,100,"JPY","","2026-10-10")))
        assertEquals("card",t.newTransferDraft("2026-10-10").accountId);assertEquals("cash",t.newTransferDraft("2026-10-10").toAccountId)
        assertEquals("bank",t.newTransferDraft("2026-10-10",fromId="bank").accountId)
        val explicit=t.newTransferDraft("2026-10-10",toAccountId="bank");assertEquals("bank",explicit.toAccountId);assertNotEquals(explicit.accountId,explicit.toAccountId)
        assertFalse(t.transferTargets().any{it.id=="card"})
    }
    @Test fun newTransferIsDoneUnlessItsArrivalStillNeedsConverting() {
        val yuan=bank.copy(id="yuan",currency="CNY");val s=snapshot().let{it.copy(accounts=it.accounts+yuan)}
        val same=s.newTransferDraft("2026-10-10","bank","cash");assertTrue(same.fromConfirmed&&same.toConfirmed)
        val foreign=s.newTransferDraft("2026-10-10","bank","yuan");assertTrue(foreign.fromConfirmed);assertFalse(foreign.toConfirmed)
        // The amount of a side whose currency changed is dropped; the untouched side keeps what was typed.
        val switched=s.withTransferAccounts(same.copy(amount="1000",toAmount="1000"),"bank","yuan")
        assertEquals("1000",switched.amount);assertEquals("",switched.toAmount);assertFalse(switched.toConfirmed)
        assertEquals("1000",s.withTransferAccounts(same.copy(amount="1000",toAmount="1000"),"cash","bank").toAmount)
    }
    @Test fun entryDateGapNamesTheOpeningDayAndTheRuleThatStartsLater() {
        val rule=FinancialRuleEntity("b","single","card","SINGLE",1,"2026-10-08","",1)
        val s=snapshot().copy(cardRules=listOf(rule))
        assertNull(s.entryDateGap("bank","2026-10-01",null))
        assertEquals(EntryDateGap("bank","2026-10-01",null),s.entryDateGap("bank","2026-09-30",null))
        assertEquals(EntryDateGap("card",null,"2026-10-08"),s.entryDateGap("card","2026-10-05","SINGLE"))
        assertNull(s.entryDateGap("card","2026-10-08","SINGLE"))
        // Without any rule there is no start to move, so nothing is suggested.
        assertNull(snapshot().entryDateGap("card","2026-10-05","SINGLE"))
    }
    @Test fun categoryRemembersItsOwnAccountAndPriceCurrencyBeforeItsGroupAndTheLastEntry() {
        val yuan=bank.copy(id="yuan",currency="CNY")
        fun category(id:String,parent:String?=null)=CategoryEntity("b",id,id,"EXPENSE",parent)
        fun bought(id:String,account:String,category:String,time:Long,currency:String="JPY")=event(id,account,created=time).copy(categoryId=category,currency=currency)
        val s=snapshot(listOf(bought("soap","yuan","daily",1),bought("lamp","cash","home",2),bought("lunch","card","food",3))).let{it.copy(accounts=it.accounts+yuan,
            categories=listOf(category("home"),category("daily","home"),category("furniture","home"),category("food"),category("travel")))}
        fun pick(d:EntryDraft)=s.withRememberedAccount(d)
        val start=s.newEntryDraft(EntryKind.EXPENSE,"2026-10-20");assertEquals("card",start.accountId)
        val daily=pick(start.copy(categoryId="daily"))
        assertEquals("yuan",daily.accountId);assertEquals(Currency.JPY,daily.originalCurrency);assertFalse(daily.settlementConfirmed)
        assertEquals("cash",pick(start.copy(categoryId="furniture")).accountId)
        val travel=pick(daily.copy(categoryId="travel"));assertEquals("card",travel.accountId);assertTrue(travel.settlementConfirmed)
        // The user's own account, a template, a plan and saved records are never replaced.
        for(kept in listOf(start.copy(accountChosen=true),start.copy(fromTemplate=true),start.copy(occurrenceId="o"),start.copy(id="saved"),s.newEntryDraft(EntryKind.EXPENSE,"2026-10-20",accountId="bank")))
            assertEquals(kept.accountId,pick(kept.copy(categoryId="daily")).accountId)
        // Statement, template and bulk-correction saves are not choices.
        assertEquals("cash",s.copy(defaultSaveTimes=mapOf("soap" to null)).withRememberedAccount(start.copy(categoryId="daily")).accountId)
    }
    @Test fun installmentMemoryRequiresAnExplicitChoiceAndKeepsPresets() {
        val s=snapshot(listOf(event("payment","card","TRANSFER").copy(cardPaymentChoice="INSTALLMENT",cardPaymentPeriods=6)))
        val d=EntryDraft(accountId="card")
        val oneTime=s.copy(accounts=s.accounts.map{if(it.id=="card")it.copy(defaultCardPayment="SINGLE")else it})
        val fresh=oneTime.newEntryDraft(EntryKind.EXPENSE,"2026-10-11",accountId="card")
        assertEquals("SINGLE",fresh.cardPaymentChoice)
        assertEquals("",fresh.cardPaymentPeriods)
        assertEquals("CARD_INSTALLMENT_RULE_INCOMPLETE",s.installmentIssue("card",fresh.date,6))
        val enabled=oneTime.copy(repeatInstallmentCards=setOf("card"))
        assertEquals("6",enabled.withRememberedCardPayment(d).cardPaymentPeriods)
        assertEquals("6",oneTime.withRememberedCardPayment(d.copy(fromTemplate=true)).cardPaymentPeriods)
        assertEquals("SINGLE",oneTime.newTransferDraft(fresh.date,"card").cardPaymentChoice)
        val deferred=s.copy(events=listOf(s.events.single().copy(cardPaymentChoice="DEFERRED",cardPaymentMonth="2027-01",cardPaymentFeeMinor=50)))
        val next=deferred.withRememberedCardPayment(d)
        assertEquals("DEFERRED",next.cardPaymentChoice);assertEquals("",next.cardPaymentMonth);assertEquals("",next.cardPaymentFee);assertEquals("",next.cardPaymentPeriods)
        assertNull(s.withRememberedCardPayment(next.copy(accountId="bank")).cardPaymentChoice)
        assertNull(s.withRememberedCardPayment(d.copy(accountId="other-card")).cardPaymentChoice)
        val configured=s.copy(accounts=s.accounts.map{if(it.id=="card")it.copy(defaultCardPayment="ACCOUNT_RULE")else it},
            events=listOf(event("unknown","card")))
        assertEquals("ACCOUNT_RULE",configured.withRememberedCardPayment(d).cardPaymentChoice)
        assertEquals("ACCOUNT_RULE",configured.copy(events=emptyList()).withRememberedCardPayment(d).cardPaymentChoice)
        assertNull(configured.withRememberedCardPayment(d.copy(id="unknown")).cardPaymentChoice)
        val edited=d.copy(id="old",cardPaymentChoice="SINGLE");assertEquals(edited,s.withRememberedCardPayment(edited))
    }
    @Test fun untouchedDraftIgnoresCategoryAndAutomaticMerchantButKeepsRealEditsAndResumedDrafts() {
        val base=EntryDraft(accountId="bank",mediaInitialized=true)
        assertTrue(base.copy(kind=EntryKind.INCOME,amount="100").hasManualInput(base))
        for(draft in listOf(base.copy(note="旅行"),base.copy(attachmentIds=listOf("file")),base.copy(receiptFileIds=listOf("receipt")))) {
            assertTrue(draft.hasManualInput(base));assertTrue(draft.hasManualInput(null))
        }
        val selected=base.copy(categoryId="food")
        assertFalse(selected.hasManualInput(base))
        assertFalse(selected.copy(merchant="近所",merchantId="shop",merchantLocated=true).hasManualInput(base))
        assertTrue(selected.copy(merchant="近所",merchantId="shop",merchantManuallyEdited=true).hasManualInput(base))
        assertTrue(selected.copy(amount="100").hasManualInput(base));assertTrue(selected.copy(attachmentIds=listOf("file")).hasManualInput(base))
        assertTrue(selected.hasManualInput(null));assertFalse(base.hasManualInput(null))
        val edit=selected.copy(id="old",amount="100");assertFalse(edit.hasManualInput(edit));assertTrue(edit.copy(amount="200").hasManualInput(edit))
        assertTrue(edit.copy(categoryId="other").hasManualInput(edit))
        val transfer=base.copy(kind=EntryKind.TRANSFER,toAccountId="cash");assertFalse(transfer.hasManualInput(transfer));assertTrue(transfer.copy(amount="100").hasManualInput(transfer));assertTrue(transfer.hasManualInput(null))
    }
    @Test fun negativeBalanceWarningOnlyAppliesToDecreasingFunds() {
        assertTrue(AccountBalanceChange(bank,100,-1).needsNegativeBalanceConfirmation())
        assertTrue(AccountBalanceChange(bank,-10,-20).needsNegativeBalanceConfirmation())
        assertFalse(AccountBalanceChange(bank,-20,-10).needsNegativeBalanceConfirmation())
        assertFalse(AccountBalanceChange(bank,100,0).needsNegativeBalanceConfirmation())
        assertFalse(AccountBalanceChange(card,100,-1).needsNegativeBalanceConfirmation())
        assertFalse(AccountBalanceChange(card.copy(type="LOAN"),100,-1).needsNegativeBalanceConfirmation())
    }
    @Test fun merchantNamesMatchWidthAndCaseIncludingDisabledButNotAmbiguousOrIncome() {
        val s=snapshot().copy(merchants=listOf(MerchantEntity("b","shop","Ｃａｆｅ １２"),MerchantEntity("b","off","Cafe 12",active=false)))
        assertEquals(listOf("shop"),s.merchants.matchingMerchants("cAFE").map{it.id})
        assertNull(s.merchantInput(EntryDraft(),"cafe 12").merchantId) // Historical duplicate stays ambiguous, even when one is disabled.
        assertEquals("shop",s.copy(merchants=s.merchants.take(1)).merchantInput(EntryDraft()," cafe 12 ").merchantId)
        assertEquals("off",s.copy(merchants=s.merchants.drop(1)).merchantInput(EntryDraft(),"cafe 12").merchantId)
        for(kind in listOf(EntryKind.INCOME,EntryKind.TRANSFER))assertNull(s.copy(merchants=s.merchants.take(1)).merchantInput(EntryDraft(kind=kind,merchantId="shop"),"Cafe 12").merchantId)
        assertNull(s.merchantInput(EntryDraft(merchantId="shop"),"Cafe 1").merchantId)
        val recorded=event("purchase","bank").copy(merchant=" cafe 12 ")
        assertFalse(s.merchantKey(recorded).startsWith("id:"))
        val written=s.copy(merchants=s.merchants.take(1),eventMerchants=listOf(EventMerchantEntity("b",recorded.id,"shop")))
        assertEquals("id:shop",written.merchantKey(recorded))
        assertEquals("name:cafe 12",s.copy(merchants=s.merchants.take(1)).merchantKey(recorded))
    }
    @Test fun merchantBaselineIsMinimalAndOldDraftJsonRemainsUnbased() {
        val json=kotlinx.serialization.json.Json { encodeDefaults=true }
        val old=json.decodeFromString<EntryDraft>("""{"id":"entry","merchant":"Old","merchantId":null}""")
        assertNull(old.merchantBaseline);assertEquals(0L,old.merchantSyncVersion)
        val d=old.copy(merchantBaseline=MerchantBaseline("Old",null))
        assertEquals(d,json.decodeFromString<EntryDraft>(json.encodeToString(EntryDraft.serializer(),d)))
        val e=event("entry","bank").copy(merchant="Old")
        assertEquals(MerchantBaseline("Old",null),snapshot(listOf(e)).editingEntryDraft(e).merchantBaseline)
        val initial=d.copy(categoryId="food")
        assertFalse(initial.copy(merchantBaseline=MerchantBaseline("New","shop"),merchantSyncVersion=4).hasManualInput(initial))
    }

    @Test fun editingMerchantUsesCurrentRecordUnlessBothSidesChangedToDifferentOwners() {
        val a=MerchantEntity("b","a","A");val b=a.copy(id="b",name="B");val c=a.copy(id="c",name="C")
        val shops=listOf(a,b,c)
        val baseline=MerchantBaseline("A","a")
        val d=EntryDraft(id="entry",merchant="A",merchantId="a",merchantBaseline=baseline,merchantManuallyEdited=true)
        assertEquals(MerchantBaseline("C","c"),d.resolveEditingMerchant("b",MerchantBaseline("C","c"),shops).value)
        val edited=d.copy(merchant="b",merchantId=null)
        assertNull(edited.resolveEditingMerchant("b",baseline,shops).conflict)
        assertNotNull(edited.resolveEditingMerchant("b",MerchantBaseline("C","c"),shops).conflict)
        assertNull(edited.resolveEditingMerchant("b",MerchantBaseline("B","b"),shops).conflict)
        assertTrue(d.copy(merchantBaseline=null).resolveEditingMerchant("b",MerchantBaseline("C","c"),shops).conflict!!.legacy)
        assertNull(d.copy(merchantBaseline=null).resolveEditingMerchant("b",baseline,shops).conflict)
        val latest=MerchantBaseline("C","c")
        assertEquals(latest,d.syncMerchantFields(latest,shops).merchantBaseline)
        assertEquals(edited,edited.syncMerchantFields(latest,shops))
        // Clearing an invalid live ID must preserve the evidence that the original ID was deleted.
        val deleted=d.clearMissingMerchant(listOf(b,c))
        assertNull(deleted.merchantId);assertEquals(baseline,deleted.merchantBaseline)
        assertNull(deleted.resolveEditingMerchant("b",MerchantBaseline("A",null),listOf(b,c)).conflict)
        assertNotNull(deleted.copy(merchant="B").resolveEditingMerchant("b",MerchantBaseline("A",null),listOf(b,c)).conflict)
    }

}
