package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable private fun EntryFieldColumn(content:@Composable ColumnScope.(MutableState<YDateSelection?>)->Unit) {
    val activeDate=remember{mutableStateOf<YDateSelection?>(null)}
    CompositionLocalProvider(LocalDismissFieldCalendar provides { activeDate.value=null }) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)) { content(activeDate) }
    }
}

/** What still blocks saving, shown beside the field that needs it. */
private enum class EntryIssue { DATE,CATEGORY,AMOUNT,ACCOUNT,ACCOUNT_AMOUNT,BASE_AMOUNT,PAYMENT,TREAT }

internal fun ActivityEntity.paymentRange()=if(ended)LocalDate.parse(startDate)..LocalDate.parse(endDate)else null

@Composable internal fun EntryForm(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onSave:()->Unit,onAccount:()->Unit,onCategory:()->Unit,busy:Boolean,onCancelEdit:()->Unit,onRate:()->Unit={},onPreviewExisting:(String)->Unit={},onExitActivity:()->Unit={},referenceService:ReferenceRates?=null,mediaContent:@Composable ()->Unit={},photoOption:EntryPhotoOption?=null,location:(@Composable ()->EntryLocationState?)?=null,focusAmount:Boolean=false,onAmountFocused:()->Unit={},onSaveTemplate:()->Unit={},onRules:(String)->Unit={},onConvert:()->Unit={},onAddFriend:()->Unit={}) {
    val t=LocalYohaku.current;val eligible=s.entryAccounts(d.kind,d.accountId.takeIf{d.id!=null});val a=eligible.find{it.id==d.accountId};val currency=a?.currency ?: s.book.currency
    val accountCurrency=Currency.valueOf(currency);val bookCurrency=Currency.valueOf(s.book.currency)
    val price=d.priceCurrency(accountCurrency)
    val foreign=price!=accountCurrency
    val activity=s.activities.find{it.id==d.activityId}
    val paymentRange=activity?.paymentRange()
    val outside=activity?.ended==true&&run {
        val original=d.id?.let{s.eventById[it]}
        val treat=if(d.treatEnabled&&original!=null)s.treats.find{it.eventId==original.id}else null
        !activity.permitsPayment(d.date,original?.let{s.activityByEvent[it.id]},original?.date)||
            d.treatEnabled&&!activity.permitsPayment(d.date,treat?.activityId,treat?.date)
    }
    val occurrence=s.occurrences.find{it.id==d.occurrenceId}
    val confirmingOccurrence=occurrence!=null&&d.id==null
    val existingId=d.occurrenceLinkEventId
    var linking by rememberSaveable(d.mediaSession){mutableStateOf(existingId!=null)}
    // A price edit invalidates only the amounts that were converted from it.
    fun changePrice(value:String) {
        val estimated=foreign&&!d.settlementConfirmed&&d.referenceAccountLinked
        onChange(d.copy(amount=value,accountAmount=if(estimated)""else d.accountAmount,baseAmount=if(d.referenceBaseLinked&&(!foreign||estimated))""else d.baseAmount))
    }
    val amountFocus=remember{FocusRequester()};val accountAmountFocus=remember{FocusRequester()};val baseFocus=remember{FocusRequester()}
    val resultHaptic=LocalResultHaptic.current
    var issue by remember(d.mediaSession,d.categoryId,d.amount,d.accountAmount,d.baseAmount,d.accountId,price,d.cardPaymentChoice,d.cardPaymentPeriods,d.cardPaymentMonth,d.date,d.activityId,d.treatEnabled,d.treatFriends,d.treatMode,d.treatWeights){mutableStateOf<EntryIssue?>(null)}
    var attempt by remember{mutableIntStateOf(0)}
    fun positive(text:String,unit:Currency)=runCatching{AmountExpression.money(text,unit).minor>0}.getOrDefault(false)
    fun save() {
        issue=when {
            d.categoryId==null->EntryIssue.CATEGORY
            !positive(d.amount,price)->EntryIssue.AMOUNT
            a==null->EntryIssue.ACCOUNT
            foreign&&!positive(d.accountAmount,accountCurrency)->EntryIssue.ACCOUNT_AMOUNT
            d.exactBaseText(accountCurrency,bookCurrency)==null&&!positive(d.baseAmount,bookCurrency)->EntryIssue.BASE_AMOUNT
            outside->EntryIssue.DATE
            s.cardPaymentGap(d)!=null->EntryIssue.PAYMENT
            d.treatGap(price)!=null->EntryIssue.TREAT
            else->null
        }
        if(issue==null){onSave();return}
        attempt++
        when(issue){EntryIssue.AMOUNT->amountFocus;EntryIssue.ACCOUNT_AMOUNT->accountAmountFocus;EntryIssue.BASE_AMOUNT->baseFocus;else->null}?.requestFocus()
        resultHaptic(Haptic.Error)
    }
    /** A template needs these too, but no amount; the form names them before the template sheet opens. */
    fun saveTemplate() {
        issue=when{d.categoryId==null->EntryIssue.CATEGORY;a==null->EntryIssue.ACCOUNT;s.cardPaymentGap(d)==CardPaymentGap.PERIODS->EntryIssue.PAYMENT;else->null}
        if(issue==null)onSaveTemplate()else {attempt++;resultHaptic(Haptic.Error)}
    }
    @Composable fun missing(kind:EntryIssue,text:String){if(issue==kind)MissingNote(text,"entry-issue",attempt)}
    LaunchedEffect(focusAmount){if(focusAmount){withFrameNanos{};amountFocus.requestFocus();onAmountFocused()}}
    if(confirmingOccurrence) {
        ThemeAuditPanel(occurrence!!.name,Modifier.testTag("occurrence-payment-context")) {
            RecordFacts(listOf(
                word("应付日期","支払予定日") to occurrence.scheduledDate,
                word("原预计金额","元の見込み額") to (occurrence.amountMinor?.let{Money(Currency.valueOf(occurrence.currency),it).display()}?:word("金额未定","金額未定"))
            ),audit=true)
        }
        YTabs(listOf("occurrence-new" to word("新增一笔","新しく記録"),"occurrence-existing" to word("关联已有","既存の記録")),if(linking)"occurrence-existing" else "occurrence-new"){
            linking=it=="occurrence-existing";if(!linking&&existingId!=null)onChange(d.copy(occurrenceLinkEventId=null))
        }
    }
    if(confirmingOccurrence&&linking) {
        OccurrenceLinkChoices(s,d,occurrence!!){onChange(d.copy(occurrenceLinkEventId=it))}
        EntrySaveArea(false,busy,existingId!=null,{existingId?.let(onPreviewExisting)},{},word("预览关联","関連付けを確認"))
        return
    }
    EntrySummary(resolveCategoryIcon(d.categoryId,s.categories).takeIf{d.categoryId!=null},s.path(d.categoryId),onCategory)
    missing(EntryIssue.CATEGORY,word("请选择分类","カテゴリを選択してください"))
    EntryFieldColumn { activeDate ->
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
            YField(word("金额","金額")+" · "+price.name,d.amount,{changePrice(it)},Modifier.focusRequester(amountFocus).testTag("entry-amount"),numeric=true,emphasizeAmount=true,expressionCurrency=price,amountSymbol=if(price.symbol.endsWith(" "))price.name else price.symbol.takeLast(1),
                displayLabel=if(foreign)if(d.kind==EntryKind.INCOME)word("收入金额","収入金額")else word("消费金额","支払金額")else if(!d.settlementConfirmed)word("预计入账金额","計上見込額")else if(confirmingOccurrence)word("实际支付金额","実際の支払額")else word("金额","金額"),
                labelAccessory={EntryCurrencyPicker(price){onChange(changeEntryOriginalCurrency(d,accountCurrency,it))}})
            missing(EntryIssue.AMOUNT,if(d.amount.isBlank())word("请填写金额","金額を入力してください")else word("金额应大于零","金額は0より大きくしてください"))
            if(price!=bookCurrency)d.exactBaseText(accountCurrency,bookCurrency)?.let{text->
                val base=if(text.isBlank())Money(bookCurrency,0)else runCatching{AmountExpression.money(text,bookCurrency)}.getOrNull()
                YText(word("本位币","基準通貨")+" "+(base?.display()?:"—"),12,Modifier.testTag("entry-base-caption"),color=t.muted,number=true)
            }
        }
        val accountLabel=if(d.kind==EntryKind.INCOME)word("到账账户","入金口座") else word("付款账户","支払口座")
        val accounts=eligible.map{it.id as String? to it.name}
        val card=d.kind==EntryKind.EXPENSE&&a?.type==AccountType.CREDIT.name
        if(eligible.isEmpty()) {
            YText(if(d.kind==EntryKind.INCOME)word("还没有到账账户","入金口座がありません") else word("还没有付款账户","支払口座がありません"),14)
            YButton(word("添加第一个账户","最初の口座を追加"),onAccount,primary=true)
        }else if(card)EntryAccountRow(s,d,accountLabel,accounts,onChange)
        else YSelect(accountLabel,d.accountId,accounts,{onChange(s.withEntryAccount(d,it))},columns=2)
        missing(EntryIssue.ACCOUNT,word("请选择账户","口座を選択してください"))
        if(foreign||!d.settlementConfirmed)Box(Modifier.focusRequester(accountAmountFocus)){EntrySettlementFields(d,accountCurrency,bookCurrency,referenceService,onRate,onChange)}
        missing(EntryIssue.ACCOUNT_AMOUNT,word("请填写入账金额","計上額を入力してください"))
        if(d.exactBaseText(accountCurrency,bookCurrency)==null)Box(Modifier.focusRequester(baseFocus)){EntryBaseFields(d,accountCurrency,bookCurrency,referenceService,onChange)}
        missing(EntryIssue.BASE_AMOUNT,word("请填写本位币金额","基準通貨の金額を入力してください"))
        if(card)CardPaymentDetails(s,d,onChange)
        if(issue==EntryIssue.PAYMENT)s.cardPaymentGap(d)?.let{CardPaymentGapNote(it,"entry-issue",attempt){onRules(a!!.id)}}
        if(d.kind==EntryKind.EXPENSE)EntryMerchantInput(s,d,location?.invoke(),onChange)
        else YField(word("名称","名称"),d.merchant,{onChange(d.copy(merchant=it,merchantId=null,merchantManuallyEdited=true))})
        YDateFields(listOf(YDateField("date",if(confirmingOccurrence)word("实际付款日期","実際の支払日")else word("日期","日付"),d.date,allowed=paymentRange))+if(foreign||!d.settlementConfirmed||d.settlementDate!=d.date||d.rateSource=="statement"||d.id!=null)listOf(YDateField("settlementDate",if(d.settlementConfirmed)word("实际入账日","実際の計上日")else word("预计入账日","計上予定日"),d.settlementDate,upcoming=!d.settlementConfirmed))else emptyList(),activeDate.value,{activeDate.value=it},{index,date->
            onChange(if(index=="date")d.copy(date=date,settlementDate=if(d.settlementDate==d.date)date else d.settlementDate)else d.copy(settlementDate=date))
        })
        if(outside)MissingNote(word("请选择活动期间的付款日期","シーン期間内の支払日を選んでください"),"entry-activity-date-error",attempt)
        EntryDateNotice(s,d,onChange,onRules)
        if((s.features?.activityMode==true||d.activityId!=null)&&d.kind==EntryKind.EXPENSE)EntryActivityFields(s,d,price,onChange,onExitActivity,onAddFriend)
        if(issue==EntryIssue.TREAT)d.treatGap(price)?.let{MissingNote(when(it){TreatGap.FRIENDS->word("请选择参与朋友","参加する友達を選択してください");TreatGap.PERCENT->word("请填写每人比例","全員の割合を入力してください");TreatGap.AMOUNTS->word("请填写每人金额，不分摊填 0","全員の金額を入力してください。負担なしは 0")},"entry-issue",attempt)}
        mediaContent()
        val noBudget=word("不计入预算","予算に含めない")
        EntryNotes(d.id,d.note,{onChange(d.copy(note=it))},listOfNotNull(noBudget.takeIf{d.budgetExcluded},d.cardBillingMonth?.takeIf{card}?.let{word("归属 $it 期","$it 締め")}),photoOption) {
            if(d.kind==EntryKind.EXPENSE)BudgetExcludedToggle(d.budgetExcluded,topDivider=false){onChange(d.copy(budgetExcluded=it))}
            if(card)CardBillingMonthField(s,d,onChange)
        }
        // Docked in the sheet footer normally; inline while the keyboard is up.
        val saveAmount=runCatching{AmountExpression.money(d.amount,price)}.getOrNull()?.takeIf{it.minor>0}?.display()
        val effect=if(confirmingOccurrence) {
            val planned=occurrence!!.baseMinor?.let{Money(bookCurrency,it).display()}
            when {
                planned==null->word("将从待付中移除","支払い待ちから外します")
                occurrence.estimated->word("将解除约 $planned 的预留","約 $planned の確保を解除します")
                else->word("将解除 $planned 的预留","$planned の確保を解除します")
            }
        }else null
        val action=when {
            d.statementOrigin!=null->word("预览并保存","確認して保存")
            confirmingOccurrence&&!d.settlementConfirmed->word("记录消费","支出を記録")
            confirmingOccurrence->word("确认付款","支払いを確認")
            else->null
        }
        EntrySaveArea(d.id!=null,busy,eligible.isNotEmpty(),{save()},onCancelEdit,action,saveAmount,d.date,afterSaveLabel=effect)
        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
            if(d.id==null&&d.occurrenceId==null&&d.kind in listOf(EntryKind.EXPENSE,EntryKind.INCOME))YLink(word("存为模板","テンプレートに保存"),{saveTemplate()},Modifier.testTag("entry-save-template"))
            else if(d.id!=null&&d.statementOrigin==null)YLink(word("改为转账","振替に変更"),onConvert,Modifier.testTag("entry-convert-transfer"))
        }
    }
}

