package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate

@Serializable data class MatchLine(val portion:String,val original:Long,val order:Long,val final:Boolean=false,
    val reason:String="",val dates:List<String>?=null,val assigned:Map<String,Long> = emptyMap(),val useReserve:Boolean=false,val resetShares:Boolean=false)
@Serializable data class PaymentRequest(val trip:String,val activity:String,val revision:Long,val lines:List<MatchLine>,val followShares:Boolean=false,val release:Set<String> = emptySet())
data class PaymentReview(val before:BookSnapshot,val trip:Trip,val source:PaymentSource,val request:PaymentRequest,
    val existing:TripPayment?,val payment:TripPayment,val links:List<CostLink>,val uses:List<ReserveUseEntity>,
    val occurrences:List<OccurrenceEntity>,val previous:TripAccounts,val titles:Map<String,String>,val guests:Map<String,Member> = emptyMap()) {
    val releasable get()=previous.links.filter{it.paymentId==payment.id&&it.projectReserve!=null&&
        links.none{l->l.projectReserve==it.projectReserve}}.mapNotNull{link->
        before.reserveUses.singleOrNull{it.eventId==payment.eventId&&it.reserveId==link.projectReserve&&it.amountMinor==link.projectUse}
    }
    val released get()=releasable.filter{it.reserveId in request.release}
    val after get()=previous.copy(payments=previous.payments.filterNot{it.id==payment.id}+payment,
        links=previous.links.filterNot{it.paymentId==payment.id}+links)
    val changes get()=previous.projectRows(titles,payment.id).filterKeys{it.first==payment.id}
        .changes(after.projectRows(titles).filterKeys{it.first==payment.id},showAll=true)
    val unused get()=source.amount-links.sumOf{it.originalMinor}
}

internal fun PaymentSource.originalParts()=parts.associate{it.party to it.minor}
internal fun TripPayment.originals()=Json.decodeFromString<Map<String,Long>>(originalParts)
internal fun CostLink.originals()=parts().filter{it.original>0}.associate{it.party to it.original}
internal fun CostLink.line()=MatchLine(portionId,originalMinor,orderMinor,final,reason,days(),useReserve=projectReserve!=null)

internal data class ResolvedLine(val line:MatchLine,val allocation:String)

/** Reuse a paid row independently of whether it was entered manually. The source snapshot
 * includes the unassigned remainder. Only explicit overrides are hard constraints after
 * a change of beneficiaries. Reserve still-compatible plan cells before automatic ones. */
internal fun PaymentSource.resolve(lines:List<MatchLine>,payment:TripPayment?,old:List<CostLink>,follow:Boolean=false):List<ResolvedLine>{
    val prior=old.associateBy{it.portionId}
    val unchanged=payment?.currency==currency&&payment.originals()==originalParts()
    val left=originalParts().toMutableMap()
    val rows=lines.map{line->
        val stored=prior[line.portion]
        when{
            line.assigned.isNotEmpty()->ResolvedLine(line,if(follow)"PLAN" else "MANUAL")
            line.resetShares||stored==null->ResolvedLine(line,"AUTO")
            stored.allocation=="MANUAL"->ResolvedLine(line.copy(assigned=stored.originals()),"MANUAL")
            else->ResolvedLine(line,stored.allocation)
        }
    }.toMutableList()
    fun reserve(values:Map<String,Long>){
        for((id,n) in values)left[id]=(left[id]?:0)-n
    }
    rows.forEach{reserve(it.line.assigned)}
    for(kind in listOf("PLAN","AUTO"))for(i in rows.indices){
        val (line,allocation)=rows[i]
        if(allocation!=kind||line.assigned.isNotEmpty()||line.resetShares)continue
        val stored=prior[line.portion]?:continue
        val values=stored.originals()
        if((unchanged||kind=="PLAN")&&stored.originalMinor==line.original&&values.all{(k,n)->n<=(left[k]?:0)}){
            reserve(values)
            rows[i]=ResolvedLine(line.copy(assigned=values),kind)
        }else rows[i]=ResolvedLine(line,"AUTO")
    }
    return rows
}

/** Reserve explicit cells first. Allocate automatic rows against the remaining columns, then
 * apportion each participant's base amount down that column, including its unassigned bucket. */
