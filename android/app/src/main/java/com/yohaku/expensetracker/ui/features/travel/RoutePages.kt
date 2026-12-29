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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.yohaku.expensetracker.BuildConfig
import androidx.compose.ui.platform.LocalUriHandler

@Composable internal fun PlanUi.TransitPage(target:String){
    val context=LocalContext.current
    val store=remember{TransitStore(context.applicationContext)}
    val scope=rememberCoroutineScope()
    var dataset by remember{mutableStateOf<TransitStore.Dataset?>(null)}
    var failed by remember{mutableStateOf<Throwable?>(null)}
    var busy by remember{mutableStateOf(false)}
    var result by remember{mutableStateOf<TransitResult?>(null)}
    var updated by remember{mutableStateOf(false)}
    var searched by remember{mutableStateOf(false)}
    val pairs=p.stops(date).pairs().filter{(a,b)->p.facts.none{it.node==b.id} && p.moves.none{it.active && it.from==a.id && it.to==b.id && it.order!=null}}
    val f=fields(date,target,editing=false){this["target"]=target;this["time"]=p.times(date).rows.find{it.stop.id==pairs.find{it.second.id==target}?.first?.id}
        ?.finish?.clockAt("Asia/Tokyo")?:day.start?:t.startTime?:"08:30"}
    val pair=pairs.find{it.second.id==f["target"]}
    val feed=dataset?.feed
    var alternatives by remember{mutableStateOf<List<TransitResult>>(emptyList())}
    fun load(remote:Boolean=false,action:()->TransitStore.Dataset){
        scope.launch {
            busy=true;failed=null
            try{dataset=withContext(Dispatchers.IO){action()};updated=remote;searched=false;result=null}
            catch(e:Exception){failed=e}finally{busy=false}
        }
    }
    LaunchedEffect(Unit){load{store.current()}}
    LaunchedEffect(pair,feed){
        if(pair!=null && feed!=null){
            val (a,b)=pair
            val from=place(a.endpoint)?.fields?.name?:a.title
            val to=place(b.place)?.fields?.name?:b.title
            for((field,title) in listOf("from" to from,"to" to to)){
                val stops=feed.stops.values.filter{it.name==title}
                if(stops.isNotEmpty() && f[field].isEmpty()){
                    f["q$field"]=title
                    if(stops.size==1 && feed.direction(stops.single(),field).isNotBlank())
                        f[field]=stops.single().id
                }
            }
        }
    }
    val file=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)load{store.import(requireNotNull(context.contentResolver.openInputStream(uri)))}
    }
    TravelPage(travelText(R.string.travel_timetable),close){
        TravelGroup{
            YText("しおかぜライン",20)
            if(feed!=null) {
                YText("${feed.start} — ${feed.end}",14,Modifier.testTag("transit-version"))
                YText("${feed.version} · Asia/Tokyo",13)
            }
            val uri=LocalUriHandler.current
            YText(Shiokaze.publisher+" · 共和町",13)
            YLink("CC BY 4.0 · "+word("时刻与线路加工","時刻・経路を加工"),{uri.openUri(Shiokaze.license)})
            FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                YLink(word("导入岩宇 ZIP","岩宇 ZIP を読み込む"),{if(!busy)file.launch(arrayOf("application/zip","application/octet-stream"))})
                YLink(word("从原站更新","配布元から更新"),{if(!busy){updated=false;load(true){store.update()}}},Modifier.testTag("transit-update"))
            }
            if(updated && !busy)YText(word("原站校验完成","配布元で確認済み"),14,Modifier.testTag("transit-updated"))
            if(busy)YText(word("正在校验","確認中"))
            if(failed!=null)YText(failure(failed),color=LocalYohaku.current.warm)
        }
        if(feed==null)return@TravelPage
        if(target.isEmpty())Row(Modifier.horizontalScroll(rememberScrollState())){p.days.forEach{d->YRadioChip(label(d.date),date==d.date,{select(d.date)})}}
        val dateLocal=LocalDate.parse(date)
        if(dateLocal !in feed.start..feed.end){
            YText(word("当日超出班表有效期","時刻表の有効期間外です"));return@TravelPage
        }
        if(target.isEmpty() && pairs.isNotEmpty())f.choice("target",word("应用区间","適用区間"),listOf("" to word("只查询","検索のみ"))+pairs.map{it.second.id to (it.first.title+" → "+it.second.title)})
        if(pair!=null)YText(pair.first.title+" → "+pair.second.title)
        for(k in listOf("from","to")){
            val name=if(k=="from")word("上车站","乗車")else word("下车站","降車")
            val current=feed.stops[f[k]]
            if(current==null){
                f.field("q$k",name)
                val q=f["q$k"]
                if(q.isNotBlank())feed.stops.values.filter{(it.name.contains(q,true)||it.id.contains(q)) && feed.direction(it,k).isNotBlank()}.take(12).forEach{s->
                    YListRow(s.name,Modifier.testTag("stop-$k-${s.id}"),note=feed.direction(s,k),onClick={f[k]=s.id})
                }
            }else YListRow(name,Modifier.testTag("selected-$k-${current.id}"),value=current.name+" · "+feed.direction(current,k),onClick={f[k]=""})
        }
        f.field("time",word("最早出发 · 日本时间","出発可能時刻 · 日本時間"),hint="HH:mm")
        val time=runCatching{LocalTime.parse(f["time"])}.getOrNull()
        LaunchedEffect(f["from"],f["to"],time,date,pair){searched=false;result=null;f["confirm"]="0"}
        val focus=LocalFocusManager.current
        YButton(word("查询班次","時刻を検索"),{
            focus.clearFocus()
            val start=dateLocal.atTime(time!!).atZone(feed.zone).toInstant()
            val candidates=feed.journeys(f["from"],f["to"],start)
            result=candidates.firstOrNull();alternatives=candidates;searched=true
        },Modifier.testTag("transit-find"),primary=true,enabled=time!=null && f["from"] in feed.stops && f["to"] in feed.stops && f["from"]!=f["to"])
        if(searched && result==null)YText(word("当天此区间没有可乘班次","この日の該当便はありません"))
        result?.let{trip->
            if(alternatives.size>1)Row(Modifier.horizontalScroll(rememberScrollState())){
                alternatives.forEach{r->YRadioChip(r.legs.first().board.clockAt("Asia/Tokyo"),r==trip,{result=r})}
            }
            val parts=trip.legs.map{leg->
                val from=feed.stops.getValue(leg.start.stop)
                val to=feed.stops.getValue(leg.end.stop)
                val path=feed.path(leg)
                TransitPart(from.name,to.name,leg.serviceDate.toString(),leg.run.id,
                    path.ifEmpty{listOfNotNull(from.point,to.point)}.map{listOf(it.lat,it.lon)},path.isNotEmpty(),feed.version,Shiokaze.publisher+" · CC BY 4.0 · "+Shiokaze.license)
            }
            val paths=parts.map{part->Line(part.path.map{GeoPoint(it[0],it[1])},2,"",part.real)}
            val pins=paths.flatMapIndexed{i,line->listOf(Pin("a$i",parts[i].from,"A",line.points.first()),Pin("b$i",parts[i].to,"B",line.points.last()))}
            GeoMap(pins,paths,Modifier.fillMaxWidth().height(173.dp))
            for((i,leg) in trip.legs.withIndex()){
                val part=parts[i]
                TripCard(Modifier.fillMaxWidth().testTag("transit-result")){
                    YText(part.from+" → "+part.to,18)
                    YText(leg.board.clockAt("Asia/Tokyo")+" — "+leg.arrive.clockAt("Asia/Tokyo"),20,number=true)
                    YText("${leg.serviceDate} · ${leg.run.service} · "+if(part.real)word("线路","経路")else word("示意","概略"))
                    val wait=leg.waitSeconds/60
                    val ride=leg.board.untilMinutes(leg.arrive)
                    YText(word("候车 $wait 分 · 乘车 $ride 分","待ち $wait 分 · 乗車 $ride 分"))
                    YText(trip.fares[i]?.let{TravelPrice(it,"JPY").display()}?:word("票价待查","運賃未確認"))
                }
            }
            YText(word("站到站 · 不含两端步行","停留所間 · 前後の徒歩は含みません"),13)
            if(pair!=null){
                val (a,b)=pair
                fun stamp(x:Instant)=Stamp(x.atZone(feed.zone).toLocalDate().toString(),x.clockAt("Asia/Tokyo"),"Asia/Tokyo").confirmed()
                val fare=trip.totalYen?.let{TravelPrice(it,"JPY")}
                val old=p.moves.find{it.active && it.pair==(a.id to b.id)}
                val ride=trip.legs.first().board.untilMinutes(trip.legs.last().arrive)
                val before=old?.ride
                val previous=p.costs.find{it.target==old?.id}?.amount
                FactRow(word("乘车分钟","乗車時間"),(before?.toString()?:"—")+" → "+ride)
                val allFare=fare?.copy(minor=fare.minor*available.size)
                FactRow(word("全团票价","全員の運賃"),(previous?.display()?:"—")+" → "+(allFare?.display()?:"—"))
                val startName=place(a.endpoint)?.fields?.name?:a.title
                val endName=place(b.place)?.fields?.name?:b.title
                val independent=startName!=parts.first().from || endName!=parts.last().to
                if(independent)f.toggle("confirm",word("确认上下车站对应本段两端","乗降地点が区間の両端に対応することを確認"))
                YButton(word("预览替换此区间","区間の変更を確認"),{
                    propose("BEFORE_REPLACE"){
                        val move=Move(a.id,b.id,mode="LOCAL",summary="しおかぜライン · "+parts.first().from+" → "+parts.last().to,
                            departure=stamp(trip.legs.first().board),arrival=stamp(trip.legs.last().arrive),transit=parts)
                        val quote=Quote(fare,available.size,true).allocate(available.map{it.id},null)
                        p.withMove(move).price(Cost(move.id,move.summary,quote),move.id)
                    }
                },Modifier.testTag("transit-preview"),primary=true,enabled=!independent || f.yes("confirm"))
            }
        }
    }
}

