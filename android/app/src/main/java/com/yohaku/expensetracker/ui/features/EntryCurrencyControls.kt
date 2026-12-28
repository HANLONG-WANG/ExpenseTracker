package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.ReferenceRates
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*

/** The price currency sits beside the price itself. Magazine underlines, journal circles by hand, objects sorts coins. */
@Composable internal fun EntryCurrencyPicker(selected:Currency,onSelect:(Currency)->Unit) {
    val t=LocalYohaku.current
    val dismissCalendar=LocalDismissFieldCalendar.current
    val haptics=LocalHaptics.current
    val label=word("消费 / 收付原币","取引の原通貨")
    var more by remember{mutableStateOf(false)}
    if(more)YSheet(label,{more=false}){
        ThemedSelectMenu(label,selected,Currency.supported.map{it to (it.name+" · "+currencyName(it.name))},
            {more=false;onSelect(it)},numbered=false)
    }
    Row(Modifier.selectableGroup().testTag("entry-currency-picker").semantics{contentDescription=label},verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(when(t.id){"journal"->3.dp;"objects"->5.dp;else->0.dp})) {
        listOf(Currency.JPY,Currency.CNY,selected.takeUnless{it==Currency.JPY||it==Currency.CNY}?:Currency.USD).forEachIndexed{index,currency->
            val active=currency==selected
            val frame=when(t.id) {
                "objects"->Modifier.background(if(active)t.primaryFill else Color(0xffeee2cd),RoundedCornerShape(50)).padding(horizontal=11.dp)
                "journal"->Modifier.drawBehind{
                    if(active)withTransform({rotate(-4f)}){drawOval(t.warm,Offset(1.dp.toPx(),6.dp.toPx()),Size(size.width-2.dp.toPx(),size.height-12.dp.toPx()),style=Stroke(1.3.dp.toPx()))}
                }.padding(horizontal=9.dp)
                else->Modifier.drawBehind{
                    if(index>0)drawLine(t.line,Offset(0f,size.height*.34f),Offset(0f,size.height*.66f),1.dp.toPx())
                    if(active)drawLine(t.ink,Offset(9.dp.toPx(),size.height-7.dp.toPx()),Offset(size.width-9.dp.toPx(),size.height-7.dp.toPx()),2.dp.toPx())
                }.padding(horizontal=9.dp)
            }
            Box(Modifier.heightIn(min=if(t.id=="objects")30.dp else 36.dp).then(frame).testTag("entry-currency-${currency.name}")
                .selectable(active,role=Role.RadioButton){dismissCalendar();if(!active){haptics.perform(Haptic.Select);onSelect(currency)}},contentAlignment=Alignment.Center) {
                YText(currency.name,if(t.id=="journal")14 else 11,number=t.id!="objects",weight=if(active)FontWeight.Medium else FontWeight.Normal,
                    color=when{!active->t.muted;t.id=="objects"->Color(0xfffff7e6);t.id=="journal"->t.accent;else->t.ink},lineHeightMultiplier=1.4f,cssLineBox=true)
            }
        }
        YIconAction("more",word("全部币种","すべての通貨"),{dismissCalendar();more=true},Modifier.testTag("entry-all-currencies"))
    }
}

/** What actually reaches an account that uses another currency; hidden entirely when nothing is converted. */
@Composable internal fun EntrySettlementFields(d:EntryDraft,account:Currency,book:Currency,rates:ReferenceRates?,onRate:()->Unit,onChange:(EntryDraft)->Unit) {
    val price=d.priceCurrency(account)
    val foreign=price!=account
    if(!foreign&&d.settlementConfirmed)return
    CurrencyEntryNote {
        if(foreign)YField(word("入账金额","計上額")+" · "+account.name,d.accountAmount,
            {onChange(d.copy(accountAmount=it,referenceAccountLinked=false,baseAmount=if(d.referenceBaseLinked)""else d.baseAmount))},Modifier.testTag("entry-account-amount"),numeric=true,
            displayLabel=(if(d.settlementConfirmed)word("实际入账","実際の計上額")else word("预计入账","計上見込額"))+" · "+account.name,
            info=if(price==book)word("预算和统计按消费金额计算，入账金额只决定账户余额。","予算と集計は取引金額で計算し、計上額は口座残高だけに反映します。")
                else word("预算和统计按入账金额计算；确认后不再随参考汇率变化。","予算と集計は計上額で計算します。確認後は参考レートで変わりません。"))
        YToggle(word("已确认实际金额","実額を確認済み"),d.settlementConfirmed,{onChange(d.copy(settlementConfirmed=it))},Modifier.testTag("entry-settlement-confirmed"))
        if(foreign) {
            val rate=if(d.referenceAccountLinked)null else runCatching{exchangeRate(AmountExpression.money(d.amount,price),AmountExpression.money(d.accountAmount,account))}.getOrNull()
            val actual=rate?.let{word("折合","換算")+" 1 ${price.name} = ${it.toPlainString()} ${account.name}"}
            if(rates!=null&&!d.settlementConfirmed) {
                // Clearing the field to type the real amount must not refill it, so only a new price or status estimates again.
                val reference=rememberReferenceRate(rates,price,account,d.referenceQueryDate?:d.date,d.amount+"/"+d.settlementConfirmed){q->
                    if(d.accountAmount.isBlank()&&runCatching{AmountExpression.money(d.amount,q.base).minor>0}.getOrDefault(false))onChange(applyReferenceAccountAmount(d,account,q))}
                ReferenceRateRow(reference,price,account,actual,{q->onChange(applyReferenceAccountAmount(d,account,q))},onRate)
            }else {
                actual?.let{YText(it,12,color=LocalYohaku.current.muted,number=true)}
                YLink(word("手填汇率","レートを手入力"),onRate,Modifier.testTag("entry-manual-rate"))
            }
        }
    }
}

/** Only an amount with neither side in the book currency needs its own converted total. */
@Composable internal fun EntryBaseFields(d:EntryDraft,account:Currency,book:Currency,rates:ReferenceRates?,onChange:(EntryDraft)->Unit) {
    if(d.exactBaseText(account,book)!=null)return
    val settled=d.settlementText(account)
    CurrencyEntryNote {
        YField(word("本位币统计金额","基準通貨の集計額")+" · "+book.name,d.baseAmount,{onChange(d.copy(baseAmount=it,referenceBaseLinked=false))},Modifier.testTag("entry-base-amount"),numeric=true)
        if(rates!=null) {
            val reference=rememberReferenceRate(rates,account,book,d.referenceQueryDate?:d.date,settled){q->
                if(d.baseAmount.isBlank()&&runCatching{AmountExpression.money(settled,q.base).minor>0}.getOrDefault(false))onChange(applyReferenceBaseAmount(d,account,book,q))}
            ReferenceRateRow(reference,account,book,onUse={q->onChange(applyReferenceBaseAmount(d,account,book,q))})
        }
    }
}
