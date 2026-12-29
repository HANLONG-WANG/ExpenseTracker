package com.yohaku.expensetracker.domain.travel

/** Keep proposed uses in the ticket draft. Only selected, eligible rides own the unique
 * (person, segment) relation. A recorded use survives cancellation and expiration. */
fun Itinerary.covers(ticket:Ticket,use:UsePass):Boolean {
    if(use.usedAt!=null)return true
    if(ticket.type!="PASS" || ticket.state!="VALID" || use.member !in ticket.people || use.segment !in ticket.segments)return false
    val order=orders.find{o->o.active && o.segments.any{it.id==use.segment}}?:return false
    val leg=order.segments.first{it.id==use.segment}
    if(leg.state=="CANCELLED" || order.people.isNotEmpty() && use.member !in order.people)return false
    return ticket.inPeriod(leg)
}
internal fun Ticket.inPeriod(leg:Segment):Boolean {
    val departure=leg.depart.instant
    return listOfNotNull(start,activated).all{it.instant<=departure} &&
        (end==null || departure<=end.instant)
}
fun Itinerary.rides(ticket:Ticket)=ticket.uses.filter{covers(ticket,it)}
fun Itinerary.saving(ticket:Ticket,future:Boolean):TravelPriceDelta? {
    val cost=costs.find{it.target==ticket.id}?:return null
    val uses=rides(ticket)
    if(ticket.state in setOf("CANDIDATE","VOID") && uses.isEmpty() && cost.quote.declared==0L && !cost.committed)return null
    val amount=cost.amount?:return null
    val charge=if(cost.cancelled || ticket.state=="VOID" && !cost.committed)cost.quote.declared else amount.minor
    return ticket.copy(uses=uses).saving(amount.copy(minor=charge),future)
}

/** Ordinary fares are estimates only. Deduct eligible beneficiaries independently, while
 * preserving prepaid and contractually committed amounts, including deposits. */
internal fun Cost.uncovered(order:Order,uses:List<UsePass>):Cost? {
    if(committed || order.confirmed || uses.isEmpty())return this
    val legs=order.segments.filter{it.state!="CANCELLED" && (order.id==target || it.id==target)}
    if(legs.isEmpty() || order.people.isEmpty())return this
    val matched=uses.filter{u->legs.any{it.id==u.segment} && u.member in order.people}
    if(matched.isEmpty())return this
    val covered=matched.groupBy{it.member}
    val total=amount?:return takeUnless{order.people.all{covered[it]?.size==legs.size}}
    val shares=quote.portions.flatMap{it.shares.entries}.groupBy{it.key}.mapValues{(_,v)->v.sumOf{it.value}}
    val perPerson=if(shares.keys==order.people.toSet())shares else distribute(total.minor,order.people)
    val discounts=covered.mapValues{(member,rides)->
        val limit=perPerson.getValue(member)
        if(rides.size==legs.size)limit else minOf(limit,rides.sumOf{it.fare?.takeIf{it.currency==total.currency}?.minor?:0L})
    }
    // A booking may be shared differently from its passenger list. In that case allocate
    // the remaining total back to the actual beneficiaries in their original proportions.
    val remaining=if(shares.keys==perPerson.keys)discounts.toMutableMap() else {
        val discount=discounts.values.sum()
        val allocation=shares.mapValues{(_,share)->if(total.minor==0L)0L else
            (share.toBigInteger()*discount.toBigInteger()/total.minor.toBigInteger()).longValueExact()}.toMutableMap()
        var left=discount-allocation.values.sum()
        for((id,share) in shares)if(left>0 && allocation.getValue(id)<share){
            allocation[id]=allocation.getValue(id)+1
            left--
        }
        allocation
    }
    val portions=quote.portions.mapNotNull{part->
        var amount=part.minor!!
        val net=part.shares.mapValues{(member,share)->
            val discount=minOf(remaining[member]?:0L,share,amount-part.declared)
            amount-=discount
            remaining[member]=(remaining[member]?:0L)-discount
            share-discount
        }
        if(amount==0L)null else part.copy(minor=amount,shares=net)
    }
    val rest=portions.sumOf{it.minor!!}
    if(rest==0L)return null
    return copy(quote=quote.copy(unit=total.copy(minor=rest),perPerson=false,portions=portions))

}

internal fun Itinerary.passExtras():List<Cost> = tickets.flatMap{ticket->
    rides(ticket).mapNotNull{use->
        val extra=use.extra?:return@mapNotNull null
        val leg=orders.flatMap{it.segments}.first{it.id==use.segment}
        val key="supplement:"+ticket.id+":"+use.member+":"+leg.id
        val rate=costs.find{it.target==ticket.id && it.amount?.currency==extra.currency}?.quote?.rate
        Cost(key,ticket.name,Quote(extra,rate=rate,id=key,createdAt=0,portions=listOf(
            Portion("ESTIMATE",extra.minor,use.member,mapOf(use.member to extra.minor),id=key))),
            committed=use.usedAt!=null,related=listOf(ticket.id),dates=listOf(leg.depart.date),id=key)
    }
}
