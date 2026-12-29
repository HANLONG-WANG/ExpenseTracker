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
import androidx.compose.ui.graphics.asImageBitmap
import com.yohaku.expensetracker.BuildConfig

private fun Long.asDay()=Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate().toString()

@Composable internal fun ListingBadge(vm:AppViewModel,b:String,p:String?,ratingRevision:String?=null){
    if(p==null)return
    val bindings by remember(b){vm.travel.places.listings(b)}.collectAsStateWithLifecycle(emptyList())
    val detail=if(ratingRevision==null)null else key(b,ratingRevision){
        produceState<PlaceExtra?>(null){value=vm.travel.places.detail(b,ratingRevision)?.decode()}.value
    }
    val rating=detail?.rating
    if(rating!=null){
        YText("Google Maps · ★ "+rating+detail.count?.let{" ($it)"}.orEmpty(),13,
            Modifier.testTag("plan-rating-"+ratingRevision),color=LocalYohaku.current.warm)
        detail.credits.forEach{YText(it,12)}
    }
    val listing=bindings.find{it.placeId==p}?:return
    val title=when{
        listing.delisted!=null->travelText(R.string.travel_delisted)+" · "+listing.verified.asDay()+word(" · 请核实"," · 要確認")
        listing.moved!=null->word("迁址待核对","移転先を確認")
        listing.business=="CLOSED_TEMPORARILY"->word("暂停营业","臨時休業")
        listing.business=="CLOSED_PERMANENTLY"->word("永久停业","閉業")
        listing.business=="FUTURE_OPENING"->word("预计开业","開業予定")
        listing.business=="OPERATIONAL"->if(rating==null)"Google Maps" else return
        else->word("营业状态待查","営業状況は未確認")
    }
    YText(title,13,color=LocalYohaku.current.warm)
}

// Render only the normalized provider format. Keep the stored text untouched for scheduling.
private val placePeriod=Regex("""(\d{4}-\d{2}-\d{2}|[一二三四五六日]) (\d{2}:\d{2})-(\d{2}:\d{2})""")
private fun hourLines(raw:String,weekly:Boolean,ja:Boolean,start:LocalDate?):List<Pair<String,String>> {
    val days="一二三四五六日"
    val spans=sortedMapOf<Long,MutableList<String>>()
    for(period in raw.split("; ")){
        val (key,open,close)=placePeriod.matchEntire(period)?.destructured?:return emptyList()
        if(weekly!=(key.length==1))return emptyList()
        val day=if(weekly)days.indexOf(key).toLong() else
            runCatching{LocalDate.parse(key).toEpochDay()}.getOrNull()?:return emptyList()
        spans.getOrPut(day){mutableListOf()}.add("$open–$close")
    }
    val first=spans.firstKey()
    val last=spans.lastKey()
    if(last-first>6)return emptyList()
    val observed=start?.toEpochDay()
    val range=when{
        weekly->0L..6L
        observed!=null && first>=observed && last<=observed+6->observed..observed+6
        else->first..last
    }
    fun label(day:Long):String {
        if(weekly)return if(ja)"月火水木金土日"[day.toInt()].toString() else "周"+days[day.toInt()]
        return LocalDate.ofEpochDay(day).toString().drop(5).replace('-','/')
    }
    fun times(day:Long)=spans[day]?.sorted().orEmpty()
    return buildList{
        var from=range.first
        for(day in range){
            val periods=times(day)
            if(day<range.last && periods==times(day+1))continue
            val name=when{
                weekly && from==0L && day==6L->if(ja)"毎日" else "每天"
                day==from->label(day)
                else->label(from)+"–"+label(day)
            }
            add(name to if(periods.isEmpty())(if(ja)"休業" else "休息")else periods.joinToString("\n"))
            from=day+1
        }
    }
}

@Composable internal fun PlaceHours(raw:String,weekly:Boolean,start:LocalDate?=null){
    val ja=LocalLanguage.current=="ja"
    val lines=remember(raw,weekly,ja,start){hourLines(raw,weekly,ja,start)}
    val t=LocalYohaku.current
    TripCard(Modifier.fillMaxWidth()){
        YText(if(weekly)word("常规营业时间","通常の営業時間")else word("近期营业时间","直近の営業時間"),14,bold=true,color=t.accent)
        if(lines.isEmpty())YText(if(raw=="24h")word("24 小时营业","24 時間営業")else raw)
        for((days,times) in lines)Row(Modifier.fillMaxWidth().padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            YText(days,13,Modifier.weight(1f),color=t.muted)
            YText(times,14,number=true)
        }
    }
}

