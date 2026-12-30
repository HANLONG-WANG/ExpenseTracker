package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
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
import com.yohaku.expensetracker.platform.*

internal val PlanUi.prep get()=state.prep
private fun PlanUi.save(value:Preparation,done:()->Unit={})=vm.execute(done){vm.travel.savePrep(t,value)}
@Composable internal fun PlanUi.PrepLinks(order:String=""){
    FlowRow(horizontalArrangement=Arrangement.spacedBy(14.dp)){
        val lead=p.orders.find{it.id==order}?.lead
        YLink(word("旅行提醒","旅の通知")+(lead?.let{" · "+leadText(it)}?:""),{show("alerts",order)},Modifier.testTag("trip-alerts"))
        YLink(word("系统日历","カレンダー"),{show("calendar",order)},Modifier.testTag("trip-calendar"))
    }
}
@Composable private fun leadText(n:Int)=when{
    n==0->word("准时","開始時")
    n%1440==0->word("提前 ${n/1440} 天","${n/1440} 日前")
    n%60==0->word("提前 ${n/60} 小时","${n/60} 時間前")
    else->word("提前 $n 分","$n 分前")
}
@Composable internal fun AlertKind.title()=label(LocalLanguage.current=="ja")

internal fun calendarMoment(time:Long,zone:String)=Instant.ofEpochMilli(time).atZone(ZoneId.of(zone))
    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm VV"))

@Composable private fun journeyPermission(notice:Boolean):Pair<Boolean,()->Unit>{
    val ctx=LocalContext.current
    val app=ctx.applicationContext as com.yohaku.expensetracker.YohakuApplication
    val activity=androidx.activity.compose.LocalActivity.current!!
    val permissions=if(!notice)arrayOf(android.Manifest.permission.READ_CALENDAR,android.Manifest.permission.WRITE_CALENDAR)
        else if(android.os.Build.VERSION.SDK_INT>=33)arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)else emptyArray()
    val history=remember{ctx.getSharedPreferences("journey-permissions",0)}
    val key=if(notice)"notice" else "calendar"
    fun granted()=permissions.all{ctx.checkSelfPermission(it)==0}&&(!notice||app.journey.allowed())
    var allowed by remember{mutableStateOf(granted())}
    var settings by rememberSaveable(key){mutableStateOf(false)}
    fun canAsk()=permissions.any{ctx.checkSelfPermission(it)!=0 && activity.shouldShowRequestPermissionRationale(it)}
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        allowed=granted();app.journey.refresh()
        settings=!allowed&&!canAsk()
    }
    val owner=androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)allowed=granted()
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    if(settings&&!allowed)YSheet(if(notice)word("通知权限已关闭","通知がオフです")else word("未允许访问日历","カレンダーへのアクセスが必要です"),{settings=false}){
        YButton(word("前往系统设置","端末の設定を開く"),{
            settings=false
            val intent=if(notice)android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,ctx.packageName)
            else android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+ctx.packageName))
            activity.startActivity(intent)
        },Modifier.testTag("journey-settings"),primary=true)
        YButton(word("暂不","今はしない"),{settings=false},Modifier.testTag("journey-later"))
    }
    return allowed to {
        val missing=permissions.filter{ctx.checkSelfPermission(it)!=0}
        if(missing.isNotEmpty()&&(!history.getBoolean(key,false)||canAsk())){
            history.edit().putBoolean(key,true).apply()
            request.launch(missing.toTypedArray())
        }else settings=true
    }
}

