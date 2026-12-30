package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.travel.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.AppViewModel
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.flow.first

@Composable internal fun tripStage(a:ActivityEntity,t:Trip,vm:AppViewModel):String {
    val dates=TravelDates(a.startDate,a.endDate)
    val now=journeyNow(vm)
    val local=now.atZone(ZoneId.of(t.defaultZone)).toLocalDate()
    val plan by produceState<Itinerary?>(null,t,local){
        if(!a.ended&&local in dates.start.minusDays(1)..dates.end.plusDays(1))value=vm.travel.readWork(t)
    }
    val today=plan?.today(now,t.defaultZone)
    val day=when(today?.phase){
        Phase.TODAY->today.number.toLong()
        Phase.BEFORE->dates.number(now.atZone(ZoneId.of(today.day.zone)).toLocalDate())
        Phase.RETURNED->dates.days+1
        else->dates.number(local)
    }
    return when{
        a.ended->word("已结束","終了")
        day<=0->word("还有 ${1-day} 天","出発まで ${1-day} 日")
        day>dates.days->word("已返程","帰宅後")
        else->"Day $day / ${dates.days}"
    }
}

@Composable internal fun tripCoverArt(kind:String):Int {
    val t=LocalYohaku.current
    val city=kind=="CITY"
    val flight=kind=="FLIGHT"
    return when(t.id){
        "journal"->if(flight)R.drawable.travel_journal_plane else if(city)R.drawable.travel_journal_city else R.drawable.travel_journal_cover
        "objects"->if(flight)R.drawable.travel_objects_plane else if(city)R.drawable.travel_objects_city else R.drawable.travel_objects_cover
        else->if(flight)R.drawable.travel_magazine_plane else if(city)R.drawable.travel_magazine_city else R.drawable.travel_magazine_cover
    }
}

@Composable internal fun TripCover(a:ActivityEntity,trip:Trip,vm:AppViewModel,modifier:Modifier=Modifier,open:(()->Unit)?=null) {
    val t=LocalYohaku.current
    val art=tripCoverArt(trip.coverKind)
    val dates=TravelDates(a.startDate,a.endDate)
    val date=a.startDate.replace('-','.')+" — "+a.endDate.replace('-','.')
    val stage=tripStage(a,trip,vm)
    val length=word("${dates.days} 天 ${dates.nights} 夜","${dates.nights} 泊 ${dates.days} 日")
    val frame=modifier.fillMaxWidth().then(if(open==null)Modifier else Modifier.clickable(role=Role.Button,onClick=open))
    val photo by produceState<FileBlobEntity?>(null,trip){
        value=if(trip.coverKind=="PHOTO")vm.travel.places.assets(a.bookId,a.id).first()
            .find{it.kind=="COVER"}?.fileId?.let{vm.repository.dao.file(a.bookId,it)} else null
    }
    @Composable fun image(m:Modifier) {
        val user=photo
        if(user!=null)com.yohaku.expensetracker.ui.features.MediaThumbnail(vm.repository,user,m,crop=true)
        else Image(painterResource(art),null,m,contentScale=ContentScale.Crop)
    }
    when(t.id){
        "journal"->Box(frame.padding(vertical=7.dp)) {
            Column(Modifier.rotate(-1f).shadow(2.dp).background(t.surface).padding(10.dp)) {
                image(Modifier.fillMaxWidth().height(if(open==null)142.dp else 96.dp))
                if(open!=null)YText(a.name,t.type.title)
                YText(date,t.type.body,number=true)
                WholeChoices(Modifier.fillMaxWidth(),14.dp) {
                    YText(length,t.type.section,color=t.warm)
                    YText(stage,t.type.section,color=t.warm)
                }
            }
            Box(Modifier.align(Alignment.TopCenter).offset(y=(-7).dp).rotate(3f).size(84.dp,19.dp).background(Color(0xb9d3b882)))
        }
        "objects"->Column(frame.shadow(3.dp,RoundedCornerShape(24.dp)).background(t.surface).padding(12.dp)) {
            image(Modifier.fillMaxWidth().height(if(open==null)144.dp else 96.dp).clip(RoundedCornerShape(16.dp)))
            if(open!=null)YText(a.name,t.type.title,Modifier.padding(top=7.dp))
            YText(date,t.type.body,Modifier.padding(vertical=8.dp),number=true)
            WholeChoices(Modifier.fillMaxWidth(),8.dp) {
                YText(length,t.type.body,Modifier.background(t.soft,RoundedCornerShape(14.dp)).padding(horizontal=10.dp,vertical=4.dp))
                YText(stage,t.type.body,Modifier.background(t.primaryFill,RoundedCornerShape(14.dp)).padding(horizontal=10.dp,vertical=4.dp),color=t.surface)
            }
        }
        else->Column(frame,verticalArrangement=Arrangement.spacedBy(6.dp)){
            Box {
                image(Modifier.fillMaxWidth().height(if(open==null)168.dp else 108.dp))
                YText(stage,t.type.section,Modifier.align(Alignment.BottomStart).background(t.ink).padding(horizontal=13.dp,vertical=5.dp),color=t.surface)
            }
            if(open!=null)YText(a.name,t.type.title)
            WholeChoices(Modifier.fillMaxWidth(),15.dp) {
                YText(date,t.type.body,number=true)
                YText(length,t.type.body)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.ink))
        }
    }
}

