package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/**
 * Heading of one block inside a page: the content's own name, an optional [info], and at most one link.
 * [afterFrame]: a boxed block (card, note) ends right above; magazine then needs the room a closing rule used to give.
 */
@Composable internal fun ThemeSection(title:String,link:String="",onClick:(()->Unit)?=null,info:String?=null,pageGap:Int=15,previousBottomPadding:Int=0,linkTag:String="section-link",afterFrame:Boolean=false){
    val t=LocalYohaku.current
    val marginTop=if(t.id=="magazine")if(afterFrame)40 else 23 else 20
    val trailing=12-pageGap
    Column(Modifier.fillMaxWidth().layout{measurable,constraints->
        val p=measurable.measure(constraints)
        layout(p.width,(p.height+trailing.dp.roundToPx()).coerceAtLeast(0)){p.placeRelative(0,0)}
    }.padding(top=(marginTop-pageGap-previousBottomPadding).coerceAtLeast(0).dp)){
        val measurer=rememberTextMeasurer()
        val density=LocalDensity.current
        val size=t.type.section
        val titleWidth=measurer.measure(title,TextStyle(fontFamily=t.body,fontSize=size.sp,fontWeight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal),softWrap=false).size.width+
            with(density){(if(t.id=="journal")24.sp.toPx() else if(t.id=="objects")16.dp.toPx() else 0f)+(if(info==null)0f else 26.dp.toPx())}
        val linkWidth=measurer.measure(link,TextStyle(fontFamily=t.body,fontSize=sectionLinkSize(t).sp),softWrap=false).size.width+with(density){18.dp.toPx()}
        BoxWithConstraints(Modifier.fillMaxWidth().testTag("section-heading").then(if(t.id=="journal")Modifier.drawBehind{
            drawLine(t.line,Offset(0f,this.size.height-.5.dp.toPx()),Offset(this.size.width,this.size.height-.5.dp.toPx()),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())))
        }.padding(bottom=10.dp) else Modifier)) {
            val wrapLink=onClick!=null&&titleWidth+linkWidth+with(density){10.dp.toPx()}>constraints.maxWidth
            if(wrapLink)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                SectionTitle(title,info,Modifier.fillMaxWidth())
                SectionLink(link,onClick!!,Modifier.align(Alignment.End),linkTag)
            }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                SectionTitle(title,info,Modifier.weight(1f))
                if(onClick!=null)SectionLink(link,onClick,tag=linkTag)
            }
        }
    }
}

/** A short ink stroke above the title, an inked star, or a leather tab: each theme's own way to open a block. */
@Composable private fun SectionTitle(title:String,info:String?,modifier:Modifier) {
    val t=LocalYohaku.current
    Column(modifier) {
        if(t.id=="magazine")Box(Modifier.padding(bottom=9.dp).size(24.dp,2.dp).background(t.ink).testTag("section-stroke"))
        Row(verticalAlignment=Alignment.CenterVertically) {
            when(t.id) {
                "journal"->YText("✳",17,Modifier.clearAndSetSemantics{}.padding(end=7.dp).testTag("section-star"),color=t.warm,lineHeightMultiplier=1.4f)
                "objects"->Box(Modifier.padding(end=8.dp).size(8.dp,14.dp).testTag("section-tab").rotate(-8f).background(androidx.compose.ui.graphics.Color(0xffbb8c63),RoundedCornerShape(3.dp,3.dp,6.dp,6.dp)))
            }
            YText(title,t.type.section,Modifier.weight(1f,fill=false).testTag("section-title").semantics{heading()},weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.45f,cssLineBox=true)
            info?.let{YInfo(title,it,Modifier.padding(start=2.dp))}
        }
    }
}

private fun sectionLinkSize(t:ThemeStyle)=if(t.id=="journal")t.type.label else t.type.label+1

@Composable private fun SectionLink(link:String,onClick:()->Unit,modifier:Modifier=Modifier,tag:String="section-link") {
    val t=LocalYohaku.current
    Row(modifier.testTag(tag).clickable(role=Role.Button,onClick=onClick).padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically) {
        YText(link,sectionLinkSize(t),color=t.muted,lineHeightMultiplier=1.45f,cssLineBox=true)
        YIcon("arrow",Modifier.size(15.dp),t.muted)
    }
}
