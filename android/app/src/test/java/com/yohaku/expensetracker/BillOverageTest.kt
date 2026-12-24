package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.repository.financialAccountSummary
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.features.AllocationDraft
import com.yohaku.expensetracker.ui.features.billOverage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BillOverageTest {
    @Test fun raisesOnlyThePartThatNoLongerFitsTheBill() {
        val x=CashProjectionFixture()
        val row=x.snapshot().financialAccountSummary(x.graph,x.card.id,x.due).rows.single()
        val principal=row.bill.principalMinor!!
        fun check(p:Long,i:Long,f:Long)=billOverage(row,AllocationDraft(row.bill.id,principal="$p",interest="$i",fee="$f"),Currency.JPY)
        assertNull(check(principal,0,0));assertNull(check(principal-100,0,0))
        val interest=check(principal,20,10)!!
        assertEquals(30L,interest.excessMinor);assertEquals(principal+30,interest.totalMinor)
        assertEquals("$principal" to "30",interest.raised.principal to interest.raised.fee)
        // The sum fits, but the bill has no charges to pay: its total grows by the charge alone.
        val split=check(principal-100,50,0)!!
        assertEquals(-50L,split.excessMinor);assertEquals(principal+50,split.totalMinor)
        assertNull(billOverage(row,AllocationDraft(row.bill.id,principal="$principal"),Currency.JPY))
        // A bill whose charge is still unknown takes the charge that was actually collected.
        val unknown=row.copy(outstanding=row.outstanding.copy(feeMinor=null,feeUnknown=true))
        val collected=billOverage(unknown,AllocationDraft(row.bill.id,principal="$principal",interest="45",fee="0"),Currency.JPY)!!
        assertEquals("45",collected.raised.fee);assertEquals(principal+45,collected.totalMinor)
    }
}
