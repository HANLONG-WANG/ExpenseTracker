package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.domain.travel.*

internal fun TravelWork.removedBy(other:TravelWork):Set<String> = buildSet{
    for(n in plan.nodes)if(other.plan.nodes.none{it.id==n.id})add("node/"+n.id)
    for(m in plan.moves)if(other.plan.moves.none{it.id==m.id})add("move/"+m.id)
    for(c in plan.costs)if(other.plan.costs.none{it.id==c.id})add("cost/"+c.id)
}

/** Bring back the changed public fields on top of the private submission, never the stripped copy. */
internal fun Stop.returnedTitle(sent:String?,received:String)=if(sent==received)title else received

// A returned place reference selects a local revision, never the current favourite or
// the redacted hours in the packet. bind() resolves area and listing evidence at write time.
internal fun Stop.returnedSite(previous:Stop?,local:PlaceRevision?):Stop{
    if(place==previous?.place&&revision==previous?.revision)return this
    require(local==null||local.id==revision&&local.placeId==place)
    return copy(area="",business=null,opens=local?.fields?.hours.orEmpty(),closed=local?.fields?.closed.orEmpty(),
        closes="",lastEntry="")
}

internal suspend fun TravelRepository.packageProposal(book:String,submitted:TravelWork,incoming:TravelWork,
    changes:Set<String>?,sentTitles:Map<String,String>):TravelWork{
    val plan=submitted.plan
    val old=plan.nodes.associateBy{it.id}
    val remote=incoming.plan
    val revised=remote.nodes.map{n->
        val source=old[n.id]?:return@map n
        if(changes!=null&&n.id !in changes)return@map source
        source.copy(title=source.returnedTitle(sentTitles[n.id],n.title),date=n.date,time=n.time,minutes=n.minutes,
            place=n.place,revision=n.revision)
    }
    val selected=revised.mapNotNull{n->n.revision?.takeUnless{it==old[n.id]?.revision}}.toSet()
    val pinned=withPinned(book,emptyList(),selected).associateBy{it.id}
    val list=revised.map{n->n.returnedSite(old[n.id],pinned[n.revision])}
    var adjusted=plan.copy(nodes=list,moves=remote.moves.map{m->
        plan.moves.find{it.id==m.id}?.takeIf{changes==null||it.id !in changes}?:m
    },costs=remote.costs.map{c->plan.costs.find{it.id==c.id}?.takeIf{changes==null||it.id !in changes}?:c})
    // Legacy hand-edited packages may have changed a clock without changing the array order.
    if(changes==null)for(n in list)if(old[n.id]?.time!=n.time||old[n.id]?.date!=n.date)adjusted=adjusted.insert(n)
    return submitted.copy(plan=adjusted.reconcile())
}


data class PhotoEffect(val kind:String,val text:String,val removed:Boolean=false)

private fun Itinerary.photoEffects(base:Itinerary,live:Itinerary,here:Stop,sent:Stop,candidate:Stop)=buildList{
    fun Stop.clock()=listOfNotNull(date,time,minutes?.let{"$it min"}).joinToString(" · ")
    if(candidate.clock()!=sent.clock()&&candidate.clock()!=here.clock())add(PhotoEffect("time",candidate.clock()))
    fun Itinerary.edges()=moves.filter{it.active&&(it.from==here.id||it.to==here.id)}.associateBy{it.id}
    val old=base.edges()
    val local=live.edges()
    val proposed=edges()
    val titles=(base.nodes+live.nodes+nodes).associate{it.id to it.title}
    for(id in old.keys+proposed.keys){
        val next=proposed[id]
        if(next==old[id]||next==local[id])continue
        val leg=next?:old.getValue(id)
        val path=if(next==null)base.nodes.associate{it.id to it.title}else titles
        val text=listOfNotNull(path[leg.from],path[leg.to]).joinToString(" → ")
        add(PhotoEffect("leg",listOfNotNull(text,leg.summary.ifBlank{null},leg.ride?.let{"$it min"}).joinToString(" · "),next==null))
    }
    val targets=old.keys+proposed.keys+here.id
    fun Itinerary.estimates()=costs.filter{it.target in targets&&!it.cancelled}.associateBy{it.id}
    val previous=base.estimates()
    val current=live.estimates()
    val quoted=estimates()
    for(id in previous.keys+quoted.keys){
        val next=quoted[id]
        if(next==previous[id]||next==current[id])continue
        val c=next?:previous.getValue(id)
        add(PhotoEffect("cost",listOfNotNull(c.title,c.amount?.display()).joinToString(" · "),next==null))
    }
}

/** A proposal never owns private photos. Use today's bindings, including removals made
 * after submission. Keep the stop, adjacent routes and their estimates together. */
internal fun Itinerary.keepPhotoSites(base:Itinerary,live:Itinerary,notices:MutableList<TravelDifference>):Itinerary{
    val current=live.nodes.associateBy{it.id}
    val original=base.nodes.associateBy{it.id}
    val held=mutableSetOf<String>()
    val stops=nodes.map{candidate->
        val here=current[candidate.id]?:return@map candidate
        val sent=original[candidate.id]?:return@map candidate
        fun differs(other:Stop)=candidate.place!=other.place||candidate.revision!=other.revision
        if(here.photos.isNotEmpty()&&differs(sent)&&differs(here)){
            held+=here.id
            notices+=TravelDifference("photo/"+here.id,here.date+" · "+here.title,sent.title,here.title,candidate.title,
                conflict=true,take=false,protected=true,photoEffects=photoEffects(base,live,here,sent,candidate))
            here
        }else candidate.copy(photos=here.photos)
    }
    if(held.isEmpty())return copy(nodes=stops)
    val edges=(moves+live.moves+base.moves).filter{it.from in held||it.to in held}.map{it.id}.toSet()
    val targets=held+edges
    return copy(nodes=stops,moves=moves.filterNot{it.id in edges}+live.moves.filter{it.id in edges},
        costs=costs.filterNot{it.target in targets}+live.costs.filter{it.target in targets}).reconcile()
}
