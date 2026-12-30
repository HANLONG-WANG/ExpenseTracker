package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import java.time.*

data class PlanState(val trip:Trip,val plan:Itinerary,val versions:List<Edition>,val canUndo:Boolean,
    val layouts:Map<String,Map<String,List<String>>> = emptyMap(),
    val counterparts:Map<String,Set<String>> = emptyMap(),internal val owned:Itinerary?=null,val accounts:TripAccounts=TripAccounts(),val prep:Preparation=Preparation())
data class PlanReview internal constructor(val before:PlanState,val after:Itinerary,val reason:String,
    val favorites:List<String>,val external:Boolean,val version:Edition?=null,
    internal val switch:ScopeChange?=null,internal val origin:BranchOrigin?=null,val keptTerms:List<String> = emptyList())
val PlanReview.canApply get()=reason !in setOf("EDIT","BEFORE_RESTORE","BEFORE_REPLACE") ||
    favorites.isNotEmpty() || !before.plan.samePlan(after)

internal val TravelRepository.plans get()=db.planDao()
private val allowedReasons=setOf("EDIT","BEFORE_REPLACE","BEFORE_RESTORE","UNDO","FACT","ORDER","TICKET","SWITCH")

internal suspend fun TravelRepository.readWork(t:Trip):Itinerary {
    val (b,a)=t
    val plan=plans.load(b,a,CURRENT).decode()
    val days=dao.days(b,a).filterNot{it.held}.map{d->
        (plan.days.find{it.date==d.date}?:DayPlan(d.date,zone=d.zoneId)).copy(uid=d.uid)
    }
    return plan.copy(days=days,walkLimit=t.walkLimit,defaultStart=t.startTime,basis=t.budgetBasis,
        base=ledger.dao.book(b)!!.currency)
}

internal suspend fun TravelRepository.store(t:Trip,p:Itinerary,edition:String=CURRENT){
    val (b,a)=t
    if(edition==CURRENT && plans.editions(b,a).none{it.id==CURRENT})
        plans.insert(Edition(b,a,CURRENT,"WORK",at=ledger.clock.millis(),revision=t.planRev))
    val value=if(edition==CURRENT){
        val ids=dao.days(b,a).associate{it.date to it.uid}
        p.copy(days=p.days.map{it.copy(uid=ids.getValue(it.date))})
    } else p
    val writer=PlanWriter(t,edition)
    writer.write(value)
    writer.store(plans,plans.load(b,a,edition),plans.refs(b,a,edition))
    if(edition==CURRENT)db.workingRelations(t,value)
}

internal suspend fun TravelRepository.capture(t:Trip,p:Itinerary,reason:String,name:String="",id:String=uid(),
        dates:List<String> = emptyList(),group:String?=null,parent:String?=null,period:String="",
        owned:Itinerary?=null):Edition {
    val (b,a)=t
    val departure=reason=="DEPARTURE"
    val row=Edition(b,a,id,reason,name,ledger.clock.millis(),t.planRev,
        if(departure)t.generation else null,if(departure)t.departureAt else null,dates.joinToString(),group,parent,period=period,window=p.window.joinToString(","))
    plans.insert(row)
    store(t,p,id)
    // Historical work and its attribution are an immutable pair. Reusing the
    // content store keeps this to references, even for a whole-trip snapshot.
    if(owned!=null)capture(t,owned,"BASE",id=historyOrigin(id))
    return row
}

internal fun Trip.schedule(date:String,now:Long,old:Trip?=null,restart:Boolean=false):Trip {
    val at=Stamp(date,startTime?:"00:00",defaultZone).instant.toEpochMilli()
    if(old!=null){
        val prior=copy(generation=old.generation,baseline=old.baseline,baselineId=old.baselineId,
            departureAt=old.departureAt,departed=old.departed)
        if(!restart && (at==old.departureAt || old.departed || at<=now && old.baselineId!=null))return prior
    }
    return copy(generation=(old?.generation?:0)+1,departureAt=at,departed=false,baselineId=null,
        baseline=if(at<=now)"UNAVAILABLE" else "PENDING")
}

