package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.BudgetHeadline
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.platform.desktop.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class WidgetBudgetTest {
    private val today=LocalDate.of(2026,11,7)
    private fun budget(limit:Long?=180000,spent:Long=90360,pending:Long=40000,unknown:Int=0)=widgetBudget(BudgetHeadline(limit,spent,pending,unknown),Currency.JPY,1200,today)
    @Test fun unopenedMonthIncludesUnmaterializedRent() {
        val book=BookEntity("b","home","JPY","2026-10-01",budgetMinor=100000)
        val rent=RecurrenceEntity("b","r","rent","bank","c","JPY",30000,30000,false,"MONTHLY","2026-10-05",null)
        val snapshot=BookSnapshot(book,emptyList(),emptyList(),emptyList(),emptyList(),null,recurrences=listOf(rent))
        val budget=widgetBudget(snapshot,LocalDate.of(2026,11,1))
        assertEquals(30000L,budget.pendingMinor);assertEquals(70000L,budget.amountMinor)
        assertEquals(2333L,budget.dailyMinor)
    }
    @Test fun normalMatchesHomeAndIncludesToday() {
        val m=budget()
        assertEquals(WidgetBudgetState.NORMAL,m.state);assertEquals(49640L,m.amountMinor)
        assertEquals(24,m.daysLeft);assertEquals(2068L,m.dailyMinor)
    }
    @Test fun noBudgetShowsSpent() {val m=budget(limit=null);assertEquals(WidgetBudgetState.NO_BUDGET,m.state);assertEquals(90360L,m.amountMinor);assertEquals(1200L,m.todayMinor);assertNull(m.dailyMinor)}
    @Test fun overspentShowsPositiveExcessIncludingPending() {
        val m=budget(spent=150000);assertEquals(WidgetBudgetState.OVER_BUDGET,m.state);assertEquals(10000L,m.amountMinor);assertNull(m.dailyMinor)
    }
    @Test fun unknownAmountsKeepTheUpperBound() {val m=budget(unknown=1);assertEquals(49640L,m.amountMinor);assertEquals(1,m.unknownCount)}
}
