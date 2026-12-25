package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.finance.AccrualWindow
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDate

internal typealias ScheduleDates=List<Pair<String,AccrualWindow>>

/** One period of an editable schedule. [typed] names the dates ("date", "start", "end") someone set by hand. */
internal interface DatedPeriod {
    val date:String
    val start:String
    val end:String
    val typed:Set<String>
}

/** Periods to work out: rows past the count, or left while it is empty, wait behind the form and must not age there. */
internal fun schedulePeriods(count:Int?,rows:Int):Int=maxOf(count?:0,rows)

/** Works the schedule out again. Rows keep their period number with every typed amount and hand-set date;
 * all other dates follow the form. [release] gives a hand-set date of period i back to the form. */
internal fun <T:DatedPeriod> mergeSchedule(rows:List<T>,dates:ScheduleDates,release:(Int,String)->Boolean={_,_->false},row:(T?,String,AccrualWindow,Set<String>)->T):List<T> =
    dates.mapIndexed{i,(date,window)->
        val old=rows.getOrNull(i)
        val typed=old?.typed.orEmpty().filterNotTo(mutableSetOf()){release(i,it)}
        fun pick(field:String,own:String?,auto:String)=if(field in typed)own!! else auto
        row(old,pick("date",old?.date,date),AccrualWindow(pick("start",old?.start,window.start),pick("end",old?.end,window.end)),typed)
    }

/** The dates of a saved period that the form would not arrive at by itself were set by hand. */
internal fun handSetDates(date:String,window:AccrualWindow?,auto:Pair<String,AccrualWindow>):Set<String> =
    setOfNotNull("date".takeIf{date!=auto.first},"start".takeIf{window!=null&&window.start!=auto.second.start},"end".takeIf{window!=null&&window.end!=auto.second.end})

internal fun String.minorOrNull(currency:Currency):Long? = takeIf{it.isNotBlank()}?.let{text->runCatching{Money.parse(text,currency).minor}.getOrNull()}
internal fun String.periodCount():Int? = toIntOrNull()?.takeIf{it in 1..1200}

/** Finds the field a missing-value hint points at. */
@Stable internal class FormTargets {
    private val requesters=mutableMapOf<String,BringIntoViewRequester>()
    private fun of(id:String)=requesters.getOrPut(id){BringIntoViewRequester()}
    fun at(id:String)=Modifier.bringIntoViewRequester(of(id))
    suspend fun show(id:String)=of(id).bringIntoView()
}
internal data class FormGap(val target:String,val label:String)

/** Says what a disabled primary action still waits for; a tap goes to the first missing field.
 * [open] unfolds the section that field sits in, when it has one. */
@Composable internal fun FormGapHint(gaps:List<FormGap>,targets:FormTargets,open:(String)->Unit={}) {
    if(gaps.isEmpty())return
    val scope=rememberCoroutineScope()
    val names=gaps.map{it.label}.distinct()
    val listed=names.take(3).joinToString("、")+if(names.size>3)word(" 等"," など")else ""
    val t=LocalYohaku.current
    Box(Modifier.testTag("form-gaps").clickable(role=Role.Button){
        val target=gaps.first().target
        open(target)
        scope.launch{withFrameNanos{};withFrameNanos{};targets.show(target)}
    }.padding(vertical=4.dp)) {
        WholeWords(word("还差：","未入力：")+listed){shown,quiet,onLayout->YText(shown,t.type.body,quiet,color=t.warm,onTextLayout=onLayout)}
    }
}

/** An amount that may be unknown, known, or known to be nothing. */
@Composable internal fun FeeField(label:String,value:String,onChange:(String)->Unit,modifier:Modifier=Modifier,info:String?=null) {
    YField(label,value,onChange,modifier,numeric=true,placeholder=word("未知","不明"),info=info,
        labelAccessory={YLink(word("没有","なし"),{onChange("0")},Modifier.testTag("fee-none-$label"))})
}

