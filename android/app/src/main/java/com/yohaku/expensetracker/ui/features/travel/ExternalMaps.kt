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
import kotlinx.coroutines.launch
import android.content.*
import android.net.Uri
import android.os.Build
import java.math.BigDecimal

internal data class Endpoint(val label:String,val place:String?=null,val revision:String?=null,val found:FoundPlace?=null)
internal data class MapPoint(val name:String,val lat:String?=null,val lon:String?=null,val link:String?=null,val revision:String?=null) {
    val pin get()=if(lat!=null && lon!=null)"$lat,$lon" else null
    fun query(point:Boolean)=if(point)requireNotNull(pin) else name.ifBlank{requireNotNull(pin)}
}
internal suspend fun TravelRepository.endpoint(b:String,point:Endpoint,route:Boolean,service:String):MapPoint {
    point.found?.let{found->
        if(service!="google")return MapPoint("")
        val coords=found.googleEndpoint()?.point
        return MapPoint(found.fields.name,coords?.lat?.toString(),coords?.lon?.toString(),found.fields.mapUri)
    }
    if(point.place==null)return MapPoint(point.label)
    val revision=places.revisions(b,point.place).first().first{point.revision==null || it.id==point.revision}
    val mask=setOf("localName","name","coordinates","mapUri")
    val allowed=project(revision,OutboundSelection(if(route)Use.ROUTE else Use.MAP,revision.id,mask,setOf("coordinates"),
        targetService=service)).fields.associate{it.path to it.value}
    val coords=allowed["coordinates"]?.split(",")
    return MapPoint(allowed["localName"]?:allowed["name"].orEmpty(),coords?.first()?.toInt()?.let(::coord),
        coords?.last()?.toInt()?.let(::coord),
        if(!route && service=="yahoo")places.link(b,point.place,revision.id,service)?.url?:allowed["mapUri"] else allowed["mapUri"],revision.id)
}
internal fun facility(url:String?,yahoo:Boolean):Uri? {
    val uri=url?.let{Uri.parse(it)}?:return null
    if(uri.scheme!="https" || uri.userInfo!=null)return null
    val valid=if(yahoo)uri.host=="map.yahoo.co.jp" && uri.path.orEmpty().startsWith("/v3/place/") ||
        uri.host=="yahoo.jp" || uri.host=="map.yahoo.jp" else uri.host in setOf("maps.app.goo.gl","maps.google.com") ||
        (uri.host in setOf("www.google.com","www.google.co.jp") &&
            (uri.path.orEmpty().startsWith("/maps/place/") || !uri.getQueryParameter("query_place_id").isNullOrBlank()))
    return uri.takeIf{valid}
}
internal fun mapUri(yahoo:Boolean,to:MapPoint,from:MapPoint?=null,mode:String?=null,pin:Boolean=false,link:Boolean=false):Uri {
    if(link)return requireNotNull(facility(to.link,yahoo))
    val route=mode!=null
    val url=if(yahoo)"https://map.yahoo.co.jp/"+when{
        route->"route/"+when(mode){"walking"->"walk";"driving"->"car";else->"train"}
        pin->"place";else->"search"
    } else "https://www.google.com/maps/"+if(route)"dir/" else "search/"
    val b=Uri.parse(url).buildUpon()
    if(!yahoo){
        b.appendQueryParameter("api","1")
        if(route){
            b.appendQueryParameter("destination",to.pin?:to.query(false))
            from?.let{b.appendQueryParameter("origin",it.pin?:it.query(false))}
            b.appendQueryParameter("travelmode",mode)
        }else b.appendQueryParameter("query",to.query(pin))
    }else if(route){
        fun add(key:String,point:MapPoint){
            b.appendQueryParameter(key,point.query(false))
            if(point.pin!=null)b.appendQueryParameter(key+"Lat",point.lat).appendQueryParameter(key+"Lon",point.lon)
        }
        add("from",requireNotNull(from));add("to",to)
    }else if(pin)b.appendQueryParameter("lat",requireNotNull(to.lat)).appendQueryParameter("lon",requireNotNull(to.lon))
    else b.appendQueryParameter("q",to.query(false))
    return b.build().also{require(it.toString().length<=2048)}
}

