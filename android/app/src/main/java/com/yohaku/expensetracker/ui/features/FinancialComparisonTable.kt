package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yohaku.expensetracker.data.repository.ArrangementMoneyRow
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Each side describes its own obligations, never the account's actual debt balance. */
@Composable internal fun ArrangementRows(title:String,rows:List<ArrangementMoneyRow>,currency:Currency,remainingAfterRange:Long?=null,basisId:String="history",accountName:((String?)->String)?=null,remainingByRow:List<Long?>?=null,periodNumbers:List<Int>?=null,rowTag:((Int)->String)?=null) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val unknown=word("未知","不明")
    val ordered=rows.sortedBy{it.date}
    val canProject=remainingAfterRange!=null&&remainingAfterRange>=0&&ordered.all{it.principalMinor?.let{n->n>=0}==true}
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    val values=ordered.mapIndexed{i,row->listOf(row.principalMinor,row.feeMinor,row.totalMinor,
        if(remainingByRow!=null)remainingByRow[i]else if(canProject)ordered.drop(i+1).fold(remainingAfterRange!!){sum,next->Math.addExact(sum,next.principalMinor!!)}else null)}
    val remainingInfo=if(remainingByRow!=null)word("按这次试算得出，不是实际欠款。","今回の試算値で、実際の残債ではありません。")else if(canProject)word("按这份方案的未付金额推算，不是实际欠款。","このプランの未払額からの見積もりで、実際の残債ではありません。")
        else word("安排不完整或本金未知时无法推算，显示未知，不代表已结清。","予定が不完全、または元金が不明な場合は計算できません。完済という意味ではありません。")
    ThemeSection(title)
    if(ordered.isEmpty()) {YEmpty(word("没有列出的付款","支払予定はありません"),inline=true);return}
    val sameAccount=if(accountName==null)null else ordered.map{it.paymentAccountId}.distinct().singleOrNull()?.let(accountName)
    if(sameAccount!=null)YText(word("付款账户：","引落口座：")+sameAccount,t.type.label,color=t.muted)
    val headers=listOf(word("本金","元金"),word("费用","費用"),word("合计","合計"),word("期后本金","支払後元金"))
    val size=t.type.label
    val headerSize=t.type.label
    val measure=rememberTextMeasurer();val density=LocalDensity.current
    fun width(text:String,number:Boolean,fontSize:Int)=with(density){measure.measure(text,TextStyle(fontFamily=if(number)t.number else t.body,fontSize=fontSize.sp)).size.width.toDp()+2.dp}
    val dateWidth=maxOf(66.dp,ordered.maxOf{width(it.date,true,size)})
    val moneyWidth=maxOf(headers.maxOf{width(it,false,headerSize)}+24.dp,values.flatten().maxOf{width(amount(it),it!=null,size)})
    val shape=RoundedCornerShape(if(objects)13.dp else if(journal)0.dp else 4.dp)
    val frame=Modifier.border(1.dp,t.line,shape).clip(shape)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inset=8.dp
        val tableWidth=maxOf(maxWidth,dateWidth+moneyWidth*4+8.dp*4+inset*2)
        val scrolls=tableWidth>maxWidth
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            val scroll=rememberScrollState()
            // The table fades out on the side that still has columns to show.
            Column((if(scrolls)Modifier.graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}.drawWithContent{
                drawContent()
                val fade=(28.dp.toPx()/this.size.width).coerceAtMost(.5f)
                drawRect(Brush.horizontalGradient(0f to if(scroll.canScrollBackward)Color.Transparent else Color.Black,fade to Color.Black,1f-fade to Color.Black,1f to if(scroll.canScrollForward)Color.Transparent else Color.Black),blendMode=BlendMode.DstIn)
            }else Modifier).horizontalScroll(scroll).testTag("arrangement-table-scroll-$basisId")) {
                Column(Modifier.width(tableWidth).testTag("arrangement-table-$basisId").then(frame)) {
                    fun Modifier.rule(header:Boolean=false)=drawBehind {
                        val color=if(header&&!journal&&!objects)t.ink else t.line
                        drawLine(color,Offset(0f,this.size.height),Offset(this.size.width,this.size.height),if(header&&!journal&&!objects)2.dp.toPx()else 1.dp.toPx(),
                            pathEffect=if(journal||objects)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)
                    }
                    Row(Modifier.fillMaxWidth().background(t.soft).rule(true).padding(horizontal=inset,vertical=11.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        YText(word("付款日","支払日"),headerSize,Modifier.width(dateWidth),color=t.muted)
                        headers.forEachIndexed{column,name->Row(Modifier.weight(1f),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                            YText(name,headerSize,color=t.muted,textAlign=TextAlign.End)
                            if(column==headers.lastIndex)YInfo(name,remainingInfo)
                        }}
                    }
                    ordered.forEachIndexed{i,row->
                        if(accountName!=null&&sameAccount==null)YText(word("付款账户：","引落口座：")+accountName(row.paymentAccountId),t.type.label,Modifier.padding(horizontal=inset,vertical=4.dp),color=t.muted)
                        Row(Modifier.fillMaxWidth().testTag(rowTag?.invoke(i)?:"arrangement-row-$basisId-${row.date}-${ordered.take(i).count{it.date==row.date}}").rule().padding(horizontal=inset,vertical=11.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.width(dateWidth)) {
                                periodNumbers?.get(i)?.let{YText(word("第${it}期","第${it}回"),headerSize,color=t.muted)}
                                YText(row.date,size,number=true)
                            }
                            values[i].forEachIndexed{column,n->YText(amount(n),size,Modifier.weight(1f).testTag("arrangement-cell-$basisId-${row.date}-${ordered.take(i).count{it.date==row.date}}-${listOf("principal","fee","total","remaining")[column]}"),number=n!=null,textAlign=TextAlign.End)}
                        }
                    }
                }
            }
        }
    }
}
