package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

/** A ticket, a stamped note, or an editorial figure below the page title. */
@Composable internal fun ActivityCover(a:ActivitySummary,onBudget:(()->Unit)?=null) {
    val t=LocalYohaku.current
    val journal=t.id=="journal"
    val objects=t.id=="objects"
    val ink=if(objects)Color(0xff495d3e)else t.ink
    val paper=when {
        objects->Modifier.background(Color(0xfffff9e9),RoundedCornerShape(16.dp))
            .border(1.dp,Color(0xffe3d4b9),RoundedCornerShape(16.dp)).padding(horizontal=17.dp,vertical=12.dp)
        journal->Modifier.padding(top=5.dp).rotate(-.45f).background(Color(0xfffffbef))
            .border(1.dp,t.line).padding(horizontal=14.dp,vertical=8.dp)
        else->Modifier.padding(top=2.dp)
    }
    var expanded by rememberSaveable{mutableStateOf(false)}
    val label=(if(a.deleted)word("原先","元は") else "")+
        if(a.excluded)word("不计入月预算","月予算に含めない")else word("计入月预算","月予算に含む")
    val status=if(a.ended&&!a.deleted)word(" · 已结束"," · 終了")else ""
    val spent=when {
        a.deleted->word("原支出","元の支出")
        a.ended->word("最终支出","最終支出")
        else->word("已花","支出")
    }
    Column(Modifier.fillMaxWidth().testTag("activity-cover").then(paper),verticalArrangement=Arrangement.spacedBy(if(journal)3.dp else 6.dp)) {
        YText(a.dates+status,if(journal)15 else 13,if(journal)Modifier.rotate(-1f).border(1.dp,t.warm).padding(horizontal=6.dp,vertical=2.dp)else Modifier,color=if(journal)t.warm else ink,number=true)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                YText(spent,if(journal)15 else 13,color=ink)
                YText(a.spent.display(),if(objects)32 else 36,number=true,color=if(journal)t.accent else ink,lineHeightMultiplier=1.15f)
            }
            TripArtwork(Modifier.size(if(journal)84.dp else 72.dp,52.dp).rotate(if(journal)-3f else 0f))
        }
        if(objects)Spacer(Modifier.fillMaxWidth().height(8.dp).drawBehind{
            val y=size.height/2
            drawLine(t.line,Offset(0f,y),Offset(size.width,y),1.dp.toPx(),pathEffect=paperDash())
            for(x in listOf(-17.dp.toPx(),size.width+17.dp.toPx()))drawCircle(t.bg,6.dp.toPx(),Offset(x,y))
        })
        a.budget?.let{
            BudgetTrack(a.spent.minor,it.minor,if(t.id=="magazine")1 else 12,height=5)
            ActivityBudgetFigures(a,ink)
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            val description=word("${label}说明","${label}の説明")
            Row(Modifier.weight(1f,fill=false).testTag("info-$label").then(if(a.deleted)Modifier else Modifier.semantics{contentDescription=description}.clickable(role=Role.Button){expanded=!expanded}).heightIn(min=32.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                YText(label,if(journal)14 else 12,Modifier.weight(1f,fill=false),color=if(objects)ink else t.accent)
                if(!a.deleted)Box(Modifier.size(22.dp),contentAlignment=Alignment.Center){InfoMark(false)}
            }
            if(onBudget!=null)YLink(if(a.budget==null)word("设置预算","予算を設定") else word("调整预算","予算を変更"),onBudget,Modifier.testTag("activity-set-budget"))
        }
        if(expanded&&!a.deleted)YText(if(a.excluded)word("这个活动的消费不占用各月预算和分类预算，但仍会出现在分析和资产里。","このシーンの支出は各月の予算とカテゴリ予算に数えませんが、分析と資産には反映されます。")
            else word("这个活动的消费同时算在发生当月的预算里。","このシーンの支出は、利用した月の予算にも数えます。"),t.type.label,color=ink)
    }
}
