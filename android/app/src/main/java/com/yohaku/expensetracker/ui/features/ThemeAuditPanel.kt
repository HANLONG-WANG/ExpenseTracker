package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yohaku.expensetracker.data.db.BookOverview
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/**
 * One framed group of facts. Without [title] it is a plain frame under a section heading.
 * [status] is a short real state ("待支付", "原件"), never a description.
 */
@Composable internal fun ThemeAuditPanel(title:String?,modifier:Modifier=Modifier,contentTopMargin:Int=0,status:String?=null,info:String?=null,showRule:Boolean=true,content:@Composable ColumnScope.()->Unit){
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)18.dp else 0.dp)
    // Magazine panels end without a closing rule, so the space below collapses into the page gap.
    BoxWithConstraints(modifier.fillMaxWidth().padding(top=10.dp,bottom=if(t.id=="magazine")0.dp else 10.dp).then(if(journal)Modifier.rotate(-.25f) else Modifier)){
        if(journal||objects)Box(Modifier.matchParentSize().offset(x=if(journal)2.dp else 0.dp,y=if(journal)3.dp else 4.dp).background(if(journal)Color(0x55ddd0b3) else Color(0xffddd4bd),shape))
        if(journal)Box(Modifier.align(Alignment.TopStart).offset(x=maxWidth*.32f,y=(-8).dp).size(75.dp,15.dp).rotate(-3f).background(Color(0x88d7bf8b)))
        val edge=if(journal)Modifier.border(1.dp,Color(0xffd9ccb0)) else if(objects||!showRule)Modifier else Modifier.drawBehind{drawLine(t.ink,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),1.dp.toPx())}
        Column(Modifier.fillMaxWidth().testTag("audit-panel-body").background(if(journal)Color(0xfffff8e6) else if(objects)Color(0xffede6d2) else Color.Transparent,shape).then(edge).padding(start=if(journal)19.dp else if(objects)17.dp else 0.dp,end=if(journal)19.dp else if(objects)17.dp else 0.dp,top=if(journal)22.dp else if(objects)18.dp else 17.dp,bottom=if(journal)22.dp else if(objects)18.dp else 0.dp)){
            if(title!=null||status!=null)Row(Modifier.fillMaxWidth().padding(bottom=((if(t.id=="magazine")14 else 15)-contentTopMargin).coerceAtLeast(0).dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    if(title!=null)YText(title,t.type.section,Modifier.weight(1f,fill=false).semantics{heading()},weight=FontWeight.Medium,lineHeightMultiplier=1.5f,cssLineBox=true,balanced=true)
                    if(title!=null&&info!=null)YInfo(title,info)
                }
                status?.let{PanelStatus(it)}
            }
            content()
        }
    }
}

/** A boxed galley mark, a rubber stamp, a sewn-on label. */
@Composable private fun PanelStatus(text:String) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.rotate(-3f).drawBehind{drawRect(t.warm,style=Stroke(1.2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),2.dp.toPx()))))}.padding(horizontal=8.dp,vertical=2.dp)
        "objects"->Modifier.background(Color(0xffd8c09d),RoundedCornerShape(6.dp)).padding(horizontal=9.dp,vertical=4.dp)
        else->Modifier.border(1.dp,t.ink).padding(horizontal=8.dp,vertical=3.dp)
    }
    YText(text,t.type.label,frame.testTag("panel-status"),color=if(t.id=="journal")t.warm else t.ink,lineHeightMultiplier=1.4f)
}
