package com.yohaku.expensetracker.domain.travel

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
    val source=copy(nodes=nodes.map{n->if(locked(n)||n.side!=null)n else n.copy(date=when(n.date){a->b;b->a;else->n.date})})
    return restore(source,setOf(a,b),true)
}

data class Optimization(val result:Itinerary,val missing:Boolean,val changed:Boolean)
fun Itinerary.optimize(date:String,window:String,now:Long,extraLocks:Set<String> = emptySet()):Optimization {
    val original=stops(date)
    val times=times(date).rows.associateBy{it.stop.id}
    fun movable(n:Stop):Boolean {
        if(locked(n)||n.skipped||n.side!=null||n.id in extraLocks || !n.geographic)return false
        val start=times[n.id]?.begin
        return when(window){
            "REST"->start==null || start.toEpochMilli()>=now
            "AM"->start!=null && start.clockAt(n.zone?:day(date).zone)<"12:00"
            "PM"->start!=null && start.clockAt(n.zone?:day(date).zone)>="12:00"
            else->true
        }
    }
    val blocks=mutableListOf<List<Int>>()
    var indices=mutableListOf<Int>()
    for((i,n) in original.withIndex()){
        if(movable(n))indices+=i else {if(indices.size>1)blocks+=indices;indices=mutableListOf()}
    }
    if(indices.size>1)blocks+=indices
    fun score(plan:Itinerary):List<Long> {
        val t=plan.times(date)
        val money=plan.total(date)
        return listOf(t.issues.count{it.warning && it.code!=Problem.DETACHED}.toLong(),
            t.issues.filter{it.code in setOf(Problem.LATE,Problem.MISSED)}.sumOf{it.minutes?.toLong()?:0L},
            t.walking.toLong(),t.ride.toLong(),(money.missingPrice+money.missingRate).toLong(),money.total)
    }
    fun better(a:List<Long>,b:List<Long>):Boolean {
        for(i in a.indices)if(a[i]!=b[i])return a[i]<b[i]
        return false
    }
    var best=this
    var bestScore=score(this)
    val unknownClock=times(date).unknown
    var missing=unknownClock
    for(m in moves.filter{!it.active && it.order==null && it.date==date && it.ride!=null}){
        val active=moves.find{it.active && it.pair==m.pair && it.order==null}?:continue
        if(!movable(nodes.first{it.id==active.from}) && !movable(nodes.first{it.id==active.to}))continue
        val candidate=best.withMove(m)
        val score=score(candidate)
        if(better(score,bestScore)){best=candidate;bestScore=score}
    }
    for(block in blocks) {
        if(unknownClock){
            val list=best.stops(date).toMutableList()
            val grouped=block.map{list[it]}.groupBy{it.area}.values.flatten()
            block.forEachIndexed{i,j->list[j]=grouped[i]}
            best=best.replace(date,list).reconcile()
            continue
        }
        for(i in block)for(j in block.filter{it!=i && kotlin.math.abs(i-it)<=4}){
            val list=best.stops(date).toMutableList()
            list.add(j,list.removeAt(i))
            val p=best.replace(date,list).reconcile()
            if(p.times(date).unknown){missing=true;continue}
            val s=score(p)
            if(better(s,bestScore)){best=p;bestScore=s}
        }
    }
    return Optimization(best,missing,best.nodes!=nodes || best.moves!=moves)
}
