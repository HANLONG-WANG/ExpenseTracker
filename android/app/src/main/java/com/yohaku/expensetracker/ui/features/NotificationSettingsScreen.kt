package com.yohaku.expensetracker.ui.features

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.domain.reminders.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/** Every change is stored as it is made; the system permission is asked for when a reminder is first switched on. */
@Composable internal fun NotificationSettingsScreen(s:BookSnapshot,vm:AppViewModel) {
    val stored by vm.preferences.reminderSettings.collectAsStateWithLifecycle(initialValue=null)
    val settings=(stored?:return)[s.book.id]?:ReminderPreferences()
    var allowed by remember{mutableStateOf(vm.reminders?.allowed()==true)}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME){allowed=vm.reminders?.allowed()==true;vm.execute{vm.reminders?.rebuildSafely(false)}}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed=vm.reminders?.allowed()==true
        vm.execute{vm.reminders?.rebuildSafely(false)}
    }
    fun save(turnedOn:Boolean=false,change:(ReminderPreferences)->ReminderPreferences)=vm.execute(onSuccess={if(turnedOn&&!allowed&&Build.VERSION.SDK_INT>=33)permission.launch(Manifest.permission.POST_NOTIFICATIONS)}) {
        vm.preferences.updateReminderSettings(s.book.id,change)
        vm.reminders?.rebuildSafely(false)
    }
    YPageHeader(pageName("notification-settings"))
    if(!allowed)NotificationsOff()
    Panel(contentSpacing=0.dp) {
        YToggle(word("重要提醒","重要な通知"),settings.enabled,{on->save(on){it.copy(enabled=on)}},Modifier.testTag("reminder-enabled"),labelSize=LocalYohaku.current.type.section,
            info=word("通知直接显示金额，锁屏上也能看到。只提醒还没完成的事项。","通知には金額が表示され、ロック画面でも見えます。未完了の予定だけを知らせます。"))
        val on=settings.enabled
        Column(Modifier.fillMaxWidth().padding(start=16.dp)) {
            YToggle(word("还款","返済"),settings.repayment,{v->save{it.copy(repayment=v)}},Modifier.testTag("reminder-repayment"),enabled=on)
            if(on&&settings.repayment)DayChips("repayment",settings.repaymentDays){day,selected->save{it.copy(repaymentDays=it.repaymentDays.withReminderDay(day,selected))}}
            YToggle(word("还款方式变更截止","支払方法の変更締切"),settings.deadline,{v->save{it.copy(deadline=v)}},Modifier.testTag("reminder-deadline"),enabled=on)
            if(on&&settings.deadline)DayChips("deadline",settings.deadlineDays){day,selected->save{it.copy(deadlineDays=it.deadlineDays.withReminderDay(day,selected))}}
            YToggle(word("未确认的固定支出","未確認の固定費"),settings.recurring,{v->save{it.copy(recurring=v)}},Modifier.testTag("reminder-recurring"),enabled=on)
            if(on&&settings.recurring)DayChips("recurring",settings.recurringDays){day,selected->save{it.copy(recurringDays=it.recurringDays.withReminderDay(day,selected))}}
            YToggle(word("预算超支","予算超過"),settings.budget,{v->save{it.copy(budget=v)}},Modifier.testTag("reminder-budget"),enabled=on,info=word("首次出现或明显变多时提醒，不会每天重复。","初めて出たときと大きく増えたときに知らせ、毎日は繰り返しません。"))
            YToggle(word("账户余额不足","口座の残高不足"),settings.funds,{v->save{it.copy(funds=v)}},Modifier.testTag("reminder-funds"),enabled=on,info=word("首次出现或明显变多时提醒，不会每天重复。","初めて出たときと大きく増えたときに知らせ、毎日は繰り返しません。"))
        }
    }
    Panel(contentSpacing=0.dp) {
        YToggle(word("月度评语","月の振り返り"),settings.monthlyReview,{v->save(v){it.copy(monthlyReview=v)}},Modifier.testTag("reminder-monthly-review"),
            info=word("每月 1 日提醒上个月，交过就不再提醒。内容由你核对后提交，不会自动上传。","毎月1日に前月分を知らせます。送信済みなら通知しません。自動では送信されません。"))
    }
    ReminderTime(LocalTime.parse(settings.time)){change->save{it.copy(time=change(LocalTime.parse(it.time)).toString())}}
    vm.reminders?.let{coordinator->
        val plan by coordinator.plan.collectAsStateWithLifecycle()
        val failed by coordinator.rebuildFailed.collectAsStateWithLifecycle()
        if(failed)YText(word("提醒计划未更新，稍后会自动重试。","通知予定を更新できませんでした。後で自動的に再試行します。"),LocalYohaku.current.type.body,color=LocalYohaku.current.warm)
        else UpcomingReminders(plan.filter{it.item.bookId==s.book.id}.sortedBy{it.at})
    }
}

