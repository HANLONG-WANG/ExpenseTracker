package com.yohaku.expensetracker.domain.travel

data class BranchConflict(val id:String,val title:String,val field:String,val local:Any?,val incoming:Any?)
data class BranchMerge(val plan:Itinerary,val conflicts:List<BranchConflict>)

/** Explicit times take precedence. An untimed gap belongs to the preceding block
 * until the next known boundary. A day with no clock needs a manual selection. */
fun Itinerary.halfDay(dates:Set<String>,period:String):Set<String> = buildSet{
    for(day in days.filter{it.date in dates}){
        val rows=times(day.date).rows
        val slots=rows.map{r->(r.begin?.clockAt(r.zone)?:r.stop.time)?.let{if(it<"12:00")"AM" else "PM"}}
        var previous=slots.firstOrNull{it!=null}
        rows.forEachIndexed{i,r->
            previous=slots[i]?:previous
            if(previous==period && !r.stop.system && r.stop.order==null)add(r.stop.id)
        }
    }
}

/** A partial bijection. Unpaired days never fall through to a coincident
 * calendar date when a trip is shortened and shifted in one operation. */
internal fun Itinerary.dateMap(dates:List<String>,shift:Boolean):Map<String,String> =
    if(shift)days.map{it.date}.zip(dates).toMap()
    else days.map{it.date}.intersect(dates.toSet()).associateWith{it}

internal fun Map<String,String>.inverseDates()=entries.associate{it.value to it.key}

internal fun Itinerary.onDates(mapping:Map<String,String>):Itinerary {
    val flexible=nodes.filterNot{locked(it)}.mapTo(mutableSetOf()){it.id}
    val legs=moves.filter{it.order==null && it.departure==null && (it.from in flexible || it.to in flexible)}
        .mapTo(mutableSetOf()){it.id}
    return copy(
        days=days.mapNotNull{d->mapping[d.date]?.let{d.copy(date=it)}},
        nodes=nodes.map{if(it.id !in flexible)it else it.copy(date=mapping[it.date].orEmpty())},
        moves=moves.map{if(it.id !in legs || it.date==null)it else it.copy(date=mapping[it.date].orEmpty())},
        costs=costs.map{c->
            if(c.committed || c.quote.declared>0 || c.target !in flexible && c.target !in legs)c
            else c.copy(dates=c.dates.map{mapping[it]?:it})
        })
}

/** Insert one stop without reordering the remaining itinerary. Neighbours are
 * useful only while their relative order survives. A vacant slot is a preference,
 * never a reason to put an afternoon visit ahead of a newly chosen lunch. */
private fun insertionPosition(id:String,layout:List<String>,order:List<String>,
                              nodes:Map<String,Stop>,source:Map<String,Stop>,slot:Int?):Int {
    val first=order.indexOfLast{nodes.getValue(it).side=="START"}+1
    val last=order.indexOfFirst{nodes.getValue(it).side=="END"}.takeIf{it>=0}?:order.size
    val at=layout.indexOf(id)
    val left=layout.take(at).lastOrNull{it in order}
    val right=layout.drop(at+1).firstOrNull{it in order}
    val start=maxOf(first,order.indexOf(left)+1)
    val end=if(right==null)last else minOf(last,order.indexOf(right))
    val gap=if(start<=end)start..end else first..last
    // With crossed neighbours keep a replacement block together, including
    // any untimed stops for which there is no longer a vacant slot.
    val preferred=slot?.takeIf{it in gap}?:if(left!=null || right==null)start.coerceAtMost(last) else end
    val time=nodes.getValue(id).time?:return preferred
    // Search only along the conflicting side of the gap. Stop at the first
    // compatible clock, a deliberate inversion, or the start/end boundary.
    fun adjust(forward:Boolean):Int {
        var position=preferred
        var previous:String?=null
        val indices=if(forward)preferred until last else preferred-1 downTo first
        for(i in indices){
            val key=order[i]
            val clock=nodes.getValue(key).time?:continue
            if(if(forward)clock>=time else clock<=time)break
            if(previous!=null && (if(forward)clock<previous else clock>previous))break
            val savedIndex=layout.indexOf(key)
            if(savedIndex>=0 && (savedIndex>at)==forward && source[key]?.time==clock && source[id]?.time==time)break
            position=if(forward)i+1 else i
            previous=clock
        }
        return position
    }
    val earlier=adjust(false)
    val later=adjust(true)
    return when{
        earlier==preferred->later
        later==preferred->earlier
        else->preferred // clocks already reversed by hand on either side
    }
}

