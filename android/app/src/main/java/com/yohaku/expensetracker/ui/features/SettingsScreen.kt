package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.data.repository.BookSnapshot
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*

@Composable internal fun SettingsScreen(s:BookSnapshot,onAppearance:()->Unit,onLanguage:()->Unit,onCategories:()->Unit,onBooks:()->Unit,onTrash:()->Unit,onRename:()->Unit,onRates:()->Unit={},onStatements:()->Unit={},onReminders:()->Unit={},onCloud:()->Unit={},onReceipts:()->Unit={},onBackup:()->Unit={},onCsv:()->Unit={},onMerchants:()->Unit={},onTemplates:()->Unit={},vm:AppViewModel) {
    val t=LocalYohaku.current
    var showPhotoStorage by remember { mutableStateOf(false) }
    val hapticsEnabled by vm.hapticsEnabled.collectAsStateWithLifecycle()
    val haptics=LocalHaptics.current
    var confirmHapticsOn by remember{mutableStateOf(false)}
    LaunchedEffect(hapticsEnabled,confirmHapticsOn){if(hapticsEnabled==true&&confirmHapticsOn){haptics.perform(Haptic.ToggleOn);confirmHapticsOn=false}}
    val silentHaptics=remember{Haptics(HapticOutput{_,_,_->},"magazine",false)}
    val photoOriginal by vm.photoSaveOriginal.collectAsStateWithLifecycle()
    YTitle(word("让它，像你的生活。","自分らしい、暮らしに。"),"SETTINGS",pageFlow=true)
    SettingsGroup(word("外观、语言与触感","外観・言語・触覚")) {
        SettingsRow(word("外观主题","テーマ"),onAppearance,"settings-appearance",value=themeName(s.book.theme))
        SettingsRow(word("切换为日语","中国語へ切替"),{haptics.perform(Haptic.Select);onLanguage()},"settings-language",arrow=false)
        CompositionLocalProvider(LocalHaptics provides silentHaptics){
            YToggle(word("触感反馈","触覚フィードバック"),hapticsEnabled==true,{enabled->confirmHapticsOn=enabled;vm.setHapticsEnabled(enabled)},Modifier.testTag("settings-haptics"),labelSize=when(t.id){"journal"->15;"objects"->14;else->12},labelLineHeight=when(t.id){"journal"->20f/15;"objects"->19f/14;else->16f/12})
        }
    }
    SettingsGroup(word("账本与分类","帳簿とカテゴリ")) {
        SettingsRow(word("独立账本管理","独立した帳簿"),onBooks)
        SettingsRow(word("账本名称与资料","帳簿情報"),onRename)
        SettingsRow(word("两级分类管理","カテゴリ管理"),onCategories)
        SettingsRow(word("记账模板","記録テンプレート"),onTemplates,"settings-templates")
        SettingsRow(word("商户与地点","お店と場所"),onMerchants,"settings-merchants",last=true)
    }
    SettingsGroup(word("提醒与汇率","通知とレート")) {
        SettingsRow(word("重要提醒设置","重要な通知の設定"),onReminders,"settings-reminders")
        SettingsRow(word("参考汇率与自动获取","参考レート・自動取得"),onRates,"settings-reference-rates",last=true)
    }
    SettingsGroup(word("小票、流水与云端","レシート・明細とクラウド")) {
        SettingsRow(word("小票识别与商品明细","レシート認識と商品明細"),onReceipts,"settings-receipts")
        SettingsRow(word("银行 / 信用卡流水核对","銀行・カード明細の照合"),onStatements,"settings-statements")
        SettingsRow(word("云端分析交接台","クラウド分析デスク"),onCloud,"settings-cloud",last=true)
    }
    SettingsGroup(word("数据","データ")) {
        SettingsRow(word("照片保存方式","写真の保存方法"),{showPhotoStorage=true},"settings-photo-storage",value=if(photoOriginal==true)word("原样保存","そのまま保存")else word("节省空间","省容量"))
        SettingsRow(word("备份与恢复","バックアップと復元"),onBackup,"settings-backup")
        SettingsRow(word("从 CSV 导入","CSV から移行"),onCsv,"settings-csv",last=true)
    }
    var billingHelp by rememberSaveable{mutableStateOf(false)}
    SettingsGroup(word("其他","その他")) {
        SettingsRow(word("账户账期与预计金额","口座の締日と予測額"),{billingHelp=true})
        SettingsRow(word("回收站 · 30天","ごみ箱 · 30日"),onTrash,last=true)
    }
    YText("余量 / ヨハク / YOHAKU",12,color=t.muted)
    if(billingHelp)YSheet(word("账户账期与预计金额","口座の締日と予測額"),{billingHelp=false}){
        YText(word("在账户的金融规则中保存基础账期，再选需要沿用的付款方式。技术参数的来源与版本可在高级设置核对。≈ 表示预计，实际扣款以平台账单为准。","口座の金融条件で共通の締日・引落条件を保存し、各方式で参照します。技術設定の根拠と版は詳細設定で確認できます。≈ は予測額で、実際の引落は明細で確定します。"),14)
    }
    if(showPhotoStorage)YSheet(word("照片保存方式","写真の保存方法"),{showPhotoStorage=false}) {
        YText(word("所有账本共用；作为新表单的默认值，导入时仍可切换。","全帳簿共通の新しいフォームの初期設定です。取り込み時にも切り替えられます。"),12,color=t.muted)
        listOf(false,true).forEach{original->YButton(word(if(original)"原样保存"else"节省空间",if(original)"そのまま保存"else"省容量"),{vm.execute{vm.preferences.setPhotoSaveOriginal(original)}},Modifier.fillMaxWidth().testTag("photo-storage-$original"),primary=photoOriginal==original,enabled=photoOriginal!=null,haptic=Haptic.Select)}
        YText(word("节省空间：小票短边最多2000像素，图片附件长边最多2560像素，保存为 JPEG；透明区域变白，动态内容和拍摄信息不保留。","省容量：レシートは短辺2000px、画像添付は長辺2560px以内のJPEGに保存。透明部分は白くなり、動きや撮影情報は保持しません。"),11,color=t.muted)
    }
}

