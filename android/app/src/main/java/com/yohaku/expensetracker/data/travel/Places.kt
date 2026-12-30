package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.time.*
import kotlin.math.roundToInt

val TravelRepository.places get()=db.placeDao()
internal suspend fun TravelRepository.editableTrip(b:String,a:String):Trip {
    val activity=ledger.dao.activity(b,a)
    require(ledger.dao.book(b)!=null && ledger.dao.features(b)?.activityMode==true && activity!=null && activity.deletedAt==null)
    return requireNotNull(ledger.seal(b,a)?.takeIf{it.enabled}){"旅行已关闭 / 旅行プランはオフです"}
}
internal suspend fun TravelRepository.touch(t:Trip) {
    dao.save(t.copy(revision=t.revision+1,updatedAt=ledger.clock.millis()))
}

data class Tags(val tags:List<String> = emptyList(),val groups:List<String> = emptyList()) {
    fun rows(b:String,p:String,a:String?)=listOf("TAG" to tags,"GROUP" to groups).flatMap{(kind,names)->
        names.map{it.trim()}.filter{it.isNotEmpty()}.distinctBy{it.lowercase()}.map{PlaceTag(b,a,p,kind,it)}
    }
    companion object {
        fun from(tags:List<PlaceTag>,p:String)=tags.filter{it.placeId==p}.let{items->
            Tags(items.filter{it.kind=="TAG"}.map{it.label},items.filter{it.kind=="GROUP"}.map{it.label})
        }
    }
}

fun MerchantLocationEntity.asPlace(merchant:String)=PlaceFields(
    name=listOf(merchant,name).distinct().joinToString(" · "),latE7=latitude?.times(1e7)?.roundToInt(),
    lngE7=longitude?.times(1e7)?.roundToInt())

suspend fun TravelRepository.saveCity(city:City):City=db.withTransaction {
    city.validate()
    require(ledger.dao.book(city.bookId)!=null)
    val old=dao.city(city.bookId,city.id)
    if(old!=null)require(city.rev==old.rev && old.source=="USER")
    val updated=if(old==null)city else city.copy(rev=old.rev+1)
    dao.save(updated)
    updated
}

suspend fun TravelRepository.savePlace(b:String,old:Place?,fields:PlaceFields,preference:Preference,tags:Tags,
    city:City?=null,merchant:MerchantEntity?=null,branch:MerchantLocationEntity?=null,addTo:String?=null):Place=db.withTransaction {
    require(ledger.dao.book(b)!=null)
    if(old!=null)places.requireRoot(b,old.id)
    if(old!=null)require(old.bookId==b&&places.get(b,old.id)==old){"地点资料已变更，请重新核对 / 場所の情報が変更されました"}
    fields.validate();preference.validate()
    if(city!=null){
        require(city.bookId==b)
        if(dao.city(b,city.id)==null)saveCity(city)
    }
    if(branch!=null)require(merchant!=null && branch.bookId==b && branch.merchantId==merchant.id && ledger.dao.merchantLocation(b,branch.id)==branch)
    if(merchant!=null)require(merchant.bookId==b && ledger.dao.merchant(b,merchant.id)==merchant)
    val now=ledger.clock.millis()
    val p=old?.id?:uid()
    val previous=old?.let{places.pinned(b,listOf(it.currentRevisionId)).single()}
    val changed=previous?.fields!=fields
    val revision=if(changed)PlaceRevision(b,placeId=p,seq=places.nextSeq(b,p),fields=fields,recordedAt=now)else previous
    val place=old?.copy(preference=preference,cityId=city?.id,currentRevisionId=revision.id,rev=old.rev+1,updatedAt=now)
        ?:Place(b,p,cityId=city?.id,preference=preference,currentRevisionId=revision.id,updatedAt=now)
    places.save(place)
    if(changed){
        val prior=previous?.let{places.sources(b,it.id)}.orEmpty().associateBy{it.fieldPath}
        val previousValues=previous?.fields?.values().orEmpty()
        val merchantValues=merchant?.let{branch?.asPlace(it.name)?:PlaceFields(it.name)}?.values().orEmpty()
        places.insert(revision)
        if(previous!=null){
            val last=previous.fields
            places.detail(b,previous.id)?.let{places.save(it.copy(revisionId=revision.id))}
            if(last.address==fields.address && last.latE7==fields.latE7 && last.lngE7==fields.lngE7){
                places.link(b,p,previous.id,"yahoo")?.let{places.save(it.copy(revisionId=revision.id))}
            }
        }
        places.insert(fields.values().map{(key,value)->
            if(previousValues[key]==value)prior.getValue(key).copy(revisionId=revision.id)
            else {
                val fromMerchant=value==merchantValues[key]
                val origin=if(fromMerchant)"MERCHANT" else "USER"
                FieldSource(b,revision.id,key,origin,now,if(fromMerchant)merchant!!.name else "USER",
                    TravelProjection.uses(origin),if(fromMerchant)"ledger-v1" else "owner-v1",
                    if(fromMerchant)branch?.id?:merchant?.id else null)
            }
        })
        if(previous!=null)updateHours(b,previous,revision)
    }
    if(merchant!=null)linkMerchant(b,p,merchant.id,branch?.id)
    places.clearTags(b,"",p)
    places.tag(tags.rows(b,p,null))
    if(addTo!=null)addFavorites(b,addTo,listOf(p))
    place
}

