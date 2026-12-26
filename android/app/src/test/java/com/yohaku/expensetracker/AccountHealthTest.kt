package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** One contradiction per check, each beside the ordinary cases that must stay silent. Statement rows are in [StatementDueTest]. */
class AccountHealthTest {
    private val x=CashProjectionFixture()
    private val today="2026-10-15"
    private val through=LocalDate.parse("2026-12-31")
    private fun BookSnapshot.timeline(f:FinancialGraph,asOf:String=today)=cashTimeline(f,LocalDate.parse(asOf),through)
    private fun BookSnapshot.attention(f:FinancialGraph,asOf:String=today)=financialAttention(f,asOf,timeline(f,asOf),emptySet())
    private fun BookSnapshot.reasons(f:FinancialGraph)=attention(f).map{it.reason}
    private fun event(id:String,kind:String,account:String,minor:Long,date:String)=EventEntity("b",id,kind,account,null,minor,"JPY",minor,date,id,"")
    private fun BookSnapshot.record(id:String,kind:String,account:String,delta:Long,date:String,posted:String=date)=
        copy(events=events+event(id,kind,account,kotlin.math.abs(delta),date),postings=postings+PostingEntity("b","$id:post",id,account,delta,"JPY",posted),
            storedPostings=storedPostings+PostingEntity("b","$id:post",id,account,delta,"JPY",posted))
    /** A cleared repayment, fully allocated unless [bill] is null. */
    private fun BookSnapshot.repaid(minor:Long,bill:String?="bill")=record("pay","REPAYMENT",x.card.id,-minor,"2026-10-10").let{s->
        s.copy(repayments=listOf(FinancialRepaymentEntity("b","pay",x.card.id,minor,minor,0,0,0,"2026-10-10",true,"NORMAL",null,"",null,null)),
            repaymentAllocations=listOfNotNull(bill?.let{FinancialRepaymentAllocationEntity("b","a","pay",it,null,minor,0,0)}))}
    private val predicted=x.bill.copy(predictedDate=x.due,predictedPrincipalMinor=800,predictedFeeMinor=0,predictedTotalMinor=800,
        confirmedDate=null,confirmedPrincipalMinor=null,confirmedFeeMinor=null,confirmedTotalMinor=null,confirmedAt=null)

    @Test fun negativeBalanceIsReportedUnlessTheAccountIsArchivedAndUntouched() {
        val s=x.snapshot().let{it.copy(accounts=it.accounts+x.payer.copy(id="minus",openingMinor=-300)+x.payer.copy(id="closed",openingMinor=-300,active=false))}
        val risks=s.timeline(x.graph).accountRisks().filter{it.firstRiskDate==today}
        assertEquals(listOf("minus" to 300L),risks.map{it.opening.account.id to it.firstGapMinor})
        // Nothing is debited from the archived one either, so no page may list it.
        val closed=s.timeline(x.graph).accountRisks().first{it.opening.account.id=="closed"}
        assertEquals(0L,closed.currentGapMinor);assertFalse(closed.needsAttention)
        assertTrue(risks.single().needsAttention)
    }

    @Test fun overdueBillStaysListedOnceUntilItIsPaid() {
        fun overdue(s:BookSnapshot)=s.importantPayments(x.graph,s.timeline(x.graph,"2026-10-25")).filter{it.item.needsFunding}.billGroups().filter{it.item.scheduledDate<"2026-10-25"}
        assertEquals(listOf(800L),overdue(x.snapshot()).map{it.outstandingMinor})
        assertTrue(x.snapshot().attention(x.graph,"2026-10-25").isEmpty())
        assertTrue(overdue(x.snapshot().repaid(800)).isEmpty())
    }

    private fun recurring(vararg rules:Pair<String,Long?>)=x.snapshot().copy(recurrences=rules.map{(id,minor)->
        RecurrenceEntity("b",id,id,x.bank.id,"cat","JPY",minor,minor,minor==null,"MONTHLY","2026-10-10",null)})
    private fun BookSnapshot.costs()=importantPayments(x.graph.copy(plans=emptyList(),bills=emptyList()),timeline(x.graph.copy(plans=emptyList(),bills=emptyList()))).recurringRows()

    @Test fun dueFixedCostWaitsForConfirmationButASkippedOneDoesNot() {
        val s=recurring("家賃" to 500)
        val due=s.forecastOccurrences(LocalDate.parse(today),through).first{it.scheduledDate=="2026-10-10"}
        assertTrue(s.copy(occurrences=listOf(due)).costs().any{it.payment.item.scheduledDate=="2026-10-10"})
        assertTrue(s.copy(occurrences=listOf(due.copy(status="CANCELLED"))).costs().none{it.payment.item.scheduledDate=="2026-10-10"})
    }

