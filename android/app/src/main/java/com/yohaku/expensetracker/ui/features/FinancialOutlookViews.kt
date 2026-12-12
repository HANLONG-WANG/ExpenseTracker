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
            YText(word("余额至少不足 $bound","少なくとも $bound 不足"),12)
        }
    }
    if(risk.firstRiskDate!=null)YText(word("首次不足按今日已有的负余额或首个不足日扣款后的缺额计算，当前备款缺口按最近备款日的全部扣款减去今日余额计算。","初回不足は本日の負残高または初めて不足する日の引落後の不足額、現在の準備不足は直近引落日の出金総額と本日残高の差です。"),12)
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
        ThemeAuditPanel(debt.name,showCaption=false){BalanceGapActions(debt)}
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

@Composable private fun outlookNarrow()=with(LocalDensity.current){LocalWindowInfo.current.containerSize.width.toDp()}<=360.dp||LocalDensity.current.fontScale>1.1f

/** One cash row per theme: magazine rule, journal dashed line, objects paper card. */
@Composable private fun outlookRowFrame(last:Boolean):Modifier {
    val t=LocalYohaku.current
    return when(t.id) {
        "magazine"->Modifier.drawBehind{if(!last)drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=17.dp)
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))}.padding(vertical=17.dp)
        else->Modifier.shadow(2.dp,RoundedCornerShape(14.dp)).background(Color(0xfffff8e8),RoundedCornerShape(14.dp)).border(1.dp,Color(0xffe3cda8),RoundedCornerShape(14.dp)).padding(11.dp,20.dp)
    }
}

/** Members sit under the group's title column: magazine hairline, journal dashed margin note, objects light rule inside the card. */
@Composable private fun memberFrame():Modifier {
    val t=LocalYohaku.current
    return Modifier.drawBehind{val dash=if(t.id=="journal")PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null
        drawLine(if(t.id=="magazine")t.line.copy(alpha=.6f)else t.line,Offset(0f,0f),Offset(size.width,0f),1.dp.toPx(),pathEffect=dash)}
        .padding(vertical=if(t.id=="objects")9.dp else 11.dp)
}

@Composable private fun OutlookDate(date:String,narrow:Boolean,overdue:Boolean=false) {
    val t=LocalYohaku.current
    val marker=when {
        t.id=="objects"->Modifier.background(if(overdue)t.warm.copy(alpha=.16f) else Color(0xffeee2cb),RoundedCornerShape(7.dp)).padding(5.dp,8.dp)
        overdue && t.id=="journal"->Modifier.rotate(-3f).border(1.dp,t.warm,RoundedCornerShape(2.dp)).padding(2.dp)
        overdue->Modifier.drawBehind{drawLine(t.warm,Offset(0f,size.height),Offset(size.width,size.height),2.dp.toPx())}.padding(bottom=3.dp)
        else->Modifier
    }
    YText(date.takeLast(5).replace('-','/'),if(t.id=="objects")12 else 16,
        marker.width(if(t.id=="objects")50.dp else if(narrow)42.dp else 48.dp),number=true,color=if(overdue)t.warm else t.muted)
}

@Composable private fun OutlookAmount(amount:String,known:Boolean,narrow:Boolean,member:Boolean=false) {
    val t=LocalYohaku.current
    val size=if(!known)if(narrow)12 else 13 else if(member)14 else if(narrow)16 else if(t.id=="magazine")19 else 17
    YText(amount,size,number=known,color=if(known)t.ink else t.warm)
}

@Composable internal fun billDisplayName(name:String,origin:String?)=if(origin=="OPENING")
    word("建账前欠款 · 本期部分","記録開始前の残高・今回分") else name

@Composable internal fun billDetailName(name:String,origin:String?):String{
    val generic=billDisplayName(name,origin)
    return if(name.isNotBlank()&&name!=generic)"$generic（$name）"else generic
}

