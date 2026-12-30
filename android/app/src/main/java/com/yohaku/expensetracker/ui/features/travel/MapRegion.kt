package com.yohaku.expensetracker.ui.features.travel

import com.yohaku.expensetracker.data.travel.Cities
import com.yohaku.expensetracker.data.travel.City
import com.yohaku.expensetracker.data.travel.SearchArea
import com.yohaku.expensetracker.data.travel.geo
import com.yohaku.expensetracker.data.travel.catalogMatch
import com.yohaku.expensetracker.data.travel.countryKey
import com.yohaku.expensetracker.domain.travel.GeoPoint

/** Camera bounds only. A city centre must never become a stop, a visit or a saved pin. */
internal data class MapRegion(val bounds: List<GeoPoint>, val city: City? = null)

internal fun destinationRegion(cities: List<City>): MapRegion? {
    val first = cities.firstOrNull() ?: return null
    val catalog by lazy { Cities.catalog(first.bookId) }
    val located = cities.mapNotNull { city ->
        if (city.latE7 != null && city.lngE7 != null && "MAP" in city.coordUses.split(',')) city
        else city.catalogMatch(catalog)
    }.distinctBy { it.id }
    if (located.isNotEmpty()) {
        val bounds = located.flatMap { city ->
            val point = GeoPoint(city.latE7!! / 1e7, city.lngE7!! / 1e7)
            val area = SearchArea(point, 7000)
            listOf(area.corner(-1), area.corner(1))
        }
        return MapRegion(bounds, located.singleOrNull())
    }
    // Coarse framing for the countries in our offline city directory, never tied to a device time zone.
    return when (cities.map { it.country.countryKey() }.distinct().singleOrNull()) {
        "JP" -> MapRegion(listOf(GeoPoint(26.0, 127.0), GeoPoint(46.0, 146.0)))
        "TH" -> MapRegion(listOf(GeoPoint(5.0, 97.0), GeoPoint(21.0, 106.0)))
        else -> null
    }
}

internal fun PlanUi.travelRegion(): MapRegion? {
    val byId = library.associateBy { it.place.id }
    val located = p.nodes.filterNot { it.skipped }.mapNotNull { stop ->
        val item = byId[stop.place] ?: return@mapNotNull null
        if (stop.revision == null || stop.revision == item.place.currentRevisionId)
            item.fields.geo()?.let { stop.date to it }
        else null
    }
    if (located.isNotEmpty()) {
        return MapRegion(located.filter { it.first == date }.ifEmpty { located }.map { it.second })
    }
    return dayCity(day)?.let { destinationRegion(listOf(it)) } ?: destinationRegion(cities)
}
