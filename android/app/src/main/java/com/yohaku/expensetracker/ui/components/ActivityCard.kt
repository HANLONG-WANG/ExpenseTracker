package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.theme.*

/** What an activity shows wherever it appears: its days, what was spent, and the budget when there is one. */
internal data class ActivitySummary(val name:String,val start:String,val end:String,val spent:Money,val budget:Money?,val excluded:Boolean,val ended:Boolean,val deleted:Boolean=false) {
    val dates=(if(start.take(4)==end.take(4))start.replace('-','.')+" – "+end.substring(5).replace('-','.') else (start+" – "+end).replace('-','.'))
    val left=budget?.let{Money(it.currency,it.minor-spent.minor)}
}

/** "预算 ¥X" on the left, what is left (or over) on the right. */
@Composable internal fun ActivityBudgetFigures(a:ActivitySummary,color:Color=LocalYohaku.current.muted) {
    val t=LocalYohaku.current
    val budget=a.budget?:return
    val left=a.left!!
    val over=left.minor<0
    val size=if(t.id=="journal")15 else 13
    val remainder=when {
        over->word("超支 ","超過 ")
        a.ended||a.deleted->word("结余 ","残額 ")
        else->word("还能花 ","使える額 ")
    }
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(2.dp)) {
        YText((if(a.deleted)word("原预算 ","元の予算 ")else word("预算 ","予算 "))+budget.display(),size,Modifier.padding(end=8.dp),number=true,color=color)
        YText(remainder+Money(left.currency,kotlin.math.abs(left.minor)).display(),size+1,number=true,color=if(over)t.warm else if(t.id=="objects")Color(0xff6f5638) else t.ink)
    }
}

