package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class FinancialRuleDraftTest {
    @Test fun monthlyFrequencyReplacesDailyRoundingAndItsSource() {
        val draft=newRuleDraft(FinanceMode.REVOLVING,"2026-10-01","Asia/Tokyo")
            .with("frequency","DAILY").with("roundAt","EACH_DAY").with("frequency","MONTHLY")
        assertEquals("PERIOD_TOTAL",draft["roundAt"])
        assertEquals(TechnicalSource.SYSTEM_DEFAULT,draft.sources["roundAt"])
    }

    @Test fun sharedBillingReadsOnlyEnabledModesAndKeepsTheirPinnedDateAndException() {
        val settings=FinancialRuleVersion("base1","b","a",FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",BillingRule(31,true,1,27,"bank"),billingBaseOnly=true)
        fun row(rule:FinancialRuleVersion,version:Int)=FinancialRuleEntity("b",rule.id,"a",if(rule.billingBaseOnly)BILLING_BASE else rule.mode.name,
            version,rule.effectiveFrom,Json.encodeToString(rule),0)
        val base1=row(settings,1)
        val base2=row(settings.copy(id="base2",effectiveFrom="2026-11-01",billing=settings.billing!!.copy(paymentDay=9)),2)
        val bases=listOf(base1,base2)
        assertNull(emptyList<FinancialRuleEntity>().billingBase("a","2026-10-01"))
        assertTrue(bases.resolvedModeRules().isEmpty())
        val inherited=settings.copy(id="mode1",billingBaseOnly=false,billingBaseId=base1.id,billing=null)
        val exception=inherited.copy(id="exception",mode=FinanceMode.INSTALLMENT,billing=BillingRule(paymentDay=14))
        val next=inherited.copy(id="mode2",effectiveFrom="2026-11-04",billingBaseId=bases.billingBase("a","2026-11-04")!!.id)
        val rules=(bases+row(inherited,1)+row(exception,1)+row(next,2)).resolvedModeRules()
        assertEquals(listOf(27,14,9),rules.map{it.definition().billing!!.paymentDay})
        assertEquals("bank",rules.single{it.id=="exception"}.definition().billing!!.paymentAccountId)
    }

    @Test fun defaultsPersistWithTheirSourcesAndLeaveBusinessTermsUnknown() {
        val initial=newRuleDraft(FinanceMode.CREDIT_LINE,"2026-01-01","Asia/Tokyo")
        val draft=initial.with("yearDays","360").with("apr","12")
        val rule=draft.build("b","a",Currency.JPY)
        assertNull(rule.revolving!!.method)
        assertNull(rule.billing)
        assertEquals(360,rule.revolving!!.interest.yearDays)
        assertEquals(1,rule.technicalDefaultsVersion)
        assertEquals(TechnicalSource.USER_EDITED,rule.toForm(Currency.JPY).sources["yearDays"])
        assertEquals(TechnicalSource.SYSTEM_DEFAULT,rule.toForm(Currency.JPY).sources["allocation"])
    }

    @Test fun malformedStoredRateCanBeReadAndCorrected() {
        val old=FinancialRuleVersion("r","b","a",FinanceMode.FIXED_LOAN,"2026-01-01","UTC",loanInterest=InterestRule("18%"))
        assertThrows(IllegalArgumentException::class.java) { old.requireValidRates() }
        val form=old.toForm(Currency.JPY)
        assertEquals("18%",form["apr"])
        assertEquals("0.18",form.with("apr","18").build("b","a",Currency.JPY).loanInterest!!.annualRate)
        assertNull(form.with("apr","").build("b","a",Currency.JPY).loanInterest!!.annualRate)
    }

    @Test fun annuityPreviewRestoresContractDayAfterFebruary() {
        val start=LocalDate.parse("2026-01-31")
        val rate=InterestRule("0.12",ChargeFrequency.MONTHLY,BalanceBasis.OPENING_BALANCE,rounding=ChargeRounding.PERIOD_TOTAL,
            roundingMode="DOWN",firstCharge=FirstCharge.NORMAL)
        val rule=FinancialRuleVersion("r","b","a",FinanceMode.FIXED_LOAN,start.toString(),"UTC",loanMethod=LoanMethod.ANNUITY,
            loanInterest=rate,allocation=AllocationOrder.FEES_FIRST)
        val preview=calculateRulePreview(rule,RulePreviewInput(10000,3,start,start,start.plusMonths(1))) as Calculation.Ready
        assertEquals(listOf("2026-02-28","2026-03-31","2026-04-30"),preview.value.map{it.date.toString()})
    }

    @Test fun trialStartsFromTheBillTheRuleGivesAndKeepsItsPaydayAfterAWeekendShift() {
        val today=LocalDate.parse("2026-12-25")
        val billing=BillingRule(25,true,1,10,"bank",true)
        val dates=trialDates(today,billing,today)
        assertEquals("2026-12-25",dates.end.toString())
        assertEquals("2027-01-11",dates.payment.toString())
        assertEquals(today,trialDates(today,billing.copy(paymentDay=null),today).payment)
        val rule=FinancialRuleVersion("r","b","a",FinanceMode.INSTALLMENT,"2026-12-25","Asia/Tokyo",billing,InstallmentRule(listOf(3),InstallmentFeeMethod.TOTAL_AMOUNT,30,
            principalRemainder=RemainderPlacement.LAST,feeRemainder=RemainderPlacement.FIRST,roundingMode="DOWN"))
        val preview=calculateRulePreview(rule,RulePreviewInput(1000,3,dates.start,dates.end,dates.payment)) as Calculation.Ready
        assertEquals(listOf("2027-01-11","2027-02-10","2027-03-10"),preview.value.map{it.date.toString()})
    }

    @Test fun userPercentAndAccountCurrencyAmountsReachTheCalculatorExactly() {
        val billing=mapOf("effective" to "2026-10-01","zone" to "Asia/Shanghai","closing" to "31","closingIncluded" to "true","monthOffset" to "1","payday" to "27","bank" to "bank")
        val split=FinancialRuleDraft(FinanceMode.INSTALLMENT,billing+mapOf("periods" to "3","feeMethod" to "PER_HUNDRED_TABLE","feeTable" to "3:2.01","principalRemainder" to "LAST","feeRemainder" to "FIRST","rounding" to "DOWN"))
        val rule=split.build("book","card",Currency.CNY)
        val result=calculateRulePreview(rule,RulePreviewInput(Money.parse("10000",Currency.CNY).minor,3,LocalDate.of(2026,10,1),LocalDate.of(2026,10,30),LocalDate.of(2026,11,27))) as Calculation.Ready
        assertEquals(listOf(333333L,333333L,333334L),result.value.map{it.principalMinor})
        assertEquals(20100L,result.value.sumOf{it.feeMinor})
        assertEquals(split.values,rule.toForm(Currency.CNY).values)
        val revolving=FinancialRuleDraft(FinanceMode.REVOLVING,billing+mapOf("apr" to "18","frequency" to "DAILY","balance" to "EVENT_BALANCE","includeStart" to "true","includeEnd" to "true","yearDays" to "365","roundAt" to "PERIOD_TOTAL","rounding" to "DOWN","first" to "NORMAL","paymentMethod" to "FIXED_PRINCIPAL","payment" to "100.00","allocation" to "FEES_FIRST","automatic" to "false"))
        val interest=calculateRulePreview(revolving.build("book","card",Currency.CNY),RulePreviewInput(Money.parse("1000",Currency.CNY).minor,1,LocalDate.of(2026,4,1),LocalDate.of(2026,4,30),LocalDate.of(2026,4,30))) as Calculation.Ready
        assertEquals(1479L,interest.value.single().feeMinor)
        assertEquals(11479L,interest.value.single().totalMinor)
        val duplicate=rule.installment!!.copy(feeTable=listOf(InstallmentFee(3,"2.01"),InstallmentFee(3,"invalid")))
        assertTrue("installment.feeTable" in duplicate.issues())
    }
    @Test fun creditLineCalculationNeedsNoLimitPolicyAndLegacyInputStaysHistorical() {
        val draft=FinancialRuleDraft(FinanceMode.CREDIT_LINE,mapOf("effective" to "2026-10-01","zone" to "Asia/Tokyo",
            "apr" to "12","frequency" to "MONTHLY","balance" to "OPENING_BALANCE","roundAt" to "PERIOD_TOTAL","rounding" to "DOWN","first" to "NORMAL",
            "paymentMethod" to "TOTAL_PAYMENT","payment" to "200","allocation" to "FEES_FIRST","automatic" to "true","recovery" to "PAYMENT_DATE"))
        val rule=draft.build("book","loan",Currency.JPY)
        assertEquals(RuleReadiness.Complete,rule.readiness());assertNull(rule.limitRecovery);assertNull(rule.revolving!!.automatic)
        val result=calculateRulePreview(rule,RulePreviewInput(1000,1,LocalDate.of(2026,10,1),LocalDate.of(2026,10,31),LocalDate.of(2026,11,1))) as Calculation.Ready
        assertEquals(190L,result.value.single().principalMinor);assertEquals(10L,result.value.single().feeMinor)
        val historical=rule.copy(limitRecovery=LimitRecovery.MANUAL)
        val reopened=Json.decodeFromString<FinancialRuleVersion>(Json.encodeToString(historical))
        assertEquals(historical,reopened);assertEquals("MANUAL",reopened.toForm(Currency.JPY)["recovery"])
        val next=reopened.toForm(Currency.JPY).build("book","loan",Currency.JPY)
        assertNull(next.limitRecovery);assertEquals(historical.revolving,next.revolving)
    }

}
