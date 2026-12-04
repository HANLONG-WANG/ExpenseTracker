package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.poolBillingCandidate
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class FinancialPoolCalculationTest {
    private fun version(date:String="2026-01-01",payment:Long=10000)=EffectiveFinancialRule(1,FinancialRuleVersion("r","b","a",FinanceMode.REVOLVING,date,"Asia/Tokyo",BillingRule(31,true,1,5,"bank"),revolving=RevolvingRule(InterestRule("0.18",ChargeFrequency.DAILY,BalanceBasis.EVENT_BALANCE,true,true,365,ChargeRounding.PERIOD_TOTAL,"HALF_UP",FirstCharge.NORMAL),PaymentMethod.FIXED_PRINCIPAL,payment,allocation=AllocationOrder.FEES_FIRST,automatic=true)))
    @Test fun poolSeedUsesSharedScheduleAndRetainsKnownFirstPayment() {
        val fixture=CashProjectionFixture()
        val mode=FinanceMode.CREDIT_LINE
        val loan=fixture.card.copy(type="LOAN",defaultCardPayment=null)
        val base=FinancialRuleVersion("base","b",loan.id,mode,loan.openingDate,"Asia/Tokyo",
            BillingRule(15,true,1,1,fixture.bank.id,true),billingBaseOnly=true)
        val row=FinancialRuleEntity("b",base.id,loan.id,BILLING_BASE,1,base.effectiveFrom,Json.encodeToString(base),0)
        val graph=fixture.graph.copy(storedRules=listOf(row))
        val seed=graph.poolBillingCandidate(loan,mode,loan.openingDate)
        assertEquals("2026-11-02",seed.payment.toString());assertEquals("2026-10-15",seed.end.toString())
        val known=graph.copy(plans=listOf(fixture.plan.copy(mode=mode.name)),bills=listOf(fixture.bill.copy(number=4)))
        val withBill=known.poolBillingCandidate(loan,mode,loan.openingDate)
        assertEquals(4,withBill.number);assertEquals(fixture.bill.date,withBill.payment.toString())
    }

    @Test fun percentageMinimumUsesLastDrawBalanceAndRoundsOncePerPayment() {
        val percent=PercentagePayment(listOf(RateTier(300000,"0.0361"),RateTier(1000000,"0.0253"),RateTier(null,"0.0199")),
            1000,"UP",listOf(5,15,25,31),RuleEvidence.RULE_PAGE)
        val date=LocalDate.parse("2026-01-10")
        val changes=listOf(PrincipalChange(date,250000),PrincipalChange(date.plusDays(1),-10000),PrincipalChange(date.plusDays(2),110000))
        assertEquals(10000L,percent.minimum(requireNotNull(lastDrawBalance(0,changes,date))))
        assertEquals(10000L,percent.minimum(requireNotNull(lastDrawBalance(0,changes,date.plusDays(1)))))
        assertEquals(9000L,percent.minimum(requireNotNull(lastDrawBalance(0,changes,date.plusDays(2)))))
    }
    @Test fun combinedAdvancesAndActualClearingUseOnePaymentAndTheirOwnInterestDates() {
        val terms=FinancialScheduleTerms("2026-01-01",listOf("2026-01-30"),listOf(AccrualWindow("2026-01-01","2026-01-30")))
        val result=reconciledSchedule(100000,FinanceMode.REVOLVING,terms,listOf(version()),emptyList(),listOf(SchedulePrincipalFact("paid","2026-01-21",20000)),LocalDate.parse("2026-01-15"),listOf(SchedulePrincipalAddition("draw","2026-01-16",50000))) as Calculation.Ready
        val p=result.value.single().period
        assertEquals(1751L,p.feeMinor);assertEquals(10000L,p.principalMinor);assertEquals(120000L,p.remainingPrincipalMinor)
        assertEquals(listOf(100000L,150000L,130000L),p.interestCharge!!.segments.map{it.balanceMinor})
    }
    @Test fun futureAdvanceCannotBeSpentEarlyAndZeroOpeningNeedsOnlyTheActualCalculationRule() {
        val terms=FinancialScheduleTerms("2026-01-01",listOf("2026-01-30","2026-02-27"),listOf(AccrualWindow("2026-01-15","2026-01-30"),AccrualWindow("2026-01-31","2026-02-27")))
        val result=reconciledSchedule(0,FinanceMode.REVOLVING,terms,listOf(version("2026-01-15",150000)),emptyList(),listOf(SchedulePrincipalFact("paid","2026-02-11",20000)),LocalDate.parse("2026-01-20"),listOf(SchedulePrincipalAddition("one","2026-01-15",100000),SchedulePrincipalAddition("two","2026-02-10",50000))) as Calculation.Ready
        assertEquals(listOf(100000L,30000L),result.value.map{it.period.principalMinor})
        assertEquals(listOf(789L,276L),result.value.map{it.period.feeMinor})
        assertEquals(listOf(0L,0L),result.value.map{it.period.remainingPrincipalMinor})
    }
}
