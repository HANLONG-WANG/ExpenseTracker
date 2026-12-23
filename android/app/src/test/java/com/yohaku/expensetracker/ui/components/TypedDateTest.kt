package com.yohaku.expensetracker.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class TypedDateTest {
    private val near=LocalDate.parse("2026-12-23")
    private fun typed(text:String)=parseTypedDate(text,near)?.toString()

    @Test fun readsCompactAndSeparatedDates() {
        assertEquals("2024-02-29",typed("20240229"))
        assertEquals("2026-10-23",typed("1023"))
        assertEquals("2026-10-03",typed("2026-10-3"))
        assertEquals("2026-10-23",typed("10/23"))
        assertEquals("2026-10-23",typed("１０２３"))
    }

    @Test fun aDateWithoutYearMeansTheNearestOne() {
        assertEquals("2027-01-05",typed("0105"))
        assertEquals("2024-02-29",parseTypedDate("0229",LocalDate.parse("2025-01-10")).toString())
    }

    @Test fun incompleteOrImpossibleTextStaysUnread() {
        listOf("","1","202610","2026","20261323","0230","10/","26-10-23").forEach{assertNull(it,typed(it))}
    }
}
