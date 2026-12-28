package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.travel.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.first

@Composable internal fun Detail(s:BookSnapshot,e:EventEntity,onEdit:()->Unit,onDelete:()->Unit,vm:AppViewModel,onRefund:()->Unit,onConfirm:()->Unit,onRecord:(EventEntity)->Unit,onMerchantHistory:()->Unit,onPayment:(EntryDraft)->Unit) {
    RecordDetailCore(s,e)
    val settlement=s.settlements.find{it.eventId==e.id}
    if(settlement!=null)SettlementFacts(s,e,settlement)
    if(e.cardPaymentChoice!=null) {
        val finance by vm.financialState.collectAsStateWithLifecycle()
        CardPaymentFacts(e,finance?.takeIf{it.book.id==s.book.id}?.rules?.firstOrNull{it.id==e.cardPaymentRuleId},s.accounts.first{it.id==e.accountId}.currency)
    }
    s.repayments.firstOrNull{it.eventId==e.id}?.let{FinancialRepaymentFacts(s,e,it,vm)}
    RecordStatementSides(s,e,vm)
    s.contracts.firstOrNull{it.fundingEventId==e.id}?.let{FinancialBorrowingFacts(s,it)}
    s.transfers.find{it.eventId==e.id}?.let{TransferFacts(s,e,it,s.expenseComponents.filter{c->c.eventId==e.id})}
    val linked=s.settlements.filter{it.originalEventId==e.id}
    val refunds=s.visibleEvents.filter{r->linked.any{it.eventId==r.id}}
    val expense=e.kind==EntryKind.EXPENSE.name
    if(expense) {
        if(s.activityByEvent[e.id]!=null){
            RecordTrip(s,e,vm,onRecord,onPayment)
            OtherRefunds(s,s.source(e),vm)
        }
        if(refunds.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().testTag("refund-history"),verticalArrangement=Arrangement.spacedBy(15.dp)) {
            ThemeSection(word("退款","返金"))
            val confirmedOriginal=refunds.filter{r->linked.any{it.eventId==r.id&&it.confirmed}}.sumOf{it.amountMinor}
            val net=Money(Currency.valueOf(s.book.currency),s.netExpense(e)).display()
            val difference=word("换算差额","換算差額")
            RecordFacts(listOfNotNull(
                word("原币累计退款","原通貨の返金合計") to Money(Currency.valueOf(e.currency),confirmedOriginal).display(),
                if(confirmedOriginal==e.amountMinor&&s.netExpense(e)!=0L)difference to net
                else word("原消费月剩余净支出","元の購入月の純支出残額") to net
            ),audit=true,info=mapOf(difference to word("原币已全额退款，这是退款换算或收支的差额，留在原消费月，不一定是手续费。","原通貨は全額返金済みです。返金時の換算・収支の差額で、元の購入月に残ります。手数料とは限りません。")))
            TransactionList(s,refunds.sortedByDescending{row->s.refundRules.find{it.eventId==row.id}?.sequence},onRecord)
            s.activeReturns(s.source(e)).forEach{r->
                val label=when {
                    r.method=="LEGACY"->word("历史待核","過去の返金・未確認")
                    r.confirmedAt==null->word("历史排序","過去の順序")
                    else->word("到账顺序","入金順")
                }
                YListRow(label+" #"+r.sequence,note=r.date,value=Money(Currency.valueOf(r.currency),r.amountMinor).display(),onClick={onRecord(s.eventById.getValue(r.eventId!!))})
                s.benefits(r.id).filter{it.minor>0}.forEach{YText(s.partyName(it.party)+" · "+Money(Currency.valueOf(r.currency),it.minor).display())}
            }
            }
        }
    }
    settlement?.originalEventId?.let{id->s.visibleEvents.find{it.id==id}?.let{original->YLink(word("查看原消费","元の購入を見る"),{onRecord(original)})}}
    s.occurrences.filter{it.eventId==e.id}.takeIf{it.isNotEmpty()}?.let{list->RecordFacts(list.map{o->word("固定支出","固定費") to (o.name+" · "+o.scheduledDate)},audit=true)}
    s.treats.find{it.eventId==e.id}?.let{treat->
        ThemeSection(word("互请份额","ごちそうの取り分"))
        s.netParts(s.source(treat)).forEach{v->YText(s.partyName(v.party)+" · "+Money(Currency.valueOf(treat.currency),v.minor).display(),14)}
    }
    s.reserveUses.filter{it.eventId==e.id}.forEach{u->YText(word("使用预留：","使用した確保：")+s.reserves.first{it.id==u.reserveId}.name+" · "+Money(Currency.valueOf(s.book.currency),u.amountMinor).display(),13)}
    RecordMediaPanel(s,e,vm)
    RevisionHistory(s,e,vm)
    val theme=LocalYohaku.current.id
    Box(Modifier.padding(bottom=if(theme=="objects")16.dp else 12.dp)) {
        YActionRow {
            if(e.merchant.isNotBlank()||s.eventMerchants.any{it.eventId==e.id})YLink(word("商户操作历史","お店の操作履歴"),onMerchantHistory,Modifier.testTag("record-merchant-history"))
            YLink(word("移至回收站","ごみ箱に移動"),onDelete,Modifier.testTag("record-trash-preview"),danger=true)
        }
    }
    val pending=e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name,EntryKind.REFUND.name)&&settlement?.confirmed==false
    val refundable=expense&&refunds.sumOf{it.amountMinor}<e.amountMinor
    SheetDock {
        val gap=when(theme){"objects"->12.dp;"journal"->10.dp;else->8.dp}
        val split=pending&&refundable&&(LocalConfiguration.current.screenWidthDp<=360||LocalDensity.current.fontScale>1.1f)
        @Composable fun confirm(modifier:Modifier) {
            YButton(word("确认入账金额","計上額を確認"),onConfirm,modifier.testTag("record-confirm-button"),primary=true)
        }
        Column(verticalArrangement=Arrangement.spacedBy(gap)) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(gap)) {
                val secondary=(if(split)Modifier.weight(1f)else Modifier.widthIn(min=80.dp)).heightIn(min=44.dp).fillMaxHeight()
                if(refundable)YButton(word("退款","返金"),onRefund,secondary.testTag("record-refund-button"),inline=true)
                YButton(word("编辑","編集"),onEdit,(if(pending)secondary else Modifier.weight(1f).fillMaxHeight()).testTag("record-edit-button"),primary=!pending,inline=pending)
                if(pending&&!split)confirm(Modifier.weight(1f).fillMaxHeight())
            }
            if(split)confirm(Modifier.fillMaxWidth())
        }
    }
}

