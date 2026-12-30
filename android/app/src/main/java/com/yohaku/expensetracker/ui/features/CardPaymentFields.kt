package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.db.FinancialRuleEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.EntryDraft
import com.yohaku.expensetracker.domain.model.EntryKind
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.haptics.LocalHaptics
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth

@Composable internal fun cardPaymentLabel(value:String?)=when(value){
    "SINGLE"->word("一次付","一括払い")
    "BONUS"->word("奖金月一次付","ボーナス一括")
    "DEFERRED"->word("指定月一次付","指定月一括")
    "INSTALLMENT"->word("分期","分割払い")
    "REVOLVING"->word("循环还款","リボ払い")
    "ACCOUNT_RULE"->word("采用本卡自动循环还款设置","カードの自動リボ設定を適用")
    else->word("未确认","未確認")
}
internal fun BookSnapshot.withCardPaymentChoice(d:EntryDraft,choice:String?):EntryDraft {
    val next=d.copy(cardPaymentChoice=choice,cardPaymentRecheck=false,cardPaymentPeriods=if(choice=="INSTALLMENT")d.cardPaymentPeriods else "")
    return if(statementMonthMode(next)==null)next.copy(cardBillingMonth=null)else next
}
@Composable internal fun cardPaymentOptions()=CardPaymentChoice.entries.map{it.name as String? to cardPaymentLabel(it.name)}+listOf(null to word("未确认","未確認"))
@Composable internal fun cardPaymentInfo()=word("记录平台当前的付款方式，不确定时选“未确认”；在这里选择不会替你向发卡方办理变更。","カード会社での現在の支払方法を記録します。不明なら「未確認」を選び、ここで選んでもカード会社の手続きは行われません。")
@Composable private fun cardPaymentField()=word("平台当前付款方式","現在の支払方法")
/** The method as its own field, for forms whose account sits elsewhere. */
@Composable internal fun CardPaymentFields(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit) {
    YSelect(cardPaymentField(),d.cardPaymentChoice,cardPaymentOptions(),{onChange(s.withCardPaymentChoice(d,it))},Modifier.testTag("card-payment-choice"),displayLabel=word("付款方式","支払方法"),info=cardPaymentInfo())
    CardPaymentDetails(s,d,onChange)
}
/** What the chosen payment method still needs; the method itself is picked beside the account. */
@Composable internal fun CardPaymentDetails(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit) {
    if(s.statementMonthMode(d)!=null)d.cardBillingMonth?.let{RecordFacts(listOf(word("账单月","請求月") to it))}
    if(d.id!=null&&d.cardPaymentChoice=="ACCOUNT_RULE")YToggle(word("用现在的卡片设置重新计算","現在のカード設定で計算し直す"),d.cardPaymentRecheck,{onChange(d.copy(cardPaymentRecheck=it))},Modifier.testTag("card-payment-recheck"))
    if(d.cardPaymentChoice=="INSTALLMENT")YField(word("分期次数","分割回数"),d.cardPaymentPeriods,{onChange(d.copy(cardPaymentPeriods=it))},Modifier.testTag("card-payment-periods"),numeric=true)
    if(d.cardPaymentChoice=="DEFERRED") {
        DeferredMonthField(s,d,Modifier.testTag("card-payment-month")){onChange(d.copy(cardPaymentMonth=it))}
        FeeField(word("手续费","手数料"),d.cardPaymentFee,{onChange(d.copy(cardPaymentFee=it))})
    }
}

