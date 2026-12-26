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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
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

/** Open the form and its disclosures before requesting the field from the new layout. */
@Composable internal fun FormTargets.returnToField(open:(String)->Unit):(String)->Unit {
    val scope=rememberCoroutineScope()
    return {target->
        open(target)
        scope.launch{withFrameNanos{};withFrameNanos{};show(target)}
    }
}

/** Something left to fill in; a [problem] is filled in already but does not add up, and says so in full. */
internal data class FormGap(val target:String,val label:String,val problem:Boolean=false)

/** Says what a disabled primary action still waits for; a tap goes to the first of those fields.
 * [open] unfolds the section that field sits in, when it has one. */
@Composable internal fun FormGapHint(gaps:List<FormGap>,targets:FormTargets,open:(String)->Unit={}) {
    if(gaps.isEmpty())return
    val show=targets.returnToField(open)
    val names=gaps.filterNot{it.problem}.map{it.label}.distinct()
    val listed=(names.take(3).joinToString("、")+if(names.size>3)word(" 等"," など")else "").takeIf{names.isNotEmpty()}?.let{word("还差：","未入力：")+it}
    val shownText=(listOfNotNull(listed)+gaps.filter{it.problem}.map{it.label}.distinct().take(2)).joinToString(" · ")
    val t=LocalYohaku.current
    Box(Modifier.testTag("form-gaps").clickable(role=Role.Button){
        show(gaps.first().target)
    }.padding(vertical=4.dp)) {
        WholeWords(shownText){shown,quiet,onLayout->YText(shown,t.type.body,quiet,color=t.warm,onTextLayout=onLayout)}
    }
}

/** One period as a platform states it: its amount, and as much of the breakdown as is known. */
internal interface StatedPeriod {
    val date:String
    val total:String
    val principal:String
    val fee:String
    val calendarId:String
}

/** What a period's amount consists of, typed or settled by the other amounts; null is really unknown. */
internal data class PeriodSplit(val principal:Long?,val fee:Long?)

/** The breakdown of every period. What was typed stands. Principal and interest make up the amount, so either one settles the other. */
internal fun List<StatedPeriod>.splits(currency:Currency,planned:Long?=null,complete:Boolean?=null):List<PeriodSplit> =
    zip(principals(currency,planned,complete)){p,principal->PeriodSplit(principal,if(p.fee.isNotBlank())p.fee.minorOrNull(currency)
        else principal?.let{p.total.minorOrNull(currency)?.minus(it)}?.takeIf{it>=0})}

/** When nothing follows these periods, [planned] settles more principals: amounts that add up to it are all principal,
 * and one open period takes what the others leave. */
private fun List<StatedPeriod>.principals(currency:Currency,planned:Long?,complete:Boolean?):List<Long?> {
    val totals=map{it.total.minorOrNull(currency)}
    val known=mapIndexed{i,p->if(p.principal.isNotBlank())p.principal.minorOrNull(currency)
        else p.fee.minorOrNull(currency)?.let{fee->totals[i]?.minus(fee)}?.takeIf{it>=0}}
    if(complete!=true||planned==null||totals.any{it==null})return known
    val open=indices.filter{known[it]==null&&this[it].principal.isBlank()&&this[it].fee.isBlank()}
    if(totals.sumOf{it!!}==planned)return known.mapIndexed{i,n->if(i in open)totals[i]else n}
    val last=open.singleOrNull()?.takeIf{known.count{n->n==null}==1}?:return known
    val rest=planned-known.sumOf{it?:0}
    return known.mapIndexed{i,n->if(i==last)rest.takeIf{it in 0..totals[i]!!}else n}
}

/** How far the periods' principal is from what they divide; null when nothing is wrong yet. */
internal fun principalDifference(principals:List<Long?>,planned:Long?,complete:Boolean?):Long? =
    planned?.let{principals.sumOf{n->n?:0}-it}?.takeIf{it>0||it<0&&complete==true&&principals.all{n->n!=null}}

@Composable internal fun principalGap(target:String,difference:Long,planned:Long,complete:Boolean?,currency:Currency):FormGap {
    val off=Money(currency,kotlin.math.abs(difference)).display();val right=Money(currency,planned).display()
    return FormGap(target,if(difference<0)word("本金合计还差 $off（应为 $right）","元金の合計が $off 不足（正しくは $right）")
        else if(complete==true)word("本金合计多出 $off（应为 $right）","元金の合計が $off 超過（正しくは $right）")
        else word("本金合计多出 $off（最多 $right）","元金の合計が $off 超過（上限 $right）"),problem=true)
}

