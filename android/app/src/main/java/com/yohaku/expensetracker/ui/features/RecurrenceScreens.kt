package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.YearMonth

@Composable internal fun RecurringScreen(s:BookSnapshot,vm:AppViewModel,onConfirm:(OccurrenceEntity)->Unit,onRecord:(EventEntity)->Unit,onAccounts:()->Unit,onCategories:()->Unit,initialMonth:String?=null) {
    val today by vm.today.collectAsStateWithLifecycle()
    var month by rememberSaveable(s.book.id){mutableStateOf(initialMonth?:YearMonth.from(today).toString())}
    var editor by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var linking by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val review by vm.occurrenceLinkReview.collectAsStateWithLifecycle()
    LaunchedEffect(linking,s.occurrences,s.events){if(linking!=null&&s.pendingOccurrences().none{it.id==linking})linking=null}
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(s.book.id,month,s.recurrences){vm.materializeMonth(s.book.id,month)}
    YTitle(word("先为日常，留好位置。","いつもの支払いに、余白を。"),"RECURRING BILLS",word("预留不是已花；确认后才成为记账。","予定は支出済みではありません。確認して記録。"),pageFlow=true)
    Box(Modifier.fillMaxWidth().testTag("recurring-month")) {MonthChooser(month,{month=it})}
    val projection=s.budgetProjection(month)
    val journal=LocalYohaku.current.id=="journal"
    val current=month==YearMonth.from(today).toString()
    val pending=s.pendingOccurrences().map{it.id}.toSet()
    val values=s.occurrences.filter{it.scheduledDate.startsWith(month)||(current&&it.id in pending&&it.scheduledDate<month+"-01")}.sortedBy{it.scheduledDate}
    val waiting=values.filter{it.id in pending}
    val processed=values.filter{it.id !in pending}
    var processedOpen by rememberSaveable(s.book.id,month){mutableStateOf(false)}
    var expanded by rememberSaveable(s.book.id,month){mutableStateOf<String?>(null)}
    var more by rememberSaveable(s.book.id,month){mutableStateOf<String?>(null)}
    val overdue=waiting.count{it.scheduledDate<today.toString()}
    val due=waiting.count{it.scheduledDate==today.toString()}
    val soon=waiting.count{it.scheduledDate>today.toString()&&it.scheduledDate<=today.plusDays(7).toString()}
    Panel(Modifier.testTag("recurring-reserve-summary"),contentSpacing=if(current)6.dp else 0.dp) {
        @Composable fun reserve() {
            YText(word("本月尚未支付的预算预留","この月の未払い予算予定"),if(journal)11 else 10,color=LocalYohaku.current.muted,lineHeightMultiplier=if(journal)1.9f else 1.8f,cssLineBox=true)
            YText(projection.fixedReserveMinor?.let{Money(projection.currency,it).display()}?:word("待填写 / 折算","金額・換算待ち"),if(current)22 else if(projection.fixedReserveMinor!=null)37 else 29,Modifier.padding(top=if(current)0.dp else 6.dp),number=projection.fixedReserveMinor!=null)
            if(current) {
                val unknown=waiting.count{it.amountMinor==null&&it.scheduledDate.startsWith(month)}
                if(unknown>0)YText(word("+ $unknown 笔金额未定","+ $unknown 件 金額未定"),10,color=LocalYohaku.current.muted)
                val counts=listOfNotNull(if(overdue>0)word("已过期 $overdue","期限超過 $overdue")else null,if(due>0)word("今天 $due","今日 $due")else null,if(soon>0)word("7天内 $soon","7日以内 $soon")else null)
                if(counts.isNotEmpty())YText(counts.joinToString(" · "),10,color=LocalYohaku.current.warm)
            }
        }
        if(current)RecurringToday(today){reserve()}else reserve()
        YText(word("预留不是已花。确认新记账或关联已有支出后解除，不重复扣减。","予定は支出済みではありません。記録または既存支出との関連で解除し、二重控除しません。"),if(journal)11 else 10,Modifier.padding(top=if(current)0.dp else 10.dp,bottom=if(current)0.dp else 10.dp),color=LocalYohaku.current.muted,lineHeightMultiplier=1.9f,cssLineBox=true)
    }
    @Composable fun occurrence(o:OccurrenceEntity) {
        val recorded=s.visibleEvents.find{it.id==o.eventId&&it.kind==EntryKind.EXPENSE.name}
        val rule=s.recurrences.first{it.id==o.recurrenceId}
        val isPending=o.id in pending
        val days=java.time.temporal.ChronoUnit.DAYS.between(today,java.time.LocalDate.parse(o.scheduledDate)).toInt()
        val urgent=current&&isPending&&days<=0
        val inlineConfirm=isPending&&(!current||days<=7)
        val status=when {o.status=="CANCELLED"->word("已取消","取消済み");o.status=="WITHDRAWN"->word("规则已撤下","ルール対象外");!isPending->word("已记账","記録済み");o.amountMinor==null->word("金额未定","金額未定");o.estimated->word("预计金额","予定金額");else->word("金额已确认","金額確定")}
        RecurringCard(o.id,o.name,java.time.LocalDate.parse(o.scheduledDate),today,s.accounts.find{it.id==o.accountId}?.name.orEmpty(),recorded?.let{s.accountMoney(it).display()}?:o.amountMinor?.let{Money(Currency.valueOf(o.currency),it).display()}?:word("金额未定","金額未定"),recorded!=null||o.amountMinor!=null,status,if(current&&isPending)days else null,busy,if(inlineConfirm)({onConfirm(o)})else null,urgent,{more=o.id},if(!isPending)({expanded=if(expanded==o.id)null else o.id})else null,expanded==o.id) {
        if(recorded!=null&&s.settlements.any{it.eventId==recorded.id&&!it.confirmed})YText(word("账户入账金额仍待确认","口座の計上額は確認待ち"),11,Modifier.testTag("occurrence-settlement-pending-${o.id}"),color=LocalYohaku.current.warm)
        if(recorded!=null)YText(word("原预计：","元の見込み：")+(o.amountMinor?.let{Money(Currency.valueOf(o.currency),it).display()}?:word("金额未定","金額未定")),10,color=LocalYohaku.current.muted)
        if(o.status=="WITHDRAWN")YText(word("规则已撤下","ルール対象外"),11,color=LocalYohaku.current.muted)
        if(o.status=="CANCELLED") {
            if(rule.includesScheduledDate(o.scheduledDate,s.activities.find{it.id==rule.activityId}))YLink(word("恢复这次待办","この予定を復元"),{vm.execute{vm.repository.restoreOccurrence(s.book.id,o.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-occurrence-${o.id}"))
            else YText(word("先启用规则，并确认这次日期仍在安排范围内。","ルールを有効にし、予定日が範囲内か確認してください。"),10,color=LocalYohaku.current.muted)
        }
        o.eventId?.let{id->s.visibleEvents.find{it.id==id}?.let{event->
            YButton(word("查看已存记录","保存済みの記録を見る"),{onRecord(event)})
            YLink(if(rule.includesScheduledDate(o.scheduledDate,s.activities.find{it.id==rule.activityId}))word("解除关联，重新待确认","関連を解除して確認待ちへ")else word("解除关联，保留已记账事实","関連を解除し、記録済みの事実を保持"),{vm.execute{vm.repository.unlinkOccurrence(s.book.id,o.id);vm.haptic(Haptic.Removed)}})
        }}
        }
    }
    if(values.isEmpty())YEmpty(word("添加房租、账单或订阅。","家賃・請求・サブスクを追加。"))
    val groups=if(current)listOf(
        Triple("due",word("先处理","先に確認"),waiting.filter{it.scheduledDate<=today.toString()}),
        Triple("soon",word("7天内","7日以内"),waiting.filter{it.scheduledDate>today.toString()&&it.scheduledDate<=today.plusDays(7).toString()}),
        Triple("later",word("本月稍后","今月のこの先"),waiting.filter{it.scheduledDate>today.plusDays(7).toString()})
    )else listOf(Triple("pending",word("待确认","確認待ち"),waiting))
    groups.filter{it.third.isNotEmpty()}.forEach{(tag,title,rows)->
        Column(Modifier.fillMaxWidth().testTag("recurring-group-$tag"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ThemeSection(title,"")
            rows.forEach{occurrence(it)}
        }
    }
    if(processed.isNotEmpty()) {
        val total=processed.mapNotNull{o->s.visibleEvents.find{it.id==o.eventId&&it.kind==EntryKind.EXPENSE.name}}.distinctBy{it.id}.sumOf{it.baseMinor}
        RecurringProcessedHeader(word("已处理","処理済み"),word("${processed.size} 笔","${processed.size} 件")+" · "+Money(projection.currency,total).display(),processedOpen){processedOpen=!processedOpen}
        if(processedOpen)processed.forEach{occurrence(it)}
    }
    more?.let{id->values.find{it.id==id}?.let{o->
        val inlineConfirm=o.id in pending&&(!current||o.scheduledDate<=today.plusDays(7).toString())
        YSheet(o.name,{more=null}) {
            YActionRow {
                if(o.id in pending) {
                    if(!inlineConfirm)YButton(word("确认付款","支払を確認"),{more=null;onConfirm(o)},Modifier.testTag("confirm-occurrence-$id"),enabled=!busy,primary=true,compact=true)
                    YButton(word("关联已有支出","既存の支出に関連付け"),{more=null;linking=id},Modifier.testTag("link-occurrence-$id"),enabled=!busy)
                    YButton(word("取消这次待办","この予定を取消"),{more=null;vm.execute{vm.repository.cancelOccurrence(s.book.id,id);vm.haptic(Haptic.Removed)}},Modifier.testTag("cancel-occurrence-$id"),enabled=!busy)
                }
                YButton(word("编辑规则","ルールを編集"),{more=null;editor=o.recurrenceId},Modifier.testTag("edit-occurrence-$id"),enabled=!busy)
            }
        }
    }}
    ThemeSection(word("周期规则","定期ルール"),"SCHEDULE RULES")
    s.recurrences.forEach{rule->Panel(Modifier.testTag("recurrence-rule-${rule.id}")) {
        YText(rule.name,if(journal)18 else if(LocalYohaku.current.id=="objects")16 else 17,weight=if(LocalYohaku.current.id=="objects")androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal)
        YText(word("规则：","ルール：")+frequencyName(RecurrenceFrequency.valueOf(rule.frequency))+" · "+rule.anchorDate+" · "+if(rule.active)word("启用","有効")else word("停用","停止"),11,color=LocalYohaku.current.muted)
        s.activities.find{it.id==rule.activityId&&it.ended}?.let{a->
            YText(word("限活动期间","シーン期間内のみ")+" · "+a.startDate+" — "+a.endDate,11,color=LocalYohaku.current.muted)
        }
        YButton(word("编辑规则","ルールを編集"),{editor=rule.id})
    }}
    when {
        s.accounts.none{it.active&&it.type!=AccountType.LOAN.name}->YButton(word("添加付款账户","支払口座を追加"),onAccounts,primary=true)
        s.categories.none{s.categoryEnabled(it.id)&&it.kind==EntryKind.EXPENSE.name}->YButton(word("创建支出分类","支出カテゴリを作成"),onCategories,primary=true)
        else->YButton(word("＋ 添加周期账单","＋ 定期支払を追加"),{editor=""},Modifier.testTag("recurrence-add"),primary=true)
    }
    editor?.let{id->RecurrenceEditor(s,if(id.isBlank())null else s.recurrences.first{it.id==id},vm,{editor=null})}
    val linkingOccurrence=s.occurrences.find{it.id==linking&&it.id in pending}
    if(linkingOccurrence!=null&&review==null)YSheet(word("选择已有支出","既存の支出を選ぶ"),{linking=null}) {
        val occurrence=linkingOccurrence
        val eligible=s.visibleEvents.filter{e->e.kind==EntryKind.EXPENSE.name&&s.occurrences.none{it.eventId==e.id&&it.status=="COMPLETED"&&it.id!=occurrence.id}}
        ThemeAuditPanel(occurrence.name,Modifier.testTag("occurrence-link-context")) {
            RecordFacts(listOf(
                word("周期安排日期","定期予定日") to occurrence.scheduledDate,
                word("原预计金额","元の見込み額") to (occurrence.amountMinor?.let{Money(Currency.valueOf(occurrence.currency),it).display()}?:word("金额未定","金額未定")),
                word("安排的付款账户","予定の支払口座") to s.accounts.first{it.id==occurrence.accountId}.name
            ),audit=true)
        }
        YText(word("选择已记支出，只解除这次预留，不重复记账。","記録済みの支出を選び、この予定を解除。重複記録はしません。"),11,color=LocalYohaku.current.muted)
        if(eligible.isEmpty())YText(word("没有可关联的已有支出，可以返回确认新记账。","関連できる支出がありません。戻って新しく記録できます。"),12)
        else TransactionList(s,eligible,{e->vm.previewOccurrenceLink(s.book.id,occurrence.id,e.id)})
    }

}

@Composable private fun RecurrenceEditor(s:BookSnapshot,original:RecurrenceEntity?,vm:AppViewModel,onClose:()->Unit) {
    val accounts=s.accounts.filter{(it.active||it.id==original?.accountId)&&it.type!=AccountType.LOAN.name}
    val categories=s.categories.filter{(s.categoryEnabled(it.id)||it.id==original?.categoryId)&&it.kind==EntryKind.EXPENSE.name}
    var name by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.name.orEmpty())}
    var accountId by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.accountId?:accounts.firstOrNull()?.id)}
    var categoryId by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.categoryId?:categories.firstOrNull()?.id)}
    var amount by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.amountMinor?.let{Money(Currency.valueOf(original.currency),it).decimal.toPlainString()}.orEmpty())}
    var base by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.baseMinor?.let{Money(Currency.valueOf(s.book.currency),it).decimal.toPlainString()}.orEmpty())}
    var frequency by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.frequency?:RecurrenceFrequency.MONTHLY.name)}
    var date by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.anchorDate?:java.time.LocalDate.now(vm.repository.clock).toString())}
    var endEnabled by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.endDate!=null)}
    var end by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.endDate?:date)}
    var estimated by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.estimated?:false)}
    var active by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.active?:true)}
    var activity by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.activityId)}
    var fixed by remember(original?.id){mutableStateOf(EntryDraft(merchant=original?.merchant.orEmpty(),merchantId=original?.merchantId,merchantBaseline=original?.let{MerchantBaseline(it.merchant,it.merchantId)},note=original?.note.orEmpty(),cardPaymentChoice=original?.cardPaymentChoice?:if(original==null)defaultFixedPayment(accounts.firstOrNull())else null,cardPaymentPeriods=original?.cardPaymentPeriods?.toString().orEmpty()))}
    LaunchedEffect(original?.merchant,original?.merchantId,s.merchants){if(original!=null)fixed=fixed.syncMerchantFields(MerchantBaseline(original.merchant,original.merchantId),s.merchants).clearMissingMerchant(s.merchants)}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val account=accounts.find{it.id==accountId}
    val busy by vm.busy.collectAsStateWithLifecycle()
    YSheet(if(original==null)word("添加周期账单","定期支払を追加")else word("编辑周期账单","定期支払を編集"),onClose) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            YField(word("名称","名称"),name,{name=it})
            YField(word("金额 / 未定可留空","金額・未定なら空欄")+" · "+(account?.currency?:"—"),amount,{amount=it},numeric=true)
            if(account?.currency!=s.book.currency)YField(word("本位币预留 / 未折算可留空","基準通貨の確保額・未換算なら空欄")+" · "+s.book.currency,base,{base=it},numeric=true)
            YDateFields(listOf(YDateField("date",word("首次安排日期","最初の予定日"),date))+if(endEnabled)listOf(YDateField("end",word("结束日期","終了日"),end))else emptyList(),owner,{owner=it},{index,value->if(index=="date")date=value else end=value})
            YSelect(word("频率","頻度"),frequency,listOf(RecurrenceFrequency.MONTHLY,RecurrenceFrequency.WEEKLY,RecurrenceFrequency.YEARLY).map{it.name to frequencyName(it)},{frequency=it})
            YSelect(word("付款账户","支払口座"),accountId,accounts.map{it.id as String? to it.name},{id->
                val next=accounts.first{it.id==id};if(next.currency!=account?.currency){amount="";base="";estimated=false};accountId=id;fixed=fixed.clearCardPayment().copy(cardPaymentChoice=defaultFixedPayment(next))
            },columns=2)
            CategorySelectField(word("分类","カテゴリ"),s.categories,categories,categoryId,{categoryId=it})
            EntryMerchantInput(s,fixed){fixed=it}
            YField(word("备注","メモ"),fixed.note,{fixed=fixed.copy(note=it)},Modifier.testTag("recurrence-note"),multiline=true)
            if(account?.type==AccountType.CREDIT.name)FixedPaymentFields(fixed){fixed=it}
            if(amount.isBlank())YText(word("金额未定，预留金额仍未知；填写后可选择预计或已确认金额。","金額未定のため確保額は不明です。入力後に見込み・確定を選べます。"),11,Modifier.testTag("recurrence-unknown-amount"),color=LocalYohaku.current.muted)
            else YToggle(word("金额为预计","金額は見込み"),estimated,{estimated=it})
            YToggle(word("设置结束日期","終了日を設定"),endEnabled,{owner=null;endEnabled=it})
            if(s.features?.activityMode==true)YSelect(word("所属活动 / 可选","シーン・任意"),activity,listOf(null to word("日常","日常"))+s.availableActivities.map{it.id as String? to it.name},{activity=it})
            YToggle(word("启用此周期规则","この定期ルールを有効にする"),active,{active=it})
            YText(word("规则只生成待办。实际确认后才写账；停用保留已确认事实。","ルールは予定のみ生成。実際の確認後に記録し、停止しても確認済みの事実を保持します。"),11,color=LocalYohaku.current.muted)
            YButton(word("保存周期规则","定期ルールを保存"),{
                val capturedName=name;val capturedAccount=accountId;val capturedCategory=categoryId;val capturedAmount=amount;val capturedBase=base
                val capturedFrequency=frequency;val capturedDate=date;val capturedEnd=if(endEnabled)end else null
                val capturedFixed=fixed;val capturedEstimated=estimated;val capturedActive=active;val capturedActivity=activity
                vm.execute(onSuccess={vm.haptic(Haptic.Done);onClose()}) {
                    val selected=accounts.firstOrNull{it.id==capturedAccount}?:error("请选择付款账户 / 支払口座を選択してください")
                    val value=capturedAmount.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(selected.currency))}
                    val baseValue=capturedBase.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(s.book.currency))}
                    vm.repository.saveRecurrence(s.book.id,RecurrenceInput(capturedName,selected.id,capturedCategory?:error("请选择分类 / カテゴリを選択してください"),value,baseValue,
                        capturedEstimated,RecurrenceFrequency.valueOf(capturedFrequency),capturedDate,capturedEnd,original?.id,capturedActive,capturedActivity,capturedFixed.merchant,capturedFixed.merchantId,capturedFixed.note,capturedFixed.cardPaymentChoice,capturedFixed.cardPaymentPeriods.toIntOrNull(),merchantBaseline=capturedFixed.merchantBaseline))
                }
            },Modifier.testTag("recurrence-save"),primary=true,enabled=!busy)
        }
    }
}
@Composable internal fun frequencyName(frequency:RecurrenceFrequency)=when(frequency) {
    RecurrenceFrequency.WEEKLY->word("每周","毎週")
    RecurrenceFrequency.MONTHLY->word("每月","毎月")
    RecurrenceFrequency.YEARLY->word("每年","毎年")
}

