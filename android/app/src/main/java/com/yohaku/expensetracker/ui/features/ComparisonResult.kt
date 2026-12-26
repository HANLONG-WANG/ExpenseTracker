package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

internal data class ResultFigure(val label:String,val value:String,val warning:Boolean=false,val info:String?=null,val tag:String?=null)

/** The few numbers a decision rests on, read before anything else: ruled columns, taped slips, drawer fronts. */
@Composable internal fun ResultFigures(figures:List<ResultFigure>,tag:String) {
    val t=LocalYohaku.current
    val shape=RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().testTag(tag),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)) {
        figures.forEachIndexed{index,figure->
            val frame=when(t.id) {
                "objects"->Modifier.background(Color(0xfffff9ed),shape).border(1.dp,Color(0xffe1caa4),shape).padding(horizontal=14.dp,vertical=11.dp)
                "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx());drawLine(t.warm,Offset(6.dp.toPx(),0f),Offset(6.dp.toPx(),size.height),1.dp.toPx())}.padding(start=18.dp,top=9.dp,bottom=9.dp)
                else->Modifier.drawBehind{drawLine(if(index==0)t.ink else t.line,Offset(0f,0f),Offset(size.width,0f),(if(index==0)2 else 1).dp.toPx())}.padding(vertical=11.dp)
            }
            Row(Modifier.fillMaxWidth().then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    YText(figure.label,t.type.body,Modifier.weight(1f,fill=false),color=t.muted)
                    figure.info?.let{YInfo(figure.label,it)}
                }
                YText(figure.value,t.type.section+2,figure.tag?.let{Modifier.testTag(it)}?:Modifier,color=if(figure.warning)t.warm else t.ink,number=true,textAlign=TextAlign.End)
            }
        }
    }
}

/** "少付 ¥40,000" / "多付 ¥3,200": the direction is in the word, never in a sign. */
@Composable internal fun changeWords(minor:Long?,currency:Currency,less:String,more:String,unknown:String=word("未知","不明"))=when {
    minor==null->unknown
    minor==0L->word("不变","変化なし")
    else->(if(minor>0)more else less)+" "+Money(currency,kotlin.math.abs(minor)).display()
}

@Composable internal fun cumulativePaymentChange(reduction:Long?,currency:Currency)=
    changeWords(reduction?.let{Math.negateExact(it)},currency,word("少付","減る"),word("多付","増える"))

/** Both schedules are summed through firstDueDate. Earlier debits may precede the new terms. */
@Composable internal fun FinancialArrangementComparison.cumulativePaymentFigure(currency:Currency):ResultFigure {
    val label=firstDueDate?.let{word("截至 $it 的累计扣款","$it までの支払累計")}?:word("累计扣款差额","支払累計の差額")
    return ResultFigure(label,cumulativePaymentChange(currentReductionMinor,currency),warning=currentReductionMinor?.let{it<0}==true)
}

@Composable internal fun ArrangementFigures(c:FinancialArrangementComparison,currency:Currency,feeInfo:String?=null) {
    val last=c.proposed.maxOfOrNull{it.date}?.takeIf{c.proposedComplete&&c.proposedRemainingPrincipalMinor==0L}
    ResultFigures(listOf(
        c.cumulativePaymentFigure(currency),
        ResultFigure(word("总费用","手数料の総額"),changeWords(c.totalExtraFeeMinor,currency,word("少","減る"),word("多","増える")),warning=c.totalExtraFeeMinor?.let{it>0}!=false,info=if(c.totalExtraFeeMinor==null)feeInfo?:word("还有本金没排进日程，或有一期的费用未知，所以算不出总差额。","日程に入っていない元金、または手数料が不明の回があるため、総額の差を計算できません。")else null),
        ResultFigure(word("预计还完","完済予定"),last?.let{"${it.take(4)}/${it.substring(5,7).toInt()}"}?:word("未知","不明"),warning=last==null)),"comparison-figures")
}

