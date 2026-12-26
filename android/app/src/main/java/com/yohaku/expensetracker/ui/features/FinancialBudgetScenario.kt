package com.yohaku.expensetracker.ui.features

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.repository.BudgetPace
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Where this month's budget is heading, as one figure. A missing budget or a missing amount is a gap to fill, not a warning. */
@Composable internal fun BudgetSummaryCard(pace:BudgetPace,currency:Currency,modifier:Modifier=Modifier,onClick:()->Unit) {
    fun money(n:Long)=Money(currency,n).display()
    val over=pace.actualOverMinor?.takeIf{it>0}
    val projected=pace.projectedMinor;val limit=pace.limitMinor
    val rough=if(pace.lowConfidence)word("估算较粗","大まかな見込み")else ""
    val monthEnd=projected?.let{word("预计月底共花 ","月末の支出見込み ")+money(it)+if(rough.isEmpty())""else "\n$rough"}.orEmpty()
    @Composable fun card(label:String,amount:String,note:String,warning:Boolean,isText:Boolean=false)=FutureSummaryCard("forecast-budget",label,amount,note,warning,modifier,isText=isText,onClick=onClick)
    when {
        limit==null->card(word("预算","予算"),word("还没设月预算","月予算が未設定"),monthEnd,false,true)
        over!=null->card(word("预算 · 已超","予算・超過"),money(over),monthEnd,true)
        projected==null->card(word("预算","予算"),word("无法判断","判定できません"),word("有金额待补","未入力の金額があります"),true,true)
        projected>limit->card(word("预算 · 月底可能超","予算・超過見込み"),"≈ "+money(projected-limit),rough,true)
        else->card(word("预算 · 月底还剩","予算・残り見込み"),"≈ "+money(limit-projected),rough,false)
    }
}

/** How the figure above was reached. */
@Composable internal fun BudgetForecastBasis(pace:BudgetPace,currency:Currency,initiallyOpen:Boolean=false) {
    var open by rememberSaveable(pace.sampleStart,initiallyOpen){mutableStateOf(initiallyOpen)}
    val unknown=word("未知","不明")
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    YDisclosure(word("预算怎么算的","予算の見込みの計算"),open,{open=!open},toggleTag="forecast-budget-details",
        info=word("按本月至今的日常消费推算。固定支出、费用、活动预留和已记的未来支出按已知安排计入。","今月これまでの日常支出で推計します。固定費・手数料・シーンの確保分・記録済みの支出予定は別に加えます。")) {
        RecordFacts(listOfNotNull(pace.limitMinor?.let{word("月预算","月予算") to amount(it)},word("已花","支出") to amount(pace.actualSpentMinor),
            word("剩余 ${pace.remainingDays} 天日常","残り ${pace.remainingDays} 日の日常支出") to "≈ "+amount(pace.futureDailyMinor),
            word("已知待付与预留","支出予定と確保分") to amount(pace.knownFutureMinor),
            word("预计月底共花","月末の支出見込み") to amount(pace.projectedMinor),
            word("推算依据","推計の期間") to shortPeriod(pace.sampleStart,pace.asOf)+word(" · ${pace.sampleDays} 天","・${pace.sampleDays} 日")))
        if(pace.lowConfidence)YText(word("天数太少，估算较粗。","日数が少ないため大まかな見込みです。"),LocalYohaku.current.type.label,Modifier.testTag("forecast-budget-low-confidence"),color=LocalYohaku.current.warm)
    }
}
