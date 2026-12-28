package com.yohaku.expensetracker.ui.features.command

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** What a statement page hands over: [payload] goes to the assistant as is, the rest names the line for the user. */
private fun attachment(seed:StatementImportSeed,account:String?):ArrayList<String> {
    val payload=listOfNotNull(account,seed.from,seed.to,seed.batchId,seed.rowId,seed.note).joinToString(" · ")
    return arrayListOf(payload,seed.batchId.orEmpty(),seed.rowId.orEmpty(),account.orEmpty(),listOfNotNull(seed.from,seed.to).joinToString(" – "),seed.note)
}

@Composable internal fun CommandSubmitScreen(s:BookSnapshot,vm:AppViewModel) {
    YPageHeader(pageName("command-submit"))
    val cloud=vm.cloud
    if(cloud==null){YEmpty(word("云端办理暂不可用","クラウド手続きを利用できません"));return}
    val connected=cloudReady(vm)
    var connecting by rememberSaveable{mutableStateOf(false)}
    if(connecting)CloudConnectSheet(vm,cloud,{connecting=false},{connecting=false})
    val seed=remember(s.book.id){vm.statementCommandSeed.value?.takeIf{it.bookId==s.book.id}}
    LaunchedEffect(seed){vm.statementCommandSeed.value=null}
    var attached by rememberSaveable(s.book.id){mutableStateOf(seed?.let{attachment(it,s.accounts.find{a->a.id==it.accountId}?.name)})}
    var title by rememberSaveable(s.book.id){mutableStateOf("")}
    var request by rememberSaveable(s.book.id){mutableStateOf("")}
    var byDate by rememberSaveable(s.book.id){mutableStateOf(seed!=null)}
    var byAccount by rememberSaveable(s.book.id){mutableStateOf(seed!=null)}
    var from by rememberSaveable(s.book.id){mutableStateOf(seed?.from?:LocalDate.now(vm.repository.clock).withDayOfMonth(1).toString())}
    var through by rememberSaveable(s.book.id){mutableStateOf(seed?.to?:LocalDate.now(vm.repository.clock).toString())}
    var account by rememberSaveable(s.book.id){mutableStateOf(seed?.accountId?:s.accounts.firstOrNull()?.id)}
    // OpenDocument grants survive activity recreation. Reopen each URI before enabling submission.
    var files by rememberSaveable(s.book.id){mutableStateOf(arrayListOf<Uri>())}
    com.yohaku.expensetracker.ui.features.GuardFormChanges(title,request,files,attached,byDate,byAccount,from,through,account)
    val resolver=androidx.compose.ui.platform.LocalContext.current.contentResolver
    var unreadable by remember(files){mutableStateOf<Set<Uri>?>(null)}
    LaunchedEffect(files) {
        unreadable=withContext(Dispatchers.IO) {
            files.filterNot{uri->
                try { resolver.openInputStream(uri)?.use{true}==true }
                catch(e:java.io.IOException){false}
                catch(e:SecurityException){false}
            }.toSet()
        }
    }
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    var bundle by remember{mutableStateOf<CommandExportBundle?>(null)}
    var exportedScope by remember{mutableStateOf<RecordScope?>(null)}
    var exportError by remember{mutableStateOf<String?>(null)}
    val scope=RecordScope(when{byAccount->"account";byDate->"dates";else->"none"},from.takeIf{byDate},through.takeIf{byDate},account.takeIf{byAccount})
    val busy by vm.busy.collectAsStateWithLifecycle()
    LaunchedEffect(s,scope) {
        bundle=null;exportedScope=null;exportError=null
        try {bundle=withContext(Dispatchers.IO){vm.repository.commandExports(s.book.id,scope,vm.preferences)};exportedScope=scope}
        catch(e:CancellationException){throw e}
        catch(e:Exception){exportError=e.message?:"无法准备上传内容 / 送信内容を準備できません"}
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){files=ArrayList((files+it).distinct())}
    val focus=remember{FocusRequester()}
    LaunchedEffect(Unit){if(connected&&request.isEmpty())focus.requestFocus()}
    val ready=bundle?.takeIf{exportedScope==scope}

    attached?.let{SubmitAttachment(it){attached=null;byDate=false;byAccount=false}}
    YField(word("想办什么","依頼したいこと"),request,{request=it.take(19000)},Modifier.testTag("command-request").focusRequester(focus),multiline=true,
        placeholder=if(attached!=null)word("例如：这笔是上个月请客的，帮我补上","例：先月おごった分です。追加してください")else word("例如：把上周的星巴克都改成咖啡分类","例：先週のスターバックスをすべてコーヒーに分類"))
    CloudPickedFiles(files,{files=ArrayList(files-it)},unreadable.orEmpty())
    YButton(word("添加截图或文件","画像・ファイルを追加"),{picker.launch(arrayOf("*/*"))},Modifier.testTag("command-files"),enabled=!busy)

    Column(Modifier.fillMaxWidth().testTag("command-record-scope"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        YText(word("附带记录","記録を添付"),12,color=LocalYohaku.current.muted)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            YActionChip(word("不附带","添付しない"),!byDate&&!byAccount,{byDate=false;byAccount=false},Modifier.testTag("command-scope-none"))
            YToggleChip(word("按日期","日付で指定"),byDate,{byDate=!byDate},Modifier.testTag("command-scope-dates"))
            YToggleChip(word("按账户","口座で指定"),byAccount,{byAccount=!byAccount},Modifier.testTag("command-scope-account"),enabled=s.accounts.isNotEmpty())
        }
        if(byDate)YDateFields(listOf(YDateField("from",word("从","開始"),from),YDateField("through",word("至","終了"),through)),dateOwner,{dateOwner=it},{i,v->if(i=="from")from=v else through=v})
        if(byAccount)YSelect(word("账户","口座"),account,s.accounts.map{it.id as String? to it.name},{account=it},Modifier.testTag("command-record-account"),columns=2)
    }

    var structure by rememberSaveable(s.book.id){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().testTag("command-upload-summary")) {
        ThemeSection(word("将上传","送信する内容"))
        if(ready==null&&exportError==null)YProgress(Modifier.padding(vertical=12.dp))
        ready?.let{content->
            YDisclosure(word("账本结构（含账户余额）","帳簿の構成（口座残高を含む）"),structure,{structure=!structure},summary=word("${content.context.items.size} 项","${content.context.items.size} 件"),toggleTag="command-upload-structure") {
                YText(word("账户余额、分类、商户与地点、朋友、模板、预算、固定支出、计算规则与计划、额度、活动、可调整的偏好、CSV 导入概要、月度计划，以及本 App 能办理的事项说明。",
                    "口座残高、カテゴリ、お店と場所、友人、テンプレート、予算、固定費、計算条件と返済プラン、利用枠、シーン、変更できる設定、CSV取込の概要、月の計画、このアプリでできる手続きの説明。"),13)
            }
            val records=content.records?.records?.size?:0
            val extras=listOfNotNull(content.records?.activityTreats?.size?.takeIf{it>0}?.let{word("他人请客 $it 笔","友達のごちそう $it 件")},
                content.records?.workflows?.size?.takeIf{it>0}?.let{word("相关官方明细与小票商品 $it 项（不含图片）","関連する公式明細・レシート商品 $it 件（画像を除く）")})
            YList {
                YListRow(word("记录","記録"),Modifier.testTag("command-upload-records"),word("$records 笔","$records 件"),
                    (listOfNotNull("$from – $through".takeIf{byDate},s.accounts.firstOrNull{it.id==account}?.name?.takeIf{byAccount})+extras).joinToString(" · "))
                YListRow(word("文件","ファイル"),Modifier.testTag("command-upload-files"),word("${files.size} 份","${files.size} 件"))
            }
        }
    }
    exportError?.let{YText(localizedCommand(it),13,color=LocalYohaku.current.warm)}

    var more by rememberSaveable(s.book.id){mutableStateOf(false)}
    val fallback=request.trim().lineSequence().firstOrNull().orEmpty().take(20).ifBlank{if(attached!=null)word("核对官方明细差异","公式明細との差異を照合")else ""}
    YDisclosure(word("更多","その他"),more,{more=!more},summary=title,toggleTag="command-more") {
        YField(word("任务名称","タスク名"),title,{title=it.take(150)},Modifier.testTag("command-title"),placeholder=fallback.ifEmpty{null})
    }
    if(!connected){YButton(word("连接云端","クラウドに接続"),{connecting=true},Modifier.fillMaxWidth().testTag("command-connect"),primary=true,enabled=!busy);return}
    val missing=when {
        request.isBlank()&&attached==null->word("先写下想办什么","依頼したいことを入力してください")
        !unreadable.isNullOrEmpty()->word("有文件读不出来，请移除后重选","読み込めないファイルがあります。削除して選び直してください")
        else->null
    }
    var asked by remember{mutableStateOf(false)}
    if(asked&&missing!=null)YText(missing,13,Modifier.testTag("command-missing"),color=LocalYohaku.current.warm)
    YButton(word("提交","送信"),{
        if(missing!=null){asked=true;vm.haptic(Haptic.Warning);if(request.isBlank()&&attached==null)focus.requestFocus();return@YButton}
        val content=ready?:return@YButton
        val selected=files;val name=title.ifBlank{fallback}
        val note=listOfNotNull(attached?.first(),request.trim().ifEmpty{null}).joinToString("\n")
        vm.execute(onSuccess={vm.navigate("cloud")}){cloud.prepareCommandTask(s.book.id,selected,name,note,content);vm.haptic(Haptic.Done)}
    },Modifier.fillMaxWidth().testTag("command-submit"),primary=true,enabled=!busy&&ready!=null&&unreadable!=null)
}

