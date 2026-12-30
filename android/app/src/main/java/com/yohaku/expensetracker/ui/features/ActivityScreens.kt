package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.R
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import com.yohaku.expensetracker.ui.features.travel.*
import com.yohaku.expensetracker.data.travel.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.budget.orderedActivityCategories
import com.yohaku.expensetracker.domain.category.resolveCategoryIcon
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import kotlin.math.abs

private fun BookSnapshot.activitySummary(a:ActivityEntity):ActivitySummary {
    val currency=Currency.valueOf(book.currency)
    return ActivitySummary(a.name,a.startDate,a.endDate,Money(currency,activitySpent(a.id)),a.budgetMinor?.let{Money(currency,it)},a.excludeMonthly,a.ended,a.deletedAt!=null)
}

@Composable internal fun ActivityScreen(s:BookSnapshot,activityId:String?,vm:AppViewModel,pages:SaveableStateHolder,reviews:MutableMap<String,FormReview>,foreground:Boolean,trips:List<Trip>,tab:String,select:(String)->Unit,onExpense:(String,String?)->Unit,onRecord:(EventEntity)->Unit) {
    val activity=activityId?.let{id->s.activities.find{it.id==id}}
    if(activityId!=null&&activity==null) {
        LaunchedEffect(s.book.id,activityId) {
            // The write can finish before the observed ledger graph emits its new activity.
            if(vm.repository.dao.activity(s.book.id,activityId)==null)vm.returnToRoute("life")
        }
        return
    }
    // Desktop and reminder intents can remove the whole page, even when an editor is open.
    // Retain just those pages, scoped to the book, with the original conflict-check snapshot.
    val page=s.book.id+"/life/"+activityId.orEmpty()
    pages.SaveableStateProvider(page) {
        val stack=rememberSaveable{mutableStateOf(listOf<String>())}
        val current=stack.value.lastOrNull()
        fun editing()=stack.value.lastOrNull()?.substringBefore(':') in setOf("create","edit","category","reserve","treat","treat-edit","friends")
        val ready=current!="create"||s.features?.activityMode==true
        val review=remember(current,ready){reviews[page]?:FormReview(s)}
        SideEffect{if(editing()&&ready)reviews[page]=review else reviews.remove(page)}
        DisposableEffect(page) {
            onDispose {
                // Creating an activity clears the stack and navigates before another composition.
                if(!editing()) {
                    pages.removeState(page)
                    reviews.remove(page)
                }
            }
        }
        if(activity==null) {
            ActivityList(s,vm,trips){stack.value=listOf("create")}
            if(current=="create"&&ready&&foreground)ActivityEditor(s,null,vm,{stack.value=emptyList()},review)
        }else ActivityDetail(s,activity,vm,foreground,stack,review,onExpense,onRecord,
            trips.find{it.activityId==activity.id},tab,select)
    }
}

@Composable private fun ActivityModeLines(s:BookSnapshot,vm:AppViewModel) {
    if(s.features?.activityMode!=true)YStatusLine(word("活动功能已关闭","シーン機能はオフです"),word("开启","オンにする"),{vm.execute{vm.repository.setActivityMode(s.book.id,true)}},Modifier.testTag("activity-mode-off"),"activity-mode-enable",Haptic.ToggleOn)
    s.features?.activeActivityId?.let{id->s.activities.find{it.id==id}}?.let{active->
        YStatusLine(word("默认记入 · ","既定の記録先 · ")+active.name,word("取消默认","設定を解除"),{vm.execute{vm.repository.setActivityMode(s.book.id,true)}},Modifier.testTag("activity-recording"),"activity-recording-exit",Haptic.ToggleOff)
    }
}

