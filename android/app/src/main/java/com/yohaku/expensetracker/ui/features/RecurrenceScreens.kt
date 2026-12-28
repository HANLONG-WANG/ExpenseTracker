package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

@Composable internal fun RecurringScreen(s:BookSnapshot,vm:AppViewModel,onConfirm:(OccurrenceEntity)->Unit,onRecord:(EventEntity)->Unit,onAccounts:()->Unit,onCategories:()->Unit,initialMonth:String?=null) {
    val t=LocalYohaku.current
    val today by vm.today.collectAsStateWithLifecycle()
    var month by rememberSaveable(s.book.id){mutableStateOf(initialMonth?:YearMonth.from(today).toString())}
    // Null: closed. Blank: a new one. Anything else is the rule being edited.
    var editor by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var linking by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var saved by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var unknownOpen by rememberSaveable(s.book.id){mutableStateOf(false)}
    val review by vm.occurrenceLinkReview.collectAsStateWithLifecycle()
    val requested by vm.openRecurrence.collectAsStateWithLifecycle()
    LaunchedEffect(requested){requested?.let{id->if(s.recurrences.any{it.id==id})editor=id;vm.openRecurrence.value=null}}
    LaunchedEffect(linking,s.occurrences,s.events){if(linking!=null&&s.pendingOccurrences().none{it.id==linking})linking=null}
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(s.book.id,month,s.recurrences){vm.materializeMonth(s.book.id,month)}
    val hasAccount=s.accounts.any{it.active&&it.type!=AccountType.LOAN.name}
    val hasCategory=s.categories.any{s.categoryEnabled(it.id)&&it.kind==EntryKind.EXPENSE.name}
    YPageHeader(pageName("recurring")){if(hasAccount&&hasCategory)YIconButton("add",word("添加固定支出","固定費を追加"),{editor=""},Modifier.testTag("recurrence-add"))}
    Box(Modifier.fillMaxWidth().testTag("recurring-month")) {MonthChooser(month,{month=it})}
    val currency=Currency.valueOf(s.book.currency)
    val current=month==YearMonth.from(today).toString()
    val pending=s.pendingOccurrences().map{it.id}.toSet()
    val values=s.occurrences.filter{it.scheduledDate.startsWith(month)||(current&&it.id in pending&&it.scheduledDate<month+"-01")}.sortedBy{it.scheduledDate}
    val waiting=values.filter{it.id in pending}
    val processed=values.filter{it.id !in pending}
    var processedOpen by rememberSaveable(s.book.id,month){mutableStateOf(false)}
    var expanded by rememberSaveable(s.book.id,month){mutableStateOf<String?>(null)}
    val overdue=waiting.filter{it.scheduledDate<today.toString()}
    val due=waiting.count{it.scheduledDate==today.toString()}
    val soon=waiting.count{it.scheduledDate>today.toString()&&it.scheduledDate<=today.plusDays(7).toString()}
    val unknown=waiting.filter{it.baseMinor==null}
    val japanese=LocalLanguage.current=="ja"
    fun pendingTotal(rows:List<OccurrenceEntity>)=pendingLabel(currency,
        rows.fold(0L){sum,o->Math.addExact(sum,o.baseMinor?:0L)},rows.count{it.baseMinor==null},japanese)
    if(s.recurrences.isNotEmpty())Panel(Modifier.testTag("recurring-reserve-summary"),contentSpacing=4.dp) {
        @Composable fun reserve() {
            val label=word("待付合计","支払予定の合計")
            Row(verticalAlignment=Alignment.CenterVertically){YText(label,t.type.label,color=t.muted);YInfo(label,word("还没确认付款的固定支出。确认付款，或关联已经记下的支出后，就从这里去掉，不会重复扣。","支払いを確認していない固定費です。確認するか記録済みの支出に関連付けると外れ、二重には引かれません。"))}
            YText(pendingTotal(waiting),t.type.number,number=true,lineHeightMultiplier=1.15f)
            if(unknown.isNotEmpty())YLink(word("${unknown.size} 笔金额未定","${unknown.size} 件 金額未定"),{if(unknown.size==1)editor=unknown.single().recurrenceId else unknownOpen=true},Modifier.testTag("recurring-unknown"),arrow=true)
            if(overdue.isNotEmpty())YText(word("其中逾期 ${overdue.size} 笔","うち期限超過 ${overdue.size} 件")+" · "+pendingTotal(overdue),t.type.label,color=t.warm)
            if(current&&soon>0)YText(word("7 天内 $soon 笔","7日以内 $soon 件"),t.type.label,color=t.muted)
        }
        if(current)RecurringToday(today){reserve()}else reserve()
    }
    fun relink(o:OccurrenceEntity,eventId:String)=vm.execute({vm.haptic(Haptic.Restored)}){check(vm.repository.commitOccurrenceLink(vm.repository.previewOccurrenceLink(s.book.id,o.id,eventId))){"资料已变化，请重新关联 / 情報が変わりました。もう一度関連付けてください"}}
    fun skip(o:OccurrenceEntity)=vm.execute({
        vm.haptic(Haptic.Removed)
        vm.notifyDone(s.book.id,"本期不付「${o.name}」","「${o.name}」は今回払いません"){vm.execute({vm.haptic(Haptic.Restored)}){vm.repository.restoreOccurrence(s.book.id,o.id)}}
    }){vm.repository.cancelOccurrence(s.book.id,o.id)}
    @Composable fun occurrence(o:OccurrenceEntity) {
        val recorded=s.visibleEvents.find{it.id==o.eventId&&it.kind==EntryKind.EXPENSE.name}
        val rule=s.recurrences.first{it.id==o.recurrenceId}
        val inRule=rule.includesScheduledDate(o.scheduledDate,s.activities.find{it.id==rule.activityId})
        val isPending=o.id in pending
        val days=ChronoUnit.DAYS.between(today,LocalDate.parse(o.scheduledDate)).toInt()
        val inlineConfirm=isPending&&(!current||days<=7)
        val status=when {o.status=="CANCELLED"->word("本期不付","今回は払わない");o.status=="WITHDRAWN"->word("已不在安排内","予定の対象外");!isPending->word("已记账","記録済み");o.amountMinor==null->"";o.estimated->word("预计","見込み");else->""}
        val menu=buildList {
            if(isPending) {
                if(!inlineConfirm)add(YMenuItem(word("确认付款","支払を確認"),"confirm-occurrence-${o.id}"){onConfirm(o)})
                add(YMenuItem(word("关联已有支出","既存の支出に関連付け"),"link-occurrence-${o.id}"){linking=o.id})
                add(YMenuItem(word("本期不付","今回は払わない"),"cancel-occurrence-${o.id}"){skip(o)})
            }
            add(YMenuItem(word("编辑固定支出","固定費を編集"),"edit-occurrence-${o.id}"){editor=o.recurrenceId})
        }
        RecurringCard(o.id,o.name,LocalDate.parse(o.scheduledDate),today,s.accounts.find{it.id==o.accountId}?.name.orEmpty(),recorded?.let{s.accountMoney(it).display()}?:o.amountMinor?.let{(if(o.estimated)"≈ " else "")+Money(Currency.valueOf(o.currency),it).display()}?:word("金额未定","金額未定"),recorded!=null||o.amountMinor!=null,status,if(current&&isPending)days else null,busy,
            if(inlineConfirm)({onConfirm(o)})else null,current&&isPending&&days<=0,menu,if(!isPending)({expanded=if(expanded==o.id)null else o.id})else null,expanded==o.id) {
            if(recorded!=null&&s.settlements.any{it.eventId==recorded.id&&!it.confirmed})YText(word("账户入账金额仍待确认","口座の計上額は確認待ち"),12,Modifier.testTag("occurrence-settlement-pending-${o.id}"),color=t.warm)
            if(recorded!=null&&o.estimated)YText(word("原预计 ","元の見込み ")+(o.amountMinor?.let{Money(Currency.valueOf(o.currency),it).display()}?:word("金额未定","金額未定")),12,color=t.muted)
            if(o.status=="CANCELLED") {
                if(inRule)YLink(word("恢复这一期","この回を戻す"),{vm.execute{vm.repository.restoreOccurrence(s.book.id,o.id);vm.haptic(Haptic.Restored)}},Modifier.testTag("restore-occurrence-${o.id}"))
                else YText(word("规则已停用或改了日期，先改回来才能恢复。","停止中か日付が変わっています。元に戻すと復元できます。"),12,color=t.muted)
            }
            if(recorded!=null) {
                YButton(word("查看记录","記録を見る"),{onRecord(recorded)},Modifier.testTag("occurrence-record-${o.id}"))
                YLink(word("解除关联","関連を解除"),{vm.execute({
                    vm.haptic(Haptic.Removed)
                    vm.notifyDone(s.book.id,"已解除关联，账目保留","関連を解除しました。記録は残ります",if(inRule)({relink(o,recorded.id)})else null)
                }){vm.repository.unlinkOccurrence(s.book.id,o.id)}},Modifier.testTag("unlink-occurrence-${o.id}"))
            }
        }
        // Imported or typed in already: linking it is one tap, recording it again would count it twice.
        val match=if(isPending)remember(s,o){s.recordedPaymentFor(o)}else null
        if(match!=null)YStatusLine(word("可能已经记过：","記録済みかもしれません：")+match.merchant.ifBlank{s.path(match.categoryId)}+" · "+match.date.substring(5).replace('-','.')+" · "+s.accountMoney(match).display(),word("关联","関連付け"),{vm.previewOccurrenceLink(s.book.id,o.id,match.id)},Modifier.testTag("occurrence-match-${o.id}"),"occurrence-match-link-${o.id}")
    }
    val dueTitle=when {
        due==0->word("逾期未记账","期限超過の未記録分")
        overdue.isEmpty()->word("今天到期 · $due 笔","今日が期日 · $due 件")
        else->word("已到期 · 今天 $due 笔","期日到来 · 今日 $due 件")
    }
    val groups=if(current)listOf(
        Triple("due",dueTitle,waiting.filter{it.scheduledDate<=today.toString()}),
        Triple("soon",word("7 天内","7日以内"),waiting.filter{it.scheduledDate>today.toString()&&it.scheduledDate<=today.plusDays(7).toString()}),
        Triple("later",word("本月稍后","今月のこの先"),waiting.filter{it.scheduledDate>today.plusDays(7).toString()})
    )else listOf(Triple("pending",word("待付","支払予定"),waiting))
    groups.filter{it.third.isNotEmpty()}.forEach{(tag,title,rows)->
        Column(Modifier.fillMaxWidth().testTag("recurring-group-$tag"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ThemeSection(title,info=if(tag=="due")word("不会自动记账，确认付款后才算进账本。","自動では記録されません。支払を確認すると帳簿に入ります。")else null)
            rows.forEach{occurrence(it)}
        }
    }
    if(processed.isNotEmpty()) {
        val total=processed.mapNotNull{o->s.visibleEvents.find{it.id==o.eventId&&it.kind==EntryKind.EXPENSE.name}}.distinctBy{it.id}.sumOf{it.baseMinor}
        RecurringProcessedHeader(word("已处理","処理済み"),word("${processed.size} 笔","${processed.size} 件")+" · "+Money(currency,total).display(),processedOpen){processedOpen=!processedOpen}
        if(processedOpen)processed.forEach{occurrence(it)}
    }
    if(s.recurrences.isEmpty())YEmpty(word("还没有固定支出","固定費はまだありません"),if(!hasAccount)onAccounts else if(!hasCategory)onCategories else ({editor=""}),
        if(!hasAccount)word("添加付款账户","支払口座を追加")else if(!hasCategory)word("创建支出分类","支出カテゴリを作成")else word("添加固定支出","固定費を追加"))
    else {
        ThemeSection(word("全部固定支出","すべての固定費"))
        YList {
            s.recurrences.sortedWith(compareBy<RecurrenceEntity>{!it.active}.thenBy{it.name}).forEach{rule->RecurrenceRuleRow(s,rule,rule.id==saved){editor=rule.id}}
        }
    }
    if(unknownOpen)YSheet(word("金额未定","金額未定"),{unknownOpen=false}) {
        YList{unknown.forEach{o->YListRow(o.name,Modifier.testTag("recurring-unknown-${o.id}"),note=o.scheduledDate,openLabel=word("填写金额","金額を入力"),onClick={unknownOpen=false;editor=o.recurrenceId})}}
    }
    editor?.let{id->key(id){RecurrenceEditor(s,if(id.isBlank())null else s.recurrences.find{it.id==id},vm,{editor=null}){savedId,rule->
        saved=savedId;editor=null
        vm.notifyDone(s.book.id,if(rule.active)"已保存「${rule.name}」，到期时确认付款才会记账" else "已停用「${rule.name}」",if(rule.active)"「${rule.name}」を保存しました。期日に支払を確認すると記録されます" else "「${rule.name}」を停止しました")
    }}}
    val linkingOccurrence=s.occurrences.find{it.id==linking&&it.id in pending}
    if(linkingOccurrence!=null&&review==null)YSheet(word("哪一笔是这次的付款？","今回の支払いはどれですか"),{linking=null}) {
        val occurrence=linkingOccurrence
        YText(listOf(occurrence.name,occurrence.scheduledDate,occurrence.amountMinor?.let{Money(Currency.valueOf(occurrence.currency),it).display()}?:word("金额未定","金額未定"),s.accounts.first{it.id==occurrence.accountId}.name).joinToString(" · "),t.type.body,Modifier.testTag("occurrence-link-context"))
        // Same amount first, then the days closest to the scheduled one.
        val eligible=remember(s,occurrence){s.visibleEvents.filter{e->e.kind==EntryKind.EXPENSE.name&&s.occurrences.none{it.eventId==e.id&&it.status=="COMPLETED"&&it.id!=occurrence.id}}
            .sortedWith(compareBy<EventEntity>{s.accountMoney(it).let{paid->paid.currency.name!=occurrence.currency||paid.minor!=occurrence.amountMinor}}.thenBy{abs(ChronoUnit.DAYS.between(LocalDate.parse(occurrence.scheduledDate),LocalDate.parse(it.date)))})}
        if(eligible.isEmpty())YEmpty(word("没有可关联的支出","関連付けられる支出がありません"),inline=true)
        else Column(Modifier.fillMaxWidth().testTag("occurrence-link-candidates"),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)){eligible.forEach{e->EventRow(s,e,{vm.previewOccurrenceLink(s.book.id,occurrence.id,e.id)},last=e===eligible.last())}}
    }
}

