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
import androidx.room.withTransaction
import com.yohaku.expensetracker.BuildConfig
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

@Composable internal fun SearchPage(vm:AppViewModel,s:BookSnapshot,trip:Trip?,initial:GeoPoint?,close:()->Unit,
    after:String?=null,relink:((FoundPlace,List<LoadedImage>)->Unit)?=null,poi:String?=null,viewport:VisibleBounds?=null,initialRevision:String?=null){
    val plan=LocalPlan.current
    val supplied=LocalPlaceSearch.current
    val api=supplied?:services()
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val b=s.book.id
    val local by remember(b){vm.travel.places.currentLibrary(b)}.collectAsStateWithLifecycle(emptyList())
    val tags by remember(b,trip){vm.travel.places.tags(b,trip?.activityId.orEmpty())}.collectAsStateWithLifecycle(emptyList())
    val f=fields(editing=false){this["radius"]="500";this["type"]="";this["group"]="";this["distance"]="1"}
    var center by remember{mutableStateOf(initial)}
    var centerRevision by remember{mutableStateOf(initialRevision)}
    var bounds by remember{mutableStateOf(viewport)}
    var uncertainty by remember{mutableStateOf<Int?>(null)}
    var area by remember{mutableStateOf<SearchArea?>(null)}
    var rect by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<Throwable?>(null)}
    var busy by remember{mutableStateOf(false)}
    var suggestions by remember{mutableStateOf<List<Pair<String,String>>>(emptyList())}
    var token by remember{mutableStateOf(newKey())}
    var received by remember{mutableStateOf(Instant.EPOCH)}
    var results by remember{mutableStateOf<List<FoundPlace>?>(null)}
    var fetched by remember{mutableStateOf<Instant?>(null)}
    var chosen by remember{mutableStateOf<FoundPlace?>(null)}
    var saved by remember{mutableStateOf<PlaceItem?>(null)}
    var insertion by remember{mutableStateOf(false)}
    var acceptedFormer by remember(chosen){mutableStateOf<FormerReview?>(null)}
    var create by remember{mutableStateOf(false)}
    var usage by remember{mutableStateOf(false)}
    val images=remember{mutableStateListOf<LoadedImage>()}
    val view=remember{Viewport()}
    val radius=f["radius"].toIntOrNull()?.takeIf{it in 1..50000}
    val q=f["q"].trim()
    val parts=q.replace('，',',').split(',')
    val pair=if(parts.size==2)runCatching{GeoPoint(parts[0].trim().toDouble(),parts[1].trim().toDouble())}.getOrNull()else null
    val range=if(radius!=null)center?.let{SearchArea(it,radius,bounds)} else null
    val hasKey=supplied!=null || BuildConfig.TRAVEL_PLACES.isNotEmpty()
    val categories=listOf("convenience_store" to word("便利店","コンビニ"),"supermarket" to word("超市","スーパー"),
        "restaurant" to word("餐厅","レストラン"),"cafe" to word("咖啡","カフェ"),"drugstore" to word("药妆","ドラッグストア"),
        "shopping_mall" to word("购物","買い物"),"tourist_attraction" to word("景点","観光地"),"train_station" to word("车站","駅"),
        "parking" to word("停车场","駐車場"),"public_bathroom" to word("厕所","トイレ"))
    fun request(block:suspend()->Unit){
        if(busy)return
        busy=true;error=null
        scope.launch{try{block()}catch(e:Exception){error=e}finally{busy=false}}
    }
    fun pickRemote(id:String,session:String?=null,reviews:Boolean=false){
        request{
            // Never reuse a terminating token, even if the response is lost.
            suggestions=emptyList();token=newKey()
            val answer=withContext(Dispatchers.IO){api.details(id,session,reviews)}
            if(!reviews)images.clear()
            fetched=vm.repository.clock.instant()
            chosen=answer
        }
    }
    LaunchedEffect(poi){if(poi!=null && hasKey)pickRemote(poi)}
    val filter=f["group"]
    val cities by remember(b){vm.travel.dao.cities(b)}.collectAsStateWithLifecycle(emptyList())
    val listings by remember(b){vm.travel.places.listings(b)}.collectAsStateWithLifecycle(emptyList())
    val typeLabel=categories.find{it.first==f["type"]}?.second
    val moment=vm.repository.clock.instant()
    val targetTime=f["target"].takeIf{it.isNotBlank()}?.let{runCatching{LocalTime.parse(it)}.getOrNull()}
    val evaluate=f.yes("open") || targetTime!=null
    val evidence by produceState<Map<String,OperatingEvidence?>>(emptyMap(),local,listings,evaluate,plan?.day?.zone){
        value=if(!evaluate)emptyMap() else {
            val ids=local.filter{v->listings.any{it.placeId==v.place.id}}.map{it.place.currentRevisionId}
            ids.chunked(400).flatMap{vm.travel.places.pinned(b,it)}.associate{it.id to vm.travel.evidence(it,plan?.day?.zone?:ZoneId.systemDefault().id)}
        }
    }
    fun isOpen(item:PlaceItem,at:Instant):Boolean? {
        val listing=listings.find{it.placeId==item.place.id}
        if(listing?.delisted!=null || listing!=null && item.place.currentRevisionId !in evidence)return null
        if(listing!=null && listing.business!="OPERATIONAL")return if(listing.business.startsWith("CLOSED"))false else null
        val source=evidence[item.place.currentRevisionId]
        val zone=source?.zone?:cities.find{it.id==item.place.cityId}?.zoneId?:plan?.day?.zone?:return null
        val day=at.atZone(ZoneId.of(zone)).toLocalDate().toString()
        val test=Stop(date=day,title=item.fields.name,opens=item.fields.hours,closed=item.fields.closed,business=source)
        val issues=test.business(day,zone,at,at)
        return when{issues.isEmpty()->true;issues.any{it.code==Problem.HOURS}->null;else->false}
    }
    val visible=local.filter{item->
        val field=item.fields
        val match=when(filter){
            "fav"->if(plan==null)item.place.state=="SAVED" else plan.favorites.any{it.placeId==item.place.id}
            "free"->item.place.id !in plan?.scheduled.orEmpty()
            ""->true
            else->tags.any{it.placeId==item.place.id && it.label==filter}
        }
        val category=range==null || typeLabel==null || field.category.equals(f["type"],true) || field.category.contains(typeLabel)
        match && category && (range==null || !f.yes("open") || isOpen(item,moment)==true) && (q.isEmpty() || listOf(field.name,field.localName,field.address,field.category,field.mapUri).any{it.contains(q,true)}) &&
            (range==null || field.geo()?.let{range.bounds?.contains(it)?: (it.metersTo(range.center)<=range.radius)}==true)
    }.sortedBy{if(f.yes("distance"))center?.let{c->it.fields.geo()?.metersTo(c)} else null}
    val selected=chosen
    val centerName=center?.let{"%.5f, %.5f".format(java.util.Locale.ROOT,it.lat,it.lon)}
    TravelPage(if(initial!=null)travelText(R.string.travel_nearby)else word("搜索地点","スポット検索"),close){
        val focus=LocalFocusManager.current
        val keyboard=LocalSoftwareKeyboardController.current
        val online=results
        var advanced by rememberSaveable{mutableStateOf(false)}
        if(range!=null || online!=null){
            val remote=online!=null && BuildConfig.TRAVEL_MAPS
            val pins=if(remote)online.mapIndexedNotNull{i,r->r.fields.geo()?.let{Pin(r.id,r.fields.name,(i+1).toString(),it)}}
                else visible.mapIndexedNotNull{i,r->r.fields.geo()?.let{Pin(r.place.id,r.fields.name,(i+1).toString(),it)}}
            val name=local.find{it.fields.geo()==center}?.fields?.name?:centerName
            if(name!=null)Row(verticalAlignment=Alignment.CenterVertically){
                YText(name+" · "+if(bounds!=null)word("当前视野","表示範囲") else "${f["radius"]} m",16,Modifier.weight(1f),bold=true)
                YLink(if(advanced)word("收起","閉じる")else word("更换中心","中心を変更"),{advanced=!advanced})
            }
            Box{
                GeoMap(pins,emptyList(),Modifier.fillMaxWidth().height(203.dp),view,if(remote)area else range,
                    controls=true,rectangle=if(remote)rect else bounds!=null,onPin={pin->if(remote)pickRemote(pin.key)else saved=visible.first{it.place.id==pin.key}})
                Column(Modifier.align(Alignment.TopEnd).padding(8.dp).background(LocalYohaku.current.surface,RoundedCornerShape(8.dp))){
                    YIconButton("add",word("放大","拡大"),{view.scale(1.6f)})
                    YIconButton("minus",word("缩小","縮小"),{view.scale(.625f)})
                }
            }
            if(view.moved && view.center!=null)YLink(word("搜索此区域","このエリアを検索"),{centerRevision=null;center=view.center;bounds=view.bounds;view.moved=false;f["center"]="";uncertainty=null;results=null})
        }
        Box(Modifier.testTag("place-query")){YSearch(word("名称、地址、坐标或链接","名称・住所・座標・リンク"),f["q"],{f["q"]=it;suggestions=emptyList();results=null;token=if(it.isBlank())newKey()else token})}
        if(hasKey && q.isNotBlank() && pair==null && !q.startsWith("https://")) {
            UsageWarnings(Sku.COMPLETE,Sku.DETAILS_REVIEWS)
            YLink(word("补全名称","候補を表示"),{
                val source=centerRevision
                request{
                    vm.travel.checkSearchCenter(b,source,range)
                    val session=token
                    val answer=withContext(Dispatchers.IO){api.complete(q,session,range)}
                    if(token==session && f["q"].trim()==q)suggestions=answer
                }
            })
            suggestions.forEach{(id,name)->YListRow(name,onClick={pickRemote(id,token)})}
        }
        if(pair!=null)YListRow(q,onClick={f["center"]="";centerRevision=null;bounds=null;center=pair;view.go(pair);f["q"]=""})
        if(q.startsWith("https://")){
            val match by produceState<PlaceItem?>(null,b,q,local){value=vm.travel.knownMapLink(b,q,local)}
            match?.takeIf{it.place.bookId==b}?.let{v->YListRow(v.fields.name,note=v.fields.address,onClick={saved=v})}
            YButton(word("原样保存链接","リンクをそのまま保存"),{
                vm.execute(close){vm.travel.adopt(Incoming(newKey(),emptyList(),q),trip?.target()?:FileTarget(b))}
            })
        }
        val centers=local.filter{it.fields.geo()!=null}
        if(range==null || advanced){
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Locate(vm){point,accuracy->f["center"]="";centerRevision=null;bounds=null;center=point;view.go(point);uncertainty=accuracy}
            YLink(word("手填","手入力"),{create=true})
            if(plan!=null)YLink(word("个人地点库","個人ライブラリ"),{close();plan.clear();vm.navigate("places/"+b)})
            if(plan!=null)YLink(word("落针","ピンを置く"),{plan.map.manualPin=true;plan.map.pin=pair;plan.show("pin")},Modifier.testTag("search-pin"))
            if(center!=null)YLink(word("不限区域","地域指定なし"),{f["center"]="";centerRevision=null;bounds=null;center=null;area=null;view.go(null);uncertainty=null})
        }
        if(centers.isNotEmpty())TravelChoice(word("指定中心","中心を指定"),f["center"],listOf("" to (centerName?:word("选择地点","地点を選択")))+
            centers.map{it.place.id to it.fields.name}){key->
            val selectedCenter=centers.find{it.place.id==key}
            centerRevision=selectedCenter?.place?.currentRevisionId
            f["center"]=key;bounds=null;center=selectedCenter?.fields?.geo();view.go(center);uncertainty=null;results=null
        }
        }
        if(center!=null){
            if(centers.isEmpty() || f["center"].isNotEmpty() || uncertainty!=null)YText(centerName.orEmpty()+(uncertainty?.let{" ± $it m"}?:""),13)
            Row(Modifier.horizontalScroll(rememberScrollState())){
                listOf("300","500","1000").forEach{r->YRadioChip("$r m",bounds==null && f["radius"]==r,{bounds=null;f["radius"]=r})}
                YToggleChip(word("自定","指定"),f.yes("custom"),{bounds=null;f["custom"]=if(f.yes("custom"))"0" else "1"})
            }
            if(f.yes("custom"))f.field("radius",word("半径","半径")+" · m",true)
            Row(Modifier.horizontalScroll(rememberScrollState())){
                YRadioChip(word("全部","すべて"),f["type"].isBlank(),{f["type"]=""})
                categories.forEach{(key,title)->
                YRadioChip(title,f["type"]==key,{f["type"]=key;f["q"]=""})
            }}
            Row(Modifier.horizontalScroll(rememberScrollState())){
                YRadioChip(word("距离","距離"),f.yes("distance"),{f["distance"]="1"})
                YRadioChip(word("热度","人気"),!f.yes("distance"),{f["distance"]="0"})
                YToggleChip(word("营业中","営業中"),f.yes("open"),{f["open"]=if(f.yes("open"))"0" else "1"})
            }
        }
        if(center!=null && plan!=null){
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                YLink(plan.label(plan.date)+" · "+word("目标时刻","予定時刻")+f["target"],{f["timing"]=if(f.yes("timing"))"0" else "1"})
                YLink(word("筛选","絞り込み")+" · "+visible.size,{f["filters"]=if(f.yes("filters"))"0" else "1"})
            }
            if(f.yes("timing"))f.field("target",word("目标时刻","予定時刻"),hint="HH:mm")
        }
        @Composable fun LocalFilters(){
            TravelSection(if(online==null)"01" else "02",word("本机地点","保存した場所"))
            if(center==null || plan==null || f.yes("filters"))f.choice("group",word("筛选","絞り込み"),listOf("" to word("全部","すべて"),"fav" to word("收藏","保存済み"),"free" to word("未安排","未定"))+
                tags.map{it.label}.distinct().map{it to it})
            if(visible.isEmpty())YText(word("暂无匹配地点","該当する場所がありません"))
        }
        @Composable fun LocalMatches(page:List<PlaceItem>){
            page.forEach{v->
                val distance=center?.let{v.fields.geo()?.metersTo(it)?.roundToInt()}
                val target=targetTime?.let{time->plan?.let{ui->
                    val zone=evidence[v.place.currentRevisionId]?.zone?:cities.find{it.id==v.place.cityId}?.zoneId?:ui.day.zone
                    LocalDate.parse(ui.date).atTime(time).atZone(ZoneId.of(zone)).toInstant()
                }}
                val timing=if(target==null)"" else when(isOpen(v,target)){
                    true->word("常规时段内","通常営業時間内")
                    false->word("可能未营业","営業時間外の可能性")
                    null->word("营业待查","営業時間未確認")
                }
                val revision=v.place.currentRevisionId
                val extra by produceState<PlaceExtra?>(null,revision){value=vm.travel.places.detail(b,revision)?.decode()}
                val photo by produceState<Asset?>(null,revision){value=vm.travel.places.familyAssets(b,v.place.id).firstOrNull{
                    (it.activityId==null || it.activityId==trip?.activityId) && it.mime.startsWith("image/")
                }}
                NearbyRow(vm,v.fields,extra,photo,listOfNotNull(distance?.let{word("直线 $it m","直線 $it m")},timing.opt()).joinToString(" · "),
                    "near-"+v.place.id){saved=v}
                ListingBadge(vm,b,v.place.id)
            }
        }
        val leading=if(hasKey)3 else visible.size
        if(online==null){
            LocalFilters()
            LocalMatches(visible.take(leading))
        }
        val keyword=if((f.yes("open") || bounds!=null) && q.isBlank())typeLabel.orEmpty() else q
        if(bounds!=null)YText(word("当前视野 · 矩形范围","表示エリア · 矩形範囲"),13)
        else if(center!=null && hasKey)YText(if(keyword.isNotEmpty())word("文字搜索 · 矩形范围","テキスト検索 · 矩形範囲")else word("分类搜索 · 圆形范围","種類別検索 · 円形範囲"),13)
        if(hasKey){
            var options by rememberSaveable{mutableStateOf(false)}
            val extras=listOfNotNull(if(f.yes("ratings"))word("评分","評価")else null,
                if(f.yes("hours"))word("营业时段","営業時間")else null)
            YDisclosure(word("Google Maps 选项","Google Maps オプション"),options,{options=!options},
                summary=if(extras.isEmpty())"" else extras.joinToString(" · ")+" · Enterprise"){
                f.toggle("ratings",word("含评分 · Enterprise","評価付き · Enterprise"))
                f.toggle("hours",word("含营业时段 · Enterprise","営業時間付き · Enterprise"))
                YLink(travelText(R.string.travel_usage),{usage=true})
            }
        }
        if(hasKey){
            val enterprise=f.yes("ratings") || f.yes("hours")
            val searchSku=if(keyword.isBlank() && range!=null){
                if(enterprise)Sku.NEARBY_ENTERPRISE else Sku.NEARBY_PRO
            }else if(enterprise)Sku.TEXT_ENTERPRISE else Sku.TEXT_PRO
            UsageWarnings(searchSku,Sku.DETAILS_ENTERPRISE,Sku.PHOTO)
        }
        if(!hasKey)YText(placesUnavailable(),13)
        else if(!q.startsWith("https://"))YButton(if(busy)word("正在查询","検索中")else word("搜索 Google Maps","Google Maps で検索"),{
            keyboard?.hide()
            focus.clearFocus()
            val region=range
            val source=centerRevision
            request{
                vm.travel.checkSearchCenter(b,source,region)
                val type=f["type"].ifEmpty{null}
                val distance=f.yes("distance")
                val open=f.yes("open")
                val ratings=f.yes("ratings")
                val hours=f.yes("hours")
                val found=withContext(Dispatchers.IO){api.search(keyword,type,region,distance,open,ratings,hours)}
                received=vm.repository.clock.instant()
                area=region;rect=keyword.isNotBlank();results=found;view.go(null)
            }
        },Modifier.testTag("place-remote-search"),enabled=!busy && (center==null || range!=null) && (keyword.isNotBlank() || range!=null && bounds==null && !f.yes("open")))
        if(error!=null)YText(failure(error))
        if(!hasKey)YLink(travelText(R.string.travel_usage),{usage=true})
        if(online!=null){
            TravelSection("01","Google Maps")
            if(online.isEmpty())YText(word("无匹配结果","該当なし"))
            for(r in online) {
                val info=remember(r,area,received,plan?.date,targetTime){
                    r.searchEvidence(area?.center,received,plan?.date,targetTime)
                }
                val nowLabel=when(info.atFetch){
                    true->word("查询时营业","検索時営業中")
                    false->word("查询时未营业","検索時営業時間外")
                    null->word("营业待查","営業時間未確認")
                }
                val targetLabel=if(targetTime==null)null else targetTime.toString()+" "+when(info.atTarget){
                    true->if(info.weekly)word("常规时段内","通常営業時間内")else word("预计营业","営業予定")
                    false->word("可能未营业","営業時間外の可能性")
                    null->word("待查","未確認")
                }
                val label=listOfNotNull(info.metres?.let{word("直线 $it m","直線 $it m")},nowLabel,targetLabel)
                NearbyRow(vm,r.fields,r.extra,null,label.joinToString(" · "),"online-"+r.id){pickRemote(r.id)}
                key(r.id){
                    val loaded=remember{mutableStateListOf<LoadedImage>()}
                    PlacePhotos(r.photos.take(1),loaded){loaded.add(it)}
                }
            }
        }
        if(online!=null){
            LocalFilters()
            LocalMatches(visible)
        }else if(visible.size>leading){
            TravelSection("02",word("更多本机地点","その他の保存した場所"))
            LocalMatches(visible.drop(leading))
        }
    }
    if(create)PlaceEditor(s,vm,trip,null,null,emptyList(),null,null,{create=false},{create=false})
    if(usage)UsagePage{usage=false}
    saved?.let{selection->
        val site=s.placeRoot(selection.place.id)
        local.find{it.place.id==site}?.let{v->
            PlaceDetail(s,vm,trip,v,plan?.favorites?.find{it.placeId==site},tags.filter{it.placeId==site},
                modal=true,insertAfter=after?:plan?.map?.searchAfter,close={saved=null})
        }
    }
    if(selected!=null)TravelPage(selected.fields.name,{chosen=null}){
        val fields=selected.fields
        if(fields.address.isNotBlank())YText(fields.address)
        ExtraDetails(selected.extra,fetched,fields.category)
        if(fields.hours.isNotBlank())PlaceHours(fields.hours,true)
        listOf(fields.phone,fields.website).filter{it.isNotBlank()}.forEach{YText(it)}
        if(selected.openNow!=null)YText(if(selected.openNow)word("现在营业中","現在営業中")else word("当前未营业","現在営業時間外"))
        MapActions(vm,Endpoint(fields.name,found=selected),trip=trip){
            PlaceAction("online-near","search",word("附近","周辺"),fields.geo()!=null){
                centerRevision=null;center=fields.geo();bounds=null;view.go(center);chosen=null;results=null;f["q"]="";f["center"]="";uncertainty=null
            }
            PlaceAction("online-website","world",word("官网","公式"),fields.website.startsWith("https://")){openWeb(context,vm,fields.website)}
            PlaceAction("online-phone","phone",word("电话","電話"),fields.phone.isNotBlank()){
                openExternal(context,vm,android.content.Intent(android.content.Intent.ACTION_DIAL,android.net.Uri.fromParts("tel",fields.phone,null)))
            }
        }
        if(fields.mapUri.startsWith("https://"))YLink("Google Maps",{openWeb(context,vm,fields.mapUri)})
        UsageWarnings(Sku.DETAILS_REVIEWS,Sku.PHOTO)
        if(selected.extra.reviews.isEmpty())YLink(word("查看评价","クチコミを見る"),{pickRemote(selected.id,reviews=true)})
        PlacePhotos(selected.photos,images){images+=it}
        if(error!=null)YText(failure(error))
        YText(word("长期保存照片与评价可能与 Google 条款冲突","写真・クチコミの長期保存は Google 規約に抵触する可能性があります"),13)
        if(relink!=null)YButton(word("核对关联","関連付けを確認"),{relink(selected,images.toList())},Modifier.testTag("place-remote-confirm"))
        else{
            var picking by remember(selected){mutableStateOf(false)}
            var match by remember(selected){mutableStateOf<PlaceMatch?>(null)}
            if(local.isNotEmpty())YLink(word("关联到已有地点","保存した場所に連携"),{picking=true},Modifier.testTag("match-existing"))
            if(picking)MatchPicker(vm,b,null,{picking=false}){item->
                picking=false
                vm.execute{match=vm.travel.previewMatch(item,selected)}
            }
            match?.let{MatchPanel(vm,s,trip,it,images.toList(),{match=null},close)}
            val owner=listings.find{it.activeId==selected.id}
            val candidates=if(owner!=null)emptyList() else local.filter{v->
                v.fields.name.equals(fields.name,true) || fields.address.isNotBlank() && fields.address==v.fields.address ||
                    v.fields.geo()?.let{point->fields.geo()?.let{point.metersTo(it)<=30}}==true
            }
            var compare by remember(selected){mutableStateOf(false)}
            var former by remember(selected){mutableStateOf<FormerReview?>(null)}
            fun save(verified:FormerReview?=null){
                val photos=images.toList()
                vm.execute(close){stageSearchPhotos(context,photos){vm.travel.saveSearch(b,selected,trip,verified,it)}}
            }
            var preview by remember(selected){mutableStateOf(false)}
            fun reviewSave(insert:Boolean){
                request{
                    preview=insert
                    val old=if(owner==null)vm.travel.reviewFormer(b,selected)else null
                    when{
                        old!=null->former=old
                        insert->insertion=true
                        candidates.isEmpty()->save()
                        else->compare=true
                    }
                }
            }
            former?.let{old->FormerPanel(vm,s,trip,old,preview,{former=null}){
                if(preview){
                    acceptedFormer=old
                    former=null
                    insertion=true
                }else save(old)
            }}
            if(compare)YSheet(word("可能是同一地点","同じ場所の候補"),{compare=false}){
                for(v in candidates)YListRow(v.fields.name,note=v.fields.address,onClick={
                    compare=false
                    vm.execute{match=vm.travel.previewMatch(v,selected)}
                })
                YButton(word("另存为不同地点","別の場所として保存"),{save()})
            }
            YButton(if(owner==null)word("收藏","保存")else word("复用已保存地点","保存済みの場所を使う"),{
                reviewSave(false)
            },Modifier.testTag("save-online-place"),primary=true)
            if(plan!=null)YButton(word("试排行程","旅程に仮配置"),{reviewSave(true)})
        }
    }
    if(insertion && plan!=null)plan.InsertPage(saved,selected,{insertion=false;acceptedFormer=null},after?:plan.map.searchAfter,images,acceptedFormer)
}

