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

@Composable internal fun PlanUi.RoutePage(target:String){
    val (a,b)=p.stops(date).pairs().find{it.second.id==target}?:return
    val api=services()
    val scope=rememberCoroutineScope()
    val f=fields(editing=false){
        this["mode"]="WALK"
        this["at"]=p.times(date).rows.find{it.stop.id==a.id}?.finish?.clockAt(day.zone)?:day.start?:"08:30"
    }
    val allowed=remember(t.bookId,t.walkPreference){mutableMapOf<RouteQuery,List<RouteAnswer>>()}
    val first=place(a.endpoint)
    val last=place(b.place)
    val endRevision=p.orders.flatMap{it.segments}.find{it.id==a.segment}?.destinationRev
    val ids=listOf(if(a.exitPlace==null)a.revision else endRevision,b.revision)
    val ends by key(first,last,ids){produceState<List<RouteSite>>(emptyList()) {
        value=listOf(vm.travel.routeSite(first,ids[0]),vm.travel.routeSite(last,ids[1]))
    }}
    val start=ends.getOrNull(0)?.endpoint
    val end=ends.getOrNull(1)?.endpoint
    var error by remember{mutableStateOf<Throwable?>(null)}
    var answers by remember{mutableStateOf<List<RouteAnswer>?>(null)}
    var busy by remember{mutableStateOf(false)}
    TravelPage(word("比较路线","経路を比較"),close){
        YText((first?.fields?.name?:a.title)+" → "+b.title,18)
        f.choice("mode",word("方式","移動手段"),listOf("WALK" to word("步行","徒歩"),"DRIVE" to word("驾车","車"),
            "BICYCLE" to word("自行车","自転車"),"TRANSIT" to word("公共交通","公共交通")))
        val mode=RouteMode.valueOf(f["mode"])
        if(mode==RouteMode.TRANSIT){
            f.toggle("arrival",word("按抵达时间","到着時刻指定"))
            YLink(travelText(R.string.travel_timetable),{show("transit",target)})
        }
        f.field("at",date+" · "+day.zone,hint="HH:mm")
        val at=runCatching{Stamp(date,f["at"],day.zone).instant}.getOrNull()
        val query=if(start!=null && end!=null && at!=null)RouteQuery(start,end,mode,at,mode==RouteMode.TRANSIT && f.yes("arrival"))else null
        val issue=ends.firstNotNullOfOrNull{it.problem}?:query?.googleProblem(vm.repository.clock.instant())
        LaunchedEffect(query){answers=null;error=null}
        if(ends.isEmpty())return@TravelPage
        if(query==null || issue!=null)RouteNotice(issue,ends)
        else if(BuildConfig.TRAVEL_ROUTES.isEmpty())YText(blockedRoute(),modifier=Modifier.testTag("route-disabled"))
        else YButton(word("发送端点查路线","両地点を送信して検索"),{scope.launch{
            busy=true
            try{answers=allowed.getOrPut(query){withContext(Dispatchers.IO){api.routes(query,vm.repository.clock.instant(),t.walkPreference=="LESS")}}}
            catch(e:Exception){error=e}finally{busy=false}
        }},enabled=!busy)
        if(error!=null)YText(failure(error))
        if(answers?.isEmpty()==true)YText(word("未找到路线","該当経路なし"))
        answers.orEmpty().forEach{answer->
            TripCard {
                val previous=p.moves.find{it.active && it.pair==(a.id to b.id)}
                val minutes=previous?.ride
                val prior=p.costs.firstOrNull{it.target==previous?.id}?.amount
                if(minutes!=null)FactRow(word("移动分钟","移動時間"),"$minutes → "+(answer.seconds+59)/60)
                if(prior!=null)FactRow(word("费用","費用"),prior.display()+" → "+(answer.fare?:"—"))
                YText("Google Maps · ${answer.seconds/60} min · ${answer.meters?:"—"} m")
                YText(answer.fare?:word("费用待查","費用未確認"))
                if(mode in listOf(RouteMode.WALK,RouteMode.BICYCLE))YText(word("测试版，可能缺少人行道或自行车道","ベータ版。歩道・自転車道が未収録の場合があります"))
                val lines=answer.steps.filter{it.path.size>1}.map{Line(it.path,2,"",true)}
                if(lines.isNotEmpty() && BuildConfig.TRAVEL_MAPS)GeoMap(emptyList(),lines,Modifier.fillMaxWidth().height(180.dp),remember{Viewport().apply{go(lines.first().points.first())}})
                var cursor=if(query?.arriveBy==true)at?.minusSeconds(answer.seconds)else at
                answer.steps.forEach{step->
                    val depart=step.departure?.let{Instant.parse(it)}
                    val arrive=step.arrival?.let{Instant.parse(it)}
                    val wait=depart?.let{cursor?.untilMinutes(it)}
                    if(wait!=null && wait>0)YText(word("候车 $wait 分钟","待ち $wait 分"))
                    YText(listOfNotNull(step.mode,step.line,step.from,depart?.clockAt(day.zone),step.to,arrive?.clockAt(day.zone),step.duration?.let{"${it/60} min"}).joinToString(" · "))
                    step.agencies.forEach{YText(it,12)}
                    cursor=arrive?:step.duration?.let{cursor?.plusSeconds(it)}
                }
            }
        }
        YLink(travelText(R.string.travel_usage),{show("usage")})
    }
}
@Composable internal fun blockedRoute()=word("服务暂停 · 请核对凭据及费用保障","サービス停止中 · 認証・料金上限を確認")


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