@Composable private fun PlanUi.YDisclosureOutside(nodes:List<Stop>){
    var expanded by rememberSaveable{mutableStateOf(false)}
    YDisclosure(travelText(R.string.travel_outside_dates),expanded,{expanded=!expanded},summary=nodes.size.toString()){
        nodes.forEach{n->
            YListRow(n.title,note=listOfNotNull(n.date,n.time).joinToString(" · "),arrow=n.order!=null||!p.locked(n),
                onClick=when{
                    n.order!=null->{ {show("order",n.order)} }
                    !p.locked(n)->{ {picked.value=listOf(n.id);show("transfer","move")} }
                    else->null
                })
        }
    }
}

private data class TripTool(val title:String,val count:String,val icon:String,val tag:String,val route:String)

@Composable private fun PlanUi.QuickLinks(){
    val theme=LocalYohaku.current
    val tools=listOf(
        TripTool(word("清单","リスト"),if(prep.items.isEmpty())"0" else "${prep.items.count{it.done}}/${prep.items.size}","checklist","trip-checklist","checklist"),
        TripTool(travelText(R.string.travel_orders),p.orders.count{it.active}.toString(),"calendar","trip-orders","orders"),
        TripTool(travelText(R.string.travel_wallet),p.tickets.size.toString(),"wallet","trip-tickets","tickets"),
        TripTool(travelText(R.string.travel_versions),state.versions.size.toString(),"layers","plan-versions","versions")
    )
    val journal=theme.id=="journal"
    val objects=theme.id=="objects"
    val paper=listOf(Color(0xffdce7d7),Color(0xfff7e6b7),Color(0xffe2e7ee),Color(0xfff4d9c9))
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val columns=if(maxWidth<300.dp || LocalDensity.current.fontScale>1.15f)2 else 4
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            tools.chunked(columns).forEach{group->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement=Arrangement.spacedBy(if(objects)8.dp else if(journal)5.dp else 0.dp)){
                    group.forEachIndexed{i,tool->
                        val frame=when{
                            objects->Modifier.shadow(2.dp,RoundedCornerShape(16.dp)).background(theme.surface)
                            journal->Modifier.background(paper[tools.indexOf(tool)],RoundedCornerShape(7.dp,7.dp,1.dp,1.dp))
                                .drawBehind{drawLine(theme.line,Offset(0f,size.height),
                                    Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())}
                            else->Modifier.drawBehind{
                                if(i>0)drawLine(theme.line,Offset.Zero,
                                    Offset(0f,size.height),1.dp.toPx())
                            }
                        }
                        Column(Modifier.weight(1f).fillMaxHeight().then(frame).testTag(tool.tag)
                            .clickable(role=Role.Button){show(tool.route)}.padding(vertical=9.dp,horizontal=2.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
                            if(objects)YIcon(tool.icon,Modifier.size(22.dp),theme.warm)
                            if(!objects)YText(tool.count,if(journal)16 else 18,color=theme.accent,number=true,lineHeightMultiplier=1.2f)
                            YText(tool.title,theme.type.body,color=theme.ink,textAlign=TextAlign.Center,lineHeightMultiplier=1.35f)
                            if(objects)YText(tool.count,theme.type.label,number=true,color=theme.accent,lineHeightMultiplier=1.2f)
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun PlanUi.TripBalance(amount:TravelTotals,fees:()->Unit){
    val label=basisName(basis.value?:t.budgetBasis)
    YListRow(label,Modifier.testTag("trip-spent"),value=cash(amount.spent),
        note=amount.balance?.let{word("预算剩余 ","予算残高 ")+cash(it)}.orEmpty(),
        status=if(amount.complete)"" else word("已知部分","確認分"),onClick=fees)
}

@Composable private fun PlanUi.UnsettledCosts(totals:TravelTotals){
    if(totals.due>0)YListRow(word("待付","未払い"),value=cash(totals.due),onClick={show("costs")})
    if(totals.unassigned!=0L||totals.declared!=0L||totals.disputed.isNotEmpty())
        YListRow(word("未关联与待核","未連携・要確認"),value=cash(totals.unassigned+totals.declared),onClick={tab("fees")})
    p.costs.filter{it.amount!=null}.forEach{c->
        val fee=p.orders.find{it.id==c.target}?.cancelFee?.minor?:0L
        val balance=s.orderBalance(t.activityId,c,state.accounts,fee)
        if(balance.dueBack>0||balance.pending>0)YListRow(p.projectLabel(c),note=returnLabel(c).orEmpty(),
            value=c.amount!!.copy(minor=maxOf(balance.pending,balance.dueBack)).display(),onClick={show("cost",c.id)})
    }
}

@Composable private fun PlanUi.DayChecks(phase:Phase){
    val checks=remember(p,phase,date){
        val days=if(phase==Phase.BEFORE)p.days else listOf(day)
        days.mapNotNull{d->
            val issues=p.times(d.date).issues.filter{it.warning}
            if(issues.isEmpty())null else d.date to issues
        }
    }
    if(checks.isEmpty())return
    var expanded by rememberSaveable(t.tripUuid,phase){mutableStateOf(false)}
    YList {
        for((dateKey,issues) in if(expanded)checks else checks.take(2)){
            val issue=issues.firstOrNull{it.code==Problem.MISSED||it.code==Problem.OVERLAP||it.code==Problem.NO_ROOM}?:issues.first()
            YListRow(problem(issue),note=label(dateKey),value=word("${issues.size} 项提醒","${issues.size} 件の注意"),
                valueColor=LocalYohaku.current.warm,onClick={select(dateKey);show("times",issue.code.name)})
        }
        if(checks.size>2)YLink(if(expanded)word("收起","閉じる")else word("全部 ${checks.size} 天的提醒","全 ${checks.size} 日の注意"),
            {expanded=!expanded})
    }
}

@Composable private fun PlanUi.DailyIndex(){
    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        YLink(travelText(R.string.travel_weather),{show("weather")},Modifier.testTag("trip-weather"))
        YLink(travelText(R.string.travel_timetable),{show("transit")},Modifier.testTag("trip-transit"))
        YLink(travelText(R.string.travel_usage),{show("usage")},Modifier.testTag("trip-usage"))
    }
    val outside=p.nodes.filter{n->n.date.isNotEmpty() && n.date !in t.reviewedStart..t.reviewedEnd && !n.system}
    if(outside.isNotEmpty())YDisclosureOutside(outside)
    TravelSection("",travelText(R.string.travel_plan_today))
    YList {
        p.days.forEach{d->
            val stops=p.stops(d.date).filterNot{it.system||it.skipped}
            YListRow(label(d.date),value=d.title,note=stops.take(3).joinToString(" → "){it.title},
                onClick={select(d.date);tab("plan")})
        }
    }
}

@Composable internal fun TripOverview(s:BookSnapshot,a:ActivityEntity,trip:Trip,vm:AppViewModel,settings:()->Unit,fees:()->Unit,end:()->Unit) {
    val plan=LocalPlan.current
    if(plan==null){
        YProgress()
        return
    }
    val instant=journeyNow(vm)
    val phase=plan.p.today(instant,trip.defaultZone,a.ended).phase
    if(phase!=Phase.TODAY)TripCover(a,trip,vm,Modifier.testTag("trip-overview"))
    with(plan){
        val amount=totals(basis.value?:t.budgetBasis)
        when(phase){
            Phase.BEFORE->{
                QuickLinks()
                BeforeTasks(instant)
                DayChecks(phase)
                p.orders.filter{!it.confirmed&&it.state!="CANCELLED"}.forEach{o->
                    YListRow(o.title,value=statusName(o.state),onClick={show("order",o.id)})
                }
                YListRow(word("预计总额","合計見込み"),value=cash(amount.total),
                    note=basisName(basis.value?:t.budgetBasis),status=if(amount.complete)"" else word("已知部分","確認分"),onClick=fees)
                UnsettledCosts(amount)
                TripBalance(amount,fees)
            }
            Phase.TODAY->{
                TodayPanel()
                DayChecks(phase)
                TripBalance(amount,fees)
                if(instant.atZone(ZoneId.of(p.days.last().zone)).toLocalDate().toString()==t.reviewedEnd)ReviewLinks()
            }
            Phase.RETURNED->{
                TripBalance(amount,fees)
                UnsettledCosts(amount)
                ReviewLinks()
                YLink(word("结束活动","シーンを終了"),end,danger=true)
            }
            Phase.ENDED->{
                ReviewLinks()
                TripBalance(amount,fees)
                YLink(word("在费用中补记","費用から追記"),fees,arrow=true)
            }
        }
        if(phase!=Phase.BEFORE)QuickLinks()
        TripLibraryActions(s,trip,vm)
        val count=available.size
        YListRow(cities.map{it.displayName()}.joinToString(" · ").ifBlank{travelText(R.string.travel_destination)},
            Modifier.testTag("trip-preferences"),value=word("$count 人","$count 人"),note=trip.defaultZone,onClick=settings)
        if(phase==Phase.RETURNED||phase==Phase.ENDED)DayChecks(phase)
        DailyIndex()
    }
}
