package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.travel.*
import org.junit.Assert.*
import org.junit.Test

class TravelOptimizationTest {
    private val date="2027-02-08"
    private val zone="Asia/Tokyo"
    private val day=DayPlan(date,zone=zone,start="09:00")
    private fun stop(id:String,area:String="")=Stop(id,date,id,area=area,place=id,mode="FLEX",minutes=20)
    private val four=listOf(stop("甲","一"),stop("乙","二"),stop("丙","一"),stop("丁"))
    private val noon=stop("午餐").copy(kind="RESERVATION",mode="FIXED",start=Stamp(date,"12:00",zone),
        end=Stamp(date,"13:00",zone),locked=true,order="lunch")
    private fun walk(a:String,b:String,minutes:Int=10)=
        Move(a,b,id=a+b,origin=a,destination=b,date=date,minutes=minutes,active=false)
    private fun plan(stops:List<Stop>,extra:List<Move> = emptyList()):Itinerary {
        val routes=stops.zipWithNext{a,b->walk(a.id,b.id)}
        val orders=if(noon in stops)listOf(Order(id="lunch",title=noon.title,type="RESERVATION",state="BOOKED",
            linkedNode=noon.id,start=noon.start,end=noon.end))else emptyList()
        return Itinerary(listOf(day),stops,routes+extra,orders=orders).reconcile()
    }
    private fun Itinerary.compare(window:String="ALL",locks:Set<String> = emptySet())=
        optimize(date,window,Stamp(date,"09:01",zone).instant.toEpochMilli(),locks)

    @Test fun fullyTimedFourStopsStillOfferAreaGrouping()=assertGrouping(four)
    @Test fun noonBookingKeepsItsSlotWhenNewLegsAreUnknown()=assertGrouping(four+noon)

    private fun assertGrouping(stops:List<Stop>){
        val input=plan(stops)
        assertFalse(input.times(date).unknown)
        val suggestion=input.compare()
        assertEquals(listOf("甲","丙","乙","丁"),suggestion.result.stops(date).take(4).map{it.id})
        assertTrue(suggestion.changed)
        assertTrue(suggestion.missing)
        assertEquals(OptimizationOutcome.GROUPED,suggestion.outcome)
        assertEquals(input.orders,suggestion.result.orders)
        if(noon in stops){
            val lunch=suggestion.result.times(date).rows[4]
            assertEquals(noon,lunch.stop)
            assertEquals("12:00",lunch.begin!!.clockAt(zone))
        }
        assertEquals(stops,input.nodes)
        assertEquals(stops.size-1,input.moves.count{it.active})
    }

    @Test fun priorDirectedLegsTakePrecedenceOverGrouping(){
        val input=plan(four,listOf(walk("甲","丁",2),walk("丁","乙",3)))
        val suggestion=input.compare()
        assertEquals(listOf("甲","丁","乙","丙"),suggestion.result.nodes.map{it.id})
        assertEquals(15,suggestion.result.times(date).ride)
        assertFalse(suggestion.missing)
        assertEquals(OptimizationOutcome.IMPROVED,suggestion.outcome)
    }

    @Test fun noChangeExplainsWhichOrdersCouldBeMeasured(){
        for(area in listOf("小樽","")){
            val stops=four.map{it.copy(area=area)}
            val original=plan(stops)
            val result=original.compare()
            assertEquals(OptimizationOutcome.MISSING_LEGS,result.outcome)
            assertFalse(result.changed)
            assertFalse(result.missing)
            assertEquals(original,result.result)
            assertEquals(OptimizationOutcome.PARTIAL,
                plan(stops,listOf(walk("甲","丁",12),walk("丁","乙",13))).compare().outcome)
            assertEquals(OptimizationOutcome.COMPARED,
                plan(stops.take(2),listOf(walk("乙","甲",14))).compare().outcome)
            assertEquals(OptimizationOutcome.NO_REORDER,
                plan(stops.take(2)).compare(locks=setOf("乙")).outcome)
            assertEquals(OptimizationOutcome.INCOMPLETE_TIMING,original.copy(moves=emptyList()).compare().outcome)
        }
    }

    @Test fun groupingDoesNotCrossBoundariesOrMoveUnknownAreasTogether(){
        val incomplete=plan(four).copy(moves=emptyList())
        assertTrue(incomplete.compare().changed)
        assertFalse(incomplete.compare(locks=setOf("乙")).changed)
        assertFalse(incomplete.copy(facts=listOf(Actual("乙",null,null))).compare().changed)
        val ends=plan(listOf(stop("起","二"))+four+stop("终","一"))
        val fixed=ends.copy(days=listOf(day.copy(origin="起",destination="终"))).anchors().compare().result
        assertEquals(listOf("起","甲","丙","乙","丁","终"),fixed.nodes.map{it.id})
        assertEquals("START",fixed.nodes.first().side)
        assertEquals("END",fixed.nodes.last().side)
        assertFalse(plan(four.take(2)+noon+four.drop(2)).compare().changed)
        assertFalse(plan(four).compare("REST").changed)
        assertFalse(plan(four).compare("PM").changed)
        assertTrue(plan(four).compare("AM").changed)
        assertFalse(plan(listOf(stop("甲"),stop("乙","二"),stop("丙"))).copy(moves=emptyList()).compare().changed)
    }
}
