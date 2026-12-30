package com.yohaku.expensetracker.domain.travel

import java.time.*

enum class Problem { GAP,LATE,MISSED,CLOSED,EARLY,SHORT,LAST_ENTRY,OVERLAP,WALK,BACKTRACK,UNKNOWN_MOVE,
    UNKNOWN_STOP,HOURS,OFFSET,NO_ROOM,TWO_ROOMS,DETACHED,ASSUMED,WINDOW,UNKNOWN_TIMING }
data class Issue(val code:Problem,val node:String,val minutes:Int?=null,val detail:String="") {
    val warning get()=code !in setOf(Problem.GAP,Problem.HOURS,Problem.UNKNOWN_MOVE,Problem.UNKNOWN_STOP,Problem.UNKNOWN_TIMING)
}
data class Timed(val stop:Stop,val move:Move?,val eta:Instant?,val begin:Instant?,val finish:Instant?,
    val wait:Int,val issues:List<Issue>,val zone:String)
data class Timeline(val rows:List<Timed>,val ride:Int,val distance:Int,val walking:Int,val missingDistance:Boolean,
    val issues:List<Issue>) {
    val unknown get()=issues.any{it.code in setOf(Problem.UNKNOWN_MOVE,Problem.UNKNOWN_STOP,Problem.UNKNOWN_TIMING)}
}
fun List<Stop>.pairs():List<Pair<Stop,Stop>> = filter{it.geographic && !it.skipped}.zipWithNext()
fun Move.matches(a:Stop,b:Stop)=from==a.id && to==b.id && origin==a.endpoint && destination==b.place &&
    (date==null || date==a.date)


/** A missing component breaks the clock chain, but never erases the known subtotals. */
fun timeline(day:DayPlan,stops:List<Stop>,moves:List<Move>,actual:List<Actual> = emptyList(),
             walkLimit:Int?=null):Timeline {
    var cursor=day.start?.let{Stamp(day.date,it,day.zone).instant}
    var previous:Stop?=null
    var ride=0;var distance=0;var walking=0;var missingDistance=false
    var assumed=false
    val rows=mutableListOf<Timed>()
    val all=mutableListOf<Issue>()
    val locked=mutableListOf<Pair<Instant,Instant>>()
    val edges=moves.filter{it.active}.associateBy{it.pair}
    val positions=stops.filterNot{it.skipped}
    val nextGeo=positions.asReversed().runningFold(null as Stop?){p,n->if(n.geographic)n else p}.reversed()
    var moved=false
    var incoming:Move?=null
    var waiting=0
    val visited=mutableSetOf<String>()
    var i=0
    for(n in stops){
        val zone=n.zone?:day.zone
        if(n.skipped){rows+=Timed(n,null,null,null,null,0,emptyList(),zone);continue}
        val target=nextGeo[i++]
        val issues=mutableListOf<Issue>()
        fun issue(code:Problem,delta:Int?=null){issues+=Issue(code,n.id,delta)}
        val prior=previous
        if(!moved && prior!=null && target!=null && (n.geographic || !n.beforeMove)){
            moved=true
            val edge=edges[prior.id to target.id]
            incoming=edge
            if(edge==null){
                if(prior.endpoint==null || prior.endpoint!=target.place){cursor=null;issue(Problem.UNKNOWN_MOVE)}
            }else{
                val travel=edge.ride
                if(travel!=null)ride+=travel else issue(Problem.UNKNOWN_MOVE)
                edge.meters?.let{distance+=it}?:run{missingDistance=true}
                walking+=edge.walk?:if(edge.mode=="WALK")travel?:0 else 0
                if(edge.departure!=null){
                    val ready=cursor?.plusMinutes(edge.buffer)
                    val diff=ready?.untilMinutes(edge.departure.instant)
                    if(diff==null)issue(Problem.UNKNOWN_TIMING)
                    else if(diff<0){issue(Problem.MISSED,-diff);assumed=true}else waiting=diff
                    cursor=edge.arrival!!.instant
                }else cursor=travel?.let{cursor?.plusMinutes(it+edge.wait+edge.buffer)}
            }
        }
        if(day.resumeBefore==n.id && day.resumeAt!=null)cursor=Instant.ofEpochMilli(day.resumeAt)
        val fact=actual.find{it.node==n.id}
        val eta=fact?.arrival?.let{Instant.ofEpochMilli(it)}?:cursor
        val preferred=n.start?.instant?:n.time?.let{Stamp(n.date,it,zone).instant}
        val earliest=n.earliest?.instant
        val latest=n.deadline?.instant?:if(n.kind in setOf("STAY_IN","STAY_OUT"))null else preferred
        if(assumed)issue(Problem.ASSUMED)
        if(listOfNotNull(n.start,n.end,n.deadline).any{it.changed})issue(Problem.OFFSET)
        val reachable=if(n.kind in setOf("STAY_IN","STAY_OUT"))listOfNotNull(eta,preferred).maxOrNull() else eta
        if(reachable!=null && latest!=null && reachable>latest){
            issue(if(n.kind=="TRANSPORT")Problem.MISSED else Problem.LATE,latest.untilMinutes(reachable))
            if(n.kind=="TRANSPORT")assumed=true
        }
        val planned=listOfNotNull(preferred,earliest).maxOrNull()
        if(eta!=null && planned!=null && eta<planned)issue(Problem.GAP,eta.untilMinutes(planned))
        if(eta==null && prior!=null && planned!=null)issue(Problem.UNKNOWN_TIMING)
        val start=when {
            fact?.arrival!=null->eta
            n.fixed && n.kind !in setOf("STAY_IN","STAY_OUT")->planned
            else->listOfNotNull(eta,planned).maxOrNull()
        }
        val finish=when{
            fact?.departure!=null->Instant.ofEpochMilli(fact.departure)
            n.end!=null->n.end.instant
            n.minutes!=null->start?.plusMinutes(n.minutes)
            n.kind in setOf("NOTE","ANCHOR","STAY_IN","STAY_OUT","ARRIVAL","BAG")->start
            else->{issue(Problem.UNKNOWN_STOP);null}
        }
        if(n.fixed && start!=null && finish!=null){
            if(locked.any{(s,e)->start<e && finish>s})issue(Problem.OVERLAP)
            locked+=start to finish
        }
        if(n.kind=="TRANSPORT" && start!=null && finish!=null)ride+=start.untilMinutes(finish)
        if(n.place!=null && n.kind=="STOP" && !visited.add(n.place) && prior?.endpoint!=n.place)issue(Problem.BACKTRACK)
        issues+=n.business(day.date,zone,start,finish)
        cursor=finish?.plusMinutes(n.buffer)
        rows+=Timed(n,if(n.geographic)incoming else null,eta,start,finish,if(n.geographic)waiting else 0,issues,zone)
        all+=issues
        if(n.geographic){previous=n;moved=false;incoming=null;waiting=0}
    }
    if(walkLimit!=null && walking>walkLimit)all+=Issue(Problem.WALK,"",walking-walkLimit)
    return Timeline(rows,ride,distance,walking,missingDistance,all)
}

// An unknown connecting leg clears the ETA chain. The specified clocks on
// either side can still prove an inversion, even when no lateness was computed.
fun Timeline.clockConflicts()=rows.filter{!it.stop.skipped && it.begin!=null}
    .zipWithNext().filter{(a,b)->a.begin!! > b.begin!!}
