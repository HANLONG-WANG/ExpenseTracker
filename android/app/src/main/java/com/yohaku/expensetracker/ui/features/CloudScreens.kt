package com.yohaku.expensetracker.ui.features

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import kotlinx.coroutines.CancellationException

/** Cloud handoff desk. The server only moves files; every ledger write still goes through local preview. */
@Composable internal fun CloudScreen(s:BookSnapshot,vm:AppViewModel) {
    YPageHeader(pageName("cloud"))
    val cloud=vm.cloud?:return
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val connection by cloud.connection.collectAsStateWithLifecycle()
    val tasks by remember(s.book.id){cloud.tasks(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    var connect by rememberSaveable{mutableStateOf(false)}
    var unbind by rememberSaveable{mutableStateOf(false)}
    var general by rememberSaveable(s.book.id){mutableStateOf(false)}
    var supplementFor by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var claim by remember(s.book.id){mutableStateOf<CloudReview?>(null)}
    var notice by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var noticeTask by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var showCompleted by rememberSaveable(s.book.id){mutableStateOf(false)}
    val connected=connection?.let{it.bound&&!it.needsReconnect}==true
    var connectionDetails by rememberSaveable(connected){mutableStateOf(false)}
    fun report(taskId:String?,message:String){noticeTask=taskId;notice=message}
    val focus by vm.cloudTaskFocus.collectAsStateWithLifecycle()
    RefreshCloudTasks(cloud,s.book.id,connected,tasks)
    val supplement=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        val id=supplementFor
        if(id!=null&&uris.isNotEmpty())vm.execute(onSuccess={vm.haptic(Haptic.Done);supplementFor=null;report(id,"已补充资料，正在重新提交 / 資料を追加しました。再提出しています")}){cloud.addSupplement(id,uris)}
    }
    val (completed,remaining)=tasks.partition{it.phase in setOf(CloudPhase.IMPORTED,CloudPhase.ARCHIVED)}
    val (pending,ongoing)=remaining.partition{it.phase in setOf(CloudPhase.READY,CloudPhase.NEEDS_INFO,CloudPhase.BLOCKED,CloudPhase.PREPARING,CloudPhase.UPLOADING)}
    val completedNotice=noticeTask?.takeIf { id->completed.any { it.task.localId==id } }
    LaunchedEffect(completedNotice){if(completedNotice!=null)showCompleted=true}
    LaunchedEffect(focus,completed){if(completed.any{it.task.localId==focus})showCompleted=true}
    val taskCard:@Composable (Int,CloudTaskView,Boolean)->Unit={index,view,compact->
        key(view.task.localId){
            val location=remember(view.task,s.accounts,s.cardRules){view.task.statementLocation(s)}
            val canConnect=connected && connection?.origin==view.task.origin
            CloudTaskCard(view,index,busy,canConnect,imported=statementEvidence()?.importedSource(view),focused=view.task.localId==focus,
                onFocused={vm.cloudTaskFocus.value=null},onConnect={connect=true},
                location=location,onOpenPeriod={vm.openStatementPeriod(it)},compact=compact,notice=notice.takeIf{noticeTask==view.task.localId},
                onRetry={vm.execute(onSuccess={vm.haptic(Haptic.Done);report(view.task.localId,"已重新排队上传 / 再アップロードを予約しました")}){cloud.enqueue(view.task.localId)}},
                onRefresh={vm.execute{cloud.refresh(view.task.localId)}},
                onClaim={var result:CloudReview?=null;var commandId:String?=null
                    vm.execute(onSuccess={commandId?.let{vm.openCommandPlan(it)}?:run{claim=result}}){
                        val received=cloud.claim(view.task.localId)
                        if(received.purpose in setOf("command","monthly-review"))commandId=cloud.receiveCommand(received).planId else result=cloud.prepareReview(vm,s.book.id,received)
                    }},
                onSupplement={supplementFor=view.task.localId;supplement.launch(arrayOf("*/*"))},
                onDiscard={vm.execute{cloud.discard(view.task.localId);vm.haptic(Haptic.Removed)}},
                onOpenBatch={batchId->
                    vm.execute(onSuccess={vm.openStatementBatch(batchId,location?.account)}){
                        checkNotNull(vm.repository.db.fileWorkflowDao().statement(s.book.id,batchId)){"此批次已移除 / この資料は削除済みです"}
                    }
                })
        }
    }
    if(pending.isNotEmpty()){
        CloudSection(word("待处理","要対応"),pending.size)
        pending.forEachIndexed{index,view->taskCard(index,view,false)}
    }
    if(ongoing.isNotEmpty()){
        CloudSection(word("进行中","進行中"),ongoing.size)
        ongoing.forEachIndexed{index,view->taskCard(index,view,true)}
    }
    if(completed.isNotEmpty()){
        YLink(word("已完成","完了")+" (${completed.size})",{showCompleted=!showCompleted},Modifier.testTag("cloud-completed-toggle"),arrow=true)
        if(showCompleted)completed.forEachIndexed{index,view->taskCard(index,view,false)}
    }
    if(tasks.isEmpty())YEmpty(word("还没有云端任务。","クラウドタスクはまだありません。"))
    ThemeAuditPanel(word("新建","新規作成")) {
        val gap=when(LocalYohaku.current.id){"journal"->10.dp;"objects"->12.dp;else->8.dp}
        Column(Modifier.fillMaxWidth().testTag("command-entry"),verticalArrangement=Arrangement.spacedBy(gap)){
            YButton(statementUploadLabel(),{vm.openStatementConversion(s.book.id)},Modifier.fillMaxWidth().testTag("statement-cloud-start"),enabled=!busy&&s.accounts.any{it.type in statementUploadTypes})
            YButton(word("云端办理","クラウド手続き"),{vm.navigate("command-submit")},Modifier.fillMaxWidth().testTag("command-new"),enabled=!busy&&connected)
            YButton(word("通用分析","汎用分析"),{general=true},Modifier.fillMaxWidth().testTag("cloud-new-general"),enabled=!busy&&connected)
            YActionRow {
                YLink(word("月度评语与历史","月の振り返り・履歴"),{vm.navigate("monthly-history")},Modifier.testTag("command-monthly-history"))
                YLink(word("方案历史","プランの履歴"),{vm.navigate("command-history")},Modifier.testTag("command-history"))
            }
        }
    }
    if(connected&&!connectionDetails)YLink(word("已连接 ","接続済み ")+connection?.origin.orEmpty().substringAfter("://"),{connectionDetails=!connectionDetails},Modifier.testTag("cloud-connection-toggle"),arrow=true)
    if(!connected||connectionDetails){
        if(connected)YLink(word("收起连接设置","接続設定を閉じる"),{connectionDetails=false},Modifier.testTag("cloud-connection-toggle"))
        CloudConnectionCard(connection,busy,onImport={connect=true},onTest={vm.execute(onSuccess={vm.haptic(Haptic.Done);report(null,"连接正常 / 接続できました")}){cloud.testConnection()}},
            onOpen={connection?.let{context.startActivity(Intent(Intent.ACTION_VIEW,it.origin.toUri()))}},onUnbind={unbind=true})
        YText(word("云端只整理资料。上传中断可继续，结果在本机预览确认后保存。","クラウドで資料を整理します。中断した送信は再開でき、結果は端末で確認して保存します。"),11,color=LocalYohaku.current.muted)
    }
    if(noticeTask==null)notice?.let{YText(localized(it),12,Modifier.testTag("cloud-notice"),color=LocalYohaku.current.accent)}
    if(connect)CloudConnectSheet(vm,cloud,{connect=false},{connect=false;report(null,"已绑定云端分析台 / クラウド分析デスクに接続しました")})
    if(unbind)YSheet(word("解除这台设备的连接","この端末の接続を解除"),{if(!busy)unbind=false}) {
        YText(word("只删除本机保存的连接凭证。已导入的账目、云端任务记录与回执队列保留；如配置可能泄露，请在网页撤销设备。","端末に保存した接続情報のみ削除します。取込済みの記録・タスク履歴・受領通知の予約は残ります。漏えいの恐れがあればWebで端末を取り消してください。"),12,color=LocalYohaku.current.muted)
        YActionRow {
            YButton(word("解除连接","接続を解除"),{vm.execute(onSuccess={unbind=false}){cloud.unbind();vm.haptic(Haptic.Removed)}},Modifier.testTag("cloud-confirm-unbind"),primary=true,enabled=!busy)
            YLink(word("保留连接","接続を保持"),{unbind=false})
        }
    }
    if(general)CloudGeneralSheet(s,vm,cloud,{general=false},{id->general=false;report(id,"任务已排队上传 / タスクのアップロードを予約しました")})
    claim?.let{c->CloudClaimReview(s,vm,cloud,c,{claim=null},{message->claim=null;report(c.claim.localId,message)})}
}

/** Notices set from callbacks keep both languages and are split on display, like repository errors. */@Composable private fun localized(text:String)=if(LocalLanguage.current=="ja")text.substringAfter(" / ",text)else text.substringBefore(" / ")

@Composable private fun CloudSection(title:String,count:Int) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth().padding(top=10.dp).then(when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(bottom=8.dp)
        "journal"->Modifier.rotate(-.6f)
        else->Modifier
    }),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        when(t.id) {
            "magazine"->YText("DISPATCHES",8,color=t.muted,letterSpacing=1.5f)
            "journal"->YText("✳",16,Modifier.clearAndSetSemantics{},color=t.warm)
            else->Box(Modifier.size(10.dp).background(Color(0xffd9a77c),CircleShape))
        }
        YText(title,when(t.id){"journal"->20;"objects"->16;else->17},Modifier.weight(1f),weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal)
        YText(count.toString().padStart(if(t.id=="magazine")2 else 1,'0'),if(t.id=="magazine")20 else 16,number=true,color=if(t.id=="journal")t.warm else t.muted)
    }
}

