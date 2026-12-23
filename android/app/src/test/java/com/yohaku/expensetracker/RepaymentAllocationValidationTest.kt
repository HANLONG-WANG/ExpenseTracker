package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class RepaymentAllocationValidationTest {
    @Test fun splitDebitsPreserveTheWholeSaisonComposition() {
        val group=mapOf("purchases" to RepaymentSuggestion(101887,101887,0,0),"revolving" to RepaymentSuggestion(5000,1114,3886,0))
        val allocations=splitCoveredDebit(group,listOf(41849,65038))
        assertEquals(listOf(41849L,65038L),allocations.map{rows->rows.sumOf{it.principalMinor!!+it.interestMinor!!+it.feeMinor!!}})
        assertEquals(103001L,allocations.flatten().sumOf{it.principalMinor!!})
        assertEquals(3886L,allocations.flatten().sumOf{it.interestMinor!!})
    }

    private val x=CashProjectionFixture(principal=1000)
    private fun allocation(id:String,bill:String?=x.bill.id,contract:String?=null,principal:Long?=1000)=
        FinancialRepaymentAllocationEntity("b",id,id,bill,contract,principal,0,0)
    private fun contract(principal:Long)=DebtContractEntity("b","contract",x.card.id,"契約","FIXED_LOAN","JPY",principal,"2026-10-01",null,null,null,null,null,null,null,null,0)
    private fun restored(rows:List<FinancialRepaymentAllocationEntity>):BookSnapshot {
        val base=x.pending(x.snapshot(),1000)
        val event=base.events.single();val repayment=base.repayments.single()
        return base.copy(events=rows.map{event.copy(id=it.eventId)},repayments=rows.map{repayment.copy(eventId=it.eventId,platformConfirmed=true,clearingSource=com.yohaku.expensetracker.domain.finance.ClearingSource.PLATFORM,clearingDate="2026-10-15")},repaymentAllocations=rows)
    }
    @Test fun settlementReplacesOnlyTheRemainingChargesAndFollowsThePayment() {
        val bill=x.bill.copy(confirmedFeeMinor=100,confirmedTotalMinor=1100)
        val graph=x.graph.copy(bills=listOf(bill))
        val first=allocation("first",principal=400).copy(interestMinor=25)
        val last=allocation("last",principal=600).copy(feeMinor=15,finalBillFeeMinor=40)
        val s=restored(listOf(first,last))
        s.validateRepaymentAllocationCapacity(graph,last.eventId,listOf(last),Json)
        val due=s.billOutstanding(bill)
        assertTrue(due.settled);assertEquals(40L,due.paidFeeMinor)
        assertEquals(675L,s.billOutstanding(bill,last.eventId).totalMinor)
        s.requireSettlementShares(setOf(last.eventId))
        s.requireSettlementShares(setOf(first.eventId),listOf(first))
        assertThrows(IllegalArgumentException::class.java){s.requireSettlementShares(setOf(first.eventId))}
        assertThrows(IllegalArgumentException::class.java){
            s.requireSettlementShares(setOf(first.eventId),listOf(first.copy(interestMinor=10)))
        }
        assertThrows(IllegalArgumentException::class.java){
            s.validateRepaymentAllocationCapacity(graph,last.eventId,listOf(last.copy(principalMinor=500)),Json)
        }
    }

    @Test fun crossCurrencyTargetWithUnknownSplitNeedsReceiptOrDocumentedConversion() {
        val base=x.pending(x.snapshot(),500)
        val row=base.repaymentAllocations.single().copy(principalMinor=null,interestMinor=null,feeMinor=null,
            creditedMinor=300,creditedCurrency="JPY",creditEvidence="明細 #1")
        val event=base.events.single().copy(currency="USD",amountMinor=500)
        val pending=base.repayments.single().copy(receivedMinor=null,principalMinor=null)
        fun snapshot(payment:FinancialRepaymentEntity)=base.copy(events=listOf(event),repayments=listOf(payment),repaymentAllocations=listOf(row))
        assertNull(snapshot(pending).pendingCredits()[row.id])
        assertEquals(300L,snapshot(pending.copy(explainedInSourceMinor=220,paymentEvidence="両替明細")).pendingCredits()[row.id])
        assertEquals(300L,snapshot(pending.copy(receivedMinor=400)).pendingCredits()[row.id])
    }
    @Test fun pendingKnownComponentsAndCashBoundAllAllocationsIncludingPartialRows() {
        val rows=listOf(allocation("a"),allocation("b",bill="other"))
        assertFalse(repaymentAllocationsWithinAmounts(rows,1000,null,null,null,null))
        assertFalse(repaymentAllocationsWithinAmounts(rows,null,null,null,1000,null))
        assertFalse(repaymentAllocationsWithinAmounts(rows,null,null,null,null,1000))
        assertFalse(repaymentAllocationsWithinAmounts(listOf(rows[0].copy(principalMinor=null,interestMinor=20)),null,10,null,null,null))
        assertFalse(repaymentAllocationsWithinAmounts(listOf(rows[0].copy(feeMinor=20)),null,null,10,null,null))
        assertTrue(repaymentAllocationsWithinAmounts(listOf(rows[0].copy(principalMinor=600),rows[1].copy(principalMinor=400)),1000,0,0,1000,1000))
        assertTrue(repaymentAllocationsWithinAmounts(listOf(rows[0].copy(principalMinor=null)),null,null,null,null,1000))
    }
    @Test fun restorationChecksBillAndContractAgainstOtherLivePaymentsButExcludesItself() {
        val a=allocation("a");val b=allocation("b")
        val s=restored(listOf(a,b))
        assertThrows(IllegalArgumentException::class.java){s.validateRepaymentAllocationCapacity(x.graph,"a",listOf(a),Json)}
        s.copy(events=s.events.filter{it.id=="a"}).validateRepaymentAllocationCapacity(x.graph,"a",listOf(a),Json)
        val c=contract(1000);val ca=a.copy(billId=null,contractId=c.id);val cb=b.copy(billId=null,contractId=c.id)
        val contracted=restored(listOf(ca,cb)).copy(contracts=listOf(c));val f=x.graph.copy(contracts=listOf(c))
        assertThrows(IllegalArgumentException::class.java){contracted.validateRepaymentAllocationCapacity(f,"a",listOf(ca),Json)}
        contracted.copy(events=contracted.events.filter{it.id=="a"}).validateRepaymentAllocationCapacity(f,"a",listOf(ca),Json)
    }
    @Test fun restorationAlsoChecksTransferredPoolPrincipalWhenBillAndContractHaveRoom() {
        val c=contract(3000)
        val pool=x.plan.copy(origin="POOL",mode="REVOLVING")
        val retained=pool.copy(id="retained",origin="POOL_RETAINED")
        val baseline=FinancialArrangementBaseline(1000,"2026-10-01",emptyList(),c.id,emptyList(),emptyList(),emptyList(),0)
        val arrangement=FinancialArrangementEntity("b","move","old",retained.id,"2026-10-01","2026-10-01T00:00:00Z",1000,0,"RETAIN",false,Json.encodeToString(baseline),"{}","{}",0)
        val bill=x.bill.copy(confirmedPrincipalMinor=3000,confirmedTotalMinor=3000)
        val f=x.graph.copy(plans=listOf(pool,retained),bills=listOf(bill),contracts=listOf(c),arrangements=listOf(arrangement))
        val a=allocation("a",contract=c.id);val b=allocation("b",contract=c.id)
        val s=restored(listOf(a,b)).copy(contracts=listOf(c))
        val failure=assertThrows(IllegalArgumentException::class.java){s.validateRepaymentAllocationCapacity(f,"a",listOf(a),Json)}
        assertTrue(failure.message!!.contains("池"))
        s.copy(events=s.events.filter{it.id=="a"}).validateRepaymentAllocationCapacity(f,"a",listOf(a),Json)
    }
}