@Composable internal fun PlanUi.PinPage(){
    val point=map.pin
    val f=fields(point){this["lat"]=point?.lat?.toString().orEmpty();this["lon"]=point?.lon?.toString().orEmpty()}
    val q=runCatching{GeoPoint(f["lat"].toDouble(),f["lon"].toDouble())}.getOrNull()
    var selectedCity by rememberSaveable{mutableStateOf<String?>(null)}
    var chooseCity by rememberSaveable{mutableStateOf(false)}
    val city=selectedCity?.let{Json.decodeFromString<City>(it)}?:suggestedCity()
    var mapSelection by rememberSaveable{mutableStateOf(point!=null && !map.manualPin)}
    val selectedRegion=remember(selectedCity){city?.takeIf{selectedCity!=null}?.let{destinationRegion(listOf(it))}}
    val pinView=remember{Viewport()}
    TravelPage(word("地图选点","地図上で指定"),close){
        GeoMap(q?.let{listOf(Pin("pin",f["name"],"＋",it))}.orEmpty(),emptyList(),Modifier.fillMaxWidth().height(220.dp),
            view=pinView,region=selectedRegion,onHold={
                mapSelection=true
                f["lat"]=it.lat.toString()
                f["lon"]=it.lon.toString()
            })
        f.field("name",word("名称","名称"))
        f.field("lat",word("纬度","緯度"))
        f.field("lon",word("经度","経度"))
        if(BuildConfig.TRAVEL_MAPS && mapSelection){
            YText(word("地图落针仅用于本次附近搜索","地図上のピンは今回の周辺検索にのみ使用できます"))
            YLink(word("改用自有坐标","自分の座標を入力"),{
                mapSelection=false
                f["lat"]="";f["lon"]=""
                pinView.go(null)
            })
        }else {
            YListRow(word("城市","都市"),Modifier.testTag("pin-city"),value=city?.displayName()?:word("选择城市","都市を選択"),
                note=city?.subtitle().orEmpty(),onClick={chooseCity=true})
            if(chooseCity)CityPicker(vm,t.bookId,day.zone,emptyList(),{chooseCity=false}){c->
                selectedCity=Json.encodeToString(c);pinView.go(null);chooseCity=false
            }
            YButton(word("保存地点","保存"),{vm.execute(close){
                vm.travel.savePlace(t.bookId,null,PlaceFields(f["name"],latE7=(q!!.lat*1e7).roundToInt(),lngE7=(q.lon*1e7).roundToInt()),
                    Preference(),Tags(),city=city,addTo=t.activityId)
            }},Modifier.testTag("save-pin"),primary=true,enabled=q!=null && f["name"].isNotBlank())
        }
        YButton(travelText(R.string.travel_nearby),{map.near=q;map.nearRevision=null;show("search")},enabled=q!=null)
    }
}

