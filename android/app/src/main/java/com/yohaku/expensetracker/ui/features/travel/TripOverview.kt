package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.travel.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.travel.TravelDates
import com.yohaku.expensetracker.domain.travel.today
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.AppViewModel
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.flow.first

@Composable internal fun tripStage(a:ActivityEntity,t:Trip,vm:AppViewModel):String {
    val dates=TravelDates(a.startDate,a.endDate)
    val now=journeyNow(vm)
    val local=now.atZone(ZoneId.of(t.defaultZone)).toLocalDate()
    val plan by produceState<com.yohaku.expensetracker.domain.travel.Itinerary?>(null,t,local){
        if(!a.ended&&local in dates.start.minusDays(1)..dates.end.plusDays(1))value=vm.travel.readWork(t)
    }
    val today=plan?.today(now,t.defaultZone)
    val day=when(today?.phase){
        com.yohaku.expensetracker.domain.travel.Phase.TODAY->today.number.toLong()
        com.yohaku.expensetracker.domain.travel.Phase.BEFORE->dates.number(now.atZone(ZoneId.of(today.day.zone)).toLocalDate())
        com.yohaku.expensetracker.domain.travel.Phase.RETURNED->dates.days+1
        else->dates.number(local)
    }
    return when{
        a.ended->word("已结束","終了")
        day<=0->word("还有 ${1-day} 天","出発まで ${1-day} 日")
        day>dates.days->word("已返程","帰宅後")
        else->"Day $day / ${dates.days}"
    }
}

@Composable internal fun TripCover(a:ActivityEntity,trip:Trip,vm:AppViewModel,modifier:Modifier=Modifier,open:(()->Unit)?=null) {
    val t=LocalYohaku.current
    val city=trip.coverKind=="CITY"
    val flight=trip.coverKind=="FLIGHT"
    val art=when(t.id){
        "journal"->if(flight)R.drawable.travel_journal_plane else if(city)R.drawable.travel_journal_city else R.drawable.travel_journal_cover
        "objects"->if(flight)R.drawable.travel_objects_plane else if(city)R.drawable.travel_objects_city else R.drawable.travel_objects_cover
        else->if(flight)R.drawable.travel_magazine_plane else if(city)R.drawable.travel_magazine_city else R.drawable.travel_magazine_cover
    }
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
                image(Modifier.fillMaxWidth().height(142.dp))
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
            image(Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(16.dp)))
            if(open!=null)YText(a.name,t.type.title,Modifier.padding(top=7.dp))
            YText(date,t.type.body,Modifier.padding(vertical=8.dp),number=true)
            WholeChoices(Modifier.fillMaxWidth(),8.dp) {
                YText(length,t.type.body,Modifier.background(t.soft,RoundedCornerShape(14.dp)).padding(horizontal=10.dp,vertical=4.dp))
                YText(stage,t.type.body,Modifier.background(t.primaryFill,RoundedCornerShape(14.dp)).padding(horizontal=10.dp,vertical=4.dp),color=t.surface)
            }
        }
        else->Column(frame,verticalArrangement=Arrangement.spacedBy(6.dp)){
            Box {
                image(Modifier.fillMaxWidth().height(168.dp))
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

@Composable internal fun TripOverview(s:BookSnapshot,a:ActivityEntity,trip:Trip,vm:AppViewModel,settings:()->Unit,fees:()->Unit,end:()->Unit) {
    val t=LocalYohaku.current
    val detail by produceState<TripDetails?>(null,trip){value=vm.travel.details(a.bookId,a.id)}
    val plan=LocalPlan.current
    val phase=plan?.p?.today(journeyNow(vm),trip.defaultZone,a.ended)?.phase
    if(plan!=null&&phase==com.yohaku.expensetracker.domain.travel.Phase.TODAY)plan.TodayPanel()
    else TripCover(a,trip,vm,Modifier.testTag("trip-overview"))
    if(phase==com.yohaku.expensetracker.domain.travel.Phase.BEFORE){
        plan?.QuickLinks()
        TripLibraryActions(s,trip,vm)
    }
    if(plan!=null)plan.PhasePanel(a,end)
    val info=detail?.takeIf{it.trip.tripUuid==trip.tripUuid}?:return
    val count=info.members.count{it.active}
    YList {
        YListRow(info.cities.map{it.displayName()}.joinToString(" · ").ifBlank{travelText(R.string.travel_destination)},
            Modifier.testTag("trip-preferences"),value=word("$count 人","$count 人"),note=trip.defaultZone,onClick=settings)
        val currency=Currency.valueOf(s.book.currency)
        val spent=LocalPlan.current?.totals()?.spent?:s.activitySpent(a.id)
        YListRow(basisName(trip.budgetBasis),Modifier.testTag("trip-spent"),value=Money(currency,spent).display(),
            note=a.budgetMinor?.let{word("预算剩余 ","予算残高 ")+Money(currency,it-spent).display()}.orEmpty(),onClick=fees)
    }
    if(phase!=com.yohaku.expensetracker.domain.travel.Phase.BEFORE){
        plan?.QuickLinks()
        TripLibraryActions(s,trip,vm)
    }
    plan?.Shortcuts()
    if(a.ended)YText(word("已结束，仍可在费用中补记","終了済みです。費用から追記できます"),t.type.label,color=t.muted)
}
