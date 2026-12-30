package com.yohaku.expensetracker.ui.features.travel
import androidx.compose.ui.graphics.RectangleShape

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import kotlinx.coroutines.delay

@Composable internal fun problem(i:Issue):String {
    val label=when(i.code){
        Problem.LATE->word("晚到","遅れ")
        Problem.GAP->word("空档","空き時間")
        Problem.MISSED->word("赶不上班次","乗り遅れ")
        Problem.CLOSED->word("休息或已关门","休業・閉店")
        Problem.EARLY->word("开门前","開店前")
        Problem.SHORT->word("超出营业时间","営業時間を超過")
        Problem.LAST_ENTRY->word("超过停止入场","最終入場を超過")
        Problem.OVERLAP->word("固定安排重叠","固定予定が重複")
        Problem.WALK->word("步行超出偏好","徒歩の上限を超過")
        Problem.BACKTRACK->word("可能折返","引き返す可能性")
        Problem.UNKNOWN_MOVE->word("接驳待查","移動時間未確認")
        Problem.UNKNOWN_STOP->word("停留待查","滞在時間未定")
        Problem.UNKNOWN_TIMING->word("抵达待查","到着未確認")
        Problem.HOURS->word("营业时间待查","営業時間未確認")
        Problem.OFFSET->word("时区规则已变","時間帯の規則変更")
        Problem.NO_ROOM->word("缺少住宿","宿泊先未定")
        Problem.TWO_ROOMS->word("住宿重叠","宿泊が重複")
        Problem.DETACHED->word("路段需重接","区間の再接続")
        Problem.ASSUMED->word("按原班次假设","元の便を仮定")
        Problem.WINDOW->word("超出时段","時間外")
    }
    return label+(i.minutes?.let{" $it "+word("分钟","分")}.orEmpty())
}
@Composable internal fun TripArt(kind:String,modifier:Modifier){
    val theme=LocalYohaku.current.id
    val art=when(kind){
        "CITY"->when(theme){"journal"->R.drawable.travel_journal_city;"objects"->R.drawable.travel_objects_city;else->R.drawable.travel_magazine_city}
        "CANAL"->when(theme){"journal"->R.drawable.travel_journal_canal;"objects"->R.drawable.travel_objects_canal;else->R.drawable.travel_magazine_canal}
        "STAMP"->when(theme){"journal"->R.drawable.travel_journal_stamp;"objects"->R.drawable.travel_objects_stamp;else->R.drawable.travel_magazine_stamp}
        "STAY","STAY_IN","STAY_OUT","ANCHOR"->when(theme){"journal"->R.drawable.travel_journal_hotel;"objects"->R.drawable.travel_objects_hotel;else->R.drawable.travel_magazine_hotel}
        "FLIGHT"->when(theme){"journal"->R.drawable.travel_journal_plane;"objects"->R.drawable.travel_objects_plane;else->R.drawable.travel_magazine_plane}
        "TRANSPORT","ARRIVAL"->when(theme){"journal"->R.drawable.travel_journal_train;"objects"->R.drawable.travel_objects_train;else->R.drawable.travel_magazine_train}
        "EMPTY"->when(theme){"journal"->R.drawable.travel_journal_empty;"objects"->R.drawable.travel_objects_empty;else->R.drawable.travel_magazine_empty}
        else->when(theme){"journal"->R.drawable.travel_journal_bag;"objects"->R.drawable.travel_objects_bag;else->R.drawable.travel_magazine_bag}
    }
    Image(painterResource(art),null,modifier,contentScale=if(kind=="EMPTY")ContentScale.Fit else ContentScale.Crop)
}
@Composable internal fun TripCard(modifier:Modifier=Modifier,emphasis:Boolean=false,content:@Composable ColumnScope.()->Unit){
    val theme=LocalYohaku.current
    val bg=if(emphasis)theme.soft else theme.surface
    when(theme.id){
        "journal"->Box(modifier.padding(vertical=5.dp)){
            Column(Modifier.fillMaxWidth().rotate(-.45f).shadow(2.dp).background(bg).padding(12.dp),content=content)
            Box(Modifier.align(Alignment.TopEnd).offset((-9).dp,(-4).dp).rotate(4f).size(44.dp,11.dp).background(Color(0xb9d3b882)))
        }
        "objects"->Column(modifier.padding(vertical=4.dp).shadow(3.dp,RoundedCornerShape(20.dp)).background(bg)
            .padding(12.dp),content=content)
        else->Column(modifier.drawBehind{drawLine(if(emphasis)theme.warm else theme.line,Offset.Zero,Offset(size.width,0f),
            if(emphasis)2.dp.toPx() else 1.dp.toPx())}.padding(vertical=10.dp),content=content)
    }
}

