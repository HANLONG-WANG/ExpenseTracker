package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.command.*
import kotlinx.serialization.encodeToString
import com.yohaku.expensetracker.data.backup.BackupArchive
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.io.File

internal fun PortablePlace.values():PlaceFields {
    val data=fields.associate{it.path to it.value}
    fun f(key:String)=data[key].orEmpty()
    val xy=data["coordinates"]?.split(",")?.map{it.toInt()}
    require(xy==null||xy.size==2)
    return PlaceFields(f("name").ifBlank{"#"+version.take(8)},f("localName"),f("category"),f("address"),
        xy?.first(),xy?.last(),f("phone"),f("website"),f("mapUri"),f("hours"),f("closed"),f("guide"))
}

internal val allPlaceFields=setOf("name","localName","category","address","coordinates","phone","website","mapUri",
    "hours","closed","guide","rating","ratingCount","currentHours")+(0..9).map{"reviews/$it"}

internal suspend fun TravelRepository.locations(t:Trip,plans:List<Itinerary>,favorites:Boolean=true):List<PlaceRevision>{
    val ids=linkedSetOf<String>()
    val revisions=linkedSetOf<String>()
    for(p in plans){
        for(d in p.days)ids+=listOfNotNull(d.origin,d.destination).filter{it.isNotBlank()}
        for(n in p.nodes+p.orders.mapNotNull{it.original}){
            n.revision?.let{revisions+=it}
            n.exitPlace?.let{ids+=it}
        }
        for(o in p.orders){
            o.revision?.let{revisions+=it}
            for(s in o.segments)revisions+=listOfNotNull(s.originRev,s.destinationRev)
        }
    }
    if(favorites)ids+=places.favorites(t.bookId,t.activityId).first().map{it.placeId}
    for(id in ids)places.get(t.bookId,id)?.let{revisions+=it.currentRevisionId}
    return revisions.chunked(400).flatMap{places.pinned(t.bookId,it)}
}

/** A displayed historical revision is a read-only reference. Never follow an alias to a newer revision. */
internal suspend fun TravelRepository.withPinned(b:String,visible:List<PlaceRevision>,selected:Set<String>):List<PlaceRevision>{
    val missing=selected-visible.map{it.id}.toSet()
    if(missing.isEmpty())return visible
    val rows=missing.chunked(400).flatMap{places.pinned(b,it)}
    require(rows.size==missing.size){"地点版本已变化，请重新选择 / 場所の版が変わりました。選び直してください"}
    return visible+rows
}

internal fun Asset.authorize(purpose:Use,confirmed:Boolean,risk:Boolean):Boolean {
    if(!confirmed||attribution.isBlank())return false
    // A separate per-file authorization permits a personal original, never a provider override.
    if(origin=="MATERIAL")return purpose in setOf(Use.TRIP,Use.CLOUD,Use.PDF,Use.IMAGE,Use.PUBLIC)
    val f=ProjectedField("original",id,uid,origin,attribution,uses,true)
    return TravelProjection.project(listOf(f),OutboundSelection(purpose,uid,setOf("original"),setOf("original"),risk)).fields.isNotEmpty()
}

internal fun anonymousTitle(rev:String)="#"+rev.take(8)

