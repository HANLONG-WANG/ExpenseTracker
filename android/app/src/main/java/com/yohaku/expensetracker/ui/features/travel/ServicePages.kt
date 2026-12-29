package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.*
import kotlin.math.*
import java.time.format.DateTimeFormatter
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


@Composable internal fun services():TravelServices {
    val ctx=LocalContext.current.applicationContext
    val lang=LocalLanguage.current
    return remember(lang){TravelServices(TravelNetwork(ctx),if(lang=="ja")"ja" else "zh-CN")}
}
@Composable internal fun failure(e:Throwable?):String=when(e){
    null->""
    is UsageDenied->blocked(e.reason)
    is TravelHttpError->"HTTP ${e.code}"
    is java.io.IOException->word("网络不可用，保留上次结果","通信できません。前回の結果を保持します")
    else->word("无法取得有效资料","有効な情報を取得できません")
}
@Composable private fun blocked(b:Block)=when(b){
    Block.CONFIGURATION->word("暂停 · 凭据或费用上限未核实","停止中 · 認証または料金上限が未確認")
    Block.CLOCK->word("核对设备时间","端末時刻を確認")
    Block.UNKNOWN->word("暂停 · 用量基数未知","停止中 · 期初の利用量が不明")
    else->word("已达上限","利用上限に到達")
}
@Composable internal fun UsagePage(close:()->Unit){
    val context=LocalContext.current
    var cycle by remember{mutableIntStateOf(0)}
    val views by produceState<List<UsageView>>(emptyList(),cycle){value=withContext(Dispatchers.IO){TravelMeter.get(context).views()}}
    var edit by remember{mutableStateOf<UsageView?>(null)}
    val scope=rememberCoroutineScope()
    val theme=LocalYohaku.current
    TravelPage(travelText(R.string.travel_usage),close) {
        TripCard(Modifier.fillMaxWidth()){
            FactRow(word("本机预计 · 全部账本","端末上の推定 · 全帳簿"),word("仅免费额度","無料枠のみ"))
            FactRow(word("本机请求","端末のリクエスト"),views.sumOf{it.month.requests}.toString())
            val verified=views.mapNotNull{it.checked}.maxOrNull()
            FactRow(word("最近核对","最終確認"),verified?.atZone(ZoneId.systemDefault())?.format(DateTimeFormatter.ofPattern("MM.dd HH:mm z"))?:word("未核对","未確認"))
        }
        val names=mapOf("MAP" to word("普通地图","標準地図"),"NEARBY" to word("附近搜索","周辺検索"),
            "TEXT" to word("文字搜索","テキスト検索"),"COMPLETE" to word("自动补全","入力補完"),
            "DETAILS" to word("地点详情","場所の詳細"),"PHOTO" to word("照片","写真"),"PHOTO_BYTES" to word("图片传输","画像転送"),
            "ROUTE" to word("路线","経路"),"MATRIX" to word("矩阵元素","行列要素"),"FORECAST" to "Open-Meteo","GTFS" to "GTFS")
        views.groupBy{it.sku.method}.entries.forEachIndexed{i,(method,items)->
            TravelSection((i+1).toString(),names.getValue(method))
            TravelGroup{items.forEach{v->
                val s=v.sku
                val available=v.month.remaining(v.limit)
                val label=when(s.name.substringAfter('_',"")){
                    "REVIEWS"->word("含评价","クチコミ含む")
                    "ID"->"ID"
                    "ENTERPRISE"->"Enterprise"
                    "PRO"->"Pro"
                    "BASE"->"Essentials"
                    else->when(s){
                        Sku.MAP->"Maps SDK"
                        Sku.COMPLETE->"Autocomplete"
                        Sku.PHOTO->"Place Photos"
                        Sku.GTFS->"GTFS-JP · しおかぜライン"
                        Sku.FORECAST->word("滚动 31 天","直近 31 日")
                        Sku.PHOTO_BYTES->"Google Maps"
                        else->s.name
                    }
                }
                val balance=if(s.monthly==null)word("本机可观察次数","端末で確認できた回数") else
                    word("预计余量 ","推定残量 ")+(available?.toString()?:word("未知","不明"))+" / "+v.limit
                if(available!=null && v.limit>0 && available<=v.limit/10)YText(word("接近上限","上限に近づいています"),color=theme.warm)
                YListRow(label,Modifier.testTag("usage-"+s.name),
                    value=word("${v.month.requests} 次","${v.month.requests} 回"),
                    note=balance+" · "+word("已用 ${v.month.used-v.month.reserved} · 预占 ${v.month.reserved}","使用 ${v.month.used-v.month.reserved} · 確保 ${v.month.reserved}")+
                        (v.block?.let{"\n"+blocked(it)}?:""),onClick={edit=v},below={
                if(s.monthly!=null){
                    val bar=if(theme.id=="objects")CircleShape else RectangleShape
                    Box(Modifier.fillMaxWidth().height(if(theme.id=="journal")3.dp else 5.dp).background(theme.line,bar)){
                        if(available!=null && v.limit>0)Box(Modifier.fillMaxHeight().fillMaxWidth((v.month.used.toFloat()/v.limit).coerceIn(0f,1f)).background(theme.accent,bar))
                        else if(available==null)Canvas(Modifier.matchParentSize()){
                            for(i in 0..(size.width/10.dp.toPx()).toInt()){
                                val x=i*10.dp.toPx();drawLine(theme.muted,Offset(x,size.height),Offset(x+size.height,0f),1.dp.toPx())
                            }
                        }
                    }
                }
                })
            }}
        }
    }
    edit?.let{v->
        val sku=v.sku
        val f=fields(sku){this["cap"]=v.limit.toString()}
        var bad by remember{mutableStateOf(false)}
        YSheet(sku.name,{edit=null}){
            if(sku==Sku.FORECAST)YText(word("滚动窗口 · 分钟、小时、24 小时、31 天","直近の1分・1時間・24時間・31日"))
            else if(sku.google)YText("America/Los_Angeles · "+v.reset.atZone(UsagePeriod.pacific).toLocalDate()+" 00:00")
            YText(word("今日用量 ","本日の利用 ")+v.day.used+(v.daily?.let{" / $it"}?:""))
            YText(word("最近核对 ","最終確認 ")+(v.checked?.atZone(ZoneId.systemDefault())?.format(DateTimeFormatter.ofPattern("MM.dd HH:mm z"))?:word("未核对","未確認")))
            v.masks.forEach{YText(it,13)}
            if(sku.monthly!=null){
                f.field("cap",word("本机月限","端末の月間上限"),true)
                if(sku.google){
                    f.toggle("base",word("已核对全部项目和设备","全プロジェクト・端末を確認済み"))
                    if(f.yes("base")){
                        YText(word("包含当前已发送请求，未结请求请勿确认","送信済み分を含め、未確定なら確認しないでください"))
                        YText(word("最低累计 · 本月 ${v.month.used} / 今日 ${v.day.used}","累計の下限 · 今月 ${v.month.used} / 本日 ${v.day.used}"),13)
                        f.field("month",word("本月累计","今月の累計"),true)
                        f.field("day",word("今日累计","本日の累計"),true)
                    }
                }
                if(bad)YText(word("请核对用量和在途请求","利用量と処理中のリクエストを確認"),color=theme.warm)
                YButton(word("保存","保存"),{scope.launch{
                    try {
                        val cap=f["cap"].toInt()
                        require(cap in 0..sku.monthly)
                        withContext(Dispatchers.IO){
                            val meter=TravelMeter.get(context)
                            if(f.yes("base"))meter.confirm(sku,f["month"].toInt(),f["day"].toInt())
                            meter.limit(sku,cap)
                        }
                        cycle++;edit=null
                    }catch(e:IllegalArgumentException){bad=true}
                }},primary=true)
            }
        }
    }
}

