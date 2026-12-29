package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.travel.*
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class TravelRouteTest {
    @Test fun fieldAndElementCosts(){
        assertEquals(Sku.DETAILS_REVIEWS,RequestCosts.places("DETAILS",setOf("rating","reviews")).sku)
        assertEquals(Sku.DETAILS_REVIEWS,RequestCosts.places("DETAILS",setOf("displayName"),true).sku)
        assertEquals(Sku.TEXT_PRO,RequestCosts.places("TEXT",setOf("id","photos")).sku)
        assertEquals(Sku.NEARBY_ENTERPRISE,RequestCosts.places("NEARBY",setOf("rating")).sku)
        assertEquals(Sku.ROUTE_BASE,RequestCosts.routes(false,transit=true).sku)
        assertEquals(Sku.ROUTE_PRO,RequestCosts.routes(false,traffic=true).sku)
        assertEquals(Sku.MATRIX_ENTERPRISE,RequestCosts.routes(true,enterprise=true).sku)
        assertEquals(392,8*RequestCosts.routes(true,7,7).units)
        assertEquals(Instant.parse("2027-03-01T08:00:00Z"),UsagePeriod.at(Instant.parse("2027-03-01T07:59:59Z")).monthEnd)
        assertEquals(Instant.parse("2027-04-01T07:00:00Z"),UsagePeriod.at(Instant.parse("2027-03-13T07:59:59Z")).monthEnd)
    }
    @Test fun replacementComparesBothOriginalLegsAndRequiresEverySegment(){
        val points=(1..4).map{MapEndpoint(GeoPoint(43.0,140.0+it/100.0),"JP",setOf(TravelService.GOOGLE_ROUTES))}
        val query=WalkQuery(points,Instant.EPOCH)
        assertEquals(9,query.elements)
        val seconds=mapOf((0 to 0) to 900L,(1 to 2) to 900L,(0 to 1) to 480L,(2 to 2) to 720L,(0 to 2) to 600L)
        assertEquals(-10L,query.compare(seconds)!!.delta)
        assertNull(query.compare(seconds-(1 to 2)))
        assertNull(query.compare(seconds-(0 to 1)))
        val walk=RouteQuery(points.first(),points.last(),RouteMode.WALK,Instant.EPOCH)
        assertEquals(RouteProblem.PAST_DEPARTURE,walk.googleProblem(Instant.EPOCH.plusSeconds(1)))
    }

    @Test fun manualEditPreservesOnlyTheSameRun(){
        val date="2027-02-10"
        val a=Stop(date=date,title="川白",place="a")
        val b=Stop(date=date,title="岩内高校",place="b")
        val old=Move(a.id,b.id,mode="LOCAL",date=date,origin="a",destination="b",
            departure=Stamp(date,"13:51","Asia/Tokyo"),arrival=Stamp(date,"15:06","Asia/Tokyo"),
            transit=listOf(TransitPart(a.title,b.title,date,"run",emptyList(),true,"v","CC BY 4.0")))
        val edited=old.copy(transit=emptyList(),summary="Note",buffer=5,fares=mapOf("CASH" to TravelPrice(1200,"JPY")))
        assertEquals(old.transit,edited.preserveRun(old,a,b).transit)
        assertTrue(edited.copy(mode="DRIVE").preserveRun(old,a,b).transit.isEmpty())
        assertTrue(edited.copy(departure=Stamp(date,"14:00","Asia/Tokyo")).preserveRun(old,a,b).transit.isEmpty())
        assertTrue(edited.preserveRun(old,a,b.copy(place="c")).transit.isEmpty())
    }

    @Test fun solarEventsInCivilDay(){
        val events=daylight(GeoPoint(43.0667,141.35),LocalDate.parse("2027-02-10"),ZoneId.of("Asia/Tokyo"))
        assertEquals("06:40",events.rise!!.toLocalTime().toString().take(5))
        assertEquals("16:58",events.set!!.toLocalTime().toString().take(5))
        assertEquals(Daylight(null,null),daylight(GeoPoint(78.0,15.0),LocalDate.parse("2027-06-21"),ZoneId.of("Europe/Oslo")))
    }
    @Test fun overnightTransfer(){
        val d=LocalDate.parse("2027-02-10")
        val stops=listOf("a","b","c","d").associateWith{TransitStop(it,it,null,null)}
        fun trip(id:String,from:String,to:String,t:Int)=TransitRun(id,"1","test",null,listOf(
            TransitCall(from,1,t,t,0,1),TransitCall(to,2,t+300,t+300,1,0)))
        val leg=TransitTransfer("b","c",2,180)
        val feed=TransitFeed("test",d,d,ZoneId.of("Asia/Tokyo"),stops,mapOf("1" to "night"),mapOf(d to setOf("test")),
            listOf(trip("1","a","b",87000),trip("2","c","d",87600)),listOf(leg),emptyList(),emptyMap())
        val instant=d.plusDays(1).atTime(0,5).atZone(feed.zone).toInstant()
        val r=feed.earliest("a","d",instant)!!
        assertNull(r.totalYen)
        assertEquals(120L,r.legs.last().waitSeconds)
        assertEquals(d,r.legs.first().serviceDate)
        assertNull(feed.copy(transfers=listOf(leg.copy(type=3))).earliest("a","d",instant))
    }
}
