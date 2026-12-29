package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.domain.travel.*
import java.time.*
import kotlin.math.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.*
import kotlinx.serialization.Serializable

fun PlaceFields.geo()=latE7?.let{GeoPoint(it/1e7,lngE7!!/1e7)}
data class VisibleBounds(val low:GeoPoint,val high:GeoPoint) {
    fun contains(q:GeoPoint)=q.lat in low.lat..high.lat &&
        (if(low.lon<=high.lon)q.lon in low.lon..high.lon else q.lon>=low.lon || q.lon<=high.lon)
}
data class SearchArea(val center:GeoPoint,val radius:Int,val bounds:VisibleBounds?=null){
    init {require(radius in 1..50000)}
    fun corner(sign:Int):GeoPoint {
        bounds?.let{return if(sign<0)it.low else it.high}
        val dy=radius/111195.0
        val dx=dy/max(0.001,cos(Math.toRadians(center.lat)))
        return GeoPoint((center.lat+sign*dy).coerceIn(-90.0,90.0),(center.lon+sign*dx+540)%360-180)
    }
}
@Serializable data class ReviewText(val author:String,val url:String,val text:String,val rating:Int,val at:String)
@Serializable data class PlaceExtra(val rating:Double?=null,val count:Int?=null,val reviews:List<ReviewText> = emptyList(),
    val credits:List<String> = emptyList(),val weekly:String="",val current:String="",val opening:String="",
    val acquired:Map<String,Long> = emptyMap(),val country:String?=null,val zone:String?=null,val currentState:CurrentHours?=null)
data class PhotoRef(val name:String,val credit:String)
data class FoundPlace(val id:String,val fields:PlaceFields,val extra:PlaceExtra=PlaceExtra(),
                      val status:String="",val moved:String?=null,val photos:List<PhotoRef> = emptyList(),
                      val openNow:Boolean?=null)
data class Forecast(val code:Int?,val high:Double?,val low:Double?,val rain:Int?,val hours:List<Pair<String,Double?>>,
                    val fetched:Instant,val expires:Instant,val precipitation:List<Int?> = emptyList())
data class RouteStep(val mode:String,val line:String,val departure:Instant?,val arrival:Instant?,val from:String?,
    val to:String?,val duration:Long?,val meters:Int?,val path:List<GeoPoint>,val agencies:List<String>)

data class RouteAnswer(val steps:List<RouteStep>,val seconds:Long,val meters:Int?,val fare:String?) {
    // Scheduled departures and arrivals can differ from the requested time.
    fun times(query:RouteQuery):Pair<Instant,Instant>? {
        val at=query.at?.takeUnless{query.mode==RouteMode.DRIVE}?:return null
        val first=steps.indexOfFirst{it.departure!=null}
        val last=steps.indexOfLast{it.arrival!=null}
        val start=if(first<0)null else steps[first].departure?.minusSeconds(steps.take(first).sumOf{it.duration?:0L})
        val end=if(last<0)null else steps[last].arrival?.plusSeconds(steps.drop(last+1).sumOf{it.duration?:0L})
        val elapsed=seconds.routeMinutes*60
        val departure=start?:end?.minusSeconds(elapsed)?:if(query.arriveBy)at.minusSeconds(elapsed)else at
        return departure to (end?:departure.plusSeconds(elapsed))
    }
}

private fun JSONObject.str(k:String)=if(isNull(k))null else getString(k).takeIf{it.isNotBlank()}
private fun JSONObject.number(k:String)=if(isNull(k))null else getDouble(k)
private fun JSONObject.credits(k:String)=items(k).map{listOfNotNull(it.str("displayName")?:it.str("provider"),
    it.str("uri")?:it.str("providerUri")).joinToString(" · ")}
