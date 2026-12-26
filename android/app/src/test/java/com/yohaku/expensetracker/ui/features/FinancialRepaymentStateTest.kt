package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import org.junit.Assert.*
import com.yohaku.expensetracker.domain.finance.FinancialCalculationBasis
import com.yohaku.expensetracker.domain.model.Currency
import kotlinx.serialization.encodeToString
import com.yohaku.expensetracker.domain.finance.unexplainedPayment
import kotlinx.serialization.json.Json
import org.junit.Test

class FinancialRepaymentStateTest {
    @Test fun changedBillsRefreshOnlyUntouchedSuggestions() {
        val first=RepaymentDraft(paid="100",date="2026-10-05",clearingDate="2026-10-05",principal="100")
        val draft=first.copy(suggestion=first.snapshot("1"))
        val next=first.copy(paid="150",principal="150")
        val fresh=next.copy(suggestion=next.snapshot("2"))
        assertTrue(draft.untouched)
        assertEquals(fresh,draft.reallocated(fresh))
        val edited=draft.copy(paid="90")
        assertFalse(edited.untouched)
        assertEquals("90",edited.reallocated(fresh).paid)
        assertFalse(first.untouched)
        assertEquals("100",first.reallocated(fresh).paid)
    }
    private val plan=FinancialPlanEntity("b","plan","card","Plan","SINGLE","OPENING",null,"JPY",1000,true,0)
    private val bill=FinancialBillEntity("b","bill",plan.id,1,null,null,null,null,null,null,null,"2026-11-05",1000,0,1000,0)
    private fun row(principal:Long?=1000,fee:Long?=0,pendingPrincipal:Long?=0,pendingFee:Long?=0,pending:Long?=0,cash:Long?=1000)=FinancialStatementRow(plan,bill,
        FinancialBillOutstanding(bill,principal,fee,1000,0,0,0),pendingPrincipal,pendingFee,pending,cash,0)
    @Test fun settlementKeepsTargetsOutsideTheRevolvingPool() {
        val revolving=row().copy(plan=plan.copy(mode="REVOLVING",origin="POOL"),bill=bill.copy(id="pool"))
        val settlement=PoolSettlement(8000,listOf(revolving to repaymentSuggestion(revolving,false)))
        val draft=RepaymentDraft(date=bill.date,clearingDate=bill.date)
        val installment=AllocationDraft(billId=bill.id)
        val pool=AllocationDraft(billId="pool")
        assertFalse(draft.targetsPool(settlement,onlyPool=false))
        assertFalse(draft.copy(rows=listOf(installment)).targetsPool(settlement,onlyPool=false))
        assertFalse(draft.copy(rows=listOf(installment,pool)).targetsPool(settlement,onlyPool=false))
        assertTrue(draft.copy(rows=listOf(pool)).targetsPool(settlement,onlyPool=false))
    }

