package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.files.StatementFile
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import androidx.compose.ui.text.style.TextOverflow

@Composable internal fun HomeStatementDue(vm:AppViewModel,today:LocalDate,onRecord:(EventEntity)->Unit) {
    val book=statementPeriodBook(vm,today) ?: return
    val s=book.evidence.snapshot
    val due=book.reminders
    var selectedAccount by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var selectedFrom by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var selectedTo by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    fun select(period:StatementPeriodTarget?) {
        selectedAccount=period?.accountId
        selectedFrom=period?.from
        selectedTo=period?.to
    }
    // A just-completed period stays open for its receipt. Skips and muted accounts move out of the inbox.
    LaunchedEffect(book,selectedAccount,selectedFrom,selectedTo) {
        val id=selectedAccount ?: return@LaunchedEffect
        val current=book.periods.find{it.accountId==id && it.evaluation.from==selectedFrom && it.evaluation.to==selectedTo}
        if(current==null || current.status==StatementPeriodStatus.SKIPPED || s.accounts.none{it.id==id && it.statementReminderEnabled})
            select(due.firstOrNull()?.target())
    }
    if(due.isNotEmpty()) {
        val accounts=due.distinctBy{it.accountId}
        val accountNames=accounts.take(2).joinToString("、"){period->s.accounts.first{it.id==period.accountId}.name}
        val more=if(accounts.size>2)word("等 ${accounts.size} 户","ほか ${accounts.size-2} 口座")else ""
        HomeStatementDueLine(accountNames,more,word("${due.size} 期待核","未照合 ${due.size} 期")){
            select(due.first().target())
        }
    }
    selectedAccount?.let{id->
        StatementPeriodWorkspace(book,vm,StatementPeriodTarget(s.book.id,id,selectedFrom,selectedTo),::select,onRecord,
            home=true,onClose={select(null)}) { body->
            YSheet(word("可以核对的流水","照合できる明細"),{select(null)}){body()}
        }
    }
}

internal fun rangeText(from:String,to:String)=if(from==to)from else "$from — $to"

@Composable internal fun statementDeclarationLabel(status:StatementDeclarationStatus,includeDates:Boolean=true):String {
    val dates=if(includeDates)periodTitle(LocalDate.parse(status.row.from),LocalDate.parse(status.row.to))+" · " else ""
    val n=status.evaluation.rows.size
    return when {
        !status.valid -> word("${dates}确认证据已变化，需重新核对","${dates}確認の根拠が変わりました。要再照合")
        n>0 || status.evaluation.components.isNotEmpty() -> word("${dates}已确认所列明细齐全","${dates}記載明細が揃っていることを確認済み")
        else -> word("${dates}已确认无交易","${dates}取引なし確認済み")
    }
}

@Composable internal fun GapBalanceEvidence(files:List<StatementFile>,from:LocalDate,to:LocalDate) {
    val closings=files.mapNotNull{it.closing_balance}.filter{it.date==from.minusDays(1).toString()}
    val openings=files.mapNotNull{it.opening_balance}.filter{it.date==to.plusDays(1).toString()}
    for(end in closings.distinctBy{it.balance})for(start in openings.distinctBy{it.balance}) {
        if(end.balance.currency!=start.balance.currency)continue
        val currency=end.balance.currency
        val diff=start.balance.amount.toBigDecimal()-end.balance.amount.toBigDecimal()
        val before=end.date+word(" 日终 "," 日末 ")+receiptCurrencyText(end.balance.amount,currency)
        val after=start.date+word(" 交易前 "," 取引前 ")+receiptCurrencyText(start.balance.amount,currency)
        YText(if(diff.signum()==0)word("余额前后衔接：","前後の残高が一致：")+before+" ＝ "+after
            else before+" → "+after+word("，差额 ", "、差額 ")+receiptCurrencyText(diff.toPlainString(),currency),12)
    }
}

@Composable private fun HomeStatementDueLine(names:String,more:String,count:String,onOpen:()->Unit) {
    val t=LocalYohaku.current
    @Composable fun RowScope.label(size:Int,color:androidx.compose.ui.graphics.Color=t.ink) {
        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
            YText(names,size,Modifier.weight(1f,fill=false),color=color,maxLines=1,overflow=TextOverflow.Ellipsis)
            YText(listOf(more,count).filter{it.isNotEmpty()}.joinToString(" · ",prefix=if(more.isEmpty())" · " else " "),size,color=color,maxLines=1)
        }
    }
    val base=Modifier.fillMaxWidth().testTag("home-statement-due").clickable(role=Role.Button,onClick=onOpen)
    when(t.id) {
        // Magazine: an editorial kicker between hairlines.
        "magazine"->Row(base.drawBehind{
            drawLine(t.line,Offset(0f,0f),Offset(size.width,0f),1.dp.toPx());drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
        }.padding(vertical=13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            YText("RECONCILE",8,color=t.muted,letterSpacing=1.4f,lineHeightMultiplier=1.4f)
            label(12)
            YText("→",12,color=t.ink)
        }
        // Journal: a red-pen stamp beside a dashed note line.
        "journal"->Row(base.drawBehind{
            drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))
        }.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
            YText(word("核对","照合"),11,Modifier.rotate(-6f).border(1.dp,t.accent,RoundedCornerShape(3.dp)).padding(horizontal=5.dp,vertical=1.dp),color=t.accent,lineHeightMultiplier=1.4f)
            label(14,t.accent)
        }
        // Objects: a soft tray strip with a colored dot.
        else->Row(base.background(t.soft,RoundedCornerShape(14.dp)).padding(horizontal=14.dp,vertical=13.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).background(t.accent,CircleShape))
            label(12)
            YText("›",15,color=t.muted)
        }
    }
}