/** Normalize provider spans into local calendar days, including the clipped end of day seven. */
private fun JSONObject.periods(dated:Boolean=false):String {
    val rows=items("periods")
    fun JSONObject.date()=optJSONObject("date")?.let{LocalDate.of(it.getInt("year"),it.getInt("month"),it.getInt("day"))}
    fun JSONObject.minutes():Int {
        val h=optInt("hour")
        val m=optInt("minute")
        require(h in 0..23 && m in 0..59)
        return h*60+m
    }
    fun time(m:Int)="%02d:%02d".format(java.util.Locale.ROOT,m/60,m%60)
    val ranges=mutableListOf<String>()
    for(row in rows){
        val start=row.optJSONObject("open")?:return ""
        val date=start.date()
        if(dated!=(date!=null))return ""
        val day=start.optInt("day",-1)
        if(date==null && day !in 0..6)return ""
        val end=row.optJSONObject("close")?:return if(rows.size==1 && day==0 && start.minutes()==0 && !dated)"24h" else ""
        val days=if(date!=null)date.until(end.date()?:return "",java.time.temporal.ChronoUnit.DAYS).toInt()
            else (end.optInt("day",-1).takeIf{it in 0..6}?.minus(day)?:return "").mod(7)
        val until=if(end.optBoolean("truncated") && end.minutes()==1439)1440 else end.minutes()
        if(days !in 0..7 || days==0 && until<=start.minutes())return ""
        for(offset in 0..days){
            val selector=date?.plusDays(offset.toLong())?.toString()?:"日一二三四五六"[(day+offset)%7].toString()
            val a=if(offset==0)start.minutes() else 0
            val b=if(offset==days)until else 1440
            if(b>a)ranges+="$selector ${time(a)}-${time(b)}"
        }
    }
    return ranges.joinToString("; ")
}
internal class TravelServices(private val http:Transport,private val language:String) {
    private val api="https://places.googleapis.com/v1/places"
    private val basic=setOf("id","displayName","location","formattedAddress","primaryType","attributions","addressComponents","photos")
    private val full=basic+setOf("rating","userRatingCount","regularOpeningHours","currentOpeningHours","nationalPhoneNumber",
        "websiteUri","googleMapsUri","businessStatus","movedPlaceId","openingDate","photos","addressComponents","timeZone")
    private fun parse(o:JSONObject):FoundPlace {
        val loc=o.optJSONObject("location")?.point()
        val weekly=o.optJSONObject("regularOpeningHours")?.periods().orEmpty()
        val current=o.optJSONObject("currentOpeningHours")
        val recent=current?.periods(true).orEmpty()
        // Only an explicitly empty periods array establishes a seven-day closure.
        val state=when{
            current==null || recent.isNotEmpty()->null
            current.optJSONArray("periods")?.length()==0->CurrentHours.CLOSED
            else->CurrentHours.INCOMPLETE
        }
        val display=o.optJSONObject("displayName")?.getString("text").orEmpty()
        val fields=PlaceFields(display,category=o.optString("primaryType"),address=o.optString("formattedAddress"),
            latE7=loc?.let{(it.lat*1e7).roundToInt()},lngE7=loc?.let{(it.lon*1e7).roundToInt()},
            phone=o.optString("nationalPhoneNumber"),website=o.optString("websiteUri"),mapUri=o.optString("googleMapsUri"),hours=weekly)
        val reviews=o.items("reviews").map{r->
            val a=r.getJSONObject("authorAttribution")
            ReviewText(a.getString("displayName"),a.optString("uri"),r.optJSONObject("text")?.optString("text").orEmpty(),r.optInt("rating"),r.optString("publishTime"))
        }
        val opening=o.optJSONObject("openingDate")?.let{d->"%04d-%02d-%02d".format(java.util.Locale.ROOT,d.optInt("year"),d.optInt("month"),d.optInt("day"))}.orEmpty()
        val country=o.items("addressComponents").find{it.optJSONArray("types")?.toString()?.contains("\"country\"")==true}?.str("shortText")
        return FoundPlace(o.getString("id"),fields,PlaceExtra(o.number("rating"),o.number("userRatingCount")?.toInt(),reviews,
            o.credits("attributions"),weekly,recent,opening,country=country,currentState=state,zone=o.optJSONObject("timeZone")?.str("id")),
            o.optString("businessStatus"),o.str("movedPlaceId"),o.items("photos").map{
                PhotoRef(it.getString("name"),(listOf("Google Maps")+it.credits("authorAttributions")).joinToString(" · "))
            },current?.takeUnless{it.isNull("openNow")}?.getBoolean("openNow"))
    }
    fun complete(input:String,session:String,center:SearchArea?):List<Pair<String,String>> {
        val body=JSONObject().put("input",input).put("sessionToken",session).put("languageCode",language)
        center?.let{body.put("locationBias",circle(it))}
        val mask="suggestions.placePrediction.placeId,suggestions.placePrediction.text.text"
        return http.json("$api:autocomplete",UsageCharge(Sku.COMPLETE,mask.split(',').toSet(),session=session),body,mask)
            .items("suggestions").mapNotNull{it.optJSONObject("placePrediction")?.let{p->p.getString("placeId") to p.getJSONObject("text").getString("text")}}
    }
    private fun circle(area:SearchArea)=JSONObject().put("circle",JSONObject().put("center",area.center.json()).put("radius",area.radius))
    fun search(text:String,type:String?,area:SearchArea?,distance:Boolean,open:Boolean,ratings:Boolean=false,hours:Boolean=false):List<FoundPlace>{
        val fields=buildSet{
            addAll(basic)
            if(ratings)addAll(setOf("rating","userRatingCount"))
            if(hours)addAll(setOf("currentOpeningHours","regularOpeningHours","businessStatus","timeZone"))
        }
        val nearby=text.isBlank() && area!=null
        val body=JSONObject().put("languageCode",language)
        if(nearby) {
            require(!open)
            if(type!=null)body.put("includedTypes",JSONArray(listOf(type)))
            body.put("locationRestriction",circle(requireNotNull(area)))
                .put("rankPreference",if(distance)"DISTANCE" else "POPULARITY")
        }else{
            require(text.isNotBlank())
            body.put("textQuery",text).put("openNow",open)
            if(area!=null)body.put("locationRestriction",JSONObject().put("rectangle",JSONObject()
                .put("low",area.corner(-1).json()).put("high",area.corner(1).json())))
            if(distance && area!=null)body.put("rankPreference","DISTANCE")
        }
        return http.json(api+if(nearby)":searchNearby" else ":searchText",
            RequestCosts.places(if(nearby)"NEARBY" else "TEXT",fields),body,fields.joinToString(","){"places.$it"})
            .items("places").map(::parse)
    }
    fun details(id:String,session:String?=null,reviews:Boolean=false):FoundPlace {
        require(id.matches(Regex("[A-Za-z0-9_-]+")))
        val fields=if(reviews)full+"reviews" else full
        val url="$api/$id".toHttpUrl().newBuilder().addQueryParameter("languageCode",language)
        if(session!=null)url.addQueryParameter("sessionToken",session)
        return parse(http.json(url.build().toString(),RequestCosts.places("DETAILS",fields,session!=null).copy(session=session),mask=fields.joinToString(","))).also{require(it.id==id){"条目编号不符 / 掲載 ID が一致しません"}}
    }
    fun photo(ref:PhotoRef):ByteArray {
        require(ref.name.matches(Regex("places/[A-Za-z0-9_-]+/photos/[A-Za-z0-9_-]+")))
        val obj=http.json("https://places.googleapis.com/v1/${ref.name}/media?maxWidthPx=960&skipHttpRedirect=true",UsageCharge(Sku.PHOTO))
        val url=obj.getString("photoUri").toHttpUrl()
        require(url.isHttps && url.host.endsWith(".googleusercontent.com"))
        return http.fetch(Request.Builder().url(url).build(),UsageCharge(Sku.PHOTO_BYTES))
    }
    fun forecast(site:MapEndpoint,date:LocalDate,zone:ZoneId,now:Instant):Forecast {
        require(TravelService.FORECAST in site.allowed && date in now.atZone(zone).toLocalDate()..now.atZone(zone).toLocalDate().plusDays(15))
        val daily="weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
        val url="https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude",site.point.lat.toString()).addQueryParameter("longitude",site.point.lon.toString())
            .addQueryParameter("timezone",zone.id).addQueryParameter("start_date",date.toString()).addQueryParameter("end_date",date.toString())
            .addQueryParameter("daily",daily).addQueryParameter("hourly","temperature_2m,precipitation_probability").build()
        val o=http.json(url.toString(),UsageCharge(Sku.FORECAST,(daily+",temperature_2m,precipitation_probability").split(',').toSet()))
        val d=o.getJSONObject("daily")
        require(d.getJSONArray("time").getString(0)==date.toString())
        fun n(k:String)=d.optJSONArray(k)?.takeUnless{it.isNull(0)}?.getDouble(0)
        val hours=o.optJSONObject("hourly")
        val values=hours?.optJSONArray("temperature_2m")
        val times=hours?.optJSONArray("time")
        return Forecast(n("weather_code")?.toInt(),n("temperature_2m_max"),n("temperature_2m_min"),
            n("precipitation_probability_max")?.toInt(),List(times?.length()?:0){i->
                times!!.getString(i).takeLast(5) to values?.takeUnless{it.isNull(i)}?.getDouble(i)
            },now,now.plusSeconds(10800),List(times?.length()?:0){i->
                hours?.optJSONArray("precipitation_probability")?.takeUnless{it.isNull(i)}?.getInt(i)
            })
    }
    private fun MapEndpoint.waypoint()=JSONObject().put("location",JSONObject().put("latLng",point.json()))
    /** One matrix per explicit comparison. Never persist or feed Google results to a stored plan. */
    fun compareWalk(origins:List<MapEndpoint>,ends:List<MapEndpoint>,at:Instant,now:Instant):Map<Pair<Int,Int>,Long> {
        val mask="originIndex,destinationIndex,status,condition,duration"
        val charge=RequestCosts.routes(true,origins.size,ends.size).copy(fields=mask.split(',').toSet())
        for(a in origins)for(b in ends)require(RouteQuery(a,b,RouteMode.WALK,at).googleProblem(now)==null)
        fun points(v:List<MapEndpoint>)=JSONArray(v.map{JSONObject().put("waypoint",it.waypoint())})
        val body=JSONObject().put("origins",points(origins)).put("destinations",points(ends)).put("travelMode","WALK")
            .put("departureTime",at.toString())
        val request=Request.Builder().url("https://routes.googleapis.com/distanceMatrix/v2:computeRouteMatrix")
            .header("X-Goog-FieldMask",mask).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        val array=JSONArray(http.fetch(request,charge).decodeToString())
        return buildMap{
            repeat(array.length()){i->
                val item=array.getJSONObject(i)
                if(item.optString("condition")=="ROUTE_EXISTS" && (item.optJSONObject("status")?.optInt("code")?:0)==0)
                    put(item.optInt("originIndex") to item.optInt("destinationIndex"),
                        item.getString("duration").removeSuffix("s").toDouble().roundToLong())
            }
        }
    }
    fun routes(query:RouteQuery,now:Instant,lessWalking:Boolean):List<RouteAnswer> {
        require(query.googleProblem(now)==null)
        val body=JSONObject().put("origin",query.origin.waypoint()).put("destination",query.destination.waypoint())
            .put("travelMode",query.mode.name).put("languageCode",language).put("computeAlternativeRoutes",true)
        // Basic driving uses TRAFFIC_UNAWARE, which rejects a departure timestamp.
        if(query.mode!=RouteMode.DRIVE)body.put(if(query.arriveBy)"arrivalTime" else "departureTime",requireNotNull(query.at).toString())
        if(lessWalking && query.mode==RouteMode.TRANSIT)body.put("transitPreferences",JSONObject().put("routingPreference","LESS_WALKING"))
        val mask="routes.duration,routes.distanceMeters,routes.travelAdvisory.transitFare,routes.legs.steps.travelMode,routes.legs.steps.transitDetails,routes.legs.steps.staticDuration,routes.legs.steps.distanceMeters,routes.legs.steps.polyline.geoJsonLinestring"
        body.put("polylineEncoding","GEO_JSON_LINESTRING")
        val o=http.json("https://routes.googleapis.com/directions/v2:computeRoutes",RequestCosts.routes(false).copy(fields=mask.split(',').toSet()),body,mask)
        fun JSONObject.seconds(key:String)=str(key)?.removeSuffix("s")?.toDouble()?.roundToLong()
        return o.items("routes").map{r->
            val fare=r.optJSONObject("travelAdvisory")?.optJSONObject("transitFare")
            val steps=r.items("legs").flatMap{it.items("steps")}.map{step->
                val transit=step.optJSONObject("transitDetails")
                val line=transit?.optJSONObject("transitLine")
                val stops=transit?.optJSONObject("stopDetails")
                val shape=step.optJSONObject("polyline")?.optJSONObject("geoJsonLinestring")?.optJSONArray("coordinates")
                RouteStep(step.getString("travelMode"),line?.str("nameShort")?:line?.optString("name").orEmpty(),
                    stops?.str("departureTime")?.let(Instant::parse),stops?.str("arrivalTime")?.let(Instant::parse),stops?.optJSONObject("departureStop")?.str("name"),
                    stops?.optJSONObject("arrivalStop")?.str("name"),step.seconds("staticDuration"),step.number("distanceMeters")?.toInt(),
                    List(shape?.length()?:0){i->shape!!.getJSONArray(i).let{GeoPoint(it.getDouble(1),it.getDouble(0))}},
                    line?.items("agencies").orEmpty().map{it.getString("name")+" "+it.optString("uri")})
            }
            RouteAnswer(steps,requireNotNull(r.seconds("duration")),r.number("distanceMeters")?.toInt(),
                fare?.let{it.getString("currencyCode")+" "+(it.optLong("units").toBigDecimal()+it.optInt("nanos").toBigDecimal().movePointLeft(9)).stripTrailingZeros().toPlainString()})
        }
    }
}
