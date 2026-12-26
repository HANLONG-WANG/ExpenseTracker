package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yohaku.expensetracker.data.repository.ArrangementMoneyRow
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.domain.model.Money
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** Both tables share column widths and scroll position, even when their payment counts differ. */
internal class ArrangementColumns(val rows:List<ArrangementMoneyRow>,val values:List<List<Long?>>,val scroll:ScrollState)

internal fun arrangementAmounts(ordered:List<ArrangementMoneyRow>,remaining:Long?,byRow:List<Long?>?=null):List<List<Long?>> {
    var left=remaining?.takeIf{it>=0&&byRow==null&&ordered.all{row->row.principalMinor?.let{n->n>=0}==true}}
    return ordered.indices.reversed().map{i->
        val row=ordered[i]
        val result=listOf(row.principalMinor,row.feeMinor,row.totalMinor,byRow?.get(i)?:left)
        if(i>0)left=left?.let{Math.addExact(it,requireNotNull(row.principalMinor))}
        result
    }.asReversed()
}

/** Each side describes its own obligations, never the account's actual debt balance. */
@Composable internal fun ArrangementRows(title:String,rows:List<ArrangementMoneyRow>,currency:Currency,remainingAfterRange:Long?=null,basisId:String="history",accountName:((String?)->String)?=null,remainingByRow:List<Long?>?=null,periodNumbers:List<Int>?=null,rowTag:((Int)->String)?=null,common:ArrangementColumns?=null) {
    val t=LocalYohaku.current
    val journal=t.id=="journal";val objects=t.id=="objects"
    val unknown=word("未知","不明")
    val ordered=rows.sortedBy{it.date}
    val canProject=remainingAfterRange!=null&&remainingAfterRange>=0&&ordered.all{it.principalMinor?.let{n->n>=0}==true}
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    val values=arrangementAmounts(ordered,remainingAfterRange,remainingByRow)
    val remainingInfo=if(remainingByRow!=null)word("按这次试算得出，不是实际欠款。","今回の試算値で、実際の残債ではありません。")else if(canProject)word("按这份方案的未付金额推算，不是实际欠款。","このプランの未払額からの見積もりで、実際の残債ではありません。")
        else word("安排不完整或本金未知时无法推算，显示未知，不代表已结清。","予定が不完全、または元金が不明な場合は計算できません。完済という意味ではありません。")
    val remainingLabel=word("期后本金","支払後元金")
    // The paired tables sit inside a disclosure. Reserve their narrower width for the amounts.
    val infoInTitle=common!=null&&ordered.isNotEmpty()
    ThemeSection(title,info=if(infoInTitle)"$remainingLabel · $remainingInfo"else null)
    if(ordered.isEmpty()) {YEmpty(word("没有列出的付款","支払予定はありません"),inline=true);return}
    val sameAccount=if(accountName==null)null else ordered.map{it.paymentAccountId}.distinct().singleOrNull()?.let(accountName)
    if(sameAccount!=null)YText(word("付款账户：","引落口座：")+sameAccount,t.type.label,color=t.muted)
    val headers=listOf(word("本金","元金"),word("费用","費用"),word("合计","合計"),remainingLabel)
    val size=maxOf(12,t.type.label)
    val headerSize=t.type.label
    val measure=rememberTextMeasurer();val density=LocalDensity.current
    fun width(text:String,number:Boolean,fontSize:Int)=measure.measure(text,TextStyle(fontFamily=if(number)t.number else t.body,fontSize=fontSize.sp)).size.width+with(density){2.dp.roundToPx()}
    val datePx=maxOf(with(density){66.dp.roundToPx()},(common?.rows?:ordered).maxOf{width(it.date,true,size)})
    val cells=headers.mapIndexed{column,header->
        val label=width(header,false,headerSize)+if(column==headers.lastIndex&&!infoInTitle)with(density){24.dp.roundToPx()}else 0
        maxOf(label,(common?.values?:values).maxOf{val n=it[column];width(amount(n),n!=null,size)})
    }
    val shape=RoundedCornerShape(if(objects)13.dp else if(journal)0.dp else 4.dp)
    val scroll=common?.scroll?:rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth().border(1.dp,t.line,shape).clip(shape)) {
        // Two date paddings, one gap per amount column and one trailing inset.
        // Budget in pixels so independently rounded cells cannot push the last one off screen.
        val gaps=cells.size+3
        val free=constraints.maxWidth-datePx-cells.sum()
        val insetPx=with(density){(free/gaps).coerceIn(3.dp.roundToPx(),8.dp.roundToPx())}
        val inset=with(density){insetPx.toDp()}
        val side=with(density){(datePx+insetPx*2).toDp()}
        val viewport=maxWidth
        val extra=(free-insetPx*gaps).coerceAtLeast(0)
        val widths=cells.mapIndexed{i,cell->
            val share=extra/cells.size+if(i<extra%cells.size)1 else 0
            with(density){(cell+share).toDp()}
        }
        // Offset only the row labels. The amounts scroll underneath the opaque date column.
        val pinned=Modifier.zIndex(1f).offset{IntOffset(scroll.value,0)}.width(side)
        fun Modifier.rule(header:Boolean=false)=drawBehind {
            val color=if(header&&!journal&&!objects)t.ink else t.line
            drawLine(color,Offset(0f,this.size.height),Offset(this.size.width,this.size.height),if(header&&!journal&&!objects)2.dp.toPx()else 1.dp.toPx(),
                pathEffect=if(journal||objects)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx()))else null)
        }
        Column(Modifier.horizontalScroll(scroll).testTag("arrangement-table-scroll-$basisId")) {
            Column(Modifier.testTag("arrangement-table-$basisId").background(t.surface)) {
                Row(Modifier.background(t.soft).rule(true).padding(end=inset,top=11.dp,bottom=11.dp),horizontalArrangement=Arrangement.spacedBy(inset)) {
                    YText(word("付款日","支払日"),headerSize,pinned.background(t.soft).heightIn(min=22.dp).padding(horizontal=inset),color=t.muted)
                    headers.forEachIndexed{column,name->Row(Modifier.width(widths[column]),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                        YText(name,headerSize,color=t.muted,textAlign=TextAlign.End)
                        if(column==headers.lastIndex&&!infoInTitle)YInfo(name,remainingInfo)
                    }}
                }
                val occurrences=mutableMapOf<String,Int>()
                ordered.forEachIndexed{i,row->
                    val index=occurrences[row.date]?:0
                    occurrences[row.date]=index+1
                    val key="$basisId-${row.date}-$index"
                    if(accountName!=null&&sameAccount==null)YText(word("付款账户：","引落口座：")+accountName(row.paymentAccountId),t.type.label,
                        Modifier.offset{IntOffset(scroll.value,0)}.width(viewport).padding(horizontal=inset,vertical=4.dp),color=t.muted)
                    Row(Modifier.testTag(rowTag?.invoke(i)?:"arrangement-row-$key").rule().padding(end=inset,top=11.dp,bottom=11.dp),horizontalArrangement=Arrangement.spacedBy(inset)) {
                        Column(pinned.background(t.surface).padding(horizontal=inset)) {
                            periodNumbers?.get(i)?.let{YText(word("第${it}期","第${it}回"),headerSize,color=t.muted)}
                            YText(row.date,size,Modifier.testTag("arrangement-cell-$key-date"),number=true)
                        }
                        values[i].forEachIndexed{column,n->YText(amount(n),size,Modifier.width(widths[column])
                            .testTag("arrangement-cell-$key-${listOf("principal","fee","total","remaining")[column]}"),number=n!=null,textAlign=TextAlign.End)}
                    }
                }
            }
        }
    }
}