suspend fun TravelRepository.linkMerchant(b:String,p:String,m:String,location:String?)=db.withTransaction {
    places.requireRoot(b,p)
    require(ledger.dao.merchant(b,m)!=null && places.get(b,p)!=null)
    if(location!=null) {
        require(ledger.dao.merchantLocation(b,location)?.merchantId==m)
        val linked=places.linked(b,location)
        require(linked==null||linked.placeId==p){"该分店已关联其他地点 / この支店はほかの場所と関連付け済みです"}
        if(linked!=null)return@withTransaction
    }
    val link=PlaceMerchant(b,p,m,location,confirmedAt=ledger.clock.millis())
    if(places.links(b,p).none{it.matchKey==link.matchKey})places.link(link)
}

suspend fun TravelRepository.addFavorites(b:String,a:String,ids:List<String>)=db.withTransaction {
    val trip=editableTrip(b,a)
    val existing=places.favorites(b,a).first().map{it.placeId}.toSet()
    val added=ids.map{places.canonical(b,it)}.toSet()-existing
    val personalTags=places.tags(b,"").first().groupBy{it.placeId}
    for(id in added) {
        val place=requireNotNull(places.get(b,id))
        places.save(Favorite(b,a,id,preference=place.preference.copy(note=""),updatedAt=ledger.clock.millis()))
        places.tag(personalTags[id].orEmpty().map{it.copy(activityId=a,scope=a)})
    }
    if(added.isNotEmpty())touch(trip)
}

suspend fun TravelRepository.editFavorite(f:Favorite,preference:Preference?,tags:Tags=Tags())=db.withTransaction {
    val (b,a,p)=f
    val t=editableTrip(b,a)
    require(places.holders(b,p).contains(f)){"收藏已变更 / お気に入りが変更されました"}
    if(preference==null)places.remove(f)
    else {
        preference.validate()
        places.save(f.copy(preference=preference,rev=f.rev+1,updatedAt=ledger.clock.millis()))
        places.clearTags(b,a,p)
        places.tag(tags.rows(b,p,a))
    }
    touch(t)
}

suspend fun TravelRepository.visit(place:Place,a:String?,revision:PlaceRevision,date:String,note:String,city:City?=null,confirmOutside:Boolean=false)=db.withTransaction {
    val b=place.bookId
    val t=a?.let{editableTrip(b,it)}
    require(revision.placeId==place.id && revision.bookId==b && places.get(b,place.id)==place)
    val selected=city?:place.cityId?.let{dao.city(b,it)}
    if(selected!=null){
        require(selected.bookId==b)
        val existing=dao.city(b,selected.id)
        if(existing==null)saveCity(selected) else require(existing==selected)
    }
    val zone=selected?.zoneId?:t?.defaultZone?:ZoneId.systemDefault().id
    require(t==null || date in t.reviewedStart..t.reviewedEnd || confirmOutside){"请核对旅期外的到访 / 旅の期間外の訪問を確認してください"}
    require(LocalDate.parse(date)<=LocalDate.now(ledger.clock.withZone(ZoneId.of(zone)))){"不能提前确认到访 / 未来の訪問は記録できません"}
    places.visit(Visit(b,a,placeId=place.id,revisionId=revision.id,cityId=selected?.id,date=date,zoneId=zone,
        note=note,confirmedAt=ledger.clock.millis()))
    if(t!=null)touch(if(ledger.clock.millis()>=t.departureAt!!)t.withEvidence() else t)
}
suspend fun TravelRepository.undoVisit(v:Visit)=db.withTransaction {
    require(v in places.visits(v.bookId,v.placeId).first())
    if(v.activityId==null)return@withTransaction places.remove(v)
    val t=editableTrip(v.bookId,v.activityId)
    val p=readWork(t)
    val facts=p.facts.filterNot{(it.visit?:it.node)==v.id}
    if(facts!=p.facts)store(t,p.copy(facts=facts))
    places.remove(v);touch(t)
}

