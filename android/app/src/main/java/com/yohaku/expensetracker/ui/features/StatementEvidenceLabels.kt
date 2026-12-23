package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.files.StatementFile
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import androidx.compose.ui.text.style.TextOverflow

internal fun rangeText(from:String,to:String)=if(from==to)from else "$from — $to"

@Composable internal fun statementDeclarationLabel(status:StatementDeclarationStatus,includeDates:Boolean=true):String {
    val dates=if(includeDates)periodTitle(LocalDate.parse(status.row.from),LocalDate.parse(status.row.to))+" · " else ""
    return dates+status.mode.label()+if(status.valid)"" else word(" · 已失效，需重新核对"," · 内容変更のため再照合が必要")
}

@Composable internal fun StatementDeclarationMode.label()=when(this){
    StatementDeclarationMode.MANUAL->word("对照官方明细手工确认","公式明細と手動で照合")
    StatementDeclarationMode.ALL_LISTED->word("与导入的官方明细核对","取り込んだ公式明細と照合")
    StatementDeclarationMode.NO_ACTIVITY->word("确认无交易","取引なしを確認")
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
