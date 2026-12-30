package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.*
import com.yohaku.expensetracker.ui.features.travel.*
import com.yohaku.expensetracker.data.travel.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.budget.orderedActivityCategories
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlin.math.abs

// An empty map is meaningful when the last budget was removed before a route change.
internal val amountMapSaver=Saver<Map<String,String>,Map<String,String>>(
    // Parcel may return a HashMap regardless of the concrete map that was written.
    save={HashMap(it)},restore={it}
)
internal fun validActivityAmount(text:String,currency:Currency)=runCatching{Money.parse(text,currency)}.isSuccess

@Composable internal fun ActivityFieldError(message:String) {
    val t=LocalYohaku.current
    YText(message,t.type.label,Modifier.testTag("activity-field-error"),color=t.danger)
}

private fun Money.text()=decimal.toPlainString()
/** "A → B", or just the figure when nothing changes. */
private fun shift(before:String,after:String)=if(before==after)after else "$before → $after"
@Composable internal fun ActivityConfirmation(label:String,tag:String,busy:Boolean,onCancel:()->Unit,danger:Boolean=true,onConfirm:()->Unit) {
    YActionRow {
        YButton(word("取消","キャンセル"),onCancel,enabled=!busy)
        YButton(label,onConfirm,Modifier.testTag(tag),primary=true,enabled=!busy,danger=danger)
    }
}

/** An untouched form closes immediately, including after opening and closing the picker. */
@Composable private fun draftChanged(fields:List<String>,amounts:Map<String,String> = emptyMap()):Boolean {
    val initialFields=rememberSaveable{ArrayList(fields)}
    val initialAmounts=rememberSaveable(saver=amountMapSaver){amounts}
    // The editor survives while a confirmation or a friend picker replaces its sheet.
    val changed=fields!=initialFields||amounts!=initialAmounts
    GuardUnsavedChanges(changed)
    return changed
}

@Composable internal fun ActivityDraftSheet(title:String,changed:Boolean,busy:Boolean,onDismiss:()->Unit,
    scroll:ScrollState=rememberScrollState(),info:String?=null,content:@Composable ColumnScope.()->Unit) {
    var leaving by rememberSaveable{mutableStateOf(false)}
    if(leaving)YSheet(word("放弃未保存的修改？","未保存の変更を破棄しますか？"),{leaving=false},danger=true) {
        YActionRow {
            YButton(word("继续填写","入力を続ける"),{leaving=false})
            YButton(word("放弃修改","変更を破棄"),onDismiss,Modifier.testTag("activity-discard"),primary=true,danger=true)
        }
    }else YSheet(title,{if(!busy){if(changed)leaving=true else onDismiss()}},scroll,info=info,content=content)
}