@Composable internal fun PlanUi.Checklist(beforeTemplate:Preparation?,clearUndo:()->Unit){
    var packing by rememberSaveable{mutableStateOf(false)}
    var incomplete by rememberSaveable{mutableStateOf(false)}
    val list=prep.items.filter{it.packing==packing}
    val done=list.count{it.done}
    TravelPage(word("旅行清单","旅のリスト"),close,action={
        YIconButton("file",word("模板","テンプレート"),{show("templates",packing.toString())},Modifier.testTag("check-templates"))
        YIconButton("add",word("新增","追加"),{show("check",if(packing)"pack" else "todo")},Modifier.testTag("check-add"))
    }){
        FlowRow(horizontalArrangement=Arrangement.spacedBy(9.dp)){
            YToggleChip(word("行前待办","準備"),!packing,{packing=false})
            YToggleChip(word("行李","持ち物"),packing,{packing=true},Modifier.testTag("check-pack"))
        }
        if(beforeTemplate!=null)YLink(word("撤销模板追加","テンプレートの追加を取り消す"),{
            save(beforeTemplate,clearUndo)
        },Modifier.testTag("undo-template"))
        if(list.isNotEmpty())TravelGroup{
            val theme=LocalYohaku.current
            val current=if(packing)list.sumOf{it.packed.toLong()} else done.toLong()
            val total=if(packing)list.sumOf{it.quantity.toLong()} else list.size.toLong()
            val caption=if(packing)word("已装","準備済み") else word("已完成","完了")
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                if(theme.id=="objects")TripArt("BAG",Modifier.size(54.dp))
                Column(Modifier.weight(1f)){
                    YText(caption,13,color=theme.muted)
                    YText("$current / $total",21,number=true,lineHeightMultiplier=1.2f)
                }
                YToggleChip(word("仅未完成","未完了のみ"),incomplete,{incomplete=!incomplete})
            }
            Box(Modifier.fillMaxWidth().height(if(theme.id=="journal")7.dp else 5.dp)
                .clip(if(theme.id=="objects")CircleShape else RectangleShape).background(theme.line)){
                Box(Modifier.fillMaxHeight().fillMaxWidth(current.toFloat()/total).background(theme.accent))
            }
            if(incomplete && done==list.size)YText(word("已全部完成","すべて完了しました"))
        }
        list.filter{!incomplete||!it.done}.groupBy{it.group}.entries.forEachIndexed{i,(group,items)->
            TravelSection((i+1).toString().padStart(2,'0'),group.ifBlank{word("其他","その他")})
            TravelGroup{
                for(item in items)key(item.id){
                    fun progress(delta:Int?)=vm.execute{vm.travel.progress(t,item.id,delta)}
                    val inline=packing && item.quantity<100 && LocalConfiguration.current.screenWidthDp>=380 &&
                        LocalDensity.current.fontScale<=1.1f
                    @Composable fun stepper(){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            YIconButton("minus",word("减少","減らす")+" · "+item.title,{progress(-1)},enabled=item.packed>0)
                            YText("${item.packed} / ${item.quantity}",number=true)
                            YIconButton("add",word("增加","増やす")+" · "+item.title,{progress(1)},Modifier.testTag("pack-add-"+item.id),enabled=!item.done)
                        }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically){
                        val theme=LocalYohaku.current
                        val shape=if(theme.id=="objects")CircleShape else RoundedCornerShape(if(theme.id=="journal")4.dp else 0.dp)
                        val description=item.title+word(" · 完成"," · 完了")
                        val status=if(item.done)word("已完成","完了")else word("未完成","未完了")
                        Box(Modifier.size(48.dp).testTag("check-done").semantics{contentDescription=description;stateDescription=status}
                            .toggleable(item.done,role=Role.Checkbox){progress(null)},contentAlignment=Alignment.Center){
                            Box(Modifier.size(23.dp).border(1.dp,theme.ink,shape).background(if(item.done)theme.accent else theme.surface,shape),contentAlignment=Alignment.Center){
                                if(item.done)YIcon("check",Modifier.size(16.dp),theme.surface)
                            }
                        }
                        Box(Modifier.weight(1f)){
                            YListRow(item.title,note=listOfNotNull(item.deadline(t.reviewedStart,t.defaultZone)?.toString(),p.orders.find{it.id==item.order}?.title).joinToString(" · "),onClick={show("check",item.id)},dim=item.done)
                        }
                        if(inline)stepper()
                    }
                    if(packing && !inline)Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.CenterEnd){stepper()}
                }
            }
        }
        if(list.isEmpty())YButton(word("添加第一项","最初の項目を追加"),{show("check",if(packing)"pack" else "todo")},primary=true)
        PrepLinks()
    }
}
@Composable internal fun PlanUi.CheckEditor(id:String){
    val old=prep.items.find{it.id==id}
    val pack=old?.packing?: (id=="pack")
    val f=fields(id){
        this["title"]=old?.title.orEmpty();this["group"]=old?.group.orEmpty()
        this["qty"]=(old?.quantity?:1).toString();this["packed"]=(old?.packed?:0).toString()
        this["order"]=old?.order.orEmpty();put("due",old?.due)
        this["days"]=old?.daysBefore?.toString().orEmpty();this["at"]=old?.at?:"09:00"
        this["kind"]=when{old?.daysBefore!=null->"relative";old?.due!=null->"fixed";else->""}
    }
    var deleting by remember{mutableStateOf(false)}
    YSheet(if(pack)word("行李","持ち物")else word("行前待办","出発前のタスク"),close){
        f.field("title",word("名称","名前"))
        f.field("group",word("分组","グループ"))
        if(pack){
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Column(Modifier.weight(1f)){f.field("qty",word("数量","数量"),true)}
                Column(Modifier.weight(1f)){f.field("packed",word("已装","準備済み"),true)}
            }
        }else{
            f.choice("kind",word("截止时间","期限"),listOf("" to word("未设","なし"),"relative" to word("按出发日","出発日から"),"fixed" to word("固定日期","指定日")))
            when(f["kind"]){
                "relative"->{f.field("days",word("出发前天数","出発の何日前"),true);f.field("at",word("当地时间","現地時刻"),hint="HH:mm")}
                "fixed"->f.dateTime("due",word("时间","時刻"),date,day.zone)
            }
            f.choice("order",word("关联预订","予約に関連付け"),listOf("" to word("无","なし"))+p.orders.map{it.id to it.title})
            if(f["order"].isNotEmpty())YLink(word("查看订单","予約を見る"),{show("order",f["order"])})
        }
        if(old!=null)YLink(word("删除","削除"),{deleting=true},danger=true)
        SheetDock(aboveKeyboard=true){YButton(word("保存","保存"),{
            val due=when(f["kind"]){"relative"->listOf("days","at");"fixed"->listOf("due");else->emptyList()}
            if(!f.checkFields(listOf("title")+due,due.filter{it!="days"}))return@YButton
            vm.execute(close){
                require((f.int("qty")?:0)>0 && (f.int("packed")?:-1) in 0..f["qty"].toInt()){"请核对数量和已装数量 / 数量と準備済みの数を確認してください"}
                val item=CheckItem(f["title"].trim(),f["group"].trim(),pack,f["qty"].toInt(),f["packed"].toInt(),
                    if(f["kind"]=="fixed")f.stamp("due",date,day.zone)else null,if(f["kind"]=="relative")f.int("days")else null,
                    if(f["kind"]=="relative")f["at"]else "09:00",f["order"].opt(),old?.id?:newKey())
                item.deadline(t.reviewedStart,t.defaultZone)?.confirmed()
                vm.travel.savePrep(t,prep.copy(items=if(old==null)prep.items+item else prep.items.map{if(it==old)item else it}))
            }
        },Modifier.testTag("check-save"),primary=true)}
    }
    if(deleting&&old!=null)YSheet(word("移除此项和提醒？订单保留。","項目と通知を削除しますか？予約は残ります。"),{deleting=false},danger=true){
        YButton(word("删除","削除"),{save(prep.copy(items=prep.items-old,rules=prep.rules-("item/"+id)),close)},danger=true)
    }
}
@Composable internal fun PlanUi.Templates(pack:Boolean,onApplied:(Preparation)->Unit){
    val templates by remember(t.bookId){vm.travel.dao.templates(t.bookId)}.collectAsStateWithLifecycle(emptyList())
    val f=fields{this["name"]=""}
    var chosen by remember{mutableStateOf<CheckTemplate?>(null)}
    var deleting by remember{mutableStateOf(false)}
    YSheet(word("模板","テンプレート"),close){
        val list=prep.items.filter{it.packing==pack}
        if(list.isNotEmpty()){
            f.field("name",word("模板名称","テンプレート名"))
            YButton(word("保存当前分栏","このリストを保存"),{vm.execute({f["name"]=""}){vm.travel.template(t,f["name"],list)}},enabled=f["name"].isNotBlank())
        }
        templates.filter{it.packing==pack}.forEach{row->YListRow(row.name,value=row.items().size.toString(),onClick={chosen=row})}
        if(templates.none{it.packing==pack})YText(word("暂无模板","テンプレートはありません"))
    }
    chosen?.let{row->
        val items=remember(row){row.items().map{it.reset()}}
        var policy by rememberSaveable(row.id){mutableStateOf(DuplicateItem.SKIP)}
        val preview=remember(prep,items,policy){prep.previewTemplate(items,policy)}
        val busy by vm.busy.collectAsStateWithLifecycle()
        YSheet(row.name,{chosen=null}){
            val duplicates=preview.repeated.size
            if(duplicates>0){
                YText(word("${duplicates} 项同组同名","同じグループの同名項目 $duplicates 件"),16,bold=true)
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    YToggleChip(word("跳过重复","重複を除く"),policy==DuplicateItem.SKIP,{policy=DuplicateItem.SKIP})
                    if(pack)YToggleChip(word("合并数量","数量を合算"),policy==DuplicateItem.MERGE,{policy=DuplicateItem.MERGE})
                    YToggleChip(word("分别保留","別々に追加"),policy==DuplicateItem.KEEP,{policy=DuplicateItem.KEEP})
                }
            }
            items.forEach{item->
                val repeat=item.id in preview.repeated
                val effect=when{
                    repeat && policy==DuplicateItem.SKIP->word("跳过","スキップ")
                    repeat && policy==DuplicateItem.MERGE->"+ ${item.quantity}"
                    pack->"× ${item.quantity}"
                    else->item.deadline(t.reviewedStart,t.defaultZone)?.toString()?:word("新增","追加")
                }
                FactRow(listOf(item.group,item.title).filter{it.isNotBlank()}.joinToString(" · "),effect)
            }
            SheetDock{YButton(word("追加到本次旅行","この旅に追加"),{
                val next=prep.copy(items=preview.items)
                save(next){onApplied(next);close()}
            },
                primary=true,enabled=!busy && preview.items!=prep.items)}
            YLink(word("删除模板","テンプレートを削除"),{deleting=true},danger=true)
        }
        if(deleting)YSheet(word("永久删除模板？已添加项目保留。","テンプレートを完全に削除しますか？追加済みの項目は残ります。"),{deleting=false},danger=true){
            YButton(word("删除","削除"),{vm.execute(close){vm.travel.dao.remove(row)}},danger=true)
        }
    }
}
internal fun PlanUi.openEvent(e:JourneyEvent){
    when{e.order!=null->show("order",e.order);e.task!=null->show("check",e.task);e.node!=null->{select(e.start.date);show("node",e.node)}}
}
@Composable internal fun PlanUi.AlertPage(order:String){
    val app=LocalContext.current.applicationContext as com.yohaku.expensetracker.YohakuApplication
    val (granted,request)=journeyPermission(true)
    var focus by rememberSaveable{mutableStateOf(order)}
    var edit by remember{mutableStateOf<Pair<AlertKind,JourneyEvent?>?>(null)}
    val events=remember(p,prep,t.defaultZone){p.events(prep,t.defaultZone)}
    val paused=s.activities.single{it.id==t.activityId}.ended||p.today(journeyNow(vm),t.defaultZone).phase==Phase.RETURNED
    TravelPage(word("旅行提醒","旅の通知"),close){
        YToggle(word("启用旅行提醒","旅の通知を有効にする"),prep.enabled,{save(prep.copy(enabled=it))})
        if(!granted)YButton(word("允许通知","通知を許可"),request,Modifier.testTag("journey-permission"))
        if(focus.isNotEmpty())YLink(word("全部","すべて"),{focus=""})
        val bound=app.journey.calendar.muted(t)
        if(focus.isEmpty()){
            var expanded by rememberSaveable{mutableStateOf(false)}
            YDisclosure(word("按类别设置","種類別に設定"),expanded,{expanded=!expanded}){
                for(kind in AlertKind.entries){
                    val rule=prep.rule(kind)
                    YListRow(kind.title(),value=if(rule.enabled)leadText(rule.minutes) else word("关闭","オフ"),onClick={edit=kind to null})
                }
            }
        }
        val instant=Instant.ofEpochMilli(now)
        val visible=events.filter{focus.isBlank()||it.order==focus}
            .sortedWith(compareBy<JourneyEvent>{!it.active(instant,prep)}.thenBy{it.trigger(prep)})
        if(visible.isEmpty())YText(word("暂无提醒事项","通知する予定はありません"),color=LocalYohaku.current.muted)
        visible.groupBy{it.active(instant,prep)}.forEach{(active,group)->
            TravelSection("",if(active)word("即将到来","今後の予定") else word("已处理或已过期","確認済み・終了"))
            group.forEach{event->
                val rule=event.rule(prep)
                val at=event.trigger(prep)
                val status=when{
                    event.reviewed(prep)->word("已核对","確認済み")
                    paused||!active->word("停用","停止")
                    event.occurrence in bound->word("日历","カレンダー")
                    !prep.enabled||!rule.enabled->word("关闭","オフ")
                    !granted->word("仅应用内","アプリ内のみ")
                    else->leadText(rule.minutes)
                }
                YListRow(event.title,value=status,note=event.kind.title()+" · "+at.atZone(ZoneId.of(event.start.zone)).format(java.time.format.DateTimeFormatter.ofPattern("MM/dd HH:mm VV")),onClick={edit=event.kind to event})
            }
        }
        YLink(word("系统日历","カレンダー"),{show("calendar",focus)})
    }
    edit?.let{(kind,e)->
        val rule=e?.rule(prep)?:prep.rule(kind)
        val f=fields{this["minutes"]=rule.minutes.toString();this["on"]=if(rule.enabled)"1" else "0"}
        val key=e?.key?:kind.name
        fun update(new:AlertRule?){
            vm.execute({edit=null}){
                vm.travel.changeAlert(state,e,prep.copy(rules=if(new==null)prep.rules-key else prep.rules+(key to new)),new?.minutes)
            }
        }
        YSheet(kind.title(),{edit=null}){
            if(e!=null){
                YText(e.title+" · "+e.start)
                if(e.kind in setOf(AlertKind.CANCEL,AlertKind.CHECKIN,AlertKind.SALE)){
                    val checked=e.reviewed(prep)
                    YToggle(word("已核对","確認済み"),checked,{value->
                        vm.execute({edit=null}){vm.travel.reviewEvent(t,e,value)}
                    })
                }
                YLink(word("查看对应项目","対象を開く"),{edit=null;openEvent(e)})
                YLink(word("恢复类别设置","種類の設定に戻す"),{update(null)})
            }
            f.toggle("on",word("启用","有効"))
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                listOf(0,15,30,60,1440).forEach{lead->
                    YToggleChip(leadText(lead),f["minutes"]==lead.toString(),{f["minutes"]=lead.toString()})
                }
            }
            f.field("minutes",word("提前分钟数","何分前"),true)
            YButton(word("保存","保存"),{update(AlertRule(f.yes("on"),f.int("minutes")!!))},primary=true,enabled=f["minutes"].toIntOrNull()?.let{it>=0}==true)
        }
    }
}

