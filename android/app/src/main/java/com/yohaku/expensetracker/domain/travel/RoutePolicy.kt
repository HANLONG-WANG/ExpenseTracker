package com.yohaku.expensetracker.domain.travel

import java.time.*

enum class TravelService { GOOGLE_MAP, GOOGLE_PLACES, GOOGLE_ROUTES, YAHOO, FORECAST, SOLAR, OPEN_TRANSIT, SCHEMATIC }
data class MapEndpoint(val point:GeoPoint,val country:String?,val allowed:Set<TravelService>)
enum class RouteMode { DRIVE, WALK, BICYCLE, TRANSIT }
enum class RouteProblem { MISSING_POINT, RIGHTS, COUNTRY, REGION, DATE, ARRIVAL_ONLY_TRANSIT }

data class RouteQuery(val origin:MapEndpoint,val destination:MapEndpoint,val mode:RouteMode,
                      val at:Instant,val arriveBy:Boolean=false) {
    fun googleProblem(now:Instant):RouteProblem? {
        val endpoints=listOf(origin,destination)
        if(endpoints.any{TravelService.GOOGLE_ROUTES !in it.allowed})return RouteProblem.RIGHTS
        // Only countries verified against the coverage table. The US also has cycling coverage.
        val countries=endpoints.map{it.country}
        if(countries.any{it.isNullOrBlank()})return RouteProblem.COUNTRY
        if(countries.any{it !in setOf("JP","TH","MY","PH","VN","ID","SG","US")})return RouteProblem.REGION
        if(mode==RouteMode.BICYCLE && countries.any{it!="US"})return RouteProblem.REGION
        if(mode==RouteMode.TRANSIT) {
            if("JP" in countries)return RouteProblem.REGION
            if(at<now.minus(Duration.ofDays(7)) || at>now.plus(Duration.ofDays(100)))return RouteProblem.DATE
        } else {
            if(arriveBy)return RouteProblem.ARRIVAL_ONLY_TRANSIT
            if(at<now)return RouteProblem.DATE
        }
        return null
    }
}
