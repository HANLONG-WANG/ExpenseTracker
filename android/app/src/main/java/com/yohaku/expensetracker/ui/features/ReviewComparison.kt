package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

internal fun md(value:String)=LocalDate.parse(value).let{"${it.monthValue}/${it.dayOfMonth}"}

@Composable internal fun ReviewWarning(text:String,modifier:Modifier=Modifier) {
    val t=LocalYohaku.current
    when(t.id) {
        "objects"->Row(modifier.fillMaxWidth().background(Color(0xffffe4c6),RoundedCornerShape(12.dp)).padding(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            YText("ⓘ",15,color=t.warm);YText(text,13)
        }
        "journal"->Column(modifier.padding(vertical=6.dp)){
            YText(word("注意","注意"),13,Modifier.rotate(-3f).background(Color(0xfff7df8b)).padding(horizontal=12.dp),bold=true)
            YText(text,14)
        }
        else->Column(modifier.padding(vertical=6.dp)){YText(word("注意","注意"),15,bold=true);YText(text,13)}
    }
}

@Composable internal fun ReviewComparison(left:String,right:String,
    leftTitle:String=word("原件","原本"),rightTitle:String=word("账本","帳簿"),receipt:Boolean=false){
    val t=LocalYohaku.current
    val narrow=LocalConfiguration.current.screenWidthDp<360
    val journal=t.id=="journal"
    val magazine=t.id=="magazine"
    @Composable fun side(first:Boolean,modifier:Modifier) {
        val card=if(t.id=="objects")Modifier.background(if(first)Color(0xfff4dcc7)else Color.White,RoundedCornerShape(12.dp)).padding(10.dp) else Modifier
        Column(modifier.then(card)){
            YText(if(first)leftTitle else rightTitle,12,if(journal)Modifier.background(Color(0xffeddba8)).padding(horizontal=6.dp)else Modifier,bold=true)
            ExpandableSource(if(first)left else right,lines=6,size=14)
        }
    }
    Column(Modifier.fillMaxWidth().testTag("review-comparison").padding(vertical=6.dp)){
        if(magazine)Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
        if(narrow||journal){
            side(true,Modifier.fillMaxWidth())
            if(!receipt)YText("⇄",15,Modifier.align(Alignment.CenterHorizontally),color=t.warm)
            side(false,Modifier.fillMaxWidth())
        }else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            side(true,Modifier.weight(1f))
            if(magazine)Box(Modifier.fillMaxHeight().width(1.dp).background(t.line))
            else if(!receipt)YText("⇄",15,Modifier.align(Alignment.CenterVertically))
            side(false,Modifier.weight(1f))
        }
        if(magazine)Box(Modifier.fillMaxWidth().height(1.dp).background(t.line))
    }
}
