package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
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
import kotlinx.coroutines.flow.first

@Composable internal fun AccountEditor(s:BookSnapshot,vm:AppViewModel,onClose:()->Unit,accountId:String?=null,debtOnly:Boolean?=null,openingProof:OpeningProof?=null,suggestedOpening:Long?=null) {
    val original=s.accounts.firstOrNull{it.id==accountId}
    if(accountId!=null&&original==null) {
        YSheet(word("编辑账户与期初信息","口座・期首情報を編集"),onClose) {
            YText(word("待编辑账户已不存在，请关闭后重新选择账户。","編集する口座が見つかりません。閉じて口座を選び直してください。"),modifier=Modifier.testTag("account-edit-missing"))
            YButton(word("关闭","閉じる"),onClose,Modifier.testTag("account-edit-missing-close"))
        }
        return
    }
    val types=AccountType.entries.filter{debtOnly==null||it.debt==debtOnly}
    var name by rememberSaveable(original?.id){mutableStateOf(original?.name.orEmpty())}
    var type by rememberSaveable(original?.id,debtOnly){mutableStateOf(original?.let{AccountType.valueOf(it.type)} ?: types.first())}
    var currency by rememberSaveable(original?.id){mutableStateOf(Currency.valueOf(original?.currency ?: s.book.currency))}
    var opening by rememberSaveable(original?.id){mutableStateOf(original?.let{Money(currency,suggestedOpening?:openingProof?.suggested?:it.openingMinor).decimal.toPlainString()} ?: "0")}
    var date by rememberSaveable(original?.id){mutableStateOf(original?.openingDate ?: s.book.startDate)}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var saving by remember(original?.id){mutableStateOf(false)}
    var reminderChange by rememberSaveable(original?.id){mutableStateOf<Boolean?>(null)}
    var cardDefault by rememberSaveable(original?.id){mutableStateOf(original?.defaultCardPayment?:"SINGLE")}
    var hasHistory by remember(original?.id){mutableStateOf(original!=null)}
    LaunchedEffect(original?.id,s) {if(original!=null)vm.execute{hasHistory=vm.repository.accountUsage(s.book.id,original.id).inUse}}
    YSheet(if(original==null)word("添加账户与期初信息","口座・期首情報を追加") else word("编辑账户与期初信息","口座・期首情報を編集"),onClose) {
        Column(Modifier.fillMaxWidth().testTag("account-form")){
        Box(Modifier.padding(bottom=20.dp)){SetupNote(if(!s.book.initialized)word("首次设置 · 不计收入或消费","初回設定・収入と支出に含めません") else word("账户币种决定余额与实际入账金额","口座通貨が残高と計上額の基準"),pageFlow=false,modifier=Modifier.testTag("account-setup-label"))}
        if(original==null)YSelect(word("账户类型","種類"),type,types.map{it to accountTypeName(it)},{type=it},modifier=Modifier.padding(bottom=16.dp),displayLabel=word("账户类型","口座の種類"))
        else Box(Modifier.padding(bottom=16.dp)){RecordFacts(listOf(word("账户类型","口座の種類") to accountTypeName(type)))}
        YField(word("账户名称","口座名"),name,{name=it},Modifier.padding(bottom=if(hasHistory)17.dp else 16.dp))
        if(!hasHistory)YSelect(word("账户币种","通貨"),currency,Currency.entries.map{it to (it.name+" · "+when(it){Currency.JPY->word("日元","日本円");Currency.CNY->word("人民币","人民元");Currency.USD->word("美元","米ドル")})},{currency=it},modifier=Modifier.padding(bottom=16.dp),displayLabel=word("账户币种","口座通貨"))
        else Box(Modifier.padding(bottom=17.dp)){AccountCurrencyFixed(currency.name)}
        if(type in listOf(AccountType.CREDIT,AccountType.BANK))YToggle(word("在首页提醒核对","ホームで照合を知らせる"),reminderChange?:original?.statementReminderEnabled?:true,{reminderChange=it},Modifier.testTag("account-statement-reminder"))
        if(type==AccountType.CREDIT)YSelect(word("卡片默认付款方式","カードの既定支払方法"),cardDefault,cardPaymentDefaults.map{it to cardPaymentLabel(it)},{cardDefault=it},Modifier.testTag("account-default-card-payment"))
        YField(if(type.debt)word("期初欠款","期首借入残高") else word("期初余额","期首残高"),opening,{opening=it},Modifier.padding(bottom=16.dp),numeric=true,displayLabel=(if(type.debt)word("期初未还本金","期首未返済元金") else word("期初实际余额","期首実残高"))+" · "+currency.name)
        if(suggestedOpening!=null)YText(word("预填值来自期初校正，请核对后保存","期首の確認から入力した値です。確認して保存してください"),13)
        YDateFields(listOf(YDateField("date",word("余额 / 欠款对应日期","残高・借入の基準日"),date)),owner,{owner=it},{_,v->date=v})
        if(original!=null){
            val proposed=opening.toBigDecimalOrNull()?.let{runCatching{Money.parseSigned(opening,currency).minor}.getOrNull()}
            if(proposed!=null&&proposed!=original.openingMinor)YText(word("保存后账户余额：","保存後の残高：")+Money(currency,Math.addExact(s.balance(original)-original.openingMinor,proposed)).display(),16,Modifier.padding(top=16.dp),number=true)
        }
        if(original==null && type.debt)key(type){AccountBillingSetup(s,vm,name,type,currency,opening,date,cardDefault.takeIf{type==AccountType.CREDIT},reminderChange){id->
            vm.haptic(Haptic.Done);onClose();vm.entry.value?.takeIf{it.accountId==null}?.let{vm.changeEntry(s.book.id,it.copy(accountId=id))}
        }}else YButton(word("保存账户信息","口座情報を保存"),{
            if(saving)return@YButton
            saving=true
            val submittedName=name;val submittedType=type;val submittedCurrency=currency;val submittedOpening=opening;val submittedDate=date
            var id:String?=null
            vm.execute(onSuccess={vm.haptic(Haptic.Done);onClose();vm.entry.value?.takeIf{it.accountId==null}?.let{vm.changeEntry(s.book.id,it.copy(accountId=id))}},onComplete={saving=false}){
                id=vm.repository.withOpeningProof(openingProof){vm.repository.saveAccount(s.book.id,submittedName,submittedType,submittedCurrency,Money.parseSigned(submittedOpening,submittedCurrency),submittedDate,accountId,cardDefault.takeIf{submittedType==AccountType.CREDIT},reminderChange)}
            }
        },Modifier.padding(top=31.dp).testTag("account-save-button"),primary=true,enabled=!saving)
        }
    }
}

@Composable internal fun accountTypeName(type:AccountType)=when(type){AccountType.CASH->word("现金","現金");AccountType.BANK->word("银行账户 / 储蓄卡","銀行口座");AccountType.CREDIT->word("信用卡","クレジットカード");AccountType.LOAN->word("网贷","借入");AccountType.IC->word("交通 IC 卡","交通系IC")}
