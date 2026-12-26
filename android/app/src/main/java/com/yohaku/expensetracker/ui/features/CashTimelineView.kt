package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Every known plan by day with the balance it leaves. One balance per row; the switch decides whether planned income counts. */
@Composable internal fun CashTimelineView(s:BookSnapshot,filter:AnalysisFilter,read:FinancialOutlookRead.Ready,onItem:(CashTimelineItem)->Unit,onRecurring:()->Unit) {
    val t=LocalYohaku.current;val timeline=read.timeline
    var income by rememberSaveable(s.book.id){mutableStateOf(false)}
    var account by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    val planned=timeline.steps.any{it.item.kind=="EXPECTED_INCOME"}
    val listed=timeline.steps.filter{step->
        val item=step.item
        item.date>=maxOf(filter.start,timeline.asOf)&&(!item.estimated||item.amountMinor!=0L||item.needsFunding||item.pendingRequestDetails)
    }
    val selected=timeline.openings.firstOrNull{it.account.id==account&&timeline.openings.size>1}
    val shownAccount=selected?.account?.id
    var choosing by remember{mutableStateOf(false)}
    fun balance(o:CashAccountOpening)=Money(Currency.valueOf(o.account.currency),o.actualMinor).display()
    val all=word("全部账户","すべての口座")
    val opening=selected?:timeline.openings.singleOrNull()
    val compact=outlookNarrow()
    val picker=when(t.id){
        "objects"->Modifier.background(t.soft,RoundedCornerShape(10.dp)).padding(horizontal=10.dp,vertical=6.dp)
        "journal"->Modifier.drawBehind{drawLine(t.accent,Offset(0f,size.height),Offset(size.width,size.height-2.dp.toPx()),1.dp.toPx())}.padding(vertical=4.dp)
        else->Modifier.drawBehind{drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(bottom=3.dp)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                if(timeline.openings.size>1)Box(Modifier.weight(1f,fill=false).testTag("cash-account-picker").clickable(role=Role.Button){choosing=true}.heightIn(min=44.dp),contentAlignment=Alignment.CenterStart) {
                    Row(picker,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        YText(selected?.account?.name?:all,t.type.body,Modifier.weight(1f,fill=false),color=t.ink,lineHeightMultiplier=1.4f)
                        OpenMark(choosing)
                    }
                }else YText(timeline.openings.singleOrNull()?.account?.name?:all,t.type.body,Modifier.weight(1f,fill=false))
                YInfo(word("付款时间线","支払予定"),word("从今天的余额起算，同一天先扣后入。预留已扣除。账户和预计收入选项只改变下方时间线。","本日の残高から計算し、同じ日は出金を先に引きます。確保分は差引済みです。口座と収入予定の選択は下の一覧だけに反映します。"))
            }
            YLink(word("管理固定支出","固定費を管理"),onRecurring,Modifier.testTag("future-manage-recurring"),arrow=true)
        }
        @Composable fun current(modifier:Modifier=Modifier){
            if(opening!=null)YText(word("今天余额 ","本日の残高 ")+balance(opening),t.type.body,modifier,number=true)
        }
        @Composable fun scenario(modifier:Modifier=Modifier){
            if(planned)YToggle(word("算上预计收入","収入予定を含める"),income,{income=it},modifier.testTag("cash-include-income"),labelSize=t.type.label+1)
        }
        if(opening!=null&&planned&&!compact)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            current(Modifier.weight(1f))
            scenario(Modifier.weight(1f))
        }else {current();scenario()}
    }
    if(choosing)YSheet(word("按账户查看","口座で絞り込む"),{choosing=false}) {
        Column(Modifier.selectableGroup()) {
            EntryChoiceRow(all,"",null,shownAccount==null,{account=null;choosing=false},Modifier.testTag("cash-account-all"))
            timeline.openings.forEach{o->
                val amount=balance(o)
                EntryChoiceRow(o.account.name,if(compact)amount else "",amount.takeUnless{compact},shownAccount==o.account.id,{account=o.account.id;choosing=false},Modifier.testTag("cash-account-${o.account.id}"))
            }
        }
    }
    val rows=listed.filter{(shownAccount==null||it.item.accountId==shownAccount)&&(income||it.item.kind!="EXPECTED_INCOME")}
    if(rows.isEmpty()){
        YEmpty(word("这段时间没有已知安排","この期間の既知の予定はありません"),inline=true)
        return
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")9.dp else 0.dp)){
        rows.forEach{step->
            val item=step.item;val payer=s.accounts.firstOrNull{it.id==item.accountId}
            val balance=if(income)step.includingIncomeAfterMinor else step.baselineAfterMinor
            val estimated=if(income)step.includingEstimated else step.baselineEstimated
            val short=balance?.let{it<0}==true
            val late=item.overdueAsOf(timeline.asOf)
            val state=when {
                late->word("已逾期 · 原定 ${monthDay(item.scheduledDate)}","期日超過・予定 ${monthDay(item.scheduledDate)}")
                item.kind=="EXPECTED_INCOME"->word("未到账","未入金")
                item.kind=="RESERVE"->word("预留","確保分")
                item.kind=="REQUEST"&&item.pendingRequestDetails->word("有明细待核对","未照合の明細あり")
                else->""
            }
            Column(Modifier.testTag("cash-${item.id}")) {
                FutureTimelineRow(item.id,item.date,item.displayName(),payer?.name?:word("缺付款账户","引落口座が未定"),item.signedAmount(),state,atRisk=short,last=step===rows.last(),onClick={onItem(item)},balance={
                    YText(when {
                        payer==null||balance==null->word("余额未知","残高不明")
                        short->word("差 ","不足 ")+outlookAmount(payer.currency,Math.negateExact(balance),estimated)
                        else->word("余 ","残 ")+outlookAmount(payer.currency,balance,estimated)
                    },t.type.body,Modifier.testTag(if(short)"cash-gap-${item.id}"else "cash-balance-${item.id}"),number=true,
                        textAlign=androidx.compose.ui.text.style.TextAlign.End,color=if(short||balance==null)t.warm else t.ink,lineHeightMultiplier=1.45f)
                }){CashItemEvidence(item)}
            }
        }
    }
}
/** Why a row's amount or balance cannot be taken at face value. */
@Composable internal fun CashItemEvidence(item:CashTimelineItem) {
    val size=LocalYohaku.current.type.label
    item.paidTowardEstimateMinor?.let{
        val amount=outlookAmount(item.currency,it)
        YText(word("已付 $amount，等平台确认金额","$amount 支払済み・返済先の金額確定待ち"),size)
    }
    item.lowerBoundMinor?.let{YText(word("本金至少还欠 ","元金は少なくとも ")+outlookAmount(item.currency,it),size)}
    val issue=item.issue?.takeUnless{it=="AWAITING_ACTUAL_REQUEST"&&item.paidTowardEstimateMinor!=null}
    val rate=item.referenceRate
    if(issue!=null||rate!=null)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        issue?.let{YText(cashIssue(it),size,Modifier.weight(1f,fill=false),color=LocalYohaku.current.warm)}
        if(rate!=null)YInfo(word("参考汇率","参考レート"),"1 ${rate.base} = ${rate.rate} ${rate.quote} · ${rate.date}\nFrankfurter / ${rate.provider}")
    }
}

