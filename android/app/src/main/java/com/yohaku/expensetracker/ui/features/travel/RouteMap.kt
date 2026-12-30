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
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*
import com.yohaku.expensetracker.BuildConfig
import kotlin.math.*

internal data class Pin(val key:String,val title:String,val label:String,val at:GeoPoint,val day:Int=0,val icon:String?=null)
internal data class Line(val points:List<GeoPoint>,val day:Int,val target:String,val real:Boolean=false,val arc:Boolean=false)
internal val dayColors=listOf(0xff9d4046,0xff85542b,0xff006873,0xffa34224,0xff6446a2,0xff14694b,0xff8b3668,0xff335787).map{Color(it)}
internal fun GeoPoint.latLng()=LatLng(lat,lon)
private fun LatLng.geo()=GeoPoint(latitude,longitude)
internal class Viewport(val fitPaddingDp:Int=0) {
    var bounds:VisibleBounds?=null
    var center by mutableStateOf<GeoPoint?>(null)
    var zoom by mutableFloatStateOf(1f)
    var moved by mutableStateOf(false)
    var focused by mutableStateOf(false)
    var focus by mutableStateOf<String?>(null)
    var poi by mutableStateOf<String?>(null)
    var native by mutableStateOf<GoogleMap?>(null)
    fun go(q:GeoPoint?) {
        center=q;focused=q!=null;zoom=1f;moved=false
        if(q!=null)native?.animateCamera(CameraUpdateFactory.newLatLngZoom(q.latLng(),15f))
    }
    fun scale(delta:Float){
        moved=true
        zoom=(zoom*delta).coerceIn(.25f,4096f)
        native?.animateCamera(CameraUpdateFactory.zoomBy(if(delta>1)1f else -1f))
    }
}

@Composable internal fun googleMapAvailable()=BuildConfig.TRAVEL_MAPS && com.google.android.gms.common.GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(LocalContext.current)==0