/** Magazine: a masthead slip. Journal: a taped envelope with a postmark. Objects: a luggage tag. */
@Composable private fun CloudConnectionCard(info:CloudConnectionInfo?,busy:Boolean,onImport:()->Unit,onTest:()->Unit,onOpen:()->Unit,onUnbind:()->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val bound=info?.bound==true&&!info.needsReconnect
    val state=when {
        info==null->word("尚未连接","未接続")
        info.needsReconnect->word("需要重新连接","再接続が必要")
        !info.bound->word("待验证","確認待ち")
        else->word("已连接","接続済み")
    }
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),2.dp.toPx());drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=18.dp)
        "journal"->Modifier.rotate(-.8f).background(Color(0xfffff6df)).drawBehind{
            drawRect(t.line,style=Stroke(1.dp.toPx()))
            // Envelope flap folds drawn as two diagonal hand lines.
            drawLine(t.line,Offset.Zero,Offset(size.width/2,46.dp.toPx()),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))
            drawLine(t.line,Offset(size.width,0f),Offset(size.width/2,46.dp.toPx()),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))
        }.padding(start=17.dp,end=17.dp,top=58.dp,bottom=19.dp)
        else->Modifier.drawBehind{drawRoundRect(Color(0x2bbd9565),Offset(0f,5.dp.toPx()),cornerRadius=androidx.compose.ui.geometry.CornerRadius(22.dp.toPx()))}.background(Color(0xfff2dfb9),RoundedCornerShape(30.dp,22.dp,22.dp,30.dp)).padding(start=46.dp,end=19.dp,top=22.dp,bottom=20.dp)
    }
    Box(Modifier.fillMaxWidth().padding(top=if(journal)14.dp else 4.dp).testTag("cloud-connection").then(frame)) {
        if(journal) {
            Box(Modifier.align(Alignment.TopCenter).offset(y=(-72).dp).size(88.dp,18.dp).rotate(-3f).background(Color(0x80d5bd85)))
            Box(Modifier.align(Alignment.TopEnd).offset(y=(-48).dp).size(58.dp).rotate(-14f).border(1.5.dp,if(bound)t.accent else t.warm,CircleShape).padding(5.dp).border(1.dp,(if(bound)t.accent else t.warm).copy(alpha=.5f),CircleShape),contentAlignment=Alignment.Center) {
                YText(state,9,color=if(bound)t.accent else t.warm)
            }
        }
        if(objects) {
            // Tag eyelet and string, part of the luggage-tag silhouette.
            Box(Modifier.align(Alignment.CenterStart).offset(x=(-31).dp).size(15.dp).background(t.bg,CircleShape).border(2.dp,Color(0xffc99e70),CircleShape))
            Box(Modifier.align(Alignment.CenterStart).offset(x=(-52).dp,y=(-14).dp).size(26.dp,2.dp).rotate(28f).background(Color(0xffb88a5e)))
        }
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(journal)10.dp else 12.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText(when(t.id){"magazine"->"CONNECTION / DEVICE";"journal"->word("寄往云端的信封","クラウドへの封筒");else->"MY CLOUD TAG"},if(journal)12 else 8,Modifier.weight(1f),color=if(journal)t.warm else t.muted,letterSpacing=if(t.id=="magazine")1.5f else 0f)
                if(!journal)YText(state,if(objects)10 else 9,Modifier.testTag("cloud-connection-state").then(if(objects)Modifier.background(if(bound)Color(0xffe3e7d6)else Color(0xffefd3ad),RoundedCornerShape(8.dp)).padding(horizontal=9.dp,vertical=5.dp)else Modifier.border(1.dp,if(bound)t.accent else t.warm).padding(horizontal=8.dp,vertical=4.dp)),color=if(objects)if(bound)Color(0xff7b8663)else Color(0xffa57a47)else if(bound)t.accent else t.warm)
            }
            YText(info?.origin?.substringAfter("://")?:word("连接一台私人分析台","私用の分析デスクにつなぐ"),when(t.id){"journal"->21;"objects"->18;else->22},lineHeightMultiplier=1.4f)
            if(info!=null)YText(word("设备 ","端末 ")+info.deviceId+" · API v"+info.apiVersion,if(journal)11 else 9,color=t.muted,number=true)
            else YText(word("在网页登录后生成连接配置，粘贴或选择文件导入。令牌只加密保存在本机。","Webでログインして接続設定を作成し、貼り付けかファイルで取り込みます。トークンは端末内で暗号化して保存します。"),if(journal)12 else 10,color=t.muted,lineHeightMultiplier=1.9f)
            if(info?.needsReconnect==true)YText(word("设备令牌已失效或被撤销。上传已暂停，请导入新的连接配置。","端末トークンが無効か取り消されました。アップロードを止めています。新しい接続設定を取り込んでください。"),12,color=t.warm)
            if(!bound)YButton(word("导入连接配置","接続設定を取込"),onImport,Modifier.fillMaxWidth().testTag("cloud-import-config"),primary=true,enabled=!busy)
            if(info!=null){
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    if(bound)YButton(word("更换配置","設定を変更"),onImport,Modifier.weight(1f).fillMaxHeight().testTag("cloud-import-config"),enabled=!busy)
                    YButton(word("测试连接","接続テスト"),onTest,Modifier.weight(1f).fillMaxHeight().testTag("cloud-test"),enabled=!busy)
                }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    YLink(word("打开网页工作台","Webデスクを開く"),onOpen,Modifier.testTag("cloud-open-web"))
                    if(!busy)YLink(word("解除","解除"),onUnbind,Modifier.testTag("cloud-unbind"))
                }
            }
        }
    }
}

