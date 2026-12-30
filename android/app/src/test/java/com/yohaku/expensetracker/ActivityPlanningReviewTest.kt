package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ActivityPlanningReviewTest {
    private val fixture=CashProjectionFixture()
    private val activity=ActivityEntity("b","trip","旅行","2026-10-01","2026-10-31",null)
    private val s=fixture.snapshot().copy(activities=listOf(activity),features=BookFeaturesEntity("b",true))
    private val amount=Money(Currency.JPY,1000)
    private val input=ReserveInput(activity.id,"交通","2026-10-10",amount,fixture.bank.id,amount)

    @Test(expected=IllegalArgumentException::class) fun sameCurrencyReserveRejectsDifferentAmounts() {
        s.prepareReserve(input.copy(accountAmount=Money(Currency.JPY,2000)),"reserve")
    }

    @Test(expected=IllegalArgumentException::class) fun cashReserveRejectsDebtAccount() {
        s.prepareReserve(input.copy(accountId=fixture.card.id),"reserve")
    }

    @Test fun advancePaymentUsesActualDayUntilActivityEnds() {
        val day="2026-09-26"
        val current=s.copy(features=BookFeaturesEntity("b",true,activity.id))
        assertEquals(day,s.newEntryDraft(EntryKind.EXPENSE,day,activity.id).date)
        assertEquals(day,current.newEntryDraft(EntryKind.EXPENSE,day).date)
        val history=s.copy(activities=listOf(activity.copy(ended=true)))
        assertEquals(activity.startDate,history.newEntryDraft(EntryKind.EXPENSE,day,activity.id).date)
        assertEquals(activity.endDate,history.newEntryDraft(EntryKind.EXPENSE,"2026-11-02",activity.id).date)
    }

    @Test fun movingReserveShowsBothMonthlyBudgetChanges() {
        val old=s.prepareReserve(input,"reserve").reserve
        val review=s.copy(reserves=listOf(old)).prepareReserve(input.copy(id=old.id,date="2026-11-10"),old.id)
        assertEquals(listOf("2026-10","2026-11"),review.months.map{it.first.month})
        assertEquals(listOf(1000L to 0L,0L to 1000L),review.months.map{it.first.reserveMinor to it.second.reserveMinor})
    }

    @Test fun reschedulingCountsOnlyLivePurchasesAndIndependentFriendPayments() {
        val purchase=EventEntity("b","food","EXPENSE",fixture.bank.id,"cat",600,"JPY",600,"2026-10-02","","")
        val removed=purchase.copy(id="trash",deletedAt=1L)
        val refund=purchase.copy(id="refund",kind="REFUND",amountMinor=100,baseMinor=100)
        val events=listOf(purchase,removed,refund)
        val split=TreatEntity("b","split",activity.id,purchase.id,null,600,"JPY",600,purchase.date,"","EQUAL","{}")
        val snapshot=s.copy(events=events,eventActivities=events.map{EventActivityEntity("b",it.id,activity.id)},
            treats=listOf(split,split.copy(id="linkedTrash",eventId=removed.id),
                split.copy(id="friend",eventId=null,payerFriendId="friend")))
        val edit=ActivityInput(activity.name,"2026-10-03",activity.endDate,null,id=activity.id)
        val review=snapshot.prepareActivity(edit,activity.id)
        assertEquals(ActivityRecordCounts(1,1,2,1,1,1),review.dateImpact)
        assertEquals(events,review.after.events)
        assertEquals(snapshot.eventActivities,review.after.eventActivities)
        assertNull(snapshot.prepareActivity(edit.copy(start=activity.startDate),activity.id).dateImpact)
    }

    @Test fun endingKeepsInPeriodTasksAndWithdrawsOutsideTasksWithoutRegeneratingThem() {
        val rule=RecurrenceEntity("b","stay","住宿",fixture.bank.id,"cat","JPY",1000,1000,false,"MONTHLY","2026-09-10",null,activityId=activity.id)
        val open=s.copy(recurrences=listOf(rule))
        val from=LocalDate.parse("2026-09-01")
        val through=LocalDate.parse("2026-11-30")
        val tasks=open.forecastOccurrences(from,through)
        val review=open.copy(occurrences=tasks).prepareActivity(ActivityInput(activity.name,activity.startDate,activity.endDate,null,ended=true,id=activity.id),activity.id)
        assertEquals(listOf("2026-09-10","2026-11-10"),review.withdrawn.map{it.scheduledDate})
        assertTrue(review.withdrawn.all{it.status=="WITHDRAWN"})
        val closed=open.copy(activities=listOf(review.activity))
        assertEquals(listOf("2026-10-10"),closed.forecastOccurrences(from,through.plusMonths(1)).map{it.scheduledDate})
        assertEquals("2026-10-10",closed.copy(occurrences=tasks).pendingOccurrences().single().scheduledDate)
    }
}
