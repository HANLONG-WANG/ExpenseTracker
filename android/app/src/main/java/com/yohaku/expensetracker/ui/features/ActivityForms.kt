package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.activity.apportion
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlin.math.abs

private fun Money.text()=decimal.toPlainString()
/** "A → B", or just the figure when nothing changes. */
private fun shift(before:String,after:String)=if(before==after)after else "$before → $after"
@Composable private fun monthName(month:String)=month.substring(5).toInt().toString()+word("月","月")

@Composable internal fun ActivityEditor(s:BookSnapshot,old:ActivityEntity?,vm:AppViewModel,onDismiss:()->Unit,initialCategory:String?=null,initialPicker:Boolean=false) {
    val currency=Currency.valueOf(s.book.currency)
    var name by rememberSaveable{mutableStateOf(old?.name.orEmpty())}
    var start by rememberSaveable{mutableStateOf(old?.startDate?:LocalDate.now(vm.repository.clock).toString())}
    var end by rememberSaveable{mutableStateOf(old?.endDate?:start)}
    var amount by rememberSaveable{mutableStateOf(old?.budgetMinor?.let{Money(currency,it).text()}.orEmpty())}
    var categoryValues by remember{mutableStateOf(s.activityBudgets.filter{it.activityId==old?.id}.associate{it.categoryId to Money(currency,it.amountMinor).text()})}
    var focusCategory by rememberSaveable{mutableStateOf(initialCategory)}
    var pickerOpen by rememberSaveable{mutableStateOf(initialPicker)}
    var excluded by rememberSaveable{mutableStateOf(old?.excludeMonthly?:false)}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val review=rememberFormReview(s)
    val busy by vm.busy.collectAsStateWithLifecycle()
    fun input()=ActivityInput(name,start,end,amount.takeIf{it.isNotBlank()}?.let{Money.parse(it,currency)},categoryValues.filterValues{it.isNotBlank()}.mapValues{Money.parse(it.value,currency)},excluded,old?.ended==true,old?.id)
    var confirmation by remember{mutableStateOf<ActivityReview?>(null)}
    val scroll=rememberScrollState()
    fun save(approved:ActivityReview?=null) {
        var saved:String?=null
        vm.execute({
            confirmation=null
            saved?.let{id->vm.haptic(Haptic.Done);onDismiss();if(old==null)vm.navigate("life/$id")}?:vm.haptic(Haptic.Warning)
        }) {
            val value=input()
            val committed=review.save({vm.repository.previewActivity(s.book.id,value)},{it.snapshot}){actual->
                // A newly arrived bill must also go through the withdrawal confirmation.
                if(actual.withdrawn!=approved?.withdrawn.orEmpty())false
                else vm.repository.commitActivity(actual).also{if(it)saved=actual.activity.id}
            }
            if(committed&&value.ended)vm.reminders?.rebuildSafely(false)
        }
    }
    confirmation?.let{value->
        val cancel={if(!busy)confirmation=null}
        YSheet(word("更改活动日期","シーンの期間を変更"),cancel,danger=true) {
            ConsequenceList(listOf(withdrawalLabel(value.withdrawn.size)))
            ActivityWithdrawals(value)
            ActivityBudgetChanges(value)
            YButton(word("撤下并保存","取り下げて保存"),{save(value)},Modifier.testTag("activity-confirm-withdraw"),primary=true,enabled=!busy,danger=true)
            YButton(word("取消","キャンセル"),cancel)
        }
        return
    }
    val targets=remember{FormTargets()}
    val nameLabel=word("活动名称","シーン名")
    val gaps=listOfNotNull(FormGap("name",nameLabel).takeIf{name.isBlank()})
    YSheet(if(old==null)word("新活动","新しいシーン") else word("编辑活动","シーンを編集"),onDismiss,scroll) {
        if(old?.ended==true)YText(word("已结束","終了"),LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
        YField(nameLabel,name,{name=it},targets.at("name"))
        YDateFields(listOf(YDateField("start",word("开始日期","開始日"),start),YDateField("end",word("结束日期","終了日"),end)),dateOwner,{dateOwner=it},{id,value->
            // Moving one end past the other keeps the range valid instead of leaving an error to fix.
            if(id=="start"){start=value;if(end<value)end=value} else {end=value;if(start>value)start=value}
        })
        YField(word("总预算","総予算")+" · "+currency.name,amount,{amount=it},numeric=true,placeholder=word("不设预算","予算を設定しない"),inputTag="activity-budget")
        ActivityCategoryBudgetEditor(s,categoryValues,{categoryValues=it},amount,pickerOpen,{pickerOpen=it},focusCategory,{focusCategory=it})
        YToggle(word("不计入月预算","月予算に含めない"),excluded,{excluded=it},info=word("开启后，这个活动的消费不占用各月预算和分类预算，但仍会出现在分析和资产里。","オンにすると、このシーンの支出は各月の予算とカテゴリ予算に数えません。分析と資産には反映されます。"))
        val preview=old?.let{runCatching{s.prepareActivity(input(),it.id)}.getOrNull()}
        if(preview!=null)ActivityBudgetChanges(preview)
        FormChangedNote(review)
        FormGapHint(gaps,targets)
        YButton(if(old==null)word("创建","作成") else word("保存","保存"),{
            if(preview!=null&&preview.withdrawn.isNotEmpty())confirmation=preview else save()
        },Modifier.testTag("activity-save"),primary=true,enabled=!busy&&gaps.isEmpty())
    }
}

@Composable private fun withdrawalLabel(count:Int)=word("撤下期间外的 $count 笔待付","期間外の支払予定 $count 件を取り下げ")

@Composable private fun ActivityWithdrawals(review:ActivityReview) {
    if(review.withdrawn.isEmpty())return
    YList {
        review.withdrawn.sortedBy{it.scheduledDate}.forEach{o->
            val amount=o.amountMinor?.let{(if(o.estimated)"≈ " else "")+Money(Currency.valueOf(o.currency),it).display()}
            YListRow(o.name,Modifier.testTag("activity-withdraw-${o.id}"),note=o.scheduledDate,value=amount?:word("金额未定","金額未定"))
        }
    }
}

@Composable private fun ActivityBudgetChanges(review:ActivityReview) {
    val changes=review.months.flatMap{(before,after)->
        val month=trendLabel(before.month)
        fun amount(minor:Long)=Money(before.currency,minor).display()
        val japanese=LocalLanguage.current=="ja"
        fun reserved(s:BookSnapshot)=s.budgetHeadline(before.month).let{pendingLabel(before.currency,it.knownReserveMinor,it.unknownCount,japanese)}
        listOfNotNull(
            if(before.spentMinor!=after.spentMinor)month+word("预算已用","の予算使用額") to shift(amount(before.spentMinor),amount(after.spentMinor)) else null,
            if(before.reserveMinor!=after.reserveMinor||before.pendingCount!=after.pendingCount||before.activityReserveMinor!=after.activityReserveMinor)
                month+word("预算预留","の予算確保額") to shift(reserved(review.snapshot),reserved(review.after)) else null
        )
    }
    if(changes.isNotEmpty())RecordFacts(changes,audit=true)
}

/** Ending cannot be undone, so it is always its own confirmation, with what it releases and withdraws. */
@Composable internal fun ActivityEndSheet(s:BookSnapshot,a:ActivityEntity,vm:AppViewModel,onDismiss:()->Unit) {
    val currency=Currency.valueOf(s.book.currency)
    var review by remember{mutableStateOf<ActivityReview?>(null)}
    var refreshed by remember{mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    suspend fun preview()=vm.repository.previewActivity(s.book.id,ActivityInput(a.name,a.startDate,a.endDate,a.budgetMinor?.let{Money(currency,it)},
        s.activityBudgets.filter{it.activityId==a.id}.associate{it.categoryId to Money(currency,it.amountMinor)},a.excludeMonthly,true,a.id))
    LaunchedEffect(a.id){vm.execute(onComplete={if(review==null)onDismiss()}){review=preview()}}
    val value=review?:return
    YSheet(word("结束「${a.name}」","「${a.name}」を終了"),{if(!busy)onDismiss()},danger=true) {
        if(refreshed)ActivityReviewRefreshed()
        val held=value.snapshot.activityHeld(a.id)
        val rules=value.snapshot.recurrences.count{it.active&&it.activityId==a.id}
        ConsequenceList(listOfNotNull(
            word("结束后不能重新开启","終了すると再開できません"),
            held.takeIf{it>0}?.let{word("释放预留 ","確保を解放 ")+Money(currency,it).display()},
            rules.takeIf{it>0}?.let{word("$it 条固定支出仅在活动期间内生效","固定費 $it 件はシーンの期間内のみ有効です")},
            value.withdrawn.size.takeIf{it>0}?.let{withdrawalLabel(it)},
            word("期间内的支出仍可补记","期間内の支出はあとから記録できます")
        ))
        ActivityWithdrawals(value)
        YButton(word("结束活动","シーンを終了"),{
            var saved=false
            vm.execute({if(saved){vm.haptic(Haptic.Done);onDismiss()} else vm.haptic(Haptic.Warning)}) {
                saved=vm.repository.commitActivity(value)
                if(!saved){review=preview();refreshed=true}
                else vm.reminders?.rebuildSafely(false)
            }
        },Modifier.testTag("confirm-activity-end"),primary=true,enabled=!busy,danger=true)
        YButton(word("取消","キャンセル"),{if(!busy)onDismiss()})
    }
}

/** Short consequences, one thought per line, before something that is hard or impossible to take back. */
@Composable internal fun ConsequenceList(lines:List<String>) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().testTag("consequences"),verticalArrangement=Arrangement.spacedBy(9.dp)) {
        lines.forEach{line->Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            YText(when(t.id){"journal"->"✎";"objects"->"●";else->"—"},if(t.id=="objects")11 else t.type.body,color=t.danger)
            YText(line,t.type.body,Modifier.weight(1f))
        }}
    }
}

