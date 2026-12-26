package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.theme.*

internal data class AnalysisListItem(val id:String,val name:String,val money:String,val count:Int,val share:Float=0f,val percent:String="—",val icon:String="bag",val categoryIcon:String?=null)

/** Largest categories first; the tail folds into one line that says how many and how much. */
@Composable internal fun AnalysisCategoryList(items:List<AnalysisListItem>,restMoney:(List<AnalysisListItem>)->String,onOpen:((String)->Unit)?) {
    val t=LocalYohaku.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    var all by rememberSaveable{mutableStateOf(false)}
    val limit=6
    val shown=if(all||items.size<=limit+1)items else items.take(limit)
    val rest=items.drop(shown.size)
    @Composable fun note(item:AnalysisListItem)=YText("${item.percent} · ${item.count} "+word("笔","件"),if(t.id=="journal")13 else 12,color=t.muted,lineHeightMultiplier=1.4f)
    @Composable fun glyph(item:AnalysisListItem,modifier:Modifier) {
        if(item.categoryIcon!=null)CategoryGlyph(item.categoryIcon,modifier,categoryIconTint(item.categoryIcon).second,1.7f) else YIcon(item.icon,modifier,if(t.id=="objects")Color(0xffa88961) else t.accent)
    }
    fun Modifier.open(item:AnalysisListItem)=testTag("analysis-category-${item.id}").then(if(onOpen!=null)Modifier.clickable(role=Role.Button){onOpen(item.id)}else Modifier)
    @Composable fun more() {
        if(items.size<=limit+1)return
        val label=if(all)word("收起分类","カテゴリを折りたたむ")else word("其余 ${rest.size} 类","ほか ${rest.size} カテゴリ")
        YListRow(label,Modifier.testTag("analysis-category-more").clickable(role=Role.Button){all=!all},
            value=if(all)"" else restMoney(rest),trailing={YMark(if(all)"up" else "down",Modifier.padding(horizontal=6.dp).size(14.dp),t.muted)})
    }
    when(t.id) {
        "magazine"->Column(Modifier.fillMaxWidth().testTag("analysis-category-list")) {
            shown.forEachIndexed{index,item->Column(Modifier.fillMaxWidth().open(item).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    YText((index+1).toString().padStart(2,'0'),15,Modifier.width(22.dp),number=true,color=t.muted)
                    Column(Modifier.weight(1f)){YText(item.name,15,weight=FontWeight.Medium,lineHeightMultiplier=1.4f);note(item)}
                    YText(item.money,21,number=true,lineHeightMultiplier=1.3f)
                }
                SpendMeter(item.share,Modifier.padding(start=34.dp),index)
            }}
            more()
        }
        "journal"->Column(Modifier.fillMaxWidth().testTag("analysis-category-list").rotate(-.3f).background(Color(0xfffff8e7)).border(1.dp,t.line).padding(horizontal=15.dp,vertical=8.dp)) {
            shown.forEachIndexed{index,item->Column(Modifier.fillMaxWidth().open(item).padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                    glyph(item,Modifier.size(22.dp).rotate(-3f))
                    Column(Modifier.weight(1f)){YText(item.name,17,lineHeightMultiplier=1.35f);note(item)}
                    YText(item.money,21,number=true,lineHeightMultiplier=1.3f)
                }
                SpendMeter(item.share,index=index)
            }}
            more()
        }
        else->Column(Modifier.fillMaxWidth().testTag("analysis-category-list").padding(top=10.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(17.dp)) {
            shown.chunked(2).forEachIndexed{line,row->Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                row.forEachIndexed{column,item->
                    val index=line*2+column;val shape=RoundedCornerShape(9.dp,9.dp,24.dp,21.dp);val side=if(narrow)12.dp else 16.dp
                    Box(Modifier.weight(1f).fillMaxHeight().open(item).drawBehind{drawRoundRect(Color(0x2dc6aa80),Offset(0f,4.dp.toPx()),cornerRadius=CornerRadius(17.dp.toPx()))}.background(listOf(Color(0xffecd8b0),Color(0xffe4e8d4),Color(0xffe8d9c8))[index%3],shape).padding(start=side,end=side,top=22.dp,bottom=16.dp)) {
                        Box(Modifier.align(Alignment.TopCenter).offset(y=(-27).dp).fillMaxWidth(.52f).height(14.dp).background(Color(0xfffff8e6),RoundedCornerShape(5.dp)))
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){glyph(item,Modifier.size(22.dp));YText(item.name,14,Modifier.weight(1f),weight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis,lineHeightMultiplier=1.35f)}
                            YText(item.money,if(narrow)20 else 22,number=true,lineHeightMultiplier=1.3f)
                            SpendMeter(item.share,index=index)
                            note(item)
                        }
                    }
                }
                if(row.size==1)Spacer(Modifier.weight(1f))
            }}
            more()
        }
    }
}

