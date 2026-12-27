package com.yohaku.expensetracker.ui.components

import com.yohaku.expensetracker.ui.haptics.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.*

/** [label] names the pane for screen readers; on screen the highlighted field already says whose calendar this is. */
@Composable internal fun CalendarSurface(label:String,modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit){
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)18.dp else 0.dp)
    BoxWithConstraints(modifier.testTag("shared-calendar").semantics{paneTitle=label}.fillMaxWidth().padding(bottom=6.dp).then(if(journal)Modifier.rotate(-.5f) else Modifier)){
        Box(Modifier.matchParentSize().offset(x=if(objects)0.dp else 3.dp,y=if(t.id=="magazine")3.dp else 4.dp).background(if(objects)Color(0x25ba9766) else if(journal)Color(0x12927850) else t.soft,shape))
        val edge=Modifier.drawBehind{drawRoundRect(if(objects)Color(0xffe1c69f) else if(journal)Color(0xffb8b298) else t.ink,topLeft=Offset(.5.dp.toPx(),.5.dp.toPx()),size=androidx.compose.ui.geometry.Size(size.width-1.dp.toPx(),size.height-1.dp.toPx()),cornerRadius=androidx.compose.ui.geometry.CornerRadius(if(objects)18.dp.toPx() else 0f),style=Stroke(1.dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null))}
        Column(Modifier.testTag("calendar-frame").fillMaxWidth().background(if(objects)Color(0xfffff8e7) else if(journal)Color(0xfffff8e4) else t.surface,shape).then(edge).padding(start=15.dp,end=15.dp,top=if(objects)21.dp else 15.dp,bottom=13.dp),content=content)
        if(objects){
            Box(Modifier.offset(x=maxWidth*.22f,y=(-6).dp).size(8.dp,14.dp).background(Color(0xffbe9c71),RoundedCornerShape(4.dp)))
            Box(Modifier.align(Alignment.TopEnd).offset(x=-maxWidth*.22f,y=(-6).dp).size(8.dp,14.dp).background(Color(0xffbe9c71),RoundedCornerShape(4.dp)))
        }
    }
}

/** Rows a Monday-first month needs. */
internal fun calendarWeeks(month:YearMonth)=(month.atDay(1).dayOfWeek.value-1+month.lengthOfMonth()+6)/7

/** Month, days and shortcuts. [onDone] exists only when a time is edited too; otherwise picking a day is already the end. */
@Composable internal fun CalendarBody(label:String,month:YearMonth,selected:LocalDate,onMonth:(YearMonth)->Unit,onPick:(LocalDate)->Unit,onDone:(()->Unit)?,upcoming:Boolean=false,allowed:ClosedRange<LocalDate>?=null,timeFields:(@Composable ()->Unit)?=null){
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
        MonthButton("back",word("上一月","前の月"),allowed==null||month>YearMonth.from(allowed.start)){onMonth(month.minusMonths(1))}
        YText("${month.year} / ${month.monthValue}",18,number=true,lineHeightMultiplier=if(t.id=="magazine")21f/18 else 26f/18,cssLineBox=true)
        MonthButton("arrow",word("下一月","次の月"),allowed==null||month<YearMonth.from(allowed.endInclusive)){onMonth(month.plusMonths(1))}
    }
    Spacer(Modifier.height(8.dp))
    val offset=month.atDay(1).dayOfWeek.value-1;val weeks=calendarWeeks(month)
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
            val days=if(LocalLanguage.current=="ja")listOf("月","火","水","木","金","土","日") else listOf("一","二","三","四","五","六","日")
            days.forEach{day->Box(Modifier.weight(1f).heightIn(min=26.dp),contentAlignment=Alignment.Center){YText(day,t.type.label,color=t.muted,lineHeightMultiplier=1.45f,cssLineBox=true)}}
        }
        repeat(weeks){week->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){repeat(7){column->
            val day=week*7+column-offset+1
            val date=if(day in 1..month.lengthOfMonth())month.atDay(day) else null
            CalendarDay(date,date==selected,onPick,Modifier.weight(1f),enabled=allowed==null||date==null||date in allowed)
        }}}
    }
    if(timeFields!=null){Spacer(Modifier.height(13.dp));timeFields()}
    Spacer(Modifier.height(13.dp));CalendarRule(t.line,journal);Spacer(Modifier.height(10.dp))
    val today=LocalDate.now()
    val shortcuts=if(upcoming)listOf(word("今天","今日") to today,word("明天","明日") to today.plusDays(1),word("7 天后","7日後") to today.plusDays(7))
        else listOf(word("今天","今日") to today,word("昨天","昨日") to today.minusDays(1),word("7 天前","7日前") to today.minusDays(7))
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(if(objects)6.dp else 2.dp),verticalArrangement=Arrangement.spacedBy(6.dp),itemVerticalAlignment=Alignment.CenterVertically){
        shortcuts.filter{allowed==null||it.second in allowed}.forEach{(name,date)->FooterButton(name,Modifier.testTag("calendar-quick-${date.toEpochDay()-today.toEpochDay()}")){haptics.perform(Haptic.Select);onPick(date)}}
        TypedDate(label,selected,onMonth,onPick,Modifier.weight(1f).widthIn(min=104.dp),allowed)
        if(onDone!=null)FooterButton(word("完成","完了"),Modifier.testTag("calendar-done"),onDone)
    }
}