/** Activity, its reserve and the treat split; leaving the recording mode sits beside the activity itself. */
@Composable private fun EntryActivityFields(s:BookSnapshot,d:EntryDraft,price:Currency,onChange:(EntryDraft)->Unit,onExitActivity:()->Unit,onAddFriend:()->Unit) {
    Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        YSelect(word("活动","シーン"),d.activityId,listOf(null to word("日常","日常"))+s.activities.filter{it.deletedAt==null||d.id!=null&&it.id==d.activityId}.map{it.id as String? to (it.name+if(it.deletedAt!=null)word(" · 已删除，计入日常","・削除済み、日常に計上")else "")},{onChange(d.copy(activityId=it,moveParties=null,travelPayment=null,reserveId=null,reserveAmount="",treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap()))},Modifier.weight(1f))
        if(s.features?.activeActivityId!=null)YIconAction("close",word("退出活动记录模式","シーンの記録モードを終了"),onExitActivity,Modifier.padding(top=22.dp).testTag("entry-exit-activity"))
    }
    d.activityId?.let{activityId->
        val choices=s.reserves.filter{it.activityId==activityId&&(it.id==d.reserveId||it.active&&s.reserveRemaining(it,d.id)>0)}
        if(choices.isNotEmpty()) {
            YSelect(word("使用预留","確保を使用"),d.reserveId,listOf(null to word("不使用","使用しない"))+choices.map{it.id as String? to it.name+" · "+Money(Currency.valueOf(s.book.currency),s.reserveRemaining(it,d.id)).display()},{onChange(d.copy(reserveId=it,reserveAmount=""))})
            if(d.reserveId!=null)YField(word("使用金额","使用額"),d.reserveAmount,{onChange(d.copy(reserveAmount=it))},numeric=true,placeholder=word("本次支出","今回の支出額"))
        }
        if(d.travelPayment?.followShares==true)return@let
        YToggle(word("我请客，记录朋友份额","ごちそうした分を記録"),d.treatEnabled,{onChange(d.copy(treatEnabled=it))},info=word("整笔支出只记一次，朋友的份额只用来算你们之间的往来。","支出は全額を1回だけ記録し、友達の分はやり取りの計算にだけ使います。"))
        val switchMode=rememberSplitSwitch(activityId,d.treatMode,d.treatWeights,d.treatFriends){mode,values->
            onChange(d.copy(treatMode=mode,treatWeights=values))
        }
        if(d.treatEnabled)TreatSplitFields(s,activityId,price,d.treatFriends,d.treatMode,d.treatWeights,
            {ids,values->onChange(d.copy(treatFriends=ids,treatWeights=values))},switchMode,{onChange(d.copy(treatWeights=it))},total=runCatching{AmountExpression.money(d.amount,price)}.getOrNull()?.takeIf{it.minor>0},treatId=d.id?.let{id->s.treats.find{it.eventId==id}?.id},onAddFriend=onAddFriend.takeIf{s.activities.any{it.id==activityId&&it.deletedAt==null}})
    }
}

