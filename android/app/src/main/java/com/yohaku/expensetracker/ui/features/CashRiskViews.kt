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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

/** One short phrase per reason; what it does to the balance is part of the phrase, what to do is the row's own action. */
@Composable internal fun attentionLabel(reason:String)=when(reason) {
    "CARD_PAYMENT_CHOICE_REQUIRED"->word("没选付款方式","支払方法が未選択")
    "CARD_INSTALLMENT_PERIODS_UNSUPPORTED"->word("分期次数要核对","分割回数を要確認")
    "plan.deferredMonth"->financialIssueTitle(reason)
    "UNASSIGNED_OPENING"->word("期初欠款还没排还款","期首残債の返済予定がない")
    "RECONCILIATION_REMAINDER"->word("退款或核对后还有本金没排还款","返金・再確認後の元金に返済予定がない")
    "BILL_PAYMENT_ACCOUNT"->word("账单缺付款账户","請求の引落口座がない")
    "UNSCHEDULED_PURCHASE"->word("消费还没排进账期","利用分の支払予定がない")
    "UNSCHEDULED_BORROWING"->word("借入还没有还款计划","借入の返済予定がない")
    "UNALLOCATED_CLEARING"->word("有还款没选算在哪期","充当先の回が未選択の返済がある")
    "RECORD_BEFORE_OPENING"->word("记录早于期初日，可能和期初重复","期首日より前の記録が期首残高と重複の可能性")
    "OPENING_PLANS_EXCEED"->word("期初计划比账户期初多","期首プランが口座の期首残高より多い")
    "SETTLED_WITH_REMAINDER"->word("账上已还清，计划或合同还有剩余","帳簿では完済、プランか契約に残りがある")
    "STATEMENT_ROWS_UNRECORDED"->word("明细里有、账本没记","明細にあるが帳簿に未記録")
    "CLEARING_AFTER_DUE"->word("还款晚于到期日，请核对日期","返済日が期日より後です。日付を確認")
    else->cashIssue(reason)
}

/** What opening the row leads to. */
@Composable internal fun attentionAction(reason:String)=when(reason) {
    "STALE_PLAN"->word("重新计算","再計算")
    "CARD_RULE_STARTS_LATER"->word("提前生效","適用を早める")
    "UNSCHEDULED_PURCHASE","UNSCHEDULED_BORROWING","UNASSIGNED_OPENING","CARD_PAYMENT_CHOICE_REQUIRED","CARD_AUTOMATIC_RULE_INCOMPLETE","CARD_SINGLE_RULE_INCOMPLETE","CARD_BONUS_RULE_INCOMPLETE","CARD_INSTALLMENT_RULE_INCOMPLETE",
    "CARD_PAYMENT_ACCOUNT_REQUIRED","CARD_PAYMENT_ACCOUNT_INACTIVE","PAYMENT_ACCOUNT_REQUIRED","PAYMENT_ACCOUNT_INACTIVE","BILL_PAYMENT_ACCOUNT","RESERVE_ACCOUNT_REQUIRED","UNKNOWN_AMOUNT"->word("去补齐","入力する")
    else->word("去核对","確認する")
}

@Composable private fun Modifier.riskFrame():Modifier {
    val t=LocalYohaku.current
    return then(when(t.id) {
        "magazine"->Modifier.background(Color(0xfff8f2e7)).border(1.dp,t.warm).drawBehind{drawLine(t.warm,Offset.Zero,Offset(0f,size.height),3.dp.toPx())}.padding(13.dp,12.dp)
        "journal"->Modifier.rotate(-.3f).background(Color(0xfffff4d6)).drawBehind{drawRect(Color(0xffc6b691),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))}.padding(13.dp,14.dp)
        else->Modifier.shadow(2.dp,RoundedCornerShape(16.dp)).background(Color(0xfff4e0c2),RoundedCornerShape(16.dp)).padding(14.dp,12.dp)
    })
}