@Composable internal fun PlanUi.InsertPage(local:PlaceItem?,found:FoundPlace?,dismiss:()->Unit,after:String?=null,
    photos:List<LoadedImage> = emptyList(),former:FormerReview?=null){
    val fields=local?.fields?:found?.fields?:return
    val context=LocalContext.current
    val rows=p.stops(date)
    val options=rows.filter{n->n.side!="START" && p.moves.none{it.active && it.to==n.id && it.order!=null}}
    val suggested=after?:map.searchAfter
    val recommended=rows.indexOfFirst{it.id==suggested}.takeIf{it>=0}?.let{rows.getOrNull(it+1)}?.id?:rows.lastOrNull{it.side=="END"}?.id.orEmpty()
    // City corrections update the place and its zone without starting a different insertion.
    val stopId=rememberSaveable(t.tripUuid,date,local?.place?.id,found?.id){newKey()}
    val template=if(local!=null){
        val directory by remember(t.bookId){vm.travel.dao.cities(t.bookId)}.collectAsStateWithLifecycle(cities)
        draft(local,stopId,directory)
    }else Stop(id=stopId,date=date,title=fields.name,minutes=t.stayMinutes,opens=fields.hours)
    val f=com.yohaku.expensetracker.ui.features.travel.fields(stopId){this["before"]=recommended;this["stay"]=template.minutes?.toString().orEmpty()}
    val before=options.find{it.id==f["before"]}
    val replace=before!=null && !p.locked(before) && f.yes("replace")
    val i=before?.let{rows.indexOf(it)}?:rows.size
    val prev=rows.take(i).lastOrNull{!it.skipped && it.geographic}
    val next=rows.drop(i+if(replace)1 else 0).firstOrNull{!it.skipped && it.geographic}
    val replaced=before?.takeIf{replace && !it.skipped && it.geographic}
    fun ride(a:Stop?,b:Stop?)=p.moves.find{it.active && it.from==a?.id && it.to==b?.id}?.ride
    val oldMinutes=if(replaced==null)ride(prev,next)else ride(prev,replaced)?.let{first->ride(replaced,next)?.plus(first)}
    val api=LocalRouteService.current?:services()
    val requests=rememberRouteRequests<WalkQuery,WalkMatrix>(t.bookId,t.tripUuid,api)
    val stay=f["stay"].toIntOrNull()
    val mins1=f["first"].toIntOrNull()
    val mins2=f["last"].toIntOrNull()
    val node=template.copy(minutes=stay,mode=if(stay==null)"ORDER" else "FLEX")
    fun build(n:Stop):Itinerary{
        var plan=withPlace(n,before?.id)
        if(replace)plan=plan.copy(nodes=plan.nodes.filterNot{it.id==before.id})
        if(prev!=null && mins1!=null)plan=plan.withMove(Move(prev.id,n.id,minutes=mins1))
        if(next!=null && mins2!=null)plan=plan.withMove(Move(n.id,next.id,minutes=mins2))
        f["estimate"].toBigDecimalOrNull()?.takeIf{it.signum()>=0 && it.stripTrailingZeros().scale()<=QuoteCurrency.valueOf(p.base).digits && it.precision()<15}?.let{
            val quote=Quote(QuoteCurrency.valueOf(p.base).parse(f["estimate"])).allocate(available.map{it.id},null)
            plan=plan.price(Cost(n.id,n.title,quote),n.id)
        }
        return plan.reconcile()
    }
    val proposed=build(node)
    val delta=if(oldMinutes!=null && mins1!=null && mins2!=null)mins1+mins2-oldMinutes else null
    val calc=proposed.times(date)
    TravelPage(word("试排","仮配置")+" · "+fields.name,dismiss){
        Row(Modifier.horizontalScroll(rememberScrollState())){p.days.forEach{d->YRadioChip(label(d.date),date==d.date,{select(d.date)})}}
        val path=listOfNotNull(prev?.let{place(it.endpoint)?.fields},fields,next?.let{place(it.place)?.fields})
            .mapIndexedNotNull{i,v->v.geo()?.let{Pin("point"+i,v.name,(i+1).toString(),it)}}
        if(path.size>1 && path.size==listOfNotNull(prev,node,next).size)GeoMap(path,listOf(Line(path.map{it.at},p.days.indexOf(day),"")),Modifier.fillMaxWidth().height(135.dp))
        TravelChoice(word("插入到此站前","この予定の前に挿入"),f["before"],options.map{it.id to it.title}+listOf("" to word("末尾","最後"))){
            f["before"]=it;f["replace"]="0";f["first"]="";f["last"]=""
        }
        if(before!=null && !p.locked(before))f.toggle("replace",word("替换此自由站","この自由予定を置き換える"))
        f.field("stay",word("停留分钟","滞在時間（分）"),true)
        f.field("estimate",word("预计开销","予定費用")+" · "+p.base,true)
        if(prev!=null)f.field("first",(place(prev.endpoint)?.fields?.name?:prev.title)+" → "+fields.name+word(" · 步行分钟"," · 徒歩（分）"),true)
        if(next!=null)f.field("last",fields.name+" → "+next.title+word(" · 步行分钟"," · 徒歩（分）"),true)
        if(prev!=null && next!=null){
            WalkComparison(prev,replaced,local,found,next,api,requests)
        }
        TripCard(Modifier.fillMaxWidth().testTag("insert-comparison")) {
            val original=p.times(date).rows
            val combined=calc.rows.map{it.stop}.toMutableList()
            if(replace)combined.add(i.coerceAtMost(combined.size),before)
            Row(Modifier.fillMaxWidth()){
                YText(word("地点","場所"),13,Modifier.weight(1.1f))
                YText(word("原行程","変更前"),13,Modifier.weight(1f))
                YText(word("试排后","変更後"),13,Modifier.weight(1f))
            }
            val waiting=word("等候","待ち")
            fun Timed?.summary():String=if(this==null)"—" else ((eta?:begin)?.clockAt(zone)?:"?")+
                (if(wait>0)"\n$waiting $wait min" else "")+(finish?.let{"\n→ "+it.clockAt(zone)}?:"")
            for(stop in combined){
                val prior=original.find{it.stop.id==stop.id}
                val revised=calc.rows.find{it.stop.id==stop.id}
                Row(Modifier.fillMaxWidth().padding(vertical=4.dp)){
                    YText(stop.title,14,Modifier.weight(1.1f))
                    YText(prior.summary(),14,Modifier.weight(1f))
                    YText(revised.summary(),14,Modifier.weight(1f),color=if(prior!=revised)LocalYohaku.current.warm else LocalYohaku.current.ink)
                }
            }
            FactRow(word("额外移动","移動の増減"),delta?.let{"$it min"}?:word("待查","未確認"))
            FactRow(word("计划费用","予定費用"),cash(p.total(date).total)+" → "+cash(proposed.total(date).total))
            calc.rows.dropWhile{it.stop.id!=node.id}.firstOrNull{it.stop.fixed}?.let{r->
                FactRow(r.stop.title,r.eta?.clockAt(r.zone)?:"—")
            }
            calc.issues.filter{it.warning}.forEach{YText(problem(it))}
        }
        SheetDock{YButton(word("确认加入","旅程に追加"),{
            if(local!=null)propose("BEFORE_REPLACE"){proposed}
            else vm.execute({clear()}){
                val saved=vm.travel.db.withTransaction{
                    val added=vm.travel.saveFound(t.bookId,found!!,reference=true,former=former)
                    val revision=vm.travel.places.pinned(t.bookId,listOf(added.currentRevisionId)).single()
                    val final=build(node.copy(place=added.id,revision=revision.id,title=revision.fields.name))
                    val review=vm.travel.previewPlan(state,final,"BEFORE_REPLACE")
                    require(vm.travel.applyPlan(review))
                    added
                }
                saveImages(context,vm,saved,photos)
            }
        },Modifier.testTag("insert-apply"),primary=true,enabled=(f["estimate"].isBlank() || runCatching{QuoteCurrency.valueOf(p.base).parse(f["estimate"])}.isSuccess && f["estimate"].toBigDecimal().precision()<15) && listOf("stay","first","last").all{f[it].isBlank() || (f[it].toIntOrNull()?:-1)>=0})}
    }
}
@Composable private fun PlanUi.WalkComparison(prev:Stop,replaced:Stop?,middle:PlaceItem?,found:FoundPlace?,next:Stop,
    api:TravelServices,requests:RouteRequests<WalkQuery,WalkMatrix>) {
    val original=place(replaced?.place)
    val from=place(prev.endpoint)
    val to=place(next.place)
    val exit=p.orders.flatMap{it.segments}.find{it.id==prev.segment}?.destinationRev
    val sites by key(from,to,prev,replaced,original,next,middle,found,exit){produceState<List<RouteSite>>(emptyList()) {
        val candidate=if(middle!=null)vm.travel.routeSite(middle,null)
            else if(found?.fields?.geo()==null)RouteSite(null,RouteProblem.MISSING_POINT)
            else found.googleEndpoint()?.let{RouteSite(it)}?:RouteSite(null,RouteProblem.RIGHTS)
        value=listOfNotNull(vm.travel.routeSite(from,if(prev.exitPlace==null)prev.revision else exit),
            replaced?.let{vm.travel.routeSite(original,it.revision)},candidate,
            vm.travel.routeSite(to,next.revision))
    }}
    if(sites.isEmpty())return
    val points=sites.mapNotNull{it.endpoint}
    val planned=p.times(date).rows.find{it.stop.id==prev.id}?.finish
    val clock=vm.repository.clock
    YLink(travelText(R.string.travel_usage),{show("usage")},Modifier.testTag("walk-usage"))
    val issue=sites.firstNotNullOfOrNull{it.problem}?:points.zipWithNext().firstNotNullOfOrNull{(a,b)->
        RouteQuery(a,b,RouteMode.WALK,null).coverageProblem()
    }
    if(issue!=null){RouteNotice(issue,sites);return}
    if(LocalRouteService.current==null && BuildConfig.TRAVEL_ROUTES.isEmpty()){
        YText(blockedRoute(),modifier=Modifier.testTag("walk-disabled"));return
    }
    val departure=if(planned!=null && planned>=clock.instant())planned else {
        val f=fields(prev.id,date,editing=false){this["walkAt"]=day.start?:t.startTime?:"08:30"}
        f.dateTime("walkAt",word("步行出发","徒歩の出発"),date,day.zone)
        runCatching{f.stamp("walkAt",date,day.zone)?.instant}.getOrNull()
    }
    if(departure==null){RouteNotice(null,sites);return}
    if(departure<clock.instant()){RouteNotice(RouteProblem.PAST_DEPARTURE,sites);return}
    val query=WalkQuery(points,departure)
    val units=query.elements
    UsageWarnings(Sku.MATRIX_BASE,nextUnits=if(requests.canRequest(query))units else 0)
    requests.Query(query,word("比较步行 · $units 个矩阵元素","徒歩を比較 · $units 要素"),"walk-find",
        fetch={api.compareWalk(query.origins,query.destinations,query.at,clock.instant())}){matrix->
        val times=query.compare(matrix)
        TripCard(Modifier.fillMaxWidth().testTag("walk-result")){
            YText("Google Maps · "+word("步行测试版，可能缺少人行道","徒歩はベータ版。歩道の未収録あり"),13)
            if(times!=null){
                fun duration(legs:List<Long>)=if(legs.size==1)"${legs.single()} min" else legs.joinToString("+")+" = ${legs.sum()}\u00a0min"
                FactRow(word("原程","変更前"),duration(times.original))
                FactRow(word("经候选点","立ち寄り後"),duration(times.proposed))
                FactRow(word("步行变化","徒歩の増減"),(if(times.delta>0)"+" else "")+"${times.delta} min")
            }else YText(word("步行资料不足","徒歩の情報が不足しています"))
        }
    }
}

