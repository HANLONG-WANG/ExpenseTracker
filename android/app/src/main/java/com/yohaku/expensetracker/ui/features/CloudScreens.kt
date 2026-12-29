package com.yohaku.expensetracker.ui.features

import android.content.Intent
import com.yohaku.expensetracker.ui.features.travel.TravelDesk
import com.yohaku.expensetracker.ui.features.travel.GoogleTextRisk
import com.yohaku.expensetracker.ui.features.travel.labelWithSource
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.yohaku.expensetracker.data.db.StatementBatchEntity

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
    var discarding by rememberSaveable(s.book.id){mutableStateOf<String?>(null)}
    var showCompleted by rememberSaveable(s.book.id){mutableStateOf(false)}
    val connected=connection?.let{it.bound&&!it.needsReconnect}==true
    var connectionDetails by rememberSaveable(connected){mutableStateOf(false)}
    // Messages from callbacks keep both languages, like repository errors.
    fun report(message:String)=vm.desktopNotice(s.book.id,message.substringBefore(" / "),message.substringAfter(" / "),NoticeTone.SUCCESS)
    val focus by vm.cloudTaskFocus.collectAsStateWithLifecycle()
    val supplement=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        val id=supplementFor
        if(id!=null&&uris.isNotEmpty())vm.execute(onSuccess={vm.haptic(Haptic.Done);supplementFor=null;report("已补充资料，正在重新提交 / 資料を追加しました。再提出しています")}){cloud.addSupplement(id,uris)}
    }
    var uploadReview by remember(s.book.id,connection){mutableStateOf<CloudTaskView?>(null)}
    uploadReview?.let{TransferReview(vm,cloud,it){uploadReview=null}}
    var travelTask by rememberSaveable{mutableStateOf<String?>(null)}
    if(travelTask!=null)TravelDesk(vm,s.book.id,null,{travelTask=null},travelTask)
    val (completed,remaining)=tasks.partition{it.phase in setOf(CloudPhase.IMPORTED,CloudPhase.ARCHIVED)}
    val (pending,ongoing)=remaining.partition{it.phase in setOf(CloudPhase.READY,CloudPhase.NEEDS_INFO,CloudPhase.BLOCKED)}
    LaunchedEffect(focus,completed){if(completed.any{it.task.localId==focus})showCompleted=true}
    val taskCard:@Composable (Int,CloudTaskView,Boolean)->Unit={index,view,compact->
        key(view.task.localId){
            val location=remember(view.task,s.accounts,s.cardRules){view.task.statementLocation(s)}
            val canConnect=connected && connection?.origin==view.task.origin
            CloudTaskCard(view,index,busy,canConnect,imported=statementEvidence()?.importedSource(view),focused=view.task.localId==focus,
                onFocused={vm.cloudTaskFocus.value=null},onConnect={connect=true},
                location=location,onOpenPeriod={vm.openStatementPeriod(it)},compact=compact,otherSite=view.task.origin.takeIf{connected && connection?.origin!=it},
                onRetry={
                    if(view.task.reviewUpload)uploadReview=view
                    else vm.execute(onSuccess={vm.haptic(Haptic.Done);report("已重试 / 再試行しました")}){cloud.retryTransfer(view)}
                },
                onRefresh={vm.execute{cloud.refresh(view.task.localId)}},
                onRetryAck={cloud.retryAcknowledgements();report("已安排重发回执 / 受領通知を再送します")},
                onClaim={if(view.task.purpose=="travel")travelTask=view.task.localId else {var result:CloudReview?=null;var commandId:String?=null
                    vm.execute(onSuccess={commandId?.let{vm.openCommandPlan(it)}?:run{claim=result}}){
                        val received=cloud.claim(view.task.localId)
                        if(received.purpose in setOf("command","monthly-review"))commandId=cloud.receiveCommand(received).planId else result=cloud.prepareReview(vm,s.book.id,received)
                    }}},
                onSupplement={if(view.task.purpose=="travel")travelTask=view.task.localId else {supplementFor=view.task.localId;supplement.launch(arrayOf("*/*"))}},
                onDiscard={discarding=view.task.localId},
                onRedo={when {
                    view.task.type=="statement"->vm.openStatementConversion(view.task.statementTarget()?:StatementImportSeed(s.book.id,requireNotNull(view.task.accountId),""))
                    view.task.type=="receipt"->vm.navigate("receipts")
                    view.task.purpose=="travel"->travelTask=view.task.localId
                    view.task.purpose=="command"->vm.navigate("command-submit")
                    // A month holds one review, so the lost one goes first.
                    view.task.purpose=="monthly-review"->discarding=view.task.localId
                    else->general=true
                }},
                onOpenBatch={batchId->
                    vm.execute(onSuccess={vm.openStatementBatch(batchId,location?.account)}){
                        checkNotNull(vm.repository.db.fileWorkflowDao().statement(s.book.id,batchId)){"这份明细已删除 / この明細は削除済みです"}
                    }
                })
        }
    }
    val connectionCard:@Composable ()->Unit={CloudConnectionCard(connection,busy,onImport={connect=true},onTest={vm.execute(onSuccess={vm.haptic(Haptic.Done);report("连接正常 / 接続できました")}){cloud.testConnection()}},
        onOpen={connection?.let{context.startActivity(Intent(Intent.ACTION_VIEW,it.origin.toUri()))}},onUnbind={unbind=true})}
    // Without a connection nothing below can move, so connecting comes first.
    if(!connected)connectionCard()
    if(pending.isNotEmpty()){
        CloudSection(word("待处理","要対応"),pending.size)
        var allPending by rememberSaveable(s.book.id){mutableStateOf(false)}
        LaunchedEffect(focus,pending){if(pending.drop(3).any{it.task.localId==focus})allPending=true}
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            (if(allPending)pending else pending.take(3)).forEachIndexed{index,view->taskCard(index,view,index>0)}
            if(pending.size>3)YLink(if(allPending)word("收起","閉じる")else word("另有 ${pending.size-3} 项待处理","ほか ${pending.size-3} 件の要対応"),
                {allPending=!allPending},Modifier.testTag("cloud-more-pending"))
        }
    }
    if(connected){
        ThemeSection(word("新建","新規作成"))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).testTag("command-entry"),horizontalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="magazine")0.dp else 10.dp)){
            if(s.accounts.any{it.type in statementUploadTypes})CloudEntry("receipt",word("上传官方明细","公式明細を送る"),"statement-cloud-start",!busy,Modifier.weight(1f)){vm.openStatementConversion(s.book.id)}
            CloudEntry("cloud",word("让云端帮我记账","クラウドに記帳を頼む"),"command-new",!busy,Modifier.weight(1f)){vm.navigate("command-submit")}
            CloudEntry("file",word("分析文件","ファイルを分析"),"cloud-new-general",!busy,Modifier.weight(1f)){general=true}
        }
    }
    if(ongoing.isNotEmpty()){
        CloudSection(word("进行中","進行中"),ongoing.size)
        ongoing.forEachIndexed{index,view->taskCard(index,view,true)}
    }
    if(completed.isNotEmpty()){
        RecurringProcessedHeader(word("已完成","完了"),completed.size.toString(),showCompleted,"cloud-completed-toggle"){showCompleted=!showCompleted}
        if(showCompleted)completed.forEachIndexed{index,view->taskCard(index,view,true)}
    }
    val hasHistory=connected || tasks.isNotEmpty() ||
        remember(s.book.id){vm.repository.db.cloudDao().hasLocalHistory(s.book.id)}.collectAsStateWithLifecycle(false).value
    if(hasHistory)YList {
        YListRow(word("月度评语","月の振り返り"),Modifier.testTag("command-monthly-history"),onClick={vm.navigate("monthly-history")})
        YListRow(word("方案历史","プランの履歴"),Modifier.testTag("command-history"),onClick={vm.navigate("command-history")})
    }
    if(connected)YDisclosure("● "+connection?.origin.orEmpty().substringAfter("://"),connectionDetails,{connectionDetails=!connectionDetails},toggleTag="cloud-connection-toggle"){connectionCard()}
    if(connect)CloudConnectSheet(vm,cloud,{connect=false},{connect=false;report("已连接云端 / クラウドに接続しました")})
    if(unbind)YSheet(word("解除这台设备的连接","この端末の接続を解除"),{if(!busy)unbind=false},danger=true) {
        YText(word("解除后本机不能再上传或领取。已导入的账目和任务记录保留。配置可能泄露时，请再到网页版撤销这台设备。","解除すると、この端末から送信・受け取りができなくなります。取込済みの記録とタスク履歴は残ります。設定が漏れた恐れがあれば、Web版でもこの端末を取り消してください。"),13,Modifier.testTag("cloud-unbind-consequence"))
        YActionRow {
            YButton(word("解除连接","接続を解除"),{vm.execute(onSuccess={unbind=false}){cloud.unbind();vm.haptic(Haptic.Removed)}},Modifier.testTag("cloud-confirm-unbind"),primary=true,danger=true,enabled=!busy)
            YLink(word("保留连接","接続を保持"),{unbind=false})
        }
    }
    tasks.find{it.task.localId==discarding}?.let{view->
        val files=view.sources.size
        val monthly=(view.task.missing||view.task.reviewUpload)&&view.task.purpose=="monthly-review"
        YSheet(if(monthly)word("删除旧任务，返回提交页？","古いタスクを削除して、送信画面に戻りますか？")
            else if(view.task.missing)word("删除这个找不到的任务？","見つからないこのタスクを削除しますか？")
            else word("删除这个未上传的任务？","この未送信のタスクを削除しますか？"),{if(!busy)discarding=null},danger=true) {
            YText(view.task.title,15,bold=true)
            // Only what the user would have to do again, or can no longer do.
            val consequences=listOfNotNull(
                if(view.task.purpose=="command")word("填写的办理要求会一起删除。","入力した依頼内容も削除されます。")else null,
                if(files>0)word("已选的 $files 份文件会从任务中删除，以后要重新选择。","選択した $files 件のファイルもタスクから削除されます。使うときは選び直してください。")else null,
                if(view.task.type=="receipt")word("小票和图片仍保留在本机。","レシートと画像は端末に残ります。")else null,
                if(view.task.missing)word("即使网站上又有了这个任务，这台手机也不能再领取它的结果。","サイトでタスクが見つかるようになっても、この端末では結果を受け取れません。")else null)
            if(consequences.isNotEmpty())YText(consequences.joinToString(""),13,Modifier.testTag("cloud-discard-consequence"))
            YButton(if(monthly)word("删除并返回提交页","削除して送信画面へ")else word("删除任务","タスクを削除"),{
                var month:String?=null
                vm.execute(onSuccess={discarding=null;month?.let(vm::openMonthlyReview)}){
                    if(monthly)month=vm.repository.db.monthlyDao().submission(view.task.localId)?.month
                    cloud.discard(view.task.localId);vm.haptic(Haptic.Removed)
                }},
                Modifier.fillMaxWidth().testTag("cloud-discard-confirm"),primary=true,danger=true,enabled=!busy)
        }
    }
    if(general)CloudGeneralSheet(s,vm,cloud,{general=false},{general=false;report("已开始上传 / アップロードを開始しました")})
    claim?.let{c->CloudClaimReview(s,vm,cloud,c,{claim=null},{message->claim=null;report(message)})}
}

