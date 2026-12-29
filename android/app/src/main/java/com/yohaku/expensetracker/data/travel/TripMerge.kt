package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable data class TravelWork(val plan:Itinerary,val prep:Preparation)
/** A merge must not silently arm an imported deadline in a trip with active reminders. */
internal fun TravelWork.pauseNewAlerts(before:TravelWork,zone:String):TravelWork{
    if(!prep.enabled)return this
    val old=before.plan.events(before.prep,zone).associate{it.occurrence to it.rule(before.prep)}
    val hold=plan.events(prep,zone).filter{old[it.occurrence]!=it.rule(prep)}
        .associate{it.key to it.rule(prep).copy(enabled=false)}
    return copy(prep=prep.copy(rules=prep.rules+hold))
}

data class TravelDifference(val key:String,val label:String,val before:String,val local:String,val remote:String,
    val conflict:Boolean,val take:Boolean,val field:String?=null,val omitted:Boolean=false,val required:Boolean=false,val deletion:Boolean=false,val protected:Boolean=false,
    val photoEffects:List<PhotoEffect> = emptyList())
data class WorkMerge(val result:TravelWork,val differences:List<TravelDifference>,val baseline:TravelWork=result,val unknown:Set<String> = emptySet())

private val groups=listOf(setOf("time","start","end","mode","zone","date","minutes","earliest","deadline","locked","buffer"),
    setOf("place","revision","area","business","opens","closes","closed","lastEntry"),
    setOf("from","to","origin","destination","departure","arrival","active","order","segment","segments","stay","side"),
    setOf("people","count","quote","target","related","dates","committed","cancelled"))

/** Object identity is independent of the title, physical rank and date. Inverse application
 * compares only the changed groups. An omitted object never means deletion during import. */
