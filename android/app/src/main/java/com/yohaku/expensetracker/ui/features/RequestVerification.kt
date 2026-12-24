package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** The verdict in one line: do the totals agree, and have the lines behind them been checked. */
@Composable internal fun RequestVerification(
    currency: Currency, platform: Long?, comparable: Long?, totalsMatch: Boolean,
    detailsVerified: Boolean, pendingCount: Int
) {
    val t = LocalYohaku.current
    fun money(n: Long) = Money(currency, kotlin.math.abs(n)).display()
    val open = platform == null || comparable == null
    val verdict = when {
        platform == null -> word("平台没给合计", "返済先の合計なし")
        comparable == null -> word("还不能比较", "まだ比較できません")
        totalsMatch -> word("一致 ", "一致 ") + money(platform)
        platform > comparable -> word("平台多 ", "返済先が多い ") + money(platform - comparable)
        else -> word("平台少 ", "返済先が少ない ") + money(platform - comparable)
    }
    val details = when {
        detailsVerified -> word("明细已核完", "明細は照合済み")
        pendingCount > 0 -> word("明细还有 $pendingCount 项没核", "明細の未照合 $pendingCount 件")
        else -> word("明细未核完", "明細は照合中")
    }
    val color = if (totalsMatch) t.accent else if (open) t.ink else t.warm
    val texts: @Composable ColumnScope.() -> Unit = {
        YText(verdict, t.type.number, Modifier.testTag("request-verdict"), color = color, number = true)
        YText(details, t.type.label, color = t.muted)
    }
    when (t.id) {
        "journal" -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            YText(if (totalsMatch) "✓" else if (open) "…" else "✗", t.type.section, Modifier.rotate(-6f).background(t.soft, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp), color = color, bold = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp), content = texts)
        }
        "objects" -> Column(Modifier.fillMaxWidth().background(t.soft, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp), content = texts)
        else -> Column(Modifier.fillMaxWidth().drawBehind { drawLine(color, Offset.Zero, Offset(44.dp.toPx(), 0f), 2.dp.toPx()) }.padding(top = 10.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp), content = texts)
    }
}
