package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.travel.*
import org.junit.Test
import org.junit.Assert.*

class TravelPlanTest {
    private val date="2027-02-08"
    private val zone="Asia/Tokyo"
    private fun at(time:String,day:String=date,z:String=zone)=Stamp(day,time,z).confirmed()
    private val days=(8..11).map{DayPlan("2027-02-"+it.toString().padStart(2,'0'),zone=zone)}
    private fun yen(n:Long)=TravelPrice(n,"JPY")
    @Test fun transferKeepsInternalWalkAndDetectsClockReversalAcrossUnknownLeg(){
        val next=days[1].date
        val a=Stop(date=date,title="A",time="18:40",minutes=10)
        val b=Stop(date=date,title="B",minutes=5)
        val c=Stop(date=next,title="C",time="18:58",minutes=20)
        val walk=Move(a.id,b.id,minutes=8,date=date)
        val cost=Cost(walk.id,"Walk",Quote(yen(200)).allocate(listOf("me"),"me"),dates=listOf(date))
        val original=Itinerary(days,listOf(a,b,c),listOf(walk),listOf(cost))
        val selected=setOf(a.id,b.id)
        val moved=original.transfer(selected,next)
        assertEquals(walk.copy(date=next),moved.moves.single())
        assertEquals(200L,moved.total(next).total)
        assertEquals(0L,moved.total(date).total)
        assertEquals(a.id,moved.times(next).clockConflicts().single().second.stop.id)
        val pending=original.transfer(selected,next,timing=TransferTime.UNSET)
        assertNull(pending.stops(next)[1].time)
        assertEquals(10,pending.stops(next)[1].minutes)
        val swapped=original.swap(date,next)
        assertEquals(walk.copy(date=next),swapped.moves.single())
        assertEquals(200L,swapped.total(next).total)
        val service=walk.copy(departure=at("18:51"),arrival=at("18:59"))
        assertFalse(original.copy(moves=listOf(service)).transfer(selected,next).moves.single().active)
    }

    @Test fun transferRecalculatesKnownArrivalsAndIgnoresStorageOrderInReview(){
        val a=Stop(date=date,title="A",time="08:00",minutes=20)
        val b=Stop(date=date,title="B",time="09:00",minutes=10)
        val walk=Move(a.id,b.id,minutes=5,date=date)
        val plan=Itinerary(days,listOf(a,b),listOf(walk,walk.copy(id=newKey(),active=false)))
        assertTrue(plan.samePlan(plan.copy(moves=plan.moves.reversed())))
        assertFalse(plan.samePlan(plan.copy(nodes=plan.nodes.reversed())))
        val earlier=plan.transfer(setOf(b.id),date,timing=TransferTime.RECALCULATE)
        assertEquals("08:25",earlier.nodes.last().time)
    }

