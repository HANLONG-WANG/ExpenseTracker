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

@Composable internal fun PlanUi.AddStop(before:String?){
    val ui=this
    var query by rememberSaveable{mutableStateOf("")}
    var creating by rememberSaveable{mutableStateOf(false)}
    YSheet(travelText(R.string.travel_add_stop)+" · "+label(date),close){
        if(before!=null)p.nodes.find{it.id==before}?.let{YText(word("插到「${it.title}」之前","「${it.title}」の前に挿入"))}
        YField(word("地点、地址或地图链接","場所・住所・地図リンク"),query,{query=it})
        FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            YLink(word("搜索地点","スポット検索"),{map.near=null;map.searchAfter=p.stops(date).zipWithNext().find{it.second.id==before}?.first?.id;show("search")})
            YLink(word("新地点","新しい場所"),{creating=true})
            listOf("STOP","FREE","NOTE","BUFFER","BAG").forEach{kind->
                YLink(if(kind=="STOP")word("手填一站","予定を入力") else kindName(kind),{
                    show("edit","+$kind/"+before.orEmpty())
                },Modifier.testTag("add-"+kind))
            }
            YLink(travelText(R.string.travel_transport),{show("book","TRANSPORT@"+before.orEmpty())})
            YLink(travelText(R.string.travel_stay),{show("book","STAY@"+before.orEmpty())})
            YLink(travelText(R.string.travel_booking),{show("book","MEAL@"+before.orEmpty())})
            YLink(word("已有预订","予約一覧"),{show("orders")})
            YLink(word("导入原件","原本を保存"),{show("files")})
        }
        scopedPlaces(query).forEach{item->
            YListRow(item.fields.name,note=item.fields.address,leading={PlaceImage(vm,photo(item.place.id),item.fields.category,Modifier.size(42.dp))},
                onClick={propose{withPlace(draft(item),before)}})
        }
        if(creating)PlaceEditor(s,vm,t,null,null,emptyList(),null,null,{creating=false},{creating=false;query=""})
    }
}

