package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import kotlin.math.roundToInt

@Composable internal fun World(s:BookSnapshot,vm:AppViewModel,initial:String="",close:()->Unit){
    val b=s.book.id
    val trips by remember(b){vm.travel.dao.observeTrips(b)}.collectAsStateWithLifecycle(emptyList())
    val history by remember(b){vm.travel.dao.history(b)}.collectAsStateWithLifecycle(emptyList())
    val directory by remember(b){vm.travel.dao.cities(b)}.collectAsStateWithLifecycle(emptyList())
    val activities=s.availableActivities.associateBy{it.id}
    val eligible=trips.filter{it.enabled && it.activityId in activities}.associateBy{it.activityId}
    // Personal visits have no trip. Closed and deleted plans must still stay out of the atlas.
    val visits=history.filter{v->v.activityId?.let{it in eligible}?:true}
    val byCity=visits.groupBy{it.cityId}
    val cities=directory.filter{it.id in byCity}.sortedByDescending{byCity[it.id]?.firstOrNull()?.date}
    val points=cities.filter{it.mappable()}
    var selected by rememberSaveable(b){mutableStateOf(initial)}
    var archive by rememberSaveable(b){mutableStateOf("")}
    var adding by rememberSaveable(b){mutableStateOf(false)}
    val theme=LocalYohaku.current
    val record=word("记录到访","訪問を記録")
    TravelPage(word("世界足迹","世界の足あと"),close,action={
        if(visits.isNotEmpty())YLink(record,{adding=true},Modifier.testTag("world-visit"))
    }){
        if(visits.isNotEmpty()){
            val places=visits.distinctBy{s.placeRoot(it.placeId)}.size
            AtlasCounts(cities.size,places,visits.size)
        }
        AtlasMap(points){selected=it.id}
        if(visits.isEmpty()){
            YEmpty(word("还没有到访记录","訪問の記録はありません"),inline=true)
            YButton(record,{adding=true},Modifier.testTag("world-visit"),primary=true)
        }else{
            if(theme.id=="magazine"){
                YList{
                    cities.forEachIndexed{i,city->
                        val rows=byCity.getValue(city.id)
                        YListRow(city.displayName(),Modifier.testTag("stamp-"+city.id),
                            leading={YText((i+1).toString().padStart(2,'0'),21,color=theme.accent,number=true)},
                            note=city.subtitle()+" · "+rows.first().date,
                            status=if(city.mappable())"" else word("未定位","位置未設定"),
                            value=word("${rows.size} 次","${rows.size} 回"),onClick={selected=city.id})
                    }
                }
            }else{
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    cities.forEach{city->
                        val n=byCity.getValue(city.id).size
                        StampTile(city,word("$n 次到访","訪問 $n 回")){selected=city.id}
                    }
                }
            }
            byCity[null]?.let{rows->
                YListRow(word("未指定城市","都市未指定"),value=rows.size.toString(),onClick={selected=UNASSIGNED})
            }
        }
    }
    val city=cities.find{it.id==selected}
    if(city!=null || selected==UNASSIGNED){
        val rows=byCity[city?.id].orEmpty()
        YSheet(city?.displayName()?:word("未指定城市","都市未指定"),{selected=""},action={Box(Modifier.padding(horizontal=10.dp)){city?.sourceInfo()}}){
            val count=rows.distinctBy{s.placeRoot(it.placeId)}.size
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                TripArt(if(theme.id=="magazine")"CITY" else "STAMP",Modifier.size(60.dp))
                Column(Modifier.weight(1f)){
                    city?.let{YText(it.subtitle(),15,bold=true)}
                    YText(word("$count 个地点 · ${rows.size} 次到访","$count か所 · 訪問 ${rows.size} 回"),14,color=theme.accent)
                }
            }
            if(city!=null && city.source=="USER" && city.latE7==null){
                var locating by rememberSaveable(city.id){mutableStateOf(false)}
                YLink(word("补充城市坐标","都市の座標を追加"),{locating=true})
                if(locating)CityPointSheet(vm,city){locating=false}
            }
            val pinned by produceState<Map<String,PlaceRevision>>(emptyMap(),b,rows){
                value=rows.map{it.revisionId}.distinct().chunked(500)
                    .flatMap{vm.travel.places.pinned(b,it)}.associateBy{it.id}
            }
            YList{
                rows.groupBy{it.activityId}.forEach{(id,group)->
                    if(id==null){
                        group.forEach{v->
                            pinned[v.revisionId]?.let{rev->
                                YListRow(rev.fields.name,note=listOf(v.date,rev.fields.address,v.note).filter{it.isNotBlank()}.joinToString(" · "))
                            }
                        }
                    }else key(id){
                        val assets by remember(b,id){vm.travel.places.assets(b,id)}.collectAsStateWithLifecycle(emptyList())
                        val names=group.mapNotNull{pinned[it.revisionId]?.fields?.name}.distinct()
                        YListRow(activities.getValue(id).name,Modifier.testTag("archive-"+id),
                            note=group.map{it.date}.distinct().joinToString(),onClick={archive=id},
                            below={if(names.isNotEmpty())YText(names.joinToString(" · "),13)})
                        val photos=assets.filter{a->a.isAlbumPhoto()&&group.any{v->v.placeId==a.placeId||a.placeId==null&&v.date==a.date}}
                        if(photos.isNotEmpty())Row(Modifier.horizontalScroll(rememberScrollState())){
                            photos.forEach{photo->Photo(vm,photo){archive=id}}
                        }
                    }
                }
            }
        }
    }
    if(adding)RecordVisit(s,vm,directory){adding=false}
    eligible[archive]?.let{trip->
        val a=activities.getValue(archive)
        val state by produceState<PlanState?>(null,trip){value=vm.travel.state(b,trip.activityId)}
        val assets by remember(b,archive){vm.travel.places.assets(b,archive)}.collectAsStateWithLifecycle(emptyList())
        var selectedPhoto by remember{mutableStateOf<Asset?>(null)}
        TravelPage(a.name,{archive=""}){
            TripCover(a,trip,vm)
            YText(trip.defaultZone)
            val photos=assets.filter{it.isAlbumPhoto()}
            if(photos.isNotEmpty())Row(Modifier.horizontalScroll(rememberScrollState())){
                photos.forEach{photo->Photo(vm,photo){selectedPhoto=photo}}
            }
            selectedPhoto?.let{photo->
                val file by produceState<FileBlobEntity?>(null,photo){value=photo.fileId?.let{vm.repository.dao.file(b,it)}}
                file?.let{MediaPreview(vm.repository,it,{selectedPhoto=null})}
            }
            state?.let{data->
                val members by produceState<List<Member>>(emptyList(),trip){value=vm.travel.dao.members(b,archive)}
                if(members.isNotEmpty())FactRow(basisName(trip.budgetBasis),Money(Currency.valueOf(s.book.currency),s.travelTotals(trip,data.plan,data.accounts,members).spent).display())
                data.plan.days.forEach{d->
                    TravelSection(d.date.replace('-','/'),d.zone)
                    data.plan.stops(d.date).filterNot{it.system}.forEach{n->
                        FactRow(n.title,if(data.plan.facts.any{it.node==n.id})word("已到访","訪問済み")else if(n.skipped)word("跳过","スキップ")else "—")
                    }
                }
            }
        }
    }
}