private data class Target(val date:String,val id:String?=null,val tab:Boolean=false)
@Composable internal fun PlanUi.Board(modifier:Modifier){
    val ui=this
    val theme=LocalYohaku.current
    val list=rememberLazyListState()
    var all by rememberSaveable{mutableStateOf(false)}
    var illustrated by rememberSaveable(t.tripUuid){mutableStateOf(false)}
    var multi by selecting
    androidx.activity.compose.BackHandler(enabled=multi && stack.value.isEmpty() && review.value==null){clear()}
    var shelf by rememberSaveable{mutableStateOf(false)}
    var fold by rememberSaveable{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val targets=remember{mutableMapOf<Target,Rect>()}
    val sources=remember{mutableMapOf<String,Rect>()}
    var drag by remember{mutableStateOf<String?>(null)}
    var dest by remember{mutableStateOf<Target?>(null)}
    var position by remember{mutableStateOf(Offset.Zero)}
    var bounds by remember{mutableStateOf(Rect.Zero)}
    val current by rememberUpdatedState(ui)
    @Composable fun area(key:Target?,source:String?=null):Modifier {
        DisposableEffect(key,source){onDispose{if(key!=null)targets.remove(key);if(source!=null)sources.remove(source)}}
        return Modifier.onGloballyPositioned{l->if(key!=null)targets[key]=l.boundsInWindow();if(source!=null)sources[source]=l.boundsInWindow()}
    }
    // A placeholder that consumes height moves the next hit target while
    // the finger is still travelling. Draw the insertion mark over the row.
    fun Modifier.insertion(target:Target)=drawWithContent{
        drawContent()
        if(dest==target){
            val y=2.dp.toPx()
            drawLine(theme.accent,Offset(0f,y),Offset(size.width,y),3.dp.toPx())
            drawCircle(theme.accent,5.dp.toPx(),Offset(5.dp.toPx(),y))
        }
    }
    LaunchedEffect(dest?.takeIf{it.tab}){
        val hover=dest?.takeIf{it.tab}?:return@LaunchedEffect
        delay(420);all=false;select(hover.date);list.scrollToItem(0)
    }
    LaunchedEffect(drag){
        if(drag!=null)while(true){
            if(position.y in bounds.top..bounds.bottom){
                if(position.y>bounds.bottom-100)list.scrollBy(22f)
                if(position.y<bounds.top+90)list.scrollBy(-22f)
            }
            delay(28)
        }
    }
    var root by remember{mutableStateOf(Offset.Zero)}
    Column(modifier.fillMaxWidth().padding(horizontal=14.dp).onGloballyPositioned{root=it.positionInWindow()}.pointerInput(t.tripUuid,multi){
        if(multi)return@pointerInput
        // Once a movable card is held, intercept the drag before the nested list scrolls.
        // Keep the gesture on the board so switching days may dispose the original row.
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            val source=sources.entries.firstOrNull{down.position+root in it.value}?.key?:return@awaitEachGesture
            val initial=current
            val hold=awaitLongPressOrCancellation(down.id)?:return@awaitEachGesture
            drag=source
            position=hold.position+root
            try{
                while(true){
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    val change=event.changes.firstOrNull{it.id==down.id}?:break
                    if(change.isConsumed)break
                    position=change.position+root
                    val drop=targets.entries.firstOrNull{position in it.value}?.key
                    dest=drop
                    change.consume()
                    if(!change.pressed){
                        if(drop!=null && source!=drop.id)initial.propose{
                            if(source.startsWith("fav:")){
                                val n=initial.draft(initial.place(source.removePrefix("fav:"))!!).copy(date=drop.date)
                                initial.withPlace(n,drop.id)
                            }else initial.p.transfer(setOf(source),drop.date,before=drop.id)
                        }
                        break
                    }
                }
            }finally{drag=null;dest=null}
        }
    }){
        YPageHeader(s.activities.find{it.id==t.activityId}?.name?:travelText(R.string.travel_plan)) {
            FlowRow(verticalArrangement=Arrangement.Center,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(state.canUndo)YLink(word("撤销","元に戻す"),{vm.execute{review.value=vm.travel.previewUndo(state)}},Modifier.testTag("plan-undo"))
                YSegments(listOf(false to word("时间轴","時系列"),true to word("图文","写真")),
                    illustrated,{illustrated=it},tag="plan-view")
            }
        }
        val strip=rememberLazyListState()
        LaunchedEffect(date){strip.scrollToItem(p.days.indexOf(day).coerceAtLeast(0))}
        Row(verticalAlignment=Alignment.CenterVertically){
            YToggleChip(word("全程","全日"),all,{all=!all;scope.launch{list.scrollToItem(0)}},Modifier.testTag("plan-all"))
            LazyRow(Modifier.testTag("plan-dates"),state=strip,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                itemsIndexed(p.days,key={_,d->d.date}){index,d->
                    val selected=!all && date==d.date
                    val shape=when(theme.id){"objects"->RoundedCornerShape(15.dp);"journal"->RoundedCornerShape(3.dp);else->RectangleShape}
                    val dow=LocalDate.parse(d.date).dayOfWeek.value-1
                    Column(area(Target(d.date,tab=true)).testTag("day-${index+1}").clickable{all=false;select(d.date);scope.launch{list.scrollToItem(0)}}
                        .then(if(theme.id=="journal")Modifier.rotate(if(index%2==0)-1.5f else 1f) else Modifier)
                        .background(if(selected)theme.primaryFill else theme.soft,shape).padding(horizontal=10.dp,vertical=4.dp),
                        horizontalAlignment=Alignment.CenterHorizontally){
                        val ink=if(selected)theme.surface else theme.ink
                        YText(""+word("一二三四五六日","月火水木金土日")[dow],12,color=ink)
                        YText(d.date.takeLast(2),17,color=ink,number=true)
                    }
                }
            }
        }
        if(map.compact)MapBoard(Modifier.fillMaxWidth().height(145.dp),true)
        val completed=remember(p.facts){p.facts.filter{it.departure!=null}.map{it.node}.toSet()}
        LaunchedEffect(map.picked,map.compact){
            val id=map.picked?.takeIf{map.compact}?:return@LaunchedEffect
            val targetDate=p.nodes.find{it.id==id}?.date
            val selected=p.days.find{it.date==targetDate && (all || it.date==date)}?:return@LaunchedEffect
            if(id in completed)fold=false
            fun rows(day:DayPlan)=p.stops(day.date).filterNot{fold && it.id in completed}
            val index=rows(selected).indexOfFirst{it.id==id}
            // Each preceding day has a heading, at least one row and the add action.
            val offset=if(all)p.days.takeWhile{it.date!=selected.date}.sumOf{2+rows(it).size.coerceAtLeast(1)} else 0
            if(index>=0)list.scrollToItem(offset+index+1)
        }
        if(shelf){
            val pending=favorites.filterNot{it.placeId in scheduled}.mapNotNull{place(it.placeId)}
            LazyRow(Modifier.testTag("plan-pending"),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)){
                items(pending,key={it.place.id}){item->
                    Column(area(null,"fav:"+item.place.id).testTag("pending-"+item.place.id).width(92.dp).clickable{propose{withPlace(draft(item),null)}}){
                        PlaceImage(vm,photo(item.place.id),item.fields.category,Modifier.fillMaxWidth().height(51.dp))
                        YText(item.fields.name,13,maxLines=2)
                    }
                }
                items(p.nodes.filter{it.date.isBlank()}){n->YLink(n.title,{propose{p.transfer(setOf(n.id),date)}})}
                item("favorites"){
                    // Give the arrow link a finite width for its weighted label in the horizontal list.
                    YLink(word("旅行收藏","お気に入り"),{vm.navigate("places/"+t.bookId+"/"+t.activityId)},
                        Modifier.width(IntrinsicSize.Max).testTag("plan-favorites"),arrow=true)
                }
            }
        }
        val visible=if(all)p.days else listOf(day)
        val axis=(if(LocalDensity.current.fontScale>1.2f)78 else 66).dp
        LazyColumn(Modifier.weight(1f).testTag("plan-timeline").onGloballyPositioned{bounds=it.boundsInWindow()},state=list){
            for(d in visible){
                val calc=p.times(d.date)
                item("head"+d.date){
                    Row(Modifier.fillMaxWidth().testTag(if(d==day)"plan-day" else "plan-day-"+d.date)
                        .clickable(role=Role.Button,onClickLabel=word("当天操作与设置","この日の操作と設定")){
                            ui.select(d.date);show("day")
                        }.padding(vertical=7.dp),
                        horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.CenterVertically){
                        val title=d.title.ifBlank{dayCity(d)?.displayName()?:d.date}
                        val serial="DAY "+(p.days.indexOf(d)+1).toString().padStart(2,'0')
                        if(theme.id=="objects"){YText(title,20,Modifier.weight(1f),bold=true);Flag(serial,false)}
                        else {
                            YText(serial,15,Modifier.background(if(theme.id=="journal")Color(0x60f3c068) else Color.Transparent),
                                color=theme.warm,bold=true,number=true)
                            YText(title,20,Modifier.weight(1f),bold=true)
                        }
                        YIconButton("map",word("切换地图","地図を切り替え"),{select(d.date);map.compact=!map.compact},Modifier.testTag("plan-map"))
                        YIcon("more",Modifier.size(20.dp))
                    }
                    if(d.note.isNotBlank())YText(d.note,13,color=theme.muted)
                    DayWeather(d)
                    if(theme.id=="objects")Spacer(Modifier.height(6.dp))
                    Summary(calc,d.date)
                    Spacer(Modifier.height(6.dp))
                }
                val rows=calc.rows.filterNot{fold && it.stop.id in completed}
                if(rows.isEmpty())item{TripArt("EMPTY",Modifier.fillMaxWidth().height(135.dp))}
                itemsIndexed(rows,key={_,row->row.stop.id}){i,row->
                    val n=row.stop
                    val target=Target(n.date,n.id)
                    Column(area(target,n.id.takeUnless{p.locked(n)}).fillMaxWidth().insertion(target).alpha(if(drag==n.id || n.skipped).5f else 1f)
                        .drawBehind{
                            val x=axis.toPx()
                            val top=if(i==0)26.dp.toPx() else 0f
                            val end=if(i==rows.lastIndex)minOf(size.height,if(i==0)26.dp.toPx()else 70.dp.toPx()) else size.height
                            drawLine(theme.line,Offset(x,top),Offset(x,end),1.dp.toPx())
                        }){
                        if(i>0 && !n.skipped)Row(Modifier.padding(start=axis-22.dp),verticalAlignment=Alignment.CenterVertically){
                            val insert=word("在此插入","ここに挿入")
                            Box(Modifier.size(44.dp).semantics{contentDescription=insert}.clickable(role=Role.Button){
                                select(d.date);show("add",n.id)
                            },contentAlignment=Alignment.Center){
                                Box(Modifier.size(23.dp).background(theme.bg,CircleShape).border(1.dp,theme.line,CircleShape),
                                    contentAlignment=Alignment.Center){YText("+",17,color=theme.accent,lineHeightMultiplier=1f)}
                            }
                            if(n.geographic && rows.take(i).any{it.stop.geographic && !it.stop.skipped}){
                                val m=row.move
                                if(m!=null)TravelGlyph(m.mode,Modifier.size(18.dp))
                                YLink(if(m==null)travelText(R.string.travel_manual_route) else moveLabel(m),{select(d.date);show("leg",n.id)},Modifier.testTag("leg-"+n.id))
                            }
                        }
                        TimelineCard(row,i,multi,axis,illustrated){
                            if(map.compact){map.picked=n.id;map.view.focus=n.id;map.view.go(place(n.place)?.fields?.geo())}
                            select(n.date)
                            if(multi && !n.system)picked.value=if(n.id in picked.value)picked.value-n.id else picked.value+n.id
                            else show("node",n.id)
                        }
                    }
                }
                item("end"+d.date){
                    YButton(travelText(R.string.travel_add_stop),{select(d.date);show("add")},area(Target(d.date)).insertion(Target(d.date)).testTag("plan-add-"+d.date),
                        primary=rows.isEmpty())
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(theme.line))
        if(multi)Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween){
            val compact=LocalConfiguration.current.screenWidthDp<360 || LocalDensity.current.fontScale>1.15f
            val cancel=word("取消","キャンセル")
            val dismiss=Modifier.testTag("plan-multi-cancel")
            if(compact)YIconButton("close",cancel,{clear()},dismiss.size(48.dp))
            else YLink(cancel,{clear()},dismiss)
            val label=word("处理所选","選択を編集")+" · "+picked.value.size
            val short=word("处理","編集")+" · "+picked.value.size
            YButton(if(compact)short else label,{show("transfer","batch")},
                Modifier.weight(1f,fill=false).testTag("plan-batch").semantics{if(compact)contentDescription=label},
                inline=true,enabled=picked.value.isNotEmpty())
            if(picked.value.isNotEmpty())CloudStart(vm,t,t.target(),"cloud-selected",p.cloudSeed(picked.value.toSet()))
        }else FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            @Composable fun tool(icon:String,label:String,tag:String,action:()->Unit){
                Row(Modifier.testTag(tag).heightIn(min=44.dp).clickable(role=Role.Button,onClick=action),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    YIcon(icon,Modifier.size(16.dp),theme.accent)
                    YText(label,13,color=theme.accent,bold=theme.id=="objects")
                }
            }
            tool("star",travelText(R.string.travel_unplaced),"plan-shelf"){shelf=!shelf}
            tool("list",word("方案","プラン"),"plan-alternatives"){show("alt")}
            tool("check",travelText(R.string.travel_multi),"plan-multi"){beginSelection()}
            if(p.facts.isNotEmpty())YLink(if(fold)word("展开完成项","完了を表示") else word("折叠完成项","完了を隠す"),{fold=!fold})
        }
    }
}


