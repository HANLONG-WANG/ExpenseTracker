package com.yohaku.expensetracker.data.travel

import androidx.room.withTransaction
import com.yohaku.expensetracker.domain.travel.*

suspend fun TravelRepository.saveVersion(state:PlanState,name:String,dates:List<String> = emptyList(),
    source:Itinerary=state.plan,group:String?=null,period:String="",activate:Boolean=source.copy(window=emptyList())==state.plan):Edition=db.withTransaction {
    val t=state.trip
    require(name.isNotBlank() && editableTrip(t.bookId,t.activityId)==t)
    val named=dates.isEmpty()
    require(dates.all{date->state.plan.days.any{it.date==date}})
    val currentCosts=state.plan.costs.associateBy{it.id}
    val periodMembers=if(period.isBlank())emptySet() else source.halfDay(dates.toSet(),period)
    val value=source.copy(window=(source.window+periodMembers).distinct(),costs=source.costs.map{c->
        if(c.category==null || ledger.dao.category(t.bookId,c.category)!=null)c else c.copy(category=currentCosts[c.id]?.category)
    })
    val siblings=state.versions.filter{it.reason=="ALT" && it.scope()==dates.toSet() && it.period==period}
    val family=if(period.isBlank() && source.window.isNotEmpty())
        state.selectionFamily(dates.toSet(),source.window.toSet(),group)
    else siblings.firstOrNull{period.isNotEmpty() || it.members().isEmpty()}
    val parent=if(named)null else family?.parent?:capture(t,state.plan,"BASE").id
    // Keep the source kind stable across switches and undo. Like other plan keys
    // both forms use the alt: namespace for live references.
    val id=when{named->uid();activate->"alt:"+uid();else->"alt:patch:"+uid()}
    val result=capture(t,value,if(named)"NAMED" else "ALT",name,
        id,dates,if(named)null else family?.groupId?:uid(),parent,period,owned=if(named)state.owned else null)
    // Save-as binds the working projection to the NEW edition. The old one must
    // not receive changes made while preparing the new alternative.
    if(!named && activate){
        require(source.copy(window=emptyList())==state.plan)
        val overlaps=state.overlaps(result)
        val replacements=state.newCounterparts(result,overlaps)
        for((group,ids) in replacements){
            val known=state.counterparts[group].orEmpty()
            if(!known.containsAll(ids)){
                val key=COUNTERPARTS+group
                val links=Itinerary(window=(known+ids).toList())
                if(known.isEmpty())capture(t,links,"BASE",id=key)
                else {
                    store(t,links,key)
                    plans.updateWindow(t.bookId,t.activityId,key,links.window.joinToString(","))
                }
            }
        }
        val selected=state.plan.selected.filterValues{id->overlaps.none{it.id==id}}+
            (requireNotNull(result.groupId) to result.id)
        val work=state.plan.withSelection(selected)
        val baseline=state.owned?:work
        val owned=when{
            result.selection->state.familyMembers(result)+replacements[result.groupId].orEmpty()
            period.isNotBlank()->result.members()+baseline.halfDay(result.scope(),period)
            else->emptySet()
        }
        val saved=baseline.mergeBranch(baseline,work.copy(window=owned.toList()),result.scope(),
            bring=true,exactWindow=true).plan
        recordBase(t,ORIGIN,saved)
        recordEntry(t,result,work)
        store(t,work)
        plans.editions(t.bookId,t.activityId).filter{it.id==UNDO || it.id==AFTER || it.id==UNDO_ORIGIN}.forEach{plans.remove(it)}
        plans.collect(t.bookId,t.activityId)
        touch(t.copy(planRev=t.planRev+1))
    }else touch(t)
    result
}

suspend fun TravelRepository.chooseBaseline(state:PlanState,id:String?)=db.withTransaction {
    val t=state.trip
    require(editableTrip(t.bookId,t.activityId)==t)
    if(id!=null)require(state.versions.any{it.id==id && it.reason in setOf("NAMED","DEPARTURE")})
    touch(if(id==null)t.withEvidence() else t.copy(baselineId=id,baseline="EFFECTIVE"))
}

