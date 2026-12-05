package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

@Composable internal fun outlookAmount(currency:String,value:Long?,estimated:Boolean=false,sign:String="")=value?.let{(if(estimated)"≈ "else"")+sign+Money(Currency.valueOf(currency),it).display()}?:word("未知","不明")

@Composable internal fun CashTimelineItem.signedAmount()=amountMinor?.let{
    outlookAmount(currency,it,estimated,if(incoming)"+"else"−")
}?:word("金额未知","金額不明")

@Composable internal fun attentionLabel(reason:String)=when(reason) {
    "CARD_PAYMENT_CHOICE_REQUIRED"->word("消费尚未选择付款方式","利用時の支払方法が未選択")
    "CARD_INSTALLMENT_PERIODS_UNSUPPORTED"->word("消费分期次数需核对","利用時の分割回数を確認")
    "plan.deferredMonth"->financialIssueName(reason)
    "UNASSIGNED_OPENING"->word("期初本金尚未安排","期首元金が未割当て")
    "RECONCILIATION_REMAINDER"->word("退款或重核后仍有未安排本金","返金・再確認後の元金が未割当て")
    "BILL_PAYMENT_ACCOUNT"->word("账单缺有效付款账户","請求の引落口座が未設定・停止中")
    "UNSCHEDULED_PURCHASE"->word("消费尚未对应账期","利用分の支払予定が未設定")
    "UNSCHEDULED_BORROWING"->word("借入尚未对应还款计划","借入に返済予定が未設定")
    "UNALLOCATED_CLEARING"->word("实际清偿尚未分配到具体义务","実際の返済が個別債務に未充当")
    "CLEARING_AFTER_DUE"->word("记录的清偿日晚于账单到期日，请核对付款时间","記録した返済日が請求期日より後です。支払時期を確認")
    else->cashIssue(reason)
}

@Composable private fun Modifier.riskFrame():Modifier {
    val t=LocalYohaku.current
    return then(when(t.id) {
        "magazine"->Modifier.background(Color(0xfff8f2e7)).border(1.dp,t.warm).drawBehind{drawLine(t.warm,Offset.Zero,Offset(0f,size.height),3.dp.toPx())}.padding(13.dp,17.dp)
        "journal"->Modifier.rotate(-.3f).background(Color(0xfffff4d6)).drawBehind{drawRect(Color(0xffc6b691),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))}.padding(13.dp,17.dp)
        else->Modifier.shadow(2.dp,RoundedCornerShape(16.dp)).background(Color(0xfff4e0c2),RoundedCornerShape(16.dp)).padding(14.dp,18.dp)
    })
}

@Composable internal fun RiskConclusion(risk:CashAccountRisk) {
    val currency=risk.opening.account.currency
    risk.firstRiskDate?.let{date->
        val amount=outlookAmount(currency,risk.firstGapMinor,risk.firstGapEstimated)
        YText(word("${date} 首次不足 $amount","${date} 初回の不足 $amount"),16,color=LocalYohaku.current.warm)
        if(risk.firstGapEstimated&&risk.firstGapLowerBoundMinor!=null) {
            val bound=outlookAmount(currency,risk.firstGapLowerBoundMinor)
            YText(word("已知至少差 $bound","少なくとも $bound 不足"),12)
        }
    }
    risk.incompleteDate?.let{YText(word("${it} 起余额未知","${it} 以降の残高は不明"),12)}
}

@Composable internal fun CashAccountRisk.baselineMaximumGapFact()=
    word("期间最大缺口（不含预计收入）","期間中の最大不足額（収入見込みなし）") to
        outlookAmount(opening.account.currency,maximumGapMinor,estimated)

