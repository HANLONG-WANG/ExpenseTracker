package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.BuildConfig
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.domain.category.CATEGORY_ICON_SOURCE
import com.yohaku.expensetracker.domain.reminders.ReminderPreferences
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun SettingsScreen(s:BookSnapshot,onOpen:(String)->Unit,onLanguage:(String)->Unit,onStatements:()->Unit,vm:AppViewModel) {
    val t=LocalYohaku.current
    var showPhotoStorage by rememberSaveable { mutableStateOf(false) }
    val hapticsEnabled by vm.hapticsEnabled.collectAsStateWithLifecycle()
    val haptics=LocalHaptics.current
    var confirmHapticsOn by remember{mutableStateOf(false)}
    LaunchedEffect(hapticsEnabled,confirmHapticsOn){if(hapticsEnabled==true&&confirmHapticsOn){haptics.perform(Haptic.ToggleOn);confirmHapticsOn=false}}
    val silentHaptics=remember{Haptics(HapticOutput{_,_,_->},"magazine",false)}
    val photoOriginal by vm.photoSaveOriginal.collectAsStateWithLifecycle()
    val reminders by vm.preferences.reminderSettings.collectAsStateWithLifecycle(initialValue=null)
    var allowed by remember(vm){mutableStateOf(vm.reminders?.allowed()==true)}
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME){allowed=vm.reminders?.allowed()==true}
    val exported by vm.preferences.lastBackupExport.collectAsStateWithLifecycle(initialValue=null)
    YPageHeader(pageName("settings"))
    SettingsGroup(word("外观","外観")) {
        SettingsRow("palette",pageName("appearance"),{onOpen("appearance")},"settings-appearance",value=themeName(s.book.theme))
        Box(Modifier.padding(vertical=5.dp)){LanguageRow(LocalLanguage.current,onLanguage,icon={SettingsIcon("language")},size=settingsText())}
        SettingsRule()
        CompositionLocalProvider(LocalHaptics provides silentHaptics){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                SettingsIcon("touch")
                YToggle(word("触感","触覚"),hapticsEnabled==true,{enabled->confirmHapticsOn=enabled;vm.setHapticsEnabled(enabled)},Modifier.weight(1f).testTag("settings-haptics"),labelSize=settingsText())
            }
        }
    }
    SettingsGroup(word("记账","記録")) {
        SettingsRow("book",pageName("books"),{onOpen("books")},"settings-books",value=s.book.name)
        SettingsRow("tag",pageName("categories"),{onOpen("categories")},"settings-categories")
        SettingsRow("template",pageName("templates"),{onOpen("templates")},"settings-templates")
        SettingsRow("pin",pageName("merchants"),{onOpen("merchants")},"settings-merchants",last=true)
    }
    SettingsGroup(word("提醒与汇率","通知とレート")) {
        SettingsRow("bell",pageName("notification-settings"),{onOpen("notification-settings")},"settings-reminders",
            value=reminders?.let{reminderSummary(it[s.book.id]?:ReminderPreferences(),allowed)},valueLines=3)
        SettingsRow("exchange",pageName("reference-rates"),{onOpen("reference-rates")},"settings-reference-rates",last=true)
    }
    SettingsGroup(word("资料","資料")) {
        SettingsRow("receipt",pageName("receipts"),{onOpen("receipts")},"settings-receipts")
        SettingsRow("checklist",pageName("statements"),onStatements,"settings-statements")
        SettingsRow("cloud",pageName("cloud"),{onOpen("cloud")},"settings-cloud")
        SettingsRow("photo",word("照片","写真"),{showPhotoStorage=true},"settings-photo-storage",value=photoOriginal?.let{if(it)word("原样保存","そのまま保存")else word("节省空间","省容量")},last=true)
    }
    SettingsGroup(word("数据","データ")) {
        SettingsRow("backup",pageName("backup"),{onOpen("backup")},"settings-backup",
            value=exported?.atZone(vm.repository.clock.zone)?.toLocalDate()?.let{word("上次导出 $it","書き出し $it")},valueLines=2)
        SettingsRow("table",pageName("csv-import"),{onOpen("csv-import")},"settings-csv")
        SettingsRow("trash",pageName("trash"),{onOpen("trash")},"settings-trash",last=true)
    }
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
        YText(word("版本 ","バージョン ")+BuildConfig.VERSION_NAME,t.type.body,Modifier.testTag("settings-version"),color=t.muted)
        YText(word("分类图标 ","カテゴリアイコン ")+"$CATEGORY_ICON_SOURCE · MIT",t.type.label,color=t.muted)
    }
    if(showPhotoStorage)YSheet(word("照片","写真"),{showPhotoStorage=false}) {
        listOf(false,true).forEach{original->YRadioRow(if(original)word("原样保存","そのまま保存")else word("节省空间","省容量"),photoOriginal==original,{vm.execute{vm.preferences.setPhotoSaveOriginal(original)}},
            Modifier.testTag("photo-storage-$original"),note=if(original)""else word("会丢失拍摄信息和动态内容","撮影情報と動きは失われます"),
            info=if(original)null else word("保存为 JPEG：小票短边最多 2000 像素，其他图片长边最多 2560 像素。透明区域会变白。","JPEG で保存：レシートは短辺 2000px、その他は長辺 2560px まで。透明部分は白くなります。"),enabled=photoOriginal!=null)}
    }
}