internal val LocalRouteService=staticCompositionLocalOf<TravelServices?>{null}

// The page owns the jobs. Switching inputs only changes which result is observed.
// Both the pending marker (null) and completed values are published on the UI thread.
internal class RouteRequests<K:Any,V:Any>(private val scope:CoroutineScope){
    private val entries=mutableStateMapOf<K,Result<V>?>()

    fun canRequest(query:K)=query !in entries || entries[query]?.isFailure==true

    @Composable fun Query(query:K,label:String,tag:String,primary:Boolean=false,fetch:()->V,display:@Composable (V)->Unit){
        val result=entries[query]
        val value=result?.getOrNull()
        if(value!=null){
            key(query){display(value)}
            return
        }
        val ready=canRequest(query)
        YButton(if(ready)label else word("查询中","検索中"),{
            if(canRequest(query)){
                entries[query]=null
                scope.launch{
                    entries[query]=try{Result.success(withContext(Dispatchers.IO){fetch()})}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){Result.failure(e)}
                }
            }
        },Modifier.testTag(tag),primary=primary,enabled=ready)
        result?.exceptionOrNull()?.let{e->
            YText(if(e is java.io.IOException)word("网络不可用","通信できません")else failure(e))
        }
    }
}

@Composable internal fun <K:Any,V:Any> rememberRouteRequests(vararg keys:Any?):RouteRequests<K,V>{
    val scope=rememberCoroutineScope()
    return remember(*keys){RouteRequests(scope)}
}

