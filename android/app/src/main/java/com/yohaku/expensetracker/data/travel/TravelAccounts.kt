package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.activity.apportion
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

data class TripAccounts(val payments:List<TripPayment> = emptyList(),val links:List<CostLink> = emptyList(),
    val funds:List<FundLink> = emptyList(),val categories:List<TreatCategory> = emptyList(),val openings:List<DayOpening> = emptyList(),val decisions:List<ClaimCheck> = emptyList(),
    val places:Map<String,PlaceRevision> = emptyMap()) {
    fun active(link:CostLink)=payments.any{it.id==link.paymentId&&it.state=="VALID"}
    fun protected(link:CostLink)=active(link)||link.claimMinor>0&&decisions.none{it.portionId==link.portionId&&it.decision=="INDEPENDENT"}
    fun locked(cost:Cost)=links.any{it.costId==cost.id&&protected(it)}||cost.quote.portions.any{p->
        p.declared>0||funds.any{it.id==p.id}
    }
    fun covered(cost:Cost)=cost.quote.portions.sumOf{p->coverage(p,cost.cancelled).let{it.paid+it.unbooked}}
    fun assigned(source:String)=payments.singleOrNull{it.activeKey==source&&it.state=="VALID"}?.let{p->links.filter{it.paymentId==p.id}}.orEmpty()
    fun coverage(part:Portion,closed:Boolean=false):Coverage {
        val rows=links.filter{it.portionId==part.id}
        val valid=rows.filter{row->payments.any{it.id==row.paymentId&&it.state=="VALID"}}
        val paid=valid.sumOf{it.orderMinor}
        val matched=valid.sumOf{it.claimMinor}
        val declared=(part.declared-matched).coerceAtLeast(0)
        val disputed=declared>0 && (decisions.any{it.portionId==part.id&&it.decision=="DISPUTED"}||
            rows.any{it !in valid&&protected(it)})
        return Coverage(paid,declared,
            if(closed||valid.any{it.final})0L else part.minor?.let{(it-paid-declared).coerceAtLeast(0)},disputed)
    }
}
internal fun TripAccounts.claimEvidence(part:Portion,code:String,sources:List<PaymentSource>):String {
    val amount=coverage(part).unbooked
    if(amount==0L)return ""
    return sources.filter{p->p.currency==code&&p.amount-assigned(p.key).sumOf{it.originalMinor}==amount&&
        (part.paidDate==null||part.paidDate==p.date)}.sortedBy{it.key}.joinToString{it.key+":"+it.revision+":"+amount}
}
internal fun TripAccounts.unresolved(part:Portion,code:String,sources:List<PaymentSource>):Boolean {
    if(coverage(part).unbooked==0L)return false
    val evidence=claimEvidence(part,code,sources)
    val check=decisions.singleOrNull{it.portionId==part.id}
    return coverage(part).disputed || evidence.isNotEmpty()&&check?.evidence!=evidence
}
data class Coverage(val paid:Long,val unbooked:Long,val remaining:Long?,val disputed:Boolean)
internal suspend fun YohakuDatabase.accountsFor(t:Trip)=with(moneyDao()){
    val (b,a)=t
    val rows=costLinks(b,a)
    val refs=rows.mapNotNull{it.placeRevisionId}.distinct()
    val places=refs.chunked(500).flatMap{placeDao().pinned(b,it)}.associateBy{it.id}
    TripAccounts(tripPayments(b,a),rows,fundLinks(b,a),treatCategories(b,a),dayOpenings(b,a),checks(b,a),places)
}
data class CostPoint(val key:String,val title:String,val date:String?,val paymentDate:String?,val placeRevisionId:String?,
    val category:String?,val base:Long,val costId:String?,val eventId:String?,val variable:Boolean,
    val latitude:Double?=null,val longitude:Double?=null,val kind:String="ACTUAL",
    val branchPlaceId:String?=null,val branchName:String?=null)