/** The reason in a phrase. What it costs the forecast (unknown balance, estimated amount) stays in the phrase. */
@Composable internal fun cashIssue(code:String)=when(code) {
    "REVOLVING_OCCURRENCE_UNCOVERED"->word("还没记账，循环还款预测没包含这笔","未記帳のため、リボの予測に含まれていません")
    "CARD_PAYMENT_CHOICE_REQUIRED"->word("固定支出没选付款方式，扣款日未知","固定費の支払方法が未選択・引落日不明")
    "CARD_AUTOMATIC_RULE_INCOMPLETE"->word("自动循环还款没设完，扣款日未知","自動リボの設定が途中・引落日不明")
    "CARD_SINGLE_RULE_INCOMPLETE"->word("一次付规则没填完，扣款日未知","一括払いの条件が途中・引落日不明")
    "CARD_RULE_STARTS_LATER"->word("消费日早于规则生效日，没进扣款预测","利用日が条件の適用日より前・引落予測に未反映")
    "CARD_BONUS_RULE_INCOMPLETE"->word("奖金月付款没设完，扣款日未知","ボーナス払いの条件が途中・引落日不明")
    "CARD_INSTALLMENT_RULE_INCOMPLETE"->word("分期规则没填完，各期未知","分割払いの条件が途中・各回不明")
    "CARD_INSTALLMENT_PERIODS_UNSUPPORTED"->word("分期次数没填或规则不支持","分割回数が未入力または条件の対象外")
    "CARD_PAYMENT_ACCOUNT_REQUIRED"->word("卡规则缺付款账户，扣款后余额未知","カード条件に引落口座がない・残高不明")
    "CARD_PAYMENT_ACCOUNT_INACTIVE"->word("卡规则的付款账户已停用","カード条件の引落口座が停止中")
    "CARD_ACCOUNT_INACTIVE"->word("信用卡账户已停用","カード口座が停止中")
    "PAYMENT_ACCOUNT_INACTIVE"->word("付款账户已停用，余额未知","引落口座が停止中・残高不明")
    "INCOME_RECEIPT_CHANGED"->word("关联的实际收入已删除或改变","関連する実収入が削除・変更されています")
    "REFERENCE_CONVERSION"->word("按参考汇率估算","参考レートによる見込み")
    "PRINCIPAL_SPLIT_PENDING"->word("上期本金没拆分，金额是估算","前回の元金内訳が不明・金額は見込み")
    "FEE_PENDING"->word("费用未确认，金额是估算","手数料が未確定・金額は見込み")
    "AWAITING_ACTUAL_REQUEST"->word("已付，等平台确认金额","支払済み・返済先の金額確定待ち")
    "PREVIOUS_ESTIMATE"->word("沿用上次的估算","前回の見込みを使用")
    "STALE_PLAN"->word("资料已变，要重新计算，余额未知","元の情報が変更・再計算が必要・残高不明")
    "PENDING_POSTING"->word("还没入账，按填写的日期和金额预测","未入出金・入力した日付と金額で予測")
    "DEBT_PAYMENT_UNSCHEDULED"->word("用借款账户付款，没有实际扣款安排","借入口座での支払・実資金の引落予定なし")
    "PAYMENT_ACCOUNT_REQUIRED"->word("缺付款账户，扣款后余额未知","引落口座が未定・引落後残高は不明")
    "RESERVE_ACCOUNT_REQUIRED"->word("预留未指定账户","確保元の口座が未指定")
    "UNKNOWN_CONVERSION"->word("缺换算金额，余额未知","換算額が不明・残高不明")
    "PENDING_CLEARING_AMOUNT"->word("已扣款，抵了多少要核对","引落済み・充当額を要確認")
    "PENDING_CLEARING"->word("已付，欠款未减","支払済み・残債未反映")
    else->word("金额未知","金額不明")
}