/** The statement line the request is about, clipped to the page like a slip of paper. */
@Composable private fun SubmitAttachment(attached:List<String>,onRemove:()->Unit) {
    val t=LocalYohaku.current
    val file=balanceReviewProjections().find{it.batch.id==attached[1]}?.file
    val row=file?.rows?.find{it.row_id==attached[2]}
    val detail=row?.let{listOf(it.date,it.summary,receiptCurrencyText(it.settlement.amount,it.settlement.currency)).joinToString(" · ")}
        ?:listOf(attached[4],attached[5]).filter{it.isNotBlank()}.joinToString(" · ")
    Row(Modifier.fillMaxWidth().testTag("command-attached").then(when(t.id) {
        "magazine"->Modifier.drawBehind{drawLine(t.accent,Offset.Zero,Offset(0f,size.height),3.dp.toPx())}.padding(start=13.dp)
        "journal"->Modifier.rotate(-.4f).background(Color(0xfffff8e4)).border(1.dp,t.line).padding(start=13.dp)
        else->Modifier.background(Color(0xfff7eddb),RoundedCornerShape(14.dp)).border(1.dp,Color(0xffe3d0b0),RoundedCornerShape(14.dp)).padding(start=13.dp)
    }),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(attached[3].ifBlank{word("官方明细","公式明細")},12,color=t.muted)
            YText(detail,14,lineHeightMultiplier=1.45f)
        }
        YIconButton("close",word("移除附带的官方明细","添付した公式明細を外す"),onRemove,Modifier.testTag("command-attached-remove"),tint=t.muted)
    }
}
