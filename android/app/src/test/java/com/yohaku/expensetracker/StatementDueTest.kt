package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.db.FinancialRuleEntity
import com.yohaku.expensetracker.data.db.StatementNoActivityEntity
import com.yohaku.expensetracker.data.repository.status
import com.yohaku.expensetracker.domain.reconcile.ReconcilePosting
import com.yohaku.expensetracker.data.repository.statementDuePeriods
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class StatementDueTest {
    private fun d(s:String)=LocalDate.parse(s)
    private val bank=AccountEntity("b","bank","銀行","BANK","JPY",0,"2026-09-10")
    private val card=AccountEntity("b","card","カード","CREDIT","JPY",0,"2026-09-20")
    private val cash=AccountEntity("b","cash","現金","CASH","JPY",0,"2026-01-01")
    private val closing15=FinancialRuleEntity("b","r1","card","SINGLE",1,"2026-01-01",Json.encodeToString(
        FinancialRuleVersion("r1","b","card",FinanceMode.SINGLE,"2026-01-01","Asia/Tokyo",billing=BillingRule(15,true,1,27,"bank"))),0)
    private fun due(today:String,accounts:List<AccountEntity> =listOf(bank,card,cash),rules:List<FinancialRuleEntity> =listOf(closing15),
        coverage:Map<String,List<Pair<LocalDate,LocalDate>>> =emptyMap(),skipped:Set<Pair<String,String>> =emptySet())=
        statementDuePeriods(accounts,rules,coverage,skipped,d(today)).map{"${it.accountId} ${it.start}..${it.end}"}

    @Test fun allEligiblePeriodsAppearAfterTheDelay() {
        assertEquals(listOf("bank 2026-10-01..2026-10-31","card 2026-09-20..2026-10-15","bank 2026-09-10..2026-09-30"),due("2026-11-02"))
        // One day after month end the bank's October is not yet due; cash never is.
        assertEquals(listOf("card 2026-09-20..2026-10-15","bank 2026-09-10..2026-09-30"),due("2026-11-01"))
        assertEquals(emptyList<String>(),due("2026-10-01"))
    }

    @Test fun closingDayOutsideCurrentBillEndsTheDayBeforeAndMissingRuleUsesMonths() {
        val excluded=closing15.copy(json=closing15.json.replace("\"closingDayInCurrentBill\":true","\"closingDayInCurrentBill\":false"))
        assertEquals(listOf("card 2026-10-15..2026-11-14","card 2026-09-20..2026-10-14"),due("2026-11-16",listOf(card),listOf(excluded)))
        assertEquals(listOf("card 2026-10-01..2026-10-31","card 2026-09-20..2026-09-30"),due("2026-11-13",listOf(card),emptyList()))
    }

    @Test fun noActivityCoversGapUntilABankPostingAppears() {
        val day="2026-11-01"
        val confirmation=StatementNoActivityEntity("b","bank",day,day,1)
        val source=mapOf("bank" to listOf(d("2026-11-02") to d("2026-11-30")))
        fun periods(posts:List<ReconcilePosting>)=statementDuePeriods(listOf(bank.copy(openingDate=day)),emptyList(),
            source,emptySet(),d("2026-12-02"),listOf(confirmation.status(posts)))
        assertTrue(periods(emptyList()).isEmpty())
        val posting=ReconcilePosting("b","bank","p","e","JPY",java.math.BigDecimal.TEN,"out",day,"2026-10-31")
        assertEquals(listOf(d(day) to d(day)),periods(listOf(posting)).single().missing)
        assertEquals(1,confirmation.status(listOf(posting)).postingCount)
    }

    @Test fun onlyFullyCoveredOrSkippedPeriodsDisappear() {
        val october=mapOf("bank" to listOf(d("2026-10-01") to d("2026-10-31")))
        assertEquals(listOf("bank 2026-09-10..2026-09-30"),due("2026-11-13",listOf(bank),coverage=october))
        assertTrue(due("2026-11-13",listOf(bank.copy(statementReminderEnabled=false))).isEmpty())
        val coverage=mapOf("bank" to listOf(d("2026-09-16") to d("2026-10-05"),d("2026-09-01") to d("2026-09-15")))
        assertEquals(listOf("bank 2026-10-01..2026-10-31"),due("2026-11-13",listOf(bank),coverage=coverage))
        assertEquals(emptyList<String>(),due("2026-11-13",listOf(bank),coverage=coverage,skipped=setOf("bank" to "2026-10-31")))
    }
}