@Composable internal fun ActivityEditor(s:BookSnapshot,old:ActivityEntity?,vm:AppViewModel,onDismiss:()->Unit,review:FormReview,initialCategory:String?=null,categoryOnly:Boolean=false,trip:Trip?=null) {
    var shiftDays by rememberSaveable{mutableStateOf(false)}
    var travel by rememberSaveable{mutableStateOf(false)}
    var settings by rememberSaveable(stateSaver=settingsSaver){mutableStateOf(TripSettings(basis="MINE"))}
    val currency=Currency.valueOf(s.book.currency)
    var name by rememberSaveable{mutableStateOf(old?.name.orEmpty())}
    var start by rememberSaveable{mutableStateOf(old?.startDate?:LocalDate.now(vm.repository.clock).toString())}
    var end by rememberSaveable{mutableStateOf(old?.endDate?:start)}
    var amount by rememberSaveable{mutableStateOf(old?.budgetMinor?.let{Money(currency,it).text()}.orEmpty())}
    var categoryValues by rememberSaveable(stateSaver=amountMapSaver){mutableStateOf(s.activityBudgets.filter{it.activityId==old?.id}.associate{it.categoryId to Money(currency,it.amountMinor).text()})}
    var focusCategory by rememberSaveable{mutableStateOf(initialCategory)}
    var pickerRows by rememberSaveable{mutableStateOf(if(categoryOnly&&initialCategory==null)categoryValues.keys.toList() else null)}
    val pickerOpen=pickerRows!=null
    var excluded by rememberSaveable{mutableStateOf(old?.excludeMonthly?:false)}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    fun input():ActivityInput {
        val limits=categoryValues.mapValues{Money.parse(it.value,currency)}
        // A limits-only save must not overwrite concurrent changes to the activity itself.
        if(categoryOnly&&old!=null)return ActivityInput(old.name,old.startDate,old.endDate,old.budgetMinor?.let{Money(currency,it)},limits,old.excludeMonthly,old.ended,old.id)
        return ActivityInput(name,start,end,amount.takeIf{it.isNotBlank()}?.let{Money.parse(it,currency)},limits,excluded,old?.ended==true,old?.id,if(travel)settings else null,shiftDays)
    }
    val changed=draftChanged(listOf(name,start,end,amount,excluded.toString(),settings.toString()),categoryValues)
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
                // Recheck the payment and withdrawal counts shown before committing a date change.
                if(actual.dateImpact!=approved?.dateImpact || actual.withdrawn!=approved?.withdrawn.orEmpty() || approved!=null&&approved.trip!=actual.trip)false
                else vm.repository.commitActivity(actual).also{if(it)saved=actual.activity.id}
            }
            if(committed&&value.ended)vm.reminders?.rebuildSafely(false)
        }
    }
    confirmation?.let{value->
        val cancel={if(!busy)confirmation=null}
        val withdrawing=value.withdrawn.isNotEmpty()
        YSheet(word("更改活动日期","シーンの期間を変更"),cancel,danger=withdrawing) {
            val original=requireNotNull(old)
            fun range(from:String,to:String)=when {
                from==to->from
                from.take(4)==to.take(4)->"$from – ${to.drop(5)}"
                else->"$from – $to"
            }
            RecordFacts(listOf(
                word("原日期","変更前") to range(original.startDate,original.endDate),
                word("新日期","変更後") to range(start,end)
            ),audit=true)
            value.dateImpact?.let{impact->
                val lines=listOfNotNull(
                    impact.outsideExpenses.takeIf{it>0}?.let{word("$it 笔消费在新日期范围外","支出 $it 件が新しい期間外です")},
                    impact.outsideFriendPayments.takeIf{it>0}?.let{word("$it 笔朋友付款在新日期范围外","友達の支払 $it 件が新しい期間外です")}
                )
                Column(Modifier.testTag("activity-outside-payments"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    lines.forEach{YText(it,LocalYohaku.current.type.body,color=LocalYohaku.current.warm)}
                    YText(word("保留原付款日期及活动关联","支払日とシーンの関連付けは変わりません"),LocalYohaku.current.type.label)
                }
            }
            if(value.withdrawn.isNotEmpty())ConsequenceList(listOf(withdrawalLabel(value.withdrawn.size)))
            if(value.trip!=null) {
                if(value.trip.enabled)YToggle(word("按天平移自由安排","自由な予定を日数に合わせて移動"),shiftDays,{shiftDays=it})
                if(value.trip.enabled)ScheduleImpact(vm,value.trip,start,end,shiftDays)
                if(value.trip.departed)YText(word("已有出发记录，保留原出发版","出発記録があるため元の出発版を保持します"))
                else if(start!=original.startDate)YText(word("新出发日在未来时重新封存，旧版保留","新しい出発日が未来なら再保存し、旧版も保持します"))
                if(shiftDays)YText(word("固定安排、已到访、订单及原付款不移动","固定予定・訪問・予約・支払いは移動しません"))
                else YText(if(value.trip.enabled)word("保留原日期，范围外的日期暂存。已付订金和退款日期不变。","元の日付を保持し、期間外の日は保留します。前払金と返金の日付は変わりません。")
                    else word("旅行已关闭，重开时再核对日期。","旅行プランはオフです。再開時に日程を確認します。"))
            }
            ActivityWithdrawals(value)
            ActivityBudgetChanges(value)
            ActivityConfirmation(if(withdrawing)word("撤下并保存","取り下げて保存")else word("确认改期","日程を変更"),
                "activity-confirm-withdraw",busy,cancel,danger=withdrawing){save(value)}
        }
        return
    }
    val targets=remember{FormTargets()}
    val reveal=targets.returnToField{}
    var submitted by rememberSaveable{mutableStateOf(false)}
    val badName=!categoryOnly&&name.isBlank()
    val badTotal=!categoryOnly&&amount.isNotBlank()&&!validActivityAmount(amount,currency)
    val badCategory=orderedActivityCategories(s.categories).firstOrNull{c->categoryValues[c.id]?.let{!validActivityAmount(it,currency)}==true}?.id
    val valid=!badName&&!badTotal&&badCategory==null
    val title=when {
        categoryOnly->word("分类预算","カテゴリ予算")
        old==null->word("新活动","新しいシーン")
        else->word("编辑活动","シーンを編集")
    }
    ActivityDraftSheet(title,changed,busy,onDismiss,scroll,info=if(categoryOnly)categoryBudgetInfo()else null) {
        if(!categoryOnly) {
            if(old==null)YTabs(listOf("ordinary" to travelText(R.string.travel_ordinary),"travel" to travelText(R.string.travel_trip)),
                if(travel)"travel" else "ordinary","activity-kind"){travel=it=="travel"}
            if(old?.ended==true)YText(word("已结束","終了"),LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
            Column(targets.at("name")) {
                YField(word("活动名称","シーン名"),name,{name=it})
                if(submitted&&badName)ActivityFieldError(word("请输入活动名称","シーン名を入力してください"))
            }
            YDateFields(listOf(YDateField("start",word("开始日期","開始日"),start,upcoming=true),YDateField("end",word("结束日期","終了日"),end,upcoming=true)),dateOwner,{dateOwner=it},{id,value->
                if(id=="start"){start=value;if(end<value)end=value} else {end=value;if(start>value)start=value}
            })
            if(travel)TripFields(s,vm,settings,starting=start){settings=it}
            if(travel&&old==null){
                var planning by rememberSaveable{mutableStateOf(false)}
                YLink(word("云端规划","クラウドで計画"),{planning=true})
                if(planning)TravelDesk(vm,s.book.id,null,{planning=false})
                ImportControls(vm,FileTarget(s.book.id,kind="CREATE"))
                var copying by rememberSaveable{mutableStateOf(false)}
                YLink(word("从以前的旅行复制","以前の旅をコピー"),{copying=true})
                if(copying)CopyTrip(vm,s,null,onCreated=onDismiss){copying=false}
            }
            Column(targets.at("total")) {
                YField(word("总预算","総予算")+" · "+currency.name,amount,{amount=it},numeric=true,placeholder=word("不设预算","予算を設定しない"),inputTag="activity-budget")
                if(submitted&&badTotal)ActivityFieldError(word("请输入有效预算","有効な予算を入力してください"))
            }
        }
        ActivityCategoryBudgetEditor(s,categoryValues,{categoryValues=it},if(categoryOnly)old?.budgetMinor?.let{Money(currency,it).text()}.orEmpty() else amount,
            pickerRows,{pickerRows=categoryValues.keys.toList()},focusCategory,{focusCategory=it},categoryOnly,submitted)
        if(!categoryOnly)YToggle(word("不计入月预算","月予算に含めない"),excluded,{excluded=it},info=word("开启后，这个活动的消费不占用各月预算和分类预算，但仍会出现在分析和资产里。","オンにすると、このシーンの支出は各月の予算とカテゴリ予算に数えません。分析と資産には反映されます。"))
        val preview=if(valid&&old!=null)runCatching{s.prepareActivity(input(),old.id)}.getOrNull()else null
        if(preview!=null)ActivityBudgetChanges(preview)
        SheetDock(aboveKeyboard=true) {
            Column {
                FormChangedNote(review)
                if(pickerOpen) {
                    val count=categoryValues.size
                    YButton(if(count==0)word("返回","戻る")else word("填写额度 · $count","予算を入力 · $count"),{
                        if(categoryOnly&&count==0&&!changed)onDismiss()
                        else {
                            pickerRows=null
                            focusCategory=badCategory
                        }
                    },Modifier.testTag("activity-category-picker-close"),primary=true)
                }else YButton(if(categoryOnly)word("完成","完了")else if(travel)travelText(R.string.travel_create)else if(old==null)word("创建","作成")else word("保存","保存"),{
                    submitted=true
                    when {
                        badName->reveal("name")
                        badTotal->reveal("total")
                        badCategory!=null->{pickerRows=null;focusCategory=badCategory}
                        preview!=null&&(preview.dateImpact!=null||preview.withdrawn.isNotEmpty()||trip!=null&&old!=null&&(old.startDate!=start||old.endDate!=end))->confirmation=preview.copy(trip=trip)
                        else->save()
                    }
                },Modifier.fillMaxWidth().testTag("activity-save"),primary=valid,enabled=!busy)
            }
        }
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
            value.trip?.let{word("撤下首页旅行卡，保留旅行资料","ホームから旅を外し、資料は保持します")},
            word("结束后不能重新开启","終了すると再開できません"),
            held.takeIf{it>0}?.let{word("释放预留 ","確保を解放 ")+Money(currency,it).display()},
            rules.takeIf{it>0}?.let{word("$it 条固定支出仅在活动期间内生效","固定費 $it 件はシーンの期間内のみ有効です")},
            value.withdrawn.size.takeIf{it>0}?.let{withdrawalLabel(it)},
            word("期间内的支出仍可补记","期間内の支出はあとから記録できます")
        ))
        ActivityWithdrawals(value)
        ActivityConfirmation(word("结束活动","シーンを終了"),"confirm-activity-end",busy,onDismiss){
            var saved=false
            vm.execute({if(saved){vm.haptic(Haptic.Done);onDismiss()} else vm.haptic(Haptic.Warning)}) {
                saved=vm.repository.commitActivity(value)
                if(!saved){review=preview();refreshed=true}
                else vm.reminders?.rebuildSafely(false)
            }
        }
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
    var selected by rememberSaveable{mutableStateOf(emptyList<String>())}
    var name by rememberSaveable{mutableStateOf("")}
    val changed=selected.isNotEmpty()||name.isNotEmpty()
    GuardUnsavedChanges(changed)
    ActivityDraftSheet(word("添加朋友","友達を追加"),changed,busy,onDismiss) {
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
        ActivityConfirmation(word("移出活动","シーンから外す"),"participant-remove-confirm",busy,onDismiss){remove()}
    }
}