internal suspend fun LedgerRepository.seal(b:String,a:String):Trip? {
    val dao=db.travelDao()
    val old=dao.trip(b,a)?:return null
    val now=clock.millis()
    val t=if(old.departureAt==null)old.schedule(old.reviewedStart,now).let{it.copy(departed=now>=it.departureAt!! && db.placeDao().visitCount(b,a)>0)} else old
    val updated=when {
        t.baseline!="PENDING" || now<t.departureAt!!->t
        !t.enabled && t.reviewedStart!=this.dao.activity(b,a)?.startDate->t.copy(baseline="UNAVAILABLE")
        else->{
            val repo=TravelRepository(this)
            val snapshot=repo.capture(t,repo.readWork(t),"DEPARTURE",owned=repo.readBase(t,ORIGIN))
            t.copy(baselineId=snapshot.id,baseline=if(t.departed)"EFFECTIVE" else "CANDIDATE")
        }
    }
    if(old!=updated)dao.save(updated)
    return updated
}
internal fun Trip.withEvidence()=copy(departed=true,baseline=if(baselineId==null)baseline else "EFFECTIVE")

suspend fun TravelRepository.state(b:String,a:String):PlanState=db.withTransaction {
    val trip=editableTrip(b,a)
    planState(trip,readWork(trip))
}

private suspend fun TravelRepository.planState(trip:Trip,work:Itinerary):PlanState {
    val (b,a)=trip
    val versions=plans.editions(b,a)
    val layouts=plans.positions(b,a).groupBy{it.edition}.mapValues{(_,positions)->positions.groupBy({it.date},{it.id})}
    val counterparts=versions.filter{it.id.startsWith(COUNTERPARTS)}.associate{it.id.removePrefix(COUNTERPARTS) to it.members()}
    // Read the merge baseline and the work it describes at the same revision.
    val owned=if(versions.any{it.id==ORIGIN})plans.load(b,a,ORIGIN).decode() else null
    val visible=versions.filter{it.id !in setOf(CURRENT,UNDO,AFTER) && it.reason !in setOf("QUOTE","BASE")}
    return PlanState(trip,work,visible,versions.any{it.id==UNDO},layouts,counterparts,owned,freezeDay(trip,work,db.accountsFor(trip)),dao.preparation(b,a)?.read()?:Preparation())
}

suspend fun TravelRepository.version(t:Trip,id:String):Itinerary=db.withTransaction {
    require(editableTrip(t.bookId,t.activityId).tripUuid==t.tripUuid)
    require(plans.editions(t.bookId,t.activityId).any{it.id==id})
    plans.load(t.bookId,t.activityId,id).decode()
}
internal suspend fun TravelRepository.bind(t:Trip,p:Itinerary):Itinerary {
    val b=t.bookId
    suspend fun rev(id:String?,old:String?)=id?.let{
        if(old!=null)old else {
            places.requireRoot(b,it)
            requireNotNull(places.get(b,it)).currentRevisionId
        }
    }
    val orders=p.orders.map{o->o.copy(revision=rev(o.place,o.revision),segments=o.segments.map{s->
        s.copy(originRev=rev(s.origin,s.originRev),destinationRev=rev(s.destination,s.destinationRev))
    })}
    val images=(places.assets(b,null).first()+places.assets(b,t.activityId).first()).filter{it.mime.startsWith("image/")}
    // Album membership is editable. Existing snapshots may hold these images independently.
    val photos=images.filter{it.kind!="COVER" && (it.activityId==null || it.kind!="PHOTO") && it.placeId!=null}.groupBy{it.placeId}
    val revisions=mutableMapOf<String,List<PlaceRevision>>()
    val areas=mutableMapOf<String,String>()
    val nodes=p.nodes.map{n->
        val id=n.place?:return@map n
        val versions=revisions.getOrPut(id){places.revisions(b,id).first()}
        val revision=rev(id,n.revision)
        val r=versions.first{it.id==revision}
        val photosHere=photos[id].orEmpty().map{it.id}
        require(n.photos.all{key->key in photosHere || images.any{it.id==key && it.activityId==t.activityId && it.kind in setOf("PHOTO","COVER")}})
        val area=n.area.ifBlank{areas.getOrPut(r.id){
            val place=requireNotNull(places.get(b,id))
            val current=versions.first{it.id==place.currentRevisionId}
            r.cityAtSameLocation(PlaceItem(place,current.fields)).orEmpty()
        }}
        n.copy(revision=r.id,title=n.title.ifBlank{r.fields.name},area=area,
            photos=n.photos.ifEmpty{photosHere},business=if(n.order!=null || p.facts.any{it.node==n.id} || n.date<LocalDate.now(ledger.clock.withZone(ZoneId.of(n.zone?:t.defaultZone))).toString())n.business
                else evidence(r,n.zone?:t.defaultZone))
    }
    return p.copy(orders=orders,nodes=nodes)
}

