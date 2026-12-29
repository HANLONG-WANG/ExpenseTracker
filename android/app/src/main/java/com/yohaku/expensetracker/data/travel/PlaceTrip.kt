package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*

internal data class PlaceSchedule(
    val rows:List<Timed>,val bookings:List<Order>,val prices:Map<String,List<Cost>>
)

internal fun Itinerary.atPlace(family:Set<String>):PlaceSchedule {
    val here=nodes.filter{it.place in family || it.exitPlace in family}
    val dates=here.map{it.date}.toSet()
    val rows=days.filter{it.date in dates}.flatMap{day->
        times(day.date).rows.filter{(n)->
            n.place in family || (n.exitPlace in family && n.end?.date==day.date)
        }
    }
    val bookings=orders.filter{o->
        o.place in family || here.any{it.order==o.id || it.id==o.linkedNode} ||
            o.segments.any{it.origin in family || it.destination in family}
    }
    // An order often generates several stops. Show its quote once, on the order.
    val prices=mutableMapOf<String,MutableList<Cost>>()
    val stops=rows.map{it.stop.id}.toSet()
    val ordersByTarget=buildMap{
        for(o in bookings){
            put(o.id,o.id)
            o.segments.forEach{put(it.id,o.id)}
        }
    }
    for(c in effective().distinctBy{it.id}){
        if(c.cancelled || c.amount==null)continue
        val owner=(listOf(c.target)+c.related).firstNotNullOfOrNull{key->
            ordersByTarget[key]?:key.takeIf{it in stops}
        }?:continue
        prices.getOrPut(owner){mutableListOf()}.add(c)
    }
    return PlaceSchedule(rows,bookings,prices)
}

internal data class VisitSpend(val visitId:String?,val point:CostPoint)
internal data class PlaceHistory(val facts:Map<String,Actual>,val spending:List<VisitSpend>)

/** Use the same net allocations and use dates as the travel ledger. A saved merchant
 * alone is not a branch. Never assign a shared day's receipt to an arbitrary visit. */
internal fun Itinerary.historyAt(place:Place,visits:List<Visit>,points:List<CostPoint>,
    pinned:Map<String,PlaceRevision>,family:Set<String> = setOf(place.id)):PlaceHistory {
    val byVisit=facts.associateBy{it.visit?:it.node}
    val byDay=visits.groupBy{it.date}
    val charges=points.filter{v->
        v.kind=="ACTUAL" && if(v.placeRevisionId!=null)
            pinned[v.placeRevisionId]?.let{it.bookId==place.bookId && it.placeId in family}==true
        else v.branchPlaceId in family
    }.map{v->
        val cost=costs.find{it.id==v.costId}
        val targets=cost?.let{listOf(it.target)+it.related}.orEmpty()
        val day=byDay[v.date].orEmpty()
        val stops=nodes.filter{it.place in family && (it.id in targets || it.order in targets || it.segment in targets)}
        val matches=day.filter{visit->stops.any{it.id==byVisit[visit.id]?.node}}
        val exact=day.filter{it.revisionId==v.placeRevisionId}
        val visit=when{
            matches.isNotEmpty()->matches.singleOrNull()
            stops.isNotEmpty() && day.any{it.id in byVisit}->null
            exact.isNotEmpty()->exact.singleOrNull()
            v.placeRevisionId==null->day.singleOrNull()
            else->null
        }
        VisitSpend(visit?.id,v)
    }.groupBy{Triple(it.visitId,it.point.date,it.point.key)}.values.map{parts->
        val first=parts.first()
        first.copy(point=first.point.copy(base=parts.sumOf{it.point.base}))
    }
    return PlaceHistory(byVisit,charges)
}

/** Read only the trips with visits to this place. Loading another trip must not seal a
 * departure snapshot or create a daily budget opening just to view an old receipt. */
internal suspend fun TravelRepository.placeHistory(s:BookSnapshot,place:Place,trip:Trip,
    visits:List<Visit>,basis:String):PlaceHistory?=db.withTransaction {
    val (b,a)=trip
    if(s.book.id!=b || place.bookId!=b || s.availableActivities.none{it.id==a} ||
        dao.trip(b,a)!=trip)return@withTransaction null
    val family=s.placeAliases.filterValues{it==place.id}.keys+place.id
    val selected=visits.filter{it.bookId==b && it.activityId==a && it.placeId in family}
    if(selected.isEmpty())return@withTransaction null
    val plan=readWork(trip)
    val accounts=db.accountsFor(trip)
    val total=s.travelTotals(trip,plan,accounts,dao.members(b,a),basis)
    plan.historyAt(place,selected,total.points,accounts.places,family)
}
