package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

/** The figure of one analysis group and the period and record count behind it. */
@Composable internal fun AnalysisDetailCover(amount:String,note:String) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val frame=if(t.id=="objects")Modifier else Modifier.drawBehind{drawLine(if(journal)t.line else t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=if(journal)paperDash() else null)}
    Column(Modifier.fillMaxWidth().testTag("analysis-detail-cover").then(frame).padding(bottom=12.dp)) {
        YText(amount,t.type.number,Modifier.testTag("analysis-detail-net"),number=true,color=if(journal)t.accent else t.ink,lineHeightMultiplier=1.35f)
        YText(note,if(journal)14 else 12,color=t.muted)
    }
}

/** Children of a category as filters over the records below them; [items] are id, name and amount. */
@Composable internal fun AnalysisChildFilter(items:List<Triple<String?,String,String>>,current:String?,onSelect:(String?)->Unit) =
    FlowRow(Modifier.fillMaxWidth().testTag("analysis-children").selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        items.forEach{(id,name,money)->YRadioChip(listOf(name,money).filter{it.isNotEmpty()}.joinToString(" "),id==current,{onSelect(id)},Modifier.testTag("analysis-child-${id?:"ALL"}"))}
    }