data class TravelTotals(val spent:Long,val declared:Long,val due:Long,val estimate:Long,val budget:Long?,
    val missing:Map<String,Long>,val missingPrice:Int,val disputed:Set<String>,val points:List<CostPoint>,val unassigned:Long,val pendingClaims:List<Pair<String,TravelPrice>> = emptyList(),
    val reviewCosts:Set<String> = emptySet(),val reviewSources:Set<String> = emptySet()) {
    val total get()=spent+declared+due+estimate
    val missingRate get()=missing.size
    val complete get()=missing.isEmpty()&&missingPrice==0&&disputed.isEmpty()
    val balance get()=budget?.minus(spent)
    val free get()=balance?.minus(declared)?.minus(due)
    val planned get()=free?.minus(estimate)
    fun today(opening:DayOpening):Long =
        dailyShare(opening.freeMinor,opening.daysLeft)+(requireNotNull(free)-opening.freeMinor)
    fun dailyShare(amount:Long,days:Int):Long =
        Math.floorDiv(amount,days.toLong())+if(Math.floorMod(amount,days.toLong())>0)1 else 0
    fun trend(days:List<String>,today:String):Long {
        val previous=days.filter{it<today}
        if(previous.isEmpty()||today !in days)return total
        val variable=points.filter{it.variable&&it.date in days}
        val average=variable.filter{it.kind=="ACTUAL"&&it.date in previous}.sumOf{it.base}/previous.size
        val used=variable.filter{it.kind=="ACTUAL"&&it.date==today}.sumOf{it.base}
        return total-variable.filter{it.kind=="ESTIMATE"&&it.date!!>=today}.sumOf{it.base}+
            average*days.count{it>today}+(average-used).coerceAtLeast(0)
    }
}
internal fun List<Long>.pieces(amount:Long):List<Long> {
    if(amount==0L)return List(size){0L}
    return apportion(kotlin.math.abs(amount),map{it.toBigDecimal()}).map{if(amount<0)-it else it}
}
@Serializable data class MoneyCell(val party:String,val original:Long,val base:Long)
fun CostLink.parts()=Json.decodeFromString<List<MoneyCell>>(cells)
fun CostLink.days()=Json.decodeFromString<List<String>>(useDates)
fun Member.party()=when(kind){"ME"->"ME";else->friendId?:"guest:"+id}
/** Only the slot explicitly claimed in settings has a historical anonymous key.
 * Use these aliases for attribution only. Refunds and formal balances keep their saved keys. */
internal fun Member.partyKeys()=if(identityKey=="CLAIM:$id")setOf(party(),"guest:$id")else setOf(party())
internal fun Member.includesParty(key:String)=key in partyKeys()

internal data class MemberPayments(val paid:Long,val share:Long,val rows:List<PaymentSource>,val missingRate:Boolean)
internal fun BookSnapshot.memberPayments(member:Member,sources:List<PaymentSource>):MemberPayments {
    val keys=member.partyKeys()
    val rows=sources.filter{it.payer in keys||it.parts.any{v->v.party in keys}}
    val paid=rows.filter{it.payer in keys}.sumOf{v->v.eventId?.let{netExpense(eventById.getValue(it))}?:
        ((v.base?:0)-activeReturns(v).sumOf{it.baseMinor})}
    val share=rows.sumOf{v->netParts(v).filter{it.party in keys}.sumOf{it.base}}
    val extra=if(member.kind=="ME")visibleComponents().filter{activityByEvent[it.eventId]==member.activityId}.sumOf{it.baseMinor}else 0
    return MemberPayments(paid+extra,share+extra,rows,rows.any{it.base==null})
}

private fun Cost.targets()=listOf(target)+related
private fun Stop.matches(targets:Collection<String>)=id in targets || order in targets || segment in targets

/** A payment keeps its original use dates when a stop moves. A stay also covers its
 * checkout stop, which has no night of its own. Only confirmed visits are candidates. */