private fun forecastKey(book:String,date:String,city:City?,revision:String?,zone:ZoneId)=
    listOf(book,date,city?.id,city?.coordVersion,city?.rev,revision,zone).joinToString("/")

@Composable internal fun PlanUi.cityForecast(city:City?,date:String):Forecast? {
    val lat=city?.latE7?:return null
    val permissions=city.coordUses.split(',')
    if("WEATHER" !in permissions)return null
    val context=LocalContext.current
    val point=GeoPoint(lat/1e7,city.lngE7!!/1e7)
    val id=forecastKey(t.bookId,date,city,null,ZoneId.of(city.zoneId))+"/"+permissions+"/"+point
    val open=stack.value.any{it.substringBefore('|')=="weather"}
    return key(id){
        produceState<Forecast?>(null,open){
            if(!open)value=withContext(Dispatchers.IO){ForecastCache(context,id).read()}
        }.value
    }
}

internal fun City.daySun(date:String):Daylight? {
    val lat=latE7?:return null
    if("SUN" !in coordUses.split(','))return null
    return daylight(GeoPoint(lat/1e7,lngE7!!/1e7),LocalDate.parse(date),ZoneId.of(zoneId))
}

@Composable internal fun Forecast.skyLabel()=when(code){
    0,1->word("晴","晴れ");2,3->word("多云","曇り");45,48->word("雾","霧")
    in 71..77,85,86->word("雪","雪");in 51..67,in 80..82->word("雨","雨");in 95..99->word("雷雨","雷雨")
    else->"—"
}

