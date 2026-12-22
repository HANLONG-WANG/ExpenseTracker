package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.db.FinancialRuleEntity
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.CardPaymentChoice
import com.yohaku.expensetracker.data.repository.ruleBillingMonth
import com.yohaku.expensetracker.data.repository.statementMonthMode
import com.yohaku.expensetracker.domain.model.EntryDraft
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
@Composable internal fun CardPaymentFields(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit) {
    if(s.statementMonthMode(d)!=null)d.cardBillingMonth?.let{RecordFacts(listOf(word("实际归属账期","実際の請求締め月") to it))}
    YSelect(word("平台当前付款方式","現在の支払方法"),d.cardPaymentChoice,CardPaymentChoice.entries.map{it.name as String? to cardPaymentLabel(it.name)}+listOf(null to word("尚未确认 · 尚未排期","未確認・支払日未定")),{choice->
        val next=d.copy(cardPaymentChoice=choice,cardPaymentRecheck=false,cardPaymentPeriods=if(choice=="INSTALLMENT")d.cardPaymentPeriods else "")
        onChange(if(s.statementMonthMode(next)==null)next.copy(cardBillingMonth=null)else next)
    },Modifier.testTag("card-payment-choice"))
    if(d.id!=null&&d.cardPaymentChoice=="ACCOUNT_RULE")YToggle(word("明确重新核对本次自动方式","今回の自動方式を再確認"),d.cardPaymentRecheck,{onChange(d.copy(cardPaymentRecheck=it))},Modifier.testTag("card-payment-recheck"))
    if(d.cardPaymentChoice=="INSTALLMENT")YField(word("分期次数","分割回数"),d.cardPaymentPeriods,{onChange(d.copy(cardPaymentPeriods=it))},Modifier.testTag("card-payment-periods"),numeric=true)
    if(d.cardPaymentChoice=="DEFERRED") {
        YField(word("付款月（YYYY-MM）","支払月（YYYY-MM）"),d.cardPaymentMonth,{onChange(d.copy(cardPaymentMonth=it))},Modifier.testTag("card-payment-month"))
        YField(word("手续费 / 未知留空，无费用填 0","手数料・不明は空欄、無料は0"),d.cardPaymentFee,{onChange(d.copy(cardPaymentFee=it))},numeric=true)
    }
    YText(word("记录平台当前方式，未确认可留空；预测不代表已办理变更。","現在の方式を記録。未確認は未選択のままにし、予測と手続き済みの変更を区別します。"),11,color=LocalYohaku.current.muted)
}
@Composable internal fun CardPaymentFacts(e:EventEntity,rule:FinancialRuleEntity?=null,accountCurrency:String=e.currency) {
    if(e.cardPaymentChoice==null)return
    RecordFacts(listOf(word("记录的付款方式","記録した支払方法") to cardPaymentLabel(e.cardPaymentChoice),word("采用的方式","適用した方式") to cardPaymentLabel(e.cardPaymentMode))+listOfNotNull(e.cardPaymentPeriods?.let{word("分期次数","分割回数") to it.toString()}))
    e.cardBillingMonth?.let{RecordFacts(listOf(word("实际归属账期","実際の請求締め月") to it))}
    e.cardPaymentMonth?.let{RecordFacts(listOf(word("付款月","支払月") to it))}
    if(e.cardPaymentChoice=="DEFERRED")RecordFacts(listOf(word("手续费","手数料") to (e.cardPaymentFeeMinor?.let{com.yohaku.expensetracker.domain.model.Money(com.yohaku.expensetracker.domain.model.Currency.valueOf(accountCurrency),it).display()}?:word("未知","不明"))))
    if(e.cardPaymentChoice in listOf("ACCOUNT_RULE","BONUS","DEFERRED"))RecordFacts(listOf(word("采用规则版本","適用した条件の版") to (rule?.let{"v${it.version} · ${it.effectiveFrom}"}?:word("尚未匹配规则","条件は未確定"))))
    if(e.cardPaymentChoice=="ACCOUNT_RULE")YText(word("保留消费时采用的规则版本；之后修改自动循环还款设置不会重写此记录。","利用時に適用した条件の版を保持し、その後の自動リボ設定変更では書き換えません。"),11,color=LocalYohaku.current.muted)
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
        {onChange(d.copy(cardBillingMonth=it))},Modifier.testTag("card-billing-month"),columns=2)
    YText(word("卡公司晚入账、原件把这笔列在下一期时选原件的结账月；留空按消费日和账期规则计算，已与原件对上的以原件为准。","カード会社の計上が遅れ、原本で翌期に載る場合は原本の締め月を選びます。空欄なら利用日と締日条件で計算し、照合済みの利用は原本の締め月になります。"),11,color=LocalYohaku.current.muted)
}