@Composable private fun RecurrenceRuleRow(s:BookSnapshot,rule:RecurrenceEntity,justSaved:Boolean,onEdit:()->Unit) {
    val view=remember{BringIntoViewRequester()}
    LaunchedEffect(justSaved){if(justSaved){withFrameNanos{};view.bringIntoView()}}
    val activity=s.activities.find{it.id==rule.activityId}
    YListRow(rule.name,Modifier.testTag("recurrence-rule-${rule.id}").bringIntoViewRequester(view),
        value=rule.amountMinor?.let{(if(rule.estimated)"≈ " else "")+Money(Currency.valueOf(rule.currency),it).display()}?:word("金额不定","金額不定"),
        note=listOfNotNull(recurrenceDayText(RecurrenceFrequency.valueOf(rule.frequency),LocalDate.parse(rule.anchorDate)),s.accounts.find{it.id==rule.accountId}?.name,rule.endDate?.let{word("到 $it 为止","$it まで")}).joinToString(" · "),
        status=listOfNotNull(if(justSaved)word("刚刚保存","保存しました")else null,if(rule.active)null else word("已停用","停止中"),activity?.takeIf{it.ended}?.let{word("只在活动期间：","シーン期間のみ：")+shortPeriod(it.startDate,it.endDate)}).joinToString(" · "),
        dim=!rule.active,openLabel=word("编辑","編集"),onClick=onEdit)
}
/** "每月 27 日": when it comes round, from its first date. */
@Composable internal fun recurrenceDayText(frequency:RecurrenceFrequency,anchor:LocalDate)=when(frequency) {
    RecurrenceFrequency.WEEKLY->word("每","毎週")+weekday(anchor)
    RecurrenceFrequency.MONTHLY->word("每月 ${anchor.dayOfMonth} 日","毎月 ${anchor.dayOfMonth} 日")
    RecurrenceFrequency.YEARLY->word("每年 ${anchor.monthValue} 月 ${anchor.dayOfMonth} 日","毎年 ${anchor.monthValue} 月 ${anchor.dayOfMonth} 日")
}