@Composable internal fun ExtraDetails(extra:PlaceExtra,fetched:Instant?=null,category:String="") {
    val uri=LocalUriHandler.current
    FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
        YText("Google Maps",14,bold=true)
        if(category.isNotBlank())Flag(placeCategory(category))
    }
    extra.credits.forEach{YText(it,12)}
    if(extra.rating!=null)YText("★ ${extra.rating} · ${extra.count?:"—"}",17)
    if(extra.opening.isNotBlank())YText(word("预计开业 ","開業予定 ")+extra.opening)
    when(extra.currentState){
        CurrentHours.CLOSED->YText(word("取得日起七天休业","取得日から7日間休業"),13)
        CurrentHours.INCOMPLETE->YText(word("近期营业时间待查","直近の営業時間は未確認"),13)
        null->if(extra.current.isNotBlank()){
            val at=extra.acquired["current"]?.let(Instant::ofEpochMilli)?:fetched
            val zone=extra.zone?.let{runCatching{ZoneId.of(it)}.getOrNull()}
            PlaceHours(extra.current,false,if(zone!=null)at?.atZone(zone)?.toLocalDate()else null)
        }
    }
    if(extra.acquired.isNotEmpty())YText(extra.acquired.map{(k,at)->when(k){
        "rating"->word("评分","評価");"count"->word("数量","件数");"current"->word("近期营业","営業時間");else->word("评价","クチコミ")
    }+" "+at.asDay()}.joinToString(" · "),12)
    for(review in extra.reviews){
        TravelGroup {
            if(review.url.startsWith("https://"))YLink(review.author,{uri.openUri(review.url)})else YText(review.author)
            YText("★ ${review.rating} · "+review.at.take(10),12)
            YText(review.text,14)
        }
    }
}

internal data class LoadedImage(val ref:PhotoRef,val bytes:ByteArray)
internal suspend fun saveImages(context:android.content.Context,vm:AppViewModel,place:Place,images:List<LoadedImage>){
    images.forEach{photo->
        val dir=java.io.File(context.cacheDir,"travel-images")
        val input=stageIncoming(dir,newKey(),listOf(MediaSource("Google Maps.jpg","image/jpeg"){photo.bytes.inputStream()}))
        try{
            val hash=input.files.single().checksum
            val known=vm.travel.places.familyAssets(place.bookId,place.id).any{asset->asset.origin=="GOOGLE_PLACES" &&
                asset.fileId?.let{vm.repository.dao.file(place.bookId,it)?.checksum}==hash}
            if(!known)vm.travel.adopt(input,FileTarget(place.bookId,placeId=place.id,kind="PHOTO"),photo.ref.credit)
        }finally{java.io.File(dir,input.id).deleteRecursively()}
    }
}
@Composable internal fun PlacePhotos(photos:List<PhotoRef>,loaded:List<LoadedImage>,add:(LoadedImage)->Unit){
    val api=LocalPlaceSearch.current?:services()
    val scope=rememberCoroutineScope()
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<Throwable?>(null)}
    for(photo in loaded){
        val bitmap=remember(photo){android.graphics.BitmapFactory.decodeByteArray(photo.bytes,0,photo.bytes.size)}
        if(bitmap!=null)Image(bitmap.asImageBitmap(),photo.ref.credit,Modifier.fillMaxWidth().height(170.dp),contentScale=ContentScale.Fit)
        YText(photo.ref.credit,13)
    }
    val next=photos.firstOrNull{ref->loaded.none{it.ref==ref}}
    if(next!=null)YButton(word("加载下一张照片","次の写真を表示"),{scope.launch{
        try{busy=true;error=null;add(LoadedImage(next,withContext(Dispatchers.IO){api.photo(next)}))}
        catch(e:Exception){error=e}finally{busy=false}
    }},enabled=!busy)
    if(error!=null)YText(failure(error))
}

