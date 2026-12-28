package com.yohaku.expensetracker.domain.travel

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class CopyOptions(val plan:Boolean=true,val favorites:Boolean=true,val transport:Boolean=true,val hotels:Boolean=true,
    val checklist:Boolean=true,val budget:Boolean=true,val alerts:Boolean=false,val alternatives:Boolean=true)

/** Shared by the local copier and package import. Only allow-listed planning data crosses trips. */
class Revisit(val from:String,val start:String,val end:String,val options:CopyOptions){
    private val shift=ChronoUnit.DAYS.between(LocalDate.parse(from),LocalDate.parse(start))
    private val ids=mutableMapOf<String,String>()
    fun date(d:String)=if(d.isBlank())"" else LocalDate.parse(d).plusDays(shift).toString()
    private fun id(old:String)=ids.getOrPut(old){newKey()}
    private fun Stamp.shift():Stamp=copy(date=date(date),offset=null).confirmed()
    fun prepare(old:Preparation):Preparation {
        val items=if(options.checklist)old.items.map{it.reset().copy(id=id(it.id))}else emptyList()
        val rules=if(options.alerts)old.rules.mapNotNull{(key,v)->
            if(AlertKind.entries.any{it.name==key})key to v
            else{
                val parts=key.split("/")
                if(parts.none{it in ids})null else parts.joinToString("/"){ids[it]?:it} to v
            }
        }.toMap()else emptyMap()
        return Preparation(items,false,rules)
    }
    fun project(source:Itinerary,target:Itinerary,people:List<String>,memberKeys:Map<String,String> = emptyMap()):Itinerary{
        val orders=source.orders.filter{it.state!="CANCELLED" && when(it.type){
            "TRANSPORT"->options.transport;"STAY"->options.hotels;else->options.plan
        }}.map{o->
            val stay=o.stay?.let{Stay(it.checkIn.shift(),it.checkOut.shift(),it.latest?.shift(),it.arrive?.shift(),it.leave?.shift(),it.drop?.shift(),it.pickup?.shift())}
            val segments=o.segments.filter{it.state!="CANCELLED"}.map{s->
                Segment(id(s.id),s.mode,s.from,s.to,s.depart.shift(),s.arrive.shift(),s.meet?.shift(),s.origin,s.destination,
                    operator=s.operator,originRev=s.originRev,destinationRev=s.destinationRev)
            }
            Order(id(o.id),o.title,o.type,"INTENT",o.place,o.revision,address=o.address,people=people,count=people.size,
                start=o.start?.shift(),end=o.end?.shift(),deadline=o.deadline?.shift(),stay=stay,segments=segments,
                lead=if(options.alerts)o.lead else null)
        }
        val oldDays=source.days.associateBy{date(it.date)}
        val days=target.days.map{day->
            val old=oldDays[day.date]
            if(old==null||!options.plan)day else DayPlan(day.date,old.title,zone=old.zone,start=old.start,origin=old.origin,
                destination=old.destination,city=old.city,uid=day.uid,walkLimit=old.walkLimit)
        }
        val nodes=if(!options.plan)emptyList() else source.nodes.filter{!it.system && (it.order==null||it.kind=="RESERVATION")}.map{n->
            val d=date(n.date)
            if(n.order!=null)n.copied(d).copy(id=id(n.id),note="",locked=false,side=null)
            else n.copy(id=id(n.id),date=d,skipped=false,start=n.start?.shift(),end=n.end?.shift(),
                earliest=n.earliest?.shift(),deadline=n.deadline?.shift(),photos=emptyList(),side=null,business=null)
        }
        val moves=source.moves.filter{m->m.active&&m.order==null&&nodes.any{it.id==ids[m.from]}&&nodes.any{it.id==ids[m.to]}}.map{m->
            m.copy(id=id(m.id),from=id(m.from),to=id(m.to),date=m.date?.let(::date),transit=emptyList(),
                departure=m.departure?.shift(),arrival=m.arrival?.shift())
        }
        val targets=(nodes.map{it.id}+moves.map{it.id}+orders.flatMap{listOf(it.id)+it.segments.map{seg->seg.id}}).toSet()
        val costs=source.costs.mapNotNull{cost->
            val key=ids[cost.target]?.takeIf{it in targets}?:return@mapNotNull null
            if(cost.cancelled)return@mapNotNull null
            val q=cost.quote
            val payer=q.portions.map{it.payer}.distinct().singleOrNull()?.let{memberKeys[it]}
            Cost(key,cost.title,Quote(q.unit,q.count,q.perPerson,q.rate).allocate(people,payer),cost.category,cost.categoryName,
                dates=cost.dates.map(::date),id=id(cost.id))
        }
        return Itinerary(days,nodes,moves,costs,orders,basis=target.basis,walkLimit=target.walkLimit,
            defaultStart=target.defaultStart,base=target.base,window=source.window.mapNotNull{ids[it]}.filter{it in targets}).anchors().reconcile()
    }
}
