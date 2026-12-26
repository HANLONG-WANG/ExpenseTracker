package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
    return ActivitySummary(a.name,a.startDate,a.endDate,Money(currency,activitySpent(a.id)),a.budgetMinor?.let{Money(currency,it)},a.excludeMonthly,a.ended)
}

@Composable internal fun ActivityScreen(s:BookSnapshot,activityId:String?,vm:AppViewModel,onExpense:(String,String?)->Unit,onRecord:(EventEntity)->Unit) {
    val activity=activityId?.let{id->s.activities.find{it.id==id}}
    if(activityId!=null&&activity==null) {
        LaunchedEffect(activityId){vm.returnToRoute("life")}
        return
    }
    if(activity==null)ActivityList(s,vm)
    else key(activity.id){ActivityDetail(s,activity,vm,onExpense,onRecord)}
}

@Composable private fun ActivityModeLines(s:BookSnapshot,vm:AppViewModel) {
    if(s.features?.activityMode!=true)YStatusLine(word("活动功能已关闭","シーン機能はオフです"),word("开启","オンにする"),{vm.execute{vm.repository.setActivityMode(s.book.id,true)}},Modifier.testTag("activity-mode-off"),"activity-mode-enable",Haptic.ToggleOn)
    s.features?.activeActivityId?.let{id->s.activities.find{it.id==id}}?.let{active->
        YStatusLine(word("新支出记入：","新しい支出の記録先：")+active.name,word("退出","終了"),{vm.execute{vm.repository.setActivityMode(s.book.id,true)}},Modifier.testTag("activity-recording"),"activity-recording-exit",Haptic.ToggleOff)
    }
}

