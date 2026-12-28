package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.db.YohakuDatabase
import com.yohaku.expensetracker.domain.travel.*

/**
 * Keep queryable identities, instants and amounts outside the version documents. Diff by identity,
 * not list position. Deferred keys allow an atomic switch of both ends of a connection.
 */
internal suspend fun YohakuDatabase.workingRelations(t:Trip,p:Itinerary,verify:Boolean=false) {
    val (b,a)=t
    val dao=planRows()
    val days=travelDao().days(b,a).associateBy{it.date}
    val nodes=p.nodes.associateBy{it.id}
    val legs=p.moves.map{it.id}.toSet()
    val orders=p.orders.map{it.id}.toSet()
    val segments=p.orders.flatMap{it.segments}.map{it.id}.toSet()
    val tickets=p.tickets.map{it.id}.toSet()
    val nights=p.orders.flatMap{o->o.stay?.nights.orEmpty().map{NightRow(b,a,o.id+":"+it,o.id,it,o.active)}}
    val nightIds=nights.map{it.id}.toSet()
    fun Stamp?.ms()=this?.instant?.toEpochMilli()
    suspend fun <T> sync(old:List<T>,next:List<T>,id:(T)->String,save:suspend (List<T>)->Unit,remove:suspend (List<T>)->Unit){
        val was=old.associateBy(id)
        val will=next.associateBy(id)
        require(will.size==next.size)
        if(verify){require(was==will){"旅行明细与版本不一致 / 旅の明細と版が一致しません"};return}
        val deleted=old.filter{id(it) !in will}
        val changed=next.filter{it!=was[id(it)]}
        if(deleted.isNotEmpty())remove(deleted)
        if(changed.isNotEmpty())save(changed)
    }
    sync(dao.readBooking(b,a),p.orders.map{o->
        BookingRow(b,a,o.id,o.title,o.type,o.state,o.revision,
            (o.stay?.checkIn?:o.segments.firstOrNull()?.depart?:o.start).ms(),
            (o.stay?.checkOut?:o.segments.lastOrNull()?.arrive?:o.end).ms())
    },BookingRow::id,dao::saveBooking,dao::removeBooking)
    sync(dao.readSegment(b,a),p.orders.flatMap{o->o.segments.mapIndexed{i,s->
        SegmentRow(b,a,s.id,o.id,i,s.mode.name,s.depart.ms()!!,s.arrive.ms()!!,s.originRev,s.destinationRev,s.state?:o.state)
    }},SegmentRow::id,dao::saveSegment,dao::removeSegment)
    sync(dao.readNight(b,a),nights,NightRow::id,dao::saveNight,dao::removeNight)
    val nodeRows=p.nodes.groupBy{it.date}.flatMap{(date,list)->
        val day=days[date]
        list.mapIndexed{i,n->
            NodeRow(b,a,n.id,day?.id,date.ifEmpty{null},day?.let{1024L*(i+1)},n.kind,n.mode,n.revision,n.order,n.segment,
                n.start.ms(),n.end.ms(),n.minutes,n.skipped,n.locked)
        }
    }
    sync(dao.readNode(b,a),nodeRows,NodeRow::id,dao::saveNode,dao::removeNode)
    val anchors=p.days.flatMap{day->listOf("START" to day.origin,"END" to day.destination).mapNotNull{(side,choice)->
        val node=p.nodes.singleOrNull{it.date==day.date && it.side==side}
        if(node==null && choice==null)return@mapNotNull null
        val dayId=days.getValue(day.date).id
        val policy=when(choice){null->"AUTO";""->"NONE";else->"MANUAL"}
        require((policy=="NONE")== (node==null))
        AnchorRow(b,a,"$dayId:$side",dayId,side,policy,node?.id,node?.order)
    }}
    sync(dao.readAnchor(b,a),anchors,AnchorRow::id,dao::saveAnchor,dao::removeAnchor)
    val edges=p.moves.map{m->
        val pair=if(m.active)"${m.from.length}:${m.from}${m.to}" else null
        if(m.active)require(m.from in nodes && m.to in nodes && m.matches(nodes.getValue(m.from),nodes.getValue(m.to)))
        LegRow(b,a,m.id,m.from.takeIf{it in nodes},m.to.takeIf{it in nodes},pair,m.mode,m.ride,m.meters,m.walk,m.wait,m.buffer,m.order)
    }
    val prior=dao.readLeg(b,a)
    if(!verify){
        val active=edges.associateBy{it.id}
        val detached=prior.filter{it.pairKey!=null && active[it.id]?.pairKey!=it.pairKey}
        if(detached.isNotEmpty())dao.saveLeg(detached.map{it.copy(pairKey=null)})
    }
    sync(prior,edges,LegRow::id,dao::saveLeg,dao::removeLeg)
    sync(dao.readTicket(b,a),p.tickets.map{TicketRow(b,a,it.id,it.order,it.name,it.type,it.state,it.account,it.start.ms(),it.end.ms())},
        TicketRow::id,dao::saveTicket,dao::removeTicket)
    sync(dao.readProof(b,a),p.tickets.flatMap{ticket->ticket.proofs.mapIndexed{i,proof->
        ProofRow(b,a,ticket.id+":"+i,ticket.id,proof.asset,proof.member,proof.segment,proof.page)
    }},ProofRow::id,dao::saveProof,dao::removeProof)
    sync(dao.readPassUse(b,a),p.tickets.flatMap{ticket->p.rides(ticket).map{u->
        PassUseRow(b,a,ticket.id+":"+u.member+":"+u.segment,ticket.id,u.member,u.segment,u.fare?.minor,u.extra?.minor,
            u.fare?.currency?:u.extra?.currency,u.usedAt)
    }},PassUseRow::id,dao::savePassUse,dao::removePassUse)
    sync(dao.readCost(b,a),p.costs.map{c->CostRow(b,a,c.id,c.target,c.title,c.category,when{
        c.cancelled->"CANCELLED";c.committed->"COMMITTED";else->"ESTIMATE"},c.quote.id)
    },CostRow::id,dao::saveCost,dao::removeCost)
    val targets=p.costs.flatMap{c->(listOf(c.target)+c.related).distinct().map{key->
        CostTargetRow(b,a,c.id+":"+key,c.id,key,if(key==c.target)"SOURCE" else "RELATED",
            key.takeIf{it in nodes},key.takeIf{it in legs},key.takeIf{it in orders},key.takeIf{it in segments},
            key.takeIf{it in nightIds},key.takeIf{it in tickets})
    }}
    sync(dao.readCostTarget(b,a),targets,CostTargetRow::id,dao::saveCostTarget,dao::removeCostTarget)
    val rates=p.costs.mapNotNull{c->c.quote.rate?.let{r->
        RateRow(b,a,c.quote.id,c.quote.unit?.currency?:p.base,r.base,r.rate,r.date,r.source,c.quote.createdAt)
    }}
    sync(dao.readRate(b,a),rates,RateRow::id,dao::saveRate,dao::removeRate)
    sync(dao.readQuote(b,a),p.costs.map{c->with(c.quote){
        QuoteRow(b,a,id,c.id,unit?.minor,unit?.currency,count,perPerson,mode,rate?.let{id},createdAt)
    }},QuoteRow::id,dao::saveQuote,dao::removeQuote)
    val obligations=p.costs.flatMap{c->c.quote.portions.map{part->
        ObligationRow(b,a,part.id,c.id,c.quote.id,part.payer,part.kind,part.minor,part.due.ms(),if(c.cancelled)"VOID" else "OPEN")
    }}
    sync(dao.readObligation(b,a),obligations,ObligationRow::id,dao::saveObligation,dao::removeObligation)
    val portions=p.costs.flatMap{it.quote.portions}
    sync(dao.readShare(b,a),portions.flatMap{part->part.shares.entries.mapIndexed{i,(member,value)->
        ShareRow(b,a,part.id+":"+member,part.id,member,i,value)
    }},ShareRow::id,dao::saveShare,dao::removeShare)
    sync(dao.readClaim(b,a),portions.filter{it.declared>0}.map{
        ClaimRow(b,a,it.id,it.id,it.payer,it.paidDate,it.declared,"DECLARED")
    },ClaimRow::id,dao::saveClaim,dao::removeClaim)
}
