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

@Composable internal fun AccountDetail(s:BookSnapshot,a:AccountEntity,onEdit:()->Unit,onEvent:(EventEntity)->Unit,onTransfer:()->Unit={},today:LocalDate=LocalDate.now(),onRisk:(()->Unit)?=null,onManage:(()->Unit)?=null,modifier:Modifier=Modifier,chrome:PageChrome=PageChrome(),onEvidence:((StatementImportSeed)->Unit)?=null,balanceContent:@Composable (@Composable ()->Unit)->Unit={actions->actions()}) {
    val entries=remember(s,a.id){s.visibleEvents.filter{e->e.accountId==a.id||s.storedPostingsByEvent[e.id].orEmpty().any{it.accountId==a.id}}}
    val rows=rememberTransactionRows(s,entries,a.id,byDay=false)
    LazyPage(chrome,s.book.id to a.id,modifier,top={
        val debt=AccountType.valueOf(a.type).debt
        val amount=Money(Currency.valueOf(a.currency),s.cashBalanceAt(a,today.toString())).display()
        YLead(a.name,a.currency+" · "+if(AccountType.valueOf(a.type).debt)word("账户原币欠款","口座の元通貨借入残高") else word("账户原币余额","口座の元通貨残高"),"AVAILABLE BALANCE",amount,word("本位币参考","基準通貨参考")+" "+if(a.currency==s.book.currency)amount else "—",pageFlow=true,supportingText=if(debt)pendingRepaymentLabel(s,a.id,today.toString()).orEmpty()else "")
        balanceContent {
            if(onEvidence!=null && a.id !in balanceGapAccounts() && a.type in listOf("BANK","CREDIT","LOAN")) {
                YLink(statementUploadLabel(a.type),{onEvidence(StatementImportSeed(s.book.id,a.id,"",month=today.toString().take(7)))},Modifier.testTag("account-evidence"))
            }
        }
        if(a.type!=AccountType.LOAN.name&&a.active)AccountTransferShortcut(onTransfer)
        if(!debt&&onRisk!=null)YButton(word("核对未来资金安排","将来の資金予定を確認"),onRisk,Modifier.testTag("account-cash-risk"))
        if(!debt)YText(today.toString()+" · "+word("仅含截至今日已确认流水。未来已记流水在时间线中另列。","本日までの確定記録のみ。将来日付の記録は予定に別掲。"),11)
        Box(Modifier.padding(top=12.dp)){YButton(word("编辑账户","口座を編集"),onEdit,Modifier.fillMaxWidth().testTag("account-detail-edit"))}
        AccountTransitPanel(s,a)
        ThemeSection(word("账户流水","口座の記録"),"RECENT")
    }){
        transactionItems(s,rows,onEvent,{YEmpty(word("还没有流水，余额来自期初状态。","記録はまだありません。残高は期首情報から。"))},accountId=a.id,startGap=15.dp)
        onManage?.let{manage->item("account-manage"){Box(Modifier.padding(pageContentPadding()).padding(top=15.dp)){YButton(word("账户状态与停用","口座の状態・停止"),manage,Modifier.testTag("account-manage"))}}}
    }
}