internal fun Itinerary.visitsWithoutSpend(points:List<CostPoint>,aliases:Map<String,String> = emptyMap(),placeId:(CostPoint)->String?):List<Stop> {
    if(facts.isEmpty())return emptyList()
    val confirmed=facts.map{it.node}.toSet()
    val actual=points.filter{it.kind=="ACTUAL"}
    val spentDays=actual.mapNotNull{v->placeId(v)?.let{(aliases[it]?:it) to v.date}}.toSet()
    val paid=actual.mapNotNull{it.costId}.toSet()
    val targets=costs.filter{it.id in paid}.flatMap{it.targets()}.toSet()
    return nodes.filter{n->n.id in confirmed && n.place!=null && !n.matches(targets) && ((aliases[n.place]?:n.place) to n.date) !in spentDays}
}

/** City-only edits do not change a revision ID. Prefer the paid project's recorded
 * area even in that case, then other unambiguous evidence for this location. */
internal fun PlaceRevision.historicalArea(current:PlaceItem,nodes:List<Stop>,pinned:Map<String,PlaceRevision>,cost:Cost?=null):String? {
    // Day boundary anchors are regenerated from current settings, not booking history.
    val stops=nodes.filter{!it.system && it.place==placeId && it.area.isNotBlank() &&
        (it.revision==id || pinned[it.revision]?.canSyncHoursWith(this)==true)}
    if(stops.isNotEmpty()){
        val targets=cost?.targets().orEmpty()
        val evidence=stops.filter{it.matches(targets)}.ifEmpty{stops.filter{it.revision==id}}.ifEmpty{stops}
        return evidence.map{it.area}.distinct().singleOrNull()
    }
    return cityAtSameLocation(current)
}

internal fun PlaceRevision.cityAtSameLocation(current:PlaceItem)=current.place.cityId?.takeIf{
    placeId==current.place.id && (id==current.place.currentRevisionId || fields.sameLocation(current.fields))
}

fun Itinerary.placeFor(c:Cost)=nodes.find{it.id==c.target}?.revision?:orders.find{it.id==c.target}?.revision
fun Itinerary.datesFor(c:Cost)=c.dates.ifEmpty{
    orders.find{it.id==c.target}?.stay?.nights.orEmpty().ifEmpty{
        listOfNotNull(nodes.find{it.id==c.target}?.date?:moves.find{it.id==c.target}?.date?:orders.find{it.id==c.target}?.date)
    }
}

/** Columns always close to the original payer split. Each confirmed return consumes the original
 * units of its beneficiary, never a different person's share of the same project. */
internal fun BookSnapshot.netGrid(p:PaymentSource,links:List<CostLink>,
    onCredit:((refund:String,portion:String,party:String,base:Long)->Unit)?=null):Map<String?,List<MoneyCell>> {
    val grid=linkedMapOf<String?,MutableList<MoneyCell>>()
    for(link in links)grid[link.portionId]=link.parts().toMutableList()
    grid[null]=p.parts.map{v->
        val allocated=grid.values.flatten().filter{it.party==v.party}
        MoneyCell(v.party,v.minor-allocated.sumOf{it.original},v.base-allocated.sumOf{it.base})
    }.toMutableList()
    // Old solo purchases have actual ledger refunds but no migrated benefit rows.
    // A LEGACY treat cannot be inferred and stays a separate adjustment.
    if(p.eventId!=null&&p.parts.singleOrNull()?.party=="ME"){
        val returns=activeReturns(p).map{it.id}.toSet()
        for(e in confirmedRefunds[p.eventId].orEmpty().filterNot{it.id in returns}.sortedWith(compareBy({it.date},{it.id}))){
            val buckets=grid.entries.filter{it.value.first().original>0}
            val amounts=buckets.map{it.value.first().original}.pieces(e.amountMinor)
            val bases=amounts.pieces(e.baseMinor)
            buckets.forEachIndexed{i,(portion,row)->
                val v=row.first()
                if(portion!=null)onCredit?.invoke(e.id,portion,v.party,bases[i])
                row[0]=v.copy(original=v.original-amounts[i],base=v.base-bases[i])
            }
        }
    }
    for(r in activeReturns(p)){
        val shares=benefits(r.id)
        if(shares.isEmpty()){
            grid.getValue(null).add(MoneyCell("LEGACY",-r.amountMinor,-r.baseMinor))
            continue
        }
        // A refund follows the event to a different activity, but its old project does not.
        val target=r.target?.takeIf{it in grid}
        val canAssign=target!=null&&r.method=="AUTO"&&p.parts.size>1&&
            grid.getValue(target).sumOf{it.original}>=r.amountMinor
        for(share in shares.filter{it.minor>0}){
            val buckets=grid.entries.filter{(id,row)->(target==null||id==target) && row.any{it.party==share.party&&it.original>0}}
            val weights=buckets.map{(_,row)->row.single{it.party==share.party}.original}
            require(weights.sum()>=share.minor){
                if(canAssign)
                    "项目内的可退份额不足，请在退款受益人中选「指定金额」 / 項目の返金可能額が不足しています。返金の配分で「金額を指定」を選んでください"
                else "项目内的可退份额不足，请调整退款金额或退款项目 / 項目の返金可能額が不足しています。金額か返金項目を変更してください"
            }
            val credits=weights.pieces(share.minor)
            val bases=credits.pieces(share.baseMinor)
            buckets.forEachIndexed{i,(portion,row)->
                if(portion!=null)onCredit?.invoke(r.id,portion,share.party,bases[i])
                val at=row.indexOfFirst{it.party==share.party};val old=row[at]
                row[at]=old.copy(original=old.original-credits[i],base=old.base-bases[i])
            }
        }
    }
    return grid
}