/** Backups retain the approved input set, but never a running upload permission. */
@Composable internal fun TransferReview(vm:AppViewModel,cloud:CloudRepository,view:CloudTaskView,close:()->Unit){
    val task=view.task
    val busy by vm.busy.collectAsStateWithLifecycle()
    val connection by cloud.connection.collectAsStateWithLifecycle()
    val connected=connection?.let{it.bound&&!it.needsReconnect&&it.origin==task.origin}==true
    val context=LocalContext.current
    val account by produceState<String?>(null,task.accountId){
        task.accountId?.let{id->vm.repository.dao.account(task.bookId,id)?.let{value=it.name+" · "+it.currency}}
    }
    val grant by produceState<TravelAuthorization?>(null,task.localId){
        if(task.purpose=="travel")value=withContext(Dispatchers.IO){vm.repository.db.exchangeDao().latest(task.localId)?.auth()}
    }
    val sources=grant?.sources.orEmpty()
    val credits by produceState<Map<String,String?>>(emptyMap(),grant){
        grant?.let{value=withContext(Dispatchers.IO){cloud.verifiedCredits(task,view.transfers,it)}}
    }
    val missingCredit=sources.any{it.purpose==PLACE_CREDITS && credits[it.name]==null}
    var copy by remember(view){mutableStateOf<CloudTransferEntity?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val input=copy
        copy=null
        if(uri!=null && input!=null)vm.execute(onSuccess={vm.notifyDone(task.bookId,"已补回原件","元のファイルを復元しました")}){
            cloud.replaceMonthlyCopy(input,uri)
        }
    }
    var consent by remember(view,connection){mutableStateOf(false)}
    val google=grant?.requiresGoogleReview==true
    YSheet(word("核对上传","送信内容を確認"),close,dismissible=!busy){
        YText(task.title,17,bold=true)
        YText(task.origin,13)
        if(task.type=="statement"){
            account?.let{YText(word("目标账户","対象口座")+" · "+it)}
            task.statementTarget()?.let{target->
                val period=listOfNotNull(target.from,target.to).joinToString(" – ").ifBlank{target.month.orEmpty()}
                if(period.isNotEmpty())YText(period,number=true)
            }
        }
        val note=remember(task){task.reviewNote()}
        if(note.isNotBlank())YText(note,modifier=Modifier.testTag("restore-user-note"))
        grant?.libraryFields?.forEach{YText(it.labelWithSource())}
        grant?.context?.trip?.let{trip->
            YText((listOf(trip.name)+trip.days).joinToString(" · "))
            trip.nodes.forEach{YText(it.date+" · "+it.title)}
            trip.orders.forEach{YText(it.title)}
            trip.fields.forEach{YText(it.labelWithSource())}
        }
        for(file in view.transfers){
            val size=android.text.format.Formatter.formatFileSize(context,file.size)
            val source=sources.find{it.name==file.name}
            val label=when {
                source?.purpose==PLACE_SELECTION->word("所选地点","選択した場所")
                source?.purpose==PLACE_CREDITS->word("地点署名","場所の帰属表示")
                source?.role=="TRIP"->word("旅行包","旅行ファイル")
                source!=null->{
                    val keys=sources.filter{it.role=="SOURCE"&&!it.placeOnly}.map{it.containerUid?:it.sourceUid}.distinct()
                    val n=keys.indexOf(source.containerUid?:source.sourceUid)+1
                    word("资料 $n","資料 $n")+" · "+file.name.substringAfterLast('.').uppercase()+
                        (source.page?.let{" · P$it"}?:"")
                }
                task.purpose=="travel" && file.picked->word("资料","資料")
                file.picked->file.name
                task.type=="statement"->word("账户标识","口座の識別情報")
                task.type=="receipt"->word("小票包","レシート一式")+" "+(file.position+1)
                file.supplement->word("补件清单","追加資料の一覧")
                else->generatedLabel(file)
            }
            YText(label+" · "+size+if(file.fileId!=null)word(" · 已上传"," · 送信済み") else "",13)
            credits[file.name]?.let{YText(it,14)}
        }
        if(task.purpose=="monthly-review" && view.transfers.any{it.fileId==null}){
            var open by remember{mutableStateOf(false)}
            YDisclosure(word("补回原文件","元のファイルを選び直す"),open,{open=!open}){
                view.transfers.filter{it.fileId==null}.forEach{item->
                    YLink(if(item.picked)item.name else generatedLabel(item),{
                        copy=item;picker.launch(arrayOf("*/*"))
                    })
                }
            }
        }
        if(missingCredit)YText(word("无法核对原署名，请重新办理","元の帰属表示を確認できません。再度依頼してください"))
        if(google&&!missingCredit)GoogleTextRisk(consent){consent=it}
        if(!connected)YText(word("请连接原站点","元のサイトに接続してください"))
        YButton(word("确认并继续提交","確認して送信を再開"),{
            vm.execute(onSuccess={close();vm.notifyDone(task.bookId,"已安排提交","送信を予約しました")}){cloud.retryTransfer(view,consent)}
        },Modifier.fillMaxWidth().testTag("restore-transfer-confirm"),primary=true,
            enabled=!busy&&connected&&(task.purpose!="travel"||grant!=null)&&!missingCredit&&(!google||consent))
        YButton(word("取消","キャンセル"),close,enabled=!busy)
    }
}

