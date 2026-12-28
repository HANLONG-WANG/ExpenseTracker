package com.yohaku.expensetracker.data.travel

import androidx.room.*
import com.yohaku.expensetracker.domain.travel.*
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.*

@Entity(tableName="travel_listing",primaryKeys=["bookId","placeId","generation"],
    indices=[Index(value=["bookId","activeId"],unique=true),Index(value=["bookId","activePlace"],unique=true)],
    foreignKeys=[ForeignKey(entity=Place::class,parentColumns=["bookId","id"],childColumns=["bookId","placeId"],onDelete=ForeignKey.CASCADE)])
data class Listing(val bookId:String,val placeId:String,val generation:Int,val externalId:String,
    val activeId:String?=externalId,val activePlace:String?=placeId,val verified:Long,val lastSuccess:Long,
    val delisted:Long?=null,val business:String="",val moved:String?=null,val attempt:String?=null,val result:String="LIVE")

@Entity(tableName="travel_place_detail",primaryKeys=["bookId","revisionId"],
    foreignKeys=[ForeignKey(entity=PlaceRevision::class,parentColumns=["bookId","id"],childColumns=["bookId","revisionId"],onDelete=ForeignKey.CASCADE)])
data class OnlineDetail(val bookId:String,val revisionId:String,val payload:String) {
    fun decode()=planJson.decodeFromString<PlaceExtra>(payload)
}

internal data class Affected(val trip:Trip,val stop:Stop,val protected:Boolean)
internal suspend fun TravelRepository.affected(place:Place):List<Affected> {
    val b=place.bookId
    return plans.places(b,place.id).filter{it.edition==CURRENT}.map{it.activityId}.distinct().flatMap{a->
        val trip=dao.trip(b,a)!!
        val plan=readWork(trip)
        plan.nodes.filter{n->(n.place==place.id || n.exitPlace==place.id) && n.date>=LocalDate.now(ledger.clock.withZone(
            ZoneId.of(n.zone?:trip.defaultZone))).toString() && plan.facts.none{it.node==n.id}}.map{n->
                Affected(trip,n,n.order!=null || !trip.enabled || n.system || n.exitPlace==place.id || plan.moves.any{it.active && it.order!=null && (it.from==n.id || it.to==n.id)} || n.revision!=place.currentRevisionId)
        }
    }
}

internal suspend fun TravelRepository.beginCheck(item:PlaceItem,listing:Listing):Listing=db.withTransaction {
    require(places.get(item.place.bookId,item.place.id)==item.place && places.listing(listing.bookId,listing.placeId)==listing)
    listing.copy(attempt=uid(),result="PENDING").also{places.save(it)}
}

internal suspend fun TravelRepository.failCheck(item:PlaceItem,check:Listing,error:Throwable)=db.withTransaction {
    if(places.listing(check.bookId,check.placeId)!=check || places.get(check.bookId,check.placeId)!=item.place)return@withTransaction
    val gone=error is TravelHttpError && error.code==404 && error.status=="NOT_FOUND" && check.lastSuccess>0
    val now=ledger.clock.millis()
    places.save(if(gone)check.copy(verified=now,delisted=check.delisted?:now,result="DELISTED") else check.copy(result="ERROR"))
    if(gone){
        val revision=places.revisions(check.bookId,check.placeId).first().first()
        updateHours(check.bookId,revision,revision)
    }
}

internal fun FoundPlace.relocation(item:PlaceItem,listing:Listing):Boolean {
    val old=item.fields
    return moved!=null || id!=listing.externalId || fields.address.isNotEmpty() && fields.address!=old.address && (fields.geo()==null || old.geo()==null) ||
        fields.geo()?.let{q->old.geo()?.metersTo(q)?.let{it>30}}==true
}

