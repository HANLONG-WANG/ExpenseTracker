package com.yohaku.expensetracker.ui.components

import com.yohaku.expensetracker.ui.haptics.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.LocalYohaku

/**
 * Full and outline buttons; caller still owns width and action. [compact] keeps primary colours at the outline button's size, for sharing a line with one.
 * [danger] is for steps that delete, overwrite or give something up; the label must name that step.
 */
@Composable fun YButton(label:String,onClick:()->Unit,modifier:Modifier=Modifier,primary:Boolean=false,enabled:Boolean=true,inline:Boolean=false,compact:Boolean=false,haptic:Haptic?=null,danger:Boolean=false){
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    val large=primary&&!compact
    val journal=t.id=="journal";val objects=t.id=="objects"
    // A correction is drawn in red pencil: the journal never fills a dangerous button like its ink-stamped ones.
    val filled=enabled&&primary&&!(journal&&danger)
    val shape=when(t.id){
        "journal"->if(primary)RoundedCornerShape(3.dp,6.dp,2.dp,5.dp) else RoundedCornerShape(2.dp,3.dp,1.dp,5.dp)
        "objects"->if(danger)RoundedCornerShape(50) else if(primary)RoundedCornerShape(14.dp,14.dp,20.dp,14.dp) else RoundedCornerShape(12.dp)
        else->RoundedCornerShape(0.dp)
    }
    val background=when {
        !enabled->t.soft
        filled->if(danger)t.danger else t.primaryFill
        objects->if(danger)Color(0xfffbe9dc) else Color(0xfffff9eb)
        journal&&danger&&primary->Color(0xfffbeee4)
        else->Color.Transparent
    }
    val border=if(!enabled)t.line else if(danger)t.danger else if(objects)if(primary)t.accent else Color(0xffdcc4a0) else if(journal)t.accent else t.ink
    val textColor=if(!enabled)t.muted else if(filled)if(objects)Color(0xfffff6e3) else t.surface else if(danger)t.danger else t.accent
    val padding=if(large)if(objects)15 else if(journal)12 else 16 else 12
    val fontSize=if(large)if(objects)14 else if(journal)16 else 13 else if(objects)12 else if(journal)13 else 12
    Box(modifier.then(if(primary)LocalActionRow.current?:Modifier.fillMaxWidth() else Modifier).then(if(journal&&!filled)Modifier.rotate(-.3f) else Modifier).clickable(enabled=enabled,role=Role.Button,onClick={haptic?.let{haptics.perform(it)};onClick()}),propagateMinConstraints=true){
        if(filled&&(journal||objects)||enabled&&objects&&!primary)Box(Modifier.matchParentSize().offset(x=if(journal)2.dp else 0.dp,y=if(primary)if(journal)3.dp else 4.dp else 2.dp).background(if(danger)t.danger.copy(alpha=if(primary).28f else .14f) else if(journal)Color(0x233b5b70) else if(primary)Color(0x378b5437) else Color(0x15c6ab80),shape))
        val line=if(journal&&!filled)Modifier.drawBehind{
            val path=androidx.compose.ui.graphics.Path().apply{
                when(val outline=shape.createOutline(size,layoutDirection,this@drawBehind)){
                    is Outline.Rounded->addRoundRect(outline.roundRect)
                    is Outline.Rectangle->addRect(outline.rect)
                    is Outline.Generic->addPath(outline.path)
                }
            }
            drawPath(path,border,style=Stroke((if(danger)1.5f else 1f).dp.toPx(),pathEffect=if(danger)PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(),3.dp.toPx())) else paperDash()))
        } else if(filled&&!journal&&!objects)Modifier.then(if(danger)Modifier.drawBehind{
            // Magazine proof mark: a cut line down the leading edge.
            val x=6.dp.toPx();var y=0f;while(y<size.height){drawLine(t.surface.copy(alpha=.7f),Offset(x,y),Offset(x,(y+4.dp.toPx()).coerceAtMost(size.height)),1.dp.toPx());y+=7.dp.toPx()}
        } else Modifier) else Modifier.border(1.dp,border,shape)
        Box(Modifier.clip(shape).background(background,shape).then(line).padding(horizontal=(padding+if(large&&!journal&&!objects)0 else 1).dp,vertical=((if(inline&&!primary&&(journal||objects))8 else padding)+if(large&&!journal&&!objects)0 else 1).dp),contentAlignment=Alignment.Center){
            WholeWords(label){shown,quiet,onLayout->YText(shown,fontSize,quiet,color=textColor,letterSpacing=if(t.id=="magazine"&&primary).5f else 0f,lineHeightMultiplier=if(journal)if(large)24f/16 else 19f/13 else if(objects)if(large)20f/14 else 17f/12 else if(large)18f/13 else 17f/12,cssLineBox=true,textAlign=androidx.compose.ui.text.style.TextAlign.Center,balanced=true,onTextLayout=onLayout)}
        }
    }
}

/** [arrow] marks links that open another page, matching section-heading links; [back] marks links that return to the parent list. [danger] links are underlined in the theme's danger color. */
@Composable fun YLink(label:String,onClick:()->Unit,modifier:Modifier=Modifier,arrow:Boolean=false,back:Boolean=false,haptic:Haptic?=null,danger:Boolean=false) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    val color=if(danger)t.danger else t.accent
    val size=if(t.id=="journal")14 else 12
    val trailing=LocalListTrailing.current
    val target=if(trailing)modifier.sizeIn(minWidth=48.dp,minHeight=48.dp)else modifier.defaultMinSize(minHeight=40.dp)
    val link=target.clickable(role=Role.Button,onClick={haptic?.let{haptics.perform(it)};onClick()}).padding(vertical=8.dp,horizontal=if(trailing)12.dp else 0.dp)
    val mark=if(!danger)Modifier else when(t.id) {
        "journal"->Modifier.drawBehind{ // struck under twice in red pencil
            drawLine(color,Offset(0f,this.size.height),Offset(this.size.width,this.size.height-1.5.dp.toPx()),1.2.dp.toPx())
            drawLine(color.copy(alpha=.5f),Offset(3.dp.toPx(),this.size.height+2.5.dp.toPx()),Offset(this.size.width,this.size.height+1.5.dp.toPx()),1.dp.toPx())
        }
        "objects"->Modifier.background(Color(0xfffbe9dc),RoundedCornerShape(50)).padding(horizontal=10.dp,vertical=2.dp)
        else->Modifier.drawBehind{drawLine(color,Offset(0f,this.size.height),Offset(this.size.width,this.size.height),1.dp.toPx())}
    }
    if(!arrow&&!back)Box(link,contentAlignment=Alignment.CenterStart){YText(label,size,mark,color=color)}
    else Row(link,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
        if(back)YIcon("back",Modifier.size(15.dp),color)
        YText(label,size,mark.weight(1f,fill=false),color=color)
        if(arrow)YIcon("arrow",Modifier.size(15.dp),color)
    }
}