/** Adds to the activity, and to the friends list for a new name, at once. [onAdded] lets the form that asked select them; [review] is that form's own, if it has one. */
@Composable internal fun AddFriendsSheet(s:BookSnapshot,a:ActivityEntity,vm:AppViewModel,onDismiss:()->Unit,review:FormReview?=null,onAdded:(List<String>)->Unit={}) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val members=s.participants.filter{it.activityId==a.id}.map{it.friendId}
    val available=s.friends.filter{it.active&&it.id !in members}
    var selected by remember{mutableStateOf(emptySet<String>())}
    var name by rememberSaveable{mutableStateOf("")}
    YSheet(word("添加朋友","友達を追加"),onDismiss) {
        if(available.isNotEmpty())FlowRow(horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            available.forEach{f->YToggleChip(f.name,f.id in selected,{selected=if(f.id in selected)selected-f.id else selected+f.id},Modifier.testTag("friend-choice-${f.id}"),avatar=true)}
        }
        YField(word("新朋友的名字","新しい友達の名前"),name,{name=it})
        YButton(word("添加","追加"),{
            var added=emptyList<String>()
            suspend fun add()=(available.filter{it.id in selected}.map{it.id}+listOfNotNull(name.takeIf{it.isNotBlank()}?.let{vm.repository.saveFriend(s.book.id,it)}))
                .onEach{vm.repository.addParticipant(s.book.id,a.id,it)}
            vm.execute({vm.haptic(Haptic.Done);onAdded(added);onDismiss()}) {
                added=if(review==null)add()else review.own({vm.repository.snapshot(vm.repository.dao.book(s.book.id)!!).first()}){add()}
            }
        },Modifier.testTag("friends-add"),primary=true,enabled=!busy&&(selected.isNotEmpty()||name.isNotBlank()))
    }
}