    @Test fun fixedLunchAndMissingLink(){
        val a=Stop(date=date,title="運河",time="09:37",minutes=60)
        val b=Stop(date=date,title="菓子",minutes=40)
        val c=Stop(date=date,title="寿司",mode="FIXED",time="12:00",minutes=50)
        val p=Itinerary(days,listOf(a,b,c),listOf(Move(a.id,b.id,minutes=6),Move(b.id,c.id,minutes=5)))
        assertEquals(32,p.times(date).issues.single{it.code==Problem.GAP}.minutes)
        val late=p.copy(nodes=listOf(a.copy(minutes=110),b,c))
        val lunch=late.times(date).rows.last()
        assertEquals("12:18",lunch.eta!!.clockAt(zone))
        assertEquals("12:00",lunch.begin!!.clockAt(zone))
        assertEquals(18,lunch.issues.single{it.code==Problem.LATE}.minutes)
        assertNull(p.copy(moves=p.moves.take(1)).times(date).rows.last().eta)
        val switched=p.restore(p.copy(nodes=listOf(a,c,b.copy(time="14:00"))),setOf(date),true)
        assertEquals(listOf(a.id,c.id,b.id),switched.nodes.map{it.id})
        assertEquals(32,late.restore(p,setOf(date),true).times(date).issues.single{it.code==Problem.GAP}.minutes)
    }
    @Test fun hotelWindowsCrossZoneAndTransfer(){
        val stay=Stay(at("15:00"),at("11:00","2027-02-11"),at("17:00"),at("15:30"),at("08:30","2027-02-11"))
        val o=Order(title="札幌",type="STAY",stay=stay,state="BOOKED")
        val p=Itinerary(days).reserve(o,0)
        assertEquals(3,stay.nights.size)
        assertEquals(6,p.nodes.size)
        assertTrue(p.times(date).issues.none{it.code==Problem.LATE})
        assertEquals("08:30",p.times(days.last().date).rows.first().begin!!.clockAt(zone))
        val d=days[1].date
        val train=Segment(mode=Vehicle.TRAIN,from="小樽",to="札幌",depart=at("14:00",d),arrive=at("14:33",d))
        val ride=p.reserve(Order(title="JR",type="TRANSPORT",segments=listOf(train)),0)
        val stops=ride.stops(d)
        val result=ride.withMove(Move(stops[1].id,stops[2].id,minutes=8)).times(d)
        assertEquals("14:41",result.rows.last().begin!!.clockAt(zone))
        assertEquals(41,result.ride)
        for((time,z) in listOf("06:00" to zone,"04:00" to "Asia/Bangkok")){
            val night=train.copy(mode=Vehicle.NIGHT,depart=at("23:30"),arrive=at(time,d,z))
            val q=Itinerary(days,defaultStart="08:30").reserve(Order(title="夜",type="TRANSPORT",segments=listOf(night)),0)
            assertEquals(390,q.times(date).ride)
            assertEquals(0,q.times(d).ride)
            assertFalse(q.times(d).issues.any{it.code==Problem.LATE})
        }
    }
    @Test fun newBagStopsNeedOneRecordedAreaForThatBooking(){
        val stay=Stay(at("15:00"),at("10:00",days[2].date))
        val hotel=Order(title="宿",type="STAY",place="hotel",revision="v1",stay=stay)
        val booked=Itinerary(days).reserve(hotel,0)
        val updated=hotel.copy(stay=stay.copy(drop=at("11:00"),pickup=at("14:00",days[2].date)))
        fun bags(order:Order=updated,checkout:String="小樽"):List<String>{
            val saved=booked.copy(nodes=booked.nodes.map{n->n.copy(area=when{
                n.system->"札幌"
                n.kind=="STAY_OUT"->checkout
                else->"小樽"
            })})
            return saved.reserve(order,1).nodes.filter{it.kind=="BAG"}.map{it.area}
        }
        assertEquals(listOf("小樽","小樽"),bags())
        assertEquals(listOf("",""),bags(checkout="札幌"))
        assertEquals(listOf("",""),bags(updated.copy(revision="v2")))
        assertEquals(listOf("",""),bags(updated.copy(place="other",revision="v3")))
    }

    @Test fun overnightOrderKeepsAreasOnlyForUnchangedEndpoints(){
        val train=Segment(mode=Vehicle.NIGHT,from="A",to="B",depart=at("23:30"),arrive=at("06:00",days[1].date),
            origin="a",originRev="a1",destination="b",destinationRev="b1")
        val order=Order(title="夜行",type="TRANSPORT",state="BOOKED",segments=listOf(train))
        val initial=Itinerary(days).reserve(order,0)
        val saved=initial.copy(nodes=initial.nodes.map{it.copy(area=if(it.place=="a")"出発地" else "到着地")})
        fun areas(leg:Segment)=saved.reserve(order.copy(note="窓側",segments=listOf(leg)),1).nodes.map{it.area}
        assertEquals(listOf("出発地","到着地"),areas(train))
        assertEquals(listOf("","到着地"),areas(train.copy(originRev="a2")))
        assertEquals(listOf("出発地",""),areas(train.copy(destination="c",destinationRev=null)))
    }

