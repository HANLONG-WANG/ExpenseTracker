package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.features.matchesBillAmount
import org.junit.Assert.*
import org.junit.Test

class RepaymentBillPickerTest {
    @Test fun searchPreservesDecimalPointAndIgnoresThousandsSeparators() {
        val amount=Money(Currency.CNY,6632)
        val larger=Money(Currency.CNY,663200)
        assertTrue(amount.matchesBillAmount("66.32"))
        assertFalse(larger.matchesBillAmount("66.32"))
        assertTrue(larger.matchesBillAmount("6,632.00"))
    }
}