internal class WorkMerger(val choices:Map<String,Boolean>,val undo:Boolean=false,val removed:Set<String> = emptySet(),
    val bundleRoutes:Boolean=false,val protected:Set<String> = emptySet(),labels:Map<String,String> = emptyMap(),unknown:Set<String> = emptySet()){
    private val unbased=unknown.toMutableSet()
    private val names=labels.toMutableMap()
    private val uuid=Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
    @Serializable private data class RouteOffer(val move:Move,val price:Cost?)
    val changes=mutableListOf<TravelDifference>()
    private fun show(v:JsonElement?):String=when(v){
        null,JsonNull->"—"
        is JsonPrimitive->names[v.content]?:v.content.takeUnless{uuid.matches(it)}?.ifBlank{"—"}?:"—"
        is JsonObject->{
            val significant=listOf("title","name","date","time","summary","start","end","amount","currency","minor","minutes","quantity","packed")
            if("move" in v&&"price" in v){
                val offer=commandJson.decodeFromJsonElement<RouteOffer>(v)
                listOfNotNull(offer.move.summary.ifBlank{null},offer.move.ride?.let{"$it min"},
                    offer.price?.amount?.display()?:"—").joinToString(" · ")
            }else{
                val values=significant.mapNotNull{v[it]}.ifEmpty{v.values.toList()}
                values.filter{it!=JsonNull}.map(::show).filter{it!="—"}.joinToString(" · ").ifBlank{"—"}
            }
        }
        else->v.jsonArray.joinToString(" / "){show(it)}
    }
    private fun accept(key:String,label:String,base:JsonElement?,local:JsonElement?,remote:JsonElement?):Boolean {
        if(base==remote)return false
        if(!undo&&remote==local)return false
        val deletion=key.startsWith("node/")&&key in removed&&remote==null
        val conflict=local!=base||deletion&&(key in protected||local?.jsonObject?.get("note")?.jsonPrimitive?.content.orEmpty().isNotBlank())
        if(undo)require(!conflict){"后续修改阻止撤销 / 変更のため取り消せません · $label"}
        val take=undo||key !in protected&&(choices[key]?:!conflict)
        val fields=if(!key.startsWith("route/")&&local is JsonObject&&remote is JsonObject)(local.keys+remote.keys).filter{local[it]!=remote[it]}else emptyList()
        fun display(v:JsonElement?)=if(v is JsonObject&&fields.isNotEmpty())fields.joinToString(" · "){show(v[it])}else show(v)
        changes+=TravelDifference(key,label,display(base),display(local),display(remote),conflict,take,fields.singleOrNull(),deletion=deletion,protected=key in protected)
        return take
    }
    private fun merge(key:String,label:String,b:JsonObject?,l:JsonObject?,r:JsonObject?):Pair<JsonObject?,JsonObject?> {
        if(!undo&&l!=null&&l==r){
            if(unbased.isNotEmpty())unbased.removeAll{it.startsWith("$key/")}
            return l to r
        }
        if(r==null&&!undo&&key !in removed){
            if(l!=null&&b!=null)changes+=TravelDifference(key,label,show(b),show(l),"—",false,false,omitted=true)
            return l to b
        }
        if(l==null||r==null||key.startsWith("route/"))return if(accept(key,label,b,l,r))r to r else l to b
        // Record the common value in this comparison. A second pass with local=base would
        // turn a field decision into a whole-object decision when one side has no row.
        // Equal fields are already common, including on a first exchange. Differing
        // fields that are declined below remain explicitly unbased.
        var common:MutableMap<String,JsonElement>?=if(b==null&&!undo&&!bundleRoutes)l.toMutableMap()else null
        val result=l.toMutableMap()
        val fields=if(undo)r.keys else r.keys.filter{r[it]!=l[it]}
        val sets=fields.map{field->groups.find{field in it}?:setOf(field)}.distinct()
        for(set in sets){
            fun subset(v:JsonObject?)=v?.let{JsonObject(it.filterKeys{f->f in set})}
            val decision="$key/${set.first()}"
            val old=if(decision in unbased)null else subset(b)
            val here=subset(l)
            val next=subset(r)!!
            if(accept(decision,label,old,here,next)){
                result.putAll(next)
                unbased.remove(decision)
                if(common==null)common=(b?:l).toMutableMap()
                common.putAll(next)
            }else if(old==null&&!undo){
                // A typed row needs values even for declined fields. Never compare those
                // local placeholders as if both sides had agreed on them.
                unbased+=decision
            }
        }
        return JsonObject(result) to (common?.let(::JsonObject)?:b)
    }
    private inline fun <reified T> rows(kind:String,b:List<T>,l:List<T>,r:List<T>,id:(T)->String,label:(T)->String,common:MutableList<T>?=null):List<T>{
        val base=b.associateBy(id);val local=l.associateBy(id);val remote=r.associateBy(id)
        return (local.keys+remote.keys+base.keys).mapNotNull{k->
            val v=local[k]?:remote[k]?:base.getValue(k)
            val before=base[k]?.let{encoded(it).jsonObject}
            val now=local[k]?.let{encoded(it).jsonObject}
            val after=remote[k]?.let{encoded(it).jsonObject}
            val (result,accepted)=merge("$kind/$k",label(v),before,now,after)
            if(!undo&&!bundleRoutes&&common!=null&&accepted!=null)common+=commandJson.decodeFromJsonElement<T>(accepted)
            result?.let{commandJson.decodeFromJsonElement<T>(it)}
        }
    }
    private fun order(date:String,b:List<String>,l:List<String>,r:List<String>,ids:List<String>,accepted:Boolean?=null):List<String>{
        val shared=b.filter{it in r&&it in l&&it in ids}
        val moved=r.filter{it in shared}
        val use=accepted?:if(shared!=moved)accept("sequence/$date",date,encoded(shared),encoded(l.filter{it in shared}),encoded(moved))else false
        val order=l.filter{it in ids}.toMutableList()
        if(use){
            val iter=moved.iterator()
            for(i in order.indices)if(order[i] in shared)order[i]=iter.next()
        }
        for((i,key) in r.withIndex())if(key in ids&&key !in order){
            val right=r.drop(i+1).firstOrNull{it in order}
            order.add(if(right==null)order.size else order.indexOf(right),key)
        }
        return order+(ids-order.toSet())
    }
    fun run(base:TravelWork,local:TravelWork,remote:TravelWork):WorkMerge{
        val (b,bp)=base;val (l,lp)=local;val (r,rp)=remote
        for(n in b.nodes+l.nodes+r.nodes){
            names[n.id]=n.title
            n.place?.let{names.putIfAbsent(it,n.title)}
            n.revision?.let{names.putIfAbsent(it,n.title)}
        }
        val track=!undo&&!bundleRoutes
        fun <T> shared()=mutableListOf<T>()
        val commonDays=shared<DayPlan>()
        val commonNodes=shared<Stop>()
        val commonOrders=shared<Order>()
        val commonMoves=shared<Move>()
        val commonCosts=shared<Cost>()
        val commonTickets=shared<Ticket>()
        val commonItems=shared<CheckItem>()
        val commonRules=bp.rules.toMutableMap()
        val days=rows("day",b.days,l.days,r.days,{it.date},{it.date},commonDays).sortedBy{it.date}
        val orders=rows("order",b.orders,l.orders,r.orders,{it.id},{it.title},commonOrders)
        // New children derive their eligibility from the chosen parent. Undo checks the whole graph.
        val rejected=mutableSetOf<String>()
        if(!undo)for(o in r.orders)if(orders.none{it.id==o.id}){
            rejected+=o.id
            rejected+=o.segments.map{it.id}
        }
        val nodes=rows("node",b.nodes,l.nodes,r.nodes.filterNot{it.order in rejected},{it.id},{it.date+" · "+it.title},commonNodes)
        if(!undo)rejected+=r.nodes.map{it.id}-nodes.map{it.id}.toSet()
        val sorted=nodes.groupBy{it.date}.toSortedMap().flatMap{(date,list)->
            val ids=list.associateBy{it.id}
            fun keys(p:Itinerary)=p.stops(date).map{it.id}
            order(date,keys(b),keys(l),keys(r),ids.keys.toList()).map(ids::getValue)
        }
        val tickets=rows("ticket",b.tickets,l.tickets,r.tickets.filterNot{t->t.order in rejected||t.segments.any{it in rejected}},{it.id},{it.name},commonTickets)
        val items=rows("check",bp.items,lp.items,rp.items.filterNot{it.order in rejected},{it.id},{it.title},commonItems)
        if(!undo){
            rejected+=r.tickets.map{it.id}-tickets.map{it.id}.toSet()
            rejected+=rp.items.map{it.id}-items.map{it.id}.toSet()
        }
        val eligible=r.moves.filterNot{it.order in rejected||it.from in rejected||it.to in rejected}
        // A replacement route and its estimate form a single choice, including a missing new fare.
        val bundle=if(bundleRoutes)eligible.filter{m->m.active&&b.moves.none{it==m}}.map{it.id}.toSet()else emptySet()
        fun Itinerary.offers()=moves.filter{it.id in bundle}.map{m->RouteOffer(m,costs.find{it.target==m.id})}
        val offers=rows("route",b.offers(),l.offers(),r.offers(),{it.move.id},{v->
            val m=v.move
            val names=(r.nodes+l.nodes).associate{it.id to it.title}
            m.summary.ifBlank{listOfNotNull(names[m.from],names[m.to]).joinToString(" → ")}
        })
        fun ordinary(moves:List<Move>)=moves.filterNot{it.id in bundle}
        val moves=rows("move",ordinary(b.moves),ordinary(l.moves),ordinary(eligible),{it.id},{it.summary.ifBlank{it.mode}},commonMoves)+offers.map{it.move}
        if(!undo)rejected+=r.moves.map{it.id}-moves.map{it.id}.toSet()
        fun Itinerary.unbundled()=costs.filterNot{it.target in bundle}
        val retained=nodes.filter{"node/"+it.id in removed}.map{it.id}.toSet()
        val retainedPrices=l.costs.filter{it.target in retained&&"cost/"+it.id in removed}
        val costs=rows("cost",b.unbundled(),l.unbundled(),r.unbundled().filterNot{it.target in rejected}+retainedPrices,
            {it.id},{it.title},commonCosts)+offers.mapNotNull{it.price}
        val rules=lp.rules.toMutableMap()
        for(k in bp.rules.keys+rp.rules.keys)if((undo||k in rp.rules&&k.split('/').none{it in rejected})&&accept("rule/$k",k,
            bp.rules[k]?.let{encoded(it)},lp.rules[k]?.let{encoded(it)},rp.rules[k]?.let{encoded(it)})){
            if(k in rp.rules){
                rules[k]=rp.rules.getValue(k)
                commonRules[k]=rp.rules.getValue(k)
            }else rules.remove(k)
        }
        val result=TravelWork(l.copy(days=days,nodes=sorted,moves=moves,costs=costs,orders=orders,tickets=tickets),
            lp.copy(items=items,rules=rules))
        if(!track)return WorkMerge(result,changes)
        val ordered=commonNodes.groupBy{it.date}.toSortedMap().flatMap{(date,list)->
            val keyed=list.associateBy{it.id}
            val prev=b.stops(date).map{it.id}
            val adopted=changes.any{it.key=="sequence/$date"&&it.take}
            order(date,prev,prev,r.stops(date).map{it.id},keyed.keys.toList(),adopted).map(keyed::getValue)
        }
        val common=TravelWork(b.copy(days=commonDays,nodes=ordered,moves=commonMoves,costs=commonCosts,
            orders=commonOrders,tickets=commonTickets),bp.copy(items=commonItems,rules=commonRules))
        return WorkMerge(result,changes,common,unbased)
    }
}

