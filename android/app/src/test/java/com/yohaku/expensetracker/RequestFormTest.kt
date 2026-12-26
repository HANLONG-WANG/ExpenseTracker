package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.features.asShown
import com.yohaku.expensetracker.ui.features.reviseScope
import org.junit.Assert.*
import org.junit.Test

class RequestFormTest {
    private val paid=ReflectedPayment("payment","bill",500)
    private val form=FinancialRequestInput("request","card","2026-10","JPY",0,"2026-11-05","bank","manual",null,"confirmed","remaining",
        "2026-10-15T12:00:00+09:00","period",emptyList(),listOf(paid),confirmBillIds=listOf("bill"),reflectedKnown=true)

    @Test fun repeatingTheSameChoiceKeepsPaymentsButChangingScopeNeedsAnotherCheck() {
        val selection=form.copy(coverage="selected",billIds=listOf("bill"))
        assertEquals(selection,selection.reviseScope(basis="remaining").reviseScope(coverage="selected"))
        for(revised in listOf(selection.reviseScope(coverage="period"),selection.reviseScope(billIds=listOf("other")),
            selection.reviseScope(basis="gross").reviseScope(basis="remaining"),selection.reviseScope(asOf=null))) {
            assertTrue(revised.reflected.isEmpty())
            assertFalse(revised.reflectedKnown)
        }
    }
    @Test fun hiddenBillConfirmationWaitsUntilTheAmountIsFinalAgain() {
        assertEquals(emptyList<String>(),form.copy(status="provisional").asShown(1000,emptySet(),setOf("bank")).confirmBillIds)
        assertEquals(listOf("bill"),form.asShown(1000,setOf("bill"),setOf("bank")).confirmBillIds)
    }
    @Test fun anEmptyAmountTakesItsHiddenFieldsWithIt() {
        val sent=form.asShown(null,setOf("bill"),setOf("bank"))
        assertEquals(listOf(null,"unspecified","unknown",emptyList<ReflectedPayment>(),false),listOf(sent.amountMinor,sent.status,sent.basis,sent.reflected,sent.reflectedKnown))
        val typed=form.asShown(1000,emptySet(),setOf("bank"))
        assertEquals(listOf(1000L,"confirmed","remaining",listOf(paid),true),listOf(typed.amountMinor,typed.status,typed.basis,typed.reflected,typed.reflectedKnown))
    }
    @Test fun originalFactsAndOpenPayersStayAsTheyAre() {
        val original=form.copy(sourceBatchId="file",amountMinor=null)
        assertEquals(original,original.asShown(700,setOf("bill"),setOf("bank")))
        assertNull(form.asShown(1000,emptySet(),setOf("other")).paymentAccountId)
    }
}
