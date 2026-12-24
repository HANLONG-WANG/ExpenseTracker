package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun EntryImpactPreview(s:BookSnapshot,event:EventEntity,impact:EntryImpact,currentMonth:String,restoring:Boolean=false){
    val t=LocalYohaku.current
    val rows=buildList<@Composable ()->Unit> {
        fun change(label:String,currency:Currency,before:Long,after:Long,tag:String,beforeAbout:Boolean=false,afterAbout:Boolean=false){if(before!=after)add{ImpactChange(label,currency,before,after,tag,beforeAbout,afterAbout)}}
        impact.balances.forEach{c->change(c.account.name+" · "+if(AccountType.valueOf(c.account.type).debt)word("欠款","借入残高") else word("余额","残高"),
            Currency.valueOf(c.account.currency),c.before,c.after,"impact-balance-${c.account.id}")}
        change(impact.month+" · "+word("支出","支出"),impact.currency,impact.expenseBefore,impact.expenseAfter,"impact-expense")
        change(impact.month+" · "+word("收入","収入"),impact.currency,impact.incomeBefore,impact.incomeAfter,"impact-income")
        val budget=impact.remainingBudget(impact.month,s.budgetLimit(impact.month))
        // The same figure as Home and the budget page: the limit less what is spent and still to be paid.
        val beforeAbout=impact.unknownBefore>0;val afterAbout=impact.unknownAfter>0
        if(budget!=null)change(word("还能花","使える額"),impact.currency,Math.subtractExact(budget.before,impact.reserveBefore),Math.subtractExact(budget.after,impact.reserveAfter),"impact-budget",beforeAbout,afterAbout)
        change(word("待付","支払予定"),impact.currency,impact.reserveBefore,impact.reserveAfter,"impact-reserve",beforeAbout,afterAbout)
        if(beforeAbout||afterAbout)add{YText(if(afterAbout)word("另有 ${impact.unknownAfter} 笔待付金额未定，没有算进去。","ほかに金額未定の支払予定が ${impact.unknownAfter} 件あり、含めていません。")
            else word("变化前有 ${impact.unknownBefore} 笔待付金额未定，没有算进去。","変更前は金額未定の支払予定が ${impact.unknownBefore} 件あり、含めていません。"),12,Modifier.testTag("impact-reserve-unknown").padding(vertical=8.dp),color=t.warm)}
        impact.friendChanges.forEach{c->change(c.activityName+" · "+c.friendName+word("互请差额","ごちそうの差額"),impact.currency,c.before,c.after,"impact-friend-"+c.friendName)}
        // Never having set a budget is not a gap; a past month without its own record is.
        if(budget==null&&impact.month!=currentMonth&&s.budgets.any{it.amountMinor!=null})add{YText(word("该月预算尚未记录，不使用当前预算推算。","この月の予算は未記録。現在の予算から推定しません。"),11,Modifier.testTag("impact-budget-unknown").padding(vertical=12.dp),color=t.muted)}
    }
    ThemeSection(if(restoring)word("恢复后的变化","復元後の変化") else word("变化","変わる金額"))
    Column(Modifier.fillMaxWidth().testTag("entry-impact"),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)){
        if(rows.isEmpty())YText(word("余额与统计不变","残高と集計は変わりません"),t.type.body,Modifier.testTag("impact-unchanged"),color=t.muted)
        rows.forEach{it()}
    }
}

@Composable private fun ImpactChange(label:String,currency:Currency,before:Long,after:Long,tag:String,beforeAbout:Boolean,afterAbout:Boolean){
    val t=LocalYohaku.current
    val about=word("约 ","約 ")
    val frame=when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height-.5.dp.toPx()),Offset(size.width,size.height-.5.dp.toPx()),1.dp.toPx())}.padding(top=16.dp,bottom=17.dp)
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height-.5.dp.toPx()),Offset(size.width,size.height-.5.dp.toPx()),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))}.padding(top=15.dp,bottom=16.dp)
        else->Modifier.background(Color(0x60ffffff),RoundedCornerShape(10.dp)).padding(12.dp)
    }
    Column(Modifier.fillMaxWidth().testTag(tag).then(frame)){
        YText(label,t.type.label,color=if(t.id=="journal")t.warm else t.muted,lineHeightMultiplier=1.9f,cssLineBox=true)
        YText((if(beforeAbout)about else "")+Money(currency,before).display()+" → "+(if(afterAbout)about else "")+Money(currency,after).display(),21,Modifier.fillMaxWidth().padding(top=6.dp),number=true,color=if(t.id=="journal"||t.id=="objects")t.accent else t.ink,lineHeightMultiplier=if(t.id=="journal")1.7f else 1.6f,cssLineBox=true)
    }
}
