package com.yohaku.expensetracker.ui.components

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yohaku.expensetracker.ui.theme.LocalYohaku
import java.time.LocalDate

/** Every text one line of a date column can hold, drawn by YText at [size]. */
internal class ColumnText(val texts:List<String>,val size:Int,val number:Boolean=false)
/** Widest forms of a "10/28", a day and a month: digits differ in width, so each one is tried. */
internal val monthDayTexts=('0'..'9').map{"$it$it/$it$it"}
internal val dayTexts=('0'..'9').map{"$it$it"}
internal val monthTexts=(1..12).map{"${it}月"}
@Composable internal fun weekdayTexts()=(1..7).map{weekday(LocalDate.of(2026,6,it))}

/**
 * Width of a date column: [design], or more when large text needs it, so a date never breaks. It depends on what the column can hold,
 * not on the row's own date, and rows stay aligned. [padding] is the horizontal room the column's frame takes inside this width.
 */
@Composable internal fun dateColumnWidth(design:Dp,vararg lines:ColumnText,padding:Dp=0.dp):Dp {
    val t=LocalYohaku.current;val density=LocalDensity.current
    val measurer=rememberTextMeasurer()
    val widest=lines.maxOf{line->
        measurer.measure(line.texts.joinToString("\n"),TextStyle(fontFamily=if(line.number)t.number else t.body,fontSize=line.size.sp,fontWeight=FontWeight.Normal,letterSpacing=0.sp),softWrap=false).size.width
    }
    return maxOf(design,with(density){widest.toDp()}+1.dp+padding)
}