/** Expenses that may already be this payment, nearest to the planned day first. */
@Composable private fun OccurrenceLinkChoices(s:BookSnapshot,d:EntryDraft,occurrence:OccurrenceEntity,onSelect:(String)->Unit) {
    var query by rememberSaveable(d.mediaSession){mutableStateOf("")}
    val day=LocalDate.parse(occurrence.scheduledDate)
    val linked=s.occurrences.filter{it.status=="COMPLETED"&&it.id!=d.occurrenceId}.mapNotNull{it.eventId}.toSet()
    val all=remember(s.visibleEvents,linked,day){s.visibleEvents.filter{it.kind==EntryKind.EXPENSE.name&&it.id !in linked}.sortedBy{kotlin.math.abs(ChronoUnit.DAYS.between(day,LocalDate.parse(it.date)))}}
    val matches=all.filter{e->query.isBlank()||listOf(e.merchant,s.path(e.categoryId),e.date,s.accountMoney(e).display()).any{normalizedSearchText(it).contains(normalizedSearchText(query))}}
    var shown by rememberSaveable(d.mediaSession,query){mutableIntStateOf(30)}
    if(all.isNotEmpty())YSearch(word("搜索支出","支出を検索"),query,{query=it})
    if(matches.isEmpty())YEmpty(if(all.isEmpty())word("还没有可关联的支出","関連付けられる支出がありません")else word("没有匹配的支出","一致する支出がありません"))
    Column(Modifier.selectableGroup().testTag("occurrence-link-choices")) {
        matches.take(shown).forEach{e->EntryChoiceRow(e.merchant.ifBlank{s.path(e.categoryId)},e.date+" · "+s.accounts.firstOrNull{it.id==e.accountId}?.name.orEmpty(),s.accountMoney(e).display(),e.id==d.occurrenceLinkEventId,{onSelect(e.id)},Modifier.testTag("occurrence-link-${e.id}"))}
        if(matches.size>shown)YLink(word("继续显示，还有 ${matches.size-shown} 笔","さらに表示（残り ${matches.size-shown} 件）"),{shown+=30},Modifier.testTag("occurrence-link-more"),arrow=false)
    }
}

