package com.yohaku.expensetracker.ui.features.command

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** A section of the plan pages: a ruled masthead, a taped note, a wooden tag. */
@Composable internal fun CommandSection(title:String,tag:String,modifier:Modifier=Modifier,warning:Boolean=false,info:String?=null,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val heading:@Composable (Int)->Unit={size->Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        YText(title,size,Modifier.weight(1f,fill=false),color=if(warning)t.warm else t.ink,bold=t.id!="magazine")
        info?.let{YInfo(title,it)}
    }}
    when(t.id) {
        "magazine"->Column(modifier.fillMaxWidth().testTag(tag).drawBehind{drawLine(if(warning)t.warm else t.ink,Offset.Zero,Offset(size.width,0f),(if(warning)3.dp else 1.dp).toPx())}.padding(top=12.dp,bottom=6.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){heading(20);content()}
        "journal"->Column(modifier.fillMaxWidth().testTag(tag).drawBehind{
            if(warning)drawLine(t.warm.copy(alpha=.6f),Offset(2.dp.toPx(),0f),Offset(2.dp.toPx(),size.height),2.dp.toPx())
        }.padding(start=if(warning)14.dp else 0.dp,top=6.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){heading(20);content()}
        else->Column(modifier.fillMaxWidth().testTag(tag).background(if(warning)Color(0xfffbeedd)else t.surface,RoundedCornerShape(20.dp)).border(1.dp,if(warning)Color(0xffe7bd92)else t.line,RoundedCornerShape(20.dp)).padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)){heading(17);content()}
    }
}

/** One step on one line; its details open below. The number is set large in magazine, pinned in journal and on a tag in objects. */
@Composable internal fun CommandStepCard(number:Int,title:String,note:String,tag:String,open:Boolean,onToggle:()->Unit,draft:Boolean,warnings:Int,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val state=if(open)word("已展开","展開中")else word("已收起","折りたたみ")
    val warned=word("$warnings 处要注意","要注意 $warnings 件")
    val head:@Composable ()->Unit={
        Row(Modifier.fillMaxWidth().testTag("$tag-toggle").semantics{stateDescription=state}.clickable(role=Role.Button,onClick=onToggle).heightIn(min=52.dp).padding(vertical=9.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            when(t.id) {
                "magazine"->YText(number.toString().padStart(2,'0'),26,number=true,color=t.accent)
                "journal"->YText("#$number",17,Modifier.rotate(-4f),number=true,color=t.warm)
                else->Box(Modifier.background(t.accent.copy(alpha=.14f),RoundedCornerShape(9.dp)).padding(horizontal=9.dp,vertical=4.dp)){YText(number.toString(),13,number=true,color=t.accent)}
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                WholeWords(title){shown,quiet,onLayout->YText(shown,if(t.id=="journal")16 else 15,quiet,lineHeightMultiplier=1.4f,onTextLayout=onLayout)}
                if(note.isNotEmpty())YText(note,12,color=t.muted,lineHeightMultiplier=1.4f)
                if(warnings>0)YText(warned,12,color=t.warm,lineHeightMultiplier=1.4f)
            }
            if(draft)YStatusTag(word("草稿","下書き"))
            OpenMark(open)
        }
    }
    val body:@Composable (Modifier)->Unit={modifier->if(open)Column(modifier.fillMaxWidth().padding(bottom=14.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)}
    when(t.id) {
        "magazine"->Column(Modifier.fillMaxWidth().testTag(tag).drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}){head();body(Modifier)}
        "journal"->Column(Modifier.fillMaxWidth().testTag(tag).background(t.surface).drawBehind{
            drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())
            if(open)drawLine(t.warm.copy(alpha=.4f),Offset(6.dp.toPx(),52.dp.toPx()),Offset(6.dp.toPx(),size.height-10.dp.toPx()),1.dp.toPx())
        }.padding(horizontal=14.dp)){head();body(Modifier.padding(start=6.dp))}
        else->Column(Modifier.fillMaxWidth().testTag(tag).background(t.surface,RoundedCornerShape(16.dp)).border(1.dp,Color(0xffebdcc1),RoundedCornerShape(16.dp)).padding(horizontal=13.dp)){head();body(Modifier)}
    }
}

/** Old text stays readable under the pencil line that crosses it out. */
@Composable private fun StruckText(text:String,size:Int,modifier:Modifier=Modifier,number:Boolean=false) {
    val t=LocalYohaku.current
    var layout by remember(text){mutableStateOf<TextLayoutResult?>(null)}
    val stroke=if(t.id=="journal")t.warm else t.muted
    YText(text,size,modifier.drawBehind{
        layout?.let{lines->repeat(lines.lineCount){i->
            val y=(lines.getLineTop(i)+lines.getLineBottom(i))/2
            drawLine(stroke.copy(alpha=.7f),Offset(lines.getLineLeft(i),y+if(t.id=="journal")1.5.dp.toPx()else 0f),Offset(lines.getLineRight(i),y),1.dp.toPx())
        }}
    },color=t.muted,number=number,lineHeightMultiplier=1.4f,onTextLayout={layout=it})
}

/** One value a plan touches. A null [before] had nothing there; a null [after] leaves nothing. */
internal data class CommandDelta(val label:String,val before:String?,val after:String?)
internal enum class CommandMark {ADDED,REMOVED,CHANGED}

/** The object as heading, then only the values that move: a printed comparison, a pencil correction, two trays. */
@Composable internal fun CommandChange(title:String,deltas:List<CommandDelta>,mark:CommandMark=CommandMark.CHANGED,number:Boolean=false,notes:(@Composable ColumnScope.()->Unit)?=null) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().then(if(t.id=="magazine")Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(0f,size.height),2.dp.toPx())}.padding(start=11.dp)else Modifier),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            when(mark) {
                CommandMark.ADDED->YText(word("＋ 新增","＋ 追加"),12,color=t.accent,bold=true)
                CommandMark.REMOVED->YText(word("－ 移除","－ 削除"),12,color=t.danger,bold=true)
                CommandMark.CHANGED->{}
            }
            YText(title,13,Modifier.weight(1f),color=if(deltas.isEmpty())t.ink else t.muted,lineHeightMultiplier=1.45f)
        }
        deltas.forEach{delta->
            val old=delta.before;val new=delta.after
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                if(delta.label.isNotEmpty())YText(delta.label,11,color=t.muted)
                if(t.id=="objects"&&old!=null&&new!=null)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xffefe2ca),RoundedCornerShape(10.dp)).padding(horizontal=10.dp,vertical=7.dp)){StruckText(old,13,number=number)}
                    YText("→",12,Modifier.clearAndSetSemantics{},color=t.muted)
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xfffffaf0),RoundedCornerShape(10.dp)).border(1.dp,Color(0xffe3d0b0),RoundedCornerShape(10.dp)).padding(horizontal=10.dp,vertical=7.dp)){YText(new,14,number=number,bold=true,lineHeightMultiplier=1.4f)}
                }else FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),itemVerticalAlignment=Alignment.CenterVertically) {
                    old?.let{StruckText(it,13,number=number)}
                    if(old!=null&&new!=null)YText("→",12,Modifier.clearAndSetSemantics{},color=t.muted)
                    new?.let{YText(it,15,number=number,bold=true,color=if(t.id=="journal"&&old!=null)t.accent else t.ink,lineHeightMultiplier=1.4f)}
                }
            }
        }
        notes?.invoke(this)
    }
}