    @Test fun importedBusKeepsPayerAndTermsWhenOnlyItsTimingChanges(){
        val a=Stop(date=date,title="A")
        val b=Stop(date=date,title="B")
        val bus=Move(a.id,b.id,mode="BUS",minutes=75,fares=mapOf("CASH" to yen(680)),selected="CASH")
        // Copied and cloud-created costs have a payer in their portions even with UNKNOWN mode.
        val q=Quote(yen(680)).allocate(listOf("me","guest"),"me",shares=mapOf("me" to 500L,"guest" to 180L))
        val cost=Cost(bus.id,"A → B",q,dates=listOf(date),related=listOf(b.id),committed=true)
        val p=Itinerary(days,listOf(a,b),costs=listOf(cost),basis="PAID").withMove(bus)
        assertEquals("me",q.payerChoice)
        val edited=p.editMove(bus.copy(buffer=5),updatePrice=false){error("Timing cannot reprice the bus")}
        assertSame(cost,edited.costs.single())
        assertEquals(680L,edited.departureEstimate("me"))
        val revised=edited.editMove(bus,updatePrice=true){cost.copy(category="transport",committed=false,dates=emptyList(),related=emptyList())}
        assertEquals(cost.copy(category="transport"),revised.costs.single())
    }

    @Test fun declarationsSharesAndPass(){
        val q=Quote(yen(45000)).allocate(listOf("a","b"),"a",10000,10000)
        val cost=Cost("order","hotel",q,committed=true)
        assertEquals(CostSummary(0,35000,10000,0,0),listOf(cost).summary("JPY"))
        val each=Quote(yen(5000),2,true,mode="EACH").allocate(listOf("a","b"),null)
        assertEquals("EACH",each.payerChoice)
        assertEquals(listOf(5000L,5000L),each.portions.map{it.minor})
        val pass=Ticket(name="Pass",type="PASS",uses=listOf(UsePass("a","me",yen(2200),yen(400),1),
            UsePass("b","me",yen(3000),null,1),UsePass("c","me",yen(2000),null)))
        assertEquals(-1200L,pass.saving(yen(6000),false)!!.minor)
        assertEquals(800L,pass.saving(yen(6000),true)!!.minor)
    }

    @Test fun fixedConnectionKeepsWaitingAndRestoresManualAlternative(){
        val a=Stop(date=date,title="運河",time="09:37",minutes=60)
        val b=Stop(date=date,title="カフェ",minutes=40)
        val walk=Move(a.id,b.id,minutes=6)
        val base=Itinerary(days,listOf(a,b)).withMove(walk)
        val seg=Segment(mode=Vehicle.TRAIN,from=a.title,to=b.title,depart=at("10:58"),arrive=at("11:05"),replaces=walk.id)
        val order=Order(title="JR",type="TRANSPORT",state="BOOKED",segments=listOf(seg),people=listOf("me"))
        val price=Cost(order.id,"JR",Quote(yen(980)).allocate(listOf("me"),"me"),committed=true,dates=listOf(date))
        val plan=base.reserve(order,0).price(price,order.id)
        assertEquals(21,plan.times(date).rows.last().wait)
        assertEquals(7,plan.times(date).ride)
        assertEquals(980L,plan.total().due)
        val cancelled=plan.reserve(order.copy(state="CANCELLED"),1)
        assertEquals("10:43",cancelled.times(date).rows.last().begin!!.clockAt(zone))
        assertEquals(0L,cancelled.total().due)
        val hotel=Cost("hotel","THB",Quote(QuoteCurrency.THB.parse("1240.50")).allocate(listOf("me"),"me"))
        assertEquals(1,listOf(hotel).summary("JPY").missingRate)
        assertEquals(4962L,hotel.copy(quote=hotel.quote.copy(rate=RateQuote("JPY","4",date))).baseAmount("JPY"))
    }

