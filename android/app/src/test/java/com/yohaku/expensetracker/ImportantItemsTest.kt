package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.ui.features.isPaymentRequest
import com.yohaku.expensetracker.ui.features.payableTotal
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ImportantItemsTest {
    @Test fun billGroupsCombineSameDebitAndKeepPayersAndUnknownAmountsSeparate() {
        val fixture=CashProjectionFixture(1000)
        val s=fixture.snapshot()
        val first=s.importantPayments(fixture.graph,s.cashTimeline(fixture.graph,
            LocalDate.parse("2026-10-15"),LocalDate.parse("2026-11-30"))).single()
        val second=first.copy(item=first.item.copy(id="bill:second",amountMinor=200,estimated=true,issue="PENDING_CLEARING"),
            outstandingMinor=400,confirmed=false)
        val payments=listOf(first.copy(item=first.item.copy(issue="PENDING_CLEARING")),second)
        val group=payments.billGroups().single()
        assertEquals("card:2026-10-20:bank:JPY",group.key.stableKey)
        assertEquals(1400L,group.outstandingMinor);assertEquals(1200L,group.cashRequiredMinor)
        assertEquals(2,group.count);assertEquals(1,group.confirmedCount);assertEquals(1,group.predictedCount)
        assertTrue(group.hasUnconfirmed);assertTrue(group.estimated)
        assertEquals(listOf("PENDING_CLEARING"),group.issues)
        assertEquals(2,(payments+second.copy(item=second.item.copy(accountId="payer"))).billGroups().size)
        assertEquals(2,(payments+second.copy(item=second.item.copy(currency="CNY"))).billGroups().size)
        val unknown=listOf(first,second.copy(item=second.item.copy(amountMinor=null))).billGroups().single()
        assertNull(unknown.cashRequiredMinor);assertEquals(1400L,unknown.outstandingMinor)
        assertEquals(group.key,payments.reversed().billGroups().single().key)
        assertTrue(listOf(first.copy(item=first.item.copy(kind="CARD_RECURRENCE"))).billGroups().isEmpty())
    }

    @Test fun upcomingPaymentsMergeOneCardDebitAndKeepOnlyCashStillNeeded() {
        val fixture=CashProjectionFixture(1000)
        val s=fixture.snapshot()
        val bill=s.importantPayments(fixture.graph,s.cashTimeline(fixture.graph,
            LocalDate.parse("2026-10-15"),LocalDate.parse("2026-11-30"))).single()
        fun p(id:String,kind:String="BILL",date:String=bill.item.scheduledDate,amount:Long?=300,payer:String?=bill.item.accountId,estimated:Boolean=false,
            paid:Long?=null,issue:String?=null)=bill.copy(item=bill.item.copy(id=id,kind=kind,sourceId=if(kind=="RECURRENCE")"occurrence:$id" else bill.item.sourceId,
            scheduledDate=date,amountMinor=amount,accountId=payer,estimated=estimated,paidTowardEstimateMinor=paid,issue=issue))
        val payments=listOf(
            p("bill:a",amount=1000),p("bill:b",amount=2000),p("cardOccurrence:sub:1",kind="CARD_RECURRENCE",amount=3000,estimated=true),
            p("bill:paid",amount=null,estimated=true,paid=500),p("bill:clearing",amount=0,issue="PENDING_CLEARING"),
            p("bill:other",amount=null,payer="payer"),p("cardOccurrence:unknown:1",kind="CARD_RECURRENCE",payer=null),
            p("occurrence:rent",kind="RECURRENCE"),p("occurrence:water",kind="RECURRENCE",amount=null,date="2026-10-01"),
            p("bill:fee",amount=0,issue="FEE_PENDING",date="2026-11-20"))
        val timeline=CashTimeline("2026-10-15","2026-11-30",emptyList(),payments.map{CashTimelineStep(it.item,null,null)})
        val calendar=s.calendarRows(timeline,"2026-10").filterIsInstance<OutlookRow.Group>()
        val card=calendar.single{it.key.sourceId==fixture.card.id&&it.key.accountId=="bank"&&it.key.scheduledDate==fixture.due}
        assertFalse(card.paid.single{it.issue=="PENDING_CLEARING"}.isPaymentRequest())
        assertTrue(card.paid.single{it.paidTowardEstimateMinor!=null}.isPaymentRequest())
        assertEquals(3,card.funding.size);assertEquals(2,card.paid.size);assertEquals(6000L,card.cashRequiredMinor)
        assertNull(calendar.single{it.key.accountId=="payer"}.cashRequiredMinor)
        val home=timeline.upcomingPaymentGroups()
        assertEquals(listOf("occurrence:water","bill:other","occurrence:rent"),home.map{it.funding.first().id})
        val cardOnly=timeline.copy(steps=timeline.steps.take(5)).upcomingPaymentGroups().single()
        assertEquals(card,cardOnly)
        val important=payments.take(5).billGroups().single()
        assertEquals(3000L,important.cashRequiredMinor);assertFalse(important.cashEstimated)
        assertTrue(important.hasUnconfirmed||important.estimated)
        val reminder=s.paymentReminders(payments.take(5)).single()
        assertEquals("repayment:"+important.key.stableKey,reminder.key)
        assertEquals(important.cashRequiredMinor,reminder.amountMinor)
        assertEquals(if(s.book.language=="ja")"請求2件"else "2笔账单",reminder.title)
        val fee=timeline.copy(steps=timeline.steps.takeLast(1)).upcomingPaymentGroups().single()
        assertEquals(0L,fee.cashRequiredMinor)
    }

    @Test fun calendarKeepsPendingRefundsTransfersFutureEntriesAndOriginalOverdueDates() {
        val fixture=CashProjectionFixture(due="2026-09-28")
        val events=listOf("EXPENSE","INCOME","REFUND","TRANSFER","EXPENSE").mapIndexed{i,kind->
            EventEntity("b","e$i",kind,"bank",null,100,"JPY",100,if(i==4)"2026-10-02"else "2026-09-30","","")
        }
        val s=fixture.snapshot().copy(events=events)
        val timeline=s.cashTimeline(fixture.graph,LocalDate.parse("2026-10-01"),LocalDate.parse("2026-10-31"))
        val steps=events.map{e->CashTimelineStep(CashTimelineItem(e.id,if(e.kind=="TRANSFER")"TRANSFER"else "ACTUAL",e.id,
            maxOf(timeline.asOf,e.date),e.kind,"bank","JPY",100,true,100,issue="PENDING_POSTING",scheduledDate=e.date),null,null)}
        val rows=s.calendarRows(timeline.copy(steps=steps+timeline.steps),"2026-10")
        assertEquals(listOf("e2","e3","e4"),rows.filterIsInstance<OutlookRow.Single>().map{it.item.id})
        assertEquals("2026-09-28",rows.filterIsInstance<OutlookRow.Group>().single().key.scheduledDate)
        assertEquals(listOf("EXPENSE","INCOME","REFUND","TRANSFER",null),steps.map{s.pendingPostingKind(it.item,timeline.asOf)})
        val request=timeline.steps.single().item.copy(kind="REQUEST",amountMinor=0,accountDeltaMinor=0,pendingRequestDetails=true)
        assertEquals(OutlookRow.Single(request),listOf(request).outlookRows().single())
    }

    @Test fun calendarKeepsPaidRepaymentsOutOfTheTotalAndOverdue() {
        val fixture=CashProjectionFixture(1000,due="2026-10-26")
        val base=fixture.pending(fixture.snapshot(),300).copy(repaymentAllocations=emptyList())
        fun BookSnapshot.on(date:String)=copy(events=events.map{it.copy(date=date)},postings=postings.map{it.copy(date=date)}).let{it.copy(storedPostings=it.postings)}
        fun rows(s:BookSnapshot)=s.calendarRows(s.cashTimeline(fixture.graph,LocalDate.parse("2026-10-15"),LocalDate.parse("2026-10-31")),"2026-10")
        val s=base.on("2026-10-02");val rows=rows(s)
        val paid=rows.filterIsInstance<OutlookRow.Single>().single()
        assertEquals("payment:payment",paid.item.id);assertEquals(300L,paid.item.amountMinor)
        assertTrue(rows.none{s.isOverdue(it,"2026-10-15")});assertTrue(s.isOverdue(rows.single{it is OutlookRow.Group},"2026-10-27"))
        val total=s.payableTotal(rows)
        assertEquals(1,total.count);assertEquals(mapOf("JPY" to 1000L),total.amounts)
        assertEquals(0,s.payableTotal(listOf(paid)).count)
        // Dated ahead, the same repayment is one coming debit rather than a paid one next to it.
        assertEquals(listOf("posting:debit"),rows(base.on("2026-10-20")).filterIsInstance<OutlookRow.Single>().map{it.item.id})
        // A coming transfer between own accounts stays listed; only its fee is to be paid.
        val moved=s.copy(events=s.events+EventEntity("b","move","TRANSFER","bank",null,500,"JPY",0,"2026-10-28","",""),
            transfers=listOf(TransferEntity("b","move","payer",500,"JPY","JPY","2026-10-28","2026-10-28",true,true,500,"JPY","","2026-10-28")),
            storedPostings=s.storedPostings+PostingEntity("b","move:from","move","bank",-500,"JPY","2026-10-28")+PostingEntity("b","move:fee","move","bank",-20,"JPY","2026-10-28"),
            expenseComponents=listOf(ExpenseComponentEntity("b","move:fee","move","bank",20,"JPY",20,"2026-10-28",true,"SEPARATE",20,"JPY")))
        val withTransfer=rows(moved)
        assertTrue(withTransfer.any{it is OutlookRow.Single&&it.item.id=="posting:move:from"})
        val movedTotal=moved.payableTotal(withTransfer)
        assertEquals(2,movedTotal.count);assertEquals(mapOf("JPY" to 1020L),movedTotal.amounts)
    }

    @Test fun effectiveDeadlinesAndPendingClearingDisappearOnlyWhenTheirObligationsAreResolved() {
        val fixture=CashProjectionFixture(1000,"2026-10-26",bankOpening=100,payerOpening=10000)
        val b="b";val card=fixture.card.id;val payer=fixture.payer.id;val bill=fixture.bill
        val rule=FinancialRuleVersion("rule",b,card,FinanceMode.INSTALLMENT,"2026-10-01","Asia/Tokyo",
        deadlines=listOf(ChangeDeadline(bill.id,FinanceMode.INSTALLMENT,"2026-10-18","18:00","Asia/Tokyo")))
        fun entity(id:String,version:Int,rule:FinancialRuleVersion)=FinancialRuleEntity(b,id,card,"INSTALLMENT",version,rule.effectiveFrom,kotlinx.serialization.json.Json.encodeToString(FinancialRuleVersion.serializer(),rule),version.toLong())
        val f=fixture.graph.copy(storedRules=listOf(entity("old",1,rule),entity("current",2,rule.copy(deadlines=rule.deadlines.map{it.copy(date="2026-10-20")})),
        entity("future",3,rule.copy(effectiveFrom="2026-11-01",deadlines=rule.deadlines.map{it.copy(date="2026-11-20")}))))
        var s=fixture.snapshot()
        assertEquals("2026-10-20",s.financialDeadlines(f,"2026-10-15","2027-01-15").single().deadline.date)
        assertEquals("2026-10-20",s.financialDeadlines(f,"2026-10-21","2027-01-15").single().deadline.date)
        assertTrue(s.financialDeadlines(f,"2026-10-15","2026-10-19").isEmpty())
        // Moving all principal leaves the original fees payable, but no principal to rearrange.
        val feeBill=bill.copy(confirmedTotalMinor=1200,confirmedFeeMinor=200)
        val feeGraph=f.copy(bills=listOf(feeBill))
        val moved=s.copy(billAdjustments=listOf(FinancialBillAdjustmentEntity(b,"adjustment","arrangement",bill.id,1000,0)))
        assertEquals(200L,moved.billOutstanding(feeBill).totalMinor)
        assertTrue(moved.financialDeadlines(feeGraph,"2026-10-15","2026-11-30").isEmpty())
        assertEquals(200L,moved.importantPayments(feeGraph,moved.cashTimeline(feeGraph,LocalDate.parse("2026-10-15"),LocalDate.parse("2026-11-30"))).single().outstandingMinor)
        s=fixture.pending(s,1000,payer)
        val timeline=s.cashTimeline(f,LocalDate.parse("2026-10-15"),LocalDate.parse("2026-11-30"))
        val important=s.importantPayments(f,timeline).single()
        assertEquals(1000L,important.outstandingMinor);assertEquals(0L,important.item.amountMinor)
        assertEquals("PENDING_CLEARING",important.item.issue);assertTrue(important.confirmed)
        assertEquals(1,s.financialDeadlines(f,"2026-10-15","2026-11-30").size)
        assertEquals(9000L,s.balance(s.accounts.first{it.id==payer}));assertEquals(1000L,s.balance(s.accounts.first{it.id==card}))
        s=s.copy(repayments=s.repayments.map{it.copy(platformConfirmed=true,clearingSource=com.yohaku.expensetracker.domain.finance.ClearingSource.PLATFORM,clearingDate="2026-10-15")},
        postings=s.postings+PostingEntity(b,"credit","payment",card,-1000,"JPY","2026-10-15"))
        assertTrue(s.importantPayments(f,s.cashTimeline(f,LocalDate.parse("2026-10-15"),LocalDate.parse("2026-11-30"))).isEmpty())
        assertTrue(s.financialDeadlines(f,"2026-10-15","2026-11-30").isEmpty())
        assertEquals(bill,f.bills.single());assertEquals(1,s.events.size)
        assertEquals(9000L,s.balance(s.accounts.first{it.id==payer}));assertEquals(0L,s.balance(s.accounts.first{it.id==card}))
    }
}