internal fun Itinerary.portable(scope:TripScope,projection:SharedPlaces,members:Map<String,String>,categories:Map<String,String>):Itinerary{
    fun note(id:String,v:String)=if(id in scope.notes)projection.checked(v)else ""
    fun number(id:String,v:String)=if(id in scope.references)projection.checked(v)else ""
    fun title(value:String,rev:String?)=projection.title(value,rev,anonymousTitle(rev.orEmpty()))
    fun stopTitle(n:Stop):String{
        val segment=n.segment?.let{id->orders.find{it.id==n.order}?.segments?.find{it.id==id}}?:return title(n.title,n.revision)
        val to=title(segment.to,segment.destinationRev)
        return if(n.kind=="ARRIVAL")to else title(segment.from,segment.originRev)+" → "+to
    }
    fun stop(n:Stop)=n.copy(title=stopTitle(n),note=note(n.id,n.note),photos=n.photos.filter(scope.assets::contains),
        business=null,area=n.area,
        opens=n.opens.takeIf{n.revision==null||"hours" in scope.fields[n.revision].orEmpty()}.orEmpty(),
        closes=n.closes.takeIf{n.revision==null||"hours" in scope.fields[n.revision].orEmpty()}.orEmpty(),
        closed=n.closed.takeIf{n.revision==null||"closed" in scope.fields[n.revision].orEmpty()}.orEmpty(),
        lastEntry=n.lastEntry.takeIf{n.revision==null||"hours" in scope.fields[n.revision].orEmpty()}.orEmpty(),skipped=false)
    val cleanedOrders=orders.map{o->
        o.copy(title=title(o.title,o.revision),people=o.people.map(members::getValue),state=when{
            o.confirmed->"PENDING";else->o.state
        },note=note(o.id,o.note),reference=number(o.id,o.reference),phone=number(o.id,o.phone),address=number(o.id,o.address),
            website=number(o.id,o.website),terms=note(o.id,o.terms),detail=note(o.id,o.detail),
            stay=o.stay?.let{s->s.copy(room=number(o.id,s.room),breakfast=note(o.id,s.breakfast),late=note(o.id,s.late),storage=note(o.id,s.storage))},
            provider=projection.checked(o.provider),fields=if(o.id in scope.references)o.fields.mapValues{projection.checked(it.value)} else emptyMap(),original=o.original?.let(::stop),
            assets=o.assets.filter(scope.assets::contains),segments=o.segments.map{s->s.copy(
                operator=projection.checked(s.operator),from=title(s.from,s.originRev),to=title(s.to,s.destinationRev),
                state=s.state?.takeIf{it=="CANCELLED"},seats=if(o.id in scope.references)s.seats.mapKeys{members.getValue(it.key)}.mapValues{projection.checked(it.value)}else emptyMap(),
                details=(if(o.id in scope.references)s.details else s.details.filterKeys{it in setOf("train","flight","service","line","platform","direction","terminal","arrivalTerminal","transfer")}).mapValues{projection.checked(it.value)})})
    }
    val cleanedNodes=nodes.map(::stop)
    val labels=nodes.associate{it.id to it.revision}+orders.associate{it.id to it.revision}
    return copy(days=days.map{it.copy(title=projection.checked(it.title),note=note(it.date,it.note),resumeAt=null,resumeBefore=null)},nodes=cleanedNodes,
        history=emptyList(),facts=emptyList(),orders=cleanedOrders,
        selected=selected.filterValues{it in scope.versions},branchDays=branchDays.filterKeys{it in scope.versions},
        moves=moves.map{it.copy(summary=note(it.id,it.summary),transit=emptyList())},costs=costs.map{c->
            c.copy(title=title(c.title,labels[c.target]),categoryName=projection.checked(c.categoryName),category=c.category?.let(categories::get),quote=c.quote.copy(portions=c.quote.portions.map{p->
                p.copy(payer=p.payer?.let(members::getValue),shares=p.shares.mapKeys{members.getValue(it.key)},declared=0,paidDate=null)
            }))
        },tickets=tickets.map{t->t.copy(name=projection.checked(t.name),coverage=projection.checked(t.coverage),region=projection.checked(t.region),account=null,activated=null,activation=number(t.id,t.activation),
            state=if(t.state=="VOID")"VOID" else "CANDIDATE",url=number(t.id,t.url),instructions=note(t.id,t.instructions),
            people=t.people.map(members::getValue),proofs=t.proofs.filter{it.asset in scope.assets}.map{it.copy(member=it.member?.let(members::getValue))},
            uses=t.uses.map{it.copy(member=members.getValue(it.member),usedAt=null)})})
}

suspend fun TravelRepository.writeTrip(t:Trip,scope:TripScope,file:File,purpose:Use=Use.TRIP,rememberExport:Boolean=true):TripPackage=
    writeProjectedTrip(t,scope,file,purpose,rememberExport,null)