@Composable internal fun TreatDetailSheet(s:BookSnapshot,t:TreatEntity,enabled:Boolean,vm:AppViewModel,onEdit:()->Unit,onDismiss:()->Unit) {
    val scroll=rememberScrollState()
    var removing by rememberSaveable(t.id){mutableStateOf(false)}
    val currency=Currency.valueOf(t.currency)
    if(removing)TreatRemovalSheet(s,t,vm,{removing=false},onDismiss)
    else YSheet(s.treatDisplayName(t).ifBlank{word("朋友付的","友達の支払")},onDismiss,scroll) {
        YLead(word("${s.treatPayer(t)}付","${s.treatPayer(t)}の支払"),Money(currency,t.amountMinor).display(),status=t.date)
        val source=s.source(t)
        RecordFacts(s.netParts(source).map{s.partyName(it.party) to Money(currency,it.minor).display()},audit=true)
        if(enabled&&t.eventId==null)OtherRefunds(s,source,vm)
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
        ActivityConfirmation(word("删除","削除"),"treat-remove-confirm-${t.id}",busy,onBack){
            vm.execute(onSuccess=onDone){vm.repository.removeOtherTreat(s.book.id,t.id);vm.haptic(Haptic.Removed)}
        }
    }
}

/** [target] is an activity id for a new reserve, or "edit:"/"release:" plus the reserve's id. */
@Composable internal fun ReserveEditor(s:BookSnapshot,target:String,vm:AppViewModel,onDismiss:()->Unit,review:FormReview) {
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
    var submitted by rememberSaveable{mutableStateOf(false)}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val accountCurrency=accountId?.let{id->Currency.valueOf(s.accounts.first{it.id==id}.currency)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    fun input():ReserveInput {
        val base=Money.parse(amount,currency)
        return ReserveInput(activityId,name,date,base,accountId,accountCurrency?.let{if(it==currency)base else Money.parse(accountAmount,it)},occurrenceId,old?.id)
    }
    val targets=remember{FormTargets()}
    val reveal=targets.returnToField{}
    val invalidName=name.isBlank()&&!releasing
    val value=runCatching{Money.parse(amount,currency).minor}.getOrNull()
    val minimum=old?.let{it.amountMinor-s.reserveRemaining(it)}?:0L
    val invalidAmount=value==null||value<=0||if(releasing)value>available!!.minor else value<minimum
    val invalidAccount=!releasing&&accountCurrency!=null&&accountCurrency!=currency&&
        runCatching{Money.parse(accountAmount,accountCurrency).minor>0}.getOrDefault(false).not()
    val valid=!invalidName&&!invalidAmount&&!invalidAccount
    val reserve=if(!valid)null else if(releasing)old!!.copy(releasedMinor=old.releasedMinor+value)
        else runCatching{s.prepareReserve(input(),old?.id?:"").reserve}.getOrNull()
    val keeps=word("预留不改变账户余额，只影响可用资金。","確保は口座残高を変えず、使える資金だけに影響します。")
    val changed=draftChanged(listOf(name,date,amount,accountId.orEmpty(),accountAmount,occurrenceId.orEmpty()))
    ActivityDraftSheet(if(releasing)word("释放预留","確保を解放") else if(old!=null)word("调整预留","確保を調整") else word("预留资金","資金を確保"),changed,busy,onDismiss,info=keeps) {
        if(available!=null)RecordFacts(listOf(word("用途","用途") to name,word("可释放","解放できる額") to available.display()),audit=true)
        else Column(targets.at("name")) {
            YField(word("用途","用途"),name,{name=it},inputTag="reserve-name")
            if(submitted&&invalidName)ActivityFieldError(word("请输入用途","用途を入力してください"))
        }
        Column(targets.at("amount")) {
            YField(word("金额","金額")+" · "+currency.name,amount,{amount=it},numeric=true,inputTag="reserve-amount")
            if(submitted&&invalidAmount)ActivityFieldError(when {
                releasing->word("请输入大于零且不超过可释放余额的金额","残りの確保額以内で0より大きい金額を入力してください")
                minimum>0->word("不能低于已用及释放金额 ","使用・解放済み額以上にしてください ")+Money(currency,minimum).display()
                else->word("请输入大于零的有效金额","0より大きい有効な金額を入力してください")
            })
        }
        if(reserve!=null) {
            val next=s.copy(reserves=s.reserves.filter{it.id!=reserve.id}+reserve)
            fun shown(n:Long)=Money(currency,n).display()
            val before=old?.let{s.reserveRemaining(it)}?:0L
            RecordFacts(listOf(word("本次预留余额","今回の確保残額") to shift(shown(before),shown(next.reserveRemaining(reserve)))),audit=true)
            val months=listOfNotNull(old?.date,reserve.date).map{it.take(7)}.distinct().sorted()
            val changes=months.mapNotNull{month->
                val previous=s.budgetHeadline(month)
                val after=next.budgetHeadline(month)
                val label=trendLabel(month)
                val about=if(after.unknownCount>0)word("约 ","約 ") else ""
                when {
                    previous.leftMinor!=after.leftMinor->label+word("还能花","の使える額") to shift(about+shown(previous.leftMinor!!),about+shown(after.leftMinor!!))
                    previous.knownReserveMinor!=after.knownReserveMinor->label+word("预算预留","の予算確保額") to shift(shown(previous.knownReserveMinor),shown(after.knownReserveMinor))
                    else->null
                }
            }
            if(changes.isNotEmpty())RecordFacts(changes,audit=true)
        }
        if(!releasing) {
            YDateFields(listOf(YDateField("date",word("哪天用","使う日"),date,upcoming=true)),dateOwner,{dateOwner=it},{_,value->date=value})
            YSelect(word("从哪个账户","どの口座から"),accountId,listOf(null to word("不指定","指定しない"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to it.name},{accountId=it;accountAmount=""},columns=2)
            if(accountCurrency!=null&&accountCurrency!=currency)Column(targets.at("account")) {
                YField(word("从账户留出","口座から確保")+" · "+accountCurrency.name,accountAmount,{accountAmount=it},numeric=true)
                if(submitted&&invalidAccount)ActivityFieldError(word("请输入大于零的有效金额","0より大きい有効な金額を入力してください"))
            }
            val linked=s.reserves.filter{it.id!=old?.id}.mapNotNull{it.occurrenceId}.toSet()
            val bills=s.occurrences.filter{it.activityId==activityId&&(it.status=="PENDING"||it.id==old?.occurrenceId)&&it.id !in linked}
            if(bills.isNotEmpty())YSelect(word("关联固定支出","固定費に関連付ける"),occurrenceId,listOf(null to word("无","なし"))+bills.map{it.id as String? to it.name+" · "+it.scheduledDate},{occurrenceId=it})
        }
        SheetDock(aboveKeyboard=true) {
            Column {
                FormChangedNote(review)
                YButton(if(releasing)word("释放","解放") else word("保存","保存"),{
                    submitted=true
                    when {
                        invalidName->reveal("name")
                        invalidAmount->reveal("amount")
                        invalidAccount->reveal("account")
                        else->{
                            var saved=false
                            vm.execute({if(saved){vm.haptic(Haptic.Done);onDismiss()} else vm.haptic(Haptic.Warning)}) {
                                val released=if(releasing)Money.parse(amount,currency) else null
                                saved=review.save({if(released!=null)vm.repository.previewRelease(s.book.id,old!!.id,released) else vm.repository.previewReserve(s.book.id,input())},{it.snapshot}){vm.repository.commitReserve(it)}
                            }
                        }
                    }
                },Modifier.fillMaxWidth().testTag("reserve-save"),primary=valid,enabled=!busy)
            }
        }
    }
}

/** The end of a row of friends: whoever is missing is added without leaving the form. */
@Composable private fun AddFriendLink(tag:String,onAdd:()->Unit)=YLink(word("＋ 添加朋友","＋ 友達を追加"),onAdd,Modifier.testTag(tag))

/** Keep the two units separate. Only the active mode is part of the saved transaction. */
@Composable internal fun rememberSplitSwitch(
    activityId:String,mode:TreatSplitMode,weights:Map<String,String>,selected:List<String>,
    apply:(TreatSplitMode,Map<String,String>)->Unit
):(TreatSplitMode)->Unit {
    var amounts by rememberSaveable(activityId,stateSaver=amountMapSaver){mutableStateOf(emptyMap())}
    var percentages by rememberSaveable(activityId,stateSaver=amountMapSaver){mutableStateOf(emptyMap())}
    return {next->
        when(mode) {
            TreatSplitMode.AMOUNTS->amounts=weights
            TreatSplitMode.PERCENT->percentages=weights
            TreatSplitMode.EQUAL->Unit
        }
        val values=when(next) {
            TreatSplitMode.AMOUNTS->amounts
            TreatSplitMode.PERCENT->percentages
            TreatSplitMode.EQUAL->emptyMap()
        }
        val tail=values["__tail"]
        apply(next,if(tail!=null&&tail!="ME"&&tail !in selected)values-"__tail" else values)
    }
}

/** Who shares a purchase and how. [treatId] is the saved treat being edited, if any. [onAddFriend] is null where the activity no longer takes friends. [total] lets each person's share show next to their name while it is still being typed. */
@Composable internal fun TreatSplitFields(s:BookSnapshot,activityId:String,currency:Currency,selected:List<String>,mode:TreatSplitMode,weights:Map<String,String>,onFriends:(List<String>,Map<String,String>)->Unit,onMode:(TreatSplitMode)->Unit,onWeights:(Map<String,String>)->Unit,total:Money?=null,treatId:String?=null,payer:String?=null,onPayer:(String)->Unit={},targets:FormTargets?=null,errors:Map<String,String> = emptyMap(),onAddFriend:(()->Unit)?=null) {
    val friends=s.treatFriends(activityId,treatId)
    val t=LocalYohaku.current
    fun toggle(id:String) {
        val add=id !in selected
        onFriends(if(add)selected+id else selected-id,if(!add&&weights["__tail"]==id)weights-"__tail" else weights)
    }
    if(payer==null) {
        YText(word("和谁分","誰と分ける？"),t.type.label,color=t.muted)
        FlowRow(Modifier.fillMaxWidth(),itemVerticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            friends.forEach{f->YToggleChip(f.name,f.id in selected,{toggle(f.id)},Modifier.testTag("split-friend-${f.id}"),avatar=true)}
            onAddFriend?.let{AddFriendLink("split-add-friend",it)}
        }
    }else Column {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            YText(word("参与分摊","参加者"),t.type.label,color=t.muted)
            onAddFriend?.let{AddFriendLink("payer-add-friend",it)}
        }
        friends.forEach{f->
            val paying=f.id==payer
            val label=word("由${f.name}付款","${f.name}が支払う")
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YToggleChip(f.name,f.id in selected,{toggle(f.id)},Modifier.weight(1f,fill=false).testTag("split-friend-${f.id}"),enabled=!paying,avatar=true)
                YRadioChip(if(paying)word("付款人","支払者")else word("设为付款人","支払者にする"),paying,{
                    if(f.id !in selected)onFriends(selected+f.id,weights)
                    onPayer(f.id)
                },Modifier.testTag("treat-payer-${f.id}").semantics{contentDescription=label})
            }
        }
    }
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),itemVerticalAlignment=Alignment.CenterVertically) {
        YText(word("怎么分","分け方"),t.type.label,color=t.muted)
        YSegments(TreatSplitMode.entries.map{it to when(it){TreatSplitMode.EQUAL->word("均分","均等");TreatSplitMode.AMOUNTS->word("金额","金額");TreatSplitMode.PERCENT->word("比例","割合")}},mode,onMode,tag="split-mode")
    }
    val people=listOf("ME" to word("你","あなた"))+friends.filter{it.id in selected}.map{it.id to it.name}
    val shares=if(people.size>1)total?.let{sum->runCatching{s.treatShares(treatId,sum,people.map{it.first},mode,weights)}.getOrNull()} else null
    if(mode!=TreatSplitMode.EQUAL) {
        val unit=if(mode==TreatSplitMode.PERCENT)"%" else currency.name
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            people.forEachIndexed{index,(id,name)->key(id) {
                val field=remember{BringIntoViewRequester()}
                val imeBottom=WindowInsets.ime.getBottom(LocalDensity.current)
                var focused by remember{mutableStateOf(false)}
                // Include the person's name and validation message when the keyboard opens.
                LaunchedEffect(focused,imeBottom,errors[id]) {
                    if(focused){withFrameNanos{};field.bringIntoView()}
                }
                Column(Modifier.fillMaxWidth().then(targets?.at("share:$id")?:Modifier).bringIntoViewRequester(field)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            YText(name,t.type.body,lineHeightMultiplier=1.4f)
                            if(mode==TreatSplitMode.PERCENT&&shares!=null)
                                YText(Money(currency,shares[index]).display(),t.type.label,number=true,color=t.accent)
                        }
                        YField("$name · $unit",weights[id].orEmpty(),{onWeights(weights+(id to it))},
                            Modifier.weight(1.25f).onFocusChanged{focused=it.hasFocus},numeric=true,labelHidden=true)
                        YText(unit,t.type.label,color=t.muted)
                    }
                    errors[id]?.let{ActivityFieldError(it)}
                }
            }}
        }
    }else if(shares!=null)RecordFacts(people.mapIndexed{index,(_,name)->name to Money(currency,shares[index]).display()},audit=true)
    if(payer==null&&mode==TreatSplitMode.AMOUNTS&&total!=null) {
        val entered=people.sumOf{(id,_)->runCatching{Money.parse(weights[id].orEmpty(),currency).minor}.getOrDefault(0L)}
        val rest=total.minor-entered
        if(rest!=0L)YText((if(rest>0)word("还差 ","残り ") else word("多出 ","超過 "))+Money(currency,abs(rest)).display(),t.type.label,color=t.warm)
    }
    if(mode==TreatSplitMode.PERCENT&&people.size>1)
        YSelect(word("余下的零头给","端数を受け取る人"),weights["__tail"]?.takeIf{key->people.any{it.first==key}}?:people.last().first,people,{onWeights(weights+("__tail" to it))},columns=2)
}