private const val UNASSIGNED="unassigned-city"

@Composable private fun RecordVisit(s:BookSnapshot,vm:AppViewModel,cities:List<City>,close:()->Unit){
    val b=s.book.id
    val library by remember(b){vm.travel.places.currentLibrary(b)}.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable{mutableStateOf("")}
    var chosen by rememberSaveable{mutableStateOf<String?>(null)}
    var create by rememberSaveable{mutableStateOf(false)}
    YSheet(word("选择到访地点","訪問した場所を選択"),close){
        YSearch(word("名称、城市、地址","名前・都市・住所"),query,{query=it})
        YLink(word("新建地点","場所を追加"),{create=true},Modifier.testTag("world-place-create"))
        var limit by rememberSaveable(query){mutableIntStateOf(20)}
        val directory=remember(cities){cities.associateBy{it.id}}
        val matches=library.filter{item->
            item.place.state!="ARCHIVED" && (item.place.state!="REFERENCE" || query.isNotBlank()) &&
                (listOf(item.fields.name,item.fields.localName,item.fields.address).any{it.contains(query.trim(),true)}
                || directory[item.place.cityId]?.matches(query)==true)
        }
        if(matches.isEmpty()&&query.isNotBlank())YEmpty(word("没有匹配的地点","一致する場所がありません"),inline=true)
        YList{
            matches.take(limit).forEach{item->
                val city=directory[item.place.cityId]
                YListRow(item.fields.name,Modifier.testTag("world-visit-"+item.place.id),
                    note=listOfNotNull(city?.displayName(),item.fields.address).filter{it.isNotBlank()}.joinToString(" · "),
                    onClick={chosen=item.place.id})
            }
        }
        if(matches.size>limit)YLink(word("查看更多","もっと見る"),{limit+=20})
    }
    if(create)PlaceEditor(s,vm,null,null,null,emptyList(),null,null,{create=false}){create=false;chosen=it}
    library.find{it.place.id==chosen}?.let{item->
        val versions by remember(b,chosen){vm.travel.places.revisions(b,item.place.id)}.collectAsStateWithLifecycle(emptyList())
        if(versions.isNotEmpty())VisitEditor(vm,item.place,null,versions,{chosen=null},saved=close)
    }
}

