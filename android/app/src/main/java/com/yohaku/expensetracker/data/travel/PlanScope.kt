package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.domain.travel.*

fun Edition.scope()=dates.split(",").map{it.trim()}.filter{it.isNotBlank()}.toSet()
fun Edition.members()=window.split(",").filter{it.isNotBlank()}.toSet()
internal val Edition.selection get()=period.isEmpty() && window.isNotBlank()

internal fun PlanState.liveDates(v:Edition):Set<String>{
    val mapping=plan.branchDays[v.id]?:return v.scope()
    return v.scope().mapNotNull(mapping::get).toSet()
}

private fun PlanState.layout(v:Edition):Map<String,List<String>>{
    val saved=layouts[v.id].orEmpty()
    val mapping=plan.branchDays[v.id]?:return saved
    return saved.mapNotNull{(date,ids)->mapping[date]?.let{it to ids}}.toMap()
}

internal fun PlanState.projected(v:Edition,calendar:Map<String,String>)=
    copy(plan=plan.copy(branchDays=plan.branchDays+(v.id to calendar)))

internal fun Itinerary.withSelection(active:Map<String,String>)=
    copy(selected=active,branchDays=branchDays.filterKeys{it in active.values})

/** Ordered node ids are already stored as ranked trip_part rows. Read just that
 * index for overlap checks, never the media or the complete payload of every plan. */
internal data class PlanScope(val dates:Set<String>,val ids:Set<String>,val whole:Boolean){
    fun intersects(other:PlanScope)=
        ((whole || other.whole) && dates.any{it in other.dates}) || ids.any{it in other.ids}
}

internal fun PlanState.familyMembers(target:Edition)=target.members()+versions.asSequence()
    .filter{it.groupId==target.groupId && it.selection}.flatMap{it.members()}.toSet()

private fun PlanState.replaced(v:Edition,ids:Set<String>,layout:Map<String,List<String>> = layout(v),
                               live:Boolean=false,other:Map<String,List<String>>?=null):Set<String> = buildSet {
    // New identities replacing a removed stop occupy its gap between surviving
    // neighbours. Never claim a stop moved in from another date.
    val oldIds=layout.values.flatten().toSet()
    for(date in liveDates(v)){
        val old=layout[date].orEmpty()
        val now=if(other==null)plan.stops(date).map{it.id} else other[date].orEmpty()
        val common=old.intersect(now.toSet())
        for((i,id) in old.withIndex())if(id in ids && id !in common){
            val left=old.take(i).lastOrNull{it in common}
            val right=old.drop(i+1).firstOrNull{it in common}
            val start=now.indexOf(left)+1
            val end=now.indexOf(right).takeIf{it>=0}?:now.size
            val candidates=(start until end).map{now[it]}.filter{it !in oldIds}
            if(!live)addAll(candidates)
            else if(candidates.size==1 && plan.nodes.none{it.id==id})add(candidates.single())
        }
    }
}

internal fun PlanState.coverage(v:Edition):PlanScope {
    val dates=liveDates(v)
    val whole=v.period.isBlank() && !v.selection
    val ids=when{
        whole->dates.flatMap{layout(v)[it].orEmpty()+plan.stops(it).map{n->n.id}}.toSet()
        v.selection->{
            val members=familyMembers(v)
            val neighbours=versions.filter{it.selection && it.groupId!=v.groupId && it.id in plan.selected.values}
                .map{familyMembers(it)}
            val (linked,independent)=neighbours.partition{it.any(members::contains)}
            members+linked.flatten()+(replaced(v,members)-independent.flatten().toSet())
        }
        else->v.members()+plan.halfDay(dates,v.period)
    }
    return PlanScope(dates,ids,whole)
}

internal val Edition.entryId get()="entry:$id"

/** Gap matches are hints for grouping. Only an edit to a live selection can
 * extend its ownership, and only when that edit replaces a missing member. */
internal fun PlanState.outgoing(v:Edition):PlanScope {
    val scope=coverage(v)
    if(!v.selection)return scope
    val members=familyMembers(v)
    val entry=layouts[v.entryId]?:layout(v)
    val edits=replaced(v,members,entry,live=true)
    val others=versions.filter{it.selection && it.groupId!=v.groupId && it.id in plan.selected.values}
        .flatMap{familyMembers(it)}.toSet()
    return scope.copy(ids=members+(edits-others))
}

// Match displacements once, at save-as, while both arrangements are known.
// Later additions in the same gap are neighbours, regardless of switch history.
internal const val COUNTERPARTS="counterparts:"
internal fun PlanState.newCounterparts(saved:Edition,overlaps:List<Edition>):Map<String,Set<String>> {
    val current=plan.nodes.groupBy({it.date},{it.id})
    val links=mutableMapOf<String,Set<String>>()
    for(prior in overlaps.filter{it.selection!=saved.selection}){
        val selection=if(saved.selection)saved else prior
        val members=familyMembers(selection)
        val other=if(saved.selection){
            replaced(saved,members,current,other=layout(prior)).intersect(outgoing(prior).ids)
        }else outgoing(prior).ids-members
        val group=requireNotNull(selection.groupId)
        links[group]=links[group].orEmpty()+other
    }
    return links
}

internal fun PlanState.leaving(selected:Map<String,String>)=versions.filter{
    it.id in plan.selected.values && it.id !in selected.values
}.associateWith{outgoing(it)}

internal data class ScopeChange(val target:PlanScope,val leaving:Map<Edition,PlanScope>)

internal fun PlanState.switchScopes(target:Edition):ScopeChange {
    val active=plan.selected[target.groupId]
    if(active==target.id)return ScopeChange(coverage(target),emptyMap())
    val leaving=(overlaps(target)+versions.filter{it.id==active}).associateWith{outgoing(it)}
    val scope=coverage(target)
    if(!target.selection)return ScopeChange(scope,leaving)
    // A selection replaces its active counterpart. A historical gap may
    // identify a counterpart in a wider plan only if that plan owns the stop.
    val ids=familyMembers(target).toMutableSet()
    for((v,part) in leaving){
        if(v.selection)ids+=part.ids
        else ids+=scope.ids.intersect(part.ids).intersect(counterparts[target.groupId].orEmpty())
    }
    return ScopeChange(scope.copy(ids=ids),leaving)
}

fun PlanState.overlaps(target:Edition):List<Edition>{
    val scope=coverage(target)
    val chosen=if(target.selection)familyMembers(target) else emptySet()
    return versions.filter{v->
        v.id in plan.selected.values && v.groupId!=target.groupId &&
            if(v.selection && target.selection)familyMembers(v).any(chosen::contains)
            else coverage(v).intersects(scope)
    }
}

internal fun PlanState.selectionCandidates(range:Set<String>,ids:Set<String>)=versions.filter{
    it.selection && it.id in plan.selected.values && (liveDates(it).any(range::contains) || familyMembers(it).any(ids::contains))
}

fun PlanState.selectionFamily(range:Set<String>,ids:Set<String>,group:String?=null):Edition? {
    val candidates=versions.filter{it.reason=="ALT" && it.selection}
    if(group!=null)return candidates.firstOrNull{it.groupId==group}
    val live=selectionCandidates(range,ids)
    val remaining=plan.nodes.map{it.id}.toSet()
    return live.firstOrNull{it.members()==ids}
        ?: live.singleOrNull{coverage(it).ids.any(ids::contains)}
        ?: live.singleOrNull{it.members().none(remaining::contains)}
        ?: candidates.firstOrNull{it.members()==ids}
}