private fun CloudPhase.step()=when(this) {
    CloudPhase.PREPARING,CloudPhase.UPLOADING,CloudPhase.BLOCKED->0
    CloudPhase.SUBMITTED,CloudPhase.QUEUED->1
    CloudPhase.ANALYZING,CloudPhase.NEEDS_INFO,CloudPhase.REVIEW->2
    CloudPhase.READY->3
    CloudPhase.ARCHIVED->4
    // Past the last stop: every step is done, none is current.
    CloudPhase.IMPORTED->5
}
@Composable internal fun CloudPhase.label()=when(this) {
    CloudPhase.PREPARING->word("准备资料","資料を準備")
    CloudPhase.UPLOADING->word("上传中","アップロード中")
    CloudPhase.SUBMITTED->word("已提交","提出済み")
    CloudPhase.QUEUED->word("待分析","分析待ち")
    CloudPhase.ANALYZING->word("分析中","分析中")
    CloudPhase.NEEDS_INFO->word("待补资料","資料の追加待ち")
    CloudPhase.REVIEW->word("结果待检查","結果を確認中")
    CloudPhase.READY->word("结果可领取","結果を受取可能")
    CloudPhase.IMPORTED->word("已导入","取込済み")
    CloudPhase.ARCHIVED->word("已归档","アーカイブ済み")
    CloudPhase.BLOCKED->word("已暂停","停止中")
}
/** The five-step route is drawn per theme: rules, a pencil trail or beads. */
@Composable private fun CloudTrack(step:Int) {
    val t=LocalYohaku.current
    val current=t.accent
    Box(Modifier.width(48.dp).clearAndSetSemantics{}) {
        when(t.id) {
            "magazine"->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                repeat(5){i->Box(Modifier.weight(1f).height(if(i==step)3.dp else 1.dp).background(if(i<step)t.ink else if(i==step)current else t.line))}
            }
            "journal"->Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                val gap=size.width/5;val y=size.height/2
                drawLine(t.line,Offset(gap/2,y),Offset(size.width-gap/2,y),1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx())))
                repeat(5){i->
                    val c=Offset(gap*i+gap/2,y+if(i%2==0)-1.dp.toPx()else 1.dp.toPx())
                    if(i<step)drawCircle(t.accent.copy(alpha=.75f),2.dp.toPx(),c)
                    else drawCircle(if(i==step)current else t.line,if(i==step)3.dp.toPx()else 2.dp.toPx(),c,style=Stroke(if(i==step)2.dp.toPx()else 1.dp.toPx()))
                }
            }
            else->Row(Modifier.fillMaxWidth().background(Color(0xfff0e4ce),RoundedCornerShape(11.dp)).padding(horizontal=4.dp,vertical=4.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                repeat(5){i->Box(Modifier.size(5.dp).background(if(i<step)Color(0xffc8a27a)else if(i==step)current else Color(0xfffff8ec),CircleShape).border(1.dp,Color(0xffdcc4a0),CircleShape))}
            }
        }
    }
}