@Composable private fun AtlasCounts(cities:Int,places:Int,visits:Int){
    val t=LocalYohaku.current
    val counts=listOf(cities to word("城市","都市"),places to word("地点","スポット"),visits to word("到访","訪問"))
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
        counts.forEachIndexed{i,(n,title)->
            if(i>0&&t.id=="magazine")Box(Modifier.width(1.dp).height(32.dp).background(t.line))
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                YText(n.toString(),if(t.id=="magazine")30 else 24,color=if(t.id=="journal")t.warm else t.accent,
                    number=true,bold=t.id=="objects",lineHeightMultiplier=1.15f)
                YText(title,13,color=t.muted)
            }
        }
    }
}

@Composable internal fun StampTile(city:City,caption:String="",open:()->Unit){
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    val shape=RoundedCornerShape(18.dp)
    val frame=when{
        objects->Modifier.shadow(3.dp,shape).background(t.surface,shape).border(1.dp,t.line,shape)
        journal->Modifier.rotate(if(city.name.length%2==0)-3f else 3f).shadow(1.dp).background(t.surface)
            .border(1.dp,t.warm).padding(3.dp).border(1.dp,t.warm.copy(alpha=.45f))
        else->Modifier.border(1.dp,t.line)
    }
    Column(Modifier.padding(vertical=6.dp).width(104.dp).then(frame)
        .testTag("stamp-"+city.id).clickable(role=Role.Button,onClick=open).padding(7.dp),
        horizontalAlignment=Alignment.CenterHorizontally){
        val art=if(objects)Modifier.shadow(2.dp,CircleShape).background(t.soft,CircleShape).clip(CircleShape) else Modifier
        TripArt(if(objects||journal)"STAMP" else "CITY",art.size(54.dp))
        YText(city.displayName(),15,color=if(journal)t.warm else t.ink,bold=objects,textAlign=TextAlign.Center,
            maxLines=2,overflow=TextOverflow.Ellipsis)
        if(caption.isNotEmpty()){
            YText(caption,12,color=t.muted,textAlign=TextAlign.Center)
            if(!city.mappable())YText(word("未定位","位置未設定"),12,color=t.warm)
        }
    }
}

// Geography is intentionally sourced from the city's map licence, never inferred from a visit or address.
private fun City.mappable()=latE7!=null && lngE7!=null && "MAP" in coordUses.split(',') &&
    coordSource!=null && coordLicense!=null && coordVersion!=null && attribution!=null
private fun City.mapX()=(requireNotNull(lngE7)/1e7f+180)/360
private fun City.mapY()=(90-requireNotNull(latE7)/1e7f)/180