/** Shortfall per payment account, today's plan against the changed one. */
@Composable internal fun FundingComparison(value:FinancialArrangementComparison,s:BookSnapshot) {
    if(value.funding.isEmpty())return
    val t=LocalYohaku.current
    val partial=value.fundingUnassigned||value.originalUnscheduledPrincipalMinor>0||value.proposedRemainingPrincipalMinor!=0L||!value.originalComplete||!value.proposedComplete
    ThemeSection(word("付款账户还差多少","引落口座の不足額"),info=word("同一天没有设定先后时，先算扣款再算入账。","同じ日の順序が未設定のときは引落を先に計算します。"))
    val through=value.fundingThrough?.let{word("截至 $it 的最大缺口","$it までの最大不足額")}
    val limit=word("仅含已知付款，整体资金是否足够仍未知","判明分のみ。全体で足りるかは不明です").takeIf{partial}
    val rates=word("外币按参考汇率估算","外貨は参考レートによる概算").takeIf{value.fundingRates.isNotEmpty()}
    YText(listOfNotNull(through,rates,limit).joinToString("\n"),t.type.body,color=if(partial)t.warm else t.muted)
    value.funding.forEach{fund->Column(Modifier.fillMaxWidth().testTag("arrangement-funding-${fund.accountId}"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        val currency=Currency.valueOf(fund.currency)
        val enough=when {
            fund.referenceEstimated->word("估算够","概算で足りる")
            partial->word("已知部分够","判明分は足りる")
            else->word("够","足りる")
        }
        val unknown=word("未知","不明")
        fun gap(n:Long?)=when(n){null->unknown;0L->enough;else->(if(fund.referenceEstimated)"≈ " else "")+Money(currency,n).display()}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Bottom) {
            YText(s.accounts.first{it.id==fund.accountId}.name,t.type.body+1,Modifier.weight(1.3f))
            listOf(word("现在","現在"),word("改后","変更後")).forEach{YText(it,t.type.label,Modifier.weight(1f),color=t.muted,textAlign=TextAlign.End)}
        }
        val none="—"
        listOf(Triple(word("不算预计收入","収入予定を含めない"),gap(fund.beforeGapMinor),gap(fund.afterGapMinor)),
            Triple(word("算上预计收入","収入予定を含める"),gap(fund.beforeIncomeGapMinor),gap(fund.afterIncomeGapMinor)),
            Triple(word("从哪天不够","不足が始まる日"),fund.beforeRiskDate?:none,fund.afterRiskDate?:none)).forEach{(label,before,after)->
            Row(Modifier.fillMaxWidth().drawBehind{drawLine(t.line,Offset(0f,0f),Offset(size.width,0f),1.dp.toPx())}.padding(vertical=6.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                YText(label,t.type.label,Modifier.weight(1.3f),color=t.muted)
                YText(before,t.type.body,Modifier.weight(1f),number=true,textAlign=TextAlign.End)
                YText(after,t.type.body,Modifier.weight(1f),color=if(after!=before)t.accent else t.ink,number=true,textAlign=TextAlign.End)
            }
        }
    }}
    value.fundingRates.forEach{ReferenceRateFacts(it)}
}

/** What the comparison cannot promise, in one place under the numbers it qualifies. */
@Composable internal fun ComparisonDoubts(doubts:List<String>) {
    if(doubts.isEmpty())return
    ReviewWarning(word("还不能确定","まだ確定できないこと")+"\n"+doubts.joinToString("\n"){"· $it"},Modifier.testTag("comparison-doubts"))
}
@Composable internal fun FinancialArrangementComparison.doubts(currency:Currency)=listOfNotNull(
    originalUnscheduledPrincipalMinor.takeIf{it>0}?.let{word("现计划有 ${Money(currency,it).display()} 本金没排日期","現在のプランに日付未定の元金が ${Money(currency,it).display()} あります")},
    proposedRemainingPrincipalMinor.let{when{it==null->word("改后还剩多少本金未知","変更後に残る元金は不明です");it!=0L->word("列出的期次还完后，仍剩 ${Money(currency,it).display()} 本金","記載分を返しても元金 ${Money(currency,it).display()} が残ります");else->null}},
    word("有付款还没指定付款账户","引落口座が未定の支払があります").takeIf{fundingUnassigned},
    word("外币按参考汇率估算，换汇和手续费另计","外貨は参考レートの見積もりで、両替・手数料は別途かかります").takeIf{fundingRates.isNotEmpty()})