suspend fun TravelRepository.previewUndo(state:PlanState):PlanReview=db.withTransaction {
    val t=state.trip
    val p=state.plan
    val before=version(t,UNDO)
    val members=dao.members(t.bookId,t.activityId).map{it.id}.toSet()
    require(before.costs.all{c->c.quote.portions.all{share->(share.payer==null || share.payer in members) &&
        share.shares.keys.all{it in members}}}){"原分摊的成员已删除，请从版本核对 / 分担者が削除されています。保存した版を確認してください"}
    val after=version(t,AFTER)
    require(p.nodes==after.nodes && p.moves==after.moves && p.days==after.days && p.costs==after.costs &&
        p.orders==after.orders && p.selected==after.selected){"计划已改变，请从版本核对 / 旅程が変更されました。版を確認してください"}
    val restored=readBase(t,UNDO_ORIGIN)
    previewPlan(state,before.copy(facts=p.facts,tickets=p.tickets,history=p.history,orders=p.orders),"UNDO")
        .copy(origin=restored?.let{BranchOrigin(p,it)})
}

// The entry is the layout actually shown at activation. The shared origin
// contains only changes attributed to a branch. Their difference survives a
// switch, including a switch to another selection which never sees that edit.
internal const val ORIGIN="owned"
internal const val UNDO_ORIGIN="undo:owned"
internal data class BranchOrigin(val before:Itinerary,val after:Itinerary)
private data class Projection(val merge:BranchMerge,val origin:BranchOrigin?=null)

internal fun historyOrigin(id:String)="history:owned:$id"

internal suspend fun TravelRepository.readBase(t:Trip,id:String)=
    plans.load(t.bookId,t.activityId,id).takeIf{it.isNotEmpty()}?.decode()

internal suspend fun TravelRepository.recordBase(t:Trip,id:String,work:Itinerary){
    if(plans.editions(t.bookId,t.activityId).any{it.id==id})store(t,work,id)
    else capture(t,work,"BASE",id=id)
}

internal suspend fun TravelRepository.recordEntry(t:Trip,v:Edition,work:Itinerary)=recordBase(t,v.entryId,work)

private fun Itinerary.sameWork(other:Itinerary)=nodes==other.nodes && moves==other.moves &&
    days==other.days && costs==other.costs

private data class BranchEdit(val entry:Itinerary,val current:Itinerary,val dates:Set<String>){
    fun applyTo(base:Itinerary)=base.mergeBranch(entry,current,dates,bring=true,exactWindow=true,preferEdits=true).plan
}

internal suspend fun TravelRepository.ownedBeforeSwitch(state:PlanState,leaving:Map<Edition,PlanScope>,base:Itinerary):Itinerary {
    var owned=base
    for((v,scope) in leaving)branchEdit(state,v,scope)?.let{owned=it.applyTo(owned)}
    return owned
}

private suspend fun TravelRepository.branchEdit(state:PlanState,edition:Edition,scope:PlanScope):BranchEdit? {
    val entry=readBase(state.trip,edition.entryId)?:version(state.trip,edition.id)
    if(state.plan.sameWork(entry))return null
    val window=when{
        scope.whole->emptySet()
        edition.selection->scope.ids
        else->scope.ids+entry.halfDay(scope.dates,edition.period)
    }
    if(!scope.whole && window.isEmpty())return null
    return BranchEdit(entry,state.plan.copy(window=window.toList()),scope.dates)
}