/** How far a period's typed breakdown is from its amount; null while it can still be right. */
internal fun splitDifference(total:Long?,split:PeriodSplit):Long? =
    total?.let{(split.principal?:0)+(split.fee?:0)-it}?.takeIf{it>0||it<0&&split.principal!=null&&split.fee!=null}

/** The period a gap sits in, for opening it before going to the field. */
internal fun String.gapPeriod():String? = if(startsWith("principal-")||startsWith("fee-")||startsWith("date-"))substringAfter("-")else null

/** Everything that keeps typed periods from being recorded. Amounts are at "total-<calendarId>", breakdowns at "principal-<calendarId>" and
 * "fee-<calendarId>" inside their period. A period on its own goes without its number. */
@Composable internal fun periodGaps(periods:List<StatedPeriod>,splits:List<PeriodSplit>,planned:Long?,complete:Boolean?,currency:Currency):List<FormGap> {
    val gaps=mutableListOf<FormGap>()
    val totals=periods.map{it.total.minorOrNull(currency)}
    if(periods.isEmpty())return gaps
    val single=periods.size==1
    val names=periods.indices.map{if(single)""else word("第${it+1}期","第${it+1}回の")}
    val unpriced=periods.indices.filter{totals[it]==null}
    if(!single&&unpriced.size==periods.size)gaps+=FormGap("total-${periods.first().calendarId}",word("每期金额","各回の金額"))
    else unpriced.forEach{gaps+=FormGap("total-${periods[it].calendarId}",if(single)word("本期金额","今回の金額")else names[it]+word("金额","金額"))}
    periods.zipWithNext().firstOrNull{(a,b)->a.date>=b.date}?.second?.let{
        gaps+=FormGap("date-${it.calendarId}",word("付款日要按先后排列","支払日を日付順にしてください"),problem=true)
    }
    // Only a plan with nothing after it has to account for all the principal.
    val unsplit=periods.indices.filter{splits[it].principal==null&&(complete==true||periods[it].principal.isNotBlank())}
    if(!single&&unsplit.size==periods.size)gaps+=FormGap("principal-${periods.first().calendarId}",word("每期本金","各回の元金"))
    else unsplit.forEach{gaps+=FormGap("principal-${periods[it].calendarId}",names[it]+word("本金","元金"))}
    periods.forEachIndexed{i,p->
        val split=splits[i]
        if(p.fee.isNotBlank()&&split.fee==null)gaps+=FormGap("fee-${p.calendarId}",names[i]+word("息费","利息・手数料"))
        else splitDifference(totals[i],split)?.let{off->
            val amount=Money(currency,kotlin.math.abs(off)).display()
            val part=if(split.fee==null)word("本金","元金")else if(split.principal==null)word("息费","利息・手数料")else word("本金加息费","元金と利息・手数料の合計")
            val inPrincipal=(split.principal?:0)>totals[i]!!
            gaps+=FormGap((if(inPrincipal)"principal-"else"fee-")+p.calendarId,names[i]+part+if(off>0)word("多出 $amount","が $amount 超過")else word("还差 $amount","が $amount 不足"),problem=true)
        }
    }
    principalDifference(splits.map{it.principal},planned,complete)?.let{gaps+=principalGap("principal-${periods.last().calendarId}",it,planned!!,complete,currency)}
    return gaps
}

/** An empty breakdown field shows the amount that will be used, or that it may stay unknown. */
@Composable internal fun splitPlaceholder(minor:Long?,currency:Currency,required:Boolean=false):String? =
    minor?.let{word("自动 ","自動 ")+Money(currency,it).display()}?:if(required)null else word("未知","不明")

