package com.yohaku.expensetracker.data.travel

import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.ActivityEntity
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.first

@Serializable internal data class ImportSettings(val name:String,val budget:Long?,val basis:String,val mode:String,
    val start:String?,val stay:Int?,val walk:Int?,val walking:String){
    fun trip(t:Trip)=t.copy(budgetBasis=basis,defaultMode=mode,startTime=start,stayMinutes=stay,walkLimit=walk,walkPreference=walking)
    fun activity(a:ActivityEntity)=a.copy(name=name,budgetMinor=budget)
}
internal fun Trip.metadata(a:ActivityEntity)=ImportSettings(a.name,a.budgetMinor,budgetBasis,defaultMode,startTime,stayMinutes,walkLimit,walkPreference)

internal data class MergeScope(val places:Set<String>,val favorites:Set<String>,val files:Set<String>,
    val versions:Set<String>,val prior:ImportSettings,val next:ImportSettings,val pending:Set<String>,val knownVersions:Map<String,String>)

internal fun Itinerary.requiredPlaces()=buildSet{
    days.forEach{addAll(listOfNotNull(it.origin,it.destination))}
    (nodes+orders.mapNotNull{it.original}).forEach{addAll(listOfNotNull(it.place,it.exitPlace))}
    orders.forEach{o->o.place?.let{add(it)};o.segments.forEach{addAll(listOfNotNull(it.origin,it.destination))}}
}
internal fun Itinerary.requiredFiles()=(orders.flatMap{it.assets}+nodes.flatMap{it.photos}+tickets.flatMap{it.proofs.map{p->p.asset}}).toSet()

/** A declined original must disappear from every reference, including historical editions. */
internal fun Itinerary.withoutFiles(rejected:Set<String>):Itinerary{
    if(rejected.isEmpty())return this
    fun clean(n:Stop)=n.copy(photos=n.photos-rejected)
    return copy(nodes=nodes.map(::clean),orders=orders.map{o->o.copy(assets=o.assets-rejected,original=o.original?.let(::clean))},
        tickets=tickets.map{it.copy(proofs=it.proofs.filterNot{q->q.asset in rejected})})
}

internal fun Itinerary.inWindow(local:Itinerary):Itinerary{
    val allowed=local.days.map{it.date}.toSet()
    val moved=nodes.filter{it.date.isNotEmpty()&&it.date !in allowed&&it.order==null&&!it.system}.map{it.id}.toSet()
    val adjusted=copy(days=days.filter{it.date in allowed},nodes=nodes.mapNotNull{n->
        when{
            n.id in moved->n.copy(date="",start=null,end=null,earliest=null,deadline=null,side=null,mode="ORDER")
            n.system&&n.date !in allowed->null
            else->n
        }
    })
    return adjusted.reconcile()
}