@Composable internal fun GeoMap(pins:List<Pin>,lines:List<Line>,modifier:Modifier,view:Viewport=remember{Viewport()},
    area:SearchArea?=null,rectangle:Boolean=false,onHold:((GeoPoint)->Unit)?=null,
    controls:Boolean=false,onLine:(String)->Unit={},onPin:(Pin)->Unit={},
    region:MapRegion?=null) {
    val t=LocalYohaku.current
    val plan=LocalPlan.current
    val features=pins.map{it.at}+lines.flatMap{it.points}+listOfNotNull(area?.corner(1),area?.corner(-1))
    var chooseCity by remember{mutableStateOf(false)}
    var cityFrame by remember(region,plan?.date){mutableStateOf<MapRegion?>(null)}
    val fallback=if(features.isEmpty())cityFrame?:region?:remember(plan?.state,plan?.library,plan?.cities,plan?.date){
        plan?.travelRegion()
    } else null
    val coords=features.ifEmpty{fallback?.bounds.orEmpty()}
    val framePoints=coords.ifEmpty{listOfNotNull(view.center)}
    val mid=if(framePoints.isEmpty())null else GeoPoint(
        (framePoints.minOf{it.lat}+framePoints.maxOf{it.lat})/2,
        (framePoints.minOf{it.lon}+framePoints.maxOf{it.lon})/2
    )
    val shape=when(t.id){"objects"->RoundedCornerShape(23.dp);"journal"->RoundedCornerShape(5.dp);else->RectangleShape}
    val google=googleMapAvailable()
    var group by remember{mutableStateOf<List<Pin>>(emptyList())}
    if(group.isNotEmpty()){
        val title=when(group.count{it.key.startsWith("cost:")}){
            0->word("选择站次","地点を選択")
            group.size->word("选择账单","明細を選択")
            else->word("选择项目","項目を選択")
        }
        YSheet(title,{group=emptyList()}){
            group.forEach{pin->YListRow(pin.title,value=pin.label,onClick={group=emptyList();onPin(pin)})}
        }
    }
    BoxWithConstraints(modifier.clip(shape).background(t.soft).border(1.dp,t.line,shape).testTag("travel-map")){
        if(mid==null) {
            Column(Modifier.align(Alignment.Center).padding(end=if(controls)50.dp else 0.dp),
                horizontalAlignment=Alignment.CenterHorizontally){
                YText(word("还没有已定位的地点","位置情報のある場所がありません"),15)
                if(plan!=null)YButton(word("选择城市","都市を選択"),{chooseCity=true},inline=true,compact=true)
            }
        }else if(google) {
            GoogleSurface(pins,lines,view,area,rectangle,controls,coords,view.center?:mid,onHold,onLine,onPin){group=it}
        }else{
            val center=view.center?:mid
            val dx=framePoints.maxOf{it.lon}-framePoints.minOf{it.lon}
            val dy=framePoints.maxOf{it.lat}-framePoints.minOf{it.lat}
            val w=constraints.maxWidth.toFloat()
            val h=constraints.maxHeight.toFloat()
            val inset=if(controls)with(LocalDensity.current){50.dp.toPx()} else 0f
            val frame=w-inset
            val scale=cos(Math.toRadians(center.lat)).coerceAtLeast(.01)
            val extraX=if(view.focused)abs(center.lon-mid.lon)*2 else 0.0
            val extraY=if(view.focused)abs(center.lat-mid.lat)*2 else 0.0
            val fitHeight=min(h*.60,h-2.0*view.fitPaddingDp*LocalDensity.current.density)
            val factor=min(frame*.67/max(.005,(dx+extraX)*scale),fitHeight/max(.005,dy+extraY))*view.zoom
            fun xy(q:GeoPoint)=Offset((frame*.5+(q.lon-center.lon)*scale*factor).toFloat(),(h*.46-(q.lat-center.lat)*factor).toFloat())
            fun back(q:Offset)=GeoPoint((center.lat-(q.y-h*.46)/factor).coerceIn(-90.0,90.0),
                (center.lon+(q.x-frame*.5)/scale/factor+540)%360-180)
            SideEffect{view.bounds=VisibleBounds(back(Offset(0f,h)),back(Offset(w,0f)))}
            val density=LocalDensity.current.density
            val step=if(t.id=="journal")20.dp else 36.dp
            val latest by rememberUpdatedState(onHold)
            val pan by rememberUpdatedState<(Offset,Float)->Unit>({delta,z->
                if(view.focused){
                    view.zoom=(factor/min(frame*.67/max(.005,dx*scale),fitHeight/max(.005,dy))).toFloat()
                    view.focused=false
                }
                view.center=back(Offset(frame/2,h*.46f)-delta)
                view.zoom=(view.zoom*z).coerceIn(.25f,4096f)
                view.moved=true
            })
            Canvas(Modifier.fillMaxSize().pointerInput(Unit){detectTransformGestures{_,delta,z,_->pan(delta,z)}}
                .pointerInput(center,view.zoom,lines){detectTapGestures(onLongPress={latest?.invoke(back(it))},onTap={tap->
                    val hit=lines.firstOrNull{line->line.points.zipWithNext().any{(a,b)->
                        val u=xy(a);val v=xy(b)-u;val r=tap-u
                        val f=((r.x*v.x+r.y*v.y)/v.getDistanceSquared().coerceAtLeast(1f)).coerceIn(0f,1f)
                        (r-v*f).getDistance()<12*density
                    }}
                    if(hit!=null)onLine(hit.target) else latest?.invoke(back(tap))
                })}){
                val stride=step.toPx()
                val grid=t.line.copy(alpha=.52f)
                for(i in 0..(w/stride).toInt())for(j in 0..(h/stride).toInt()){
                    val q=Offset(i*stride,j*stride)
                    if(t.id=="objects")drawCircle(grid,1.5.dp.toPx(),q)
                    else {
                        drawLine(grid,q,q+Offset(stride,0f),1f)
                        if(t.id=="magazine")drawLine(grid,q,q+Offset(0f,stride),1f)
                    }
                }
                area?.let{a->
                    val r=(a.radius/111195.0*factor).toFloat()
                    val at=xy(a.center)
                    if(rectangle){
                        val low=xy(a.corner(-1))
                        val high=xy(a.corner(1))
                        drawRect(t.accent.copy(alpha=.16f),Offset(low.x,high.y),
                            androidx.compose.ui.geometry.Size(abs(high.x-low.x),abs(high.y-low.y)))
                    }
                    else {drawCircle(t.accent.copy(alpha=.12f),r,at);drawCircle(t.accent,r,at,style=Stroke(1.dp.toPx()))}
                }
                lines.forEach{line->
                    val path=Path()
                    val first=xy(line.points.first())
                    path.moveTo(first.x,first.y)
                    for(q in line.points.drop(1)){
                        val end=xy(q)
                        if(line.arc)path.quadraticTo((first.x+end.x)/2,min(first.y,end.y)-h*.18f,end.x,end.y)
                        else path.lineTo(end.x,end.y)
                    }
                    drawPath(path,dayColors[line.day%8],style=Stroke(3.dp.toPx(),pathEffect=if(line.real)null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),5.dp.toPx()))))
                }
            }
            val groups=mutableListOf<MutableList<Pin>>()
            pins.sortedByDescending{it.key==view.focus}.forEach{pin->
                val q=xy(pin.at)
                if(q.x in 0f..w && q.y in 0f..h){
                    val same=groups.firstOrNull{(xy(it.first().at)-q).getDistance()<42*density}
                    if(same!=null)same+=pin else groups.add(mutableListOf(pin))
                }
            }
            // Reserve room for controls and keep captions out of the attribution strip.
            val captions=mutableListOf<androidx.compose.ui.geometry.Rect>()
            for(cluster in groups){
                val pin=cluster.first()
                val pos=xy(pin.at)
                val selected=pin.key==view.focus
                val color=if(selected)t.ink else dayColors[pin.day%8]
                val title=if(cluster.size>1)word("选择 ${cluster.size} 项","${cluster.size} 件から選択")else pin.title
                val wide=pin.label.length>5 && cluster.size==1
                if(!wide && cluster.size==1 && (selected || groups.size<=6) && h/density>125){
                    val x=(pos.x/density-49).coerceIn(2f,maxOf(2f,frame/density-106))
                    val y=if(pos.y/density<65)pos.y/density+22 else pos.y/density-42
                    val box=androidx.compose.ui.geometry.Rect(x,y,x+104,y+22)
                    if(box.bottom<h/density-20 && captions.none{it.overlaps(box)} &&
                        groups.none{g->val at=xy(g.first().at)/density
                            g!=cluster && box.inflate(17f).contains(at)}){
                        captions+=box
                        YText(pin.title.substringAfterLast(" · "),12,Modifier.offset(x.dp,y.dp).widthIn(max=104.dp)
                            .background(t.surface.copy(alpha=.94f),RoundedCornerShape(if(t.id=="objects")9.dp else 0.dp)).padding(horizontal=5.dp),
                            color=t.ink,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                val control=if(wide)112.dp else if(pin.label.length>2)68.dp else 46.dp
                Box(Modifier.offset((pos.x/density-control.value/2).dp.coerceIn(0.dp,(maxWidth-control).coerceAtLeast(0.dp)),
                    (pos.y/density-23).dp.coerceIn(0.dp,(maxHeight-46.dp).coerceAtLeast(0.dp))).width(control).height(46.dp)
                    .testTag("map-pin-"+pin.key).semantics{contentDescription=title}.clickable(role=Role.Button){
                        if(cluster.size==1)onPin(pin) else group=cluster
                    },contentAlignment=Alignment.Center){
                    val label=if(cluster.size>1)"×${cluster.size}" else pin.label
                    val bitmap=remember(t.id,color,label,pin.icon,density){
                        marker(t.id,color,label,pin.icon,density).asImageBitmap()
                    }
                    Image(bitmap,null,Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                }
            }
            YText(word("余量 · 示意图","余量 · 概略図"),11,Modifier.align(Alignment.BottomStart).padding(start=if(t.id=="objects")16.dp else 4.dp,bottom=3.dp).background(t.surface).padding(3.dp))
        }
        fallback?.city?.takeIf{!view.moved && view.center==null}?.let{city->
            Row(Modifier.align(Alignment.TopStart).padding(6.dp).background(t.surface,shape).padding(horizontal=8.dp),
                verticalAlignment=Alignment.CenterVertically){
                YText(city.displayName(),13,Modifier.widthIn(max=132.dp),bold=true,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                city.sourceInfo()
            }
        }
        val missingCoordinates=word("请先补充城市坐标","都市の座標を追加してください")
        if(chooseCity && plan!=null)CityPicker(plan.vm,plan.t.bookId,plan.day.zone,emptyList(),{chooseCity=false}){city->
            val selected=destinationRegion(listOf(city))
            if(selected!=null){
                cityFrame=selected
                view.go(null)
                chooseCity=false
            }else plan.vm.error.value=missingCoordinates
        }
    }
}

@Composable private fun GoogleSurface(pins:List<Pin>,lines:List<Line>,view:Viewport,area:SearchArea?,rectangle:Boolean,controls:Boolean,
    fit:List<GeoPoint>,initial:GeoPoint,onHold:((GeoPoint)->Unit)?,onLine:(String)->Unit,onPin:(Pin)->Unit,cluster:(List<Pin>)->Unit) {
    val context=LocalContext.current
    val style=LocalYohaku.current.id
    val surface=remember{MapView(context,GoogleMapOptions().camera(CameraPosition.fromLatLngZoom(initial.latLng(),11f)))}
    val listener by rememberUpdatedState(onPin)
    val choose by rememberUpdatedState(cluster)
    var generation by remember{mutableIntStateOf(0)}
    val density=LocalDensity.current.density
    var laidOut by remember{mutableStateOf(false)}
    val owner=LocalLifecycleOwner.current
    var created by remember{mutableStateOf(false)}
    val started=remember{java.util.concurrent.atomic.AtomicBoolean(false)}
    val edge by rememberUpdatedState(onLine)
    val hold by rememberUpdatedState(onHold)
    AndroidView(factory={surface},modifier=Modifier.fillMaxSize().onSizeChanged{laidOut=it.width>0 && it.height>0})
    var failure by remember{mutableStateOf(false)}
    LaunchedEffect(surface){
        try{withContext(Dispatchers.IO){TravelMeter.get(context).call(UsageCharge(Sku.MAP)){}}
            surface.onCreate(null);started.set(true);created=true
            surface.getMapAsync{map->
                if(!started.get())return@getMapAsync
                map.uiSettings.isMapToolbarEnabled=false
                if(controls)map.setPadding(0,0,(50*density).roundToInt(),0)
                map.setMapStyle(MapStyleOptions("""[{"featureType":"water","stylers":[{"color":"${when(style){"journal"->"#bbd2d3";"objects"->"#abd8dc";else->"#bed9cf"}}"}]}]"""))
                map.setOnMarkerClickListener{m->
                    val set=(m.tag as? List<*>)?.filterIsInstance<Pin>().orEmpty()
                    if(set.size==1)listener(set.first())else choose(set)
                    true
                }
                if(BuildConfig.TRAVEL_PLACES.isNotEmpty()){
                    map.setOnPoiClickListener{poi->view.poi=poi.placeId}
                }
                map.setOnPolylineClickListener{line->edge(line.tag as String)}
                map.setOnMapClickListener{hold?.invoke(it.geo())}
                map.setOnMapLongClickListener{hold?.invoke(it.geo())}
                map.setOnCameraMoveStartedListener{reason->if(reason==GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE)view.moved=true}
                map.setOnCameraIdleListener{
                    val bounds=map.projection.visibleRegion.latLngBounds
                    view.bounds=VisibleBounds(bounds.southwest.geo(),bounds.northeast.geo())
                    if(view.moved || view.focused)view.center=map.cameraPosition.target.geo()
                    generation++
                }
                view.native=map
                view.center?.let{map.moveCamera(CameraUpdateFactory.newLatLngZoom(it.latLng(),14f))}

            }
        }catch(e:Exception){failure=true}
    }
    if(failure)YText(word("地图不可用","地図を表示できません"))
    DisposableEffect(surface){onDispose{view.native=null;if(started.getAndSet(false))surface.onDestroy()}}
    DisposableEffect(surface,owner,created){
        val lifecycle=owner.lifecycle
        var running=false
        var resumed=false
        fun sync(active:Boolean){
            val start=active && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val resume=active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if(resumed && !resume)surface.onPause()
            if(running && !start)surface.onStop()
            if(!running && start)surface.onStart()
            if(!resumed && resume)surface.onResume()
            running=start;resumed=resume
        }
        val observer=LifecycleEventObserver{_,_->sync(true)}
        if(created)lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);sync(false)}
    }
    LaunchedEffect(view.native,laidOut,view.center==null,fit){
        val map=view.native?:return@LaunchedEffect
        if(!laidOut || view.moved || view.center!=null || fit.isEmpty())return@LaunchedEffect
        val bounds=LatLngBounds.builder().apply{fit.forEach{include(it.latLng())}}.build()
        map.moveCamera(if(bounds.southwest==bounds.northeast)CameraUpdateFactory.newLatLngZoom(fit.first().latLng(),14f)
            else CameraUpdateFactory.newLatLngBounds(bounds,max((min(surface.width,surface.height)*.15).toInt(),(view.fitPaddingDp*density).roundToInt())))
    }
    LaunchedEffect(view.native,laidOut,pins,lines,area,rectangle,generation,view.focus){
        val map=view.native?:return@LaunchedEffect
        if(!laidOut)return@LaunchedEffect
        map.clear()
        val groups=mutableListOf<MutableList<Pin>>()
        fun pos(pin:Pin)=map.projection.toScreenLocation(pin.at.latLng())
        for(pin in pins.sortedByDescending{it.key==view.focus}){
            val q=pos(pin)
            val found=groups.firstOrNull { g->
                val v=pos(g.first())
                hypot((v.x-q.x).toFloat(),(v.y-q.y).toFloat())<=42*density
            }
            if(found==null)groups.add(mutableListOf(pin))else found+=pin
        }
        for(group in groups){
            val pin=group.first()
            val label=if(group.size==1)pin.label else "×"+group.size
            val bitmap=marker(style,if(pin.key==view.focus)Color.Black else dayColors[pin.day%8],label,pin.icon,density)
            map.addMarker(MarkerOptions().position(pin.at.latLng()).title(pin.label+" · "+pin.title).anchor(.5f,.5f)
                .icon(BitmapDescriptorFactory.fromBitmap(bitmap)))?.tag=group
        }
        for(line in lines)map.addPolyline(PolylineOptions().addAll(line.points.map{it.latLng()}).geodesic(line.arc)
            .pattern(if(line.real)null else listOf(Dash(16f),Gap(12f))).clickable(true).color(dayColors[line.day%8].toArgb())).tag=line.target
        if(area!=null) {
            if(rectangle)map.addPolygon(PolygonOptions().addAll(listOf(area.corner(-1),GeoPoint(area.corner(-1).lat,area.corner(1).lon),area.corner(1),
                GeoPoint(area.corner(1).lat,area.corner(-1).lon)).map{it.latLng()}))
            else map.addCircle(CircleOptions().center(area.center.latLng()).radius(area.radius.toDouble()))
        }
    }
}

