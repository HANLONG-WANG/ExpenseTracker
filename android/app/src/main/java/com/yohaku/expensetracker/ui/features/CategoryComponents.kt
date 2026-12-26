package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.yohaku.expensetracker.data.db.CategoryEntity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.yohaku.expensetracker.domain.category.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

internal data class CategoryShortcut(val id:String,val name:String,val path:String,val icon:String)
/** Favourites first, then recent ones, as icon tiles: a ruled index, stamped notes, buttons on a tray. */
@Composable internal fun CategoryShortcuts(title:String,choices:List<CategoryShortcut>,onChoose:(String)->Unit) {
    val t=LocalYohaku.current;val haptics=LocalHaptics.current
    val columns=if(LocalConfiguration.current.screenWidthDp<=360)3 else 4
    // Spread shortcuts over the minimum number of rows without stranding one tile on its own.
    val rowCount=(choices.size+columns-1)/columns
    Column(Modifier.fillMaxWidth().padding(bottom=7.dp).testTag("category-shortcuts"),verticalArrangement=Arrangement.spacedBy(10.dp)){
        YText(title,t.type.label,color=if(t.id=="journal")t.warm else t.muted)
        val tray=when(t.id){
            "objects"->Modifier.background(Color(0xffece4ce),RoundedCornerShape(18.dp)).padding(8.dp)
            "journal"->Modifier
            else->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}
        }
        Column(Modifier.fillMaxWidth().then(tray),verticalArrangement=Arrangement.spacedBy(if(t.id=="magazine")0.dp else 8.dp)) {
            repeat(rowCount){rowIndex->
                val base=choices.size/rowCount
                val extra=choices.size%rowCount
                val start=rowIndex*base+minOf(rowIndex,extra)
                val row=choices.subList(start,start+base+if(rowIndex<extra)1 else 0)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(if(t.id=="magazine")0.dp else 8.dp)) {
                    row.forEachIndexed{index,c->
                        val frame=when(t.id){
                            "magazine"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx());if(index>0)drawLine(t.line,Offset(0f,10.dp.toPx()),Offset(0f,size.height-10.dp.toPx()),1.dp.toPx())}
                            "journal"->Modifier.rotate(if((rowIndex+index)%2==0)-1f else .8f).background(Color(0xfff6e8bb)).drawBehind{drawRect(Color(0x66d5bd85),Offset(size.width/2-11.dp.toPx(),-3.dp.toPx()),androidx.compose.ui.geometry.Size(22.dp.toPx(),7.dp.toPx()))}
                            else->Modifier.drawBehind{drawRoundRect(Color(0xffd6c8a6),Offset(0f,2.dp.toPx()),size,androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()))}.background(Color(0xfffff9ea),RoundedCornerShape(12.dp))
                        }
                        Column(Modifier.weight(1f).fillMaxHeight().testTag("category-shortcut-${c.id}").semantics(mergeDescendants=true){contentDescription=c.path}.clickable(role=Role.Button){haptics.perform(Haptic.Select);onChoose(c.id)}.then(frame).heightIn(min=66.dp).padding(horizontal=4.dp,vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterVertically)) {
                            CategoryIconBadge(c.icon,CategoryBadge.SMALL)
                            YText(c.name,t.type.label+if(t.id=="journal")1 else 0,Modifier.clearAndSetSemantics{},textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis,lineHeightMultiplier=1.3f)
                        }
                    }
                    if(rowCount==1)repeat(columns-row.size){Spacer(Modifier.weight(1f))}
                }
            }
        }
    }
}

@Composable internal fun CategoryChoice(name:String,onClick:()->Unit,modifier:Modifier=Modifier,icon:String=DEFAULT_CATEGORY_ICON) {
    val t=LocalYohaku.current;val haptics=LocalHaptics.current
    val frame=if(t.id=="objects")Modifier.background(Color(0xfffff9ea),RoundedCornerShape(11.dp)).padding(horizontal=11.dp,vertical=14.dp) else Modifier.padding(start=if(t.id=="magazine")0.dp else 12.dp,end=12.dp,top=16.dp,bottom=16.dp)
    Column(modifier.clickable(role=Role.Button,onClick={haptics.perform(Haptic.Select);onClick()})){
        Row(Modifier.fillMaxWidth().then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            CategoryIconBadge(icon,if(t.id=="magazine")CategoryBadge.ROW else CategoryBadge.SMALL)
            YText(name,when(t.id){"journal"->18;"objects"->13;else->14},Modifier.weight(1f),weight=FontWeight.Medium,lineHeightMultiplier=when(t.id){"journal"->26f/18;"objects"->19f/13;else->20f/14},cssLineBox=true)
        }
        if(t.id!="objects")CategoryRule(t.line,t.id=="journal")
    }
}

