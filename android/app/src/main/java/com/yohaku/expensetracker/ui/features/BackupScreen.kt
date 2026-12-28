package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.R
import com.yohaku.expensetracker.ui.features.travel.travelText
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
import com.yohaku.expensetracker.data.repository.mediaSource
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

internal enum class ReviewExport { OPTIONAL, INCOMPLETE, SKIPPED }
internal data class BackupUiState(
    val busy:Boolean=false,val result:Pair<String,Long>?=null,val error:String?=null,val errorDetail:String?=null,
    val damaged:DamagedAttachment?=null,
    val missing:List<MissingAttachment> = emptyList(),val incoming:Uri?=null,val reviewHash:String?=null,
    val review:Pair<File,BackupManifest>?=null,val reviewExport:ReviewExport=ReviewExport.OPTIONAL
) {
    val canRestore get()=review!=null&&!busy&&error==null&&reviewExport!=ReviewExport.INCOMPLETE
    fun beforeExport()=if(review==null)this else copy(reviewExport=ReviewExport.INCOMPLETE)
    fun exported(file:Pair<String,Long>)=copy(result=file,error=null,errorDetail=null,reviewExport=ReviewExport.OPTIONAL)
    fun skipExport()=if(!busy&&reviewExport==ReviewExport.INCOMPLETE)
        copy(reviewExport=ReviewExport.SKIPPED,error=null,errorDetail=null) else this
}
internal class BackupViewModel(private val app:YohakuApplication):AndroidViewModel(app) {
    val state=MutableStateFlow(BackupUiState())
    private val feedback=Channel<Haptic>(Channel.BUFFERED)
    val haptics=feedback.receiveAsFlow()
    private val service=BackupService(app,app.repository,app.preferences)
    private fun run(repairing:DamagedAttachment?=null,action:suspend ()->Unit) {
        if(state.value.busy)return
        state.value=state.value.copy(busy=true,error=null,errorDetail=null,result=null,damaged=null)
        viewModelScope.launch {
            try{action()}catch(e:CancellationException){throw e}
            catch(e:Exception){
                // Only the app's own messages come in both languages; anything else is for the details.
                val readable=e.message?.takeIf{" / " in it}
                val message=if(e is DamagedAttachment)"附件损坏 / 添付が破損しています" else readable?:when {
                    e is SecurityException->"没有文件访问权限，请重新选择文件 / ファイルへのアクセスが許可されていません。選び直してください"
                    state.value.reviewExport==ReviewExport.INCOMPLETE&&e is java.io.IOException->
                        "无法写入，请检查剩余空间或更换保存位置 / 書き込めません。空き容量を確認するか、保存先を変更してください"
                    else->"请重试 / もう一度お試しください"
                }
                state.value=state.value.copy(error=message,damaged=repairing?:e as? DamagedAttachment,
                    errorDetail=if(readable==null)e.message?:e.javaClass.simpleName else (e as? BackupFileException)?.detail)
                feedback.trySend(Haptic.Error)
            }
            finally{state.value=state.value.copy(busy=false)}
        }
    }
    private var confirmed=emptyList<MissingAttachment>()
    fun repair(uri:Uri) {
        val item=state.value.damaged?:return
        run(item) {
            withContext(Dispatchers.IO){app.repository.repairAttachment(item.blob,mediaSource(app,uri))}
            feedback.trySend(Haptic.Restored)
        }
    }
    fun preflight(choose:()->Unit)=run {
        val missing=app.repository.reviewMissingFiles()
        if(missing.isEmpty())choose() else state.value=state.value.copy(missing=missing,incoming=null)
    }
    fun cancelMissing(){state.value=state.value.copy(missing=emptyList(),incoming=null)}
    fun acceptMissing(choose:()->Unit){
        val review=state.value
        cancelMissing()
        if(review.incoming!=null)inspect(review.incoming,review.reviewHash)
        else { confirmed=review.missing;choose() }
    }
    fun export(uri:Uri?) {
        val approved=confirmed
        confirmed=emptyList()
        if(state.value.busy||uri==null&&state.value.result!=null)return
        state.value=state.value.beforeExport()
        if(uri!=null)run{
            val result=service.exportDocument(uri,approved)
            app.preferences.recordBackupExport(app.repository.clock.instant())
            state.value=state.value.exported(result)
            feedback.trySend(Haptic.Done)
        }
    }
    fun inspect(uri:Uri,accepted:String?=null)=run{
        withContext(Dispatchers.IO){state.value.review?.first?.deleteRecursively()}
        state.value=state.value.copy(review=null,reviewExport=ReviewExport.OPTIONAL)
        try { state.value=state.value.copy(review=service.inspect(uri,accepted),reviewHash=accepted) }
        catch(e:RestoreMissing){state.value=state.value.copy(incoming=uri,missing=e.items,reviewHash=e.hash)}
    }
    fun skipExport(){state.value=state.value.skipExport()}
    fun dismiss(){
        val stage=state.value.review?.first
        state.value=BackupUiState(result=state.value.result)
        viewModelScope.launch(Dispatchers.IO){stage?.deleteRecursively()}
    }
    fun restore(theme:String,language:String) {
        if(!state.value.canRestore)return
        val stage=state.value.review?.first?:return
        run {
            // Keep the current process quiescent until the foreground restore activity terminates it.
            app.stopForRestore()
            app.startActivity(Intent(app,RestoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("missingReview",state.value.reviewHash).putExtra("mainPid",android.os.Process.myPid()).putExtra("stage",stage.name)
                .putExtra("theme",theme).putExtra("language",language))
            awaitCancellation()
        }
    }
    // Abandoned staging is removed at the next cold start, before any new backup operation.
}

@Composable internal fun BackupScreen(incoming:Uri?=null,consumed:()->Unit={}) {
    val app=LocalContext.current.applicationContext as YohakuApplication
    val model:BackupViewModel=viewModel(factory=object:androidx.lifecycle.ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T:androidx.lifecycle.ViewModel> create(modelClass:Class<T>):T=BackupViewModel(app) as T
    })
    LaunchedEffect(incoming){if(incoming!=null){model.inspect(incoming);consumed()}}
    val state by model.state.collectAsState()
    val resultHaptic by rememberUpdatedState(LocalResultHaptic.current)
    val notify by rememberUpdatedState(LocalResultNotice.current)
    LaunchedEffect(model){model.haptics.collect{resultHaptic(it);if(it==Haptic.Done)notify("已导出","書き出しました") else if(it==Haptic.Restored)notify("已修复，请重新导出","修復しました。もう一度書き出してください")}}
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream"),model::export)
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(model::inspect)}
    val theme=LocalYohaku.current.id;val language=LocalLanguage.current
    val choose:()->Unit={
        create.launch("yohaku-backup-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))}.yohaku")
    }
    val repair=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(model::repair)}
    BackupContent(state,{model.preflight(choose)},{open.launch(arrayOf("*/*"))},model::dismiss,{model.restore(theme,language)},model::skipExport,{repair.launch(arrayOf("*/*"))})
    if(state.missing.isNotEmpty())YSheet(travelText(R.string.travel_missing),model::cancelMissing,danger=true) {
        YText(word("这些原件无法打开。继续会保留缺件记录，其他附件仍须通过校验。","以下の原本は開けません。欠損を記録し、ほかの添付は引き続き検証します。"))
        state.missing.forEach { YText(it.file.originalName+" · "+it.owners.joinToString(" · ")) }
        YButton(word("确认缺件并继续","欠損を確認して続ける"),{model.acceptMissing(choose)},primary=true,danger=true)
        YButton(word("取消","キャンセル"),model::cancelMissing)
    }
}