fun BookSnapshot.travelTotals(t:Trip,plan:Itinerary,data:TripAccounts,members:List<Member>,
    basis:String=t.budgetBasis,day:String?=null):TravelTotals {
    val a=t.activityId
    val me=members.firstOrNull{it.kind=="ME"}?.id
    val points=mutableListOf<CostPoint>()
    val pendingClaims=mutableListOf<Pair<String,TravelPrice>>()
    val unknown=mutableMapOf<String,Long>()
    val review=mutableSetOf<String>()
    // Titles are not unique (e.g. several transit legs on one day). Keep the actual
    // identifiers at the point where an amount is excluded from the projection.
    val reviewCosts=mutableSetOf<String>()
    val reviewSources=mutableSetOf<String>()
    var missing=0;var unassigned=0L
    // Split the running total for each stay, then subtract the previous distribution. This
    // conserves every installment and avoids giving the first night each separate remainder.
    val accumulated=mutableMapOf<Pair<String,List<String>>,Long>()
    fun point(row:CostPoint,dates:List<String>){
        val days=dates.distinct()
        if(days.isEmpty()){if(day==null||row.date==day)points+=row;return}
        val key=(row.costId?:row.key) to days
        val prior=accumulated[key]?:0L
        val next=Math.addExact(prior,row.base)
        accumulated[key]=next
        val weights=List(days.size){1L}
        val old=weights.pieces(prior)
        val values=weights.pieces(next)
        days.forEachIndexed{i,d->if(day==null||day==d)points+=row.copy(base=values[i]-old[i],date=d)}
    }
    val sources=paymentSources(a)
    for(p in sources){
        if(basis=="PAID"&&p.eventId==null)continue
        if(p.base==null){
            val sum=if(basis=="MINE")p.parts.filter{it.party=="ME"}.sumOf{it.minor}else p.amount
            if(sum!=0L&&(day==null||day==p.date)){
                unknown[p.currency]=(unknown[p.currency]?:0)+sum
                reviewSources+=p.key
            }
            continue
        }
        data.payments.find{it.activeKey==p.key&&it.state=="REVIEW"}?.let{review+=p.title;reviewSources+=p.key}
        val links=data.assigned(p.key)
        val category=p.categoryId?:data.categories.find{it.treatId==p.treatId}?.categoryId
        val grid=netGrid(p,links)
        val pending=activeReturns(p).filterNot{p.parts.singleOrNull()?.party=="ME"}.filter{it.method=="LEGACY"}.sumOf{it.baseMinor}
        if(pending>0&&basis=="MINE"&&activeReturns(p).sumOf{it.amountMinor}<p.amount){unassigned+=pending;review+=p.title;reviewSources+=p.key}
        val expected=when(basis){
            "MINE"->netParts(p).filter{it.party=="ME"}.sumOf{it.base}
            else->p.eventId?.let{netExpense(eventById.getValue(it))}?:p.base-activeReturns(p).sumOf{it.baseMinor}
        }
        var rest=expected
        for((id,cells) in grid){
            val link=links.find{it.portionId==id}
            val amount=if(id==null)rest else cells.filter{basis!="MINE"||it.party=="ME"}.sumOf{it.base}
            rest-=amount
            if(amount==0L)continue
            val cost=plan.costs.find{it.id==link?.costId}
            val dates=link?.days().orEmpty()
            val row=CostPoint(p.key,p.title,p.date,p.date,link?.placeRevisionId,category,amount,link?.costId,p.eventId,
                cost?.committed!=true)
            point(if(link==null && links.isNotEmpty())row else paymentLocation(row,data),dates)
        }
    }
    visibleComponents().filter{activityByEvent[it.eventId]==a}.forEach{fee->
        point(CostPoint("F:"+fee.id,fee.position,fee.date,fee.date,null,null,fee.baseMinor,null,fee.eventId,false),emptyList())
    }
    for(c in plan.effective(day)){
        val price=c.amount
        val dates=plan.datesFor(c)
        if(day!=null&&dates.isNotEmpty()&&day !in dates)continue
        if(price==null){missing++;reviewCosts+=c.id;continue}
        val whole=(if(c.cancelled)plan.costs.find{it.id==c.id}?:c else c).baseAmount(book.currency)
        val portions=c.quote.portions
        val baseParts=whole?.let{portions.map{it.minor?:0}.pieces(it)}
        portions.forEachIndexed{i,part->
            val cover=data.coverage(part,c.cancelled)
            val conflict=data.unresolved(part,price.currency,sources)
            if(conflict){
                pendingClaims+=c.title to price.copy(minor=cover.unbooked)
                review+=c.title
                reviewCosts+=c.id
            }
            val remaining=cover.remaining?:run{missing++;reviewCosts+=c.id;return@forEachIndexed}
            if(remaining+cover.unbooked==0L)return@forEachIndexed
            val value=part.minor?:return@forEachIndexed
            val open=cover.unbooked+remaining
            val mine=when(basis){
                "PAID"->when(part.payer){null->{missing++;reviewCosts+=c.id;return@forEachIndexed};me->open;else->0}
                "MINE"->if(open==value)part.shares[me]?:0L else data.plannedShares(part,members,open)["ME"]?:0L
                else->open
            }
            if(mine==0L)return@forEachIndexed
            val portionsLeft=listOf(cover.unbooked,remaining)
            if(baseParts==null){
                val values=portionsLeft.pieces(mine)
                val amount=values[1]+if(conflict)0 else values[0]
                if(amount!=0L){
                    unknown[price.currency]=(unknown[price.currency]?:0)+amount
                    reviewCosts+=c.id
                }
                return@forEachIndexed
            }
            val openBase=listOf(open,value-open).pieces(baseParts[i])[0]
            val amounts=portionsLeft.pieces(listOf(mine,open-mine).pieces(openBase)[0]).toMutableList()
            if(conflict)amounts[0]=0
            listOf("CLAIM",if(c.committed)"DUE" else "ESTIMATE").forEachIndexed{j,kind->
                if(amounts[j]!=0L)point(CostPoint(part.id,c.title,null,null,plan.placeFor(c),c.category,amounts[j],c.id,
                    null,!c.committed,kind=kind),dates)
            }
        }
    }
    fun sum(kind:String)=points.filter{it.kind==kind}.fold(0L){n,row->Math.addExact(n,row.base)}
    return TravelTotals(sum("ACTUAL"),sum("CLAIM"),sum("DUE"),sum("ESTIMATE"),
        activities.single{it.id==a}.budgetMinor,unknown,missing,review,points,unassigned,pendingClaims,reviewCosts,reviewSources)
}

