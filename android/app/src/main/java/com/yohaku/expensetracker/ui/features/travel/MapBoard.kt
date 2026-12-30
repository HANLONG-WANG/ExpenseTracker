package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import com.yohaku.expensetracker.data.travel.usage.*
import com.yohaku.expensetracker.data.travel.transit.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import kotlin.math.roundToInt
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.yohaku.expensetracker.platform.ForegroundLocation

internal class MapSelection {
    val view=Viewport()
    var dates by mutableStateOf<Set<String>>(emptySet())
    var layers by mutableStateOf(setOf("plan","line","hotel","station","free","visit"))
    var group by mutableStateOf("")
    var panel by mutableStateOf("plan")
    var fraction by mutableFloatStateOf(.42f)
    var region:VisibleBounds?=null
    var near by mutableStateOf<GeoPoint?>(null)
    var nearRevision:String?=null
    var manualPin=false
    var pin by mutableStateOf<GeoPoint?>(null)
    var searchAfter by mutableStateOf<String?>(null)
    var picked by mutableStateOf<String?>(null)
    var compact by mutableStateOf(false)
    companion object {
        val saver=listSaver<MapSelection,Any>(save={
            listOf(ArrayList(it.dates),ArrayList(it.layers),it.group,it.panel,it.fraction,it.picked.orEmpty(),it.compact)
        },restore={v->MapSelection().apply{
            dates=(v[0] as List<*>).filterIsInstance<String>().toSet()
            layers=(v[1] as List<*>).filterIsInstance<String>().toSet()
            group=v[2] as String;panel=v[3] as String;fraction=v[4] as Float
            picked=(v[5] as String).ifEmpty{null};compact=v[6] as Boolean
        }})
    }
}

@Composable internal fun Locate(vm:AppViewModel,modifier:Modifier=Modifier,done:(GeoPoint,Int)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var message by remember{mutableStateOf("")}
    val denied=word("未获定位，可选其他中心","位置情報なし・別の中心を選択")
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){r->
        if(r.values.none{it})message=denied else scope.launch{
            try {
                val fix=ForegroundLocation(context).currentFix()
                message="";done(GeoPoint(fix.latitude,fix.longitude),fix.accuracyMeters.roundToInt())
            }catch(e:com.yohaku.expensetracker.platform.LocationException){message=denied}
        }
    }
    YIconButton("locate",word("我的位置","現在地"),{request.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,
        android.Manifest.permission.ACCESS_FINE_LOCATION))},modifier.testTag("map-location"))
    if(message.isNotBlank())YSheet(message,{message=""}){YButton(word("选择地点","場所を選ぶ"),{message=""})}
}

