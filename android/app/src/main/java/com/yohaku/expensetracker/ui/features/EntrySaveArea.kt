package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

/**
 * Save actions docked as the sheet footer, so the form scrolls above them and its viewport ends at the dock.
 * [aboveKeyboard] keeps transfer and refund actions in the footer during input.
 * [date] is written on the button of a new record, so a default date is never saved unnoticed.
 */
@Composable internal fun EntrySaveArea(editing:Boolean,busy:Boolean,canSave:Boolean,onSave:()->Unit,onCancel:()->Unit,saveLabel:String?=null,amount:String?=null,date:String?=null,afterSaveLabel:String?=null,aboveKeyboard:Boolean=false){
    val label=(saveLabel?:if(editing)word("保存修改","変更を保存") else date?.let{entrySaveLabel(it)}?:word("保存记录","記録を保存"))+amount?.let{"  $it"}.orEmpty()
    val actions=@Composable{
        Column(horizontalAlignment=androidx.compose.ui.Alignment.CenterHorizontally) {
            EntrySaveActions(editing,busy,canSave,onSave,onCancel,label)
            afterSaveLabel?.let{YText(it,LocalYohaku.current.type.body,Modifier.padding(top=5.dp).testTag("entry-save-effect"),color=LocalYohaku.current.muted)}
        }
    }
    SheetDock(aboveKeyboard,actions)
}

/** Main actions of a long sheet, docked below its scrolled body. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun SheetDock(aboveKeyboard:Boolean=false,actions:@Composable ()->Unit) {
    val footer=LocalSheetFooter.current
    if(footer==null||!aboveKeyboard&&WindowInsets.isImeVisible){Box(Modifier.padding(vertical=12.dp)){actions()};return}
    val latest by rememberUpdatedState(actions)
    DisposableEffect(footer){footer.content={ActionDock("entry-save-dock"){latest()}};onDispose{footer.content=null}}
}

/** Actions a page pins above the bottom navigation while its content scrolls. */
internal val LocalPageDock=staticCompositionLocalOf<SheetFooter?>{null}
@Composable internal fun PageDock(tag:String,actions:@Composable ()->Unit) {
    val dock=LocalPageDock.current
    if(dock==null){actions();return}
    val latest by rememberUpdatedState(actions)
    DisposableEffect(dock){val mine:@Composable ()->Unit={ActionDock(tag,Modifier.padding(pageContentPadding())){latest()}};dock.content=mine;onDispose{if(dock.content===mine)dock.content=null}}
}

/** "保存到今天" / "保存到 10月12日": the date is part of the action. */
@Composable internal fun entrySaveLabel(date:String):String {
    val day=LocalDate.parse(date);val today=LocalDate.now()
    return when(day) {
        today->word("保存到今天","今日の記録を保存")
        today.minusDays(1)->word("保存到昨天","昨日の記録を保存")
        else->{val year=if(day.year==today.year)"" else word("${day.year}年","${day.year}年");word("保存到 $year${day.monthValue}月${day.dayOfMonth}日","$year${day.monthValue}月${day.dayOfMonth}日の記録を保存")}
    }
}

@Composable private fun ActionDock(tag:String,modifier:Modifier=Modifier,content:@Composable ()->Unit){
    val t=LocalYohaku.current
    val paper=when(t.id){"journal"->Color(0xfffaf4e4);"objects"->Color(0xfffff9ed);else->t.bg}
    // A closed edge and clear space above the button: nothing of the form shows through, so a field is never mistaken for the action.
    Box(modifier.fillMaxWidth().testTag(tag).drawBehind{
        val bleed=40.dp.toPx()
        drawRect(paper,Offset(-bleed,0f),Size(size.width+bleed*2,size.height))
        when(t.id) {
            "journal"->drawLine(t.line,Offset(-bleed,0f),Offset(size.width+bleed,0f),1.dp.toPx(),pathEffect=paperDash())
            "objects"->{drawLine(Color(0xffd9c4a0),Offset(-bleed,0f),Offset(size.width+bleed,0f),2.dp.toPx());drawLine(Color(0x33d9c4a0),Offset(-bleed,-2.dp.toPx()),Offset(size.width+bleed,-2.dp.toPx()),3.dp.toPx())}
            else->drawLine(t.ink,Offset(-bleed,0f),Offset(size.width+bleed,0f),1.dp.toPx())
        }
    }.padding(top=14.dp,bottom=12.dp)){content()}
}

@Composable private fun EntrySaveActions(editing:Boolean,busy:Boolean,canSave:Boolean,onSave:()->Unit,onCancel:()->Unit,label:String){
    val t=LocalYohaku.current
    if(editing)Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(when(t.id){"journal"->10.dp;"objects"->12.dp;else->8.dp})){
        YButton(word("取消","取消"),onCancel,Modifier.fillMaxHeight().testTag("entry-cancel-edit"),enabled=!busy)
        YButton(label,onSave,Modifier.weight(1f).fillMaxHeight().testTag("entry-save-button"),primary=true,enabled=!busy&&canSave)
    }
    else YButton(label,onSave,Modifier.testTag("entry-save-button"),primary=true,enabled=!busy&&canSave)
}