/** An open activity: a column opener, a pasted page, a suitcase. */
@Composable internal fun ActivityCard(a:ActivitySummary,onOpen:()->Unit,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val budgetNote=if(a.excluded)word("不计入月预算","月予算に含めない") else word("计入月预算","月予算に含む")
    @Composable fun title(size:Int) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            YText(a.name,size,Modifier.weight(1f,fill=false),lineHeightMultiplier=1.3f,maxLines=2,overflow=TextOverflow.Ellipsis)
            YMark("next",Modifier.size(16.dp),t.ink)
        }
    }
    val open=modifier.testTag("activity-card").clickable(role=Role.Button,onClickLabel=word("打开${a.name}","${a.name}を開く"),onClick=onOpen)
    when(t.id) {
        "magazine"->Column(Modifier.fillMaxWidth().then(open).drawBehind{drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(top=3.dp,bottom=13.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                    title(26)
                    YText(a.dates+" · "+budgetNote,12,color=t.muted,lineHeightMultiplier=1.6f)
                }
                Box(Modifier.background(Color(0xffe7ecde)).padding(6.dp)){TripArtwork(Modifier.size(60.dp,52.dp))}
            }
            Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(word("已花","支出"),12,Modifier.padding(bottom=6.dp),color=t.muted);YText(a.spent.display(),34,number=true)
            }
            a.budget?.let{BudgetTrack(a.spent.minor,it.minor,1,height=6);ActivityBudgetFigures(a)}
        }
        "journal"->Box(Modifier.fillMaxWidth().padding(top=10.dp,bottom=3.dp).rotate(-.6f).then(open).background(t.surface).border(1.dp,Color(0xffded2b8))) {
            Box(Modifier.align(Alignment.TopCenter).offset(y=(-10).dp).size(86.dp,20.dp).rotate(-4f).background(Color(0x84b3bba7)))
            Column(Modifier.padding(start=16.dp,end=16.dp,top=15.dp,bottom=13.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment=Alignment.Top) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        YText(a.dates,14,number=true,color=t.warm)
                        title(27)
                        YText(budgetNote,13,color=t.muted)
                    }
                    TripArtwork(Modifier.size(68.dp,54.dp).rotate(-2f))
                }
                Row(Modifier.fillMaxWidth().padding(top=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){YText(word("已花","支出"),15);YText(a.spent.display(),32,number=true,color=t.accent)}
                a.budget?.let{BudgetTrack(a.spent.minor,it.minor,12);ActivityBudgetFigures(a)}
            }
        }
        else->{
            val shape=RoundedCornerShape(17.dp,17.dp,23.dp,23.dp)
            Box(Modifier.fillMaxWidth().padding(top=20.dp,bottom=10.dp).then(open).background(Color(0xffe4ba85),shape).border(1.dp,Color(0xffcfa471),shape).drawBehind{
                for(x in listOf(13.dp.toPx(),size.width-20.dp.toPx()))drawRoundRect(Color(0x45bd8e5d),Offset(x,18.dp.toPx()),Size(7.dp.toPx(),size.height-31.dp.toPx()),CornerRadius(5.dp.toPx()))
            }) {
                SuitcaseHandle(Modifier.align(Alignment.TopCenter).offset(y=(-19).dp).fillMaxWidth(.34f).height(20.dp),Color(0xffbe9564))
                for(alignment in listOf(Alignment.BottomStart,Alignment.BottomEnd))Box(Modifier.align(alignment).padding(horizontal=29.dp).offset(y=8.dp).size(15.dp,10.dp).background(Color(0xff98704c),RoundedCornerShape(3.dp)))
                Column(Modifier.fillMaxWidth().padding(start=25.dp,end=25.dp,top=14.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){title(23);YText(budgetNote,12,color=Color(0xff7b5632))}
                        TripArtwork(Modifier.size(66.dp,52.dp))
                    }
                    Column(Modifier.fillMaxWidth().rotate(-1f).background(Color(0xfffff7e5),RoundedCornerShape(8.dp)).border(1.dp,Color(0xffe5d5b7),RoundedCornerShape(8.dp)).padding(horizontal=12.dp,vertical=9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        YText(a.dates,12,number=true,color=Color(0xff8b7452))
                        Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(8.dp)){YText(word("已花","支出"),12,Modifier.padding(bottom=5.dp),color=Color(0xff8b7452));YText(a.spent.display(),28,number=true)}
                        a.budget?.let{BudgetTrack(a.spent.minor,it.minor,14);ActivityBudgetFigures(a,Color(0xff8b7452))}
                    }
                }
            }
        }
    }
}

@Composable internal fun SuitcaseHandle(modifier:Modifier,color:Color)=Canvas(modifier) {
    val e=2.5.dp.toPx();val r=9.dp.toPx()
    val p=Path().apply{moveTo(e,size.height);lineTo(e,r);quadraticTo(e,e,r,e);lineTo(size.width-r,e);quadraticTo(size.width-e,e,size.width-e,r);lineTo(size.width-e,size.height)}
    drawPath(p,color,style=Stroke(5.dp.toPx()))
}

