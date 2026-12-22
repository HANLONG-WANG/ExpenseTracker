package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.finance.BillingRule
import com.yohaku.expensetracker.domain.finance.JapaneseBankCalendar
import com.yohaku.expensetracker.domain.finance.billingDates
import com.yohaku.expensetracker.domain.finance.debitMonth
import com.yohaku.expensetracker.domain.finance.deferredPaymentDate
import com.yohaku.expensetracker.domain.finance.paymentCandidate
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.*
import org.junit.Test

class JapaneseBankCalendarTest {
    private fun d(s:String)=LocalDate.parse(s)

    @Test fun holidaysIncludeSubstituteAndCitizensHolidays() {
        val h=JapaneseBankCalendar.holidays(2026)
        listOf("2026-01-01","2026-01-12","2026-02-11","2026-02-23","2026-03-20","2026-04-29","2026-05-03","2026-05-04","2026-05-05",
            "2026-05-06","2026-07-20","2026-08-11","2026-09-21","2026-09-22","2026-09-23","2026-10-12","2026-11-03","2026-11-23")
            .forEach{assertTrue(it,d(it) in h)}
        assertEquals(18,h.size)
        assertTrue(d("2027-01-11") in JapaneseBankCalendar.holidays(2027))
    }

    @Test fun nextBusinessDaySkipsWeekendsHolidaysAndYearEnd() {
        assertEquals(d("2027-01-12"),JapaneseBankCalendar.nextBusinessDay(d("2027-01-10")))
        assertEquals(d("2027-01-04"),JapaneseBankCalendar.nextBusinessDay(d("2026-12-31")))
        assertEquals(d("2026-12-22"),JapaneseBankCalendar.nextBusinessDay(d("2026-12-22")))
    }

    @Test fun holidayShiftDrivesCardPaymentDate() {
        val rule=BillingRule(closingDay=15,closingDayInCurrentBill=true,paymentMonthOffset=1,paymentDay=10,paymentAccountId="bank",shiftWeekend=true)
        assertEquals(d("2027-01-11"),billingDates(d("2026-12-01"),rule).paymentDate)
        assertEquals(d("2027-01-12"),billingDates(d("2026-12-01"),rule.copy(shiftHolidays=true)).paymentDate)
        assertEquals(d("2026-05-07"),rule.copy(shiftHolidays=true).paymentCandidate(d("2026-05-04")))
    }

    @Test fun yearEndDebitKeepsItsContractualMonth() {
        val rule=BillingRule(closingDay=30,closingDayInCurrentBill=true,paymentMonthOffset=1,paymentDay=31,paymentAccountId="bank",shiftHolidays=true)
        val dates=billingDates(d("2026-11-10"),rule)
        assertEquals(d("2027-01-04"),dates.paymentDate)
        assertEquals(YearMonth.of(2026,12),dates.paymentMonth)
        assertEquals(d("2027-01-04"),deferredPaymentDate(d("2026-11-10"),YearMonth.of(2026,12),rule))
        assertEquals(YearMonth.of(2026,12),rule.debitMonth(d("2027-01-04")))
        assertEquals(YearMonth.of(2026,12),rule.debitMonth(d("2027-01-05")))
        assertEquals(YearMonth.of(2027,1),rule.copy(paymentDay=25).debitMonth(d("2027-01-20")))
    }
}
