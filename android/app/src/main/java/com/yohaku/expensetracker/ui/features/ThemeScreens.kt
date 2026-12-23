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
import com.yohaku.expensetracker.data.repository.cashBalanceAt
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.data.repository.netExpense
import com.yohaku.expensetracker.data.repository.monthExpense
import com.yohaku.expensetracker.data.repository.budgetProjection
import com.yohaku.expensetracker.data.repository.provisionalExpenseCount
import com.yohaku.expensetracker.data.repository.pendingOccurrences
import com.yohaku.expensetracker.data.repository.visibleComponents
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.YearMonth

@Composable internal fun HomeScreen(s:BookSnapshot,navigate:(String)->Unit,onAdd:()->Unit,onResume:()->Unit,onEvent:(EventEntity)->Unit,onBudget:()->Unit,today:LocalDate=LocalDate.now(),onRecurring:()->Unit={},onTemplate:(EntryTemplateEntity)->Unit={},statementDue:@Composable ()->Unit={},financialContent:@Composable ()->Unit={}) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    val month=YearMonth.from(today)
    val currency=Currency.valueOf(s.book.currency)
    val entries=s.visibleEvents.filter{it.date.startsWith(month.toString())}
    val projection=s.budgetProjection(month.toString())
    val spent=projection.spentMinor
    val remaining=projection.remainingMinor
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(15.dp)) {
        if(projection.limitMinor==null)YLead(word("${month.monthValue} 月已花","${month.monthValue}月の支出"),Money(currency,projection.allExpenseMinor).display(),fitAmount=true)
        else HomeCover(currency,projection.limitMinor,spent,projection.reserveMinor,projection.availableMinor,today)
        val provisional=s.provisionalExpenseCount(month.toString())
        if(provisional>0)BudgetEstimateNote(provisional)
        if(projection.limitMinor==null)Box(Modifier.padding(top=15.dp)){YButton(word("设置月预算","月予算を設定"),onBudget,Modifier.testTag("home-set-budget"),primary=true)}
        Box(Modifier.padding(top=if(projection.limitMinor==null)5.dp else 9.dp)){HomeSpendContext(Money(currency,projection.allExpenseMinor).display(),Money(currency,projection.independentMinor).display())}
        // Templates come first so a habitual expense is one tap from the top of the home page.
        HomeTemplates(s,onTemplate,{navigate("templates")})
        statementDue()
        ThemeAuditPanel(word("每日可用","1日に使える額"),Modifier.testTag("home-daily-panel"),contentTopMargin=20){
            val days=month.lengthOfMonth()-today.dayOfMonth+1
            HomeDailyStats(days,projection.availableMinor?.let{Money(currency,it.coerceAtLeast(0)/days).display()} ?: "—",Money(currency,(entries.filter{it.date==today.toString()&&it.kind=="EXPENSE"}.sumOf{s.netExpense(it)}+s.visibleComponents().filter{it.date==today.toString()}.sumOf{it.baseMinor})).display())
            if(s.draft!=null)HomeResumeDraft(onResume)
        }
        FlowRow(Modifier.fillMaxWidth().testTag("home-shortcuts"),horizontalArrangement=Arrangement.spacedBy(22.dp)) {
            YLink(word("预算与分类限额","予算とカテゴリの上限"),onBudget,arrow=true)
            if(s.templates.isEmpty())YLink(word("添加记账模板","記録テンプレートを追加"),{navigate("templates")},Modifier.testTag("home-add-template"),arrow=true)
            if(s.recurrences.isEmpty())YLink(word("添加周期账单","定期支払を追加"),onRecurring,arrow=true)
            else if(projection.pendingCount==0)YLink(word("周期账单与历史","定期支払と履歴"),onRecurring,arrow=true)
        }
        if(projection.pendingCount>0||projection.fundReserveMinor>0)ThemeAuditPanel(word("已预留","確保済み"),Modifier.testTag("home-fixed-reserve")) {
            RecordFacts(listOf(word("待付固定预算预留","固定費の未払い予算予定") to (projection.fixedReserveMinor?.let{Money(currency,it).display()}?:word("金额 / 折算待补齐","金額・換算待ち")),
                word("本月活动预算预留","今月のシーン予算の確保") to Money(currency,projection.activityReserveMinor).display(),
                word("全部活动资金预留","全シーンの資金確保") to Money(currency,projection.fundReserveMinor).display(),
                word("预留后可支配","予定を除いた残額") to (projection.availableMinor?.let{Money(currency,it).display()}?:"—")),audit=true,total=true)
            YLink(word("确认 / 管理周期账单","定期支払を確認・管理"),onRecurring,arrow=true)
        }
        ThemeSection(word("最近记录","最近の記録"),word("全部流水","すべて"),{navigate("ledger")},pageGap=15)
        val recentExpenses=s.visibleEvents.filter{it.kind=="EXPENSE"}.take(5)
        TransactionList(s,recentExpenses,onEvent,emptyContent={YEmpty(word("还没有记录","記録はまだありません"),{haptics.perform(Haptic.Compose);onAdd()},word("记一笔","記録"))})
        ThemeSection(word("账户现金","口座の現金"),pageGap=15)
        Box(Modifier.padding(top=3.dp)){HomeCashNote(Currency.entries.mapNotNull{c->val accounts=s.accounts.filter{it.currency==c.name&&!AccountType.valueOf(it.type).debt};if(accounts.isEmpty())null else Money(c,accounts.sumOf{s.cashBalanceAt(it,today.toString())}).display()},{navigate("accounts")})}
        financialContent()
    }
}
