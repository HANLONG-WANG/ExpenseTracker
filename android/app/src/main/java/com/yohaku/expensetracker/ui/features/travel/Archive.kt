package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest

@Composable internal fun PlanUi.ReviewLinks(){
    val history by remember(t.bookId){vm.travel.dao.history(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val visits=history.filter{it.activityId==t.activityId}
    val cities=visits.mapNotNull{it.cityId}.distinct()
    val directory by remember(t.bookId){vm.travel.dao.cities(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val photos=albumPhotos()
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
    val photos=albumPhotos()
    TravelPage(word("旅行回顾","旅の振り返り"),close){
        val activity=s.activities.single{it.id==t.activityId}
        TripCover(activity,t,vm)
        YList{
            YListRow(word("旅行照片","旅の写真"),Modifier.testTag("review-photos"),value=photos.size.toString(),onClick={show("album")})
            YListRow(word("费用回顾","費用の振り返り"),Modifier.testTag("review-report"),value=cash(totals().spent),note=basisName(t.budgetBasis),onClick={show("report")})
            YListRow(word("原计划与到访","出発時の予定と訪問"),Modifier.testTag("review-compare"),onClick={show("compare")})
        }
        if(photos.isNotEmpty())Row(Modifier.horizontalScroll(rememberScrollState())){
            photos.take(5).forEach{photo->Photo(vm,photo){show("photo",photo.id)}}
        }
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
        for(liked in listOf(true,false)){
            val places=library.filter{it.place.id !in aliases}.filter{item->
                val fav=favorites.find{it.placeId==item.place.id}
                if(liked)item.place.id in ids && (fav?.preference?:item.place.preference).liked else fav!=null&&item.place.id !in ids
            }
            if(places.isEmpty())continue
            TravelSection("",if(liked)word("喜欢的地点","好きな場所")else word("没去成的收藏","行けなかったお気に入り"))
            places.forEach{item->
                val visit=visits.filter{(aliases[it.placeId]?:it.placeId)==item.place.id}.maxWithOrNull(compareBy<Visit>{it.date}.thenBy{it.confirmedAt})
                val label=if(visit==null)item.fields.name else pinned.find{it.id==visit.revisionId}?.fields?.name?:return@forEach
                YListRow(label,Modifier.testTag("review-place-"+item.place.id),
                    onClick={show("place",visit?.let{it.placeId+"/"+it.revisionId}?:item.place.id)})
            }
        }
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
internal fun Asset.isAlbumPhoto()=(kind=="PHOTO" || kind=="COVER") && mime.startsWith("image/")

private fun PlanUi.albumPhotos()=assets.filter{it.activityId==t.activityId && it.isAlbumPhoto()}

@Composable internal fun Photo(vm:AppViewModel,a:Asset,modifier:Modifier=Modifier.size(106.dp),open:()->Unit){
    val file by produceState<FileBlobEntity?>(null,a.fileId){value=a.fileId?.let{vm.repository.dao.file(a.bookId,it)}}
    val theme=LocalYohaku.current
    val frame=when(theme.id){
        "journal"->Modifier.padding(5.dp).rotate(if(a.id.hashCode()%2==0)1.8f else -1.8f)
            .shadow(2.dp).background(theme.surface).padding(start=5.dp,end=5.dp,top=5.dp,bottom=12.dp)
        "objects"->Modifier.padding(5.dp).shadow(3.dp,RoundedCornerShape(15.dp)).background(theme.surface)
            .padding(3.dp).clip(RoundedCornerShape(12.dp))
        else->Modifier.padding(2.dp)
    }
    Box(modifier.then(frame).background(theme.soft).clickable(role=Role.Button,onClickLabel=a.originalName,onClick=open)){
        file?.let{MediaThumbnail(vm.repository,it,Modifier.fillMaxSize(),crop=true)}
        if(a.kind=="COVER")YText(word("封面","カバー"),12,Modifier.align(Alignment.BottomStart)
            .background(theme.ink).padding(horizontal=6.dp,vertical=2.dp),color=theme.surface)
    }
}

@Composable internal fun PlanUi.Album(){
    val photos=albumPhotos()
    val context=LocalContext.current
    val cover=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){uri->
        if(uri!=null)vm.inbox.submit(context,listOf(uri),target=t.target().copy(kind="COVER"))
    }
    TravelPage(word("旅行照片","旅の写真"),close,action={
        YLink(word("更换封面","カバー変更"),{
            cover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },Modifier.testTag("album-cover"))
    }){
        ImportControls(vm,t.target().copy(date=LocalTravelDay.current,kind="PHOTO"))
        val columns=if(LocalYohaku.current.id=="journal")2 else 3
        photos.sortedBy{it.date.orEmpty()}.groupBy{it.date}.forEach{(day,group)->
            TravelSection("",day?:word("整趟旅行","旅全体"))
            group.chunked(columns).forEach{row->
                Row(Modifier.fillMaxWidth()){
                    row.forEach{photo->key(photo.id){
                        Photo(vm,photo,Modifier.weight(1f).aspectRatio(1f)){show("photo",photo.id)}
                    }}
                    if(row.size<columns)Spacer(Modifier.weight((columns-row.size).toFloat()))
                }
            }
        }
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
    val changed=d!=a.date||place!=a.placeId||cover!=(a.kind=="COVER")
    val busy by vm.busy.collectAsStateWithLifecycle()
    TravelDraft(word("管理照片","写真の管理"),changed,busy,close){
        var preview by remember{mutableStateOf(false)}
        val file by produceState<FileBlobEntity?>(null,a.fileId){value=a.fileId?.let{vm.repository.dao.file(a.bookId,it)}}
        file?.let{blob->
            val theme=LocalYohaku.current
            val frame=when(theme.id){
                "journal"->Modifier.shadow(2.dp).background(theme.surface).padding(8.dp)
                "objects"->Modifier.clip(RoundedCornerShape(18.dp)).background(theme.soft)
                else->Modifier.background(theme.soft)
            }
            MediaThumbnail(vm.repository,blob,Modifier.fillMaxWidth().height(225.dp).then(frame)
                .clickable(role=Role.Button,onClickLabel=word("放大照片","写真を拡大")){preview=true})
            if(preview)MediaPreview(vm.repository,blob.copy(mime=a.mime,originalName=a.originalName),{preview=false})
        }
        YText(a.originalName,LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
        TravelChoice(word("日期","日付"),d.orEmpty(),listOf("" to word("整趟旅行","旅全体"))+p.days.map{it.date to label(it.date)}){d=it.opt()}
        TravelChoice(word("地点","場所"),place.orEmpty(),listOf("" to word("不指定","指定なし"))+scopedPlaces("",place).map{it.place.id to it.fields.name}){place=it.opt()}
        YToggle(word("用作封面","カバーに設定"),cover,{cover=it})
        SheetDock {
            YButton(word("保存修改","変更を保存"),{vm.execute(close){vm.travel.photo(t,a,d,place,cover)}},primary=true,enabled=changed&&!busy)
        }
        YLink(word("导出图文","画像を書き出す"),{show("product","photo:"+a.id)})
        if(a.origin=="MATERIAL")YLink(word("导出原图（含元数据）","元の写真を保存（メタデータを含む）"),{export.launch(a.originalName)})
        YLink(word("移除照片","写真を削除"),{delete=true},danger=true)
    }
    if(delete)YSheet(word("移除照片？","写真を外しますか？"),{delete=false},danger=true){
        YText(a.originalName,bold=true)
        YText(word("从本次旅行移除，独占文件会永久删除。","旅から外し、専用ファイルを完全に削除します。"))
        YActionRow {
            YButton(word("取消","キャンセル"),{delete=false})
            YButton(word("移除照片","写真を外す"),{vm.execute(close){vm.travel.detach(a)}},primary=true,danger=true,enabled=!busy)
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
