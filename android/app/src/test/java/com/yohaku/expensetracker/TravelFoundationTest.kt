package com.yohaku.expensetracker

import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.ui.features.travel.destinationRegion
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TravelFoundationTest {
    @Test fun cityAliasesKeepUserSourcesAndSeparateCountries() {
        val tokyo=City("test",name="东京",country="日本",zoneId="Asia/Tokyo")
        val other=tokyo.copy(id="other",country="US",zoneId="America/New_York")
        val groups=cityOptions("test",listOf(tokyo,other))
        val matches=groups.single{tokyo in it}
        assertEquals("Q1490",matches.first().sourceCityKey)
        assertEquals(listOf(other),groups.single{other in it})
    }
    @Test fun unlocatedTripFramesTheDestinationWithoutAssigningAPlace() {
        val imported=City("book",name="东京",country="日本",zoneId="Asia/Tokyo")
        val region=requireNotNull(destinationRegion(listOf(imported)))
        assertTrue(region.bounds.all { it.lat in 35.0..36.0 && it.lon in 139.0..140.0 })
        assertNull(imported.latE7)
        val unknown=imported.copy(name="未定位的城市")
        assertTrue(destinationRegion(listOf(unknown))!!.bounds.all { it.lon>120.0 })
        assertNull(destinationRegion(listOf(unknown.copy(country="US"))))
    }

    @Test fun pricesAndLocalDays() {
        assertEquals("THB 250.50",QuoteCurrency.THB.parse("250.5").display())
        assertEquals(100L,QuoteCurrency.IDR.parse("1").minor)
        assertThrows(IllegalArgumentException::class.java){QuoteCurrency.VND.parse("1.5")}
        assertEquals(3L,TravelDates("2027-02-08","2027-02-15").number(LocalDate.parse("2027-02-10")))
        assertEquals(0L,TravelDates("2027-02-08","2027-02-08").nights)
        val cities=Cities.catalog("test")
        assertEquals(6,cities.map{it.sourceCityKey}.distinct().size)
        cities.forEach{checkZone(it.zoneId)}
    }
    @Test fun unlocatedPaymentNeedsRecordedArea(){
        val old=PlaceRevision("book",placeId="shop",seq=1,fields=PlaceFields("店"),recordedAt=1)
        val next=old.copy(id="new",seq=2,fields=old.fields.copy(phone="0000"))
        val current=PlaceItem(Place("book",old.placeId,cityId="札幌",currentRevisionId=next.id,updatedAt=2),next.fields)
        val node=Stop(date="2027-02-08",title="店",place=old.placeId,revision=next.id,area="小樽")
        val versions=mapOf(next.id to next)
        assertEquals("小樽",old.historicalArea(current,listOf(node),versions))
        assertNull(old.historicalArea(current,emptyList(),versions))
        assertNull(old.historicalArea(current,listOf(node.copy(place="other")),versions))
        assertNull(old.historicalArea(current,listOf(node,node.copy(area="札幌")),versions))
    }
    @Test fun cityOnlyEditKeepsProjectAreaAndAllowsFirstCity(){
        val fields=PlaceFields("名前だけ")
        val rev=PlaceRevision("book",placeId="shop",seq=1,fields=fields,recordedAt=1)
        val item=PlaceItem(Place("book","shop",cityId="札幌",currentRevisionId=rev.id,updatedAt=2),fields)
        val first=Stop(date="2027-02-08",title=fields.name,place="shop",revision=rev.id,area="小樽")
        val other=first.copy(id=newKey(),date="2027-02-09",area="札幌")
        val cost=Cost(first.id,fields.name,Quote(TravelPrice(1000,"JPY")))
        val versions=mapOf(rev.id to rev)
        assertEquals("小樽",rev.historicalArea(item,listOf(first,other),versions,cost))
        assertEquals("札幌",rev.historicalArea(item,listOf(first.copy(area="")),versions,cost))
        assertNull(rev.historicalArea(item,listOf(first,other),versions))
        val stay=first.copy(order="stay",kind="STAY_IN")
        val anchor=other.copy(order="stay",kind="ANCHOR")
        assertEquals("小樽",rev.historicalArea(item,listOf(stay,anchor),versions,cost.copy(target="stay")))
    }
    @Test fun paidSegmentAndPlaceUseDayDoNotHideAnIndependentVisit(){
        val arrival=Stop(date="2027-02-09",title="駅",place="station",order="rail",segment="night")
        val extra=Stop(date="2027-02-08",title="駅",place="station")
        val repeat=extra.copy(id=newKey(),date="2027-02-10")
        val nodes=listOf(extra,arrival,repeat)
        val fare=Cost("night","列車",Quote(TravelPrice(900,"JPY")))
        val plan=Itinerary(nodes=nodes,costs=listOf(fare),facts=nodes.map{Actual(it.id,1,null)})
        val paid=CostPoint("E:1","列車",extra.date,"2026-12-28",null,null,900,fare.id,"1",false)
        assertEquals(listOf(repeat),plan.visitsWithoutSpend(listOf(paid)){"station"})
        assertEquals(nodes,plan.visitsWithoutSpend(listOf(paid.copy(kind="ESTIMATE"))){"station"})
        assertTrue(plan.copy(facts=emptyList()).visitsWithoutSpend(listOf(paid)){"station"}.isEmpty())
    }
    @Test fun outboundGrantsArePurposeAndVersionBound() {
        val position=ProjectedField("coordinates","43.0,141.0","1","GOOGLE_PLACES","Google Maps",
            TravelProjection.uses("GOOGLE_PLACES"),true,"D1")
        val mask=OutboundSelection(Use.PDF,"1",setOf("coordinates"),setOf("coordinates"),true)
        fun projects(request:OutboundSelection)=TravelProjection.project(listOf(position),request).fields
        assertEquals(listOf(position),projects(mask))
        assertTrue(projects(mask.copy(purpose=Use.WEATHER)).isEmpty())
        assertTrue(projects(mask.copy(sensitive=emptySet())).isEmpty())
        assertTrue(projects(mask.copy(version="2")).isEmpty())
        assertTrue(projects(mask.copy(acceptedThirdPartyRisk=false)).isEmpty())
    }
}