internal suspend fun TravelRepository.scopeFor(
    source:TripPackage, options:ImportOptions, target:Trip, plan:Itinerary, ids:IdMap, mapped:Map<TripEdition,Itinerary>,
    previous:ImportedBatch?, differences:MutableList<TravelDifference>, returned:Boolean,proposal:Boolean=false
):MergeScope{
    val (b,a)=target
    val h=source.header
    val alt=options.mode==ImportMode.ALTERNATIVE
    val activity=ledger.dao.activity(b,a)!!
    val prior=target.metadata(activity)
    var next=prior
    fun choose(key:String,label:String,local:String,remote:String,default:Boolean=true,required:Boolean=false):Boolean{
        val take=required||(options.choices[key]?:default)
        differences+=TravelDifference(key,label,"—",local,remote,false,take,required=required)
        return take
    }
    if(!alt&&!returned&&!proposal){
        val currency=ledger.dao.book(b)!!.currency
        if(prior.name!=h.name&&choose("header/name","旅行名称 / 旅の名前",prior.name,h.name,false))next=next.copy(name=h.name)
        if(prior.budget!=h.budgetMinor||currency!=h.currency&&h.budgetMinor!=null){
            if(choose("header/budget","预算 / 予算",prior.budget?.let{TravelPrice(it,currency).display()}?:"—",
                h.budgetMinor?.let{TravelPrice(it,h.currency).display()}?:"—",false)){
                next=next.copy(budget=h.budgetMinor?.let{if(currency==h.currency)it else{
                    require(options.rate.toBigDecimalOrNull()?.signum()==1){"请填写预算换算汇率 / 予算のレートを入力してください"}
                    RateQuote(currency,options.rate,target.reviewedStart).convert(TravelPrice(it,h.currency))
                }})
            }
        }
        val fresh=next.copy(basis=h.budgetBasis,mode=h.mode,start=h.startTime,stay=h.stay,walk=h.walk,walking=h.walking)
        fun ImportSettings.display()=listOfNotNull(basis,mode,start,stay?.toString(),walk?.toString(),walking).joinToString(" · ")
        if(next!=fresh&&choose("header/preferences","旅行设置 / 旅の設定",next.display(),fresh.display(),false))next=fresh
        if(h.startDate!=target.reviewedStart||h.endDate!=target.reviewedEnd||h.defaultZone!=target.defaultZone){
            differences+=TravelDifference("header/range","保留旅期与时区，超出日期移到待安排 / 期間・時間帯を保持。期間外は未定へ","",
                target.reviewedStart+" — "+target.reviewedEnd+" "+target.defaultZone,h.startDate+" — "+h.endDate+" "+h.defaultZone,false,false,omitted=true)
        }
    }
    val versions=mutableSetOf<String>()
    val known=previous?.editionsBySource.orEmpty().toMutableMap()
    if(!alt&&!returned)for((edition,value) in mapped)if(edition.uid!=options.version&&known[edition.uid]!=edition.part){
        val name=edition.name.ifBlank{edition.reason}
        if(value.days.any{it.date !in target.reviewedStart..target.reviewedEnd}){
            differences+=TravelDifference("version/"+edition.uid,name,"","—","超出旅期，请单独恢复 / 期間外のため別の旅に復元",false,false,omitted=true)
        }else if(choose("version/"+edition.uid,"方案 / プラン · "+name,"—",value.nodes.size.toString())){
            versions+=edition.uid
            known[edition.uid]=edition.part
        }
    }
    val selected=listOf(plan)+mapped.filterKeys{it.uid in versions}.values
    val placeNeeds=selected.flatMap{it.requiredPlaces()}.toMutableSet()
    val fileNeeds=selected.flatMap{it.requiredFiles()}.toSet()
    val files=mutableSetOf<String>()
    val installed=places.assets(b,a).first().map{it.id}.toSet()
    if(!returned)for(file in source.assets){
        val id=ids.files[file.uid]?:continue
        if(id in installed||(alt||proposal)&&id !in fileNeeds)continue
        if(choose("asset/"+file.uid,"原件 / 原本 · "+file.name,"—",file.mime)){
            files+=file.uid
            file.place?.let{ids.places[it]?.let(placeNeeds::add)}
        }
    }
    val locations=mutableSetOf<String>()
    val favorites=mutableSetOf<String>()
    val localFavorites=places.favorites(b,a).first()
    if(!returned)for((key,rows) in h.places.groupBy{it.uid}){
        val id=ids.places.getValue(key)
        val name=rows.first().values().name
        val exists=places.get(b,id)!=null
        val required=id in placeNeeds
        if(alt&&!required)continue
        val pinned=if(exists)places.revisions(b,id).first().map{it.id}.toSet()else emptySet()
        if(rows.any{ids.revisions[it.version] !in pinned}){
            if(choose("place/$key","地点 / 場所 · $name","—",rows.size.toString(),!alt,required))locations+=key
        }
        val root=places.canonical(b,id)
        if(!alt&&rows.any{it.favorite!=null}&&localFavorites.none{it.placeId==root}&&(exists||key in locations)&&
            choose("favorite/$key","收藏 / お気に入り · $name","—",name))favorites+=key
    }
    val pending=differences.filter{!it.omitted&&!it.take}.map{it.key}.toSet()
    return MergeScope(locations,favorites,files,versions,prior,next,pending,known)
}