@Composable private fun reminderSummary(settings:ReminderPreferences,allowed:Boolean):String {
    val important=settings.importantEnabled()
    val mode=when {
        important&&settings.monthlyReview->word("重要提醒和月评","重要な通知・月の振り返り")
        settings.monthlyReview->word("仅月度评语","月の振り返りのみ")
        important->word("仅重要提醒","重要な通知のみ")
        else->return word("未开启","オフ")
    }
    return if(allowed)mode else mode+"\n"+word("系统通知已关闭","端末の通知はオフ")
}

@Composable internal fun AppearanceScreen(s:BookSnapshot,onTheme:(String)->Unit) {
    YPageHeader(pageName("appearance"))
    Column(Modifier.fillMaxWidth().selectableGroup().testTag("settings-theme-panel"),verticalArrangement=Arrangement.spacedBy(18.dp)) {
        themeChoices().forEach{(id,name)->ThemeCard(id,name,id==s.book.theme){onTheme(id)}}
    }
}

@Composable private fun themeName(id:String)=themeChoices().first{it.first==id}.second

@Composable private fun SettingsGroup(title:String,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(title,t.type.label,Modifier.padding(start=if(t.id=="magazine")0.dp else 4.dp).semantics{heading()},color=if(t.id=="journal")t.warm else t.muted,letterSpacing=if(t.id=="magazine").5f else 0f)
        Panel(contentSpacing=0.dp,content=content)
    }
}

@Composable private fun settingsText()=LocalYohaku.current.type.body+1

/** Bare line art in the magazine, a cut-out pasted askew in the journal, a clay tile among the objects. */
@Composable private fun SettingsIcon(name:String) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "journal"->Modifier.rotate(if(name.length%2==0)-4f else 3f).background(Color(0xfffffbee)).border(1.dp,t.line)
        "objects"->Modifier.background(Color(0xffefdcbc),RoundedCornerShape(9.dp,9.dp,13.dp,9.dp))
        else->Modifier
    }
    Box(Modifier.size(30.dp).then(frame),contentAlignment=if(t.id=="magazine")Alignment.CenterStart else Alignment.Center){YIcon(name,Modifier.size(if(t.id=="magazine")20.dp else 18.dp),if(t.id=="journal")t.accent else if(t.id=="objects")Color(0xff7a4427)else t.ink,stroke=if(t.id=="magazine")1.2f else 1.6f)}
}

@Composable private fun SettingsRow(icon:String,label:String,onClick:()->Unit,tag:String,last:Boolean=false,value:String?=null,valueLines:Int=1) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().testTag(tag).clickable(role=Role.Button,onClick=onClick)){
        Row(Modifier.fillMaxWidth().padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            SettingsIcon(icon)
            if(value!=null&&(LocalConfiguration.current.screenWidthDp<=360||LocalDensity.current.fontScale>1.1f)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    YText(label,settingsText(),lineHeightMultiplier=1.4f)
                    YText(value,t.type.label,color=t.muted,lineHeightMultiplier=1.4f,maxLines=valueLines,overflow=TextOverflow.Ellipsis,balanced=true)
                }
            }else{
                YText(label,settingsText(),Modifier.weight(1f),lineHeightMultiplier=1.4f)
                if(value!=null)YText(value,t.type.label,Modifier.widthIn(max=130.dp),color=t.muted,lineHeightMultiplier=1.4f,maxLines=valueLines,overflow=TextOverflow.Ellipsis,balanced=true)
            }
            YIcon("arrow",Modifier.size(17.dp),t.muted)
        }
        if(!last)SettingsRule()
    }
}

@Composable private fun SettingsRule() {
    val t=LocalYohaku.current
    Canvas(Modifier.fillMaxWidth().height(1.dp)){drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=if(t.id!="magazine")paperDash()else null)}
}
