package com.yohaku.expensetracker

import org.junit.Test
import org.junit.Assert.*
import com.yohaku.expensetracker.domain.travel.*
import java.time.Instant

class JourneyTest {
    private val day="2027-02-08"
    private val tokyo="Asia/Tokyo"
    private val zone="Asia/Bangkok"
    private val start=Stamp(day,"08:52",tokyo)
    private val end=Stamp(day,"14:10",zone)
    private val ride=Segment(mode=Vehicle.FLIGHT,from="Tokyo",to="Bangkok",depart=start,arrive=end,
        checkInOpens=Stamp("2027-02-07","08:52",tokyo))
    private val order=Order(title="Fly",type="TRANSPORT",state="BOOKED",segments=listOf(ride),reference="private",lead=0)
    private val p=Itinerary(days=listOf(DayPlan(day,zone=tokyo),DayPlan("2027-02-09",zone=zone)),orders=listOf(order))
    @Test fun templateDuplicatesRespectGroupsAndKeepPackedCounts(){
        val charger=CheckItem("USB",group="Day",packing=true,quantity=2,packed=1)
        val same=charger.reset().copy(title="usb")
        val other=charger.reset().copy(group="Night")
        val prep=Preparation(listOf(charger))
        val incoming=listOf(same,other)
        val merged=prep.previewTemplate(incoming,DuplicateItem.MERGE)
        assertEquals(setOf(same.id),merged.repeated)
        assertEquals(listOf(charger.copy(quantity=4),other),merged.items)
        assertEquals(listOf(charger,other),prep.previewTemplate(incoming,DuplicateItem.SKIP).items)
        assertEquals(listOf(charger,same,other),prep.previewTemplate(incoming,DuplicateItem.KEEP).items)
    }
    @Test fun eventIdentityAndLead(){
        val prep=Preparation(enabled=true)
        val events=p.events(prep,zone)
        val first=events.single{it.kind==AlertKind.RIDE}
        assertEquals(Instant.parse("2027-02-07T23:52:00Z"),first.trigger(prep))
        assertEquals(2,events.size)
        assertTrue(p.copy(orders=listOf(order.copy(state="CANCELLED"))).events(prep,zone).isEmpty())
        val fallback=p.copy(orders=listOf(order.copy(lead=null))).events(prep,zone).last()
        assertEquals(start.instant.minusSeconds(1800),fallback.trigger(prep))
        assertNotEquals(first.delivery(prep),fallback.delivery(prep))
        assertEquals(first.key,fallback.key)
    }
    @Test fun wakeupAfterClockChangeOrDuplicate(){
        val prep=Preparation(enabled=true)
        val deadline=JourneyEvent("cancel","",AlertKind.CANCEL,start)
        val at=deadline.trigger(prep)
        fun state(now:Instant,sent:Boolean=false)=deadline.deliveryState(now,prep,emptySet(),true,sent)
        assertEquals(Delivery.ARM,state(at.minusSeconds(1)))
        assertEquals(Delivery.POST,state(at.plusSeconds(3600)))
        assertEquals(Delivery.KEEP,state(at.plusSeconds(86399),true))
        assertEquals(Delivery.EXPIRED,state(start.instant.plusSeconds(1)))
        val zero=p.events(prep,zone).single{it.kind==AlertKind.RIDE}
        assertEquals(Delivery.POST,zero.deliveryState(start.instant.plusSeconds(1000),prep,emptySet(),true,false))
        assertEquals(Delivery.EXPIRED,zero.deliveryState(start.instant.plusSeconds(1000),prep,setOf(zero.occurrence),true,false))
        assertEquals(Delivery.EXPIRED,deadline.deliveryState(at.plusSeconds(1),prep,emptySet(),false,false))
        assertEquals(Delivery.EXPIRED,deadline.deliveryState(at,prep.copy(reviewed=setOf(deadline.occurrence)),emptySet(),true,false))
    }
    @Test fun openingsAndTasksStayActionableUntilHandled(){
        val tomorrow="2027-02-09"
        val starts=Stamp(tomorrow,"18:00",tokyo)
        val leg=ride.copy(checkInOpens=start,depart=starts,arrive=starts.copy(time="20:00"))
        val flight=order.copy(segments=listOf(leg))
        val sale=Order(title="Entry",state="INTENT",type="ENTRY",sale=start,start=starts)
        val task=CheckItem("eSIM",due=start)
        val prep=Preparation(listOf(task),enabled=true)
        val plan=p.copy(orders=listOf(flight,sale))
        val open=plan.events(prep,tokyo).filter{it.kind!=AlertKind.RIDE}
        assertEquals(setOf(AlertKind.CHECKIN,AlertKind.SALE,AlertKind.TASK),open.map{it.kind}.toSet())
        for(e in open){
            for(lead in listOf(0,30)){
                val rules=prep.copy(rules=mapOf(e.key to AlertRule(true,lead)))
                val late=e.trigger(rules).plusSeconds(61*60)
                fun delivery(time:Instant,sent:Boolean)=e.deliveryState(time,rules,emptySet(),true,sent)
                assertEquals(Delivery.POST,delivery(late,false))
                assertEquals(Delivery.KEEP,delivery(late,true))
                val limit=if(e.task!=null)plan.today(late,tokyo).ends else starts.instant
                assertEquals(Delivery.KEEP,delivery(limit.minusMillis(1),true))
                assertEquals(Delivery.EXPIRED,delivery(limit,true))
                assertEquals(Delivery.EXPIRED,delivery(limit,false))
                assertFalse(e.eligible(late,rules.copy(reviewed=setOf(e.occurrence)),emptySet()))
                assertEquals(Delivery.EXPIRED,e.deliveryState(late,rules,emptySet(),false,false))
            }
        }
        val done=plan.copy(orders=listOf(flight.copy(state="CANCELLED"),sale.copy(state="BOOKED")))
        assertTrue(done.events(prep.copy(items=listOf(task.copy(packed=1))),tokyo).none{it.kind in open.map{it.kind}})
    }
    @Test fun canonicalFirstAndBaggage(){
        val prep=Preparation()
        val next="2027-02-09"
        val first=Stop(date=next,title="Train",mode="FIXED",time="09:00",minutes=15)
        assertEquals(listOf(AlertKind.OTHER),p.copy(nodes=listOf(first),orders=emptyList()).events(prep,tokyo).map{it.kind})
        val depart=Stamp(next,"09:00",tokyo)
        val train=order.copy(segments=listOf(ride.copy(depart=depart,arrive=depart.copy(time="11:00"))))
        val booked=p.copy(nodes=listOf(first.copy(order=order.id,start=depart)),orders=listOf(train))
        assertFalse(booked.events(prep,tokyo).any{it.kind==AlertKind.FIRST})
        val used=booked.copy(orders=listOf(train.copy(state="USED")))
        assertTrue(used.events(prep,tokyo).isEmpty())
        assertTrue(used.events(prep,tokyo,true).single{it.calendar!=null}.completed)
        val hotel=Order(title="Hotel",state="BOOKED",type="STAY",stay=Stay(depart.copy(time="15:00"),
            Stamp("2027-02-10","11:00",tokyo),drop=depart.copy(time="09:30"),pickup=Stamp("2027-02-11","09:00",tokyo)))
        val trip=Itinerary(days=(8..11).map{DayPlan("2027-02-%02d".format(java.util.Locale.ROOT,it),zone=tokyo)}).reserve(hotel,0)
        val visits=trip.events(prep,tokyo).filter{it.kind==AlertKind.FIRST}
        assertEquals(listOf(hotel.stay!!.drop!!.instant,hotel.stay.pickup!!.instant),visits.map{it.start.instant})
        assertTrue(visits.all{e->trip.nodes.single{it.id==e.node}.kind=="BAG"})
        val off=prep.copy(enabled=true,rules=mapOf(visits.first().key to AlertRule(false,30)))
        assertFalse(visits.first().eligible(start.instant,off,emptySet()))
    }
    @Test fun unconfirmedLateStopsDoNotHideAppointment(){
        val canal=Stop(date=day,title="Canal",time="10:00",minutes=50,mode="FLEX")
        val cake=canal.copy(id="cake",title="LeTAO",time="11:10",minutes=20)
        val lunch=canal.copy(id="sushi",title="Lunch",mode="FIXED",time="12:00")
        val plan=p.copy(nodes=listOf(canal,cake,lunch),orders=emptyList())
        val now=Stamp(day,"11:30",tokyo).instant
        val d=plan.today(now,tokyo)
        assertEquals(listOf(canal,cake),d.pending.map{it.stop})
        assertEquals(lunch,d.upcoming.single().stop)
        val handled=plan.copy(nodes=listOf(canal,cake.copy(skipped=true),lunch),facts=listOf(Actual(canal.id,now.toEpochMilli(),null)))
        assertTrue(handled.today(now,tokyo).pending.isEmpty())
    }
    @Test fun localTravelWindow(){
        assertEquals(Phase.TODAY,p.today(Instant.parse("2027-02-07T15:00:00Z"),zone).phase)
        assertEquals(Phase.TODAY,p.today(Instant.parse("2027-02-09T16:59:00Z"),tokyo).phase)
        assertEquals(Phase.RETURNED,p.today(Instant.parse("2027-02-09T17:00:00Z"),tokyo).phase)
    }
    @Test fun rebookingHasNoProofOrSeat(){
        val input=p.copy(tickets=listOf(Ticket(name="QR",type="TICKET",url="private")),orders=listOf(order.copy(assets=listOf("asset"),segments=listOf(ride.copy(seats=mapOf("me" to "A1"))))))
        val copy=Revisit(day,"2028-03-01","2028-03-02",CopyOptions()).project(input,Itinerary(),listOf("new"))
        assertTrue(copy.tickets.isEmpty())
        val candidate=copy.orders.single()
        assertFalse(candidate.active)
        assertTrue(candidate.reference.isEmpty()&&candidate.assets.isEmpty()&&candidate.segments.single().seats.isEmpty())
        assertEquals("2028-03-01",candidate.segments.single().depart.date)
        assertNotEquals(order.id,candidate.id)
    }
}
