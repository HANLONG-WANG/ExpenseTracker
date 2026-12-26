package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class EntryGapsTest {
    private val bank=AccountEntity("b","bank","銀行","BANK","JPY",0,"2026-10-01")
    private val card=bank.copy(id="card",name="カード",type="CREDIT")
    private val s=BookSnapshot(BookEntity("b","生活","JPY","2026-10-01"),listOf(bank,card),emptyList(),emptyList(),emptyList(),null)
    @Test fun cardMethodsNameTheTermsTheyLack() {
        fun gap(choice:String,of:BookSnapshot=s,change:EntryDraft.()->EntryDraft={this})=of.cardPaymentGap(EntryDraft(accountId="card",cardPaymentChoice=choice,date="2026-10-10").change())
        assertNull(gap("SINGLE"));assertNull(gap("INSTALLMENT"){copy(accountId="bank")})
        assertEquals(CardPaymentGap.PERIODS,gap("INSTALLMENT"));assertNull(gap("INSTALLMENT"){copy(cardPaymentPeriods="3")})
        assertEquals(CardPaymentGap.BONUS_RULE,gap("BONUS"));assertEquals(CardPaymentGap.SINGLE_RULE,gap("DEFERRED"))
        val rule=FinancialRuleVersion(id="single",bookId="b",accountId="card",mode=FinanceMode.SINGLE,effectiveFrom="2026-10-01",zoneId="Asia/Tokyo",
            billing=BillingRule(closingDay=31,closingDayInCurrentBill=true,paymentMonthOffset=1,paymentDay=27,paymentAccountId="bank",shiftWeekend=true))
        val ready=s.copy(cardRules=listOf(FinancialRuleEntity("b","single","card","SINGLE",1,"2026-10-01",Json.encodeToString(rule),1)))
        assertEquals(CardPaymentGap.MONTH,gap("DEFERRED",ready))
        assertEquals(CardPaymentGap.MONTH,gap("DEFERRED",ready){copy(cardPaymentMonth="2026-10")})
        assertNull(gap("DEFERRED",ready){copy(cardPaymentMonth="2027-12")})
        val sameMonth=rule.copy(billing=BillingRule(10,true,0,25,"bank"))
        val earlyClose=ready.copy(cardRules=listOf(ready.cardRules.single().copy(json=Json.encodeToString(sameMonth))))
        assertNull(gap("DEFERRED",earlyClose){copy(cardPaymentMonth="2026-10")})
        assertEquals(CardPaymentGap.MONTH,gap("DEFERRED",earlyClose){copy(date="2026-10-11",cardPaymentMonth="2026-10")})
    }
    @Test fun treatAndFeeNameTheFirstMissingValue() {
        val treat=EntryDraft(activityId="a",treatEnabled=true)
        assertEquals(TreatGap.FRIENDS,treat.treatGap(Currency.JPY));assertNull(treat.copy(treatFriends=listOf("f")).treatGap(Currency.JPY))
        val amounts=treat.copy(treatFriends=listOf("f"),treatMode=TreatSplitMode.AMOUNTS,treatWeights=mapOf("ME" to "0"))
        assertEquals(TreatGap.AMOUNTS,amounts.treatGap(Currency.JPY));assertNull(amounts.copy(treatWeights=mapOf("ME" to "0","f" to "500")).treatGap(Currency.JPY))
        val fee=EntryDraft(kind=EntryKind.TRANSFER,feeAmount="1",feeCurrency=Currency.USD)
        assertNull(fee.copy(feeAmount="").feeGap(null,Currency.CNY));assertEquals(FeeGap.ACCOUNT,fee.feeGap(null,Currency.CNY))
        assertEquals(FeeGap.CHARGED,fee.feeGap(bank,Currency.CNY));assertEquals(FeeGap.BASE,fee.copy(feeAccountAmount="150").feeGap(bank,Currency.CNY))
        assertNull(fee.copy(feeAccountAmount="150",feeBaseAmount="7").feeGap(bank,Currency.CNY));assertEquals(FeeGap.AMOUNT,fee.copy(feeAmount="0").feeGap(bank,Currency.CNY))
    }
}
