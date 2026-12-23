package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yohaku.expensetracker.ui.theme.*

private val tapeShape=GenericShape{size,_->
    moveTo(size.width*.02f,0f);lineTo(size.width*.97f,0f);lineTo(size.width,size.height*.25f)
    lineTo(size.width*.97f,size.height*.5f);lineTo(size.width,size.height*.75f);lineTo(size.width*.98f,size.height)
    lineTo(size.width*.01f,size.height);lineTo(size.width*.03f,size.height*.67f);lineTo(0f,size.height*.4f);close()
}

/**
 * Cover for a page with one main number: [title] says what the number is, [status] only what changes how to read it
 * (pending repayments, included estimates). Pages without a number use [YPageHeader].
 * [amountIsText] shows words in the amount's place ("not set yet").
 */
@Composable fun YLead(title:String,amount:String,modifier:Modifier=Modifier,status:String="",info:String?=null,amountIsText:Boolean=false,fitAmount:Boolean=false) {
    val t=LocalYohaku.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    @Composable fun leadHeading()=Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        YText(title,if(t.id=="journal")16 else 14,Modifier.weight(1f,fill=false).testTag("lead-title").semantics{heading()},color=if(t.id=="journal")t.warm else t.muted,weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.5f,balanced=true)
        info?.let{YInfo(title,it)}
    }
    val outer=modifier.fillMaxWidth().padding(bottom=10.dp).testTag("lead-cover")
    when(t.id){
        "magazine"->Column(outer){
            Box(Modifier.fillMaxWidth().height(2.dp).background(t.ink))
            Row(Modifier.fillMaxWidth().padding(top=20.dp,bottom=22.dp),horizontalArrangement=Arrangement.spacedBy(17.dp),verticalAlignment=Alignment.Bottom){
                Column(Modifier.weight(1f)){
                    leadHeading()
                    LeadAmount(amount,if(narrow)30 else t.type.number,if(amountIsText)if(narrow)44f else 50f else if(narrow)35f else 40f,amountIsText,Modifier.padding(top=8.dp),fit=fitAmount)
                    LeadStatus(status)
                }
                if(!narrow)ThemeArtwork(width=74,height=80)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(t.ink))
        }
        "journal"->Box(outer.rotate(-.4f)){
            Box(Modifier.matchParentSize().offset(x=2.dp,y=3.dp).background(Color(0x188b7859)))
            Box(Modifier.fillMaxWidth().background(Color(0xfffff8e7)).drawBehind{
                var y=size.height-32.dp.toPx()
                while(y>0){drawLine(Color(0x13718695),Offset(0f,y),Offset(size.width,y),1.dp.toPx());y-=32.dp.toPx()}
            }.border(1.dp,t.line).padding(1.dp)){
                if(!narrow)ThemeArtwork(Modifier.align(Alignment.BottomEnd).offset(x=(-12).dp,y=(-14).dp).alpha(.15f),100,89)
                BoxWithConstraints(Modifier.fillMaxWidth()){
                    Box(Modifier.offset(x=maxWidth*.31f,y=(-8).dp).size(88.dp,17.dp).rotate(-3f).background(Color(0x80d6bf86),tapeShape))
                    Column(Modifier.padding(start=17.dp,end=17.dp,top=25.dp,bottom=23.dp)){
                        leadHeading()
                        // The number is underlined by hand, the way a total is marked in a notebook.
                        LeadAmount(amount,if(narrow)30 else t.type.number,if(narrow)44f else 56f,amountIsText,Modifier.padding(top=8.dp).drawBehind{
                            val y=size.height-3.dp.toPx();val step=9.dp.toPx();val line=Path().apply{moveTo(0f,y)}
                            var x=0f;var up=true;while(x<size.width){line.quadraticTo(x+step/2,y+(if(up)-2.5f else 2.5f).dp.toPx(),x+step,y);x+=step;up=!up}
                            clipRect(bottom=size.height+4.dp.toPx()){drawPath(line,t.warm.copy(alpha=.6f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))}
                        },t.accent,fit=fitAmount)
                        LeadStatus(status)
                    }
                }
            }
        }
        else->{
            val shape=RoundedCornerShape(22.dp,22.dp,32.dp,22.dp)
            Box(outer){
                Box(Modifier.matchParentSize().offset(y=4.dp).background(Color(0x2bc6aa80),shape))
                Box(Modifier.fillMaxWidth().background(Color(0xffeee1c8),shape)){
                    if(!narrow)ThemeArtwork(Modifier.align(Alignment.BottomEnd).offset(x=(-10).dp,y=(-14).dp).alpha(.16f),109,91,Color(0xffa7784e))
                    Column(Modifier.padding(start=20.dp,end=20.dp,top=22.dp,bottom=22.dp)){
                        leadHeading()
                        LeadAmount(amount,if(narrow)30 else t.type.number,if(narrow)44f else 54f,amountIsText,Modifier.padding(top=6.dp),t.accent,fit=fitAmount)
                        LeadStatus(status)
                    }
                }
            }
        }
    }
}

@Composable private fun LeadAmount(text:String,fontSize:Int,line:Float,textRole:Boolean,modifier:Modifier=Modifier,color:Color=LocalYohaku.current.ink,fit:Boolean=false) {
    if(fit&&!textRole){
        androidx.compose.foundation.text.BasicText(text,modifier.fillMaxWidth().testTag("lead-amount"),maxLines=1,
            style=TextStyle(color=color,fontFamily=LocalYohaku.current.number,fontSize=fontSize.sp,letterSpacing=(-1).sp),
            autoSize=androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize=12.sp,maxFontSize=fontSize.sp,stepSize=.5.sp))
        return
    }
    var lines by remember(text,fontSize){mutableIntStateOf(1)}
    val height=with(LocalDensity.current){line.sp.toDp()*lines}
    YText(text,fontSize,modifier.height(height).wrapContentHeight(Alignment.CenterVertically,unbounded=true).testTag("lead-amount"),color=color,number=!textRole,letterSpacing=-1f,lineHeightMultiplier=line/fontSize,onTextLayout={lines=it.lineCount})
}

/** A payment/status annotation stays inside each theme's cover, separate from its hero value. */
@Composable private fun LeadStatus(text:String) {
    if(text.isEmpty())return
    val t=LocalYohaku.current
    val frame=when(t.id){
        "journal"->Modifier.drawBehind{drawLine(t.warm,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
        "objects"->Modifier.background(Color(0xfffffae9),RoundedCornerShape(6.dp)).padding(horizontal=10.dp,vertical=7.dp)
        else->Modifier.drawBehind{drawLine(t.accent,Offset(1.dp.toPx(),2.dp.toPx()),Offset(1.dp.toPx(),size.height-2.dp.toPx()),2.dp.toPx())}.padding(start=9.dp)
    }
    YText(text,t.type.label,Modifier.padding(top=10.dp).then(frame).testTag("lead-status"),color=if(t.id=="journal")t.warm else t.accent)
}
