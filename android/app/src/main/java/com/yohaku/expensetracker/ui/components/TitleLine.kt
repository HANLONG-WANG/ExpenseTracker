package com.yohaku.expensetracker.ui.components

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A title with one [action] at its right. An action that would push the title out of its single line goes below it, still at the right;
 * one no wider than [staysBeside], such as an icon button, never moves. [under] is drawn right below the title and shares the band of a
 * moved action.
 */
@Composable internal fun TitleWithAction(modifier:Modifier,gap:Dp,belowGap:Dp,action:(@Composable ()->Unit)?,staysBeside:Dp=0.dp,under:@Composable ()->Unit={},title:@Composable ()->Unit) {
    val slots:List<@Composable ()->Unit> =listOf(title,action?:{},under)
    Layout(slots,modifier) {(titles,actions,marks),constraints->
        val width=constraints.maxWidth
        val loose=constraints.copy(minWidth=0,minHeight=0)
        val link=actions.firstOrNull()?.measure(loose)
        val beside=width-(link?.let{it.width+gap.roundToPx()}?:0)
        val below=link!=null&&link.width>staysBeside.roundToPx()&&titles.single().maxIntrinsicWidth(Constraints.Infinity)>beside
        val heading=titles.single().measure(loose.copy(maxWidth=(if(below)width else beside).coerceAtLeast(0)))
        val mark=marks.firstOrNull()?.measure(loose)
        val line=if(link==null||below)heading.height else maxOf(heading.height,link.height)
        val linkTop=if(below)line+belowGap.roundToPx() else 0
        layout(width,maxOf(line+(mark?.height?:0),if(below)linkTop+link.height else 0)) {
            fun middle(p:Placeable)=(line-p.height)/2
            heading.placeRelative(0,middle(heading))
            link?.let{it.placeRelative(width-it.width,if(below)linkTop else middle(it))}
            mark?.placeRelative(0,line)
        }
    }
}

/** A heading that breaks between words when it needs a second line. Its semantics keep the plain [title]. */
@Composable internal fun HeadingText(title:String,size:Int,modifier:Modifier=Modifier,weight:FontWeight,lineHeightMultiplier:Float,letterSpacing:Float=0f,cssLineBox:Boolean=false,maxLines:Int=Int.MAX_VALUE) {
    WholeWords(title,modifier,heading=true) {shown,quiet,onLayout->
        YText(shown,size,quiet,letterSpacing=letterSpacing,weight=weight,lineHeightMultiplier=lineHeightMultiplier,cssLineBox=cssLineBox,maxLines=maxLines,overflow=TextOverflow.Ellipsis,onTextLayout=onLayout)
    }
}