@Composable private fun generatedLabel(file:CloudTransferEntity)=when(file.name){
    "yohaku-command-protocol-v1.md"->word("办理说明","依頼の仕様")
    "yohaku-capabilities-v1.json"->word("可办理事项","対応する操作")
    "yohaku-command-plan-v1.schema.json"->word("方案格式","プランの形式")
    "yohaku-travel-context-v1.json"->word("旅行资料与授权","旅の情報と許可範囲")
    "yohaku-ledger-context-v1.json"->word("账本结构","帳簿の構成")
    "yohaku-monthly-review-v1.json"->word("月度摘要","月のまとめ")
    "yohaku-travel-records-v1.json","yohaku-records-v1.json"->word("所选流水","選択した明細")
    else->file.name
}

/** Stored task errors keep both languages and the server's own words; only the reason is shown, the rest is in the opened card. */
@Composable private fun localized(text:String)=errorReason(text,LocalLanguage.current)

@Composable private fun CloudSection(title:String,count:Int) {
    val t=LocalYohaku.current
    Row(Modifier.fillMaxWidth().padding(top=10.dp).then(when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}.padding(bottom=8.dp)
        "journal"->Modifier.rotate(-.6f)
        else->Modifier
    }),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        when(t.id) {
            "magazine"->Box(Modifier.size(9.dp).background(t.ink))
            "journal"->YText("✳",16,Modifier.clearAndSetSemantics{},color=t.warm)
            else->Box(Modifier.size(10.dp).background(Color(0xffd9a77c),CircleShape))
        }
        YText(title,when(t.id){"journal"->20;"objects"->16;else->17},Modifier.weight(1f),weight=if(t.id=="objects")FontWeight.Medium else FontWeight.Normal)
        YText(count.toString().padStart(if(t.id=="magazine")2 else 1,'0'),if(t.id=="magazine")20 else 16,number=true,color=if(t.id=="journal")t.warm else t.muted)
    }
}

/** One of the three things the cloud can be asked to do. Magazine: ruled columns; journal: index cards; objects: trays. */
@Composable private fun CloudEntry(icon:String,label:String,tag:String,enabled:Boolean,modifier:Modifier,onClick:()->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val shape=RoundedCornerShape(if(objects)18.dp else 0.dp)
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx());drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
        "journal"->Modifier.rotate(if(icon=="cloud").8f else -.6f).background(Color(0xfffff8e7)).drawBehind{drawRect(t.line,style=Stroke(1.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),3.dp.toPx()))))}
        else->Modifier.background(Color(0xfff2e4c9),shape).border(1.dp,Color(0xffe1ccaa),shape)
    }
    Column(modifier.fillMaxHeight().testTag(tag).alpha(if(enabled)1f else .45f).clip(shape).clickable(enabled=enabled,role=androidx.compose.ui.semantics.Role.Button,onClick=onClick).then(frame).heightIn(min=92.dp).padding(horizontal=if(t.id=="magazine")10.dp else 6.dp,vertical=14.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),horizontalAlignment=if(t.id=="magazine")Alignment.Start else Alignment.CenterHorizontally) {
        YIcon(icon,Modifier.size(24.dp),if(journal)t.warm else t.accent)
        WholeWords(label){shown,quiet,onLayout->YText(shown,if(journal)14 else 13,quiet,lineHeightMultiplier=1.4f,textAlign=if(t.id=="magazine")null else androidx.compose.ui.text.style.TextAlign.Center,onTextLayout=onLayout)}
    }
}