@Composable internal fun PlanUi.NodeSheet(n:Stop){
    val ui=this
    val row=p.times(n.date).rows.single{it.stop.id==n.id}
    val fact=p.facts.find{it.node==n.id}
    val cost=p.costs.find{it.target==n.order && it.amount!=null}?:p.costs.find{it.target==n.id}
    val order=p.orders.find{it.id==n.order}
    YSheet(n.title,close){
        val item=place(n.place)
        if(item!=null){
            PlaceImage(vm,photo(n.place),item.fields.category,Modifier.fillMaxWidth().height(136.dp),true)
            val pin by produceState<PlaceRevision?>(null,n){value=vm.travel.places.revisions(t.bookId,item.place.id).first().find{it.id==n.revision}}
            ListingBadge(vm,t.bookId,n.place)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                YLink(travelText(R.string.travel_map),{map.picked=n.id;map.dates=emptySet();map.view.go(pin?.fields?.geo());clear();tab("map")})
                if(pin?.fields?.geo()!=null)YLink(travelText(R.string.travel_nearby),{map.near=pin?.fields?.geo();map.nearRevision=pin?.id;map.searchAfter=n.id;show("search")})
            }
            YListRow(pin?.fields?.name?:n.title,Modifier.testTag("node-place-"+n.id),note=pin?.fields?.address.orEmpty(),onClick={show("place",item.place.id+"/"+n.revision)})
            if(n.revision!=item.place.currentRevisionId && !p.locked(n)){
                YLink(word("核对新地址","新しい住所を確認")+" · "+item.fields.address,{
                    propose{p.copy(nodes=p.nodes.map{if(it.id==n.id)it.copy(revision=item.place.currentRevisionId,
                        title=item.fields.name,opens=item.fields.hours,closed=item.fields.closed) else it},
                        moves=p.moves.map{if(it.from==n.id || it.to==n.id)it.copy(active=false,origin=null,destination=null)else it})}
                })
            }
        }
        if(!n.system)CloudStart(vm,t,t.target(),"cloud-stop",p.cloudSeed(setOf(n.id)))
        YText(n.date+" · "+row.zone)
        YText(listOfNotNull(row.begin?.clockAt(row.zone),row.finish?.clockAt(n.end?.zone?:row.zone)).joinToString(" — "),22,number=true)
        if(n.time!=null)YText(word("计划 ","予定 ")+n.time)
        if(n.opens.isNotBlank())YText(listOf(n.opens,n.closed).filter{it.isNotBlank()}.joinToString(" · "))
        if(n.note.isNotBlank())YText(n.note)
        if(cost!=null)ProjectRow(cost)
        row.issues.forEach{YText(problem(it),color=LocalYohaku.current.warm)}
        if(row.issues.any{it.code==Problem.GAP})YLink(word("在空档插入","空き時間に追加"),{show("add",n.id)})
        if(row.issues.any{it.code in listOf(Problem.MISSED,Problem.LATE,Problem.UNKNOWN_MOVE)}){
            val before=p.stops(n.date).takeWhile{it.id!=n.id}.lastOrNull{!it.skipped && it.geographic}
            if(before!=null){
                YLink(word("改前段移动","直前の移動を変更"),{show("leg",n.id)})
                if(!p.locked(before))YLink(word("调整上一站","前の予定を調整")+" · "+before.title,{show("node",before.id)})
            }
            YLink(word("优化余程","残りを最適化"),{show("optimize")})
        }
        if(order!=null)YListRow(order.title,value=statusName(order.state),onClick={show("order",order.id)})
        TicketLink(n)
        if(n.geographic)MapActions(vm,Endpoint(n.title,n.place,n.revision),trip=t)
        if(!n.system && fact==null)SkipVisit(n)
        if(!n.system && n.order==null && fact==null){
            YButton(word("编辑安排","予定を編集"),{show("edit",n.id)},Modifier.testTag("node-edit"),primary=true)
            if(!n.immovable){
                YLink(word("移动、复制或移出","移動・コピー・削除"),{picked.value=listOf(n.id);show("transfer","move")},Modifier.testTag("transfer-node"))
            }
            if(row.eta!=null && n.time!=row.eta.clockAt(row.zone) && !n.fixed)
                YLink(word("采用预计抵达","到着予定を採用")+" "+row.eta.clockAt(row.zone),{
                    propose{p.copy(nodes=p.nodes.map{if(it.id==n.id)it.copy(time=row.eta.clockAt(row.zone),mode="FLEX") else it})}
                })
            if(n.geographic)YLink(word("关联新预约","予約を追加"),{show("book","MEAL/"+n.id)},Modifier.testTag("book-node"))
        }
        if(!n.system && !n.skipped && n.date<=LocalDate.now(vm.repository.clock.withZone(ZoneId.of(row.zone))).toString()){
            var city by rememberSaveable(n.id){mutableStateOf(fact?.city?:n.area.ifBlank{null}?:item?.place?.cityId?:p.day(n.date).city.orEmpty())}
            if(fact==null&&item!=null&&cities.isNotEmpty())TravelChoice(word("到访城市","訪問都市"),city,cities.map{it.id to it.displayName()}){city=it}
            val f=fields{this["arrive"]=fact?.arrival?.let{Instant.ofEpochMilli(it).clockAt(row.zone)}.orEmpty()
                this["leave"]=fact?.departure?.let{Instant.ofEpochMilli(it).clockAt(row.zone)}.orEmpty()}
            GuardFormChanges(city)
            f.field("arrive",travelText(R.string.travel_actual_arrival),hint="HH:mm")
            f.field("leave",travelText(R.string.travel_actual_departure),hint="HH:mm")
            YButton(word("确认到访并重算余程","訪問を記録して再計算"),{
                propose("FACT"){
                    fun time(key:String)=f[key].opt()?.let{Stamp(n.date,it,row.zone).instant.toEpochMilli()}
                    val arrival=time("arrive")?:time("leave")?:now
                    require(Instant.ofEpochMilli(arrival).atZone(ZoneId.of(row.zone)).toLocalDate().toString()==n.date)
                    p.copy(facts=p.facts.filterNot{it.node==n.id}+Actual(n.id,arrival,time("leave"),fact?.visit?:newKey(),city.opt()))
                }
            })
        }
        YLink(word("记一笔","記録"),{if(cost!=null)show("cost",cost.id)else{ui.clear();entry()}})
    }
}

