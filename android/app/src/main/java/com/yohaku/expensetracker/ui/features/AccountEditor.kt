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

@Composable internal fun AccountEditor(s:BookSnapshot,vm:AppViewModel,onClose:()->Unit,accountId:String?=null,debtOnly:Boolean?=null) {
    val original=s.accounts.firstOrNull{it.id==accountId}
    if(accountId!=null&&original==null) {
        YSheet(word("编辑账户","口座を編集"),onClose) {
            YText(word("待编辑账户已不存在，请关闭后重新选择账户。","編集する口座が見つかりません。閉じて口座を選び直してください。"),modifier=Modifier.testTag("account-edit-missing"))
            YButton(word("关闭","閉じる"),onClose,Modifier.testTag("account-edit-missing-close"))
        }
        return
    }
    val types=AccountType.entries.filter{debtOnly==null||it.debt==debtOnly}
    var name by rememberSaveable(original?.id){mutableStateOf(original?.name.orEmpty())}
    var type by rememberSaveable(original?.id,debtOnly){mutableStateOf(original?.let{AccountType.valueOf(it.type)} ?: types.first())}
    var currency by rememberSaveable(original?.id){mutableStateOf(Currency.valueOf(original?.currency ?: s.book.currency))}
    var opening by rememberSaveable(original?.id){mutableStateOf(original?.let{Money(currency,it.openingMinor).decimal.toPlainString()} ?: "0")}
    var date by rememberSaveable(original?.id){mutableStateOf(original?.openingDate ?: s.book.startDate)}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var saving by remember(original?.id){mutableStateOf(false)}
    var reminderChange by rememberSaveable(original?.id){mutableStateOf<Boolean?>(null)}
    var cardDefault by rememberSaveable(original?.id){mutableStateOf(original?.defaultCardPayment?:"SINGLE")}
    var hasHistory by remember(original?.id){mutableStateOf(original!=null)}
    val targets=remember{FormTargets()}
    val gaps=listOfNotNull(FormGap("name",word("账户名称","口座名")).takeIf{name.isBlank()},
        FormGap("opening",if(type.debt)word("开始记账时的欠款","記録開始時の借入残高") else word("开始记账时的余额","記録開始時の残高"))
            .takeIf{runCatching{Money.parseSigned(opening,currency)}.isFailure})
    LaunchedEffect(original?.id,s) {if(original!=null)vm.execute{hasHistory=vm.repository.accountUsage(s.book.id,original.id).inUse}}
    YSheet(if(original==null)word("添加账户","口座を追加") else word("编辑账户","口座を編集"),onClose) {
        Column(Modifier.fillMaxWidth().testTag("account-form")){
        if(original==null)YSelect(word("账户类型","種類"),type,types.map{it to accountTypeName(it)},{type=it},modifier=Modifier.padding(bottom=16.dp),displayLabel=word("账户类型","口座の種類"))
        else Box(Modifier.padding(bottom=16.dp)){RecordFacts(listOf(word("账户类型","口座の種類") to accountTypeName(type)))}
        YField(word("账户名称","口座名"),name,{name=it},targets.at("name").padding(bottom=if(hasHistory)17.dp else 16.dp))
        if(!hasHistory)YSelect(word("账户币种","通貨"),currency,Currency.entries.map{it to (it.name+" · "+when(it){Currency.JPY->word("日元","日本円");Currency.CNY->word("人民币","人民元");Currency.USD->word("美元","米ドル")})},{currency=it},modifier=Modifier.padding(bottom=16.dp),displayLabel=word("账户币种","口座通貨"),info=word("余额和入账都按这个币种记。","残高と計上はこの通貨で記録します。"))
        else Box(Modifier.padding(bottom=17.dp)){AccountCurrencyFixed(currency.name)}
        if(type in listOf(AccountType.CREDIT,AccountType.BANK))YToggle(word("在首页提醒核对","ホームで照合を知らせる"),reminderChange?:original?.statementReminderEnabled?:true,{reminderChange=it},Modifier.testTag("account-statement-reminder"))
        if(type==AccountType.CREDIT)YSelect(word("卡片默认付款方式","カードの既定支払方法"),cardDefault,cardPaymentDefaults.map{it to cardPaymentLabel(it)},{cardDefault=it},Modifier.testTag("account-default-card-payment"))
        YField(if(type.debt)word("期初欠款","期首借入残高") else word("期初余额","期首残高"),opening,{opening=it},targets.at("opening").padding(bottom=16.dp),numeric=true,displayLabel=(if(type.debt)word("开始记账时的欠款","記録開始時の借入残高") else word("开始记账时的余额","記録開始時の残高"))+" · "+currency.name,info=word("填开始记账那天之前的金额，当天的收支另外记录。不算收入或支出。","記録開始日の前の金額を入力し、当日の入出金は別に記録します。収入・支出には含めません。"))
        YDateFields(listOf(YDateField("date",word("从哪天开始记账","記録を始める日"),date)),owner,{owner=it},{_,v->date=v})
        if(original!=null){
            val proposed=opening.toBigDecimalOrNull()?.let{runCatching{Money.parseSigned(opening,currency).minor}.getOrNull()}
            if(proposed!=null&&proposed!=original.openingMinor)YText(word("保存后账户余额：","保存後の残高：")+Money(currency,Math.addExact(s.balance(original)-original.openingMinor,proposed)).display(),16,Modifier.padding(top=16.dp),number=true)
        }
        if(original==null && type.debt)key(type){AccountBillingSetup(s,vm,name,type,currency,opening,date,cardDefault.takeIf{type==AccountType.CREDIT},reminderChange,gaps,targets){id->
            vm.haptic(Haptic.Done);onClose();vm.entry.value?.takeIf{it.accountId==null}?.let{vm.changeEntry(s.book.id,it.copy(accountId=id))}
        }}else Column(Modifier.padding(top=31.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        FormGapHint(gaps,targets)
        YButton(word("保存账户","口座を保存"),{
            if(saving)return@YButton
            saving=true
            val submittedName=name;val submittedType=type;val submittedCurrency=currency;val submittedOpening=opening;val submittedDate=date
            var id:String?=null
            vm.execute(onSuccess={vm.haptic(Haptic.Done);onClose();vm.entry.value?.takeIf{it.accountId==null}?.let{vm.changeEntry(s.book.id,it.copy(accountId=id))}},onComplete={saving=false}){
                id=vm.repository.saveAccount(s.book.id,submittedName,submittedType,submittedCurrency,Money.parseSigned(submittedOpening,submittedCurrency),submittedDate,accountId,cardDefault.takeIf{submittedType==AccountType.CREDIT},reminderChange)
            }
        },Modifier.testTag("account-save-button"),primary=true,enabled=!saving&&gaps.isEmpty())
        }
        }
    }
}

@Composable internal fun accountTypeName(type:AccountType)=when(type){AccountType.CASH->word("现金","現金");AccountType.BANK->word("银行账户 / 储蓄卡","銀行口座");AccountType.CREDIT->word("信用卡","クレジットカード");AccountType.LOAN->word("网贷","借入");AccountType.IC->word("交通 IC 卡","交通系IC")}
