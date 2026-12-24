package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import com.yohaku.expensetracker.data.files.StatementFile
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.delay

/**
 * The one place that asks the cloud for news. It follows the app rather than a page, so a result also reaches the submit
 * notice and a single statement, and it asks at once whenever the app comes back to the front: the 30 second wait does not
 * run while the phone sleeps. [everything] also asks about finished tasks, which may have been redone.
 */
@Composable internal fun RefreshCloudTasks(cloud:CloudRepository,bookId:String,everything:Boolean) {
    val connection by cloud.connection.collectAsStateWithLifecycle()
    val tasks by remember(cloud,bookId){cloud.tasks(bookId)}.collectAsStateWithLifecycle(emptyList())
    val connected=connection?.let{it.bound&&!it.needsReconnect}==true
    val waiting=tasks.any{it.task.awaitingCloud && it.task.origin==connection?.origin}
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(cloud,bookId,connected,waiting,everything,lifecycle) {
        if(connected && (waiting || everything))lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            cloud.refreshActive(bookId,waitingOnly=!everything)
            while(waiting){delay(30_000);cloud.refreshActive(bookId,waitingOnly=true)}
        }
    }
}

@Composable internal fun CloudTaskView.statementStatus()=when {
    claimable!=null && phase!=CloudPhase.IMPORTED->CloudPhase.READY.label()
    phase==CloudPhase.PREPARING->word("等待上传","アップロード待ち")
    phase in setOf(CloudPhase.QUEUED,CloudPhase.ANALYZING,CloudPhase.SUBMITTED)->word("转换中","変換中")
    else->phase.label()
}

@Composable internal fun ReconnectCloudLink(onConnect:()->Unit){
    YText(word("需要重新连接云端","クラウドへの再接続が必要です"),12,color=LocalYohaku.current.warm)
    YLink(word("导入连接配置","接続設定を取り込む"),onConnect,Modifier.testTag("statement-reconnect"))
}

internal fun StatementEvidence.importedSource(view:CloudTaskView):Pair<Int,StatementFile>? =
    view.imports.sortedByDescending{it.resultVersion}.firstNotNullOfOrNull{receipt->
        reviews.find{it.batch.id==receipt.localRef}?.let{receipt.resultVersion to it.file}
    }

@Composable internal fun StatementRequestFacts(view:CloudTaskView,coverage:String?,imported:Pair<Int,StatementFile>?) {
    val color=LocalYohaku.current.muted
    if(coverage!=null)YText(word("请求核对 $coverage","照合依頼 $coverage"),12,color=color)
    else view.task.statementTarget()?.paymentDate?.let{YText(word("请求扣款日 $it","依頼対象の引落日 $it"),12,color=color)}
    imported?.let{(v,file)->YText(word("已导入原件 v$v · ","取込済み原本 v$v・")+rangeText(file.from,file.to),12,color=color)}
}

@Composable internal fun StatementTaskLine(view:CloudTaskView,coverage:String?,imported:Pair<Int,StatementFile>?,connected:Boolean,busy:Boolean,
    onClaim:()->Unit,onConnect:()->Unit,onView:()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id){
        "objects"->Modifier.background(t.surface,RoundedCornerShape(12.dp)).padding(10.dp)
        "magazine"->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(top=7.dp)
        else->Modifier
    }
    Column(Modifier.fillMaxWidth().testTag("statement-task-"+view.task.localId).then(frame),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                YText(view.task.title+" · "+view.statementStatus(),15,bold=true,color=t.accent)
                StatementRequestFacts(view,coverage,imported)
                val created=java.time.Instant.ofEpochMilli(view.task.createdAt).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                YText(created,12,color=t.muted)
            }
            if((view.claimable==null || view.phase==CloudPhase.IMPORTED) && view.phase!=CloudPhase.NEEDS_INFO)
                YLink(word("查看任务 ›","タスクを見る ›"),onView,Modifier.testTag("statement-view-"+view.task.localId))
        }
        if(view.claimable!=null && view.phase!=CloudPhase.IMPORTED){
            YButton(word("领取并预览","受け取って確認"),onClaim,Modifier.fillMaxWidth().testTag("statement-claim-"+view.task.localId),primary=true,enabled=connected && !busy)
            if(!connected)ReconnectCloudLink(onConnect)
        }else if(view.phase==CloudPhase.NEEDS_INFO)YButton(word("查看待补资料","追加が必要な資料を見る"),onView,Modifier.testTag("statement-view-"+view.task.localId),primary=true)
    }
}

@Composable internal fun StatementSubmissionStatus(book:String,id:String,vm:AppViewModel) {
    val cloud=vm.cloud ?: return
    val views by remember(book,cloud){cloud.tasks(book)}.collectAsStateWithLifecycle(emptyList())
    val view=views.find{it.task.localId==id} ?: return
    Panel(Modifier.fillMaxWidth().padding(horizontal=16.dp).testTag("statement-submitted")) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            YText(view.task.title+" · "+view.statementStatus(),13,Modifier.weight(1f))
            YLink(word("查看任务","タスクを見る"),{vm.openCloudTask(id)},Modifier.testTag("statement-submitted-view"))
        }
    }
}
