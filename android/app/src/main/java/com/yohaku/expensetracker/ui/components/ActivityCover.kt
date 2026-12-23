package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

/** Opening of an activity page: what it cost so far against its budget. The name is already the page heading. [onBudget] sets one when there is none. */
@Composable internal fun ActivityCover(a:ActivitySummary,onBudget:(()->Unit)?=null) {
    val t=LocalYohaku.current
    val cover=Modifier.fillMaxWidth().testTag("activity-cover")
    val label=if(a.excluded)word("不计入月预算","月予算に含めない") else word("计入月预算","月予算に含む")
    @Composable fun tag(color:Color,modifier:Modifier) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
            YText(label,if(t.id=="journal")13 else 12,modifier,color=color,lineHeightMultiplier=1.4f)
            YInfo(label,if(a.excluded)word("这个活动的消费不占用各月预算和分类预算，但仍会出现在分析和资产里。","このシーンの支出は各月の予算とカテゴリ予算に数えませんが、分析と資産には反映されます。")
                else word("这个活动的消费同时算在发生当月的预算里。","このシーンの支出は、利用した月の予算にも数えます。"))
        }
    }
    @Composable fun budget(color:Color=t.muted) {
        a.budget?.let{BudgetTrack(a.spent.minor,it.minor,if(t.id=="magazine")1 else 14,height=if(t.id=="magazine")8 else null);ActivityBudgetFigures(a,color)}
        if(a.budget==null&&onBudget!=null)YLink(word("设置预算","予算を設定"),onBudget,Modifier.testTag("activity-set-budget"))
    }
    val status=if(a.ended)" · "+word("已结束","終了") else ""
    when(t.id) {
        "magazine"->Column(cover.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),2.dp.toPx());drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            YText(a.dates+status,12,number=true,color=t.muted)
            Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){YText(word("已花","支出"),13);YText(a.spent.display(),39,number=true,lineHeightMultiplier=1.15f)}
                TripArtwork(Modifier.size(72.dp,64.dp))
            }
            budget()
            tag(t.accent,Modifier)
        }
        "journal"->Box(cover.padding(top=8.dp).rotate(-.6f).background(Color(0xfffff8e7)).border(1.dp,t.line).drawBehind{
            var y=32.dp.toPx();while(y<size.height){drawLine(Color(0x13718695),Offset(0f,y),Offset(size.width,y),1.dp.toPx());y+=32.dp.toPx()}
        }) {
            Box(Modifier.align(Alignment.TopCenter).offset(y=(-8).dp).size(88.dp,17.dp).rotate(-3f).background(Color(0x80d6bf86)))
            Column(Modifier.fillMaxWidth().padding(start=18.dp,end=18.dp,top=22.dp,bottom=18.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment=Alignment.Top) {
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){YText(a.dates+status,15,color=t.warm,number=true);YText(word("已花","支出"),15,color=t.muted)}
                    TripArtwork(Modifier.size(104.dp,62.dp))
                }
                YText(a.spent.display(),41,Modifier.rotate(-1.5f),number=true,color=t.accent,lineHeightMultiplier=1.15f)
                budget()
                tag(t.warm,Modifier.rotate(-2f).border(1.dp,t.warm).padding(horizontal=9.dp,vertical=4.dp))
            }
        }
        else->{
            val shape=RoundedCornerShape(17.dp,17.dp,31.dp,27.dp)
            Box(cover.padding(top=14.dp).drawBehind{drawRoundRect(Color(0x29a6b28b),Offset(0f,5.dp.toPx()),cornerRadius=CornerRadius(25.dp.toPx()))}.background(Color(0xffe2e7d2),shape).border(1.dp,Color(0xffd1d8c2),shape)) {
                SuitcaseHandle(Modifier.align(Alignment.TopCenter).offset(y=(-14).dp).size(64.dp,15.dp),Color(0xffafb995))
                Column(Modifier.fillMaxWidth().padding(start=18.dp,end=18.dp,top=20.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically){YText(a.dates+status,13,Modifier.weight(1f),number=true,color=Color(0xff66744f));TripArtwork(Modifier.size(84.dp,54.dp))}
                    Column(Modifier.fillMaxWidth().background(Color(0xfffff9e8),RoundedCornerShape(12.dp)).padding(horizontal=14.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        YText(word("已花","支出"),13,color=Color(0xff66744f))
                        YText(a.spent.display(),39,number=true,color=Color(0xff5f6d49),lineHeightMultiplier=1.15f)
                        budget(Color(0xff7d8265))
                    }
                    tag(Color(0xfffffbed),Modifier.rotate(-2f).background(Color(0xff7f8d60),RoundedCornerShape(6.dp)).padding(horizontal=10.dp,vertical=4.dp))
                }
            }
        }
    }
}
