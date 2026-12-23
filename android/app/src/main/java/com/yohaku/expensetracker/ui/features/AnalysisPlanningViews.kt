package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

@Composable internal fun AnalysisFutureView(s:BookSnapshot,filter:AnalysisFilter,vm:AppViewModel,onRecurring:()->Unit,onActivity:(String)->Unit,onTransfer:(EventEntity)->Unit,onFinancial:(String)->Unit={},outlook:FinancialOutlookRead?=null,onRisk:((String)->Unit)?=null,onTimelineItem:((CashTimelineItem)->Unit)?=null,onOutlookRetry:(()->Unit)?=null,beforeTimeline:@Composable ()->Unit={}) {
    val currency=Currency.valueOf(s.book.currency)
    var attempt by remember{mutableIntStateOf(0)}
    val read=outlook?:rememberFinancialOutlook(s,vm,LocalDate.parse(filter.end),attempt).value
    (read as? FinancialOutlookRead.Ready)?.let{x->FutureConclusion(x,onRisk)}
    CashTimelineView(s,filter,vm,onRecurring,onActivity,onTransfer,onFinancial,read,onTimelineItem,onOutlookRetry?:{attempt+=1},beforeTimeline)
    ExpectedIncomeSection(s,vm,onTransfer)
    YLink(word("管理固定支出","固定費を管理"),onRecurring,Modifier.testTag("future-manage-recurring"),arrow=true)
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
        FutureFundCard("transfer-${event.id}",from.name+" → "+to.name,sent.display(),state,(if(sent==received)"" else word("到账 ","入金 ")+received.display()+" · ")+shortPeriod(transfer.fromDate,transfer.toDate).replace(" – "," → "),word("查看转账","振替を見る")){onTransfer(event)}
    }
}

/** What the plans add up to, before any list: the nearest shortage, a gap in the facts, or enough money. */
@Composable private fun FutureConclusion(read:FinancialOutlookRead.Ready,onRisk:((String)->Unit)?) {
    val risk=read.risks.filter{it.firstRiskDate!=null}.minByOrNull{it.firstRiskDate!!}
    val open=read.timeline.undeterminedItems()
    // Naming the amount as the gap only helps when that is all that is missing.
    val missing=if(open.all{it.amountMinor==null})word("${open.size} 项金额未知","金額不明が ${open.size} 件")else word("${open.size} 项资料不全","情報不足が ${open.size} 件")
    val excluding=word("不含预计收入","収入予定は含まない")
    val through=trendLabel(read.timeline.through)
    if(risk!=null) {
        val account=risk.opening.account
        YLead(trendLabel(risk.firstRiskDate!!)+" · "+account.name+word(" 不足"," 不足"),outlookAmount(account.currency,risk.firstGapMinor,risk.firstGapEstimated),
            Modifier.testTag("future-conclusion").then(if(onRisk!=null)Modifier.clickable(role=Role.Button,onClickLabel=word("处理这个缺口","この不足に対応する")){onRisk(account.id)} else Modifier),status=excluding+if(open.isNotEmpty())word(" · 另有 ","・ほかに")+missing else "")
    } else if(open.isNotEmpty())
        YLead(word("到 $through","$through まで"),word("有 ","")+missing+word("，无法判断","あり、判断できません"),Modifier.testTag("future-conclusion"),status=excluding,amountIsText=true)
    else YLead(word("到 $through","$through まで"),word("资金足够","資金は足りています"),Modifier.testTag("future-conclusion"),status=excluding,amountIsText=true)
}