@Composable internal fun PlanUi.RoutePage(target:String){
    val (a,b)=p.stops(date).pairs().find{it.second.id==target}?:return
    val first=place(a.endpoint)
    val last=place(b.place)
    val endRevision=p.orders.flatMap{it.segments}.find{it.id==a.segment}?.destinationRev
    val ids=listOf(if(a.exitPlace==null)a.revision else endRevision,b.revision)
    val ends by key(first,last,ids){produceState<List<RouteSite>>(emptyList()) {
        value=listOf(vm.travel.routeSite(first,ids[0]),vm.travel.routeSite(last,ids[1]))
    }}
    val finish=p.times(date).rows.find{it.stop.id==a.id}?.finish
    val localDate=finish?.atZone(ZoneId.of(day.zone))?.toLocalDate()?.toString()?:date
    val f=fields(date,target,editing=false){
        this["mode"]="WALK"
        this["at"]=finish?.clockAt(day.zone)?:day.start?:"08:30"
    }
    val supplied=LocalRouteService.current
    val api=supplied?:services()
    val requests=rememberRouteRequests<RouteQuery,List<RouteAnswer>>(t.bookId,t.tripUuid,t.walkPreference,api)
    TravelPage(word("比较路线","経路を比較"),close){
        val origin=first?.fields?.name?:a.title
        YText(origin+" → "+b.title,18)
        if(ends.isEmpty())return@TravelPage
        val start=ends.first().endpoint
        val end=ends.last().endpoint
        val issue=ends.firstNotNullOfOrNull{it.problem}
        val japan=ends.any{it.endpoint?.country=="JP"}
        if(japan){
            FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                MapActions(vm,Endpoint(b.title,b.place,b.revision),Endpoint(origin,a.endpoint,ids[0]),t,a.id to b.id)
                YLink(travelText(R.string.travel_timetable),{show("transit",target)},Modifier.testTag("route-timetable"))
            }
        }
        YLink(travelText(R.string.travel_usage),{show("usage")},Modifier.testTag("route-usage"))
        if(start==null || end==null || issue!=null){RouteNotice(issue,ends);return@TravelPage}
        val modes=listOf(RouteMode.WALK,RouteMode.DRIVE,RouteMode.BICYCLE,RouteMode.TRANSIT)
            .filter{RouteQuery(start,end,it,null).coverageProblem()==null}
        if(modes.isEmpty()){RouteNotice(RouteProblem.REGION,ends);return@TravelPage}
        val mode=modes.find{it.name==f["mode"]}?:modes.first()
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            for(option in modes)YRadioChip(when(option){
                RouteMode.WALK->word("步行","徒歩")
                RouteMode.DRIVE->word("驾车","車")
                RouteMode.BICYCLE->word("自行车","自転車")
                RouteMode.TRANSIT->word("公共交通","公共交通")
            },mode==option,{f["mode"]=option.name},Modifier.testTag("route-mode-"+option.name))
        }
        val arrival=mode==RouteMode.TRANSIT && f.yes("arrival")
        if(mode==RouteMode.TRANSIT)f.toggle("arrival",word("按抵达时间","到着時刻指定"))
        val stamp=if(mode==RouteMode.DRIVE){
            YText(word("按平均路况估算","平均的な交通状況で推定"),13)
            null
        }else{
            f.dateTime("at",if(arrival)word("抵达","到着")else word("出发","出発"),localDate,day.zone)
            runCatching{f.stamp("at",localDate,day.zone)}.getOrNull()
        }
        val query=RouteQuery(start,end,mode,stamp?.instant,arrival)
        val problem=query.googleProblem(vm.repository.clock.instant())
        if(mode!=RouteMode.DRIVE && stamp==null){RouteNotice(null,ends);return@TravelPage}
        if(problem!=null){RouteNotice(problem,ends);return@TravelPage}
        if(supplied==null && BuildConfig.TRAVEL_ROUTES.isEmpty()){
            YText(blockedRoute(),modifier=Modifier.testTag("route-disabled"));return@TravelPage
        }
        UsageWarnings(Sku.ROUTE_BASE)
        requests.Query(query,word("发送端点查路线","両地点を送信して検索"),"route-find",primary=true,
            fetch={api.routes(query,vm.repository.clock.instant(),t.walkPreference=="LESS")}){options->
            if(options.isEmpty())YText(word("未找到路线","該当経路なし"))
            else {
                var selected by remember{mutableIntStateOf(0)}
                YText("Google Maps",14,bold=true)
                if(options.size>1)FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    options.forEachIndexed{i,route->YRadioChip("${i+1} · ${route.seconds.routeMinutes} min",
                        selected==i,{selected=i},Modifier.testTag("route-option-$i"))}
                }
                val previous=p.moves.find{it.active && it.pair==(a.id to b.id)}
                key(selected){RouteResult(options[selected],query,stamp?.zone?:day.zone,previous,supplied!=null)}
            }
        }
    }
}