/** What the account was charged, on one line; where the figure came from is folded away. */
@Composable private fun SettlementFacts(s:BookSnapshot,e:EventEntity,settlement:SettlementEntity) {
    val foreign=settlement.accountCurrency!=e.currency
    val account=Money(Currency.valueOf(settlement.accountCurrency),settlement.accountMinor)
    val base=Money(Currency.valueOf(s.book.currency),e.baseMinor)
    val state=if(settlement.confirmed)"" else word("（预计）","（見込み）")
    val facts=listOfNotNull(
        if(!foreign&&e.kind==EntryKind.REFUND.name&&e.amountMinor!=account.minor)
            word("退款金额","返金額") to Money(account.currency,e.amountMinor).display() else null,
        if(foreign)word("换算","換算") to Money(Currency.valueOf(e.currency),e.amountMinor).display()+" → "+account.display()+state
        else if(!settlement.confirmed)word("入账金额","計上額") to account.display()+state else null,
        if(settlement.settlementDate!=e.date||!settlement.confirmed||e.kind==EntryKind.REFUND.name)(if(settlement.confirmed)word("入账日期","計上日")else word("预计入账日期","計上予定日")) to settlement.settlementDate else null,
        if(e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name,EntryKind.REFUND.name)&&s.book.currency!=e.currency&&s.book.currency!=settlement.accountCurrency)word("本位币","基準通貨") to base.display()else null)
    if(facts.isNotEmpty())RecordFacts(facts,audit=true)
    if(!foreign&&settlement.rateSource!="statement"&&settlement.referenceRatesJson==null)return
    var open by rememberSaveable(e.id){mutableStateOf(false)}
    YDisclosure(word("换算明细","換算の明細"),open,{open=!open},Modifier.testTag("record-conversion"),toggleTag="record-conversion-toggle") {
        val expected=settlement.expectedMoney()
        RecordFacts(listOfNotNull(
            word("来源","出典") to ((when(settlement.rateSource){"manual"->word("手动填写","手入力");"statement"->word("官方明细","公式明細");else->settlement.rateSource})+" · "+settlement.rateDate),
            if(expected!=account)word("原预计入账","元の計上見込み") to expected.display()else null),audit=true)
        StoredReferenceRates(settlement.referenceRatesJson)
    }
}
