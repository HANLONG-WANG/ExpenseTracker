package com.yohaku.expensetracker.ui.components

import com.yohaku.expensetracker.ui.haptics.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.*
import com.yohaku.expensetracker.ui.theme.*

/** Options only: the highlighted trigger right above already names the field, so [displayLabel] is spoken, not drawn. The journal scrolls with its enclosing form. `columns`>1 lays short options (e.g. accounts) out as a grid. [unavailable] options stay listed with their reason. */
@Composable internal fun <T> ThemedSelectMenu(label:String,selected:T,options:List<Pair<T,String>>,onSelect:(T)->Unit,modifier:Modifier=Modifier,displayLabel:String=label,columns:Int=1,unavailable:Map<T,String> = emptyMap(),numbered:Boolean=true){
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)19.dp else 0.dp)
    Box(modifier.fillMaxWidth().padding(top=if(journal)16.dp else if(objects)10.dp else 12.dp).then(if(journal)Modifier.rotate(-.5f) else Modifier)){
        Box(Modifier.matchParentSize().offset(x=if(objects)0.dp else 3.dp,y=if(t.id=="magazine")3.dp else 4.dp).background(if(objects)Color(0x26c6ab80) else if(journal)Color(0x12927850) else t.soft,shape))
        val border=if(objects)Modifier else Modifier.drawBehind{
            drawRect(if(journal)Color(0xffb6b39a) else t.ink,topLeft=Offset(.5.dp.toPx(),.5.dp.toPx()),size=androidx.compose.ui.geometry.Size(size.width-1.dp.toPx(),size.height-1.dp.toPx()),style=Stroke(1.dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null))
        }
        val scroll=if(journal)Modifier else Modifier.heightIn(max=if(objects)250.dp else 210.dp).verticalScroll(rememberScrollState())
        Column(Modifier.fillMaxWidth().testTag("select-menu-frame").semantics{paneTitle=displayLabel}.selectableGroup().background(if(objects)Color(0xfffff9ed) else if(journal)Color(0xfffff8e4) else t.surface,shape).then(border).then(scroll).padding(horizontal=if(objects)12.dp else 13.dp,vertical=if(objects)12.dp else if(journal)8.dp else 1.dp)){
            @Composable fun option(i:Int,id:T,name:String,modifier:Modifier){
                val chosen=id==selected
                val itemShape=RoundedCornerShape(10.dp)
                val reason=unavailable[id]
                Box(modifier.testTag("select-option-$label-$i").selectable(chosen,enabled=reason==null,role=Role.RadioButton,onClick={haptics.perform(Haptic.Select);onSelect(id)})){
                    if(objects)Box(Modifier.matchParentSize().offset(y=2.dp).background(Color(0x0fd6b991),itemShape))
                    Row(Modifier.fillMaxSize().then(if(objects)Modifier.background(Color(0xfff2e7d4),itemShape) else Modifier).padding(horizontal=if(objects)10.dp else 0.dp,vertical=if(objects||journal)12.dp else 14.dp),horizontalArrangement=Arrangement.spacedBy(if(objects)0.dp else if(columns>1)8.dp else 10.dp),verticalAlignment=Alignment.CenterVertically){
                        if(journal||!objects&&numbered)YText(if(journal)if(chosen)"✓" else "□" else (i+1).toString().padStart(2,'0'),if(journal)18 else 12,if(journal)Modifier.width(with(LocalDensity.current){18.sp.toDp()}) else Modifier,color=if(journal)t.accent else t.muted,number=!journal,lineHeightMultiplier=if(journal)26f/18 else 14f/12,cssLineBox=true,fontStyle=if(journal)FontStyle.Normal else FontStyle.Italic)
                        Column(Modifier.weight(1f)){
                            YText(name,if(journal)15 else 13,color=if(reason!=null)t.muted else if(chosen&&t.id=="magazine")t.accent else t.ink,lineHeightMultiplier=if(journal)21f/15 else 18f/13,cssLineBox=true)
                            if(reason!=null)YText(reason,t.type.label,color=t.warm,lineHeightMultiplier=1.4f)
                            if(chosen&&t.id=="magazine")Box(Modifier.padding(top=2.dp).fillMaxWidth().height(1.dp).background(t.accent))
                        }
                        if(objects)Box(Modifier.padding(start=if(columns>1)6.dp else 0.dp).size(15.dp).background(if(chosen)t.primaryFill else Color(0xfffff9ed),CircleShape).border(1.dp,if(chosen)t.accent else Color(0xff98754f),CircleShape).then(if(chosen)Modifier.drawBehind{drawCircle(Color(0xfffff9ed),radius=size.minDimension/2-2.5.dp.toPx(),style=Stroke(3.dp.toPx()))} else Modifier))
                    }
                }
            }
            val rows=options.withIndex().chunked(columns.coerceAtLeast(1))
            rows.forEachIndexed{r,row->
                if(columns<=1)row.single().let{(i,o)->option(i,o.first,o.second,Modifier.fillMaxWidth())}
                // Grid cells share a row height; magazine/journal split cells with a column rule, objects keeps separate cards.
                else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(if(objects)6.dp else 0.dp)){
                    (0 until columns).forEach{c->
                        val cell=row.getOrNull(c)
                        if(c>0&&!objects&&cell!=null)ColumnRule(if(journal)t.line else t.ink,journal)
                        val inset=Modifier.weight(1f).fillMaxHeight().then(if(objects)Modifier else Modifier.padding(start=if(c>0)10.dp else 0.dp,end=if(c<columns-1)10.dp else 0.dp))
                        if(cell!=null)option(cell.index,cell.value.first,cell.value.second,inset) else Spacer(inset)
                    }
                }
                if(!objects&&r!=rows.lastIndex)MenuRule(t.line,journal)
                if(objects&&r!=rows.lastIndex)Spacer(Modifier.height(6.dp))
            }
        }
        if(journal)Box(Modifier.align(Alignment.TopEnd).offset(x=(-22).dp,y=(-8).dp).size(39.dp,16.dp).rotate(9f).background(Color(0x7dc6c3a5)))
    }
}

@Composable private fun MenuRule(color:Color,dashed:Boolean){
    Canvas(Modifier.fillMaxWidth().height(1.dp)){drawLine(color,Offset(0f,.5.dp.toPx()),Offset(size.width,.5.dp.toPx()),1.dp.toPx(),pathEffect=if(dashed)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null)}
}

@Composable private fun ColumnRule(color:Color,dashed:Boolean){
    Canvas(Modifier.fillMaxHeight().padding(vertical=8.dp).width(1.dp)){drawLine(color,Offset(.5.dp.toPx(),0f),Offset(.5.dp.toPx(),size.height),1.dp.toPx(),pathEffect=if(dashed)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null)}
}
