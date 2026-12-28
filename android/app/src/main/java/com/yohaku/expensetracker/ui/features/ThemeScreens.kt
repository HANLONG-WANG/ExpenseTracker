package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.data.db.EntryTemplateEntity
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.db.OccurrenceEntity
import com.yohaku.expensetracker.data.repository.spentOn
import com.yohaku.expensetracker.data.repository.cashBalanceAt
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.budgetHeadline
import com.yohaku.expensetracker.data.repository.budgetPending
import com.yohaku.expensetracker.data.repository.budgetProjection
import com.yohaku.expensetracker.data.repository.provisionalExpenseCount
import com.yohaku.expensetracker.data.repository.pendingOccurrences
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth

/** Five blocks: what is left, what is waiting, one-tap templates, the latest records, and what comes next. */
@Composable internal fun HomeScreen(s:BookSnapshot,navigate:(String)->Unit,onAdd:()->Unit,onEvent:(EventEntity)->Unit,today:LocalDate=LocalDate.now(),onRecurring:()->Unit={},onFill:(OccurrenceEntity)->Unit={},onConfirm:(OccurrenceEntity)->Unit={},onTemplate:(EntryTemplateEntity)->Unit={},todo:@Composable ()->Unit={},payments:@Composable ()->Unit={}) {
    val haptics=LocalHaptics.current
    val month=YearMonth.from(today)
    val currency=Currency.valueOf(s.book.currency)
    val projection=s.budgetProjection(month.toString())
    val budget=s.budgetHeadline(month.toString())
    val due=s.pendingOccurrences().filter{it.status=="PENDING"&&it.scheduledDate<=today.toString()}.sortedBy{it.scheduledDate}
    val unknown=s.budgetPending(month.toString()).filter{it.baseMinor==null&&it !in due}.sortedBy{it.scheduledDate}
    val hasReserve=budget.knownReserveMinor>0||budget.unknownCount>0
    var reserveOpen by rememberSaveable(s.book.id,month){mutableStateOf(false)}
    val toggleReserve={reserveOpen=!reserveOpen}
    val gap=Arrangement.spacedBy(15.dp)
    Column(Modifier.fillMaxWidth(),verticalArrangement=gap) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=gap) {
            if(budget.limitMinor==null) {
                YLead(word("${month.monthValue} 月已花","${month.monthValue}月の支出"),Money(currency,budget.spentMinor).display(),fitAmount=true)
                YButton(word("设置月预算","月予算を設定"),{navigate("budget")},Modifier.testTag("home-set-budget"),primary=true)
            }else HomeCover(currency,budget,s.spentOn(today.toString()),today,reserveOpen,if(hasReserve)toggleReserve else null){navigate("budget")}
            if(hasReserve)HomeReserve(currency,budget,projection.activityReserveMinor,unknown,reserveOpen,toggleReserve,onFill,onRecurring)
            s.provisionalExpenseCount(month.toString()).takeIf{it>0}?.let{BudgetEstimateNote(it)}
            if(projection.independentMinor>0)HomeSpendContext(Money(currency,projection.independentMinor).display()){navigate("analysis")}
        }
        Column(Modifier.fillMaxWidth(),verticalArrangement=gap) {
            todo()
            HomeDueOccurrences(due,onConfirm,onFill)
        }
        HomeTemplates(s,onTemplate,{navigate("templates")})
        Column(Modifier.fillMaxWidth(),verticalArrangement=gap) {
            ThemeSection(word("最近记录","最近の記録"),word("全部流水","すべて"),{navigate("ledger")})
            TransactionList(s,s.visibleEvents.filter{it.kind=="EXPENSE"}.take(5),onEvent,emptyContent={YEmpty(word("还没有支出","支出はまだありません"),{haptics.perform(Haptic.Compose);onAdd()},word("记一笔","記録"),inline=true)})
        }
        Column(Modifier.fillMaxWidth(),verticalArrangement=gap) {
            payments()
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(22.dp)) {
                YLink(word("未来资金","今後の資金"),{navigate("forecast")},Modifier.testTag("home-open-forecast"),arrow=true)
                if(!hasReserve||!reserveOpen)YLink(if(s.recurrences.isEmpty())word("＋ 固定支出","＋ 固定費")else word("固定支出","固定費"),onRecurring,Modifier.testTag("home-recurring"),arrow=s.recurrences.isNotEmpty())
            }
            ThemeSection(word("账户现金","口座の現金"),info=word("今天为止已确认的余额，不含信用额度和未来记账。","今日までに確定した残高です。利用枠と今後の記録は含みません。"))
            HomeCashNote(Currency.supported.mapNotNull{c->s.accounts.filter{it.currency==c.name&&!AccountType.valueOf(it.type).debt}.takeIf{it.isNotEmpty()}?.let{accounts->Money(c,accounts.sumOf{s.cashBalanceAt(it,today.toString())})}},{navigate("accounts")})
        }
    }
}