internal fun Itinerary.validatePlan(){
    require(days.map{it.date}.distinct().size==days.size && nodes.distinctBy{it.id}.size==nodes.size)
    require(costs.distinctBy{it.target}.size==costs.size && facts.all{f->nodes.any{it.id==f.node}})
    require(tickets.flatMap{rides(it)}.groupBy{it.segment to it.member}.all{it.value.size==1}){
        "同一乘次不能重复使用 / 同じ乗車には重複して使えません"
    }
    orders.forEach{require((it.lead?:0)>=0)}
    val segments=orders.flatMap{it.segments}
    for(t in tickets){
        require(t.name.isNotBlank() && (t.order==null || orders.any{it.id==t.order}))
        require(t.proofs.all{it.page>0 && (it.member==null || it.member in t.people) && (it.segment==null || it.segment in t.segments)})
        require(t.uses.all{u->u.member in t.people && segments.any{it.id==u.segment}})
        if(t.start!=null && t.end!=null)require(t.end.instant>=t.start.instant)
    }
    for(n in nodes){
        require(n.title.isNotBlank() && (n.minutes?:0)>=0 && n.buffer>=0)
        if(n.fixed)require(n.start!=null || n.time!=null)
        n.zone?.let{checkZone(it)}
        n.time?.let{LocalTime.parse(it)}
        if(n.lastEntry.isNotBlank())LocalTime.parse(n.lastEntry)
        if(n.date.isNotBlank() && n.time!=null && n.start==null){
            val zone=n.zone?:days.find{it.date==n.date}?.zone
            if(zone!=null)Stamp(n.date,n.time,zone).confirmed()
        }
    }
    for(m in moves){
        m.transit.forEach{part->
            LocalDate.parse(part.serviceDate)
            require(part.source.isNotBlank() && part.version.isNotBlank() && part.path.all{q->
                q.size==2 && q[0] in -90.0..90.0 && q[1] in -180.0..180.0
            })
        }
        require((m.departure==null)==(m.arrival==null) && (m.ride?:0)>=0 && m.wait>=0 && m.buffer>=0 &&
            (m.meters?:0)>=0 && (m.walk?:0)>=0)
    }
    costs.forEach{it.quote.validate()}
    require(moves.filter{it.active}.map{it.pair}.distinct().size==moves.count{it.active})
    for(d in days){
        checkZone(d.zone)
        val links=stops(d.date).pairs().map{it.first.id to it.second.id}.toSet()
        require(moves.filter{it.active && it.date==d.date}.all{it.pair in links})
    }
}

suspend fun TravelRepository.previewPlan(before:PlanState,input:Itinerary,reason:String="EDIT",
    favorites:List<String> = emptyList(),external:Boolean=false):PlanReview=db.withTransaction {
    val t=before.trip
    require(reason in allowedReasons && editableTrip(t.bookId,t.activityId)==t){ "行程已更新，请重新打开 / 旅程が更新されました" }
    require(before.plan.days.map{it.date}==input.days.map{it.date})
    require(input.base==before.plan.base && input.basis==before.plan.basis)
    input.days.forEach{d->checkZone(d.zone);d.start?.let{Stamp(d.date,it,d.zone).confirmed()}}
    val accounts=db.accountsFor(t)
    val restoring=reason in setOf("BEFORE_RESTORE","SWITCH","UNDO")
    val locked=before.plan.costs.filter{c->accounts.locked(c)||restoring&&input.costs.any{
        (it.id==c.id||it.target==c.target)&&it.quote.declared!=c.quote.declared
    }}
    val preserved=if(restoring)locked.filter{old->input.costs.none{it==old}}else emptyList()
    val dropped=if(restoring)emptyList()else locked.filter{c->
        !c.committed&&input.costs.none{it.id==c.id||it.target==c.target}
    }.map{it.copy(cancelled=true)}
    val costs=input.costs.filterNot{c->preserved.any{it.id==c.id||it.target==c.target}}+preserved+dropped
    val p=bind(t,input.copy(costs=costs).anchors().reconcile())
    p.validatePlan()
    accounts.checkTerms(before.plan,p)
    if(reason!="ORDER")require(p.orders==before.plan.orders && p.history==before.plan.history)
    if(reason !in setOf("TICKET","ORDER"))require(p.tickets==before.plan.tickets)
    if(reason!="FACT")require(p.facts==before.plan.facts)
    if(reason=="TICKET"){
        val used=before.plan.tickets.flatMap{it.uses}.filter{it.usedAt!=null}
        require(p.tickets.flatMap{it.uses}.containsAll(used)){"已用乘次不可随计划移除 / 利用済み区間は予定から削除できません"}
    }
    val changed=p.orders.any{order->
        val old=before.plan.orders.find{it.id==order.id}
        (order.confirmed || old?.confirmed==true) && (old==null || old.state!=order.state || old.changesService(order))
    }
    if(changed)require(external){
        "请确认原平台状态 / 予約元での状況を確認してください"
    }
    if(reason !in setOf("ORDER","FACT")){
        for(n in before.plan.nodes.filter{!it.system && (it.order!=null || before.plan.facts.any{f->f.node==it.id})}){
            // Only bind() may fill a formerly empty area on a protected stop.
            val backfill=n.area.isBlank() && input.nodes.find{it.id==n.id}?.area==n.area
            require(p.nodes.any{it.copy(side=n.side,photos=n.photos,area=if(backfill)n.area else it.area)==n}){
                "请保留有效预订和已到访项目 / 予約・訪問済みの予定を保持してください"
            }
        }
    }
    val files=places.assets(t.bookId,t.activityId).first().filterNot{it.kind=="COVER"}.map{it.id}.toSet()
    require(p.orders.all{it.assets.all(files::contains)} && p.tickets.all{it.proofs.all{proof->proof.asset in files}})
    for(ticket in p.tickets)ticket.account?.let{require(ledger.dao.account(t.bookId,it)?.type=="IC")}
    PlanReview(before,p,reason,favorites,external,keptTerms=preserved.map{it.title})
}