@Composable internal fun CashRiskCard(risk:CashAccountRisk,modifier:Modifier,action:@Composable ()->Unit={}) {
    val a=risk.opening.account
    Column(modifier.fillMaxWidth().riskFrame(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(a.name+" · "+a.currency,if(LocalYohaku.current.id=="journal")16 else 14)
        RiskConclusion(risk)
        BalanceGapActions(a)
        RecordFacts(listOf(
            word("当前备款缺口","現在の準備不足") to outlookAmount(a.currency,risk.currentGapMinor,risk.nextNeedEstimated),
            risk.baselineMaximumGapFact(),
            word("含预计收入情景最大缺口","収入見込みありの最大不足") to outlookAmount(a.currency,risk.includingIncomeGapMinor,risk.includingEstimated)
        ),framed=true)
        action()
    }
}

@Composable internal fun CashRiskCards(s:BookSnapshot,ready:FinancialOutlookRead.Ready,onRisk:(String)->Unit,limit:Int=Int.MAX_VALUE) {
    val unbalanced=balanceGapAccounts()
    val risks=ready.risks.filter{it.opening.account.id in unbalanced||it.currentGapMinor?.let{n->n>0}==true||it.firstRiskDate!=null||it.incompleteDate!=null}
    risks.take(limit).forEach{risk->
        val a=risk.opening.account
        CashRiskCard(risk,Modifier.testTag("cash-risk-${a.id}")) {
            YButton(word("核对并处理","確認・対応する"),{onRisk(a.id)},Modifier.testTag("cash-risk-open-${a.id}"),inline=true)
        }
    }
    s.accounts.filter{it.id in unbalanced&&AccountType.valueOf(it.type).debt}.take(limit).forEach{debt->
        ThemeAuditPanel(debt.name){BalanceGapActions(debt)}
    }
    if(risks.isEmpty())YText(word("在上述范围的已知安排中，未见付款账户缺口。未安排及资料不足的部分另列。","上記範囲の既知予定では引落口座の不足は見られません。未設定・未補完分は別に表示。"),11,color=LocalYohaku.current.muted)
}

@Composable internal fun FinancialAttentionList(s:BookSnapshot,ready:FinancialOutlookRead.Ready,onAttention:(FinancialAttention)->Unit,limit:Int=Int.MAX_VALUE) {
    if(ready.attention.isEmpty())return
    ThemeSection(word("需要先核对的资料","先に確認する情報"),"TO CHECK",afterFrame=true)
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp)) {
        ready.attention.take(limit).forEach{item->
            AttentionRow(listOfNotNull(s.accounts.firstOrNull{it.id==item.accountId}?.name,item.scheduledDate,item.name).joinToString(" · "),attentionLabel(item.reason),{onAttention(item)},Modifier.testTag("outlook-attention-${item.id}"),last=item===ready.attention.take(limit).last())
        }
    }
}

/** One full-width row per item keeps a stack of checks aligned instead of ragged outline buttons. */
@Composable private fun AttentionRow(account:String,reason:String,onClick:()->Unit,modifier:Modifier=Modifier,last:Boolean=false) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val frame=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(13.dp)).border(1.dp,Color(0xffead6b8),RoundedCornerShape(13.dp)).padding(horizontal=14.dp,vertical=12.dp)
        else if(last&&!journal)Modifier.padding(vertical=12.dp)
        else Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)}.padding(vertical=12.dp)
    Row(modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).then(frame),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(t.warm,androidx.compose.foundation.shape.CircleShape))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            if(account.isNotEmpty())YText(account,if(journal)11 else 9,color=t.muted)
            YText(reason,if(journal)14 else 12)
        }
        YText("→",12,color=t.muted)
    }
}

