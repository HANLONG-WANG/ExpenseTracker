package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.MerchantLocationEntity
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first

/** A review exists only in memory; a raw search hit never owns a provider ID. */
internal data class MatchSide(
    val item:PlaceItem,val binding:Listing?,val favorites:List<Favorite>,val tags:List<PlaceTag>,
    val links:List<PlaceMerchant>,val branches:List<MerchantLocationEntity>,
    val future:List<Affected>,val visits:Int,val assets:Int
)
internal data class PlaceMatch(
    val original:MatchSide,val duplicate:MatchSide?,val details:FoundPlace?,val former:List<Listing>
){
    val future get()=(if(details==null)emptyList() else original.future)+duplicate?.future.orEmpty()
    val branches get()=if(duplicate==null)emptyList() else listOf(original,duplicate).filterNotNull().flatMap{it.links}.mapNotNull{it.locationId}.distinct()
    val preferences get()=buildMap<String,Pair<Preference,Preference>>{
        val other=duplicate?:return@buildMap
        put("",original.item.place.preference to other.item.place.preference)
        for(f in original.favorites)other.favorites.find{it.activityId==f.activityId}?.let{
            put(f.activityId,f.preference to it.preference)
        }
    }
}

/** No implicit yes to losing either a price unit or a note. The price and its basis
 * are one choice. Scope "" is personal; the remaining choices are per trip. */
internal enum class PrivatePart { PRIORITY, MINUTES, ESTIMATE, RESERVATION, NOTE }
internal data class PrivateChoice(val activity:String,val field:PrivatePart)
internal data class MatchDecision(
    val acceptedId:String, val mergeId:String?=null,
    val replace:Set<String> = emptySet(),val move:List<Affected> = emptyList(),
    val takeOther:Map<PrivateChoice,Boolean> = emptyMap(),val branch:String?=null,
    val city:String?=null
)

internal fun Preference.conflictsWith(other:Preference)=buildSet{
    if(priority!=0 && other.priority!=0 && priority!=other.priority)add(PrivatePart.PRIORITY)
    if(minutes!=null && other.minutes!=null && minutes!=other.minutes)add(PrivatePart.MINUTES)
    if(estimate!=null && other.estimate!=null &&
        (estimate!=other.estimate || priceUnit!=other.priceUnit || partySize!=other.partySize))add(PrivatePart.ESTIMATE)
    if(reservation.isNotBlank() && other.reservation.isNotBlank() && reservation!=other.reservation)add(PrivatePart.RESERVATION)
    if(note.isNotBlank() && other.note.isNotBlank() && note!=other.note)add(PrivatePart.NOTE)
}

internal fun Preference.combineWith(other:Preference,scope:String,choices:Map<PrivateChoice,Boolean>):Preference {
    val conflicts=conflictsWith(other)
    fun take(field:PrivatePart,empty:Boolean)=if(field in conflicts)
        requireNotNull(choices[PrivateChoice(scope,field)]){"请选择要保留的偏好 / 残す情報を選んでください"} else empty
    val price=if(take(PrivatePart.ESTIMATE,estimate==null && other.estimate!=null))other else this
    return copy(liked=liked || other.liked,
        priority=if(take(PrivatePart.PRIORITY,priority==0))other.priority else priority,
        minutes=if(take(PrivatePart.MINUTES,minutes==null))other.minutes else minutes,
        estimate=price.estimate,priceUnit=price.priceUnit,partySize=price.partySize,
        reservation=if(take(PrivatePart.RESERVATION,reservation.isBlank()))other.reservation else reservation,
        note=if(take(PrivatePart.NOTE,note.isBlank()))other.note else note).also{it.validate()}
}

private suspend fun TravelRepository.matchSide(b:String,id:String):MatchSide {
    places.requireRoot(b,id)
    val p=requireNotNull(places.get(b,id))
    val current=places.pinned(b,listOf(p.currentRevisionId)).single()
    require(current.placeId==id)
    val links=places.links(b,id).sortedBy{it.matchKey}
    val branches=links.mapNotNull{it.locationId}.map{requireNotNull(ledger.dao.merchantLocation(b,it))}
    return MatchSide(PlaceItem(p,current.fields),places.listing(b,id),places.holders(b,id).sortedBy{it.activityId},
        places.allTags(b,id),links,branches,
        affected(p).sortedWith(compareBy({it.trip.activityId},{it.stop.id})),
        places.familyVisits(b,id).first().size,places.familyAssets(b,id).size)
}

