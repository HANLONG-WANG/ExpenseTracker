package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** [upcoming] offers tomorrow and next week as shortcuts instead of yesterday and last week. */
data class YDateField(val id:String,val label:String,val value:String,val upcoming:Boolean=false,val allowed:ClosedRange<LocalDate>?=null)
data class YDateSelection(val group:String,val field:String)

/** Stable group/field identities keep a calendar attached to its field, never its position. */
@Composable fun YDateFields(fields:List<YDateField>,activeOwner:YDateSelection?,onOwner:(YDateSelection?)->Unit,onDate:(String,String)->Unit,displayValues:List<String>?=null,group:String="dates") {
    val selectedField=fields.firstOrNull{activeOwner==YDateSelection(group,it.id)}
    val currentOwner by rememberUpdatedState(activeOwner)
    val choose by rememberLatest(onOwner)
    val pick by rememberLatest(onDate)
    // Reconcile before rendering; a removed field must never open another field's calendar.
    LaunchedEffect(group,fields.map{it.id},activeOwner) {
        if(activeOwner?.group==group&&selectedField==null)choose(null)
    }
    DisposableEffect(group) {
        onDispose { if(currentOwner?.group==group)choose(null) }
    }
    val t=LocalYohaku.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val measurer=rememberTextMeasurer()
    val density=LocalDensity.current
    BoxWithConstraints(Modifier.testTag("date-field-grid").fillMaxWidth()) {
        val textSize=if(t.id=="journal")15 else 13
        val reserved=if(t.id=="objects")48.dp else if(t.id=="journal")37.dp else 35.dp
        val available=with(density){((maxWidth-12.dp*(fields.size-1))/fields.size-reserved).toPx()}
        val stacked=fields.indices.any{i->measurer.measure(displayValues?.get(i)?:fields[i].value.replace("T"," "),TextStyle(fontFamily=t.body,fontSize=textSize.sp),softWrap=false).size.width>available}
        @Composable fun trigger(i:Int,field:YDateField,modifier:Modifier) {
            val owner=YDateSelection(group,field.id)
            DateTrigger(field.label,displayValues?.get(i)?:field.value.replace("T"," "),activeOwner==owner,modifier.testTag("date-field-$i")){
                if(activeOwner!=owner){focus.clearFocus();keyboard?.hide()}
                choose(if(activeOwner==owner)null else owner)
            }
        }
        Column(verticalArrangement=Arrangement.spacedBy(16.dp)) {
            // Stacked fields open their calendar right below themselves; side by side, the highlighted field owns it.
            if(stacked)fields.forEachIndexed{i,field->key(field.id) {
                trigger(i,field,Modifier.fillMaxWidth())
                if(field.id==selectedField?.id)FieldCalendar(field,{id,value->pick(id,value)}){choose(null)}
            }} else {
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){fields.forEachIndexed{i,field->trigger(i,field,Modifier.weight(1f))}}
                selectedField?.let{FieldCalendar(it,{id,value->pick(id,value)}){choose(null)}}
            }
        }
    }
}

@Composable internal fun FieldCalendar(field:YDateField,onDate:(String,String)->Unit,onClose:()->Unit) {
    val owner=field.id
    val raw=field.value
    val selected=LocalDate.parse(raw.substringBefore("T"))
    val hasTime=raw.contains("T")
    val time=raw.substringAfter("T","09:00").take(5)
    // The calendar edits date/hour/minute only. Keep any original seconds and fraction.
    fun commitTime(value:LocalDateTime) {
        val original=LocalDateTime.parse(raw)
        onDate(owner,if(value==original)raw else value.toString())
    }
    fun commit(date:LocalDate) {
        if(hasTime)commitTime(LocalDateTime.of(date,LocalDateTime.parse(raw).toLocalTime()))
        else onDate(owner,date.toString())
    }
    val allowed=field.allowed
    var month by remember(owner,allowed){mutableStateOf(YearMonth.from(if(allowed==null)selected else selected.coerceIn(allowed)))}
    // Keep the whole calendar in view when it opens and whenever another month needs a different number of weeks.
    val requester=remember{BringIntoViewRequester()}
    LaunchedEffect(owner,calendarWeeks(month)){withFrameNanos{};requester.bringIntoView()}
    CalendarSurface(field.label,Modifier.bringIntoViewRequester(requester)) {
        CalendarBody(field.label,month,selected,{month=it},{date->commit(date);onClose()},onClose.takeIf{hasTime},field.upcoming,allowed=allowed,timeFields=if(hasTime){ {
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                YSelect(word("时","時"),time.substringBefore(":"),(0..23).map{it.toString().padStart(2,'0').let{n->n to n}},{v->commitTime(LocalDateTime.parse(raw).withHour(v.toInt()))},Modifier.weight(1f))
                YSelect(word("分","分"),time.substringAfter(":"),(0..59).map{it.toString().padStart(2,'0').let{n->n to n}},{v->commitTime(LocalDateTime.parse(raw).withMinute(v.toInt()))},Modifier.weight(1f))
            }
        } } else null)
    }
}