/** A generated name stays out of the way until someone wants to change it. */
@Composable internal fun PlanNameField(name:String,onName:(String)->Unit,tag:String,fallback:String="",label:String=word("计划名称","プラン名")) {
    val t=LocalYohaku.current
    var editing by rememberSaveable{mutableStateOf(false)}
    val shown=name.ifBlank{fallback}
    if(editing||shown.isBlank())YField(label,name,{editing=true;onName(it)},Modifier.testTag(tag),placeholder=fallback.ifBlank{null})
    else Row(Modifier.fillMaxWidth().testTag("$tag-edit").clickable(role=Role.Button){editing=true},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(shown,t.type.section,Modifier.weight(1f,fill=false))
        YIcon("edit",Modifier.size(17.dp),t.accent)
    }
}

/** "12 期 · 每月 27 日 · 1/27 → 12/27" */
@Composable internal fun scheduleLabel(dates:List<String>):String {
    if(dates.isEmpty())return ""
    val days=dates.map{LocalDate.parse(it)}
    val count=word("${dates.size} 期","${dates.size} 回")
    if(dates.size==1)return count+" · "+dates.single()
    val day=days.map{it.dayOfMonth}.distinct().singleOrNull()
    val span=if(days.first().year==days.last().year)md(dates.first())+" → "+md(dates.last())else dates.first()+" → "+dates.last()
    return listOfNotNull(count,day?.let{word("每月 $it 日","毎月 $it 日")},span).joinToString(" · ")
}

/** One line for a generated schedule; opened only to change single dates. */
@Composable internal fun ScheduleDisclosure(dates:List<String>,tag:String,generateTag:String,onRegenerate:()->Unit,problem:String?=null,content:@Composable ColumnScope.()->Unit) {
    if(problem!=null)YText(problem,LocalYohaku.current.type.body,Modifier.testTag("$tag-problem"),color=LocalYohaku.current.warm)
    if(dates.isEmpty())return
    var open by rememberSaveable{mutableStateOf(false)}
    YDisclosure(word("付款日程","支払日程"),open,{open=!open},summary=scheduleLabel(dates),toggleTag=tag) {
        YLink(word("重新按月排期","月ごとに並べ直す"),onRegenerate,Modifier.testTag(generateTag))
        content()
    }
}

/** One period of a typed schedule: date and amount in line, everything else behind the date. */
@Composable internal fun PeriodAmountRow(number:Int,date:String,total:String,onTotal:(String)->Unit,tag:String,totalTag:String,open:Boolean,onToggle:()->Unit,note:String="",details:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val surface=when(t.id) {
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))}.padding(vertical=6.dp)
        "objects"->Modifier.background(t.surface,RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=8.dp)
        else->Modifier.drawBehind{drawLine(if(open)t.ink else t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=6.dp)
    }
    val period=word("第${number}期","第${number}回")
    val state=if(open)word("已展开","展開中")else word("已收起","折りたたみ")
    Column(Modifier.fillMaxWidth().testTag(tag).then(surface),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).heightIn(min=48.dp).testTag("$tag-toggle").semantics{stateDescription=state}.clickable(role=Role.Button,onClick=onToggle),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) {
                    YText(period,t.type.label,color=t.muted)
                    YText(date,t.type.body,number=true)
                }
                OpenMark(open)
            }
            Column(Modifier.weight(1f)) {
                YField(period+word("金额","の金額"),total,onTotal,Modifier.testTag(totalTag),numeric=true,labelHidden=true,placeholder=word("金额","金額"))
                if(note.isNotEmpty())YText(note,t.type.label,color=t.muted)
            }
        }
        if(open)details()
    }
}

/** Whether the listed periods are all there is; the answer decides if totals can be trusted. */
@Composable internal fun ScheduleEnd(complete:Boolean?,onComplete:(Boolean)->Unit,tag:String) {
    YSegments(listOf(true to word("后面没有了","以降はなし"),false to word("后面还有","以降もあり")),complete,{it?.let(onComplete)},Modifier.testTag(tag),tag)
}