    @Test fun reservedPlaceAndUnknownDuration(){
        val a=Stop(date=date,title="運河",time="09:37",minutes=60)
        val b=Stop(date=date,title="LeTAO",minutes=40,note="双层芝士",area="小樽",buffer=5,opens="09:00-18:00",closed="水・木",lastEntry="17:30")
        val c=Stop(date=date,title="八音盒堂",minutes=40)
        val price=Cost(b.id,b.title,Quote(yen(2000)).allocate(listOf("m"),"m"))
        val plan=Itinerary(days,listOf(a,b,c),costs=listOf(price)).withMove(Move(a.id,b.id,minutes=6)).withMove(Move(b.id,c.id,minutes=5))
        val o=Order(title="予約",type="ENTRY",linkedNode=b.id,start=at("11:00"))
        val linked=plan.reserve(o,0)
        assertEquals(plan.nodes.map{it.id},linked.nodes.map{it.id})
        assertEquals(plan.moves,linked.moves)
        assertEquals(2000L,linked.total().total)
        assertEquals("11:40",linked.times(date).rows[1].finish!!.clockAt(zone))
        assertEquals(b.note,linked.nodes[1].note)
        assertEquals(b.area,linked.reserve(o.copy(note="予約済み"),1).nodes[1].area)
        assertEquals(plan.nodes,linked.reserve(o.copy(state="CANCELLED"),1).nodes)
        val meal=o.copy(linkedNode=null,start=at("12:00"),type="MEAL",state="BOOKED")
        val p=Itinerary(days,listOf(c)).reserve(meal,0,c.id)
        val unknown=p.withMove(Move(p.nodes.first().id,c.id,minutes=5))
        assertNull(unknown.times(date).rows.last().eta)
        assertTrue(unknown.times(date).issues.any{it.code==Problem.UNKNOWN_STOP})
        assertEquals("12:50",unknown.reserve(meal.copy(end=at("12:45")),1).times(date).rows.last().eta!!.clockAt(zone))
        val cancelled=unknown.reserve(meal.copy(state="CANCELLED"),1)
        assertEquals(cancelled.nodes,cancelled.restore(unknown,setOf(date),true).nodes)
        val moved=plan.transfer(setOf(b.id),days[1].date).withMove(Move(a.id,c.id,minutes=9))
        assertFalse(moved.times(date).issues.any{it.code==Problem.DETACHED})
    }

    @Test fun serviceIdentityAndCalendar(){
        val leg=Segment(mode=Vehicle.TRAIN,from="札幌",to="小樽",origin="p",originRev="v",depart=at("08:52"),arrive=at("09:25"))
        val train=Order(title="JR",type="TRANSPORT",segments=listOf(leg),state="BOOKED")
        val ticket=Ticket(name="切符",type="QR",order=train.id,segments=listOf(leg.id))
        val plan=Itinerary(days,listOf(Stop(date=date,title="運河",minutes=60,time="09:37")),tickets=listOf(ticket)).reserve(train,0)
        assertEquals(train.id,plan.nodes.first().order)
        fun edited(s:Segment)=plan.reserve(train.copy(note="窓側",segments=listOf(s)),1).tickets.single().state
        assertEquals("VALID",edited(leg.copy(details=mapOf("platform" to "2"))))
        assertEquals("CANDIDATE",edited(leg.copy(depart=at("09:00"))))
        val d=days[2].date
        fun has(code:Problem,closed:String,hours:String="09:00-18:00",time:String="10:00")=
            Itinerary(days,listOf(Stop(date=d,title="店",time=time,minutes=20,opens=hours,closed=closed)))
                .times(d).issues.any{it.code==code}
        for(cl in listOf("周三","水曜日","水・木","毎週水","周二、三","火〜木","2/10"))assertTrue(cl,has(Problem.CLOSED,cl))
        for(cl in listOf("不定休","祝日"))assertTrue(has(Problem.HOURS,cl))
        assertTrue(has(Problem.CLOSED,"","平日 10:00-18:00 土日 09:00-20:00","19:00"))
        assertFalse(has(Problem.EARLY,"","18:00-02:00","00:30"))
    }

    @Test fun passCoveragePerPassengerAndDeparture(){
        val people=listOf("me","friend")
        val s=Segment(mode=Vehicle.TRAIN,from="A",to="B",depart=at("12:00"),arrive=at("12:30"))
        val train=Order(title="JR",type="TRANSPORT",segments=listOf(s),people=people,count=2)
        val fare=Cost(train.id,"JR",Quote(yen(1000),2,true).allocate(people,null),related=listOf(s.id))
        val pass=Ticket(name="P",type="PASS",people=people,segments=listOf(s.id),start=at("00:01"),end=at("23:59"),
            uses=people.map{UsePass(s.id,it,yen(1000),null)})
        val price=Cost(pass.id,"P",Quote(yen(600)).allocate(people,"me"),committed=true)
        fun plan(ticket:Ticket)=Itinerary(days,orders=listOf(train),tickets=listOf(ticket),costs=listOf(fare,price.copy(committed=ticket.state!="CANDIDATE")))
        val one=pass.copy(uses=pass.uses.take(1))
        assertEquals(1600L,plan(one).total(date).total)
        assertEquals(600L,plan(pass).total().total)
        assertEquals(2600L,plan(pass.copy(end=at("11:59"))).total().total)
        assertEquals(2000L,plan(pass.copy(state="CANDIDATE")).total().total)
        val used=one.copy(uses=listOf(one.uses.single().copy(extra=yen(100),usedAt=1)))
        assertEquals(1700L,plan(used).total().total)
        assertEquals(300L,plan(used).saving(used,false)!!.minor)
        assertEquals(2600L,plan(pass).copy(costs=listOf(fare.copy(committed=true),price)).total().due)
    }