@Composable internal fun PlanUi.Weather(){
    val api=services()
    val f=fields(date,editing=false){this["site"]=dayCity(day)?.id.orEmpty()}
    val all=scopedPlaces("")
    val city=cities.find{it.id==f["site"]}
    val place=all.find{it.place.id==f["site"]}
    val zone=ZoneId.of(city?.zoneId?:cities.find{it.id==place?.place?.cityId}?.zoneId?:day.zone)
    val key=forecastKey(t.bookId,date,city,place?.place?.currentRevisionId,zone)
    val sources by remember(t.bookId){vm.travel.places.coords(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val source=sources.find{it.revisionId==place?.place?.currentRevisionId}
    val point=city?.latE7?.let{GeoPoint(it/1e7,city.lngE7!!/1e7)}?:place?.fields?.geo()
    val permissions=city?.coordUses?.split(',')?:source?.uses?.split(',').orEmpty()
    val independent=city!=null || source?.origin in setOf("USER","OPEN")
    val dateLocal=LocalDate.parse(date)
    val today=LocalDate.now(vm.repository.clock.withZone(zone))
    val sun=remember(point,date,zone,permissions){if(point!=null && independent &&
        (city==null && "LOCAL" in permissions || "SUN" in permissions))daylight(point,dateLocal,zone) else null}
    val context=LocalContext.current
    val cache=remember(key,permissions,point){ForecastCache(context,key+"/"+permissions+"/"+point)}
    val cached=remember(cache){mutableStateOf<Forecast?>(null)}
    LaunchedEffect(cache){
        cached.value=withContext(Dispatchers.IO){cache.read()}
    }
    val scope=rememberCoroutineScope()
    var error by remember(key){mutableStateOf<Throwable?>(null)}
    var busy by remember(key){mutableStateOf(false)}
    val theme=LocalYohaku.current
    TravelPage(travelText(R.string.travel_weather),close){
        Row(Modifier.horizontalScroll(rememberScrollState())){p.days.forEach{d->YRadioChip(label(d.date),date==d.date,{select(d.date)})}}
        f.choice("site",word("预报位置","予報地点"),cities.map{it.id to it.displayName()}+all.map{it.place.id to it.fields.name})
        val available=independent && point!=null && "WEATHER" in permissions
        val forecast=cached.value?.takeIf{available}
        val art=if(city?.sourceCityKey=="Q242108")"CANAL" else "CITY"
        val location=city?.displayName()?:place?.fields?.name.orEmpty()
        @Composable fun headline(modifier:Modifier,ink:Color=theme.ink){
            Column(modifier){
                YText(date+" · "+zone.id,12,color=ink)
                YText(location,theme.type.title,color=ink)
                if(forecast!=null){
                    val sky=forecast.skyLabel()
                    YText(sky+"  "+(forecast.low?:"—")+"° / "+(forecast.high?:"—")+"°",19,color=ink,number=true)
                    YText(word("降水概率 ","降水確率 ")+(forecast.rain?.let{"$it%"}?:"—"),14,color=ink)
                }
            }
        }
        when(theme.id){
            "magazine"->Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)){
                TripArt(art,Modifier.matchParentSize())
                headline(Modifier.fillMaxWidth().background(Color.Black.copy(.48f)).padding(15.dp),Color.White)
            }
            "journal"->TripCard(Modifier.fillMaxWidth()){Row(verticalAlignment=Alignment.CenterVertically){
                headline(Modifier.weight(1f));TripArt(art,Modifier.width(102.dp).height(118.dp).rotate(3f))
            }}
            else->TripCard(Modifier.fillMaxWidth()){Row(verticalAlignment=Alignment.CenterVertically){
                TripArt(art,Modifier.width(96.dp).height(96.dp));headline(Modifier.weight(1f).padding(start=10.dp))
            }}
        }
        TripCard(Modifier.fillMaxWidth()){
            if(city!=null)YText(word("市中心估算","市中心の推定"),13,color=theme.muted)
            if(forecast!=null){
                if(forecast.hours.isNotEmpty())Conditions(forecast)
                YText((if(now>=forecast.expires.toEpochMilli())word("已过期 · ","期限切れ · ")else "")+
                    word("取得 ","取得 ")+forecast.fetched.atZone(zone).format(DateTimeFormatter.ofPattern("MM.dd HH:mm z")),13)
                val uri=LocalUriHandler.current
                FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    YLink("Open-Meteo",{uri.openUri("https://open-meteo.com/")})
                    YLink("CC BY 4.0 · "+word("已整理","加工済み"),{uri.openUri("https://creativecommons.org/licenses/by/4.0/")})
                }
            }
            when{
                !available->YText(word("缺少可用于天气的独立坐标","天気に使える独自の座標なし"))
                dateLocal !in today..today.plusDays(15)->YText(word("超出预报期 · 待查","予報期間外 · 未確認"))
                else->YButton(if(busy)word("正在查询","取得中")else word("发送坐标查天气","座標を送信して取得"),{scope.launch{
                    busy=true;error=null
                    try {
                        val data=withContext(Dispatchers.IO){api.forecast(MapEndpoint(point,city?.country,setOf(TravelService.FORECAST)),dateLocal,zone,vm.repository.clock.instant())}
                        cached.value=data;withContext(Dispatchers.IO){cache.write(data)}
                    }catch(e:Exception){error=e}finally{busy=false}
                }},enabled=!busy)
            }
            if(error!=null)YText(failure(error),color=theme.warm)
        }
        TravelSection("01",word("日照估算","日の出・日の入りの推定"))
        if(sun!=null)TravelGroup{
            fun time(x:ZonedDateTime?)=x?.plusSeconds(30)?.toLocalTime()?.withNano(0)?.withSecond(0)?.toString()
            val none=word("当日无","当日なし")
            if(sun.rise!=null && sun.set!=null)SunArc(sun,vm.repository.clock.instant())
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                YText(word("日出 ","日の出 ")+(time(sun.rise)?:none))
                YText(word("日落 ","日の入り ")+(time(sun.set)?:none))
            }
            if(sun.set!=null){
                f.field("eta",word("日落拍摄 · 预计抵达","夕景撮影 · 到着予定"),hint="HH:mm")
                val eta=runCatching{LocalTime.parse(f["eta"])}.getOrNull()
                if(eta!=null) {
                    val gap=Duration.between(dateLocal.atTime(eta).atZone(zone),sun.set).toMinutes()
                    YText(if(gap>=0)word("余 $gap 分钟","余裕 $gap 分")else word("晚 ${-gap} 分钟","${-gap} 分遅れ"))
                    val title=word("日落拍摄","夕景撮影")
                    YButton(word("加入当天","この日に追加"),{propose{p.insert(Stop(date=date,title=title,mode="FLEX",time=eta.toString(),
                        zone=zone.id,minutes=20,place=place?.place?.id,revision=place?.place?.currentRevisionId))}})
                }
            }
        }else YText(word("缺少独立坐标","独自の座標なし"))
        YLink(word("对比晴雨方案","晴天・雨天プランを比較"),{show("alt")})
        YLink(travelText(R.string.travel_usage),{show("usage")})
    }
}

