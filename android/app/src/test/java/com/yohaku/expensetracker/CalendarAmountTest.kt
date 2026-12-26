package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.features.compactAmounts
import org.junit.Assert.assertEquals
import org.junit.Test

class CalendarAmountTest {
    @Test fun amountsRoundInStepsInsteadOfShrinking() {
        fun yen(n:Long,ja:Boolean=true)=compactAmounts(Currency.JPY,n,ja)
        assertEquals(listOf("980"),yen(980))
        assertEquals(listOf("9,850","9850","1万"),yen(9850))
        assertEquals(listOf("−1.2万","−1万"),yen(-12000))
        assertEquals(listOf("1234.6万","1235万","0.1億"),yen(12_345_678))
        assertEquals(listOf("1.2亿","1亿"),yen(123_456_789,false))
        assertEquals(listOf("13"),compactAmounts(Currency.USD,1250,false))
        assertEquals(listOf("<1"),compactAmounts(Currency.USD,20,false))
        assertEquals(listOf(">−1"),compactAmounts(Currency.CNY,-20,true))
    }
}