/** Two-column index, numbered notebook lines, one long till receipt. The first eight, then all on request. */
@Composable internal fun AnalysisMerchantList(items:List<AnalysisListItem>,onOpen:((String)->Unit)?) {
    val t=LocalYohaku.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    var all by rememberSaveable{mutableStateOf(false)}
    val shown=if(all||items.size<=9)items else items.take(8)
    @Composable fun note(item:AnalysisListItem)=YText("${item.percent} · ${item.count} "+word("笔","件"),if(t.id=="journal")13 else 12,color=t.muted,lineHeightMultiplier=1.4f)
    fun Modifier.open(item:AnalysisListItem)=testTag("analysis-merchant-${item.id}").then(if(onOpen!=null)Modifier.clickable(role=Role.Button){onOpen(item.id)}else Modifier)
    @Composable fun more(modifier:Modifier=Modifier) {
        if(items.size>9)Box(modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
            YLink(if(all)word("收起商户","お店を折りたたむ")else word("展开全部 ${items.size} 家","${items.size} 店をすべて表示"),{all=!all},Modifier.testTag("analysis-merchant-more"))
        }
    }
    when(t.id) {
        "magazine"->Column(Modifier.fillMaxWidth().testTag("analysis-merchant-list"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            val gap=if(narrow)12.dp else 18.dp
            if(shown.size==1) {
                val item=shown.single()
                Column(Modifier.fillMaxWidth().open(item).padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)){YText(item.name,14,weight=FontWeight.Medium);note(item)}
                        YText(item.money,21,number=true,lineHeightMultiplier=1.3f)
                    }
                    SpendMeter(item.share,index=0)
                }
            }else shown.chunked(2).forEachIndexed{line,row->Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(gap)) {
                row.forEachIndexed{column,item->Column(Modifier.weight(1f).fillMaxHeight().open(item).padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    SpendMeter(item.share,index=line*2+column)
                    YText(item.name,14,Modifier.padding(top=4.dp),weight=FontWeight.Medium,lineHeightMultiplier=1.45f,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    YText(item.money,21,number=true,lineHeightMultiplier=1.3f);note(item)
                }}
                if(row.size==1)Spacer(Modifier.weight(1f))
            }}
            more()
        }
        "journal"->Column(Modifier.fillMaxWidth().testTag("analysis-merchant-list")) {
            shown.forEachIndexed{index,item->Column(Modifier.fillMaxWidth().open(item).padding(vertical=11.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(if(narrow)7.dp else 10.dp)) {
                    YText((index+1).toString().padStart(2,'0'),14,Modifier.widthIn(min=22.dp).testTag("analysis-merchant-index-$index").alignByBaseline(),number=true,color=t.warm)
                    YText(item.name,16,Modifier.weight(1f).alignByBaseline())
                    YText(item.money,if(narrow)17 else 19,Modifier.alignByBaseline(),number=true)
                }
                Row(Modifier.padding(start=32.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){SpendMeter(item.share,Modifier.weight(1f),index);note(item)}
            }}
            more()
        }
        else->Column(Modifier.fillMaxWidth().testTag("analysis-merchant-list").drawBehind{drawRoundRect(Color(0x2dc6aa80),Offset(0f,4.dp.toPx()),cornerRadius=CornerRadius(18.dp.toPx()))}.background(Color(0xfffff8e7),RoundedCornerShape(18.dp,18.dp,7.dp,7.dp)).border(1.dp,Color(0xffe0c9a2),RoundedCornerShape(18.dp,18.dp,7.dp,7.dp)).drawBehind{drawLine(Color(0xffcdb18a),Offset(7.dp.toPx(),size.height),Offset(size.width-7.dp.toPx(),size.height),2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),3.dp.toPx())))}.padding(horizontal=18.dp,vertical=10.dp)) {
            shown.forEachIndexed{index,item->Column(Modifier.fillMaxWidth().open(item).drawBehind{if(index<shown.lastIndex)drawLine(Color(0xffddcaaa),Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))}.padding(vertical=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){YText(item.name,14,Modifier.weight(1f),weight=FontWeight.Medium,lineHeightMultiplier=1.4f);YText(item.money,18,number=true,lineHeightMultiplier=1.3f)}
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){SpendMeter(item.share,Modifier.weight(1f),index);note(item)}
            }}
            more()
        }
    }
}