@Composable internal fun LeaveActivitySheet(s:BookSnapshot,a:ActivityEntity,friend:FriendEntity,vm:AppViewModel,onDismiss:()->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val treats=s.sharedTreats(a.id,friend.id).size
    fun remove()=vm.execute({vm.haptic(Haptic.Removed);onDismiss()},{if(treats==0)onDismiss()}){vm.repository.removeParticipant(s.book.id,a.id,friend.id)}
    // Nothing shared yet: adding them again restores exactly what was there.
    if(treats==0) {
        LaunchedEffect(friend.id){remove()}
        return
    }
    YSheet(word("把${friend.name}移出活动","${friend.name}をシーンから外す"),{if(!busy)onDismiss()}) {
        YText(word("已有 $treats 笔互请和差额保留，只是不再出现在新互请里。","記録済みのごちそう $treats 件と差額は残り、新しいごちそうの候補に出なくなります。"),LocalYohaku.current.type.body)
        YButton(word("移出活动","シーンから外す"),{remove()},Modifier.testTag("participant-remove-confirm"),primary=true,enabled=!busy)
        YButton(word("取消","キャンセル"),{if(!busy)onDismiss()})
    }
}

@Composable internal fun TreatDetailSheet(s:BookSnapshot,t:TreatEntity,enabled:Boolean,vm:AppViewModel,onEdit:()->Unit,onDismiss:()->Unit) {
    var removing by rememberSaveable(t.id){mutableStateOf(false)}
    val currency=Currency.valueOf(t.currency)
    if(removing)TreatRemovalSheet(s,t,vm,{removing=false},onDismiss)
    else YSheet(s.treatDisplayName(t).ifBlank{word("朋友付的","友達の支払")},onDismiss) {
        YLead(word("${s.treatPayer(t)}付","${s.treatPayer(t)}の支払"),Money(currency,t.amountMinor).display(),status=t.date)
        RecordFacts(s.allocations.filter{it.treatId==t.id}.sortedBy{it.participant!="ME"}.map{a->(if(a.participant=="ME")word("你的份","あなたの分") else word("${s.friends.first{it.id==a.friendId}.name}的份","${s.friends.first{it.id==a.friendId}.name}の分")) to Money(currency,a.amountMinor).display()},audit=true)
        if(enabled) {
            YButton(word("修改","修正"),onEdit,Modifier.testTag("treat-edit"),primary=true)
            YButton(word("删除","削除"),{removing=true},Modifier.testTag("treat-remove"),danger=true)
        }
    }
}