    @Test fun scopedThreeWayMerge(){
        val a=Stop(date=date,title="A",time="09:00",minutes=30)
        val b=Stop(date=date,title="B",time="11:00",minutes=30)
        val c=Stop(date=date,title="C",time="15:00",minutes=30)
        val edge=Move(a.id,b.id,minutes=10)
        val q=Cost(b.id,"B",Quote(yen(1200)).allocate(listOf("me"),"me"))
        val base=Itinerary(days,listOf(a,b,c),costs=listOf(q)).withMove(edge)
        val local=base.copy(days=days.map{it.copy(note="local")},nodes=listOf(a,b.copy(note="here"),c),
            moves=base.moves.map{it.copy(minutes=30)})
        val incoming=base.copy(days=days.map{it.copy(title="rain")},nodes=listOf(a,b.copy(title="museum"),c.copy(title="other")),
            costs=listOf(q.copy(quote=Quote(yen(1500)).allocate(listOf("me"),"me"))))
        val merged=local.mergeBranch(base,incoming,setOf(date))
        assertTrue(merged.conflicts.isEmpty())
        assertEquals("museum",merged.plan.nodes[1].title)
        assertEquals("here",merged.plan.nodes[1].note)
        assertEquals("rain",merged.plan.day(date).title)
        assertEquals("local",merged.plan.day(date).note)
        assertEquals(30,merged.plan.moves.single().minutes)
        assertEquals(1500L,merged.plan.total().total)
        val scoped=local.mergeBranch(base,incoming.copy(window=listOf(a.id,b.id)),setOf(date)).plan
        assertEquals("C",scoped.nodes.last().title)
        assertEquals(local.days,scoped.days)
        val contested=local.copy(costs=listOf(q.copy(quote=Quote(yen(1000)).allocate(listOf("me"),"me"))))
        val conflict=contested.mergeBranch(base,incoming.copy(moves=base.moves.map{it.copy(minutes=45)}),setOf(date))
        assertEquals(setOf("move","price"),conflict.conflicts.map{it.field}.toSet())
    }
    @Test fun changedNeighboursDoNotForceAnObsoleteSlot(){
        val park=Stop(date=date,title="公園",time="10:00",minutes=30)
        val meal=Stop(date=date,title="昼食",time="12:00",minutes=30)
        val ramen=meal.copy(id=newKey(),title="ラーメン")
        val museum=Stop(date=date,title="美術館",time="15:00",minutes=30)
        val shop=Stop(date=date,title="市場",minutes=30)
        fun project(current:List<Stop>,saved:List<Stop>):List<Stop>{
            val p=Itinerary(days,current)
            val q=Itinerary(days,saved,window=listOf(park.id,museum.id))
            return p.mergeBranch(p,q,setOf(date),exactWindow=true).plan.nodes
        }
        assertEquals(listOf(ramen,museum),project(listOf(park,ramen),listOf(meal,museum)))
        assertEquals(listOf(shop,meal,museum),project(listOf(shop,meal,park),listOf(meal,museum,shop)))
        assertEquals(listOf(museum,meal),project(listOf(meal,park),listOf(museum,meal)))
        val sweet=shop.copy(id=newKey(),title="甘味")
        val paired=Itinerary(days,listOf(meal,museum,sweet,shop),window=listOf(park.id,museum.id,sweet.id))
        val dragged=Itinerary(days,listOf(shop,meal,park))
        assertEquals(listOf(shop,meal,museum,sweet),dragged.mergeBranch(dragged,paired,setOf(date),exactWindow=true).plan.nodes)
        val tomorrow=dragged.transfer(setOf(park.id),days[1].date)
        val switch=tomorrow.mergeBranch(dragged,paired,setOf(date),bring=true,exactWindow=true)
        assertTrue(switch.conflicts.isEmpty())
        assertEquals(park.id,switch.plan.stops(days[1].date).single().id)
        val earlier=park.copy(id=newKey(),time="09:00")
        val manual=shop.copy(time="20:00")
        val later=park.copy(time="15:00")
        assertEquals(listOf(manual,earlier,ramen,later),
            project(listOf(manual,earlier,park,ramen),listOf(earlier,meal,later)))
    }