@Composable private fun CloudTaskCard(view:CloudTaskView,index:Int,busy:Boolean,connected:Boolean,compact:Boolean,notice:String?,onRetry:()->Unit,onRefresh:()->Unit,onClaim:()->Unit,onSupplement:()->Unit,onDiscard:()->Unit,focused:Boolean,onFocused:()->Unit,onConnect:()->Unit,location:StatementTaskLocation?,imported:Pair<Int,StatementFile>?,onOpenPeriod:(StatementPeriodTarget)->Unit,onOpenBatch:(String)->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val task=view.task;val phase=view.phase
    val warn=phase in listOf(CloudPhase.BLOCKED,CloudPhase.NEEDS_INFO)
    var expanded by rememberSaveable(task.localId){mutableStateOf(false)}
    val focusRequester=remember{BringIntoViewRequester()}
    LaunchedEffect(focused){if(focused){expanded=true;withFrameNanos{};focusRequester.bringIntoView();onFocused()}}
    val shape=RoundedCornerShape(19.dp,19.dp,10.dp,10.dp)
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(top=17.dp,bottom=4.dp)
        "journal"->Modifier.rotate(if(index%2==0)-.5f else .4f).background(Color(0xfffff8e7)).border(1.dp,t.line).padding(start=15.dp,end=15.dp,top=20.dp,bottom=16.dp)
        else->Modifier.background(Color(0xfffff8e7),shape).border(1.dp,Color(0xffe1ccaa),shape).padding(horizontal=15.dp,vertical=19.dp)
    }
    Box(Modifier.fillMaxWidth().padding(top=8.dp).testTag("cloud-task-${task.localId}").then(frame)) {
        if(journal)Box(Modifier.align(Alignment.TopStart).offset(x=(-4).dp,y=(-27).dp).size(54.dp,14.dp).rotate(-6f).background(Color(0x66b3bba7)))
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            val status=if(phase==CloudPhase.IMPORTED && task.purpose=="monthly-review")word("月评已保存","月次レビュー保存済み")else phase.label()
            Row(Modifier.fillMaxWidth().bringIntoViewRequester(focusRequester).then(if(compact)Modifier.clickable{expanded=!expanded}.testTag("cloud-expand-${task.localId}")else Modifier),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                YText(task.title,if(compact)14 else if(journal)21 else 17,Modifier.weight(1f),maxLines=if(compact&&!expanded)1 else Int.MAX_VALUE,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                YText(status,11,Modifier.testTag("cloud-phase-${task.localId}"),color=if(warn)t.warm else t.accent)
                if(compact)CloudTrack(phase.step())
            }
            notice?.let{YText(localized(it),12,Modifier.testTag("cloud-notice"),color=t.accent)}
            if(compact&&!expanded)return@Column
            val sources=view.transfers.filterNot{task.type=="statement" && java.io.File(it.path).name=="identifiers.json"}
            val uploaded=sources.count{it.fileId!=null}
            YText(listOf(java.time.Instant.ofEpochMilli(task.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString(),
                word("资料 $uploaded/${sources.size} 份","資料 $uploaded/${sources.size} 件"),
                view.remote?.inputRevision?.let{word("输入第${it}版","入力 第${it}版")}).filterNotNull().joinToString(" · "),if(journal)12 else 11,color=t.muted)
            task.lastError?.let{YText(localized(it),11,color=t.warm)}
            if(phase==CloudPhase.NEEDS_INFO)view.latestEventMessages.firstOrNull()?.let{YText(word("分析台留言：","分析デスクより：")+it,12,color=t.warm)}
            view.claimable?.let{r->
                r.summary?.takeIf{it.isNotBlank()}?.let{YText(it,12)}
            }
            view.ackWarnings.forEach{YText(localized(it),10,color=t.warm)}
            if(view.savedAckPending)YText(if(task.type=="statement"){
                val versions=view.imports.filter{item->view.pendingAcks.any{it.resultId==item.resultId && it.status=="imported"}}
                    .map{it.resultVersion}.distinct().sorted().joinToString("、"){"v$it"}
                word("资料 $versions 已导入，回执待发送。","資料 $versions は取込済みです。受領通知は送信待ちです。")
            }else if(task.purpose=="monthly-review")word("月评已保存，回执待发送。","月次レビューを保存しました。受領通知は送信待ちです。")
                else word("本地已导入，回执待发送。","端末に取り込みました。受領通知は送信待ちです。"),10,color=t.muted)
            if(view.failedAckPending)YText(word("导入失败回执待发送。","取込失敗の通知は送信待ちです。"),10,color=t.warm)
            if(view.pendingAcks.isEmpty())view.latestSentAck?.let { ack ->
                YText(if(ack.status=="failed")word("导入失败回执已发送。","取込失敗の通知を送信しました。")
                    else word("保存回执已发送。","保存の通知を送信しました。"),10,color=t.muted)
            }
            if(view.claimable!=null && phase!=CloudPhase.IMPORTED){
                YButton(word("领取结果并预览","結果を受け取って確認"),onClaim,Modifier.fillMaxWidth().testTag("cloud-claim-${task.localId}"),primary=true,enabled=!busy&&connected)
                if(!connected)ReconnectCloudLink(onConnect)
            }else when(phase) {
                CloudPhase.BLOCKED,CloudPhase.PREPARING,CloudPhase.UPLOADING->if(!task.connectionBlocked)YButton(word("继续上传","アップロードを再開"),onRetry,Modifier.fillMaxWidth().testTag("cloud-retry-${task.localId}"),primary=true,enabled=!busy&&connected)
                CloudPhase.NEEDS_INFO->YButton(word("补充资料","資料を追加"),onSupplement,Modifier.fillMaxWidth().testTag("cloud-supplement-${task.localId}"),primary=true,enabled=!busy)
                else->{}
            }
            val saved=if(task.type=="statement")view.imports.sortedByDescending{it.resultVersion}.distinctBy{it.localRef} else emptyList()
            location?.let{StatementRequestFacts(view,it.coverage,imported)}
            YActionRow {
                location?.let{where->
                    YLink(if(where.account.from!=null)word("查看对应账期","対象の照合期間を見る") else word("查看核对账户","照合口座を見る"),
                        {onOpenPeriod(where.account)},Modifier.testTag("cloud-continue-period-${task.localId}"))
                }
                if(!busy && task.taskId!=null && phase!=CloudPhase.IMPORTED)YLink(word("刷新状态","状態を更新"),onRefresh,Modifier.testTag("cloud-refresh-${task.localId}"))
                saved.forEach{item->YLink(word("资料","資料")+" v"+item.resultVersion,{onOpenBatch(item.localRef)},Modifier.testTag("cloud-open-batch-${item.localRef}"))}
                if(!busy && task.taskId==null)YLink(word("放弃","破棄"),onDiscard,Modifier.testTag("cloud-discard-${task.localId}"))
            }
        }
    }
}

