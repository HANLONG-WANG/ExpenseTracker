package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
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
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        if(budget.limitMinor==null) {
            YLead(word("${month.monthValue} 月已花","${month.monthValue}月の支出"),Money(currency,budget.spentMinor).display(),fitAmount=true)
            YButton(word("设置月预算","月予算を設定"),{navigate("budget")},Modifier.testTag("home-set-budget"),primary=true)
        }else {
            HomeCover(currency,budget,s.spentOn(today.toString()),today){navigate("budget")}
        }
        s.provisionalExpenseCount(month.toString()).takeIf{it>0}?.let{BudgetEstimateNote(it)}
        val unknown=s.budgetPending(month.toString()).filter{it.baseMinor==null}
        if(budget.knownReserveMinor>0||unknown.isNotEmpty())HomeReserve(currency,budget,projection.activityReserveMinor,unknown,onFill,onRecurring)
        if(projection.independentMinor>0)HomeSpendContext(Money(currency,projection.independentMinor).display()){navigate("analysis")}
        todo()
        HomeDueOccurrences(s.pendingOccurrences().filter{it.status=="PENDING"&&it.scheduledDate<=today.toString()}.sortedBy{it.scheduledDate},onConfirm,onRecurring)
        // Templates come before the records so a habitual expense is near the top of the home page.
        HomeTemplates(s,onTemplate,{navigate("templates")})
        ThemeSection(word("最近记录","最近の記録"),word("全部流水","すべて"),{navigate("ledger")})
        TransactionList(s,s.visibleEvents.filter{it.kind=="EXPENSE"}.take(5),onEvent,emptyContent={YEmpty(word("还没有记录","記録はまだありません"),{haptics.perform(Haptic.Compose);onAdd()},word("记一笔","記録"))})
        payments()
        ThemeSection(word("账户现金","口座の現金"),info=word("今天为止已确认的余额，不含信用额度和未来记账。","今日までに確定した残高です。利用枠と今後の記録は含みません。"))
        HomeCashNote(Currency.entries.mapNotNull{c->s.accounts.filter{it.currency==c.name&&!AccountType.valueOf(it.type).debt}.takeIf{it.isNotEmpty()}?.let{accounts->Money(c,accounts.sumOf{s.cashBalanceAt(it,today.toString())})}},{navigate("accounts")})
        // Always a way in: with nothing to pay and nothing to do, no section above mentions these pages.
        FlowRow(Modifier.fillMaxWidth().testTag("home-shortcuts"),horizontalArrangement=Arrangement.spacedBy(22.dp)) {
            if(s.templates.isEmpty())YLink(word("＋ 模板","＋ テンプレート"),{navigate("templates")},Modifier.testTag("home-add-template"))
            YLink(if(s.recurrences.isEmpty())word("＋ 固定支出","＋ 固定費")else word("固定支出","固定費"),onRecurring,Modifier.testTag("home-recurring"),arrow=s.recurrences.isNotEmpty())
            YLink(word("重要事项","大事なこと"),{navigate("reminders")},Modifier.testTag("home-reminders"),arrow=true)
        }
    }
}
