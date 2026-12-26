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

/**
 * What is still to be paid in [rows], per currency; an unknown amount is counted, never treated as zero.
 * Money moved between one's own accounts is not paid to anyone: of a transfer only its fee counts.
 */
internal class CalendarTotal(val count:Int,val unknown:Int,val amounts:Map<String,Long>,val estimated:Boolean)
internal fun BookSnapshot.payableTotal(rows:List<OutlookRow>):CalendarTotal {
    val items=rows.flatMap{when(it){is OutlookRow.Single->listOf(it.item);is OutlookRow.Group->it.funding}}.filter{!it.incoming&&it.needsFunding&&it.kind!="RESERVE"}.mapNotNull(::payablePart)
    return CalendarTotal(items.size,items.count{it.amountMinor==null},items.filter{it.amountMinor!=null}.groupBy{it.currency}.mapValues{(_,rows)->rows.fold(0L){sum,row->Math.addExact(sum,row.amountMinor!!)}},items.any{it.estimated})
}

private fun BookSnapshot.payablePart(item:CashTimelineItem):CashTimelineItem? {
    if(item.kind !in listOf("ACTUAL","TRANSFER")||visibleById[item.sourceId]?.kind!=EntryKind.TRANSFER.name)return item
    val fee=expenseComponents.firstOrNull{it.eventId==item.sourceId}?:return null
    return when {
        item.id=="posting:"+fee.id->item
        fee.position==TransferFeePosition.INCLUDED_FROM.name->item.copy(amountMinor=fee.amountMinor)
        else->null
    }
}

@Composable internal fun PaymentCalendarScreen(s:BookSnapshot,vm:AppViewModel,onItem:(CashTimelineItem)->Unit,onGroup:(OutlookRow.Group)->Unit,onForecast:()->Unit) {
    val today by vm.today.collectAsStateWithLifecycle();val current=YearMonth.from(today)
    val t=LocalYohaku.current
    var monthText by rememberSaveable(s.book.id){mutableStateOf(current.toString())}
    val month=maxOf(YearMonth.parse(monthText),current)
    val expanded=rememberSaveable(s.book.id,monthText){mutableStateOf(emptyList<String>())}
    var attempt by remember{mutableIntStateOf(0)}
    val read by rememberFinancialOutlook(s,vm,month.atEndOfMonth(),attempt)
    YPageHeader(pageName("calendar"),info=word("≈ 表示预计，实际扣款以平台账单为准。逾期未付的列在本月，已还的按实际扣款日列出，其他已记收支从当天起隐藏。","≈ は見込みで、実際の引落しは明細で確定します。期日超過分は今月に、返済済みの分は引落日に表示し、その他の記録済みの収支は当日から非表示にします。"),
        action={YLink(word("资金够不够","資金は足りる？"),onForecast,Modifier.testTag("calendar-open-forecast"),arrow=true)})
    MonthChooser(month.toString(),{monthText=it},"payment-calendar-prev","payment-calendar-next","payment-calendar-month",previousEnabled=month>current)
    when(val value=read) {
        FinancialOutlookRead.Loading->YProgress()
        is FinancialOutlookRead.Failure->ReadFailure(word("资金资料读取失败","資金情報を読み込めません"),value.message){attempt++}
        is FinancialOutlookRead.Ready->{
            val rows=s.calendarRows(value.timeline,month.toString())
            val asOf=value.timeline.asOf
            val total=s.payableTotal(rows)
            if(total.count>0) {
                val sums=total.amounts.entries.map{(currency,n)->outlookAmount(currency,n,total.estimated)}.joinToString(" + ")
                FlowRow(Modifier.testTag("payment-calendar-total").semantics(mergeDescendants=true){},horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    YText(word("待付 ","未払い ")+sums.ifEmpty{word("金额未知","金額不明")},t.type.section,number=true)
                    YText(word("${total.count} 笔","${total.count} 件"),t.type.section,number=true)
                    if(total.unknown>0&&total.amounts.isNotEmpty())YText(word("${total.unknown} 笔金额未知","金額不明 ${total.unknown} 件"),t.type.section,color=t.warm)
                }
            }
            if(rows.isEmpty())YEmpty(word("本月没有已知安排","この月の既知の予定はありません"),inline=true)
            val (late,coming)=rows.partition{s.isOverdue(it,asOf)}
            if(late.isNotEmpty()){ThemeSection(word("已逾期","期日超過"));OutlookRows(late,s,expanded,asOf,onItem,onGroup,value.originalTotals)}
            if(late.isNotEmpty()&&coming.isNotEmpty())ThemeSection(word("本月","今月"))
            OutlookRows(coming,s,expanded,asOf,onItem,onGroup,value.originalTotals)
        }
    }
}

private val forecastRanges=listOf(30,60,90)
@Composable internal fun FinancialForecastScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit,onRisk:(String,String)->Unit,onAttention:(FinancialAttention)->Unit,onItem:(CashTimelineItem)->Unit,showBudget:Boolean=false) {
    val today by vm.today.collectAsStateWithLifecycle()
    var days by rememberSaveable(s.book.id){mutableIntStateOf(90)}
    var custom by rememberSaveable(s.book.id){mutableStateOf(today.plusDays(90).toString())}
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    val through=if(days>0)today.plusDays(days.toLong()).toString()else maxOf(custom,today.toString())
    YPageHeader(pageName("forecast"))
    AnalysisFutureView(s,AnalysisFilter(today.toString(),through),vm,{vm.navigate("recurring")},{vm.navigate("life/$it")},onRecord,onRisk,onItem,onAttention,showBudget) {
        YSegments(forecastRanges.map{it to word("$it 天","$it 日")}+(0 to word("自选","指定")),days,{if(it==0)custom=through;days=it},tag="forecast-range")
        if(days==0)YDateFields(listOf(YDateField("through",word("看到哪天","いつまで"),custom,upcoming=true)),owner,{owner=it},{_,v->custom=v})
    }
}
