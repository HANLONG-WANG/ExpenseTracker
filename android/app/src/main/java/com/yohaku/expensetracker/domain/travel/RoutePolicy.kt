package com.yohaku.expensetracker.domain.travel

import java.time.*

enum class TravelService { GOOGLE_MAP, GOOGLE_PLACES, GOOGLE_ROUTES, YAHOO, FORECAST, SOLAR, OPEN_TRANSIT, SCHEMATIC }
data class MapEndpoint(val point:GeoPoint,val country:String?,val allowed:Set<TravelService>)
enum class RouteMode { DRIVE, WALK, BICYCLE, TRANSIT }
enum class RouteProblem { MISSING_POINT, RIGHTS, COUNTRY, REGION, DATE, PAST_DEPARTURE, ARRIVAL_ONLY_TRANSIT }

data class RouteQuery(val origin:MapEndpoint,val destination:MapEndpoint,val mode:RouteMode,
                      val at:Instant?,val arriveBy:Boolean=false) {
    fun coverageProblem():RouteProblem? {
        val endpoints=listOf(origin,destination)
        if(endpoints.any{TravelService.GOOGLE_ROUTES !in it.allowed})return RouteProblem.RIGHTS
        // Only countries verified against the coverage table. The US also has cycling coverage.
        val countries=endpoints.map{it.country}
        if(countries.any{it.isNullOrBlank()})return RouteProblem.COUNTRY
        if(countries.any{it !in setOf("JP","TH","MY","PH","VN","ID","SG","US")})return RouteProblem.REGION
        if(mode==RouteMode.BICYCLE && countries.any{it!="US"})return RouteProblem.REGION
        if(mode==RouteMode.TRANSIT && "JP" in countries)return RouteProblem.REGION
        return null
    }
    fun googleProblem(now:Instant):RouteProblem? {
        coverageProblem()?.let{return it}
        if(arriveBy && mode!=RouteMode.TRANSIT)return RouteProblem.ARRIVAL_ONLY_TRANSIT
        if(mode==RouteMode.DRIVE)return null
        if(at==null)return RouteProblem.DATE
        if(mode==RouteMode.TRANSIT) {
            if(at<now.minus(Duration.ofDays(7)) || at>now.plus(Duration.ofDays(100)))return RouteProblem.DATE
        } else if(at<now)return RouteProblem.PAST_DEPARTURE
        return null
    }
}

internal val Long.routeMinutes get()=(this+59)/60
internal typealias WalkMatrix = Map<Pair<Int,Int>,Long>

internal data class WalkTimes(val original:List<Long>,val proposed:List<Long>){
    val delta get()=proposed.sum()-original.sum()
}

/** [A,X,C] for insertion, [A,B,X,C] when replacing B. Never collapse coincident points. */
internal data class WalkQuery(val points:List<MapEndpoint>,val at:Instant){
    init { require(points.size in 3..4) }
    val origins=points.dropLast(1)
    val destinations=points.drop(1)
    val elements=origins.size*destinations.size

    fun compare(seconds:WalkMatrix):WalkTimes? {
        val last=destinations.lastIndex
        fun minutes(i:Int,j:Int)=seconds[i to j]?.routeMinutes
        val original=if(points.size==4)listOf(minutes(0,0)?:return null,minutes(1,last)?:return null)
            else listOf(minutes(0,last)?:return null)
        val proposed=listOf(minutes(0,last-1)?:return null,minutes(last,last)?:return null)
        return WalkTimes(original,proposed)
    }
}