data class PlaceRemoval(val place:Place,val favorites:List<Favorite>,val history:List<Visit>,val links:List<PlaceMerchant>,val assets:List<Asset>,val versions:Int,val dependencies:List<PlanRef>,val aliasHeld:Boolean=false) {
    val archiveOnly get()=aliasHeld || dependencies.isNotEmpty() || favorites.isNotEmpty() || history.isNotEmpty() || assets.any{it.activityId!=null}
}
suspend fun TravelRepository.removal(p:Place)=db.withTransaction {
    val (b,id)=p
    require(places.get(b,id)==p)
    PlaceRemoval(p,places.holders(b,id),places.visits(b,id).first(),places.links(b,id),places.placeAssets(b,id),places.revisions(b,id).first().size,plans.places(b,id),places.hasAlias(b,id))
}
suspend fun TravelRepository.remove(review:PlaceRemoval) {
    ledger.mediaWrites.withLock {
        db.withTransaction {
            val p=review.place
            places.requireRoot(p.bookId,p.id)
            require(removal(p)==review){"地点引用已变更 / 場所の参照が変更されました"}
            if(review.archiveOnly)places.save(p.copy(state="ARCHIVED",rev=p.rev+1,updatedAt=ledger.clock.millis()))
            else {
                review.assets.forEach{places.remove(it)}
                places.delete(p)
            }
        }
    }
    if(!review.archiveOnly)ledger.collectUnusedMedia()
}
suspend fun TravelRepository.unarchive(place:Place)=db.withTransaction {
    places.requireRoot(place.bookId,place.id)
    require(places.get(place.bookId,place.id)==place)
    places.save(place.copy(state="SAVED",rev=place.rev+1,updatedAt=ledger.clock.millis()))
}

suspend fun TravelRepository.project(revision:PlaceRevision,request:OutboundSelection):Projection=db.withTransaction {
    val b=revision.bookId
    require(revision in places.revisions(b,revision.placeId).first())
    val fields=revision.fields.values()
    val values=places.sources(b,revision.id).map{source->
        ProjectedField(source.fieldPath,fields.getValue(source.fieldPath),revision.id,source.origin,source.attribution,
            source.uses,source.fieldPath in listOf("address","coordinates","phone"),source.licenseVersion)
    }
    val extra=places.detail(b,revision.id)?.decode()
    val more=buildList {
        if(extra!=null) {
            val attribution=(listOf("Google Maps")+extra.credits).joinToString(" · ")
            fun include(key:String,value:String,credit:String=attribution){
                add(ProjectedField(key,value,revision.id,"GOOGLE_PLACES",credit,TravelProjection.uses("GOOGLE_PLACES"),license="Places-D1"))
            }
            extra.rating?.let{include("rating",it.toString())}
            extra.count?.let{include("ratingCount",it.toString())}
            if(extra.current.isNotBlank())include("currentHours",extra.current)
            extra.reviews.forEachIndexed{i,r->include("reviews/$i",r.text,"$attribution · "+r.author+" · "+r.url)}
        }
    }
    val attributed=values.map{f->
        if(f.origin!="GOOGLE_PLACES"||f.attribution.isBlank()||f.path !in setOf("name","localName")||extra==null)f
        else f.copy(attribution=(listOf(f.attribution)+extra.credits).filter{it.isNotBlank()}.distinct().joinToString(" · "))
    }
    TravelProjection.project(attributed+more,request)
}

/** Batch operations keep per-place notes and prices. Adding groups never replaces individual tags. */
suspend fun TravelRepository.organize(b:String,trip:Trip?,items:List<Place>,labels:Tags,remove:Boolean=false)=db.withTransaction {
    val root=trip?.let{editableTrip(b,it.activityId).also{fresh->require(fresh==it)}}
    val a=root?.activityId
    val favorites=a?.let{places.favorites(b,it).first().associateBy{f->f.placeId}}
    val current=places.tags(b,a.orEmpty()).first().groupBy{it.placeId}
    val now=ledger.clock.millis()
    for(item in items) {
        val p=item.id
        places.requireRoot(b,p)
        require(places.get(b,p)==item){"地点已变更 / 場所が変更されました"}
        val favorite=favorites?.getValue(p)
        if(remove && favorite!=null)places.remove(favorite)
        else {
            if(!remove){
                val keys=current[p].orEmpty().map{it.kind to it.normalized}.toSet()
                places.tag(labels.rows(b,p,a).filter{(it.kind to it.normalized) !in keys})
            }
            if(favorite!=null)places.save(favorite.copy(rev=favorite.rev+1,updatedAt=now))
            else places.save(item.copy(state=if(remove)"ARCHIVED" else item.state,rev=item.rev+1,updatedAt=now))
        }
    }
    if(root!=null)touch(root)
}
