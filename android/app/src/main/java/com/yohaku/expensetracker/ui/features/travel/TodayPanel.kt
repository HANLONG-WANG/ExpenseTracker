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
import com.yohaku.expensetracker.platform.JourneyTarget
import kotlinx.coroutines.delay
import androidx.room.withTransaction
import com.yohaku.expensetracker.platform.travelEpoch

@Composable internal fun journeyNow(vm:AppViewModel):Instant{
    val clock=vm.repository.clock
    return produceState(clock.instant(),clock){
        while(true){value=clock.instant();delay(60000-clock.millis()%60000)}
    }.value
}
private data class DestinationRequest(val trip:Trip?,val today:Today?,val event:JourneyEvent?)

/** Resolve against the addressed book before leaving anything, and again after a book change. */
private suspend fun TravelRepository.resolve(q:JourneyTarget,current:String,app:com.yohaku.expensetracker.YohakuApplication):DestinationRequest?=db.withTransaction {
    if(q.epoch!=null && q.epoch!=app.travelEpoch())return@withTransaction null
    if(q.page=="life")return@withTransaction DestinationRequest(null,null,null)
    if(q.page!="alert"&&q.book!=current)return@withTransaction null
    val book=ledger.dao.book(q.book)?:return@withTransaction null
    if(!book.initialized||book.archived||book.deletedAt!=null||ledger.dao.features(q.book)?.activityMode!=true)return@withTransaction null
    val trip=dao.trip(q.book,q.activity)?:return@withTransaction null
    val activity=ledger.dao.activity(q.book,q.activity)?:return@withTransaction null
    if(!trip.enabled||trip.tripUuid!=q.uuid||activity.ended||activity.deletedAt!=null)return@withTransaction null
    val p=readWork(trip)
    val now=ledger.clock.instant()
    val today=p.today(now,trip.defaultZone)
    if(today.phase==Phase.RETURNED)return@withTransaction null
    if(q.page=="alert"){
        val prep=dao.preparation(q.book,q.activity)?.read()?:return@withTransaction null
        val muted=app.journey.calendar.muted(trip)
        val event=p.events(prep,trip.defaultZone).find{
            it.delivery(prep)==q.key && it.eligible(now,prep,muted) && now>=it.trigger(prep)
        }?:return@withTransaction null
        return@withTransaction DestinationRequest(trip,today,event)
    }
    if(q.page !in setOf("entry","plan","overview","tickets")||today.phase!=Phase.TODAY||today.day.date!=q.day)return@withTransaction null
    if(q.epoch!=null){
        val selected=dao.home(current).first()?.selectedActivityId
        if(selected!=null&&selected!=trip.activityId)return@withTransaction null
    }
    DestinationRequest(trip,today,null)
}

