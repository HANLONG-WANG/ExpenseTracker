package com.yohaku.expensetracker.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*

/** An icon that acts: 40dp of touch room, [label] is spoken only. */
@Composable fun YIconButton(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier,tint:Color=LocalYohaku.current.accent,enabled:Boolean=true) {
    Box(modifier.size(40.dp).alpha(if(enabled)1f else .55f).semantics{contentDescription=label}.clickable(enabled=enabled,role=Role.Button,onClick=onClick),contentAlignment=Alignment.Center){YIcon(icon,Modifier.size(19.dp),tint)}
}

/** One of a few exclusive choices. [note] is a consequence that has to stay visible; anything longer goes to [info]. */
@Composable fun YRadioRow(label:String,selected:Boolean,onSelect:()->Unit,modifier:Modifier=Modifier,note:String="",info:String?=null,enabled:Boolean=true) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    val objects=t.id=="objects";val journal=t.id=="journal"
    val shape=RoundedCornerShape(14.dp)
    val frame=if(objects)Modifier.background(if(selected)Color(0xfff6e2c6)else Color(0xfffff9ed),shape).border(1.dp,if(selected)t.primaryFill else Color(0xffe5d0b0),shape).padding(horizontal=14.dp,vertical=13.dp)
        else Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(journal)paperDash()else null)}.padding(vertical=14.dp)
    Row(modifier.fillMaxWidth().selectable(selected,enabled=enabled,role=Role.RadioButton,onClick={if(!selected){haptics.perform(Haptic.Select);onSelect()}}).then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
        Box(Modifier.alpha(if(enabled)1f else .5f)){RadioMark(selected)}
        Column(Modifier.weight(1f)) {
            YText(label,t.type.body+1,color=if(!enabled)t.muted else if(selected)t.accent else t.ink,lineHeightMultiplier=1.45f)
            if(note.isNotEmpty())YText(note,t.type.label,Modifier.padding(top=3.dp),color=t.muted,lineHeightMultiplier=1.5f)
        }
        info?.let{YInfo(label,it)}
    }
}