@Composable internal fun CashTimelineItem.displayName()=when {
    kind=="BILL"->billDisplayName(name,planOrigin)
    name in EntryKind.entries.map{it.name}->entryKindName(EntryKind.valueOf(name))
    else->name
}

internal fun OutlookRow.Group.fundingCount()=funding.sumOf{if(it.kind=="BILL_GROUP")it.periodBillIds.size else 1}

@Composable internal fun ScheduledCashRow(item:CashTimelineItem,s:BookSnapshot,onClick:()->Unit,last:Boolean=false,member:Boolean=false,postingKind:String?=null,risk:Boolean=false,title:String=item.displayName()) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val narrow=outlookNarrow()
    val paid=remember(s,item){s.paidFor(listOf(item))}?:item.paidTowardEstimateMinor
    val amount=if(item.kind=="PAID")word("已付 ","支払済み ")+outlookAmount(item.currency,item.amountMinor) else paid.takeUnless{item.needsFunding}?.let{word("已付 ","支払済み ")+outlookAmount(item.currency,it)}?:if(item.amountMinor==0L)outlookAmount(item.currency,0)else item.signedAmount()
    val account=s.accounts.firstOrNull{it.id==item.accountId}
    Column(Modifier.fillMaxWidth().testTag("outlook-item-${item.id}").clickable(role=Role.Button,onClick=onClick).then(if(member)memberFrame()else outlookRowFrame(last)),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement=Arrangement.spacedBy(if(narrow)8.dp else 11.dp)) {
            if(!member)OutlookDate(item.scheduledDate,narrow,item.scheduledDate<item.date && item.needsFunding)
            Column(Modifier.weight(1f)) {
                YText(title,if(narrow||member)11 else if(journal)15 else 12)
                val detail=when{postingKind=="EXPENSE"->word("已记支出 · 入账金额待核","記録済み支出・出金額を確認")
                    postingKind=="INCOME"->word("已记收入 · 入账金额待核","記録済み収入・入金額を確認")
                    postingKind=="REFUND"->word("待到账","入金待ち")
                    item.kind=="PAID"->word("实际已付","支払済み（実額）")
                    item.paidTowardEstimateMinor!=null->word("已付 · 等实际请求额","支払済み・実請求額待ち")
                    item.amountMinor==0L&&item.issue=="PENDING_CLEARING"->word("已付款，尚未计入清偿","支払済み・返済未反映")
                    item.kind=="REQUEST"->(if(item.requestAmountSource=="platform")word("平台确定额","返済先の確定額")else word("本地组成","帳簿内訳"))+" · "+requestTerm(item.requestCoverage.orEmpty())+if(item.pendingRequestDetails)word(" · 另有明细待核","・未照合の明細あり")else ""
                    item.kind=="EXPECTED_INCOME"->word("预计收入 · 未到账","収入予定・未入金");item.kind=="RESERVE"->word("预留 · 非已花","資金確保・未支出");member && item.amountMinor==null->word("金额未知","金額不明");member->"";item.estimated->word("预计 / 待确认","見込み・確認待ち");else->word("已确认安排","確定した予定")}
                val subtitle=if(member)detail else (account?.name?:word("付款账户未确定","引落口座未定"))+" · "+detail
                if(subtitle.isNotEmpty())YText(subtitle,if(journal)11 else 9,color=if(item.scheduledDate<item.date && item.needsFunding)t.warm else t.muted)
                if(narrow)OutlookAmount(amount,item.amountMinor!=null,true,member)
            }
            if(!narrow)OutlookAmount(amount,item.amountMinor!=null,false,member)
        }
        if(!member && postingKind==null&&item.scheduledDate<item.date && item.needsFunding)YText(word("已逾期","期日超過"),11,color=t.warm)
        if(paid!=null && item.needsFunding)YText(word("已付 ","支払済み ")+outlookAmount(item.currency,paid),12,color=t.accent)
        if((risk||member)&&account!=null&&account.currency!=item.currency)AccountImpact(account.currency,item.accountDeltaMinor,item.estimated)
        CashItemEvidence(item)
    }
}