@Composable internal fun CloudConnectSheet(vm:AppViewModel,cloud:CloudRepository,onClose:()->Unit,onBound:()->Unit) {
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    var raw by rememberSaveable{mutableStateOf("")}
    var parsed by remember{mutableStateOf<CloudConnectionConfig?>(null)}
    fun parse(text:String){var result:CloudConnectionConfig?=null;vm.execute(onSuccess={parsed=result}){result=cloud.parseConfig(text)}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null){var text="";vm.execute(onSuccess={raw=text;parse(text)}){text=readUtf8Document(context,uri)}}}
    YSheet(word("导入连接配置","接続設定を取込"),{if(!busy)onClose()}) {
        val config=parsed
        if(config==null) {
            YText(word("在网页工作台的「设备连接」生成配置。它只显示一次，请勿放进聊天、截图或源码。","Webデスクの「端末接続」で設定を作成します。一度だけ表示されるため、チャット・スクリーンショット・ソースに置かないでください。"),12,color=LocalYohaku.current.muted,lineHeightMultiplier=1.9f)
            YField(word("粘贴配置 JSON","設定JSONを貼り付け"),raw,{raw=it},Modifier.testTag("cloud-config-text"),multiline=true)
            YButton(word("检查配置","設定を確認"),{parse(raw)},Modifier.fillMaxWidth().testTag("cloud-config-parse"),primary=true,enabled=!busy&&raw.isNotBlank())
            YButton(word("选择配置文件","設定ファイルを選択"),{picker.launch(arrayOf("application/json","text/plain","application/octet-stream"))},Modifier.fillMaxWidth().testTag("cloud-config-file"),enabled=!busy)
        } else {
            YText(word("请确认目标网站与设备。确认后加密保存并测试连接。","接続先と端末を確認してください。確定すると暗号化保存し、接続テストを行います。"),12,color=LocalYohaku.current.muted)
            RecordFacts(listOf(word("网站","サイト") to config.baseUrl.substringAfter("://"),word("设备 ID","端末ID") to config.id,word("接口版本","APIバージョン") to config.apiVersion.toString()),framed=true)
            YActionRow {
                YButton(word("确认保存并测试","保存して接続テスト"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);raw="";onBound()}){cloud.bind(config)}},Modifier.testTag("cloud-config-confirm"),primary=true,enabled=!busy)
                YLink(word("返回修改","戻って修正"),{parsed=null})
            }
        }
    }
}

/** Shared handoff form: title, free note, picked source files. Files are copied in before anything is sent. */
@Composable private fun CloudGeneralSheet(s:BookSnapshot,vm:AppViewModel,cloud:CloudRepository,onClose:()->Unit,onQueued:(String)->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var title by rememberSaveable(s.book.id){mutableStateOf("")}
    var note by rememberSaveable(s.book.id){mutableStateOf("")}
    var files by remember(s.book.id){mutableStateOf(listOf<Uri>())}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->files=(files+uris).distinct()}
    YSheet(word("通用分析任务","汎用分析タスク"),{if(!busy)onClose()}) {
        YText(word("结果按文本或文件领取后另存，不会套用到小票或流水导入。","結果はテキスト・ファイルとして保存し、レシートや明細の取込には使いません。"),12,color=LocalYohaku.current.muted)
        YField(word("任务名称","タスク名"),title,{title=it.take(150)},Modifier.testTag("cloud-general-title"))
        YField(word("给分析台的说明","分析デスクへの説明"),note,{note=it},Modifier.testTag("cloud-general-note"),multiline=true)
        CloudPickedFiles(files,{files=files-it})
        YButton(word("添加文件","ファイルを追加"),{picker.launch(arrayOf("*/*"))},Modifier.fillMaxWidth().testTag("cloud-general-files"),enabled=!busy)
        YButton(word("上传并提交","アップロードして提出"),{var id="";vm.execute(onSuccess={vm.haptic(Haptic.Done);onQueued(id)}){id=cloud.prepareGeneralTask(s.book.id,files,title,note)}},Modifier.fillMaxWidth().testTag("cloud-general-submit"),primary=true,enabled=!busy&&title.isNotBlank()&&files.isNotEmpty())
    }
}

@Composable internal fun CloudPickedFiles(files:List<Uri>,onRemove:(Uri)->Unit,unreadable:Set<Uri> = emptySet()) {
    val context=LocalContext.current
    val t=LocalYohaku.current
    if(files.isEmpty())return
    ReceiptPaper(packageTree=true) {
        files.forEachIndexed{i,uri->
            val name=remember(uri){runCatching{context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0)else null}}.getOrNull()?:uri.lastPathSegment.orEmpty()}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText((i+1).toString().padStart(2,'0'),10,color=t.muted,number=true)
                Column(Modifier.weight(1f)) {
                    YText(name,11)
                    if(uri in unreadable)YText(word("无法读取，请移除后重新选择","読み込めません。削除して選び直してください"),11,color=t.warm)
                }
                YLink(word("移除","削除"),{onRemove(uri)})
            }
        }
    }
}

internal data class CloudReview(val claim:CloudClaim,val statement:StatementImportPreview?=null,
    val receipt:ReceiptBackfillPreview?=null,val error:String?=null)