    @Test fun suggestionsUseKnownUnpaidAmountsAndTreatUnlistedChargesAsInterest() {
        assertEquals(RepaymentSuggestion(1000,1000,0,0),repaymentSuggestion(row(),false))
        assertEquals(RepaymentSuggestion(1100,1000,100,0),repaymentSuggestion(row(fee=100,cash=1100),false))
        assertEquals(RepaymentSuggestion(1000,null,null,null),repaymentSuggestion(row(principal=null,fee=null),false))
        assertEquals(RepaymentSuggestion(null,null,null,null),repaymentSuggestion(row().copy(bill=bill.copy(confirmedAt=null,confirmedDate=null,confirmedPrincipalMinor=null,confirmedFeeMinor=null,confirmedTotalMinor=null)),true))
        val calculated=row(fee=130,cash=1130).copy(bill=bill.copy(confirmedFeeMinor=130,basisJson=Json.encodeToString(FinancialCalculationBasis(emptyList(),0,emptyList(),additionalFeeMinor=30))))
        assertEquals(RepaymentSuggestion(1130,1000,100,30),repaymentSuggestion(calculated,false))
        val confirmed=calculated.copy(outstanding=calculated.outstanding.copy(feeMinor=100,paidFeeMinor=30,paidPlatformFeeMinor=30),cashRequiredMinor=1100)
        val pending=calculated.copy(pendingFeeMinor=30,pendingPlatformFeeMinor=30,pendingTotalMinor=30,cashRequiredMinor=1100)
        for (partial in listOf(confirmed,pending)) assertEquals(RepaymentSuggestion(1100,1000,100,0),repaymentSuggestion(partial,false))
    }
    @Test fun onlyDocumentedReceiptCanSupplyMissingInterest() {
        val d=RepaymentDraft(date=bill.date,clearingDate=bill.date,paid="1130",principal="1000",fee="30",sourceFee="0")
        assertEquals("",d.withReceiptInterest(Currency.JPY).interest)
        val derived=d.copy(received="1110").withReceiptInterest(Currency.JPY)
        assertEquals("80",derived.interest)
        assertEquals("",derived.copy(received="").withReceiptInterest(Currency.JPY).interest)
        assertEquals("0",d.copy(received="1110",interest="0").withReceiptInterest(Currency.JPY).interest)
    }
    @Test fun knownPendingAllocationsAreSubtractedWithoutTreatingUnknownPaymentAsZero() {
        assertEquals(RepaymentSuggestion(600,600,0,0),repaymentSuggestion(row(pendingPrincipal=400,pending=400,cash=600),false))
        assertEquals(RepaymentSuggestion(null,null,null,null),repaymentSuggestion(row(pendingPrincipal=null,pendingFee=null,pending=null,cash=null),false))
        assertNull(repaymentSuggestion(row(pendingPrincipal=1000,pending=1000,cash=0),false).paid)
    }
    @Test fun deriveKnownChargesPartialContractAndUnexplainedExcess() {
        fun yen(n:Long)=com.yohaku.expensetracker.domain.model.Money(Currency.JPY,n)
        val input=com.yohaku.expensetracker.domain.finance.FinancialRepaymentInput("bank","card",yen(1200),bill.date,
            allocations=listOf(com.yohaku.expensetracker.domain.finance.RepaymentAllocationInput(billId=bill.id)))
        val targets=mapOf(bill.id to (RepaymentSuggestion(1100,1000,100,0) to com.yohaku.expensetracker.domain.finance.AllocationOrder.FEES_FIRST))
        val over=deriveRepaymentClearing(input,Currency.JPY,targets)
        assertEquals("DERIVED",over.source.name);assertEquals(yen(1100),over.input.received)
        assertEquals(yen(300),deriveRepaymentClearing(input.copy(paid=yen(400)),Currency.JPY,targets).input.principal)
        assertEquals("NONE",deriveRepaymentClearing(input,Currency.CNY,targets).source.name)
    }
    @Test fun paymentDifferenceUsesKnownCurrencyAndReceiptFirst() {
        fun jpy(n:Long)=com.yohaku.expensetracker.domain.model.Money(Currency.JPY,n)
        val input=com.yohaku.expensetracker.domain.finance.FinancialRepaymentInput("bank","loan",jpy(50120),bill.date,
            principal=jpy(50000),interest=jpy(0),fee=jpy(0),sourceFee=jpy(0))
        assertEquals(jpy(120),input.unexplainedPayment("JPY"))
        assertEquals(jpy(120),input.copy(sourceFee=null).unexplainedPayment("JPY"))
        assertEquals(jpy(0),input.copy(received=jpy(50120)).unexplainedPayment("JPY"))
        val foreign=input.copy(principal=null,interest=null,fee=null,received=com.yohaku.expensetracker.domain.model.Money(Currency.CNY,240000))
        assertNull(foreign.unexplainedPayment("CNY"))
        val foreignParts=foreign.copy(principal=foreign.received,received=null,explainedInSource=jpy(50000),paymentEvidence="换算明细")
        assertEquals(jpy(120),foreignParts.unexplainedPayment("CNY"))
        assertEquals(jpy(120),foreign.copy(explainedInSource=jpy(50000),paymentEvidence="银行换算单").unexplainedPayment("CNY"))
    }
    @Test fun independentTargetsFollowOnlyAutomaticAmounts() {
        val unit=Currency.JPY
        val a=AllocationDraft("a",principal="10000",interest="0",fee="0")
        val b=AllocationDraft("b",principal="8000",interest="100",fee="300")
        val draft=RepaymentDraft(date=bill.date,clearingDate=bill.date,sourceFee="50",paidManual=false)
        val both=draft.allocate(listOf(a,b),unit).followReceipt(unit)
        assertEquals("18400",both.receipt(unit));assertEquals("18450",both.paid)
        assertEquals("10050",both.allocate(listOf(a),unit).followReceipt(unit).paid)
        val changed=both.copy(paid="12000",paidManual=true).allocate(listOf(a,b.copy(principal="5000",fee="0")),unit).followReceipt(unit)
        assertEquals("12000",changed.paid);assertEquals("15100",changed.receipt(unit))
        val mixed=changed.copy(interest="75",enteredComponents=setOf("interest")).allocate(listOf(a,b.copy(fee="")),unit)
        assertEquals("75",mixed.interest);assertEquals("18000",mixed.principal);assertEquals("",mixed.receipt(unit))
        assertEquals("18400",mixed.allocate(listOf(a,b),unit,reset=true).receipt(unit))
        assertEquals("18450",both.copy(debitObserved=true).allocate(listOf(a),unit).followReceipt(unit).paid)
    }

    @Test fun dateGroupPrefillsEveryTargetWithoutGuessingUnknownAmounts() {
        val context=FinancialDraftContext("REPAY","card")
        assertNotEquals(context.slot(),context.copy(paymentDate="2026-11-05").slot())
        assertNotEquals(context.copy(paymentDate="2026-11-05").slot(),context.copy(paymentDate="2026-12-05").slot())
        val base=RepaymentDraft(date="2026-11-01",clearingDate="2026-11-01")
        val known=row()
        val merged=row(fee=100,cash=1100).copy(bill=bill.copy(id="other"))
        val draft=repaymentDateDraft(base,listOf(known,merged),emptySet(),Currency.JPY,true)
        assertEquals("2100",draft.paid);assertEquals("2000",draft.principal)
        assertEquals("100",draft.interest);assertEquals("0",draft.fee);assertEquals(false,draft.singleTarget)
        assertEquals(listOf(AllocationDraft("bill",principal="1000",interest="0",fee="0"),AllocationDraft("other",principal="1000",interest="100",fee="0")),draft.rows)
        val unknown=repaymentDateDraft(base,listOf(known,row(principal=null,fee=null,cash=null)),emptySet(),Currency.JPY,true)
        assertEquals("",unknown.paid);assertEquals("",unknown.principal)
        assertEquals("",repaymentDateDraft(base,listOf(known),emptySet(),Currency.JPY,false).paid)
    }

}
