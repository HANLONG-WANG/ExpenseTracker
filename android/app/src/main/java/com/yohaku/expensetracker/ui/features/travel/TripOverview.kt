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
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.AppViewModel
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import kotlinx.coroutines.flow.first

@Composable internal fun tripStage(a:ActivityEntity,t:Trip,vm:AppViewModel):String {
    val dates=TravelDates(a.startDate,a.endDate)
    val now by vm.today.collectAsStateWithLifecycle()
    val day=remember(now,t,dates){dates.number(LocalDate.now(vm.repository.clock.withZone(ZoneId.of(t.defaultZone))))}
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

@Composable internal fun TripOverview(s:BookSnapshot,a:ActivityEntity,trip:Trip,vm:AppViewModel,settings:()->Unit,fees:()->Unit) {
    val t=LocalYohaku.current
    val detail by produceState<TripDetails?>(null,trip){value=vm.travel.details(a.bookId,a.id)}
    TripCover(a,trip,vm,Modifier.testTag("trip-overview"))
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
    TripLibraryActions(s,trip,vm)
    LocalPlan.current?.Shortcuts()
    if(a.ended)YText(word("已结束，仍可在费用中补记","終了済みです。費用から追記できます"),t.type.label,color=t.muted)
}

@Composable internal fun TripHomeCard(s:BookSnapshot,vm:AppViewModel,trips:List<Trip>,record:(String)->Unit) {
    if(s.features?.activityMode!=true)return
    val today by vm.today.collectAsStateWithLifecycle()
    val live=remember(s.activities,trips,today){trips.mapNotNull{trip->
        s.activities.find{it.id==trip.activityId&&trip.activeOn(it,vm.repository.clock)}?.let{it to trip}
    }.sortedBy{it.first.startDate}}
    val b=s.book.id
    val home by remember(b){vm.travel.dao.home(b)}.collectAsStateWithLifecycle(null)
    val selected=live.find{it.first.id==home?.selectedActivityId}
    LaunchedEffect(home,live) {
        val old=home
        if(old!=null && selected==null && trips.any{it.activityId==old.selectedActivityId})
            vm.travel.dao.resetHome(b,old.selectedActivityId)
    }
    val (a,trip)=selected?:live.firstOrNull()?:return
    val mode=selected!=null && home?.mode=="TRAVEL"
    val currency=Currency.valueOf(s.book.currency)
    val spent=s.activitySpent(a.id)
    Panel {
        if(live.size>1)TravelChoice(word("首页旅行","ホームの旅"),a.id,live.map{it.first.id to it.first.name}){vm.execute{vm.travel.selectHome(b,it,mode)}}
        YListRow(a.name,Modifier.testTag("trip-home"),value=tripStage(a,trip,vm),onClick={vm.navigate("life/"+a.id)})
        if(mode) {
            YListRow(basisName("PAID"),value=Money(currency,spent).display(),arrow=false,
                note=a.budgetMinor?.let{word("旅行预算剩余 ","旅の予算残高 ")+Money(currency,it-spent).display()}.orEmpty())
            YButton(word("记入本旅行","この旅に記録"),{record(a.id)},primary=true)
        }
        YToggle(travelText(R.string.travel_mode),mode,{vm.execute{vm.travel.selectHome(b,a.id,it)}})
    }
}