@Composable internal fun OtherTreatEditor(s:BookSnapshot,activity:ActivityEntity,treatId:String?,vm:AppViewModel,initialFriendId:String?,onDismiss:()->Unit,review:FormReview) {
    var assignment by remember{mutableStateOf<TreatReview?>(null)}
    assignment?.let{pending->
        YSheet(word("核对项目份额","項目の分担を確認"),{assignment=null}){
            TravelChanges(pending.snapshot,pending.travel)
            YButton(word("确认并保存","確認して保存"),{
                vm.execute({assignment=null;onDismiss()}){
                    check(vm.repository.commitOtherTreat(pending)){"分摊已改变，请重新核对 / 分担が変更されました。再確認してください"}
                }
            },primary=true)
        }
    }
    val old=s.treats.find{it.id==treatId}
    val base=Currency.valueOf(s.book.currency)
    val friends=s.treatFriends(activity.id,treatId)
    var payer by rememberSaveable{mutableStateOf(old?.payerFriendId?:initialFriendId?:friends.firstOrNull()?.id.orEmpty())}
    var name by rememberSaveable{mutableStateOf(old?.name.orEmpty())}
    var date by rememberSaveable{mutableStateOf(old?.date?:activity.paymentDay(LocalDate.now(vm.repository.clock)).toString())}
    var currencyName by rememberSaveable{mutableStateOf(old?.currency?:base.name)}
    val currency=Currency.valueOf(currencyName)
    var amount by rememberSaveable{mutableStateOf(old?.let{Money(Currency.valueOf(it.currency),it.amountMinor).text()}.orEmpty())}
    var baseAmount by rememberSaveable{mutableStateOf(old?.let{Money(base,it.baseMinor).text()}.orEmpty())}
    val selectedSaver=Saver<List<String>,ArrayList<String>>(save={ArrayList(it)},restore={it})
    var selected by rememberSaveable(stateSaver=selectedSaver){mutableStateOf(if(old==null)listOf(payer).filter{it.isNotEmpty()} else s.allocations.filter{it.treatId==old.id}.mapNotNull{it.friendId})}
    var mode by rememberSaveable{mutableStateOf(old?.mode?:TreatSplitMode.EQUAL.name)}
    var weights by rememberSaveable(stateSaver=amountMapSaver){mutableStateOf(old?.let{vm.repository.json.decodeFromString<Map<String,String>>(it.weightsJson)}?:emptyMap())}
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    fun input():OtherTreatInput {
        val total=Money.parse(amount,currency)
        return OtherTreatInput(activity.id,payer,total,if(currency==base)total else Money.parse(baseAmount,base),date,name,selected,TreatSplitMode.valueOf(mode),weights,old?.id)
    }
    // The form's values live here, so adding a friend in between keeps all of them.
    val changed=draftChanged(listOf(payer,name,date,currencyName,amount,baseAmount,mode)+selected.sorted(),weights)
    val split=TreatSplitMode.valueOf(mode)
    var submitted by rememberSaveable{mutableStateOf(false)}
    val switchMode=rememberSplitSwitch(activity.id,split,weights,selected){next,values->
        mode=next.name
        weights=values
        submitted=false
    }
    var adding by rememberSaveable{mutableStateOf(false)}
    val scroll=rememberScrollState()
    if(adding) {
        AddFriendsSheet(s,activity,vm,{adding=false},review) {ids->
            if(payer.isEmpty())payer=ids.first()
            selected=(selected+ids).distinct()
        }
        return
    }
    val targets=remember{FormTargets()}
    val reveal=targets.returnToField{}
    val total=runCatching{Money.parse(amount,currency)}.getOrNull()?.takeIf{it.minor>0}
    val needsBase=currency!=base&&runCatching{Money.parse(baseAmount,base).minor>0}.getOrDefault(false).not()
    val paymentRange=activity.paymentRange()
    val outside=!activity.permitsPayment(date,old?.activityId,old?.date)
    val people=listOf("ME")+friends.filter{it.id in selected}.map{it.id}
    val inputs=if(split==TreatSplitMode.EQUAL)emptyMap()else people.associateWith{id->
        val raw=weights[id].orEmpty()
        if(split==TreatSplitMode.PERCENT)raw.toBigDecimalOrNull()?.takeIf{it.signum()>=0&&it<=BigDecimal(100)}
        else runCatching{Money.parse(raw,currency).decimal}.getOrNull()
    }
    val assigned=inputs.values.filterNotNull().sumOf{it}
    val rest=when(split) {
        TreatSplitMode.EQUAL->null
        TreatSplitMode.PERCENT->BigDecimal(100)-assigned
        TreatSplitMode.AMOUNTS->total?.decimal?.minus(assigned)
    }
    val invalid=if(split==TreatSplitMode.PERCENT)word("请填写有效比例","有効な割合を入力してください")else word("请填写有效份额","有効な負担額を入力してください")
    val errors=inputs.filterValues{it==null}.mapValues{invalid}.toMutableMap()
    if(total!=null&&errors.isEmpty()&&rest?.signum()==0&&
        runCatching{s.treatShares(treatId,total,people,split,weights).first()}.getOrNull()==0L)
        errors["ME"]=word("你的份额须大于零","自分の分は0より大きくしてください")
    val balanced=rest==null||rest.signum()==0
    ActivityDraftSheet(word("朋友付的","友達の支払"),changed,busy,onDismiss,scroll,info=word("只记你和朋友之间谁替谁付了多少，不算你的消费，也不动你的账户。","友達との間で誰がいくら負担したかだけを記録し、あなたの支出にも口座にも影響しません。")) {
        Column(targets.at("total")) {
            val unitLabel=word("币种","通貨")
            var expanded by remember{mutableStateOf(false)}
            val menu=remember{BringIntoViewRequester()}
            LaunchedEffect(expanded){if(expanded){withFrameNanos{};menu.bringIntoView()}}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                YField(word("多少钱","金額")+" · "+currency.name,amount,{amount=it;expanded=false},Modifier.weight(1f),
                    displayLabel=word("金额","金額"),numeric=true,inputTag="treat-amount")
                Column(Modifier.width(if(LocalDensity.current.fontScale>1.15f)119.dp else 103.dp).testTag("select-field-$unitLabel")) {
                    YSelectTrigger(unitLabel,expanded,{expanded=!expanded}){
                        YText(currencyName,if(t.id=="journal")15 else 13,Modifier.weight(1f),lineHeightMultiplier=1.4f)
                    }
                }
            }
            if(submitted&&total==null)ActivityFieldError(word("请输入大于零的有效金额","0より大きい有効な金額を入力してください"))
            if(expanded)ThemedSelectMenu(unitLabel,currencyName,Currency.supported.map{it.name to it.name},
                {currencyName=it;expanded=false},Modifier.bringIntoViewRequester(menu),columns=2)
        }
        TreatSplitFields(s,activity.id,currency,selected,split,weights,{ids,values->selected=ids;weights=values},switchMode,{weights=it},total,treatId,payer,{payer=it},targets,if(submitted)errors else emptyMap()){adding=true}
        if(currency!=base)Column(targets.at("base")) {
            YField(word("折合","換算額")+" · "+base.name,baseAmount,{baseAmount=it},numeric=true,inputTag="treat-base")
            if(submitted&&needsBase)ActivityFieldError(word("请填写有效折合金额","有効な換算額を入力してください"))
        }
        YField(word("这次是什么","何の支払？"),name,{name=it})
        Column(targets.at("date")) {
            YDateFields(listOf(YDateField("date",word("日期","日付"),date,allowed=paymentRange)),dateOwner,{dateOwner=it},{_,value->date=value})
            if(outside)ActivityFieldError(word("请选择活动期间的付款日期","シーン期間内の支払日を選んでください"))
        }
        val after=if(total==null||needsBase||outside||errors.isNotEmpty()||!balanced)null else runCatching{s.previewTreatBalances(input())}.getOrNull()
        if(after!=null) {
            val before=s.friendBalances(activity.id).associate{it.friend.id to it.difference}
            val changes=after.filter{it.difference!=(before[it.friend.id]?:0L)}
            val mine=word("你多付 ","あなたが多く負担 ");val theirs=word("对方多付 ","相手が多く負担 ");val even=word("平衡","差額なし")
            fun side(difference:Long)=keepTogether(if(difference==0L)even else (if(difference>0)mine else theirs)+Money(base,abs(difference)).display())
            if(changes.isNotEmpty())RecordFacts(changes.map{b->b.friend.name to side(before[b.friend.id]?:0L)+" → "+side(b.difference)},audit=true)
        }
        SheetDock(aboveKeyboard=true) {
            Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                FormChangedNote(review)
                Row(Modifier.fillMaxWidth().testTag("treat-summary"),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    YText(word("总额 ","合計 ")+(total?.display()?:"—"),t.type.body,Modifier.weight(1f),number=true)
                    if(rest!=null) {
                        val missing=errors.isNotEmpty()
                        val diff=when {
                            missing&&(rest.signum()==0||errors.keys.any{!weights[it].isNullOrBlank()})->word("请核对份额","配分を確認")
                            rest.signum()==0->word("已分完","配分済み")
                            else->(if(rest.signum()>0)word("还差 ","残り ")else word("多出 ","超過 "))+if(split==TreatSplitMode.PERCENT)rest.abs().stripTrailingZeros().toPlainString()+"%" else currency.symbol+java.text.DecimalFormat(if(currency.scale==0)"#,##0"else "#,##0.00",java.text.DecimalFormatSymbols(java.util.Locale.JAPAN)).format(rest.abs())
                        }
                        YText(diff,t.type.label,Modifier.weight(1f,fill=false),color=if(rest.signum()==0&&!missing)t.accent else t.warm)
                    }
                }
                YButton(word("保存","保存"),{
                    submitted=true
                    when {
                        total==null->reveal("total")
                        errors.isNotEmpty()->reveal("share:"+errors.keys.first())
                        !balanced->reveal("share:ME")
                        needsBase->reveal("base")
                        outside->reveal("date")
                        else->{
                            var saved=false
                            vm.execute({if(saved){vm.haptic(Haptic.Done);onDismiss()} else if(assignment==null)vm.haptic(Haptic.Warning)}) {
                                val value=input()
                                val prepared=vm.repository.previewOtherTreat(s.book.id,value)
                                if(prepared.travel.any{it.changes.isNotEmpty()})assignment=prepared
                                else saved=review.save({prepared},{it.snapshot}){vm.repository.commitOtherTreat(it)}
                            }
                        }
                    }
                },Modifier.fillMaxWidth().testTag("treat-save"),primary=after!=null,enabled=!busy)
            }
        }
    }
}

@Composable internal fun ActivityReviewRefreshed() {
    YText(word("资料已变化，请按现在的影响重新确认。","情報が変わりました。現在の影響を再確認してください。"),LocalYohaku.current.type.label,Modifier.testTag("activity-review-refreshed"),color=LocalYohaku.current.warm)
}