/** Only a confirmed branch link can bind a saved merchant to a travel place. A merchant
 * name or a nearby position alone never selects one of several branches. */
private fun BookSnapshot.paymentLocation(row:CostPoint,data:TripAccounts):CostPoint {
    val pinned=data.places[row.placeRevisionId]
    val point=pinned?.fields?.geo()
    if(point!=null)return row.copy(latitude=point.lat,longitude=point.lon)
    val event=row.eventId?:return row
    val merchant=merchantByEvent[event]
    val branches=merchantLocations.filter{it.merchantId==merchant}
    val confirmed=placeMerchants.singleOrNull{link->
        link.merchantId==merchant && link.locationId!=null &&
            // A merged identity can confirm a merchant, not which of its branches
            // was used on an old receipt. Do not substitute a different branch.
            (if(pinned==null)branches.size==1 else link.placeId==placeRoot(pinned.placeId) &&
                (pinned.placeId==link.placeId || branches.size==1))
    }
    val branch=branches.singleOrNull{it.id==confirmed?.locationId}
    if(branch?.latitude!=null && branch.longitude!=null)
        return row.copy(latitude=branch.latitude,longitude=branch.longitude,branchName=branch.name,branchPlaceId=confirmed?.placeId)
    val position=eventPlaces.find{it.eventId==event}?:return row
    return row.copy(latitude=position.latitude,longitude=position.longitude)
}