@Composable private fun DateTrigger(label:String,value:String,open:Boolean,modifier:Modifier,onClick:()->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val size=if(journal)15 else 13
    val line=if(journal)21f else if(objects)19f else 15f
    val state=if(open)word("已展开","展開中") else word("已收起","折りたたみ")
    Column(modifier.semantics{stateDescription=state}.clickable(role=Role.Button,onClick=onClick),verticalArrangement=Arrangement.spacedBy(if(journal)6.dp else if(objects)9.dp else 10.dp)) {
        FieldLabel(label,inkMark=true)
        val shape=RoundedCornerShape(if(objects)13.dp else 0.dp)
        val frame=if(objects)Modifier.background(Color(0xfff7efdf),shape).border(if(open)2.dp else 1.dp,if(open)t.primaryFill else Color(0xffe7d7bc),shape) else Modifier.drawBehind{
            if(open)drawRect(if(journal)Color(0x55dce2d2) else t.soft)
            val stroke=if(open)2.dp.toPx() else 1.dp.toPx()
            drawLine(if(journal)if(open)t.warm else t.accent else if(open)t.accent else t.ink,Offset(0f,this.size.height-stroke/2),Offset(this.size.width,this.size.height-stroke/2),stroke)
        }
        Box(Modifier.fillMaxWidth().then(frame)){
            Row(Modifier.fillMaxWidth().padding(start=if(objects)12.dp else if(journal)2.dp else 0.dp,end=if(objects)36.dp else 35.dp,top=if(objects)14.dp else if(journal)12.dp else 13.dp,bottom=if(objects)14.dp else if(journal)9.dp else 14.dp),verticalAlignment=Alignment.CenterVertically){
                YText(value,size,Modifier.weight(1f),lineHeightMultiplier=line/size,cssLineBox=true)
            }
            Box(Modifier.align(Alignment.TopEnd).offset(x=(-5).dp,y=9.dp).size(28.dp,29.dp).testTag("date-icon-"+label).then(if(objects)Modifier.background(Color(0xffe4cbaa),RoundedCornerShape(8.dp)) else Modifier),contentAlignment=Alignment.Center){
                YIcon("calendar",Modifier.size(17.dp),if(objects)t.muted else t.ink)
            }
            if(objects)Box(Modifier.align(Alignment.BottomEnd).offset(x=(-13).dp,y=(-6).dp).size(13.dp,3.dp).background(Color(0xffe5d4ba),RoundedCornerShape(5.dp)))
        }
    }
}

/**
 * A date typed by hand: 20261023, 1023, 2026-10-23, 10/23. Without a year it means the one closest to [near].
 * Null until the text is a complete, existing date.
 */
internal fun parseTypedDate(text:String,near:LocalDate):LocalDate? {
    val normal=text.trim().map{c->if(c.isDigit())Character.digit(c,10).digitToChar() else ' '}.joinToString("").trim()
    val parts=if(' ' in normal)normal.split(Regex(" +")) else when(normal.length) {
        8->listOf(normal.take(4),normal.substring(4,6),normal.drop(6))
        4->listOf(normal.take(2),normal.drop(2))
        else->return null
    }
    fun date(y:Int,m:Int,d:Int)=runCatching{LocalDate.of(y,m,d)}.getOrNull()
    val numbers=parts.map{it.toIntOrNull()?:return null}
    return when(numbers.size) {
        3->if(parts[0].length==4)date(numbers[0],numbers[1],numbers[2]) else null
        2->(near.year-1..near.year+1).mapNotNull{date(it,numbers[0],numbers[1])}.minByOrNull{kotlin.math.abs(it.toEpochDay()-near.toEpochDay())}
        else->null
    }
}