@Composable internal fun PlanUi.CalendarPage(order:String){
    val app=LocalContext.current.applicationContext as com.yohaku.expensetracker.YohakuApplication
    val calendar=app.journey.calendar
    val (granted,request)=journeyPermission(false)
    var choices by remember{mutableStateOf<List<Pair<Long,String>>?>(null)}
    var selected by rememberSaveable{mutableStateOf("")}
    var scope by rememberSaveable{mutableStateOf(prep.calendars.toList())}
    var alarms by rememberSaveable{mutableStateOf(emptyList<String>())}
    var rows by remember(t,scope,alarms,selected){mutableStateOf<Map<String,CalendarRow>>(emptyMap())}
    var confirm by remember{mutableStateOf<Pair<String,String>?>(null)}
    LaunchedEffect(granted){
        if(granted)vm.execute{
            val list=calendar.backend.calendars()
            choices=list
            if(list.none{it.first.toString()==selected})selected=list.firstOrNull()?.first?.toString().orEmpty()
            alarms=calendar.bound(t).filter{it.base.lead!=null}.map{it.key}
        }
    }
    val events=remember(t){p.events(prep,t.defaultZone,includeHistory=true).filter{e->e.calendar!=null && (order.isEmpty()||e.order==order) && p.orders.any{it.id==e.order&&it.confirmed}}}
    val cal=selected.toLongOrNull()
    fun CalendarValue.line()=title+" · "+calendarMoment(start,zone)+" → "+calendarMoment(end,endZone)
    fun preview(){
        if(cal==null)return
        val titles=if(s.book.language=="ja")mapOf("FLIGHT" to "フライト","TRANSPORT" to "移動","STAY" to "宿泊","OTHER" to "予約")
            else mapOf("FLIGHT" to "航班","TRANSPORT" to "交通","STAY" to "住宿","OTHER" to "预约")
        vm.execute{
            require(vm.travel.dao.trip(t.bookId,t.activityId)==t)
            val targets=events.filter{!it.completed&&it.calendar in scope}.associate{e->
                val name=titles.getValue(e.calendar!!)
                e.key to CalendarValue(name,e.start.instant.toEpochMilli(),(e.end?.instant?:e.start.instant.plusMinutes(30)).toEpochMilli(),
                    e.start.zone,e.end?.zone?:e.start.zone,if(e.key in alarms)e.rule(prep).minutes else null)
            }
            val completed=events.filter{it.completed}.map{it.key}.toSet()
            val existing=calendar.bound(t).filter{it.calendar==cal && (order.isEmpty()||it.key.startsWith("$order/")) &&
                it.key !in completed && (it.base.end>now || it.key in targets)}
            rows=(targets.keys+existing.map{it.key}).associateWith{calendar.preview(t,cal,it,targets[it])}
        }
    }
    fun commit(key:String,action:String,match:Long?=null){
        val row=rows.getValue(key)
        vm.execute({confirm=null;rows=rows-key;app.journey.refresh()}){
            require(vm.travel.dao.trip(t.bookId,t.activityId)==t)
            calendar.apply(t,cal!!,key,row,action,match)
        }
    }
    TravelPage(word("系统日历","カレンダー"),close){
        if(!granted){
            YText(word("所选日历可能同步到其他设备。仅写入类别、时间和所选提醒。","選んだカレンダーは端末間で同期される場合があります。種類・時刻・選択した通知のみを書き込みます。"))
            YButton(word("授权选择日历","カレンダーへのアクセスを許可"),request,primary=true)
            return@TravelPage
        }
        val list=choices?:return@TravelPage
        if(list.isEmpty()){YText(word("没有可写日历","書き込めるカレンダーがありません"));return@TravelPage}
        TravelChoice(word("日历","カレンダー"),selected,list.map{it.first.toString() to it.second}){selected=it}
        for(kind in listOf("FLIGHT","TRANSPORT","STAY","OTHER"))YToggle(if(kind=="FLIGHT")vehicleName(kind)else bookingType(kind),kind in scope,{scope=if(it)scope+kind else scope-kind})
        YText(word("日历可能同步到其他设备。未设结束时间的预约显示 30 分钟。请核对日历默认提醒。","他端末に同期される場合があります。終了未定は30分枠です。既定の通知も確認してください。"))
        events.filter{!it.completed&&it.calendar in scope}.forEach{event->
            YToggle(event.title+" · "+word("由日历提醒","カレンダーで通知"),event.key in alarms,{alarms=if(it)alarms+event.key else alarms-event.key})
        }
        YButton(word("预览变更","変更を確認"),{preview()},primary=true)
        if(order.isBlank()&&scope.toSet()!=prep.calendars)YLink(word("保存范围","範囲を保存"),{save(prep.copy(calendars=scope.toSet()))})
        rows.forEach{(key,row)->
            TravelGroup{
                val action=when(row.action){
                    "CONFLICT"->word("外部有修改","外部で変更")
                    "SAME"->word("已同步","同期済み")
                    "MATCH"->word("核对已有事件","既存の予定を照合")
                    "REMOVE"->word("移除事件","予定を削除")
                    "UPDATE"->word("更新","更新")
                    else->word("新增","追加")
                }
                YText(action+" · "+(events.find{it.key==key}?.title?:""))
                row.link?.let{FactRow(word("上次","前回"),it.base.line())}
                row.local?.let{FactRow(word("将写入","書き込み"),it.line()+" · "+(it.lead?.let{n->leadText(n)}?:word("应用提醒","アプリ通知")))}
                if(row.action=="CONFLICT"){
                    FactRow(word("外部","外部"),row.external?.line()?:word("已删除","削除済み"))
                    if(row.external!=null)YLink(word("保存为待核草案","確認用の下書きに保存"),{commit(key,"DRAFT")})
                    if(row.local!=null||row.external!=null)YLink(word("按本机覆盖","アプリの内容で上書き"),{confirm=key to "OVERWRITE"},danger=true)
                }else if(row.action=="MATCH"){
                    row.matches.forEach{id->YLink(word("关联已有记录","既存の予定と連携")+" #$id",{commit(key,"MATCH",id)})}
                }else if(row.action!="SAME")YButton(action,{if(row.local==null)confirm=key to "WRITE" else commit(key,"WRITE")},danger=row.local==null)
                if(row.link!=null)YLink(word("保留外部并解绑","端末に残して連携解除"),{commit(key,"DETACH")})
            }
        }
        calendar.bound(t).filter{it.draft!=null&&(order.isEmpty()||it.key.startsWith("$order/"))}.forEach{link->
            YListRow(word("待核草案","確認用の下書き"),note=link.draft!!.line(),onClick={show("order",link.key.substringBefore('/'))})
        }
    }
    confirm?.let{(key,action)->YSheet(word("将替换或移除日历事件，外部改动会丢失。","カレンダーの予定を置換・削除し、外部の変更は失われます。"),{confirm=null},danger=true){
        YButton(word("确认","確認"),{commit(key,action)},danger=true)
    }}
}

