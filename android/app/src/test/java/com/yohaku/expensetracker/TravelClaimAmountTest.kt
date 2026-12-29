package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.travel.TravelPrice
import com.yohaku.expensetracker.ui.features.travel.claimMinor
import org.junit.Assert.*
import org.junit.Test

class TravelClaimAmountTest {
    @Test fun majorUnitsRoundTripWithoutRounding() {
        assertEquals(1200L,claimMinor("12","USD"))
        assertEquals(1203L,claimMinor("12.03","USD"))
        assertEquals(12L,claimMinor("12","JPY"))
        assertEquals(1200L,claimMinor("1200","VND"))
        for((minor,code) in listOf(1L to "CNY",1203L to "USD",1000L to "JPY",9007199254740991L to "THB")){
            assertEquals(minor,claimMinor(TravelPrice(minor,code).decimal.toPlainString(),code))
        }
        assertNull(claimMinor("1.001","USD"))
        assertNull(claimMinor("1.1","VND"))
        assertNull(claimMinor("12.","USD"))
        assertNull(claimMinor("92233720368547758.08","USD"))
    }
}
