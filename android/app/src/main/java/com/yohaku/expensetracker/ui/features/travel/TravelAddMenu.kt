package com.yohaku.expensetracker.ui.features.travel

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.LocalDate

private data class AddAction(val key:String, val title:String, val icon:String, val needsDay:Boolean = true)

/** One set of actions and one selected day for all four tabs. */
@Composable internal fun PlanUi.AddMenu(undated:Boolean, unassign:()->Unit, dismiss:()->Unit) {
    val activity = s.activities.single { it.id == t.activityId }
    val field = YDateField("trip-day", if(undated) word("日期","日付") else label(date), date, true,
        LocalDate.parse(t.reviewedStart)..LocalDate.parse(t.reviewedEnd))
    var owner by remember { mutableStateOf<YDateSelection?>(null) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val actions = listOfNotNull(
        AddAction("add",travelText(R.string.travel_add_stop),"pin"),
        AddAction("TRANSPORT",travelText(R.string.travel_add_transport),"train"),
        AddAction("STAY",travelText(R.string.travel_add_stay),"home"),
        AddAction("MEAL",travelText(R.string.travel_add_booking),"calendar"),
        AddAction("proof",travelText(R.string.travel_add_ticket),"receipt",false),
        AddAction("files",travelText(R.string.travel_import),"file",false),
        AddAction("entry",if(activity.ended) word("补记一笔","あとから記録") else word("记一笔","記録"),"wallet"),
        if(available.size>1) AddAction("share",word("朋友付的","友達が支払い"),"people") else null,
        AddAction("places",word("收藏地点","場所を保存"),"star",false),
        AddAction("companions",word("添加同行朋友","同行する友達を追加"),"people",false)
    )
    fun launch(key:String) {
        dismiss()
        when(key) {
            "TRANSPORT","STAY","MEAL" -> show("book",key)
            "entry" -> entry()
            "places" -> vm.navigate("places/"+t.bookId+"/"+t.activityId)
            else -> show(key)
        }
    }
    // Open the requested editor only after it can read the newly selected day.
    val requested = pending
    if(requested!=null && !undated) {
        LaunchedEffect(requested,date) { launch(requested) }
        return
    }
    if(requested!=null) {
        YSheet(word("选择日期","日付を選択"),{pending=null}) {
            FieldCalendar(field,{_,value->select(value)},{})
        }
        return
    }
    YSheet(word("添加","追加"),dismiss) {
        YDateFields(listOf(field),owner,{owner=it},{_,value->select(value)},
            displayValues=if(undated) listOf(word("不指定日期","日付を指定しない")) else null)
        if(!undated) YLink(word("不指定日期","日付を指定しない"),{owner=null;unassign()},Modifier.testTag("trip-undated"))
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            actions.chunked(2).forEachIndexed { index, row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    row.forEach { action ->
                        AddTile(action,index,Modifier.weight(1f)) {
                            if(undated && action.needsDay) pending=action.key else launch(action.key)
                        }
                    }
                    if(row.size==1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable private fun AddTile(action:AddAction, row:Int, modifier:Modifier, click:()->Unit) {
    val theme=LocalYohaku.current
    val style=when(theme.id) {
        "objects" -> Modifier.background(theme.surface,RoundedCornerShape(16.dp)).border(1.dp,theme.line,RoundedCornerShape(16.dp))
        "journal" -> Modifier.background(if(row%2==0) theme.soft else theme.surface)
        else -> Modifier.drawBehind { drawLine(theme.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx()) }
    }
    val tag=if(action.key=="entry") "trip-entry" else "trip-add-"+action.key
    Row(modifier.then(style).heightIn(min=52.dp).testTag(tag).clickable(role=Role.Button,onClick=click)
        .padding(horizontal=8.dp, vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        YIcon(action.icon,Modifier.size(20.dp),if(theme.id=="objects") theme.warm else theme.accent)
        YText(action.title,if(theme.id=="journal")15 else 14,Modifier.weight(1f),bold=theme.id=="magazine")
    }
}
