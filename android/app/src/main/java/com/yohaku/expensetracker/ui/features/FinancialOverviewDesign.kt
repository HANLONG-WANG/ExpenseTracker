package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialAccountLead(s:BookSnapshot,a:AccountEntity,summary:FinancialAccountSummary,today:String,issue:String?) {
    val c=Currency.valueOf(a.currency)
    val confirmed=summary.next.count{it.bill.confirmed}+summary.nextRequests.count{it.platform}
    val predicted=summary.next.size+summary.nextRequests.size-confirmed
    YLead(a.name,word("当前欠款","現在の残債"),if(a.type=="LOAN")"MY BORROWING" else "CREDIT / IN CONTEXT",
        Money(c,s.cashBalanceAt(a,today)).display(),summary.nextDate?.let{
            md(it)+word(" 扣款："," 引落：")+listOfNotNull(word("已确认 $confirmed 项","確定 $confirmed 件").takeIf{confirmed>0},
                word("预测 $predicted 项","予測 $predicted 件").takeIf{predicted>0}).joinToString(" · ")
        }.orEmpty(),fitAmount=true,pageFlow=true,supportingText=pendingRepaymentLabel(s,a.id,today)?:issue?.let{cashIssue(it)}?:balanceGapLabel(a)?:
            if(summary.unplanned.isNotEmpty())word("有消费未排期，请核对付款方式。","支払日未定の利用があります。支払方法を確認してください。")else "")
}

/** The balance column belongs to each saved plan, never the account's total actual debt. */
@Composable internal fun FinancialLoanSchedule(summary:FinancialAccountSummary,currency:Currency,stale:Set<String>,onPlans:()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val unknown=word("未知","不明")
    ThemeSection(word("近期还款安排","直近の返済予定"),"KNOWN SCHEDULE")
    val groups=summary.rows.filter{it.outstanding.totalMinor!=0L}.groupBy{it.plan.id}
    if(groups.isEmpty())YEmpty(word("尚无已保存的逐期付款安排。","保存済みの各回の支払予定はありません。"))
    groups.forEach{(planId,allRows)->
        val rows=allRows.sortedBy{it.bill.date}.take(2)
        val plan=rows.first().plan
        YText(plan.name+" · "+financeLabel(plan.mode),if(journal)15 else 12)
        val shape=RoundedCornerShape(15.dp)
        val frame=if(objects)Modifier.shadow(2.dp,shape).background(Color(0xfffff8e8),shape).border(1.dp,Color(0xffe1caa4),shape).padding(horizontal=13.dp,vertical=4.dp)else Modifier
        val size=9
        val headers=listOf(word("本金","元金"),word("费用","費用"),word("期后本金","支払後元金"))
        val all=summary.rows.filter{it.plan.id==planId}
        val canProject=plan.complete&&planId !in stale&&all.all{it.outstanding.principalMinor?.let{p->p>=0}==true}
        val values=rows.associate{row->row.bill.id to listOf(row.outstanding.principalMinor,row.outstanding.feeMinor,
            if(canProject)all.filter{it.bill.number>row.bill.number}.map{it.outstanding.principalMinor}.knownTotal()else null)}
        val measurer=rememberTextMeasurer()
        val density=androidx.compose.ui.platform.LocalDensity.current
        fun width(text:String,number:Boolean,fontSize:Int)=with(density){measurer.measure(text,TextStyle(fontFamily=if(number)t.number else t.body,fontSize=fontSize.sp)).size.width.toDp()+1.dp}
        val dateWidth=maxOf(45.dp,rows.maxOf{width(it.bill.date.take(7).replace('-','.'),true,size)})
        val moneyWidth=maxOf(values.values.flatten().maxOf{n->width(n?.let{Money(currency,it).display()}?:unknown,n!=null,size)},headers.maxOf{width(it,false,if(journal)10 else 8)})
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        val tableWidth=maxOf(maxWidth,dateWidth+moneyWidth*3+12.dp+if(objects)26.dp else 0.dp)
        val scrolls=tableWidth>maxWidth
        Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(scrolls)YText(word("左右滑动查看完整金额。","左右にスクロールして金額全体を確認。"),10,color=t.muted)
        Column(Modifier.horizontalScroll(rememberScrollState()).testTag("loan-schedule-scroll-$planId")) {
        Column(Modifier.width(tableWidth).testTag("loan-schedule-$planId").then(frame)) {
            fun Modifier.rule(header:Boolean=false)=drawBehind {
                val color=if(objects)Color(0xffddc7a3)else t.line
                drawLine(if(header&&!journal&&!objects)t.ink else color,Offset(0f,this.size.height),Offset(this.size.width,this.size.height),1.dp.toPx(),
                    pathEffect=if(objects||journal&&header)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)
            }
            Row(Modifier.fillMaxWidth().rule(true).padding(vertical=15.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                YText(word("月份","月"),if(journal)10 else 8,Modifier.width(dateWidth),color=t.muted)
                for(label in headers)YText(label,if(journal)10 else 8,Modifier.weight(1f),color=t.muted,textAlign=TextAlign.End)
            }
            rows.forEach{row->
                fun amount(value:Long?)=value?.let{Money(currency,it).display()}?:unknown
                Column(Modifier.fillMaxWidth().testTag("loan-schedule-bill-${row.bill.id}").rule().padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        YText(row.bill.date.take(7).replace('-','.'),size,Modifier.width(dateWidth),number=true)
                        for(value in values.getValue(row.bill.id))YText(amount(value),size,Modifier.weight(1f),number=value!=null,textAlign=TextAlign.End)
                    }
                    YText(row.bill.date+" · "+word("待付合计 ","未払合計 ")+financialAmount(currency,row.outstanding.knownTotalMinor)+" · "+
                        when{!row.bill.confirmed&&planId in stale->word("原预测待核对","元予測・要確認");row.bill.confirmed->word("平台已确认","返済先確定");else->word("本地预测","ローカル予測")},if(journal)11 else 9,color=t.muted)
                }
            }
        }
        }
        }
        }
    }
    FinancialExplanation(word("期后本金怎么算","支払後元金の計算"),word("期后本金仅按这份完整计划的待付义务推算，不是账户实际余额。部分计划、本金未知或待重核时不推算。","支払後元金は各完全プランの未払予定から推計し、実残高とは異なります。一部予定・元金不明・要再確認では推計しません。"))
    YButton(word("核对逐期计划","各回の予定を確認"),onPlans,Modifier.testTag("loan-schedule-open"))
}

@Composable internal fun FinancialExplanation(title:String,description:String) {
    var open by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(false)}
    YLink("？ "+title,{open=true})
    if(open)YSheet(title,{open=false}){YText(description,13)}
}
