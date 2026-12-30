package com.yohaku.expensetracker.domain.travel

// Rebuilding a scope may append the same rows in a different persistence order.
// Stop order, selected editions and actual visits remain meaningful changes.
fun Itinerary.samePlan(other:Itinerary):Boolean {
    fun Itinerary.comparable()=copy(moves=moves.sortedBy{it.id},orders=orders.sortedBy{it.id},
        tickets=tickets.sortedBy{it.id},costs=costs.sortedBy{it.id},history=emptyList())
    return this==other || comparable()==other.comparable()
}

/** Replace only flexible blocks, preserving common anchors and explicit cross-date decisions. */
fun Itinerary.restore(source:Itinerary,dates:Set<String>,bringBack:Boolean,shift:Boolean=false,
                      scope:Set<String> = emptySet()):Itinerary {
    val mapped=source.onDates(source.dateMap(days.map{it.date},shift))
    val current=nodes.associateBy{it.id}
    val old=mapped.nodes.map{n->
        val free=if(n.kind=="RESERVATION" && orders.any{it.id==n.order && it.state=="CANCELLED"})
            current[n.id]?.takeIf{it.order==null}?:source.orders.find{it.id==n.order}?.original?:
                n.copy(kind="STOP",mode="FLEX",order=null,locked=false,start=null,end=null,deadline=null)
        else n
        free.copy(date=n.date)
    }.associateBy{it.id}
    fun protected(n:Stop)=locked(n) || n.side!=null
    fun inScope(n:Stop)=scope.isEmpty() || n.id in scope
    val incoming=old.values.filter{n->n.date in dates && inScope(n) && !n.system && n.order==null &&
        current[n.id]?.let{!protected(it) && (bringBack || it.date in dates)}!=false}
    val replacing=incoming.map{it.id}.toSet()
    val movedAway=nodes.filter{n->bringBack && n.date in dates && !protected(n) && inScope(n) &&
        old[n.id]?.date?.let{d->d !in dates && days.any{it.date==d}}==true}
    val removed=nodes.filter{n->n.date in dates && !protected(n) && inScope(n) &&
        (old[n.id]==null || old[n.id]?.date in dates || n in movedAway)}.map{it.id}.toSet()
    var next=copy(nodes=nodes.filter{it.id !in replacing+removed})
    for(n in movedAway)next=next.insert(old.getValue(n.id))
    for(date in dates){
        val list=next.stops(date).toMutableList()
        val sequence=old.values.filter{it.date==date}
        for(n in incoming.filter{it.date==date}){
            val suffix=sequence.dropWhile{it.id!=n.id}.drop(1).map{it.id}
            val boundary=list.indexOfFirst{it.id in suffix || it.side=="END" ||
                (n.time!=null && it.time!=null && it.time>n.time && it.side!="START")}
            list.add(if(boundary<0)list.size else boundary,n)
        }
        next=next.replace(date,list)
    }
    val changed=replacing+removed
    val edges=mapped.moves.filter{it.order==null && (it.from in changed||it.to in changed ||
        (it.date in dates && inScope(old[it.from]?:return@filter false) && inScope(old[it.to]?:return@filter false)))}
    val affected=changed+edges.map{it.id}
    val protectedCosts=costs.filter{it.committed || it.quote.declared>0}.map{it.target}.toSet()
    val add=mapped.costs.filter{it.target in affected && it.target !in protectedCosts && !it.committed && it.quote.declared==0L}
    val savedDays=mapped.days.associateBy{it.date}
    val activePairs=edges.filter{it.active}.map{it.pair}.toSet()
    return next.copy(
        moves=next.moves.filter{m->edges.none{it.id==m.id}}.map{if(it.pair in activePairs && it.order==null)it.copy(active=false)else it}+edges,
        costs=next.costs.filter{it.target !in affected || it.target in protectedCosts}+add,
        days=days.map{d->if(d.date in dates && scope.isEmpty())savedDays[d.date]?.copy(date=d.date,
            resumeAt=d.resumeAt,resumeBefore=d.resumeBefore,uid=d.uid)?:d else d}
    ).anchors().reconcile()
}

fun Itinerary.swap(a:String,b:String):Itinerary {
    require(a!=b)
    val source=relocate(nodes.filter{!locked(it) && it.side==null && (it.date==a || it.date==b)}
        .associate{it.id to if(it.date==a)b else a})
    return restore(source,setOf(a,b),true)
}

