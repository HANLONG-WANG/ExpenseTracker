package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.ui.theme.LocalYohaku

/** Inside an action row: the primary action's width modifier (fills the rest of its line). */
internal val LocalActionRow = staticCompositionLocalOf<Modifier?> { null }

/** Lets an action of a [YActionRow] take what is left of its line; primary buttons get it from [LocalActionRow]. */
internal object FillActionLine:ParentDataModifier {
    override fun Density.modifyParentData(parentData:Any?):Any=this@FillActionLine
}

/**
 * Keep each action at its natural width; wrap whole actions on narrow screens.
 * Lines break on the full label width: FlowRow would count a weighted button as one character wide and squeeze it into a column.
 * [menu] is the ⋯ mark, always at the end of the first line however the actions wrap.
 */
@Composable fun YActionRow(menu:@Composable ()->Unit={},content:@Composable ()->Unit) {
    val gap=when(LocalYohaku.current.id){"journal"->10.dp;"objects"->12.dp;else->8.dp}
    Layout(listOf({CompositionLocalProvider(LocalActionRow provides FillActionLine,content=content)},menu),Modifier.fillMaxWidth()) {(actions,menus),constraints->
        val space=gap.roundToPx()
        val mark=menus.firstOrNull()?.measure(Constraints())
        val reserved=mark?.let{it.width+space}?:0
        val natural=actions.map{it.maxIntrinsicWidth(Constraints.Infinity)}
        val full=if(constraints.hasBoundedWidth)constraints.maxWidth else natural.sumOf{it+space}+reserved
        val lines=mutableListOf(mutableListOf<Int>())
        fun room()=if(lines.size==1)full-reserved else full
        var used=0
        natural.forEachIndexed {i,width->
            if(lines.last().isNotEmpty()&&used+width>room()){lines+=mutableListOf<Int>();used=0}
            lines.last()+=i;used+=width+space
        }
        val rows=lines.mapIndexed {row,line->
            val room=if(row==0)full-reserved else full
            val filling=line.count{actions[it].parentData==FillActionLine}
            val spare=(room-line.sumOf{natural[it]}-space*(line.size-1)).coerceAtLeast(0)
            line.map{i->
                val width=natural[i].coerceAtMost(room)
                actions[i].measure(if(actions[i].parentData==FillActionLine)Constraints.fixedWidth(width+spare/filling)else Constraints(maxWidth=width))
            }
        }
        val heights=rows.mapIndexed{row,line->maxOf(line.maxOfOrNull{it.height}?:0,if(row==0)mark?.height?:0 else 0)}
        layout(full,heights.sum()+space*(rows.size-1)) {
            var y=0
            rows.forEachIndexed {row,line->
                var x=0
                line.forEach{it.placeRelative(x,y+(heights[row]-it.height)/2);x+=it.width+space}
                if(row==0)mark?.let{it.placeRelative(full-it.width,y+(heights[row]-it.height)/2)}
                y+=heights[row]+space
            }
        }
    }
}