@Composable private fun ActivityList(s:BookSnapshot,vm:AppViewModel,trips:List<Trip>,onCreate:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val enabled=s.features?.activityMode==true
    var endedOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    var deletedOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    val all=s.availableActivities.sortedByDescending{it.startDate}
    val activeTrips=trips.filter{enabled&&it.enabled}.associateBy{it.activityId}
    val canFilter=all.any{it.id in activeTrips}&&all.any{it.id !in activeTrips}
    var tripsOnly by rememberSaveable(s.book.id,canFilter){mutableStateOf<Boolean?>(null)}
    val shown=all.filter{tripsOnly==null||(it.id in activeTrips)==tripsOnly}
    val running=shown.filterNot{it.ended}
    val pin by remember(s.book.id){vm.preferences.featuredActivity(s.book.id)}.collectAsStateWithLifecycle(null)
    var choosePin by rememberSaveable(s.book.id){mutableStateOf(false)}
    val candidates=all.filterNot{it.ended}
    val pinned=candidates.find{it.id==pin}
    fun feature(id:String?) {
        vm.execute(onSuccess={choosePin=false;tripsOnly=null}){vm.preferences.featureActivity(s.book.id,id)}
    }
    val pinLabel=word("置顶活动","シーンを固定")
    val ordinaryLabel=word("普通活动","通常のシーン")
    val tripLabel=word("旅行","旅行")
    val duplicateNames=all.groupingBy{it.name}.eachCount().filterValues{it>1}.keys
    val date=today.toString()
    val current=running.filter{date in it.startDate..it.endDate}
    val main=running.find{it.id==pin}
        ?:current.firstOrNull{it.id in activeTrips}?:current.firstOrNull()
        ?:running.filter{it.startDate>date}.minWithOrNull(compareBy<ActivityEntity>{it.startDate}.thenByDescending{it.id in activeTrips})
        ?:running.firstOrNull()
    val createLabel=if(enabled)word("创建活动","シーンを作成")else word("开启并创建活动","オンにしてシーンを作成")
    fun create() {
        if(busy)return
        if(enabled)onCreate() else vm.execute(onSuccess=onCreate){vm.repository.setActivityMode(s.book.id,true)}
    }
    YPageHeader(word("生活","暮らし")) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            if(enabled&&(candidates.size>1||pinned!=null))YIconAction("tack",pinLabel,{choosePin=true},Modifier.testTag("life-pin"),active=pinned!=null)
            if(all.isNotEmpty())YIconButton("add",createLabel,{create()},Modifier.testTag("activity-create"),enabled=!busy)
            if(enabled)YMenuButton(word("活动的更多操作","シーンのその他の操作"),buildList {
                if(canFilter){
                    add(YMenuItem(word("只看旅行","旅のみ表示"),"life-filter-trips"){tripsOnly=true})
                    add(YMenuItem(word("只看普通活动","通常のシーンのみ表示"),"life-filter-ordinary"){tripsOnly=false})
                }
                add(YMenuItem(word("关闭活动功能","シーン機能をオフにする"),"activity-mode-toggle"){
                    vm.haptic(Haptic.ToggleOff);vm.execute{vm.repository.setActivityMode(s.book.id,false)}
                })
            },Modifier.testTag("activity-list-more"))
        }
    }
    ActivityModeLines(s,vm)
    var cloudTrips by rememberSaveable{mutableStateOf(false)}
    var world by rememberSaveable{mutableStateOf(false)}
    if(choosePin)YSheet(pinLabel,{choosePin=false}) {
        YRadioRow(word("自动选择","自動で選択"),pinned==null,{feature(null)},Modifier.testTag("life-pin-auto"),enabled=!busy)
        candidates.forEach{a->
            val kind=if(a.id in activeTrips)tripLabel else ordinaryLabel
            YRadioRow(a.name,a.id==pin,{feature(a.id)},Modifier.testTag("life-pin-"+a.id),
                note=kind+" · "+a.startDate+" — "+a.endDate,enabled=!busy)
        }
    }
    if(cloudTrips)TravelDesk(vm,s.book.id,null,{cloudTrips=false})
    if(world&&enabled)World(s,vm){world=false}
    tripsOnly?.let{YConditionChip(if(it)tripLabel else ordinaryLabel,{tripsOnly=null},Modifier.testTag("life-filter-clear"))}

    fun open(a:ActivityEntity)=vm.navigate("life/"+a.id)
    fun ordinary(a:ActivityEntity):ActivitySummary {
        val summary=s.activitySummary(a)
        return if(a.name in duplicateNames)summary.copy(name=a.name+" · "+ordinaryLabel) else summary
    }
    val featuredTrip=main?.let{activeTrips[it.id]}
    if(all.isEmpty())YEmpty(word("还没有活动","シーンはまだありません"),{create()},createLabel,actionTag="activity-create")
    else if(main!=null){
        val tag=Modifier.testTag("activity-open-"+main.id)
        if(featuredTrip!=null)TripCover(main,featuredTrip,vm,tag){open(main)}
        else ActivityCard(ordinary(main),{open(main)},tag)
    }
    if(featuredTrip!=null)LifeTrip(s,vm,featuredTrip)
    LifeShortcuts(enabled,s.friends.count{it.active},
        friends={vm.navigate("friends")},library={vm.navigate("places/"+s.book.id)},
        world={world=true},cloud={cloudTrips=true})
    RetiredCalendarLinks(vm,s.book.id,trips)
    @Composable fun compact(a:ActivityEntity) {
        val trip=activeTrips[a.id]
        val tag=Modifier.testTag("activity-open-"+a.id)
        if(trip==null)ActivityRow(ordinary(a),{open(a)},tag)
        else YListRow(a.name,tag,value=tripStage(a,trip,vm),note=tripLabel+" · "+a.startDate+" — "+a.endDate,
            leading={YIcon("life",Modifier.size(22.dp),LocalYohaku.current.accent)},onClick={open(a)})
    }
    running.filter{it!=main}.let{others->if(others.isNotEmpty())YList{others.forEach{compact(it)}}}
    val ended=shown.filter{it.ended}
    if(ended.isNotEmpty())YDisclosure(word("已结束","終了したシーン")+"  "+ended.size,endedOpen,{endedOpen=!endedOpen},toggleTag="activity-ended") {
        ended.forEach{compact(it)}
    }
    val deleted=s.activities.filter{it.deletedAt!=null}.sortedByDescending{it.deletedAt}
    if(deleted.isNotEmpty())YDisclosure(word("已删除的活动","削除したシーン")+"  "+deleted.size,deletedOpen,{deletedOpen=!deletedOpen},toggleTag="activity-deleted") {
        YList {
            deleted.forEach{a->YListRow(a.name,Modifier.testTag("deleted-activity-${a.id}"),dim=true,arrow=false,onClick={open(a)},trailing={
                YLink(word("恢复","復元"),{if(!busy)vm.execute{vm.repository.restoreActivity(s.book.id,a.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-activity-${a.id}"))
            })}
        }
    }
}

@Composable private fun ActivityDetail(s:BookSnapshot,activity:ActivityEntity,vm:AppViewModel,foreground:Boolean,dialogStack:MutableState<List<String>>,review:FormReview,onExpense:(String,String?)->Unit,onRecord:(EventEntity)->Unit,
    trip:Trip?,tab:String,select:(String)->Unit) {
    val t=LocalYohaku.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val requestedFriend by vm.openActivityFriend.collectAsStateWithLifecycle()
    // Covering a sheet suspends its draft and scroll position. Popping it discards both.
    val dialogs=rememberSaveableStateHolder()
    var stack by dialogStack
    val current=stack.lastOrNull()
    fun open(target:String) {
        if(stack.lastOrNull()==current&&target!=current)stack=stack+target
    }
    val close:()->Unit={
        if(current!=null&&stack.lastOrNull()==current) {
            dialogs.removeState(current)
            stack=stack.dropLast(1)
        }
    }
    var treatsOpen by rememberSaveable{mutableStateOf(false)}
    var reservesOpen by rememberSaveable{mutableStateOf(false)}
    LaunchedEffect(requestedFriend){requestedFriend?.takeIf{it.first==activity.id}?.let{if(stack.isEmpty())stack=listOf("friend:"+it.second);vm.openActivityFriend.value=null}}
    val currency=Currency.valueOf(s.book.currency)
    fun money(amount:Long)=Money(currency,amount).display()
    val deleted=activity.deletedAt!=null
    val enabled=s.features?.activityMode==true&&!deleted
    val recording=s.features?.activeActivityId==activity.id
    val traveling=enabled && trip?.enabled==true
    val planner=LocalPlan.current
    val overview=traveling && tab=="overview"
    YPageHeader(activity.name) {
        if(deleted)YLink(word("恢复","復元"),{if(!busy)vm.execute{vm.repository.restoreActivity(s.book.id,activity.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-activity-${activity.id}"))
        else YMenuButton(word("${activity.name}的更多操作","${activity.name}のその他の操作"),buildList {
            if(enabled)add(YMenuItem(word("编辑","編集"),"activity-edit"){open("edit")})
            if(enabled&&!activity.ended)add(if(recording)YMenuItem(word("取消默认记入","既定の記録先を解除"),"activity-record-stop"){vm.haptic(Haptic.ToggleOff);vm.execute{vm.repository.setActivityMode(s.book.id,true)}}
                else YMenuItem(word("设为默认记入活动","既定の記録先に設定"),"activity-record-here"){vm.haptic(Haptic.ToggleOn);vm.execute{vm.repository.setActivityMode(s.book.id,true,activity.id)}})
            if(enabled)add(YMenuItem(when(trip?.enabled){
                true->travelText(R.string.travel_settings)
                false->travelText(R.string.travel_reopen)
                null->travelText(R.string.travel_enable)
            },"trip-settings"){open("travel")})
            if(traveling && planner!=null)add(YMenuItem(travelText(R.string.travel_versions),"trip-versions"){planner.show("versions")})
            if(traveling&&planner!=null)add(YMenuItem(word("复制旅行","旅をコピー"),"trip-copy"){planner.show("copy")})
            if(enabled&&trip?.enabled==false)add(YMenuItem(travelText(R.string.travel_cloud),"trip-cloud"){open("closed-cloud")})
            if(traveling&&planner!=null)add(YMenuItem(travelText(R.string.travel_cloud),"trip-cloud"){planner.show("travel-cloud")})
            if(traveling&&planner!=null)add(YMenuItem(travelText(R.string.travel_exchange),"trip-exchange"){planner.show("exchange")})
            if(traveling)add(YMenuItem(travelText(R.string.travel_import),"trip-import"){open("files")})
            if(traveling)add(YMenuItem(travelText(R.string.travel_close),"trip-close"){open("close-trip")})
            if(enabled&&trip!=null)add(YMenuItem(travelText(R.string.travel_purge),"trip-purge",danger=true){open("purge-trip")})
            if(enabled&&!activity.ended)add(YMenuItem(word("结束活动","シーンを終了"),"activity-end",danger=true){open("end")})
            add(YMenuItem(word("删除活动","シーンを削除"),"activity-delete-preview",danger=true){open("delete")})
        },Modifier.testTag("activity-more"),sectionStarts=if(traveling)mapOf(
            "activity-edit" to word("活动与行程","シーンと旅程"),
            "trip-cloud" to word("资料与分享","資料と共有"),
            "trip-close" to word("关闭与清理","終了と削除")
        ) else emptyMap())
    }
    if(overview)TripOverview(s,activity,trip!!,vm,{open("travel")},{select("fees")},{open("end")})
    else {
    if(traveling)planner?.MoneyBoard()
    if(deleted)YText(word("已删除 · 消费已归入日常","削除済み・支出は日常に計上"),t.type.label,color=t.warm) else ActivityModeLines(s,vm)
    if(!traveling)ActivityCover(s.activitySummary(activity),if(enabled)({open("edit")}) else null)
    }
    val members=s.participants.filter{it.activityId==activity.id}.map{it.friendId}
    if(enabled&&!overview)YActionRow {
        YButton(if(activity.ended)word("补记一笔","あとから記録") else word("记入本活动","このシーンに記録"),{onExpense(activity.id,null)},Modifier.testTag("activity-record"),primary=true,enabled=enabled)
        if(members.isNotEmpty()||traveling&&(planner?.available?.size?:0)>1)YButton(word("朋友付的","友達が支払い"),{if(traveling)planner?.show("share")else open("treat")},Modifier.testTag("activity-other-paid"),enabled=enabled)
    }

    if(traveling&&planner!=null&&!overview){
        planner.MoneyActions()
        if(members.isNotEmpty())YLink(word("原互请记账","ごちそうを記録"),{open("treat")})
    }
    val expenses=s.activityExpenses(activity.id)
    val treats=s.liveTreats(activity.id).filter{it.eventId==null}
    val days=(expenses.map{it.date to it}+treats.map{it.date to it}).sortedByDescending{it.first}
    val count=word("${days.size} 笔","${days.size} 件")
    val previewCount=3
    if(!overview)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(word("消费","支出"),t.type.section,Modifier.semantics{heading()})
        YText(count,t.type.label,Modifier.weight(1f),color=t.muted)
        if(days.size==1)YText(days.single().first.replace('-','.'),t.type.label,number=true,color=if(t.id=="journal")t.accent else t.muted)
        if(days.size>previewCount)YLink(word("查看全部","すべて見る"),{open("records")},Modifier.testTag("activity-records-all"),arrow=true)
    }
    @Composable fun records(all:Boolean) {
        val visible=if(all)days else days.take(previewCount)
        Column(Modifier.fillMaxWidth().testTag(if(all)"activity-all-records" else "activity-records"),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)) {
            visible.groupBy{it.first}.forEach{(day,rows)->
                val complete=visible.size==days.size||day!=days[visible.size].first
                val own=rows.mapNotNull{it.second as? EventEntity}
                if(days.size!=1)Row(Modifier.fillMaxWidth().padding(top=if(day==visible.first().first||t.id=="objects")3.dp else 16.dp,bottom=3.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                    YText(day.replace('-','.'),t.type.label,number=true,color=if(t.id=="journal")t.accent else t.muted)
                    if(complete&&own.size>1)YText(word("我支出 ","自分の支出 ")+money(own.sumOf{s.netExpense(it)}),t.type.label,number=true)
                }
                rows.forEach{(_,row)->
                    if(row is EventEntity)EventRow(s,row,{onRecord(row)},showDate=false,last=row===rows.last().second,activityExpense=true)
                    else (row as TreatEntity).let{TreatRow(s,it){open("treat-detail:"+it.id)}}
                }
            }
        }
    }
    if(!overview)if(days.isEmpty())YEmpty(word("还没有消费","支出はまだありません"),inline=true) else records(false)
    val removedTreats=s.treats.filter{it.activityId==activity.id&&it.eventId==null&&it.deletedAt!=null}.sortedByDescending{it.deletedAt}
    if(!overview&&removedTreats.isNotEmpty()&&!deleted)YDisclosure(word("已删除的互请","削除したごちそう")+"  "+removedTreats.size,treatsOpen,{treatsOpen=!treatsOpen},toggleTag="activity-removed-treats") {
        YList {
            removedTreats.forEach{treat->YListRow(s.treatDisplayName(treat).ifBlank{word("未命名","名前なし")},dim=true,value=Money(Currency.valueOf(treat.currency),treat.amountMinor).display(),note=treat.date+" · "+s.payerLabel(treat),trailing=if(enabled)({
                YLink(word("恢复","復元"),{if(!busy)vm.execute{vm.repository.restoreOtherTreat(s.book.id,treat.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-treat-${treat.id}"))
            }) else null)}
        }
    }

    val balances=s.friendBalances(activity.id)
    if(!overview)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(t.id=="magazine")9.dp else 6.dp)) {
        if(!deleted) {
            fun categorySpent(id:String)=if(traveling&&planner!=null)planner.categorySpent(id)else s.activitySpent(activity.id,id)
            val budgets=s.activityBudgets.filter{it.activityId==activity.id}.associateBy{it.categoryId}
            val categories=orderedActivityCategories(s.categories).filter{it.id in budgets}
            if(categories.isNotEmpty()||enabled) {
                ActivityGroup(1,word("分类预算","カテゴリ予算"),"activity-category-detail-add",if(enabled)({open("category")})else null,info=categoryBudgetInfo())
                if(categories.isNotEmpty())BudgetLimitList(categories,categories.map{money(abs(budgets.getValue(it.id).amountMinor-categorySpent(it.id)))}) {category,modifier->
                    val limit=budgets.getValue(category.id).amountMinor
                    val spent=categorySpent(category.id)
                    BudgetLimitRow(category.id,category.name,resolveCategoryIcon(category.id,s.categories),category.parentId!=null,spent,limit,money(spent),money(limit),money(abs(limit-spent)),
                        if(enabled)({open("category:"+category.id)}) else null,modifier)
                }
            }
        }

        if(balances.isNotEmpty()||enabled) {
            ActivityGroup(2,word("朋友往来","友達とのやり取り"),"activity-add-friend",if(enabled)({open("friends")})else null,info=word("只算这个活动里谁替谁付了多少，不是必须还的欠款。朋友付的钱不算你的消费，也不动你的账户。","このシーンの中で誰がどれだけ負担したかだけを数え、返すべき借金ではありません。友達が払った分はあなたの支出にも口座にも影響しません。"))
            balances.forEach{b->
                val member=b.friend.id in members
                FriendBalanceCard(b.friend.name,currency,b.iGive,b.theyGive,b.hasHistory,if(member||deleted)"" else word("已移出","退出済み"),if(member&&enabled)({
                    YMenuButton(word("${b.friend.name}的更多操作","${b.friend.name}のその他の操作"),listOf(YMenuItem(word("移出活动","シーンから外す"),"participant-remove-${b.friend.id}",danger=true){open("leave:"+b.friend.id)}),Modifier.testTag("participant-more-${b.friend.id}"))
                }) else null){open("friend:"+b.friend.id)}
            }
        }

        val reserves=s.reserves.filter{it.activityId==activity.id}
        val canReserve=enabled&&!activity.ended
        if(!deleted&&(reserves.isNotEmpty()||canReserve)) {
            val (held,spentUp)=reserves.partition{s.reserveRemaining(it)>0}
            ActivityGroup(3,word("资金预留","資金の確保"),"activity-add-reserve",if(canReserve)({open("reserve:"+activity.id)})else null,
                info=word("预留不改变账户余额，用掉或释放后会重新计算可用资金。","確保は口座残高に影響しません。使用・解放後に使える資金を再計算します。"))
            if(held.isNotEmpty())YList {
                held.forEach{r->
                    val account=s.reserveAccountRemaining(r)?.let{" · "+s.accounts.find{a->a.id==r.accountId}?.name.orEmpty()+if(it.currency==currency)"" else " "+it.display()}.orEmpty()
                    YListRow(r.name,Modifier.testTag("reserve-${r.id}"),value=money(s.reserveRemaining(r)),note=r.date+account,openLabel=word("调整","調整"),onClick=if(canReserve)({open("reserve:edit:"+r.id)}) else null,trailing=if(canReserve)({
                        YLink(word("释放","解放"),{open("reserve:release:"+r.id)},Modifier.testTag("reserve-release-${r.id}"))
                    })else null)
                }
            }
            if(spentUp.isNotEmpty())YDisclosure(word("已用完或已释放","使用・解放済み")+"  "+spentUp.size,reservesOpen,{reservesOpen=!reservesOpen},toggleTag="activity-used-reserves") {
                YList{spentUp.forEach{r->YListRow(r.name,value=money(r.amountMinor),note=r.date,dim=true,openLabel=word("调整","調整"),onClick=if(canReserve&&r.active)({open("reserve:edit:"+r.id)}) else null)}}
            }
        }
    }

    val sheet=current?:return
    if(!foreground)return
    val id=sheet.substringAfter(':',"")
    val action=sheet.substringBefore(':')
    val pair=balances.find{it.friend.id==id}
    val treat=treats.find{it.id==id}
    if((action=="friend"&&pair==null)||(action in listOf("treat-edit","treat-detail")&&treat==null)||
        (!enabled&&action !in listOf("records","friend","treat-detail","delete"))) {
        LaunchedEffect(sheet){close()}
        return
    }
    dialogs.SaveableStateProvider(sheet) {
        when(action) {
            "records"->YSheet(word("全部消费","すべての支出")+" · "+count,close){records(true)}
            "closed-cloud"->TravelDesk(vm,s.book.id,trip,close)
            "files"->if(traveling)TripFileSheet(trip!!,vm,close)
            "travel"->TripDialog(s,activity,vm,TripAction.SAVE,close)
            "close-trip"->TripDialog(s,activity,vm,TripAction.CLOSE,close)
            "purge-trip"->TripDialog(s,activity,vm,TripAction.PURGE,close)
            "edit"->ActivityEditor(s,activity,vm,close,review,trip=trip)
            "category"->ActivityEditor(s,activity,vm,close,review,categoryOnly=true,initialCategory=id.ifEmpty{null})
            "end"->ActivityEndSheet(s,activity,vm,close)
            "delete"->ActivityDeletionSheet(activity,vm,close){stack=emptyList();vm.returnToRoute("life")}
            "reserve"->ReserveEditor(s,id,vm,close,review)
            "friends"->AddFriendsSheet(s,activity,vm,close)
            "leave"->s.friends.find{it.id==id}?.let{LeaveActivitySheet(s,activity,it,vm,close)}
            "treat"->OtherTreatEditor(s,activity,null,vm,id.ifEmpty{null},close,review)
            "treat-edit"->if(traveling&&planner!=null)planner.ShareEditor("T:"+id,close) else OtherTreatEditor(s,activity,id,vm,null,close,review)
            "treat-detail"->TreatDetailSheet(s,treat!!,enabled,vm,{open("treat-edit:$id")},close)
            "friend"->FriendTreatSheet(s,activity,pair!!,enabled,close,{onExpense(activity.id,id)},{open("treat:$id")}){item->
                val original=item.eventId?.let{s.eventById[it]}
                if(original!=null)onRecord(original) else open("treat-detail:"+item.id)
            }
        }
    }
}

@Composable private fun ActivityGroup(index:Int,title:String,tag:String,onAdd:(()->Unit)?,info:String?=null) {
    val t=LocalYohaku.current
    val objects=t.id=="objects"
    val journal=t.id=="journal"
    val frame=when {
        objects->Modifier.background(Color(0xfffff9eb),RoundedCornerShape(14.dp)).padding(horizontal=14.dp)
        journal->Modifier.background(Color(0xfffffbef)).padding(horizontal=10.dp)
        else->Modifier
    }
    Row(Modifier.fillMaxWidth().then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        val label=when(index) {
            1->word("添加分类预算","カテゴリ予算を追加")
            2->word("添加朋友","友達を追加")
            else->word("预留资金","資金を確保")
        }
        Row(Modifier.weight(1f).then(if(onAdd!=null)Modifier.testTag(tag).clickable(role=Role.Button,onClickLabel=label,onClick=onAdd)else Modifier).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            when {
                objects->Box(Modifier.size(30.dp).background(listOf(Color(0xffdfe6cb),Color(0xfffae1c5),Color(0xffdce7ea))[index-1],RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center){YIcon(listOf("chart","people","wallet")[index-1],Modifier.size(18.dp),t.ink)}
                journal->YText("✳",19,color=t.warm)
                else->YText("0$index",14,number=true,color=t.accent)
            }
            YText(title,if(journal)18 else 16,Modifier.weight(1f))
            if(onAdd!=null)YIcon("add",Modifier.size(19.dp),t.accent)
        }
        info?.let{YInfo(title,it,Modifier.padding(start=12.dp))}
    }
}

internal fun BookSnapshot.treatPayer(treat:TreatEntity)=friends.find{it.id==treat.payerFriendId}?.name.orEmpty()
@Composable private fun BookSnapshot.payerLabel(treat:TreatEntity)=treatPayer(treat).let{word("${it}付","${it}の支払")}

/** A purchase someone else paid for, in line with the activity's own purchases but never counted in them. */
@Composable private fun TreatRow(s:BookSnapshot,treat:TreatEntity,onClick:()->Unit) {
    val mine=s.netParts(s.source(treat)).find{it.party=="ME"}?.base?:0L
    val t=LocalYohaku.current
    YListRow(s.payerLabel(treat)+" · "+s.treatDisplayName(treat).ifBlank{word("未命名","名前なし")},
        Modifier.testTag("activity-treat-${treat.id}"),value=Money(Currency.valueOf(s.book.currency),mine).display(),
        valueColor=t.accent,arrow=false,onClick=onClick,below={YText(word("我的份额","自分の分"),t.type.label,color=if(t.id=="journal")t.ink else t.muted)})
}

@Composable private fun FriendTreatSheet(s:BookSnapshot,a:ActivityEntity,pair:FriendBalance,enabled:Boolean,onClose:()->Unit,onMine:()->Unit,onTheirs:()->Unit,onTreat:(TreatEntity)->Unit) {
    val currency=Currency.valueOf(s.book.currency)
    fun money(amount:Long)=Money(currency,amount).display()
    val friendId=pair.friend.id
    YSheet(pair.friend.name+" · "+a.name,onClose) {
        if(pair.hasHistory) {
            if(pair.difference==0L)YStatusTag(word("已平衡","差額なし"))
            else YLead(if(pair.difference>0)word("你多替对方承担","あなたが多く負担") else word("对方多替你承担","相手が多く負担"),money(abs(pair.difference)))
            RecordFacts(listOf(word("你替对方承担","あなたが相手の分を負担") to money(pair.iGive),word("对方替你承担","相手があなたの分を負担") to money(pair.theyGive)))
        }else YText(word("还没有往来","やり取りはまだありません"),LocalYohaku.current.type.body,color=LocalYohaku.current.muted)
        if(enabled&&s.participants.any{it.activityId==a.id&&it.friendId==friendId}) {
            @Composable fun buttons(first:Modifier,second:Modifier) {
                YButton(if(a.ended)word("补记我付的","自分の支払を追加") else word("我请客","ごちそうした"),onMine,first,primary=true)
                YButton(if(a.ended)word("补记对方付的","相手の支払を追加") else word("别人请我","ごちそうになった"),onTheirs,second)
            }
            val config=LocalConfiguration.current
            if(config.screenWidthDp<=360&&config.fontScale>1.2f)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){buttons(Modifier.fillMaxWidth(),Modifier.fillMaxWidth())}
            else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                val half=Modifier.weight(1f).fillMaxHeight()
                buttons(half,half)
            }
        }
        if(pair.hasHistory) {
            ThemeSection(word("明细","明細"))
            YList {
                s.friendHistory(a.id).getValue(friendId).sortedByDescending{it.source.date}.forEach{(payment,treat,portion)->
                    PairHistoryRow(payment.date,treat?.let{s.treatDisplayName(it)}?:payment.title,payment.payer=="ME",
                        Money(Currency.valueOf(payment.currency),payment.amount).display(),money(portion),
                        if(treat!=null)Modifier.testTag("pair-treat-${treat.id}")else Modifier,
                        onOpen=if(treat!=null)({onTreat(treat)})else null)
                }
            }
        }
    }
}