@Composable internal fun BackupContent(state:BackupUiState,onExport:()->Unit,onOpen:()->Unit,onDismiss:()->Unit,onRestore:()->Unit,onSkip:()->Unit,onRepair:()->Unit={}) {
    val t=LocalYohaku.current
    YPageHeader(pageName("backup"))
    ThemeAuditPanel(word("导出备份","バックアップを書き出す"),info=word("包含全部账本、回收站、草稿、附件和提醒设置。不含云端连接凭证。","全帳簿・ごみ箱・下書き・添付・通知設定を含みます。クラウドの接続情報は含みません。")) {
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            YText(word("文件不加密","ファイルは暗号化されません"),t.type.body,color=t.warm)
            YButton(word("导出","書き出す"),onExport,Modifier.testTag("backup-export"),primary=true,enabled=!state.busy)
            if(state.review==null)state.result?.let{ExportedLine(it)}
        }
    }
    ThemeAuditPanel(word("恢复","復元")) {
        YButton(word("选择备份文件","バックアップを選ぶ"),onOpen,Modifier.fillMaxWidth().testTag("backup-open"),enabled=!state.busy)
    }
    if(state.review==null&&state.error!=null)Panel {BackupError(state,onRepair)}
    if(state.busy)YSheet(word("正在处理","処理しています"),{},dismissible=false) {
        YProgress()
        YText(word("请保持应用打开","アプリを開いたままにしてください"),t.type.body+1)
    } else state.review?.second?.let{manifest->BackupConfirmation(manifest,state,onDismiss,onRestore,onExport,onSkip,onRepair)}
}