/** Magazine: a ruled slip. Journal: a taped envelope with a postmark. Objects: a luggage tag. */
@Composable private fun CloudConnectionCard(info:CloudConnectionInfo?,busy:Boolean,onImport:()->Unit,onTest:()->Unit,onOpen:()->Unit,onUnbind:()->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal";val objects=t.id=="objects"
    val bound=info?.bound==true&&!info.needsReconnect
    val state=when {
        info==null->word("未连接","未接続")
        info.needsReconnect->word("上传已暂停","送信停止中")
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
            Box(Modifier.align(Alignment.TopEnd).offset(y=(-48).dp).size(64.dp).rotate(-14f).border(1.5.dp,if(bound)t.accent else t.warm,CircleShape).padding(5.dp).border(1.dp,(if(bound)t.accent else t.warm).copy(alpha=.5f),CircleShape),contentAlignment=Alignment.Center) {
                YText(state,11,color=if(bound)t.accent else t.warm,lineHeightMultiplier=1.2f,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        if(objects) {
            // Tag eyelet and string, part of the luggage-tag silhouette.
            Box(Modifier.align(Alignment.CenterStart).offset(x=(-31).dp).size(15.dp).background(t.bg,CircleShape).border(2.dp,Color(0xffc99e70),CircleShape))
            Box(Modifier.align(Alignment.CenterStart).offset(x=(-52).dp,y=(-14).dp).size(26.dp,2.dp).rotate(28f).background(Color(0xffb88a5e)))
        }
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(if(journal)10.dp else 12.dp)) {
            val title=when{info==null->word("连接云端","クラウドに接続");info.needsReconnect->word("连接已失效","接続が無効です");else->info.origin.substringAfter("://")}
            Row(Modifier.fillMaxWidth().padding(end=if(journal)56.dp else 0.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                WholeWords(title,Modifier.weight(1f,fill=false)){shown,quiet,onLayout->YText(shown,when(t.id){"journal"->21;"objects"->18;else->22},quiet,lineHeightMultiplier=1.4f,onTextLayout=onLayout)}
                if(info==null)YInfo(title,word("在网页版登录，从“设备连接”生成连接配置，再粘贴或选择文件导入。配置只加密保存在本机。","Web版にログインし「端末接続」で接続設定を作成して、貼り付けかファイルで取り込みます。設定は端末内で暗号化して保存します。"))
                else if(bound)YInfo(word("这台设备","この端末"),word("设备 ID ","端末 ID ")+info.deviceId+word("；接口版本 ","、API バージョン ")+info.apiVersion)
                Spacer(Modifier.weight(.01f))
                if(!journal)YStatusTag(state,Modifier.testTag("cloud-connection-state"),warning=!bound)
            }
            if(info?.needsReconnect==true)YText(info.origin.substringAfter("://"),13,color=t.muted)
            if(!bound)YButton(word("导入连接配置","接続設定を取込"),onImport,Modifier.fillMaxWidth().testTag("cloud-import-config"),primary=true,enabled=!busy)
            if(info!=null){
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    if(bound)YButton(word("更换配置","設定を変更"),onImport,Modifier.weight(1f).fillMaxHeight().testTag("cloud-import-config"),enabled=!busy)
                    YButton(word("测试连接","接続テスト"),onTest,Modifier.weight(1f).fillMaxHeight().testTag("cloud-test"),enabled=!busy)
                }
                FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    YLink(word("打开网页版","Web版を開く"),onOpen,Modifier.testTag("cloud-open-web"))
                    if(!busy)YLink(word("解除连接","接続を解除"),onUnbind,Modifier.testTag("cloud-unbind"),danger=true)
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

@Composable private fun CloudTaskCard(view:CloudTaskView,index:Int,busy:Boolean,connected:Boolean,compact:Boolean,otherSite:String?,onRetry:()->Unit,onRefresh:()->Unit,onRetryAck:()->Unit,onClaim:()->Unit,onSupplement:()->Unit,onDiscard:()->Unit,onRedo:()->Unit,focused:Boolean,onFocused:()->Unit,onConnect:()->Unit,location:StatementTaskLocation?,imported:Pair<Int,StatementFile>?,onOpenPeriod:(StatementPeriodTarget)->Unit,onOpenBatch:(String)->Unit) {
    val t=LocalYohaku.current;val journal=t.id=="journal"
    val task=view.task;val phase=view.phase
    val status=if(phase==CloudPhase.IMPORTED && task.purpose=="monthly-review")word("已保存","保存済み")else phase.label()
    val stopped=when {
        otherSite!=null && phase !in setOf(CloudPhase.IMPORTED,CloudPhase.ARCHIVED)->
            word("任务在另一站点 ","別の接続先 ")+otherSite.substringAfter("://")
        task.missing && phase!=CloudPhase.BLOCKED->null
        phase==CloudPhase.NEEDS_INFO->view.latestEventMessages.firstOrNull{it.isNotBlank()}?:task.lastError?.let{localized(it)}
        else->task.lastError?.let{localized(it)}
    }?.takeIf{it.isNotBlank() && it!=status}
    val warn=stopped!=null || phase in listOf(CloudPhase.BLOCKED,CloudPhase.NEEDS_INFO)
    var expanded by rememberSaveable(task.localId){mutableStateOf(false)}
    val focusRequester=remember{BringIntoViewRequester()}
    LaunchedEffect(focused){if(focused){expanded=true;withFrameNanos{};focusRequester.bringIntoView();onFocused()}}
    // Keep the first pending task prominent. The rest expose their next action without repeating the full card.
    if(compact && !expanded && phase in setOf(CloudPhase.NEEDS_INFO,CloudPhase.READY,CloudPhase.BLOCKED)){
        val line=when(t.id){
            "magazine"->Modifier.drawBehind{drawLine(t.line,Offset(0f,size.height),Offset(size.width,size.height),1.dp.toPx())}
            "journal"->Modifier.background(t.surface).drawBehind{drawLine(t.warm,Offset(5.dp.toPx(),0f),Offset(5.dp.toPx(),size.height),1.dp.toPx())}.padding(start=14.dp,end=8.dp)
            else->Modifier.background(t.surface,RoundedCornerShape(16.dp)).border(1.dp,t.line,RoundedCornerShape(16.dp)).padding(horizontal=12.dp)
        }
        Row(Modifier.fillMaxWidth().testTag("cloud-task-${task.localId}").then(line),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.weight(1f).bringIntoViewRequester(focusRequester).testTag("cloud-expand-${task.localId}").clickable(role=androidx.compose.ui.semantics.Role.Button){expanded=true}.padding(vertical=8.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)){
                    YText(task.title,if(journal)15 else 14,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
                    YText(stopped?:status,if(stopped==null)11 else 12,
                        Modifier.testTag(if(stopped==null)"cloud-phase-${task.localId}"else"cloud-stopped-${task.localId}"),
                        color=if(warn)t.warm else t.accent,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                OpenMark(false)
            }
            when {
                !connected->YButton(word("连接云端","クラウドに接続"),onConnect,Modifier.testTag("cloud-connect-${task.localId}"),inline=true,enabled=!busy)
                view.claimable!=null->YButton(word("领取并预览","受け取って確認"),onClaim,Modifier.testTag("cloud-claim-${task.localId}"),inline=true,enabled=!busy)
                phase==CloudPhase.NEEDS_INFO->YButton(word("补充资料","資料を追加"),onSupplement,Modifier.testTag("cloud-supplement-${task.localId}"),inline=true,enabled=!busy)
                else->YLink(word("查看任务","タスクを見る"),{expanded=true})
            }
        }
        return
    }
    val shape=RoundedCornerShape(19.dp,19.dp,10.dp,10.dp)
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.ink,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(top=17.dp,bottom=4.dp)
        "journal"->Modifier.rotate(if(index%2==0)-.5f else .4f).background(Color(0xfffff8e7)).border(1.dp,t.line).padding(start=15.dp,end=15.dp,top=20.dp,bottom=16.dp)
        else->Modifier.background(Color(0xfffff8e7),shape).border(1.dp,Color(0xffe1ccaa),shape).padding(horizontal=15.dp,vertical=19.dp)
    }
    Box(Modifier.fillMaxWidth().padding(top=8.dp).testTag("cloud-task-${task.localId}").then(frame)) {
        if(journal)Box(Modifier.align(Alignment.TopStart).offset(x=(-4).dp,y=(-27).dp).size(54.dp,14.dp).rotate(-6f).background(Color(0x66b3bba7)))
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().bringIntoViewRequester(focusRequester).clickable(role=androidx.compose.ui.semantics.Role.Button){expanded=!expanded}.testTag("cloud-expand-${task.localId}"),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                CloudTaskTitle(task.title,if(compact)14 else if(journal)21 else 17,Modifier.weight(1f),maxLines=if(expanded)Int.MAX_VALUE else if(compact)1 else 2) {
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                        if(compact)YText(status,11,Modifier.testTag("cloud-phase-${task.localId}"),color=if(warn)t.warm else t.accent)else YStatusTag(status,Modifier.testTag("cloud-phase-${task.localId}"),warning=warn)
                        if(compact&&phase !in setOf(CloudPhase.IMPORTED,CloudPhase.ARCHIVED,CloudPhase.NEEDS_INFO,CloudPhase.READY,CloudPhase.BLOCKED))CloudTrack(phase.step())
                    }
                }
                OpenMark(expanded)
            }
            val sources=view.sources
            val uploaded=sources.count{it.fileId!=null}
            // A task made only of the app's own files still shows that it moves, without a count.
            val moving=sources.ifEmpty{view.transfers}
            if(phase==CloudPhase.UPLOADING&&moving.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YProgress(Modifier.weight(1f),moving.count{it.fileId!=null}.toFloat()/moving.size)
                if(sources.isNotEmpty())YText(word("$uploaded / ${sources.size} 份","$uploaded / ${sources.size} 件"),12,Modifier.testTag("cloud-uploaded-${task.localId}"),number=true)
            }
            stopped?.let{YText(it,12,Modifier.testTag("cloud-stopped-${task.localId}"),color=t.warm,
                maxLines=if(expanded)Int.MAX_VALUE else 2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)}
            val failedAck=view.pendingAcks.lastOrNull{!task.missing && it.lastError!=null}
            val conflict=view.ackWarnings.lastOrNull()
            if(failedAck!=null || conflict!=null) {
                // A rejected receipt belongs to an older result. Only a pending one can be resent.
                val retry=failedAck!=null
                val reason=if(retry)word("回执发送失败","受領通知の送信に失敗しました") else localized(requireNotNull(conflict)).orEmpty()
                if(connected)YStatusLine(reason,if(retry)word("重试","再試行")else word("刷新结果","結果を更新"),
                    {if(!busy){if(retry)onRetryAck()else onRefresh()}},actionTag="cloud-ack-action-${task.localId}")
                else {
                    YText(reason,12,color=t.warm)
                    if(view.claimable==null && phase !in setOf(CloudPhase.BLOCKED,CloudPhase.NEEDS_INFO) || phase==CloudPhase.IMPORTED)ReconnectCloudLink(onConnect)
                }
            }
            if(view.claimable!=null && phase!=CloudPhase.IMPORTED){
                YButton(word("领取并预览","受け取って確認"),onClaim,Modifier.fillMaxWidth().testTag("cloud-claim-${task.localId}"),primary=true,enabled=!busy&&connected)
                if(!connected)ReconnectCloudLink(onConnect)
            }else when(phase) {
                CloudPhase.BLOCKED->if(task.reviewUpload){
                    if(!connected)ReconnectCloudLink(onConnect)
                    else YButton(word("核对上传","送信内容を確認"),onRetry,Modifier.fillMaxWidth().testTag("cloud-retry-${task.localId}"),primary=true,enabled=!busy)
                    if(task.purpose!="monthly-review" || task.taskId==null)YLink(word("重新办理","もう一度依頼"),onRedo)
                }else if(task.missing) {
                    if(!connected)ReconnectCloudLink(onConnect)
                    YActionRow {
                        YButton(word("刷新状态","状態を更新"),onRefresh,Modifier.testTag("cloud-refresh-${task.localId}"),primary=true,enabled=!busy&&connected)
                        YButton(word("重新办理","もう一度依頼"),onRedo,Modifier.testTag("cloud-redo-${task.localId}"),enabled=!busy)
                    }
                }else if(connected&&!task.connectionBlocked)YButton(word("继续上传","アップロードを再開"),onRetry,Modifier.fillMaxWidth().testTag("cloud-retry-${task.localId}"),primary=true,enabled=!busy)
                    else if(!connected)ReconnectCloudLink(onConnect)
                    else YButton(word("继续","続ける"),onRetry,Modifier.fillMaxWidth().testTag("cloud-retry-${task.localId}"),primary=true,enabled=!busy)
                CloudPhase.NEEDS_INFO->if(!connected)ReconnectCloudLink(onConnect)
                    else YButton(word("补充资料","資料を追加"),onSupplement,Modifier.fillMaxWidth().testTag("cloud-supplement-${task.localId}"),primary=true,enabled=!busy)
                else->{}
            }
            if(!expanded)return@Column
            view.claimable?.summary?.takeIf{it.isNotBlank()}?.let{YText(it,12)}
            YText(java.time.Instant.ofEpochMilli(task.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()+
                (if(sources.isEmpty())"" else word(" · 文件 ${sources.size} 份"," · ファイル ${sources.size} 件")),if(journal)12 else 11,color=t.muted)
            location?.let{StatementRequestFacts(view,it.coverage,imported)}
            val saved=if(task.type=="statement")view.imports.sortedByDescending{it.resultVersion}.distinctBy{it.localRef} else emptyList()
            YActionRow {
                location?.let{where->
                    YLink(if(where.account.from!=null)word("查看账期","照合期間を見る") else word("查看账户核对","口座の照合を見る"),
                        {onOpenPeriod(where.account)},Modifier.testTag("cloud-continue-period-${task.localId}"))
                }
                saved.forEachIndexed{i,item->YLink(if(saved.size==1)word("查看明细","明細を見る")else resultLabel(saved.size-i,item.importedAt),{onOpenBatch(item.localRef)},Modifier.testTag("cloud-open-batch-${item.localRef}"))}
                if(!busy && connected && task.lastError!=null && phase in setOf(CloudPhase.UPLOADING,CloudPhase.PREPARING))YLink(word("重新上传","再アップロード"),onRetry,Modifier.testTag("cloud-retry-${task.localId}"))
                if(!busy && connected && conflict==null && task.taskId!=null && phase!=CloudPhase.IMPORTED && !(task.missing&&phase==CloudPhase.BLOCKED))YLink(word("刷新状态","状態を更新"),onRefresh,Modifier.testTag("cloud-refresh-${task.localId}"))
                if(!busy && task.taskId==null)YLink(word("放弃","破棄"),onDiscard,Modifier.testTag("cloud-discard-${task.localId}"),danger=true)
                else if(!busy && task.missing && view.imports.isEmpty())YLink(word("删除任务","タスクを削除"),onDiscard,Modifier.testTag("cloud-discard-${task.localId}"),danger=true)
            }
            task.lastError?.let(::errorDetails)?.let{YText(it,11,Modifier.testTag("cloud-error-details-${task.localId}"),color=t.muted)}
        }
    }
}

/** A task's name with its state at the right, or on the next line when both do not fit. A long file name ends in … until [maxLines] is lifted. */
@Composable internal fun CloudTaskTitle(title:String,size:Int,modifier:Modifier=Modifier,maxLines:Int=Int.MAX_VALUE,bold:Boolean=false,state:@Composable ()->Unit) {
    val ellipsis=androidx.compose.ui.text.style.TextOverflow.Ellipsis
    TitleWithAction(modifier,8.dp,6.dp,state) {
        WholeWords(title,cut=if(maxLines==Int.MAX_VALUE)null else {{quiet,onLayout->YText(title,size,quiet,bold=bold,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,onTextLayout=onLayout)}}) {shown,quiet,onLayout->
            YText(shown,size,quiet,bold=bold,maxLines=maxLines,overflow=ellipsis,onTextLayout=onLayout)
        }
    }
}

/** "第 2 次结果 · 12/20": several results of one task are told apart by order and day, never by a version number. */
@Composable internal fun resultLabel(nth:Int,at:Long)=word("第 $nth 次结果 · ","$nth 回目の結果・")+md(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString())

@Composable internal fun CloudConnectSheet(vm:AppViewModel,cloud:CloudRepository,onClose:()->Unit,onBound:()->Unit) {
    val context=LocalContext.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    var raw by rememberSaveable{mutableStateOf("")}
    GuardUnsavedChanges(raw.isNotBlank())
    var parsed by remember{mutableStateOf<CloudConnectionConfig?>(null)}
    fun parse(text:String){var result:CloudConnectionConfig?=null;vm.execute(onSuccess={parsed=result}){result=cloud.parseConfig(text)}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null){var text="";vm.execute(onSuccess={raw=text;parse(text)}){text=readUtf8Document(context,uri)}}}
    val clipboard=androidx.compose.ui.platform.LocalClipboard.current
    val scope=rememberCoroutineScope()
    var typing by rememberSaveable{mutableStateOf(false)}
    val empty=word("剪贴板里没有文字","クリップボードに文字がありません")
    var problem by remember{mutableStateOf<String?>(null)}
    YSheet(word("连接云端","クラウドに接続"),{if(!busy)onClose()},info=word("在网页版的“设备连接”生成配置，它只显示一次。","Web版の「端末接続」で設定を作成します。表示は一度だけです。")) {
        val config=parsed
        if(config==null) {
            YText(word("配置等同密码，不要转发","設定はパスワードと同じです。人に渡さないでください"),13,color=LocalYohaku.current.warm)
            YButton(word("从剪贴板粘贴","クリップボードから貼り付け"),{scope.launch {
                val text=clipboard.getClipEntry()?.clipData?.takeIf{it.itemCount>0}?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                if(text.isBlank())problem=empty else {problem=null;raw=text;typing=true;parse(text)}
            }},Modifier.fillMaxWidth().testTag("cloud-config-paste"),primary=true,enabled=!busy)
            YButton(word("选择文件","ファイルを選択"),{picker.launch(arrayOf("application/json","text/plain","application/octet-stream"))},Modifier.fillMaxWidth().testTag("cloud-config-file"),enabled=!busy)
            problem?.let{YText(it,12,color=LocalYohaku.current.warm)}
            // Stays folded unless something was read that could not be used.
            YDisclosure(word("手动填写","手入力"),typing,{typing=!typing},summary=if(raw.isNotBlank())word("已填写","入力済み")else "",toggleTag="cloud-config-manual") {
                YField(word("配置内容","設定の内容"),raw,{raw=it},Modifier.testTag("cloud-config-text"),multiline=true)
                YButton(word("检查","確認"),{parse(raw)},Modifier.testTag("cloud-config-parse"),compact=true,enabled=!busy&&raw.isNotBlank())
            }
        } else {
            val site=config.baseUrl.substringAfter("://")
            Row(verticalAlignment=Alignment.CenterVertically) {
                YText(site,20,Modifier.weight(1f,fill=false).testTag("cloud-config-site"))
                YInfo(word("这台设备","この端末"),word("设备 ID ","端末 ID ")+config.id+word("；接口版本 ","、API バージョン ")+config.apiVersion)
            }
            YButton(word("连接 $site","$site に接続"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);raw="";onBound()}){cloud.bind(config)}},Modifier.fillMaxWidth().testTag("cloud-config-confirm"),primary=true,enabled=!busy)
            YLink(word("换一份配置","別の設定にする"),{parsed=null;raw="";typing=false})
        }
    }
}

