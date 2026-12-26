package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.finance.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReconciledScheduleTest {
    private val daily=InterestRule("0.18",ChargeFrequency.DAILY,BalanceBasis.EVENT_BALANCE,true,true,365,ChargeRounding.PERIOD_TOTAL,"DOWN",FirstCharge.NORMAL)
    private val revolving=FinancialRuleVersion("r","b","a",FinanceMode.REVOLVING,"2026-04-01","Asia/Tokyo",billing=BillingRule(31,true,1,27,"bank"),revolving=RevolvingRule(daily,PaymentMethod.FIXED_PRINCIPAL,10000,allocation=AllocationOrder.FEES_FIRST,automatic=false))
    private val terms=FinancialScheduleTerms("2026-04-01",listOf("2026-05-27","2026-06-27","2026-07-27"),listOf(AccrualWindow("2026-04-01","2026-04-30"),AccrualWindow("2026-05-01","2026-05-31"),AccrualWindow("2026-06-01","2026-06-30")))
    @Test fun intermediateLoanPaymentDayIsChargedOnceAcrossAllCalculators() {
        val start=LocalDate.parse("2026-01-01")
        val dates=listOf("2026-02-01","2026-03-01")
        val terms=FinancialScheduleTerms(start.toString(),dates)
        for(include in listOf(true,false)) {
            val rate=daily.copy(annualRate="0.0365",includeStart=include,includeEnd=include)
            val rule=revolving.copy(mode=FinanceMode.FIXED_LOAN,effectiveFrom=start.toString(),loanMethod=LoanMethod.INTEREST_ONLY,
                loanInterest=rate,allocation=AllocationOrder.FEES_FIRST)
            val versions=listOf(EffectiveFinancialRule(1,rule))
            val trial=fixedLoanPlan(100000,start,dates.map(LocalDate::parse),LoanMethod.INTEREST_ONLY,rate,null) as Calculation.Ready
            val prediction=predictedSchedule(100000,rule.mode,terms,versions) as Calculation.Ready
            val actual=reconciledSchedule(100000,rule.mode,terms,versions,emptyList(),emptyList(),start) as Calculation.Ready
            val expected=if(include)listOf(320L,280L) else listOf(300L,280L)
            assertEquals(expected,trial.value.map{it.feeMinor})
            assertEquals(expected,prediction.value.map{it.period.feeMinor})
            assertEquals(expected,actual.value.map{it.period.feeMinor})
        }
    }

    @Test fun newBillsCannotPredateTheirSource() {
        val terms=FinancialScheduleTerms("2026-05-01",listOf("2026-04-27"))
        for(mode in listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT)) {
            val versions=listOf(EffectiveFinancialRule(1,revolving.copy(mode=mode)))
            assertEquals(Calculation.Incomplete(listOf("plan.billBeforeSource")),predictedSchedule(1000,mode,terms,versions))
        }
    }

    @Test fun revolvingInterestCannotStartBeforeTheCurrentAgreement() {
        val valid=FinancialScheduleTerms("2026-11-01",listOf("2026-12-27"),listOf(AccrualWindow("2026-11-01","2026-11-30")))
        val early=valid.copy(accrualWindows=listOf(AccrualWindow("2026-10-01","2026-11-30")))
        for(mode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)) {
            val versions=listOf(EffectiveFinancialRule(1,revolving.copy(mode=mode)))
            assertEquals(Calculation.Incomplete(listOf("plan.accrualBeforeAgreement")),reconciledSchedule(100000,mode,early,versions,emptyList(),emptyList(),LocalDate.parse("2026-11-01")))
            assertEquals(Calculation.Incomplete(listOf("plan.accrualBeforeAgreement")),predictedSchedule(100000,mode,early,versions))
            val result=reconciledSchedule(100000,mode,valid,versions,emptyList(),emptyList(),LocalDate.parse("2026-11-01")) as Calculation.Ready
            assertEquals(1479L,result.value.single().period.feeMinor)
            assertEquals("2026-11-01",result.value.single().basis.start)
        }
    }

    @Test fun lastRetainedBillWithUnknownPrincipalCannotAssumeFullRepayment() {
        val prefix=mutableListOf<PredictedSchedulePeriod>()
        val unresolved=ConfirmedSchedulePeriod(3,null,null,5000,LocalDate.parse(terms.paymentDates.last()))
        val partial=reconciledSchedule(100000,FinanceMode.REVOLVING,terms,listOf(EffectiveFinancialRule(1,revolving)),
            listOf(unresolved),emptyList(),LocalDate.parse("2026-05-01"),completedPeriods=prefix)
        assertEquals(Calculation.Incomplete(listOf("plan.confirmedPrincipal")),partial)
        assertEquals(listOf(1,2),prefix.map{it.period.number})

        val one=terms.copy(paymentDates=terms.paymentDates.take(1),accrualWindows=terms.accrualWindows.take(1))
        val known=listOf(ConfirmedSchedulePeriod(1,null,null,5000,LocalDate.parse("2026-05-27")))
        for(mode in listOf(FinanceMode.SINGLE,FinanceMode.REVOLVING)) {
            for(asOf in listOf("2026-05-01","2026-06-01")) {
                val result=reconciledSchedule(10000,mode,one,listOf(EffectiveFinancialRule(1,revolving.copy(mode=mode))),known,emptyList(),LocalDate.parse(asOf))
                assertEquals("$mode as of $asOf",Calculation.Incomplete(listOf("plan.confirmedPrincipal")),result)
            }
        }
    }

    @Test fun retainedPrincipalIssueExplainsTheComparedAmounts(){
        val known=listOf(ConfirmedSchedulePeriod(1,20000,0,20000,LocalDate.parse("2026-05-27")))
        val result=reconciledSchedule(15000,FinanceMode.REVOLVING,terms,listOf(EffectiveFinancialRule(1,revolving)),known,emptyList(),LocalDate.parse("2026-06-10")) as Calculation.Incomplete
        assertEquals(mapOf("reserved" to 20000L,"available" to 15000L),result.amounts)
    }

    @Test fun aLatePartialClearingChangesInterestOnItsRealDateAndDoesNotPayTheOverdueRemainder() {
        val known=listOf(ConfirmedSchedulePeriod(1,20000,1479,21479,LocalDate.parse("2026-05-27")))
        val facts=listOf(SchedulePrincipalFact("paid","2026-06-05",5000,1))
        val plan=reconciledSchedule(100000,FinanceMode.REVOLVING,terms,listOf(EffectiveFinancialRule(1,revolving)),known,facts,LocalDate.parse("2026-06-10")) as Calculation.Ready
        assertEquals(listOf(100000L,85000L,75000L),plan.value.map{it.basis.remainingPrincipalMinor})
        assertEquals(listOf(1479L,1528L,1395L),plan.value.map{it.period.feeMinor})
        assertEquals(listOf(0L,10000L,10000L),plan.value.map{it.basis.assumedPrincipalMinor})
        assertEquals(SchedulePrincipalLeft(overdueMinor=15000,otherMinor=60000),plan.value.principalLeft())
        assertEquals(listOf(100000L,95000L,85000L),plan.value.last().basis.segments.map{it.balanceMinor})
        assertEquals(listOf(4L,22L,4L),plan.value.last().basis.segments.map{it.days})
    }
    @Test fun anInstallmentForecastSubtractsOnlyTheUnpaidPartAndKeepsContractFees() {
        val rule=revolving.copy(mode=FinanceMode.INSTALLMENT,installment=InstallmentRule(listOf(3),InstallmentFeeMethod.TOTAL_AMOUNT,totalFeeMinor=201,principalRemainder=RemainderPlacement.LAST,feeRemainder=RemainderPlacement.FIRST,roundingMode="DOWN"))
        val known=listOf(ConfirmedSchedulePeriod(1,3333,67,3400,LocalDate.parse("2026-05-27")))
        val facts=listOf(SchedulePrincipalFact("paid","2026-04-10",2000,1))
        val before=reconciledSchedule(10000,FinanceMode.INSTALLMENT,terms,listOf(EffectiveFinancialRule(1,rule)),known,facts,LocalDate.parse("2026-05-01")) as Calculation.Ready
        assertEquals(1333L,before.value.first().basis.assumedPrincipalMinor)
        assertEquals(0L,before.value.last().basis.remainingPrincipalMinor)
        assertEquals(SchedulePrincipalLeft(0,0),before.value.principalLeft())
        val overdue=reconciledSchedule(10000,FinanceMode.INSTALLMENT,terms,listOf(EffectiveFinancialRule(1,rule)),known,facts,LocalDate.parse("2026-06-01")) as Calculation.Ready
        assertEquals(listOf(8000L,4667L,1333L),overdue.value.map{it.basis.remainingPrincipalMinor})
        assertEquals(listOf(67L,67L,67L),overdue.value.map{it.period.feeMinor})
        assertEquals(SchedulePrincipalLeft(overdueMinor=1333,otherMinor=0),overdue.value.principalLeft())
        val contractOnly=reconciledSchedule(10000,FinanceMode.INSTALLMENT,terms,listOf(EffectiveFinancialRule(1,rule)),known,listOf(SchedulePrincipalFact("early","2026-04-10",5000)),LocalDate.parse("2026-06-01")) as Calculation.Ready
        assertEquals(listOf(3333L,1667L,0L),contractOnly.value.map{it.period.principalMinor})
        assertEquals(3333L,contractOnly.value.last().basis.remainingPrincipalMinor)
        // A period paid after its last due date is neither overdue nor left over.
        val late=reconciledSchedule(10000,FinanceMode.INSTALLMENT,terms,listOf(EffectiveFinancialRule(1,rule)),known,terms.paymentDates.indices.map{SchedulePrincipalFact("late$it","2026-08-05",listOf(3333L,3333L,3334L)[it],it+1)},LocalDate.parse("2026-08-10")) as Calculation.Ready
        assertEquals(SchedulePrincipalLeft(0,0),late.value.principalLeft())
        // Each balance is the one of the payment date and still contains what was paid afterwards.
        assertEquals(listOf(10000L,10000L,10000L),late.value.map{it.basis.remainingPrincipalMinor})
        assertTrue(late.value.all{it.basis.paidAfterDue(it.period.number,it.period.date.toString())&&it.basis.overduePrincipal(it.period.number,it.period.principalMinor)==0L})
        assertFalse(before.value.first().let{it.basis.paidAfterDue(it.period.number,it.period.date.toString())})
    }
    @Test fun aFixedDailyLoanUsesRealEarlyClearingAndStillChargesInterestBeforeFullSettlement() {
        val rule=revolving.copy(mode=FinanceMode.FIXED_LOAN,loanMethod=LoanMethod.EQUAL_PRINCIPAL,loanInterest=daily.copy(includeStart=false),loanPrincipalRemainder=RemainderPlacement.LAST,allocation=AllocationOrder.FEES_FIRST)
        val t=FinancialScheduleTerms("2026-04-01",listOf("2026-04-30","2026-05-30"))
        fun plan(principal:Long)=reconciledSchedule(100000,FinanceMode.FIXED_LOAN,t,listOf(EffectiveFinancialRule(1,rule)),emptyList(),listOf(SchedulePrincipalFact("early","2026-04-16",principal)),LocalDate.parse("2026-04-20")) as Calculation.Ready
        val partial=plan(20000).value
        assertEquals(listOf(50000L,30000L),partial.map{it.period.principalMinor})
        assertEquals(listOf(1282L,443L),partial.map{it.period.feeMinor})
        val monthly=rule.copy(loanMethod=LoanMethod.ANNUITY,loanInterest=daily.copy(annualRate="0.12",frequency=ChargeFrequency.MONTHLY,balanceBasis=BalanceBasis.OPENING_BALANCE,includeStart=null,includeEnd=null,yearDays=null))
        val regular=FinancialScheduleTerms("2026-04-01",listOf("2026-05-01","2026-06-01","2026-07-01"))
        val annuity=reconciledSchedule(10000,FinanceMode.FIXED_LOAN,regular,listOf(EffectiveFinancialRule(1,monthly)),emptyList(),emptyList(),LocalDate.parse("2026-04-01")) as Calculation.Ready
        assertEquals(listOf(3300L,3333L,3367L),annuity.value.map{it.period.principalMinor})
        assertEquals(listOf(100L,67L,33L),annuity.value.map{it.period.feeMinor})
        val full=plan(100000).value
        assertEquals(1,full.size);assertEquals(0L,full.single().period.principalMinor);assertEquals(690L,full.single().period.feeMinor)
    }
    @Test fun actualPrincipalAssignedToTheLastFixedPeriodRemainsPartOfItsGrossBill() {
        val rule=revolving.copy(mode=FinanceMode.SINGLE)
        val t=FinancialScheduleTerms("2026-04-01",listOf("2026-05-27"))
        val result=reconciledSchedule(10000,FinanceMode.SINGLE,t,listOf(EffectiveFinancialRule(1,rule)),emptyList(),listOf(SchedulePrincipalFact("paid","2026-04-10",2000,1)),LocalDate.parse("2026-04-15")) as Calculation.Ready
        assertEquals(10000L,result.value.single().period.principalMinor)
        assertEquals(8000L,result.value.single().basis.assumedPrincipalMinor)
        assertEquals(0L,result.value.single().basis.remainingPrincipalMinor)
    }
    @Test fun refundReducesASinglePaymentAndAFullRefundKeepsItsZeroPeriod() {
        val rule=revolving.copy(mode=FinanceMode.SINGLE)
        val t=FinancialScheduleTerms("2026-04-01",listOf("2026-05-27"))
        fun after(refund:Long)=(reconciledSchedule(757,FinanceMode.SINGLE,t,listOf(EffectiveFinancialRule(1,rule)),emptyList(),
            listOf(SchedulePrincipalFact("refund","2026-04-10",refund,kind="REFUND")),LocalDate.parse("2026-04-15")) as Calculation.Ready).value.single()
        assertEquals(557L,after(200).period.totalMinor)
        assertEquals(0L,after(757).period.totalMinor)
        assertEquals("refund",after(757).basis.principalFacts.single().eventId)
    }
}
