package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.finance.BillingRule
import com.yohaku.expensetracker.domain.finance.paymentCandidate
import com.yohaku.expensetracker.ui.features.RestDay
import com.yohaku.expensetracker.ui.features.restDay
import com.yohaku.expensetracker.ui.features.with
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BillingRestDayTest {
    @Test fun oneChoiceWritesBothStoredFieldsAndReadsThemBack() {
        val stored=mapOf(RestDay.NONE to (false to false),RestDay.WEEKEND to (true to false),RestDay.BANK to (true to true))
        for((choice,fields) in stored) {
            val rule=BillingRule().with(choice)
            assertEquals(fields,rule.shiftWeekend to rule.shiftHolidays)
            assertEquals(choice,rule.restDay())
        }
        // Older rules could turn on the holiday shift alone, and could leave both open.
        assertEquals(RestDay.BANK,BillingRule(shiftHolidays=true).restDay())
        assertNull(BillingRule().restDay())
        val rule=BillingRule().with(RestDay.WEEKEND)
        assertEquals(LocalDate.parse("2027-01-11"),rule.paymentCandidate(LocalDate.parse("2027-01-10")))
        assertEquals(LocalDate.parse("2027-01-12"),rule.with(RestDay.BANK).paymentCandidate(LocalDate.parse("2027-01-10")))
    }
}