@Composable private fun TreatRemovalSheet(s:BookSnapshot,t:TreatEntity,vm:AppViewModel,onBack:()->Unit,onDone:()->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val payer=s.treatPayer(t)
    val share=s.allocations.first{it.treatId==t.id&&it.participant=="ME"}
    val impact=Money(Currency.valueOf(s.book.currency),share.baseMinor).display()
    YSheet(word("删除这次互请","このごちそうを削除"),{if(!busy)onBack()},danger=true) {
        RecordFacts(listOf(
            word("名称","名前") to s.treatDisplayName(t).ifBlank{"—"},
            word("日期","日付") to t.date,
            word("${payer}付","${payer}の支払") to Money(Currency.valueOf(t.currency),t.amountMinor).display()
        ),audit=true)
        ConsequenceList(listOf(word("往来里减去${payer}替你承担的 $impact","${payer}があなたの分として負担した $impact を往来から除きます"),word("可以在这个活动的「已删除的互请」里恢复","このシーンの「削除したごちそう」から復元できます")))
        YButton(word("删除","削除"),{
            vm.execute(onSuccess=onDone){vm.repository.removeOtherTreat(s.book.id,t.id);vm.haptic(Haptic.Removed)}
        },Modifier.testTag("treat-remove-confirm-${t.id}"),primary=true,enabled=!busy,danger=true)
        YButton(word("取消","キャンセル"),{if(!busy)onBack()})
    }
}

