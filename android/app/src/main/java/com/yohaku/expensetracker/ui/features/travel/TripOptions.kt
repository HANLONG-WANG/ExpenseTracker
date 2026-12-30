package com.yohaku.expensetracker.ui.features.travel

import android.icu.text.TimeZoneNames
import android.icu.util.TimeZone
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*
import java.util.Locale

private val popularZones = listOf("Asia/Tokyo", "Asia/Bangkok", "Asia/Singapore", "Asia/Shanghai", "UTC")

// Keep the original zone ID for storage. Its localized city and UTC offset are presentation only.
private class ZoneDisplay(locale: Locale, private val date: LocalDate) {
    private val names = TimeZoneNames.getInstance(locale)

    fun city(id: String): String {
        val canonical = TimeZone.getCanonicalID(id) ?: id
        return names.getExemplarLocationName(canonical) ?: canonical.substringAfterLast('/').replace('_', ' ')
    }

    fun label(id: String): String {
        if (id.isBlank()) return ""
        val offset = date.atStartOfDay(ZoneId.of(id)).offset
        return city(id) + " · UTC" + if (offset == ZoneOffset.UTC) "+00:00" else offset.id
    }
}

@Composable private fun zoneDisplay(date: String?): ZoneDisplay {
    val language = LocalLanguage.current
    return remember(language, date) {
        ZoneDisplay(if (language == "ja") Locale.JAPANESE else Locale.SIMPLIFIED_CHINESE,
            date?.takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: LocalDate.now())
    }
}

@Composable internal fun travelZoneLabel(zone: String, date: String?): String {
    val display = zoneDisplay(date)
    return remember(zone, display) { display.label(zone) }
}

@Composable internal fun ZonePicker(zone: String, date: String? = null, onSelect: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val display = zoneDisplay(date)
    YSelectTrigger(word("当地时区","現地の時間帯"), open, { open = !open }) {
        YText(remember(zone, display) { display.label(zone) }, modifier = Modifier.weight(1f))
    }
    if (!open) return
    YField(word("查找时区","時間帯を検索"), query, { query = it }, placeholder = word("东京 · Asia/Tokyo", "東京 · Asia/Tokyo"))
    val options = remember(display, zone) {
        val ids = ZoneId.getAvailableZoneIds()
        (listOf(zone) + popularZones + ids.sorted()).distinct().filter { it in ids }
    }
    val matches = remember(options, display, query) {
        val term = query.trim()
        options.filter { id ->
            if (term.isEmpty()) id == zone || id in popularZones || ('/' in id && TimeZone.getCanonicalID(id) == id)
            else id.contains(term, true) || display.city(id).contains(term, true)
        }
    }
    var limit by remember(query) { mutableIntStateOf(12) }
    if (matches.isEmpty()) YText(word("没有匹配的时区","該当する時間帯がありません"))
    matches.take(limit).forEach { id ->
        val label = remember(display, id) { display.label(id) }
        YRadioRow(label, id == zone, { onSelect(id); open = false; query = "" }, note = id)
    }
    if (matches.size > limit) YLink(word("更多时区","その他の時間帯"), { limit += 12 })
}

@Composable internal fun TripCoverChoice(selected: String, hasPhoto: Boolean, change: (String) -> Unit) {
    val t = LocalYohaku.current
    val journal = t.id == "journal"
    val shape = if (t.id == "objects") RoundedCornerShape(14.dp) else RectangleShape
    val options = listOf("ART" to word("雪景","雪景色"), "FLIGHT" to word("飞行","空の旅"), "CITY" to word("城市","街並み"))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.selectableGroup()) {
        YText(word("封面","カバー"), t.type.label, color = t.muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { index, (id, title) ->
                val checked = selected == id
                val frame = Modifier.weight(1f).testTag("trip-cover-$id")
                    .rotate(if (journal) (index - 1) * 1.5f else 0f)
                    .clip(shape).background(if (journal) t.surface else if (checked) t.soft else t.bg)
                    .border(if (checked) 2.dp else 1.dp, if (checked) t.accent else t.line, shape)
                    .selectable(checked, role = Role.RadioButton) { change(id) }
                Column(frame.padding(if (journal) 5.dp else 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(tripCoverArt(id)), null,
                        Modifier.fillMaxWidth().aspectRatio(1.5f).clip(shape), contentScale = ContentScale.Crop)
                    YText(if (checked) "✓ $title" else title, t.type.label, Modifier.padding(vertical = 4.dp),
                        color = if (checked) t.accent else t.ink, bold = checked)
                }
            }
        }
        if (hasPhoto) YRadioRow(word("本人照片","自分の写真"), selected == "PHOTO", { change("PHOTO") })
    }
}

@Composable internal fun TravelOptions(
    creating: Boolean, date: String?, zone: String, people: Int, content: @Composable () -> Unit
) {
    if (!creating) { content(); return }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val summary = travelZoneLabel(zone, date) + " · $people 人"
    YDisclosure(word("同行人、封面与旅行偏好","同行者・カバー・旅の設定"), expanded, { expanded = !expanded },
        summary = summary, toggleTag = "trip-options") { content() }
}