@Composable internal fun ScheduledCashRow(item:CashTimelineItem,s:BookSnapshot,onClick:()->Unit,last:Boolean=false) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val narrow=with(LocalDensity.current){LocalWindowInfo.current.containerSize.width.toDp()}<=360.dp||LocalDensity.current.fontScale>1.1f
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{if(!last)drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=17.dp)
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))}.padding(vertical=17.dp)
        else->Modifier.shadow(2.dp,RoundedCornerShape(14.dp)).background(Color(0xfffff8e8),RoundedCornerShape(14.dp)).border(1.dp,Color(0xffe3cda8),RoundedCornerShape(14.dp)).padding(11.dp,20.dp)
    }
    val amount=item.paidTowardEstimateMinor?.let{word("已付 ","支払済み ")+outlookAmount(item.currency,it)}?:item.signedAmount()
    val account=s.accounts.firstOrNull{it.id==item.accountId}
    Column(Modifier.fillMaxWidth().testTag("outlook-item-${item.id}").clickable(role=Role.Button,onClick=onClick).then(frame),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(if(narrow)8.dp else 11.dp)) {
            YText(item.scheduledDate.takeLast(5).replace('-','/'),if(objects)12 else 16,Modifier.then(if(objects)Modifier.background(Color(0xffeee2cb),RoundedCornerShape(7.dp)).padding(5.dp,8.dp)else Modifier).width(if(objects)50.dp else if(narrow)42.dp else 48.dp),number=true,color=t.muted)
            Column(Modifier.weight(1f)) {
                val title=if(item.name in EntryKind.entries.map{it.name})entryKindName(EntryKind.valueOf(item.name))else item.name
                YText(title,if(narrow)11 else if(journal)15 else 12)
                YText((account?.name?:word("付款账户未确定","引落口座未定"))+" · "+when{item.kind=="EXPECTED_INCOME"->word("预计收入 · 未到账","収入予定・未入金");item.kind=="RESERVE"->word("预留 · 非已花","資金確保・未支出");item.estimated->word("预计 / 待确认","見込み・確認待ち");else->word("已确认安排","確定した予定")},if(journal)11 else 9,color=t.muted)
                if(narrow)YText(amount,if(item.amountMinor==null)12 else 16,number=item.amountMinor!=null,color=if(item.amountMinor==null)t.warm else t.ink)
            }
            if(!narrow)YText(amount,if(item.amountMinor==null)13 else if(t.id=="magazine")19 else 17,number=item.amountMinor!=null,color=if(item.amountMinor==null)t.warm else t.ink)
        }
        if(item.scheduledDate<item.date)YText(word("原日期已过，请核对实际执行。","元の日付は経過しています。実際の処理を確認。"),11,color=t.warm)
        CashItemEvidence(item)
    }
}

@Composable internal fun HomeFinancialOutlook(s:BookSnapshot,vm:AppViewModel,onCalendar:()->Unit,onForecast:()->Unit,onRisk:(String)->Unit,onItem:(CashTimelineItem)->Unit,onGroup:(CashTimelineItem)->Unit,onAttention:(FinancialAttention)->Unit,onImportant:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle();var attempt by remember{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,today.plusDays(90),attempt)
    ThemeSection(word("重要事项","大事な予定"),"IMPORTANT",word("全部事项","すべて"),onImportant,pageGap=15,linkTag="home-important",afterFrame=true)
    when(val value=read) {
        FinancialOutlookRead.Loading->YText(word("正在读取近期安排…","直近の予定を読込中…"),11)
        is FinancialOutlookRead.Failure->{YText(value.message,12);YButton(word("重新读取","再読込"),{attempt++})}
        is FinancialOutlookRead.Ready->{
            OutlookRange(value.timeline.asOf,value.timeline.through)
            CashRiskCards(s,value,onRisk,1)
            val pace=value.pace
            if(pace.actualOverMinor?.let{it>0}==true||pace.projectedOverMinor?.let{it>0}==true)YLink(word("预算已超出或按当前节奏预计超出，查看原因","予算超過・現在のペースで超過見込み。理由を見る"),onForecast,Modifier.testTag("home-budget-risk"))
            FinancialAttentionList(s,value,onAttention,3)
            ThemeSection(word("接下来的付款","これからのお支払い"),"UP NEXT",word("日历","カレンダー"),onCalendar,pageGap=15)
            // Only debt repayments and fixed payments; card purchases debited together share one row.
            val groups=value.payments.upcomingPaymentGroups().take(3)
            if(groups.isEmpty())YEmpty(word("未来 90 天暂无已知付款安排","今後90日間、既知の支払予定はありません"))
            groups.forEach{g->
                val first=g.item;val single=g.count==1
                val debt=s.accounts.firstOrNull{it.id==first.sourceId}?.name
                val name=when {
                    first.kind=="RECURRENCE"||single&&first.kind!="BILL"||debt==null->first.name
                    single->debt+" · "+first.name
                    else->debt+word(" · ${g.count}笔"," · ${g.count}件")
                }
                val row=first.copy(name=name,amountMinor=g.cashRequiredMinor,estimated=g.payments.any{it.item.estimated},
                    issue=if(single)first.issue else g.issues.firstOrNull(),lowerBoundMinor=if(single)first.lowerBoundMinor else null)
                ScheduledCashRow(row,s,{if(single)onItem(first)else onGroup(first)},g===groups.last())
            }
            YLink(word("查看未来资金与预算风险","将来の資金・予算リスクを見る"),onForecast,Modifier.testTag("home-open-forecast"),arrow=true)
        }
    }
}

