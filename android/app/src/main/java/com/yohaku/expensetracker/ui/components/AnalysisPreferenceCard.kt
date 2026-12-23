package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.haptics.*
import com.yohaku.expensetracker.ui.theme.*

/** One module on one line: shown or not, its name, a look at it, pinned first, and a handle to move it. */
@Composable internal fun AnalysisPreferenceRow(id:String,title:String,chosen:Boolean,pinned:Boolean,previewing:Boolean,onChoose:(Boolean)->Unit,onPreview:()->Unit,onPin:(Boolean)->Unit,handle:(@Composable ()->Unit)?=null,preview:@Composable ColumnScope.()->Unit) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)15.dp else 0.dp)
    val frame=when(t.id) {
        "journal"->Modifier.background(if(chosen)Color(0xfff6f3e0) else t.bg).drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=paperDash());if(pinned)drawRect(Color(0x90d6bf86),Offset(size.width*.42f,-5.dp.toPx()),Size(48.dp.toPx(),11.dp.toPx()))}
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0x26ccb491),Offset(0f,3.dp.toPx()),cornerRadius=CornerRadius(15.dp.toPx()))}.background(if(chosen)Color(0xffefe2c9) else Color(0xfffff8e8),shape).border(1.dp,Color(0xffe4ceaa),shape)
        else->Modifier.background(t.bg).drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx());if(pinned)drawLine(t.ink,Offset(0f,8.dp.toPx()),Offset(0f,size.height-8.dp.toPx()),3.dp.toPx())}
    }
    Column(Modifier.fillMaxWidth().testTag("analysis-custom-card-$id").then(frame).padding(start=if(t.id=="magazine")8.dp else 10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).testTag("analysis-module-$id").toggleable(chosen,role=Role.Checkbox,onValueChange={haptics.perform(if(it)Haptic.ToggleOn else Haptic.ToggleOff);onChoose(it)}).heightIn(min=54.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
                val checkShape=if(journal)RoundedCornerShape(2.dp,1.dp,3.dp,1.dp) else RoundedCornerShape(if(objects)6.dp else 0.dp)
                Box(Modifier.size(19.dp).then(if(journal)Modifier.rotate(-4f) else Modifier).background(if(chosen&&!journal)if(objects)Color(0xffb67551) else t.ink else t.surface,checkShape).border(1.dp,if(objects)Color(0xffc8ae86) else if(journal)t.accent else t.ink,checkShape),contentAlignment=Alignment.Center) {
                    if(chosen)YMark("check",Modifier.size(if(journal)21.dp else 14.dp),if(journal)t.warm else t.surface)
                }
                YText(title,if(journal)17 else 14,Modifier.weight(1f),color=if(chosen)t.ink else t.muted,lineHeightMultiplier=1.35f)
            }
            YIconButton("eye",word("预览$title","${title}をプレビュー"),onPreview,Modifier.testTag("analysis-preview-$id").semantics{selected=previewing},if(previewing)t.warm else t.accent)
            if(chosen) {
                YIconButton("tack",if(pinned)word("取消置顶$title","${title}の固定を解除") else word("置顶$title","${title}を先頭に固定"),{haptics.perform(if(pinned)Haptic.ToggleOff else Haptic.ToggleOn);onPin(!pinned)},Modifier.testTag("analysis-pin-$id").semantics{selected=pinned},if(pinned)t.warm else t.muted)
                handle?.invoke()
            }
        }
        if(previewing)Column(Modifier.fillMaxWidth().padding(top=6.dp,bottom=14.dp,end=10.dp).testTag("analysis-preview-content"),verticalArrangement=Arrangement.spacedBy(12.dp),content=preview)
    }
}