/** Cash dates are an alternative detail axis. For the map, split each payment and each
 * credit independently. The ordinary ledger and today's budget keep their whole cash rows. */
fun BookSnapshot.cashPoints(a:String,data:TripAccounts,basis:String,byPlace:Boolean=true):List<CostPoint> = buildList{
    for(p in paymentSources(a)){
        if(p.base==null||basis=="PAID"&&p.eventId==null)continue
        val category=p.categoryId?:data.categories.find{it.treatId==p.treatId}?.categoryId
        val original=if(basis=="MINE")p.parts.filter{it.party=="ME"}.sumOf{it.base}else p.base
        val returns=activeReturns(p)
        val links=if(byPlace)data.assigned(p.key)else emptyList()
        fun included(party:String)=basis!="MINE"||party=="ME"
        val gross=links.associate{link->link.portionId to link.parts().sumOf{if(included(it.party))it.base else 0L}}
        val credits=mutableMapOf<String,MutableMap<String,Long>>()
        if(links.isNotEmpty() && (returns.isNotEmpty() || !confirmedRefunds[p.eventId].isNullOrEmpty())){
            netGrid(p,links){refund,portion,party,base->
                if(included(party)){
                    val shares=credits.getOrPut(refund){mutableMapOf()}
                    shares[portion]=(shares[portion]?:0L)-base
                }
            }
        }
        fun row(amount:Long,date:String,shares:Map<String,Long>?=null){
            val whole=CostPoint(p.key,p.title,date,date,null,category,amount,null,p.eventId,false)
            var rest=amount
            for(link in links){
                val share=shares?.get(link.portionId)?:continue
                if(share==0L)continue
                rest-=share
                add(paymentLocation(whole.copy(base=share,costId=link.costId,placeRevisionId=link.placeRevisionId),data))
            }
            // A partial payment's remainder does not belong to any of its assigned places.
            if(rest!=0L)add(if(byPlace && links.isEmpty())paymentLocation(whole,data) else whole.copy(base=rest))
        }
        row(original,p.date,gross)
        var left=original
        for(r in returns){
            val amount=if(basis=="MINE"&&p.parts.singleOrNull()?.party!="ME")
                benefits(r.id).filter{it.party=="ME"}.sumOf{it.baseMinor}else r.baseMinor
            val date=settlementByEvent[r.eventId]?.settlementDate?:r.date
            row(-amount,date,credits[r.id])
            left-=amount
        }
        val expected=if(basis=="MINE")netParts(p).filter{it.party=="ME"}.sumOf{it.base}
            else p.eventId?.let{netExpense(eventById.getValue(it))}?:left
        if(expected!=left){
            val last=returns.lastOrNull()
            val old=confirmedRefunds[p.eventId].orEmpty()
            if(returns.isEmpty() && old.isNotEmpty()){
                old.forEach{row(-it.baseMinor,settlementByEvent[it.id]?.settlementDate?:it.date,credits[it.id])}
            }else if(byPlace && p.parts.singleOrNull()?.party=="ME" && old.isNotEmpty()){
                val recorded=returns.map{it.id}.toSet()
                for(e in old.filterNot{it.id in recorded}){
                    row(-e.baseMinor,settlementByEvent[e.id]?.settlementDate?:e.date,credits[e.id])
                    left-=e.baseMinor
                }
                row(expected-left,settlementByEvent[last?.eventId]?.settlementDate?:last?.date?:p.date)
            }else row(expected-left,settlementByEvent[last?.eventId]?.settlementDate?:last?.date?:p.date)
        }
    }
    visibleComponents().filter{activityByEvent[it.eventId]==a}.forEach{v->
        add(CostPoint("F:"+v.id,v.position,v.date,v.date,null,null,v.baseMinor,null,v.eventId,false))
    }
}