enum class OptimizationOutcome { NO_REORDER, INCOMPLETE_TIMING, MISSING_LEGS, PARTIAL, COMPARED, GROUPED, IMPROVED }

/** Missing data in rejected trials explains a no-op but never changes the displayed route's totals. */
data class Optimization(val result:Itinerary,val missing:Boolean,val changed:Boolean,val outcome:OptimizationOutcome,
    val missingExample:Pair<Stop,Stop>?=null) {
    val grouped get()=outcome==OptimizationOutcome.GROUPED
}

fun Timeline.missingLegs():List<Pair<Stop,Stop>> =
    rows.filter{it.stop.geographic && !it.stop.skipped}.zipWithNext().mapNotNull{(a,b)->
        val edge=b.move
        if(edge?.ride!=null || edge==null && a.stop.endpoint!=null && a.stop.endpoint==b.stop.place)null
        else a.stop to b.stop
    }

private fun Timeline.walkKnown()=rows.mapNotNull{it.move}.all{it.mode=="WALK" || it.walk!=null}

// Scheduled wait starts after the buffer. A through journey already includes intermediate
// transfers in arrival - departure. A gap at an unrelated reservation is free time.
val Timeline.waitMinutes get()=rows.sumOf{row->
    val m=row.move
    val connection=if(m?.departure!=null)row.wait else m?.wait?:0
    connection+if(row.stop.kind=="TRANSPORT")row.issues.firstOrNull{it.code==Problem.GAP}?.minutes?:0 else 0
}
val Timeline.routeMinutes get()=ride+waitMinutes+rows.sumOf{it.move?.buffer?:0}
data class RouteDelta(val elapsed:Int,val walking:Int?)
fun Timeline.routeDelta(after:Timeline):RouteDelta? {
    if(unknown || after.unknown || (issues+after.issues).any{it.code==Problem.MISSED})return null
    return RouteDelta(after.routeMinutes-routeMinutes,(after.walking-walking).takeIf{walkKnown() && after.walkKnown()})
}

// Walks have no implicit fare. Other modes require an explicit quote, including zero.
fun Itinerary.routePricesKnown(t:Timeline):Boolean {
    return t.rows.mapNotNull{it.move}.all{m->
        m.mode=="WALK" || costs.any{it.target==(m.order?:m.id) && !it.cancelled && it.baseAmount(base)!=null}
    }
}

private class RouteScore(val warnings:Int,val late:Long,val elapsed:Int,val walking:Int?,estimate:()->Long?) {
    // Charge the account projection only for candidates still tied on higher priorities.
    private val cost by lazy(LazyThreadSafetyMode.NONE,estimate)
    fun improves(other:RouteScore,preferCost:Boolean):Boolean {
        if(warnings!=other.warnings)return warnings<other.warnings
        if(late!=other.late)return late<other.late
        fun byPrice():Boolean? {
            val a=cost?:return null
            val b=other.cost?:return null
            return if(a==b)null else a<b
        }
        if(preferCost)byPrice()?.let{return it}
        if(walking!=null && other.walking!=null && walking!=other.walking)return walking<other.walking
        if(elapsed!=other.elapsed)return elapsed<other.elapsed
        return !preferCost && byPrice()==true
    }
}

fun Itinerary.optimizationScope(initial:Timeline,window:String,now:Long,extraLocks:Set<String>):Set<String> {
    fun movable(row:Timed):Boolean {
        val n=row.stop
        if(locked(n)||n.skipped||n.side!=null||n.id in extraLocks || !n.geographic)return false
        val start=row.begin
        return when(window){
            "REST"->start==null || start.toEpochMilli()>=now
            "AM"->start!=null && start.clockAt(row.zone)<"12:00"
            "PM"->start!=null && start.clockAt(row.zone)>="12:00"
            else->true
        }
    }
    return initial.rows.filter(::movable).map{it.stop.id}.toSet()
}