internal suspend fun CloudRepository.prepareReview(vm:AppViewModel,bookId:String,claim:CloudClaim):CloudReview {
    return try {
        require(claim.bookId==bookId){"结果属于其他账本，请切换后再领取 / 結果は別の帳簿のものです。切り替えてから受け取ってください"}
        when(claim.type){
            "statement"->CloudReview(claim,statement=previewClaimedStatement(claim))
            "receipt"->CloudReview(claim,receipt=vm.repository.previewReceiptItems(bookId,claim.text))
            else->CloudReview(claim)
        }
    }catch(e:CancellationException){throw e}
    catch(e:Exception){CloudReview(claim,error=e.message ?: "预览失败 / プレビューできません")}
}

/** The claim and its verified local preview are delivered together to the sheet. */
@Composable internal fun CloudClaimReview(s:BookSnapshot,vm:AppViewModel,cloud:CloudRepository,review:CloudReview,onClose:()->Unit,onDone:(String)->Unit) {
    val claim=review.claim
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(review){if(review.error!=null)vm.haptic(Haptic.Error)}
    val directory=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->if(uri!=null){
        val name="yohaku-cloud-${claim.taskId.take(8)}-v${claim.resultVersion}.txt"
        vm.execute(onSuccess={vm.haptic(Haptic.Done);onDone("结果已保存 / 結果を保存しました")}) {
            writeNewTreeDocument(context,uri,name,"text/plain"){out->claim.file.inputStream().use{it.copyTo(out)}}
            cloud.recordGeneralSaved(claim,name)
        }
    }}
    val r=review.receipt
    if(r!=null) {
        ReceiptBackfillSheet(s,r,busy,onClose={if(!busy)onClose()},onReselect={if(!busy)onClose()},onSave={stale,replacement->
            vm.execute(onSuccess={vm.haptic(Haptic.Done);onDone("商品明细已保存，回执已排队 / 商品明細を保存し、受領通知を予約しました")}) {
                try{cloud.saveClaimedReceiptItems(claim,r,stale,replacement)}catch(e:Exception){cloud.reportFailed(claim);throw e}
            }
        })
        return
    }
    YSheet(word("云端结果预览","クラウド結果の確認"),{if(!busy)onClose()}) {
        claim.summary?.takeIf{it.isNotBlank()}?.let{YText(it,12)}
        review.error?.let {
            YText(localized(it),12,color=LocalYohaku.current.warm)
            YText(word("结果保留在云端，可以修正本地资料后再次领取；确认无法导入时可向分析台报告。","結果はクラウドに残ります。端末の資料を直して再度受け取るか、取り込めない場合は分析デスクへ報告できます。"),11,color=LocalYohaku.current.muted)
            YButton(word("报告无法导入","取込不可を報告"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);onDone("已报告导入失败 / 取込失敗を報告しました")}){cloud.reportFailed(claim)}},Modifier.testTag("cloud-report-failed"),enabled=!busy)
        }
        review.statement?.let{p->
            StatementPreviewContent(s,vm,p,claim.statementTarget,busy,onClose,
                onSaved={onDone("资料 v${claim.resultVersion} 已归档 / 資料 v${claim.resultVersion} を保存しました")},allowArchive=true,
                save={overlap->try{cloud.saveClaimedStatement(claim,p,overlap)}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){cloud.reportFailed(claim);throw e}})
        }
        if(claim.type=="general") {
            ReceiptPaper{YText(claim.text.take(4000),11)}
            YButton(word("选择文件夹保存结果","フォルダを選んで保存"),{directory.launch(null)},Modifier.fillMaxWidth().testTag("cloud-general-save"),primary=true,enabled=!busy)
        }
        if(review.statement==null&&!busy)YLink(word("稍后再领取","あとで受け取る"),onClose,Modifier.testTag("cloud-claim-later"))
    }
}

/** Entry strip on the receipt page. Magazine: a ruled dispatch line; journal: a pinned note; objects: a parcel pill. */
@Composable internal fun CloudHandoffStrip(title:String,description:String,tag:String,content:@Composable ColumnScope.()->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx());drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(vertical=17.dp)
        "journal"->Modifier.rotate(.6f).background(Color(0xffeef1e6)).drawBehind{drawRect(t.accent.copy(alpha=.45f),style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))))}.padding(start=16.dp,end=16.dp,top=20.dp,bottom=16.dp)
        else->Modifier.background(Color(0xffe8e9dc),RoundedCornerShape(24.dp,24.dp,30.dp,24.dp)).padding(horizontal=18.dp,vertical=18.dp)
    }
    Box(Modifier.fillMaxWidth().padding(top=6.dp).testTag(tag).then(frame)) {
        if(t.id=="journal")Box(Modifier.align(Alignment.TopCenter).offset(y=(-27).dp).size(12.dp).background(t.warm.copy(alpha=.8f),CircleShape))
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                when(t.id) {
                    "magazine"->YText("→ CLOUD",8,color=t.accent,letterSpacing=1.5f)
                    "journal"->YText("✳",15,Modifier.clearAndSetSemantics{},color=t.warm)
                    else->Box(Modifier.size(28.dp).background(Color(0xffd5dbbf),RoundedCornerShape(10.dp)).padding(6.dp)){YIcon("file",Modifier.fillMaxSize(),Color(0xff7b8663))}
                }
                YText(title,when(t.id){"journal"->18;"objects"->15;else->16},weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal)
            }
            YText(description,if(t.id=="journal")12 else 10,color=t.muted,lineHeightMultiplier=1.9f)
            content()
        }
    }
}

@Composable internal fun cloudReady(vm:AppViewModel):Boolean {
    val info by (vm.cloud?.connection?:return false).collectAsStateWithLifecycle()
    return info?.bound==true&&!info!!.needsReconnect
}