@Composable internal fun PlanUi.MapBoard(modifier:Modifier,mini:Boolean=false) {
    val m=map
    val view=if(mini)remember{Viewport()}else m.view
    LaunchedEffect(date,mini){
        if(!mini){
            if(date !in m.dates)m.dates=emptySet()
            if(m.dates.isEmpty() && p.stops(date).none{it.id==m.picked}){
                view.go(null);m.picked=null;view.focus=null
            }
        }
    }
    val theme=LocalYohaku.current
    val list=rememberLazyListState()
    val dates=if(mini)setOf(date) else m.dates.ifEmpty{setOf(date)}
    val tags by remember(t){vm.travel.places.tags(t.bookId,t.activityId)}.collectAsStateWithLifecycle(emptyList())
    val groups=tags.filter{it.kind=="GROUP"}.map{it.label}.distinct()
    val rows=p.days.filter{it.date in dates}.flatMap{p.times(it.date).rows}
    val nodes=rows.map{it.stop}
    val refs=remember(p){(p.nodes.mapNotNull{it.revision}+p.orders.flatMap{it.segments}.mapNotNull{it.destinationRev}).distinct()}
    val revisions by produceState<Map<String,PlaceRevision>>(emptyMap(),refs){
        value=refs.chunked(500).flatMap{vm.travel.places.pinned(t.bookId,it)}.associateBy{it.id}
    }
    val favoritesHere=favorites.mapNotNull{place(it.placeId)}.filter{v->m.group=="" || tags.any{it.placeId==v.place.id && it.label==m.group}}
    fun number(n:Stop)=p.stops(n.date).indexOf(n)+1
    fun dayOf(n:Stop)=p.days.indexOfFirst{it.date==n.date}
    fun location(n:Stop,exit:Boolean=false):GeoPoint? {
        if(exit && n.exitPlace!=null){
            val id=p.orders.flatMap{it.segments}.find{it.id==n.segment}?.destinationRev
            return (if(id!=null)revisions[id]?.fields else place(n.exitPlace)?.fields)?.geo()
        }
        return (if(n.revision==null)place(n.place)?.fields else revisions[n.revision]?.fields)?.geo()
    }
    val points=mutableListOf<Pin>()
    val showingFavorites=!mini && m.panel=="fav"
    // A stop represents the current favorite only at its current coordinates.
    // Keep every visit on the map, but focus the first matching pin from the list.
    val displayed=mutableMapOf<Pair<String,GeoPoint>,Pin>()
    fun placePin(id:String?,pin:Pin){
        points.add(pin)
        if(showingFavorites)s.placeRoot(id)?.let{displayed.putIfAbsent(it to pin.at,pin)}
    }
    val lines=mutableListOf<Line>()
    val layers=m.layers
    for(n in nodes){
        val category=(if(n.revision==null)place(n.place)?.fields else revisions[n.revision]?.fields)?.category.orEmpty()
        val station=category.contains("station") || category.contains("airport") || category in setOf("机场","空港","车站","駅")
        val layer=when{n.skipped->"skip";station->"station";n.kind.startsWith("STAY")||n.system->"hotel";n.kind=="TRANSPORT"->"station"
            else->"plan"}
        val at=location(n)
        val exit=location(n,true)
        val seen=p.facts.any{it.node==n.id}
        val icon=when{seen->"check";layer=="hotel"->"home";layer=="station"->"pin";category in setOf("restaurant","cafe","餐厅","咖啡")->"meal";category in setOf("tourist_attraction","景点","観光")->"camera";else->null}
        if(layer in layers || seen && "visit" in layers){
            val num=if(dates.size>1)"D"+(dayOf(n)+1)+"·"+number(n) else number(n).toString()
            if(at!=null)placePin(n.place,Pin(n.id,label(n.date)+" · "+n.title,num,at,dayOf(n),icon))
            if(n.exitPlace!=null && exit!=null){
                val revision=p.orders.flatMap{it.segments}.find{it.id==n.segment}?.destinationRev
                val title=if(revision==null)place(n.exitPlace)?.fields?.name else revisions[revision]?.fields?.name
                placePin(n.exitPlace,Pin("exit:"+n.id,label(n.date)+" · "+title.orEmpty(),num,exit,dayOf(n),"arrow"))
                if(at!=null && "line" in layers)lines.add(Line(listOf(at,exit),dayOf(n),"node:"+n.id,
                    arc=p.orders.find{it.id==n.order}?.segments?.find{it.id==n.segment}?.mode==Vehicle.FLIGHT))
            }
        }
    }
    if("line" in layers)for(d in dates)for((a,b) in p.stops(d).pairs()){
        val move=p.moves.find{it.active && it.from==a.id && it.to==b.id}
        if(move!=null && move.transit.isNotEmpty())move.transit.forEach{part->
            val section=part.path.map{GeoPoint(it[0],it[1])}
            if(section.size>=2){
                lines.add(Line(section,dayOf(b),b.id,part.real))
                points.add(Pin("leg:"+b.id,part.from,"A",section.first(),dayOf(b)))
                points.add(Pin("leg:"+b.id,part.to,"B",section.last(),dayOf(b)))
            }
        }else{
            val start=location(a,true)?:continue
            val end=location(b)?:continue
            lines.add(Line(listOf(start,end),dayOf(b),b.id,arc=move?.mode=="FLIGHT"))
        }
    }
    if(!mini && ("free" in layers || showingFavorites))for(v in favoritesHere) {
        val id=v.place.id
        val at=v.fields.geo()?:continue
        if(showingFavorites){
            if((id to at) in displayed)continue
        }else if(id in scheduled)continue
        placePin(id,Pin("fav:"+id,v.fields.name,"☆",at,4))
    }
    val money=if(!mini && "cost" in layers)totals().points.filter{it.date in dates && it.kind=="ACTUAL"}else emptyList()
    points+=costPins(money)
    fun go(n:Stop){
        m.picked=n.id
        view.focus=n.id
        select(n.date)
        view.go(location(n))
    }
    fun line(id:String){
        val n=nodes.find{it.id==id.removePrefix("node:")}?:return
        select(n.date);show(if(id.startsWith("node:"))"node" else "leg",n.id)
    }
    fun pick(pin:Pin){
        when {
            pin.key.startsWith("leg:")->line(pin.key.substringAfter(':'))
            pin.key.startsWith("fav:")->show("place",pin.key.substringAfter(':'))
            pin.key.startsWith("cost:")->openPoint(money[pin.key.substringAfter(':').toInt()])
            else->{
                val n=nodes.first{it.id==pin.key.removePrefix("exit:")}
                if(mini){
                    select(n.date)
                    show("node",n.id)
                }else{
                    m.picked=n.id
                    select(n.date)
                    view.focus=pin.key
                    view.go(pin.at)
                    m.panel="plan"
                    m.fraction=.45f
                }
            }
        }
    }
    val region=if(points.isEmpty() && lines.isEmpty())remember(p,revisions,library,cities,dates){
        val positions=p.nodes.filterNot{it.skipped}.flatMap{n->
            listOfNotNull(location(n),if(n.exitPlace!=null)location(n,true) else null)
        }.distinct()
        if(positions.isNotEmpty())MapRegion(positions)
        else destinationRegion(p.days.filter{it.date in dates}.mapNotNull{dayCity(it)}.distinctBy{it.id}.ifEmpty{cities})
    }else null
    if(mini){
        LaunchedEffect(m.picked){view.focus=m.picked}
        GeoMap(points,lines,modifier,view,onLine=::line,onPin=::pick,region=region)
        return
    }
    LaunchedEffect(view.poi){view.poi?.let{key->view.poi=null;m.near=null;show("search",key)}}
    var options by rememberSaveable{mutableStateOf("")}
    fun pin(q:GeoPoint){m.manualPin=false;m.pin=q;show("pin")}
    fun changeDates(next:Set<String>){
        m.dates=next.takeIf{it.size>1}.orEmpty()
        if(date !in next || next.size==1)select(next.minOrNull()!!)
        m.picked=null
        view.focus=null
        view.go(null)
        m.near=null
        m.nearRevision=null
    }
    val active=nodes.find{it.id==m.picked}
    val shown=if(m.panel=="fav")favoritesHere.size else nodes.size
    LaunchedEffect(m.picked,shown,m.panel,dates){
        if(m.panel=="plan" && nodes.isNotEmpty())list.scrollToItem(active?.let(nodes::indexOf)?:0)
    }
    val objects=theme.id=="objects"
    val journal=theme.id=="journal"
    fun cityFor(d:DayPlan):String {
        val city=d.city?:p.stops(d.date).firstNotNullOfOrNull{place(it.place)?.place?.cityId}?:cities.singleOrNull()?.id
        return cities.find{it.id==city}?.name.orEmpty()
    }
    Column(modifier.fillMaxWidth().padding(horizontal=if(objects)8.dp else 12.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            YIconButton("back",word("返回","戻る"),{tab("overview")})
            Row(Modifier.weight(1f).heightIn(min=44.dp).clip(RoundedCornerShape(if(theme.id=="objects")18.dp else 2.dp))
                .background(theme.soft).clickable{m.near=null;m.searchAfter=null;show("search")}.testTag("map-search").padding(9.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                YIcon("search",Modifier.size(17.dp));YText(if(LocalDensity.current.fontScale>1.2f)word("搜索地点","場所を検索")else word("搜索地点或地址","場所・住所を検索"),14)
            }
            YIconButton("home",word("回酒店","宿泊先へ"),{options="hotel"})
            if(m.fraction>=.96f)YIconButton("layers",word("图层","レイヤー"),{options="layers"},Modifier.testTag("map-layers"))
        }
        LazyRow(horizontalArrangement=Arrangement.spacedBy(7.dp)){
            item{YToggleChip(word("全程","全日程"),dates.size==p.days.size,{changeDates(p.days.map{it.date}.toSet())})}
            itemsIndexed(p.days){i,d->
                val chosen=d.date in dates
                val color=dayColors[i%8]
                val style=when {
                    objects->Modifier.shadow(2.dp,RoundedCornerShape(12.dp))
                        .background(if(chosen)theme.accent else theme.surface,RoundedCornerShape(12.dp))
                        .border(1.dp,theme.line,RoundedCornerShape(12.dp))
                    journal->Modifier.rotate(if(i%2==0)-1.6f else 1f).background(if(chosen)color.copy(alpha=.16f)else Color.Transparent)
                    else->Modifier.background(if(chosen)theme.soft else Color.Transparent)
                }
                Column(Modifier.testTag("map-day-${i+1}").semantics{selected=chosen}.clickable{
                    changeDates(setOf(d.date))
                }.heightIn(min=44.dp).padding(vertical=3.dp).then(style)) {
                    Row(Modifier.padding(horizontal=8.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically){
                        Box(Modifier.size(8.dp).background(color,CircleShape).border(1.dp,Color.White,CircleShape))
                        YText(" D${i+1}"+if(chosen)" "+cityFor(d) else "",13,color=if(objects && chosen)Color.White else theme.ink,bold=chosen)
                    }
                    if(chosen && !objects)Box(Modifier.width(if(journal)36.dp else 52.dp).height(if(journal)3.dp else 2.dp).background(color))
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f)){
            val total=maxHeight
            val height=total*m.fraction
            if(m.fraction<.96f)Box(Modifier.fillMaxWidth().height(total-height)){
                GeoMap(points,lines,Modifier.fillMaxSize(),view,controls=true,onHold=::pin,onLine=::line,onPin=::pick,region=region)
                val controls=when {
                    journal->Modifier.rotate(2f).shadow(2.dp).background(theme.surface).border(1.dp,theme.line)
                    objects->Modifier
                    else->Modifier.background(theme.surface).border(1.dp,theme.line)
                }
                val control=if(objects)Modifier.shadow(3.dp,RoundedCornerShape(13.dp)).background(theme.surface,RoundedCornerShape(13.dp))else Modifier
                Column(Modifier.align(Alignment.TopEnd).padding(6.dp).then(controls).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(if(objects)5.dp else 0.dp)){
                    YIconButton("layers",word("图层","レイヤー"),{options="layers"},control.testTag("map-layers"))
                    if(!journal)Locate(vm,control){q,_->view.go(q);view.moved=true}
                    YIconButton("add",word("放大","拡大"),{view.scale(1.6f)},control)
                    YIconButton("minus",word("缩小","縮小"),{view.scale(.625f)},control)
                    if(journal)Locate(vm){q,_->view.go(q);view.moved=true}
                }
                if(lines.any{it.real})YText(Shiokaze.publisher+" · CC BY 4.0",10,Modifier.align(Alignment.TopStart).padding(start=12.dp,end=56.dp,top=4.dp)
                    .background(theme.surface).padding(2.dp))
                if(view.center!=null)YIconButton("map",word("显示全图","全体を表示"),{view.go(null)},Modifier.align(Alignment.BottomEnd).padding(end=50.dp).background(theme.surface,CircleShape))
                if(view.moved && view.center!=null)YButton(word("搜索此区域","このエリアを検索"),
                    {m.region=view.bounds;m.near=view.center;m.searchAfter=null;show("region")},Modifier.align(Alignment.TopCenter),compact=true,inline=true)
            }
            val px=with(LocalDensity.current){total.toPx()}
            Column(Modifier.align(Alignment.BottomCenter).height(height).fillMaxWidth().background(theme.surface,
                RoundedCornerShape(topStart=if(theme.id=="objects")22.dp else 0.dp,topEnd=if(theme.id=="objects")22.dp else 0.dp))){
                val handle=word("展开或收起面板","パネルの開閉")
                Box(Modifier.fillMaxWidth().height(44.dp).semantics{contentDescription=handle}.clickable{
                    m.fraction=when{m.fraction>.85f->.14f;m.fraction<.25f->.45f;else->1f}
                }.pointerInput(px){detectVerticalDragGestures{change,amount->change.consume();m.fraction=(m.fraction-amount/px).coerceIn(.14f,1f)}},
                    contentAlignment=Alignment.Center){
                    when {
                        journal->Box(Modifier.rotate(-4f).size(72.dp,14.dp).background(Color(0x99d7ae53)))
                        objects->Box(Modifier.size(54.dp,6.dp).background(theme.warm,CircleShape))
                        else->Box(Modifier.size(38.dp,3.dp).background(theme.line,CircleShape))
                    }
                }
                YTabs(listOf("plan" to word("行程","旅程"),"fav" to word("收藏","保存"),"near" to word("附近","周辺")),m.panel,"geo-tab"){
                    if(it=="near"){m.near=active?.let{n->location(n)}?:view.center?:points.firstOrNull()?.at;m.nearRevision=active?.takeIf{location(it)!=null}?.revision;m.searchAfter=active?.id;show("search")}
                    else {m.panel=it;m.fraction=maxOf(m.fraction,.42f)}
                }
                key(m.panel){LazyColumn(state=list,modifier=Modifier.weight(1f).testTag("map-list").padding(horizontal=8.dp)){
                    if(m.panel=="fav"){
                        items(favoritesHere){v->
                            val target=v.fields.geo()?.let{displayed[v.place.id to it]}
                            val note=if(target!=null)v.fields.address else listOf(v.fields.address,word("未定位","位置なし"))
                                .filter{it.isNotBlank()}.joinToString(" · ")
                            YListRow(v.fields.name,Modifier.testTag("map-favorite-"+v.place.id),note=note,onClick={
                                if(target!=null){view.focus=target.key;view.go(target.at)}
                                show("place",v.place.id)
                            })
                            ListingBadge(vm,v.place.bookId,v.place.id)
                        }
                        item{YLink(word("全部收藏","保存した場所"),{vm.navigate("places/"+t.bookId+"/"+t.activityId)})}
                    }else {
                        itemsIndexed(rows,key={_,r->r.stop.id}){_,r->
                            val n=r.stop
                            val chosen=n.id==m.picked
                            val i=dayOf(n)
                            val tone=dayColors[i%8]
                            if(n==nodes.firstOrNull{it.date==n.date})YText(listOf("D${i+1}",cityFor(p.day(n.date)),n.date.takeLast(5))
                                .filter{it.isNotBlank()}.joinToString(" · "),13,Modifier.padding(vertical=5.dp),color=tone,bold=true)
                            val shape=if(objects)RoundedCornerShape(14.dp)else RectangleShape
                            Column(Modifier.fillMaxWidth().padding(vertical=if(objects)4.dp else 0.dp)
                                .shadow(if(objects)2.dp else 0.dp,shape).background(if(chosen)theme.soft else theme.surface,shape)){
                                Row(Modifier.padding(horizontal=if(objects)8.dp else 1.dp),verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    val mark=when {
                                        journal->Modifier.rotate(-7f).border(1.dp,tone,CircleShape)
                                        objects->Modifier.rotate(-4f).background(tone,RoundedCornerShape(9.dp))
                                        else->Modifier
                                    }
                                    Box(mark.size(32.dp),contentAlignment=Alignment.Center){
                                        YText("${number(n)}",15,color=if(objects)Color.White else tone,number=true,bold=true)
                                    }
                                    YListRow(n.title,Modifier.weight(1f).testTag("map-row-"+n.id),
                                        note=listOfNotNull(r.begin?.clockAt(r.zone),if(location(n)==null)word("未定位","位置なし")else null).joinToString(" · "),
                                        onClick={if(chosen)show("node",n.id) else go(n)})
                                }
                                ListingBadge(vm,t.bookId,n.place)
                                if(chosen)FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                    YLink(word("详情","詳細"),{show("node",n.id)})
                                    if(n.kind=="STOP" && n.order==null && p.facts.none{it.node==n.id} && location(n)==null)
                                        YLink(word("补定位","位置を追加"),{options="coordinates"},Modifier.testTag("map-locate-"+n.id))
                                    n.place?.let{id->YLink(word("地点","場所"),{show("place",id+"/"+n.revision)},Modifier.testTag("map-place-"+n.id))}
                                    if(!p.locked(n))YLink(word("调整顺序","順番を変更"),{options="move"})
                                    YLink(word("添加","追加"),{show("add",n.id)})
                                    TicketLink(n)
                                }
                                val edge=p.stops(n.date).pairs().find{it.first.id==n.id}
                                edge?.let{(_,b)->
                                    val move=p.moves.find{it.active && it.to==b.id}
                                    val real=move?.transit?.any{it.real}==true
                                    YLink((move?.let{moveLabel(it)}?:word("移动待查","移動未確認"))+" · "+if(real)word("线路","経路")else word("示意","概略"),{line(b.id)})
                                }
                            }
                        }
                        item{YLink(word("添加行程","予定を追加"),{show("add")})}
                    }
                }}
            }
        }
    }
    if(options=="coordinates"){
        if(active!=null)LocateStop(active){options=""}
    }else if(options.isNotEmpty())YSheet(when(options){"hotel"->word("回酒店","宿泊先へ");"move"->word("移至此站前","この予定の前へ");else->word("图层","レイヤー")},{options=""}){
        when(options){
            "move"->if(active!=null){
                p.stops(active.date).filter{it!=active && it.side!="START"}.forEach{n->YListRow(n.title,onClick={
                    options="";propose{p.transfer(setOf(active.id),active.date,before=n.id)}
                })}
                YLink(word("移至末尾","最後へ"),{options="";propose{p.transfer(setOf(active.id),active.date)}})
            }
            "hotel"->{
                val stays=p.orders.filter{it.active && it.stay!=null && date in it.stay.checkIn.date..it.stay.checkOut.date}
                    .sortedWith(compareBy<Order>{it.stay?.checkOut?.date==date}.thenByDescending{it.confirmed})
                if(stays.isEmpty()){
                    YText(label(date)+word(" · 暂无住宿"," · 宿泊先なし"),color=theme.muted)
                    YButton(word("添加住宿","宿泊先を追加"),{options="";show("book","STAY")},primary=true)
                }
                stays.forEach{o->
                    val stay=requireNotNull(o.stay)
                    val period=if(stay.checkOut.date==date)word("当日退房","この日にチェックアウト") else word("当晚住宿","この日の宿泊先")
                    YListRow(o.title,note=listOf(period,o.address).filter{it.isNotBlank()}.joinToString(" · "),onClick={options="";show("order",o.id)})
                    MapActions(vm,Endpoint(o.title,o.place,o.revision),trip=t)
                }
                YLink(word("查看预订","予約一覧"),{options="";show("orders")})
            }
            else->{
                FlowRow{p.days.forEach{d->YToggleChip(label(d.date),d.date in dates,{
                    changeDates(if(d.date in dates && dates.size>1)dates-d.date else dates+d.date)
                })}}
                for((k,name) in listOf("plan" to word("行程地点","予定"),"line" to word("路线 · 实线为路径，虚线为示意","経路 · 実線は経路、破線は概略"),
                    "hotel" to word("住宿","宿泊"),"station" to word("机场与车站","空港・駅"),"free" to word("未安排收藏","未定の場所"),
                    "skip" to word("已跳过","スキップ"),"visit" to word("已到访","訪問済み"),"cost" to word("消费","支出"))){
                    val icon=when(k){"line"->"arrow";"hotel"->"home";"visit"->"check";"cost"->"wallet";"free"->"star";"station"->"pin";else->"map"}
                    val box=when{objects->Modifier.shadow(2.dp,RoundedCornerShape(14.dp)).background(theme.soft,RoundedCornerShape(14.dp))
                        journal->Modifier.rotate(-.4f).background(theme.surface).border(1.dp,theme.line)
                        else->Modifier}
                    Row(Modifier.fillMaxWidth().then(box).padding(horizontal=7.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        YIcon(icon,Modifier.size(18.dp),if(k in layers)theme.accent else theme.muted)
                        Box(Modifier.weight(1f)){YToggle(name,k in layers,{m.layers=if(it)layers+k else layers-k})}
                    }
                }
                if(groups.isNotEmpty())TravelChoice(word("分组","グループ"),m.group,listOf("" to word("全部","すべて"))+groups.map{it to it}){m.group=it}
                YLink(word("消费地图","支出マップ"),{options="";show("map-cost")})
                YLink(word("选点","ピンを置く"),{options="";m.manualPin=false;m.pin=view.center?:points.firstOrNull()?.at;show("pin")})
            }
        }
    }
}

/** Keep edits to the personal library explicit. Updating the trip's pinned revision needs a separate review. */
@Composable private fun PlanUi.LocateStop(stop:Stop,dismiss:()->Unit){
    val item=place(s.placeRoot(stop.place))
    val form=fields(stop.id)
    val busy by vm.busy.collectAsStateWithLifecycle()
    fun reviewLocation(saved:Place){
        dismiss()
        propose{
            // Adding a missing location keeps the same stop and any existing hand-entered legs.
            val moves=if(stop.place!=null)p.moves else p.moves.map{leg->
                when{
                    !leg.active || leg.order!=null || leg.transit.isNotEmpty()->leg
                    leg.from==stop.id && leg.origin==null && stop.exitPlace==null->leg.copy(origin=saved.id)
                    leg.to==stop.id && leg.destination==null->leg.copy(destination=saved.id)
                    else->leg
                }
            }
            p.copy(moves=moves,nodes=p.nodes.map{n->
                if(n.id==stop.id)n.copy(place=saved.id,revision=saved.currentRevisionId) else n
            })
        }
    }
    ActivityDraftSheet(word("补定位","位置を追加"),form.changed(),busy,dismiss){
        YText(stop.title,18,bold=true)
        if(item?.fields?.geo()!=null){
            YText(item.fields.address.ifBlank{item.fields.name})
            YButton(word("核对地点库新位置","ライブラリの位置を確認"),{reviewLocation(item.place)},primary=true)
        }else{
            if(item==null && !p.locked(stop))YLink(word("关联已有地点","保存済みの場所を選択"),{dismiss();show("edit",stop.id)})
            form.field("lat",word("自有纬度","自分の緯度"))
            form.field("lon",word("自有经度","自分の経度"))
            SheetDock(aboveKeyboard=true){
                YButton(word("保存到地点库并核对行程","場所を保存して旅程を確認"),{
                    lateinit var saved:Place
                    vm.execute({reviewLocation(saved)}){
                        val (lat,lon)=coordinates(form["lat"],form["lon"])
                        val old=item?.place
                        val data=item?.fields?:PlaceFields(stop.title)
                        val tags=if(old==null)Tags() else Tags.from(vm.travel.places.tags(t.bookId,"").first(),old.id)
                        val city=if(old==null)dayCity(p.day(stop.date)) else old.cityId?.let{vm.travel.dao.city(t.bookId,it)}
                        saved=vm.travel.savePlace(t.bookId,old,data.copy(latE7=lat,lngE7=lon),old?.preference?:Preference(),tags,city)
                    }
                },primary=true,enabled=!busy && form["lat"].isNotBlank() && form["lon"].isNotBlank())
            }
        }
    }
}

internal fun PlanUi.costPins(points:List<CostPoint>,pinned:Map<String,PlaceRevision> = state.accounts.places)=points.mapIndexedNotNull{i,v->
    val location=pinned[v.placeRevisionId]?.fields?.geo()?:library.find{it.place.currentRevisionId==v.placeRevisionId}?.fields?.geo()?:v.latitude?.let{lat->v.longitude?.let{GeoPoint(lat,it)}}
    location?.let{Pin("cost:$i",v.title,cash(v.base),it)}
}
internal fun PlanUi.openPoint(v:CostPoint){
    when{v.kind!="ACTUAL"->show("cost",v.costId!!);v.key.startsWith("F:")->record(s.eventById.getValue(v.eventId!!));else->show("bill",v.key)}
}