/** Every other activity: a line in the index, a taped ticket stub, a luggage tag. */
@Composable internal fun ActivityRow(a:ActivitySummary,onOpen:()->Unit,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    val open=modifier.testTag("activity-row").clickable(role=Role.Button,onClickLabel=word("打开${a.name}","${a.name}を開く"),onClick=onOpen)
    val ink=if(a.ended)t.muted else t.ink
    val month=a.start.substring(5,7).toInt().toString()+word("月","月")
    val day=a.start.takeLast(2).toInt().toString()
    @Composable fun body(modifier:Modifier) {
        Column(modifier,verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(a.name,if(t.id=="journal")17 else 15,Modifier.weight(1f),color=ink,weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal,maxLines=2,overflow=TextOverflow.Ellipsis,lineHeightMultiplier=1.35f)
                YMark("next",Modifier.size(14.dp),ink)
            }
            YText(a.dates,if(t.id=="journal")14 else 12,number=true,color=ink)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(if(a.ended)word("最终支出","最終支出")else word("已花","支出"),12,color=ink)
                YText(a.spent.display(),if(t.id=="journal")20 else 17,number=true,color=ink)
            }
            a.budget?.let{budget->BudgetTrack(a.spent.minor,budget.minor,if(t.id=="magazine")1 else 14,height=4);ActivityBudgetFigures(a)}
        }
    }
    when(t.id) {
        "magazine"->Row(Modifier.fillMaxWidth().then(open).heightIn(min=60.dp).padding(vertical=14.dp),horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.width(42.dp),horizontalAlignment=Alignment.Start){YText(day,22,number=true,color=ink,lineHeightMultiplier=1.1f);YText(month,11,color=t.muted,lineHeightMultiplier=1.3f)}
            body(Modifier.weight(1f))
        }
        "journal"->Row(Modifier.fillMaxWidth().padding(vertical=7.dp).then(open).height(IntrinsicSize.Min).drawBehind{
            // A stub: a notched edge between the date and the rest, held down by one strip of tape.
            val cut=62.dp.toPx();val notch=5.dp.toPx()
            val stub=Path().apply{moveTo(0f,0f);lineTo(cut-notch,0f);quadraticTo(cut,notch*1.6f,cut+notch,0f);lineTo(size.width,0f);lineTo(size.width,size.height);lineTo(cut+notch,size.height);quadraticTo(cut,size.height-notch*1.6f,cut-notch,size.height);lineTo(0f,size.height);close()}
            drawPath(stub,Color(0xfffff8e7));drawPath(stub,Color(0xffd6c9a8),style=Stroke(1.dp.toPx()))
            drawLine(Color(0xffd6c9a8),Offset(cut,notch*2),Offset(cut,size.height-notch*2),1.dp.toPx(),pathEffect=paperDash())
            drawRect(if(a.ended)Color(0x66c9c3b3) else Color(0x84b3bba7),Offset(-3.dp.toPx(),8.dp.toPx()),Size(20.dp.toPx(),9.dp.toPx()))
        }.padding(vertical=13.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.width(62.dp),horizontalAlignment=Alignment.CenterHorizontally){YText(day,24,number=true,color=if(a.ended)t.muted else t.warm,lineHeightMultiplier=1.1f);YText(month,12,color=t.muted,lineHeightMultiplier=1.3f)}
            body(Modifier.weight(1f).padding(horizontal=14.dp))
        }
        else->Row(Modifier.fillMaxWidth().padding(vertical=5.dp).then(open).drawBehind{
            // Luggage tag: cut corners around a punched hole on its left end.
            val cut=16.dp.toPx();val hole=Offset(15.dp.toPx(),size.height/2)
            val tag=Path().apply{moveTo(cut,0f);lineTo(size.width-10.dp.toPx(),0f);quadraticTo(size.width,0f,size.width,10.dp.toPx());lineTo(size.width,size.height-10.dp.toPx());quadraticTo(size.width,size.height,size.width-10.dp.toPx(),size.height);lineTo(cut,size.height);lineTo(0f,size.height-cut);lineTo(0f,cut);close()}
            drawPath(tag,if(a.ended)Color(0xffeee7d7) else Color(0xffdfe3cb));drawPath(tag,if(a.ended)Color(0xffdcd0b6) else Color(0xffc2caa6),style=Stroke(1.dp.toPx()))
            drawCircle(Color(0xfffffaf0),5.dp.toPx(),hole);drawCircle(Color(0xffb08a5b),5.dp.toPx(),hole,style=Stroke(1.5.dp.toPx()))
        }.heightIn(min=62.dp).padding(start=30.dp,end=14.dp,top=12.dp,bottom=12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.background(Color(0xfffff6dc),RoundedCornerShape(7.dp)).padding(horizontal=8.dp,vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally){YText(month,11,color=Color(0xff8a7046),lineHeightMultiplier=1.2f);YText(day,19,number=true,color=Color(0xff8a7046),lineHeightMultiplier=1.15f)}
            body(Modifier.weight(1f))
        }
    }
}