@Composable private fun AccountImpact(currency:String,delta:Long?,estimated:Boolean) {
    YText(word("付款账户影响 ","引落口座への影響 ")+outlookAmount(currency,delta,estimated),11,color=LocalYohaku.current.muted)
}

/** Same geometry as a single row; the toggle line and members stay under the title column. */
@Composable private fun PaymentGroupRow(group:OutlookRow.Group,s:BookSnapshot,onClick:()->Unit,
    expanded:Boolean?=null,risk:Boolean=false,last:Boolean=false,sourceTotal:StatementSourceTotal?=null,onRepay:(()->Unit)?=null,details:@Composable ()->Unit={}) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val narrow=outlookNarrow()
    val payer=s.accounts.firstOrNull{it.id==group.key.accountId}
    val debt=s.accounts.first{it.id==group.key.sourceId}.name
    val count=group.fundingCount()
    val paid=remember(s,group){s.paidFor(group.members)}
    val title=if(count>0)debt+word(" · ${count}笔"," · ${count}件")else debt+word(" · 已付款","・支払済み")
    val sourced=sourceTotal?.let{it.status=="confirmed" && it.money.currency.name==group.key.currency && it.money.minor==group.cashRequiredMinor && paid==null}==true
    val overdue=group.funding.any{it.scheduledDate<it.date}
    val original=sourceTotal?.let{word("原件整期应付 ","原本の期間請求総額 ")+it.money.display()+
        if(it.status=="provisional")word("（暂定）","（暫定）")else ""}
    val amount=if(count==0)outlookAmount(group.key.currency,paid) else group.cashRequiredMinor?.let{outlookAmount(group.key.currency,it,group.cashEstimated && !sourced,if(it==0L)""else "−")}?:word("金额未知","金額不明")
    val state=if(expanded==true)word("已展开","展開中")else word("已收起","折りたたみ中")
    val indent=(if(objects)50.dp else if(narrow)42.dp else 48.dp)+(if(narrow)8.dp else 11.dp)
    Column(Modifier.fillMaxWidth().then(outlookRowFrame(last))) {
        Row(Modifier.fillMaxWidth().testTag("outlook-group-${group.key.stableKey}")
            .then(if(expanded==null)Modifier else Modifier.semantics{stateDescription=state})
            .clickable(role=Role.Button,onClick=onClick),horizontalArrangement=Arrangement.spacedBy(if(narrow)8.dp else 11.dp)) {
            OutlookDate(group.key.scheduledDate,narrow,group.funding.any{it.scheduledDate<it.date})
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                YText(title,if(narrow)11 else if(journal)15 else 12)
                YText((payer?.name?:word("付款账户未定","引落口座未定"))+" · "+when {
                    count==0->listOfNotNull(
                        word("等实际请求额","実請求額待ち").takeIf{group.paid.any{it.paidTowardEstimateMinor!=null}},
                        word("尚未计入清偿","返済未反映").takeIf{group.paid.any{it.paidTowardEstimateMinor==null}}).joinToString(" / ")
                    overdue->listOfNotNull(word("已逾期","期日超過"),original).joinToString(" · ")
                    original!=null->original
                    group.cashEstimated->word("预计扣款 · 金额待核","引落見込み · 金額要確認")
                    else->word("已确认安排","確定した予定")
                },if(journal)11 else 9,color=if(group.funding.any{it.scheduledDate<it.date})t.warm else t.muted)
                if(count>0&&paid!=null)YText(word("已付 ","支払済み ")+outlookAmount(group.key.currency,paid),12,color=t.accent)
                if(count>0 && group.paid.isNotEmpty()){
                    val awaitingAmount=group.paid.count{it.paidTowardEstimateMinor!=null}
                    val unapplied=group.paid.size-awaitingAmount
                    if(unapplied>0)YText(word("另有 $unapplied 笔已付款，尚未计入清偿","ほか ${unapplied} 件は支払済み・返済未反映"),if(journal)11 else 9,color=t.warm)
                    if(awaitingAmount>0)YText(word("另有 $awaitingAmount 笔已付款，等实际请求额","ほか ${awaitingAmount} 件は支払済み・実請求額待ち"),if(journal)11 else 9,color=t.warm)
                }
                if(narrow)OutlookAmount(amount,group.cashRequiredMinor!=null,true)
                if(expanded!=null)YText(if(expanded)word("收起明细","明細を閉じる")+" ▴" else word("展开 ${group.members.size} 笔明细","明細${group.members.size}件を表示")+" ▾",
                    if(journal)11 else 9,Modifier.padding(top=2.dp),color=t.accent)
            }
            if(!narrow)OutlookAmount(amount,group.cashRequiredMinor!=null,false)
        }
        if(risk&&payer!=null&&payer.currency!=group.key.currency)Box(Modifier.padding(start=indent,top=6.dp)){AccountImpact(payer.currency,group.accountDeltaMinor,group.cashEstimated)}
        if(onRepay!=null)Box(Modifier.padding(start=indent,top=6.dp)){
            val label=if(overdue)word("扣了吗？核对本次扣款","引き落とされましたか？今回の引落を照合")else word("核对本次扣款","今回の引落を照合")
            val tag=Modifier.testTag("outlook-group-repay-${group.key.stableKey}")
            if(journal)YLink(label,onRepay,tag.drawBehind{
                val y=size.height-8.dp.toPx()
                val underline=Path().apply {
                    moveTo(0f,y)
                    quadraticTo(size.width*.45f,y+2.dp.toPx(),size.width,y-1.dp.toPx())
                }
                drawPath(underline,t.accent,style=Stroke(width=1.4.dp.toPx(),cap=StrokeCap.Round))
            }) else YButton((if(objects)"" else "→ ")+label,onRepay,tag,inline=objects)
        }
        if(expanded==true)Column(Modifier.padding(start=indent,top=10.dp)){details()}
    }
}