private enum class AmountKind{FIXED,ABOUT,UNKNOWN}
@Composable private fun RecurrenceEditor(s:BookSnapshot,original:RecurrenceEntity?,vm:AppViewModel,onClose:()->Unit,onSaved:(String,RecurrenceInput)->Unit) {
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
    var amountKind by rememberSaveable(s.book.id,original?.id){mutableStateOf(when{original==null->AmountKind.FIXED;original.amountMinor==null->AmountKind.UNKNOWN;original.estimated->AmountKind.ABOUT;else->AmountKind.FIXED}.name)}
    var moreOpen by rememberSaveable(s.book.id,original?.id){mutableStateOf(false)}
    var active by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.active?:true)}
    var activity by rememberSaveable(s.book.id,original?.id){mutableStateOf(original?.activityId)}
    var fixed by rememberSaveable(s.book.id,original?.id,stateSaver=entryFieldsSaver(vm)){mutableStateOf(EntryDraft(merchant=original?.merchant.orEmpty(),merchantId=original?.merchantId,merchantBaseline=original?.let{MerchantBaseline(it.merchant,it.merchantId)},note=original?.note.orEmpty(),cardPaymentChoice=original?.cardPaymentChoice?:if(original==null)defaultFixedPayment(accounts.firstOrNull())else null,cardPaymentPeriods=original?.cardPaymentPeriods?.toString().orEmpty()))}
    GuardFormChanges(name,accountId,categoryId,amount,base,frequency,date,endEnabled,end,amountKind,active,activity)
    GuardFixedFields(s,fixed)
    LaunchedEffect(original?.merchant,original?.merchantId,s.merchants){if(original!=null)fixed=fixed.syncMerchantFields(MerchantBaseline(original.merchant,original.merchantId),s.merchants).clearMissingMerchant(s.merchants)}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val account=accounts.find{it.id==accountId}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val t=LocalYohaku.current
    val unknown=amountKind==AmountKind.UNKNOWN.name
    val targets=remember{FormTargets()}
    val gaps=buildList {
        if(name.isBlank())add(FormGap("name",word("名称","名称")))
        if(!unknown&&account!=null&&(amount.minorOrNull(Currency.valueOf(account.currency))?:0)<=0)add(FormGap("amount",word("金额，或选“不固定”","金額（または「毎回違う」）")))
        if(account==null)add(FormGap("account",word("付款账户","支払口座")))
        if(account?.type==AccountType.CREDIT.name&&fixed.cardPaymentChoice==CardPaymentChoice.INSTALLMENT.name&&(fixed.cardPaymentPeriods.toIntOrNull()?:0)<=0)add(FormGap("payment",word("分期次数","分割回数")))
        if(categories.none{it.id==categoryId})add(FormGap("category",word("分类","カテゴリ")))
    }
    YSheet(if(original==null)word("添加固定支出","固定費を追加")else word("编辑固定支出","固定費を編集"),onClose) {
        YField(word("名称","名称"),name,{name=it},targets.at("name"))
        YField(word("金额","金額")+" · "+(account?.currency?:"—"),if(unknown)"" else amount,{amount=it;if(unknown)amountKind=AmountKind.ABOUT.name},targets.at("amount"),numeric=true,placeholder=if(unknown)word("每次付款时再填","支払うときに入力")else null,inputTag="recurrence-amount")
        YSegments(listOf(AmountKind.FIXED to word("固定","固定"),AmountKind.ABOUT to word("大约","だいたい"),AmountKind.UNKNOWN to word("不固定","毎回違う")),AmountKind.valueOf(amountKind),{amountKind=it.name},tag="recurrence-amount-kind")
        if(unknown)YText(word("还能花的钱里不会先扣掉它。选“大约”填个估计值，就会先留出来。","使える額から先に引かれません。「だいたい」を選んで見込み額を入れると確保されます。"),t.type.label,Modifier.testTag("recurrence-unknown-amount"),color=t.muted)
        else if(account!=null&&account.currency!=s.book.currency)YField(word("折合","換算額")+" · "+s.book.currency,base,{base=it},numeric=true,placeholder=word("留空则预算暂不扣除","空欄なら予算からまだ引きません"),inputTag="recurrence-base")
        YSelect(word("付款账户","支払口座"),accountId,accounts.map{it.id as String? to it.name},{id->
            val next=accounts.first{it.id==id};if(next.currency!=account?.currency){amount="";base=""};accountId=id;fixed=fixed.clearCardPayment().copy(cardPaymentChoice=defaultFixedPayment(next))
        },targets.at("account"),columns=2)
        if(account?.type==AccountType.CREDIT.name)Column(targets.at("payment"),verticalArrangement=Arrangement.spacedBy(14.dp)){FixedPaymentFields(fixed){fixed=it}}
        CategorySelectField(word("分类","カテゴリ"),s.categories,categories,categoryId,{categoryId=it},targets.at("category"))
        YSegments(listOf(RecurrenceFrequency.MONTHLY,RecurrenceFrequency.WEEKLY,RecurrenceFrequency.YEARLY).map{it to frequencyName(it)},RecurrenceFrequency.valueOf(frequency),{frequency=it.name},tag="recurrence-frequency")
        YDateFields(listOf(YDateField("date",word("从哪天开始","開始日")+" · "+recurrenceDayText(RecurrenceFrequency.valueOf(frequency),LocalDate.parse(date)),date,upcoming=true)),owner,{owner=it},{_,value->date=value})
        YDisclosure(word("更多","その他"),moreOpen,{moreOpen=!moreOpen},summary=listOfNotNull(fixed.merchant.ifBlank{null},if(endEnabled)word("到 $end","$end まで")else null,s.activities.find{it.id==activity}?.name,fixed.note.ifBlank{null}).joinToString(" · "),toggleTag="recurrence-more") {
            EntryMerchantInput(s,fixed){fixed=it}
            YField(word("备注","メモ"),fixed.note,{fixed=fixed.copy(note=it)},Modifier.testTag("recurrence-note"),multiline=true)
            YToggle(word("有结束日期","終了日あり"),endEnabled,{owner=null;endEnabled=it})
            if(endEnabled)YDateFields(listOf(YDateField("end",word("结束日期","終了日"),end,upcoming=true)),owner,{owner=it},{_,value->end=value},group="end")
            if(s.features?.activityMode==true)YSelect(word("所属活动","シーン"),activity,listOf(null to word("日常","日常"))+s.availableActivities.map{it.id as String? to it.name},{activity=it})
        }
        if(original!=null)YToggle(word("暂停","停止"),!active,{active=!it},Modifier.testTag("recurrence-paused"),info=word("暂停后不再出现新的待付；已经记的账不变。","停止すると新しい支払予定は出ません。記録済みの支出は変わりません。"))
        FormGapHint(gaps,targets)
        YButton(word("保存","保存"),{
            val capturedName=name;val capturedAccount=accountId;val capturedCategory=categoryId;val capturedAmount=if(unknown)"" else amount;val capturedBase=if(unknown)"" else base
            val capturedFrequency=frequency;val capturedDate=date;val capturedEnd=if(endEnabled)end else null
            val capturedFixed=fixed;val capturedKind=amountKind;val capturedActive=active;val capturedActivity=activity
            var result:Pair<String,RecurrenceInput>?=null
            vm.execute(onSuccess={vm.haptic(Haptic.Done);result?.let{onSaved(it.first,it.second)}}) {
                val selected=accounts.first{it.id==capturedAccount}
                val value=capturedAmount.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(selected.currency))}
                val baseValue=capturedBase.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(s.book.currency))}
                val input=RecurrenceInput(capturedName,selected.id,requireNotNull(capturedCategory),value,baseValue,
                    capturedKind==AmountKind.ABOUT.name,RecurrenceFrequency.valueOf(capturedFrequency),capturedDate,capturedEnd,original?.id,capturedActive,capturedActivity,capturedFixed.merchant,capturedFixed.merchantId,capturedFixed.note,capturedFixed.cardPaymentChoice,capturedFixed.cardPaymentPeriods.toIntOrNull(),merchantBaseline=capturedFixed.merchantBaseline)
                result=vm.repository.saveRecurrence(s.book.id,input) to input
            }
        },Modifier.testTag("recurrence-save"),primary=true,enabled=!busy&&gaps.isEmpty())
    }
}
@Composable internal fun frequencyName(frequency:RecurrenceFrequency)=when(frequency) {
    RecurrenceFrequency.WEEKLY->word("每周","毎週")
    RecurrenceFrequency.MONTHLY->word("每月","毎月")
    RecurrenceFrequency.YEARLY->word("每年","毎年")
}

