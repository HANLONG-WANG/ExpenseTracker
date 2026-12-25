package com.yohaku.expensetracker.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import kotlin.math.sign

/** Which items share a line when each keeps its whole width; [first] is the first line's room when something else sits on it. */
internal fun wholeLines(widths:List<Int>,gap:Int,room:Int,first:Int=room):List<List<Int>> {
    val lines=mutableListOf(mutableListOf<Int>())
    var used=0
    widths.forEachIndexed{i,width->
        if(lines.last().isNotEmpty()&&used+width>(if(lines.size==1)first else room)){lines+=mutableListOf<Int>();used=0}
        lines.last()+=i;used+=width+gap
    }
    return lines
}

/**
 * Exclusive choices side by side, none narrower than its label. [fill] shares each line equally, or by label width when an equal share
 * would break a label. What does not fit moves to the next line whole, and the lines are then 48dp high so neighbours do not share touches.
 * [separators] holds one mark for each gap; the one at a line break is left out.
 */
@Composable internal fun WholeChoices(modifier:Modifier,gap:Dp=0.dp,lineGap:Dp=gap,fill:Boolean=true,separators:@Composable ()->Unit={},options:@Composable ()->Unit) {
    Layout(listOf(options,separators),modifier) {(items,marks),constraints->
        val dividers=marks.map{it.measure(Constraints())}
        val space=gap.roundToPx()+(dividers.maxOfOrNull{it.width}?:0)
        val natural=items.map{it.maxIntrinsicWidth(Constraints.Infinity)}
        val full=if(constraints.hasBoundedWidth)constraints.maxWidth else natural.sum()+space*(items.size-1)
        val lines=wholeLines(natural,space,full)
        val rows=lines.map{line->
            val room=full-space*(line.size-1)
            val equal=line.all{natural[it]<=room/line.size}
            val spare=(if(equal)room else room-line.sumOf{natural[it]}).coerceAtLeast(0)
            // Rounded like weighted children of a Row, so equal tabs keep their exact edges.
            val part=(spare/line.size.toFloat()).roundToInt();var rest=spare-part*line.size
            line.map{item->
                val width=if(!fill)natural[item] else (if(equal)0 else natural[item])+part+rest.sign
                rest-=rest.sign
                val limit=width.coerceAtMost(full)
                items[item].measure(Constraints(minWidth=if(fill)limit else 0,maxWidth=limit,minHeight=if(lines.size>1)48.dp.roundToPx()else 0))
            }
        }
        val heights=rows.map{row->row.maxOfOrNull{it.height}?:0}
        val width=if(fill)full else rows.maxOf{row->row.sumOf{it.width}+space*(row.size-1)}.coerceAtLeast(constraints.minWidth)
        layout(width,heights.sum()+lineGap.roundToPx()*(rows.size-1)) {
            fun middle(height:Int,line:Int)=Alignment.CenterVertically.align(height,line)
            var y=0
            rows.forEachIndexed{r,row->
                var x=0
                row.forEachIndexed{i,item->
                    item.placeRelative(x,y+if(fill)heights[r]-item.height else middle(item.height,heights[r]))
                    x+=item.width
                    if(i<row.lastIndex){dividers.getOrNull(lines[r][i])?.let{it.placeRelative(x+(space-it.width)/2,y+middle(it.height,heights[r]))};x+=space}
                }
                y+=heights[r]+lineGap.roundToPx()
            }
        }
    }
}