@Composable private fun BackupError(state:BackupUiState,onRepair:()->Unit) {
    val t=LocalYohaku.current
    val japanese=LocalLanguage.current=="ja"
    fun shown(text:String)=if(japanese)text.substringAfter(" / ",text)else text.substringBefore(" / ")
    val title=if(state.reviewExport==ReviewExport.INCOMPLETE)word("当前数据未成功导出","現在のデータを書き出せませんでした")else word("没有完成","完了できませんでした")
    YText(title,t.type.section,Modifier.testTag("backup-error"),color=t.danger)
    state.error?.let{YText(shown(it),t.type.body)}
    if(state.damaged!=null){
        YText(state.damaged.detail.orEmpty(),t.type.body)
        YButton(word("重新选择原件","原本を選び直す"),onRepair,Modifier.testTag("backup-repair"))
    } else state.errorDetail?.let{detail->
        var open by remember(detail){mutableStateOf(false)}
        YDisclosure(word("详情","詳細"),open,{open=!open},toggleTag="backup-error-detail"){YText(shown(detail),t.type.label,color=t.muted)}
    }
}

@Composable internal fun RestoreFailureSheet(result:String,onDismiss:()->Unit) {
    val t=LocalYohaku.current
    val reason=RestoreFailure.entries.firstOrNull{it.name==result.substringBefore('\n')}
    val detail=if(reason==null)result else result.substringAfter('\n',"")
    var open by remember(result){mutableStateOf(false)}
    YSheet(word("恢复失败","復元に失敗しました"),onDismiss) {
        val message=reason?:RestoreFailure.OTHER
        YText(word(message.zh,message.ja),t.type.body+1,Modifier.testTag("restore-failure"))
        if(detail.isNotBlank())YDisclosure(word("详情","詳細"),open,{open=!open},toggleTag="restore-error-detail"){
            YText(detail,t.type.body,Modifier.testTag("restore-error-text"),color=t.muted)
        }
        YButton(word("关闭","閉じる"),onDismiss,primary=true)
    }
}

@Composable private fun ExportedLine(result:Pair<String,Long>) {
    val t=LocalYohaku.current
    YText(word("刚刚导出 · ","書き出し済み・")+result.first+" · "+backupSize(result.second),t.type.label,Modifier.testTag("backup-exported"),color=t.muted)
}

@Composable private fun BackupConfirmation(manifest:BackupManifest,state:BackupUiState,onDismiss:()->Unit,onRestore:()->Unit,onExport:()->Unit,onSkip:()->Unit,onRepair:()->Unit) {
    val t=LocalYohaku.current
    val incomplete=state.reviewExport==ReviewExport.INCOMPLETE
    YSheet(word("用这份备份恢复","このバックアップで復元"),onDismiss,danger=true) {
        WholeWords(word("将替换本机全部数据，当前数据不会保留。","端末の全データを置き換えます。現在のデータは残りません。")){shown,quiet,onLayout->
            YText(shown,t.type.section,quiet,color=t.danger,onTextLayout=onLayout)
        }
        if(state.error!=null)BackupError(state,onRepair)
        else if(incomplete||state.reviewExport==ReviewExport.SKIPPED)YText(word("本次未导出当前数据","今回のデータは書き出していません"),t.type.body,color=t.warm)
        YText(word("导出文件不加密","書き出すファイルは暗号化されません"),t.type.body,color=t.warm)
        YButton(if(incomplete)word("重新导出","もう一度書き出す")else word("先导出当前数据","先に現在のデータを書き出す"),onExport,Modifier.fillMaxWidth().testTag("backup-export-first"))
        if(incomplete)YLink(word("跳过本次导出","今回は書き出さずに進む"),onSkip,Modifier.testTag("backup-skip-export"),danger=true)
        state.result?.let{ExportedLine(it)}
        RecordFacts(listOf(word("备份时间","作成日時") to java.time.Instant.parse(manifest.createdAt).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
            word("应用版本","アプリのバージョン") to manifest.versionName)+manifest.books.map{it.name to word("${it.recordCount} 条记录","${it.recordCount} 件の記録")}+
            (word("附件","添付ファイル") to "${manifest.attachmentCount} · ${backupSize(manifest.attachmentBytes)}"),audit=true)
        if(state.canRestore)YButton(word("替换全部数据并重启","全データを置き換えて再起動"),onRestore,Modifier.testTag("backup-confirm"),primary=true,danger=true)
        YButton(word("取消","キャンセル"),onDismiss,Modifier.fillMaxWidth())
    }
}
private fun backupSize(bytes:Long)=if(bytes<1_000_000)"${(bytes+999)/1000} KB" else String.format(java.util.Locale.ROOT,"%.1f MB",bytes/1_000_000.0)