internal fun Itinerary.rekey(people:Map<String,String>,place:Map<String,String>,rev:Map<String,String>,
    files:Map<String,String>,category:Map<String,String>,cities:Map<String,String>,baseCurrency:String):Itinerary{
    fun site(id:String?)=id?.let{if(it.isEmpty())"" else place[it]}
    fun stop(n:Stop)=n.copy(place=site(n.place),exitPlace=site(n.exitPlace),revision=n.revision?.let(rev::getValue),
        photos=n.photos.mapNotNull(files::get),area=cities[n.area].orEmpty())
    val anchors=nodes.filter{it.system&&it.order==null&&it.place!=null}.associate{it.id to "anchor:${it.date}:${it.side}:${site(it.place)}"}
    return copy(base=baseCurrency,days=days.map{it.copy(origin=site(it.origin),destination=site(it.destination),city=cities[it.city])},
        nodes=nodes.map{stop(it).copy(id=anchors[it.id]?:it.id)},
        moves=moves.map{it.copy(origin=site(it.origin),destination=site(it.destination),from=anchors[it.from]?:it.from,to=anchors[it.to]?:it.to)},
        orders=orders.map{o->o.copy(place=site(o.place),revision=o.revision?.let(rev::getValue),
            people=o.people.map(people::getValue),original=o.original?.let(::stop),assets=o.assets.mapNotNull(files::get),
            segments=o.segments.map{s->s.copy(origin=site(s.origin),destination=site(s.destination),
                originRev=s.originRev?.let(rev::getValue),destinationRev=s.destinationRev?.let(rev::getValue),
                seats=s.seats.mapKeys{people.getValue(it.key)})})},
        tickets=tickets.map{t->t.copy(people=t.people.map(people::getValue),
            proofs=t.proofs.mapNotNull{q->files[q.asset]?.let{q.copy(asset=it,member=q.member?.let(people::getValue))}},
            uses=t.uses.map{it.copy(member=people.getValue(it.member))})},
        costs=costs.map{c->c.copy(category=category[c.category],quote=c.quote.copy(rate=c.quote.rate?.takeIf{it.base==baseCurrency},
            portions=c.quote.portions.map{v->v.copy(payer=v.payer?.let(people::getValue),shares=v.shares.mapKeys{people.getValue(it.key)})}))})
}