internal suspend fun TravelRepository.writeProjectedTrip(t:Trip,scope:TripScope,file:File,purpose:Use,rememberExport:Boolean,
    reviewName:NameReview?,allowed:Set<String>?=null):TripPackage=withContext(Dispatchers.IO){
    ledger.mediaWrites.withLock {
        val (b,a)=t
        val source=db.withTransaction{
            require(editableTrip(b,a)==t)
            val details=details(b,a)!!
            val activity=ledger.dao.activity(b,a)!!
            val now=ledger.clock.millis()
            val work=readWork(t)
            val versions=linkedMapOf(TripEdition(CURRENT,"WORK","",now,t.planRev,emptyList(),null,"","") to work)
            for(e in state(b,a).versions.filter{it.id in scope.versions}){
                versions[TripEdition(e.id,e.reason,e.name,e.at,e.revision,e.scope().toList(),e.groupId,e.period,"")]=version(t,e.id)
            }
            require(versions.size==scope.versions.size+1)
            val tripAssets=places.assets(b,a).first()
            val pinned=withPinned(b,locations(t,versions.values.toList()),allowed.orEmpty())
            val extra=tripAssets.filter{it.id in scope.assets}.mapNotNull{it.placeId}.distinct().filter{place->pinned.none{it.placeId==place}}
            val revs=pinned+extra.mapNotNull{places.get(b,it)?.currentRevisionId}.chunked(400).flatMap{places.pinned(b,it)}
            val tags=places.tags(b,a).first()
            val favorites=places.favorites(b,a).first()
            val disclosure=if(allowed==null)scope else scope.copy(fields=scope.fields+
                revs.filter{it.id !in allowed}.associate{it.id to emptySet<String>()})
            val view=sharing(revs,disclosure,purpose,reviewName)
            val required=locations(t,versions.values.toList(),false).map{it.id}.toSet()+extra.mapNotNull{places.get(b,it)?.currentRevisionId}
            val locations=revs.filter{it.id in required||!view.fields[it.id].isNullOrEmpty()}.map{r->
                val fields=view.fields.getValue(r.id)
                val favorite=favorites.find{it.placeId==r.placeId&&places.get(b,r.placeId)?.currentRevisionId==r.id}
                val groups=Tags.from(tags,r.placeId)
                PortablePlace(r.placeId,r.id,fields,favorite?.takeIf{fields.isNotEmpty()}?.preference?.let{it.copy(
                    note=if(r.id in scope.notes)view.checked(it.note) else "",reservation=if(r.id in scope.references)view.checked(it.reservation) else "")},
                    if(fields.isEmpty())emptyList()else groups.tags.map(view::checked),if(fields.isEmpty())emptyList()else groups.groups.map(view::checked),if(fields.any{it.origin=="GOOGLE_PLACES"})places.listing(b,r.placeId)?.delisted else null)
            }
            // Do not list the versions of omitted favourites in a cloud manifest.
            val selectedScope=scope.copy(fields=if(purpose==Use.CLOUD)view.masks.filterKeys{key->key in required||!view.fields[key].isNullOrEmpty()}else view.masks)
            val referenced=versions.values.flatMap{plan->plan.orders.flatMap{it.people+it.segments.flatMap{s->s.seats.keys}}+
                plan.tickets.flatMap{it.people+it.proofs.mapNotNull{q->q.member}+it.uses.map{u->u.member}}+plan.costs.flatMap{it.quote.portions.flatMap{p->p.shares.keys+listOfNotNull(p.payer)}}}.toSet()
            val members=details.members.filter{it.active||it.id in referenced}.associate{it.id to it.uid}
            val categories=versions.values.flatMap{it.costs}.mapNotNull{it.category}.distinct().associateWith{
                com.yohaku.expensetracker.data.command.sha256(t.tripUuid+it)
            }
            val hints=categories.entries.associate{(id,key)->key to (ledger.dao.category(b,id)?.name?:versions.values.flatMap{it.costs}.first{it.category==id}.categoryName)}
            val prep=dao.preparation(b,a)?.read()?:Preparation()
            val header=TripHeader(view.checked(activity.name),activity.startDate,activity.endDate,t.defaultZone,t.budgetBasis,work.base,activity.budgetMinor,
                members.values.toList(),details.cities.map{DestinationInfo(it.id,view.checked(it.name),view.checked(it.country),view.checked(it.region),it.zoneId)},t.defaultMode,
                t.startTime,t.stayMinutes,t.walkLimit,t.walkPreference,prep.copy(enabled=false,reviewed=emptySet(),items=prep.items.map{it.copy(title=view.checked(it.title),group=view.checked(it.group))}),locations,hints.mapValues{view.checked(it.value)})
            val origin=if(purpose==Use.TRIP)exchange.lineage(b,t.tripUuid)else null
            val manifest=TripManifest(tripUuid=t.tripUuid,exportId=uid(),exportedAt=now,baseRevision=t.revision,baseRootHash=origin?.rootHash,scope=selectedScope,
                selectedVersions=versions.keys.map{it.uid},entries=emptyList())
            val blobs=mutableMapOf<String,File>()
            val available=tripAssets+places.assets(b,null).first().filter{asset->revs.any{it.placeId==asset.placeId}}
            val assets=available.filter{it.id in scope.assets}.map{asset->
                require(asset.authorize(purpose,scope.originalsConfirmed,scope.risk)){"请核对原件授权 / 原本の権利を確認してください"}
                val blob=asset.fileId?.let{requireNotNull(ledger.dao.file(b,it))}
                val path=blob?.let{ledger.mediaFile(it)}?:File.createTempFile("note-",".txt",file.parentFile).apply{writeText(asset.text!!)}
                if(asset.mime in setOf("image/jpeg","image/webp","image/png","image/heic")){
                    val metadata=android.media.ExifInterface(path.path)
                    val gps=FloatArray(2)
                    require(!metadata.getLatLong(gps)&&metadata.getAttribute(android.media.ExifInterface.TAG_IMAGE_DESCRIPTION)?.let{it==view.checked(it)}!=false){
                        "${asset.originalName} · 图片含定位或未选地点，请先去除元数据或排除原件 / 位置情報を削除するか原本を除外してください"}
                }
                if(blob==null||asset.mime.startsWith("text/"))view.checkText(path,asset.originalName)
                if(asset.origin=="GOOGLE_PLACES")view.checked(asset.attribution)
                val sha=BackupArchive.sha256(path)
                require(blob==null||blob.size==path.length()&&blob.checksum==sha)
                blobs[sha]=path
                TripAsset(asset.id,view.checked(asset.originalName).substringAfterLast('/').substringAfterLast('\\'),asset.mime,path.length(),sha,
                    asset.kind,asset.placeId,asset.date,asset.origin,asset.attribution,asset.uses,blob==null)
            }
            val result=TripPackage(manifest,header,versions.mapKeys{it.key.copy(name=view.checked(it.key.name))}.mapValues{it.value.portable(selectedScope,view,members,categories)},assets,blobs)
            if(origin==null)result else result.returnKeys(origin.batch().keys,members,categories)
        }
        val manifest=TripArchive.write(source,file)
        val packet=source.copy(manifest=manifest)
        if(purpose==Use.TRIP&&rememberExport)recordExport(t,packet)
        packet
    }
}

