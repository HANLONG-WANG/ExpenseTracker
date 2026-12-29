package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import org.junit.Assert.*
import org.junit.Test

class PlaceTripTest {
    @Test fun sameDayVisitsKeepTheirOwnSplitAndLeaveAmbiguousBranchPaymentsAtDayLevel(){
        val d="2026-12-26"
        val zone="Asia/Tokyo"
        val place=Place("b",currentRevisionId="rev",updatedAt=1)
        val pin=PlaceRevision("b","rev",place.id,1,PlaceFields("店"),1)
        val v=Visit("b","a",placeId=place.id,revisionId="rev",cityId=null,date=d,zoneId=zone,note="",confirmedAt=1)
        val other=v.copy(id="later",confirmedAt=2)
        val stop=Stop(date=d,title="朝",place=place.id,time="09:37",minutes=30)
        val next=stop.copy(id="second",title="昼",time="12:00")
        val cost=Cost(next.id,"茶",Quote(TravelPrice(580,"JPY")))
        val plan=Itinerary(listOf(DayPlan(d,zone=zone)),listOf(stop,next),costs=listOf(cost),
            facts=listOf(Actual(stop.id,null,null,v.id),Actual(next.id,null,null,other.id)))
        val paid=CostPoint("E:1","茶",d,d,"rev",null,380,cost.id,"1",true)
        val branch=paid.copy(key="E:2",eventId="2",placeRevisionId=null,branchPlaceId=place.id,costId=null,base=100)
        val points=listOf(paid,paid.copy(base=200),branch,branch.copy(branchPlaceId="other"),
            paid.copy(kind="ESTIMATE"),paid.copy(placeRevisionId="another"))
        val history=plan.historyAt(place,listOf(v,other),points,mapOf("rev" to pin))
        assertEquals(listOf(other.id to 580L,null to 100L),history.spending.map{it.visitId to it.point.base})
        val schedule=plan.atPlace(setOf(place.id))
        assertEquals(listOf(stop.id,next.id),schedule.rows.map{it.stop.id})
        assertEquals(listOf(cost),schedule.prices.values.flatten())
    }
}