/** The one sentence a shortage needs: by when, how much. */
@Composable internal fun RiskConclusion(risk:CashAccountRisk) {
    val t=LocalYohaku.current
    val currency=risk.opening.account.currency
    val size=if(t.id=="journal")24 else 22
    val first=risk.firstRiskDate
    if(first!=null) {
        val amount=outlookAmount(currency,risk.firstGapMinor,risk.firstGapEstimated)
        YText(if(risk.opening.actualMinor<0)word("余额为负，差 $amount","残高がマイナス・$amount 不足")else word("${monthDay(first)} 前补 $amount","${monthDay(first)} までに $amount"),size,Modifier.testTag("risk-conclusion"),color=t.warm,lineHeightMultiplier=1.35f)
        val most=risk.maximumGapMinor
        if(most!=null&&most!=risk.firstGapMinor)YText(word("之后最多差 ","その後の最大不足 ")+outlookAmount(currency,most,risk.estimated),t.type.body,Modifier.testTag("risk-maximum"))
    } else if(risk.currentGapMinor?.let{it>0}==true)
        YText(word("最近扣款比余额多 ","直近の引落が残高を超える額 ")+outlookAmount(currency,risk.currentGapMinor,risk.nextNeedEstimated),t.type.body,color=t.warm)
    risk.incompleteDate?.let{YText(word("${monthDay(it)} 起余额未知","${monthDay(it)} 以降の残高は不明"),t.type.body,color=if(first==null)t.ink else t.muted)}
}

@Composable internal fun CashRiskCard(risk:CashAccountRisk,modifier:Modifier,action:@Composable ()->Unit={}) {
    val a=risk.opening.account;val t=LocalYohaku.current
    Column(modifier.fillMaxWidth().riskFrame(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        TitleWithAction(Modifier.fillMaxWidth(),8.dp,5.dp,action) {
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                YText(a.name+if(a.currency==Currency.JPY.name)"" else " · "+a.currency,t.type.body+1,Modifier.weight(1f,fill=false))
                YInfo(a.name,word("按已知安排逐日扣款后的余额计算，不含预计收入。","既知の予定を日ごとに引いた残高です。収入予定は含みません。"))
            }
        }
        RiskConclusion(risk)
        balanceGapLabel(a)?.let{YText(word("账面与银行不一致：","帳簿と銀行の差：")+it,t.type.label,Modifier.testTag("risk-balance-gap"),color=t.muted)}
    }
}

@Composable internal fun CashRiskCards(s:BookSnapshot,ready:FinancialOutlookRead.Ready,onRisk:(String)->Unit,limit:Int=Int.MAX_VALUE,summaryAccount:String?=null) {
    val unbalanced=balanceGapAccounts()
    val risks=ready.risks.filter{it.opening.account.id in unbalanced||it.needsAttention&&it.opening.account.id!=summaryAccount}
    val shown=risks.take(limit)
    @Composable fun card(risk:CashAccountRisk) {
        val a=risk.opening.account
        CashRiskCard(risk,Modifier.testTag("cash-risk-${a.id}")) {
            YButton(word("处理","対応する"),{onRisk(a.id)},Modifier.testTag("cash-risk-open-${a.id}"),inline=true)
        }
    }
    if(summaryAccount!=null&&shown.isNotEmpty()&&shown.all{it.incompleteDate==null&&it.opening.account.id !in unbalanced}){
        var expanded by rememberSaveable(s.book.id){mutableStateOf(false)}
        YDisclosure(word("另有 ${shown.size} 个账户资金不足","ほか ${shown.size} 口座で資金不足"),expanded,{expanded=!expanded},toggleTag="future-other-risks"){
            shown.forEach{card(it)}
        }
    }else shown.forEach{card(it)}
    s.accounts.filter{it.id in unbalanced&&AccountType.valueOf(it.type).debt}.take(limit).forEach{debt->
        ThemeAuditPanel(debt.name){BalanceGapActions(debt)}
    }
}

/** "Enough" only for what is known: open questions are named beside it. */
@Composable internal fun FundsStatus(ready:FinancialOutlookRead.Ready) {
    if(ready.risks.any{it.needsAttention})return
    val t=LocalYohaku.current;val open=ready.attention.size
    val range=shortPeriod(ready.timeline.asOf,ready.timeline.through)
    Row(Modifier.fillMaxWidth().testTag("outlook-range"),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        YText(if(open==0)word("90 天内资金够用","90日以内の資金は足りています")else word("已知部分够用 · $open 项待核对","既知の分は足ります・要確認 $open 件"),t.type.body,color=t.accent)
        YInfo(word("资金提醒","資金の目安"),word("$range，只算已知安排，不含预计收入。","$range の既知の予定のみ。収入予定は含みません。"))
    }
}

