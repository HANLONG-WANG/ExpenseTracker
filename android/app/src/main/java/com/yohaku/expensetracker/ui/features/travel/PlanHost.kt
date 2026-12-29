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

internal val LocalPlan=compositionLocalOf<PlanUi?>{null}

internal class PlanUi(val vm:AppViewModel,val s:BookSnapshot,val state:PlanState,val members:List<Member>,
    val cities:List<City>,val library:List<PlaceItem>,val favorites:List<Favorite>,val assets:List<Asset>,
    val date:String,val select:(String)->Unit,val tab:(String)->Unit,val entry:()->Unit,
    val map:MapSelection,val basis:MutableState<String?>,val stack:MutableState<List<String>>,val review:MutableState<PlanReview?>,val picked:MutableState<List<String>>,
    val selecting:MutableState<Boolean>) {
    val aliases get()=s.placeAliases
    val scheduled by lazy {
        p.nodes.asSequence().filter{it.date.isNotBlank() && !it.skipped}
            .flatMap{sequenceOf(it.place,it.exitPlace)}.mapNotNull(s::placeRoot).toSet()
    }
    lateinit var record:(EventEntity)->Unit
    lateinit var begin:(com.yohaku.expensetracker.domain.model.EntryDraft)->Unit
    val t get()=state.trip
    val p get()=state.plan
    val day get()=p.day(date)
    val me get()=members.single{it.kind=="ME"}.id
    val available get()=members.filter{it.active}
    val now get()=vm.repository.clock.millis()
    val close:()->Unit={stack.value=stack.value.dropLast(1)}
    fun show(page:String,id:String=""){stack.value+=page+"|"+id}
    fun clear(){stack.value=emptyList();picked.value=emptyList();selecting.value=false}
    fun beginSelection(){
        clear()
        tab("plan")
        selecting.value=true
    }
    fun dayCity(d:DayPlan):City? {
        val id=d.city?:p.stops(d.date).firstOrNull{!it.skipped && it.area.isNotBlank()}?.area
        return if(id==null)cities.singleOrNull() else cities.find{it.id==id}
    }
    fun place(id:String?)=library.find{it.place.id==id}
    fun photo(id:String?)=assets.find{id!=null && (it.placeId==id || aliases[it.placeId]==id) && it.mime.startsWith("image/")}
    fun scopedPlaces(query:String,current:String?=null):List<PlaceItem>{
        val ids=favorites.map{it.placeId}+p.nodes.flatMap{listOfNotNull(it.place,it.exitPlace)}+
            p.orders.flatMap{listOfNotNull(it.place)+it.segments.flatMap{s->listOfNotNull(s.origin,s.destination)}}+listOfNotNull(current)
        val roots=ids.map{aliases[it]?:it}.toSet()+listOfNotNull(current)
        return library.filter{item->if(item.place.id in aliases && item.place.id!=current)false
        else if(query.isBlank())item.place.id in roots else with(item.fields){
            listOf(name,localName,address,mapUri).any{it.contains(query,true)}
        }}
    }
    fun draft(item:PlaceItem,id:String=newKey(),directory:List<City> = cities):Stop {
        val pref=favorites.find{it.placeId==item.place.id}?.preference?:item.place.preference
        val f=item.fields
        val minutes=pref.minutes?:t.stayMinutes
        return Stop(id=id,date=date,title=f.name,place=item.place.id,revision=item.place.currentRevisionId,
            minutes=minutes,mode=if(minutes==null)"ORDER" else "FLEX",opens=f.hours,closed=f.closed,
            zone=directory.find{it.id==item.place.cityId}?.zoneId)
    }
    fun withPlace(n:Stop,before:String?):Itinerary {
        val plan=p.insert(n,before)
        val root=s.placeRoot(n.place)
        val pref=favorites.find{it.placeId==root}?.preference?:place(root)?.place?.preference?:return plan
        if(pref.estimate==null)return plan
        val q=Quote(pref.estimate,pref.partySize?:available.size,pref.priceUnit=="PERSON").allocate(available.map{it.id},null)
        return plan.price(Cost(n.id,n.title,q),n.id)
    }
    fun propose(reason:String="EDIT",favorites:List<String> = emptyList(),external:Boolean=false,block:()->Itinerary){
        vm.execute{review.value=vm.travel.previewPlan(state,block(),reason,favorites,external)}
    }
    @Composable fun member(id:String):String {
        val m=members.find{it.id==id}?:return word("历史成员","過去の同行者")
        val name=if(m.kind=="ME")word("我","自分") else s.friends.find{it.id==m.friendId}?.name?:
            guestName(m)
        return if(m.active)name else name+word("（已退出）","（離脱済み）")
    }
    @Composable fun label(date:String):String {
        val day=p.days.indexOfFirst{it.date==date}
        return if(day<0)date else "D${day+1} · "+date.takeLast(5)
    }
}

