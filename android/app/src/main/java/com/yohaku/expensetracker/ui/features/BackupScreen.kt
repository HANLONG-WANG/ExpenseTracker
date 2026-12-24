package com.yohaku.expensetracker.ui.features

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yohaku.expensetracker.YohakuApplication
import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.platform.RestoreActivity
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal data class BackupUiState(val busy:Boolean=false,val result:Pair<String,Long>?=null,val error:String?=null,val errorDetail:String?=null,val review:Pair<File,BackupManifest>?=null)
internal class BackupViewModel(private val app:YohakuApplication):AndroidViewModel(app) {
    val state=MutableStateFlow(BackupUiState())
    private val feedback=Channel<Haptic>(Channel.BUFFERED)
    val haptics=feedback.receiveAsFlow()
    private val service=BackupService(app,app.repository,app.preferences)
    private fun run(action:suspend ()->Unit) {
        if(state.value.busy)return
        state.value=state.value.copy(busy=true,error=null,errorDetail=null,result=null)
        viewModelScope.launch {
            try{action()}catch(e:CancellationException){throw e}
            catch(e:Exception){
                // Only the app's own messages come in both languages; anything else is for the details.
                val readable=e.message?.takeIf{" / " in it}
                state.value=state.value.copy(error=readable?:"请重试 / もう一度お試しください",
                    errorDetail=if(readable==null)e.message?:e.javaClass.simpleName else (e as? BackupFileException)?.detail)
                feedback.trySend(Haptic.Error)
            }
            finally{state.value=state.value.copy(busy=false)}
        }
    }
    fun export(uri:Uri)=run{
        val result=service.exportDocument(uri)
        app.preferences.recordBackupExport(app.repository.clock.instant())
        state.value=state.value.copy(result=result);feedback.trySend(Haptic.Done)
    }
    fun inspect(uri:Uri)=run{
        withContext(Dispatchers.IO){state.value.review?.first?.deleteRecursively()}
        state.value=state.value.copy(review=null)
        state.value=state.value.copy(review=service.inspect(uri))
    }
    fun dismiss(){
        val stage=state.value.review?.first
        state.value=state.value.copy(review=null)
        viewModelScope.launch(Dispatchers.IO){stage?.deleteRecursively()}
    }
    fun restore(theme:String,language:String) {
        val stage=state.value.review?.first?:return
        run {
            // Keep the current process quiescent until the foreground restore activity terminates it.
            app.stopForRestore()
            app.startActivity(Intent(app,RestoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("mainPid",android.os.Process.myPid()).putExtra("stage",stage.name)
                .putExtra("theme",theme).putExtra("language",language))
            awaitCancellation()
        }
    }
    // Abandoned staging is removed at the next cold start, before any new backup operation.
}

@Composable internal fun BackupScreen() {
    val app=LocalContext.current.applicationContext as YohakuApplication
    val model:BackupViewModel=viewModel(factory=object:androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:androidx.lifecycle.ViewModel> create(modelClass:Class<T>):T=BackupViewModel(app) as T
    })
    val state by model.state.collectAsState()
    val resultHaptic by rememberUpdatedState(LocalResultHaptic.current)
    val notify by rememberUpdatedState(LocalResultNotice.current)
    LaunchedEffect(model){model.haptics.collect{resultHaptic(it);if(it==Haptic.Done)notify("已导出","書き出しました")}}
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){it?.let(model::export)}
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(model::inspect)}
    val theme=LocalYohaku.current.id;val language=LocalLanguage.current
    BackupContent(state,{
        create.launch("yohaku-backup-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))}.yohaku")
    },{open.launch(arrayOf("*/*"))},{model.dismiss()},{model.restore(theme,language)})
}

@Composable internal fun BackupContent(state:BackupUiState,onExport:()->Unit,onOpen:()->Unit,onDismiss:()->Unit,onRestore:()->Unit) {
    val t=LocalYohaku.current
    YPageHeader(pageName("backup"))
    ThemeAuditPanel(word("导出备份","バックアップを書き出す"),info=word("包含全部账本、回收站、草稿、附件和提醒设置。不含云端连接凭证。","全帳簿・ごみ箱・下書き・添付・通知設定を含みます。クラウドの接続情報は含みません。")) {
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            YText(word("文件不加密","ファイルは暗号化されません"),t.type.body,color=t.warm)
            YButton(word("导出","書き出す"),onExport,Modifier.testTag("backup-export"),primary=true,enabled=!state.busy)
            state.result?.let{ExportedLine(it)}
        }
    }
    ThemeAuditPanel(word("恢复","復元")) {
        YButton(word("选择备份文件","バックアップを選ぶ"),onOpen,Modifier.fillMaxWidth().testTag("backup-open"),enabled=!state.busy)
    }
    val japanese=LocalLanguage.current=="ja"
    state.error?.let{error->Panel(Modifier.testTag("backup-error")){
        YText(word("没有完成","完了できませんでした"),t.type.section,color=t.warm)
        fun shown(text:String)=if(japanese)text.substringAfter(" / ",text)else text.substringBefore(" / ")
        YText(shown(error),t.type.body)
        state.errorDetail?.let{detail->
            var open by remember(detail){mutableStateOf(false)}
            YDisclosure(word("详情","詳細"),open,{open=!open},toggleTag="backup-error-detail"){YText(shown(detail),t.type.label,color=t.muted)}
        }
    }}
    if(state.busy)YSheet(word("正在处理","処理しています"),{},dismissible=false) {
        YProgress()
        YText(word("请保持应用打开","アプリを開いたままにしてください"),t.type.body+1)
    } else state.review?.second?.let{manifest->BackupConfirmation(manifest,onDismiss,onRestore,onExport,state.result)}
}

@Composable private fun ExportedLine(result:Pair<String,Long>) {
    val t=LocalYohaku.current
    YText(word("刚刚导出 · ","書き出し済み・")+result.first+" · "+backupSize(result.second),t.type.label,Modifier.testTag("backup-exported"),color=t.muted)
}

@Composable internal fun BackupConfirmation(manifest:BackupManifest,onDismiss:()->Unit,onRestore:()->Unit,onExport:()->Unit={},exported:Pair<String,Long>?=null) {
    val t=LocalYohaku.current
    YSheet(word("用这份备份恢复","このバックアップで復元"),onDismiss,danger=true) {
        YText(word("将替换本机全部数据，当前数据不会保留。","端末の全データを置き換えます。現在のデータは残りません。"),t.type.section,color=t.danger)
        YButton(word("先导出当前数据","先に現在のデータを書き出す"),onExport,Modifier.fillMaxWidth().testTag("backup-export-first"))
        exported?.let{ExportedLine(it)}
        RecordFacts(listOf(word("备份时间","作成日時") to java.time.Instant.parse(manifest.createdAt).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
            word("应用版本","アプリのバージョン") to manifest.versionName)+manifest.books.map{it.name to word("${it.recordCount} 条记录","${it.recordCount} 件の記録")}+
            (word("附件","添付ファイル") to "${manifest.attachmentCount} · ${backupSize(manifest.attachmentBytes)}"),audit=true)
        YButton(word("替换全部数据并重启","全データを置き換えて再起動"),onRestore,Modifier.testTag("backup-confirm"),primary=true,danger=true)
        YButton(word("取消","キャンセル"),onDismiss,Modifier.fillMaxWidth())
    }
}
private fun backupSize(bytes:Long)=if(bytes<1_000_000)"${(bytes+999)/1000} KB" else String.format(java.util.Locale.ROOT,"%.1f MB",bytes/1_000_000.0)