@Composable private fun OutlookRows(rows:List<OutlookRow>,s:BookSnapshot,expandedKeys:MutableState<List<String>>,asOf:String,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit,originalTotals:Map<Pair<String,String>,StatementSourceTotal>,risk:Boolean=false) {
    val valid=rows.filterIsInstance<OutlookRow.Group>().filter{it.members.size>1}.map{it.key.stableKey}
    LaunchedEffect(valid){expandedKeys.value=expandedKeys.value.filter{it in valid}}
    rows.forEachIndexed{index,row->
        @Composable fun single(item:CashTimelineItem,member:Boolean=false,last:Boolean=index==rows.lastIndex) {
            ScheduledCashRow(item,s,{onItem(item)},last,member,s.pendingPostingKind(item,asOf),risk)
        }
        when(row) {
            is OutlookRow.Single->single(row.item)
            is OutlookRow.Group->if(row.members.size==1){
                val item=row.members.single()
                val total=originalTotals[row.key.sourceId to row.key.scheduledDate]
                if(item.kind in setOf("BILL","BILL_GROUP") && total!=null && item.needsFunding)
                    PaymentGroupRow(row,s,{onItem(item)},risk=risk,last=index==rows.lastIndex,sourceTotal=total)
                else single(item)
            }else {
                val id=row.key.stableKey
                val expanded=id in expandedKeys.value
                PaymentGroupRow(row,s,{expandedKeys.value=if(expanded)expandedKeys.value-id else expandedKeys.value+id},expanded,risk,index==rows.lastIndex,originalTotals[row.key.sourceId to row.key.scheduledDate],
                    onRepay=if(row.funding.isNotEmpty() && row.funding.all{it.kind in setOf("BILL","REQUEST","BILL_GROUP")} &&
                        row.key.scheduledDate<=asOf && s.accounts.any{it.id==row.key.accountId && it.active})({onGroup(row)})else null) {
                    row.members.forEach{single(it,true)}
                }
            }
        }
    }
}