@Composable internal fun PlanUi.StopEditor(old:Stop?,id:String){
    val kind=old?.kind?:id.substringBefore('/').removePrefix("+")
    val before=id.substringAfter('/',"").opt()
    val title=kindName(kind)
    val f=fields{
        this["title"]=old?.title?:title;this["place"]=old?.place.orEmpty()
        this["mode"]=old?.mode?:if(kind in setOf("NOTE","STOP"))"ORDER" else "FLEX"
        this["time"]=old?.time.orEmpty();this["minutes"]=old?.minutes?.toString().orEmpty()
        this["end"]=old?.end?.time.orEmpty();this["zone"]=old?.zone?:day.zone
        put("time",old?.start);put("end",old?.end)
        this["buffer"]=old?.buffer?.toString().orEmpty();this["note"]=old?.note.orEmpty()
        this["locked"]=if(old?.locked==true)"1" else "0"
        this["before"]=if(old?.beforeMove!=false)"1" else "0"
        this["hours"]=old?.opens.orEmpty();this["closed"]=old?.closed.orEmpty();this["last"]=old?.lastEntry.orEmpty()
        this["date"]=old?.date?:date
    }
    val estimate=p.costs.find{it.target==old?.id}
    val money=priceFields(estimate)
    var charge by rememberSaveable{mutableStateOf(estimate!=null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val ui=this
    GuardUnsavedChanges(charge!=(estimate!=null))
    ActivityDraftSheet(travelText(R.string.travel_arrange)+" · "+label(date),f.changed() or money.changed() or (charge!=(estimate!=null)),busy,close){
        f.field("title",travelText(R.string.travel_stop_name))
        if(old==null || !p.locked(old))f.choice("date",word("日期","日付"),p.days.map{it.date to label(it.date)})
        if(kind=="STOP")PlacePicker(f,"place",travelText(R.string.travel_select_place))
        f.choice("mode",word("时间","時間"),listOf("ORDER" to travelText(R.string.travel_only_order),"FLEX" to travelText(R.string.travel_flex),
            "FIXED" to travelText(R.string.travel_fixed)))
        if(f["mode"]!="ORDER"){
            if(f["mode"]=="FIXED"){
                f.dateTime("time",travelText(R.string.travel_planned_arrival),f["date"],f["zone"])
                f.dateTime("end",word("结束时间","終了時刻"),f.v("timeD",f["date"]),f.v("timeZ",f["zone"]))
            }else{
                f.field("time",travelText(R.string.travel_planned_arrival),hint="HH:mm")
                f.field("minutes",word("停留分钟","滞在時間（分）"),true)
                ZonePicker(f["zone"],f["date"]){f["zone"]=it}
            }
        }
        if(kind!="STOP")f.toggle("before",word("在移动前安排","移動前に配置"))
        f.field("buffer",word("缓冲分钟","余裕（分）"),true)
        f.toggle("locked",word("锁定顺序和日期","順序と日付を固定"))
        if(kind=="STOP"){
            f.field("hours",word("营业时间","営業時間"),hint="09:00–18:00")
            f.field("closed",word("休息日","休業日"))
            f.field("last",word("停止入场","最終入場"),hint="HH:mm")
        }
        f.field("note",word("备注","メモ"))
        YToggle(travelText(R.string.travel_estimate),charge,{charge=it})
        if(charge)PriceEditor(money)
        SheetDock(aboveKeyboard=true){YButton(travelText(R.string.travel_review_stop),{
            if(!f.checkFields(if(f["mode"]=="FIXED")listOf("time","end") else emptyList(),
                    when(f["mode"]){"ORDER"->listOf("last");"FIXED"->listOf("time","end","last");else->listOf("time","last")}))return@YButton
            if(charge && !money.checkDue())return@YButton
            propose{
                val d=f["date"];val mode=f["mode"]
                val linked=place(f["place"])
                val fixed=mode=="FIXED"
                val start=if(fixed)requireNotNull(f.stamp("time",d,f["zone"])) else null
                val end=if(fixed)requireNotNull(f.stamp("end",start!!.date,start.zone)) else null
                require(start==null || start.date in t.reviewedStart..t.reviewedEnd){"请选择旅行期间的日期 / 旅行期間の日付を選択してください"}
                require(start==null || end!!.instant>=start.instant){"结束不得早于开始 / 終了時刻は開始以降にしてください"}
                val n=Stop(id=old?.id?:newKey(),date=start?.date?:d,title=f["title"].ifBlank{linked?.fields?.name.orEmpty()},kind=kind,
                    mode=mode,place=linked?.place?.id,revision=if(linked?.place?.id==old?.place)old?.revision else linked?.place?.currentRevisionId,zone=start?.zone?:f["zone"],
                    time=if(mode=="ORDER")null else f["time"].opt(),minutes=when(mode){"FIXED"->start!!.instant.untilMinutes(end!!.instant);"FLEX"->f.int("minutes");else->null},
                    start=start,end=end,buffer=f.int("buffer")?:0,note=f["note"],locked=f.yes("locked"),beforeMove=f.yes("before"),
                    opens=f["hours"].ifBlank{linked?.fields?.hours.orEmpty()},closed=f["closed"].ifBlank{linked?.fields?.closed.orEmpty()},
                    lastEntry=f["last"],skipped=old?.skipped==true)
                val next=if(old?.date==n.date)p.copy(nodes=p.nodes.map{if(it.id==n.id)n else it})else p.insert(n,before?.takeIf{n.date==date})
                next.price(if(charge)price(money,n.id,n.title)else null,n.id)
            }
        },Modifier.testTag("stop-preview"),primary=true,enabled=!busy && f["title"].isNotBlank())}
    }
}

@Composable internal fun PlanUi.DaySheet(){
    val ui=this
    val f=fields(date){
        this["title"]=day.title;this["note"]=day.note;this["zone"]=day.zone;this["start"]=day.start.orEmpty()
        this["city"]=day.city.orEmpty()
        this["maxWalk"]=day.walkLimit?.toString().orEmpty()
        this["origin"]=day.origin?.ifBlank{"-"}.orEmpty();this["destination"]=day.destination?.ifBlank{"-"}.orEmpty()
    }
    val busy by vm.busy.collectAsStateWithLifecycle()
    var confirmSelection by rememberSaveable(date){mutableStateOf(false)}
    if(confirmSelection){
        YSheet(word("放弃未保存的修改？","未保存の変更を破棄しますか？"),{confirmSelection=false},danger=true){
            YActionRow{
                YButton(word("继续填写","入力を続ける"),{confirmSelection=false})
                YButton(word("放弃并批量选择","破棄して複数選択"),{beginSelection()},primary=true,danger=true)
            }
        }
        return
    }
    ActivityDraftSheet(label(date),f.changed(),busy,close){
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            YActionChip(travelText(R.string.travel_check_conflicts),false,{show("times")})
            YActionChip(travelText(R.string.travel_weather),false,{show("weather")})
            YActionChip(word("优化","最適化"),false,{show("optimize")},Modifier.testTag("day-optimize"))
            if(p.stops(date).any{!it.system})YActionChip(word("批量选择","複数選択"),false,{
                if(f.changed())confirmSelection=true else beginSelection()
            },Modifier.testTag("day-multi"),enabled=!busy)
        }
        TravelSection("01",word("安排与版本","日程と版"))
        FlowRow(horizontalArrangement=Arrangement.spacedBy(16.dp)){
            YLink(travelText(R.string.travel_copy_day),{picked.value=p.stops(date).filterNot{it.system}.map{it.id};show("transfer","copy")})
            YLink(travelText(R.string.travel_swap_days),{show("transfer","swap")})
            YLink(word("备用方案","別プラン"),{show("alt")})
            YLink(travelText(R.string.travel_versions),{show("versions")})
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(16.dp)){
            YLink(word("分享当天","この日を共有"),{show("product","day:"+date)})
            CloudStart(vm,t,t.target().copy(date=date),"cloud-day",p.cloudSeed(p.stops(date).filterNot{it.system}.map{it.id}.toSet()))
        }
        TravelSection("02",word("当天设置","この日の設定"))
        f.field("title",word("日标题","日程名"))
        f.field("note",word("备注","メモ"))
        if(cities.isNotEmpty())f.choice("city",word("地区","地域"),listOf("" to word("默认","既定"))+cities.map{it.id to it.displayName()})
        f.field("start",word("出发时间","出発時刻"),hint="HH:mm")
        f.field("maxWalk",word("步行上限（分）","徒歩上限（分）"),true,hint=p.walkLimit?.toString())
        ZonePicker(f["zone"],date){f["zone"]=it}
        PlacePicker(f,"origin",travelText(R.string.travel_origin),true)
        PlacePicker(f,"destination",travelText(R.string.travel_destination_end),true)
        if(date==LocalDate.now(vm.repository.clock.withZone(ZoneId.of(day.zone))).toString()){
            val remaining=p.stops(date).filter{n->!n.skipped && p.facts.none{it.node==n.id}}
            if(remaining.isNotEmpty()){
                val start=fields{this["next"]=remaining.first().id}
                start.choice("next",word("从哪一站继续","再開地点"),remaining.map{it.id to it.title})
                YLink(word("从现在重算余程","今から再計算"),{
                    propose{p.copy(days=p.days.map{if(it==day)day.copy(resumeAt=now,resumeBefore=start["next"]) else it})}
                })
            }
        }
        SheetDock(aboveKeyboard=true){YButton(word("核对当天设置","この日の設定を確認"),{
            if(!f.checkFields(emptyList(),listOf("start")))return@YButton
            propose{
                fun side(key:String)=when(val v=f[key]){""->null;"-"->"";else->v}
                val updated=day.copy(title=f["title"],note=f["note"],zone=f["zone"],city=f["city"].opt(),
                    start=f["start"].opt(),walkLimit=f.int("maxWalk"),origin=side("origin"),destination=side("destination"))
                updated.start?.let{Stamp(date,it,updated.zone).confirmed()}
                p.copy(days=p.days.map{if(it==day)updated else it})
            }
        },Modifier.testTag("day-preview"),primary=true)}
    }
}


@Composable internal fun PlanUi.Transfer(kind:String){
    val ui=this
    val ids=picked.value.toSet()
    val selected=p.nodes.filter{it.id in ids}
    val f=fields{
        this["date"]=if(kind in setOf("copy","swap"))"" else date
        this["timing"]=TransferTime.KEEP.name
    }
    YSheet(word("安排到","移動先"),close){
        YText(selected.joinToString(" · "){it.title})
        f.choice("date",word("目标日期","日付"),p.days.filter{it.date!=date || kind !in setOf("copy","swap")}.map{it.date to label(it.date)})
        val dest=f["date"]
        val enabled=dest.isNotBlank()
        val available=p.stops(dest).filter{it.id !in ids && it.side!="START"}
        val before=f["before"].takeIf{key->available.any{it.id==key}}
        if(kind=="swap"){
            YButton(word("预览交换","入れ替えを確認"),{propose("BEFORE_REPLACE"){p.swap(date,dest)}},primary=true,enabled=enabled)
        }else{
            val slots=available.filter{it.side!="END"}
            TravelChoice(word("插入位置","挿入位置"),before.orEmpty(),listOf("" to word("末尾","末尾"))+
                slots.map{it.id to word("在「${it.title}」之前","「${it.title}」の前")}){f["before"]=it}
            if(enabled && available.isNotEmpty()){
                val index=slots.indexOfFirst{it.id==before}.takeIf{it>=0}?:slots.size
                val next=available.getOrNull(index)
                val previous=slots.getOrNull(index-1)
                YText(listOfNotNull(previous?.title,word("所选 ${selected.size} 站","選択した ${selected.size} 件"),next?.title)
                    .joinToString(" → "),14,color=LocalYohaku.current.accent)
            }
            if(selected.any{it.time!=null || it.minutes!=null}){
                f.choice("timing",word("安排时间","時刻の扱い"),listOf(
                    "KEEP" to word("保留原时间","元の時刻を保持"),
                    "RECALCULATE" to word("按抵达时间重算","到着に合わせて再計算"),
                    "UNSET" to word("清除指定时间，保留时长","指定時刻を解除し、所要時間を保持")))
            }
            val timing=TransferTime.valueOf(f["timing"])
            val mutable=selected.none{p.locked(it)}
            if(kind!="copy" && mutable)YButton(travelText(R.string.travel_move),{propose{p.transfer(ids,dest,false,before,timing)}},primary=true,enabled=enabled)
            YButton(travelText(R.string.travel_copy_plan),{propose{p.transfer(ids,dest,true,before,timing)}},enabled=enabled)
            if(kind!="copy"){
                YLink(word("另存备选方案","別プランに保存"),{show("alt","selection")})
                if(mutable){
                    val locations=selected.mapNotNull{it.place}
                    fun remove(favorites:List<String>)=propose(favorites=favorites){
                        p.copy(nodes=p.nodes.filterNot{it.id in ids},costs=p.costs.filterNot{it.target in ids && !it.committed})
                    }
                    if(locations.size==ids.size)YLink(word("移回收藏","お気に入りに戻す"),{remove(locations)})
                    YLink(word("移出行程和对应估算","旅程と見積もりから削除"),{remove(emptyList())},Modifier.testTag("remove-plan-node"),danger=true)
                }
            }
        }
    }
}

@Composable internal fun moveModes()=listOf("WALK" to word("步行","徒歩"),"TRAIN" to word("电车","電車"),
    "METRO" to word("地铁","地下鉄"),"LOCAL" to word("公交","バス"),"TAXI" to word("出租车","タクシー"),
    "DRIVE" to word("自驾","車"),"BIKE" to word("骑行","自転車"),"MIX" to word("混合接驳","乗り継ぎ"))
@Composable internal fun moveLabel(m:Move)=listOfNotNull(moveModes().find{it.first==m.mode}?.second?:vehicleName(m.mode),
    m.ride?.let{"$it "+word("分","分")}?:word("待查","未確認"),m.meters?.let{"$it m"},m.fares[m.selected]?.display()).joinToString(" · ")

@Composable internal fun PlanUi.MoveSheet(target:String){
    val ui=this
    val (a,b)=p.stops(date).pairs().firstOrNull{it.second.id==target}?:return
    val old=p.moves.find{it.active && it.from==a.id && it.to==b.id}
    val f=fields{
        this["mode"]=old?.mode?:"WALK";this["minutes"]=old?.minutes?.toString().orEmpty()
        this["meters"]=old?.meters?.toString().orEmpty();this["walk"]=old?.walk?.toString().orEmpty()
        this["wait"]=old?.wait?.toString().orEmpty();this["buffer"]=old?.buffer?.toString().orEmpty()
        this["summary"]=old?.summary.orEmpty()
        this["fixed"]=if(old?.departure!=null)"1" else "0";put("depart",old?.departure);put("arrive",old?.arrival)
        this["IC"]=old?.fares?.get("IC").input();this["CASH"]=old?.fares?.get("CASH").input()
        this["fare"]=old?.selected?:"OTHER"
        this["another"]="0"
    }
    val estimate=p.costs.find{it.target==old?.id}
    val cost=priceFields(estimate)
    val changed=f.changed() || cost.changed()
    val busy by vm.busy.collectAsStateWithLifecycle()
    TravelDraft(travelText(R.string.travel_move),changed,busy,close){
        val segment=t.target().copy(date=date,kind="ROUTE",from=a.id,to=b.id)
        ImportControls(vm,segment)
        CloudStart(vm,t,segment,"cloud-leg")
        estimate?.let{ProjectRow(it)}
        TravelSection("01",label(date))
        val origin=place(a.endpoint)?.fields?.name?:a.title
        TravelGroup{
            Row(Modifier.fillMaxWidth().clickable{show("node",a.id)}.heightIn(min=44.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                YIcon("pin",Modifier.size(18.dp));YText(origin,16,Modifier.weight(1f));YIcon("arrow",Modifier.size(15.dp))
            }
            Row(Modifier.fillMaxWidth().clickable{show("node",b.id)}.heightIn(min=44.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                YIcon("pin",Modifier.size(18.dp),LocalYohaku.current.warm);YText(b.title,16,Modifier.weight(1f));YIcon("arrow",Modifier.size(15.dp))
            }
        }
        MapActions(vm,Endpoint(b.title,b.place,b.revision),Endpoint(origin,a.endpoint,if(a.endpoint==a.place)a.revision else null),t,a.id to b.id)
        if(old?.order!=null){
            YListRow(old.summary,value=moveLabel(old),onClick={show("order",old.order)})
            return@TravelDraft
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            YLink(travelText(R.string.travel_timetable),{show("transit",target)},Modifier.testTag("leg-transit"))
            YLink(word("在线路线","オンライン経路"),{show("routes",target)},Modifier.testTag("leg-routes"))
        }
        old?.transit?.forEach{YText(it.from+" → "+it.to+" · "+it.serviceDate+" · "+it.run+" · "+it.version+" · "+it.source,13)}
        val choices=p.moves.filter{it.order==null && it.matches(a,b)}
        if(choices.size>1){
            YText(word("路线比较","経路を比較"),17)
            choices.forEach{route->
                val fare=p.costs.find{it.target==route.id}?.amount?.display()
                YRadioRow(moveLabel(route),route.active,{
                    if(!route.active)propose("BEFORE_REPLACE"){p.withMove(route)}
                },note=listOfNotNull(route.departure?.time,route.arrival?.time,route.summary.opt(),fare).joinToString(" · "))
            }
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(14.dp)){
            YLink(travelText(R.string.travel_schedule_lock),{show("book","TRANSPORT/"+target)})
            YLink(word("保存路线原件","経路資料を保存"),{show("files")})
        }
        p.moves.filter{!it.active && it.order==null && !it.matches(a,b) && (it.from==a.id||it.to==b.id)}.forEach{m->
            YLink((if(m.transit.isEmpty())word("重新接入 ","再接続 ")else word("作为手填路段重新接入 ","手入力区間として再接続 "))+moveLabel(m),{propose{p.withMove(m.copy(from=a.id,to=b.id,transit=emptyList()))}})
        }
        TravelSection("02",word("手填路段","区間を入力"))
        TravelGroup{
        val modes=moveModes()
        val choices=if(old!=null && modes.none{it.first==old.mode})modes+(old.mode to vehicleName(old.mode)) else modes
        f.choice("mode",word("方式","移動手段"),choices)
        f.field("summary",word("路线摘要","経路メモ"))
        f.toggle("fixed",word("固定发车","発車時刻を指定"))
        if(f.yes("fixed")){
            f.dateTime("depart",word("发车","出発"),date,day.zone)
            f.dateTime("arrive",travelText(R.string.travel_arrive),date,day.zone)
        }else{
            f.field("minutes",word("移动分钟","移動時間（分）"),true)
            f.field("wait",word("另计等候分钟","別途待ち時間（分）"),true)
        }
        f.field("buffer",word("换乘缓冲分钟","乗り換え余裕（分）"),true)
        f.field("meters",word("距离","距離")+" · m",true)
        if(f["mode"]!="WALK")f.field("walk",word("其中步行分钟","うち徒歩（分）"),true)
        }
        TravelSection("03",word("票价","運賃"))
        TravelGroup{
        f.field("IC",word("IC 票价","IC 運賃"),true)
        f.field("CASH",word("现金票价","現金運賃"),true)
        f.choice("fare",word("采用票价","採用する運賃"),listOf("IC" to "IC","CASH" to word("现金","現金"),"OTHER" to word("另填","手入力")))
        PriceEditor(cost,fare=f["fare"].takeIf{it!="OTHER"}?.let{f[it]})
        }
        if(old!=null)f.toggle("another",word("保留原路线并采用新路线","元の経路を残して新しい経路を採用"))
        SheetDock(aboveKeyboard=true){YButton(word("核对移动","移動を確認"),{
            val required=if(f.yes("fixed"))listOf("depart","arrive") else emptyList()
            if(!f.checkFields(required+listOfNotNull(f["fare"].takeIf{it!="OTHER"}),required))return@YButton
            if(!cost.checkDue())return@YButton
            propose{
                val fixed=f.yes("fixed")
                val fares=listOf("IC","CASH").mapNotNull{k->f.money(k,cost["currency"])?.let{k to it}}.toMap()
                val draft=Move(a.id,b.id,old?.id?.takeUnless{f.yes("another")}?:newKey(),f["mode"],if(fixed)null else f.int("minutes"),f.int("meters"),
                    f.int("walk"),if(fixed)0 else f.int("wait")?:0,f.int("buffer")?:0,f["summary"],
                    if(fixed)requireNotNull(f.stamp("depart",date,day.zone)) else null,
                    if(fixed)requireNotNull(f.stamp("arrive",date,day.zone)) else null,fares=fares,
                    selected=if(old!=null && f["fare"]==f.baseline["fare"])old.selected else f["fare"])
                val m=if(old!=null && !f.changed() && cost["currency"]==cost.baseline["currency"])old else draft.preserveRun(old,a,b)
                val fare=f["fare"]
                val newRoute=old?.id!=m.id
                val fareChanged=fare!=f.baseline["fare"] || (fare!="OTHER" && fares[fare]!=old?.fares?.get(fare))
                p.editMove(m,newRoute || cost.changed() || fareChanged){
                    val charge=Fields(cost.values.toMap())
                    if(fare!="OTHER")charge["amount"]=requireNotNull(fares[fare]).input()
                    if(charge["amount"].isBlank() && m.mode=="WALK")null
                    else price(charge,m.id,origin+" → "+b.title)
                }
            }
        },Modifier.testTag("move-preview"),primary=true,enabled=!busy && (old==null || changed))}
    }
}