@Composable internal fun AppearanceScreen(s:BookSnapshot,onTheme:(String)->Unit) {
    val haptics=LocalHaptics.current
    val t=LocalYohaku.current
    YTitle(word("换一张，喜欢的纸面。","好きな紙面に、着替える。"),"APPEARANCE",pageFlow=true)
    Panel(Modifier.testTag("settings-theme-panel"),contentSpacing=0.dp) {
        YText(word("外观主题","テーマ"),when(t.id){"journal"->18;"objects"->16;else->17},Modifier.padding(bottom=14.dp),weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=when(t.id){"journal"->26f/18;"objects"->1.5f;else->25f/17})
        listOf("magazine","journal","objects").forEach{id->
            val name=themeName(id)
            val description=when(id){"magazine"->word("松绿与留白 · 编辑式排版","深緑と余白・誌面のように");"journal"->word("纸页与墨蓝 · 手写批注感","紙と青いインク・手帳の温もり");else->word("陶土橙与黄油色 · 日常小物","テラコッタとバター色・暮らしの小物")}
            val selected=id==s.book.theme
            Column(Modifier.fillMaxWidth().testTag("theme-choice-"+id).selectable(selected=selected,role=Role.RadioButton,onClick={haptics.perform(Haptic.Select,theme=id);onTheme(id)})){
                Row(Modifier.fillMaxWidth().padding(vertical=when(t.id){"magazine"->18.dp;"journal"->17.dp;else->15.dp}),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
                    ThemePreview(id)
                    Column(Modifier.weight(1f)){
                        YText(name,if(t.id=="journal")16 else 14,color=t.ink,weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal,lineHeightMultiplier=if(t.id=="journal")1.5f else 20f/14)
                        YText(description,if(t.id=="journal")10 else if(t.id=="magazine")8 else 9,Modifier.padding(top=6.dp),color=t.muted,lineHeightMultiplier=1.7f)
                    }
                    Box(Modifier.width(23.dp)){if(selected)YIcon("check",tint=t.accent)}
                }
                // The panel edge closes the last row; another rule would double it.
                if(id!="objects")SettingsRule()
            }
        }
    }
}