@Composable internal fun entryKindName(kind:EntryKind)=when(kind){
    EntryKind.EXPENSE->word("支出","支出")
    EntryKind.INCOME->word("收入","収入")
    EntryKind.TRANSFER->word("转账","振替")
    EntryKind.REPAYMENT->word("还款","返済")
    EntryKind.BORROWING->word("借入","借入")
    EntryKind.REFUND->word("退款","返金")
}

/** Same payment context above the category picker and amount, including while the IME is open. */
@Composable internal fun EntryDestination(s:BookSnapshot,d:EntryDraft,onDate:()->Unit) {
    val t=LocalYohaku.current
    val destination=s.activities.find{it.id==d.activityId}?.name?:word("日常","日常")
    Row(Modifier.fillMaxWidth().testTag("entry-destination").padding(top=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(destination,if(t.id=="journal")16 else 14,Modifier.weight(1f),color=t.accent,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        YLink(d.date,onDate,Modifier.testTag("entry-payment-date"),arrow=true)
    }
}

@Composable internal fun EntryPaymentDate(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onDismiss:()->Unit) {
    val activity=s.activities.find{it.id==d.activityId}
    val label=word("付款日期","支払日")
    fun pick(date:String) {
        onChange(d.copy(date=date,settlementDate=if(d.settlementDate==d.date)date else d.settlementDate))
        onDismiss()
    }
    YSheet(label,onDismiss) {
        if(activity!=null) {
            YText(activity.name+" · "+shortPeriod(activity.startDate,activity.endDate),LocalYohaku.current.type.label)
            YActionRow {
                YButton(word("开始日","開始日"),{pick(activity.startDate)},Modifier.testTag("entry-activity-start"))
                if(activity.startDate!=activity.endDate)YButton(word("结束日","終了日"),{pick(activity.endDate)})
            }
        }
        FieldCalendar(YDateField("date",label,d.date,allowed=activity?.paymentRange()),{_,value->pick(value)},onDismiss)
    }
}