@Composable internal fun OccurrenceLinkReviewSheet(r:OccurrenceLinkReview,refreshed:Boolean,busy:Boolean,returnToForm:Boolean,onDismiss:()->Unit,onConfirm:()->Unit) {
    val s=r.snapshot
    YSheet(word("关联变化预览","関連付けの変化を確認"),onDismiss) {
        if(refreshed)YText(word("资料已变化，请确认重新计算结果。","情報が変わりました。再計算した結果を確認してください。"),12,color=LocalYohaku.current.warm)
        ThemeAuditPanel(r.occurrence.name,Modifier.testTag("occurrence-link-review-panel")) {
            RecordFacts(listOf(
                word("周期安排日期","定期予定日") to r.occurrence.scheduledDate,
                word("已有支出","既存の支出") to r.event.merchant.ifBlank{s.path(r.event.categoryId)},
                word("支出日期","支出日") to r.event.date,
                word("账户金额","口座通貨の金額") to s.accountMoney(r.event).display()
            ),audit=true)
        }
        ThemeSection(word("关联后，预留会这样变化","関連付け後の確保額の変化"),"BEFORE / AFTER")
        BudgetChanges(r.before,r.after)
        YText(word("只建立关联并解除对应预留，不新增支出，不再次扣账户余额。","関連と予定解除のみ。支出の追加や口座残高の再控除はしません。"),11,color=LocalYohaku.current.muted)
        YButton(word("确认关联已有记录","既存記録との関連を確定"),onConfirm,primary=true,enabled=!busy)
        YLink(if(returnToForm)word("返回付款表单","支払フォームに戻る")else word("返回选择","選択に戻る"),onDismiss)
    }
}