/** Receipts leave as the same original-byte ZIP parts; registration happens only after the cloud confirms submission. */
@Composable internal fun CloudReceiptHandoff(s:BookSnapshot,vm:AppViewModel,selected:List<String>,onQueued:()->Unit) {
    val cloud=vm.cloud?:return
    val busy by vm.busy.collectAsStateWithLifecycle()
    val ready=cloudReady(vm)
    var open by rememberSaveable(s.book.id){mutableStateOf(false)}
    var title by rememberSaveable(s.book.id){mutableStateOf("")}
    var note by rememberSaveable(s.book.id){mutableStateOf("")}
    val defaultTitle=word("${java.time.LocalDate.now()} 小票整理 · ${selected.size} 组","${java.time.LocalDate.now()} レシート整理・${selected.size} 組")
    CloudHandoffStrip(word("交给云端整理","クラウドで整理"),if(ready)word("把选中的小票交给云端整理商品明细。","選んだレシートの商品明細をクラウドで整理します。")else word("小票由云端分析台整理。先连接分析台，再上传所选小票。","レシートはクラウド分析デスクで整理します。先に接続してから、選んだレシートを送信します。"),"receipt-cloud-handoff") {
        if(ready)YButton(word("上传所选小票 ↗","選択したレシートを送信 ↗"),{title=defaultTitle;open=true},Modifier.fillMaxWidth().testTag("receipt-cloud-upload"),primary=true,enabled=!busy&&selected.isNotEmpty())
        else YButton(word("连接云端分析台","クラウド分析デスクに接続"),{vm.navigate("cloud")},Modifier.fillMaxWidth().testTag("receipt-cloud-connect"),primary=true)
    }
    if(open)YSheet(word("确认交给云端","クラウドへ渡す内容"),{if(!busy)open=false}) {
        ReceiptHandoffSummary("YOHAKU / CLOUD RECEIPTS",word("${selected.size} 组小票","${selected.size} 組のレシート"),"")
        YField(word("任务名称","タスク名"),title,{title=it.take(150)},Modifier.testTag("receipt-cloud-title"))
        YField(word("补充说明（可选）","補足（任意）"),note,{note=it},Modifier.testTag("receipt-cloud-note"),multiline=true)
        YActionRow {
            YButton(word("打包并上传","まとめて送信"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);open=false;note="";onQueued()}){cloud.prepareReceiptTask(s.book.id,selected.toSet(),title,note)}},Modifier.testTag("receipt-cloud-confirm"),primary=true,enabled=!busy&&title.isNotBlank())
            YLink(word("返回小票工作台","レシート整理へ戻る"),{open=false})
        }
    }
}

@Composable private fun StatementImageHint() {
    YText(word("优先截取带期间抬头的明细列表。","対象期間の見出しが入るように明細一覧を撮影してください。"),
        13,Modifier.testTag("statement-image-hint"),color=LocalYohaku.current.muted)
}

@Composable internal fun statementUploadLabel(type:String?=null)=when(type){
    "BANK"->word("上传银行明细","銀行明細をアップロード")
    "CREDIT"->word("上传卡账单明细","カード明細をアップロード")
    "LOAN"->word("上传贷款明细","ローン明細をアップロード")
    else->word("上传官方明细","明細をアップロード")
}

internal fun StatementReviewProjection.evidenceTarget(question:String,rowId:String?=null)=StatementImportSeed(
    batch.bookId,batch.accountId,question,file.statement_info?.original_period,
    file.statement_info?.period_from?:file.from,file.statement_info?.period_to?:file.to,
    file.statement_info?.payment_date,batch.id,rowId)

@Composable internal fun StatementEvidenceLink(vm:AppViewModel,target:StatementImportSeed,onOpen:()->Unit={}) {
    val state by vm.state.collectAsStateWithLifecycle()
    val type=(state as? AppState.Ready)?.snapshot?.accounts?.find{it.id==target.accountId}?.type
    YLink(statementUploadLabel(type),{
        val period=vm.statementPeriod.value?.takeIf{target.batchId!=null && it.bookId==target.bookId && it.accountId==target.accountId && it.from!=null && it.to!=null}
        onOpen();vm.openStatementConversion(if(period==null)target else target.copy(from=period.from,to=period.to))
    },Modifier.testTag("statement-evidence-${target.rowId?:target.billId?:target.accountId}"))
}

internal val statementUploadTypes=setOf("BANK","CREDIT","LOAN")

