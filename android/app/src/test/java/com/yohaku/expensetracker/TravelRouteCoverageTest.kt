package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.travel.*
import org.junit.Assert.*
import org.junit.Test

class TravelRouteCoverageTest {
    private val date="2027-02-08"
    private val zone="Asia/Tokyo"
    private val day=DayPlan(date,zone=zone,start="09:00")
    private fun stop(id:String,area:String)=Stop(id,date,id,area=area,place=id,mode="FLEX",minutes=20)
    private val four=listOf(stop("甲","一"),stop("乙","二"),stop("丙","一"),stop("丁",""))
    private fun walk(a:String,b:String)=Move(a,b,id=a+b,origin=a,destination=b,date=date,minutes=10,active=false)

    @Test fun missingLegsFollowSuggestedDirectionAndOnlyUseMatchingEndpoints(){
        val moves=four.zipWithNext{a,b->walk(a.id,b.id)}+listOf(walk("丙","甲"),walk("丙","乙"),
            walk("乙","丁").copy(date="2027-02-09"),walk("甲","丙").copy(origin="旧址"))
        val input=Itinerary(listOf(day),four,moves).reconcile()
        val option=input.optimize(date,"ALL",0L)
        assertTrue(option.grouped)
        val after=option.result.times(date)
        assertEquals(listOf("甲丙","乙丁"),after.missingLegs().map{(a,b)->a.id+b.id})
        assertNull(input.times(date).routeDelta(after))
        assertEquals(10,after.ride)
    }

    @Test fun manualAndScheduledFaresUseRealTimesAndRejectMissedOrStaleRuns(){
        val bus=walk("甲","乙").copy(id="bus",mode="LOCAL",walk=0,minutes=null,
            departure=Stamp(date,"09:30",zone),arrival=Stamp(date,"09:36",zone),
            transit=listOf(TransitPart("甲","乙",date,"A",emptyList(),false,"1","fixture")))
        val manual=bus.copy(id="manual",minutes=10,departure=null,arrival=null,transit=emptyList(),active=true)
        fun fare(id:String,amount:Long)=Cost(id,id,Quote(TravelPrice(amount,"JPY")).allocate(listOf("me"),null))
        val p=Itinerary(listOf(day),four.take(2),listOf(manual,bus),
            listOf(fare("manual",300),fare("bus",180)))
        assertFalse(p.optimize(date,"ALL",0L).changed)
        val suggestion=p.optimize(date,"ALL",0L,preferCost=true)
        assertTrue(suggestion.changed)
        // A traveler's own share may increase even if the whole group pays less.
        assertFalse(p.optimize(date,"ALL",0L,preferCost=true){candidate->
            if(candidate.moves.any{it.active && it.id=="bus"})180L else 150L
        }.changed)
        assertFalse(suggestion.grouped)
        assertEquals(RouteDelta(6,0),p.times(date).routeDelta(suggestion.result.times(date)))
        assertEquals(-120L,suggestion.result.total(date).total-p.total(date).total)
        assertEquals(10,suggestion.result.times(date).rows.last().wait)
        assertEquals("09:36",suggestion.result.times(date).rows.last().eta!!.clockAt(zone))
        val equal=p.copy(moves=listOf(manual.copy(wait=4,buffer=2),bus.copy(buffer=3)))
        val matched=equal.optimize(date,"ALL",0L).result.times(date)
        assertEquals(16,matched.routeMinutes)
        assertEquals(7,matched.waitMinutes)
        assertEquals(RouteDelta(0,0),equal.times(date).routeDelta(matched))
        assertTrue(p.copy(moves=listOf(manual.copy(minutes=17),bus)).optimize(date,"ALL",0L).changed)
        assertTrue(equal.optimize(date,"ALL",0L).changed)
        assertFalse(equal.copy(costs=p.costs.take(1)).optimize(date,"ALL",0L).changed)
        assertFalse(p.copy(days=listOf(day.copy(start="09:15"))).optimize(date,"ALL",0L,preferCost=true).changed)
        assertFalse(p.copy(moves=listOf(manual,bus.copy(destination="旧址"))).optimize(date,"ALL",0L,preferCost=true).changed)
    }
}
