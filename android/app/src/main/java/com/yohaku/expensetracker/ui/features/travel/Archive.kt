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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.domain.model.Currency
import kotlin.math.roundToInt

@Composable internal fun PlanUi.ReviewLinks(){
    val history by remember(t.bookId){vm.travel.dao.history(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val visits=history.filter{it.activityId==t.activityId}
    val cities=visits.mapNotNull{it.cityId}.distinct()
    val directory by remember(t.bookId){vm.travel.dao.cities(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val photos=assets.filter{it.activityId==t.activityId&&it.kind in setOf("PHOTO","COVER")&&it.mime.startsWith("image/")}
    if(photos.isNotEmpty())Row(Modifier.horizontalScroll(rememberScrollState())){photos.take(4).forEach{a->Photo(vm,a){show("photo",a.id)}}}
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){directory.filter{it.id in cities}.forEach{city->StampTile(city){show("world",city.id)}}}
    TravelGroup{
        YListRow(word("旅行回顾","旅の振り返り"),Modifier.testTag("trip-review"),value=word("${cities.size} 城 · ${visits.size} 次到访","${cities.size} 都市 · 訪問 ${visits.size} 回"),onClick={show("review")})
        YLink(word("世界足迹","世界の足あと"),{show("world")})
        YLink(word("复制旅行","旅をコピー"),{show("copy")})
    }
}
@Composable internal fun PlanUi.Review(){
    val history by remember(t.bookId){vm.travel.dao.history(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val visits=history.filter{it.activityId==t.activityId}
    val ids=visits.map{aliases[it.placeId]?:it.placeId}.toSet()
    val allCities by remember(t.bookId){vm.travel.dao.cities(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val photos=assets.filter{it.activityId==t.activityId&&it.kind in setOf("PHOTO","COVER")&&it.mime.startsWith("image/")}
    TravelPage(word("旅行回顾","旅の振り返り"),close){
        val activity=s.activities.single{it.id==t.activityId}
        TripCover(activity,t,vm)
        TravelSection("",word("${p.days.size} 天 · ${ids.size} 个地点 · ${visits.size} 次到访","${p.days.size} 日 · ${ids.size} か所 · 訪問 ${visits.size} 回"))
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            allCities.filter{city->visits.any{it.cityId==city.id}}.forEach{city->StampTile(city){show("world",city.id)}}
        }
        YLink(word("世界足迹","世界の足あと"),{show("world")})
        val pinned by produceState<List<PlaceRevision>>(emptyList(),visits){
            value=visits.map{it.revisionId}.distinct().chunked(500).flatMap{vm.travel.places.pinned(t.bookId,it)}
        }
        val pins=visits.sortedBy{visit->p.facts.find{it.visit==visit.id}?.arrival?:visit.confirmedAt}.mapIndexedNotNull{i,v->
            val fields=pinned.find{it.id==v.revisionId}?.fields
            fields?.geo()?.let{Pin(v.id,fields.name,(i+1).toString(),it)}
        }
        if(pins.isNotEmpty())GeoMap(pins,emptyList(),Modifier.fillMaxWidth().height(150.dp),onPin={pin->
            val visit=visits.single{it.id==pin.key}
            show("place",visit.placeId+"/"+visit.revisionId)
        })
        val distance=p.distance()
        FactRow(word("计划距离","予定の距離"),travelLength(distance.planned))
        if(distance.used>0)FactRow(word("确认乘坐","乗車済み"),travelLength(distance.used))
        if(distance.missing>0)YText(word("另有 ${distance.missing} 段距离未知","ほか ${distance.missing} 区間は距離不明"))
        YListRow(word("原计划与到访","出発時の予定と訪問"),Modifier.testTag("review-compare"),onClick={show("compare")})
        YListRow(word("费用回顾","費用の振り返り"),Modifier.testTag("review-report"),value=cash(totals().spent),onClick={show("report")})
        for(liked in listOf(true,false)){
            val places=library.filter{it.place.id !in aliases}.filter{item->
                val fav=favorites.find{it.placeId==item.place.id}
                if(liked)item.place.id in ids && (fav?.preference?:item.place.preference).liked else fav!=null&&item.place.id !in ids
            }
            TravelSection(if(liked)"01" else "02",if(liked)word("喜欢的地点","好きな場所")else word("没去成的收藏","行けなかったお気に入り"))
            if(places.isEmpty())YText("—")
            places.forEach{item->
                val visit=visits.filter{(aliases[it.placeId]?:it.placeId)==item.place.id}.maxWithOrNull(compareBy<Visit>{it.date}.thenBy{it.confirmedAt})
                val label=if(visit==null)item.fields.name else pinned.find{it.id==visit.revisionId}?.fields?.name?:return@forEach
                YListRow(label,Modifier.testTag("review-place-"+item.place.id),
                    onClick={show("place",visit?.let{it.placeId+"/"+it.revisionId}?:item.place.id)})
            }
        }
        YListRow(word("旅行照片","旅の写真"),Modifier.testTag("review-photos"),value=photos.size.toString(),onClick={show("album")})
        Row(Modifier.horizontalScroll(rememberScrollState())){photos.take(5).forEach{photo->Photo(vm,photo){show("photo",photo.id)}}}
        YLink(word("分享回顾","振り返りを共有"),{show("product","review")})
        YButton(word("复制旅行","旅をコピー"),{show("copy")},Modifier.testTag("review-copy"),primary=true)
    }
}
@Composable internal fun PlanUi.Compare(){
    val baseline by produceState<Itinerary?>(null,t){value=t.baselineId?.let{vm.travel.version(t,it)}}
    val actual=p.facts.associateBy{it.node}
    val history by remember(t.bookId){vm.travel.dao.history(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val revisions by produceState<Map<String,PlaceRevision>>(emptyMap(),history,t.tripUuid){
        val ids=history.filter{it.activityId==t.activityId}.map{it.revisionId}.distinct()
        value=ids.chunked(500).flatMap{vm.travel.places.pinned(t.bookId,it)}.associateBy{it.id}
    }
    TravelPage(word("原计划与到访","出発時の予定と訪問"),close){
        Baseline()
        val original=baseline
        (p.days.map{it.date}+original?.days.orEmpty().map{it.date}).distinct().sorted().forEach{d->
            val rows=original?.stops(d).orEmpty().filterNot{it.system}
            val current=p.stops(d).filterNot{it.system}
            val visits=history.filter{it.activityId==t.activityId&&it.date==d}
            var open by rememberSaveable(d){mutableStateOf(false)}
            YDisclosure(d,open,{open=!open},summary=word("计划 ${if(original==null)"—" else rows.size} · 到访 ${visits.size}","予定 ${if(original==null)"—" else rows.size} · 訪問 ${visits.size}")){
                (rows+current).distinctBy{it.id}.forEach{n->
                    val live=p.nodes.find{it.id==n.id}
                    val fact=actual[n.id]
                    val time=if(n in rows)original?.times(d)?.rows?.find{it.stop.id==n.id}?.begin?.clockAt(n.zone?:original.day(d).zone)else null
                    val status=when{
                        live?.skipped==true->word("跳过","スキップ")
                        fact!=null->fact.arrival?.let{word("实际 ","実際 ")+Instant.ofEpochMilli(it).clockAt(live?.zone?:live?.let{n->p.days.find{it.date==n.date}?.zone}?:t.defaultZone)}?:word("完成","完了")
                        live==null->word("已移出","取り消し")
                        else->word("未确认","未確認")
                    }
                    val extra=if(original!=null&&original.nodes.none{it.id==n.id})word("临时新增","追加")else time?.let{word("计划 ","予定 ")+it}
                    YListRow(n.title,note=listOfNotNull(extra,status,live?.date?.takeIf{it!=d}).joinToString(" · "),onClick={
                        if(n.place!=null)show("place",n.place+"/"+n.revision)else if(live!=null && p.days.any{it.date==live.date}){select(live.date);show("node",live.id)}
                    })
                }
                visits.filter{v->actual.values.none{(it.visit?:it.node)==v.id}}.forEach{v->
                    revisions[v.revisionId]?.let{old->YListRow(old.fields.name,Modifier.testTag("review-visit-"+v.id),
                        note=word("临时到访","訪問"),onClick={show("place",v.placeId+"/"+v.revisionId)})}
                }
                if(p.days.any{it.date==d})YLink(word("当天行程","この日の旅程"),{clear();select(d);tab("plan")})
            }
        }
    }
}
@Composable private fun PlanUi.Baseline(){
    val v=state.versions.find{it.id==t.baselineId}
    YListRow(when{
        v==null->word("缺少出发版","出発時の版なし")
        v.reason=="NAMED"->word("指定版本","指定した版")+" · "+v.name
        t.baseline=="CANDIDATE"->word("出发候选版","出発時の候補版")
        else->word("出发版","出発時の版")
    },onClick={show("versions")})
}
@Composable internal fun PlanUi.Report(){
    val old by produceState<Itinerary?>(null,t){value=t.baselineId?.let{vm.travel.version(t,it)}}
    val basis=old?.basis?:t.budgetBasis
    val totals=totals(basis)
    TravelPage(word("费用回顾","費用の振り返り"),close){
        Baseline()
        TravelSection("01",basisName(basis))
        val estimate=old?.departureEstimate(me)
        FactRow(word("出发估算","出発時の見積もり"),cash(estimate))
        FactRow(word("实际净额","実質支出"),cash(totals.spent))
        FactRow(word("差额","差額"),cash(estimate?.let{totals.spent-it}))
        FactRow(word("预算剩余","予算残高"),cash(totals.balance))
        FactRow(word("本人承担","自分の負担"),cash(totals("MINE").spent))
        FactRow(word("全团人均","全員の一人当たり"),cash(totals("GROUP").spent/available.size))
        val points=totals.points.filter{it.kind=="ACTUAL"}
        val locations=costLocations(points)
        val noPlace=word("无地点","場所なし")
        val rows=mapOf(word("分类","カテゴリー") to points.groupBy{row->s.categories.find{it.id==row.category}?.name},
            word("日期","日付") to points.groupBy{it.date},word("区域","地域") to points.groupBy{row->
                locations.areaName(row)?:noPlace
            })
        rows.entries.forEachIndexed{i,(name,values)->
            TravelSection("0${i+2}",name)
            values.forEach{(key,group)->FactRow(key?:word("未指定","未指定"),cash(group.sumOf{it.base}))}
        }
        YLink(word("同行与分摊","同行者と負担"),{show("party")})
        YLink(word("流水与退款","明細と返金"),{show("cash")})
        YLink(word("消费地图","支出マップ"),{show("map-cost")})
        p.tickets.filter{it.type=="PASS"}.forEach{ticket->
            YListRow(ticket.name,value=passSavingText(ticket),note=word("实际节省","実際の節約"),onClick={show("ticket",ticket.id)})
        }
    }
}
@Composable private fun Photo(vm:AppViewModel,a:Asset,open:()->Unit){
    val file by produceState<FileBlobEntity?>(null,a){value=a.fileId?.let{vm.repository.dao.file(a.bookId,it)}}
    file?.let{MediaThumbnail(vm.repository,it,Modifier.padding(3.dp).size(106.dp).clickable(role=Role.Button,onClickLabel=a.originalName,onClick=open),crop=true)}
}
@Composable internal fun PlanUi.Album(){
    val photos=assets.filter{it.activityId==t.activityId&&it.kind in setOf("PHOTO","COVER")&&it.mime.startsWith("image/")}
    TravelPage(word("旅行照片","旅の写真"),close){
        ImportControls(vm,FileTarget(t.bookId,t.activityId,date=date,kind="PHOTO",tripUuid=t.tripUuid))
        FlowRow{photos.forEach{photo->Photo(vm,photo){show("photo",photo.id)}}}
    }
}
@Composable internal fun PlanUi.PhotoEditor(a:Asset){
    var d by rememberSaveable{mutableStateOf(a.date)}
    var place by rememberSaveable{mutableStateOf(a.placeId)}
    var cover by rememberSaveable{mutableStateOf(a.kind=="COVER")}
    var delete by remember{mutableStateOf(false)}
    val context=LocalContext.current
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(a.mime)){uri->
        if(uri!=null)vm.execute{
            val blob=requireNotNull(vm.repository.dao.file(t.bookId,requireNotNull(a.fileId)))
            requireNotNull(context.contentResolver.openOutputStream(uri)).use{out->vm.repository.mediaFile(blob).inputStream().use{it.copyTo(out)}}
        }
    }
    GuardUnsavedChanges(d!=a.date||place!=a.placeId||cover!=(a.kind=="COVER"))
    YSheet(a.originalName,close){
        var preview by remember{mutableStateOf(false)}
        Photo(vm,a){preview=true}
        if(preview){
            val file by produceState<FileBlobEntity?>(null,a){value=a.fileId?.let{vm.repository.dao.file(a.bookId,it)}}
            file?.let{MediaPreview(vm.repository,it,{preview=false})}
        }
        TravelChoice(word("日期","日付"),d.orEmpty(),listOf("" to word("整趟旅行","旅全体"))+p.days.map{it.date to label(it.date)}){d=it.opt()}
        TravelChoice(word("地点","場所"),place.orEmpty(),listOf("" to word("不指定","指定なし"))+scopedPlaces("",place).map{it.place.id to it.fields.name}){place=it.opt()}
        YToggle(word("用作封面","カバーに設定"),cover,{cover=it})
        YButton(word("保存","保存"),{vm.execute(close){vm.travel.photo(t,a,d,place,cover)}},primary=true)
        YLink(word("导出图文","画像を書き出す"),{show("product","photo:"+a.id)})
        if(a.origin=="MATERIAL")YLink(word("导出原图（含元数据）","元の写真を保存（メタデータを含む）"),{export.launch(a.originalName)})
        YLink(word("移除照片","写真を削除"),{delete=true},danger=true)
    }
    if(delete)YSheet(word("从本次旅行移除，独占文件会永久删除。","旅から外し、専用ファイルを完全に削除します。"),{delete=false},danger=true){
        YButton(word("删除","削除"),{vm.execute(close){vm.travel.detach(a)}},danger=true)
    }
}

@Composable private fun StampTile(city:City,open:()->Unit){
    val theme=LocalYohaku.current
    val journal=theme.id=="journal"
    val objects=theme.id=="objects"
    val shape=if(objects)RoundedCornerShape(18.dp) else if(journal)CircleShape else RoundedCornerShape(0.dp)
    Column(Modifier.padding(vertical=6.dp).width(104.dp).then(when{
        objects->Modifier.shadow(3.dp,shape).background(theme.soft)
        journal->Modifier.rotate(if(city.name.length%2==0)-6f else 5f).border(2.dp,theme.warm,shape)
        else->Modifier.border(1.dp,theme.ink,shape)
    }).testTag("stamp-"+city.id).clickable(role=Role.Button,onClick=open).padding(9.dp),horizontalAlignment=Alignment.CenterHorizontally){
        TripArt(if(objects||journal)"STAMP" else "CITY",Modifier.size(56.dp))
        YText(city.displayName(),14,color=if(journal)theme.warm else theme.ink)
    }
}

@Composable internal fun World(s:BookSnapshot,vm:AppViewModel,initial:String="",close:()->Unit){
    val b=s.book.id
    val trips by remember(b){vm.travel.dao.observeTrips(b)}.collectAsStateWithLifecycle(emptyList())
    val history by remember(b){vm.travel.dao.history(b)}.collectAsStateWithLifecycle(emptyList())
    val directory by remember(b){vm.travel.dao.cities(b)}.collectAsStateWithLifecycle(emptyList())
    val eligible=trips.filter{t->t.enabled&&s.availableActivities.any{it.id==t.activityId}}
    val visits=history.filter{v->eligible.any{it.activityId==v.activityId}}
    val cities=directory.filter{c->visits.any{it.cityId==c.id}}
    val points=cities.filter{it.latE7!=null&&"MAP" in it.coordUses.split(',')&&it.coordSource!=null&&it.coordLicense!=null&&it.coordVersion!=null&&it.attribution!=null}
    var selected by rememberSaveable{mutableStateOf(initial)}
    var archive by rememberSaveable{mutableStateOf("")}
    val theme=LocalYohaku.current
    TravelPage(word("世界足迹","世界の足あと"),close){
        var size by remember{mutableStateOf(IntSize.Zero)}
        var zoom by remember{mutableStateOf<City?>(null)}
        val scale=if(zoom==null)1f else 26f
        fun City.x()=(lngE7!!/1e7f+180)/360
        fun City.y()=(90-latE7!!/1e7f)/180
        val cx=zoom?.x()?:.5f
        val cy=zoom?.y()?:.5f
        Box(Modifier.fillMaxWidth().aspectRatio(2f).clipToBounds().background(theme.soft).onSizeChanged{size=it}){
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr){
                Image(painterResource(R.drawable.travel_world),null,Modifier.matchParentSize().graphicsLayer{
                    scaleX=scale;scaleY=scale;translationX=(.5f-cx)*scale*size.width;translationY=(.5f-cy)*scale*size.height
                },colorFilter=ColorFilter.tint(theme.ink.copy(alpha=.32f)))
                val groups=points.groupBy{((it.x()-cx)*scale*8).roundToInt() to ((it.y()-cy)*scale*4).roundToInt()}
                groups.values.forEach{group->
                    val c=group.first()
                    val title=group.map{it.displayName()}.joinToString()
                    Box(Modifier.absoluteOffset{IntOffset((((c.x()-cx)*scale+.5f)*size.width).roundToInt()-24.dp.roundToPx(),
                        (((c.y()-cy)*scale+.5f)*size.height).roundToInt()-24.dp.roundToPx())}.size(48.dp)
                        .semantics{contentDescription=title}.clickable(role=Role.Button){if(group.size>1&&zoom==null)zoom=c else selected=c.id},
                        contentAlignment=Alignment.Center){
                        Box(Modifier.size(if(group.size>1)24.dp else 13.dp).background(theme.accent,CircleShape),contentAlignment=Alignment.Center){
                            if(group.size>1)YText(group.size.toString(),13,color=theme.surface)
                        }
                    }
                }
            }
        }
        if(zoom!=null)YLink(word("返回世界地图","世界地図へ"),{zoom=null})
        YText("Made with Natural Earth",12)
        if(cities.isEmpty())YText(word("暂无已确认的城市","訪問済みの都市はありません"))
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            cities.forEach{city->StampTile(city){selected=city.id}}
        }
        cities.filterNot{it in points}.forEach{YText(it.displayName()+word(" · 未定位"," · 位置未設定"))}
        if(visits.any{it.cityId==null})YText(word("未指定城市","都市未指定")+" · "+visits.count{it.cityId==null})
    }
    cities.find{it.id==selected}?.let{city->
        YSheet(city.displayName(),{selected=""}){
            val list=visits.filter{it.cityId==city.id}
            city.sourceInfo()
            list.groupBy{it.activityId}.forEach{(id,group)->
                val a=s.availableActivities.single{it.id==id}
                val places by produceState<List<PlaceRevision>>(emptyList(),group){value=vm.travel.places.pinned(b,group.map{it.revisionId}.distinct())}
                val assets by remember(b,id){vm.travel.places.assets(b,id)}.collectAsStateWithLifecycle(emptyList())
                YListRow(a.name,Modifier.testTag("archive-"+id),note=group.map{it.date}.distinct().joinToString(),onClick={archive=id})
                YText(places.joinToString(" · "){it.fields.name})
                Row(Modifier.horizontalScroll(rememberScrollState())){
                    assets.filter{it.kind in setOf("PHOTO","COVER")&&it.mime.startsWith("image/")&&group.any{v->v.placeId==it.placeId||it.placeId==null&&v.date==it.date}}.forEach{photo->Photo(vm,photo){archive=id}}
                }
            }
        }
    }
    eligible.find{it.activityId==archive}?.let{trip->
        val a=s.availableActivities.single{it.id==archive}
        val state by produceState<PlanState?>(null,trip){value=vm.travel.state(b,trip.activityId)}
        val assets by remember(b,archive){vm.travel.places.assets(b,archive)}.collectAsStateWithLifecycle(emptyList())
        var selectedPhoto by remember{mutableStateOf<Asset?>(null)}
        TravelPage(a.name,{archive=""}){
            TripCover(a,trip,vm)
            YText(trip.defaultZone)
            Row(Modifier.horizontalScroll(rememberScrollState())){
                assets.filter{it.kind in setOf("PHOTO","COVER")&&it.mime.startsWith("image/")}.forEach{photo->Photo(vm,photo){selectedPhoto=photo}}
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
@Composable internal fun CopyTrip(vm:AppViewModel,s:BookSnapshot,initial:Trip?,onCreated:()->Unit={},close:()->Unit){
    val trips by remember(s.book.id){vm.travel.dao.observeTrips(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val available=trips.filter{t->t.enabled&&s.availableActivities.any{it.id==t.activityId}}
    var source by rememberSaveable{mutableStateOf(initial?.activityId)}
    val trip=initial?:available.find{it.activityId==source}
    var preview by remember{mutableStateOf<RevisitPreview?>(null)}
    var created by rememberSaveable{mutableStateOf("")}
    fun finish(){close();if(created.isNotEmpty())onCreated()}
    TravelPage(word("复制旅行","旅をコピー"),::finish){
        if(created.isNotEmpty()){
            YButton(word("打开新旅行","新しい旅を開く"),{finish();vm.navigate("life/"+created)},Modifier.testTag("copy-open"),primary=true)
            return@TravelPage
        }
        if(trip==null){
            available.forEach{t->YListRow(s.availableActivities.single{it.id==t.activityId}.name,note=t.reviewedStart,onClick={source=t.activityId})}
            if(available.isEmpty())YText(word("暂无可复制的旅行","コピーできる旅はありません"))
            return@TravelPage
        }
        val original=s.availableActivities.single{it.id==trip.activityId}
        val f=fields(trip.tripUuid){
            this["name"]=original.name;this["start"]=LocalDate.now(vm.repository.clock).plusDays(1).toString();this["end"]=LocalDate.parse(this["start"]).plusDays(TravelDates(original.startDate,original.endDate).nights).toString()
            listOf("plan","favorites","transport","hotels","checklist","budget","alternatives").forEach{this[it]="1"}
        }
        val r=preview
        if(r==null){
            f.field("name",word("新名称","新しい名前"))
            var owner by remember{mutableStateOf<YDateSelection?>(null)}
            YDateFields(listOf(YDateField("start",word("开始日期","開始日"),f["start"],true),
                YDateField("end",word("结束日期","終了日"),f["end"],true)),owner,{owner=it},{k,v->
                f[k]=v
                if(k=="start")f["confirmed"]="1"
                if(k=="start")f["end"]=LocalDate.parse(v).plusDays(TravelDates(original.startDate,original.endDate).nights).toString()
            },displayValues=if(f.yes("confirmed"))null else listOf(word("选择日期","日付を選択"),"—"))
            f.toggle("plan",word("行程与预约候选","旅程と予約候補"))
            if(f.yes("plan"))f.toggle("alternatives",word("备选方案","代替プラン"))
            f.toggle("favorites",word("收藏","お気に入り"))
            f.toggle("transport",word("交通候选","交通候補"))
            f.toggle("hotels",word("住宿候选","宿泊候補"))
            f.toggle("checklist",word("清单","リスト"))
            f.toggle("budget",word("预算","予算"))
            f.toggle("alerts",word("提醒设置（暂停）","通知設定（停止）"))
            YButton(word("预览","プレビュー"),{vm.execute{
                preview=vm.travel.copyPreview(trip,f["name"],f["start"],f["end"],CopyOptions(f.yes("plan"),f.yes("favorites"),f.yes("transport"),f.yes("hotels"),f.yes("checklist"),f.yes("budget"),f.yes("alerts"),f.yes("alternatives")))
            }},primary=true,enabled=f.yes("confirmed")&&f["start"].isNotBlank()&&f["end"].isNotBlank()&&f["name"].isNotBlank())
        }else{
            val copy=r.value
            YText(r.activity.activity.name)
            YText(word("需重新核对营业日、时区和可订性。订单仅留候选，不带原票、付款或到访。","営業日・時差・空き状況を再確認してください。予約は候補のみで、チケット・支払い・訪問は引き継ぎません。"))
            copy.days.forEach{d->
                TravelSection(d.date.replace('-','/'),d.zone)
                YText(copy.stops(d.date).joinToString(" → "){it.title}.ifBlank{"—"})
                copy.times(d.date).issues.filter{it.warning}.forEach{YText(problem(it))}
            }
            copy.nodes.filter{n->copy.days.none{it.date==n.date}}.forEach{YText(word("待安排","未配置")+" · "+it.title)}
            copy.orders.forEach{o->
                val last=o.stay?.checkOut?.date?:o.segments.lastOrNull()?.arrive?.date?:o.end?.date?:o.date
                val outside=listOfNotNull(o.date,last).any{it !in r.activity.activity.startDate..r.activity.activity.endDate}
                FactRow(o.title,o.date.orEmpty()+" · "+statusName(o.state)+if(outside)word(" · 超期，需重选"," · 期間外・再選択")else "")
            }
            YText(word("备选方案 ${r.alternatives.size} · 收藏 ${r.favorites.size}","代替プラン ${r.alternatives.size} · お気に入り ${r.favorites.size}"))
            r.prep.items.forEach{FactRow(it.title,it.deadline(r.activity.activity.startDate,trip.defaultZone)?.toString()?:"× ${it.quantity}")}
            YButton(word("创建新旅行","新しい旅を作成"),{vm.execute{created=vm.travel.copyTrip(r)}},primary=true)
            YLink(word("返回修改","修正する"),{preview=null})
        }
    }
}

internal fun travelLength(m:Long)=if(m<1000)"$m\u00a0m" else m.toBigDecimal().movePointLeft(3).stripTrailingZeros().toPlainString()+"\u00a0km"
