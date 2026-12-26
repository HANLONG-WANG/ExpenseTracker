package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.haptics.LocalHaptics
import com.yohaku.expensetracker.ui.theme.*

/** Wordless marks used by lists and menus; whoever shows one gives the control its accessible name. */
@Composable internal fun YMark(name:String,modifier:Modifier=Modifier,tint:Color=LocalYohaku.current.ink)=YIcon(name,modifier,tint,if(name=="more")3f else 1.6f)

/** An applied condition, taken off by tapping it. */
@Composable internal fun YConditionChip(label:String,onRemove:()->Unit,modifier:Modifier=Modifier) {
    val spoken=word("移除筛选：$label","絞込を解除：$label")
    YActionChip("$label ×",true,onRemove,modifier.semantics{contentDescription=spoken})
}

/** Rows of [YListRow]: ruled lines on paper, separate little tiles for objects. */
@Composable internal fun YList(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) =
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp),content=content)

/** Text actions at the end of a list row include their side padding in the touch target. */
internal val LocalListTrailing=staticCompositionLocalOf{false}

/**
 * One line of a list, tappable as a whole. [value] is the figure the row is about, [note] what qualifies it, [status] a state that must stay visible.
 * [openLabel] is read by a screen reader in place of the arrow.
 */
@Composable internal fun YListRow(title:String,modifier:Modifier=Modifier,value:String="",note:String="",status:String="",leading:(@Composable ()->Unit)?=null,trailing:(@Composable ()->Unit)?=null,dim:Boolean=false,
    valueColor:Color=LocalYohaku.current.ink,openLabel:String?=null,arrow:Boolean=true,onClick:(()->Unit)?=null,below:(@Composable ColumnScope.()->Unit)?=null) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val stacked=LocalConfiguration.current.screenWidthDp<=330||LocalDensity.current.fontScale>1.2f
    val shape=RoundedCornerShape(14.dp)
    val frame=when(t.id) {
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0x20c6aa80),Offset(0f,3.dp.toPx()),size,CornerRadius(14.dp.toPx()))}.background(if(dim)Color(0xfff6eddc) else t.surface,shape).border(1.dp,Color(0xffebdcc1),shape).padding(start=13.dp)
        "journal"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash())}
        else->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
    }
    val ink=if(dim)t.muted else t.ink
    Row(modifier.fillMaxWidth().then(frame),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).then(if(onClick!=null)Modifier.clickable(role=Role.Button,onClickLabel=openLabel,onClick=onClick) else Modifier).heightIn(min=52.dp).padding(top=11.dp,bottom=11.dp,end=if(trailing==null&&objects)13.dp else 0.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            leading?.invoke()
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                YText(title,if(journal)16 else 14,color=ink,weight=if(objects)FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=1.4f,maxLines=2,overflow=TextOverflow.Ellipsis)
                if(stacked&&value.isNotEmpty())YText(value,if(journal)19 else 17,number=true,color=if(dim)t.muted else valueColor,lineHeightMultiplier=1.3f)
                if(note.isNotEmpty())YText(note,if(journal)13 else 12,color=t.muted,lineHeightMultiplier=1.45f)
                if(status.isNotEmpty())YText(status,if(journal)13 else 12,color=t.warm,lineHeightMultiplier=1.45f)
                below?.invoke(this)
            }
            if(!stacked&&value.isNotEmpty())YText(value,if(journal)19 else 17,number=true,color=if(dim)t.muted else valueColor,lineHeightMultiplier=1.3f)
            if(onClick!=null&&arrow)YMark("next",Modifier.size(14.dp),if(journal)t.warm else t.muted)
        }
        if(trailing!=null)CompositionLocalProvider(LocalListTrailing provides true,content=trailing)
    }
}