@Composable internal fun DeferredMonthField(s:BookSnapshot,d:EntryDraft,modifier:Modifier=Modifier,onMonth:(String)->Unit) {
    val first=remember(s.cardRules,d.accountId,d.date){s.firstDeferredMonth(d)}?:YearMonth.from(LocalDate.parse(d.date))
    val selected=d.selectedPaymentMonth(first)
    val label=word("付款月","支払月")
    var open by remember(first){mutableStateOf(false)}
    Column(modifier.fillMaxWidth()) {
        YSelectTrigger(label,open,{open=!open}){
            YText(selected?.let{trendLabel(it.toString())}?:word("选择","選択"),LocalYohaku.current.type.body,Modifier.weight(1f))
        }
        if(open){
            var year by remember{mutableIntStateOf((selected?:first).year)}
            val haptics=LocalHaptics.current
            fun shift(by:Int){haptics.perform(Haptic.Step);year+=by}
            val menu=remember{BringIntoViewRequester()}
            LaunchedEffect(year){withFrameNanos{};menu.bringIntoView()}
            Column(Modifier.bringIntoViewRequester(menu)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    YIconButton("previous",word("上一年","前年"),{shift(-1)},Modifier.testTag("payment-year-previous"),enabled=year>first.year)
                    MonthTitle("${year}年")
                    YIconButton("next",word("下一年","翌年"),{shift(1)},Modifier.testTag("payment-year-next"))
                }
                val start=if(year==first.year)first.monthValue else 1
                val options=(start..12).map{YearMonth.of(year,it) to "${it}月"}
                ThemedSelectMenu(label,selected,options,{month->open=false;onMonth(month.toString())},columns=2)
            }
        }
    }
}
/** Account and payment method share one row; whichever is open owns the menu below both. */
@Composable internal fun EntryAccountRow(s:BookSnapshot,d:EntryDraft,label:String,accounts:List<Pair<String?,String>>,onChange:(EntryDraft)->Unit) {
    var open by remember{mutableStateOf<String?>(null)}
    val menu=remember{BringIntoViewRequester()}
    LaunchedEffect(open){if(open!=null){withFrameNanos{};menu.bringIntoView()}}
    val payment=cardPaymentField();val shown=word("付款方式","支払方法");val options=cardPaymentOptions()
    @Composable fun RowScope.value(text:String)=YText(text,LocalYohaku.current.type.body,Modifier.weight(1f),lineHeightMultiplier=1.4f,cssLineBox=true,maxLines=2,overflow=TextOverflow.Ellipsis)
    Column {
        val gap=Arrangement.spacedBy(12.dp)
        Row(Modifier.padding(bottom=selectLabelGap()),horizontalArrangement=gap,verticalAlignment=Alignment.CenterVertically) {
            FieldLabel(label,Modifier.weight(1f))
            FieldLabel(shown,Modifier.weight(1f),info=cardPaymentInfo())
        }
        Row(horizontalArrangement=gap) {
            Box(Modifier.weight(1f).testTag("select-field-$label")) {
                SelectValue(label,open=="account",{open=if(open=="account")null else "account"}){value(accounts.firstOrNull{it.first==d.accountId}?.second.orEmpty())}
            }
            Box(Modifier.weight(1f).testTag("card-payment-choice")) {
                SelectValue(payment,open=="payment",{open=if(open=="payment")null else "payment"}){value(options.first{it.first==d.cardPaymentChoice}.second)}
            }
        }
        when(open) {
            "account"->ThemedSelectMenu(label,d.accountId,accounts,{open=null;onChange(s.withEntryAccount(d,it))},Modifier.bringIntoViewRequester(menu),columns=2)
            "payment"->ThemedSelectMenu(payment,d.cardPaymentChoice,options,{open=null;onChange(s.withCardPaymentChoice(d,it))},Modifier.bringIntoViewRequester(menu),shown)
        }
    }
}
/** A purchase dated before the account's opening day or its card rule: say which day, and offer the place that fixes it. */
@Composable internal fun EntryDateNotice(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onRules:(String)->Unit) {
    val accountId=d.accountId?:return
    val account=s.accounts.firstOrNull{it.id==accountId}?:return
    if(d.kind!=EntryKind.TRANSFER&&(d.date<=account.openingDate||d.historicalIncluded))HistoricalOpeningToggle(account.openingDate,d.historicalIncluded){onChange(d.copy(historicalIncluded=it))}
    if(d.historicalIncluded)return
    if(d.cardPaymentChoice=="INSTALLMENT"){
        val count=d.cardPaymentPeriods.toIntOrNull()
        val issue=remember(s.accounts,s.cardRules,accountId,d.date,count){
            count?.takeIf{it>0}?.let{s.installmentIssue(accountId,d.date,it)}
        }
        if(issue!=null&&issue!="CARD_RULE_STARTS_LATER"){
            Column(Modifier.testTag("entry-installment-gap")) {
                YText(cashIssue(issue),13,color=LocalYohaku.current.warm)
                YLink(word("分期设置","分割払いの設定"),{onRules(accountId)},Modifier.testTag("entry-installment-rules"))
            }
        }
    }
    val gap=s.entryDateGap(accountId,d.date,d.cardPaymentChoice)?:return
    val t=LocalYohaku.current
    Column(Modifier.testTag("entry-date-gap"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        gap.openingDate?.let{YText(word("早于「${account.name}」的期初日 $it，保存后仍会改变余额。","「${account.name}」の期首日 $it より前です。保存すると残高が変わります。"),12,color=t.warm)}
        gap.ruleStart?.let{
            YText(word("账单日与扣款日从 $it 起生效，这笔不会进入扣款预测。","締日と引落日は $it から有効です。この支出は引落予測に入りません。"),12,color=t.warm)
            YLink(word("修改生效日","適用日を変更"),{onRules(accountId)},Modifier.testTag("entry-open-rules"))
        }
    }
}
@Composable internal fun ReviewedCardPayment(s:BookSnapshot,event:EventEntity) {
    val account=s.accounts.firstOrNull{it.id==event.accountId}?:return
    if(account.type!="CREDIT"||event.kind !in listOf("EXPENSE","TRANSFER"))return
    val periods=event.cardPaymentPeriods
    val payment=cardPaymentLabel(event.cardPaymentChoice)
    val label=if(periods!=null)payment+word(" · $periods 期"," · $periods 回") else payment
    RecordFacts(listOf(word("付款方式","支払方法") to label),audit=true)
    if(event.cardPaymentChoice!="INSTALLMENT"||periods==null||event.historicalIncluded)return
    val issue=remember(s.accounts,s.cardRules,event){s.installmentIssue(account.id,event.date,periods)}
    YStatusTag(if(issue==null)word("分期规则已匹配","分割条件に一致")else cashIssue(issue),
        Modifier.testTag("entry-review-installment"),warning=issue!=null)
}

@Composable internal fun CardPaymentFacts(e:EventEntity,rule:FinancialRuleEntity?=null,accountCurrency:String=e.currency) {
    if(e.cardPaymentChoice==null)return
    val chosen=cardPaymentLabel(e.cardPaymentChoice)
    val used=cardPaymentLabel(e.cardPaymentMode)
    val method=word("付款方式","支払方法")
    val versioned=e.cardPaymentChoice in listOf("ACCOUNT_RULE","BONUS","DEFERRED")
    val shown=when {
        chosen==used->chosen
        e.cardPaymentChoice=="ACCOUNT_RULE"->word("自动设置","自動設定")+" → "+used
        else->"$chosen → $used"
    }
    RecordFacts(listOfNotNull(method to shown,(word("计算条件","計算条件") to word("尚未匹配规则","条件は未確定")).takeIf{versioned&&rule==null},
        e.cardPaymentPeriods?.let{word("分期次数","分割回数") to it.toString()}),
        info=if(versioned&&rule!=null)mapOf(method to word("按消费时的第 ${rule.version} 版设置（${rule.effectiveFrom} 起），之后修改不影响这笔。","利用時の第 ${rule.version} 版（${rule.effectiveFrom} から）で計算し、後の変更はこの記録に影響しません。"))else emptyMap())
    e.cardBillingMonth?.let{RecordFacts(listOf(word("账单月","請求月") to it))}
    e.cardPaymentMonth?.let{RecordFacts(listOf(word("付款月","支払月") to trendLabel(it)))}
    if(e.cardPaymentChoice=="DEFERRED")RecordFacts(listOf(word("手续费","手数料") to (e.cardPaymentFeeMinor?.let{com.yohaku.expensetracker.domain.model.Money(com.yohaku.expensetracker.domain.model.Currency.valueOf(accountCurrency),it).display()}?:word("未知","不明"))))
}

/** Statement-month override for a card purchase the issuer posts in a later cycle. Empty follows the purchase date. */
@Composable internal fun CardBillingMonthField(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit) {
    val accountId=d.accountId ?: return
    // Other payment choices have no single statement month; saving them drops the value.
    val mode=s.statementMonthMode(d) ?: return
    val byDate=s.cardRules.ruleBillingMonth(accountId,d.date,mode)
    val anchor=byDate ?: YearMonth.from(LocalDate.parse(d.date))
    val months=((-1L..2L).map{anchor.plusMonths(it).toString()}+listOfNotNull(d.cardBillingMonth)).distinct().sorted()
    YSelect(word("账单月","請求月"),d.cardBillingMonth,
        listOf(null as String? to (word("自动","自動")+(byDate?.let{" · $it"}?:"")))+months.map{it as String? to it},
        {onChange(d.copy(cardBillingMonth=it))},Modifier.testTag("card-billing-month"),columns=2,
        info=word("入账较晚时，选择原账单上的结账月份。","計上が遅れたときは、元の明細の締め月を選びます。"))
}