/** A typesetter's lozenge, a pencil ring with a red tick, a sewn button. */
@Composable private fun RadioMark(selected:Boolean) {
    val t=LocalYohaku.current
    when(t.id) {
        "journal"->Box(Modifier.size(22.dp).rotate(-5f).drawBehind {
            val w=size.width;val h=size.height
            val ring=Path().apply{moveTo(w*.6f,h*.05f);cubicTo(w*.16f,0f,-w*.04f,h*.4f,w*.08f,h*.7f);cubicTo(w*.26f,h*1.08f,w*.88f,h*1.02f,w*.95f,h*.52f);cubicTo(w,h*.2f,w*.74f,h*.02f,w*.42f,h*.1f)}
            drawPath(ring,t.accent,style=Stroke(1.2.dp.toPx(),cap=StrokeCap.Round))
            if(selected){
                val tick=Path().apply{moveTo(w*.22f,h*.5f);lineTo(w*.45f,h*.78f);lineTo(w*1.05f,-h*.06f)}
                drawPath(tick,t.warm,style=Stroke(2.4.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            }
        })
        "objects"->Box(Modifier.size(20.dp).background(if(selected)t.primaryFill else Color(0xfff2e7d4),CircleShape).border(1.dp,if(selected)t.accent else Color(0xff98754f),CircleShape).drawBehind {
            if(selected){drawCircle(Color(0xfffff9ed),radius=size.minDimension/2-3.dp.toPx(),style=Stroke(1.5.dp.toPx()));for(x in listOf(-2.5f,2.5f))drawCircle(Color(0xfffff9ed),radius=1.3.dp.toPx(),center=center.copy(x=center.x+x.dp.toPx()))}
        })
        else->Canvas(Modifier.size(16.dp)) {
            val c=center;val r=size.minDimension/2-1.dp.toPx()
            fun lozenge(d:Float)=Path().apply{moveTo(c.x,c.y-d);lineTo(c.x+d,c.y);lineTo(c.x,c.y+d);lineTo(c.x-d,c.y);close()}
            drawPath(lozenge(r),t.ink,style=Stroke(1.dp.toPx()))
            if(selected)drawPath(lozenge(r-3.5.dp.toPx()),t.accent)
        }
    }
}

/** Two to four short words where exactly one applies, small enough to sit at the end of a row. Words stay whole; what does not fit goes to a second line. */
@Composable fun <T> YSegments(options:List<Pair<T,String>>,selected:T,onSelect:(T)->Unit,modifier:Modifier=Modifier,tag:String="segment",onReselect:()->Unit={}) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val frame=if(objects)Modifier.background(Color(0xffecdfc7),RoundedCornerShape(13.dp)).padding(3.dp)else Modifier
    // Editorial slash between two words, as in a bilingual masthead.
    WholeChoices(modifier.selectableGroup().then(frame),fill=false,separators={if(!journal&&!objects)repeat(options.size-1){YText("/",t.type.body,Modifier.clearAndSetSemantics{},color=t.line)}}) {
        options.forEachIndexed{index,(id,label)->
            val on=id==selected
            val mark=when {
                objects&&on->Modifier.background(Color(0xfffffaf0),RoundedCornerShape(10.dp)).border(1.dp,Color(0xffdcc4a0),RoundedCornerShape(10.dp))
                journal&&on->Modifier.drawBehind {
                    val w=size.width;val h=size.height
                    val ring=Path().apply{moveTo(w*.7f,h*.08f);cubicTo(w*.2f,-h*.02f,-w*.04f,h*.3f,w*.03f,h*.62f);cubicTo(w*.14f,h*1.04f,w*.86f,h*1.04f,w*.97f,h*.58f);cubicTo(w*1.03f,h*.22f,w*.8f,h*.04f,w*.4f,h*.14f)}
                    drawPath(ring,t.warm,style=Stroke(1.5.dp.toPx(),cap=StrokeCap.Round))
                }
                !objects&&!journal&&on->Modifier.drawBehind{drawLine(t.ink,Offset(9.dp.toPx(),size.height-6.dp.toPx()),Offset(size.width-9.dp.toPx(),size.height-6.dp.toPx()),2.dp.toPx())}
                else->Modifier
            }
            Box(Modifier.testTag("$tag-$index").selectable(on,role=Role.RadioButton,onClick={if(on)onReselect() else {haptics.perform(Haptic.Select);onSelect(id)}}).then(mark).heightIn(min=if(objects)34.dp else 40.dp).padding(horizontal=if(journal)13.dp else if(objects)12.dp else 9.dp),contentAlignment=Alignment.Center){
                YText(label,t.type.body,color=if(on)t.accent else t.muted,weight=if(on&&!journal)FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.45f)
            }
        }
    }
}

@Composable internal fun YToggleChip(label:String,selected:Boolean,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,avatar:Boolean=false) {
    val haptics=LocalHaptics.current
    Chip(label,selected,modifier,enabled,Modifier.toggleable(selected,enabled=enabled,role=Role.Checkbox){haptics.perform(Haptic.Select);onClick()},avatar)
}

@Composable internal fun YRadioChip(label:String,selected:Boolean,onSelect:()->Unit,modifier:Modifier=Modifier,avatar:Boolean=false) {
    val haptics=LocalHaptics.current
    Chip(label,selected,modifier,true,Modifier.selectable(selected,role=Role.RadioButton){
        if(!selected){haptics.perform(Haptic.Select);onSelect()}
    },avatar)
}

@Composable internal fun YActionChip(label:String,highlighted:Boolean,onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true) {
    val haptics=LocalHaptics.current
    Chip(label,highlighted,modifier,enabled,Modifier.clickable(enabled=enabled,role=Role.Button){haptics.perform(Haptic.Select);onClick()})
}

@Composable internal fun YExpandChip(label:String,open:Boolean,onToggle:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true) {
    val state=if(open)word("已展开","展開中") else word("已收起","折りたたみ")
    YActionChip(label,open,onToggle,modifier.semantics{stateDescription=state},enabled)
}

@Composable private fun Chip(label:String,selected:Boolean,modifier:Modifier,enabled:Boolean,interaction:Modifier,avatar:Boolean=false) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=if(objects)RoundedCornerShape(50)else if(journal)RoundedCornerShape(2.dp,5.dp,2.dp,4.dp)else RoundedCornerShape(0.dp)
    val frame=if(!enabled)Modifier.background(if(selected&&!journal)t.muted else t.soft,shape).border(1.dp,t.line,shape) else when(t.id) {
        "journal"->Modifier.rotate(if(selected)-1.5f else 0f).background(if(selected)Color(0xffdde5dc)else Color.Transparent,shape).drawBehind{drawRect(if(selected)t.accent else t.line,style=Stroke(1.dp.toPx(),pathEffect=if(selected)null else paperDash()))}
        "objects"->Modifier.background(if(selected)t.primaryFill else Color(0xfff6ead6),shape).border(1.dp,if(selected)t.accent else Color(0xffe5d0b0),shape)
        else->Modifier.background(if(selected)t.ink else Color.Transparent).border(1.dp,if(selected)t.ink else t.line)
    }
    Row(modifier.minimumInteractiveComponentSize().then(interaction).then(frame).heightIn(min=34.dp).padding(horizontal=if(objects)14.dp else 12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally)) {
        if(avatar) {
            val badge=when(t.id) {
                "journal"->Modifier.rotate(-5f).background(Color(0xfff6e5b6)).border(1.dp,t.warm)
                "objects"->Modifier.background(Color(0xffd2d7bd),RoundedCornerShape(8.dp,8.dp,11.dp,8.dp))
                else->Modifier.background(if(selected)t.surface else t.ink,CircleShape)
            }
            Box(Modifier.clearAndSetSemantics{}.sizeIn(minWidth=23.dp,minHeight=23.dp).then(badge),contentAlignment=Alignment.Center) {
                YText(friendMonogram(label),13,color=if(t.id=="magazine"&&!selected)t.surface else t.ink,lineHeightMultiplier=1.2f)
            }
        }
        YText(if(journal&&selected)"✓ $label"else label,t.type.body,color=if(selected&&!journal)t.surface else if(!enabled)t.muted else if(selected)t.accent else t.ink,lineHeightMultiplier=1.4f)
    }
}
@Composable private fun Modifier.minimumInteractiveComponentSize()=defaultMinSize(minWidth=40.dp,minHeight=40.dp).wrapContentHeight()

