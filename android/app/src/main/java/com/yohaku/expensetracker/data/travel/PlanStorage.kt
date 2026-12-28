package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.*
import kotlinx.serialization.json.Json
import java.security.MessageDigest

internal const val CURRENT="work"
internal const val UNDO="undo"
internal const val AFTER="after"
internal val planJson=Json { encodeDefaults=true;ignoreUnknownKeys=true }
private fun digest(payload:String)=MessageDigest.getInstance("SHA-256").digest(payload.toByteArray()).toHexString()

internal class PlanWriter(val trip:Trip,val edition:String) {
    val contents=mutableMapOf<String,PlanContent>()
    val parts=mutableListOf<PlanPart>()
    val refs=linkedSetOf<PlanRef>()
    private val b=trip.bookId
    private val a=trip.activityId
    private inline fun <reified T> part(kind:String,id:String,value:T,date:String?=null) {
        val payload=planJson.encodeToString(value)
        val hash=digest(payload)
        contents[hash]=PlanContent(b,a,hash,payload)
        parts+=PlanPart(b,a,edition,kind,id,date,parts.size*1024L,hash)
    }
    fun write(p:Itinerary) {
        val live=edition==CURRENT
        val branch=live || edition.startsWith("alt:")
        fun ref(owner:String,kind:String,id:String,label:String)=PlanRef(b,a,edition,owner,kind,id,label)
        fun place(owner:String,id:String?,rev:String?,label:String){
            if(id!=null)refs+=ref(owner,"PLACE",requireNotNull(rev),label).copy(placeId=id,revisionId=rev)
        }
        fun member(owner:String,id:String,label:String){
            if(branch)refs+=ref(owner,"MEMBER",id,label).copy(memberId=id)
        }
        fun asset(owner:String,id:String,label:String){ refs+=ref(owner,"ASSET",id,label).copy(assetId=id) }
        part("settings","root",Itinerary(selected=p.selected,basis=p.basis,walkLimit=p.walkLimit,defaultStart=p.defaultStart,base=p.base,window=p.window,branchDays=p.branchDays))
        p.days.forEach{part("day",it.date,it,it.date)}
        p.nodes.forEach{n->
            part("node",n.id,n,n.date)
            place(n.id,n.place,n.revision,n.title)
            n.photos.forEach{id->refs+=ref(n.id,"PHOTO",id,n.title).copy(assetId=id)}
        }
        p.moves.forEach{part("leg",it.id,it,it.date)}
        p.costs.forEach{c->
            part("cost",c.id,c)
            if((branch || edition==UNDO) && c.category!=null)refs+=ref(c.id,"CATEGORY",c.category,c.title).copy(categoryId=c.category)
            for(portion in c.quote.portions){
                (portion.shares.keys+listOfNotNull(portion.payer)).forEach{member(c.id,it,c.title)}
            }
        }
        fun hold(o:Order) {
            o.assets.forEach{asset(o.id,it,o.title)}
            o.people.forEach{member(o.id,it,o.title)}
            place(o.id,o.place,o.revision,o.title)
            o.original?.let{n->
                place(o.id,n.place,n.revision,n.title)
                n.photos.forEach{id->refs+=ref(o.id,"PHOTO",id,n.title).copy(assetId=id)}
            }
            for(s in o.segments){
                place(s.id,s.origin,s.originRev,o.title)
                place(s.id,s.destination,s.destinationRev,o.title)
                s.seats.keys.forEach{member(s.id,it,o.title)}
            }
        }
        p.orders.forEach{part("booking",it.id,it,it.date);hold(it)}
        p.tickets.forEach{t->
            part("ticket",t.id,t)
            t.proofs.forEach{asset(t.id,it.asset,t.name)}
            (t.people+t.proofs.mapNotNull{it.member}+t.uses.map{it.member}).forEach{member(t.id,it,t.name)}
            if(live && t.account!=null)refs+=ref(t.id,"IC",t.account,t.name).copy(accountId=t.account)
        }
        if(live){
            p.facts.forEach{part("actual",it.node,it)}
            p.history.forEachIndexed{i,h->part("change",i.toString(),h);hold(h.order)}
        }
    }
    suspend fun store(dao:PlanDao,old:List<StoredPart> = emptyList(),oldRefs:List<PlanRef> = emptyList()){
        val before=old.map{it.part}.toSet()
        val hashes=before.map{it.hash}.toSet()
        dao.content(contents.filterKeys{it !in hashes}.values.toList())
        val keys=parts.map{it.kind to it.id}.toSet()
        dao.remove(before.filter{(it.kind to it.id) !in keys})
        dao.save(parts.filterNot{it in before})
        val distinct=refs.distinctBy{Triple(it.owner,it.relation,it.target)}.toSet()
        dao.unlink(oldRefs.filter{it !in distinct})
        dao.link((distinct-oldRefs.toSet()).toList())
    }
}

internal fun List<StoredPart>.decode(checkHashes:Boolean=false):Itinerary {
    if(checkHashes)forEach{require(digest(it.payload)==it.part.hash)}
    val chunks=groupBy{it.part.kind}
    val meta=chunks["settings"]?.single()?.let{planJson.decodeFromString<Itinerary>(it.payload)}?:Itinerary()
    return meta.copy(days=chunks["day"].orEmpty().map{planJson.decodeFromString(it.payload)},
        nodes=chunks["node"].orEmpty().map{planJson.decodeFromString(it.payload)},
        moves=chunks["leg"].orEmpty().map{planJson.decodeFromString(it.payload)},
        costs=chunks["cost"].orEmpty().map{planJson.decodeFromString(it.payload)},
        orders=chunks["booking"].orEmpty().map{planJson.decodeFromString(it.payload)},
        tickets=chunks["ticket"].orEmpty().map{planJson.decodeFromString(it.payload)},
        facts=chunks["actual"].orEmpty().map{planJson.decodeFromString(it.payload)},
        history=chunks["change"].orEmpty().map{planJson.decodeFromString(it.payload)})
}