@Composable private fun Conditions(forecast:Forecast){
    val t=LocalYohaku.current
    var hourly by rememberSaveable{mutableStateOf(false)}
    val indices=forecast.hours.indices.filter{hourly || it%3==0 && it>=6}.ifEmpty{forecast.hours.indices.toList()}
    val high=forecast.hours.mapNotNull{it.second}.maxOrNull()?:0.0
    val low=forecast.hours.mapNotNull{it.second}.minOrNull()?:0.0
    val scale=LocalDensity.current.fontScale
    val width=48.dp*scale
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("weather-chart")){
        val column=maxWidth/min(indices.size,max(1,(maxWidth/width).toInt()))
        Box(Modifier.horizontalScroll(rememberScrollState())){
            Column(Modifier.width(column*indices.size)){
                Canvas(Modifier.fillMaxWidth().height(64.dp)){
                    val dash=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))
                    for(i in 0..2)drawLine(t.line,Offset(0f,i*size.height/2),Offset(size.width,i*size.height/2),pathEffect=dash)
                    var previous:Offset?=null
                    indices.forEachIndexed{i,index->
                        val value=forecast.hours[index].second
                        if(value==null)previous=null else{
                            val point=Offset(column.toPx()*(i+.5f),size.height*(.85f-.7f*((value-low)/max(1.0,high-low)).toFloat()))
                            previous?.let{drawLine(t.accent,it,point,2.dp.toPx(),pathEffect=if(t.id=="journal")dash else null)}
                            drawCircle(t.accent,4.dp.toPx(),point);drawCircle(t.surface,2.dp.toPx(),point)
                            previous=point
                        }
                    }
                }
                Row{indices.forEach{index->
                    val (hour,temp)=forecast.hours[index]
                    val chance=forecast.precipitation.getOrNull(index)
                    Column(Modifier.width(column),horizontalAlignment=Alignment.CenterHorizontally){
                        YText(temp?.let{"${it.roundToInt()}°"}?:"—",14,number=true,bold=true)
                        Box(Modifier.height(36.dp),contentAlignment=Alignment.BottomCenter){
                            if(chance!=null)Box(Modifier.width(18.dp).fillMaxHeight((chance/100f).coerceIn(0f,1f))
                                .background(t.accent.copy(.35f),if(t.id=="objects")CircleShape else RectangleShape))
                        }
                        YText(chance?.let{"$it%"}?:"—",13,color=t.accent)
                        YText(hour,12,color=t.muted)
                    }
                }}
            }
        }
    }
    YLink(if(hourly)word("每三小时","3時間ごと")else word("逐小时","1時間ごと"),{hourly=!hourly})
}