@Composable internal fun OccurrenceConfirmationSheet(s:BookSnapshot,c:OccurrenceConfirmation,vm:AppViewModel,onEdit:()->Unit) {
    val o=s.occurrences.first{it.id==c.occurrenceId}
    val d=c.draft
    val busy by vm.busy.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val account=s.accounts.first{it.id==d.accountId}
    if(c.confirmingNegative&&c.review!=null) {
        NegativeBalanceSheet(c.review.negativeBalanceChanges(),busy,{vm.confirmOccurrence(negativeAccepted=true)},{vm.dismissOccurrenceNegative()})
        return
    }
    YSheet(word("确认周期账单","定期支払を確認"),{vm.dismissOccurrenceConfirmation()}) {
        val amount=runCatching{Money.parse(d.amount,Currency.valueOf(account.currency)).display()}.getOrNull()
        ThemeAuditPanel(o.name,Modifier.testTag("occurrence-confirmation")) {
            ScheduledBillHero(amount?:word("金额未定","金額未定"),amount!=null,d.date,if(o.amountMinor==null)word("金额未定","金額未定")else if(o.estimated)word("预计金额","予定金額")else word("金额已确认","金額確定"))
            RecordFacts(listOf(word("付款账户","支払口座") to account.name)+
                (if(account.type==AccountType.CREDIT.name)listOf(word("付款方式","支払方法") to (cardPaymentLabel(d.cardPaymentChoice)+if(d.cardPaymentChoice=="INSTALLMENT")" · ${d.cardPaymentPeriods}"else ""))else emptyList())+
                listOf(word("分类","カテゴリ") to s.path(d.categoryId),word("商户","お店") to d.merchant)+
                (if(d.note.isNotBlank())listOf(word("备注","メモ") to d.note)else emptyList()),audit=true)
        }
        if(o.estimated||o.amountMinor==null)YField(word("本次金额","今回の金額")+" · "+account.currency,d.amount,vm::changeOccurrenceAmount,Modifier.testTag("occurrence-confirm-amount"),numeric=true)
        if(c.refreshed)YText(word("资料已变化，请确认重新计算结果。","情報が変わりました。再計算した結果を確認してください。"),12,Modifier.testTag("occurrence-confirm-refreshed"),color=LocalYohaku.current.warm)
        c.issue?.let{YText(localizedRepositoryMessage(it),12,Modifier.testTag("occurrence-confirm-issue"),color=LocalYohaku.current.warm)}
        c.review?.let{review->review.impacts.forEach{EntryImpactPreview(review.snapshot,review.change.event,it,YearMonth.from(today).toString())}}
        if(c.review==null&&c.issue==null)YText(word("正在计算影响…","影響を計算中…"),12)
        YButton(word("确认记账","記録を確定"),{vm.confirmOccurrence()},Modifier.testTag("occurrence-confirm-save"),primary=true,enabled=!busy&&c.review!=null)
        YLink(word("修改后再记","編集して記録"),onEdit,Modifier.testTag("occurrence-confirm-edit"))
    }
}
/** 新建周期账单与换卡时默认一次付；非信用卡没有付款方式。 */
private fun defaultFixedPayment(account:AccountEntity?)=if(account?.type==AccountType.CREDIT.name)CardPaymentChoice.SINGLE.name else null