/** Shared handoff form: title, free note, picked source files. Files are copied in before anything is sent. */
@Composable private fun CloudGeneralSheet(s:BookSnapshot,vm:AppViewModel,cloud:CloudRepository,onClose:()->Unit,onQueued:(String)->Unit) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    var title by rememberSaveable(s.book.id){mutableStateOf("")}
    var note by rememberSaveable(s.book.id){mutableStateOf("")}
    var files by remember(s.book.id){mutableStateOf(listOf<Uri>())}
    GuardFormChanges(title,note,files)
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->files=(files+uris).distinct()}
    val firstName=files.firstOrNull()?.let{pickedName(it)}
    val named=title.ifBlank{firstName?.substringBeforeLast('.').orEmpty()}
    YSheet(word("分析文件","ファイルを分析"),{if(!busy)onClose()},info=word("结果是一份文字，可以另存；不会写入账本。","結果はテキストで、保存できます。帳簿には書き込みません。")) {
        CloudPickedFiles(files,{files=files-it},firstName=firstName)
        YButton(word("添加文件","ファイルを追加"),{picker.launch(arrayOf("*/*"))},Modifier.fillMaxWidth().testTag("cloud-general-files"),primary=files.isEmpty(),enabled=!busy)
        YField(word("想了解什么","知りたいこと"),note,{note=it},Modifier.testTag("cloud-general-note"),multiline=true)
        if(files.isNotEmpty())YField(word("任务名称","タスク名"),title,{title=it.take(150)},Modifier.testTag("cloud-general-title"),placeholder=named)
        if(files.isNotEmpty())YButton(word("上传 ${files.size} 份","${files.size} 件を送信"),{var id="";vm.execute(onSuccess={vm.haptic(Haptic.Done);onQueued(id)}){id=cloud.prepareGeneralTask(s.book.id,files,named.take(150),note)}},Modifier.fillMaxWidth().testTag("cloud-general-submit"),primary=true,enabled=!busy&&named.isNotBlank())
    }
}

