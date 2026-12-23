package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

/** The chosen category doubles as the way back to the category list. [book] is given only when there is more than one. */
@Composable internal fun EntrySummary(icon:String?,path:String,book:String?,onCategory:()->Unit) {
    val t=LocalYohaku.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val narrow=LocalConfiguration.current.screenWidthDp<=360
    val objects=t.id=="objects";val journal=t.id=="journal"
    val frame=if(objects)Modifier.drawBehind{drawRoundRect(Color(0xffd9c8a9),Offset(0f,3.dp.toPx()),size,androidx.compose.ui.geometry.CornerRadius(17.dp.toPx()))}.background(Color(0xffeee2cd),RoundedCornerShape(17.dp)) else Modifier.drawBehind{
        drawLine(if(journal)t.line else t.ink,Offset(0f,size.height-.5.dp.toPx()),Offset(size.width,size.height-.5.dp.toPx()),1.dp.toPx(),pathEffect=if(journal)PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null)
    }
    val action=word("更换分类","カテゴリを変更")
    Box(Modifier.fillMaxWidth().testTag("entry-summary")){Row(Modifier.fillMaxWidth().then(frame).testTag("entry-reselect").clickable(role=Role.Button,onClickLabel=action){focus.clearFocus();keyboard?.hide();onCategory()}.padding(horizontal=if(objects)14.dp else 0.dp,vertical=if(objects)12.dp else 10.dp).heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(narrow)10.dp else 14.dp)) {
        icon?.let{CategoryIconBadge(it,CategoryBadge.FIELD)}
        Column(Modifier.weight(1f)){
            if(book!=null)YText(book,11,color=t.muted,lineHeightMultiplier=1.4f,cssLineBox=true,maxLines=1,overflow=TextOverflow.Ellipsis)
            YText(path.ifBlank{word("选择分类","カテゴリを選ぶ")},if(narrow||objects)17 else if(journal)21 else 19,weight=if(journal)FontWeight.Normal else FontWeight.Medium,lineHeightMultiplier=1.4f,cssLineBox=true)
        }
        YText("›",if(journal)24 else 20,Modifier.clearAndSetSemantics{},color=if(journal)t.warm else t.accent,lineHeightMultiplier=1.2f)
    }}
}