/** Call only with verified details, or an explicit local pair. An occupied ID
 * produces a second side of the preview, not a new place or a reassignment. */
internal suspend fun TravelRepository.previewMatch(item:PlaceItem,details:FoundPlace?=null,localOther:String?=null):PlaceMatch =
    db.withTransaction {
        val (b,id)=item.place
        val own=matchSide(b,id)
        require(own.item==item){"地点已变更，请重新核对 / 場所の情報が変更されました"}
        require((details==null)!=(localOther==null))
        val duplicate=if(details!=null){
            require(details.id.isNotBlank() && details.fields.name.isNotBlank() && details.moved==null){
                "请核实当前分店 / 現在の店舗を確認してください"
            }
            places.byGoogle(b,details.id)?.placeId?.takeIf{it!=id}
        } else requireNotNull(localOther).also{require(it!=id)}
        val other=duplicate?.let{matchSide(b,it)}
        // An offline merge cannot authenticate a transfer to another identity.
        // Keep the linked record and make the direction explicit in the review.
        if(details==null && own.binding==null && other?.binding!=null)
            return@withTransaction PlaceMatch(other,own,null,emptyList())
        PlaceMatch(own,other,details,details?.let{places.former(b,it.id)}.orEmpty())
    }

/** Re-read the pair and owner in the write transaction. A concurrent save,
 * edit, refresh or new dependency requires fresh confirmation. */
internal suspend fun TravelRepository.commitMatch(review:PlaceMatch,choice:MatchDecision,
    photos:List<Pair<Incoming,String>> = emptyList()):Place=withTravelFiles{created->
    val own=review.original
    val other=review.duplicate
    val answer=review.details
    val current=own.item.place
    val (b,id)=current
    val retiring=other?.item?.place
    require(choice.acceptedId==(answer?.id?:id) && choice.mergeId==retiring?.id){
        "请先确认是否合并 / 統合するか確認してください"
    }
    require(previewMatch(own.item,answer,retiring?.id?.takeIf{answer==null})==review){
        "地点或关联已变更，请重新核对 / 場所または関連情報が変更されました"
    }
    require(choice.move.all{it in review.future && !it.protected})
    val time=ledger.clock.millis()
    val resolved=review.preferences.mapValues{(scope,both)->both.first.combineWith(both.second,scope,choice.takeOther)}
    val branches=review.branches
    val branch=if(branches.size>1)requireNotNull(choice.branch?.takeIf{it in branches}){
        "请选择要保留的分店 / 残す店舗を選んでください"
    }else branches.singleOrNull()
    val cities=listOfNotNull(current.cityId,retiring?.cityId).distinct()
    val city=if(cities.size>1)requireNotNull(choice.city?.takeIf{it in cities}){
        "请选择保留的城市 / 残す都市を選んでください"
    }else cities.singleOrNull()

    other?.binding?.let{provider->
        require(if(answer==null)own.binding!=null else provider.externalId==answer.id)
        places.save(provider.copy(activeId=null,activePlace=null,result="SUPERSEDED"))
    }
    val linked=if(answer==null)current else {
        val keys=answer.fields.values().keys
        require(choice.replace.all{it in keys})
        // Existing values and provenance win unless explicitly replaced.
        val keep=own.item.fields.values().keys-choice.replace
        saveFound(b,answer,item=own.item,check=own.binding,keep=keep,reviewedMatch=true)
    }
    val root=if(retiring==null)linked else linked.copy(cityId=city,
        preference=resolved.getValue(""),
        state=if("SAVED" in setOf(current.state,retiring.state))"SAVED" else current.state,
        rev=linked.rev+1,updatedAt=time).also{places.save(it)}

    if(choice.move.isNotEmpty()){
        val revision=places.pinned(b,listOf(root.currentRevisionId)).single()
        relocateReviewed(review,root,revision,choice.move)
    }
    if(other!=null && retiring!=null){
        val changed=mutableSetOf<String>()
        for(f in other.favorites){
            val existing=own.favorites.singleOrNull{it.activityId==f.activityId}
            // Removing first releases the scoped uid. The old travel tags were
            // read in the checked snapshot before ON DELETE CASCADE.
            places.remove(f)
            val next=existing?:f.copy(placeId=id)
            places.save(next.copy(preference=resolved[f.activityId]?:next.preference,rev=next.rev+1,updatedAt=time))
            changed+=f.activityId
        }
        val known=own.tags.map{Triple(it.scope,it.kind,it.normalized)}.toSet()
        places.tag(other.tags.filter{Triple(it.scope,it.kind,it.normalized) !in known}.map{it.copy(placeId=id)})
        places.clearTags(b,"",retiring.id)
        val retained=own.links.map{it.matchKey}.toSet()
        for(link in own.links)if(link.locationId!=null && link.locationId!=branch)places.unlink(link)
        for(link in other.links){
            places.unlink(link)
            if(link.matchKey !in retained && (link.locationId==null || link.locationId==branch))
                places.link(link.copy(placeId=id,confirmedAt=time))
        }
        // No edits to historic versions, visits, allocations, asset identity or receipts.
        places.save(retiring.copy(state="ARCHIVED",rev=retiring.rev+1,updatedAt=time))
        places.retarget(b,retiring.id,id)
        places.alias(PlaceAlias(b,retiring.id,id))
        changed.forEach{a->touch(requireNotNull(dao.trip(b,a)))}
    }
    attachSearchPhotos(root,photos,created)
    root
}