/** Direct input beside the shortcuts, for dates many months away. The calendar follows while typing; Done or the check mark takes the date. */
@Composable private fun TypedDate(label:String,selected:LocalDate,onMonth:(YearMonth)->Unit,onPick:(LocalDate)->Unit,modifier:Modifier,allowed:ClosedRange<LocalDate>?) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    var text by remember(label){mutableStateOf("")}
    var rejected by remember(label){mutableStateOf(false)}
    val typed=parseTypedDate(text,selected)
    val parsed=typed?.takeIf{allowed==null||it in allowed}
    val spoken=word("直接输入${label}","${label}を直接入力")
    val example=word("或输入 1023","または 1023")
    fun submit(){val date=parsed;if(date!=null){haptics.perform(Haptic.Select);onPick(date)}else{rejected=true;haptics.perform(Haptic.Error)}}
    val size=if(journal)15 else 13
    // The date read from the text, or the error, appears below the line; keep it above the keyboard.
    val requester=remember{BringIntoViewRequester()}
    LaunchedEffect(typed,rejected){if(typed!=null||rejected){withFrameNanos{};requester.bringIntoView()}}
    Column(modifier.bringIntoViewRequester(requester)) {
        Row(Modifier.fillMaxWidth().then(if(objects)Modifier.background(Color(0xfff7efdf),RoundedCornerShape(9.dp)).border(1.dp,if(rejected)t.warm else Color(0xffe7d7bc),RoundedCornerShape(9.dp)).padding(horizontal=9.dp) else Modifier.drawBehind{
            drawLine(if(rejected)t.warm else if(journal)t.accent else t.ink,Offset(0f,this.size.height-.5.dp.toPx()),Offset(this.size.width,this.size.height-.5.dp.toPx()),1.dp.toPx(),pathEffect=if(journal)paperDash() else null)
        }.padding(horizontal=3.dp)).heightIn(min=34.dp),verticalAlignment=Alignment.CenterVertically) {
            BasicTextField(text,{text=it.take(10);rejected=false;parseTypedDate(text,selected)?.let{date->if(allowed==null||date in allowed)onMonth(YearMonth.from(date))}},Modifier.weight(1f).testTag("calendar-input").semantics{contentDescription=spoken},
                singleLine=true,textStyle=TextStyle(color=t.ink,fontFamily=t.number,fontSize=size.sp),cursorBrush=SolidColor(t.accent),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number,imeAction=ImeAction.Done),keyboardActions=KeyboardActions(onDone={submit()}),
                decorationBox={input->Box(contentAlignment=Alignment.CenterStart){if(text.isEmpty())YText(example,t.type.label,color=t.muted,maxLines=1);input()}})
            if(parsed!=null) {
                val take=word("填入 $parsed","$parsed を入力")
                Box(Modifier.size(28.dp).testTag("calendar-input-take").semantics{contentDescription=take}.clickable(role=Role.Button,onClick={submit()}),contentAlignment=Alignment.Center){YIcon("check",Modifier.size(17.dp),if(journal)t.warm else t.accent,stroke=2.2f)}
            }
        }
        // The year is inferred from two parts, so the full date is shown before it is taken.
        if(parsed!=null)YText(parsed.toString(),t.type.label,Modifier.padding(top=3.dp).testTag("calendar-input-date"),color=t.accent,number=true,lineHeightMultiplier=1.4f)
        else if(typed!=null&&allowed!=null)YText("${allowed.start} – ${allowed.endInclusive}",t.type.label,Modifier.padding(top=3.dp).testTag("calendar-range-error"),color=t.danger)
        else if(rejected)YText(word("没有这一天","日付を確認"),t.type.label,Modifier.padding(top=3.dp).testTag("calendar-input-error"),color=t.warm,lineHeightMultiplier=1.4f)
    }
}

