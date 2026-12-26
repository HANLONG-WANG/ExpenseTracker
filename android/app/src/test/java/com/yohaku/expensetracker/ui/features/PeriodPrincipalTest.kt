package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.data.db.FinancialBillEntity
import com.yohaku.expensetracker.domain.finance.FinancialCalculationBasis
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PeriodPrincipalTest {
    private fun period(total:String,principal:String="",fee:String="")=KnownBillDraft("2026-11-05",total,principal,fee)
    private fun List<KnownBillDraft>.split(planned:Long?,complete:Boolean?)=splits(Currency.JPY,planned,complete).map{it.principal}

    @Test fun deferredPrincipalAloneCannotConfirmAZeroFee() {
        val basis=FinancialCalculationBasis(emptyList(),0,emptyList(),additionalFeeUnknown=true)
        val bill=FinancialBillEntity("book","bill","plan",1,"bank","rule","2026-11-05",1100,null,1100,
            Json.encodeToString(basis),null,null,null,null,null)
        val currency=Currency.JPY
        val draft=bill.confirmationDraft(currency)
        assertEquals("1100",draft.principal)
        assertEquals("",draft.withConfirmationTotal(currency).total)
        assertEquals(null,listOf(draft).splits(currency).single().fee)
        assertEquals("1100",draft.copy(fee="0").withConfirmationTotal(currency).total)
        assertEquals("1130",draft.copy(fee="30").withConfirmationTotal(currency).total)
        assertEquals(30L,listOf(draft.copy(total="1130")).splits(currency).single().fee)
    }

    @Test fun monthlyCopiesRecoverTheOriginalDayAfterFebruary() {
        val january=KnownBillDraft("2027-01-31","520",paymentAccountId="bank")
        val batch=january.repeatMonthly(3)
        assertEquals(listOf("2027-02-28","2027-03-31","2027-04-30"),batch.map{it.date})
        assertEquals("2027-03-31",batch.first().repeatMonthly(1).single().date)
    }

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

    @Test fun interestIsWhatThePrincipalLeavesOfTheAmount() {
        fun fees(rows:List<KnownBillDraft>,planned:Long?,complete:Boolean?)=rows.splits(Currency.JPY,planned,complete).map{it.fee}
        assertEquals(listOf(0L,0L,0L),fees(List(3){period("2000")},6000,true))
        assertEquals(listOf(20L,30L),fees(listOf(period("520","500"),period("520","500","30")),null,null))
        // Without a principal the interest stays unknown, and a principal above the amount settles nothing.
        assertEquals(listOf(null,null),fees(listOf(period("2000"),period("520","600")),6000,false))
    }

    @Test fun theDifferenceIsReportedOnceItCannotBeRight() {
        assertEquals(-1000L,principalDifference(listOf(2000L,3000L),6000,true))
        assertEquals(1000L,principalDifference(listOf(4000L,null,3000L),6000,false))
        assertEquals(null,principalDifference(listOf(2000L,null),6000,true))
        assertEquals(null,principalDifference(listOf(2000L,3000L),6000,false))
        assertEquals(null,principalDifference(listOf(2000L),null,true))
    }

    @Test fun aBreakdownIsWrongOnceItCannotMakeUpTheAmount() {
        fun difference(row:KnownBillDraft)=splitDifference(row.total.toLong(),listOf(row).splits(Currency.JPY).single())
        assertEquals(100L,difference(period("3100","3200")))
        assertEquals(-20L,difference(period("3100","3000","80")))
        assertEquals(100L,difference(period("3100",fee="3200")))
        assertEquals(null,difference(period("3100","3000")))
        assertEquals(null,difference(period("3100")))
    }
}