@Composable internal fun StatementTargetHandoff(s:BookSnapshot,vm:AppViewModel,onSubmitted:(String)->Unit) {
    val requested by vm.statementUpload.collectAsStateWithLifecycle()
    val request=requested?.takeIf{it.bookId==s.book.id} ?: return
    val target=request.target
    val accounts=s.accounts.filter{it.type in statementUploadTypes}
    var selected by rememberSaveable(s.book.id,target){mutableStateOf(target?.accountId ?: accounts.firstOrNull()?.id)}
    val account=accounts.find{it.id==selected} ?: return
    val seed=target ?: StatementImportSeed(s.book.id,account.id,"")
    val busy by vm.busy.collectAsStateWithLifecycle()
    val connection=vm.cloud?.connection?.collectAsStateWithLifecycle()?.value
    val ready=connection?.bound==true && !connection.needsReconnect
    var connecting by rememberSaveable(seed){mutableStateOf(false)}
    val batches by remember(s.book.id){vm.repository.db.fileWorkflowDao().statements(s.book.id)}.collectAsStateWithLifecycle(emptyList())
    val allTasks by remember(seed.bookId){vm.repository.db.cloudDao().tasks(seed.bookId)}.collectAsStateWithLifecycle(null)
    val tasks=(allTasks ?: return).filter{it.task.type=="statement" && it.task.accountId==seed.accountId}
    val pendingTasks=tasks.mapNotNull{relation->
        val location=relation.task.statementLocation(s)?:return@mapNotNull null
        val request=relation.task.statementTarget()?:return@mapNotNull null
        val matches=seed.from!=null && ((location.account.from==seed.from && location.account.to==seed.to) ||
            (seed.to!=null && request.from!=null && request.to!=null && request.from<=seed.to && request.to>=seed.from)) ||
            seed.billId!=null && seed.billId==request.billId || seed.paymentDate!=null && seed.paymentDate==request.paymentDate ||
            seed.month!=null && seed.month==request.month
        if(!matches)return@mapNotNull null
        cloudTaskView(relation.task,relation.transfers,relation.imports,relation.acks).takeUnless{it.phase in setOf(CloudPhase.IMPORTED,CloudPhase.ARCHIVED)}
    }
    var claiming by remember(seed){mutableStateOf<CloudReview?>(null)}
    val matching=remember(batches,tasks,seed){
        val requestedBatches=tasks.filter{t->t.task.statementTarget()?.let{request->
            (seed.billId!=null&&request.billId==seed.billId)||(seed.from!=null&&request.from==seed.from&&request.to==seed.to)||
                (seed.paymentDate!=null&&request.paymentDate==seed.paymentDate)||(seed.month!=null&&request.month==seed.month)
        }==true}.flatMap{it.imports}.map{it.localRef}.toSet()
        batches.filter{batch->
            if(batch.accountId!=seed.accountId)return@filter false
            val f=FileProtocols.statement(batch.originalJson)
            val info=f.statement_info
            batch.id in requestedBatches || batch.id==seed.batchId || (seed.from!=null&&seed.to!=null&&f.from<=seed.to&&f.to>=seed.from) ||
                (seed.paymentDate!=null&&info?.payment_date==seed.paymentDate) ||
                (seed.month!=null&&(info?.original_period==seed.month||info?.payment_date?.take(7)==seed.month||
                    seed.month in f.from.take(7)..f.to.take(7)))
        }
    }
    var addingFiles by rememberSaveable(seed){mutableStateOf(false)}
    var files by rememberSaveable(seed){mutableStateOf(arrayListOf<Uri>())}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->files=ArrayList((files+uris).distinct())}
    var parent by rememberSaveable(seed){mutableStateOf(seed.batchId)}
    val defaultTitle=account.name+" · "+word("流水核对","明細照合")
    var title by rememberSaveable(seed){mutableStateOf(defaultTitle)}
    var note by rememberSaveable(seed){mutableStateOf("")}
    fun close(){vm.statementUpload.value=null}
    if(connecting){
        vm.cloud?.let{CloudConnectSheet(vm,it,{connecting=false},{connecting=false})}
        return
    }
    claiming?.let{review->
        CloudClaimReview(s,vm,requireNotNull(vm.cloud),review,{claiming=null},{msg->
            claiming=null;close();vm.desktopNotice(s.book.id,msg.substringBefore(" / "),msg.substringAfter(" / "),NoticeTone.SUCCESS)
        })
        return
    }
    YSheet(statementUploadLabel(account.type.takeIf{target!=null}),{if(!busy)close()}) {
        if(target==null){
            YSelect(word("目标账户","対象口座"),account.id,accounts.map{it.id to "${it.name} · ${it.currency}"},{selected=it},Modifier.testTag("statement-upload-account"))
            YField(word("任务名称","タスク名"),title,{title=it.take(150)},Modifier.testTag("statement-cloud-title"))
        }else ThemeAuditPanel(account.name,Modifier.testTag("statement-target")) {
            if(seed.batchId!=null)SupplementNotice()
            RecordFacts(listOfNotNull(seed.month?.takeIf{seed.from==null}?.let{word("所选月份","選択月") to it},
                seed.from?.let{word("待核期间","照合期間") to "$it — ${seed.to}"},
                seed.paymentDate?.let{word("扣款日","引落日") to it}))
            pendingTasks.forEach{view->
                StatementTaskLine(view,view.task.statementLocation(s)?.coverage,statementEvidence()?.importedSource(view),ready && connection?.origin==view.task.origin,busy,
                    onClaim={vm.execute{val service=requireNotNull(vm.cloud);claiming=service.prepareReview(vm,s.book.id,service.claim(view.task.localId))}},
                    onConnect={connecting=true},onView={close();vm.openCloudTask(view.task.localId)})
            }
            if(matching.isNotEmpty() || pendingTasks.isEmpty())YText(if(matching.isEmpty())word("还没有这段时间的资料","この期間の資料はまだありません")else word("已有 ${matching.size} 份资料","保存済みの資料 ${matching.size} 件"),13)
            matching.filter{it.id!=seed.batchId}.forEach{b->
                val f=FileProtocols.statement(b.originalJson)
                YLink(word("查看已存资料","保存資料を見る")+" · "+f.from+" — "+f.to,{
                    close();vm.openStatementBatch(b.id,seed.from?.let{StatementPeriodTarget(s.book.id,account.id,it,seed.to)})
                },Modifier.testTag("statement-target-batch-${b.id}"))
            }
        }
        if(target!=null && pendingTasks.isNotEmpty() && !addingFiles){
            YLink(word("另行上传明细","別の明細をアップロード"),{addingFiles=true},Modifier.testTag("statement-upload-another"))
            return@YSheet
        }
        if(target!=null && seed.batchId==null&&matching.isNotEmpty()){
            val independent=word("独立保存","単独で保存")
            val options=listOf(null as String? to independent)+matching.map{b->
                val f=FileProtocols.statement(b.originalJson)
                b.id as String? to (f.source+" · "+f.from)
            }
            YSelect(word("补充哪份资料","補完する資料"),parent,options,{parent=it},Modifier.testTag("statement-target-parent"))
        }
        // The caller's context (e.g. which row differs) goes to the cloud as-is; the field is only for the user's own words.
        if(seed.note.isNotBlank())YText(seed.note,12,Modifier.testTag("statement-target-context"),color=LocalYohaku.current.muted)
        YField(word("补充说明（选填）","補足（任意）"),note,{note=it},Modifier.testTag("statement-target-question"),multiline=true)
        CloudPickedFiles(files,{files=ArrayList(files-it)})
        StatementImageHint()
        val pick:@Composable ()->Unit={YButton(word("选择截图或原件","画像・原本を選ぶ"),{picker.launch(arrayOf("*/*"))},Modifier.testTag("statement-target-files"),enabled=!busy)}
        if(ready){
            pick()
            YButton(word("提交流水转换","明細変換を依頼"),{
                var id=""
                vm.execute(onSuccess={vm.haptic(Haptic.Done);close();onSubmitted(id)}) {
                    id=requireNotNull(vm.cloud).prepareStatementTask(s.book.id,account.id,files,title.take(150),
                        listOf(seed.note,note).filter{it.isNotBlank()}.joinToString("\n"),target?.copy(batchId=parent))
                }
            },Modifier.fillMaxWidth().testTag("statement-target-submit"),primary=true,enabled=!busy&&files.isNotEmpty()&&title.isNotBlank())
        }else {
            YButton(word("连接后上传银行明细","接続して銀行明細をアップロード"),{connecting=true},Modifier.fillMaxWidth().testTag("statement-target-connect"),primary=true)
            pick()
        }
    }
}
