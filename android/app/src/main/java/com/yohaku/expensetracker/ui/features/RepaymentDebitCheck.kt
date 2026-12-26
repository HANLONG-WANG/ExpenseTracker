package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Asked once for a debit whose date has passed, before any form: was it taken, and for how much? */
@Composable internal fun RepaymentDebitCheck(s:BookSnapshot,account:AccountEntity,finance:FinancialGraph,vm:AppViewModel,scope:RepaymentScope,
    due:Map<String,RepaymentSuggestion>,stale:Set<String>,today:String,onAnswer:(sameAmount:Boolean)->Unit,onCorrect:(String?)->Unit,onClose:()->Unit) {
    val t=LocalYohaku.current
    val currency=Currency.valueOf(account.currency)
    val date=requireNotNull(scope.date)
    val payer=s.accounts.firstOrNull{it.id==scope.payer}
    val reviews=balanceReviewProjections()
    val original=remember(finance,date){finance.statementTotalsByDebitDate()[account.id to date]?.takeIf{it.status=="confirmed"&&it.money.currency==currency}}
    val cycle=remember(original,date,s.cardRules,account){
        if(original==null)null else statementCycles(account,s.cardRules).takeWhile{it.start.toString()<=date}.singleOrNull{
            if(original.month!=null)it.closingMonth.toString()==original.month else it.paymentDate.toString()==date
        }
    }
    val local=remember(s,finance,reviews,cycle,today){
        cycle?.let{
            val saved=finance.currentRequests().find{it.accountId==account.id&&it.originalPeriod==cycle.closingMonth.toString()}
            if(saved!=null)s.requestDetail(finance,saved.input(),LocalDate.parse(today),reviews,saved).localMinor
            else s.periodComposition(finance,account.id,cycle.closingMonth,LocalDate.parse(today),finance.statementBatches).periodLocalTotal(0)
        }
    }
    val difference=remember(original,local,reviews,s){
        if(original==null||local==null||original.money.minor==local)null else {
            val source=reviews.filter{r->r.batch.accountId==account.id&&r.file.statement_info?.let{it.scope=="whole_period"&&it.payment_date==date}==true}
                .maxWithOrNull(compareBy({it.file.complete&&it.rows.isNotEmpty()},{it.batch.createdAt}))
            source?.let{s.periodDifference(finance,it,date,original.money.minor,local)}?:PeriodDifference(original.money.minor-local,emptyList(),emptyList(),emptyList(),0)
        }
    }
    val unknown=scope.rows.filter{due[it.bill.id]?.paid==null}
    val sameLabel=scope.suggestedMinor?.let{val shown=financialAmount(currency,it);word("已扣 $shown","$shown で引落済み")}
    val simple=scope.rows.size==1&&sameLabel!=null&&unknown.isEmpty()&&difference==null
    DebitCheckSurface(simple,onClose,actions={
        if(difference!=null&&cycle!=null)YButton(word("先核对","先に照合する"),{
            onClose();vm.openStatementPeriod(StatementPeriodTarget(s.book.id,account.id,cycle.start.toString(),cycle.end.toString()))
        },Modifier.fillMaxWidth().testTag("debit-review-period"),primary=true)
        sameLabel?.let{YButton(it,{onAnswer(true)},Modifier.fillMaxWidth().testTag("finance-debit-as-shown"),primary=difference==null)}
        YButton(if(sameLabel==null)word("已扣，填写金额","引落済み・金額を入力")else word("金额不同","別の金額で引落済み"),{onAnswer(false)},
            Modifier.fillMaxWidth().testTag("finance-debit-different"),primary=sameLabel==null)
        YLink(word("还没扣","まだ引き落とされていない"),onClose,Modifier.align(Alignment.CenterHorizontally).testTag("finance-debit-unpaid"))
    }){
        Column(Modifier.fillMaxWidth().testTag("finance-debit-check"),verticalArrangement=Arrangement.spacedBy(6.dp)){
            YText(account.name,t.type.body,color=t.muted)
            YText(financialAmount(currency,scope.suggestedMinor),38,Modifier.testTag("finance-debit-amount"),number=true,lineHeightMultiplier=1.25f)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                YText(md(date)+" · "+(payer?.name?:word("付款账户未定","支払口座未定")),t.type.section,Modifier.weight(1f,fill=false))
                val days=ChronoUnit.DAYS.between(LocalDate.parse(date),LocalDate.parse(today))
                YStatusTag(word("已过 $days 天","$days 日経過"),warning=true)
            }
        }
        unknown.forEach{row->
            val state=when{
                row.plan.id in stale&&!row.bill.confirmed->word("待重算","再計算待ち")
                row.outstanding.feeUnknown->word("息费未知","利息・手数料不明")
                else->word("金额未知","金額不明")
            }
            FinancialRepaymentSummary(billDetailName(row.plan.name,row.plan.origin)+word(" 第 ${row.bill.number} 期"," 第 ${row.bill.number} 回")+" · "+state,"debit-unknown-${row.bill.id}"){
                YActionRow{
                    YButton(word("按官方明细确认这期","公式明細どおりに確定"),{onCorrect(row.bill.id)},Modifier.testTag("debit-confirm-${row.bill.id}"),compact=true)
                    if(row.plan.id in stale)YButton(word("查看计划","プランを見る"),{onClose();vm.openAccountPage(account.id,"rules","plans/${row.plan.id}")},compact=true)
                }
            }
        }
        if(difference!=null)PeriodDifferenceNote(s,requireNotNull(original).money.minor,requireNotNull(local),difference,currency)
        if(scope.rows.size>1){
            var open by rememberSaveable{mutableStateOf(false)}
            YDisclosure(word("金额构成","金額の内訳"),open,{open=!open},summary=word("${scope.rows.size} 项账单","請求 ${scope.rows.size} 件"),toggleTag="finance-debit-parts"){
                RecordFacts(scope.rows.map{row->billDetailName(row.plan.name,row.plan.origin)+word(" · 第${row.bill.number}期"," · 第${row.bill.number}回") to
                    (due[row.bill.id]?.paid?.let{financialAmount(currency,it)}?:word("金额未知","金額不明"))})
            }
        }
        if(scope.rows.isNotEmpty())YLink(word("改账单金额","請求額を修正"),{onCorrect(scope.rows.singleOrNull()?.bill?.id)},Modifier.testTag("debit-correct"))
    }
}