internal fun PaymentSource.grid(lines:List<MatchLine>):List<List<MoneyCell>> {
    val left=parts.associate{it.party to it.minor}.toMutableMap()
    val matrix=lines.map{it.assigned.toMutableMap()}
    lines.forEach{line->
        require(line.original>0&&line.order>0)
        if(line.assigned.isNotEmpty()){
            require(line.assigned.values.fold(0L,Math::addExact)==line.original)
            line.assigned.forEach{(id,v)->
                val room=left[id]?:0
                require(v in 0..room){"分配超过个人份额 / 分担額を超えています"}
                if(v>0)left[id]=room-v
            }
        }
    }
    lines.forEachIndexed{i,line->if(line.assigned.isEmpty()){
        require(line.original<=left.values.sum()){"分配超过原款 / 元の金額を超えています"}
        val shares=left.values.toList().pieces(line.original)
        parts.forEachIndexed{j,v->matrix[i][v.party]=shares[j];left[v.party]=left.getValue(v.party)-shares[j]}
    }}
    val bases=parts.associate{v->v.party to (matrix.map{it[v.party]?:0}+left.getValue(v.party)).pieces(v.base)}
    return matrix.mapIndexed{i,row->parts.map{v->MoneyCell(v.party,row[v.party]?:0,bases.getValue(v.party)[i])}}
}
internal fun BookSnapshot.match(t:Trip,plan:Itinerary,data:TripAccounts,p:PaymentSource,request:PaymentRequest):PaymentReview {
    val (b,a)=t
    require(book.id==b&&p.activityId==a&&p.active&&t.enabled&&request.activity==a&&request.trip==t.tripUuid&&request.revision==t.revision){
        "旅行或付款已变化，请重新核对 / 旅または支払いが変更されました"
    }
    val old=data.payments.singleOrNull{it.activeKey==p.key}?:data.payments.singleOrNull{it.sourceKey()==p.key}
    val priorRows=data.links.filter{it.paymentId==old?.id}
    val positions=priorRows.mapIndexed{i,l->l.portionId to i}.toMap()
    val lines=request.lines.sortedBy{positions[it.portion]?:Int.MAX_VALUE}
    require(lines.distinctBy{it.portion}.size==lines.size)
    require(lines.isNotEmpty()||old!=null){"请选择关联项目 / 関連付ける項目を選んでください"}
    val payment=TripPayment(b,old?.id?:uid(),a,p.eventId,p.treatId,p.splitId,p.key.takeIf{lines.isNotEmpty()},
        if(lines.isEmpty())"DETACHED" else "VALID",p.currency,p.revision,Json.encodeToString(p.originalParts()))
    val resolved=p.resolve(lines,old,priorRows.takeUnless{old?.state=="REVIEW"}.orEmpty(),request.followShares)
    val cells=p.grid(resolved.map{it.line})
    val uses=mutableListOf<ReserveUseEntity>()
    val fixed=mutableListOf<OccurrenceEntity>()
    val costs=(plan.effective()+plan.costs.filter{c->data.links.any{it.costId==c.id}}).distinctBy{it.id}
    val links=lines.mapIndexed{i,line->
        val c=costs.single{cost->cost.quote.portions.any{it.id==line.portion}}
        val part=c.quote.portions.single{it.id==line.portion}
        val price=requireNotNull(c.amount){"请先补全价格 / 金額を入力してください"}
        val others=data.links.filter{it.paymentId!=payment.id&&it.portionId==line.portion&&data.payments.any{r->r.id==it.paymentId&&r.state=="VALID"}}
        val open=part.minor!!-others.sumOf{it.orderMinor}
        require(others.none{it.final}&&open>0&&line.order<=open){"已结清或超过订单余额 / 支払済みまたは残額を超えています"}
        val equal=p.currency!=price.currency||line.order==line.original
        require(equal||line.final&&line.reason.isNotBlank()){"请注明结清差额 / 精算差額の理由を入力してください"}
        require(!line.final||line.order==open||line.reason.isNotBlank()){"请注明结清原因 / 精算理由を入力してください"}
        val claim=minOf(line.order,(part.declared-others.sumOf{it.claimMinor}).coerceAtLeast(0))
        require(!c.cancelled||claim==line.order){"已取消，仅可核对原付款 / 取消済みです。元の支払いのみ照合できます"}
        val base=if(p.base==null)null else cells[i].sumOf{it.base}
        val dates=line.dates?:plan.datesFor(c)
        require(dates.distinct()==dates);dates.forEach{LocalDate.parse(it)}
        val prior=data.links.find{it.paymentId==payment.id&&it.portionId==part.id}
        val fund=data.funds.singleOrNull{it.id==line.portion}
        if(fund!=null&&p.eventId!=null){
            val event=eventById.getValue(p.eventId)
            fund.occurrenceId?.let{id->
                val occurrence=prepareOccurrenceLink(this,id,event.id).occurrence
                require(occurrence.activityId==a)
                fixed+=occurrence.copy(status="COMPLETED",eventId=event.id)
            }
            if(line.useReserve)fund.reserveId?.let{id->
                val reserve=reserves.single{it.id==id&&it.activityId==a&&it.active}
                val amount=minOf(requireNotNull(base),reserveRemaining(reserve,event.id))
                val existing=reserveUses.find{it.eventId==event.id&&it.reserveId==id}
                if(existing==null&&amount>0)uses+=ReserveUseEntity(b,event.id,id,amount)
                else if(prior?.projectReserve==id&&prior.projectUse==existing?.amountMinor)uses+=existing
            }
        }
        val owned=uses.find{it.reserveId==fund?.reserveId}
        CostLink(b,prior?.id?:uid(),a,payment.id,part.id,c.id,line.original,line.order,price.currency,base,claim,
            line.final,line.reason,Json.encodeToString(dates),Json.encodeToString(cells[i]),(prior?.revision?:0)+1,if(prior==null)plan.placeFor(c)else prior.placeRevisionId,resolved[i].allocation,owned?.reserveId,owned?.amountMinor?:0)
    }
    require(uses.sumOf{it.amountMinor}+reserveUses.filter{it.eventId==p.eventId&&uses.none{u->u.reserveId==it.reserveId}}.sumOf{it.amountMinor}<=(p.base?:0))
    require(fixed.size<=1){"一笔支出只能关联一期固定支出 / 一件の支出に関連付けられる固定費は一回分です"}
    require(activeReturns(p).none{r->r.target!=null&&data.assigned(p.key).any{it.portionId==r.target}&&links.none{it.portionId==r.target}}){
        "请先调整指定项目的退款 / 項目指定の返金を先に変更してください"
    }
    netGrid(p,links)
    return PaymentReview(this,t,p,request,old,payment,links,uses,fixed,data,costs.associate{it.id to it.title})
}
internal fun TripPayment.sourceKey()=when{
    eventId!=null->"E:"+eventId
    treatId!=null->"T:"+treatId
    else->"S:"+splitId
}
suspend fun TravelRepository.previewPayment(b:String,key:String,request:PaymentRequest)=db.withTransaction{
    val t=editableTrip(b,request.activity)
    val s=ledger.snapshot(ledger.dao.book(b)!!).first()
    s.match(t,readWork(t),db.accountsFor(t),s.paymentSources(t.activityId).single{it.key==key},request)
        .copy(guests=dao.members(b,t.activityId).filter{it.kind=="GUEST"}.associateBy{it.party()})
}
suspend fun TravelRepository.commitPayment(review:PaymentReview)=db.withTransaction{
    val (b,a)=review.trip
    val again=previewPayment(b,review.source.key,review.request)
    require(again.before.reviewState()==review.before.reviewState()&&again.previous==review.previous&&again.trip==review.trip){
        "付款已变化，请重新核对 / 支払いが変更されました"
    }
    savePayment(again)
}
/** Only reverse a just-confirmed detach. Never overwrite a later trip or ledger edit. */
internal suspend fun TravelRepository.undoDetach(review:PaymentReview)=db.withTransaction {
    val prior=requireNotNull(review.existing)
    require(review.links.isEmpty() && prior.activeKey!=null)
    val (b,a)=review.trip
    val current=editableTrip(b,a)
    val latest=ledger.snapshot(requireNotNull(ledger.dao.book(b))).first()
    val expectedUses=review.before.reserveUses-review.released.toSet()
    val conflict="付款已变化，请重新核对 / 支払いが変更されました"
    require(current.tripUuid==review.trip.tripUuid && current.revision==review.trip.revision+1 &&
        latest.reserveUses.toSet()==expectedUses.toSet() &&
        latest.copy(reserveUses=review.before.reserveUses).reviewState()==review.before.reviewState()){conflict}
    val money=db.moneyDao()
    require(review.payment in money.tripPayments(b,a) && money.costLinks(b,a).none{it.paymentId==prior.id}){conflict}
    money.save(prior)
    val links=review.previous.links.filter{it.paymentId==prior.id}
    links.forEach{money.save(it)}
    val claims=links.filter{it.claimMinor>0}.map{it.portionId}.toSet()
    money.checks(b,a).filter{it.portionId in claims}.forEach{money.remove(it)}
    review.previous.decisions.filter{it.portionId in claims}.forEach{money.save(it)}
    if(review.released.isNotEmpty())ledger.dao.putReserveUses(review.released)
    touch(current)
}

