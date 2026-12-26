package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

/** Money ahead: two figures, then one list at a time. The analysis page and the future funds page share it; [range] is that page's own choice of days. */
@Composable internal fun AnalysisFutureView(s:BookSnapshot,filter:AnalysisFilter,vm:AppViewModel,onRecurring:()->Unit,onActivity:(String)->Unit,onRecord:(EventEntity)->Unit,onRisk:(String,String)->Unit,onItem:(CashTimelineItem)->Unit,onAttention:(FinancialAttention)->Unit,showBudget:Boolean=false,range:@Composable ()->Unit={}) {
    val currency=Currency.valueOf(s.book.currency)
    var attempt by remember{mutableIntStateOf(0)}
    var tab by rememberSaveable(s.book.id){mutableStateOf("timeline")}
    when(val read=rememberFinancialOutlook(s,vm,LocalDate.parse(filter.end),attempt).value) {
        FinancialOutlookRead.Loading->{range();YProgress()}
        is FinancialOutlookRead.Failure->{range();ReadFailure(word("资金资料读取失败","資金情報を読み込めません"),read.message){attempt++}}
        is FinancialOutlookRead.Ready->{
            val openRisk:(String)->Unit={onRisk(it,filter.end)}
            val stacked=outlookNarrow()
            // Keep the first gap and the later maximum or unknown date together. Bank discrepancies have their own actions.
            val unbalanced=balanceGapAccounts()
            val primary=read.risks.firstOrNull{it.firstRiskDate!=null}?.takeIf{
                it.opening.account.id !in unbalanced
            }?.opening?.account?.id
            val funds:@Composable (Modifier)->Unit={FundsSummaryCard(read,it,openRisk,primary)}
            val budget:@Composable (Modifier)->Unit={BudgetSummaryCard(read.pace,currency,it){vm.navigate("budget")}}
            if(stacked)Column(verticalArrangement=Arrangement.spacedBy(12.dp)){funds(Modifier.fillMaxWidth());budget(Modifier.fillMaxWidth())}
            else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="magazine")18.dp else 12.dp)){funds(Modifier.weight(1f).fillMaxHeight());budget(Modifier.weight(1f).fillMaxHeight())}
            BudgetForecastBasis(read.pace,currency,showBudget)
            range()
            YTabs(listOf("timeline" to word("付款时间线","支払予定"),"income" to word("预计收入","収入予定"),"held" to word("预留与在途","確保・送金中")),tab,"future-tab"){tab=it}
            when(tab) {
                "income"->ExpectedIncomeSection(s,vm,onRecord)
                "held"->HeldFunds(s,currency,onActivity,onRecord)
                else->{
                    CashRiskCards(s,read,openRisk,summaryAccount=primary)
                    FinancialAttentionList(s,read,onAttention,3)
                    CashTimelineView(s,filter,read,onItem,onRecurring)
                }
            }
        }
    }
}

@Composable private fun HeldFunds(s:BookSnapshot,currency:Currency,onActivity:(String)->Unit,onRecord:(EventEntity)->Unit) {
    val reserves=s.reserves.filter{it.active&&s.reserveRemaining(it)>0}
    if(reserves.isNotEmpty()) {
        ThemeSection(word("活动里已留的钱","シーンで確保中のお金"),info=word("留出来准备用的钱，还没有花掉。","使う予定で取り分けたお金で、まだ支出ではありません。"))
        if(reserves.size>1)YText(word("合计 ","合計 ")+Money(currency,reserves.fold(0L){sum,r->Math.addExact(sum,s.reserveRemaining(r))}).display(),LocalYohaku.current.type.body,Modifier.testTag("future-reserve-total"),number=true)
        reserves.forEach{r->FutureFundCard("reserve-${r.id}",r.name,Money(currency,s.reserveRemaining(r)).display(),word("已留","確保中"),s.activities.first{it.id==r.activityId}.name+" · "+r.date,word("查看活动","シーンを見る")){onActivity(r.activityId)}}
    }
    val transfers=s.transfers.filter{!(it.fromConfirmed&&it.toConfirmed)&&s.visibleEvents.any{e->e.id==it.eventId}}
    if(transfers.isNotEmpty())ThemeSection(word("未完成的转账","未完了の振替"))
    transfers.forEach{transfer->
        val event=s.visibleEvents.first{it.id==transfer.eventId}
        val from=s.accounts.first{it.id==event.accountId};val to=s.accounts.first{it.id==transfer.toAccountId}
        val state=when{transfer.fromConfirmed->word("在途","送金中");transfer.toConfirmed->word("转出待确认","出金確認待ち");else->word("计划","予定")}
        val sent=Money(Currency.valueOf(transfer.fromCurrency),event.amountMinor);val received=Money(Currency.valueOf(transfer.toCurrency),transfer.toMinor)
        FutureFundCard("transfer-${event.id}",from.name+" → "+to.name,sent.display(),state,(if(sent==received)"" else word("到账 ","入金 ")+received.display()+" · ")+shortPeriod(transfer.fromDate,transfer.toDate).replace(" – "," → "),word("查看转账","振替を見る")){onRecord(event)}
    }
    if(reserves.isEmpty()&&transfers.isEmpty())YEmpty(word("没有预留的钱，也没有在途的转账","確保分も送金中の振替もありません"),inline=true)
}

/** The nearest shortage, a gap in the facts, or enough money. */
@Composable private fun FundsSummaryCard(read:FinancialOutlookRead.Ready,modifier:Modifier,onRisk:(String)->Unit,summaryAccount:String?) {
    val risk=read.risks.filter{it.firstRiskDate!=null}.minByOrNull{it.firstRiskDate!!}
    val open=read.timeline.undeterminedItems()
    // Naming the amount as the gap only helps when that is all that is missing.
    val missing=if(open.isEmpty())"" else if(open.all{it.amountMinor==null})word("${open.size} 项金额未知","金額不明が ${open.size} 件")else word("${open.size} 项资料不全","情報不足が ${open.size} 件")
    val through=trendLabel(read.timeline.through)
    when {
        risk!=null->{
            val a=risk.opening.account
            val peak=risk.maximumGapMinor?.takeIf{summaryAccount!=null&&it!=risk.firstGapMinor}?.let{
                word("最多差 ","最大不足 ")+outlookAmount(a.currency,it,risk.estimated)
            }
            val unknown=risk.incompleteDate?.takeIf{summaryAccount!=null}?.let{
                word("${monthDay(it)} 起余额未知","${monthDay(it)} 以降の残高は不明")
            }
            Box(modifier.then(if(summaryAccount!=null)Modifier.testTag("cash-risk-$summaryAccount")else Modifier),propagateMinConstraints=true){
                FutureSummaryCard(if(summaryAccount!=null)"cash-risk-open-$summaryAccount"else "future-conclusion",word("资金","資金")+" · "+(if(risk.opening.actualMinor<0)word("余额为负","残高がマイナス")else monthDay(risk.firstRiskDate!!)+word(" 差"," 不足")),outlookAmount(a.currency,risk.firstGapMinor,risk.firstGapEstimated),
                    listOfNotNull(a.name,peak,unknown,missing.takeIf{it.isNotEmpty()}).joinToString("\n"),true,Modifier.fillMaxWidth()){onRisk(a.id)}
            }
        }
        open.isNotEmpty()->FutureSummaryCard("future-conclusion",word("资金 · 到 $through","資金・$through まで"),word("无法判断","判断できません"),missing,true,modifier,isText=true)
        else->FutureSummaryCard("future-conclusion",word("资金 · 到 $through","資金・$through まで"),word("够用","足りています"),"",false,modifier,isText=true)
    }
}