@Composable private fun PlanUi.RouteResult(answer:RouteAnswer,query:RouteQuery,zone:String,previous:Move?,synthetic:Boolean){
    val transit=query.mode==RouteMode.TRANSIT
    val times=answer.times(query)
    val distance=answer.meters?.let{" · "+travelLength(it.toLong())}.orEmpty()
    val minutes=answer.seconds.routeMinutes
    fun Instant.dateAtZone()=atZone(ZoneId.of(zone)).toLocalDate()
    TripCard(Modifier.fillMaxWidth().testTag("route-result")){
        YText("$minutes min$distance",20,bold=true)
        times?.let{(start,end)->
            val endDate=if(start.dateAtZone()==end.dateAtZone())"" else "${end.dateAtZone()}\u00a0"
            YText("${start.dateAtZone()} ${start.clockAt(zone)} → $endDate${end.clockAt(zone)}",15)
        }
        previous?.ride?.let{FactRow(word("移动分钟","移動時間"),"$it → $minutes")}
        if(transit){
            FactRow(word("票价","運賃"),answer.fare?:word("待查","未確認"))
            p.costs.firstOrNull{it.target==previous?.id}?.amount?.let{FactRow(word("原计划费用","当初の費用"),it.display())}
        }
        val lines=remember(answer){answer.steps.filter{it.path.size>1}.map{Line(it.path,2,"",true)}}
        if(lines.isNotEmpty() && (synthetic || googleMapAvailable())){
            val pins=listOf(Pin("origin",word("起点","出発地"),"A",lines.first().points.first(),2),Pin("destination",word("终点","目的地"),"B",lines.last().points.last(),2))
            GeoMap(pins,lines,Modifier.fillMaxWidth().height(195.dp),remember{Viewport(fitPaddingDp=48)})
        }
        if(query.mode in listOf(RouteMode.WALK,RouteMode.BICYCLE) || answer.steps.any{it.mode=="WALK"})
            YText(word("测试版，可能缺少人行道或自行车道","ベータ版。歩道・自転車道が未収録の場合があります"),13)
        if(transit)TransitSteps(answer.steps,times?.first,zone)
    }
}