internal suspend fun TravelRepository.preserveBranch(state:PlanState,edition:Edition,scope:PlanScope){
    val edit=branchEdit(state,edition,scope)?:return
    val t=state.trip
    val saved=version(t,edition.id)
    val window=edit.current.window.toSet()
    val members=if(edition.selection)edition.members()+(window-state.familyMembers(edition)) else window
    // The activation and work are in live dates. Translate only their delta
    // back to the edition's original calendar, never the saved snapshot itself.
    val reverse=state.plan.branchDays[edition.id]?.inverseDates()
    val original=if(reverse==null)edit else BranchEdit(edit.entry.onDates(reverse),
        edit.current.onDates(reverse),scope.dates.mapNotNull(reverse::get).toSet())
    val next=original.applyTo(saved).copy(window=members.toList())
    // Keep the actual neighbours as order hints without writing unrelated
    // stops, amounts or other branches' edits into this edition.
    if(edition.selection)recordEntry(t,edition,state.plan)
    if(next==saved)return
    capture(t,saved,"BEFORE_REPLACE",edition.name)
    store(t,next,edition.id)
    if(edition.selection && members!=edition.members())plans.updateWindow(t.bookId,t.activityId,edition.id,next.window.joinToString(","))
}

suspend fun TravelRepository.mergePreview(state:PlanState,edition:Edition,dates:Set<String>,bring:Boolean,shift:Boolean,
        choices:Map<String,Boolean> = emptyMap()):BranchMerge=db.withTransaction {
    val target=version(state.trip,edition.id)
    val calendar=target.dateMap(state.plan.days.map{it.date},shift)
    val change=state.projected(edition,calendar).switchScopes(edition)
    projectSwitch(state,edition,dates,bring,shift,choices,change,target,calendar).merge
}

private suspend fun TravelRepository.projectSwitch(state:PlanState,edition:Edition,dates:Set<String>,bring:Boolean,shift:Boolean,
        choices:Map<String,Boolean>,change:ScopeChange,target:Itinerary,calendar:Map<String,String>):Projection {
    val current=state.plan
    val active=current.selected[edition.groupId]
    if(active==edition.id)return Projection(BranchMerge(current,emptyList()))
    val common=version(state.trip,requireNotNull(edition.parent))
    val liveDays=current.days.map{it.date}
    val range=dates.mapNotNull(calendar::get).toSet()
    if(range.isEmpty())return Projection(BranchMerge(current,emptyList()))
    val incoming=target.onDates(calendar)
    val ancestor=common.onDates(common.dateMap(liveDays,shift))
    val (scope,leaving)=change
    val departing=leaving.keys
    val selected=current.selected.filterValues{id->departing.none{it.id==id}}+(requireNotNull(edition.groupId) to edition.id)
    fun BranchMerge.applied():BranchMerge {
        val work=plan.withSelection(selected)
        return copy(plan=if(target.days.map{it.date}==liveDays)work
            else work.copy(branchDays=work.branchDays+(edition.id to calendar)))
    }
    val window=when{
        scope.whole->emptySet()
        edition.selection->scope.ids
        else->scope.ids+ancestor.halfDay(range,edition.period)+incoming.halfDay(range,edition.period)+
            departing.filter{it.period==edition.period}.flatMap{it.members()}
    }
    if(!scope.whole && window.isEmpty())return Projection(BranchMerge(current,emptyList()).applied())
    val scoped=incoming.copy(window=window.toList())
    // A named selection owns the chosen node even when its date differs.
    val move=bring || edition.selection
    val placement=if(!edition.selection)emptyMap() else {
        val layout=state.layouts[edition.entryId].orEmpty()
        val prior=readBase(state.trip,edition.entryId)?.branchDays?.get(edition.id)?.inverseDates()
        layout.mapNotNull{(day,ids)->
            val original=if(prior==null)day else prior[day]
            calendar[original]?.let{it to ids}
        }.toMap()
    }
    fun project(base:Itinerary,decisions:Map<String,Boolean> = emptyMap())=
        current.mergeBranch(base,scoped,range,move,decisions,exactWindow=true,placement=placement)
    // Apply exactly the same edit delta here and when archiving the outgoing
    // branch. A kept edit present at entry must not become an outgoing edit.
    val owned=ownedBeforeSwitch(state,leaving,state.owned?:ancestor)
    val direct=project(current)
    // Independent windows may share a day without displacing one another.
    // They still share the same origin, even when no edition needs archiving.
    val live=departing.isNotEmpty() || state.versions.any{v->
        v.id in current.selected.values && state.liveDates(v).any(range::contains)
    }
    // A restore deactivates overlapping branches but does not dispose of
    // pending edits. Use their own baseline even on the first activation.
    val base=if(edition.id.startsWith("alt:patch:") || !live && owned.sameWork(current))ancestor else owned
    fun result(merge:BranchMerge):Projection {
        // Replay only effective changes. A pending deletion, for instance,
        // remains a deletion even if an intermediate plan omits the same stop.
        val after=owned.mergeBranch(current,merge.plan.copy(window=scoped.window),range,move,
            exactWindow=true,preferEdits=true).plan
        return Projection(merge.applied(),BranchOrigin(owned,after))
    }
    if(base.sameWork(current))return result(direct)
    val merged=project(base,choices-"scope")
    // Keep field-by-field decisions in both previews. The scope choice applies
    // only to differences left over after the two-sided conflicts are resolved.
    val original=when{
        merged.conflicts.isEmpty()->direct.plan
        else->project(base,choices+("scope" to true)).plan
    }
    if(merged.plan.sameWork(original))return result(merged)
    val difference=BranchConflict("scope",edition.name,"scope",merged.plan,original)
    return result(BranchMerge(if(choices["scope"]==true)original else merged.plan,merged.conflicts+difference))
}