@Composable private fun SunArc(sun:Daylight,now:Instant){
    val t=LocalYohaku.current
    val from=sun.rise!!.toInstant()
    val to=sun.set!!.toInstant()
    if(from>=to)return
    val progress=if(now in from..to)Duration.between(from,now).seconds.toFloat()/Duration.between(from,to).seconds else .5f
    Canvas(Modifier.fillMaxWidth().height(78.dp).testTag("sun-arc")){
        val h=size.height-5.dp.toPx()
        val w=size.width
        val x=10.dp.toPx()
        val path=Path().apply{moveTo(x,h);quadraticTo(w/2,2*18.dp.toPx()-h,w-x,h)}
        val mountains=Path().apply{moveTo(x,h);lineTo(w*.28f,h*.58f);lineTo(w*.44f,h*.8f);lineTo(w*.63f,h*.44f);lineTo(w-x,h);close()}
        drawPath(mountains,t.line.copy(.7f));drawLine(t.accent,Offset(x,h),Offset(w-x,h),1.dp.toPx())
        drawPath(path,t.accent,style=Stroke(1.5.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),4.dp.toPx()))))
        drawCircle(t.accent,4.dp.toPx(),Offset(x,h));drawCircle(t.accent,4.dp.toPx(),Offset(w-x,h))
        val center=Offset(x+(w-2*x)*progress,h-4*progress*(1-progress)*(h-18.dp.toPx()))
        drawCircle(Color(0xffffa527),10.dp.toPx(),center)
        repeat(12){i->
            val vector=Offset(cos(i*PI/6).toFloat(),sin(i*PI/6).toFloat())
            drawLine(t.warm,center+vector*12.dp.toPx(),center+vector*16.dp.toPx(),1.dp.toPx())
        }
    }
}
