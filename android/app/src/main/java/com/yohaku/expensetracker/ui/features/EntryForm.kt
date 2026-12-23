package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable private fun EntryFieldColumn(content:@Composable ColumnScope.(MutableState<YDateSelection?>)->Unit) {
    val activeDate=remember{mutableStateOf<YDateSelection?>(null)}
    CompositionLocalProvider(LocalDismissFieldCalendar provides { activeDate.value=null }) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(16.dp)) { content(activeDate) }
    }
}

@Composable internal fun EntryForm(s:BookSnapshot,d:EntryDraft,onChange:(EntryDraft)->Unit,onSave:()->Unit,onAccount:()->Unit,onCategory:()->Unit,busy:Boolean,onCancelEdit:()->Unit,onRate:()->Unit={},onPreviewExisting:(String)->Unit={},onExitActivity:()->Unit={},referenceService:ReferenceRates?=null,mediaContent:@Composable ()->Unit={},mediaOption:@Composable ()->Unit={},locationContent:@Composable ()->Unit={},focusAmount:Boolean=false,onAmountFocused:()->Unit={},onSaveTemplate:()->Unit={}) {
    val t=LocalYohaku.current;val eligible=s.entryAccounts(d.kind,d.accountId.takeIf{d.id!=null});val a=eligible.find{it.id==d.accountId};val currency=a?.currency ?: s.book.currency
    val accountCurrency=Currency.valueOf(currency);val bookCurrency=Currency.valueOf(s.book.currency)
    val price=d.priceCurrency(accountCurrency)
    val foreign=price!=accountCurrency
    val occurrence=s.occurrences.find{it.id==d.occurrenceId}
    val confirmingOccurrence=occurrence!=null&&d.id==null
    val existingId=d.occurrenceLinkEventId
    // A price edit invalidates only the amounts that were converted from it.
    fun changePrice(value:String) {
        val estimated=foreign&&!d.settlementConfirmed&&d.referenceAccountLinked
        onChange(d.copy(amount=value,accountAmount=if(estimated)""else d.accountAmount,baseAmount=if(d.referenceBaseLinked&&(!foreign||estimated))""else d.baseAmount))
    }
    val amountFocus=remember{androidx.compose.ui.focus.FocusRequester()}
    LaunchedEffect(focusAmount){if(focusAmount){withFrameNanos{};amountFocus.requestFocus();onAmountFocused()}}
    EntrySummary(s.book.name,s.path(d.categoryId),d.id!=null,onCategory)
    if(confirmingOccurrence) {
        ThemeAuditPanel(occurrence!!.name,Modifier.testTag("occurrence-payment-context")) {
            RecordFacts(listOf(
                word("周期安排日期","定期予定日") to occurrence.scheduledDate,
                word("原预计金额","元の見込み額") to (occurrence.amountMinor?.let{Money(Currency.valueOf(occurrence.currency),it).display()}?:word("金额未定","金額未定"))
            ),audit=true)
        }
    }
    EntryFieldColumn { activeDate ->
        Column(Modifier.fillMaxWidth().padding(bottom=4.dp)){
            YField(word("金额","金額")+" · "+price.name,d.amount,{changePrice(it)},Modifier.focusRequester(amountFocus).testTag("entry-amount"),numeric=true,emphasizeAmount=true,expressionCurrency=price,amountSymbol=price.symbol.takeLast(1),
                displayLabel=(if(foreign)if(d.kind==EntryKind.INCOME)word("收入金额","収入金額")else word("消费金额","支払金額")else if(!d.settlementConfirmed)word("预计入账金额","計上見込額")else if(confirmingOccurrence)word("实际支付金额","実際の支払額")else word("金额","金額"))+" · "+price.name,
                labelAccessory={EntryCurrencyPicker(price){onChange(changeEntryOriginalCurrency(d,accountCurrency,it))}})
            d.exactBaseText(accountCurrency,bookCurrency)?.let{text->
                val base=if(text.isBlank())Money(bookCurrency,0)else runCatching{AmountExpression.money(text,bookCurrency)}.getOrNull()
                YText(word("本位币参考","基準通貨の参考")+" "+(base?.display()?:"—"),if(t.id=="journal")11 else 9,Modifier.padding(top=16.dp).testTag("entry-base-caption"),color=t.muted,lineHeightMultiplier=1.9f,cssLineBox=true)
            }
        }
        if(eligible.isNotEmpty())YSelect(if(d.kind==EntryKind.INCOME)word("到账账户","入金口座") else word("付款账户","支払口座"),d.accountId,eligible.map{it.id as String? to it.name},{id->
            onChange(s.withEntryAccount(d,id))
        },columns=2)
        else {YText(if(d.kind==EntryKind.INCOME)word("还没有到账账户","入金口座がありません") else word("还没有付款账户","支払口座がありません"),14);YButton(word("添加第一个账户","最初の口座を追加"),onAccount,primary=true)}
        EntrySettlementFields(d,accountCurrency,bookCurrency,referenceService,onRate,onChange)
        EntryBaseFields(d,accountCurrency,bookCurrency,referenceService,onChange)
        if(d.kind==EntryKind.EXPENSE&&a?.type==AccountType.CREDIT.name)CardPaymentFields(s,d,onChange)
        if((s.features?.activityMode==true||d.activityId!=null)&&d.kind==EntryKind.EXPENSE) {
            s.features?.activeActivityId?.let{id->s.activities.find{it.id==id}?.let{YText(word("正在记录：","記録中：")+it.name,13);YLink(word("退出活动记录模式","シーンの記録モードを終了"),onExitActivity)}}
            YSelect(word("活动 / 可选","シーン・任意"),d.activityId,listOf(null to word("日常","日常"))+s.activities.filter{it.deletedAt==null||d.id!=null&&it.id==d.activityId}.map{it.id as String? to (it.name+if(it.deletedAt!=null)word(" · 已删除，计入日常","・削除済み、日常に計上")else "")},{onChange(d.copy(activityId=it,reserveId=null,reserveAmount="",treatEnabled=false,treatFriends=emptyList(),treatWeights=emptyMap()))})
            d.activityId?.let{activityId->
                val choices=s.reserves.filter{it.activityId==activityId&&(it.id==d.reserveId||it.active&&s.reserveRemaining(it,d.id)>0)}
                if(choices.isNotEmpty()) {
                    YSelect(word("使用预留 / 可选","確保を使用・任意"),d.reserveId,listOf(null to word("不使用","使用しない"))+choices.map{it.id as String? to it.name+" · "+Money(Currency.valueOf(s.book.currency),s.reserveRemaining(it,d.id)).display()},{onChange(d.copy(reserveId=it,reserveAmount=""))})
                    if(d.reserveId!=null)YField(word("使用金额 / 留空按本次支出","使用額・空欄なら今回の支出額"),d.reserveAmount,{onChange(d.copy(reserveAmount=it))},numeric=true)
                }
                YToggle(word("本人付款 · 活动内互请","自分の支払・シーンのごちそう"),d.treatEnabled,{onChange(d.copy(treatEnabled=it))})
                if(d.treatEnabled)TreatSplitFields(s,activityId,price,d.treatFriends,d.treatMode,d.treatWeights,{onChange(d.copy(treatFriends=it))},{onChange(d.copy(treatMode=it))},{onChange(d.copy(treatWeights=it))})
            }
        }
        if(d.kind==EntryKind.EXPENSE)locationContent()
        if(d.kind==EntryKind.EXPENSE)EntryMerchantInput(s,d,onChange)
        else YField(word("名称 / 说明","名称 / 内容"),d.merchant,{onChange(d.copy(merchant=it,merchantId=null,merchantManuallyEdited=true))})
        YDateFields(listOf(YDateField("date",if(confirmingOccurrence)word("实际付款日期","実際の支払日")else word("日期","日付"),d.date))+if(foreign||!d.settlementConfirmed||d.settlementDate!=d.date||d.rateSource=="statement"||d.id!=null)listOf(YDateField("settlementDate",word("实际 / 预计入账日期","実際・予定計上日"),d.settlementDate))else emptyList(),activeDate.value,{activeDate.value=it},{index,date->
            onChange(if(index=="date")d.copy(date=date,settlementDate=if(d.settlementDate==d.date)date else d.settlementDate)else d.copy(settlementDate=date))
        })
        EntryNotes(d.id,d.note,{onChange(d.copy(note=it))}){
            Column {
                if(a!=null)HistoricalOpeningToggle(a.openingDate,d.historicalIncluded){onChange(d.copy(historicalIncluded=it))}
                if(d.kind==EntryKind.EXPENSE)BudgetExcludedToggle(d.budgetExcluded,topDivider=false){onChange(d.copy(budgetExcluded=it))}
            }
            if(d.kind==EntryKind.EXPENSE&&a?.type==AccountType.CREDIT.name)CardBillingMonthField(s,d,onChange)
            mediaOption()
        }
        mediaContent()
        if(confirmingOccurrence) {
            val candidates=s.visibleEvents.filter{e->e.kind==EntryKind.EXPENSE.name&&s.occurrences.none{it.eventId==e.id&&it.status=="COMPLETED"&&it.id!=d.occurrenceId}}
            YSelect(word("关联已记流水，或新增一次","既存記録に関連付け、または新規"),existingId,
                listOf(null to word("尚未记账，确认后新增","未記録・確認後に追加"))+candidates.map{it.id as String? to (it.date+" · "+it.merchant.ifBlank{s.path(it.categoryId)}+" · "+s.accountMoney(it).display())},{onChange(d.copy(occurrenceLinkEventId=it))})
            YText(if(existingId==null&&!d.settlementConfirmed)word("这笔消费按预计入账金额计入预算，保存后解除原周期预留，避免双算。账户实际金额仍待确认；已记过时请选择已有流水。","この支出は計上見込額で予算に含め、保存後に元の定期予定を解除して二重計算を防ぎます。口座の実額は確認待ちです。記録済みなら既存記録を選んでください。")else if(existingId==null)word("已手动记过时请选择对应流水，避免重复记账。实际确认后解除这次预留。","手動記録済みなら関連する記録を選択。重複せず、実際の確認後に予定を解除します。")else word("采用所选已有支出的金额和日期，不使用本表单输入，也不新增记录或附件；确认后解除这次预留。","選択した既存支出の金額・日付を使用します。このフォームの入力や添付は追加せず、確認後に予定を解除します。"),11,Modifier.testTag("occurrence-payment-note"),color=t.muted)
        }
        // Docked in the sheet footer normally; inline while the keyboard is up, where its own 12dp above and below keep the former 25dp / 14dp gaps.
        val saveAmount=if(existingId!=null)null else runCatching{AmountExpression.money(d.amount,price)}.getOrNull()?.takeIf{it.minor>0}?.display()
        Box(Modifier.padding(top=13.dp)){EntrySaveArea(d.id!=null,busy,existingId!=null||a!=null,{existingId?.let(onPreviewExisting)?:onSave()},onCancelEdit,if(existingId!=null)word("预览关联已有支出","既存支出との関連を確認")else if(confirmingOccurrence&&!d.settlementConfirmed)word("记录消费并解除预留","支出を記録して予定を解除")else if(confirmingOccurrence)word("确认付款并解除预留","支払を確認して予定を解除")else null,saveAmount)}
        if(d.id==null&&d.occurrenceId==null&&d.kind in listOf(EntryKind.EXPENSE,EntryKind.INCOME))Box(Modifier.fillMaxWidth().padding(top=2.dp),contentAlignment=Alignment.Center){YLink(word("把这笔存为模板","この記録をテンプレートに保存"),onSaveTemplate,Modifier.testTag("entry-save-template"))}
    }
}

@Composable internal fun entryKindName(kind:EntryKind)=when(kind){
    EntryKind.EXPENSE->word("支出","支出")
    EntryKind.INCOME->word("收入","収入")
    EntryKind.TRANSFER->word("转账","振替")
    EntryKind.REPAYMENT->word("还款","返済")
    EntryKind.BORROWING->word("借入","借入")
    EntryKind.REFUND->word("退款","返金")
}