/** The correction action can only withdraw the still-unmatched part. Ordinary edits,
 * history, version switches and the order editor never receive this exception. */
suspend fun TravelRepository.withdrawClaim(before:PlanState,id:String)=db.withTransaction{
    val t=before.trip
    val (b,a)=t
    val plan=before.plan
    val accounts=db.accountsFor(t)
    require(editableTrip(b,a)==t&&readWork(t)==plan&&accounts==before.accounts){
        "付款已变化，请重新核对 / 支払いが変更されました。再確認してください"
    }
    val cost=plan.costs.single{c->c.quote.portions.any{it.id==id}}
    val part=cost.quote.portions.single{it.id==id}
    val unbooked=accounts.coverage(part).unbooked
    require(unbooked>0)
    val retained=part.declared-unbooked
    val revision=part.copy(declared=retained,paidDate=part.paidDate.takeIf{retained>0})
    val quote=cost.quote.copy(id=newKey(),portions=cost.quote.portions.map{if(it.id==id)revision else it})
    val next=plan.copy(costs=plan.costs.map{if(it.id==cost.id)it.copy(quote=quote)else it})
    next.validatePlan()
    val money=db.moneyDao()
    accounts.decisions.filter{it.portionId==id}.forEach{money.remove(it)}
    accounts.links.filter{it.portionId==id&&it.claimMinor>0&&!accounts.active(it)}.forEach{
        money.save(it.copy(claimMinor=0,revision=it.revision+1))
    }
    check(applyChecked(PlanReview(before,next,"CORRECTION",emptyList(),false),id))
}

suspend fun TravelRepository.applyPlan(review:PlanReview):Boolean=applyChecked(review,null)