@Composable internal fun OccurrenceLinkReviewSheet(r:OccurrenceLinkReview,refreshed:Boolean,busy:Boolean,returnToForm:Boolean,onDismiss:()->Unit,onConfirm:()->Unit) {
    val s=r.snapshot
    YSheet(word("关联「${r.occurrence.name}」","「${r.occurrence.name}」に関連付け"),onDismiss) {
        if(refreshed)YText(word("资料已变化，请确认重新计算结果。","情報が変わりました。再計算した結果を確認してください。"),12,color=LocalYohaku.current.warm)
        RecordFacts(listOf(
            word("待付日期","支払予定日") to r.occurrence.scheduledDate,
            word("已有支出","既存の支出") to r.event.merchant.ifBlank{s.path(r.event.categoryId)}+" · "+r.event.date,
            word("金额","金額") to s.accountMoney(r.event).display()
        ),audit=true)
        r.payment?.let{ProjectShares(s,it.changes,it.guests)}
        BudgetChanges(r.before,r.after,Currency.valueOf(s.book.currency))
        YText(word("不会新增支出，也不会再次扣款。","支出の追加も、二重の引き落としもありません。"),LocalYohaku.current.type.body)
        YButton(word("关联","関連付け"),onConfirm,Modifier.testTag("occurrence-link-confirm"),primary=true,enabled=!busy)
        YLink(if(returnToForm)word("返回付款表单","支払フォームに戻る")else word("返回选择","選択に戻る"),onDismiss)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun OccurrenceConfirmationSheet(s:BookSnapshot,c:OccurrenceConfirmation,vm:AppViewModel,onEdit:()->Unit) {
    val o=s.occurrences.first{it.id==c.occurrenceId}
    val d=c.draft
    val t=LocalYohaku.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val account=s.accounts.first{it.id==d.accountId}
    GuardFormChanges(d.amount)
    var effectsOpen by rememberSaveable(o.id){mutableStateOf(false)}
    if(c.confirmingNegative&&c.review!=null) {
        NegativeBalanceSheet(c.review.negativeBalanceChanges(),busy,{vm.confirmOccurrence(negativeAccepted=true)},{vm.dismissOccurrenceNegative()})
        return
    }
    YSheet(o.name,{vm.dismissOccurrenceConfirmation()}) {
        val amount=runCatching{Money.parse(d.amount,Currency.valueOf(account.currency)).display()}.getOrNull()
        val open=o.estimated||o.amountMinor==null
        val targets=remember{FormTargets()}
        val gaps=if(open&&(d.amount.minorOrNull(Currency.valueOf(account.currency))?:0)<=0)listOf(FormGap("amount",word("这次付了多少","今回の支払額")))else emptyList()
        Column(Modifier.fillMaxWidth().testTag("occurrence-confirmation"),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            // An open amount is what this sheet is for, so the field itself takes the place of the figure.
            if(open)YField(word("这次付了多少","今回の支払額")+" · "+account.currency,d.amount,vm::changeOccurrenceAmount,targets.at("amount").testTag("occurrence-confirm-amount"),numeric=true,emphasizeAmount=true,amountSymbol=Currency.valueOf(account.currency).symbol)
            else ScheduledBillHero(amount.orEmpty(),true,d.date,"")
            RecordFacts((if(open)listOf(word("日期","日付") to d.date)else emptyList())+listOf(word("付款账户","支払口座") to account.name)+
                (if(account.type==AccountType.CREDIT.name)listOf(word("付款方式","支払方法") to (cardPaymentLabel(d.cardPaymentChoice)+if(d.cardPaymentChoice=="INSTALLMENT")" · ${d.cardPaymentPeriods}"else ""))else emptyList())+
                listOf(word("分类","カテゴリ") to s.path(d.categoryId))+(if(d.merchant.isNotBlank())listOf(word("商户","お店") to d.merchant)else emptyList())+
                (if(d.note.isNotBlank())listOf(word("备注","メモ") to d.note)else emptyList()),audit=true)
        }
        if(c.refreshed)YText(word("资料已变化，请确认重新计算结果。","情報が変わりました。再計算した結果を確認してください。"),12,Modifier.testTag("occurrence-confirm-refreshed"),color=t.warm)
        if(gaps.isEmpty())c.issue?.let{YText(bilingual(it),12,Modifier.testTag("occurrence-confirm-issue"),color=t.warm)}
        c.review?.let{review->
            TravelChanges(s,review.travelImpacts)
            val balances=review.impacts.flatMap{it.balances}.filter{it.before!=it.after}
            if(balances.isNotEmpty())RecordFacts(balances.map{b->b.account.name+" · "+(if(AccountType.valueOf(b.account.type).debt)word("欠款","借入残高")else word("余额","残高")) to Money(Currency.valueOf(b.account.currency),b.before).display()+" → "+Money(Currency.valueOf(b.account.currency),b.after).display()},total=true)
            YDisclosure(word("其他变化","その他の変化"),effectsOpen,{effectsOpen=!effectsOpen},toggleTag="occurrence-confirm-effects"){review.impacts.forEach{EntryImpactPreview(review.snapshot,review.change.event,it,YearMonth.from(today).toString())}}
        }
        if(c.review==null&&c.issue==null&&amount!=null&&gaps.isEmpty())YText(word("正在计算…","計算中…"),12,color=t.muted)
        YLink(word("修改后再记","編集して記録"),onEdit,Modifier.testTag("occurrence-confirm-edit"))
        SheetDock{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){FormGapHint(gaps,targets);YButton(word("记账","記録する")+(amount?.let{" $it"}?:""),{vm.confirmOccurrence()},Modifier.fillMaxWidth().testTag("occurrence-confirm-save"),primary=true,enabled=!busy&&c.review!=null)}}
    }
}
/** 新建固定支出与换卡时默认一次付；非信用卡没有付款方式。 */
private fun defaultFixedPayment(account:AccountEntity?)=if(account?.type==AccountType.CREDIT.name)CardPaymentChoice.SINGLE.name else null