    @Test fun fixedCostWithoutAnAmountIsOneRowAndExplainsTheUnknownBalance() {
        val f=x.graph.copy(plans=emptyList(),bills=emptyList())
        val s=recurring("電気" to null)
        val row=s.costs().single()
        assertEquals(3,row.count);assertEquals("電気",row.payment.item.recurrenceId)
        val timeline=s.timeline(f);val raw=s.financialAttention(f,today,timeline,emptySet()).filter{it.reason=="UNKNOWN_AMOUNT"}
        assertEquals(1,raw.merged().single().count)
        assertEquals(listOf(UnknownBalance(x.bank.id,today)),raw.merged().single().unknown)
        assertTrue(raw.besides(s.importantPayments(f,timeline)).isEmpty())
        // Two on one account are still one row; an estimated amount is an amount.
        val two=recurring("電気" to null,"ガス" to null,"家賃" to 500).attention(f).filter{it.reason=="UNKNOWN_AMOUNT"}.merged()
        assertEquals(listOf(2),two.map{it.count})
        assertTrue(recurring("家賃" to 500).attention(f).none{it.reason=="UNKNOWN_AMOUNT"})
    }

    @Test fun openingPlansAboveTheAccountOpeningAreReported() {
        fun opening(minor:Long,plan:FinancialPlanEntity=x.plan)=x.snapshot().let{it.copy(accounts=it.accounts.map{a->if(a.id==x.card.id)a.copy(openingMinor=minor)else a})}.reasons(x.graph.copy(plans=listOf(plan)))
        assertEquals(listOf("OPENING_PLANS_EXCEED"),opening(700))
        assertTrue(opening(800).isEmpty())
        assertEquals(listOf("UNASSIGNED_OPENING"),opening(900))
        // Not enough is known to compare.
        assertTrue("OPENING_PLANS_EXCEED" !in opening(700,x.plan.copy(principalMinor=null)))
        val archived=x.snapshot().let{it.copy(accounts=it.accounts.map{a->if(a.id==x.card.id)a.copy(openingMinor=700,active=false)else a})}
        assertTrue("OPENING_PLANS_EXCEED" !in archived.reasons(x.graph))
    }

    @Test fun settledAccountWithPlanLeftIsReportedOnlyWhenNothingElseExplainsIt() {
        val f=x.graph.copy(bills=listOf(predicted.copy(predictedFeeMinor=30,predictedTotalMinor=830)))
        val left=x.snapshot().repaid(800)
        val item=left.debtAttentionItems(x.card,f,left.financialAccountSummary(f,x.card.id,today),today).single()
        assertEquals("SETTLED_WITH_REMAINDER",item.reason);assertEquals(x.plan.id,item.planId);assertEquals(30L,item.principal)
        val reported={s:BookSnapshot,graph:FinancialGraph->"SETTLED_WITH_REMAINDER" in s.reasons(graph)}
        // Paid in part, paid but not allocated (its own row), a confirmed charge still to be debited, and nothing left.
        assertFalse(reported(x.snapshot().repaid(500),f))
        assertEquals(listOf("UNALLOCATED_CLEARING"),left.copy(repaymentAllocations=emptyList()).reasons(f))
        assertFalse(reported(left,x.graph.copy(bills=listOf(x.bill.copy(confirmedFeeMinor=30,confirmedTotalMinor=830)))))
        assertFalse(reported(left,x.graph.copy(bills=listOf(predicted))))
        // A refund cleared the balance; the bill is debited first and credited later.
        assertFalse(reported(x.snapshot().record("refund","REFUND",x.card.id,-800,"2026-10-12"),x.graph.copy(bills=listOf(predicted))))
        val contract=DebtContractEntity("b","c",x.card.id,"旧契約","FIXED_LOAN","JPY",800,"2026-10-01",null,null,null,null,null,null,null,null,0)
        assertTrue(reported(left.copy(contracts=listOf(contract)),x.graph.copy(bills=listOf(predicted),contracts=listOf(contract))))
    }

    @Test fun recordsBeforeTheOpeningDayAreReportedOnlyWhenTheyCanCountTwice() {
        val s=x.snapshot().record("old","EXPENSE",x.bank.id,-200,"2026-09-30").record("older","EXPENSE",x.bank.id,-100,"2026-09-20")
        val row=s.attention(x.graph).single()
        assertEquals("RECORD_BEFORE_OPENING",row.reason);assertEquals(x.bank.id,row.accountId);assertEquals(2,row.count)
        fun silent(value:BookSnapshot)=assertTrue(value.reasons(x.graph).isEmpty())
        silent(x.snapshot().record("first-day","EXPENSE",x.bank.id,-200,"2026-10-01"))
        silent(x.snapshot().record("posted-later","EXPENSE",x.bank.id,-200,"2026-09-30","2026-10-02"))
        silent(x.snapshot().let{it.copy(events=listOf(event("included","EXPENSE",x.bank.id,200,"2026-09-30").copy(historicalIncluded=true)))})
        fun bank(change:AccountEntity.()->AccountEntity)=s.copy(accounts=s.accounts.map{if(it.id==x.bank.id)it.change()else it})
        assertTrue(bank{copy(openingMinor=0)}.recordsBeforeOpening(x.bank.copy(openingMinor=0)).isEmpty())
        assertTrue(bank{copy(active=false)}.recordsBeforeOpening(x.bank.copy(active=false)).isEmpty())
    }
}