@Composable internal fun PlanUi.BeforeTasks(now:Instant){
    val events=remember(p,prep,t.defaultZone){p.events(prep,t.defaultZone)}
    val tasks=prep.items.filter{!it.packing&&!it.done}
    val checks=events.filter{it.kind in setOf(AlertKind.CANCEL,AlertKind.CHECKIN,AlertKind.SALE)&&now<it.expires(prep)}
    val pending=checks.filterNot{it.reviewed(prep)}
    val count=tasks.size+pending.size
    if(count==0&&checks.isEmpty())return
    var all by rememberSaveable{mutableStateOf(false)}
    TravelSection("",word("需要处理","要確認")+" · $count")
    val entries=(tasks.map{it to null}+pending.map{null to it}).sortedBy{(item,event)->
        (item?.deadline(t.reviewedStart,t.defaultZone)?:event?.start)?.instant?:Instant.MAX
    }
    TravelGroup{
        for((item,event)in if(all)entries else entries.take(5)){
            if(item!=null){
                val due=item.deadline(t.reviewedStart,t.defaultZone)
                val note=if(due==null)word("行前待办","出発前のタスク") else
                    (if(due.instant<now)word("已逾期","期限切れ")else word("待办截止","タスク期限"))+" · "+due
                YListRow(item.title,note=note,onClick={show("check",item.id)})
            }else if(event!=null)BeforeCheck(event)
        }
        if(all)checks.filter{it.reviewed(prep)}.forEach{BeforeCheck(it)}
        if(entries.size>5||checks.size!=pending.size)YLink(if(all)word("收起","閉じる")else word("全部 ${tasks.size+checks.size} 项","すべて ${tasks.size+checks.size} 件"),
            {all=!all},Modifier.testTag("prep-all"))
    }
}
@Composable private fun PlanUi.BeforeCheck(e:JourneyEvent){
    val checked=e.reviewed(prep)
    YListRow(e.title,note=e.kind.title()+" · "+e.start,onClick={openEvent(e)})
    YToggle(word("已核对","確認済み")+" · "+e.title,checked,{on->
        vm.execute{vm.travel.reviewEvent(t,e,on)}
    })
}