suspend fun TravelRepository.previewRestore(state:PlanState,edition:Edition,dates:Set<String>,bring:Boolean,shift:Boolean,
        replaceOverlap:Boolean=false,choices:Map<String,Boolean> = emptyMap()):PlanReview=db.withTransaction {
    require(edition in state.versions)
    val p=state.plan
    val source=version(state.trip,edition.id)
    val alt=edition.reason=="ALT"
    val calendar=source.dateMap(p.days.map{it.date},shift)
    val change=if(alt)state.projected(edition,calendar).switchScopes(edition) else null
    val overlaps=change?.leaving?.keys.orEmpty().filter{it.groupId!=edition.groupId}
    require(replaceOverlap||overlaps.isEmpty())
    val range=if(alt)dates.mapNotNull(calendar::get).toSet() else dates.intersect(calendar.values.toSet())
    require(range.isNotEmpty() && range.all{d->p.days.any{it.date==d}}){
        "日期已改变，请按天序核对 / 日付が変わりました。日順で確認してください"
    }
    val baseline:BranchOrigin?
    val restored=if(alt){
        require(dates==edition.scope())
        val projection=projectSwitch(state,edition,dates,bring,shift,choices,requireNotNull(change),source,calendar)
        baseline=projection.origin
        val merge=projection.merge
        require(merge.conflicts.all{it.id in choices || it.field=="scope" && overlaps.isNotEmpty() && !p.sameWork(merge.plan)}){"请选择冲突项 / 競合する変更を選択してください"}
        merge.plan
    }else{
        val selected=p.selected.filterValues{id->state.liveDates(state.versions.first{it.id==id}).intersect(range).isEmpty()}
        val restored=p.restore(source,range,bring,shift)
        baseline=state.owned?.let{base->
            val owned=ownedBeforeSwitch(state,state.leaving(selected),base)
            val saved=readBase(state.trip,historyOrigin(edition.id))
            // Restoring a version edits the work. Only the ownership it had at
            // capture can advance the baseline. An older unbound draft cannot.
            val after=if(saved==null)owned else {
                val projected=saved.onDates(saved.dateMap(p.days.map{it.date},shift))
                owned.mergeBranch(owned,projected,range,bring,exactWindow=true).plan
            }
            BranchOrigin(owned,after)
        }
        restored.withSelection(selected)
    }
    val t=state.trip
    val costs=restored.costs.map{c->
        if(c.category==null || ledger.dao.category(t.bookId,c.category)!=null)c
        else c.copy(category=p.costs.find{it.id==c.id}?.category)
    }
    previewPlan(state,restored.copy(costs=costs),if(alt)"SWITCH" else "BEFORE_RESTORE")
        .copy(version=edition,switch=change,origin=baseline)
}
