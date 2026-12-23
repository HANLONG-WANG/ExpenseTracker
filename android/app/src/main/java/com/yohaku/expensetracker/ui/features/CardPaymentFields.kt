package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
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
    else->word("尚未确认","未確認")
}
internal fun BookSnapshot.withCardPaymentChoice(d:EntryDraft,choice:String?):EntryDraft {
    val next=d.copy(cardPaymentChoice=choice,cardPaymentRecheck=false,cardPaymentPeriods=if(choice=="INSTALLMENT")d.cardPaymentPeriods else "")
    return if(statementMonthMode(next)==null)next.copy(cardBillingMonth=null)else next
}
@Composable internal fun cardPaymentOptions()=CardPaymentChoice.entries.map{it.name as String? to cardPaymentLabel(it.name)}+listOf(null to word("尚未确认 · 尚未排期","未確認・支払日未定"))
@Composable internal fun cardPaymentInfo()=word("记录平台当前的付款方式，不确定时选“尚未确认”；在这里选择不会替你向发卡方办理变更。","カード会社での現在の支払方法を記録します。不明なら「未確認」を選び、ここで選んでもカード会社の手続きは行われません。")
@Composable private fun cardPaymentField()=word("平台当前付款方式","現在の支払方法")
/** The method as its own field, for forms whose account sits elsewhere. */
@Composable internal fun CardPaymentFields(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit) {
    YSelect(cardPaymentField(),d.cardPaymentChoice,cardPaymentOptions(),{onChange(s.withCardPaymentChoice(d,it))},Modifier.testTag("card-payment-choice"),displayLabel=word("付款方式","支払方法"),info=cardPaymentInfo())
    CardPaymentDetails(s,d,onChange)
}
/** What the chosen payment method still needs; the method itself is picked beside the account. */
@Composable internal fun CardPaymentDetails(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit) {
    if(s.statementMonthMode(d)!=null)d.cardBillingMonth?.let{RecordFacts(listOf(word("实际归属账期","実際の請求締め月") to it))}
    if(d.id!=null&&d.cardPaymentChoice=="ACCOUNT_RULE")YToggle(word("重新核对本次自动方式","今回の自動方式を再確認"),d.cardPaymentRecheck,{onChange(d.copy(cardPaymentRecheck=it))},Modifier.testTag("card-payment-recheck"))
    if(d.cardPaymentChoice=="INSTALLMENT")YField(word("分期次数","分割回数"),d.cardPaymentPeriods,{onChange(d.copy(cardPaymentPeriods=it))},Modifier.testTag("card-payment-periods"),numeric=true)
    if(d.cardPaymentChoice=="DEFERRED") {
        YField(word("付款月","支払月"),d.cardPaymentMonth,{onChange(d.copy(cardPaymentMonth=it))},Modifier.testTag("card-payment-month"),placeholder="YYYY-MM")
        YField(word("手续费","手数料"),d.cardPaymentFee,{onChange(d.copy(cardPaymentFee=it))},numeric=true,placeholder=word("未知可留空，没有填 0","不明なら空欄、無料は 0"))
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
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).testTag("select-field-$label")){YSelectTrigger(label,open=="account",{open=if(open=="account")null else "account"}){value(accounts.firstOrNull{it.first==d.accountId}?.second.orEmpty())}}
            Column(Modifier.weight(1f).testTag("card-payment-choice")){YSelectTrigger(payment,open=="payment",{open=if(open=="payment")null else "payment"},shown,cardPaymentInfo()){value(options.first{it.first==d.cardPaymentChoice}.second)}}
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
    val gap=s.entryDateGap(accountId,d.date,d.cardPaymentChoice)?:return
    val t=LocalYohaku.current
    Column(Modifier.testTag("entry-date-gap"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        gap.openingDate?.let{YText(word("早于「${account.name}」的期初日 $it，保存后仍会改变余额。","「${account.name}」の期首日 $it より前です。保存すると残高が変わります。"),12,color=t.warm)}
        gap.ruleStart?.let{
            YText(word("本卡的付款规则从 $it 起生效，这笔不会进入扣款预测。","このカードの支払条件は $it から有効です。この支出は引落予測に入りません。"),12,color=t.warm)
            YLink(word("查看本卡规则","カードの支払条件を見る"),{onRules(accountId)},Modifier.testTag("entry-open-rules"))
        }
    }
}
@Composable internal fun CardPaymentFacts(e:EventEntity,rule:FinancialRuleEntity?=null,accountCurrency:String=e.currency) {
    if(e.cardPaymentChoice==null)return
    RecordFacts(listOf(word("记录的付款方式","記録した支払方法") to cardPaymentLabel(e.cardPaymentChoice))+listOfNotNull(if(cardPaymentLabel(e.cardPaymentMode)!=cardPaymentLabel(e.cardPaymentChoice))word("采用的方式","適用した方式") to cardPaymentLabel(e.cardPaymentMode)else null,e.cardPaymentPeriods?.let{word("分期次数","分割回数") to it.toString()}))
    e.cardBillingMonth?.let{RecordFacts(listOf(word("实际归属账期","実際の請求締め月") to it))}
    e.cardPaymentMonth?.let{RecordFacts(listOf(word("付款月","支払月") to it))}
    if(e.cardPaymentChoice=="DEFERRED")RecordFacts(listOf(word("手续费","手数料") to (e.cardPaymentFeeMinor?.let{com.yohaku.expensetracker.domain.model.Money(com.yohaku.expensetracker.domain.model.Currency.valueOf(accountCurrency),it).display()}?:word("未知","不明"))))
    val version=word("采用规则版本","適用した条件の版")
    if(e.cardPaymentChoice in listOf("ACCOUNT_RULE","BONUS","DEFERRED"))RecordFacts(listOf(version to (rule?.let{"v${it.version} · ${it.effectiveFrom}"}?:word("尚未匹配规则","条件は未確定"))),info=mapOf(version to word("保留消费时采用的版本，之后修改规则不会重写这笔记录。","利用時に適用した版を保持します。後で条件を変えてもこの記録は変わりません。")))
}

/** Statement-month override for a card purchase the issuer posts in a later cycle. Empty follows the purchase date. */
@Composable internal fun CardBillingMonthField(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit) {
    val accountId=d.accountId ?: return
    // Other payment choices have no single statement month; saving them drops the value.
    val mode=s.statementMonthMode(d) ?: return
    val byDate=s.cardRules.ruleBillingMonth(accountId,d.date,mode)
    val anchor=byDate ?: YearMonth.from(LocalDate.parse(d.date))
    val months=((-1L..2L).map{anchor.plusMonths(it).toString()}+listOfNotNull(d.cardBillingMonth)).distinct().sorted()
    YSelect(word("归属账单月","請求締め月"),d.cardBillingMonth,
        listOf(null as String? to (word("按消费日","利用日どおり")+(byDate?.let{" · $it"}?:"")))+months.map{it as String? to word("$it 期","$it 締め")},
        {onChange(d.copy(cardBillingMonth=it))},Modifier.testTag("card-billing-month"),columns=2,
        info=word("原件把这笔列在下一期时，选原件上的结账月。已与原件对上的以原件为准。","原本で翌期に載っている場合は、原本の締め月を選びます。照合済みの利用は原本に従います。"))
}
