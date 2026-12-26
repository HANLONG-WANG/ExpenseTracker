package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.AccountEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.YearMonth

/** Says beside a field of the record forms why saving stopped there; each save attempt brings it into view. */
@Composable internal fun MissingNote(text:String,tag:String,attempt:Int) {
    val view=remember{BringIntoViewRequester()};val density=LocalDensity.current
    // A little more than the line itself, so it does not sit against the save button.
    LaunchedEffect(attempt){withFrameNanos{};view.bringIntoView(with(density){Rect(0f,0f,1f,44.dp.toPx())})}
    YText(text,12,Modifier.bringIntoViewRequester(view).testTag(tag),color=LocalYohaku.current.danger)
}

/** What a card payment method still needs before the record can be saved. */
internal enum class CardPaymentGap { PERIODS,MONTH,BONUS_RULE,SINGLE_RULE }
private fun BookSnapshot.singleRule(d:EntryDraft)=d.accountId?.let{id->cardRules.cardRule(id,d.date,FinanceMode.SINGLE.name)}
    ?.let{Json.decodeFromString<FinancialRuleVersion>(it.json)}

internal fun BookSnapshot.firstDeferredMonth(d:EntryDraft):YearMonth? {
    val billing=singleRule(d)?.billing?.takeIf{it.issues().isEmpty()}?:return null
    return billingDates(LocalDate.parse(d.date),billing).paymentMonth
}

internal fun EntryDraft.selectedPaymentMonth(first:YearMonth):YearMonth? =
    cardPaymentMonth.takeIf{it.isNotBlank()}?.let{runCatching{YearMonth.parse(it)}.getOrNull()}?.takeIf{it>=first}

internal fun BookSnapshot.cardPaymentGap(d:EntryDraft):CardPaymentGap? {
    if(accounts.none{it.id==d.accountId&&it.type==AccountType.CREDIT.name})return null
    if(d.kind !in listOf(EntryKind.EXPENSE,EntryKind.TRANSFER))return null
    return when(d.cardPaymentChoice) {
        CardPaymentChoice.INSTALLMENT.name->CardPaymentGap.PERIODS.takeIf{(d.cardPaymentPeriods.toIntOrNull()?:0)<=0}
        CardPaymentChoice.BONUS.name->CardPaymentGap.BONUS_RULE.takeIf{singleRule(d)?.bonusPayments?.takeIf{bonusPaymentIssues(it).isEmpty()}?.let{bonusPaymentDate(LocalDate.parse(d.date),it)}==null}
        CardPaymentChoice.DEFERRED.name->{
            val first=firstDeferredMonth(d)?:return CardPaymentGap.SINGLE_RULE
            CardPaymentGap.MONTH.takeIf{d.selectedPaymentMonth(first)==null}
        }
        else->null
    }
}
@Composable internal fun CardPaymentGapNote(gap:CardPaymentGap,tag:String,attempt:Int,onRules:()->Unit)=Column {
    MissingNote(when(gap) {
        CardPaymentGap.PERIODS->word("请填写分期次数","分割回数を入力してください")
        CardPaymentGap.MONTH->word("请选择付款月","支払月を選択してください")
        CardPaymentGap.BONUS_RULE->word("这个日期还没有可用的奖金月付款设置","この日付に使えるボーナス払いの設定がありません")
        CardPaymentGap.SINGLE_RULE->word("请先填写一次付的账单日与扣款日","先に一括払いの締日と引落日を入力してください")
    },tag,attempt)
    if(gap in listOf(CardPaymentGap.BONUS_RULE,CardPaymentGap.SINGLE_RULE))YLink(word("填写卡片设置","カード設定を入力"),onRules,Modifier.testTag("$tag-rules"))
}

/** Missing friends or a missing share of the treat; whether the shares add up is checked when saving. */
internal enum class TreatGap { FRIENDS,PERCENT,AMOUNTS }
internal fun EntryDraft.treatGap(price:Currency):TreatGap? {
    if(!treatEnabled||activityId==null||kind!=EntryKind.EXPENSE)return null
    val shares=(listOf("ME")+treatFriends).map{treatWeights[it].orEmpty()}
    return when {
        treatFriends.isEmpty()->TreatGap.FRIENDS
        treatMode==TreatSplitMode.PERCENT&&shares.any{it.toBigDecimalOrNull()==null}->TreatGap.PERCENT
        treatMode==TreatSplitMode.AMOUNTS&&shares.any{runCatching{Money.parse(it,price)}.isFailure}->TreatGap.AMOUNTS
        else->null
    }
}

/** What a transfer fee that was entered still needs. */
internal enum class FeeGap { AMOUNT,ACCOUNT,CHARGED,BASE }
internal fun EntryDraft.feeGap(payer:AccountEntity?,book:Currency):FeeGap? {
    if(feeAmount.isBlank())return null
    fun positive(text:String,unit:Currency)=runCatching{Money.parse(text,unit).minor>0}.getOrDefault(false)
    if(payer==null)return FeeGap.ACCOUNT
    val charged=Currency.valueOf(payer.currency);val currency=feeCurrency?:charged
    return when {
        !positive(feeAmount,currency)->FeeGap.AMOUNT
        currency!=charged&&!positive(feeAccountAmount,charged)->FeeGap.CHARGED
        charged!=book&&!positive(feeBaseAmount,book)->FeeGap.BASE
        else->null
    }
}
