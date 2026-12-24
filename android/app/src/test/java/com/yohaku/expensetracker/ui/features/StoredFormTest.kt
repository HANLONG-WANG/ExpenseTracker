package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.Currency
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class StoredFormTest {
    /** The period chips once kept the callback of the first frame and put its empty form back over the billing dates. */
    @Test fun aCallbackKeptFromTheFirstFrameOnlyChangesItsOwnField() {
        var stored=Json.encodeToString(newRuleDraft(FinanceMode.INSTALLMENT,"2026-10-15","Asia/Tokyo"))
        fun frame():(String,String)->Unit={key,value->stored=Json.edited<FinancialRuleDraft>(stored){it.with(key,value)}}
        val kept=frame()
        mapOf("closing" to "31","payday" to "15","closingIncluded" to "true","monthOffset" to "1","bank" to "bank").forEach{(key,value)->frame()(key,value)}
        kept("periods","3")
        val rule=Json.decodeFromString<FinancialRuleDraft>(stored).build("book","card",Currency.JPY)
        assertEquals(emptyList<String>(),rule.billing!!.issues())
        assertEquals(listOf(3),rule.installment!!.supportedPeriods)
    }
}
