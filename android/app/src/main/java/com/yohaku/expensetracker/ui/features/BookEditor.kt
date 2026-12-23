package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

@Composable internal fun BookEditor(original:BookEntity?,current:BookEntity,vm:AppViewModel,onClose:()->Unit,hasRecords:Boolean=false,monthlyBudgetMinor:Long?=original?.budgetMinor) {
    var name by rememberSaveable(original?.id){mutableStateOf(original?.name.orEmpty())};var currency by rememberSaveable(original?.id){mutableStateOf(Currency.valueOf(original?.currency?:current.currency))}
    val month=rememberSaveable(original?.id){YearMonth.now(vm.repository.clock).toString()}
    var budget by rememberSaveable(original?.id){mutableStateOf(monthlyBudgetMinor?.let{Money(Currency.valueOf(original?.currency?:current.currency),it).decimal.toPlainString()}.orEmpty())}
    var review by remember{mutableStateOf<BudgetChangeReview?>(null)}
    var refreshed by remember{mutableStateOf(false)}
    var saving by remember(original?.id){mutableStateOf(false)}
    if(review!=null) {
        val value=review!!
        YSheet(word("账本与月预算变化","帳簿と月予算の変化"),{review=null}) {
            if(refreshed)YText(word("资料已变化，请重新确认。","情報が変わりました。再確認してください。"),12)
            RecordFacts(listOf(word("账本名称","帳簿名") to (value.snapshot.book.name+" → "+value.bookUpdate!!.name),word("统计币种","基準通貨") to (value.snapshot.book.currency+" → "+value.bookUpdate!!.currency),word("预算月份","予算の月") to month),audit=true)
            BudgetChanges(value.before,value.after)
            YActionRow {
                YButton(word("确认保存账本与预算","帳簿と予算を保存"),{
                    if(saving)return@YButton
                    saving=true
                    var saved=false
                    vm.execute(onSuccess={if(saved){vm.haptic(Haptic.Done);onClose()}},onComplete={saving=false}) {
                        saved=vm.repository.commitBudget(value)
                        if(!saved){review=vm.repository.previewBookBudget(value.bookUpdate!!,month,value.setting.amountMinor?.let{Money(Currency.valueOf(value.bookUpdate!!.currency),it)});refreshed=true;vm.haptic(Haptic.Warning)}
                    }
                },primary=true,enabled=!saving)
                YLink(word("返回继续编辑","戻って編集"),{review=null})
            }
        }
        return
    }
    YSheet(if(original==null)word("创建独立账本","独立した帳簿を作成") else word("账本资料","帳簿情報"),onClose) {
        YField(word("账本名称","帳簿名"),name,{name=it})
        if(original==null||!hasRecords)YSelect(word("统计本位币","基準通貨"),currency,Currency.entries.map{it to it.name},{currency=it})
        else YText(word("本位币：","基準通貨：")+original.currency+word(" · 已有账务或预算资料，不可直接改写"," · 記録・予算情報があるため直接変更できません"))
        if(original?.initialized==true) {
            YText(month,11,number=true)
            YField(word("月预算 / 可稍后设置","月予算・後から設定可"),budget,{budget=it},numeric=true)
        }
        YText(word("账户、分类、余额和记录全都独立。","口座、カテゴリ、残高、記録はすべて独立です。"),12)
        YButton(word("保存账本","帳簿を保存"),{
            if(saving)return@YButton
            saving=true
            val submittedName=name;val submittedCurrency=currency;val submittedBudget=budget
            var saved=false
            vm.execute(onSuccess={if(saved){vm.haptic(Haptic.Done);onClose()}},onComplete={saving=false}) {
                if(original==null){vm.preferences.select(vm.repository.createBook(submittedName,submittedCurrency,current.theme,current.language));saved=true}
                else {
                    val updated=original.copy(name=submittedName,currency=submittedCurrency.name)
                    val amount=submittedBudget.takeIf{it.isNotBlank()}?.let{Money.parse(it,submittedCurrency)}
                    if(original.initialized&&amount?.minor!=monthlyBudgetMinor){review=vm.repository.previewBookBudget(updated,month,amount);refreshed=false}
                    else {vm.repository.updateBook(updated);saved=true}
                }
            }
        },primary=true,enabled=!saving)
    }
}
