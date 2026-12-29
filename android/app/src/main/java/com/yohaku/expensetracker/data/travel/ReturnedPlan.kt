package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.domain.travel.*

internal fun TravelWork.removedBy(other:TravelWork):Set<String> = buildSet{
    for(n in plan.nodes)if(other.plan.nodes.none{it.id==n.id})add("node/"+n.id)
    for(m in plan.moves)if(other.plan.moves.none{it.id==m.id})add("move/"+m.id)
    for(c in plan.costs)if(other.plan.costs.none{it.id==c.id})add("cost/"+c.id)
}

/** Bring back the changed public fields on top of the private submission, never the stripped copy. */
internal fun Stop.returnedTitle(sent:String?,received:String)=if(sent==received)title else received

internal fun TravelWork.proposal(incoming:TravelWork,changes:Set<String>?,sentTitles:Map<String,String>):TravelWork{
    val old=plan.nodes.associateBy{it.id}
    val remote=incoming.plan
    val list=remote.nodes.map{n->
        val source=old[n.id]?:return@map n
        if(changes!=null&&n.id !in changes)return@map source
        val moved=n.revision!=source.revision
        source.copy(title=source.returnedTitle(sentTitles[n.id],n.title),date=n.date,time=n.time,minutes=n.minutes,
            place=n.place,revision=n.revision,business=if(moved)null else source.business,area=if(moved)"" else source.area,
            opens=if(moved)"" else source.opens,closes=if(moved)"" else source.closes,closed=if(moved)"" else source.closed,
            lastEntry=if(moved)"" else source.lastEntry)
    }
    var adjusted=plan.copy(nodes=list,moves=remote.moves.map{m->
        plan.moves.find{it.id==m.id}?.takeIf{changes==null||it.id !in changes}?:m
    },costs=remote.costs.map{c->plan.costs.find{it.id==c.id}?.takeIf{changes==null||it.id !in changes}?:c})
    // Legacy hand-edited packages may have changed a clock without changing the array order.
    if(changes==null)for(n in list)if(old[n.id]?.time!=n.time||old[n.id]?.date!=n.date)adjusted=adjusted.insert(n)
    return copy(plan=adjusted.reconcile())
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
                conflict=true,take=false,protected=true)
            here
        }else candidate.copy(photos=here.photos)
    }
    if(held.isEmpty())return copy(nodes=stops)
    val edges=(moves+live.moves+base.moves).filter{it.from in held||it.to in held}.map{it.id}.toSet()
    val targets=held+edges
    return copy(nodes=stops,moves=moves.filterNot{it.id in edges}+live.moves.filter{it.id in edges},
        costs=costs.filterNot{it.target in targets}+live.costs.filter{it.target in targets}).reconcile()
}
