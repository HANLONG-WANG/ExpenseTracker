package com.yohaku.expensetracker.platform.desktop

import com.yohaku.expensetracker.data.repository.*
import java.time.YearMonth
import com.yohaku.expensetracker.domain.model.Currency
import java.time.LocalDate

enum class WidgetBudgetState { NORMAL, NO_BUDGET, OVER_BUDGET }
/** 与首页封面同一口径：还能花＝预算−已花−待付；[unknownCount] 笔待付还没有金额时，[amountMinor] 只是上限。 */
data class WidgetBudget(
    val state:WidgetBudgetState,val currency:Currency,val amountMinor:Long,
    val limitMinor:Long?,val spentMinor:Long,val pendingMinor:Long,val unknownCount:Int,val todayMinor:Long,val dailyMinor:Long?,val daysLeft:Int
)
internal fun widgetBudget(snapshot:BookSnapshot,today:LocalDate):WidgetBudget {
    val month=YearMonth.from(today)
    val planned=snapshot.copy(occurrences=snapshot.forecastOccurrences(month.atDay(1),month.atEndOfMonth()))
    return widgetBudget(planned.budgetHeadline(month.toString()),Currency.valueOf(snapshot.book.currency),snapshot.spentOn(today.toString()),today)
}

/** 所有值均为币种最小单位；日均含今天，用整数除法向下取整。 */
fun widgetBudget(budget:BudgetHeadline,currency:Currency,todayMinor:Long,today:LocalDate):WidgetBudget {
    val days=today.lengthOfMonth()-today.dayOfMonth+1
    val left=budget.leftMinor
    val state=when {left==null->WidgetBudgetState.NO_BUDGET;left<0->WidgetBudgetState.OVER_BUDGET;else->WidgetBudgetState.NORMAL}
    return WidgetBudget(state,currency,if(left==null)budget.spentMinor else Math.abs(left),
        budget.limitMinor,budget.spentMinor,budget.knownReserveMinor,budget.unknownCount,todayMinor,left?.takeIf{it>=0}?.div(days),days)
}