@Composable private fun pickedName(uri:Uri):String=key(uri) {
    val resolver=LocalContext.current.contentResolver
    val name by produceState("") {
        value=withContext(Dispatchers.IO){
            runCatching{resolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0)else null}}.getOrNull()?:uri.lastPathSegment.orEmpty()
        }
    }
    name
}

@Composable internal fun CloudPickedFiles(files:List<Uri>,onRemove:(Uri)->Unit,unreadable:Set<Uri> = emptySet(),firstName:String?=null) {
    val t=LocalYohaku.current
    if(files.isEmpty())return
    ReceiptPaper(packageTree=true) {
        files.forEachIndexed{i,uri->
            val name=if(i==0 && firstName!=null)firstName else pickedName(uri)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                YText((i+1).toString(),12,color=t.muted,number=true)
                Column(Modifier.weight(1f)) {
                    YText(name,13)
                    if(uri in unreadable)YText(word("无法读取，请移除后重新选择","読み込めません。削除して選び直してください"),11,color=t.warm)
                }
                YIconButton("close",word("移除 $name","$name を外す"),{onRemove(uri)},tint=t.muted)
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
        ReceiptBackfillSheet(s,r,busy,onClose={if(!busy)onClose()},onSave={stale,replacement->
            vm.execute(onSuccess={vm.haptic(Haptic.Done);onDone("商品明细已保存 / 商品明細を保存しました")}) {
                try{cloud.saveClaimedReceiptItems(claim,r,stale,replacement)}catch(e:Exception){cloud.reportFailed(claim);throw e}
            }
        })
        return
    }
    YSheet(if(review.statement!=null)word("导入明细","明細を取り込む")else word("云端结果","クラウドの結果"),{if(!busy)onClose()}) {
        claim.summary?.takeIf{it.isNotBlank()}?.let{YText(it,12)}
        review.error?.let {
            YText(localized(it)?:word("无法读取这份结果","この結果を読み取れません"),14,color=LocalYohaku.current.warm)
            errorDetails(it)?.let{text->
                var details by remember(text){mutableStateOf(false)}
                YDisclosure(word("详情","詳細"),details,{details=!details},toggleTag="cloud-claim-error-details"){YText(text,12)}
            }
            YText(word("结果仍在云端，可稍后重试","結果はクラウドに残っています。後でもう一度試せます"),13,color=LocalYohaku.current.muted)
            YButton(word("报告无法导入","取込不可を報告"),{vm.execute(onSuccess={vm.haptic(Haptic.Done);onDone("已报告导入失败 / 取込失敗を報告しました")}){cloud.reportFailed(claim)}},Modifier.testTag("cloud-report-failed"),enabled=!busy)
        }
        review.statement?.let{p->
            StatementPreviewContent(s,vm,p,claim.statementTarget,busy,onClose,
                onSaved={onDone("明细已导入 / 明細を取り込みました")},allowArchive=true,
                save={overlap->try{cloud.saveClaimedStatement(claim,p,overlap)}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){cloud.reportFailed(claim);throw e}})
        }
        if(claim.type=="general") {
            CloudTextResult(claim.text)
            YButton(word("选择文件夹保存结果","フォルダを選んで保存"),{directory.launch(null)},Modifier.fillMaxWidth().testTag("cloud-general-save"),primary=true,enabled=!busy)
        }
        if(review.statement==null&&!busy)YLink(word("稍后","あとで"),onClose,Modifier.testTag("cloud-claim-later"))
    }
}

