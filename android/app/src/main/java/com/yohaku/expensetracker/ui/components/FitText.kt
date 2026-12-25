package com.yohaku.expensetracker.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp

/**
 * One line that shrinks from [max] to 11sp to fit its width, and keeps the height of a [max] line. Use it in a row of equal height:
 * autosized text tells such a row the height of the default font size, then draws larger and is squeezed or pushes the last line out.
 */
@Composable internal fun YFitText(text:String,max:Int,style:TextStyle,modifier:Modifier=Modifier) {
    val measurer=rememberTextMeasurer();val density=LocalDensity.current
    val line=remember(text,style,max,density){with(density){measurer.measure(text,style.copy(fontSize=max.sp),softWrap=false,maxLines=1).size.height.toDp()}}
    BasicText(text,modifier.heightIn(min=line),style=style,maxLines=1,autoSize=TextAutoSize.StepBased(minFontSize=11.sp,maxFontSize=max.sp,stepSize=.5.sp))
}