internal suspend fun TravelRepository.savePayment(review:PaymentReview) {
    val dao=db.moneyDao()
    val row=review.payment
    dao.save(row)
    val removed=review.previous.links.filter{it.paymentId==row.id&&review.links.none{v->v.id==it.id}}
    // Detached claims remain disputed until the user checks that payment again.
    removed.forEach{
        if(it.claimMinor>0)dao.save(ClaimCheck(row.bookId,row.activityId,it.portionId,"DISPUTED",""))
        dao.remove(it)
    }
    review.previous.decisions.filter{d->review.links.any{it.portionId==d.portionId&&it.claimMinor>0}}.forEach{dao.remove(it)}
    review.links.forEach{dao.save(it)}
    if(review.uses.isNotEmpty()||review.released.isNotEmpty()){
        val event=requireNotNull(row.eventId)
        val kept=review.before.reserveUses.filter{it.eventId==event&&it !in review.released&&review.uses.none{r->r.reserveId==it.reserveId}}
        ledger.dao.clearReserveUses(row.bookId,event)
        ledger.dao.putReserveUses(kept+review.uses)
    }
    review.occurrences.forEach{ledger.dao.putOccurrence(it)}
    touch(review.trip)
}
internal suspend fun LedgerRepository.recheckPayment(b:String,id:String,request:PaymentRequest?=null,restoring:Boolean=false,adjustTotal:Boolean=false) {
    val rows=db.moneyDao().source(b,id)
    if(rows.isEmpty()&&request==null)return
    val r=TravelRepository(this)
    val s=snapshot(requireNotNull(dao.book(b))).first()
    val source=s.visibleById[id]?.takeIf{it.kind=="EXPENSE"}?.let{s.source(it)}
        ?:s.treats.find{it.id==id&&it.deletedAt==null}?.let{s.source(it)}
        ?:s.sharedPayments.find{it.id==id&&it.deletedAt==null}?.let{s.source(it)}
    val money=db.moneyDao()
    for(row in rows.filter{it.activeKey!=null&&it.activityId!=source?.activityId}){
        money.save(row.copy(state=if(source==null)"TRASH" else "MOVED",activeKey=null))
        db.travelDao().trip(b,row.activityId)?.let{r.touch(it)}
    }
    require(request==null||source?.activityId==request.activity)
    val p=source?:return
    val a=p.activityId?:return
    val current=rows.singleOrNull{it.activityId==a&&it.state!="DETACHED"}
    if(request==null&&current==null)return
    val t=if(request==null)requireNotNull(db.travelDao().trip(b,a)) else r.editableTrip(b,a)
    val data=db.accountsFor(t)
    if(request!=null){
        r.savePayment(s.match(t,r.readWork(t),data,p,request))
        return
    }
    val row=requireNotNull(current)
    if(row.activeKey==null&&!restoring&&row.state!="MOVED")return
    val previous=data.links.filter{it.paymentId==row.id}
    val old=previous.map{l->
        // A single fully assigned purchase tracks its corrected price. A discount, a
        // declaration, a foreign order or a manual split needs explicit reconciliation.
        if(adjustTotal&&previous.size==1&&l.allocation!="MANUAL"&&!l.final&&l.claimMinor==0L&&
            l.orderCurrency==p.currency&&l.originalMinor==l.orderMinor&&l.originalMinor==row.originals().values.sum()&&
            p.amount!=l.originalMinor)l.copy(originalMinor=p.amount,orderMinor=p.amount) else l
    }
    val plan=r.readWork(t)
    val terms=(plan.costs+plan.effective()).flatMap{it.quote.portions}.associateBy{it.id}
    val allocations=old.filter{it.allocation=="MANUAL"}.flatMap{it.parts()}.groupBy{it.party}
    // Keep the original matrix when a note, settlement or refund changes. A changed column
    // which no longer fits requires a new allocation instead of silently moving a paid share.
    val valid=row.currency==p.currency&&old.sumOf{it.originalMinor}<=p.amount&&old.isNotEmpty()&&allocations.all{(party,cells)->
        cells.sumOf{it.original}<=(p.parts.find{it.party==party}?.minor?:0)
    }&&old.all{link->
        val others=data.links.filter{it.paymentId!=row.id&&it.portionId==link.portionId&&
            data.payments.any{v->v.id==it.paymentId&&v.state=="VALID"}}
        val portion=terms[link.portionId]
        portion?.minor!=null&&others.none{it.final}&&!(row.activeKey==null&&link.final&&others.isNotEmpty())&&
            others.sumOf{it.orderMinor}+link.orderMinor<=portion.minor&&
            others.sumOf{it.claimMinor}+link.claimMinor<=portion.declared
    }
    val updated=if(valid){
        val resolved=p.resolve(old.map{it.line()},row,previous)
        val grid=p.grid(resolved.map{it.line})
        old.mapIndexed{i,l->l.copy(cells=Json.encodeToString(grid[i]),allocation=resolved[i].allocation,
            baseMinor=p.base?.let{grid[i].sumOf{it.base}})}
    }else emptyList()
    if(valid)s.netGrid(p,updated)
    updated.filter{it !in previous}.forEach{money.save(it.copy(revision=it.revision+1))}
    money.save(row.copy(activeKey=p.key,state=if(valid)"VALID" else "REVIEW",sourceRevision=p.revision,
        originalParts=if(valid)Json.encodeToString(p.originalParts())else row.originalParts))
    r.touch(t)
}
internal fun TripAccounts.checkTerms(before:Itinerary,next:Itinerary,correction:String?=null){
    val protected=links.filter{protected(it)}.map{it.portionId}.toSet()+funds.map{it.id}+decisions.filter{it.decision=="DISPUTED"}.map{it.portionId}
    if(protected.isEmpty())return
    val old=(before.costs+before.effective()).distinctBy{it.id}
    val new=(next.costs+next.effective()).distinctBy{it.id}
    old.forEach{c->for(part in c.quote.portions.filter{it.id in protected}){
        val revised=new.find{it.id==c.id}
        require(revised!=null&&revised.amount?.currency==c.amount?.currency&&revised.quote.portions.any{
            it.id==part.id&&it.copy(declared=part.declared,paidDate=part.paidDate)==part&&
                (it.declared>=part.declared||part.id==correction&&it.declared==part.declared-coverage(part).unbooked)}){
            "请先核对 ${c.title} 的关联付款与预留 / ${c.title} の支払い・確保を先に確認してください"
        }
    }}
}

