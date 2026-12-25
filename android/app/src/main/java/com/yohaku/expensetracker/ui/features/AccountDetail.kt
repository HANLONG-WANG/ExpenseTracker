package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.domain.ledger.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

/** Cash and IC accounts, and the full record list of every other account. */
@Composable internal fun AccountDetail(s:BookSnapshot,a:AccountEntity,onEvent:(EventEntity)->Unit,onTransfer:()->Unit={},today:LocalDate=LocalDate.now(),onRisk:(()->Unit)?=null,modifier:Modifier=Modifier,head:@Composable ()->Unit={},onEvidence:((StatementImportSeed)->Unit)?=null,menu:(@Composable ()->Unit)?=null) {
    val entries=remember(s,a.id){s.visibleEvents.filter{e->e.accountId==a.id||s.storedPostingsByEvent[e.id].orEmpty().any{it.accountId==a.id}}}
    val rows=rememberTransactionRows(s,entries,a.id,byDay=false)
    LazyPage(head,s.book.id to a.id,modifier,top={
        val debt=AccountType.valueOf(a.type).debt
        val amount=Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today.toString())).display()
        YPageHeader(a.name,action=menu)
        YLead(if(debt)word("当前欠款","現在の残債") else word("当前余额","現在の残高"),amount,status=if(debt)pendingRepaymentLabel(s,a.id,today.toString()).orEmpty()else "",fitAmount=true,
            info=if(debt)null else word("只算到今天为止的记录。日期在今天之后的记录，到那天才计入。","今日までの記録だけで計算します。今日より後の日付の記録は、その日に反映されます。"))
        BalanceGapActions(a)
        val transfer=a.type!=AccountType.LOAN.name&&a.active
        val evidence=onEvidence?.takeIf{a.id !in balanceGapAccounts()&&a.type in listOf("BANK","CREDIT","LOAN")}
        if(transfer||!debt&&onRisk!=null||evidence!=null)Row(Modifier.fillMaxWidth().padding(vertical=4.dp).height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(transfer)YTool("transfer",word("转账","振替"),onTransfer,Modifier.weight(1f).fillMaxHeight().testTag("account-detail-transfer"))
            if(!debt&&onRisk!=null)YTool("calendar",word("未来资金","今後の資金"),onRisk,Modifier.weight(1f).fillMaxHeight().testTag("account-cash-risk"))
            // Three tools share the line and the page already names the account, so the label leaves out whose statement it is.
            evidence?.let{open->YTool("file",word("上传明细","明細を送る"),{open(StatementImportSeed(s.book.id,a.id,"",month=today.toString().take(7)))},Modifier.weight(1f).fillMaxHeight().testTag("account-evidence"))}
        }
        AccountTransitPanel(s,a)
        ThemeSection(word("账户流水","口座の記録"))
    }){
        transactionItems(s,rows,onEvent,{YEmpty(word("还没有流水","記録はまだありません"))},accountId=a.id,startGap=15.dp)
    }
}
