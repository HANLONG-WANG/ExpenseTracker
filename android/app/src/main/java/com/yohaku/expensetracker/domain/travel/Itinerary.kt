package com.yohaku.expensetracker.domain.travel

import java.time.*
import kotlinx.serialization.Serializable

enum class TransferTime { KEEP, RECALCULATE, UNSET }

@Serializable data class Itinerary(
    val days:List<DayPlan> = emptyList(), val nodes:List<Stop> = emptyList(),val moves:List<Move> = emptyList(),
    val costs:List<Cost> = emptyList(),val orders:List<Order> = emptyList(),val tickets:List<Ticket> = emptyList(),
    val history:List<Change> = emptyList(),val facts:List<Actual> = emptyList(),
    val selected:Map<String,String> = emptyMap(),val basis:String="GROUP",val walkLimit:Int?=null,
    val defaultStart:String?=null,val base:String="JPY",val window:List<String> = emptyList(),
    // Per active edition: original calendar -> dates actually used in this work.
    val branchDays:Map<String,Map<String,String>> = emptyMap()
) {
    fun day(date:String)=days.first{it.date==date}
    fun stops(date:String)=nodes.filter{it.date==date}
    fun locked(n:Stop)=n.immovable || facts.any{it.node==n.id} || moves.any{m->m.active &&
        (m.from==n.id || m.to==n.id) && m.order!=null && orders.any{it.id==m.order && it.confirmed}}
    fun times(date:String):Timeline {
        val day=day(date)
        val list=stops(date)
        val first=list.firstOrNull{!it.skipped}
        val origin=day.start?:defaultStart?.takeUnless{first?.fixed==true || first?.time!=null}
        val t=timeline(day.copy(start=origin),list,moves,facts,day.walkLimit?:walkLimit)
        val stays=orders.filter{it.active && date in it.stay?.nights.orEmpty()}
        val overnight=orders.filter{it.active}.flatMap{it.segments}.any{it.mode==Vehicle.NIGHT && it.state!="CANCELLED" &&
            date>=it.depart.date && date<it.arrive.date}
        val extra=buildList{
            if(stays.isEmpty() && !overnight && date<days.last().date)add(Issue(Problem.NO_ROOM,""))
            if(stays.size>1)add(Issue(Problem.TWO_ROOMS,""))
            for((a,b) in list.pairs()){
                if(a.endpoint!=null && a.endpoint==b.place || moves.any{it.active && it.pair==(a.id to b.id)})continue
                if(moves.any{!it.active && (it.from==a.id || it.to==b.id)})add(Issue(Problem.DETACHED,b.id))
            }
        }
        return t.copy(issues=t.issues+extra)
    }
    fun effective(date:String?=null):List<Cost> {
        val inRange=days.map{it.date}.toSet()
        val stops=nodes.filter{!it.skipped && it.date in inRange && (date==null||it.date==date)}
        val passUses=tickets.flatMap{rides(it)}
        val replaced=orders.filter{it.active && costs.any{c->c.target==it.id && c.amount!=null}}.mapNotNull{it.linkedNode}.toSet()
        val targets=buildSet{
            costs.filter{it.target.startsWith("manual:")}.forEach{add(it.target)}
            stops.filterNot{it.id in replaced}.forEach{add(it.id)}
            moves.filter{it.active && stops.any{n->n.id==it.from} && it.order==null}.forEach{add(it.id)}
            orders.filter{it.active}.forEach{o->
                if(date==null || (o.stay?.nights?:listOf(o.date)).contains(date))add(o.id)
                o.segments.filter{it.state!="CANCELLED" && (date==null||date==it.depart.date)}.forEach{add(it.id)}
            }
            tickets.filter{it.state !in setOf("CANDIDATE","VOID")}.forEach{add(it.id)}
        }
        return costs.mapNotNull{original->
            val ticket=tickets.find{it.id==original.target}
            val service=orders.find{o->o.segments.isNotEmpty() && (original.target==o.id || o.segments.any{it.id==original.target})}
            val c=when{
                ticket!=null->{
                    val day=ticket.start?.date?:orders.find{it.id==ticket.order}?.date?:days.firstOrNull()?.date
                    original.copy(dates=original.dates.ifEmpty{listOfNotNull(day)})
                }
                service!=null && !original.cancelled->original.uncovered(service,passUses)?:return@mapNotNull null
                else->original
            }
            if(c.cancelled || ticket?.state in setOf("VOID","CANDIDATE") && !c.committed){
                val paid=c.quote.declared
                return@mapNotNull if(paid==0L || date!=null && date !in c.dates)null else
                    c.copy(quote=c.quote.copy(unit=c.amount?.copy(minor=paid),perPerson=false))
            }
            val belongs=date==null || c.dates.isEmpty() || date in c.dates
            c.takeIf{belongs && ((c.target in targets || c.related.any{it in targets}) ||
                ((c.committed||c.quote.declared>0) && (date==null||date in c.dates)))}
        }+passExtras().filter{date==null || date in it.dates}
    }
    fun total(date:String?=null)=effective(date).summary(base,date)
    fun replace(date:String,list:List<Stop>)=copy(nodes=(nodes.filter{it.date!=date}+list).sortedBy{it.date})
    fun insert(n:Stop,before:String?=null):Itinerary {
        val list=stops(n.date).filter{it.id!=n.id}.toMutableList()
        val i=when{
            before!=null->list.indexOfFirst{it.id==before}.also{require(it>=0)}
            n.side=="START"->0
            n.side=="END"->list.size
            else->{
                val d=days.find{it.date==n.date}
                val stamp=n.start?.instant?:n.time?.let{time->d?.let{Stamp(n.date,time,n.zone?:it.zone).instant}}
                val calculated=if(stamp!=null && d!=null && n.fixed)times(d.date).rows.associate{it.stop.id to (if(it.stop.time==null && !it.stop.fixed)it.finish?:it.begin else it.begin)} else emptyMap()
                list.indexOfFirst{stop->stop.side=="END" || (stop.side!="START" && stamp!=null &&
                    (calculated[stop.id]?:stop.start?.instant?:stop.time?.let{t->d?.let{Stamp(stop.date,t,stop.zone?:it.zone).instant}})
                        ?.let{it>stamp}==true)}.takeIf{it>=0}?:list.size
            }
        }
        list.add(i,n)
        return copy(nodes=nodes.filter{it.id!=n.id}).replace(n.date,list)
    }
    fun withMove(m:Move):Itinerary {
        val a=nodes.single{it.id==m.from};val b=nodes.single{it.id==m.to}
        require(a.date==b.date && a to b in stops(a.date).pairs())
        val fixed=m.copy(date=a.date,origin=a.endpoint,destination=b.place,active=true)
        return copy(moves=moves.filter{it.id!=m.id}.map{if(it.pair==m.pair)it.copy(active=false) else it}+fixed)
    }
    fun reconcile():Itinerary {
        val pairs=days.flatMap{stops(it.date).pairs()}.associateBy{(a,b)->a.id to b.id}
        val chosen=mutableSetOf<Pair<String,String>>()
        val active=moves.sortedByDescending{it.active}.filter{m->
            val pair=pairs[m.pair]
            pair!=null && m.matches(pair.first,pair.second) && (m.order==null||orders.any{it.id==m.order && it.active}) &&
                chosen.add(m.pair)
        }.map{it.id}.toSet()
        return copy(moves=moves.map{it.copy(active=it.id in active)},nodes=nodes.sortedBy{it.date})
    }
    fun price(cost:Cost?,target:String):Itinerary {
        val old=costs.find{it.target==target}
        if(old!=null && old.quote.declared>0)require(cost!=null && old.quote.declared<=cost.quote.declared &&
            old.amount?.currency==cost.amount?.currency){"请保留原已付声明 / 支払申告を保持してください"}
        // Keep identities for unchanged terms when only the title, quote or another phase changes.
        val revised=if(old==null||cost==null||cost.amount?.currency!=old.amount?.currency)cost else {
            val parts=cost.quote.portions.mapIndexed{i,v->
                val previous=old.quote.portions.getOrNull(i)
                if(previous!=null&&v.copy(id=previous.id,declared=previous.declared,paidDate=previous.paidDate)==previous)
                    v.copy(id=previous.id)else v
            }
            cost.copy(id=old.id,quote=cost.quote.copy(portions=parts))
        }
        return copy(costs=costs.filter{it.target!=target}+listOfNotNull(revised?.copy(target=target,id=old?.id?:revised.id)))
    }
    // Move only untimed manual links with both endpoints. A dated service must
    // stay detached until the user has checked the timetable for the new day.
    internal fun relocate(destinations:Map<String,String>):Itinerary {
        val targets=destinations.toMutableMap()
        val edges=moves.map{m->
            val dest=destinations[m.from]
            if(dest!=null && dest==destinations[m.to] && m.active && m.order==null &&
                m.departure==null && m.transit.isEmpty()){
                targets[m.id]=dest
                m.copy(date=dest)
            }else m
        }
        return copy(nodes=nodes.map{n->destinations[n.id]?.let{n.copy(date=it)}?:n},
            moves=edges,costs=costs.map{c->
                val dest=targets[c.target]
                if(dest==null || c.committed || c.quote.declared>0 || c.dates.size!=1)c else c.copy(dates=listOf(dest))
            })
    }

    fun transfer(ids:Set<String>,date:String,copying:Boolean=false,before:String?=null,
                 timing:TransferTime=TransferTime.KEEP):Itinerary {
        val from=nodes.filter{it.id in ids}
        require(from.size==ids.size && from.none{it.system || (!copying && locked(it))})
        val remap=from.associate{n->
            val result=if(copying)n.copied(date) else n.copy(date=date)
            n.id to if(timing==TransferTime.KEEP)result else result.copy(time=null)
        }
        var p=if(copying)this else relocate(from.filter{it.date!=date}.associate{it.id to date})
            .copy(nodes=nodes.filter{it.id !in ids})
        val list=p.stops(date).toMutableList()
        val index=if(before==null) list.indexOfFirst{it.side=="END"}.takeIf{it>=0}?:list.size
            else list.indexOfFirst{it.id==before}.also{require(it>=0)}
        list.addAll(index,remap.values)
        p=p.replace(date,list)
        if(copying){
            fun copyEstimate(c:Cost,target:String){
                p=p.price(c.copy(id=newKey(),dates=if(c.dates.size==1)listOf(date)else c.dates,
                    quote=c.quote.copy(id=newKey(),portions=c.quote.portions.map{
                        it.copy(id=newKey(),declared=0,paidDate=null,due=null)})),target)
            }
            for(c in costs.filter{it.target in ids && !it.committed})copyEstimate(c,remap.getValue(c.target).id)
            for(m in moves.filter{it.active && it.from in ids && it.to in ids && it.order==null && it.departure==null && it.transit.isEmpty()}){
                val new=m.copy(id=newKey(),from=remap.getValue(m.from).id,to=remap.getValue(m.to).id,date=date)
                p=p.withMove(new)
                costs.find{it.target==m.id}?.let{copyEstimate(it,new.id)}
            }
        }
        p=p.reconcile()
        if(timing!=TransferTime.RECALCULATE)return p
        // Pin only times known from the arrival chain, never invent a duration
        // across a gap, or turn a next-day arrival into an earlier clock time.
        val transferred=remap.values.mapTo(mutableSetOf()){it.id}
        val clocks=p.times(date).rows.filter{it.stop.id in transferred}.associate{r->
            val arrival=r.begin?.atZone(ZoneId.of(r.zone))
            r.stop.id to arrival?.takeIf{it.toLocalDate().toString()==date}?.let{it.toLocalTime().withSecond(0).withNano(0).toString()}
        }
        return p.copy(nodes=p.nodes.map{n->clocks[n.id]?.let{n.copy(time=it,mode="FLEX")}?:n})
    }
    fun reschedule(dates:List<String>,zone:String,shift:Boolean):Itinerary {
        val calendar=dateMap(dates,shift)
        val projected=onDates(calendar)
        val byDate=projected.days.associateBy{it.date}
        val next=dates.map{d->byDate[d]?.copy(resumeBefore=null,resumeAt=null)?:DayPlan(d,zone=zone)}
        val links=selected.values.associateWith{id->
            val active=branchDays[id]?:days.associate{it.date to it.date}
            active.mapNotNull{(old,live)->calendar[live]?.let{old to it}}.toMap()
        }
        return projected.copy(days=next,branchDays=links).anchors().reconcile()
    }
}