/** With [accountCards] above the list, an unknown balance is already stated there. */
@Composable internal fun FinancialAttentionList(s:BookSnapshot,ready:FinancialOutlookRead.Ready,onAttention:(FinancialAttention)->Unit,limit:Int=Int.MAX_VALUE,items:List<FinancialAttention> =ready.attention,accountCards:Boolean=true) {
    if(items.isEmpty())return
    var expanded by rememberSaveable(s.book.id){mutableStateOf(false)}
    val shown=if(expanded)items else items.take(limit);val total=items.size
    val link=if(expanded)word("收起","折りたたむ")else word("查看全部 $total 项","全 $total 件を見る")
    ThemeSection(word("需要先核对的资料","先に確認する情報"),link,if(total>limit)({expanded=!expanded})else null,afterFrame=true,linkTag="outlook-attention-all")
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp)) {
        shown.forEach{item->
            val unknown=if(accountCards)emptyList()else ready.unknownBalances(item)
            AttentionRow((listOf(attentionSubject(s,item))+unknown.map{u->val name=s.accounts.first{it.id==u.accountId}.name;word("$name ${monthDay(u.date)} 起余额未知","$name ${monthDay(u.date)} 以降の残高は不明")}).joinToString(" · "),attentionLabel(item.reason),attentionAction(item.reason),{onAttention(item)},Modifier.testTag("outlook-attention-${item.id}"),last=item===shown.last())
        }
    }
}

/** Which account, and what in it. A fixed cost paid by card already carries the card's name. */
@Composable internal fun attentionSubject(s:BookSnapshot,item:FinancialAttention):String {
    val account=s.accounts.firstOrNull{it.id==item.accountId}?.name
    val name=item.name
    return listOfNotNull(account.takeUnless{account!=null&&name?.startsWith("$account · ")==true},item.scheduledDate?.let{monthDay(it)},
        if(name==null)word("${item.count} 项","${item.count} 件").takeIf{item.count>1||item.kind !in setOf("RECORD","EXPECTED_INCOME")}else if(item.count>1)word("$name 等 ${item.count} 项","$name ほか ${item.count-1} 件")else name).joinToString(" · ")
}

/** One full-width row per item keeps a stack of checks aligned instead of ragged outline buttons. */
@Composable private fun AttentionRow(subject:String,reason:String,action:String,onClick:()->Unit,modifier:Modifier=Modifier,last:Boolean=false) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val frame=if(t.id=="objects")Modifier.background(t.surface,RoundedCornerShape(13.dp)).border(1.dp,Color(0xffead6b8),RoundedCornerShape(13.dp)).padding(horizontal=14.dp,vertical=12.dp)
        else if(last&&!journal)Modifier.padding(vertical=12.dp)
        else Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)}.padding(vertical=12.dp)
    Row(modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).then(frame),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(t.warm,androidx.compose.foundation.shape.CircleShape))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(reason,t.type.body)
            if(subject.isNotEmpty())YText(subject,t.type.label,color=t.muted)
        }
        YText(action,t.type.label,color=t.accent)
        YIcon("arrow",Modifier.size(13.dp),t.accent)
    }
}

