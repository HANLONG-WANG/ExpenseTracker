package com.yohaku.expensetracker.domain.travel

import java.time.LocalDate

/** Null follows the booked nights. The empty key is an explicit suppression for that side. */
fun Itinerary.anchors():Itinerary {
    var plan=copy(nodes=nodes.filterNot{it.system}.map{it.copy(side=null)})
    val hotels=orders.filter{it.active && it.stay!=null}
    for(day in days)for(side in listOf("START","END")){
        val morning=side=="START"
        val manual=if(morning)day.origin else day.destination
        if(manual=="")continue
        val night=if(morning)LocalDate.parse(day.date).minusDays(1).toString() else day.date
        val hotel=if(manual==null)hotels.firstOrNull{h->val s=h.stay!!
            night in s.nights && (if(morning)s.autoStart else s.autoEnd)} else null
        if(manual==null && hotel==null)continue
        val list=plan.stops(day.date)
        val boundary=if(morning)list.firstOrNull() else list.lastOrNull()
        val same=boundary!=null && !boundary.skipped && boundary.side==null && if(manual!=null)boundary.place==manual else
            boundary.order==hotel?.id && boundary.kind in setOf("STAY_IN","STAY_OUT","BAG")
        if(same)plan=plan.replace(day.date,list.map{if(it.id==boundary.id)it.copy(side=side) else it})
        else{
            val stay=hotel?.stay
            if(stay!=null && !morning && night==stay.checkIn.date && stay.arrive?.date?.let{it>night}==true)continue
            val n=Stop(id="anchor:${day.date}:$side:${manual?:hotel!!.id}",date=day.date,title=hotel?.title.orEmpty(),
                kind="ANCHOR",place=manual?:hotel?.place,revision=hotel?.revision,order=hotel?.id,side=side,minutes=0,
                zone=stay?.checkIn?.zone)
            plan=plan.insert(n)
        }
    }
    return plan
}

/** Ticket validity follows the actual service, not mutable instructions or seat assignments. */
private fun Segment.service()=listOf(id,mode,from,to,origin,destination,depart.instant,arrive.instant,
    operator,details.filterKeys{it in setOf("train","flight","service","line")},state=="CANCELLED")