@Composable internal fun PaymentCalendarScreen(s:BookSnapshot,vm:AppViewModel,onItem:(CashTimelineItem)->Unit,onForecast:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle();val current=YearMonth.from(today)
    var monthText by rememberSaveable(s.book.id){mutableStateOf(current.toString())}
    val month=maxOf(YearMonth.parse(monthText),current)
    var attempt by remember{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,month.atEndOfMonth(),attempt)
    YLead(word("接下来的每一天。","これからの支払日。"),word("保留原币与原日期，点开处理对应安排。","元通貨・元の日付を保持。予定を開いて対応。"),"PAYMENT CALENDAR",pageFlow=true)
    MonthChooser(month.toString(),{monthText=it},"payment-calendar-prev","payment-calendar-next","payment-calendar-month",previousEnabled=month>current)
    YText(word("包括未完成付款、周期、主动预留、在途与预计收入；预计收入不表示已到账。过期未完成项保留原日期列于本月。","未完了の支払・定期予定・資金確保・振替・収入予定を含みます。収入予定は未入金。期限経過の未完了分は元の日付のまま今月に表示。"),11)
    when(val value=read) {
        FinancialOutlookRead.Loading->YText(word("正在读取…","読込中…"),12)
        is FinancialOutlookRead.Failure->{YText(value.message,12);YButton(word("重新读取","再読込"),{attempt++})}
        is FinancialOutlookRead.Ready->{
            val rows=value.timeline.steps.filter{it.item.date.take(7)==month.toString()&&(it.item.accountDeltaMinor!=0L||it.item.paidTowardEstimateMinor!=null||it.item.issue=="FEE_PENDING")}
            if(rows.isEmpty())YEmpty(word("本月没有已知安排","今月の既知の予定はありません"))
            rows.forEach{ScheduledCashRow(it.item,s,{onItem(it.item)},it===rows.last())}
        }
    }
    YButton(word("检查未来资金缺口","将来の不足を確認"),onForecast,Modifier.testTag("calendar-open-forecast"))
}

@Composable internal fun FinancialRiskActions(s:BookSnapshot,vm:AppViewModel,accountId:String,onClose:()->Unit,onItem:(CashTimelineItem)->Unit,onForecast:()->Unit,onIncome:(String)->Unit,onTransfer:(String,String)->Unit,onActualIncome:(String)->Unit) {
    YSheet(word("核对资金安排","資金予定を確認"),onClose) {
        val today by vm.today.collectAsStateWithLifecycle();var attempt by remember{mutableIntStateOf(0)}
        val read by rememberFinancialOutlook(s,vm,today.plusDays(90),attempt)
        when(val value=read) {
            FinancialOutlookRead.Loading->YText(word("正在读取…","読込中…"),12)
            is FinancialOutlookRead.Failure->{YText(value.message,12);YButton(word("重新读取","再読込"),{attempt++})}
            is FinancialOutlookRead.Ready->{
                val risk=value.risks.firstOrNull{it.opening.account.id==accountId}
                if(risk==null){YText(word("账户资料已变化，请返回重新核对。","口座情報が変わりました。戻って確認してください。"),12);return@YSheet}
                val a=risk.opening.account
                YText(a.name+" · "+a.currency,18)
                BalanceGapActions(a)
                RecordFacts(listOf(word("今日实际资金","本日の実資金") to outlookAmount(a.currency,risk.opening.actualMinor),word("最近备款日所需（含逾期）","直近の必要資金（期日経過分を含む）") to outlookAmount(a.currency,risk.nextNeedMinor,risk.nextNeedEstimated),word("当前备款缺口","現在の準備不足") to outlookAmount(a.currency,risk.currentGapMinor,risk.nextNeedEstimated)))
                YText(value.timeline.asOf+" → "+value.timeline.through,12)
                FinancialExplanation(word("扣后余额怎么算","引落後残高の計算"),word("其他账户资金需实际转入；预计收入仅作情景。同日没有顺序时先扣后入，预留不等于已花。","他口座からは実際の振替が必要。収入予定は別シナリオ。同日の順序が不明なら出金を先に計算し、資金確保は支出済みではありません。"))
                val other=s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt&&it.id!=a.id}.sortedByDescending{it.currency==a.currency}.firstOrNull()
                if(other!=null)YButton(word("记录转入 / 换汇","振替・両替を記録"),{onTransfer(other.id,a.id)},Modifier.testTag("risk-transfer-${a.id}"),primary=true,haptic=Haptic.Compose)
                val steps=value.timeline.steps.filter{it.item.accountId==a.id&&(it.item.accountDeltaMinor!=0L||it.item.paidTowardEstimateMinor!=null||it.item.issue=="FEE_PENDING")}
                YActionRow {
                    YButton(word("补记已实际到账收入","実入金の記録を補完"),{onActualIncome(a.id)},Modifier.testTag("risk-actual-income-${a.id}"),haptic=Haptic.Compose)
                    YButton(word("添加预计收入情景","収入予定のシナリオを追加"),{onIncome(a.id)},Modifier.testTag("risk-expected-income-${a.id}"))
                    if(steps.isEmpty())YButton(word("查看完整资金时间线","資金予定の全体を見る"),onForecast)
                }
                if(steps.isNotEmpty()){
                    steps.forEach{ScheduledCashRow(it.item,s,{onItem(it.item)},it===steps.last())}
                    YButton(word("查看完整资金时间线","資金予定の全体を見る"),onForecast)
                }
            }
        }
    }
}