@Composable internal fun HomeFinancialOutlook(s:BookSnapshot,vm:AppViewModel,onCalendar:()->Unit,onForecast:()->Unit,onRisk:(String)->Unit,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit,onAttention:(FinancialAttention)->Unit,onImportant:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle();var attempt by remember{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,today.plusDays(90),attempt)
    ThemeSection(word("重要事项","大事な予定"),"IMPORTANT",word("全部事项","すべて"),onImportant,pageGap=15,linkTag="home-important",afterFrame=true)
    when(val value=read) {
        FinancialOutlookRead.Loading->YText(word("正在读取近期安排…","直近の予定を読込中…"),11)
        is FinancialOutlookRead.Failure->{YText(value.message,12);YButton(word("重新读取","再読込"),{attempt++})}
        is FinancialOutlookRead.Ready->{
            OutlookRange(value.timeline.asOf,value.timeline.through)
            val shortages=value.risks.filter{it.firstRiskDate!=null}.groupBy{it.opening.account.currency}
            if(shortages.isEmpty())CashRiskCards(s,value,onRisk,1)
            else shortages.toSortedMap().forEach{(_,risks)->
                val earliest=risks.sortedWith(compareBy<CashAccountRisk>({it.firstRiskDate},{it.opening.account.name},{it.opening.account.id})).first()
                val maximum=risks.filter{(it.maximumGapMinor?:0)>0}.maxByOrNull{it.maximumGapMinor!!}
                val a=earliest.opening.account
                if(maximum!=null && maximum!=earliest){
                    val largest=maximum.opening.account
                    Column(Modifier.fillMaxWidth().testTag("cash-risk-${a.id}").riskFrame(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        YText(word("资金缺口","資金不足")+" · "+a.currency,15)
                        FinancialCompactRow(word("最早缺口","最初の不足")+" · "+a.name,outlookAmount(a.currency,earliest.firstGapMinor,earliest.firstGapEstimated),
                            requireNotNull(earliest.firstRiskDate),"cash-risk-open-${a.id}"){onRisk(a.id)}
                        FinancialCompactRow(word("最大缺口","最大の不足")+" · "+largest.name,outlookAmount(largest.currency,maximum.maximumGapMinor,maximum.estimated),
                            word("期间内，不含预计收入","期間内・収入見込みなし"),"cash-risk-open-${largest.id}"){onRisk(largest.id)}
                        earliest.incompleteDate?.let{YText(word("${it} 起余额未知","${it} 以降の残高は不明"),12)}
                    }
                }else CashRiskCard(earliest,Modifier.testTag("cash-risk-${a.id}")){
                    val label=if(maximum!=null)word("最早及最大缺口","最初・最大の不足")else word("最早缺口","最初の不足")
                    YButton(label+" · "+a.name,{onRisk(a.id)},Modifier.testTag("cash-risk-open-${a.id}"),inline=true)
                }
            }
            val pace=value.pace
            if(pace.actualOverMinor?.let{it>0}==true||pace.projectedOverMinor?.let{it>0}==true)YLink(word("预算已超出或按当前节奏预计超出，查看原因","予算超過・現在のペースで超過見込み。理由を見る"),onForecast,Modifier.testTag("home-budget-risk"))
            FinancialAttentionList(s,value,onAttention,3)
            ThemeSection(word("接下来的付款","これからのお支払い"),"UP NEXT",word("日历","カレンダー"),onCalendar,pageGap=15)
            // Only debt repayments and fixed payments; card purchases debited together share one row.
            val groups=value.timeline.upcomingPaymentGroups()
            val originalTotals=value.originalTotals
            if(groups.isEmpty())YEmpty(word("未来 90 天暂无已知付款安排","今後90日間、既知の支払予定はありません"))
            groups.forEach{g->
                val item=g.funding.singleOrNull()
                if(item==null || item.kind=="BILL_GROUP" || item.kind=="BILL" && originalTotals[g.key.sourceId to g.key.scheduledDate]!=null)PaymentGroupRow(g,s,{onGroup(g)},last=g===groups.last(),sourceTotal=originalTotals[g.key.sourceId to g.key.scheduledDate])
                else {
                    val name=if(item.kind=="BILL")s.accounts.first{it.id==item.sourceId}.name+" · "+item.displayName() else item.displayName()
                    ScheduledCashRow(item,s,{onItem(item)},g===groups.last(),title=name)
                }
            }
            YLink(word("查看未来资金与预算风险","将来の資金・予算リスクを見る"),onForecast,Modifier.testTag("home-open-forecast"),arrow=true)
        }
    }
}

@Composable internal fun PaymentCalendarScreen(s:BookSnapshot,vm:AppViewModel,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit,onForecast:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle();val current=YearMonth.from(today)
    var monthText by rememberSaveable(s.book.id){mutableStateOf(current.toString())}
    val month=maxOf(YearMonth.parse(monthText),current)
    val expanded=rememberSaveable(s.book.id,monthText){mutableStateOf(emptyList<String>())}
    var attempt by remember{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,month.atEndOfMonth(),attempt)
    YLead(word("接下来的每一天。","これからの支払日。"),word("保留原币与原日期，点开处理对应安排。","元通貨・元の日付を保持。予定を開いて対応。"),"PAYMENT CALENDAR",pageFlow=true)
    MonthChooser(month.toString(),{monthText=it},"payment-calendar-prev","payment-calendar-next","payment-calendar-month",previousEnabled=month>current)
    YText(word("同次扣款可展开查看明细。过期安排按原日期列在本月，已记收支移出，待到账退款和在途转账保留。预计收入尚未到账。","同じ引落しを開くと明細を確認できます。期限経過分は元の日付で今月に表示。記録済みの収支を除き、入金待ちの返金・振替は残ります。収入予定は未入金です。"),11)
    when(val value=read) {
        FinancialOutlookRead.Loading->YText(word("正在读取…","読込中…"),12)
        is FinancialOutlookRead.Failure->{YText(value.message,12);YButton(word("重新读取","再読込"),{attempt++})}
        is FinancialOutlookRead.Ready->{
            val rows=s.calendarRows(value.timeline,month.toString())
            if(rows.isEmpty())YEmpty(word("本月没有已知安排","今月の既知の予定はありません"))
            OutlookRows(rows,s,expanded,value.timeline.asOf,onItem,onGroup,value.originalTotals)
        }
    }
    YButton(word("检查未来资金缺口","将来の不足を確認"),onForecast,Modifier.testTag("calendar-open-forecast"))
}

@Composable internal fun FinancialRiskActions(s:BookSnapshot,vm:AppViewModel,accountId:String,onClose:()->Unit,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit,onForecast:()->Unit,onIncome:(String)->Unit,onTransfer:(String,String)->Unit,onActualIncome:(String)->Unit) {
    YSheet(word("核对资金安排","資金予定を確認"),onClose) {
        val today by vm.today.collectAsStateWithLifecycle();var attempt by remember{mutableIntStateOf(0)}
        val expanded=rememberSaveable(s.book.id,accountId){mutableStateOf(emptyList<String>())}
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
                val steps=value.timeline.steps.map{it.item}.filter{it.accountId==a.id}.outlookRows()
                YActionRow {
                    YButton(word("补记已实际到账收入","実入金の記録を補完"),{onActualIncome(a.id)},Modifier.testTag("risk-actual-income-${a.id}"),haptic=Haptic.Compose)
                    YButton(word("添加预计收入情景","収入予定のシナリオを追加"),{onIncome(a.id)},Modifier.testTag("risk-expected-income-${a.id}"))
                    if(steps.isEmpty())YButton(word("查看完整资金时间线","資金予定の全体を見る"),onForecast)
                }
                if(steps.isNotEmpty()){
                    OutlookRows(steps,s,expanded,value.timeline.asOf,onItem,onGroup,value.originalTotals,risk=true)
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
