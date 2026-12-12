package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.Clock
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable internal fun RequestAsOfField(
    value: String?, clock: Clock, owner: YDateSelection?, onOwner: (YDateSelection?) -> Unit,
    onChange: (String?) -> Unit
) {
    val saved = value?.let(OffsetDateTime::parse)
    val bookZone = clock.zone
    var zone by remember(bookZone) {
        mutableStateOf<ZoneId>(saved?.takeUnless { bookZone.rules.getOffset(it.toInstant()) == it.offset }?.offset ?: bookZone)
    }
    val defaultTime = remember(clock) { clock.instant().truncatedTo(ChronoUnit.MINUTES) }
    val local = saved?.toLocalDateTime() ?: LocalDateTime.ofInstant(defaultTime, zone)
    val label = word("截至时点", "基準日時")
    var advanced by remember { mutableStateOf(false) }
    val instant = saved?.toInstant() ?: defaultTime
    fun zoneName(id: ZoneId) = if (id == ZoneOffset.UTC) "UTC" else id.id
    val display = if (saved == null) word("未指定", "未指定") + " · " + zoneName(zone)
        else FinancialDisplayFacts.time(instant, zone, LocalLanguage.current)
    fun setTime(date: LocalDateTime, selectedZone: ZoneId) {
        val next = ZonedDateTime.ofLocal(date, selectedZone, saved?.offset).toOffsetDateTime()
        if (next != saved) onChange(next.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
    }
    Column(Modifier.testTag("request-as-of")) {
        YDateFields(listOf(YDateField("asOf", label, local.toString())), owner, onOwner,
            { _, date -> setTime(LocalDateTime.parse(date), zone) }, listOf(display), group = "request-as-of")
        YLink(word("高级时间设置", "時刻の詳細設定"), { advanced = !advanced })
        if (advanced) {
            // The receipt stores the offset at this instant. The book zone keeps its daylight-saving rules.
            val offsets = remember(instant, bookZone, zone) {
                (ZoneId.getAvailableZoneIds().map { ZoneId.of(it).rules.getOffset(instant) } +
                    listOfNotNull(saved?.offset, zone as? ZoneOffset)).distinct().sortedBy { it.totalSeconds }
            }
            val options = listOf(bookZone to (word("账本时区", "帳簿のタイムゾーン") + " · " + zoneName(bookZone))) +
                offsets.filter { it != bookZone }.map { it to ("UTC" + if (it == ZoneOffset.UTC) "+00:00" else it.id) }
            YSelect(word("此时刻使用的时区", "この日時のタイムゾーン"), zone, options, { selected ->
                zone = selected
                if (saved != null) setTime(local, selected)
            }, columns = 2)
            if (saved != null) YLink(word("清除截至时点", "基準日時をクリア"), { onChange(null) })
        }
    }
}