internal suspend fun TravelRepository.saveSearch(book:String,found:FoundPlace,trip:Trip?,former:FormerReview?,
    photos:List<Pair<Incoming,String>>):Place=withTravelFiles{created->
    val saved=saveFound(book,found,trip,former=former)
    attachSearchPhotos(saved,photos,created)
    saved
}

private suspend fun TravelRepository.attachSearchPhotos(place:Place,photos:List<Pair<Incoming,String>>,
    created:MutableMap<java.io.File,Pair<String,String>>){
    val (b,id)=place
    for((input,credit) in photos){
        val file=input.files.single()
        require(file.mime.startsWith("image/") && credit.isNotBlank() && input.text==null)
        val known=places.familyAssets(b,id).any{asset->asset.origin=="GOOGLE_PLACES" &&
            asset.fileId?.let{ledger.dao.file(b,it)?.checksum}==file.checksum}
        if(!known)adoptChecked(input,FileTarget(b,placeId=id,kind="PHOTO"),credit,created)
    }
}

/** Only checked, still mutable future stops can move. All selected stops in an
 * activity participate in one preview, even when they came from both places. */
private suspend fun TravelRepository.relocateReviewed(review:PlaceMatch,root:Place,revision:PlaceRevision,selection:List<Affected>){
    val b=root.bookId
    val originals=listOfNotNull(review.original,review.duplicate).associateBy{it.item.place.id}
    for((snapshot,rows) in selection.groupBy{it.trip}){
        val t=editableTrip(b,snapshot.activityId)
        require(t==snapshot){"行程已变化 / 旅程が変わりました"}
        val state=state(b,t.activityId)
        val p=state.plan
        val ids=rows.map{it.stop.id}.toSet()
        val f=revision.fields
        val nodes=p.nodes.map{n->
            if(n.id !in ids)return@map n
            val old=originals.getValue(requireNotNull(n.place)).item
            require(n.revision==old.place.currentRevisionId && rows.any{it.stop==n})
            n.copy(place=root.id,revision=revision.id,title=if(n.title==old.fields.name)f.name else n.title,
                opens=if(n.opens==old.fields.hours)f.hours else n.opens,
                closed=if(n.closed==old.fields.closed)f.closed else n.closed,
                area=root.cityId.orEmpty(),business=evidence(revision,n.zone?:t.defaultZone))
        }
        val moves=p.moves.map{m->if(m.from in ids || m.to in ids)m.copy(active=false,origin=null,destination=null)else m}
        applyRelocation(state,p.copy(nodes=nodes,moves=moves),ids)
    }
}

/** Reuse is a distinct, explicit choice. Never create a replacement if ownership changed. */
internal suspend fun TravelRepository.useMatchedOwner(review:PlaceMatch,trip:Trip?)=db.withTransaction{
    val details=requireNotNull(review.details)
    val other=requireNotNull(review.duplicate)
    val original=review.original.item
    require(previewMatch(original,details)==review){"条目归属已变化，请重新核对 / 連携先を再確認してください"}
    val p=other.item.place
    require(other.binding?.delisted==null && other.binding?.moved==null)
    if(trip!=null){
        require(trip.bookId==p.bookId && editableTrip(trip.bookId,trip.activityId).tripUuid==trip.tripUuid)
        addFavorites(p.bookId,trip.activityId,listOf(p.id))
    }else if(p.state!="SAVED")places.save(p.copy(state="SAVED",rev=p.rev+1,updatedAt=ledger.clock.millis()))
}