private suspend fun TravelRepository.applyChecked(review:PlanReview,correction:String?):Boolean=db.withTransaction {
    val (prior,p,reason)=review
    val (b,a)=prior.trip
    val t=editableTrip(b,a)
    if(t!=prior.trip || readWork(t)!=prior.plan)return@withTransaction false
    if(!review.canApply)return@withTransaction true
    val previous=prior.plan
    db.accountsFor(t).checkTerms(previous,p,correction)
    val now=ledger.clock.millis()
    if(reason.startsWith("BEFORE") || reason=="SWITCH")capture(t,previous,if(reason=="SWITCH")"BEFORE_REPLACE" else reason,
        owned=review.origin?.before?:prior.owned)
    plans.editions(b,a).filter{it.id==UNDO || it.id==AFTER || it.id==UNDO_ORIGIN}.forEach{plans.remove(it)}
    if(reason in setOf("EDIT","BEFORE_RESTORE","BEFORE_REPLACE","SWITCH")){
        capture(t,previous,"UNDO",id=UNDO)
        capture(t,p,"AFTER",id=AFTER)
    }
    if(reason=="FACT")for(f in p.facts.filter{it !in previous.facts}){
        val n=p.nodes.single{it.id==f.node}
        require(listOfNotNull(f.arrival,f.departure).all{it<=now} && (f.departure?:now)>=(f.arrival?:0))
        if(n.place!=null && previous.facts.none{it.node==n.id}){
            val place=places.get(b,n.place)!!
            places.visit(Visit(b,a,id=f.visit?:f.node,placeId=place.id,revisionId=n.revision!!,cityId=f.city?:n.area.ifBlank{null}?:place.cityId?:p.day(n.date).city,
                date=n.date,zoneId=n.zone?:p.day(n.date).zone,note="",confirmedAt=now))
        }
    }
    for(c in previous.costs.filter{old->p.costs.none{it.id==old.id && it.quote==old.quote}}){
        if(plans.editions(b,a).none{it.id=="quote:"+c.quote.id})capture(t,Itinerary(costs=listOf(c)),"QUOTE",id="quote:"+c.quote.id)
    }
    if(reason=="SWITCH" || reason=="BEFORE_RESTORE"){
        val leaving=if(reason=="SWITCH")requireNotNull(review.switch).leaving
            else prior.leaving(p.selected)
        for((v,scope) in leaving)preserveBranch(prior,v,scope)
    }
    review.origin?.let{origin->
        if(reason!="UNDO")capture(t,origin.before,"BASE",id=UNDO_ORIGIN)
        recordBase(t,ORIGIN,origin.after)
    }
    // The leaving edition has already received its edits. Undo reactivates it
    // at the restored projection, so even edits back to its original value count.
    if(reason=="SWITCH" || reason=="UNDO"){
        for((group,id) in p.selected)if(previous.selected[group]!=id || previous.branchDays[id]!=p.branchDays[id]){
            recordEntry(t,prior.versions.single{it.id==id},p)
        }
    }
    if(review.favorites.isNotEmpty())addFavorites(b,a,review.favorites)
    store(t,p)
    plans.collect(b,a)
    val departure=t.departureAt!!
    val evidence=p.facts.any{it !in previous.facts && (it.departure?:it.arrival?:now)>=departure} ||
        p.orders.any{o->
            val old=previous.orders.find{it.id==o.id}
            (o.state=="USED" && old?.state!="USED") ||
                o.segments.any{s->s.state=="USED" && old?.segments?.find{it.id==s.id}?.state!="USED"}
        } || p.tickets.any{ticket->
            val old=previous.tickets.find{it.id==ticket.id}
            ticket.state=="USED" && old?.state!="USED" ||
                ticket.uses.any{u->u.usedAt!=null && u.usedAt>=departure && u !in old?.uses.orEmpty()}
        }
    val root=if(evidence && now>=departure)t.withEvidence() else t
    dao.save(root.copy(revision=t.revision+1,planRev=t.planRev+1,updatedAt=now))
    true
}

internal suspend fun LedgerRepository.remapPlan(old:Trip,next:Trip,shift:Boolean=false) {
    val (b,a)=next
    val repo=TravelRepository(this)
    val plan=repo.plans.load(b,a,CURRENT).decode()
    if(plan.days.isEmpty())return
    val days=db.travelDao().days(b,a).filterNot{it.held}
    val dates=days.map{it.date}
    val changed=plan.days.map{it.date}!=dates
    val state=repo.planState(next,plan)
    fun Itinerary.project():Itinerary {
        val mapped=if(changed)reschedule(dates,next.defaultZone,shift) else this
        return mapped.copy(days=mapped.days.zip(days){d,row->
            d.copy(uid=row.uid,zone=if(d.zone==old.defaultZone && d.city==null)next.defaultZone else d.zone)
        },defaultStart=next.startTime,walkLimit=next.walkLimit,basis=next.budgetBasis)
    }
    // Archive pending edits while the old calendar is still unambiguous.
    // Remapping itself is never a user edit to the branch.
    val active=state.leaving(emptyMap())
    val owned=state.owned?.let{repo.ownedBeforeSwitch(state,active,it)}
    for((v,scope) in active)repo.preserveBranch(state,v,scope)
    val mapped=repo.bind(next,plan.project())
    val live=state.copy(plan=mapped)
    val selected=mapped.selected.filterValues{id->live.liveDates(active.keys.single{it.id==id}).isNotEmpty()}
    val work=mapped.withSelection(selected)
    if(owned!=null)repo.recordBase(next,ORIGIN,owned.project())
    for(v in active.keys)if(v.id in selected.values)repo.recordEntry(next,v,work)
    if(changed){
        repo.plans.editions(b,a).filter{it.id in setOf(UNDO,AFTER,UNDO_ORIGIN)}.forEach{repo.plans.remove(it)}
    }
    repo.store(next,work)
    repo.plans.collect(b,a)
}

