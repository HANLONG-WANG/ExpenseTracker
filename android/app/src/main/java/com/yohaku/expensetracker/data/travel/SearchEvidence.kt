package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.domain.travel.*
import java.time.*
import kotlin.math.roundToInt

/** Transient straight-line estimate and provider hours for one search result.
 * Never store these as a route, arrival, business status or visit. */
internal data class SearchEvidence(val metres:Int?,val atFetch:Boolean?,val atTarget:Boolean?,val weekly:Boolean)

internal fun FoundPlace.searchEvidence(center:GeoPoint?,received:Instant,date:String?,time:LocalTime?,
    allowed:Boolean=Use.LOCAL in TravelProjection.grant("GOOGLE_PLACES")):SearchEvidence {
    if(!allowed)return SearchEvidence(null,null,null,false)
    val metres=fields.geo()?.let{p->center?.metersTo(p)?.roundToInt()}
    val closed=status=="CLOSED_TEMPORARILY" || status=="CLOSED_PERMANENTLY"
    val now=when{
        moved!=null->null
        closed->false
        status=="FUTURE_OPENING"->null
        else->openNow
    }
    val unknown=SearchEvidence(metres,now,null,false)
    if(time==null || date==null || moved!=null || extra.zone.isNullOrBlank())return unknown
    val zone=runCatching{ZoneId.of(extra.zone)}.getOrNull()?:return unknown
    val day=LocalDate.parse(date)
    val civil=day.atTime(time)
    val offset=zone.rules.getValidOffsets(civil).singleOrNull()?:return unknown
    val observed=received.atZone(zone).toLocalDate()
    if(day<observed)return unknown
    if(status=="CLOSED_PERMANENTLY")return unknown.copy(atTarget=false)
    if(status!="OPERATIONAL")return unknown
    val specific=day<=observed.plusDays(6) && (extra.current.isNotBlank() || extra.currentState!=null)
    val hours=OperatingEvidence(status,extra.opening,extra.current,observed.toString(),false,
        extra.weekly,zone.id,extra.currentState)
    val stop=Stop(date=date,title=fields.name,opens=extra.weekly,business=hours)
    val issues=stop.business(date,zone.id,civil.toInstant(offset),null)
    val open=when{
        issues.any{it.code==Problem.HOURS}->null
        issues.isEmpty()->true
        else->false
    }
    return SearchEvidence(metres,now,open,!specific && open!=null)
}

/** A local distance or filter never implies permission to send the center to Places. */
internal suspend fun TravelRepository.checkSearchCenter(book:String,revision:String?,area:SearchArea?){
    if(revision==null || area==null)return
    val pin=places.pinned(book,listOf(revision)).singleOrNull()
    val selection=OutboundSelection(Use.MAP,revision,setOf("coordinates"),sensitive=setOf("coordinates"),targetService="google")
    require(pin!=null && pin.fields.geo()==area.center && project(pin,selection).fields.isNotEmpty()){
        "该位置仅限本机搜索，请更换中心 / この位置は端末内検索のみです。中心を変更してください"
    }
}