@Composable internal fun JourneyNavigation(vm:AppViewModel,s:BookSnapshot,plan:PlanUi?,openEntry:Boolean,
    reset:()->Unit,record:(String,String)->Unit){
    val target by vm.journeyTarget.collectAsStateWithLifecycle()
    val q=target?:return
    val app=LocalContext.current.applicationContext as com.yohaku.expensetracker.YohakuApplication
    val edits=LocalPendingEdits.current
    var prompt by remember(q){mutableStateOf(false)}
    var accepted by remember(q){mutableStateOf(false)}
    var switched by remember(q){mutableStateOf(false)}
    fun dismiss(){vm.journeyTarget.compareAndSet(q,null)}
    fun invalid(){
        dismiss()
        vm.desktopNotice(s.book.id,"该旅行入口已失效","この旅のリンクは無効になりました")
    }
    LaunchedEffect(q,s.book.id,plan?.t,accepted,openEntry){
        val destination=try{vm.travel.resolve(q,s.book.id,app)}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){android.util.Log.e("Journey","Cannot resolve journey",e);null}
        if(destination==null){invalid();return@LaunchedEffect}
        if(vm.journeyTarget.value!=q)return@LaunchedEffect
        val drafts=edits?.saving.orEmpty().toList()
        if(drafts.any{!it.readyToLeave()}){
            dismiss()
            vm.desktopNotice(s.book.id,"草稿未保存，请重试","下書きを保存できません。もう一度お試しください")
            return@LaunchedEffect
        }
        if(vm.journeyTarget.value!=q)return@LaunchedEffect
        if(!accepted && (!edits?.pending.isNullOrEmpty()||plan?.review?.value!=null||openEntry&&vm.entryHasManualInput())){
            prompt=true
            return@LaunchedEffect
        }
        if(openEntry){
            vm.leaveEntry(s.book.id,false,"home")
            return@LaunchedEffect
        }
        plan?.clear()
        plan?.review?.value=null
        reset()
        val trip=destination.trip
        if(trip==null){dismiss();vm.navigate("life");return@LaunchedEffect}
        if(q.book!=s.book.id){
            if(!switched){
                switched=true
                vm.selectBook(q.book)
            }
            return@LaunchedEffect
        }
        val today=destination.today!!
        if(q.page=="entry"){dismiss();record(q.activity,q.day);return@LaunchedEffect}
        if(plan?.t?.tripUuid!=trip.tripUuid || vm.route.value!="life/"+q.activity){
            vm.navigate("life/"+q.activity)
            return@LaunchedEffect
        }
        if(plan.t!=trip)return@LaunchedEffect
        dismiss()
        plan.select(today.day.date)
        when(q.page){
            "overview"->plan.tab("overview")
            "plan"->plan.tab("plan")
            "tickets"->{
                val current=plan.p.today(vm.repository.clock.instant(),trip.defaultZone)
                if(current.ticket?.id==q.key)plan.show("ticket",q.key)else plan.show("tickets")
            }
            "alert"->{plan.tab("overview");plan.openEvent(requireNotNull(destination.event))}
        }
    }
    if(prompt)YSheet(word("有未保存的修改","未保存の変更があります"),::dismiss,danger=true){
        YButton(word("保留并继续编辑","編集を続ける"),::dismiss,Modifier.testTag("journey-stay"))
        if(openEntry&&edits?.pending.isNullOrEmpty())YButton(word("保存草稿并前往","下書きを保存して移動"),{
            vm.leaveEntry(s.book.id,true,"home"){prompt=false;accepted=true}
        },Modifier.testTag("journey-save-draft"))
        YButton(word("放弃修改并前往","変更を破棄して移動"),{prompt=false;accepted=true},Modifier.testTag("journey-discard"),danger=true)
    }
}
private fun AppViewModel.launchToday(t:Trip,today:Today,page:String){
    journeyTarget.value=JourneyTarget(t.bookId,t.activityId,t.tripUuid,page,today.day.date,today.ticket?.id.orEmpty())
}
@Composable private fun shortTime(row:Timed)=listOfNotNull(row.begin?.clockAt(row.zone),row.move?.mode?.let{m->moveModes().find{it.first==m}?.second?:m},
    row.move?.ride?.let{word("$it 分","$it 分")},row.move?.meters?.let{travelLength(it.toLong())},row.stop.minutes?.let{word("停留 $it 分","滞在 $it 分")}).joinToString(" · ")