/** Validate the selected graph too. A valid source can still lose a dependency when the user
 * keeps one local object and accepts a different remote object. Never write half a reservation. */
internal fun TravelWork.checkGraph(){
    val p=plan
    val orders=p.orders.associateBy{it.id}
    val segments=p.orders.flatMap{it.segments}.associateBy{it.id}
    val nodes=p.nodes.associateBy{it.id}
    val targets=orders.keys+segments.keys+nodes.keys+p.moves.map{it.id}+p.tickets.map{it.id}
    val missing="选定项目缺少关联，请一并核对 / 選択した項目の関連先も確認してください"
    require(p.nodes.all{n->(n.order==null||n.order in orders)&&(n.segment==null||orders[n.order]?.segments?.any{it.id==n.segment}==true)}){missing}
    require(p.tickets.all{t->(t.order==null||t.order in orders)&&t.segments.all{it in segments}}){missing}
    require(p.moves.all{m->(m.order==null||m.order in orders)&&(!m.active||nodes[m.from]?.let{a->nodes[m.to]?.let{b->
        a.date==b.date&&m.date==a.date&&a to b in p.stops(a.date).pairs()&&m.matches(a,b)
    }}==true)}){missing}
    require(prep.items.all{it.order==null||it.order in orders}){missing}
    require(p.costs.all{it.cancelled||it.target in targets||it.target.startsWith("manual:")||it.target.startsWith("fee:")}){missing}
    p.validatePlan();prep.validate()
}