/** Binding and current version advance together, never a late write into a newer branch. */
internal suspend fun TravelRepository.saveFound(book:String,found:FoundPlace,trip:Trip?=null,item:PlaceItem?=null,
        check:Listing?=null,selected:List<Affected> = emptyList(),keep:Set<String> = emptySet(),
        reference:Boolean=false):Place=db.withTransaction {
    require(trip==null || trip.bookId==book && editableTrip(book,trip.activityId).tripUuid==trip.tripUuid)
    val current=places.byGoogle(book,found.id)
    if(item==null && current!=null) {
        require(current.delisted==null){"请先核对已下架地点 / 掲載終了の場所を確認してください"}
        if(trip!=null)addFavorites(book,trip.activityId,listOf(current.placeId))
        val existing=places.get(book,current.placeId)!!
        return@withTransaction if(reference || existing.state=="SAVED")existing else
            existing.copy(state="SAVED",rev=existing.rev+1,updatedAt=ledger.clock.millis()).also{places.save(it)}
    }
    val prior=item?.place
    require(prior==null || prior.bookId==book && places.get(book,prior.id)==prior && places.listing(book,prior.id)==check)
    require(current==null || current.placeId==prior?.id){"此分店已经收藏 / この支店は保存済みです"}
    val time=ledger.clock.millis()
    val old=item?.fields?:PlaceFields("")
    val moved=item!=null && check!=null && found.relocation(item,check)
    require(found.moved==null){"请核对新址 / 移転先を確認してください"}
    val f=found.fields
    fun value(key:String,new:String,existing:String)=if(key in keep || new.isBlank() && !moved)existing else new
    val pin="coordinates" !in keep && (f.geo()!=null || moved)
    val fields=PlaceFields(value("name",f.name,old.name),old.localName,value("category",f.category,old.category),
        value("address",f.address,old.address),if(pin)f.latE7 else old.latE7,if(pin)f.lngE7 else old.lngE7,
        value("phone",f.phone,old.phone),value("website",f.website,old.website),value("mapUri",f.mapUri,old.mapUri),
        value("hours",f.hours,old.hours),old.closed,old.guide)
    fields.validate()
    val id=prior?.id?:uid()
    val last=prior?.let{places.revisions(book,id).first().first()}
    val rev=PlaceRevision(book,placeId=id,seq=(last?.seq?:0)+1,fields=fields,recordedAt=time)
    val place=prior?.copy(rev=prior.rev+1,currentRevisionId=rev.id,updatedAt=time)?:
        Place(book,id,state=if(reference)"REFERENCE" else "SAVED",currentRevisionId=rev.id,updatedAt=time)
    places.save(place)
    places.insert(rev)
    val orig=last?.let{places.sources(book,it.id)}.orEmpty().associateBy{it.fieldPath}
    val fresh=f.values()
    places.insert(fields.values().map{(key,v)->
        if(key in keep || fresh[key]!=v)orig.getValue(key).copy(revisionId=rev.id)
        else FieldSource(book,rev.id,key,"GOOGLE_PLACES",time,"Google Maps",TravelProjection.uses("GOOGLE_PLACES"),"Places-D1",found.id)
    })
    val extra=found.extra
    val before=if(moved)null else last?.let{places.detail(book,it.id)?.decode()}
    val recent=extra.current.isNotEmpty() || extra.currentState!=null
    val times=buildList {
        if(extra.rating!=null)add("rating")
        if(extra.count!=null)add("count")
        if(extra.reviews.isNotEmpty())add("reviews")
        if(recent)add("current")
    }.associateWith{time}
    val merged=extra.copy(rating=extra.rating?:before?.rating,count=extra.count?:before?.count,
        reviews=(extra.reviews+before?.reviews.orEmpty()).distinct(),country=extra.country?:before?.country,zone=extra.zone?:before?.zone,
        current=if(recent)extra.current else before?.current.orEmpty(),weekly=fields.hours,
        currentState=if(recent)extra.currentState else before?.currentState,
        credits=(extra.credits+before?.credits.orEmpty()).distinct(),acquired=before?.acquired.orEmpty()+times)
    places.save(OnlineDetail(book,rev.id,planJson.encodeToString(merged)))
    if(check!=null)places.save(check.copy(activeId=null,activePlace=null,result="SUPERSEDED"))
    places.save(Listing(book,id,(check?.generation?:0)+1,found.id,verified=time,lastSuccess=time,
        business=found.status.ifEmpty{if(moved)"" else check?.business.orEmpty()}))
    if(last!=null && !moved){
        places.link(book,id,last.id,"yahoo")?.let{places.save(it.copy(revisionId=rev.id))}
        updateHours(book,last,rev)
    }
    if(trip!=null)addFavorites(book,trip.activityId,listOf(id))
    if(selected.isNotEmpty()){
        require(moved && prior!=null)
        relocate(prior,place,rev,selected)
    }
    place
}
internal suspend fun TravelRepository.markMoved(item:PlaceItem,check:Listing,newId:String)=db.withTransaction {
    require(places.listing(check.bookId,check.placeId)==check && places.get(check.bookId,check.placeId)==item.place)
    val now=ledger.clock.millis()
    places.save(check.copy(moved=newId,result="MOVED",verified=now,lastSuccess=now,delisted=null))
}

internal suspend fun TravelRepository.evidence(r:PlaceRevision,zone:String):OperatingEvidence? {
    val data=places.detail(r.bookId,r.id)?.decode()?:return null
    val listing=places.listing(r.bookId,r.placeId)?:return null
    if(places.get(r.bookId,r.placeId)?.currentRevisionId!=r.id)return OperatingEvidence("UNKNOWN")
    val local=data.zone?:places.get(r.bookId,r.placeId)?.cityId?.let{dao.city(r.bookId,it)?.zoneId}?:zone
    val manual=places.sources(r.bookId,r.id).any{it.fieldPath=="hours" && it.origin!="GOOGLE_PLACES"}
    val date=data.acquired["current"]?.let{Instant.ofEpochMilli(it).atZone(ZoneId.of(local)).toLocalDate().toString()}
    return OperatingEvidence(listing.business,data.opening,if(manual)"" else data.current,date,listing.delisted!=null,
        if(manual)"" else data.weekly,local,if(manual)null else data.currentState)
}