internal suspend fun LedgerRepository.remapCosts(b:String,refs:List<PlanRef>,target:String){
    val repo=TravelRepository(this)
    val category=dao.category(b,target)!!
    refs.groupBy{it.activityId}.forEach{(a,rows)->
        val t=seal(b,a)!!
        rows.groupBy{it.edition}.forEach{(edition,links)->
            val p=repo.plans.load(b,a,edition).decode()
            repo.store(t,p.copy(costs=p.costs.map{cost->if(links.any{it.owner==cost.id})
                cost.copy(category=target,categoryName=category.name) else cost}),edition)
        }
        // AFTER is the equality guard for undo, not a separately visible live cost.
        if(repo.plans.editions(b,a).any{it.id==AFTER}){
            val after=repo.plans.load(b,a,AFTER).decode()
            repo.store(t,after.copy(costs=after.costs.map{cost->if(rows.any{it.categoryId==cost.category})
                cost.copy(category=target,categoryName=category.name) else cost}),AFTER)
        }
        db.travelDao().save(t.copy(revision=t.revision+1,planRev=t.planRev+1,updatedAt=clock.millis()))
    }
}

/** Missing coordinates only establish a match when both revisions have the same known address. */
internal fun PlaceFields.sameLocation(other:PlaceFields):Boolean {
    val a=geo()
    val b=other.geo()
    return if(a!=null && b!=null)a.metersTo(b)<=30
        else a==null && b==null && address.isNotBlank() && address==other.address
}

/** A stop can retain its own area through an hours refresh even without an address.
 * This does not establish that the current city belongs to an old payment. */
internal fun PlaceRevision.canSyncHoursWith(other:PlaceRevision):Boolean {
    if(bookId!=other.bookId || placeId!=other.placeId)return false
    val a=fields
    val b=other.fields
    return a.sameLocation(b) || (a.geo()==null && b.geo()==null && a.address.isBlank() && b.address.isBlank())
}

internal suspend fun TravelRepository.updateHours(b:String,previous:PlaceRevision,next:PlaceRevision) {
    if(!previous.canSyncHoursWith(next))return
    val old=previous.fields
    val current=next.fields
    for(a in plans.places(b,previous.placeId).filter{it.edition==CURRENT}.map{it.activityId}.distinct()){
        val t=ledger.seal(b,a)!!
        val p=readWork(t)
        val nodes=p.nodes.map{n->
            if(n.date<LocalDate.now(ledger.clock.withZone(ZoneId.of(n.zone?:t.defaultZone))).toString() || n.revision!=previous.id || n.order!=null || p.facts.any{it.node==n.id})n
            else n.copy(revision=next.id,business=evidence(next,n.zone?:t.defaultZone),opens=if(n.opens==old.hours)current.hours else n.opens,
                closed=if(n.closed==old.closed)current.closed else n.closed,title=if(n.title==old.name)current.name else n.title)
        }
        if(nodes!=p.nodes){
            store(t,p.copy(nodes=nodes))
            dao.save(t.copy(revision=t.revision+1,planRev=t.planRev+1,updatedAt=ledger.clock.millis()))
        }
    }
}

/** The activity and reopen dialogs use the same mapping that the commit transaction applies. */
internal suspend fun TravelRepository.scheduleImpact(t:Trip,start:String,end:String,shift:Boolean):Pair<Itinerary,Itinerary>? =
    db.withTransaction {
        if(ledger.seal(t.bookId,t.activityId)!=t)return@withTransaction null
        val prior=readWork(t)
        val dates=TravelDates(start,end).dates().map{it.toString()}.toList()
        prior to prior.reschedule(dates,t.defaultZone,shift)
    }

internal suspend fun TravelRepository.scheduleTotals(t:Trip,prior:Itinerary,next:Itinerary)=db.withTransaction{
    val (b,a)=t
    val s=ledger.snapshot(requireNotNull(ledger.dao.book(b))).first()
    val data=db.accountsFor(t)
    val members=dao.members(b,a)
    s.travelTotals(t,prior,data,members) to s.travelTotals(t,next,data,members)
}
