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
}
