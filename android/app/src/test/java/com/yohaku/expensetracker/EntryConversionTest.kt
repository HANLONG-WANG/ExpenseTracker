package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class EntryConversionTest {
    private val bank=AccountEntity("b","bank","銀行","BANK","JPY",0,"2026-10-01")
    private val cash=bank.copy(id="cash",name="現金",type="CASH")
    private val yuan=bank.copy(id="yuan",name="人民币",currency="CNY")
    private fun event(id:String,account:String,kind:String,amount:Long=1000,date:String="2026-10-10")=EventEntity("b",id,kind,account,null,amount,"JPY",amount,date,id,"")
    private fun settled(e:EventEntity,date:String=e.date,original:String?=null)=SettlementEntity("b",e.id,e.amountMinor,"JPY",true,date,"manual",date,e.amountMinor,e.amountMinor,original)
    private fun snapshot(vararg events:EventEntity)=BookSnapshot(BookEntity("b","生活","JPY","2026-10-01"),listOf(bank,cash,yuan),emptyList(),events.toList(),emptyList(),null)
        .copy(settlements=events.map{settled(it)})

    @Test fun recordedSideKeepsItsMoneyAndTheOtherSideStaysOpenOnlyWhenConverted() {
        val out=event("atm","bank","EXPENSE");val s=snapshot(out)
        val expense=s.convertedTransferDraft(out,EntryDraft(id="atm",accountId="bank",amount="1000",accountAmount="1000",date="2026-10-10",settlementDate="2026-10-10"))
        assertEquals("atm",expense.id);assertEquals("bank",expense.accountId);assertEquals("cash",expense.toAccountId)
        assertEquals("1000",expense.amount);assertEquals("1000",expense.toAmount);assertTrue(expense.fromConfirmed&&expense.toConfirmed)
        val received=event("salary","bank","INCOME")
        val income=snapshot(received).copy(accounts=listOf(bank,yuan)).convertedTransferDraft(received,EntryDraft(id="salary",kind=EntryKind.INCOME,accountId="bank",amount="1000",accountAmount="1000",date="2026-10-10",settlementDate="2026-10-10"))
        assertEquals("yuan",income.accountId);assertEquals("bank",income.toAccountId)
        assertEquals("",income.amount);assertEquals("1000",income.toAmount);assertFalse(income.fromConfirmed);assertTrue(income.toConfirmed)
    }
    @Test fun recordsOthersDependOnCannotBecomeTransfers() {
        val out=event("shop","bank","EXPENSE");val refund=event("back","bank","REFUND",200)
        assertNull(snapshot(out).transferConversionIssue(out))
        val refunded=snapshot(out,refund).copy(settlements=listOf(settled(out),settled(refund,original="shop")))
        assertNotNull(refunded.transferConversionIssue(out))
        // A refund already in the recycle bin no longer holds it.
        assertNull(refunded.copy(events=listOf(out,refund.copy(deletedAt=1))).transferConversionIssue(out))
        val occurrence=OccurrenceEntity("b","o","r","2026-10-10","家賃","bank","c","JPY",1000,1000,false,"COMPLETED","shop")
        assertNotNull(snapshot(out).copy(occurrences=listOf(occurrence)).transferConversionIssue(out))
        assertNotNull(snapshot(out).transferConversionIssue(out.copy(historicalIncluded=true)))
        assertNotNull(snapshot(refund).transferConversionIssue(refund))
    }
    @Test fun previewNamesEverythingATransferCannotCarry() {
        val dinner=event("dinner","bank","EXPENSE");val s=snapshot(dinner,event("other","cash","INCOME"))
        val linked=s.copy(treats=listOf(TreatEntity("b","t","trip","dinner",null,1000,"JPY",1000,dinner.date,"","EQUAL","{}")),
            allocations=listOf(TreatAllocationEntity("b","t","ME",null,400,400),TreatAllocationEntity("b","t","FRIEND","mika",600,600)),
            reserveUses=listOf(ReserveUseEntity("b","dinner","meals",500)),eventActivities=listOf(EventActivityEntity("b","dinner","trip")))
        assertEquals(ConversionLoss(listOf("mika" to Money(Currency.JPY,600)),listOf("meals" to Money(Currency.JPY,500)),listOf("trip")),linked.conversionLoss(setOf("dinner","other")))
        assertEquals(ConversionLoss(emptyList(),emptyList(),emptyList()),linked.conversionLoss(setOf("other")))
    }
    @Test fun counterpartsAreTheOppositeMoneyWithinAWeekNearestFirst() {
        val out=event("out","bank","EXPENSE")
        val near=event("near","cash","INCOME",date="2026-10-11");val far=event("far","cash","INCOME",date="2026-10-15")
        val s=snapshot(out,far,near,event("late","cash","INCOME",date="2026-10-18"),event("other-amount","cash","INCOME",900),event("same-account","bank","INCOME"),event("spent","cash","EXPENSE"))
        val draft=EntryDraft(id="out",kind=EntryKind.TRANSFER,accountId="bank",toAccountId="yuan",amount="1000")
        assertEquals(listOf("near","far"),s.transferCounterparts(draft).map{it.id})
        assertTrue(s.transferCounterparts(draft.copy(id=null)).isEmpty())
        val merged=s.withTransferCounterpart(draft,near)
        assertEquals("near",merged.replacesEventId);assertEquals("cash",merged.toAccountId);assertEquals("1000",merged.toAmount);assertEquals("2026-10-11",merged.toDate);assertTrue(merged.toConfirmed)
        assertEquals("near",s.keepTransferCounterpart(merged).replacesEventId)
        assertNull(s.keepTransferCounterpart(merged.copy(toAccountId="yuan")).replacesEventId)
        assertNull(s.withTransferCounterpart(merged,null).replacesEventId)
    }
    @Test fun aReceivedPaymentMergedWithACardPurchaseTakesOverTheCardSide() {
        val card=bank.copy(id="card",name="カード",type="CREDIT",defaultCardPayment="SINGLE")
        val income=event("in","bank","INCOME")
        val purchase=event("buy","card","EXPENSE",date="2026-10-09").copy(cardPaymentChoice="INSTALLMENT",cardPaymentMode="INSTALLMENT",cardPaymentPeriods=3,cardBillingMonth="2026-11",note="分割")
        // Posted two days after the card was used; the bill follows the day of use.
        val s=snapshot(income,purchase).copy(accounts=listOf(cash,bank,card),settlements=listOf(settled(income),settled(purchase,date="2026-10-11")))
        val draft=s.convertedTransferDraft(income)
        val merged=s.withTransferCounterpart(draft,s.transferCounterparts(draft).single())
        fun side(d:EntryDraft)=listOf(d.accountId,d.date,d.cardPaymentChoice,d.cardPaymentPeriods,d.cardBillingMonth)
        val expected=listOf("card","2026-10-09","INSTALLMENT","3","2026-11")
        assertEquals(expected,side(merged));assertEquals("in",merged.id)
        // Following the account change once more must not replace the purchase's own facts.
        assertEquals(expected,side(s.withRememberedCardPayment(merged)))
        val saved=s.keepCardPurchase(merged)
        assertEquals("buy",saved.id);assertEquals("in",saved.replacesEventId);assertEquals(expected,side(saved));assertEquals("分割",saved.note)
        assertEquals(listOf("in"),s.transferCounterparts(saved).map{it.id});assertEquals("in",s.keepTransferCounterpart(saved).replacesEventId)
        assertNull(s.keepTransferCounterpart(merged.copy(toAccountId="cash")).replacesEventId)
        // Without a purchase to take over it is filled like a new transfer; an unused card starts from its own default.
        val unused=snapshot(income).copy(accounts=listOf(cash,bank,card))
        assertEquals("SINGLE",unused.withRememberedCardPayment(unused.withTransferAccounts(unused.convertedTransferDraft(income),"card","bank")).cardPaymentChoice)
        // An ordinary bank expense has no bills to protect; the edited record stays.
        val paid=event("paid","cash","EXPENSE");val plain=snapshot(income,paid)
        val simple=plain.withTransferCounterpart(plain.convertedTransferDraft(income),paid)
        assertEquals("in",plain.keepCardPurchase(simple).id)
    }
}