/** A long result starts folded. Very long text is cut for the preview only, and says so. */
@Composable private fun CloudTextResult(text:String) {
    val limit=20_000
    var expanded by rememberSaveable(text){mutableStateOf(false)}
    var overflow by remember(text){mutableStateOf(false)}
    ReceiptPaper {
        YText(text.take(limit),14,Modifier.testTag("cloud-general-text"),maxLines=if(expanded)Int.MAX_VALUE else 14,
            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,onTextLayout={if(!expanded)overflow=it.hasVisualOverflow})
        if(overflow)YLink(if(expanded)word("收起","閉じる")else word("展开全部","すべて表示"),{expanded=!expanded},Modifier.testTag("cloud-general-expand"))
        if(text.length>limit)YText(word("仅预览前 $limit 字，完整内容请保存。","先頭 $limit 文字のみ表示しています。全文は保存して確認してください。"),12,Modifier.testTag("cloud-general-cut"),color=LocalYohaku.current.warm)
    }
}

@Composable internal fun cloudReady(vm:AppViewModel):Boolean {
    val info by (vm.cloud?.connection?:return false).collectAsStateWithLifecycle()
    return info?.bound==true&&!info!!.needsReconnect
}

/** How to get a statement out of a bank or card app; lives behind the ⓘ of the upload sheet. */
@Composable private fun statementSourceHint(card:Boolean)=(if(card)word("在卡公司的 App 或网页打开“利用明细”，选好月份。","カード会社のアプリやサイトで「ご利用明細」を開き、月を選びます。")
    else word("在银行的 App 或网页打开“入出金明细”，选好日期范围。","銀行のアプリやサイトで「入出金明細」を開き、期間を選びます。"))+
    word("能导出 PDF 或 CSV 就直接上传文件，最准确。只能截图时，从带期间抬头的第一屏开始逐屏截到底，相邻两张留一两行重叠。",
        "PDF や CSV を書き出せるなら、そのファイルが最も正確です。画像しか使えない場合は、期間の見出しがある最初の画面から最後まで順に撮り、前後の画像を1〜2行重ねてください。")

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
    YLink(statementUploadLabel(type),{vm.openStatementEvidence(target,onOpen)},Modifier.testTag("statement-evidence-${target.rowId?:target.billId?:target.accountId}"))
}