/** A provider failure or process exit after the ledger commit leaves a manageable device link. */
@Composable internal fun RetiredCalendarLinks(vm:AppViewModel,book:String,trips:List<Trip>){
    val app=LocalContext.current.applicationContext as com.yohaku.expensetracker.YohakuApplication
    val calendar=app.journey.calendar
    var version by remember{mutableIntStateOf(0)}
    val links by produceState<Map<String,CalendarLink>>(emptyMap(),book,trips,version){
        value=calendar.retired(book,vm.travel.dao.observeTrips(book).first().map{it.tripUuid}.toSet())
    }
    if(links.isEmpty())return
    var opened by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf<String?>(null)}
    YLink(word("已清理旅行的日历事件","削除した旅のカレンダー予定")+" · "+links.size,{opened=true})
    if(opened)YSheet(word("已清理旅行的日历事件","削除した旅のカレンダー予定"),{opened=false}){
        val (granted,request)=journeyPermission(false)
        if(!granted)YButton(word("授权管理日历","カレンダーへのアクセスを許可"),request)
        for((key,link) in links){
            val name=link.base.title+" · "+calendarMoment(link.base.start,link.base.zone)
            fun finish(remove:Boolean)=vm.execute({version++;confirm=null}){
                val existing=vm.travel.dao.observeTrips(book).first().map{it.tripUuid}.toSet()
                calendar.finishRetired(book,existing,key,link,remove)
            }
            YText(name)
            YLink(word("保留事件并解绑","予定を残して連携解除"),{finish(false)})
            if(granted&&link.event!=null)YLink(word("移除日历事件","カレンダーの予定を削除"),{confirm=key},danger=true)
            if(confirm==key)YSheet(word("将从系统日历移除事件，无法撤销。","端末のカレンダーから予定を削除します。元に戻せません。"),{confirm=null},danger=true){
                YText(name)
                YButton(word("确认移除","削除する"),{finish(true)},danger=true)
            }
        }
    }
}