@Composable private fun themeName(id:String)=when(id){"magazine"->word("现代生活杂志","ライフスタイル誌");"journal"->word("纸质手账","紙の手帳");else->word("日常小物","暮らしの小物")}

@Composable private fun SettingsGroup(title:String,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(title,if(t.id=="journal")13 else 11,Modifier.padding(start=if(t.id=="magazine")0.dp else 4.dp),color=if(t.id=="journal")t.warm else t.muted,letterSpacing=if(t.id=="magazine").5f else 0f)
        Panel(contentSpacing=0.dp,content=content)
    }
}

@Composable private fun SettingsRow(label:String,onClick:()->Unit,tag:String=label,arrow:Boolean=true,last:Boolean=false,value:String?=null) {
    val t=LocalYohaku.current
    Column(Modifier.fillMaxWidth().testTag(tag).clickable(role=Role.Button,onClick=onClick)){
        Row(Modifier.fillMaxWidth().padding(vertical=if(t.id=="objects")18.dp else 17.dp).heightIn(min=when(t.id){"journal"->if(arrow)21.dp else 20.dp;"objects"->if(arrow)20.dp else 19.dp;else->if(arrow)17.dp else 16.dp}),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            val size=when(t.id){"journal"->15;"objects"->14;else->12}
            YText(label,size,Modifier.weight(1f),lineHeightMultiplier=when(t.id){"journal"->20f/15;"objects"->19f/14;else->16f/12})
            if(value!=null)YText(value,if(t.id=="journal")12 else 10,color=t.muted,lineHeightMultiplier=1.5f)
            if(arrow)YIcon("arrow",Modifier.size(17.dp))
        }
        if(!last)SettingsRule()
    }
}

@Composable private fun SettingsRule() {
    val t=LocalYohaku.current
    Canvas(Modifier.fillMaxWidth().height(1.dp)){drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx(),pathEffect=if(t.id!="magazine")PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),3.dp.toPx())) else null)}
}

/** The number is decorative type in the theme thumbnail, not ledger data. */
@Composable private fun ThemePreview(id:String) {
    val style=yohakuStyle(id)
    val density=LocalDensity.current
    // The thumbnail is a fixed-size decorative drawing, excluded from semantics.
    CompositionLocalProvider(LocalYohaku provides style,LocalDensity provides Density(density.density,1f)){
        val frame=when(id){
            "magazine"->Modifier.background(Color(0xfff5f5ee)).border(1.dp,Color(0xffdbe0d2))
            "journal"->Modifier.rotate(-3f).background(Color(0xfffaf5e9)).border(1.dp,Color(0xffddd1b4))
            else->Modifier.background(Color(0xfff0deb8),RoundedCornerShape(12.dp,12.dp,22.dp,12.dp))
        }
        Box(Modifier.size(73.dp,70.dp).clearAndSetSemantics{}.then(frame)){
            if(id=="journal"){
                Canvas(Modifier.matchParentSize()){var y=10.dp.toPx();while(y<size.height){drawLine(Color(0xffe7deca),Offset(0f,y),Offset(size.width,y),1.dp.toPx());y+=11.dp.toPx()}}
                Box(Modifier.offset(x=23.dp,y=(-4).dp).size(27.dp,9.dp).rotate(6f).background(Color(0x99b3bba7)))
            }
            val ink=when(id){"magazine"->Color(0xff345b46);"journal"->Color(0xff3b5b70);else->Color(0xffaa5d41)}
            Column(Modifier.padding(horizontal=if(id=="objects")8.dp else 9.dp,vertical=if(id=="objects")12.dp else 13.dp)){
                Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(alpha=.7f)))
                YText("86,180",if(id=="objects")15 else 17,Modifier.padding(vertical=8.dp),number=true,color=ink,letterSpacing=-.7f,lineHeightMultiplier=when(id){"journal"->25f/17;"objects"->21f/15;else->20f/17},weight=if(id=="objects")FontWeight.Medium else FontWeight.Normal)
                Box(Modifier.size(36.dp,4.dp).background(ink.copy(alpha=.6f)))
            }
        }
    }
}
