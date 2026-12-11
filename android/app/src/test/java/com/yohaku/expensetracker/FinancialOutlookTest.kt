package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class FinancialOutlookTest {
    @Test fun matchingSourceTotalsKeepTheStrongestStatus() {
        val x=CashProjectionFixture()
        fun uuid()=java.util.UUID.randomUUID().toString()
        val book=uuid();val card=uuid()
        fun source(amount:String,status:String):StatementBatchEntity {
            val id=uuid()
            val file=StatementFile("yohaku.statement",1,id,book,card,"JPY",x.due,x.due,"occurred_date",true,id,emptyList(),emptyList(),
                StatementInfo(total=FileMoney("JPY",amount),payment_date=x.due,scope="whole_period",status=status))
            return StatementBatchEntity(book,id,card,id,FileProtocols.json.encodeToString(file),0)
        }
        val provisional=source("800","provisional")
        fun total(other:StatementBatchEntity)=x.graph.copy(statementBatches=listOf(provisional,other)).statementTotalsByDebitDate()[card to x.due]
        assertEquals("confirmed",total(source("800","confirmed"))?.status)
        assertEquals("provisional",total(source("800","provisional"))?.status)
        assertNull(total(source("801","confirmed")))
    }

    private val bank=AccountEntity("b","bank","引落","BANK","JPY",100,"2026-10-01")
    private fun item(id:String,date:String,delta:Long?,incoming:Boolean=false)=CashTimelineItem(id,"BILL",id,date,id,bank.id,"JPY",delta?.let{kotlin.math.abs(it)},incoming,delta)
    @Test fun preparationGapAndFutureMaximumAreSeparateAndIncomeDoesNotMaskBaseline() {
        val timeline=CashTimeline("2026-10-15","2026-11-30",listOf(CashAccountOpening(bank,100),CashAccountOpening(bank.copy(id="other"),10000)),listOf(
            CashTimelineStep(item("one","2026-11-05",-250),-150,450),
            CashTimelineStep(item("two","2026-11-05",-50),-200,400),
            CashTimelineStep(item("later","2026-11-20",-300),-500,100),
            CashTimelineStep(item("transfer","2026-11-20",600,true),100,700)))
        val risk=timeline.accountRisks().first()
        assertEquals(300L,risk.nextNeedMinor);assertEquals(200L,risk.currentGapMinor)
        assertEquals(200L,risk.firstGapMinor);assertNull(risk.firstRiskItemId)
        val reversed=listOf(timeline.steps[1].copy(baselineAfterMinor=50),timeline.steps[0].copy(baselineAfterMinor=-200))+timeline.steps.drop(2)
        assertEquals(risk.firstGapMinor,timeline.copy(steps=reversed).accountRisks().first().firstGapMinor)
        assertEquals(500L,risk.maximumGapMinor);assertEquals(0L,risk.includingIncomeGapMinor)
        assertEquals("2026-11-05",risk.firstRiskDate)
        assertEquals(0L,timeline.accountRisks().last().maximumGapMinor)
    }
    @Test fun laterUnknownDoesNotEraseAnEarlierKnownDeficitOrBecomeZero() {
        val timeline=CashTimeline("2026-10-15","2026-11-30",listOf(CashAccountOpening(bank,100)),listOf(
            CashTimelineStep(item("known","2026-11-05",-250),-150,-150),
            CashTimelineStep(item("unknown","2026-11-20",null),null,null,baselineEstimated=true)))
        val risk=timeline.accountRisks().single()
        val reminder=requireNotNull(CashProjectionFixture().snapshot().fundsReminder(risk))
        assertFalse(reminder.estimated);assertEquals(150L,reminder.amountMinor);assertEquals("2026-11-05",reminder.date)
        assertEquals(150L,risk.firstGapLowerBoundMinor)
        val first=timeline.steps.first()
        fun estimate(lower:Long?):CashAccountRisk = timeline.copy(steps=listOf(first.copy(item=first.item.copy(estimated=true,lowerBoundMinor=lower),baselineEstimated=true),timeline.steps.last())).accountRisks().single()
        assertTrue(estimate(null).firstGapEstimated);assertNull(estimate(null).firstGapLowerBoundMinor)
        assertEquals(100L,estimate(200).firstGapLowerBoundMinor)
        val negativeOpening=timeline.copy(openings=listOf(CashAccountOpening(bank,-20))).accountRisks().single()
        assertEquals(timeline.asOf,negativeOpening.firstRiskDate);assertEquals(20L,negativeOpening.firstGapLowerBoundMinor)
        assertEquals(150L,risk.currentGapMinor);assertNull(risk.maximumGapMinor)
        assertEquals("2026-11-05",risk.firstRiskDate);assertEquals("2026-11-20",risk.incompleteDate)
    }
    @Test fun onlyCurrentActivePoolSharesResolveUnallocatedPrincipal() {
        val x=CashProjectionFixture()
        val s=x.pending(x.snapshot(),1540).let{it.copy(repayments=it.repayments.map{p->p.copy(platformConfirmed=true,clearingSource=com.yohaku.expensetracker.domain.finance.ClearingSource.PLATFORM,clearingDate="2026-11-02")},repaymentAllocations=emptyList())}
        val facts=FinancialPoolFacts("2026-10-01",800,emptyList(),emptyList(),emptyList(),emptyList(),emptyList())
        fun graph(share:Long,active:Boolean=true)=x.graph.copy(plans=listOf(x.plan.copy(origin="POOL",active=active,termsJson=Json.encodeToString(FinancialPredictionInput(x.card.id,"pool",FinanceMode.REVOLVING,FinancialScheduleTerms("2026-10-01",emptyList()),pool=FinancialPoolInput(800,PoolSourceDate.TRANSACTION,mapOf("payment" to share),facts=facts))))))
        assertEquals(1540L,s.unallocatedRepaymentPrincipal(x.card.id))
        assertEquals(0L,s.repaymentPrincipalNeedingAllocation(graph(1540),x.card.id,emptySet()))
        assertEquals(540L,s.repaymentPrincipalNeedingAllocation(graph(1000),x.card.id,emptySet()))
        assertEquals(1540L,s.repaymentPrincipalNeedingAllocation(graph(1540,false),x.card.id,emptySet()))
        assertEquals(1540L,s.repaymentPrincipalNeedingAllocation(graph(1540),x.card.id,setOf(x.plan.id)))
        val timeline=CashTimeline("2026-11-04","2027-01-31",emptyList(),emptyList())
        assertFalse(s.financialAttention(graph(1540),timeline.asOf,timeline,emptySet()).any{it.reason=="UNALLOCATED_CLEARING"})
        assertTrue(s.financialAttention(graph(1540),timeline.asOf,timeline,setOf(x.plan.id)).any{it.reason=="UNALLOCATED_CLEARING"})
    }
}