@Composable internal fun FinancialForecastScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit,onFinancial:(String)->Unit,onRisk:(String)->Unit,onAttention:(FinancialAttention)->Unit,onItem:(CashTimelineItem)->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    var through by rememberSaveable(s.book.id){mutableStateOf(today.plusDays(90).toString())}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var attempt by remember{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,LocalDate.parse(through),attempt)
    AnalysisFutureView(s,AnalysisFilter(today.toString(),through),vm,{vm.navigate("recurring")},{vm.openActivity.value=it;vm.navigate("life")},onRecord,onFinancial,read,onItem,{attempt++}) {
        YDateFields(listOf(YDateField("through",word("预测截至日期","予測終了日"),through)),owner,{owner=it},{_,v->through=maxOf(v,today.toString())})
        if(read is FinancialOutlookRead.Ready) {
            val value=read as FinancialOutlookRead.Ready
            ThemeSection(word("当前与未来账户风险","現在・将来の口座リスク"),"CASH RISKS")
            CashRiskCards(s,value,onRisk);FinancialAttentionList(s,value,onAttention)
        }
    }
}

@Composable internal fun AccountsFinancialOutlook(s:BookSnapshot,vm:AppViewModel,onTransfer:()->Unit,onCalendar:()->Unit,onForecast:()->Unit,onRisk:(String)->Unit,onAttention:(FinancialAttention)->Unit,onImportant:()->Unit,read:FinancialOutlookRead,onRetry:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle()
    // Each action uses the active theme's own button treatment and can wrap at large font sizes.
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        YButton(word("转账 / 换汇","振替・両替"),onTransfer,Modifier.testTag("accounts-transfer"),haptic=Haptic.Compose)
        YButton(word("付款日历","支払カレンダー"),onCalendar,Modifier.testTag("accounts-calendar"))
        YButton(word("重要事项","大事な予定"),onImportant,Modifier.testTag("accounts-important"))
        YButton(word("未来资金与预算风险","将来の資金・予算リスク"),onForecast,Modifier.testTag("accounts-forecast"))
    }
    OutlookRange(today.toString(),today.plusDays(90).toString())
    when(val value=read) {
        FinancialOutlookRead.Loading->YText(word("正在核对账户安排…","口座の予定を確認中…"),11)
        is FinancialOutlookRead.Failure->{YText(value.message,12);YButton(word("重新读取","再読込"),onRetry)}
        is FinancialOutlookRead.Ready->{CashRiskCards(s,value,onRisk,2);FinancialAttentionList(s,value,onAttention,3)}
    }
}

/** Labels the forecast window instead of showing a bare date pair. */
@Composable internal fun OutlookRange(from:String,through:String) {
    YText(word("未来90天内的已知安排 · ","今後90日の既知の予定・")+from.drop(5).replace('-','/')+" → "+through.replace('-','/'),11,Modifier.testTag("outlook-range"),color=LocalYohaku.current.muted)
}