    @Test fun replacementAndIndependentRoutes(){
        val a=Stop(date=date,title="公園",time="09:00",minutes=30)
        val b=Stop(date=date,title="店",minutes=30)
        val c=Stop(date=date,title="寿司",time="14:00",minutes=30)
        val museum=a.copy(id=newKey(),title="美術館")
        val base=Itinerary(days,listOf(a,b,c))
        val am=base.copy(nodes=listOf(museum,b,c),window=listOf(museum.id,b.id))
        assertEquals(listOf(museum,b,c),base.mergeBranch(base,am,setOf(date)).plan.nodes)
        assertEquals(setOf(a.id,b.id),base.halfDay(setOf(date),"AM"))
        val local=base.withMove(Move(a.id,b.id,minutes=30))
        val other=base.withMove(Move(a.id,b.id,minutes=10))
        val conflict=local.mergeBranch(base,other,setOf(date)).conflicts.single()
        for(choose in listOf(true,false)){
            val result=local.mergeBranch(base,other,setOf(date),choices=mapOf(conflict.id to choose))
            assertEquals(if(choose)10 else 30,result.plan.moves.single{it.active}.minutes)
        }
        val reservation=Order(title="予約",type="MEAL",state="BOOKED",people=listOf("x","y"),start=at("12:00"),end=at("12:45"))
        assertFalse(reservation.changesService(reservation.copy(people=reservation.people.reversed())))
        assertTrue(reservation.changesService(reservation.copy(people=listOf("x","z"))))
        val before=base.reserve(reservation,0,c.id)
        val slot=before.nodes.single{it.order==reservation.id}.id
        val next=before.reserve(reservation.copy(state="CANCELLED"),1).transfer(setOf(slot),days[1].date)
        assertEquals(days[1].date,next.restore(before,setOf(date),false).nodes.single{it.id==slot}.date)
        assertEquals(before.nodes.map{it.id},next.restore(before,setOf(date),true).nodes.map{it.id})
    }

    @Test fun overnightConnectionsHaveOneFareAndOneDeparturePerService(){
        val dates=days.map{it.date}
        val bus=Segment(mode=Vehicle.NIGHT,from="A",to="B",depart=at("23:30"),arrive=at("06:00",dates[1]))
        val air=Segment(mode=Vehicle.FLIGHT,from="B",to="C",depart=at("23:00",dates[2]),arrive=at("04:00",dates[3],"Asia/Bangkok"))
        val inn=Order(title="B",type="STAY",state="BOOKED",place="old",revision="old-v1",stay=Stay(at("15:00",dates[1]),at("10:00",dates[2])))
        var p=Itinerary(days).reserve(inn,0)
        for((leg,amount) in listOf(bus to 2000L,air to 30000L)){
            val order=Order(title=leg.to,type="TRANSPORT",state="BOOKED",segments=listOf(leg))
            val ticket=Ticket(name=leg.to,type="PDF",order=order.id,segments=listOf(leg.id))
            val cost=Cost(order.id,order.title,Quote(yen(amount)).allocate(listOf("me"),"me"),committed=true,dates=listOf(leg.depart.date))
            p=p.reserve(order,0).price(cost,order.id).copy(tickets=p.tickets+ticket)
        }
        p=p.reserve(inn.copy(title="B2",place="new",revision="new-v1"),1)
        assertEquals(listOf("new","new"),p.nodes.filter{it.order==inn.id&&!it.system}.map{it.place})
        val events=p.events(Preparation(enabled=true),zone)
        assertEquals(listOf(bus.depart.instant,air.depart.instant),events.filter{it.kind==AlertKind.RIDE}.map{it.start.instant})
        assertEquals(1,events.count{it.kind==AlertKind.OUT})
        assertEquals(2,p.tickets.size)
        assertEquals(listOf(390,0,420,0),dates.map{p.times(it).ride})
        assertEquals(listOf(2000L,0L,30000L,0L),dates.map{p.total(it).total})
        assertEquals(32000L,p.total().total)
    }
}
