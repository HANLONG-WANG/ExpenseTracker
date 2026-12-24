package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.repository.financialAccountSummary
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.features.AllocationDraft
import com.yohaku.expensetracker.ui.features.billOverage
import com.yohaku.expensetracker.ui.features.statedBill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BillOverageTest {
    @Test fun raisesOnlyThePartThatNoLongerFitsTheBill() {
        val x=CashProjectionFixture()
        val row=x.snapshot().financialAccountSummary(x.graph,x.card.id,x.due).rows.single()
        val principal=row.bill.principalMinor!!
        fun check(p:Long,i:Long,f:Long)=billOverage(row,AllocationDraft(row.bill.id,principal="$p",interest="$i",fee="$f"),Currency.JPY,stated=true)
        assertNull(check(principal,0,0));assertNull(check(principal-100,0,0))
        val interest=check(principal,20,10)!!
        assertEquals(30L,interest.excessMinor);assertEquals(principal+30,interest.totalMinor)
        assertEquals("$principal" to "30",interest.raised.principal to interest.raised.fee)
        // The sum fits, but the bill has no charges to pay: its total grows by the charge alone.
        val split=check(principal-100,50,0)!!
        assertEquals(-50L,split.excessMinor);assertEquals(principal+50,split.totalMinor)
        assertNull(billOverage(row,AllocationDraft(row.bill.id,principal="$principal"),Currency.JPY,stated=true))
        // A bill whose charge is still unknown takes the charge that was actually collected.
        val unknown=row.copy(outstanding=row.outstanding.copy(feeMinor=null,feeUnknown=true))
        val collected=billOverage(unknown,AllocationDraft(row.bill.id,principal="$principal",interest="45",fee="0"),Currency.JPY,stated=true)!!
        assertEquals("45",collected.raised.fee);assertEquals(principal+45,collected.totalMinor)
    }

    @Test fun carriesThePlatformsSplitIntoABillThatNeverKnewIt() {
        val x=CashProjectionFixture(principal=20000)
        val source=x.snapshot().financialAccountSummary(x.graph,x.card.id,x.due).rows.single()
        // 3,000 principal and 200 charges were already paid towards a bill that only recorded its total.
        val row=source.copy(bill=source.bill.copy(confirmedPrincipalMinor=null,confirmedFeeMinor=null),
            outstanding=source.outstanding.copy(principalMinor=null,feeMinor=null,totalMinor=16800,paidPrincipalMinor=3000,paidFeeMinor=200))
        fun typed(p:Long,i:Long,f:Long=0)=AllocationDraft(row.bill.id,principal="$p",interest="$i",fee="$f")
        val stated=billOverage(row,typed(17000,700,100),Currency.JPY,stated=true)!!
        assertEquals(1000L,stated.excessMinor);assertEquals(21000L,stated.totalMinor)
        assertEquals(listOf("21000","20000","1000"),stated.raised.let{listOf(it.total,it.principal,it.fee)})
        // Amounts worked out from the bill say nothing about its split.
        val estimated=billOverage(row,typed(17000,700,100),Currency.JPY,stated=false)!!
        assertEquals(listOf("21000","",""),estimated.raised.let{listOf(it.total,it.principal,it.fee)})
        // The exact remainder needs no raise, yet still tells the split; a partial payment does not.
        assertNull(billOverage(row,typed(16000,800),Currency.JPY,stated=true))
        assertEquals(listOf("20000","19000","1000"),statedBill(row,typed(16000,800),Currency.JPY)!!.let{listOf(it.total,it.principal,it.fee)})
        assertNull(statedBill(row,typed(10000,800),Currency.JPY))
        // Raising one known part with a partial payment leaves the other part unknown and the total as billed.
        val partial=row.copy(bill=row.bill.copy(confirmedPrincipalMinor=19000),outstanding=row.outstanding.copy(principalMinor=16000))
        assertEquals(listOf("20000","19500",""),billOverage(partial,typed(16500,0),Currency.JPY,stated=true)!!.raised.let{listOf(it.total,it.principal,it.fee)})
    }
}