@Composable internal fun rememberPlan(vm:AppViewModel,s:BookSnapshot,trip:Trip?,date:String?,select:(String)->Unit,
    tab:(String)->Unit,entry:(String?)->Unit):PlanUi? {
    if(trip==null)return null
    val (b,a)=trip
    val r=vm.travel
    var current by remember(trip.tripUuid){mutableStateOf<Pair<PlanState,TripDetails>?>(null)}
    LaunchedEffect(trip){
        if(r.dao.trip(b,a)?.enabled!=true)return@LaunchedEffect
        val state=r.state(b,a)
        current=state to (r.details(b,a)?:return@LaunchedEffect)
        val due=state.trip.departureAt
        if(due!=null && state.trip.baseline=="PENDING"){
            kotlinx.coroutines.delay((due-vm.repository.clock.millis()).coerceAtLeast(1))
            if(r.dao.trip(b,a)?.enabled==true)r.details(b,a)
        }
    }
    val (state,detail)=current?:return null
    val library by remember(b){r.places.library(b)}.collectAsStateWithLifecycle(emptyList())
    val favorites by remember(b,a){r.places.favorites(b,a)}.collectAsStateWithLifecycle(emptyList())
    val assets by remember(b,a){r.places.assets(b,a)}.collectAsStateWithLifecycle(emptyList())
    val photos by remember(b){r.places.assets(b,null)}.collectAsStateWithLifecycle(emptyList())
    val local=state.plan.today(journeyNow(vm),trip.defaultZone)
    val today=local.day.date
    val active=date?.takeIf{key->state.plan.days.any{it.date==key}}?:today.takeIf{it in trip.reviewedStart..trip.reviewedEnd}?:state.plan.days.first().date
    return PlanUi(vm,s,state,detail.members,detail.cities,library,favorites,assets+photos,active,select,tab,{entry(date?:today.takeIf{local.phase==Phase.TODAY})},rememberSaveable(trip.tripUuid,saver=MapSelection.saver){MapSelection()},rememberSaveable(trip.tripUuid){mutableStateOf(null)},
        rememberSaveable(trip.tripUuid){mutableStateOf(emptyList())},remember(trip.tripUuid){mutableStateOf(null)},
        rememberSaveable(trip.tripUuid){mutableStateOf(emptyList())},rememberSaveable(trip.tripUuid){mutableStateOf(false)})
}

@Composable internal fun PlanUi.Sheets(){
    val ui=this
    stack.value.forEachIndexed{index,route->key(index,route){
        val page=route.substringBefore('|')
        val id=route.substringAfter('|')
        when(page){
            "travel-cloud"->TravelDesk(vm,t.bookId,t,close)
            "exchange"->ExchangeMenu()
            "product"->ProductEditor(id)
            "package"->PackageExport()
            "exchange-history"->ExchangeHistory(vm,t.bookId,t.tripUuid,close)
            "copy"->CopyTrip(vm,s,t,close=close)
            "review"->Review()
            "compare"->Compare()
            "report"->Report()
            "world"->World(s,vm,id,close)
            "album"->Album()
            "photo"->assets.find{it.id==id}?.let{PhotoEditor(it)}
            "late"->Late(id)
            "hotel"->p.orders.find{it.id==id}?.let{o->YSheet(o.title,close){
                YText(o.address)
                MapActions(vm,Endpoint(o.title,o.place,o.revision),trip=t)
                YLink(word("查看订单","予約を見る"),{show("order",o.id)})
            }}
            "checklist"->Checklist()
            "check"->CheckEditor(id)
            "templates"->Templates(id.toBoolean())
            "alerts"->AlertPage(id)
            "calendar"->CalendarPage(id)
            "usage"->UsagePage(close)
            "region"->SearchPage(vm,s,t,map.near,close,viewport=map.region)
            "search"->SearchPage(vm,s,t,map.near,close,poi=id.ifEmpty{null},initialRevision=map.nearRevision.takeIf{map.near!=null})
            "pin"->PinPage()
            "insert"->place(id)?.let{InsertPage(it,null,close)}
            "weather"->Weather()
            "transit"->TransitPage(id)
            "routes"->RoutePage(id)
            "add"->AddStop(id.ifEmpty{null})
            "node"->p.nodes.find{it.id==id}?.let{NodeSheet(it)}
            "edit"->StopEditor(p.nodes.find{it.id==id},id)
            "day"->DaySheet()
            "times"->Issues()
            "leg"->MoveSheet(id)
            "transfer"->Transfer(id)
            "costs"->Costs()
            "cost"->CostDetails(id)
            "expense"->CostEditor(id)
            "link"->MatchPayment(id)
            "share"->ShareEditor(id)
            "party"->PeopleReport()
            "cash"->TravelLedger(false,id)
            "map-cost"->TravelLedger(true,id)
            "bill"->Bill(id)
            "limits"->Limits()
            "fund"->ReserveTarget(id)
            "orders"->OrderList()
            "order"->p.orders.find{it.id==id}?.let{OrderSheet(it)}
            "book"->OrderForm(id)
            "tickets"->Wallet()
            "proof"->TicketForm(id)
            "ticket"->if(id.startsWith("asset:"))ShowTicket(Ticket(id,assets.find{it.id==id.removePrefix("asset:")}?.originalName.orEmpty(),"FILE",proofs=listOf(Proof(id.removePrefix("asset:"))))) else p.tickets.find{it.id==id}?.let{ShowTicket(it)}
            "offline"->Offline()
            "versions"->Versions(false)
            "alt"->Versions(true)
            "optimize"->Optimize(id=="rest")
            "files"->TripFileSheet(t,vm,close)
            "place"->{
                val source=id.substringBefore('/')
                val root=s.placeRoot(source)
                place(root)?.let{item->
                    val labels by remember(t.bookId,t.activityId){
                        vm.travel.places.tags(t.bookId,t.activityId)
                    }.collectAsStateWithLifecycle(emptyList())
                    CompositionLocalProvider(LocalTravelDay provides date){
                        PlaceDetail(s,vm,t,item,favorites.find{it.placeId==root},labels.filter{it.placeId==root},
                            modal=true,revision=id.substringAfter('/',"").takeUnless{it.isBlank() || it=="null"},close=close)
                    }
                }
            }
        }
    }}
    review.value?.let{r->
        val busy by vm.busy.collectAsStateWithLifecycle()
        YSheet(travelText(R.string.travel_confirm_changes),{review.value=null},danger=r.after.nodes.size<r.before.plan.nodes.size){
            Comparison(r.before.plan,r.after,optimizing=stack.value.lastOrNull()?.substringBefore('|')=="optimize")
            r.keptTerms.forEach{YText(word("保留现有付款条款 · ","現在の支払条件を維持 · ")+it)}
            if(r.favorites.isNotEmpty())YText(word("移回旅行收藏，保留到访记录","お気に入りに戻し、訪問記録を保持します"))
            SheetDock{YButton(travelText(R.string.travel_apply_plan),{
                vm.execute({
                    review.value=null;ui.clear()
                }){
                    require(vm.travel.applyPlan(r)){"行程已改变，请重新核对 / 旅程が変更されました。再確認してください"}
                }
            },Modifier.testTag("plan-apply"),primary=true,enabled=!busy)}
        }
    }
}

