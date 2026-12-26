package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.domain.model.EntryKind
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

internal data class LedgerFilter(val id:String,val label:String,val onRemove:()->Unit)

/** One type at a time, always readable without opening anything. */
@Composable internal fun LedgerTypeChips(type:String,onSelect:(String)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("ledger-types").selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf("ALL" to word("全部","すべて"),"EXPENSE" to word("支出","支出"),"INCOME" to word("收入","収入"),"TRANSFER" to word("转账","振替"),"REFUND" to word("退款","返金")).forEach{(id,label)->
            YRadioChip(label,type==id,{onSelect(id)},Modifier.testTag("ledger-type-$id"))
        }
    }
}

/** The number says how many filters are in effect, so a folded panel never hides that the list is filtered. */
@Composable internal fun LedgerFilterButton(count:Int,open:Boolean,onToggle:()->Unit) {
    val t=LocalYohaku.current
    val state=if(open)word("已展开","展開中") else word("已收起","折りたたみ")
    val label=word("筛选","絞り込み")+if(count>0)" $count" else ""
    val frame=when(t.id){
        "journal"->Modifier.rotate(-1f).background(if(count>0)Color(0xffdde5dc)else Color(0xfff3ecd8)).drawBehind{drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=paperDash()))}
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0xffd9c4a0),Offset(0f,2.dp.toPx()),size,androidx.compose.ui.geometry.CornerRadius(13.dp.toPx()))}.background(if(count>0)Color(0xffead5b2)else Color(0xfff7ecd8),RoundedCornerShape(13.dp))
        else->Modifier.drawBehind{drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),if(count>0)2.dp.toPx()else 1.dp.toPx())}
    }
    Row(Modifier.testTag("ledger-filters").semantics{stateDescription=state}.clickable(role=Role.Button,onClick=onToggle).then(frame).heightIn(min=44.dp).padding(horizontal=if(t.id=="magazine")4.dp else 12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        YText(label,if(t.id=="journal")14 else 13,color=if(count>0)t.accent else t.ink,weight=if(count>0)FontWeight.Medium else FontWeight.Normal);OpenMark(open)
    }
}

/** Filters in effect, each removable by itself. */
@Composable internal fun LedgerFilterChips(filters:List<LedgerFilter>,onClear:(()->Unit)?) {
    FlowRow(Modifier.fillMaxWidth().testTag("ledger-filter-chips"),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(2.dp),itemVerticalAlignment=Alignment.CenterVertically) {
        filters.forEach{f->
            val remove=word("移除筛选 ${f.label}","絞り込み ${f.label} を解除")
            YActionChip(f.label+"  ×",true,f.onRemove,Modifier.testTag("ledger-filter-${f.id}").semantics{contentDescription=remove})
        }
        if(onClear!=null&&filters.size>1)YLink(word("清除筛选","絞り込みを解除"),onClear,Modifier.testTag("ledger-clear-filters"),arrow=false,haptic=Haptic.Select)
    }
}