data class OrderBalance(val original:Long,val refunded:Long,val dueBack:Long,val pending:Long,val uncertain:Boolean){
    val net get()=original-refunded
}

/** Coverage stays gross to avoid reopening a paid installment. Net values belong to order
 * details, cancellations and Pass savings. Convert only the fraction still on this project. */
fun BookSnapshot.orderBalance(a:String,c:Cost,data:TripAccounts,fee:Long=0):OrderBalance{
    val sources=paymentSources(a)
    var net=0L
    var pending=0L
    var uncertain=c.quote.portions.any{data.unresolved(it,c.amount?.currency.orEmpty(),sources)}
    val gross=data.covered(c)
    for(p in sources){
        val links=data.assigned(p.key)
        val rows=links.filter{it.costId==c.id}
        if(rows.isEmpty())continue
        val grid=netGrid(p,links)
        val returns=activeReturns(p)
        if(returns.any{it.method=="LEGACY"})uncertain=true
        val waiting=refundRules.filter{p.owns(it)&&it.status in setOf("PENDING","EXPECTED")&&(it.eventId==null||it.eventId in visibleById)}
        for(l in rows){
            val left=grid.getValue(l.portionId).sumOf{it.original}
            val remaining=listOf(left,l.originalMinor-left).pieces(l.orderMinor).first()
            net+=remaining
            val open=waiting.sumOf{r->when(r.target){
                l.portionId->r.amountMinor
                null->listOf(left,p.amount-left).pieces(r.amountMinor).first()
                else->0L
            }}.coerceAtMost(left)
            if(open>0)pending+=listOf(open,left-open).pieces(remaining).first()
        }
    }
    net+=c.quote.portions.sumOf{data.coverage(it,c.cancelled).unbooked}
    return OrderBalance(gross,gross-net,if(c.cancelled)(net-fee).coerceAtLeast(0)else 0,pending,uncertain)
}

fun BookSnapshot.passSaving(plan:Itinerary,ticket:Ticket,data:TripAccounts,future:Boolean):TravelPriceDelta? {
    val cost=plan.costs.find{it.target==ticket.id}?:return null
    val price=cost.amount?:return null
    // Keep recorded rides in the ledger even if a later edit contradicts the pass period.
    val used=ticket.uses.filter{it.usedAt!=null}.map{it.segment}.toSet()
    if(plan.orders.any{o->o.segments.any{it.id in used&&!ticket.inPeriod(it)}})return null
    val a=data.payments.firstOrNull()?.activityId?:return plan.saving(ticket,future)
    if(data.links.none{it.costId==cost.id&&data.active(it)})return plan.saving(ticket,future)
    val balance=orderBalance(a,cost,data)
    if(balance.uncertain || balance.pending>0)return null
    val pending=cost.quote.portions.sumOf{part->
        val cover=data.coverage(part,cost.cancelled)
        if(future)cover.remaining?:0L else 0L
    }
    return ticket.copy(uses=plan.rides(ticket)).saving(price.copy(minor=balance.net+pending),future)
}