@Composable internal fun CategoryGroup(name:String,children:List<Pair<String,String>>,open:Boolean,onToggle:()->Unit,onParent:()->Unit,onChild:(String)->Unit,onAdd:()->Unit,id:String?=null,icon:String=DEFAULT_CATEGORY_ICON,iconOf:(String)->String={DEFAULT_CATEGORY_ICON}) {
    val t=LocalYohaku.current;val haptics=LocalHaptics.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    val frame=when(t.id){
        "journal"->Modifier.background(Color(0xfffff8e4)).drawBehind{drawRect(t.line,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))}.padding(1.dp)
        "objects"->Modifier.background(Color(0xffece4ce),RoundedCornerShape(16.dp))
        else->Modifier
    }
    val state=if(open)word("已展开","展開中")else word("已收起","折りたたみ")
    val size=children.size
    val count=word("$size 个子分类","子カテゴリ $size 件")
    Column(Modifier.fillMaxWidth().testTag("category-group-$id").then(frame)){
        // Leaf and parent roots share one header row so icons and names stay in the same columns.
        Row(Modifier.fillMaxWidth().testTag(if(children.isEmpty())"category-leaf-$id" else "category-group-trigger-$id").semantics{if(children.isNotEmpty())stateDescription=state}.clickable(role=Role.Button,onClick={if(children.isEmpty())haptics.perform(Haptic.Select);onToggle()}).padding(horizontal=if(t.id=="magazine")0.dp else if(narrow)10.dp else 14.dp,vertical=if(narrow)14.dp else 16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(narrow)8.dp else 12.dp)){
            CategoryIconBadge(icon)
            YText(name,if(t.id=="journal")if(narrow)18 else 19 else if(narrow)14 else 15,Modifier.weight(1f),weight=FontWeight.Medium,lineHeightMultiplier=if(t.id=="journal")if(narrow)26f/18 else 27f/19 else if(narrow)20f/14 else 21f/15,cssLineBox=true)
            if(children.isNotEmpty()) {
                YText(size.toString(),12,Modifier.then(if(t.id=="objects")Modifier.background(Color(0xfffff6e4),RoundedCornerShape(6.dp)).padding(horizontal=8.dp,vertical=3.dp) else Modifier).semantics{contentDescription=count},number=true,color=t.muted)
                OpenMark(open)
            }
        }
        if(open&&children.isNotEmpty()){
            if(t.id=="journal")CategoryRule(t.line,true)
            val inset=if(t.id=="magazine")Modifier.padding(start=26.dp).drawBehind{drawLine(t.line,Offset.Zero,Offset(0f,this.size.height),1.dp.toPx())}.padding(start=17.dp,end=14.dp,bottom=16.dp) else Modifier.padding(start=14.dp,end=14.dp,bottom=16.dp)
            Column(Modifier.fillMaxWidth().then(inset),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 0.dp)){
                CategoryChoice(word("$name（不细分）","$name（内訳なし）"),onParent,Modifier.fillMaxWidth().testTag("category-parent-choice-$id"),icon)
                if(t.id=="objects"&&!narrow)children.chunked(2).forEach{row->
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){row.forEach{(childId,label)->CategoryChoice(label,{onChild(childId)},Modifier.weight(1f).testTag("category-child-$childId"),iconOf(childId))};if(row.size==1)Spacer(Modifier.weight(1f))}
                } else children.forEach{(childId,label)->CategoryChoice(label,{onChild(childId)},Modifier.fillMaxWidth().testTag("category-child-$childId"),iconOf(childId))}
                CategoryAddChild(onAdd)
            }
        }
        if(t.id=="magazine")CategoryRule(t.line,false)
    }
}

/** Creating is the rare way out of the list: an open line, a torn slip, an empty slot. */
@Composable internal fun CategoryNewEntry(label:String,onClick:()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id){
        "journal"->Modifier.rotate(.4f).drawBehind{drawRect(t.warm,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx()))))}
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0xffc3a676),style=androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx()))),cornerRadius=androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()))}
        else->Modifier.drawBehind{drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(),3.dp.toPx())))}
    }
    Row(Modifier.fillMaxWidth().padding(vertical=4.dp).testTag("category-new").then(frame).clickable(role=Role.Button,onClick=onClick).heightIn(min=52.dp).padding(horizontal=if(t.id=="magazine")0.dp else 14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        YText("＋",18,color=t.accent);YText(label,if(t.id=="journal")17 else 14,color=t.accent)
    }
}

