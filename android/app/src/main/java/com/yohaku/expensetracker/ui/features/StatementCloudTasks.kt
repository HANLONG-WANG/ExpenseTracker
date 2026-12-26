package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The one place that asks the cloud for news. It follows the app rather than a page, so a result also reaches the submit
 * notice and a single statement, and it asks at once whenever the app comes back to the front: the 30 second wait does not
 * run while the phone sleeps. [everything] also asks about finished tasks, which may have been redone; turning it on asks
 * at once, turning it off does not.
 */
@Composable internal fun RefreshCloudTasks(cloud:CloudRepository,bookId:String,everything:Boolean) {
    val connection by cloud.connection.collectAsStateWithLifecycle()
    val tasks by remember(cloud,bookId){cloud.tasks(bookId)}.collectAsStateWithLifecycle(emptyList())
    val connected=connection?.let{it.bound&&!it.needsReconnect}==true
    val polls by rememberUpdatedState(tasks.filter{it.task.origin==connection?.origin}.mapNotNull{it.poll}.toSet())
    val all by rememberUpdatedState(everything)
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(cloud,bookId,connected,lifecycle) {
        if(connected)lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch{snapshotFlow{all}.collectIndexed{i,on->if(i==0 || on)cloud.refreshActive(bookId,if(on)null else CloudPoll.WAITING)}}
            // A long history should never hold up the 30-second check for new results.
            for(poll in CloudPoll.entries)launch {
                snapshotFlow{poll in polls}.collectLatest{on->while(on){
                    delay(if(poll==CloudPoll.WAITING)30_000L else 300_000L)
                    cloud.refreshActive(bookId,poll)
                }}
            }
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
    YStatusLine(word("云端未连接","クラウド未接続"),word("重新连接","再接続"),onConnect,actionTag="statement-reconnect")
}

internal fun StatementEvidence.importedSource(view:CloudTaskView):Pair<Int,StatementFile>? =
    view.imports.sortedByDescending{it.resultVersion}.firstNotNullOfOrNull{receipt->
        reviews.find{it.batch.id==receipt.localRef}?.let{receipt.resultVersion to it.file}
    }

@Composable internal fun StatementRequestFacts(view:CloudTaskView,coverage:String?,imported:Pair<Int,StatementFile>?) {
    val color=LocalYohaku.current.muted
    val asked=coverage?:view.task.statementTarget()?.paymentDate?.let{md(it)+word(" 扣款"," 引落")}
    asked?.let{YText(word("要核对 ","照合対象 ")+it,12,color=color)}
    imported?.second?.let{file->YText(word("已导入 ","取込済み ")+rangeText(file.from,file.to),12,color=color)}
}

/** One cloud task inside a statement page: what it is, where it stands, and the one thing to do about it. */
@Composable internal fun StatementTaskLine(view:CloudTaskView,coverage:String?,imported:Pair<Int,StatementFile>?,connected:Boolean,busy:Boolean,
    onClaim:()->Unit,onConnect:()->Unit,onView:()->Unit) {
    val t=LocalYohaku.current
    val claimable=view.claimable!=null && view.phase!=CloudPhase.IMPORTED
    val frame=when(t.id){
        "objects"->Modifier.background(t.surface,RoundedCornerShape(12.dp)).padding(10.dp)
        "magazine"->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(top=7.dp)
        else->Modifier
    }
    Column(Modifier.fillMaxWidth().testTag("statement-task-"+view.task.localId).then(frame),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Column(Modifier.fillMaxWidth().then(if(claimable||view.phase==CloudPhase.NEEDS_INFO)Modifier else Modifier.testTag("statement-view-"+view.task.localId).clickable(role=androidx.compose.ui.semantics.Role.Button,onClickLabel=word("查看任务","タスクを見る"),onClick=onView))){
            CloudTaskTitle(view.task.title,15,Modifier.fillMaxWidth(),bold=true){YStatusTag(view.statementStatus(),warning=view.phase in setOf(CloudPhase.NEEDS_INFO,CloudPhase.BLOCKED))}
            StatementRequestFacts(view,coverage,imported)
        }
        if(claimable){
            YButton(word("领取并预览","受け取って確認"),onClaim,Modifier.fillMaxWidth().testTag("statement-claim-"+view.task.localId),primary=true,enabled=connected && !busy)
            if(!connected)ReconnectCloudLink(onConnect)
        }else if(view.phase==CloudPhase.NEEDS_INFO)YButton(word("查看要补的资料","追加が必要な資料を見る"),onView,Modifier.testTag("statement-view-"+view.task.localId),primary=true)
    }
}

@Composable internal fun StatementSubmissionStatus(book:String,id:String,vm:AppViewModel) {
    val cloud=vm.cloud ?: return
    val views by remember(book,cloud){cloud.tasks(book)}.collectAsStateWithLifecycle(emptyList())
    val view=views.find{it.task.localId==id} ?: return
    Panel(Modifier.fillMaxWidth().padding(horizontal=16.dp).testTag("statement-submitted")) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            WholeWords(view.task.title+" · "+view.statementStatus(),Modifier.weight(1f)){shown,quiet,onLayout->YText(shown,13,quiet,onTextLayout=onLayout)}
            YLink(word("查看任务","タスクを見る"),{vm.openCloudTask(id)},Modifier.testTag("statement-submitted-view"))
        }
    }
}
