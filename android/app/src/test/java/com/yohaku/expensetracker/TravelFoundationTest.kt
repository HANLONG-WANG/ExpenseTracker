package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.data.travel.Cities
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TravelFoundationTest {
    @Test fun pricesAndLocalDays() {
        assertEquals("THB 250.50",QuoteCurrency.THB.parse("250.5").display())
        assertEquals(100L,QuoteCurrency.IDR.parse("1").minor)
        assertThrows(IllegalArgumentException::class.java){QuoteCurrency.VND.parse("1.5")}
        assertEquals(3L,TravelDates("2027-02-08","2027-02-15").number(LocalDate.parse("2027-02-10")))
        assertEquals(0L,TravelDates("2027-02-08","2027-02-08").nights)
        val cities=Cities.catalog("test")
        assertEquals(6,cities.map{it.sourceCityKey}.distinct().size)
        cities.forEach{checkZone(it.zoneId)}
    }
    @Test fun outboundGrantsArePurposeAndVersionBound() {
        val position=ProjectedField("coordinates","43.0,141.0","1","GOOGLE_PLACES","Google Maps",
            TravelProjection.uses("GOOGLE_PLACES"),true,"D1")
        val mask=OutboundSelection(Use.PDF,"1",setOf("coordinates"),setOf("coordinates"),true)
        fun projects(request:OutboundSelection)=TravelProjection.project(listOf(position),request).fields
        assertEquals(listOf(position),projects(mask))
        assertTrue(projects(mask.copy(purpose=Use.WEATHER)).isEmpty())
        assertTrue(projects(mask.copy(sensitive=emptySet())).isEmpty())
        assertTrue(projects(mask.copy(version="2")).isEmpty())
        assertTrue(projects(mask.copy(acceptedThirdPartyRisk=false)).isEmpty())
    }
}