internal fun openExternal(context:Context,vm:AppViewModel,intent:Intent){
    try{context.startActivity(intent)}catch(_:ActivityNotFoundException){vm.error.value="没有可用的应用 / 対応するアプリがありません"}
}
internal fun openWeb(context:Context,vm:AppViewModel,url:String){
    val uri=Uri.parse(url)
    if(uri.scheme!="https" || uri.host.isNullOrEmpty()){vm.error.value="请核对 HTTPS 地址 / HTTPS URL を確認してください";return}
    openExternal(context,vm,Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE))
}
internal fun launchMap(context:Context,vm:AppViewModel,uri:Uri,yahoo:Boolean){
    val intent=Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE)
    try{context.startActivity(Intent(intent).setPackage(if(yahoo)"jp.co.yahoo.android.apps.map" else "com.google.android.apps.maps"))}
    catch(_:ActivityNotFoundException){openExternal(context,vm,intent)}
}
@Composable internal fun MapActions(vm:AppViewModel,to:Endpoint,from:Endpoint?=null,trip:Trip?=null,pair:Pair<String,String>?=null,actions:(@Composable RowScope.()->Unit)?=null){
    val context=LocalContext.current
    val b=trip?.bookId?:(vm.state.value as? AppState.Ready)?.snapshot?.book?.id?:return
    val prefs=remember{context.getSharedPreferences("travel-map",Context.MODE_PRIVATE)}
    var panel by rememberSaveable{mutableStateOf("")}
    if(actions!=null)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
        PlaceAction("map-route","locate",word("导航","経路")){panel="route"}
        actions()
    }
    if(from==null)YLink(travelText(R.string.travel_view_map),{panel="place"},Modifier.testTag("map-view"))
    if(actions==null)YLink(if(from==null)travelText(R.string.travel_depart_now) else travelText(R.string.travel_route_between),{panel="route"},Modifier.testTag("map-route"))
    if(panel.isEmpty())return
    val route=panel=="route"
    val f=fields(panel,editing=false){this["service"]=if(to.found==null)prefs.getString(panel,"google")!! else "google";this["mode"]="transit"}
    val yahoo=f["service"]=="yahoo"
    val start=from?:f["start"].opt()?.let{Endpoint(it)}
    val dest by key(to,yahoo,route){produceState<MapPoint?>(null){
        value=vm.travel.endpoint(b,to,route,f["service"])
    }}
    val point=dest?:return
    val link=point.link
    val confirmed=point.copy(link=link)
    fun open(pin:Boolean=false,facility:Boolean=false){
        var uri=Uri.EMPTY
        val key=panel
        vm.execute({
            val editor=prefs.edit()
            if(f.yes("default"))editor.putString(key,f["service"])
            if(pair!=null && trip!=null)editor.putString("recent",listOf(b,trip.activityId,trip.tripUuid,
                trip.planRev,pair.first,pair.second,System.currentTimeMillis()).joinToString("|"))
            editor.apply()
            launchMap(context,vm,uri,yahoo)
            panel=""
        }){
            val fromPoint=start?.let{vm.travel.endpoint(b,it,true,f["service"])}
            uri=mapUri(yahoo,confirmed,fromPoint,if(route)f["mode"] else null,pin,facility)
        }
    }
    YSheet(if(route)travelText(R.string.travel_directions)else word("查看地点","場所を見る"),{panel=""}){
        if(to.found!=null)YText("Google Maps")else YTabs(listOf("google" to "Google Maps","yahoo" to "Yahoo!マップ"),f["service"],"maps"){f["service"]=it}
        if(route){
            if(from==null && yahoo)f.field("start",travelText(R.string.travel_origin))
            if(start!=null)YText(start.label+" →")
            f.choice("mode",word("方式","交通手段"),listOf("transit" to word("公共交通","公共交通"),"walking" to word("步行","徒歩"),"driving" to word("驾车","車")))
        }
        YText(point.name)
        point.pin?.let{YText(it,number=true)}
        f.toggle("default",if(route)word("默认用于路线","経路検索の既定にする")else word("默认用于地点","場所検索の既定にする"))
        if(!route && yahoo && to.place!=null && point.revision!=null){
            f.field("facility",word("关联雅虎设施链接","Yahoo! の施設リンク"))
            if(f["facility"].isNotBlank())YButton(word("保存链接","リンクを保存"),{
                vm.execute({panel=""}){
                    vm.travel.places.save(FacilityLink(b,to.place,point.revision,"yahoo",f["facility"],vm.repository.clock.millis()))
                }
            },enabled=facility(f["facility"],true)!=null)
        }
        if(!route && facility(link,yahoo)!=null)YButton(travelText(R.string.travel_map_facility),{open(facility=true)},primary=true)
        if(route)YButton(word("打开路线","経路を開く"),{open()},primary=true,
            enabled=(!yahoo||start!=null)&&(point.name.isNotBlank()||point.pin!=null))
        else{
            if(point.name.isNotBlank())YButton(travelText(R.string.travel_map_search),{open()},Modifier.testTag("map-name"))
            if(point.pin!=null)YButton(travelText(R.string.travel_map_pin),{open(pin=true)},Modifier.testTag("map-pin"))
        }
        if(point.name.isBlank() && point.pin==null)YText(word("缺少可外传的地点资料","外部で利用できる場所情報がありません"))
    }
}