@Composable internal fun PlanUi.DayWeather(d:DayPlan,details:Boolean=false){
    val city=dayCity(d)
    val forecast=cityForecast(city,d.date)
    val sun=remember(city,d.date){city?.daySun(d.date)}
    val set=sun?.set?.plusSeconds(30)?.toLocalTime()?.withSecond(0)?.withNano(0)?.toString()
    val sunset=when{
        sun==null->word("日落待查","日没未確認")
        set==null->word("当日无日落","日没なし")
        else->word("日落约 ","日没約 ")+set
    }
    val summary=when{
        forecast==null && sun==null->travelText(R.string.travel_weather)
        forecast==null->word("预报待查","予報未確認")
        else->(if(now>=forecast.expires.toEpochMilli())word("预报已过期 · ","予報期限切れ · ") else "")+
            forecast.skyLabel()+" "+(forecast.low?:"—")+"° / "+(forecast.high?:"—")+"° · Open-Meteo"
    }
    val theme=LocalYohaku.current
    val frame=when(theme.id){
        "journal"->Modifier.rotate(-.6f).background(Color(0x50f3c068),RoundedCornerShape(4.dp))
        "objects"->Modifier.background(theme.soft,RoundedCornerShape(16.dp))
        else->Modifier.drawBehind{drawLine(theme.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
    }
    val action=travelText(R.string.travel_weather)
    Row(Modifier.fillMaxWidth().testTag("plan-weather-"+d.date).then(frame).heightIn(min=44.dp)
        .clickable(role=Role.Button,onClickLabel=action){select(d.date);show("weather")}
        .padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(6.dp)){
        YIcon("cloud",Modifier.size(17.dp),theme.accent)
        FlowRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            YText(summary,13,color=theme.ink)
            if(forecast!=null || sun!=null)YText(sunset,13,color=theme.accent,number=true)
            if(details && forecast!=null && city!=null)YText(word("降水 ","降水 ")+(forecast.rain?.let{"$it%"}?:"—")+
                word(" · 更新 "," · 更新 ")+forecast.fetched.clockAt(city.zoneId),13,color=theme.muted)
        }
        YMark("next",Modifier.size(14.dp),theme.accent)
    }
}

@Composable private fun PlanUi.Summary(calc:Timeline,d:String){
    val ui=this
    val t=LocalYohaku.current
    val amount=totals(day=d)
    FlowRow(Modifier.fillMaxWidth().background(t.soft,RoundedCornerShape(if(t.id=="objects")16.dp else 0.dp))
        .testTag("plan-check-$d").clickable(role=Role.Button,onClickLabel=travelText(R.string.travel_check_conflicts)){
            ui.select(d);show("times")
        }.heightIn(min=44.dp).padding(horizontal=9.dp,vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
        YText(word("${calc.rows.count{it.stop.geographic && !it.stop.system}} 站","${calc.rows.count{it.stop.geographic && !it.stop.system}} 件"))
        val incomplete=calc.issues.any{it.code==Problem.UNKNOWN_MOVE || it.code==Problem.UNKNOWN_TIMING}
        YText(word("移动 ","移動 ")+if(incomplete && calc.routeMinutes==0)word("待查","未確認")
            else calc.routeMinutes.toString()+word(" 分"," 分")+if(incomplete)" +" else "",number=true)
        if(!incomplete || calc.walking>0)YText(word("步行 ","徒歩 ")+calc.walking+word(" 分"," 分"),number=true)
        if(calc.distance>0)YText("${calc.distance} m"+if(calc.missingDistance)" +" else "",number=true)
        if(amount.points.isNotEmpty())YText(basisName(ui.t.budgetBasis)+" · "+cash(amount.total),number=true)
        if(amount.missingRate+amount.missingPrice>0)YText(travelText(R.string.travel_missing_price),color=t.warm)
        val warnings=calc.issues.count{it.warning}
        if(warnings>0)YText(word("$warnings 项提醒","注意 $warnings 件")+" ›",color=t.warm,bold=true)
        else YText(word("检查","チェック")+" ›",color=t.accent)
    }
}
/** The time rail stays in place when switching between the compact route and the illustrated journal. */
@Composable private fun StopContent(illustrated:Boolean,marked:Boolean,modifier:Modifier,content:@Composable ColumnScope.()->Unit){
    val theme=LocalYohaku.current
    if(illustrated){
        TripCard(modifier,marked,content)
        return
    }
    val border=if(marked)theme.accent else theme.line
    val decoration=when(theme.id){
        "journal"->Modifier.drawBehind{
            drawLine(border,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())
        }.padding(vertical=3.dp)
        "objects"->Modifier.background(if(marked)theme.soft else theme.surface,RoundedCornerShape(14.dp))
            .border(1.dp,border,RoundedCornerShape(14.dp)).padding(start=10.dp,end=2.dp,top=5.dp,bottom=5.dp)
        else->Modifier.drawBehind{
            drawLine(border,Offset.Zero,Offset(size.width,0f),if(marked)2.dp.toPx() else 1.dp.toPx())
        }.padding(vertical=4.dp)
    }
    Column(modifier.then(decoration),content=content)
}

@Composable private fun PlanUi.TimelineCard(r:Timed,index:Int,multi:Boolean,axis:androidx.compose.ui.unit.Dp,illustrated:Boolean,click:()->Unit){
    val theme=LocalYohaku.current
    val n=r.stop
    val selected=n.id in picked.value
    val image=place(n.place)
    val compact=LocalDensity.current.fontScale>1.2f || LocalConfiguration.current.screenWidthDp<340
    val frame=Modifier.fillMaxWidth().testTag("plan-node-"+n.id)
        .then(if(multi && !n.system)Modifier.toggleable(selected,role=Role.Checkbox){click()}
            else Modifier.clickable(role=Role.Button,onClick=click))
    val time=r.begin?.clockAt(r.zone)?:"—"
    val end=r.finish?.clockAt(n.end?.zone?:r.zone)
    Row(frame,verticalAlignment=Alignment.Top){
        val editable=!p.locked(n) && !multi
        val edit=word("编辑时间","時間を編集")
        Column(Modifier.width(axis-16.dp).heightIn(min=44.dp).then(if(editable)Modifier.clickable(role=Role.Button,onClickLabel=edit){
            select(n.date);show("edit",n.id)
        } else Modifier).padding(top=11.dp)){
            YText(time,if(compact)13 else 16,number=true,bold=true)
            if(p.locked(n))YIcon("lock",Modifier.size(15.dp))
            if(end!=null && end!=time)YText(end,12,number=true,color=theme.muted)
            if(n.end!=null && n.end.date!=n.date)YText(n.end.date.takeLast(5),11,color=theme.warm,number=true)
        }
        val active=selected || !multi && theme.id=="objects"
        val shape=if(theme.id=="journal")RoundedCornerShape(7.dp) else CircleShape
        Box(Modifier.width(32.dp).padding(top=12.dp),contentAlignment=Alignment.Center){
            Box(Modifier.size(25.dp).then(if(theme.id=="journal")Modifier.rotate(-5f) else Modifier)
                .background(if(active)theme.primaryFill else theme.bg,shape).border(1.dp,theme.accent,shape),contentAlignment=Alignment.Center){
                if(multi && !n.system){
                    if(selected)YText("✓",14,color=theme.surface,lineHeightMultiplier=1f)
                }else if(n.kind in listOf("STAY_IN","STAY_OUT","ANCHOR"))YIcon("home",Modifier.size(15.dp),if(active)theme.surface else theme.ink)
                else YText(if(n.system)"·" else (index+1).toString(),12,color=if(active)theme.surface else theme.accent,lineHeightMultiplier=1f)
            }
        }
        Spacer(Modifier.width(4.dp))
        val service=p.orders.find{it.id==n.order}
        val leg=service?.segments?.find{it.id==n.segment}
        if(n.kind=="TRANSPORT" && service!=null && leg!=null && !multi){
            Column(Modifier.weight(1f)){
                TicketCard(service,leg,true)
                r.issues.filter{it.warning||it.code==Problem.GAP}.forEach{YText(problem(it),13,color=theme.warm)}
            }
        }else StopContent(illustrated,selected||n.order!=null,Modifier.weight(1f)){
            ListingBadge(vm,t.bookId,n.place,n.revision.takeIf{n.kind=="STOP" || n.kind=="RESERVATION"})
            if(illustrated){
                val photo=assets.find{it.id in n.photos && it.mime.startsWith("image/")}?:photo(n.place)
                val art=Modifier.fillMaxWidth().height(if(compact)92.dp else 128.dp)
                    .clip(RoundedCornerShape(if(theme.id=="objects")14.dp else 2.dp))
                if(photo!=null)PlaceImage(vm,photo,image?.fields?.category.orEmpty(),art,hero=true)
                else if(n.kind in listOf("TRANSPORT","STAY_IN","STAY_OUT","ARRIVAL","ANCHOR"))TripArt(n.kind,art)
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    YText(n.title,if(illustrated)17 else 16,bold=true,lineHeightMultiplier=1.35f,balanced=true)
                    val sub=listOfNotNull(image?.fields?.localName?.takeIf{it.isNotBlank() && it!=n.title},
                        image?.fields?.category?.ifBlank{null}?.let{placeCategory(it)},
                        kindName(n.kind).ifBlank{null},n.minutes?.takeIf{it>0}?.let{"$it "+word("分钟","分")}).distinct()
                    if(sub.isNotEmpty())YText(sub.joinToString(" · "),12,color=theme.muted,lineHeightMultiplier=1.35f)
                }
                if(!p.locked(n)&&!multi)YIconButton("more",word("调序","並べ替え"),{picked.value=listOf(n.id);show("transfer","move")})
            }
            if(illustrated){
                image?.fields?.address?.takeIf{it.isNotBlank()}?.let{YText(it,13,color=theme.muted)}
                if(n.note.isNotBlank())YText(n.note,14)
            }
            if(!n.system)p.orders.find{it.id==n.order}?.let{order->
                val segment=order.segments.find{it.id==n.segment}
                if(segment!=null)YText(vehicleName(segment.mode.name)+" · "+listOfNotNull(segment.details["train"],segment.details["flight"],
                    segment.details["service"],segment.details["line"]).joinToString(),13,color=theme.warm)
                YText(statusName(segment?.state?:order.state),13,color=theme.accent)
            }
            if(n.skipped)YText(word("已跳过","スキップ済み"))
            if(p.facts.any{it.node==n.id})YText(word("已到访","訪問済み"))
            if(!n.system)(p.costs.find{it.target==n.order && it.amount!=null}?:p.costs.find{it.target==n.id})?.let{
                YText(it.amount?.display()?:travelText(R.string.travel_missing_price),13,number=true)
            }
            if(r.eta!=null && r.eta!=r.begin)YText(word("预计抵达 ","到着予定 ")+r.eta.clockAt(r.zone),13,color=theme.warm)
            if(n.time!=null && n.time!=time)YText(word("计划 ","予定 ")+n.time,13)
            if(r.wait>0)YText(word("等候 ","待ち ")+r.wait+word(" 分"," 分"))
            r.issues.filter{it.warning||it.code==Problem.GAP}.forEach{YText(problem(it),13,color=if(it.warning)theme.warm else theme.accent)}
            if(!multi && !n.system)TicketLink(n)
        }
    }
}
@Composable internal fun kindName(kind:String)=when(kind){
    "FREE"->travelText(R.string.travel_rest);"NOTE"->word("备注","メモ");"BUFFER"->travelText(R.string.travel_buffer)
    "BAG"->travelText(R.string.travel_luggage);"STAY_IN"->travelText(R.string.travel_check_in)
    "STAY_OUT"->travelText(R.string.travel_check_out);"ANCHOR"->word("住宿起终点","宿泊拠点")
    "ARRIVAL"->travelText(R.string.travel_arrive);"TRANSPORT"->travelText(R.string.travel_transport);"RESERVATION"->travelText(R.string.travel_booking)
    else->""
}
@Composable internal fun PlanUi.Issues(focus:String=""){
    val issues=p.times(date).issues
    val warnings=issues.filter{it.warning}.sortedByDescending{it.code.name==focus}
    val optional=issues.filterNot{it.warning}.groupBy{it.code}
    val stops=p.nodes.associateBy{it.id}
    @Composable fun row(issue:Issue,grouped:Boolean){
        val stop=stops[issue.node]
        val category=place(stop?.place)?.fields?.category?.takeIf{it.isNotBlank()}?.let{placeCategory(it)}
        val name=stop?.title?:issue.detail
        val detail=listOfNotNull(category,issue.minutes?.let{word("$it 分钟","$it 分")}).joinToString(" · ")
        YListRow(if(grouped)name else problem(issue),note=if(grouped)detail else name,onClick={
            when{
                issue.code==Problem.NO_ROOM->show("book","STAY")
                issue.code==Problem.TWO_ROOMS->show("orders")
                stop!=null->show("node",stop.id)
                else->show("day")
            }
        })
    }
    YSheet(word("当日检查","日程チェック")+" · "+label(date),close){
        if(warnings.isNotEmpty()){
            TravelSection(warnings.size.toString(),word("需要处理","要確認"))
            YList{warnings.forEach{row(it,false)}}
        }else YText(word("未发现冲突","重複なし"))
        if(optional.isNotEmpty()){
            TravelSection("",word("建议核对","確認のヒント"))
            optional.forEach{(code,group)->
                key(code){
                    var open by rememberSaveable(date,focus){mutableStateOf(code.name==focus)}
                    val title=problem(group.first().copy(minutes=null))
                    YDisclosure("$title · ${group.size}",open,{open=!open},toggleTag="issues-${code.name}"){
                        YList{group.forEach{row(it,true)}}
                    }
                }
            }
        }
    }
}