@Composable internal fun PlanUi.QuickLinks(){
    YLink(word("清单","リスト")+" ${prep.items.count{it.done}} / ${prep.items.size}",{show("checklist")},Modifier.testTag("trip-checklist"))
    FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)){
        YLink(travelText(R.string.travel_orders)+" "+p.orders.count{it.active},{show("orders")},Modifier.testTag("trip-orders"))
        YLink(travelText(R.string.travel_wallet)+" "+p.tickets.size,{show("tickets")},Modifier.testTag("trip-tickets"))
        YLink(travelText(R.string.travel_versions),{show("versions")},Modifier.testTag("plan-versions"))
    }
}
@Composable internal fun PlanUi.Shortcuts(){
    val ui=this
    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
        YLink(travelText(R.string.travel_weather),{show("weather")},Modifier.testTag("trip-weather"))
        YLink(travelText(R.string.travel_timetable),{show("transit")},Modifier.testTag("trip-transit"))
        YLink(travelText(R.string.travel_usage),{show("usage")},Modifier.testTag("trip-usage"))
    }
    val outside=p.nodes.filter{n->n.date.isNotEmpty() && n.date !in t.reviewedStart..t.reviewedEnd && !n.system}
    if(outside.isNotEmpty())YDisclosureOutside(outside)
    val times=p.times(date)
    val problems=times.issues.filter{it.warning}
    if(problems.isNotEmpty())YListRow(word("需要处理","要確認"),value=problems.size.toString(),note=problem(problems.first()),onClick={show("times")})
    YText(travelText(R.string.travel_plan_today),LocalYohaku.current.type.section)
    p.days.forEach{d->
        val stops=p.stops(d.date)
        YListRow(label(d.date),value=d.title,note=stops.take(3).joinToString(" → "){it.title},
            onClick={ui.select(d.date);ui.tab("plan")})
    }
}

@Composable internal fun PlanUi.AddRows(done:()->Unit) {
    listOf("add" to travelText(R.string.travel_add_stop),"TRANSPORT" to travelText(R.string.travel_add_transport),
        "STAY" to travelText(R.string.travel_add_stay),"MEAL" to travelText(R.string.travel_add_booking),
        "proof" to travelText(R.string.travel_add_ticket)).forEach{(key,label)->
        YListRow(label,Modifier.testTag("trip-add-$key"),onClick={done();if(key in listOf("add","proof"))show(key) else show("book",key)})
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
