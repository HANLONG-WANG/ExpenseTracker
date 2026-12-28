package com.yohaku.expensetracker

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class ActivityTreatTest {
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var book:String
    private lateinit var account:String
    private lateinit var category:String
    private lateinit var activity:String
    private lateinit var a:String
    private lateinit var b:String
    @Before fun open()=runBlocking {
        db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-14T00:00:00Z"),ZoneOffset.UTC))
        book=repo.createBook("活动",Currency.JPY,startDate="2026-10-01",budgetMinor=100000)
        account=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
        category=repo.saveCategory(book,"餐食",EntryKind.EXPENSE,null)
        repo.setActivityMode(book,true)
        activity=repo.saveActivity(book,"旅行","2026-10-01","2026-11-30",Money(Currency.JPY,50000))
        a=repo.saveFriend(book,"A");b=repo.saveFriend(book,"B")
        repo.addParticipant(book,activity,a);repo.addParticipant(book,activity,b)
    }
    @After fun close(){db.close()}
    private suspend fun snapshot()=repo.snapshot(repo.dao.book(book)!!).first()
    private fun draft(amount:String,date:String="2026-10-14")=EntryDraft(accountId=account,categoryId=category,amount=amount,date=date,activityId=activity)
    @Test fun ownWholeExpenseOnceOtherPayerOnlySharesAndEditsDeleteRestoreStayTogether()=runBlocking {
        val id=repo.saveEntry(book,draft("6000").copy(treatEnabled=true,treatFriends=listOf(a,b)))
        assertTrue(repo.commitOtherTreat(repo.previewOtherTreat(book,OtherTreatInput(activity,a,Money(Currency.JPY,3000),Money(Currency.JPY,3000),"2026-10-15","午饭",listOf(a)))))
        var s=snapshot()
        assertEquals(1,s.events.size);assertEquals(1,s.postings.size);assertEquals(194000L,s.balance(s.accounts.single()))
        assertEquals(6000L,s.activitySpent(activity));assertEquals(500L,s.friendBalances(activity).first{it.friend.id==a}.difference);assertEquals(2000L,s.friendBalances(activity).first{it.friend.id==b}.difference)
        val review=repo.previewEntry(book,draft("9000").copy(id=id,treatEnabled=true,treatFriends=listOf(a,b)))
        assertNotNull(repo.commitEntryReview(book,review))
        s=snapshot();assertEquals(1,s.events.size);assertEquals(1,s.postings.size);assertEquals(191000L,s.balance(s.accounts.single()));assertEquals(1500L,s.friendBalances(activity).first{it.friend.id==a}.difference)
        repo.deleteEntry(book,id);assertEquals(-1500L,snapshot().friendBalances(activity).first{it.friend.id==a}.difference)
        repo.restoreEntry(book,id);assertEquals(1500L,snapshot().friendBalances(activity).first{it.friend.id==a}.difference)
    }
    @Test fun ownTreatStopsCountingWhenConfirmedRefundsCoverTheOriginalCurrency()=runBlocking {
        val expense=repo.saveEntry(book,draft("100").copy(originalCurrency=Currency.USD,accountAmount="15000",
            settlementConfirmed=true,treatEnabled=true,treatFriends=listOf(a)))
        suspend fun iGive()=snapshot().friendBalances(activity).first{it.friend.id==a}.iGive
        assertEquals(7500L,iGive())
        val partial=RefundInput(expense,Money(Currency.USD,4000),account,Money(Currency.JPY,5920),Money(Currency.JPY,5920),"2026-10-15",true)
        repo.saveRefund(book,partial)
        assertEquals(4540L,iGive())
        val rest=partial.copy(originalAmount=Money(Currency.USD,6000),accountAmount=Money(Currency.JPY,8880),baseAmount=Money(Currency.JPY,8880),confirmed=false)
        val pending=repo.saveRefund(book,rest)
        assertEquals(4540L,iGive())
        repo.saveRefund(book,rest.copy(id=pending,confirmed=true))
        assertEquals(200L,snapshot().activitySpent(activity))
        assertEquals(0L,iGive())
    }
    @Test fun refundsReplayByReceiptNotDate()=runBlocking {
        val id=repo.saveEntry(book,draft("40000").copy(treatEnabled=true,treatFriends=listOf(a)))
        suspend fun refund(n:Long,date:String,choice:RefundChoice?=null):String {
            val m=Money(Currency.JPY,n)
            return repo.saveRefund(book,RefundInput(id,m,account,m,m,date,true,choice=choice))
        }
        suspend fun amounts(expected:List<Long>){
            val s=snapshot()
            assertEquals(expected,s.netParts(s.source(s.events.single{it.id==id})).map{it.minor})
            assertEquals(expected.last(),s.friendBalances(activity).first{it.friend.id==a}.iGive)
        }
        refund(10000,"2026-10-18");amounts(listOf(15000,15000))
        val middle=refund(6000,"2026-10-19",RefundChoice("ASSIGNED",mapOf(a to "6000")))
        refund(4000,"2026-10-17");amounts(listOf(12500,7500))
        repo.deleteEntry(book,middle);amounts(listOf(13000,13000))
        repo.restoreEntry(book,middle);amounts(listOf(12500,7500))
    }
    @Test fun otherTreatRequiresActivityModeForRemovalAndRestorationBeforeEdit()=runBlocking {
        val input=OtherTreatInput(activity,a,Money(Currency.JPY,3000),Money(Currency.JPY,3000),"2026-10-15","午饭",listOf(a))
        val review=repo.previewOtherTreat(book,input)
        assertTrue(repo.commitOtherTreat(review))
        val id=review.change.treat.id
        repo.setActivityMode(book,false)
        assertThrows(IllegalArgumentException::class.java){runBlocking{repo.removeOtherTreat(book,id)}}
        repo.setActivityMode(book,true)
        repo.removeOtherTreat(book,id)
        assertThrows(IllegalArgumentException::class.java){runBlocking{repo.previewOtherTreat(book,input.copy(id=id))}}
        repo.restoreOtherTreat(book,id)
        assertEquals(id,repo.previewOtherTreat(book,input.copy(id=id)).change.treat.id)
    }
    @Test fun stoppedMerchantRemainsLinkableWhileStoppedFriendCannotJoinNewActivity()=runBlocking {
        val merchant=repo.saveMerchant(book,"喫茶 原名")
        repo.saveMerchantLocation(book,merchant,"保存地点",35.0,139.0)
        val input=draft("6000").copy(merchant="喫茶 原名",merchantId=merchant,treatEnabled=true,treatFriends=listOf(a,b))
        val event=repo.saveEntry(book,input)
        val before=snapshot();val balances=before.friendBalances(activity).map{Triple(it.friend.id,it.iGive,it.theyGive)}
        repo.saveMerchant(book,"喫茶 原名",id=merchant,active=false);repo.setFriendActive(book,a,false)
        var after=snapshot()
        assertEquals(before.events,after.events);assertEquals(before.postings,after.postings);assertEquals(balances,after.friendBalances(activity).map{Triple(it.friend.id,it.iGive,it.theyGive)})
        assertEquals("喫茶 原名",after.events.single().merchant);assertEquals(merchant,after.eventMerchants.single().merchantId)
        assertTrue(after.merchantCandidates(35.0,139.0).isEmpty());assertEquals(1,after.merchantLocations.size)
        val linked=repo.previewEntry(book,input.copy(treatEnabled=false,treatFriends=emptyList()))
        assertNotNull(linked)
        val next=repo.saveActivity(book,"次の活動","2026-10-01","2026-11-30",null)
        try{repo.addParticipant(book,next,a);fail("Stopped friend added to a new activity")}catch(_:IllegalArgumentException){}
        repo.saveEntry(book,input.copy(id=event,note="历史备注补充"))
        after=snapshot();assertEquals("喫茶 原名",after.events.single().merchant);assertEquals(balances,after.friendBalances(activity).map{Triple(it.friend.id,it.iGive,it.theyGive)})
        repo.saveMerchant(book,"喫茶 原名",id=merchant,active=true);repo.setFriendActive(book,a,true);repo.addParticipant(book,next,a)
        assertEquals(1,snapshot().merchantCandidates(35.0,139.0).size);assertEquals(1,repo.dao.participants(book,next).size)
        assertEquals(194000L,snapshot().balance(snapshot().accounts.single()))
    }
    @Test fun linkedTreatUsesRenamedPurchaseAndOtherPayerKeepsIndependentName()=runBlocking {
        val merchant=repo.saveMerchant(book,"Coffee")
        val event=repo.saveEntry(book,draft("6000").copy(merchant="Coffee",merchantId=merchant,treatEnabled=true,treatFriends=listOf(a)))
        assertTrue(repo.commitOtherTreat(repo.previewOtherTreat(book,OtherTreatInput(activity,a,Money(Currency.JPY,3000),Money(Currency.JPY,3000),"2026-10-15","Coffee",listOf(a)))))
        val before=snapshot()
        repo.saveMerchant(book,"Tea",id=merchant)
        val after=snapshot()
        assertEquals(before.treats,after.treats) // Legacy copies are not read for linked display.
        assertEquals(before.allocations,after.allocations)
        assertEquals("Tea",after.treatDisplayName(after.treats.single{it.eventId==event}))
        assertEquals("Coffee",after.treatDisplayName(after.treats.single{it.eventId==null}))
        assertEquals(before.friendBalances(activity),after.friendBalances(activity))
        repo.deleteEntry(book,event);repo.restoreEntry(book,event)
        assertEquals("Tea",snapshot().treatDisplayName(snapshot().treats.single{it.eventId==event}))
    }
    @Test fun removedParticipantKeepsRecordedSharesAndCanJoinAgain()=runBlocking<Unit> {
        val id=repo.saveEntry(book,draft("101").copy(treatEnabled=true,treatFriends=listOf(a,b)))
        assertEquals(mapOf("ME" to 34L,a to 34L,b to 33L),snapshot().allocations.associate{it.participant to it.amountMinor})
        repo.commitOtherTreat(repo.previewOtherTreat(book,OtherTreatInput(activity,a,Money(Currency.JPY,3000),Money(Currency.JPY,3000),"2026-10-15","午饭",listOf(a))))
        val before=snapshot()
        repo.saveDraft(book,draft("500").copy(treatEnabled=true,treatFriends=listOf(a)))
        assertThrows(IllegalArgumentException::class.java){runBlocking{repo.removeParticipant(book,activity,a)}}
        repo.clearDraft(book);repo.removeParticipant(book,activity,a)
        val removed=snapshot()
        assertEquals(listOf(b),removed.treatFriends(activity).map{it.id})
        assertEquals(before.friendBalances(activity).toSet(),removed.friendBalances(activity).toSet())
        assertThrows(IllegalArgumentException::class.java){runBlocking{repo.saveEntry(book,draft("500").copy(treatEnabled=true,treatFriends=listOf(a)))}}
        // Correcting the note keeps both members and every yen of the uneven split.
        repo.saveEntry(book,removed.editingEntryDraft(removed.eventById.getValue(id)).copy(note="更正"))
        assertEquals(before.allocations.toSet(),snapshot().allocations.toSet())
        repo.addParticipant(book,activity,a)
        assertEquals(listOf(b,a),snapshot().treatFriends(activity).map{it.id})
        assertEquals(before.friendBalances(activity).toSet(),snapshot().friendBalances(activity).toSet())
        // The member order is now b, a; the odd yen stays where it was, and so does a larger one.
        repo.saveEntry(book,snapshot().editingEntryDraft(snapshot().eventById.getValue(id)).copy(note="再更正"))
        assertEquals(before.allocations.toSet(),snapshot().allocations.toSet())
        repo.saveEntry(book,snapshot().editingEntryDraft(snapshot().eventById.getValue(id)).copy(amount="104",accountAmount="104",baseAmount="104"))
        val treat=snapshot().treats.single{it.eventId==id}.id
        assertEquals(mapOf("ME" to 35L,a to 35L,b to 34L),snapshot().allocations.filter{it.treatId==treat}.associate{it.participant to it.amountMinor})
    }
    @Test fun rejectsConflictingSameCurrencyOtherTreat()=runBlocking<Unit> {
        val input=OtherTreatInput(activity,a,Money(Currency.JPY,1000),Money(Currency.JPY,10000),"2026-10-15","",listOf(a))
        assertThrows(IllegalArgumentException::class.java){runBlocking{repo.previewOtherTreat(book,input)}}
    }
    @Test fun percentagesUseActualSharesAndRejectActivityOutsideBook()=runBlocking {
        repo.saveEntry(book,draft("10000").copy(treatEnabled=true,treatFriends=listOf(a),treatMode=TreatSplitMode.PERCENT,treatWeights=mapOf("ME" to "70",a to "30")))
        val input=OtherTreatInput(activity,a,Money(Currency.JPY,6001),Money(Currency.JPY,6001),"2026-10-15","晚餐",
            listOf(a,b),TreatSplitMode.PERCENT,mapOf("ME" to "50",a to "25",b to "25"))
        val r=repo.previewOtherTreat(book,input)
        val expected=mapOf("ME" to 3000L,a to 1500L,b to 1501L)
        assertEquals(expected,r.change.allocations.associate{it.participant to it.amountMinor})
        val reversed=repo.previewOtherTreat(book,input.copy(friendIds=listOf(b,a)))
        assertEquals(expected,reversed.change.allocations.associate{it.participant to it.amountMinor})
        assertTrue(repo.commitOtherTreat(r));assertEquals(0L,snapshot().friendBalances(activity).first{it.friend.id==a}.difference)
        try{repo.saveEntry(book,draft("100").copy(activityId=null,treatEnabled=true,treatFriends=listOf(a)));fail("Activity-free treat accepted")}catch(_:IllegalStateException){}
        val second=repo.createBook("別",Currency.JPY);repo.setActivityMode(second,true)
        try{repo.previewOtherTreat(second,OtherTreatInput(activity,a,Money(Currency.JPY,100),Money(Currency.JPY,100),"2026-10-15","",listOf(a)));fail("Cross-book treat accepted")}catch(_:IllegalStateException){}
        assertEquals(1,snapshot().events.size)
    }
    @Test fun endedTripAllowsCorrectionOfOriginalAdvancePaymentsOnly()=runBlocking<Unit> {
        val day="2026-09-26"
        val advance=draft("6000",day).copy(treatEnabled=true,treatFriends=listOf(a))
        val event=repo.saveEntry(book,advance)
        val other=OtherTreatInput(activity,b,Money(Currency.JPY,3000),Money(Currency.JPY,3000),day,"住宿",listOf(b))
        val paid=repo.previewOtherTreat(book,other)
        assertTrue(repo.commitOtherTreat(paid))
        assertTrue(repo.commitActivity(repo.previewActivity(book,ActivityInput("旅行","2026-10-01","2026-11-30",null,ended=true,id=activity))))
        val edit=advance.copy(id=event,note="预订")
        repo.saveEntry(book,edit)
        val corrected=other.copy(id=paid.change.treat.id,name="住宿预订")
        assertTrue(repo.commitOtherTreat(repo.previewOtherTreat(book,corrected)))
        assertEquals(day,snapshot().events.single().date)
        assertEquals(day,snapshot().treats.single{it.eventId==null}.date)
        assertTrue(runCatching{repo.previewEntry(book,edit.copy(date="2026-09-27"))}.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching{repo.previewOtherTreat(book,other)}.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun reservationOverlapUseHistoryExclusionAndEndNeverChangeBalanceTwice()=runBlocking {
        repo.saveRecurrence(book,RecurrenceInput("旅馆",account,category,Money(Currency.JPY,20000),null,false,RecurrenceFrequency.MONTHLY,"2026-10-20",activityId=activity))
        val o=snapshot().pendingOccurrences().single()
        val review=repo.previewReserve(book,ReserveInput(activity,"住宿","2026-10-20",Money(Currency.JPY,30000),account,Money(Currency.JPY,30000),o.id))
        assertEquals(20000L,review.months.single().first.reserveMinor);assertEquals(30000L,review.months.single().second.reserveMinor)
        assertTrue(repo.commitReserve(review));assertEquals(200000L,snapshot().balance(snapshot().accounts.single()))
        repo.setActivityMode(book,false)
        assertTrue(runCatching{repo.previewRelease(book,review.reserve.id,Money(Currency.JPY,1))}.exceptionOrNull() is IllegalArgumentException)
        repo.setActivityMode(book,true)
        val event=repo.saveEntry(book,draft("20000").copy(occurrenceId=o.id))
        assertEquals(10000L,snapshot().budgetProjection("2026-10").reserveMinor);assertEquals(70000L,snapshot().budgetProjection("2026-10").availableMinor)
        repo.deleteEntry(book,event);assertEquals(30000L,snapshot().budgetProjection("2026-10").reserveMinor)
        repo.restoreEntry(book,event);assertEquals(10000L,snapshot().budgetProjection("2026-10").reserveMinor)
        repo.saveEntry(book,draft("5000","2026-11-02"))
        val excluded=repo.previewActivity(book,ActivityInput("旅行","2026-10-01","2026-11-30",Money(Currency.JPY,50000),mapOf(category to Money(Currency.JPY,40000)),excludeMonthly=true,id=activity))
        assertEquals(listOf("2026-10","2026-11"),excluded.months.map{it.first.month})
        assertTrue(repo.commitActivity(excluded));assertEquals(0L,snapshot().budgetProjection("2026-10").spentMinor);assertEquals(0L,snapshot().budgetProjection("2026-10").reserveMinor);assertEquals(10000L,snapshot().budgetProjection("2026-10").fundReserveMinor)
        assertEquals(25000L,snapshot().activitySpent(activity))
        assertTrue(repo.commitActivity(repo.previewActivity(book,ActivityInput("旅行","2026-10-01","2026-11-30",null,excludeMonthly=true,ended=true,id=activity))))
        assertNotNull(repo.commitEntryReview(book,repo.previewEntry(book,draft("19000").copy(id=event,occurrenceId=o.id,reserveId=review.reserve.id,reserveAmount="19000"))))
        assertEquals(176000L,snapshot().balance(snapshot().accounts.single()))
        assertEquals(0L,snapshot().activityHeld(activity));assertEquals(176000L,snapshot().balance(snapshot().accounts.single()));assertEquals(2,snapshot().events.size)
        val historicalFriend=repo.saveFriend(book,"遗漏的朋友")
        repo.addParticipant(book,activity,historicalFriend)
        assertTrue(repo.commitOtherTreat(repo.previewOtherTreat(book,OtherTreatInput(activity,historicalFriend,Money(Currency.JPY,1000),Money(Currency.JPY,1000),"2026-10-12","补记期间事实",listOf(historicalFriend)))))
        assertEquals(176000L,snapshot().balance(snapshot().accounts.single()))
        try{repo.previewOtherTreat(book,OtherTreatInput(activity,historicalFriend,Money(Currency.JPY,1000),Money(Currency.JPY,1000),"2026-12-01","活动外新事实",listOf(historicalFriend)));fail("New round outside ended activity accepted")}catch(_:IllegalArgumentException){}
        try{repo.setActivityMode(book,true,activity);fail("Ended activity mode accepted")}catch(_:IllegalArgumentException){}
    }
}