suspend fun TravelRepository.independent(t:Trip,id:String,s:BookSnapshot)=db.withTransaction{
    val (b,a)=t
    require(editableTrip(b,a)==t&&ledger.snapshot(ledger.dao.book(b)!!).first().reviewState()==s.reviewState())
    val cost=readWork(t).effective().single{c->c.quote.portions.any{it.id==id}}
    val part=cost.quote.portions.single{it.id==id}
    val evidence=db.accountsFor(t).claimEvidence(part,requireNotNull(cost.amount).currency,s.paymentSources(a))
    db.moneyDao().save(ClaimCheck(b,a,id,"INDEPENDENT",evidence))
    touch(t)
}

/** Existing recurring-payment routes may provide only an occurrence, without a travel draft.
 * Only its explicit fund link supplies the target. Cross-currency coverage needs user input. */
internal suspend fun LedgerRepository.occurrenceRequest(o:OccurrenceEntity,e:EventEntity,activity:String?):PaymentRequest? {
    val a=o.activityId?:return null
    val b=e.bookId
    val fund=db.moneyDao().fundLinks(b,a).singleOrNull{it.occurrenceId==o.id}?:return null
    val t=db.travelDao().trip(b,a)?.takeIf{it.enabled}?:return null
    require(activity==a){"请先将支出转入关联活动 / 関連するシーンへ支出を移動してください"}
    val data=db.accountsFor(t)
    val assigned=data.assigned("E:"+e.id)
    if(assigned.any{it.portionId==fund.id})return null
    val c=TravelRepository(this).readWork(t).effective().single{it.quote.portions.any{p->p.id==fund.id}}
    val part=c.quote.portions.single{it.id==fund.id}
    val remaining=data.coverage(part,c.cancelled).let{it.unbooked+(it.remaining?:0)}
    val amount=minOf(remaining,e.amountMinor-assigned.sumOf{it.originalMinor})
    require(e.currency==c.amount?.currency&&amount>0){
        "请在旅行费用中核对订单币和可分配金额 / 旅の費用で通貨と割当額を確認してください"
    }
    val lines=assigned.map{it.line()}+MatchLine(part.id,amount,amount)
    return PaymentRequest(t.tripUuid,a,t.revision,lines)
}

