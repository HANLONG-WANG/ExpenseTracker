package com.yohaku.expensetracker.data.travel.share

import android.content.Context
import androidx.room.withTransaction
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.*
import java.net.URLEncoder

enum class Chapter(val zh:String,val ja:String){
    COVER("封面","表紙"),CITY("日期与城市","日付・都市"),TIMES("每日行程","日程"),ROUTE("路线示意","経路の概略"),
    PLACE("地点与地址","場所・住所"),MAP("地图链接","地図リンク"),RIDE("交通","交通"),STAY("住宿与预订","宿泊と予約"),
    SKY("天气与日照","天気と日照"),CHECK("清单","持ち物・タスク"),NOTES("私人备注","個人メモ"),
    REFERENCE("预约编号","予約番号"),PROOF("票据","チケット"),PHOTO("旅行照片","写真"),STAMPS("城市印章","都市スタンプ"),
    VISITS("到访对比","訪問との比較"),COST("费用图表","費用グラフ")
}
data class PublicationChoice(val template:String,val ja:Boolean,val days:Set<String>,val items:Set<String>,val orders:Set<String>,
    val steps:List<Chapter>,val scope:TripScope=TripScope(),val cover:String?=null,val basis:String="GROUP",
    val detail:Boolean=false,val purpose:Use=Use.PDF,val checks:Set<String> = emptySet(),val title:String="",val placeRevision:String?=null,val fares:Boolean=false,val rooms:Boolean=false,val mediaOrder:List<String> = emptyList())
internal data class Panel(val type:String,val title:String,val key:String="",val detail:String="",val url:String?=null,
    val image:File?=null,val value:Float?=null,val page:Int=0)
internal data class CoverNames(val title:String,val purpose:Use,val names:Map<String,List<String>>){
    val google get()=names.values.any{it.isNotEmpty()}
}
internal class CoverReview(val request:CoverNames):IllegalArgumentException("请确认封面中的地点名称 / 表紙の場所名を確認してください")
internal data class Publication(val template:String,val ja:Boolean,val title:String,val stamp:String,val blocks:List<Panel>,val risks:List<String>,
    val coverNames:CoverNames?=null)

internal fun Itinerary.chosenOrders(c:PublicationChoice)=orders.filter{o->o.id in c.orders&&o.state!="CANCELLED"&&
    (o.date==null||o.date in c.days||o.stay?.nights?.any{it in c.days}==true||o.stay?.checkOut?.date in c.days||
        o.segments.any{it.depart.date in c.days||it.arrive.date in c.days})}
internal fun Itinerary.chosenStops(c:PublicationChoice)=nodes.filter{it.date in c.days&&!it.system&&it.id in c.items&&
    (it.order==null||it.order in c.orders)}
/** Membership can follow merges. A publication is limited to the exact revisions
 * of the selected stops/orders, or a directly selected standalone revision. */
internal fun Itinerary.publicationRevisions(c:PublicationChoice)=buildSet {
    c.placeRevision?.let{add(it)}
    for(n in chosenStops(c))n.revision?.let{add(it)}
    for(o in chosenOrders(c)){
        o.revision?.let{add(it)}
        for(segment in o.segments){
            if(segment.depart.date in c.days)segment.originRev?.let{add(it)}
            if(segment.arrive.date in c.days)segment.destinationRev?.let{add(it)}
        }
    }
}

internal fun Itinerary.allowedAssets(c:PublicationChoice,rows:List<Asset>,trip:String):List<Asset>{
    val chosen=chosenStops(c)
    val orders=chosenOrders(c)
    val placeIds=(chosen.mapNotNull{it.place}+orders.mapNotNull{it.place}).toSet()
    val proofs=orders.flatMap{it.assets}+tickets.filter{it.order==null||it.order in c.orders}.flatMap{it.proofs.map{p->p.asset}}
    return rows.filter{a->
        (a.date==null||a.date in c.days)&&(a.placeId==null||a.placeId in placeIds)&&
        (a.activityId==trip||a.activityId==null&&a.placeId in placeIds)&&
        ((a.kind in setOf("PHOTO","COVER")||a.activityId==null)&&a.mime.startsWith("image/")||
            a.id in proofs&&(a.mime.startsWith("image/")||a.mime=="application/pdf"))
    }
}