fun Order.changesService(other:Order,legs:List<String> = emptyList()):Boolean {
    fun Order.services()=segments.filter{legs.isEmpty() || it.id in legs}.map{it.service()}
    return services()!=other.services() || start!=other.start || end!=other.end || place!=other.place ||
        stay?.checkIn!=other.stay?.checkIn || stay?.checkOut!=other.stay?.checkOut || people.toSet()!=other.people.toSet()
}
fun Itinerary.reserve(input:Order,at:Long,before:String?=null,covered:Long?=null):Itinerary {
    val old=orders.find{it.id==input.id}
    val linked=nodes.find{it.id==input.linkedNode}
    fun successor(n:Stop)=stops(n.date).dropWhile{it.id!=n.id}.drop(1).firstOrNull{!it.system && it.order!=input.id}?.id
    val o=when{
        old?.original!=null->input.copy(original=old.original,originalBefore=old.originalBefore)
        linked!=null && input.active->{
            require(linked.order==null && facts.none{it.node==linked.id})
            input.copy(original=linked,originalBefore=successor(linked))
        }
        else->input
    }
    require(o.title.isNotBlank() && o.count>0 && old?.state !in setOf("CANCELLED","USED"))
    if(old?.confirmed==true)require(o.confirmed || o.state=="CANCELLED")
    val cancel=o.state=="CANCELLED"
    val past=facts.map{it.node}.toSet()
    val previous=nodes.filter{it.order==o.id && !it.system}
    val retained=previous.filter{it.id in past || old?.segments?.any{s->s.id==it.segment && s.state=="USED"}==true}
    val current=copy(orders=orders.filter{it.id!=o.id}+o,
        history=if(old!=null && old!=o)history+Change(old,at,o.state) else history,
        tickets=tickets.map{t->
            if(t.order!=o.id || t.state in setOf("USED","VOID"))t else when {
                cancel || t.segments.isNotEmpty() && t.segments.all{id->o.segments.any{it.id==id && it.state=="CANCELLED"}}->t.copy(state="VOID")
                old!=null && old.changesService(o,t.segments)->t.copy(state="CANDIDATE")
                else->t
            }
        },
        moves=moves.filter{it.order!=o.id},
        nodes=nodes.filter{it.order!=o.id || it in retained})
    var p=current
    if(!o.active){
        for(n in previous.filter{it !in retained && it.kind=="RESERVATION"}){
            val free=o.original?:n.copy(order=null,mode="FLEX",locked=false,start=null,end=null,deadline=null,kind="STOP")
            val next=(if(free.date==n.date)successor(n) else o.originalBefore)
            val position=next?.takeIf{id->p.stops(free.date).any{it.id==id}}
            p=if(position==null && free.date==n.date)p.replace(free.date,p.stops(free.date)+free)
                else p.insert(free,position)
        }
        val removed=setOf(o.id)+old?.segments.orEmpty().map{it.id}
        val oldCost=costs.find{it.target==o.id}
        val paid=covered?:oldCost?.quote?.declared?:0
        val fee=o.cancelFee?.takeIf{cancel}
        if(paid>0 && fee!=null)require(fee.currency==oldCost!!.amount!!.currency)
        val rest=if(fee!=null) (fee.minor-paid).coerceAtLeast(0) else 0L
        val retainedCosts=costs.map{if(it.target in removed)it.copy(cancelled=true) else it}
        p=p.copy(costs=retainedCosts)
        if(rest>0){
            val payer=oldCost?.quote?.portions?.mapNotNull{it.payer}?.distinct()?.singleOrNull()
            val q=Quote(fee!!.copy(minor=rest),rate=oldCost?.quote?.rate).allocate(o.people,payer)
            p=p.price(Cost("fee:"+o.id,o.title,q,committed=true,dates=listOfNotNull(o.date)),"fee:"+o.id)
        }
        return p.anchors().reconcile()
    }
    fun add(key:String,kind:String,start:Stamp,end:Stamp?=null,earliest:Stamp?=null,deadline:Stamp?=null,
            segment:Segment?=null,place:String?=o.place,revision:String?=o.revision,title:String=o.title) {
        val id=if(kind=="RESERVATION" && o.linkedNode!=null)o.linkedNode else "${o.id}:$key"
        if(id in past || retained.any{it.id==id})return
        val source=o.original?.takeIf{it.id==id}
        val site=source?.place?:place
        val version=source?.revision?:revision
        // An added stop (e.g. baggage drop) can share only an unambiguous area
        // recorded by this booking at the same pinned location.
        val prior=previous.find{it.id==id}
        val area=source?.area.orEmpty().ifBlank{
            when{
                site==null || version==null->""
                prior!=null && (prior.place!=site || prior.revision!=version)->""
                !prior?.area.isNullOrBlank()->prior.area
                else->previous.filter{it.place==site && it.revision==version && it.area.isNotBlank()}
                    .map{it.area}.distinct().singleOrNull().orEmpty()
            }
        }
        val n=(source?:Stop(id,start.date,title)).copy(date=start.date,kind=kind,mode="FIXED",
            place=site,revision=version,area=area,zone=start.zone,time=start.time,
            minutes=end?.let{start.instant.untilMinutes(it.instant)}?:source?.minutes,
            locked=o.confirmed,order=o.id,segment=segment?.id,skipped=false,
            start=start,end=end,earliest=earliest,deadline=deadline,exitPlace=if(kind=="TRANSPORT")segment?.destination else null)
        val existing=nodes.find{it.id==id && it.date==n.date}
        val position=when {
            existing!=null && (source!=null || existing.start==start)->successor(existing)
            else->before
        }
        p=if(existing!=null && source!=null && p.nodes.any{it.id==id})
            p.copy(nodes=p.nodes.map{if(it.id==id)n else it})
        else if(existing!=null && position==null && (source!=null || existing.start==start))
            p.replace(n.date,p.stops(n.date)+n)
        else p.insert(n,position?.takeIf{next->p.nodes.any{it.date==n.date && it.id==next}})

    }
    o.stay?.let{s->
        require(s.nights.isNotEmpty() && (s.latest==null||s.latest.instant>=s.checkIn.instant))
        s.drop?.let{add("drop","BAG",it)}
        add("in","STAY_IN",s.arrive?:s.checkIn,earliest=s.checkIn,deadline=s.latest)
        add("out","STAY_OUT",s.leave?:s.checkOut,deadline=s.checkOut)
        s.pickup?.let{add("pickup","BAG",it)}
    }
    for(s in o.segments.filter{it.state!="CANCELLED"}){
        require(s.depart.instant<s.arrive.instant && s.from.isNotBlank() && s.to.isNotBlank() &&
            s.details.keys.all{it in s.mode.fields}){"请核对区间与两端日期 / 区間と両端の日付を確認してください"}
        if(s.replaces!=null){
            val edge=moves.first{it.id==s.replaces}
            require(s.depart.date==s.arrive.date && edge.date==s.depart.date)
            p=p.withMove(edge.copy(id=s.id,mode=s.mode.name,minutes=null,order=o.id,departure=s.depart,arrival=s.arrive,
                summary=o.title,meters=null,walk=null,wait=0,fares=emptyMap(),selected=null,transit=emptyList()))
        }else{
            val overnight=s.depart.date!=s.arrive.date
            add(s.id,"TRANSPORT",s.depart,s.arrive,deadline=s.meet,segment=s,place=s.origin,revision=s.originRev,
                title="${s.from} → ${s.to}")
            if(overnight)add(s.id+":end","ARRIVAL",s.arrive,segment=s,place=s.destination,
                revision=s.destinationRev,title=s.to)
        }
    }
    if(o.type !in setOf("INSURANCE","PASS") && o.stay==null && o.segments.isEmpty())o.start?.let{
        require(o.end==null || o.end.instant>=it.instant)
        add("main","RESERVATION",it,o.end,deadline=o.deadline)
    }
    return p.anchors().reconcile()
}

val orderFields=mapOf("MEAL" to listOf("table","course","allergy"),"ENTRY" to listOf("entrance","tier","sale"),
    "INSURANCE" to listOf("policy","line24"),"OTHER" to listOf("service","person"))
