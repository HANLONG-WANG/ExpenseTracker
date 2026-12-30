package com.yohaku.expensetracker.data.travel

import kotlin.math.roundToInt

/** Wikidata P625, CC0. Versioned and transcribed in docs/plans/travel-cities.md. */
object Cities {
    const val version="2026-12-28.1"
    private fun dms(d:Int,m:Int,s:Double=0.0)=((d+(m+s/60)/60)*1e7).roundToInt()
    fun catalog(b:String):List<City> {
        fun city(key:String,name:String,aliases:String,lat:Int,lng:Int,region:String="北海道",th:Boolean=false)=
            City(b,id="wikidata-$key",name=name,country=if(th)"TH" else "JP",region=region,
                zoneId=if(th)"Asia/Bangkok" else "Asia/Tokyo",aliases=aliases,source="WIKIDATA",
                sourceCityKey=key,latE7=lat,lngE7=lng,coordSource="Wikidata P625",coordLicense="CC0-1.0",
                coordVersion=version,coordUses="LOCAL,BACKUP,WEATHER,SUN,MAP,TRIP,SHARE",
                attribution="Wikidata · $key · CC0",verifiedAt=java.time.Instant.parse("2026-12-28T00:00:00Z").toEpochMilli())
        return listOf(
            city("Q37951","札幌","札幌市 Sapporo さっぽろ",dms(43,3,43.0),dms(141,21,16.0)),
            city("Q242108","小樽","小樽市 Otaru おたる",dms(43,11,26.6),dms(140,59,39.7)),
            city("Q428989","登別","登别 登別市 Noboribetsu のぼりべつ",dms(42,24,45.9),dms(141,6,23.7)),
            city("Q26418","函館","函馆 函館市 Hakodate はこだて",dms(41,46,7.2),dms(140,43,44.1)),
            city("Q1490","東京","东京 東京都 Tokyo とうきょう",dms(35,41,22.0),dms(139,41,30.0),"東京都"),
            city("Q1861","曼谷","กรุงเทพมหานคร Bangkok バンコク",dms(13,45),dms(100,31),"กรุงเทพมหานคร",true)
        )
    }
}

internal fun String.countryKey() = when (val key = trim().uppercase()) {
    "日本", "JAPAN", "JPN" -> "JP"
    "泰国", "泰國", "タイ", "THAILAND", "THA", "ประเทศไทย" -> "TH"
    else -> key
}

/** For search and map framing only. Do not substitute catalogue coordinates into a user record. */
internal fun City.catalogMatch(catalog: List<City> = Cities.catalog(bookId)): City? {
    val code = country.countryKey()
    val term = name.trim()
    return catalog.firstOrNull { base ->
        base.country == code && (base.sourceCityKey == sourceCityKey && sourceCityKey != null ||
            base.name.equals(term, true) || base.aliases.split(' ').any { it.equals(term, true) })
    }
}

// Group only known aliases from the curated catalogue. Never rewrite a saved city's identity or coordinates.
internal fun cityOptions(book: String, saved: List<City>): List<List<City>> {
    val catalog = Cities.catalog(book)
    return (saved + catalog).distinctBy { it.id }.groupBy { city ->
        city.catalogMatch(catalog)?.id ?: city.id
    }.values.map { variants ->
        variants.sortedByDescending { it.latE7 != null }
    }
}