@Composable internal fun <T> CategoryChildGrid(children: List<T>, cell: @Composable (T) -> Unit) {
    for (pair in children.chunked(2)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (child in pair) {
                Box(Modifier.weight(1f)) { cell(child) }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

/** One row to edit a category and one star to pin it among the shortcuts. */
@Composable internal fun CategoryManageGroup(root:CategoryEntity,children:List<CategoryEntity>,onEdit:(CategoryEntity)->Unit,onFavorite:(CategoryEntity)->Unit,onAdd:()->Unit,first:Boolean=false,iconOf:(String)->String={DEFAULT_CATEGORY_ICON}) {
    val t=LocalYohaku.current
    val frame=when(t.id){
        "journal"->Modifier.background(Color(0xfffff8e4)).drawBehind{drawRect(t.line,style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))))}.padding(1.dp)
        "objects"->Modifier.drawBehind{drawRoundRect(Color(0xffdbd2bd),topLeft=Offset(0f,3.dp.toPx()),size=size,cornerRadius=androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()))}.background(Color(0xffece4ce),RoundedCornerShape(16.dp))
        else->Modifier
    }
    Column(Modifier.fillMaxWidth().testTag("category-manage-group-${root.id}").then(frame)){
        // Magazine groups are rows of one list: a hairline between groups, none above the first or below the last.
        if(t.id=="magazine"&&!first)CategoryRule(t.line,false)
        Row(Modifier.fillMaxWidth().padding(start=if(t.id=="magazine")0.dp else 16.dp,end=if(t.id=="magazine")0.dp else 8.dp),verticalAlignment=Alignment.CenterVertically){
            Row(Modifier.weight(1f).testTag("category-manage-parent-${root.id}").clickable(role=Role.Button){onEdit(root)}.heightIn(min=60.dp).padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                CategoryIconBadge(iconOf(root.id))
                YText(root.name,if(t.id=="journal")20 else 15,Modifier.weight(1f),weight=FontWeight.Medium,lineHeightMultiplier=if(t.id=="journal")29f/20 else 22f/15)
            }
            FavoriteStar(root,onFavorite)
        }
        val inset=if(t.id=="magazine")Modifier.padding(start=10.dp).drawBehind{drawLine(t.line,Offset.Zero,Offset(0f,size.height),1.dp.toPx())}.padding(start=18.dp) else Modifier.padding(start=if(t.id=="objects")12.dp else 30.dp,end=8.dp)
        Column(Modifier.fillMaxWidth().testTag("category-manage-children-${root.id}").then(inset).padding(bottom=10.dp),verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")6.dp else 0.dp)){
            children.forEach{c->
                Row(Modifier.fillMaxWidth().then(if(t.id=="objects")Modifier.background(Color(0xfffff7e8),RoundedCornerShape(11.dp)).padding(start=12.dp) else Modifier),verticalAlignment=Alignment.CenterVertically){
                    Row(Modifier.weight(1f).testTag("category-manage-child-${c.id}").clickable(role=Role.Button){onEdit(c)}.heightIn(min=48.dp).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        CategoryIconBadge(iconOf(c.id),CategoryBadge.SMALL)
                        YText(c.name,if(t.id=="journal")17 else 13,Modifier.weight(1f),lineHeightMultiplier=1.45f)
                    }
                    FavoriteStar(c,onFavorite)
                }
                if(t.id=="journal")CategoryRule(t.line,true)
            }
            CategoryAddChild(onAdd,"category-manage-add-${root.id}")
        }
    }
}

@Composable private fun FavoriteStar(c:CategoryEntity,onFavorite:(CategoryEntity)->Unit) {
    val t=LocalYohaku.current;val haptics=LocalHaptics.current
    val label=word("${c.name}，常用","${c.name}、よく使う")
    Box(Modifier.size(44.dp).testTag("category-favorite-${c.id}").semantics{contentDescription=label;selected=c.favorite}.clickable(role=Role.Checkbox){haptics.perform(if(c.favorite)Haptic.ToggleOff else Haptic.ToggleOn);onFavorite(c)},contentAlignment=Alignment.Center) {
        YText(if(c.favorite)"★" else "☆",if(t.id=="journal")22 else 19,Modifier.clearAndSetSemantics{},color=if(!c.favorite)t.muted else when(t.id){"journal"->t.warm;"objects"->Color(0xffc08a3e);else->t.ink},lineHeightMultiplier=1.2f)
    }
}

@Composable private fun CategoryRule(color:Color,dashed:Boolean) {
    Canvas(Modifier.fillMaxWidth().height(1.dp)){drawLine(color,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=if(dashed)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null)}
}

@Composable private fun CategoryAddChild(onClick:()->Unit,tag:String="category-add-child"){
    val t=LocalYohaku.current
    val size=if(t.id=="journal")15 else 12
    YText(word("＋ 添加二级分类","＋ 子カテゴリを追加"),size,Modifier.fillMaxWidth().testTag(tag).clickable(role=Role.Button,onClick=onClick).padding(horizontal=10.dp,vertical=14.dp),color=t.accent,lineHeightMultiplier=(if(t.id=="journal")21f else 16f)/size,cssLineBox=true)
}
