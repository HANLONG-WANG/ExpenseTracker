package com.yohaku.expensetracker.ui.components

import com.yohaku.expensetracker.ui.haptics.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun ReceiptGlyph(modifier:Modifier=Modifier,paper:Boolean=false,tint:Color=LocalYohaku.current.accent) {
    val t=LocalYohaku.current
    Canvas(modifier){val factor=minOf(size.width,size.height)/24;withTransform({translate((size.width-24*factor)/2,(size.height-24*factor)/2);scale(factor,factor,pivot=Offset.Zero)}){
        val path=Path().apply{moveTo(6f,3f);lineTo(14f,3f);lineTo(18f,7f);lineTo(18f,21f);lineTo(6f,21f);close();moveTo(14f,3f);lineTo(14f,8f);lineTo(18f,8f);moveTo(9f,12f);lineTo(15f,12f);moveTo(9f,16f);lineTo(15f,16f)}
        if(paper)drawPath(path,Color(0xfffff8e4))
        drawPath(path,if(paper)Color(0xffa1845d)else tint,style=Stroke(1.3f))
    }}
}
@Composable internal fun ReceiptInboxTabs(current:String,pending:Int,onSelect:(String)->Unit) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    Row(Modifier.fillMaxWidth().then(if(objects)Modifier.background(Color(0xfff0e6d5),RoundedCornerShape(16.dp)).padding(5.dp)else Modifier.drawBehind{drawLine(if(journal)t.line else t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))else null)}.padding(bottom=if(journal)10.dp else 0.dp)),horizontalArrangement=Arrangement.spacedBy(if(journal)6.dp else if(objects)3.dp else 0.dp)) {
        listOf("UNSORTED" to word("待整理","未整理")+if(pending>0)" $pending" else "","SORTED" to word("已整理","整理済み"),"ALL" to word("全部","すべて")).forEach{(id,label)->
            val chosen=id==current
            Box(Modifier.weight(1f).testTag("receipt-tab-$id").heightIn(min=44.dp).selectable(selected=chosen,role=Role.Tab,onClick={if(!chosen)haptics.perform(Haptic.TabSwitch);onSelect(id)}).then(if(journal)Modifier.rotate(-1f)else Modifier).background(if(objects)if(chosen)Color(0xfffffaf0)else Color.Transparent else if(journal)if(chosen)Color(0xffdce4dc)else Color(0xffe7e4d4)else if(chosen)t.ink else Color.Transparent,RoundedCornerShape(if(objects)12.dp else 0.dp)).padding(horizontal=if(journal)5.dp else 4.dp,vertical=9.dp),contentAlignment=Alignment.Center){YText(label,if(journal)14 else 12,color=if(t.id=="magazine"&&chosen)t.surface else if(chosen)t.accent else t.ink)}
        }
    }
}
/** The whole card opens its record; the check box and the pictures keep their own taps. */
@Composable internal fun ReceiptInboxCard(id:String,index:Int,name:String,metadata:String,status:String,sorted:Boolean,onRecord:()->Unit,selected:Boolean=false,onSelect:(()->Unit)?=null,images:@Composable RowScope.()->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(17.dp,17.dp,8.dp,8.dp)
    val frame=when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(top=12.dp)
        "journal"->Modifier.rotate(if(index%2==0)-.6f else .5f).background(Color(0xfffff8e7)).border(1.dp,t.line).padding(start=15.dp,end=15.dp,top=20.dp,bottom=14.dp)
        else->Modifier.background(Color(0xfffff8e7),shape).border(1.dp,Color(0xffe1ccaa),shape).padding(horizontal=15.dp,vertical=17.dp)
    }
    Box(Modifier.fillMaxWidth().padding(top=9.dp).testTag("receipt-card-$id").clickable(role=Role.Button,onClick=onRecord).then(frame)) {
        if(objects)Box(Modifier.align(Alignment.TopCenter).offset(y=(-22).dp).size(55.dp,11.dp).rotate(-4f).background(Color(0xffdbc09c),RoundedCornerShape(4.dp)))
        if(journal)Box(Modifier.align(Alignment.TopEnd).offset(x=(-24).dp,y=(-27).dp).size(10.dp,23.dp).rotate(-12f).border(1.dp,Color(0xff9d9c8e),RoundedCornerShape(4.dp)))
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                val select=word("选择 $name","$name を選択")
                if(onSelect!=null)Box(Modifier.size(44.dp).testTag("receipt-select-$id").semantics{contentDescription=select}.selectable(selected=selected,role=Role.Checkbox,onClick=onSelect),contentAlignment=Alignment.Center) {
                    val corner=RoundedCornerShape(if(objects)7.dp else if(journal)3.dp else 0.dp)
                    Box(Modifier.size(if(objects)25.dp else 21.dp).background(if(selected)t.accent else Color.Transparent,corner).border(1.dp,t.accent,corner),contentAlignment=Alignment.Center){if(selected)YText("✓",14,color=t.surface)}
                }
                Column(Modifier.weight(1f).testTag("receipt-record-$id"),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    YText(name,if(journal)21 else 17,lineHeightMultiplier=1.4f)
                    YText(metadata,if(journal)12 else 11,color=t.muted,lineHeightMultiplier=1.6f)
                }
                YText("›",19,Modifier.clearAndSetSemantics{},color=t.muted)
            }
            YText(status,11,Modifier.testTag("receipt-status-$id").then(if(objects)Modifier.background(if(sorted)Color(0xffe3e7d6)else Color(0xffefdfc1),RoundedCornerShape(6.dp))else Modifier.border(1.dp,if(journal)if(sorted)t.accent else t.warm else t.line)).padding(horizontal=8.dp,vertical=4.dp),color=if(objects)if(sorted)Color(0xff6b7654)else Color(0xff94683a)else if(sorted)t.accent else t.warm)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(5.dp),horizontalArrangement=Arrangement.spacedBy(17.dp),content=images)
        }
    }
}
@Composable internal fun ReceiptThumbnailFrame(id:String,index:Int,onPreview:()->Unit,content:@Composable ()->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    Box(Modifier.size(87.dp,126.dp).testTag("receipt-image-$id").clickable(role=Role.Button,onClick=onPreview).then(if(journal||objects)Modifier.rotate(if(index%2==0)if(objects)-4f else -3f else if(objects)5f else 3f)else Modifier).background(Color.White).border(1.dp,t.line)) {
        content()
        YText((index+1).toString(),11,Modifier.align(Alignment.BottomEnd).padding(5.dp).background(t.surface).padding(horizontal=5.dp,vertical=2.dp),number=true)
    }
}