/** What to do about one account's money: the shortage, the debits behind it, then the ways to cover it. */
@Composable internal fun FinancialRiskActions(s:BookSnapshot,vm:AppViewModel,accountId:String,through:String,onClose:()->Unit,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit,onForecast:()->Unit,onIncome:(String)->Unit,onTransfer:(String,String)->Unit,onActualIncome:(String)->Unit) {
    val account=s.accounts.firstOrNull{it.id==accountId}
    val t=LocalYohaku.current
    YSheet(account?.name?:word("资金安排","資金の予定"),onClose) {
        var attempt by remember{mutableIntStateOf(0)}
        val expanded=rememberSaveable(s.book.id,accountId){mutableStateOf(emptyList<String>())}
        val read by rememberFinancialOutlook(s,vm,LocalDate.parse(through),attempt)
        when(val value=read) {
            FinancialOutlookRead.Loading->YProgress()
            is FinancialOutlookRead.Failure->ReadFailure(word("资金资料读取失败","資金情報を読み込めません"),value.message){attempt++}
            is FinancialOutlookRead.Ready->{
                val risk=value.risks.firstOrNull{it.opening.account.id==accountId}
                if(risk==null){YText(word("账户资料已变化，请返回重新核对。","口座情報が変わりました。戻って確認してください。"),t.type.body);return@YSheet}
                val a=risk.opening.account
                RiskConclusion(risk)
                val end=value.timeline.through.replace('-','/')
                val lower=risk.firstGapLowerBoundMinor.takeIf{risk.firstGapEstimated}
                RecordFacts(listOfNotNull(word("今天余额","本日の残高") to outlookAmount(a.currency,risk.opening.actualMinor),
                    word("最近一次要扣","直近の引落額") to outlookAmount(a.currency,risk.nextNeedMinor,risk.nextNeedEstimated),
                    word("当前备款缺口","直近の不足額") to outlookAmount(a.currency,risk.currentGapMinor,risk.nextNeedEstimated),
                    lower?.let{word("至少差","少なくとも不足") to outlookAmount(a.currency,it)},
                    word("到 $end 最多差","${end}まで\n最大不足額") to outlookAmount(a.currency,risk.maximumGapMinor,risk.estimated),
                    word("算上预计收入后最多差","収入予定込み\n最大不足額") to outlookAmount(a.currency,risk.includingIncomeGapMinor,risk.includingEstimated)),
                    info=mapOf(word("最近一次要扣","直近の引落額") to word("同一天的扣款合计，逾期未付的也算在内。","同じ日の引落の合計です。期日を過ぎた未払いも含みます。"),
                        word("当前备款缺口","直近の不足額") to word("最近一次扣款超出今天余额的部分。","直近の引落額が本日の残高を超える分です。")))
                BalanceGapActions(a)
                val steps=value.timeline.steps.map{it.item}.filter{it.accountId==a.id}.outlookRows()
                ThemeSection(word("这个账户的安排","この口座の予定"),word("全部资金","全体を見る"),onForecast,linkTag="risk-timeline",info=word("同一天先扣后入；预留已从余额里扣掉，但还没花。","同じ日は出金を先に計算します。確保分は残高から引いていますが、まだ支出ではありません。"))
                if(steps.isEmpty())YEmpty(word("没有已知安排","既知の予定はありません"),inline=true)
                OutlookRows(steps,s,expanded,value.timeline.asOf,onItem,onGroup,value.originalTotals,risk=true)
                val other=s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt&&it.id!=a.id}.sortedByDescending{it.currency==a.currency}.firstOrNull()
                if(other!=null)FinancialDirectoryRow("",word("已经收到一笔钱","すでに入金があった"),"risk-actual-income-${a.id}"){onActualIncome(a.id)}
                FinancialDirectoryRow("",word("预计会收到一笔钱","これから入金がある"),"risk-expected-income-${a.id}"){onIncome(a.id)}
                SheetDock {
                    if(other!=null)YButton(word("转入资金","資金を移す"),{onTransfer(other.id,a.id)},Modifier.testTag("risk-transfer-${a.id}"),primary=true,haptic=Haptic.Compose)
                    else YButton(word("记录收入","収入を記録"),{onActualIncome(a.id)},Modifier.testTag("risk-actual-income-${a.id}"),primary=true,haptic=Haptic.Compose)
                }
            }
        }
    }
}

/** Account page: what needs attention first, then where to look further. */
@Composable internal fun AccountsFinancialOutlook(s:BookSnapshot,onCalendar:()->Unit,onForecast:()->Unit,onRisk:(String)->Unit,onAttention:(FinancialAttention)->Unit,onImportant:()->Unit,read:FinancialOutlookRead,onRetry:()->Unit) {
    when(read) {
        FinancialOutlookRead.Loading->YProgress()
        is FinancialOutlookRead.Failure->ReadFailure(word("资金资料读取失败","資金情報を読み込めません"),read.message,onRetry)
        is FinancialOutlookRead.Ready->{FundsStatus(read);CashRiskCards(s,read,onRisk,2);FinancialAttentionList(s,read,onAttention,3)}
    }
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)) {
        FinancialDirectoryRow("",word("付款日历","支払カレンダー"),"accounts-calendar",onCalendar)
        if(t.id=="magazine")Spacer(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        FinancialDirectoryRow("",word("重要事项","大事なこと"),"accounts-important",onImportant)
        if(t.id=="magazine")Spacer(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        FinancialDirectoryRow("",word("未来资金","今後の資金"),"accounts-forecast",onForecast)
    }
}