@Composable internal fun OnlinePlace(vm:AppViewModel,item:PlaceItem,version:PlaceRevision?,trip:Trip?,sources:List<FieldSource>){
    val b=item.place.bookId
    val id=item.place.id
    val context=LocalContext.current
    val planner=LocalPlan.current
    val bindings by remember(b){vm.travel.places.listings(b)}.collectAsStateWithLifecycle(emptyList())
    val binding=bindings.find{it.placeId==id}
    if(binding?.business!="OPERATIONAL" || binding.delisted!=null || binding.moved!=null)ListingBadge(vm,b,id)
    val extra by produceState<PlaceExtra?>(null,version){value=version?.let{vm.travel.places.detail(b,it.id)?.decode()}}
    val api=LocalPlaceSearch.current?:services()
    val scope=rememberCoroutineScope()
    val photos=remember(id){mutableStateListOf<LoadedImage>()}
    var refs by remember(id){mutableStateOf<List<PhotoRef>>(emptyList())}
    var candidate by remember(id){mutableStateOf<FoundPlace?>(null)}
    var attempt by remember(id){mutableStateOf<Listing?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<Throwable?>(null)}
    val s=(vm.state.value as? AppState.Ready)?.snapshot?:return
    extra?.let{ExtraDetails(it)}
    if(version?.id!=item.place.currentRevisionId || id in s.placeAliases)return
    fun refresh(reviews:Boolean=false,newId:String?=null) {
        val current=binding?:return
        if(busy)return
        busy=true;error=null
        scope.launch{
            try {
                val check=vm.travel.beginCheck(item,current)
                attempt=check
                val answer=try{withContext(Dispatchers.IO){api.details(newId?:check.externalId,reviews=reviews)}}
                catch(e:Exception){vm.travel.failCheck(item,check,if(newId==null)e else IllegalArgumentException());throw e}
                if(answer.moved!=null){
                    vm.travel.markMoved(item,check,answer.moved)
                }else{
                    refs=answer.photos
                    candidate=answer
                    if(!answer.relocation(item,check) && answer.fields.values().all{(k,v)->item.fields.values()[k]==v}){
                        vm.travel.saveFound(b,answer,item=item,check=check);candidate=null
                    }
                }
            }catch(e:Exception){error=e}finally{busy=false}
        }
    }
    if(binding!=null){
        val uri=LocalUriHandler.current
        YText(word("上次成功 ","最終取得 ")+binding.lastSuccess.asDay(),13)
        val captions=mapOf("coordinates" to word("坐标","座標"),"phone" to word("电话","電話"),
            "website" to word("官网","公式サイト"),"hours" to word("营业时间","営業時間"),"name" to word("名称","名称"),
            "category" to word("类别","種類"),"address" to word("地址","住所"),"mapUri" to word("地图链接","地図リンク"))
        sources.filter{it.origin=="GOOGLE_PLACES" && it.acquiredAt!=binding.lastSuccess}.groupBy{it.acquiredAt}.forEach{(dt,fields)->
            YText(fields.joinToString{captions[it.fieldPath]?:it.fieldPath}+" · "+dt.asDay(),12)
        }
        val online=BuildConfig.TRAVEL_PLACES.isNotBlank() || LocalPlaceSearch.current!=null
        if(!online)YText(placesUnavailable())
        else PlacesWarnings(Sku.DETAILS_ENTERPRISE,Sku.DETAILS_REVIEWS,Sku.PHOTO)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(online){
                YIcon("refresh",Modifier.size(17.dp))
                YLink(if(busy)word("更新中","更新中")else word("更新地点信息","場所情報を更新"),{refresh()},Modifier.testTag("refresh-place"))
                YLink(word("查看评价","クチコミを見る"),{refresh(true)})
                binding.moved?.let{m->YLink(word("核对新址","移転先を確認"),{refresh(newId=m)})}
            }
            YLink(word("更多评价","その他のクチコミ"),{uri.openUri("https://www.google.com/maps/search/?api=1&query="+android.net.Uri.encode(item.fields.name)+"&query_place_id="+android.net.Uri.encode(binding.externalId))})
        }
        PlacePhotos(refs,photos){image->photos+=image;vm.execute{saveImages(context,vm,item.place,listOf(image))}}
        if(error!=null)YText(failure(error),color=LocalYohaku.current.warm)
    }
    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        if(planner!=null){

            YLink(travelText(R.string.travel_money_map),{planner.show("map-cost","place:"+id)})
            YLink(word("记一笔","記録"),{planner.entry()})
        }
    }
    MatchEntry(vm,s,item,trip,binding)
    val pending=candidate
    val check=attempt
    if(pending!=null && check!=null){
        val moved=pending.relocation(item,check)
        val affected by produceState<List<Affected>>(emptyList(),pending){if(moved)value=vm.travel.affected(item.place)}
        var selected by remember(pending){mutableStateOf<List<Affected>>(emptyList())}
        var keep by remember(pending,sources){mutableStateOf(sources.filter{
            !moved && it.origin=="USER" && it.fieldPath in pending.fields.values()
        }.map{it.fieldPath}.toSet())}
        YSheet(if(moved)word("核对迁址与分店","移転・支店の確認")else word("核对资料","情報の確認"),{candidate=null}){
            if(moved)YText(word("未选安排保留旧址，已订地址须另行核对","未選択の予定は旧住所を維持します。予約先は別途ご確認ください"))
            pending.fields.values().forEach{(k,v)->
                val old=item.fields.values()[k]
                if(old!=v){
                    if(moved && k in setOf("coordinates","name","address"))YText((old?:"—")+" → "+v)
                    else YToggle((old?:"—")+" → "+v,k !in keep,{keep=if(it)keep-k else keep+k})
                }
            }
            affected.forEach{row->
                val label=(s.activities.find{it.id==row.trip.activityId}?.name?:"")+" · "+row.stop.date+" "+row.stop.title
                if(row.protected)YText(label+" · "+word("保留","維持"))else YToggle(label,row in selected,{selected=if(it)selected+row else selected-row})
            }
            YButton(if(moved)word("同一地点 · 更新所选","同一地点・選択分を更新")else word("确认更新","更新する"),{
                vm.execute({candidate=null}){vm.travel.saveFound(b,pending,item=item,check=check,selected=selected,keep=keep)}
            },primary=true)
            if(moved && pending.id!=check.externalId)YButton(word("另存新址并替换所选","別の場所に保存して選択分を更新"),{
                vm.execute({candidate=null}){vm.travel.saveSeparate(item,check,pending,selected)}
            })
            YLink(word("保留原资料","元の情報を維持"),{candidate=null})
        }
    }
}