@Composable private fun AtlasMap(points:List<City>,select:(City)->Unit){
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    var mapSize by remember{mutableStateOf(IntSize.Zero)}
    var focus by rememberSaveable{mutableStateOf<String?>(null)}
    var nearby by remember{mutableStateOf(emptyList<City>())}
    // Fit every member of the tapped cluster, including cities split across neighbouring regions.
    fun City.cell()=(mapX()*8).roundToInt() to (mapY()*4).roundToInt()
    val zoom=points.find{it.id==focus}
    val cluster=if(zoom==null)emptyList() else points.filter{it.cell()==zoom.cell()}
    val left=cluster.minOfOrNull{it.mapX()}?:0f
    val right=cluster.maxOfOrNull{it.mapX()}?:1f
    val top=cluster.minOfOrNull{it.mapY()}?:0f
    val bottom=cluster.maxOfOrNull{it.mapY()}?:1f
    val scale=if(zoom==null)1f else .64f/maxOf(right-left,bottom-top,.025f)
    val cx=(left+right)/2
    val cy=(top+bottom)/2
    fun City.x()=(mapX()-cx)*scale+.5f
    fun City.y()=(mapY()-cy)*scale+.5f
    val ink=when{
        journal->Color(0xff86a0a3)
        objects->Color(0xff86a684)
        else->Color(0xffadc4a7)
    }
    val frame=when{
        journal->Modifier.padding(top=7.dp).rotate(-.8f).shadow(2.dp).background(t.surface).padding(8.dp)
        objects->Modifier.shadow(4.dp,RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(Color(0xfffdf4dc),Color(0xfff3dfba)))).padding(7.dp)
        else->Modifier.background(t.ink)
    }
    Box(Modifier.fillMaxWidth()){
        Column(Modifier.fillMaxWidth().then(frame)){
            Box(Modifier.fillMaxWidth().aspectRatio(2f).clipToBounds().onSizeChanged{mapSize=it}.drawBehind{
                if(!objects){
                    val grid=if(journal)t.accent.copy(alpha=.12f) else ink.copy(alpha=.17f)
                    for(i in 1..11){
                        val x=size.width*i/12f
                        drawLine(grid,Offset(x,0f),Offset(x,size.height),1f)
                    }
                    for(i in 1..5){
                        val y=size.height*i/6f
                        drawLine(grid,Offset(0f,y),Offset(size.width,y),1f)
                    }
                }
            }){
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
                    Image(painterResource(R.drawable.travel_world),null,Modifier.matchParentSize().graphicsLayer{
                        scaleX=scale;scaleY=scale
                        translationX=(.5f-cx)*scale*size.width
                        translationY=(.5f-cy)*scale*size.height
                    },colorFilter=ColorFilter.tint(ink),contentScale=ContentScale.FillBounds)
                    val groups=points.filter{it.x() in 0f..1f&&it.y() in 0f..1f}.groupBy{
                        (it.x()*8).roundToInt() to (it.y()*4).roundToInt()
                    }
                    groups.values.forEach{group->
                        val c=group.first()
                        val title=group.map{it.displayName()}.joinToString()
                        Box(Modifier.absoluteOffset{IntOffset((c.x()*mapSize.width).roundToInt()-24.dp.roundToPx(),
                            (c.y()*mapSize.height).roundToInt()-24.dp.roundToPx())}.size(48.dp)
                            .semantics{contentDescription=title}.clickable(role=Role.Button){
                                when{
                                    group.size==1->select(c)
                                    zoom==null->focus=c.id
                                    else->nearby=group
                                }
                            },contentAlignment=Alignment.Center){
                            val shape=if(journal)RoundedCornerShape(5.dp) else CircleShape
                            val dot=when{
                                journal->Modifier.rotate(-9f)
                                objects->Modifier.shadow(4.dp,shape)
                                else->Modifier
                            }
                            Box(dot.size(if(group.size>1)26.dp else if(objects)17.dp else 14.dp)
                                .background(t.warm,shape).border(2.dp,t.surface,shape),contentAlignment=Alignment.Center){
                                if(group.size>1)YText(group.size.toString(),12,color=t.surface,lineHeightMultiplier=1.15f)
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically){
                if(zoom!=null)YLink(word("返回世界地图","世界地図へ"),{focus=null},Modifier.background(t.surface).padding(horizontal=5.dp))
                YText("Made with Natural Earth",12,Modifier.weight(1f),textAlign=TextAlign.End,
                    color=if(journal||objects)t.muted else t.surface)
            }
        }
        if(journal)Box(Modifier.align(Alignment.TopCenter).rotate(2f).size(80.dp,14.dp).background(Color(0xbbdfbc7d)))
    }
    if(nearby.isNotEmpty())YSheet(word("选择城市","都市を選択"),{nearby=emptyList()}){
        YList{nearby.forEach{city->YListRow(city.displayName(),note=city.subtitle(),onClick={nearby=emptyList();select(city)})}}
    }
}
