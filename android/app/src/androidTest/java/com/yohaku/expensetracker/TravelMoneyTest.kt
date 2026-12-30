package com.yohaku.expensetracker

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import java.time.*

class TravelMoneyTest {
    private lateinit var db:YohakuDatabase
    private lateinit var r:LedgerRepository
    private lateinit var tr:TravelRepository
    private lateinit var b:String
    private lateinit var a:String
    private lateinit var account:String
    private lateinit var category:String
    private lateinit var friend:String
    private lateinit var me:String
    private val today="2027-02-08"
    private fun yen(n:Long)=Money(Currency.JPY,n)
    private suspend fun snapshot()=r.snapshot(r.dao.book(b)!!).first()
    private suspend fun state()=tr.state(b,a)
    private suspend fun total(mode:String="PAID"):TravelTotals{
        val x=state()
        return snapshot().travelTotals(x.trip,x.plan,x.accounts,tr.details(b,a)!!.members,mode)
    }
    private fun draft(n:Long)=EntryDraft(accountId=account,categoryId=category,amount=n.toString(),activityId=a,date=today)
    @Before fun setup()=runBlocking<Unit>{
        db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,YohakuDatabase::class.java).build()
        r=LedgerRepository(db,Clock.fixed(Instant.parse("2027-02-08T00:00:00Z"),ZoneId.of("Asia/Tokyo")))
        tr=TravelRepository(r)
        b=r.createBook("旅",Currency.JPY,startDate="2026-12-01")
        r.setActivityMode(b,true)
        account=r.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,yen(300000),"2026-12-01")
        category=r.saveCategory(b,"食事",EntryKind.EXPENSE,null)
        a=r.saveActivity(b,"札幌",today,"2027-02-11",yen(180000))
        friend=r.saveFriend(b,"友人")
        r.addParticipant(b,a,friend)
        assertTrue(tr.commit(tr.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo"))))
        me=tr.details(b,a)!!.members.single{it.kind=="ME"}.id
    }
    @After fun close(){db.close()}
    @Test fun depositCombinedPaymentReserveRefundAndMove()=runBlocking<Unit>{
        val initial=state()
        val order=Order(title="宿",type="STAY",state="BOOKED",people=listOf(me),stay=Stay(Stamp(today,"15:00","Asia/Tokyo"),Stamp("2027-02-11","10:00","Asia/Tokyo")))
        val hotel=Cost(order.id,order.title,Quote(TravelPrice(45000,"JPY")).allocate(listOf(me),me,10000,10000),committed=true,dates=order.stay!!.nights)
        fun cost(name:String,n:Long,booked:Boolean)=Cost("manual:"+name,name,Quote(TravelPrice(n,"JPY")).allocate(listOf(me),me),committed=booked)
        val ticket=cost("船",5000,true)
        val food=cost("食",60000,false)
        val plan=initial.plan.reserve(order,r.clock.millis()).copy(costs=listOf(hotel,ticket,food))
        assertTrue(tr.applyPlan(tr.previewPlan(initial,plan,"ORDER",external=true)))
        val deposit=r.saveEntry(b,draft(10000).copy(date="2027-01-15"))
        r.saveEntry(b,draft(33000))
        fun request(t:Trip,vararg lines:MatchLine)=PaymentRequest(t.tripUuid,a,t.revision,lines.toList())
        val (first,last)=hotel.quote.portions
        assertEquals(0L,total().declared)
        assertTrue(total().disputed.isNotEmpty())
        assertEquals(setOf(hotel.id),total().reviewCosts)
        val match=tr.previewPayment(b,"E:"+deposit,request(state().trip,MatchLine(first.id,10000,10000)))
        assertEquals(43000L,snapshot().activitySpent(a))
        tr.commitPayment(match)
        val detach=tr.previewPayment(b,"E:"+deposit,request(state().trip))
        tr.commitPayment(detach)
        assertTrue(total().disputed.isNotEmpty())
        tr.undoDetach(detach)
        val x=total()
        assertTrue(x.reviewCosts.isEmpty())
        assertEquals(24250L,x.dailyShare(requireNotNull(x.free),plan.days.size))
        assertEquals(listOf(43000L,40000L,60000L,143000L,137000L,97000L,37000L),listOf(x.spent,x.due,x.estimate,x.total,x.balance,x.free,x.planned))
        val held=r.previewReserve(b,ReserveInput(a,"宿",today,yen(35000)))
        assertTrue(r.commitReserve(held))
        tr.connectFunds(state().trip,last.id,held.reserve.id,null)
        val payment=request(state().trip,MatchLine(last.id,35000,35000,useReserve=true),MatchLine(ticket.quote.portions.single().id,5000,5000))
        val review=r.previewEntry(b,draft(40000).copy(travelPayment=payment))
        assertEquals(35000L,snapshot().activityHeld(a))
        val event=r.commitEntryReview(b,review)!!
        assertEquals(0L,snapshot().activityHeld(a))
        assertEquals(83000L,total().spent);assertEquals(0L,total().due);assertEquals(143000L,total().total)
        val nights=total().points.filter{it.costId==hotel.id}.groupBy{it.date}
        assertEquals(listOf(15000L,15000L,15000L),nights.values.map{rows->rows.sumOf{it.base}})
        val paid=state()
        val extra=cost("景点",8000,false)
        assertTrue(tr.applyPlan(tr.previewPlan(paid,paid.plan.price(extra,extra.target))))
        assertEquals(29000L,total().planned)
        r.saveRefund(b,RefundInput(deposit,yen(2000),account,yen(2000),yen(2000),"2027-03-03",true))
        assertEquals(81000L,total().spent);assertEquals(0L,total().due)
        assertEquals(0L,snapshot().activityHeld(a))
        val other=r.saveActivity(b,"東京",today,"2027-02-11",null)
        suspend fun move(to:String){
            val s=snapshot()
            val change=s.editingEntryDraft(s.events.single{it.id==deposit}).copy(activityId=to)
            assertNotNull(r.commitEntryReview(b,r.previewEntry(b,change)))
        }
        move(other);assertEquals(10000L,total().pendingClaims.single().second.minor);assertEquals(8000L,snapshot().activitySpent(other));assertEquals(73000L,total().spent)
        move(a);assertEquals(81000L,total().spent);assertEquals(0L,total().declared)
        r.deleteEntry(b,event);assertEquals(41000L,total().spent);assertEquals(40000L,total().due);assertTrue(total().complete)
        r.restoreEntry(b,event);assertEquals(81000L,total().spent)
        db.verifyTravel()
        assertTrue(tr.commit(tr.preview(b,a,TripAction.PURGE)))
        assertEquals(81000L,snapshot().activitySpent(a))
    }
    @Test fun payerAndCompanionViewsDoNotDuplicateEvents()=runBlocking<Unit>{
        r.saveEntry(b,draft(40000).copy(treatEnabled=true,treatFriends=listOf(friend)))
        r.saveEntry(b,draft(8000))
        val s=snapshot()
        tr.updateBudget(state().trip,s,"MINE",150000,false)
        suspend fun pay(n:Long,people:List<String>) {
            val input=ShareInput(friend,people,yen(n),yen(n),"夕食",today,TreatSplitMode.EQUAL,emptyMap(),category)
            tr.commitSharing(tr.previewSharing(state().trip,input))
        }
        pay(10000,listOf("ME",friend))
        assertEquals(listOf(48000L,33000L,58000L),listOf(total().spent,total("MINE").spent,total("GROUP").spent))
        assertEquals(listOf(102000L,117000L,92000L),listOf(total().balance,total("MINE").balance,total("GROUP").balance))
        val beforeSolo=snapshot()
        pay(12000,listOf(friend))
        assertEquals(beforeSolo.postings,snapshot().postings)
        assertEquals(70000L,total("GROUP").spent)
        assertEquals(listOf(102000L,117000L,80000L),listOf(total().balance,total("MINE").balance,total("GROUP").balance))
        assertEquals(15000L,snapshot().friendBalances(a).single().difference)
        assertEquals(48000L,snapshot().monthExpense("2027-02"))
        val target=r.saveCategory(b,"食費",EntryKind.EXPENSE,null)
        assertTrue(r.commitCategoryOperation(r.previewCategoryOperation(b,category,CategoryOperation.MERGE_DELETE,target)))
        assertTrue(total("GROUP").points.all{it.category==target})
        val duplicate=ShareInput(friend,listOf(friend),yen(10000),yen(10000),"夕食",today,TreatSplitMode.EQUAL,emptyMap(),target)
        tr.commitSharing(tr.previewSharing(state().trip,duplicate))
        val before=snapshot()
        val match=tr.previewTreatMatch(state().trip,before.sharedPayments.single{it.amountMinor==10000L}.id,before.treats.single{it.eventId==null}.id)
        assertEquals(80000L,total("GROUP").spent)
        tr.commitTreatMatch(match)
        assertEquals(70000L,total("GROUP").spent)
        db.verifyTravel()
    }
    @Test fun recurringPaymentClearsTheMatchingInstallmentOnly()=runBlocking<Unit>{
        val c=Cost("manual:stay","宿",Quote(TravelPrice(35000,"JPY")).allocate(listOf(me),me),committed=true)
            .installments(listOf(15000,20000))
        val initial=state()
        assertTrue(tr.applyPlan(tr.previewPlan(initial,initial.plan.price(c,c.target))))
        r.saveRecurrence(b,RecurrenceInput("宿",account,category,yen(15000),null,false,RecurrenceFrequency.MONTHLY,today,activityId=a))
        r.ensureOccurrences(b,today.take(7))
        val occurrence=snapshot().pendingOccurrences().single{it.scheduledDate==today}
        val reserve=r.previewReserve(b,ReserveInput(a,"宿",today,yen(15000)))
        assertTrue(r.commitReserve(reserve))
        tr.connectFunds(state().trip,c.quote.portions.first().id,reserve.reserve.id,occurrence.id)
        val review=r.previewEntry(b,draft(15000).copy(occurrenceId=occurrence.id))
        assertEquals(35000L,total().due)
        val event=r.commitOccurrencePayment(b,review)!!
        assertEquals(20000L,total().due)
        assertEquals(15000L,total().spent)
        assertEquals(15000L,snapshot().reserveUses.single{it.eventId==event}.amountMinor)
        assertEquals(0L,snapshot().activityHeld(a))
    }
    @Test fun clearingTravelKeepsRealPaymentsAndFormalBalances()=runBlocking<Unit>{
        assertTrue(tr.commit(tr.preview(b,a,TripAction.SAVE,TripSettings("Asia/Tokyo",guests=1))))
        val guest=tr.details(b,a)!!.members.single{it.kind=="GUEST"}.party()
        suspend fun share(people:List<String>):String{
            val event=r.saveEntry(b,draft(6000))
            val input=ShareInput("ME",people,yen(6000),yen(6000),"船",today,TreatSplitMode.EQUAL,emptyMap(),event=event)
            tr.commitSharing(tr.previewSharing(state().trip,input))
            return event
        }
        val formal=share(listOf("ME",guest,friend))
        val local=share(listOf("ME",guest))
        val refund=r.saveRefund(b,RefundInput(local,yen(1000),account,yen(1000),yen(1000),today,true,
            choice=RefundChoice("ASSIGNED",mapOf(guest to "1000"))))
        assertEquals(5000L,total("MINE").spent)
        assertTrue(tr.commit(tr.preview(b,a,TripAction.PURGE)))
        val s=snapshot()
        assertEquals(11000L,s.activitySpent(a))
        assertEquals(2000L,s.friendBalances(a).single().difference)
        assertEquals(formal,s.sharedPayments.single().eventId)
        assertEquals("ME",s.benefits(refund).single().party)
        db.verifyTravel()
    }
    @Test fun foreignRefundUsesActualSettlement()=runBlocking<Unit>{
        val bank=r.saveAccount(b,"CNY",AccountType.BANK,Currency.CNY,Money(Currency.CNY,90000),today)
        val id=r.saveEntry(b,draft(100).copy(originalCurrency=Currency.USD,accountId=bank,accountAmount="720",baseAmount="15000",treatEnabled=true,treatFriends=listOf(friend)))
        val start=state()
        val costs=listOf(9000L,6000L).map{n->Cost("manual:$n","$n",Quote(TravelPrice(n,"JPY")).allocate(listOf(me),me),committed=true)}
        assertTrue(tr.applyPlan(tr.previewPlan(start,start.plan.copy(costs=costs))))
        val t=state().trip
        val (first,last)=costs.map{it.quote.portions.single().id}
        tr.commitPayment(tr.previewPayment(b,"E:"+id,PaymentRequest(t.tripUuid,a,t.revision,listOf(
            MatchLine(first,6000,9000,assigned=mapOf("ME" to 3200L,friend to 2800L)),MatchLine(last,4000,6000)))))
        r.saveRefund(b,RefundInput(id,Money(Currency.USD,2000),account,yen(2900),yen(2900),today,true,choice=RefundChoice("AUTO",target=first)))
        assertEquals(3200L,state().accounts.assigned("E:"+id).single{it.portionId==first}.parts().single{it.party=="ME"}.original)
        assertEquals(listOf(6100L,6000L),costs.map{c->total().points.filter{it.costId==c.id}.sumOf{it.base}})
        assertEquals(12100L,total().spent);assertEquals(6050L,total("MINE").spent)
        assertEquals(6050L,snapshot().friendBalances(a).single().difference)
        val thb=r.saveEntry(b,draft(125).copy(originalCurrency=Currency.THB,amount="125.25",accountAmount="550"))
        r.saveRefund(b,RefundInput(thb,Money(Currency.THB,2525),account,yen(110),yen(110),today,true))
        assertEquals(12540L,total().spent)
        assertEquals(12540L,snapshot().cashPoints(a,state().accounts,"PAID").sumOf{it.base})
        r.saveRefund(b,RefundInput(id,Money(Currency.USD,8000),account,yen(12000),yen(12000),today,true))
        assertEquals(540L,total().spent)
        assertEquals(540L,total("MINE").spent)
        assertEquals(0L,snapshot().friendBalances(a).sumOf{it.difference})
    }
    private suspend fun project(n:Long,name:String="宿",members:List<String> = listOf(me)):Cost {
        val x=state()
        val c=Cost("manual:"+name,name,Quote(TravelPrice(n,"JPY"),mode="SINGLE").allocate(members,me),committed=true)
        assertTrue(tr.applyPlan(tr.previewPlan(x,x.plan.price(c,c.target))))
        return c
    }
    private suspend fun link(id:String,lines:List<MatchLine>,release:Set<String> = emptySet()):PaymentReview{
        val t=state().trip
        return tr.previewPayment(b,"E:"+id,PaymentRequest(t.tripUuid,a,t.revision,lines,release=release))
    }
    @Test fun remainingSharesAndConvertedRefundFollowTheOriginalPayment()=runBlocking<Unit>{
        val pal=tr.details(b,a)!!.members.single{it.friendId==friend}.id
        val x=state()
        val quote=Quote(TravelPrice(40000,"JPY")).allocate(listOf(me,pal),me,shares=mapOf(me to 30000L,pal to 10000L))
        val c=Cost("manual:onsen","温泉",quote,committed=true)
        assertTrue(tr.applyPlan(tr.previewPlan(x,x.plan.price(c,c.target))))
        val id=c.quote.portions.single().id
        suspend fun pay(n:Long){
            val t=state().trip
            val request=PaymentRequest(t.tripUuid,a,t.revision,listOf(MatchLine(id,n,n)),followShares=true)
            val review=r.previewEntry(b,draft(n).copy(travelPayment=request))
            assertNotNull(r.commitEntryReview(b,review))
        }
        pay(10001)
        assertEquals(7501L,total("MINE").spent)
        assertEquals(22499L,total("MINE").due)
        pay(29999)
        assertEquals(30000L,total("MINE").spent)
        assertEquals(10000L,snapshot().friendBalances(a).single().difference)
        val foreign=Cost("manual:thb","THB",Quote(TravelPrice(100000,"THB"),rate=RateQuote("JPY","4","2027-02-01"))
            .allocate(listOf(me),me),committed=true)
        val y=state()
        assertTrue(tr.applyPlan(tr.previewPlan(y,y.plan.price(foreign,foreign.target))))
        val e=r.saveEntry(b,draft(4000))
        tr.commitPayment(link(e,listOf(MatchLine(foreign.quote.portions.single().id,4000,100000))))
        r.saveRefund(b,RefundInput(e,yen(3000),account,yen(3000),yen(3000),today,true))
        val balance=snapshot().orderBalance(a,foreign.copy(cancelled=true),state().accounts,25000)
        assertEquals(75000L,balance.refunded)
        assertEquals(0L,balance.dueBack)
    }

    @Test fun claimedGuestKeepsDepositAndUsesOnlyNewSharesForFormalBalances()=runBlocking<Unit>{
        val initial=tr.details(b,a)!!.settings()
        assertTrue(tr.commit(tr.preview(b,a,TripAction.SAVE,initial.copy(guests=2))))
        val guests=tr.details(b,a)!!.members.filter{it.kind=="GUEST"}
        val guest=guests.last()
        val later=r.saveFriend(b,"山田")
        val equal=project(40000,"民宿",listOf(me,guest.id))
        val stay=Cost("manual:inn","旅館",Quote(TravelPrice(40000,"JPY")).allocate(listOf(me,guest.id),me,
            shares=mapOf(me to 30000L,guest.id to 10000L)),committed=true)
        val x=state()
        assertTrue(tr.applyPlan(tr.previewPlan(x,x.plan.price(stay,stay.target))))
        suspend fun pay(c:Cost,n:Long):String{
            val t=state().trip
            val request=PaymentRequest(t.tripUuid,a,t.revision,listOf(MatchLine(c.quote.portions.single().id,n,n)),followShares=true)
            val review=r.previewEntry(b,draft(n).copy(travelPayment=request))
            val e=requireNotNull(r.commitEntryReview(b,review))
            assertEquals(review.paymentReview!!.links.single().originals(),state().accounts.assigned("E:"+e).single().originals())
            return e
        }
        val deposit=pay(equal,16000)
        pay(stay,16000)
        val before=state().accounts
        val guestKey=guest.party()
        assertEquals(mapOf("ME" to 8000L,guestKey to 8000L),before.assigned("E:"+deposit).single().originals())
        assertEquals(mapOf("ME" to 12000L,guestKey to 4000L),before.links.single{it.costId==stay.id}.originals())
        val settings=tr.details(b,a)!!.settings().copy(guests=1,friends=listOf(friend,later),claims=mapOf(guest.id to later))
        assertTrue(runCatching{tr.preview(b,a,TripAction.SAVE,settings.copy(claims=mapOf(guest.id to friend)))}.isFailure)
        assertTrue(tr.commit(tr.preview(b,a,TripAction.SAVE,settings)))
        val members=tr.details(b,a)!!.members
        val member=members.single{it.friendId==later}
        assertEquals(guest.id,member.id)
        assertEquals(before,state().accounts)
        val s=snapshot()
        assertEquals(12000L,s.memberPayments(member,s.paymentSources(a)).share)
        assertEquals(0L,s.memberPayments(guests.first(),s.paymentSources(a)).share)
        assertEquals(0L,s.friendBalances(a).sumOf{it.difference})
        assertEquals(30000L,total("MINE").due)
        assertEquals(48000L,total("PAID").due)
        assertEquals(48000L,total("GROUP").due)
        val part=stay.quote.portions.single()
        val shares=before.plannedShares(part,members,24000)
        assertEquals(mapOf("ME" to 18000L,later to 6000L),shares)
        val byFriend=ShareInput(later,shares.keys.toList(),yen(24000),yen(24000),"旅館",today,
            TreatSplitMode.AMOUNTS,shares.mapValues{it.value.toString()},followShares=true)
        val preview=tr.previewSharing(state().trip,byFriend,part.id)
        assertEquals(shares,preview.impacts.single().changes.single().after!!.parts)
        tr.commitSharing(preview)
        assertEquals(-18000L,snapshot().friendBalances(a).single{it.friend.id==later}.difference)
        val rest=pay(equal,24000)
        assertEquals(mapOf("ME" to 12000L,later to 12000L),state().accounts.assigned("E:"+rest).single().originals())
        val after=snapshot()
        assertEquals(-6000L,after.friendBalances(a).single{it.friend.id==later}.difference)
        assertEquals(30000L,after.memberPayments(member,after.paymentSources(a)).share)
        assertEquals(listOf(50000L,56000L,80000L),listOf(total("MINE").spent,total().spent,total("GROUP").spent))
        assertTrue(before.links.all{it in state().accounts.links})
        assertTrue(after.parts(after.sharedPayments.single{it.eventId==deposit}).single{it.party==guestKey}.friendId==null)
    }

    @Test fun cashDaysKeepOriginalSlicesAndRefundLocation()=runBlocking<Unit>{
        val paid="2027-01-15"
        val returned="2027-03-04"
        val city=Cities.catalog(b)[1]
        val places=listOf("宿","食堂").mapIndexed{i,name->
            tr.savePlace(b,null,PlaceFields(name,latE7=431950000+i*10000,lngE7=1410050000),Preference(),Tags(),city,addTo=a)
        }
        val nodes=places.mapIndexed{i,v->Stop(date=today,title=listOf("宿","食堂")[i],place=v.id,revision=v.currentRevisionId)}
        val pal=tr.details(b,a)!!.members.single{it.friendId==friend}.id
        val lodging=Cost(nodes[0].id,"宿",Quote(TravelPrice(12000,"JPY")).allocate(listOf(me,pal),me,
            shares=mapOf(me to 8000L,pal to 4000L)),committed=true,dates=listOf(today,"2027-02-09"))
        val food=Cost(nodes[1].id,"食堂",Quote(TravelPrice(6000,"JPY")).allocate(listOf(me),me),committed=true)
        val base=state()
        assertTrue(tr.applyPlan(tr.previewPlan(base,base.plan.copy(nodes=nodes,costs=listOf(lodging,food)))))
        val trip=state().trip
        val part=lodging.quote.portions.single().id
        val payment=PaymentRequest(trip.tripUuid,a,trip.revision,listOf(MatchLine(part,12000,12000),
            MatchLine(food.quote.portions.single().id,6000,6000)),followShares=true)
        val event=r.commitEntryReview(b,r.previewEntry(b,draft(19000).copy(date=paid,travelPayment=payment)))!!
        r.saveRefund(b,RefundInput(event,yen(3000),account,yen(3000),yen(3000),"2027-03-03",true,
            settlementDate=returned,choice=RefundChoice("ASSIGNED",mapOf("ME" to "2000",friend to "1000"),target=part)))
        tr.savePlace(b,places[0],PlaceFields("新址",latE7=440000000,lngE7=1411000000),Preference(),Tags(),city)
        val accounts=state().accounts
        // Even with a captured position, a remainder of a split bill isn't another purchase there.
        val s=snapshot().copy(eventPlaces=listOf(EventPlaceEntity(b,event,43.3,141.2,10.0)))
        for(mode in listOf("MINE","PAID","GROUP")){
            val mine=mode=="MINE"
            val points=s.cashPoints(a,accounts,mode)
            val byDate=points.groupBy{it.paymentDate}.mapValues{it.value.sumOf{p->p.base}}
            assertEquals(mapOf(paid to (if(mine)15000L else 19000L),returned to (if(mine)-2000L else -3000L)),byDate)
            assertEquals(s.cashPoints(a,accounts,mode,byPlace=false).groupBy{it.paymentDate}.mapValues{it.value.sumOf{p->p.base}},byDate)
            assertEquals(total(mode).spent,points.sumOf{it.base})
            assertTrue(points.all{it.key=="E:"+event && it.eventId==event && it.date==it.paymentDate})
            val hotel=points.filter{it.costId==lodging.id}
            assertEquals(if(mine)8000L else 12000L,hotel.single{it.date==paid}.base)
            assertEquals(byDate[returned],hotel.single{it.date==returned}.base)
            assertTrue(hotel.all{it.placeRevisionId==places.first().currentRevisionId && it.latitude==43.195})
            assertEquals(6000L,points.single{it.placeRevisionId==places.last().currentRevisionId}.base)
            assertEquals(1000L,points.single{it.latitude==null && it.placeRevisionId==null}.base)
        }
        val x=state()
        val members=tr.details(b,a)!!.members
        fun BookSnapshot.usage(data:TripAccounts)=travelTotals(x.trip,x.plan,data,members,"PAID").points.filter{it.kind=="ACTUAL"}
        assertNull(s.usage(accounts).single{it.costId==null}.latitude)
        fun BookSnapshot.bothDates():List<CostPoint>{
            val use=usage(TripAccounts())
            val cash=cashPoints(a,TripAccounts(),"PAID")
            assertEquals(1,use.size)
            assertEquals(2,cash.size)
            return use+cash
        }
        assertTrue(s.bothDates().all{it.latitude==43.3 && it.longitude==141.2})
        val branch=MerchantLocationEntity(b,"branch","merchant","支店",43.1,141.1)
        val linked=s.copy(eventMerchants=listOf(EventMerchantEntity(b,event,"merchant")),merchantLocations=listOf(branch),
            placeMerchants=listOf(PlaceMerchant(b,places.last().id,"merchant",branch.id,confirmedAt=1)))
        assertTrue(linked.bothDates().all{it.latitude==43.1 && it.branchPlaceId==places.last().id})
        assertTrue(linked.copy(merchantLocations=listOf(branch,branch.copy(id="other"))).bothDates().all{it.latitude==43.3})
        assertTrue(linked.copy(placeMerchants=emptyList(),eventPlaces=emptyList()).bothDates().all{it.latitude==null})
        val old=places.last()
        val merged=linked.copy(placeAliases=mapOf(old.id to "root"),placeMerchants=listOf(linked.placeMerchants.single().copy(placeId="root")))
        fun BookSnapshot.foodPin(data:TripAccounts)=cashPoints(a,data,"PAID").single{it.costId==food.id}
        assertEquals(43.196,merged.foodPin(accounts).latitude)
        val revision=accounts.places.getValue(old.currentRevisionId)
        val missing=accounts.copy(places=accounts.places+(revision.id to revision.copy(fields=PlaceFields("食堂"))))
        assertEquals("root",merged.foodPin(missing).branchPlaceId)
        val ambiguous=merged.copy(merchantLocations=listOf(branch,branch.copy(id="other")))
        assertNull(ambiguous.foodPin(missing).branchPlaceId)
        assertEquals(43.3,ambiguous.foodPin(missing).latitude)
    }

    @Test fun combinedPlanKeepsIndividualSharesAndRemainder()=runBlocking<Unit>{
        val pal=tr.details(b,a)!!.members.single{it.friendId==friend}.id
        val place=tr.savePlace(b,null,PlaceFields("温泉",latE7=430600000,lngE7=1413500000),Preference(),Tags(),Cities.catalog(b)[1],addTo=a)
        val x=state()
        val order=Order(title="宿",type="STAY",state="BOOKED",place=place.id,people=listOf(me,pal),
            stay=Stay(Stamp(today,"15:00","Asia/Tokyo"),Stamp("2027-02-10","10:00","Asia/Tokyo")))
        val hotel=Cost(order.id,order.title,Quote(TravelPrice(40000,"JPY")).allocate(listOf(me,pal),me,
            shares=mapOf(me to 30000L,pal to 10000L)),committed=true,dates=order.stay!!.nights)
        val snack=Cost("manual:snack","茶",Quote(TravelPrice(2000,"JPY")).allocate(listOf(me),me),committed=true)
        assertTrue(tr.applyPlan(tr.previewPlan(x,x.plan.reserve(order,1).copy(costs=listOf(hotel,snack)),"ORDER",external=true)))
        val part=hotel.quote.portions.single()
        val lines=listOf(MatchLine(part.id,16000,16000),MatchLine(snack.quote.portions.single().id,2000,2000))
        suspend fun pay(n:Long,items:List<MatchLine>):String{
            val t=state().trip
            val request=PaymentRequest(t.tripUuid,a,t.revision,items,followShares=true)
            return requireNotNull(r.commitEntryReview(b,r.previewEntry(b,draft(n).copy(travelPayment=request))))
        }
        val e=pay(19000,lines)
        suspend fun verify(){
            val rows=state().accounts.assigned("E:"+e)
            assertTrue(rows.all{it.allocation=="PLAN"})
            assertEquals(mapOf("ME" to 12000L,friend to 4000L),rows.single{it.costId==hotel.id}.originals())
            assertEquals(mapOf("ME" to 2000L),rows.single{it.costId==snack.id}.originals())
            assertEquals(mapOf("ME" to 18000L,friend to 6000L),state().accounts.plannedShares(part,tr.details(b,a)!!.members,24000))
        }
        verify()
        val s=snapshot()
        val edit=r.previewEntry(b,s.editingEntryDraft(s.eventById.getValue(e)).copy(note="只改备注"))
        assertTrue(edit.travelImpacts.single().changes.isEmpty())
        assertNotNull(r.commitEntryReview(b,edit))
        verify()
        val refund=RefundInput(e,yen(2000),account,yen(2000),yen(2000),today,true,
            choice=RefundChoice("AUTO",target=snack.quote.portions.single().id))
        val error=runCatching{r.saveRefund(b,refund)}.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("指定金额"))
        val over=refund.copy(originalAmount=yen(2100),accountAmount=yen(2100),baseAmount=yen(2100))
        assertTrue(runCatching{r.saveRefund(b,over)}.exceptionOrNull()?.message.orEmpty().contains("调整退款金额"))
        assertTrue(snapshot().confirmedRefunds[e].isNullOrEmpty())
        val match=link(e,lines.reversed())
        assertEquals(1000L,match.unused)
        assertTrue(match.changes.all{it.before==it.after})
        tr.commitPayment(match)
        verify()
        val fixed=project(1000,"车费")
        r.saveRecurrence(b,RecurrenceInput("车费",account,category,yen(1000),null,false,RecurrenceFrequency.MONTHLY,today,activityId=a))
        r.ensureOccurrences(b,today.take(7))
        val occurrence=snapshot().pendingOccurrences().single{it.scheduledDate==today}
        tr.connectFunds(state().trip,fixed.quote.portions.single().id,null,occurrence.id)
        val append=r.previewOccurrenceLink(b,occurrence.id,e)
        assertEquals(0L,append.payment!!.unused)
        assertTrue(r.commitOccurrenceLink(append))
        val more=state().accounts.assigned("E:"+e)
        assertEquals(mapOf("ME" to 1000L),more.single{it.costId==fixed.id}.originals())
        assertEquals(mapOf("ME" to 12000L,friend to 4000L),more.single{it.costId==hotel.id}.originals())
        pay(24000,listOf(MatchLine(part.id,24000,24000)))
        assertEquals(10000L,snapshot().friendBalances(a).single().difference)
        r.saveRefund(b,RefundInput(e,yen(1000),account,yen(1000),yen(1000),today,true,
            choice=RefundChoice("ASSIGNED",mapOf("ME" to "1000",friend to "0"),target=part.id)))
        assertEquals(10000L,snapshot().friendBalances(a).single().difference)
        for(mode in listOf("MINE","PAID","GROUP")){
            val t=total(mode)
            val n=if(mode=="MINE")29000L else 39000L
            assertEquals(n+3000L,t.spent)
            val points=t.points.filter{it.costId==hotel.id&&it.kind=="ACTUAL"}
            assertEquals(n,points.sumOf{it.base})
            assertTrue(points.all{it.placeRevisionId==place.currentRevisionId&&it.latitude==43.06&&it.longitude==141.35})
            assertEquals(listOf(n/2,n/2),points.groupBy{it.date}.values.map{rows->rows.sumOf{it.base}})
        }
        r.saveRefund(b,refund.copy(choice=RefundChoice("ASSIGNED",mapOf("ME" to "2000"),target=snack.quote.portions.single().id)))
        assertEquals(30000L,total("MINE").spent)
        assertEquals(10000L,snapshot().friendBalances(a).single().difference)
    }

    @Test fun correctedSharesRequireConsentAndWithdrawalKeepsRealMoney()=runBlocking<Unit>{
        val pal=tr.details(b,a)!!.members.single{it.friendId==friend}.id
        val c=project(9000,"礼品",listOf(pal))
        val v=c.quote.portions.single()
        val t=state().trip
        val req=PaymentRequest(t.tripUuid,a,t.revision,listOf(MatchLine(v.id,9000,9000)),followShares=true)
        val e=requireNotNull(r.commitEntryReview(b,r.previewEntry(b,draft(9000).copy(travelPayment=req))))
        val s=snapshot()
        val revised=s.editingEntryDraft(s.eventById.getValue(e)).copy(amount="8400",baseAmount="",accountAmount="")
        assertTrue(runCatching{r.previewEntry(b,revised)}.exceptionOrNull()?.message.orEmpty().contains("按原比例"))
        val review=r.previewEntry(b,revised.copy(redistributeTo=8400))
        assertEquals(mapOf(friend to 8400L),review.travelImpacts.single().changes.single().after!!.parts)
        assertNotNull(r.commitEntryReview(b,review))
        assertEquals(600L,total().due)
        assertEquals(8400L,snapshot().friendBalances(a).single().difference)
        val unshare=r.previewUnshare(snapshot(),e)
        assertEquals(mapOf(friend to 8400L),unshare.impacts.single().changes.single().before!!.parts)
        assertEquals(mapOf("ME" to 8400L),unshare.impacts.single().changes.single().after!!.parts)
        assertEquals(8400L,snapshot().friendBalances(a).single().difference)
        val x=state()
        val order=Cost("manual:claim","宿",Quote(TravelPrice(35000,"JPY")).allocate(listOf(me),me,paid=30000,paidDate=today),committed=true)
        assertTrue(tr.applyPlan(tr.previewPlan(x,x.plan.price(order,order.target))))
        val part=order.quote.portions.single()
        val reserve=r.previewReserve(b,ReserveInput(a,"宿",today,yen(5000)))
        assertTrue(r.commitReserve(reserve))
        tr.connectFunds(state().trip,part.id,reserve.reserve.id,null)
        val real=r.saveEntry(b,draft(10000))
        tr.commitPayment(link(real,listOf(MatchLine(part.id,10000,10000))))
        val wrong=r.saveEntry(b,draft(20000))
        tr.commitPayment(link(wrong,listOf(MatchLine(part.id,20000,20000))))
        val stale=state()
        r.deleteEntry(b,wrong)
        assertTrue(runCatching{tr.withdrawClaim(stale,part.id)}.isFailure)
        val current=state()
        assertTrue(current.accounts.coverage(part).disputed)
        assertTrue(runCatching{current.plan.price(null,order.target)}.isFailure)
        tr.withdrawClaim(current,part.id)
        val after=state()
        val now=after.plan.costs.single{it.id==order.id}.quote.portions.single()
        assertEquals(10000L,now.declared)
        assertEquals(Coverage(10000,0,25000,false),after.accounts.coverage(now))
        assertEquals(5000L,snapshot().activityHeld(a))
        assertEquals(10000L,after.accounts.assigned("E:"+real).single().claimMinor)
        r.restoreEntry(b,wrong)
        assertEquals(Coverage(30000,0,5000,false),state().accounts.coverage(now))
    }

    @Test fun lostPaymentReopensOnlyUnclaimedDebt()=runBlocking<Unit>{
        val other=r.saveActivity(b,"別",today,today,null)
        for((i,to) in listOf(null,other,"trash").withIndex()){
            val c=project(35000,"宿$i")
            val line=MatchLine(c.quote.portions.single().id,35000,35000)
            val e=r.saveEntry(b,draft(35000))
            tr.commitPayment(link(e,listOf(line)))
            if(to=="trash")r.deleteEntry(b,e)else{
                val s=snapshot()
                assertNotNull(r.commitEntryReview(b,r.previewEntry(b,s.editingEntryDraft(s.eventById.getValue(e)).copy(activityId=to))))
            }
            val current=state()
            assertEquals(35000L,total().due)
            assertTrue(total().complete)
            if(to!="trash"){
                val revised=c.copy(quote=Quote(TravelPrice(36000,"JPY")).allocate(listOf(me),me))
                assertTrue(tr.applyPlan(tr.previewPlan(current,current.plan.price(revised,c.target))))
                assertEquals(36000L,total().due)
                val next=state()
                assertTrue(tr.applyPlan(tr.previewPlan(next,next.plan.price(null,c.target))))
            }else{
                val replacement=r.saveEntry(b,draft(35000))
                tr.commitPayment(link(replacement,listOf(line)))
                val restore=r.previewEntryLifecycle(b,e,EntryLifecycleOperation.RESTORE)
                assertTrue(restore.travelImpacts.single().after.disputed.isNotEmpty())
                assertTrue(r.commitEntryLifecycle(restore))
                val data=state().accounts
                assertEquals("REVIEW",data.payments.single{it.eventId==e}.state)
                assertEquals("VALID",data.payments.single{it.eventId==replacement}.state)
                assertEquals(0L,total().due)
            }
        }
    }

    @Test fun changedSplitPreviewsProjectsAndRequiresReviewForManualConflicts()=runBlocking<Unit>{
        val c=project(9000)
        val line=MatchLine(c.quote.portions.single().id,9000,9000)
        val e=r.saveEntry(b,draft(10000))
        tr.commitPayment(link(e,listOf(line.copy(assigned=mapOf("ME" to 9000L)))))
        val input=ShareInput("ME",listOf("ME",friend),yen(10000),yen(10000),"宿",today,TreatSplitMode.EQUAL,emptyMap(),event=e)
        val split=tr.previewSharing(state().trip,input)
        assertFalse(split.projects.single().second)
        tr.commitSharing(split)
        assertEquals("REVIEW",state().accounts.payments.single().state)
        val relink=link(e,listOf(line))
        val hotelChange=relink.changes.single{it.before?.title==c.title}
        assertEquals(mapOf("ME" to 9000L),hotelChange.before!!.parts)
        assertEquals(mapOf("ME" to 4500L,friend to 4500L),hotelChange.after!!.parts)
        tr.commitPayment(relink)
        assertEquals("AUTO",state().accounts.links.single().allocation)
        val pal=tr.details(b,a)!!.members.single{it.friendId==friend}.id
        val other=project(8000,"晚餐",listOf(me,pal))
        val byFriend=OtherTreatInput(a,friend,yen(8000),yen(8000),today,"晚餐",listOf(friend))
        val byPlan=ShareInput(friend,listOf("ME",friend),yen(8000),yen(8000),"晚餐",today,TreatSplitMode.AMOUNTS,
            mapOf("ME" to "4000",friend to "4000"),followShares=true)
        tr.commitSharing(tr.previewSharing(state().trip,byPlan,other.quote.portions.single().id))
        val key=snapshot().treats.single{it.eventId==null}.id
        assertEquals("PLAN",state().accounts.assigned("T:"+key).single().allocation)
        val review=r.previewOtherTreat(b,byFriend.copy(id=key,mode=TreatSplitMode.AMOUNTS,weights=mapOf("ME" to "5000",friend to "3000")))
        val change=review.travel.single().changes.single()
        assertEquals(4000L,change.before!!.parts["ME"])
        assertEquals(5000L,change.after!!.parts["ME"])
        assertTrue(r.commitOtherTreat(review))
        assertEquals(5000L,state().accounts.assigned("T:"+key).single().originals()["ME"])
        val edited=byPlan.copy(title="会食",weights=mapOf("ME" to "5000",friend to "3000"),
            followShares=false,treatId=key,category=category)
        tr.commitSharing(tr.previewSharing(state().trip,edited))
        assertEquals(key,snapshot().treats.single{it.eventId==null&&it.name=="会食"}.id)
        assertEquals(category,state().accounts.categories.single{it.treatId==key}.categoryId)
        assertEquals(5000L,state().accounts.assigned("T:"+key).single().originals()["ME"])
    }

    @Test fun recomputeAutomaticGridAndKeepTermsWhenRestoring()=runBlocking<Unit>{
        val c=project(40000)
        val e=r.saveEntry(b,draft(40000))
        tr.commitPayment(link(e,listOf(MatchLine(c.quote.portions.single().id,40000,40000))))
        val review=tr.previewSharing(state().trip,ShareInput("ME",listOf("ME",friend),yen(40000),yen(40000),
            "宿",today,TreatSplitMode.EQUAL,emptyMap(),event=e))
        assertTrue(review.projects.single().second)
        tr.commitSharing(review)
        assertEquals(20000L,total("MINE").spent)
        assertTrue(total().complete)
        val x=state()
        val old=c.copy(quote=Quote(TravelPrice(30000,"JPY")).allocate(listOf(me),me))
        val restore=tr.previewPlan(x,x.plan.price(old,c.target),"BEFORE_RESTORE")
        assertEquals(listOf(c.title),restore.keptTerms)
        assertTrue(tr.applyPlan(restore))
        assertEquals(40000L,state().plan.costs.single().amount!!.minor)
        val other=r.saveActivity(b,"別",today,today,null)
        val pal=r.saveFriend(b,"山田")
        r.addParticipant(b,other,pal)
        val s=snapshot()
        val move=r.previewEntry(b,s.editingEntryDraft(s.eventById.getValue(e)).copy(activityId=other,moveParties=mapOf(friend to pal)))
        assertEquals(2,move.impacts.first().friendChanges.size)
        assertNotNull(r.commitEntryReview(b,move))
        assertEquals(20000L,snapshot().friendBalances(other).single().difference)
        assertEquals(40000L,total().due)
    }

    @Test fun cancellationUsesConfirmedNetAndSoloLegacyKeepsItsProject()=runBlocking<Unit>{
        val c=project(20000)
        val e=r.saveEntry(b,draft(20000))
        tr.commitPayment(link(e,listOf(MatchLine(c.quote.portions.single().id,20000,20000))))
        suspend fun balance()=snapshot().orderBalance(a,c.copy(cancelled=true),state().accounts,3000)
        val pending=r.saveRefund(b,RefundInput(e,yen(10000),account,yen(10000),yen(10000),today,false))
        assertEquals(17000L,balance().dueBack)
        assertEquals(10000L,balance().pending)
        r.confirmSettlement(b,SettlementConfirmation(pending,snapshot().eventById.getValue(pending).revision,yen(10000),yen(10000),today))
        assertEquals(7000L,balance().dueBack)
        r.saveRefund(b,RefundInput(e,yen(7000),account,yen(7000),yen(7000),today,true))
        assertEquals(0L,balance().dueBack)
        assertEquals(3000L,balance().net)
        snapshot().refundRules.forEach{db.moneyDao().remove(it)}
        assertEquals(3000L,total().points.single{it.costId==c.id}.base)
        assertEquals(0L,balance().dueBack)
    }

    @Test fun dayOpeningReconstructsOnlyFreeSpending()=runBlocking<Unit>{
        val t=tr.details(b,a)!!.trip
        tr.updateBudget(t,snapshot(),"PAID",97000,false)
        r.saveEntry(b,draft(10000))
        val opening=state().accounts.openings.single{it.basis=="PAID"}
        assertFalse(opening.estimated)
        assertEquals(97000L,opening.freeMinor)
        assertEquals(14250L,total().today(opening))
        val c=project(35000)
        val reserve=r.previewReserve(b,ReserveInput(a,"宿",today,yen(35000)))
        assertTrue(r.commitReserve(reserve))
        val part=c.quote.portions.single().id
        tr.connectFunds(state().trip,part,reserve.reserve.id,null)
        val e=r.saveEntry(b,draft(35000))
        tr.commitPayment(link(e,listOf(MatchLine(part,35000,35000,useReserve=true))))
        assertEquals(0L,snapshot().activityHeld(a))
        db.openHelper.writableDatabase.execSQL("DELETE FROM trip_day_budget")
        val late=state().accounts.openings.single{it.basis=="PAID"}
        assertEquals(62000L,late.freeMinor)
        assertEquals(5500L,total().today(late))
        val unlink=link(e,emptyList())
        assertEquals(35000L,unlink.releasable.single().amountMinor)
        tr.commitPayment(link(e,emptyList(),setOf(reserve.reserve.id)))
        assertEquals(35000L,snapshot().activityHeld(a))
    }
}
