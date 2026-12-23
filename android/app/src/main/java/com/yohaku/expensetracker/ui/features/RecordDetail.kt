package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.first

@Composable internal fun Detail(s:BookSnapshot,e:EventEntity,onEdit:()->Unit,onDelete:()->Unit,vm:AppViewModel,onRefund:()->Unit,onConfirm:()->Unit,onRecord:(EventEntity)->Unit,onMerchantHistory:()->Unit) {
    RecordDetailCore(s,e)
    s.settlements.find{it.eventId==e.id}?.takeIf{it.settlementDate!=e.date||it.rateSource=="statement"||it.accountCurrency!=e.currency||!it.confirmed||e.kind==EntryKind.REFUND.name}?.let{settlement->
        RecordFacts(listOf(
            word("原币金额","原通貨額") to Money(Currency.valueOf(e.currency),e.amountMinor).display(),
            (if(settlement.confirmed)word("账户实际入账","口座の実計上額")else word("预计入账 · 待确认","計上見込み・確認待ち")) to Money(Currency.valueOf(settlement.accountCurrency),settlement.accountMinor).display(),
            word("原预计入账","元の計上見込み") to settlement.expectedMoney().display(),
            word("实际 / 预计入账日期","実際・予定計上日") to settlement.settlementDate,
            word("保存的换算来源 / 日期","保存した換算情報・日付") to ((when(settlement.rateSource){"manual"->word("手动填写","手入力");"statement"->word("核对流水","照合明細");else->settlement.rateSource})+" · "+settlement.rateDate)
        ),audit=true)
    }
    if(e.cardPaymentChoice!=null) {
        val finance by vm.financialState.collectAsStateWithLifecycle()
        CardPaymentFacts(e,finance?.takeIf{it.book.id==s.book.id}?.rules?.firstOrNull{it.id==e.cardPaymentRuleId},s.accounts.first{it.id==e.accountId}.currency)
    }
    StoredReferenceRates(s.settlements.firstOrNull{it.eventId==e.id}?.referenceRatesJson)
    if(e.currency!=s.book.currency&&e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name,EntryKind.REFUND.name))YText(word("本位币统计：","基準通貨集計：")+Money(Currency.valueOf(s.book.currency),e.baseMinor).display(),12,number=true)
    if(e.kind==EntryKind.EXPENSE.name&&e.budgetExcluded)YText(word("不计入预算","予算に含めない"),11)
    if(e.historicalIncluded)YText(word("已包含在期初余额","期首残高に含まれます"),11)
    val settlement=s.settlements.find{it.eventId==e.id}
    if(e.kind in listOf(EntryKind.EXPENSE.name,EntryKind.INCOME.name,EntryKind.REFUND.name)&&settlement!=null&&(settlement.accountCurrency!=e.currency||!settlement.confirmed))YButton(word("确认实际入账金额","実計上額を確認"),onConfirm,primary=true)
    s.repayments.firstOrNull{it.eventId==e.id}?.let{FinancialRepaymentFacts(s,e,it,vm)}
    RecordStatementSides(s,e,vm)
    s.contracts.firstOrNull{it.fundingEventId==e.id}?.let{FinancialBorrowingFacts(s,it)}
    s.transfers.find{it.eventId==e.id}?.let{TransferFacts(s,e,it,s.expenseComponents.filter{c->c.eventId==e.id})}
    val linked=s.settlements.filter{it.originalEventId==e.id}
    val refunds=s.visibleEvents.filter{r->linked.any{it.eventId==r.id}}
    val expense=e.kind==EntryKind.EXPENSE.name
    if(expense) {
        if(refunds.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().testTag("refund-history"),verticalArrangement=Arrangement.spacedBy(15.dp)) {
            ThemeSection(word("原消费与退款","元の購入と返金"),"REFUND HISTORY")
            RecordFacts(listOf(
                word("原币累计退款","原通貨の返金合計") to Money(Currency.valueOf(e.currency),refunds.filter{r->linked.any{it.eventId==r.id&&it.confirmed}}.sumOf{it.amountMinor}).display(),
                word("原消费月剩余净支出","元の購入月の純支出残額") to Money(Currency.valueOf(s.book.currency),s.netExpense(e)).display()
            ),audit=true)
            val confirmedOriginal=refunds.filter{r->linked.any{it.eventId==r.id&&it.confirmed}}.sumOf{it.amountMinor}
            if(confirmedOriginal==e.amountMinor&&s.netExpense(e)!=0L)YText(word("原币已全额退款，剩余为退款换算 / 收支差异，不据此认定手续费。","原通貨は全額返金済み。残額は換算・収支の差額で、手数料とは断定しません。"),11,color=LocalYohaku.current.muted)
            TransactionList(s,refunds.sortedByDescending{it.date},onRecord)
            }
        }
    }
    // Edit shares the refund line at the refund button's height; without a refund it keeps that slot alone.
    YActionRow {
        YButton("↺ "+word("编辑记录","記録を編集"),onEdit,Modifier.testTag("record-edit-button"),primary=true,compact=true)
        if(expense&&refunds.sumOf{it.amountMinor}<e.amountMinor)YButton(word("记录退款","返金を記録"),onRefund)
    }
    if(expense&&refunds.sumOf{it.amountMinor}>=e.amountMinor)YText(word("原币退款已全部记录，实际收支差额仍保留在原消费月。","原通貨の返金は全額記録済み。実収支の差額は元の購入月に保持します。"),11)
    settlement?.originalEventId?.let{id->s.visibleEvents.find{it.id==id}?.let{original->YLink(word("查看原消费","元の購入を見る"),{onRecord(original)})}}
    s.occurrences.filter{it.eventId==e.id}.takeIf{it.isNotEmpty()}?.let{list->RecordFacts(list.map{o->word("关联周期实例","関連する定期予定") to (o.name+" · "+o.scheduledDate)},audit=true)}
    s.treats.find{it.eventId==e.id}?.let{treat->
        ThemeSection(word("活动内互请份额","シーンのごちそうの取り分"),"SHARED PORTIONS")
        s.allocations.filter{it.treatId==treat.id}.forEach{a->YText((if(a.participant=="ME")word("本人","自分")else s.friends.first{it.id==a.friendId}.name)+" · "+Money(Currency.valueOf(treat.currency),a.amountMinor).display(),14)}
    }
    s.reserveUses.filter{it.eventId==e.id}.forEach{u->YText(word("使用预留：","使用した確保：")+s.reserves.first{it.id==u.reserveId}.name+" · "+Money(Currency.valueOf(s.book.currency),u.amountMinor).display(),13)}
    RecordMediaPanel(s,e,vm)
    RevisionHistory(s,e,vm)
    YActionRow {
        YLink(word("商户操作历史","お店の操作履歴"),onMerchantHistory,Modifier.testTag("record-merchant-history"))
        YLink(word("移至回收站","ごみ箱に移動"),onDelete,Modifier.testTag("record-trash-preview"))
    }
}
