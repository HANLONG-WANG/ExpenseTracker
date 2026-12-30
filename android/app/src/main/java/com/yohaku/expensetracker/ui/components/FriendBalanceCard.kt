package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.theme.*

/** Who has put in more: the difference first, then both sides drawn against each other. [status] marks someone no longer in the activity. */
@Composable internal fun FriendBalanceCard(name:String,currency:Currency,iGive:Long,theyGive:Long,hasHistory:Boolean,status:String="",menu:(@Composable ()->Unit)?=null,onOpen:()->Unit) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    fun money(n:Long)=Money(currency,n).display()
    val difference=Math.subtractExact(iGive,theyGive)
    val none=iGive==0L&&theyGive==0L
    val share=if(none)null else (iGive.toDouble()/(iGive.toDouble()+theyGive.toDouble())).toFloat()
    val conclusion=when{!hasHistory->word("还没有往来","やり取りはまだありません");difference==0L->word("已平衡","差額なし");difference>0->word("你多付","あなたが多く負担");else->word("对方多付","相手が多く負担")}
    val shape=RoundedCornerShape(if(objects)20.dp else 0.dp)
    val frame=when(t.id) {
        "journal"->Modifier.padding(vertical=8.dp).rotate(-.4f).background(Color(0xfffff8e7)).border(1.dp,t.line).padding(start=15.dp,end=if(menu==null)15.dp else 4.dp,top=10.dp,bottom=14.dp)
        "objects"->Modifier.padding(vertical=6.dp).background(Color(0xfffffaec),shape).border(1.dp,Color(0xffead8b7),shape).padding(start=15.dp,end=if(menu==null)15.dp else 5.dp,top=10.dp,bottom=14.dp)
        else->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(top=10.dp,bottom=16.dp)
    }
    Column(Modifier.fillMaxWidth().testTag("friend-balance-card").clickable(role=Role.Button,onClickLabel=word("查看与${name}的往来","${name}とのやり取りを見る"),onClick=onOpen).then(frame),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.heightIn(min=40.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            if(objects)Box(Modifier.size(32.dp).background(Color(0xffd2d7bd),RoundedCornerShape(11.dp,11.dp,15.dp,11.dp)),contentAlignment=Alignment.Center){YText(friendMonogram(name),14,Modifier.clearAndSetSemantics{},lineHeightMultiplier=1.1f)}
            YText(name,if(journal)18 else 15,Modifier.weight(1f))
            if(status.isNotEmpty())YText(status,if(journal)13 else 12,color=t.muted)
            menu?.invoke()
        }
        Column(Modifier.padding(end=if(menu==null)0.dp else if(t.id=="magazine")0.dp else 10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(conclusion,if(journal)15 else 13,Modifier.padding(bottom=if(difference==0L)0.dp else 4.dp),color=if(difference==0L)t.muted else t.ink)
                if(difference!=0L)YText(money(kotlin.math.abs(difference)),if(journal)29 else 26,number=true,color=if(difference<0)t.warm else t.accent,lineHeightMultiplier=1.2f)
            }
            if(share!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                val mine=word("你 ","あなた ")+money(iGive);val theirs=word("对方 ","相手 ")+money(theyGive)
                val size=if(journal)14 else 12
                if(objects) {
                    FriendCup(share,Color(0xff8d9e70));YText(mine,size,Modifier.weight(1f),number=true)
                    FriendCup(1f-share,Color(0xffb98d66));YText(theirs,size,Modifier.weight(1f),number=true)
                }else Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    ShareLine(share,Modifier.fillMaxWidth().height(if(journal)12.dp else 6.dp).semantics{contentDescription="$mine | $theirs"})
                    Row{YText(mine,size,Modifier.weight(1f),number=true,color=t.muted);YText(theirs,size,number=true,color=t.muted)}
                }
            }
        }
    }
}

/** One line shared by two people: solid against hairline in print, two hatchings in pencil. */
@Composable private fun ShareLine(share:Float,modifier:Modifier) {
    val t=LocalYohaku.current
    Canvas(modifier) {
        val cut=size.width*share
        if(t.id=="journal") {
            fun hatch(from:Float,to:Float,color:Color,lean:Float)=clipRect(from,0f,to,size.height) {
                var x=from-size.height;while(x<to+size.height){drawLine(color,Offset(x,size.height),Offset(x+lean*size.height,0f),1.3.dp.toPx());x+=5.dp.toPx()}
            }
            hatch(0f,cut,t.accent,.7f);hatch(cut,size.width,t.warm,-.7f)
            drawRect(t.line,style=Stroke(1.dp.toPx()))
        }else {
            drawLine(t.line,Offset(0f,size.height/2),Offset(size.width,size.height/2),1.dp.toPx())
            if(share>0)drawRect(t.accent,Offset(0f,size.height*.2f),Size(cut,size.height*.6f))
            if(share<1)drawRect(t.warm,Offset(cut,size.height*.2f),Size(size.width-cut,size.height*.6f))
        }
        drawLine(t.ink,Offset(cut.coerceIn(1f,size.width-1f),0f),Offset(cut.coerceIn(1f,size.width-1f),size.height),1.5.dp.toPx())
    }
}

/** Original cupDrawing from themes.js. Fill represents the pair's relative contributions. */
@Composable private fun FriendCup(fill:Float,color:Color) {
    val surface=LocalYohaku.current.surface
    Canvas(Modifier.size(46.dp)) {
        val scale=size.width/90f
        with(drawContext.canvas){save();scale(scale,scale)
            drawOval(androidx.compose.ui.geometry.Rect(9f,70f,75f,84f),Paint().apply{this.color=Color(0x14604a3a)})
            fun path(d:String)=Path().apply{addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toPath())}
            val cup=path("M16 30h49v27a21 21 0 0 1-21 21h-7a21 21 0 0 1-21-21Z")
            drawPath(cup,Paint().apply{this.color=surface})
            if(fill>0f) {
                save()
                clipPath(cup)
                val surfaceY=78f-48f*fill.coerceIn(0f,1f)
                drawRect(androidx.compose.ui.geometry.Rect(16f,surfaceY,65f,78f),Paint().apply{this.color=color.copy(alpha=.4f)})
                restore()
            }
            val stroke=Paint().apply{this.color=color;style=PaintingStyle.Stroke;strokeWidth=1.3f;strokeCap=StrokeCap.Round;strokeJoin=StrokeJoin.Round}
            drawPath(cup,stroke);drawPath(path("M65 34h8c19 0 19 28 0 28h-8M30 9c-7 8 6 8 0 16m15-17c-7 8 6 8 0 16"),stroke)
            restore()
        }
    }
}
