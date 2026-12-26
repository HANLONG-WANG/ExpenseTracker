package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.data.repository.PoolSettlement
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

    /** Repayment amounts depend on each other, so a callback from an earlier frame must also derive them from what is stored now. */
    @Test fun aKeptRepaymentCallbackDerivesTheDebitFromTheLatestAmounts() {
        val first=RepaymentDraft(source="bank",date="2026-10-27",clearingDate="2026-10-27",sourceFee="0",paidManual=false,singleTarget=false,
            rows=listOf(AllocationDraft("a",principal="1000",interest="0",fee="0"),AllocationDraft("b",principal="500",interest="0",fee="0")))
        var stored=Json.encodeToString(first)
        var reconfirm:Boolean?=null
        fun frame():(Boolean,(RepaymentDraft)->RepaymentDraft)->Unit={follow,change->
            val edit=Json.decodeFromString<RepaymentDraft>(stored).resumed(Currency.JPY){true}.edit(Currency.JPY,false,follow,{true},{null},change)
            stored=Json.encodeToString(edit.draft);reconfirm=edit.reconfirm
        }
        fun rowEdit(id:String,change:(AllocationDraft)->AllocationDraft):(RepaymentDraft)->RepaymentDraft=
            {now->now.allocate(now.rows.map{if(it.billId==id)change(it)else it},Currency.JPY)}
        val kept=frame()
        frame()(true,rowEdit("a"){it.copy(principal="1200")})
        frame()(false){it.copy(note="原件")}
        kept(true,rowEdit("b"){it.copy(interest="30")})
        val d=Json.decodeFromString<RepaymentDraft>(stored)
        assertEquals(listOf("1200","500"),d.rows.map{it.principal})
        assertEquals(listOf("1700","30","0","1730","原件"),listOf(d.principal,d.interest,d.fee,d.paid,d.note))
        // Bank facts attested after that frame still ask for a new decision when it changes the debit.
        frame()(false){it.copy(debitObserved=true,confirmationChoice=true)}
        kept(false){it.copy(paid="1800",paidManual=true)}
        assertEquals(true,reconfirm)
        assertNull(Json.decodeFromString<RepaymentDraft>(stored).confirmationChoice)
    }
    @Test fun changingTheEffectiveDateSettlesThePoolAsOfThatDate() {
        val draft=RepaymentDraft(source="bank",date="2026-10-20",clearingDate="2026-10-20",interest="10",fee="0",sourceFee="0",paidManual=false,singleTarget=false,settlePool=true)
        val pools=mapOf("2026-10-20" to PoolSettlement(1000,emptyList()),"2026-10-25" to PoolSettlement(800,emptyList()))
        fun change(date:String)=draft.edit(Currency.JPY,false,false,{true},{pools[it]}){it.copy(clearingDate=date)}.draft
        assertEquals("800" to "810",change("2026-10-25").let{it.principal to it.paid})
        assertFalse(change("2026-10-30").settlePool)
    }
}
