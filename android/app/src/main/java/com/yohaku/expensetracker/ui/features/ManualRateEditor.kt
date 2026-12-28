package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Hand-written rate from the price to an account in another currency. Reference rates stay in the entry form. */
@Composable internal fun ManualRateEditor(s:BookSnapshot,d:EntryDraft,vm:AppViewModel,onClose:()->Unit) {
    val target=Currency.valueOf(s.accounts.find{it.id==d.accountId}?.currency?:s.book.currency)
    val price=d.priceCurrency(target)
    var rate by rememberSaveable(s.book.id,d.id){mutableStateOf(d.manualRate.ifBlank{
        runCatching{exchangeRate(AmountExpression.money(d.amount,price),AmountExpression.money(d.accountAmount,target)).toPlainString()}.getOrDefault("")
    })}
    var estimate by rememberSaveable(s.book.id,d.id){mutableStateOf(d.accountAmount.isBlank())}
    var date by rememberSaveable(s.book.id,d.id){mutableStateOf(d.rateDate)}
    GuardFormChanges(rate,estimate,date)
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val converted=runCatching{AmountExpression.money(d.amount,price).convert(target,rate.toBigDecimal().also{require(it.signum()>0)})}.getOrNull()
    YSheet(word("手动汇率","手動レート"),onClose) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText("1 ${price.name} =",15,Modifier.padding(bottom=12.dp),number=true)
                YField(word("汇率","レート"),rate,{rate=it},Modifier.weight(1f).testTag("manual-rate-value"),numeric=true)
                YText(target.name,15,Modifier.padding(bottom=12.dp),number=true)
            }
            YDateFields(listOf(YDateField("date",word("汇率日期","レートの日付"),date)),owner,{owner=it},{_,value->date=value})
            YToggle(word("更新入账金额","計上額を更新")+converted?.let{" ≈ ${it.display()}"}.orEmpty(),estimate,{estimate=it},Modifier.testTag("manual-rate-estimate"))
            YButton(word("保存","保存"),{
                var changed=d
                vm.execute(onSuccess={vm.changeEntry(s.book.id,changed);onClose()}) {
                    val parsed=rate.toBigDecimalOrNull()?:error("请输入有效汇率 / 有効なレートを入力してください")
                    require(parsed.signum()>0){"汇率应大于零 / レートは0より大きくしてください"}
                    java.time.LocalDate.parse(date)
                    changed=d.copy(manualRate=rate,rateDate=date,rateSource="manual",referenceAccountLinked=false,referenceExpectedAccountMinor=null,
                        referenceRates=d.referenceRates.filterNot{it.base==price&&it.quote==target})
                    if(estimate)changed=changed.copy(accountAmount=AmountExpression.money(d.amount,price).convert(target,parsed).decimal.toPlainString(),
                        settlementConfirmed=false,baseAmount=if(d.referenceBaseLinked)""else d.baseAmount)
                }
            },Modifier.testTag("manual-rate-save"),primary=true)
        }
    }
}
