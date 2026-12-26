package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun FinancialAccountLead(s:BookSnapshot,a:AccountEntity,today:String) {
    YLead(word("当前欠款","現在の残債"),Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today)).display(),fitAmount=true,status=pendingRepaymentLabel(s,a.id,today).orEmpty())
}

/** The next two payments of each saved plan. What is left afterwards belongs to that plan, never to the account's actual debt. */
@Composable internal fun FinancialLoanSchedule(summary:FinancialAccountSummary,currency:Currency,stale:Set<String>,onPlans:()->Unit,onPeriod:(FinancialBillEntity)->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val unknown=word("未知","不明")
    fun money(value:Long?)=value?.let{Money(currency,it).display()}?:unknown
    ThemeSection(word("近期还款","直近の返済"),word("全部计划","すべての予定"),onPlans,linkTag="loan-schedule-open",
        info=word("假设按付款日依次还清各期，包括逾期款，只估算这份计划的剩余本金。计划不完整、本金未知或待重算时不推算。","延滞分を含めて支払日順に返済した場合の、このプランの残元金です。予定が不完全、元金が不明、または再計算待ちの場合は計算しません。"))
    val groups=summary.rows.filter{it.outstanding.hasUnpaidObligation}.groupBy{it.plan.id}
    if(groups.isEmpty())YEmpty(word("没有还款计划","返済予定はありません"),inline=true)
    groups.forEach{(planId,unpaid)->
        val ordered=unpaid.sortedWith(compareBy<FinancialStatementRow>{it.bill.date}.thenBy{it.bill.number})
        val rows=ordered.take(2)
        val plan=rows.first().plan
        val all=summary.rows.filter{it.plan.id==planId}
        val canProject=plan.complete&&planId !in stale&&all.all{it.outstanding.principalMinor?.let{p->p>=0}==true}
        val shape=RoundedCornerShape(15.dp)
        val frame=if(objects)Modifier.shadow(2.dp,shape).background(Color(0xfffff8e8),shape).border(1.dp,Color(0xffe1caa4),shape).padding(horizontal=13.dp,vertical=4.dp)else Modifier
        YText(plan.name+" · "+financeLabel(plan.mode),t.type.body)
        Column(Modifier.fillMaxWidth().testTag("loan-schedule-$planId").then(frame)) {
            rows.forEachIndexed{index,row->
                val after=if(canProject)ordered.drop(index+1).map{it.outstanding.principalMinor}.knownTotal()else null
                Column(Modifier.fillMaxWidth().testTag("loan-schedule-bill-${row.bill.id}").clickable(role=Role.Button){onPeriod(row.bill)}.drawBehind{
                    if(index<rows.lastIndex||!objects)drawLine(if(objects)Color(0xffddc7a3)else t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),
                        pathEffect=if(objects||journal)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)
                }.padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            YText(md(row.bill.date),t.type.section,number=true)
                            YText(when{!row.bill.confirmed&&planId in stale->word("待重算","再計算待ち");row.bill.confirmed->word("平台已确认","返済先が確定");else->word("预测","予測")},t.type.label,color=if(!row.bill.confirmed&&planId in stale)t.warm else t.muted)
                        }
                        YText((if(row.bill.confirmed)"" else "≈ ").takeIf{row.outstanding.knownTotalMinor!=null}.orEmpty()+money(row.outstanding.knownTotalMinor),t.type.section,number=true)
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        val size=maxOf(12,t.type.label)
                        YText(word("本金 ","元金 ")+money(row.outstanding.principalMinor),size)
                        YText(word("息费 ","利息等 ")+money(row.outstanding.feeMinor),size)
                        YText(word("按期还款后剩余 ","予定どおり返済後の残り ")+money(after),size)
                    }
                }
            }
        }
    }
}

@Composable internal fun FinancialExplanation(title:String,description:String) {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        YText(title,LocalYohaku.current.type.label,color=LocalYohaku.current.muted)
        YInfo(title,description)
    }
}