@Composable private fun NearbyRow(vm:AppViewModel,fields:PlaceFields,extra:PlaceExtra?,photo:Asset?,timing:String?,tag:String,open:()->Unit){
    val t=LocalYohaku.current
    val frame=when(t.id){
        "objects"->Modifier.shadow(2.dp,RoundedCornerShape(18.dp)).background(t.surface).padding(10.dp)
        "journal"->Modifier.rotate(-.4f).background(t.surface).border(1.dp,t.line).padding(9.dp)
        else->Modifier.padding(vertical=10.dp)
    }
    Row(Modifier.fillMaxWidth().testTag(tag).clickable(role=Role.Button,onClick=open).then(frame),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        PlaceImage(vm,photo,fields.category,Modifier.size(60.dp))
        Column(Modifier.weight(1f)){
            YText(fields.name,16,bold=true)
            YText("★ "+(extra?.rating?.toString()?:"—")+(extra?.count?.let{" · $it"}?:""),13,color=t.warm)
            if(fields.address.isNotBlank())YText(fields.address,13)
            if(!timing.isNullOrBlank())YText(timing,13)
            if(photo?.origin=="GOOGLE_PLACES")YText(photo.attribution,12)
            extra?.credits?.forEach{YText(it,12)}
        }
        YIcon("arrow",Modifier.size(16.dp))
    }
}