/** A short real state: a boxed galley mark, a rubber stamp, a sewn-on label. Never a description. */
@Composable fun YStatusTag(text:String,modifier:Modifier=Modifier,warning:Boolean=false) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.rotate(-3f).drawBehind{drawRect(t.warm,style=Stroke(1.2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),2.dp.toPx()))))}.padding(horizontal=8.dp,vertical=2.dp)
        "objects"->Modifier.background(if(warning)Color(0xfff3d3b4)else Color(0xffd8c09d),RoundedCornerShape(6.dp)).padding(horizontal=9.dp,vertical=4.dp)
        else->Modifier.border(1.dp,if(warning)t.warm else t.ink).padding(horizontal=8.dp,vertical=3.dp)
    }
    YText(text,t.type.label,modifier.then(frame),color=if(warning||t.id=="journal")t.warm else t.ink,lineHeightMultiplier=1.4f)
}

data class YMenuItem(val label:String,val tag:String,val danger:Boolean=false,val enabled:Boolean=true,val onClick:()->Unit)
/** Secondary actions of one item behind a ⋯ mark; the menu hangs from the mark and closes on an outside tap or Back. */
@Composable fun YMenuButton(label:String,items:List<YMenuItem>,modifier:Modifier=Modifier,sectionStarts:Map<String,String> = emptyMap()) {
    var open by remember{mutableStateOf(false)}
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    Box(modifier) {
        YIconButton("more",label,{open=true})
        if(open) {
            val density=LocalDensity.current
            val position=remember(density){with(density){MenuPosition(8.dp.roundToPx())}}
            Popup(position,{open=false},PopupProperties(focusable=true)) {
                val shape=RoundedCornerShape(if(objects)15.dp else 0.dp)
                // Keep the scroll viewport axis-aligned so the first/last action can be brought fully into view.
                Box(Modifier.padding(6.dp).testTag("menu")) {
                    Box(Modifier.matchParentSize().then(if(journal)Modifier.rotate(-.6f)else Modifier).offset(x=if(objects)0.dp else 3.dp,y=if(objects)4.dp else 3.dp).background(if(objects)Color(0x38b48e60)else if(journal)Color(0x30927850)else t.soft,shape))
                    val edge=if(journal)Modifier.drawBehind{drawRect(Color(0xffb6b39a),style=Stroke(1.dp.toPx(),pathEffect=paperDash()))}else Modifier.border(1.dp,if(objects)Color(0xffdec39c)else t.ink,shape)
                    val menuHeight=androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp*.8f
                    Column(Modifier.width(IntrinsicSize.Max).widthIn(min=150.dp,max=260.dp).heightIn(max=menuHeight)
                        .semantics{paneTitle=label}.background(if(objects)Color(0xfffff9ed)else if(journal)Color(0xfffff8e4)else t.surface,shape)
                        .then(edge).verticalScroll(rememberScrollState()).padding(horizontal=if(objects)7.dp else 14.dp,vertical=if(objects)7.dp else 2.dp)) {
                        items.forEachIndexed{index,item->
                            sectionStarts[item.tag]?.let{title->
                                YText(title,t.type.label,Modifier.padding(top=if(index==0)6.dp else 14.dp,bottom=4.dp).semantics{heading()},
                                    color=if(item.danger)t.danger else if(journal)t.warm else t.accent,bold=true)
                            }
                            val row=if(objects)Modifier.padding(vertical=2.dp).background(if(item.danger)Color(0xfffbe9dc)else Color(0xfff6ead6),RoundedCornerShape(10.dp)).padding(horizontal=12.dp)
                                else Modifier.drawBehind{if(index>0)drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=if(journal)paperDash()else null)}
                            Box(Modifier.fillMaxWidth().testTag(item.tag).clickable(enabled=item.enabled,role=Role.Button){open=false;item.onClick()}.then(row).heightIn(min=46.dp),contentAlignment=Alignment.CenterStart){
                                YText(item.label,t.type.body+1,color=if(!item.enabled)t.muted else if(item.danger)t.danger else t.ink,lineHeightMultiplier=1.4f)
                            }
                        }
                    }
                }
            }
        }
    }
}
private class MenuPosition(private val margin:Int):PopupPositionProvider {
    override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
        val x=(anchorBounds.right-popupContentSize.width).coerceIn(margin,(windowSize.width-popupContentSize.width-margin).coerceAtLeast(margin))
        val below=anchorBounds.bottom
        return IntOffset(x,if(below+popupContentSize.height+margin<=windowSize.height)below else (anchorBounds.top-popupContentSize.height).coerceAtLeast(margin))
    }
}