internal suspend fun TravelRepository.recordExport(t:Trip,packet:TripPackage)=db.withTransaction{
    val m=packet.manifest
    require(dao.trip(t.bookId,t.activityId)?.tripUuid==t.tripUuid)
    if(exchange.exportBase(t.bookId,t.tripUuid,m.rootHash)!=null)return@withTransaction
    val origin=exchange.lineage(t.bookId,t.tripUuid)?.takeIf{it.rootHash==m.baseRootHash}?.batch()?.keys?:IdMap()
    val h=packet.header
    fun binding(keys:List<String>,known:Map<String,String>)=keys.associateWith{known[it]?:it}
    val members=dao.members(t.bookId,t.activityId).associate{it.uid to it.id}+origin.people
    val categories=readWork(t).costs.mapNotNull{it.category}.associateBy{sha256(t.tripUuid+it)}+origin.categories
    val ids=IdMap(members.filterKeys{it in h.members},binding(h.places.map{it.uid},origin.places),
        binding(h.places.map{it.version},origin.revisions),binding(packet.assets.map{it.uid},origin.files),
        binding(h.cities.map{it.uid},origin.cities),categories.filterKeys{it in h.categories})
    val data=ExportBaseline(packet.work,h.prep,ids)
    exchange.insert(ExchangeRow(t.bookId,uid(),t.tripUuid,t.tripUuid,t.activityId,m.exportId,m.rootHash,"EXPORT",m.exportedAt,
        packet.header.name,"EXPORTED",storeCommandJson(commandJson.encodeToString(data))))
}

@kotlinx.serialization.Serializable
internal data class ExportBaseline(val plan:Itinerary,val prep:Preparation,val ids:IdMap=IdMap())

/** Restoration gives each local record its own key. Preserve the source identity only on
 * the wire, so the other book can recognize the objects in its own export projection. */
private fun TripPackage.returnKeys(keys:IdMap,members:Map<String,String>,categories:Map<String,String>):TripPackage{
    fun reverse(values:Map<String,String>,source:Map<String,String>):Map<String,String>{
        val original=source.entries.associate{it.value to it.key}
        return values.entries.associate{(local,current)->current to (original[local]?:current)}
    }
    fun invert(values:List<String>,source:Map<String,String>)=reverse(values.associateWith{it},source)
    val h=header
    val people=reverse(members,keys.people)
    val hints=reverse(categories,keys.categories)
    val cities=invert(h.cities.map{it.uid},keys.cities)
    val places=invert(h.places.map{it.uid},keys.places)
    val revisions=invert(h.places.map{it.version},keys.revisions)
    val files=invert(assets.map{it.uid},keys.files)
    val s=manifest.scope
    fun remap(ids:Set<String>)=ids.map{revisions[it]?:it}.toSet()
    return copy(manifest=manifest.copy(scope=s.copy(fields=s.fields.mapKeys{revisions[it.key]?:it.key},
        notes=remap(s.notes),references=remap(s.references),assets=files.values.toSet())),
        header=h.copy(members=h.members.map(people::getValue),categories=h.categories.mapKeys{hints.getValue(it.key)},
            cities=h.cities.map{it.copy(uid=cities.getValue(it.uid))},places=h.places.map{p->
                val version=revisions.getValue(p.version)
                p.copy(uid=places.getValue(p.uid),version=version,fields=p.fields.map{it.copy(version=version)})
            }),
        assets=assets.map{it.copy(uid=files.getValue(it.uid),place=it.place?.let(places::getValue))},
        versions=versions.mapValues{it.value.rekey(people,places,revisions,files,hints,cities,h.currency)})
}
