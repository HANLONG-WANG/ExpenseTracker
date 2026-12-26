package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.domain.model.Currency
import org.junit.Assert.assertEquals
import org.junit.Test

class PeriodPrincipalTest {
    private fun period(total:String,principal:String="",fee:String="")=KnownBillDraft("2026-11-05",total,principal,fee)
    private fun List<KnownBillDraft>.split(planned:Long?,complete:Boolean?)=principals(Currency.JPY,planned,complete)

    @Test fun principalIsFilledInOnlyWhereTheOtherAmountsSettleIt() {
        // The amount less its interest, unless a principal was typed.
        assertEquals(listOf(500L,480L,null),listOf(period("520",fee="20"),period("520","480","20"),period("520")).split(null,null))
        val three=List(3){period("2000")}
        assertEquals(listOf(2000L,2000L,2000L),three.split(6000,true))
        assertEquals(listOf(null,null,null),three.split(6000,false))
        assertEquals(listOf(null,null,null),three.split(5900,true))
        // One open period takes what the others leave, as long as its amount can hold it.
        assertEquals(listOf(500L,500L),listOf(period("520","500"),period("520")).split(1000,true))
        assertEquals(listOf(400L,null),listOf(period("520","400"),period("520")).split(1000,true))
    }

    @Test fun theDifferenceIsReportedOnceItCannotBeRight() {
        assertEquals(-1000L,principalDifference(listOf(2000L,3000L),6000,true))
        assertEquals(1000L,principalDifference(listOf(4000L,null,3000L),6000,false))
        assertEquals(null,principalDifference(listOf(2000L,null),6000,true))
        assertEquals(null,principalDifference(listOf(2000L,3000L),6000,false))
        assertEquals(null,principalDifference(listOf(2000L),null,true))
    }
}