data class ProjectRow(val title:String?,val currency:String,val parts:Map<String,Long>)
data class ProjectChange(val before:ProjectRow?,val after:ProjectRow?)
internal fun TripAccounts.projectRows(titles:Map<String,String>,reviewing:String?=null)=buildMap{
    val byPayment=links.groupBy{it.paymentId}
    for(row in payments.filter{it.state=="VALID"||it.state=="REVIEW"&&it.id==reviewing}){
        val left=row.originals().toMutableMap()
        for(link in byPayment[row.id].orEmpty()){
            val amounts=link.originals()
            put(row.id to link.portionId,ProjectRow(titles[link.costId],row.currency,amounts))
            amounts.forEach{(id,n)->left[id]=left.getValue(id)-n}
        }
        if(left.values.any{it>0})put(row.id to "",ProjectRow(null,row.currency,left.filterValues{it>0}))
    }
}
internal typealias ProjectRows=Map<Pair<String,String>,ProjectRow>
internal fun ProjectRows.changes(next:ProjectRows,showAll:Boolean=false)=(keys+next.keys).mapNotNull{key->
    val a=get(key)
    val b=next[key]
    if(!showAll&&a==b)null else ProjectChange(a,b)
}
data class TravelImpact(val trip:Trip,val name:String,val before:TravelTotals,val after:TravelTotals,
    val changes:List<ProjectChange>,val guests:Map<String,Member>)