/** In a straightforward check the answers sit directly under the amount. Longer reviews keep their fixed actions. */
@Composable private fun DebitCheckSurface(simple:Boolean,onClose:()->Unit,actions:@Composable ColumnScope.()->Unit,
    content:@Composable ColumnScope.()->Unit) {
    val title=word("扣了吗？","引落済みですか？")
    if(simple)YSheet(title,onClose,action=LocalFlowMenu.current){
        content()
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp),content=actions)
    }else FinancialFlow(title,0,onClose,onClose,showSteps=false,actions=actions,content=content)
}

/** The two totals, their difference, and the records or rows it comes from. */
@Composable internal fun PeriodDifferenceNote(s:BookSnapshot,original:Long,local:Long,difference:PeriodDifference,currency:Currency) {
    ReviewComparison(Money(currency,original).display(),Money(currency,local).display(),word("官方明细确定额","公式明細の確定額"),word("账本合计","帳簿の合計"))
    ReviewWarning(word("与官方明细相差 ${Money(currency,Math.abs(difference.totalMinor)).display()}，请先核对","公式明細との差額 ${Money(currency,Math.abs(difference.totalMinor)).display()}。先に照合してください"),Modifier.testTag("debit-difference"))
    PeriodDifferenceParts(difference,currency)
}

/** The records and rows a difference comes from, once the two totals are already on screen. */
@Composable internal fun PeriodDifferenceParts(difference:PeriodDifference,currency:Currency) {
    var open by rememberSaveable{mutableStateOf(false)}
    val groups=listOf(word("仅官方明细有","公式明細のみ") to difference.originalOnly,word("仅账本有","帳簿のみ") to difference.ledgerOnly,word("金额不同","金額の違い") to difference.changed)
        .filter{it.second.isNotEmpty()}
    if(groups.isEmpty()&&difference.openingMinor==0L)return
    val rest=difference.unexplainedMinor
    YDisclosure(word("差额来自哪里","差額の内訳"),open,{open=!open},toggleTag="debit-difference-parts",
        summary=(groups.map{(name,rows)->name+word(" ${rows.size} 笔"," ${rows.size} 件")}+listOfNotNull(word("期初欠款","期首残債").takeIf{difference.openingMinor!=0L})).joinToString(" · ")){
        groups.forEach{(name,rows)->FinancialReviewSection(name+" · "+signedMoney(currency,rows.sumOf{it.minor})){
            RecordFacts(rows.map{(it.name.ifBlank{word("未命名","名称なし")}+" · "+md(it.date)) to signedMoney(currency,it.minor)})
        }}
        RecordFacts(listOfNotNull((word("期初欠款与官方明细不同","公式明細との期首残債の差額") to signedMoney(currency,difference.openingMinor)).takeIf{difference.openingMinor!=0L},
            (word("还没找到原因","原因不明") to signedMoney(currency,rest)).takeIf{rest!=0L}))
    }
}