internal suspend fun TravelRepository.saveSeparate(item:PlaceItem,check:Listing,found:FoundPlace,selected:List<Affected>)=db.withTransaction {
    val b=item.place.bookId
    require(places.get(b,item.place.id)==item.place && places.listing(b,item.place.id)==check)
    require(found.id!=check.externalId){"相同条目请确认更新 / 同じ掲載情報は更新してください"}
    val added=saveFound(b,found)
    val rev=places.revisions(b,added.id).first().first()
    require(rev.fields.address==found.fields.address && rev.fields.geo()==found.fields.geo()){
        "已收藏的分店位置不一致，请先核对 / 保存済みの支店の位置を確認してください"
    }
    relocate(item.place,added,rev,selected)
    places.save(check.copy(result="SEPARATE"))
}

private suspend fun TravelRepository.relocate(previous:Place,destination:Place,rev:PlaceRevision,selected:List<Affected>) {
    val b=previous.bookId
    require(selected.all{!it.protected && it.trip.bookId==b && it.stop.place==previous.id})
    selected.groupBy{it.trip}.forEach{(snapshot,rows)->
        val t=editableTrip(b,snapshot.activityId)
        require(t==snapshot){"旅行有变化，请重新核对 / 旅程が変わりました。再確認してください"}
        val p=readWork(t)
        val ids=rows.map{it.stop.id}
        require(rows.all{it.stop in p.nodes && it.stop.revision==previous.currentRevisionId &&
            p.facts.none{fact->fact.node==it.stop.id} && it.stop.order==null &&
            it.stop.date>=LocalDate.now(ledger.clock.withZone(ZoneId.of(it.stop.zone?:t.defaultZone))).toString()})
        val f=rev.fields
        val nodes=p.nodes.map{n->if(n.id !in ids)n else n.copy(title=f.name,place=destination.id,revision=rev.id,
            opens=f.hours,closed=f.closed,photos=emptyList(),area=destination.cityId.orEmpty(),business=evidence(rev,n.zone?:t.defaultZone))}
        val revised=p.copy(nodes=nodes,moves=p.moves.map{m->
            if(m.from in ids || m.to in ids)m.copy(active=false,origin=null,destination=null) else m})
        val state=state(b,t.activityId)
        require(applyPlan(previewPlan(state,revised,"BEFORE_REPLACE")))
    }
}

private fun routeSelection(id:String)=OutboundSelection(Use.ROUTE,id,setOf("coordinates"),
    sensitive=setOf("coordinates"),targetService="google")

// A city typed in the app can carry a localized name instead of an ISO country code.
private val countryCodes by lazy {
    val names=listOf(java.util.Locale.JAPANESE,java.util.Locale.SIMPLIFIED_CHINESE,java.util.Locale.ENGLISH)
    buildMap {
        for(code in java.util.Locale.getISOCountries()){
            val locale=java.util.Locale.Builder().setRegion(code).build()
            put(code,code)
            for(language in names)put(locale.getDisplayCountry(language).uppercase(),code)
        }
    }
}

internal data class RouteSite(val endpoint:MapEndpoint?,val problem:RouteProblem?=null,val needsCity:PlaceItem?=null)

internal suspend fun TravelRepository.routeSite(item:PlaceItem?,revision:String?):RouteSite {
    val missing=RouteSite(null,RouteProblem.MISSING_POINT)
    val place=item?.place?:return missing
    val book=place.bookId
    val id=revision?:place.currentRevisionId
    val rev=places.pinned(book,listOf(id)).singleOrNull()?.takeIf{it.placeId==place.id}?:return missing
    val point=rev.fields.geo()?:return missing
    if(project(rev,routeSelection(id)).fields.isEmpty())return RouteSite(null,RouteProblem.RIGHTS)
    val explicit=places.detail(book,id)?.decode()?.country?.takeIf{it.isNotBlank()}
    val country=explicit?.uppercase()?:place.cityId?.let{dao.city(book,it)?.country?.trim()?.uppercase()?.let(countryCodes::get)}
    val endpoint=MapEndpoint(point,country,setOf(TravelService.GOOGLE_ROUTES))
    return if(country==null)RouteSite(endpoint,RouteProblem.COUNTRY,item)else RouteSite(endpoint)
}

internal suspend fun TravelRepository.assignPlaceCity(place:Place,city:City)=db.withTransaction {
    require(place.bookId==city.bookId && places.get(place.bookId,place.id)==place){"地点已变更 / 場所情報が変更されました"}
    if(dao.city(city.bookId,city.id)==null)saveCity(city)
    places.save(place.copy(cityId=city.id,rev=place.rev+1,updatedAt=ledger.clock.millis()))
}

internal suspend fun TravelRepository.googleEndpoint(item:PlaceItem?,revision:String?)=routeSite(item,revision).endpoint

internal fun FoundPlace.googleEndpoint():MapEndpoint? {
    val point=fields.geo()?:return null
    val source=ProjectedField("coordinates",fields.values().getValue("coordinates"),id,"GOOGLE_PLACES","Google Maps",
        TravelProjection.uses("GOOGLE_PLACES"),true,"Places-D1")
    if(TravelProjection.project(listOf(source),routeSelection(id)).fields.isEmpty())return null
    return MapEndpoint(point,extra.country?.uppercase(),setOf(TravelService.GOOGLE_ROUTES))
}