@Composable private fun MonthButton(icon:String,label:String,enabled:Boolean,onClick:()->Unit){
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)9.dp else if(journal)1.dp else 0.dp)
    Box(Modifier.size(34.dp).alpha(if(enabled)1f else .35f).semantics{contentDescription=label}.clickable(enabled=enabled,role=Role.Button,onClick={haptics.perform(Haptic.Step);onClick()}).then(if(journal)Modifier.rotate(-3f) else Modifier).then(if(objects)Modifier.drawBehind{drawRoundRect(Color(0x1bc6ab80),topLeft=Offset(0f,2.dp.toPx()),size=size,cornerRadius=androidx.compose.ui.geometry.CornerRadius(9.dp.toPx()))} else Modifier).background(if(objects)Color(0xffecd9bb) else if(journal)Color(0xffe8eadc) else Color.Transparent,shape).then(if(journal)Modifier.drawBehind{drawRect(t.line,topLeft=Offset(.5.dp.toPx(),.5.dp.toPx()),size=androidx.compose.ui.geometry.Size(size.width-1.dp.toPx(),size.height-1.dp.toPx()),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))} else Modifier),contentAlignment=Alignment.Center){YIcon(icon,Modifier.size(16.dp),if(objects)Color(0xff8f683f) else t.ink)}
}

private val inkCircle=GenericShape{size,_->
    val w=size.width;val h=size.height;val k=.5522848f
    moveTo(w*.4f,0f);lineTo(w*.52f,0f);cubicTo(w*.52f+w*.48f*k,0f,w,h*.48f*(1-k),w,h*.48f)
    lineTo(w,h*.65f);cubicTo(w,h*.65f+h*.35f*k,w-w*.35f*(1-k),h,w*.65f,h)
    lineTo(w*.5f,h);cubicTo(w*.5f*(1-k),h,0f,h-h*.5f*(1-k),0f,h*.5f)
    lineTo(0f,h*.4f);cubicTo(0f,h*.4f*(1-k),w*.4f*(1-k),0f,w*.4f,0f);close()
}
@Composable private fun CalendarDay(date:LocalDate?,chosen:Boolean,onPick:(LocalDate)->Unit,modifier:Modifier,enabled:Boolean){
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=if(journal&&chosen)inkCircle else RoundedCornerShape(if(objects)8.dp else 0.dp)
    val frame=if(date==null)Modifier else if(objects)Modifier.drawBehind{drawRoundRect(if(chosen)Color(0x35906344) else Color(0x18c6ab80),topLeft=Offset(0f,if(chosen)2.dp.toPx() else 1.dp.toPx()),size=size,cornerRadius=androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))}.background(if(chosen)t.primaryFill else Color(0xfff0e5d0),shape) else if(journal){if(chosen)Modifier.border(1.dp,t.warm,shape) else Modifier} else Modifier.background(if(chosen)t.soft else Color.Transparent).drawBehind{val width=if(chosen)2.dp.toPx() else 1.dp.toPx();drawLine(if(chosen)t.ink else t.line,Offset(0f,size.height-width/2),Offset(size.width,size.height-width/2),width)}
    Box(modifier.heightIn(min=32.dp).alpha(if(enabled)1f else .35f).then(if(journal&&chosen)Modifier.rotate(-8f) else Modifier).then(frame).then(if(date!=null)Modifier.semantics{contentDescription=date.toString()}.selectable(chosen,enabled=enabled,role=Role.Button,onClick={haptics.perform(Haptic.Select);onPick(date)}) else Modifier),contentAlignment=Alignment.Center){
        if(date!=null)YText(date.dayOfMonth.toString(),if(journal)16 else if(objects)13 else 12,number=true,color=if(chosen)if(objects)Color(0xfffff8e7) else if(journal)t.warm else t.accent else t.ink,lineHeightMultiplier=if(journal)23f/16 else if(objects)19f/13 else 14f/12,cssLineBox=true)
    }
}
@Composable private fun FooterButton(text:String,modifier:Modifier=Modifier,onClick:()->Unit){
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    Box(modifier.clickable(role=Role.Button,onClick=onClick).then(if(objects)Modifier.background(Color(0xffede0c7),RoundedCornerShape(9.dp)) else Modifier).padding(horizontal=if(objects)12.dp else 8.dp,vertical=if(objects)8.dp else 6.dp)){
        YText(text,if(journal)14 else 12,lineHeightMultiplier=if(journal)20f/14 else 17f/12,cssLineBox=true)
    }
}
@Composable private fun CalendarRule(color:Color,dashed:Boolean){
    Canvas(Modifier.fillMaxWidth().height(1.dp)){drawLine(color,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),1.dp.toPx(),pathEffect=if(dashed)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null)}
}