/** Only project branch-owned values. Orders, tickets, actual visits, committed money,
 * automatic anchors and the local clock always come from the working copy. */
@JvmOverloads
fun Itinerary.mergeBranch(base:Itinerary,branch:Itinerary,dates:Set<String>,bring:Boolean=false,
                          choices:Map<String,Boolean> = emptyMap(),exactWindow:Boolean=false,preferEdits:Boolean=false,
                          placement:Map<String,List<String>> = emptyMap()):BranchMerge {
    val conflicts=mutableListOf<BranchConflict>()
    val useOriginalForLocalEdits=choices["scope"]==true
    fun <T> pick(key:String,title:String,field:String,ancestor:T,local:T,incoming:T):T {
        if(local==incoming)return local
        if(incoming==ancestor)return if(useOriginalForLocalEdits)incoming else local
        if(local==ancestor || preferEdits)return incoming
        val id="$key/$field"
        conflicts+=BranchConflict(id,title,field,local,incoming)
        return if(choices[id]==true)incoming else local
    }
    // An ad-hoc window may replace a source node with a new identity. Include the
    // displaced originals between the same surviving neighbours.
    val window=branch.window.toMutableSet()
    if(!exactWindow && window.isNotEmpty())for(date in dates){
        val remote=branch.stops(date)
        val original=base.stops(date)
        val surviving=remote.map{it.id}.toSet()
        val retained=original.map{it.id}.intersect(surviving)
        for((i,n) in remote.withIndex())if(n.id in window && n.id !in retained){
            val left=remote.take(i).lastOrNull{it.id in retained}
            val right=remote.drop(i+1).firstOrNull{it.id in retained}
            val start=original.indexOfFirst{it.id==left?.id}+1
            val end=original.indexOfFirst{it.id==right?.id}.takeIf{it>=0}?:original.size
            for(j in start until end)if(original[j].id !in surviving)window+=original[j].id
        }
    }
    val whole=window.isEmpty()
    val mergedDays=days.map{d->
        if(!whole || d.date !in dates)return@map d
        val a=base.days.find{it.date==d.date}?:return@map d
        val b=branch.days.find{it.date==d.date}?:return@map d
        fun <T> day(field:String,value:(DayPlan)->T)=pick("day:"+d.date,d.date,field,value(a),value(d),value(b))
        val zone=day("zone"){it.city to it.zone}
        d.copy(title=day("title"){it.title},note=day("note"){it.note},zone=zone.second,city=zone.first,
            start=day("start"){it.start},origin=day("origin"){it.origin},destination=day("destination"){it.destination},
            walkLimit=day("walk"){it.walkLimit})
    }
    val ancestor=base.nodes.associateBy{it.id}
    val local=nodes.associateBy{it.id}
    val remote=branch.nodes.associateBy{it.id}
    val merged=local.toMutableMap()
    val affected=linkedSetOf<String>()
    for(id in ancestor.keys+local.keys+remote.keys){
        if(!whole && id !in window)continue
        val a=ancestor[id];val l=local[id];val b=remote[id]
        val rows=listOfNotNull(a,l,b)
        // A historical position is not a request to delete a stop which has
        // since moved out of range. Bringing it back requires an incoming stop.
        if(l!=null && l.date !in dates && b==null)continue
        if(rows.none{it.date in dates} || rows.any{it.system || it.order!=null} ||
            l!=null && (locked(l) || l.side!=null) || b?.fixed==true && l==null)continue
        if(!bring && rows.any{it.date !in dates} || b!=null && days.none{it.date==b.date})continue
        affected+=id
        val title=(l?:b?:a!!).title
        fun <T> stop(field:String,value:(Stop)->T)=pick("stop:$id",title,field,value(a!!),value(l!!),value(b!!))
        val result=if(a==null || l==null || b==null)pick("stop:$id",title,"stop",a,l,b) else {
            val location=stop("place"){listOf(it.place,it.revision,it.area,it.opens,it.closes,it.closed,it.lastEntry,it.photos)}
            val origin=if(location==listOf(b.place,b.revision,b.area,b.opens,b.closes,b.closed,b.lastEntry,b.photos))b else l
            val clock=stop("time"){listOf(it.date,it.time,it.zone,it.mode,it.start,it.end,it.earliest,it.deadline)}
            val timing=if(clock==listOf(b.date,b.time,b.zone,b.mode,b.start,b.end,b.earliest,b.deadline))b else l
            l.copy(title=stop("title"){it.title},note=stop("note"){it.note},minutes=stop("minutes"){it.minutes},
                buffer=stop("buffer"){it.buffer},beforeMove=stop("before"){it.beforeMove},skipped=stop("skip"){it.skipped},
                locked=stop("lock"){it.locked},kind=stop("kind"){it.kind},
                place=origin.place,revision=origin.revision,area=origin.area,opens=origin.opens,closes=origin.closes,
                closed=origin.closed,lastEntry=origin.lastEntry,photos=origin.photos,date=timing.date,time=timing.time,
                zone=timing.zone,mode=timing.mode,start=timing.start,end=timing.end,earliest=timing.earliest,deadline=timing.deadline)
        }
        if(result==null)merged.remove(id) else merged[id]=result
    }
    // Compare the relative order of surviving common nodes. Additions on either side
    // retain their nearest surviving neighbour, including a shared fixed appointment.
    val ordered=mutableListOf<Stop>()
    for(date in merged.values.map{it.date}.distinct().sorted()){
        fun Itinerary.sequence()=stops(date).map{it.id}.filter{merged[it]?.date==date}
        val a=base.sequence();val l=sequence();val incoming=branch.sequence()
        val b=placement[date]?.filter{merged[it]?.date==date}
            ?.takeIf{it.containsAll(incoming.filter(affected::contains))}?:incoming
        // Compare each movable node against its neighbours, including anchors
        // outside a partial selection. The anchors themselves never move.
        val common=a.filter{it in l && it in b}
        val here=l.filter{it in common}
        val there=b.filter{it in common}
        val key="day:$date"
        fun labels(sequence:List<String>)=sequence.joinToString(" → "){merged.getValue(it).title}
        fun samePositions(x:List<String>,y:List<String>):Boolean {
            if(x==y)return true
            return common.filter{it in affected}.all{id->
                x.takeWhile{it!=id}.toSet()==y.takeWhile{it!=id}.toSet()
            }
        }
        val applyOrder=when{
            samePositions(here,there)->false
            samePositions(there,common)->useOriginalForLocalEdits
            samePositions(here,common) || preferEdits->true
            else->{
                val conflict=BranchConflict("$key/sequence",date,"sequence",labels(here),labels(there))
                conflicts+=conflict
                choices[conflict.id]==true
            }
        }
        val order=l.toMutableList()
        // Keep current-only nodes and all shared anchors in place, then insert the changed
        // subsequence relative to them. Never permute locked appointments with each other.
        if(applyOrder)order.removeAll(there.filter{it in affected}.toSet())
        // Keeping the same id does not make its old time slot valid.
        if(!whole)order.removeAll{id->id in affected && id in b && merged[id]?.time!=null && local[id]?.time!=merged[id]?.time}
        val localOrder=stops(date).map{it.id}
        val displaced=localOrder.filter{it in affected && it !in order}
        val inserting=b.filter{it in affected && it !in order}
        for((index,id) in inserting.withIndex()){
            val slot=displaced.getOrNull(index)?.let{removed->
                val rest=localOrder.drop(localOrder.indexOf(removed)+1)
                order.indexOfFirst{it in rest}.let{if(it<0)order.size else it}
            }
            val position=insertionPosition(id,b,order,merged,remote,slot)
            order.add(position,id)
        }
        ordered+=order.map{merged.getValue(it)}
    }
    val legTargets=mutableSetOf<String>()
    val nextMoves=moves.associateBy{it.id}.toMutableMap()
    fun Itinerary.edges()=moves.filter{it.order==null && (it.from in affected || it.to in affected) &&
        (it.date==null || it.date in dates)}.associateBy{it.id}
    val oldEdges=base.edges();val newEdges=branch.edges();val localEdges=edges()
    // Independent edits can create different UUIDs for exactly the same journey.
    // Resolve the active choice first, retaining non-selected routes as alternatives.
    fun Map<String,Move>.chosen()=values.filter{it.active}.associateBy{it.pair}
    val oldPairs=oldEdges.chosen();val localPairs=localEdges.chosen();val targetPairs=newEdges.chosen()
    val chosen=mutableMapOf<Pair<String,String>,Move>()
    for((pair,l) in localPairs){
        val b=targetPairs[pair]?:continue
        if(l.id==b.id)continue
        val a=oldPairs[pair]
        val title=listOfNotNull(merged[pair.first]?.title,merged[pair.second]?.title).joinToString(" → ")
        val choice=if(l.copy(id=b.id)==b && costs.find{it.target==l.id}?.amount==branch.costs.find{it.target==b.id}?.amount)l
            else pick("pair:${pair.first}:${pair.second}",title,"move",a,l,b)
        if(choice!=null)chosen[pair]=choice
    }
    for(id in oldEdges.keys+newEdges.keys+localEdges.keys){
        val a=oldEdges[id];val l=localEdges[id];val b=newEdges[id]
        val m=l?:b?:a!!
        // Reconciliation may detach or reactivate a local route after a
        // neighbour changes. That does not assign the route to this branch.
        if(preferEdits && l==null && a!=null && b!=null && a.copy(active=b.active)==b)continue
        if(moves.any{it.active && it.order!=null && it.pair==m.pair})continue
        val title=listOfNotNull(merged[m.from]?.title,merged[m.to]?.title).joinToString(" → ")
        legTargets+=id
        val selected=chosen[m.pair]
        if(selected!=null){
            val candidate=if(selected.id==id)selected else l?:b
            if(candidate!=null)nextMoves[id]=candidate.copy(active=selected.id==id)
            continue
        }
        val value=if(a!=null && l!=null && b!=null){
            val transit=pick("move:$id",title,"move",a.copy(summary=""),l.copy(summary=""),b.copy(summary=""))
            transit.copy(summary=pick("move:$id",title,"note",a.summary,l.summary,b.summary))
        }else pick("move:$id",title,"move",a,l,b)
        if(value==null)nextMoves.remove(id) else nextMoves[id]=value
    }
    val nextCosts=costs.associateBy{it.target}.toMutableMap()
    for(id in affected+legTargets){
        val a=base.costs.find{it.target==id};val l=nextCosts[id];val b=branch.costs.find{it.target==id}
        if(listOfNotNull(a,l,b).any{it.committed || it.quote.declared>0})continue
        val title=(l?:b?:a?:continue).title
        val c=pick("cost:$id",title,"price",a,l,b)
        if(c==null || id !in merged && id !in nextMoves)nextCosts.remove(id) else nextCosts[id]=c
    }
    val result=copy(days=mergedDays,nodes=ordered,moves=nextMoves.values.toList(),costs=nextCosts.values.toList()).anchors().reconcile()
    return BranchMerge(result,conflicts)
}
fun Itinerary.branchChanges(base:Itinerary,branch:Itinerary,dates:Set<String>)=mergeBranch(base,branch,dates).conflicts