/** Work in progress: a running ink rule, pencil hatching, beads on a tray. Null [fraction] means the length is unknown. */
@Composable fun YProgress(modifier:Modifier=Modifier,fraction:Float?=null) {
    val t=LocalYohaku.current
    val phase=if(fraction==null)rememberInfiniteTransition(label="progress").animateFloat(
        0f,1f,infiniteRepeatable(tween(1600,easing=LinearEasing)),label="progress").value else 0f
    val done=fraction?.coerceIn(0f,1f)
    Canvas(modifier.fillMaxWidth().height(if(t.id=="magazine")6.dp else 18.dp).testTag("progress").semantics{progressBarRangeInfo=done?.let{ProgressBarRangeInfo(it,0f..1f)}?:ProgressBarRangeInfo.Indeterminate}) {
        when(t.id) {
            "journal"->{
                val step=9.dp.toPx();val count=(size.width/step).toInt()
                val rule=size.height-1.dp.toPx()
                drawLine(t.line,Offset(0f,rule),Offset(size.width,rule),1.dp.toPx(),pathEffect=paperDash())
                val shown=done?.let{(count*it).toInt()}?:(count*phase*1.25f).toInt().coerceAtMost(count)
                repeat(shown){i->drawLine(t.warm,Offset(i*step+2.dp.toPx(),rule-2.dp.toPx()),Offset(i*step+step,3.dp.toPx()),1.6.dp.toPx(),cap=StrokeCap.Round)}
            }
            "objects"->{
                val r=5.dp.toPx();val count=9;val gap=(size.width-2*r)/(count-1)
                drawRoundRect(Color(0xffe3cda6),Offset(0f,size.height/2-1.dp.toPx()),Size(size.width,2.dp.toPx()),CornerRadius(1.dp.toPx()))
                val lead=(phase*count).toInt()
                repeat(count){i->
                    val fill=done?.let{(count*it-i).coerceIn(0f,1f)}?:if(i==lead)1f else 0f
                    val bead=Offset(r+i*gap,size.height/2)
                    drawCircle(Color(0x30906344),r,bead.copy(y=bead.y+1.5.dp.toPx()))
                    if(fill<1f)drawCircle(Color(0xfff1e0ba),r,bead)
                    if(fill>0f)clipRect(right=bead.x-r+2*r*fill){drawCircle(t.primaryFill,r,bead)}
                }
            }
            else->{
                val y=size.height/2
                drawLine(t.line,Offset(0f,y),Offset(size.width,y),1.dp.toPx())
                val length=size.width*(done?:.28f)
                val start=if(done!=null)0f else (size.width+length)*phase-length
                drawLine(t.ink,Offset(start.coerceAtLeast(0f),y),Offset((start+length).coerceAtMost(size.width),y),3.dp.toPx())
            }
        }
    }
}