internal fun AppViewModel.openStatementEvidence(target:StatementImportSeed,onOpen:()->Unit) {
    val period=statementPeriod.value?.takeIf{target.batchId!=null && it.bookId==target.bookId && it.accountId==target.accountId && it.from!=null && it.to!=null}
    onOpen()
    openStatementConversion(if(period==null)target else target.copy(from=period.from,to=period.to))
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
        // Distinct gaps in a single cycle share the same payment date.
        val matches=if(seed.from!=null && seed.to!=null && request.from!=null && request.to!=null)
            request.from<=seed.to && request.to>=seed.from
        else seed.from!=null && location.account.from==seed.from && location.account.to==seed.to ||
            seed.billId!=null && seed.billId==request.billId || seed.paymentDate!=null && seed.paymentDate==request.paymentDate ||
            seed.month!=null && seed.month==request.month
        if(!matches)return@mapNotNull null
        cloudTaskView(relation.task,relation.transfers,relation.imports,relation.acks).takeUnless{it.task.missing||it.phase in setOf(CloudPhase.IMPORTED,CloudPhase.ARCHIVED)}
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
    var files by rememberSaveable(s.book.id,target){mutableStateOf(arrayListOf<Uri>())}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->files=ArrayList((files+uris).distinct())}
    var parent by rememberSaveable(seed){mutableStateOf(seed.batchId)}
    val defaultTitle=account.name+" · "+word("流水核对","明細照合")
    var title by rememberSaveable(s.book.id,target){mutableStateOf("")}
    var note by rememberSaveable(s.book.id,target){mutableStateOf("")}
    GuardFormChanges(selected,title,note,files,parent)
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
    val finance by vm.financialState.collectAsStateWithLifecycle()
    // The bill of such a card holds amounts that never appear among the purchases.
    val revolving=account.type=="CREDIT" && (s.cardRules.any{it.accountId==account.id && it.mode=="REVOLVING"} ||
        finance?.takeIf{it.book.id==s.book.id}?.plans?.any{it.active && it.accountId==account.id && it.mode=="REVOLVING"}==true)
    var more by rememberSaveable(s.book.id,target){mutableStateOf(false)}
    YSheet(statementUploadLabel(account.type.takeIf{target!=null}),{if(!busy)close()},info=statementSourceHint(account.type!="BANK")) {
        val t=LocalYohaku.current
        val (claimable,ongoing)=pendingTasks.partition{it.claimable!=null}
        val taskLine:@Composable (CloudTaskView)->Unit={view->
            StatementTaskLine(view,view.task.statementLocation(s)?.coverage,statementEvidence()?.importedSource(view),ready && connection?.origin==view.task.origin,busy,
                onClaim={vm.execute{val service=requireNotNull(vm.cloud);claiming=service.prepareReview(vm,s.book.id,service.claim(view.task.localId))}},
                onConnect={connecting=true},onView={close();vm.openCloudTask(view.task.localId)})
        }
        if(target!=null)claimable.forEach{taskLine(it)}
        StatementFileTray(files,busy,{picker.launch(arrayOf("*/*"))}){files=ArrayList(files-it)}
        Row(Modifier.fillMaxWidth().testTag("statement-target"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val year=java.time.LocalDate.now(vm.repository.clock).year
            YText(listOfNotNull(account.name,seed.from?.let{from->seed.to?.let{to->periodTitle(java.time.LocalDate.parse(from),java.time.LocalDate.parse(to),year)}}?:seed.month?.let{billMonthName(it)},
                seed.paymentDate?.let{md(it)+word(" 扣款"," 引落")}).joinToString(" · "),14,Modifier.weight(1f),bold=true)
            if(target==null && accounts.size>1 && !more)YLink(word("更换账户","口座を変更"),{more=true},Modifier.testTag("statement-change-account"))
        }
        if(target!=null)ongoing.forEach{taskLine(it)}
        if(revolving)YText(word("这张卡有循环还款，请一并截下“ご請求の内訳”","リボ払いのあるカードです。「ご請求の内訳」も一緒に撮ってください"),13,Modifier.testTag("statement-revolving-hint"),color=t.warm)
        // The caller's context (e.g. which row differs) goes to the cloud as-is; the field is only for the user's own words.
        if(seed.note.isNotBlank())YText(seed.note,12,Modifier.testTag("statement-target-context"),color=t.muted)
        if(parent!=null)YText(word("已做的关联可能需要重新确认","関連付けの再確認が必要になることがあります"),12,Modifier.testTag("statement-supplement-consequence"),color=t.warm)
        fun label(b:StatementBatchEntity)=FileProtocols.statement(b.originalJson).let{f->md(f.from)+"–"+md(f.to)+" · "+f.source}
        val joined=parent?.let{id->matching.find{it.id==id}}?.let{word("补充 ","補足：")+label(it)}
        YDisclosure(word("更多选项","その他の設定"),more,{more=!more},summary=listOfNotNull(joined,note.takeIf{it.isNotBlank()}).joinToString(" · "),toggleTag="statement-upload-more") {
            if(target==null)YSelect(word("账户","口座"),account.id,accounts.map{it.id to "${it.name} · ${it.currency}"},{selected=it},Modifier.testTag("statement-upload-account"))
            if(target!=null && matching.isNotEmpty())YSelect(word("这些文件是","このファイルは"),parent,
                listOf(null as String? to word("新的一份明细","新しい明細"))+matching.map{b->b.id as String? to word("补充 ","補足：")+label(b)},{parent=it},Modifier.testTag("statement-target-parent"))
            YField(word("补充说明","補足"),note,{note=it},Modifier.testTag("statement-target-question"),multiline=true)
            YField(word("任务名称","タスク名"),title,{title=it.take(150)},Modifier.testTag("statement-cloud-title"),placeholder=defaultTitle)
            matching.filter{it.id!=seed.batchId}.forEach{b->
                YLink(word("查看已导入的 ","取込済みの明細 ")+label(b),{
                    close();vm.openStatementBatch(b.id,seed.from?.let{StatementPeriodTarget(s.book.id,account.id,it,seed.to)})
                },Modifier.testTag("statement-target-batch-${b.id}"))
            }
        }
        if(!ready || files.isNotEmpty())SheetDock {
            if(!ready)YButton(word("连接云端","クラウドに接続"),{connecting=true},Modifier.fillMaxWidth().testTag("statement-target-connect"),primary=true)
            else YButton(word("上传 ${files.size} 份","${files.size} 件を送信"),{
                var id=""
                vm.execute(onSuccess={vm.haptic(Haptic.Done);close();onSubmitted(id)}) {
                    id=requireNotNull(vm.cloud).prepareStatementTask(s.book.id,account.id,files,title.ifBlank{defaultTitle}.take(150),
                        listOf(seed.note,note).filter{it.isNotBlank()}.joinToString("\n"),target?.copy(batchId=parent))
                }
            },Modifier.fillMaxWidth().testTag("statement-target-submit"),primary=true,enabled=!busy)
        }
    }
}

/** The one thing this sheet is for. Magazine: crop marks; journal: a sticker outline; objects: a tray. */
@Composable private fun StatementFileTray(files:List<Uri>,busy:Boolean,onPick:()->Unit,onRemove:(Uri)->Unit) {
    val t=LocalYohaku.current
    val frame=when(t.id) {
        "magazine"->Modifier.drawBehind{
            val arm=18.dp.toPx();val w=2.dp.toPx()
            for(x in listOf(0f,size.width))for(y in listOf(0f,size.height)) {
                val dx=if(x==0f)arm else -arm;val dy=if(y==0f)arm else -arm
                drawLine(t.ink,Offset(x,y),Offset(x+dx,y),w);drawLine(t.ink,Offset(x,y),Offset(x,y+dy),w)
            }
        }
        "journal"->Modifier.background(Color(0xfffffaf0)).drawBehind{drawRoundRect(t.warm,style=Stroke(1.5.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(),5.dp.toPx()))),cornerRadius=androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))}
        else->Modifier.background(Color(0xffeadcc0),RoundedCornerShape(20.dp)).border(1.dp,Color(0xffd9c4a0),RoundedCornerShape(20.dp))
    }
    Column(Modifier.fillMaxWidth().padding(vertical=4.dp).then(frame).padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        files.forEach{uri->FileThumbRow(uri,onRemove)}
        Column(Modifier.fillMaxWidth().testTag("statement-target-files").clickable(enabled=!busy,role=androidx.compose.ui.semantics.Role.Button,onClick=onPick).heightIn(min=if(files.isEmpty())120.dp else 48.dp),
            verticalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterVertically),horizontalAlignment=Alignment.CenterHorizontally) {
            if(files.isEmpty())YIcon("receipt",Modifier.size(30.dp),t.accent)
            YText(if(files.isEmpty())word("选择明细文件或截图","明細のファイル・画像を選ぶ")else word("继续添加","さらに追加"),if(files.isEmpty())16 else 14,color=t.accent,weight=FontWeight.Medium)
        }
    }
}

@Composable private fun FileThumbRow(uri:Uri,onRemove:(Uri)->Unit) {
    val context=LocalContext.current
    val t=LocalYohaku.current
    val name=pickedName(uri)
    // A provider without previews (or a CSV) simply shows the file mark.
    val thumb by produceState<android.graphics.Bitmap?>(null,uri){value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
        try{context.contentResolver.loadThumbnail(uri,android.util.Size(160,160),null)}catch(_:java.io.IOException){null}
    }}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(44.dp).background(t.soft).clip(RoundedCornerShape(if(t.id=="objects")8.dp else 0.dp)),contentAlignment=Alignment.Center) {
            thumb?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=androidx.compose.ui.layout.ContentScale.Crop)}?:YIcon("file",Modifier.size(20.dp),t.muted)
        }
        YText(name,13,Modifier.weight(1f),maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        YIconButton("close",word("移除 $name","$name を外す"),{onRemove(uri)},tint=t.muted)
    }
}
