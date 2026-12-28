package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.db.DebtContractEntity
import com.yohaku.expensetracker.data.repository.FinancialStatementRow
import com.yohaku.expensetracker.data.repository.knownTotal
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

internal enum class BillPickerUse { TARGET, WAIVE, CORRECT }

internal fun Money.matchesBillAmount(query:String):Boolean {
    val number=query.removePrefix(currency.symbol).trim().replace(",","")
    return number.any(Char::isDigit)&&decimal.toPlainString().contains(number)
}

/** Bills of one account, found by search, debit date or plan. [apply] receives bill ids and contract ids. */
@Composable internal fun RepaymentBillPicker(
    rows:List<FinancialStatementRow>,contracts:List<DebtContractEntity>,initial:Set<String>,initialContracts:Set<String>,
    currency:Currency,amount:(String)->Long?,close:()->Unit,use:BillPickerUse=BillPickerUse.TARGET,apply:(Set<String>,Set<String>)->Unit
){
    var selected by remember{mutableStateOf(initial)}
    var named by remember{mutableStateOf(initialContracts)}
    GuardUnsavedChanges(selected!=initial || named!=initialContracts)
    var byPlan by remember{mutableStateOf(false)}
    var query by remember{mutableStateOf("")}
    val correct=use==BillPickerUse.CORRECT
    val waive=use==BillPickerUse.WAIVE
    fun display(value:Long?)=value?.let{Money(currency,it).display()}
    val term=query.trim()
    fun matches(name:String,date:String)=term.isEmpty()||name.contains(term,true)||date.contains(term)||md(date).contains(term)
    val shown=rows.filter{row->matches(row.plan.name,row.bill.date)||amount(row.bill.id)?.let{Money(currency,it).matchesBillAmount(term)}==true}
    val shownContracts=contracts.filter{matches(it.name,it.date)}
    val chosen=selected.size+named.size
    val sum=if(named.isEmpty()&&selected.isNotEmpty())selected.map(amount).knownTotal()else null
    val title=when(use){
        BillPickerUse.WAIVE->word("免息费结清","利息・手数料の免除")
        BillPickerUse.CORRECT->word("选择要改的账单","修正する請求を選択")
        BillPickerUse.TARGET->word("选择还款账单","返済する請求を選択")
    }
    FinancialFlow(title,0,close,close,showSteps=false,showActions=!correct,actions={
        YButton(when{
            waive->word("免息费并结清 $chosen 期","利息・手数料を免除して $chosen 回分を完済")
            chosen==0->word("不指定账单","請求を指定しない")
            else->listOfNotNull(word("使用 $chosen 项","$chosen 件を使用"),display(sum)).joinToString(" · ")
        },{apply(selected,named)},Modifier.fillMaxWidth().testTag("repay-picker-apply"),primary=true,enabled=!waive||chosen>0)
    }){
        if(waive)YText(word("只选平台已免除剩余息费的期次。","残りの利息・手数料が免除された回だけを選択してください。"),13)
        if(rows.size+contracts.size>8)YField(word("搜索名称、日期或金额","名前・日付・金額で検索"),query,{query=it},Modifier.testTag("repay-picker-search"))
        YSegments(listOf(false to word("按日期","日付別"),true to word("按计划","プラン別")),byPlan,{byPlan=it},tag="repay-picker-by")
        if(shown.isEmpty()&&shownContracts.isEmpty()&&term.isNotEmpty())YEmpty(word("没有符合的结果","該当する結果がありません"),{query=""},word("清除搜索","検索をクリア"),inline=true)
        shown.groupBy{if(byPlan)it.plan.id else it.bill.date}.forEach{(key,group)->
            val ids=group.map{it.bill.id}
            FinancialRepaymentSummary(if(byPlan)billDetailName(group.first().plan.name,group.first().plan.origin) else key,"repay-picker-group-$key"){
                if(!correct&&group.size>1)YToggle(word("全选 · ${ids.size} 期","すべて選択・${ids.size} 回分"),selected.containsAll(ids),
                    {selected=if(it)selected+ids else selected-ids.toSet()},Modifier.testTag("repay-picker-all-$key"))
                Column { group.forEach{row->
                    val id=row.bill.id
                    val period=word("第${row.bill.number}期","第${row.bill.number}回")
                    EntryChoiceRow(if(byPlan)period else billDetailName(row.plan.name,row.plan.origin),
                        (if(byPlan)"" else "$period · ")+word("${md(row.bill.date)} 扣款","${md(row.bill.date)} 引落"),
                        display(amount(id))?:word("金额未知","金額不明"),!correct&&id in selected,
                        {if(correct)apply(setOf(id),emptySet()) else selected=if(id in selected)selected-id else selected+id},
                        Modifier.testTag("repay-picker-$id"),multiple=!correct)
                } }
            }
        }
        if(use==BillPickerUse.TARGET&&shownContracts.isNotEmpty())FinancialRepaymentSummary(word("借款合同","借入契約"),"repay-picker-contracts"){
            Column { shownContracts.forEach{c->EntryChoiceRow(c.name,c.date,null,c.id in named,{named=if(c.id in named)named-c.id else named+c.id},
                Modifier.testTag("repay-picker-contract-${c.id}"),multiple=true)} }
        }
    }
}