@Composable private fun TransitSteps(steps:List<RouteStep>,start:Instant?,zone:String){
    var cursor=start
    var walk=0L
    for(step in steps){
        if(step.mode=="WALK"){
            walk+=step.duration?:0
            cursor=step.duration?.let{cursor?.plusSeconds(it)}
            continue
        }
        if(walk>0)YText(word("步行","徒歩")+" · ${walk.routeMinutes} min",14)
        walk=0
        val wait=step.departure?.let{time->cursor?.let{Duration.between(it,time).seconds}}
        if(wait!=null && wait>0)YText(word("候车","待ち")+" · ${wait.routeMinutes} min",14)
        YText(listOfNotNull(step.line.ifEmpty{null},step.duration?.let{"${it.routeMinutes} min"}).joinToString(" · "),16,bold=true)
        YText(listOfNotNull(step.departure?.clockAt(zone),step.from).joinToString(" ")+" → "+
            listOfNotNull(step.arrival?.clockAt(zone),step.to).joinToString(" "),14)
        cursor=step.arrival?:step.duration?.let{cursor?.plusSeconds(it)}
    }
    if(walk>0)YText(word("步行","徒歩")+" · ${walk.routeMinutes} min",14)
    steps.flatMap{it.agencies}.distinct().forEach{YText(it,12)}
}

@Composable internal fun blockedRoute()=word("未配置 Routes 密钥","Routes キー未設定")

// This feed has no platform_code. Describe the boarding side by the actual service direction.
private fun TransitFeed.direction(stop:TransitStop,field:String)=runs.mapNotNull{run->
    val call=run.calls.find{it.stop==stop.id}?:return@mapNotNull null
    if(field=="from" && (call.pickup!=0 || call==run.calls.last()))return@mapNotNull null
    if(field=="to" && (call.dropOff!=0 || call==run.calls.first()))return@mapNotNull null
    if(call==run.calls.last())"← "+stops.getValue(run.calls.first().stop).name
    else "→ "+stops.getValue(run.calls.last().stop).name
}.distinct().joinToString(" / ")

@Composable internal fun PlanUi.RouteNotice(problem:RouteProblem?,sites:List<RouteSite>){
    YText(when(problem){
        RouteProblem.COUNTRY->word("请补充地点城市和国家","場所の都市と国を設定してください")
        RouteProblem.MISSING_POINT->word("请补充地点坐标","場所の座標を設定してください")
        RouteProblem.RIGHTS->word("坐标来源不允许发送到 Google 路线","この座標は Google 経路検索に送信できません")
        RouteProblem.REGION->word("此地区不支持该方式","この地域では未対応です")
        RouteProblem.PAST_DEPARTURE->word("请选择未来的出发时间","今より後の出発時刻を選んでください")
        RouteProblem.DATE->word("此日期不可查询","指定日は検索対象外です")
        else->word("请核对出发时间","出発時刻を確認してください")
    },modifier=Modifier.testTag("route-problem-"+problem?.name))
    if(problem!=RouteProblem.COUNTRY)return
    var editing by rememberSaveable{mutableStateOf<String?>(null)}
    val missing=sites.mapNotNull{it.needsCity}.distinctBy{it.place.id}
    for(item in missing)YLink(word("选择城市","都市を選択")+" · "+item.fields.name,
        {editing=item.place.id},Modifier.testTag("route-city-"+item.place.id))
    missing.find{it.place.id==editing}?.let{item->
        CityPicker(vm,t.bookId,day.zone,emptyList(),{editing=null}){city->
            vm.execute({editing=null}){vm.travel.assignPlaceCity(item.place,city)}
        }
    }
    if(missing.isEmpty())YText(word("保存地点后可指定城市","保存後に都市を指定できます"))
}