/** [target] is an activity id for a new reserve, or "edit:"/"release:" plus the reserve's id. */
@Composable internal fun ReserveEditor(s:BookSnapshot,target:String,vm:AppViewModel,onDismiss:()->Unit) {
    val releasing=target.startsWith("release:")
    val old=s.reserves.find{it.id==target.removePrefix("release:").removePrefix("edit:")}
    val activityId=old?.activityId?:target
    val currency=Currency.valueOf(s.book.currency)
    val available=if(releasing)Money(currency,s.reserveRemaining(old!!)) else null
    var name by rememberSaveable{mutableStateOf(old?.name.orEmpty())}
    var date by rememberSaveable{mutableStateOf(old?.date?:LocalDate.now(vm.repository.clock).toString())}
    var amount by rememberSaveable{mutableStateOf((available?:old?.let{Money(currency,it.amountMinor)})?.text().orEmpty())}
    var accountId by rememberSaveable{mutableStateOf(old?.accountId)}
    var accountAmount by rememberSaveable{mutableStateOf(old?.accountMinor?.let{Money(Currency.valueOf(old.accountCurrency!!),it).text()}.orEmpty())}
    var occurrenceId by rememberSaveable{mutableStateOf(old?.occurrenceId)}
    var moreOpen by rememberSaveable{mutableStateOf(false)}
    var effectsOpen by rememberSaveable{mutableStateOf(false)}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val accountCurrency=accountId?.let{id->Currency.valueOf(s.accounts.first{it.id==id}.currency)}
    val review=rememberFormReview(s)
    val busy by vm.busy.collectAsStateWithLifecycle()
    fun input():ReserveInput {
        val base=Money.parse(amount,currency)
        return ReserveInput(activityId,name,date,base,accountId,accountCurrency?.let{if(it==currency)base else Money.parse(accountAmount,it)},occurrenceId,old?.id)
    }
    val keeps=word("账户余额不会变，只是从还能花的钱里先划出来。","口座残高は変わらず、使える額から先に取り分けるだけです。")
    YSheet(if(releasing)word("释放预留","確保を解放") else if(old!=null)word("调整预留","確保を調整") else word("预留资金","資金を確保"),onDismiss,info=keeps) {
        if(available!=null)RecordFacts(listOf(word("可释放","解放できる額") to available.display()),total=true)
        else YField(word("用途","用途"),name,{name=it},inputTag="reserve-name")
        YField(word("金额","金額")+" · "+currency.name,amount,{amount=it},numeric=true,inputTag="reserve-amount")
        if(!releasing) {
            YDateFields(listOf(YDateField("date",word("哪天用","使う日"),date,upcoming=true)),dateOwner,{dateOwner=it},{_,value->date=value})
            YSelect(word("从哪个账户","どの口座から"),accountId,listOf(null to word("不指定","指定しない"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to it.name},{accountId=it;accountAmount=""},columns=2)
            if(accountCurrency!=null&&accountCurrency!=currency)YField(word("从账户留出","口座から確保")+" · "+accountCurrency.name,accountAmount,{accountAmount=it},numeric=true)
            val bills=s.occurrences.filter{it.activityId==activityId&&(it.status=="PENDING"||it.id==old?.occurrenceId)}
            if(bills.isNotEmpty())YDisclosure(word("更多","その他"),moreOpen,{moreOpen=!moreOpen},summary=bills.find{it.id==occurrenceId}?.name.orEmpty(),toggleTag="reserve-more") {
                YSelect(word("用于哪笔固定支出","どの固定費に使うか"),occurrenceId,listOf(null to word("无","なし"))+bills.map{it.id as String? to it.name+" · "+it.scheduledDate},{occurrenceId=it})
            }
        }
        val reserve=runCatching {
            if(releasing)old!!.copy(releasedMinor=Math.addExact(old.releasedMinor,Money.parse(amount,currency).minor)).also{require(it.releasedMinor-old.releasedMinor in 1..available!!.minor)}
            else s.prepareReserve(input(),old?.id?:"").reserve
        }.getOrNull()
        if(reserve!=null) {
            val next=s.copy(reserves=s.reserves.filter{it.id!=reserve.id}+reserve)
            fun shown(n:Long)=Money(currency,n).display()
            val months=listOfNotNull(old?.date,reserve.date).map{it.take(7)}.distinct().sorted()
            val left=months.mapNotNull{month->
                val before=s.budgetHeadline(month);val after=next.budgetHeadline(month)
                val about=if(after.unknownCount>0)word("约 ","約 ") else ""
                after.leftMinor?.let{monthName(month)+word("还能花","の使える額") to shift(about+shown(before.leftMinor!!),about+shown(it))}
            }
            val held=months.map{month->monthName(month)+word("已留","の確保額") to shift(shown(s.budgetProjection(month).activityReserveMinor),shown(next.budgetProjection(month).activityReserveMinor))}+
                (word("全部已留","確保の合計") to shift(shown(s.budgetProjection(months.first()).fundReserveMinor),shown(next.budgetProjection(months.first()).fundReserveMinor)))
            if(left.isEmpty())RecordFacts(held,audit=true)
            else {
                RecordFacts(left,total=true)
                YDisclosure(word("其他变化","その他の変化"),effectsOpen,{effectsOpen=!effectsOpen},toggleTag="reserve-effects"){RecordFacts(held,audit=true)}
            }
        }
        FormChangedNote(review)
        YButton(if(releasing)word("释放","解放") else word("保存","保存"),{var saved=false;vm.execute({if(saved){vm.haptic(Haptic.Done);onDismiss()} else vm.haptic(Haptic.Warning)}) {
            val released=if(releasing)Money.parse(amount,currency) else null
            saved=review.save({if(released!=null)vm.repository.previewRelease(s.book.id,old!!.id,released) else vm.repository.previewReserve(s.book.id,input())},{it.snapshot}){vm.repository.commitReserve(it)}
        }},Modifier.testTag("reserve-save"),primary=true,enabled=!busy)
    }
}

/** The end of a row of friends: whoever is missing is added without leaving the form. */
@Composable private fun AddFriendLink(tag:String,onAdd:()->Unit)=YLink(word("＋ 添加朋友","＋ 友達を追加"),onAdd,Modifier.testTag(tag))

/** Who shares a purchase and how. [treatId] is the saved treat being edited, if any. [onAddFriend] is null where the activity no longer takes friends. [total] lets each person's share show next to their name while it is still being typed. */
@Composable internal fun TreatSplitFields(s:BookSnapshot,activityId:String,currency:Currency,selected:List<String>,mode:TreatSplitMode,weights:Map<String,String>,onFriends:(List<String>)->Unit,onMode:(TreatSplitMode)->Unit,onWeights:(Map<String,String>)->Unit,total:Money?=null,treatId:String?=null,onAddFriend:(()->Unit)?=null) {
    val friends=s.treatFriends(activityId,treatId)
    val t=LocalYohaku.current
    YText(word("和谁分","誰と分ける？"),t.type.label,color=t.muted)
    FlowRow(Modifier.fillMaxWidth(),itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        friends.forEach{f->YToggleChip(f.name,f.id in selected,{val add=f.id !in selected;onFriends(if(add)selected+f.id else selected-f.id);if(!add&&weights["__tail"]==f.id)onWeights(weights-"__tail")},Modifier.testTag("split-friend-${f.id}"),avatar=true)}
        onAddFriend?.let{AddFriendLink("split-add-friend",it)}
    }
    YText(word("怎么分","分け方"),t.type.label,color=t.muted)
    YSegments(TreatSplitMode.entries.map{it to when(it){TreatSplitMode.EQUAL->word("均分","均等");TreatSplitMode.AMOUNTS->word("金额","金額");TreatSplitMode.PERCENT->word("比例","割合")}},mode,onMode,tag="split-mode")
    val people=listOf("ME" to word("你","あなた"))+friends.filter{it.id in selected}.map{it.id to it.name}
    val shares=if(people.size>1)total?.let{sum->runCatching{s.treatShares(treatId,sum,people.map{it.first},mode,weights)}.getOrNull()} else null
    if(mode!=TreatSplitMode.EQUAL)people.forEachIndexed{index,(id,name)->
        YField(name+if(mode==TreatSplitMode.PERCENT)" · %" else " · "+currency.name,weights[id].orEmpty(),{onWeights(weights+(id to it))},numeric=true,labelAccessory=if(mode==TreatSplitMode.PERCENT)shares?.let{{YText(Money(currency,it[index]).display(),t.type.label,number=true,color=t.accent)}} else null)
    }else if(shares!=null)RecordFacts(people.mapIndexed{index,(_,name)->name to Money(currency,shares[index]).display()},audit=true)
    if(mode==TreatSplitMode.AMOUNTS&&total!=null) {
        val entered=people.sumOf{(id,_)->runCatching{Money.parse(weights[id].orEmpty(),currency).minor}.getOrDefault(0L)}
        val rest=total.minor-entered
        if(rest!=0L)YText((if(rest>0)word("还差 ","残り ") else word("多出 ","超過 "))+Money(currency,abs(rest)).display(),t.type.label,color=t.warm)
    }
    if(mode==TreatSplitMode.PERCENT&&people.size>1)
        YSelect(word("余下的零头给","端数を受け取る人"),weights["__tail"]?.takeIf{key->people.any{it.first==key}}?:people.last().first,people,{onWeights(weights+("__tail" to it))},columns=2)
}

@Composable internal fun OtherTreatEditor(s:BookSnapshot,activity:ActivityEntity,treatId:String?,vm:AppViewModel,initialFriendId:String?,onDismiss:()->Unit) {
    val old=s.treats.find{it.id==treatId}
    val base=Currency.valueOf(s.book.currency)
    val friends=s.treatFriends(activity.id,treatId)
    var payer by rememberSaveable{mutableStateOf(old?.payerFriendId?:initialFriendId?:friends.firstOrNull()?.id.orEmpty())}
    var name by rememberSaveable{mutableStateOf(old?.name.orEmpty())}
    var date by rememberSaveable{mutableStateOf(old?.date?:LocalDate.now(vm.repository.clock).coerceIn(LocalDate.parse(activity.startDate),LocalDate.parse(activity.endDate)).toString())}
    var currencyName by rememberSaveable{mutableStateOf(old?.currency?:base.name)}
    val currency=Currency.valueOf(currencyName)
    var amount by rememberSaveable{mutableStateOf(old?.let{Money(Currency.valueOf(it.currency),it.amountMinor).text()}.orEmpty())}
    var baseAmount by rememberSaveable{mutableStateOf(old?.let{Money(base,it.baseMinor).text()}.orEmpty())}
    val selectedSaver=Saver<List<String>,ArrayList<String>>(save={ArrayList(it)},restore={it})
    var selected by rememberSaveable(stateSaver=selectedSaver){mutableStateOf(if(old==null)listOf(payer).filter{it.isNotEmpty()} else s.allocations.filter{it.treatId==old.id}.mapNotNull{it.friendId})}
    var mode by rememberSaveable{mutableStateOf(old?.mode?:TreatSplitMode.EQUAL.name)}
    val weightsSaver=listSaver<Map<String,String>,String>(
        save={weights->weights.flatMap{(key,value)->listOf(key,value)}},
        restore={values->values.chunked(2).associate{(key,value)->key to value}}
    )
    var weights by rememberSaveable(stateSaver=weightsSaver){mutableStateOf(old?.let{vm.repository.json.decodeFromString<Map<String,String>>(it.weightsJson)}?:emptyMap())}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val review=rememberFormReview(s)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    fun input():OtherTreatInput {
        val total=Money.parse(amount,currency)
        return OtherTreatInput(activity.id,payer,total,if(currency==base)total else Money.parse(baseAmount,base),date,name,selected,TreatSplitMode.valueOf(mode),weights,old?.id)
    }
    // The form's values live here, so adding a friend in between keeps all of them.
    var adding by rememberSaveable{mutableStateOf<String?>(null)}
    val scroll=rememberScrollState()
    adding?.let{from->
        AddFriendsSheet(s,activity,vm,{adding=null},review) {ids->
            if(from=="payer"||payer.isEmpty())payer=ids.first()
            selected=(selected+ids).distinct()
        }
        return
    }
    YSheet(word("朋友付的","友達の支払"),onDismiss,scroll,info=word("只记你和朋友之间谁替谁付了多少，不算你的消费，也不动你的账户。","友達との間で誰がいくら負担したかだけを記録し、あなたの支出にも口座にも影響しません。")) {
        YText(word("谁付的","誰が払った？"),t.type.label,color=t.muted)
        FlowRow(Modifier.fillMaxWidth().selectableGroup(),itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            friends.forEach{f->YRadioChip(f.name,f.id==payer,{payer=f.id;if(f.id !in selected)selected=selected+f.id},Modifier.testTag("treat-payer-${f.id}"),avatar=true)}
            AddFriendLink("payer-add-friend"){adding="payer"}
        }
        YField(word("多少钱","金額")+" · "+currency.name,amount,{amount=it},numeric=true,inputTag="treat-amount")
        YSelect(word("币种","通貨"),currencyName,Currency.entries.map{it.name to it.name},{currencyName=it},columns=2)
        TreatSplitFields(s,activity.id,currency,selected,TreatSplitMode.valueOf(mode),weights,{selected=it},{mode=it.name},{weights=it},runCatching{Money.parse(amount,currency)}.getOrNull(),treatId){adding="split"}
        if(currency!=base)YField(word("折合","換算額")+" · "+base.name,baseAmount,{baseAmount=it},numeric=true,inputTag="treat-base")
        YField(word("这次是什么","何の支払？"),name,{name=it})
        YDateFields(listOf(YDateField("date",word("日期","日付"),date)),dateOwner,{dateOwner=it},{_,value->date=value})
        val after=runCatching{s.previewTreatBalances(input())}.getOrNull()
        if(after!=null) {
            val before=s.friendBalances(activity.id).associate{it.friend.id to it.difference}
            val changes=after.filter{it.difference!=(before[it.friend.id]?:0L)}
            val mine=word("你多付 ","あなたが多く負担 ");val theirs=word("对方多付 ","相手が多く負担 ");val even=word("平衡","差額なし")
            fun side(difference:Long)=keepTogether(if(difference==0L)even else (if(difference>0)mine else theirs)+Money(base,abs(difference)).display())
            if(changes.isNotEmpty())RecordFacts(changes.map{b->b.friend.name to side(before[b.friend.id]?:0L)+" → "+side(b.difference)},audit=true)
        }
        FormChangedNote(review)
        YButton(word("保存","保存"),{var saved=false;vm.execute({if(saved){vm.haptic(Haptic.Done);onDismiss()} else vm.haptic(Haptic.Warning)}) {
            val value=input()
            saved=review.save({vm.repository.previewOtherTreat(s.book.id,value)},{it.snapshot}){vm.repository.commitOtherTreat(it)}
        }},Modifier.testTag("treat-save"),primary=true,enabled=!busy)
    }
}

@Composable internal fun ActivityReviewRefreshed() {
    YText(word("资料已变化，请按现在的影响重新确认。","情報が変わりました。現在の影響を再確認してください。"),LocalYohaku.current.type.label,Modifier.testTag("activity-review-refreshed"),color=LocalYohaku.current.warm)
}