internal data class TripBasis(val totals:TravelTotals,val projects:ProjectRows,val guests:Map<String,Member>)

internal suspend fun LedgerRepository.tripBasis(s:BookSnapshot,activities:Collection<String>):Map<Trip,TripBasis>{
    val b=s.book.id
    val repo=TravelRepository(this)
    return activities.distinct().mapNotNull{a->db.travelDao().trip(b,a)?.takeIf{it.enabled}}.associateWith{t->
        val plan=repo.readWork(t)
        val data=db.accountsFor(t)
        val members=db.travelDao().members(b,t.activityId)
        TripBasis(s.travelTotals(t,plan,data,members),data.projectRows((plan.costs+plan.effective()).associate{it.id to it.title}),
            members.filter{it.kind=="GUEST"}.associateBy{it.party()})
    }
}

internal suspend fun LedgerRepository.tripChanges(s:BookSnapshot,before:Map<Trip,TripBasis>):List<TravelImpact>{
    val after=tripBasis(s,before.keys.map{it.activityId})
    return before.map{(trip,total)->
        val next=after.entries.single{it.key.activityId==trip.activityId}.value
        TravelImpact(trip,s.activities.single{it.id==trip.activityId}.name,total.totals,next.totals,
            total.projects.changes(next.projects),total.guests+next.guests)
    }
}

internal suspend fun LedgerRepository.changedTrips(rows:List<TravelImpact>)=
    rows.any{db.travelDao().trip(it.trip.bookId,it.trip.activityId)!=it.trip}
