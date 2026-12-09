package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.delay

internal data class StatementTaskLocation(val account:StatementPeriodTarget,val coverage:String?)

// A range is evidence for one cycle only when both ends fit. A payment month alone on
// a card is ambiguous: callers can be asking about a debit month or an original period.
internal fun CloudTaskEntity.statementLocation(s:BookSnapshot):StatementTaskLocation? {
    if(type!="statement" || bookId!=s.book.id)return null
    val account=s.accounts.find{it.id==accountId} ?: return null
    val target=statementTarget()?.takeIf{it.bookId==bookId && it.accountId==account.id}
    val from=target?.from
    val to=target?.to
    val cycles=statementCycles(account,s.cardRules)
    val cycle=when {
        target==null || account.type !in setOf("BANK","CREDIT")->null
        from!=null && to!=null->cycles.takeWhile{it.start.toString()<=from}.lastOrNull()?.takeIf{from<=to && to<=it.end.toString()}
        from!=null || to!=null->null
        target.paymentDate!=null && account.type=="CREDIT"->cycles.takeWhile{it.start.toString()<=target.paymentDate}
            .filter{it.paymentDate?.toString()==target.paymentDate}.singleOrNull()
        target.month!=null && account.type=="BANK"->cycles.takeWhile{it.start.toString().take(7)<=target.month}
            .firstOrNull{it.closingMonth.toString()==target.month}
        else->null
    }
    val coverage=if(from!=null && to!=null)rangeText(from,to) else target?.month
    return StatementTaskLocation(StatementPeriodTarget(bookId,account.id,cycle?.start?.toString(),cycle?.end?.toString()),coverage)
}

@Composable internal fun RefreshCloudTasks(cloud:CloudRepository,bookId:String,connected:Boolean,views:List<CloudTaskView>,statementOnly:Boolean=false) {
    val working=views.any{it.phase in setOf(CloudPhase.SUBMITTED,CloudPhase.QUEUED,CloudPhase.ANALYZING,CloudPhase.REVIEW)}
    LaunchedEffect(cloud,bookId,connected,working) {
        if(connected){
            cloud.refreshActive(bookId,statementOnly)
            while(working){delay(30_000);cloud.refreshActive(bookId,statementOnly)}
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

@Composable internal fun StatementTaskLine(view:CloudTaskView,coverage:String?,connected:Boolean,busy:Boolean,
    onClaim:()->Unit,onConnect:()->Unit,onView:()->Unit) {
    Column(Modifier.fillMaxWidth().testTag("statement-task-"+view.task.localId),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        YText(view.task.title+" · "+view.statementStatus(),15,bold=true,color=LocalYohaku.current.accent)
        coverage?.let{YText(word("资料范围","資料の対象期間")+" · "+it,12)}
        if(view.claimable!=null && view.phase!=CloudPhase.IMPORTED){
            YButton(word("领取并预览","受け取って確認"),onClaim,Modifier.fillMaxWidth().testTag("statement-claim-"+view.task.localId),primary=true,enabled=connected && !busy)
            if(!connected)ReconnectCloudLink(onConnect)
        }else YLink(word("查看任务","タスクを見る"),onView,Modifier.testTag("statement-view-"+view.task.localId))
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