@Composable private fun ActivityList(s:BookSnapshot,vm:AppViewModel) {
    val today by vm.today.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val enabled=s.features?.activityMode==true
    var creating by rememberSaveable(s.book.id){mutableStateOf(false)}
    var endedOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    var deletedOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    val shown=s.availableActivities.sortedByDescending{it.startDate}
    val createLabel=if(enabled)word("创建活动","シーンを作成")else word("开启并创建活动","オンにしてシーンを作成")
    fun create() {
        if(busy)return
        if(enabled)creating=true else vm.execute(onSuccess={creating=true}){vm.repository.setActivityMode(s.book.id,true)}
    }
    YPageHeader(word("生活","暮らし")) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            if(shown.isNotEmpty())YIconButton("add",createLabel,{create()},Modifier.testTag("activity-create"),enabled=!busy)
            if(enabled)YMenuButton(word("活动的更多操作","シーンのその他の操作"),listOf(YMenuItem(word("关闭活动功能","シーン機能をオフにする"),"activity-mode-toggle"){
                vm.haptic(Haptic.ToggleOff);vm.execute{vm.repository.setActivityMode(s.book.id,false)}
            }),Modifier.testTag("activity-list-more"))
        }
    }
    ActivityModeLines(s,vm)
    val running=shown.filter{!it.ended}
    val main=running.firstOrNull{today.toString() in it.startDate..it.endDate}?:running.firstOrNull()?:shown.firstOrNull()
    if(main==null)YEmpty(word("还没有活动","シーンはまだありません"),{create()},createLabel,actionTag="activity-create")
    else ActivityCard(s.activitySummary(main),{vm.navigate("life/"+main.id)},Modifier.testTag("activity-open-${main.id}"))
    fun open(a:ActivityEntity)=vm.navigate("life/"+a.id)
    running.filter{it!=main}.let{others->if(others.isNotEmpty())YList{others.forEach{ActivityRow(s.activitySummary(it),{open(it)},Modifier.testTag("activity-open-${it.id}"))}}}
    val ended=shown.filter{it.ended&&it!=main}
    if(ended.isNotEmpty())YDisclosure(word("已结束","終了したシーン"),endedOpen,{endedOpen=!endedOpen},summary=ended.size.toString(),toggleTag="activity-ended") {
        ended.forEach{ActivityRow(s.activitySummary(it),{open(it)},Modifier.testTag("activity-open-${it.id}"))}
    }
    val deleted=s.activities.filter{it.deletedAt!=null}.sortedByDescending{it.deletedAt}
    if(deleted.isNotEmpty())YDisclosure(word("已删除的活动","削除したシーン"),deletedOpen,{deletedOpen=!deletedOpen},summary=deleted.size.toString(),toggleTag="activity-deleted") {
        YList {
            deleted.forEach{a->YListRow(a.name,Modifier.testTag("deleted-activity-${a.id}"),dim=true,arrow=false,onClick={open(a)},trailing={
                YLink(word("恢复","復元"),{if(!busy)vm.execute{vm.repository.restoreActivity(s.book.id,a.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-activity-${a.id}"))
            })}
        }
    }
    YList(Modifier.padding(top=14.dp)) {
        val count=s.friends.count{it.active}
        YListRow(word("朋友","友達"),Modifier.testTag("life-friends"),value=if(count==0)"" else word("$count 人","$count 人"),onClick={vm.navigate("friends")})
    }
    // Wait for the enabled snapshot so opening the editor does not itself trigger a save conflict.
    if(creating&&enabled)ActivityEditor(s,null,vm,{creating=false})
}

@Composable private fun ActivityDetail(s:BookSnapshot,activity:ActivityEntity,vm:AppViewModel,onExpense:(String,String?)->Unit,onRecord:(EventEntity)->Unit) {
    val t=LocalYohaku.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val requestedFriend by vm.openActivityFriend.collectAsStateWithLifecycle()
    // What is open on top of the page: an action name, or "action:id".
    var sheet by rememberSaveable{mutableStateOf<String?>(null)}
    var allRecords by rememberSaveable{mutableStateOf(false)}
    var treatsOpen by rememberSaveable{mutableStateOf(false)}
    var reservesOpen by rememberSaveable{mutableStateOf(false)}
    LaunchedEffect(requestedFriend){requestedFriend?.takeIf{it.first==activity.id}?.let{sheet="friend:"+it.second;vm.openActivityFriend.value=null}}
    val currency=Currency.valueOf(s.book.currency)
    fun money(amount:Long)=Money(currency,amount).display()
    val deleted=activity.deletedAt!=null
    val enabled=s.features?.activityMode==true&&!deleted
    val recording=s.features?.activeActivityId==activity.id
    YPageHeader(activity.name) {
        if(deleted)YLink(word("恢复","復元"),{if(!busy)vm.execute{vm.repository.restoreActivity(s.book.id,activity.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-activity-${activity.id}"))
        else YMenuButton(word("${activity.name}的更多操作","${activity.name}のその他の操作"),buildList {
            if(enabled)add(YMenuItem(word("编辑","編集"),"activity-edit"){sheet="edit"})
            if(enabled&&!activity.ended)add(if(recording)YMenuItem(word("不再默认记入这里","ここへの自動記録をやめる"),"activity-record-stop"){vm.haptic(Haptic.ToggleOff);vm.execute{vm.repository.setActivityMode(s.book.id,true)}}
                else YMenuItem(word("新支出默认记入这里","新しい支出をここに記録"),"activity-record-here"){vm.haptic(Haptic.ToggleOn);vm.execute{vm.repository.setActivityMode(s.book.id,true,activity.id)}})
            if(enabled&&!activity.ended)add(YMenuItem(word("结束活动","シーンを終了"),"activity-end",danger=true){sheet="end"})
            add(YMenuItem(word("删除活动","シーンを削除"),"activity-delete-preview",danger=true){sheet="delete"})
        },Modifier.testTag("activity-more"))
    }
    if(deleted)YText(word("已删除 · 消费已归入日常","削除済み・支出は日常に計上"),t.type.label,color=t.warm) else ActivityModeLines(s,vm)
    ActivityCover(s.activitySummary(activity),if(enabled)({sheet="edit"}) else null)
    val members=s.participants.filter{it.activityId==activity.id}.map{it.friendId}
    if(!deleted)YActionRow {
        YButton(if(activity.ended)word("补记一笔","あとから記録") else word("记一笔","記録する"),{onExpense(activity.id,null)},Modifier.testTag("activity-record"),primary=true,enabled=enabled)
        if(members.isNotEmpty())YButton(word("朋友付的","友達が支払い"),{sheet="treat"},Modifier.testTag("activity-other-paid"),enabled=enabled)
    }

    val expenses=s.activityExpenses(activity.id)
    val treats=s.liveTreats(activity.id).filter{it.eventId==null}
    val days=(expenses.map{it.date to (it as Any)}+treats.map{it.date to (it as Any)}).sortedByDescending{it.first}
    ThemeSection(word("消费","支出"))
    if(days.isEmpty())YEmpty(word("还没有消费","支出はまだありません"),inline=true)
    else Column(Modifier.fillMaxWidth().testTag("activity-records"),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)) {
        (if(allRecords)days else days.take(10)).groupBy{it.first}.forEach{(day,rows)->
            LedgerDayHeader(day,Money(currency,expenses.filter{it.date==day}.sumOf{s.netExpense(it)}))
            rows.forEach{(_,row)->
                if(row is EventEntity)EventRow(s,row,{onRecord(row)},showDate=false,last=row===rows.last().second)
                else (row as TreatEntity).let{TreatRow(s,it){sheet="treat-detail:"+it.id}}
            }
        }
        if(days.size>10)YLink(if(allRecords)word("收起","閉じる") else word("全部 ${days.size} 笔","全${days.size}件"),{allRecords=!allRecords},Modifier.testTag("activity-records-all"))
    }
    val removedTreats=s.treats.filter{it.activityId==activity.id&&it.eventId==null&&it.deletedAt!=null}.sortedByDescending{it.deletedAt}
    if(removedTreats.isNotEmpty()&&!deleted)YDisclosure(word("已删除的互请","削除したごちそう"),treatsOpen,{treatsOpen=!treatsOpen},summary=removedTreats.size.toString(),toggleTag="activity-removed-treats") {
        YList {
            removedTreats.forEach{treat->YListRow(s.treatDisplayName(treat).ifBlank{word("未命名","名前なし")},dim=true,value=Money(Currency.valueOf(treat.currency),treat.amountMinor).display(),note=treat.date+" · "+s.payerLabel(treat),trailing=if(enabled)({
                YLink(word("恢复","復元"),{if(!busy)vm.execute{vm.repository.restoreOtherTreat(s.book.id,treat.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-treat-${treat.id}"))
            }) else null)}
        }
    }

    if(!deleted) {
        val budgets=s.activityBudgets.filter{it.activityId==activity.id}.associateBy{it.categoryId}
        val categories=orderedActivityCategories(s.categories).filter{it.id in budgets}
        if(categories.isNotEmpty()||enabled) {
            ThemeSection(word("分类预算","カテゴリ予算"))
            if(categories.isNotEmpty())BudgetLimitList(categories,categories.map{money(abs(budgets.getValue(it.id).amountMinor-s.activitySpent(activity.id,it.id)))}) {category,modifier->
                val limit=budgets.getValue(category.id).amountMinor
                val spent=s.activitySpent(activity.id,category.id)
                BudgetLimitRow(category.id,category.name,resolveCategoryIcon(category.id,s.categories),category.parentId!=null,spent,limit,money(spent),money(limit),money(abs(limit-spent)),
                    if(enabled)({sheet="category:"+category.id}) else null,modifier)
            }
            if(enabled)ActivityCategoryAddButton(false,{sheet="category"},Modifier.testTag("activity-category-detail-add"))
        }
    }

    val balances=s.friendBalances(activity.id)
    if(balances.isNotEmpty()||enabled) {
        ThemeSection(word("朋友往来","友達とのやり取り"),info=word("只算这个活动里谁替谁付了多少，不是必须还的欠款。朋友付的钱不算你的消费，也不动你的账户。","このシーンの中で誰がどれだけ負担したかだけを数え、返すべき借金ではありません。友達が払った分はあなたの支出にも口座にも影響しません。"))
        balances.forEach{b->
            val member=b.friend.id in members
            FriendBalanceCard(b.friend.name,currency,b.iGive,b.theyGive,if(member||deleted)"" else word("已移出","退出済み"),if(member&&enabled)({
                YMenuButton(word("${b.friend.name}的更多操作","${b.friend.name}のその他の操作"),listOf(YMenuItem(word("移出活动","シーンから外す"),"participant-remove-${b.friend.id}",danger=true){sheet="leave:"+b.friend.id}),Modifier.testTag("participant-more-${b.friend.id}"))
            }) else null){sheet="friend:"+b.friend.id}
        }
        if(enabled)YButton(word("＋ 添加朋友","＋ 友達を追加"),{sheet="friends"},Modifier.testTag("activity-add-friend"))
    }

    val reserves=s.reserves.filter{it.activityId==activity.id}
    val canReserve=enabled&&!activity.ended
    if(!deleted&&(reserves.isNotEmpty()||canReserve)) {
        val (held,spentUp)=reserves.partition{s.reserveRemaining(it)>0}
        if(reserves.isNotEmpty())ThemeSection(word("已留的钱","確保した資金"),info=word("预留只是先从预算里划出来，账户余额不变。用掉或释放后会重新计算。","確保は予算から取り分けるだけで、口座残高は変わりません。使うか解放すると再計算されます。"))
        if(held.isNotEmpty())YList {
            held.forEach{r->
                val account=s.reserveAccountRemaining(r)?.let{" · "+s.accounts.find{a->a.id==r.accountId}?.name.orEmpty()+if(it.currency==currency)"" else " "+it.display()}.orEmpty()
                YListRow(r.name,Modifier.testTag("reserve-${r.id}"),value=money(s.reserveRemaining(r)),note=r.date+account,openLabel=word("调整","調整"),arrow=false,onClick=if(canReserve)({sheet="reserve:edit:"+r.id}) else null,trailing={
                    YLink(word("释放","解放"),{sheet="reserve:release:"+r.id},Modifier.testTag("reserve-release-${r.id}"))
                })
            }
        }
        if(spentUp.isNotEmpty())YDisclosure(word("已用完或已释放","使用・解放済み"),reservesOpen,{reservesOpen=!reservesOpen},summary=spentUp.size.toString(),toggleTag="activity-used-reserves") {
            YList{spentUp.forEach{r->YListRow(r.name,value=money(r.amountMinor),note=r.date,dim=true,openLabel=word("调整","調整"),onClick=if(canReserve&&r.active)({sheet="reserve:edit:"+r.id}) else null)}}
        }
        if(canReserve)YButton(word("＋ 预留资金","＋ 資金を確保"),{sheet="reserve:"+activity.id},Modifier.testTag("activity-add-reserve"))
    }

    val close={sheet=null}
    val id=sheet?.substringAfter(':',"").orEmpty()
    when(sheet?.substringBefore(':')) {
        "edit"->ActivityEditor(s,activity,vm,close)
        "category"->ActivityEditor(s,activity,vm,close,id.ifEmpty{null},id.isEmpty())
        "end"->ActivityEndSheet(s,activity,vm,close)
        "delete"->ActivityDeletionSheet(activity,vm,close){sheet=null;vm.returnToRoute("life")}
        "reserve"->ReserveEditor(s,id,vm,close)
        "friends"->AddFriendsSheet(s,activity,vm,close)
        "leave"->s.friends.find{it.id==id}?.let{LeaveActivitySheet(s,activity,it,vm,close)}
        "treat"->OtherTreatEditor(s,activity,null,vm,id.ifEmpty{null},close)
        "treat-edit"->OtherTreatEditor(s,activity,id,vm,null,close)
        "treat-detail"->treats.find{it.id==id}?.let{TreatDetailSheet(s,it,enabled,vm,{sheet="treat-edit:$id"},close)}
        "friend"->balances.find{it.friend.id==id}?.let{pair->
            FriendTreatSheet(s,activity,pair,enabled,close,{sheet=null;onExpense(activity.id,id)},{sheet="treat:$id"},{treat->
                val original=treat.eventId?.let{s.eventById[it]}
                if(original!=null){sheet=null;onRecord(original)} else sheet="treat-detail:"+treat.id
            })
        }
    }
}

internal fun BookSnapshot.treatPayer(treat:TreatEntity)=friends.find{it.id==treat.payerFriendId}?.name.orEmpty()
@Composable private fun BookSnapshot.payerLabel(treat:TreatEntity)=treatPayer(treat).let{word("${it}付","${it}の支払")}

/** A purchase someone else paid for, in line with the activity's own purchases but never counted in them. */
@Composable private fun TreatRow(s:BookSnapshot,treat:TreatEntity,onClick:()->Unit) {
    val mine=s.allocations.find{it.treatId==treat.id&&it.participant=="ME"}?.baseMinor?:0L
    YListRow(s.treatDisplayName(treat).ifBlank{word("未命名","名前なし")},Modifier.testTag("activity-treat-${treat.id}"),value=Money(Currency.valueOf(treat.currency),treat.amountMinor).display(),valueColor=LocalYohaku.current.muted,arrow=false,
        note=s.payerLabel(treat)+word(" · 你的份 "," · あなたの分 ")+Money(Currency.valueOf(s.book.currency),mine).display(),onClick=onClick)
}

@Composable private fun FriendTreatSheet(s:BookSnapshot,a:ActivityEntity,pair:FriendBalance,enabled:Boolean,onClose:()->Unit,onMine:()->Unit,onTheirs:()->Unit,onTreat:(TreatEntity)->Unit) {
    val currency=Currency.valueOf(s.book.currency)
    fun money(amount:Long)=Money(currency,amount).display()
    val friendId=pair.friend.id
    YSheet(pair.friend.name+" · "+a.name,onClose) {
        YLead(if(pair.difference==0L)word("已平衡","差額なし") else if(pair.difference>0)word("你多替对方承担","あなたが多く負担") else word("对方多替你承担","相手が多く負担"),money(abs(pair.difference)))
        RecordFacts(listOf(word("你替对方承担","あなたが相手の分を負担") to money(pair.iGive),word("对方替你承担","相手があなたの分を負担") to money(pair.theyGive)))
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
        val history=s.balanceTreats(a.id).filter{t->t.payerFriendId==friendId||t.payerFriendId==null&&s.allocations.any{it.treatId==t.id&&it.friendId==friendId}}.sortedByDescending{it.date}
        if(history.isNotEmpty()) {
            ThemeSection(word("明细","明細"))
            YList {
                history.forEach{t->
                    val portion=s.allocations.first{it.treatId==t.id&&if(t.payerFriendId==null)it.friendId==friendId else it.participant=="ME"}
                    PairHistoryRow(t.date,s.treatDisplayName(t),t.payerFriendId==null,Money(Currency.valueOf(t.currency),t.amountMinor).display(),money(portion.baseMinor),Modifier.testTag("pair-treat-${t.id}")){onTreat(t)}
                }
            }
        }
    }
}
