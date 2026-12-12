package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.ui.components.YText
import com.yohaku.expensetracker.ui.components.signedMoney
import com.yohaku.expensetracker.ui.theme.LocalYohaku
import com.yohaku.expensetracker.ui.theme.word

@Composable internal fun RequestVerification(
    currency: Currency, platform: Long?, comparable: Long?, totalsMatch: Boolean,
    detailsVerified: Boolean, pendingCount: Int
) {
    val totalStatus = when {
        platform == null -> word("无平台合计", "返済先の合計なし")
        comparable == null -> word("暂无法比较", "同じ基準で比較できず")
        totalsMatch -> word("是", "一致")
        else -> word("否", "不一致")
    }
    val difference = if (platform != null && comparable != null && !totalsMatch) {
        val delta = platform - comparable
        val direction = if (delta < 0) word("平台低于本地", "返済先の方が少ない")
            else word("平台高于本地", "返済先の方が多い")
        "$direction  ${signedMoney(currency, delta)}"
    } else null
    val pending = if(!detailsVerified && pendingCount>0)word("还有 $pendingCount 项待核","未照合 $pendingCount 件")else null
    val t = LocalYohaku.current
    @Composable fun criterion(total: Boolean, modifier: Modifier) {
        val label = if (total) word("合计相符", "合計の一致") else word("明细已核", "明細の照合")
        val status = if (total) totalStatus else if (detailsVerified) word("已完成", "完了") else word("未完成", "未完了")
        val note = if (total) difference else pending
        Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            YText("$label：$status", 14, bold = true,balanced=true)
            if (note != null) YText(note, 12, color = t.muted,balanced=true)
        }
    }
    when (t.id) {
        "magazine" -> Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            criterion(true, Modifier.weight(1f))
            Spacer(Modifier.fillMaxHeight().width(1.dp).background(t.line))
            criterion(false, Modifier.weight(1f))
        }
        "journal" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(true, false).forEach { total ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    val checked = if (total) totalsMatch else detailsVerified
                    val stamp=when{
                        checked->"✓"
                        total&&comparable!=null&&platform!=null->"✗"
                        else->"…"
                    }
                    YText(stamp,16,Modifier.background(t.soft,RoundedCornerShape(4.dp)).padding(horizontal=6.dp),color=t.accent,bold=true)
                    criterion(total, Modifier.weight(1f))
                }
            }
        }
        else -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val card = Modifier.weight(1f).background(t.surface, RoundedCornerShape(10.dp)).padding(9.dp)
            criterion(true, card)
            criterion(false, card)
        }
    }
}