fun Itinerary.optimize(date:String,window:String,now:Long,extraLocks:Set<String> = emptySet(),
                       preferCost:Boolean=false,estimate:(Itinerary)->Long?={plan->
                           plan.total(date).takeIf{it.missingPrice+it.missingRate==0}?.total
                       }):Optimization {
    val original=stops(date)
    val initial=times(date)
    val free=optimizationScope(initial,window,now,extraLocks)
    val blocks=mutableListOf<IntRange>()
    var first=0
    for(i in 0..original.size){
        if(i<original.size && original[i].id in free)continue
        if(i-first>1)blocks+=first until i
        first=i+1
    }
    fun Itinerary.score(t:Timeline):RouteScore? {
        if(t.unknown)return null
        return RouteScore(t.issues.count{it.warning && it.code!=Problem.DETACHED},
            t.issues.filter{it.code==Problem.LATE || it.code==Problem.MISSED}.sumOf{it.minutes?.toLong()?:0L},
            t.routeMinutes,t.walking.takeIf{t.walkKnown()}) {
            if(routePricesKnown(t))estimate(this) else null
        }
    }
    // A mid-day restart belongs to the first remaining slot, even if its occupant changes.
    val resumeKey=day(date).resumeBefore
    val resume=original.indexOfFirst{it.id==resumeKey}
    fun Itinerary.reorder(list:List<Stop>):Itinerary {
        val next=replace(date,list).reconcile()
        if(resume<0 || day(date).resumeBefore==list[resume].id)return next
        return next.copy(days=days.map{if(it.date==date)it.copy(resumeBefore=list[resume].id)else it})
    }
    var best=this
    var bestScore=score(initial)
    var comparedOrder=false
    var skippedOrder=false
    var missingExample:Pair<Stop,Stop>?=null
    fun consider(plan:Itinerary,t:Timeline=plan.times(date)){
        val candidate=plan.score(t)
        if(plan.nodes!=nodes){
            if(candidate!=null)comparedOrder=true
            else{
                skippedOrder=true
                if(missingExample==null)missingExample=t.missingLegs().firstOrNull()
            }
        }
        if(candidate==null)return
        if(bestScore?.let{candidate.improves(it,preferCost)}!=false){
            best=plan
            bestScore=candidate
        }
    }
    // An inactive edge is usable only for its saved direction, date and actual endpoints.
    // withMove alone would rewrite stale endpoints, even for a previous scheduled service.
    fun compareRoutes(){
        val pairs=best.stops(date).pairs().associateBy{(a,b)->a.id to b.id}
        for(m in moves){
            if(m.order!=null || m.date!=date || m.from !in free && m.to !in free)continue
            val (a,b)=pairs[m.pair]?:continue
            if(!m.matches(a,b) || m.ride==null || facts.any{it.node==b.id})continue
            val active=best.moves.find{it.active && it.pair==m.pair}?:continue
            if(active.id!=m.id && active.order==null)consider(best.withMove(m))
        }
    }
    compareRoutes()
    if(bestScore!=null)for(block in blocks){
        for(i in block)for(j in maxOf(block.first,i-4)..minOf(block.last,i+4)){
            if(i==j)continue
            val list=best.stops(date).toMutableList()
            list.add(j,list.removeAt(i))
            consider(best.reorder(list))
        }
    }
    if(best.nodes!=nodes)compareRoutes()

    // Stable region order is a separate fallback. Never replace an improvement with
    // an unmeasured permutation, or treat missing regions as one common region.
    var grouped=false
    if(best==this){
        val list=original.toMutableList()
        for(block in blocks){
            val known=block.filter{list[it].area.isNotBlank()}
            val groupedStops=known.map{list[it]}.groupBy{it.area}.values.flatten()
            known.forEachIndexed{i,j->list[j]=groupedStops[i]}
        }
        if(list!=original){
            val proposal=reorder(list)
            val timing=proposal.times(date)
            if(initial.unknown || timing.unknown){
                best=proposal
                grouped=true
            }else consider(proposal,timing)
        }
    }
    val outcome=when{
        grouped->OptimizationOutcome.GROUPED
        best!=this->OptimizationOutcome.IMPROVED
        blocks.isEmpty()->OptimizationOutcome.NO_REORDER
        comparedOrder && skippedOrder->OptimizationOutcome.PARTIAL
        comparedOrder->OptimizationOutcome.COMPARED
        missingExample!=null->OptimizationOutcome.MISSING_LEGS
        else->OptimizationOutcome.INCOMPLETE_TIMING
    }
    return Optimization(best,initial.unknown || best.times(date).unknown,best!=this,outcome,missingExample)
}