@Composable private fun NotificationsOff() {
    val t=LocalYohaku.current
    val context=LocalContext.current
    val frame=when(t.id) {
        "journal"->Modifier.rotate(-.4f).background(Color(0xfffff4d6)).drawBehind{drawRect(t.warm,style=androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx(),pathEffect=paperDash()))}.padding(horizontal=15.dp,vertical=9.dp)
        "objects"->Modifier.background(Color(0xfff6dfc6),RoundedCornerShape(15.dp)).padding(horizontal=15.dp,vertical=9.dp)
        else->Modifier.border(1.dp,t.warm).drawBehind{drawLine(t.warm,Offset(2.dp.toPx(),0f),Offset(2.dp.toPx(),size.height),4.dp.toPx())}.padding(horizontal=15.dp,vertical=9.dp)
    }
    Row(Modifier.fillMaxWidth().testTag("reminder-permission-status").then(frame),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(word("系统通知已关闭","端末の通知がオフです"),t.type.body+1,Modifier.weight(1f),color=t.warm)
        YLink(word("去开启","オンにする"),{context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))},Modifier.testTag("reminder-permission-open"),arrow=true)
    }
}

/** How many days ahead; the last remaining day cannot be switched off, turning the reminder off does that. */
@Composable private fun DayChips(id:String,days:List<Int>,onChange:(Int,Boolean)->Unit) {
    var custom by rememberSaveable(id){mutableStateOf(false)}
    var text by rememberSaveable(id){mutableStateOf("")}
    GuardUnsavedChanges(text.isNotBlank())
    val count=days.distinct().size
    val full=count>=MAX_REMINDER_DAYS
    FlowRow(Modifier.fillMaxWidth().padding(bottom=8.dp).testTag("reminder-days-$id"),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        (listOf(0,1,3,7)+days).distinct().sorted().forEach{day->
            val on=day in days
            YToggleChip(if(day==0)word("当天","当日")else word("$day 天前","${day}日前"),on,{onChange(day,!on)},
                Modifier.testTag("reminder-day-$id-$day"),enabled=if(on)count>1 else !full)
        }
        YExpandChip(word("自定义","その他"),custom,{custom=!custom},Modifier.testTag("reminder-day-$id-custom"),enabled=!full||custom)
    }
    val t=LocalYohaku.current
    if(full||count==1)YText(if(full)word("最多选 $MAX_REMINDER_DAYS 项","最大 $MAX_REMINDER_DAYS 件まで")else word("至少保留一个提醒日","通知日を1つ以上選択してください"),
        t.type.label,Modifier.padding(bottom=8.dp),color=t.muted)
    if(custom)Row(Modifier.fillMaxWidth().padding(bottom=12.dp),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        val value=text.toIntOrNull()?.takeIf{it in 0..365}
        YField(word("提前几天","何日前"),text,{text=it},Modifier.weight(1f),numeric=true,inputTag="reminder-custom-$id",placeholder="0–365")
        YButton(word("添加","追加"),{if(value!=null){onChange(value,true);text="";custom=false}},Modifier.testTag("reminder-custom-add-$id"),enabled=value!=null&&value !in days&&!full)
    }
}

@Composable private fun ReminderTime(time:LocalTime,onChange:((LocalTime)->LocalTime)->Unit) {
    val t=LocalYohaku.current
    val hour=word("时","時");val minute=word("分","分")
    var open by remember{mutableStateOf<String?>(null)}
    val menu=remember{BringIntoViewRequester()}
    LaunchedEffect(open){if(open!=null){withFrameNanos{};menu.bringIntoView()}}
    Column(Modifier.fillMaxWidth().testTag("reminder-time"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically){YText(word("提醒时间","通知時刻"),t.type.body+1);YInfo(word("提醒时间","通知時刻"),word("手机省电时可能会晚一些到。","省電力中は遅れて届くことがあります。"))}
        Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            listOf(hour to time.hour,minute to time.minute).forEach{(label,value)->
                Column(Modifier.weight(1f)){
                    YSelectTrigger(label,open==label,{open=if(open==label)null else label}){YText(two(value),t.type.body,number=true)}
                }
            }
        }
        open?.let{label->
            val hours=label==hour
            val values=if(hours)0..23 else 0..59
            ThemedSelectMenu(label,if(hours)time.hour else time.minute,values.map{it to two(it)},{value->
                open=null
                onChange{if(hours)it.withHour(value)else it.withMinute(value)}
            },Modifier.bringIntoViewRequester(menu),columns=3,numbered=false)
        }
    }
}
private fun two(n:Int)=n.toString().padStart(2,'0')

@Composable private fun UpcomingReminders(rows:List<ReminderSlot>) {
    var open by rememberSaveable{mutableStateOf(false)}
    if(rows.isEmpty()){YEmpty(word("没有要发的提醒","予定の通知はありません"),inline=true);return}
    val t=LocalYohaku.current
    val ja=LocalLanguage.current=="ja"
    YDisclosure(word("接下来的提醒","これからの通知"),open,{open=!open},summary=word("${rows.size} 条","${rows.size} 件"),toggleTag="reminder-plan-toggle") {
        rows.forEach{row->
            val text=ReminderText(row.item,ja)
            val zone=row.item.zoneId?.let(ZoneId::of)?:ZoneId.systemDefault()
            val at=Instant.ofEpochMilli(row.at).atZone(zone)
            Column(Modifier.fillMaxWidth().testTag("reminder-plan-row").semantics(mergeDescendants=true){}){
                YText(text.subject,t.type.body+1,balanced=true)
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    YText("${at.monthValue}/${at.dayOfMonth} ${two(at.hour)}:${two(at.minute)}"+if(zone!=ZoneId.systemDefault())" ${zone.id}"else"",t.type.body,Modifier.padding(end=8.dp),color=t.muted,number=true)
                    if(text.amountText.isNotBlank())YText(text.amountText,t.type.body,number=true,color=t.accent)
                }
            }
        }
    }
}