@Composable private fun NextRow(vm:AppViewModel,t:Trip,d:Today){
    d.pending.firstOrNull()?.let{pending->
        YListRow(pending.stop.title,note=word("待确认","未確認")+" · "+shortTime(pending),onClick={vm.launchToday(t,d,"overview")})
    }
    val row=d.upcoming.firstOrNull()
    YListRow(row?.stop?.title?:word("当日安排","今日の予定"),note=row?.let{shortTime(it)}?:d.day.date,onClick={vm.launchToday(t,d,"plan")})
    if(row!=null)MapActions(vm,Endpoint(row.stop.title,row.stop.place,row.stop.revision),trip=t)
}
@Composable private fun ActivityBalance(s:BookSnapshot,t:Trip){
    val a=s.activities.single{it.id==t.activityId}
    val base=com.yohaku.expensetracker.domain.model.Currency.valueOf(s.book.currency)
    a.budgetMinor?.let{FactRow(word("按实付剩余","支払基準の残額"),com.yohaku.expensetracker.domain.model.Money(base,it-s.activitySpent(t.activityId)).display())}
}
@Composable internal fun LifeTrip(s:BookSnapshot,vm:AppViewModel,t:Trip){
    val plan by produceState<Itinerary?>(null,t){value=vm.travel.readWork(t)}
    val p=plan?:return
    val today=p.today(journeyNow(vm),t.defaultZone)
    if(today.phase==Phase.TODAY){
        NextRow(vm,t,today)
        val spend=s.activityExpenses(t.activityId).filter{it.date==today.day.date}.sumOf{s.netExpense(it)}
        val base=com.yohaku.expensetracker.domain.model.Currency.valueOf(s.book.currency)
        ActivityBalance(s,t)
        FactRow(word("当日实付","今日の支払い"),com.yohaku.expensetracker.domain.model.Money(base,spend).display())
        YLink(word("记一笔","記録"),{vm.launchToday(t,today,"entry")})
    }else YText(word("已排 ${p.nodes.count{!it.system}} 项 · ${p.orders.count{it.active}} 笔预订","予定 ${p.nodes.count{!it.system}} 件 · 予約 ${p.orders.count{it.active}} 件"))
}
@Composable internal fun TripHomeCard(s:BookSnapshot,vm:AppViewModel,trips:List<Trip>,record:(String,String)->Unit) {
    if(s.features?.activityMode!=true)return
    val now=journeyNow(vm)
    val b=s.book.id
    val options=trips.filter{t->t.enabled&&s.availableActivities.any{it.id==t.activityId&&!it.ended} &&
        now.atZone(ZoneOffset.UTC).toLocalDate().let{it>=LocalDate.parse(t.reviewedStart).minusDays(1)&&it<=LocalDate.parse(t.reviewedEnd).plusDays(1)}}
    val plans by produceState<Map<Trip,Itinerary>>(emptyMap(),b,options){value=options.associateWith{vm.travel.readWork(it)}}
    val live=options.sortedBy{it.reviewedStart}.mapNotNull{t->plans[t]?.today(now,t.defaultZone)?.takeIf{it.phase==Phase.TODAY}?.let{t to it}}
    val home by remember(b){vm.travel.dao.home(b)}.collectAsStateWithLifecycle(null)
    val (t,d)=live.find{it.first.activityId==home?.selectedActivityId}?:live.firstOrNull()?:return
    val a=s.availableActivities.single{it.id==t.activityId}
    val mode=home?.mode=="TRAVEL"&&home?.selectedActivityId==a.id
    TravelGroup{
        if(live.size>1)TravelChoice(word("首页旅行","ホームの旅"),a.id,live.map{(trip,_)->trip.activityId to s.activities.single{it.id==trip.activityId}.name}){vm.execute{vm.travel.selectHome(b,it,mode)}}
        YListRow(a.name,Modifier.testTag("trip-home"),value="Day ${d.number} / ${plans.getValue(t).days.size}",onClick={vm.navigate("life/"+a.id)})
        NextRow(vm,t,d)
        if(mode){
            val state by produceState<PlanState?>(null,t){value=vm.travel.state(b,t.activityId)}
            state?.takeIf{it.trip==t}?.let{state->
                val members by produceState<List<Member>>(emptyList(),t){value=vm.travel.dao.members(b,t.activityId)}
                if(members.isNotEmpty()){
                    val totals=s.travelTotals(t,state.plan,state.accounts,members,t.budgetBasis)
                    val opening=state.accounts.openings.find{it.basis==t.budgetBasis&&it.date==d.day.date}
                    val free=totals.free
                    if(free!=null)FactRow(if(opening!=null)word("旅行今日可花","旅の今日の目安")else word("旅行可用","旅の残額"),
                        com.yohaku.expensetracker.domain.model.Money(com.yohaku.expensetracker.domain.model.Currency.valueOf(s.book.currency),opening?.let{totals.today(it)}?:free).display())
                }
            }
            YButton(word("记入本旅行","この旅に記録"),{record(a.id,d.day.date)},primary=true)
        }
        YLink(word("票据","チケット"),{vm.launchToday(t,d,"tickets")})
        YToggle(travelText(R.string.travel_mode),mode,{vm.execute{vm.travel.selectHome(b,a.id,it)}})
    }
}
@Composable internal fun PlanUi.TodayPanel(){
    val d=p.today(journeyNow(vm),t.defaultZone,selected=date)
    val city=cities.find{it.id==day.city}?:cities.singleOrNull()
    val context=LocalContext.current
    val forecast by produceState<Forecast?>(null,t.bookId,date,city,stack.value){
        if(city?.latE7!=null && "WEATHER" in city.coordUses.split(',')){
            val point=GeoPoint(city.latE7/1e7,city.lngE7!!/1e7)
            val key=listOf(t.bookId,date,city.id,city.coordVersion,city.rev,null,city.zoneId).joinToString("/")
            value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){ForecastCache(context,key+"/"+city.coordUses.split(',')+"/"+point).read()}
        }
    }
    val sunset=city?.latE7?.takeIf{"SUN" in city.coordUses.split(',')}?.let{
        daylight(GeoPoint(it/1e7,city.lngE7!!/1e7),LocalDate.parse(date),ZoneId.of(city.zoneId)).set?.toInstant()?.clockAt(city.zoneId)
    }
    Column(Modifier.testTag("trip-overview"),verticalArrangement=Arrangement.spacedBy(6.dp)){
        TravelSection("D${d.number}/${p.days.size}",date+" · "+(city?.displayName()?:day.zone))
        YLink(travelText(R.string.travel_weather)+(sunset?.let{word(" · 日落 "," · 日没 ")+it}?:""),{show("weather")})
        forecast?.let{f->
            val status=if(f.expires.isBefore(Instant.ofEpochMilli(now)))word("旧预报","前回の予報")else "Open-Meteo"
            YText("${f.low?:"—"}° / ${f.high?:"—"}° · "+word("降水","降水")+" ${f.rain?:"—"}% · $status · "+f.fetched.clockAt(city!!.zoneId))
        }
        MapBoard(Modifier.fillMaxWidth().height(156.dp),true)
        YLink(word("当日路线","今日のルート"),{tab("map")})
        val upcoming=d.upcoming
        for(row in d.pending+listOfNotNull(d.current,upcoming.firstOrNull())){
            val n=row.stop
            TravelGroup{
                Flag(if(row in d.pending)word("待确认","未確認")else if(row!=d.current)word("下一站","次の予定")else if(d.confirmed)word("已到达","到着済み")else word("预计正在停留","滞在中の見込み"))
                YListRow(n.title,note=shortTime(row),onClick={show("node",n.id)})
                if(n.geographic)MapActions(vm,Endpoint(n.title,n.place,n.revision),trip=t)
                if(date==Instant.ofEpochMilli(now).atZone(ZoneId.of(row.zone)).toLocalDate().toString()){
                    YButton(if(d.confirmed&&row==d.current)word("已离开","出発した")else word("已到达","到着した"),{mark(row)},Modifier.testTag("today-arrive-"+n.id),primary=true)
                }
                if(row in d.pending){
                    YLink(word("补填实际时间","実際の時刻を記録"),{show("node",n.id)})
                    SkipVisit(n)
                    YLink(word("重排余程","残りを調整"),{show("optimize","rest")})
                }
                TicketLink(n)
            }
        }
        val fixed=upcoming.find{it.stop.fixed}
        (upcoming.drop(1).take(3)+listOfNotNull(fixed?.takeIf{it!=upcoming.firstOrNull()})).distinct().forEach{r->
            YListRow(r.stop.title,value=r.begin?.clockAt(r.zone).orEmpty(),note=if(r.stop.fixed)word("固定","固定")else "",onClick={show("node",r.stop.id)})
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            YLink(word("当天行程","今日の旅程"),{tab("plan")})
            YLink(word("下一张票","次のチケット"),{d.ticket?.let{show("ticket",it.id)}?:show("tickets")})
            YLink(word("附近","周辺"),{map.searchAfter=upcoming.firstOrNull()?.stop?.id;show("search")})
            d.hotel?.let{o->YLink(word("回酒店","宿へ戻る"),{show("hotel",o.id)})}
            YLink(word("临时加点","予定を追加"),{show("add",upcoming.firstOrNull()?.stop?.id.orEmpty())})
            YLink(word("重排余程","残りを調整"),{show("optimize","rest")})
            YLink(word("雨天方案","雨天プラン"),{show("alt")})
            YLink(word("记入本活动","このシーンに記録"),{entry()})
            if(available.size>1)YLink(word("朋友付的","友達が支払い"),{show("share")})
        }
        val opening=state.accounts.openings.find{it.date==date&&it.basis==t.budgetBasis}
        if(opening!=null&&totals().free!=null)FactRow(word("今天可花","今日の目安"),cash(totals().today(opening)))
        FactRow(word("当日消费","当日の支出"),cash(totals(day=date).spent))
        FactRow(word("旅行可用","旅の残額"),cash(totals().free))
    }
}
/** A visit can be skipped without moving a fixed stop or cancelling its booking. */
@Composable internal fun PlanUi.SkipVisit(n:Stop){
    val label=when{
        n.skipped->travelText(R.string.travel_restore_stop)
        n.order!=null->word("跳过到访，保留订单","訪問をスキップして予約を残す")
        else->travelText(R.string.travel_skip)
    }
    YLink(label,{
        propose(if(n.order==null)"EDIT" else "FACT"){p.copy(nodes=p.nodes.map{if(it.id==n.id)it.copy(skipped=!it.skipped)else it})}
    },Modifier.testTag("visit-skip-"+n.id))
}
private fun PlanUi.mark(row:Timed){
    val n=row.stop
    val old=p.facts.find{it.node==n.id}
    val fact=old?.copy(departure=now)?:Actual(n.id,now,null,newKey())
    val draft=p.copy(facts=p.facts.filterNot{it.node==n.id}+fact)
    val late=draft.times(date).issues.firstOrNull{it.code in listOf(Problem.LATE,Problem.MISSED) && it.node!=n.id && it !in p.times(date).issues}
    if(late!=null)show("late",n.id)else vm.execute{
        require(vm.travel.applyPlan(vm.travel.previewPlan(state,draft,"FACT")))
    }
}
@Composable internal fun PlanUi.Late(id:String){
    val n=p.nodes.single{it.id==id}
    val actual=remember{now}
    val old=p.facts.find{it.node==id}
    val draft=p.copy(facts=p.facts.filterNot{it.node==id}+(old?.copy(departure=actual)?:Actual(id,actual,null,newKey())))
    val late=draft.times(date).issues.firstOrNull{it.code in listOf(Problem.LATE,Problem.MISSED)&&it.node!=id&&it !in p.times(date).issues}
    fun apply(value:Itinerary,optimize:Boolean=false)=vm.execute({close();if(optimize)show("optimize","rest")}){
        require(vm.travel.applyPlan(vm.travel.previewPlan(state,value,"FACT")))
    }
    YSheet(late?.let{problem(it)}?:n.title,close){
        p.nodes.find{it.id==late?.node}?.let{target->
            YText(listOfNotNull(target.start?.time?:target.time,target.title).joinToString(" · "),LocalYohaku.current.type.section)
        }
        YButton(word("保持安排","予定を維持"),{apply(draft)})
        val minutes=late?.minutes
        if(old==null&&minutes!=null&&n.minutes!=null&&minutes<=n.minutes&&!n.immovable)YLink(word("缩短停留","滞在を短縮"),{apply(draft.copy(nodes=draft.nodes.map{if(it==n)n.copy(minutes=n.minutes-minutes)else it}))})
        p.stops(date).dropWhile{it!=n}.drop(1).firstOrNull{!it.skipped&&!p.locked(it)}?.let{skip->
            YLink(word("跳过","スキップ")+" · "+skip.title,{apply(draft.copy(nodes=draft.nodes.map{if(it==skip)it.copy(skipped=true)else it}))})
        }
        YLink(word("重排余程","残りを調整"),{apply(draft,true)})
    }
}
@Composable internal fun PlanUi.PhasePanel(a:ActivityEntity,end:()->Unit){
    val now=journeyNow(vm)
    val d=p.today(now,t.defaultZone,a.ended)
    val totals=totals()
    if(d.phase==Phase.BEFORE){
        BeforeTasks(now)
        p.orders.filter{!it.confirmed&&it.state!="CANCELLED"}.forEach{o->YListRow(o.title,value=statusName(o.state),onClick={show("order",o.id)})}
        p.days.forEach{day->
            val issue=p.times(day.date).issues.firstOrNull{it.code in listOf(Problem.NO_ROOM,Problem.OVERLAP,Problem.LATE,Problem.MISSED)}
            if(issue!=null)YListRow(label(day.date),note=problem(issue),onClick={select(day.date);tab("plan")})
        }
        YListRow(word("预计总额","合計見込み"),value=cash(totals.total),onClick={tab("fees")})
    }
    if(d.phase in listOf(Phase.RETURNED,Phase.BEFORE)){
        p.costs.filter{it.amount!=null}.forEach{c->
            val fee=p.orders.find{it.id==c.target}?.cancelFee?.minor?:0L
            val balance=s.orderBalance(t.activityId,c,state.accounts,fee)
            if(balance.dueBack>0||balance.pending>0)YListRow(c.title,note=returnLabel(c).orEmpty(),value=c.amount!!.copy(minor=maxOf(balance.pending,balance.dueBack)).display(),onClick={show("cost",c.id)})
        }
        if(totals.due>0)YListRow(word("待付","未払い"),value=cash(totals.due),onClick={show("costs")})
        if(totals.unassigned!=0L||totals.declared!=0L||totals.disputed.isNotEmpty())YListRow(word("未关联与待核","未連携・要確認"),value=cash(totals.unassigned+totals.declared),onClick={tab("fees")})
    }
    if(d.phase==Phase.RETURNED)YLink(word("结束活动","シーンを終了"),end,danger=true)
    if(d.phase==Phase.ENDED||d.phase==Phase.RETURNED||now.atZone(ZoneId.of(p.days.last().zone)).toLocalDate().toString()==t.reviewedEnd)ReviewLinks()
}