internal suspend fun TravelRepository.publishLocal(context:Context,t:Trip,c:PublicationChoice,folder:File,
    accepted:CoverNames?=null,googleAccepted:Boolean=false):Product=
    ledger.mediaWrites.withLock {
        val publication=db.withTransaction{publication(context,t,c)}
        publication.coverNames?.let{if(it!=accepted||it.google&&!googleAccepted)throw CoverReview(it)}
        Booklet(publication,folder).draw()
    }

internal suspend fun TravelRepository.publication(context:Context,t:Trip,c:PublicationChoice):Publication{
    require(editableTrip(t.bookId,t.activityId)==t&&c.days.isNotEmpty()&&c.steps.distinct()==c.steps&&c.purpose in setOf(Use.PDF,Use.IMAGE,Use.PUBLIC))
    val (b,a)=t
    val p=readWork(t)
    val checks=dao.preparation(b,a)?.read()?:Preparation()
    val details=details(b,a)!!
    val locations=locations(t,listOf(p),true)
    val used=p.publicationRevisions(c)
    require(c.placeRevision==null || locations.any{it.id==c.placeRevision}){"地点版本已变化 / 場所の版が変わりました"}
    val masked=c.scope.copy(fields=c.scope.fields+locations.filter{it.id !in used}.associate{it.id to emptySet<String>()})
    val view=sharing(locations,masked,c.purpose)
    val fields=view.fields
    fun tr(zh:String,ja:String)=if(c.ja)ja else zh
    fun Chapter.label()=tr(zh,ja)
    val orders=p.chosenOrders(c)
    val stops=p.chosenStops(c)
    val ids=stops.map{it.id}.toSet()
    val routes=p.moves.filter{it.active&&it.from in ids&&it.to in ids}
    val days=p.days.filter{it.date in c.days}
    val visits=dao.history(b).first().filter{it.activityId==a&&it.date in c.days&&stops.any{n->n.place==it.placeId}}
    fun name(value:String,rev:String?):String {
        val site=locations.find{it.id==rev}?:return view.checked(value)
        if(site.fields.values().values.none{it==value})return view.checked(value)
        return fields[rev]?.firstOrNull{it.value==value}?.let{if(it.origin=="GOOGLE_PLACES")"${it.value} · ${it.attribution}" else it.value}
            ?:tr("地点","場所")+" "+(locations.indexOf(site)+1)
    }
    fun stopTitle(n:Stop):String{
        val segment=n.segment?.let{id->orders.find{it.id==n.order}?.segments?.find{it.id==id}}
        if(segment==null)return name(n.title,n.revision)
        return listOfNotNull(
            if(n.kind!="ARRIVAL"&&segment.depart.date in c.days)name(segment.from,segment.originRev)else null,
            if(segment.arrive.date in c.days)name(segment.to,segment.destinationRev)else null
        ).joinToString(" → ")
    }
    val available=p.allowedAssets(c,places.assets(b,a).first()+places.assets(b,null).first(),a)
    val byId=available.associateBy{it.id}
    val images=(c.mediaOrder.filter{it in c.scope.assets}+c.scope.assets).distinct().map{requireNotNull(byId[it]){"已选照片或票据已变化 / 選択した写真・チケットが変更されました"}}
    val risks=linkedSetOf<String>()
    suspend fun media(asset:Asset):Panel{
        require(asset.authorize(c.purpose,c.scope.originalsConfirmed,c.scope.risk))
        val blob=ledger.dao.file(b,asset.fileId!!)!!
        val file=ledger.mediaFile(blob)
        require(file.length()==blob.size&&com.yohaku.expensetracker.data.backup.BackupArchive.sha256(file)==blob.checksum)
        risks+=if(asset.kind in setOf("PHOTO","COVER"))Chapter.PHOTO.label() else Chapter.PROOF.label()
        return Panel(if(asset.mime=="application/pdf")"pdf" else "photo",asset.date.orEmpty(),detail=asset.attribution.takeUnless{it=="USER"}.orEmpty(),image=file)
    }
    val blocks=mutableListOf<Panel>()
    val title=if(Chapter.COVER in c.steps)c.title else ""
    val names=linkedMapOf<String,List<String>>()
    view.reviewInput(title){name,_,credits->names[name]=credits}
    val confirmation=if(names.isEmpty())null else CoverNames(title,c.purpose,names)
    val selectedNames=fields.values.flatten().filter{it.origin=="GOOGLE_PLACES"&&
        it.path in setOf("name","localName")&&title.contains(it.value)}
    val coverCredits=(names.flatMap{(name,credits)->credits.map{"$name · $it"}}+
        selectedNames.map{it.value+" · "+it.attribution}).distinct()
    for(chapter in c.steps){
        val rows=mutableListOf<Panel>()
        fun add(title:String,key:String="",body:String="",kind:String="row"){
            if(title.isNotBlank())rows+=Panel(kind,title,key,body)
        }
        when(chapter){
            Chapter.COVER->{
                val photo=images.find{it.id==c.cover&&it.mime.startsWith("image/")}?.let{media(it)}
                blocks+=Panel("cover",title,if(Chapter.CITY in c.steps)days.joinToString("  ·  "){it.date.takeLast(5)}else "",
                    (listOfNotNull(photo?.detail)+coverCredits).filter(String::isNotBlank).joinToString("\n"),image=photo?.image)
            }
            Chapter.CITY->for(day in days){
                val city=details.cities.find{it.id==day.city}
                add(listOfNotNull(day.date,city?.name?.let(view::checked),view.checked(day.title).ifBlank{null}).joinToString("   "),"D"+(p.days.indexOf(day)+1))
            }
            Chapter.TIMES->for(d in days){
                val list=p.times(d.date).rows.filter{it.stop.id in ids}
                if(list.isEmpty())continue
                if(Chapter.CITY in c.steps)add(d.date,kind="sub")
                else if(days.size>1)add("D"+(p.days.indexOf(d)+1),kind="sub")
                for(r in list){
                    val duration=r.stop.minutes?.takeIf{r.stop.end?.date?.let(c.days::contains)!=false}
                    add(stopTitle(r.stop),r.begin?.clockAt(r.zone)?:"—",duration?.let{"$it min"}.orEmpty())
                }
            }
            Chapter.ROUTE->for(d in days){
                val path=stops.filter{it.date==d.date}
                if(path.isEmpty())continue
                add(d.date,kind="sub")
                path.forEachIndexed{i,n->add(stopTitle(n),"${i+1}",kind="route")}
            }
            Chapter.PLACE,Chapter.MAP->for(rev in (stops.mapNotNull{it.revision}+orders.mapNotNull{it.revision}+listOfNotNull(c.placeRevision)).distinct()){
                val entries=fields[rev].orEmpty().sortedBy{if(it.path=="name")0 else 1}
                if(entries.isEmpty())continue
                if(entries.any{it.sensitive})risks+=Chapter.PLACE.label()
                val attribution=entries.map{it.attribution}.distinct().filterNot{it=="USER"}.joinToString(" · ")
                if(chapter==Chapter.PLACE){
                    add(entries.first().displayValue(),body=(entries.drop(1).map{it.displayValue()}+attribution).filter{it.isNotBlank()}.joinToString("\n"))
                }else{
                    val text=listOf("coordinates","address","name").firstNotNullOfOrNull{key->entries.find{it.path==key}?.displayValue()}?:continue
                    val url="https://www.google.com/maps/search/?api=1&query="+URLEncoder.encode(text,"UTF-8")
                    val label=entries.find{it.path=="name"||it.path=="localName"}?.value?:text
                    rows+=Panel("link",label,detail=listOf("Google Maps ↗",attribution).filter{it.isNotBlank()&&it!="Google Maps"}.joinToString(" · "),url=url)
                }
            }
            Chapter.RIDE->{
                for(day in days){
                    val date=day.date
                    val legs=routes.filter{m->stops.any{it.id==m.from&&it.date==date}}
                    val rides=orders.flatMap{it.segments}.filter{s->
                        (if(s.depart.date in c.days)s.depart.date else s.arrive.date)==date
                    }.sortedBy{it.depart.instant}
                    if(legs.isEmpty()&&rides.isEmpty())continue
                    add(date,kind="sub")
                    fun clock(stamp:Stamp?):String?=stamp?.takeIf{it.date in c.days}?.let{
                        if(it.date==date)it.time else it.date+" "+it.time
                    }
                    for(m in legs){
                        val fare=if(c.fares)m.fares[m.selected]?.display()else null
                        if(fare!=null)risks+=Chapter.COST.label()
                        val mode=when(m.mode){
                            "WALK"->tr("步行","徒歩");"BUS"->tr("巴士","バス");"TRAIN"->tr("列车","列車")
                            "SHIP"->tr("轮船","船");"BIKE"->tr("骑行","自転車");"TAXI"->tr("出租车","タクシー")
                            "CAR","DRIVE"->tr("驾车","車");"FLIGHT"->tr("航班","飛行機");else->tr("公共交通","公共交通")
                        }
                        val endpoints=listOf(m.from,m.to).map{id->stops.single{it.id==id}.let(::stopTitle)}
                        add(endpoints.joinToString(" → "),clock(m.departure).orEmpty(),
                            listOfNotNull(mode,clock(m.arrival),m.ride?.takeIf{m.arrival?.date?.let(c.days::contains)!=false&&m.departure?.date?.let(c.days::contains)!=false}?.let{"$it min"},fare).joinToString(" · "))
                    }
                    for(s in rides){
                        val endpoints=listOfNotNull(
                            if(s.depart.date in c.days)name(s.from,s.originRev)else null,
                            if(s.arrive.date in c.days)name(s.to,s.destinationRev)else null)
                        val details=listOfNotNull(s.operator,s.details["train"],s.details["flight"]).filter{it.isNotBlank()}.map(view::checked)
                        val time=clock(s.depart)
                        add(endpoints.joinToString(" → "),time?:clock(s.arrive).orEmpty(),
                            (listOfNotNull(if(time!=null)clock(s.arrive)else null)+details).joinToString(" · "),"ticket")
                    }
                }
            }
            Chapter.STAY->for(o in orders.filter{it.segments.isEmpty()}){
                val times=listOfNotNull(o.stay?.checkIn,o.stay?.checkOut,o.start,o.end).filter{it.date in c.days}
                val room=o.stay?.room?.takeIf{it.isNotBlank()&&c.rooms}?.let(view::checked)
                if(room!=null)risks+=chapter.label()
                add(name(o.title,o.revision),body=listOfNotNull(times.joinToString("  →  "){it.date+"  "+it.time},room).joinToString("  ·  "),kind="ticket")
            }
            Chapter.CHECK->checks.items.filter{it.id in c.checks&&(it.order==null||it.order in c.orders)}.forEach{
                add(view.checked(it.title),if(it.done)"✓"else "○",view.checked(it.group)+"   "+it.packed+"/"+it.quantity)
            }
            Chapter.NOTES->{
                for(d in days)if(d.date in c.scope.notes)add(view.checked(d.note))
                for(n in stops)if(n.id in c.scope.notes)add(view.checked(n.note))
                for(o in orders)if(o.id in c.scope.notes)add(view.checked(o.note))
            }
            Chapter.REFERENCE->for(o in orders)if(o.id in c.scope.references&&o.reference.isNotBlank())add(name(o.title,o.revision),body=view.checked(o.reference))
            Chapter.PROOF,Chapter.PHOTO->for(asset in images){
                if((asset.kind in setOf("PHOTO","COVER")||asset.activityId==null)==(chapter==Chapter.PHOTO))rows+=media(asset)
            }
            Chapter.STAMPS->details.cities.filter{city->visits.any{it.cityId==city.id}}.forEach{add(view.checked(it.name),kind="stamp")}
            Chapter.VISITS->for(n in stops)add(stopTitle(n),body=when{
                p.facts.any{it.node==n.id}->tr("已到访","訪問済み")
                n.skipped->tr("已跳过","スキップ")
                else->tr("计划","予定")
            })
            Chapter.SKY->for(d in days){
                val city=details.cities.find{it.id==d.city}?:details.cities.singleOrNull()?:continue
                val uses=city.coordUses.split(',')
                if(city.latE7==null||"SHARE" !in uses||"SUN" !in uses||city.coordSource?.contains("Google",true)==true)continue
                val point=GeoPoint(city.latE7/1e7,city.lngE7!!/1e7)
                val zone=ZoneId.of(city.zoneId)
                val sun=daylight(point,LocalDate.parse(d.date),zone)
                val key=listOf(b,d.date,city.id,city.coordVersion,city.rev,null,zone).joinToString("/")
                val forecast=ForecastCache(context,"$key/$uses/$point").read()?.takeIf{it.expires>ledger.clock.instant()}
                add(view.checked(city.name)+" · "+d.date,body=listOfNotNull(sun.rise?.let{"↑ "+it.toLocalTime().toString().take(5)},
                    sun.set?.let{"↓ "+it.toLocalTime().toString().take(5)},city.attribution,
                    forecast?.let{"${it.low} – ${it.high} °C  ·  Open-Meteo (CC BY 4.0)"}).joinToString("   "))
            }
            Chapter.COST->{
                val s=ledger.snapshot(ledger.dao.book(b)!!).first()
                val data=db.accountsFor(t)
                val all=days.size==p.days.size&&stops.size==p.nodes.count{!it.system}&&orders.size==p.orders.count{it.state!="CANCELLED"}
                val targets=ids+routes.map{it.id}+orders.flatMap{listOf(it.id)+it.segments.map{seg->seg.id}}
                val costs=p.costs.filter{it.target in targets}.map{it.id}
                val totals=s.travelTotals(t,p,data,details.members,c.basis)
                val amounts=days.associate{day->day.date to s.travelTotals(t,p,data,details.members,c.basis,day.date).points.filter{all||it.costId in costs}.sumOf{it.base}}
                fun money(amount:Long)=com.yohaku.expensetracker.domain.model.Money(com.yohaku.expensetracker.domain.model.Currency.valueOf(p.base),amount).display()
                val basis=when(c.basis){"PAID"->tr("本人实付","自分の支払い");"MINE"->tr("本人承担","自分の負担");else->tr("全团","全員")}
                add(basis+"   "+money(if(all)totals.total else amounts.values.sum()),body=if(totals.complete)"" else tr("部分金额待核","一部未確認"))
                val max=amounts.values.maxOrNull()?.coerceAtLeast(1)?:1
                if(c.detail)amounts.forEach{(day,v)->rows+=Panel("bar",money(v),day.takeLast(5),value=(v.toFloat()/max).coerceIn(0f,1f))}
            }
        }
        if(rows.isNotEmpty()){
            if(chapter in listOf(Chapter.COST,Chapter.NOTES,Chapter.REFERENCE,Chapter.PROOF,Chapter.CHECK))risks+=chapter.label()
            blocks+=Panel("section",chapter.label())
            blocks+=rows
        }
    }
    require(blocks.isNotEmpty()){"请选择有内容的章节 / 内容のある章を選択してください"}
    if(coverCredits.isNotEmpty()||images.any{it.origin=="GOOGLE_PLACES"}||fields.values.flatten().any{it.origin=="GOOGLE_PLACES"})risks+="Google Maps"
    val missing=stops.count{view.absent(it.revision)}
    if(missing>0)risks+=tr("$missing 个站点未带名称","名称なしの予定 $missing 件")
    return Publication(c.template,c.ja,title,LocalDate.now(ledger.clock).toString()+"   /   R"+t.planRev,blocks,risks.toList(),confirmation)
}