// Compose schematic and native Maps markers share the same geometry and category vocabulary.
private fun marker(style:String,color:Color,label:String,category:String?,density:Float):android.graphics.Bitmap {
    val ink=color.toArgb()
    val white=android.graphics.Color.WHITE
    val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply{
        isFakeBoldText=true;textSize=if(label.length>4)11f else 13f;textAlign=android.graphics.Paint.Align.CENTER
        strokeCap=android.graphics.Paint.Cap.ROUND
    }
    val width=max(46f,paint.measureText(label)+19f)
    val bitmap=android.graphics.Bitmap.createBitmap(ceil(width*density).toInt(),ceil(46*density).toInt(),android.graphics.Bitmap.Config.ARGB_8888)
    val c=android.graphics.Canvas(bitmap)
    c.scale(density,density);c.translate(width/2f,22f)
    fun circle(x:Float,y:Float,r:Float,tone:Int){paint.color=tone;c.drawCircle(x,y,r,paint)}
    fun text(x:Float,y:Float,tone:Int){
        paint.color=tone;c.drawText(label,x,y-(paint.ascent()+paint.descent())/2,paint)
    }
    fun glyph(x:Float,y:Float,scale:Float){
        c.save();c.translate(x,y);c.scale(scale,scale)
        paint.color=ink;paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=1.5f
        fun line(a:Int,b:Int,d:Int,e:Int)=c.drawLine(a.toFloat(),b.toFloat(),d.toFloat(),e.toFloat(),paint)
        when(category){
            "check"->{line(-5,0,-1,4);line(-1,4,5,-4)}
            "home"->{line(-6,-1,0,-6);line(0,-6,6,-1);c.drawRect(-4f,-1f,4f,5f,paint);line(0,2,0,5)}
            "meal"->{line(-4,-6,-4,6);line(-6,-6,-6,-1);line(-6,-1,-2,-1);line(-2,-1,-2,-6);line(4,-6,4,6);line(4,-6,2,0);line(2,0,4,0)}
            "camera"->{c.drawRoundRect(-6f,-4f,6f,5f,2f,2f,paint);c.drawCircle(0f,0f,2f,paint);line(-2,-6,2,-6)}
            "pin"->{c.drawRoundRect(-5f,-6f,5f,3f,2f,2f,paint);line(-5,-1,5,-1);line(-2,3,-4,6);line(2,3,4,6)}
            "arrow"->{line(-5,0,5,0);line(1,-4,5,0);line(1,4,5,0)}
            else->{c.drawCircle(0f,-2f,4f,paint);line(-3,1,0,6);line(0,6,3,1)}
        }
        paint.style=android.graphics.Paint.Style.FILL;c.restore()
    }
    when {
        label.length>2->{
            val radius=when(style){"objects"->11f;"journal"->2f;else->14f}
            if(style=="journal")c.rotate(-4f)
            paint.color=white;c.drawRoundRect(-width/2,-14f,width/2,14f,radius,radius,paint)
            paint.color=ink;c.drawRoundRect(-width/2+1,-13f,width/2-1,13f,radius,radius,paint)
            text(0f,0f,white)
        }
        style=="objects"->{
            paint.color=ink;c.drawRoundRect(-18f,-17f,15f,14f,11f,11f,paint)
            paint.color=white;c.drawRoundRect(-16.5f,-16f,13.5f,10f,10f,10f,paint)
            glyph(-2f,-3f,1.42f)
            circle(10f,11f,11f,white);circle(10f,11f,9.8f,ink);paint.textSize=11f;text(10f,11f,white)
        }
        style=="journal"->{
            c.rotate(-11f)
            paint.color=ink;paint.strokeWidth=3f;c.drawLine(1f,6f,-5f,20f,paint)
            circle(-2f,-3f,15f,white);circle(-2f,-3f,13.6f,ink)
            paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=.9f;c.drawOval(-18f,-19f,13f,12f,paint)
            paint.style=android.graphics.Paint.Style.FILL;text(-2f,-3f,white)
            circle(13f,-10f,8f,ink);circle(13f,-10f,7f,white);glyph(13f,-10f,.75f)
        }
        else->{
            val path=android.graphics.Path().apply{
                moveTo(0f,20f);cubicTo(-4f,14f,-15f,4f,-15f,-4f);arcTo(-15f,-19f,15f,11f,180f,180f,false)
                cubicTo(15f,4f,4f,14f,0f,20f)
            }
            paint.color=white;paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=3f;c.drawPath(path,paint)
            paint.style=android.graphics.Paint.Style.FILL;paint.color=ink;c.drawPath(path,paint);text(0f,-3f,white)
            circle(13f,-12f,8f,ink);circle(13f,-12f,7f,white);glyph(13f,-12f,.77f)
        }
    }
    return bitmap
}
