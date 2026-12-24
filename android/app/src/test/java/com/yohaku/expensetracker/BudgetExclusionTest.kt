package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.command.monthlySummary
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.platform.desktop.widgetBudget
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BudgetExclusionTest {
    private val date="2026-10-10"
    private fun expense(id:String,n:Long,excluded:Boolean=false)=EventEntity("b",id,"EXPENSE","bank","c",n,"JPY",n,date,"","",budgetExcluded=excluded)
    private fun snapshot():BookSnapshot {
        val events=listOf(expense("regular",100),expense("excluded",1000,true),expense("activity",300),expense("both",400,true),expense("refund",200).copy(kind="REFUND"))
        fun settlement(id:String,n:Long,confirmed:Boolean,original:String?=null)=SettlementEntity("b",id,n,"JPY",confirmed,date,"manual",date,n,n,original)
        return BookSnapshot(BookEntity("b","生活","JPY","2026-10-01",budgetMinor=5000),emptyList(),listOf(CategoryEntity("b","c","食費","EXPENSE",null,false)),events,emptyList(),null,
            settlements=listOf(settlement("regular",100,false),settlement("excluded",1000,false),settlement("refund",200,true,"excluded")),
            expenseComponents=listOf(ExpenseComponentEntity("b","fee","excluded","bank",50,"JPY",50,date,true,"SEPARATE",50,"JPY")),
            activities=listOf(ActivityEntity("b","independent","旅行",date,date,2000,true),ActivityEntity("b","ordinary","日常",date,date,2000)),
            eventActivities=listOf(EventActivityEntity("b","excluded","ordinary"),EventActivityEntity("b","activity","independent"),EventActivityEntity("b","both","independent")))
    }
    @Test fun monthlyAndCategoryExcludeUnionOnceButAnalysisAndActivityKeepRefundsAndFees() {
        val s=snapshot();val b=s.budgetProjection("2026-10")
        assertEquals(100L,b.spentMinor);assertEquals(1550L,b.independentMinor);assertEquals(1650L,b.allExpenseMinor)
        assertEquals(4900L,b.remainingMinor);assertEquals(4900L,b.availableMinor)
        val c=s.budgetProjection("2026-10","c");assertEquals(100L,c.spentMinor);assertEquals(1500L,c.independentMinor)
        assertEquals(1650L,s.monthExpense("2026-10"));assertEquals(850L,s.activitySpent("ordinary"));assertEquals(700L,s.activitySpent("independent"))
        assertEquals(1,s.provisionalExpenseCount("2026-10"));assertEquals(1,s.monthlySummary("2026-10","").provisionalExpenseCount)
        assertEquals(100L,s.monthlySummary("2026-10","").budgets.first().spentMinor)
    }
    @Test fun homeAndWidgetSpentLeaveOutWhatTheBudgetLeavesOut() {
        val s=snapshot().let{it.copy(book=it.book.copy(budgetMinor=null))}
        val m=widgetBudget(s,LocalDate.parse(date))
        assertEquals(s.budgetHeadline("2026-10").spentMinor,m.amountMinor);assertEquals(100L,m.amountMinor)
        assertEquals(100L,s.spentOn(date));assertEquals(100L,m.todayMinor)
    }
    @Test fun missingPendingAmountIsNeverShownAsZero() {
        assertEquals("¥800",pendingLabel(Currency.JPY,800,0,false))
        assertEquals("¥800 起",pendingLabel(Currency.JPY,800,1,false));assertEquals("¥800〜",pendingLabel(Currency.JPY,800,1,true))
        assertEquals("未定",pendingLabel(Currency.JPY,0,1,false))
    }
    @Test fun headlineSubtractsKnownPendingAndCountsCostsWithoutAmount() {
        fun due(id:String,minor:Long?,activity:String?=null)=OccurrenceEntity("b",id,"rule","2026-10-25",id,"bank","c","JPY",minor,minor,minor==null,activityId=activity)
        val s=snapshot().copy(occurrences=listOf(due("rent",800),due("power",null),due("hotel",900,"independent")))
        val h=s.budgetHeadline("2026-10")
        assertEquals(BudgetHeadline(5000,100,800,1),h);assertEquals(4100L,h.leftMinor)
        assertNull(s.budgetProjection("2026-10").availableMinor)
        assertNull(s.budgetHeadline("2026-10","c").leftMinor)
        // Linking one of them to a recorded expense previews the same figures, still counting the cost without an amount.
        val linked=prepareOccurrenceLink(s,"rent","regular")
        assertEquals(h,linked.before);assertEquals(BudgetHeadline(5000,100,0,1),linked.after)
    }
    @Test fun calendarUsesSeparateActualAndBudgetDailyTotalsAndPaceExcludesStandaloneSpending() {
        val s=snapshot()
        assertEquals(1650L,s.dailyExpense(s.visibleEvents)[date]);assertEquals(100L,s.dailyExpense(s.visibleEvents,budgetOnly=true)[date])
        val standalone=s.copy(eventActivities=emptyList(),events=s.events.filter{it.id !in setOf("activity","both")})
        val pace=standalone.budgetPace(LocalDate.parse(date))
        assertEquals(100L,pace.actualSpentMinor);assertEquals(100L,pace.dailySampleMinor);assertEquals(210L,pace.futureDailyMinor)
        val future=standalone.copy(events=standalone.events.map{if(it.id=="excluded")it.copy(date="2026-10-20")else it},expenseComponents=standalone.expenseComponents.map{it.copy(date="2026-10-20")})
        assertEquals(0L,future.budgetPace(LocalDate.parse(date)).knownFutureMinor)
    }
    @Test fun dailyExpenseIncludesConfirmedFeesFromNonPurchaseEvents() {
        val original=snapshot()
        val events=listOf("TRANSFER","BORROWING","REPAYMENT").map{kind->expense(kind,1000,kind=="BORROWING").copy(kind=kind)}
        val fee=original.expenseComponents.single()
        val feeDate="2026-10-11"
        val fees=events.map{fee.copy(id=it.id+"-fee",eventId=it.id,date=feeDate)}
        val s=original.copy(events=events,expenseComponents=fees+fee.copy(eventId=events.first().id,confirmed=false))
        assertEquals(mapOf(feeDate to 150L),s.dailyExpense(events));assertEquals(mapOf(feeDate to 100L),s.dailyExpense(events,budgetOnly=true))
    }
    @Test fun draftAndTemplateRoundTripPreserveExclusionAndOldDraftDefaultsFalse() {
        val s=snapshot().copy(accounts=listOf(AccountEntity("b","bank","銀行","BANK","JPY",0,"2026-01-01")))
        val d=EntryDraft(accountId="bank",categoryId="c",budgetExcluded=true,amount="100")
        assertEquals(d,Json.decodeFromString<EntryDraft>(Json.encodeToString(d)))
        assertFalse(Json.decodeFromString<EntryDraft>("{}").budgetExcluded)
        val input=s.templateInput(d,"日常",true);assertTrue(input.budgetExcluded)
        val template=EntryTemplateEntity("b","t",input.name,"EXPENSE","c","bank","JPY",createdAt=1,budgetExcluded=input.budgetExcluded)
        assertTrue(s.templateDraft(template).budgetExcluded)
        assertTrue(s.editingEntryDraft(s.events.first{it.id=="excluded"}).budgetExcluded)
        assertFalse(s.templateInput(d.copy(kind=EntryKind.INCOME),"収入",true).budgetExcluded)
    }
}