/** An amount that may be unknown, known, or known to be nothing. */
@Composable internal fun FeeField(label:String,value:String,onChange:(String)->Unit,modifier:Modifier=Modifier,info:String?=null,placeholder:String?=word("未知","不明")) {
    YField(label,value,onChange,modifier,numeric=true,placeholder=placeholder,info=info,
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
@Composable internal fun ScheduleDisclosure(dates:List<String>,tag:String,generateTag:String,onRegenerate:()->Unit,problem:String?=null,expanded:MutableState<Boolean> = rememberSaveable{mutableStateOf(false)},content:@Composable ColumnScope.()->Unit) {
    if(problem!=null)YText(problem,LocalYohaku.current.type.body,Modifier.testTag("$tag-problem"),color=LocalYohaku.current.warm)
    if(dates.isEmpty())return
    YDisclosure(word("付款日程","支払日程"),expanded.value,{expanded.value=!expanded.value},summary=scheduleLabel(dates),toggleTag=tag) {
        YLink(word("重新按月排期","月ごとに並べ直す"),onRegenerate,Modifier.testTag(generateTag))
        content()
    }
}

/** One period of a typed schedule: date and amount in line, everything else behind the date. */
@Composable internal fun PeriodAmountRow(
    number:Int,row:StatedPeriod,onTotal:(String)->Unit,tag:String,totalTag:String,open:Boolean,onToggle:()->Unit,
    targets:FormTargets,calendar:YDateSelection?,onCalendar:(YDateSelection?)->Unit,onDate:(String)->Unit,
    note:String="",selectOnCreation:Boolean=false,details:@Composable ColumnScope.()->Unit
) {
    val t=LocalYohaku.current
    val surface=when(t.id) {
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))}.padding(vertical=6.dp)
        "objects"->Modifier.background(t.surface,RoundedCornerShape(12.dp)).padding(horizontal=12.dp,vertical=8.dp)
        else->Modifier.drawBehind{drawLine(if(open)t.ink else t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=6.dp)
    }
    val period=word("第${number}期","第${number}回")
    val state=if(open)word("已展开","展開中")else word("已收起","折りたたみ")
    val owner=YDateSelection("period-${row.calendarId}","date")
    val field=YDateField("date",word("付款日","支払日"),row.date,upcoming=true)
    val editing=owner==calendar
    Column(Modifier.fillMaxWidth().testTag(tag).then(surface),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().heightIn(min=if(open)36.dp else 48.dp).testTag("$tag-toggle")
                    .semantics{stateDescription=state}.clickable(role=Role.Button,onClick=onToggle),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        YText(period,t.type.label,color=t.muted)
                        if(!open)YText(row.date,t.type.body,number=true)
                    }
                    OpenMark(open)
                }
                if(open) {
                    val focus=LocalFocusManager.current
                    val keyboard=LocalSoftwareKeyboardController.current
                    val calendarState=if(editing)word("已展开","展開中")else word("已收起","折りたたみ")
                    Row(targets.at("date-${row.calendarId}").testTag("date-field-0").fillMaxWidth().heightIn(min=44.dp)
                        .semantics{contentDescription=field.label;stateDescription=calendarState}
                        .clickable(role=Role.Button){focus.clearFocus();keyboard?.hide();onCalendar(if(editing)null else owner)},
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        YText(row.date,t.type.body,Modifier.weight(1f),number=true,color=t.accent)
                        YIcon(if(t.id=="objects")"calendar" else "life",Modifier.size(17.dp),t.accent)
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                val focus=if(selectOnCreation)remember{FocusRequester()}else null
                if(focus!=null)LaunchedEffect(focus){focus.requestFocus()}
                YField(period+word("金额","の金額"),row.total,onTotal,targets.at("total-${row.calendarId}").testTag(totalTag).then(if(focus!=null)Modifier.focusRequester(focus)else Modifier),
                    numeric=true,labelHidden=true,placeholder=word("金额","金額"),selectOnCreation=selectOnCreation)
            }
        }
        if(note.isNotEmpty())YText(note,t.type.label,Modifier.align(Alignment.End),color=t.muted)
        if(open) {
            val current by rememberUpdatedState(calendar)
            DisposableEffect(owner){onDispose{if(current==owner)onCalendar(null)}}
            if(editing)FieldCalendar(field,{_,v->onDate(v)}){onCalendar(null)}
            details()
        }
    }
}

/** Whether the listed periods are all there is; the answer decides if totals can be trusted. */
@Composable internal fun ScheduleEnd(complete:Boolean?,onComplete:(Boolean)->Unit,tag:String) {
    YSegments(listOf(true to word("后面没有了","以降はなし"),false to word("后面还有","以降もあり")),complete,{it?.let(onComplete)},Modifier.testTag(tag),tag)
}
