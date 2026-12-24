package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
    val label = word("算到什么时候", "いつ時点の残高か")
    var choosingZone by remember { mutableStateOf(false) }
    var allZones by remember { mutableStateOf(false) }
    val instant = saved?.toInstant() ?: defaultTime
    @Composable fun zoneText(id: ZoneId) = if (id == ZoneOffset.UTC) "UTC" else if (id is ZoneOffset) "UTC" + id.id else zoneLabel(id.id)
    val display = if (saved == null) word("未填写", "未入力")
        else FinancialDisplayFacts.time(instant, zone, LocalLanguage.current)
    fun setTime(date: LocalDateTime, selectedZone: ZoneId) {
        val next = ZonedDateTime.ofLocal(date, selectedZone, saved?.offset).toOffsetDateTime()
        if (next != saved) onChange(next.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
    }
    Column(Modifier.testTag("request-as-of")) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                YDateFields(listOf(YDateField("asOf", label, local.toString())), owner, onOwner,
                    { _, date -> setTime(LocalDateTime.parse(date), zone) }, listOf(display), group = "request-as-of")
            }
            if (saved != null) YIconButton("close", word("清除时点", "日時をクリア"), { onChange(null) }, Modifier.testTag("request-as-of-clear"))
        }
        if (!choosingZone) YLink(zoneText(zone), { choosingZone = true }, Modifier.testTag("request-as-of-zone"))
        else {
            val common = listOf(bookZone, ZoneId.of("Asia/Shanghai"), ZoneId.of("Asia/Tokyo"), ZoneOffset.UTC, zone).distinctBy { it.rules.getOffset(instant) }
            // The receipt stores the offset at this instant. The book zone keeps its daylight-saving rules.
            val offsets = remember(instant, allZones) {
                if (!allZones) emptyList() else ZoneId.getAvailableZoneIds().map { ZoneId.of(it).rules.getOffset(instant) }.distinct()
                    .filter { offset -> common.none { it.rules.getOffset(instant) == offset } }.sortedBy { it.totalSeconds }
            }
            val options = common.map { (it as ZoneId?) to zoneText(it) } + offsets.map { (it as ZoneId?) to ("UTC" + it.id) } +
                if (allZones) emptyList() else listOf(null to word("其他…", "その他…"))
            YSelect(word("时区", "タイムゾーン"), zone, options, { selected ->
                if (selected == null) allZones = true
                else {
                    zone = selected
                    if (saved != null) setTime(local, selected)
                }
            }, columns = 2)
        }
    }
}
