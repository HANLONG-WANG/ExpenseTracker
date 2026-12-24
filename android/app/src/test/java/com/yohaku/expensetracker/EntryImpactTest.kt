package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import org.junit.Assert.*
import org.junit.Test

class EntryImpactTest {
    @Test fun removalKeepsTheKnownPendingAmountAndSaysHowManyAreUnknown() {
        val account=AccountEntity("b","bank","銀行","BANK","JPY",0,"2026-10-01")
        fun event(id:String,amount:Long)=EventEntity("b",id,"EXPENSE","bank",null,amount,"JPY",amount,"2026-10-10",id,"")
        fun due(id:String,amount:Long?,event:String?=null)=OccurrenceEntity("b",id,"r","2026-10-20",id,"bank","c","JPY",amount,amount,amount==null,if(event==null)"PENDING" else "COMPLETED",event)
        val s=BookSnapshot(BookEntity("b","生活","JPY","2026-10-01",budgetMinor=10000),listOf(account),emptyList(),listOf(event("old",1000),event("new",1000)),emptyList(),null)
            .copy(occurrences=listOf(due("rent",5000),due("gas",null)))
        val impact=s.removalImpact("new")
        assertEquals(5000L to 5000L,impact.reserveBefore to impact.reserveAfter);assertEquals(1 to 1,impact.unknownBefore to impact.unknownAfter)
        // The preview's figure is Home's figure: 10000 − 2000 − 5000, then one expense less.
        val budget=impact.remainingBudget("2026-10",10000)!!
        assertEquals(s.budgetHeadline("2026-10").leftMinor,budget.before-impact.reserveBefore)
        assertEquals(4000L,budget.after-impact.reserveAfter)
    }
}
