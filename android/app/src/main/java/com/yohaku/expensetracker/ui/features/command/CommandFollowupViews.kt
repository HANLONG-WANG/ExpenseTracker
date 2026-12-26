package com.yohaku.expensetracker.ui.features.command

import com.yohaku.expensetracker.ui.haptics.Haptic
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.AppViewModel
import com.yohaku.expensetracker.ui.features.ThemeAuditPanel
import com.yohaku.expensetracker.ui.features.RecordFacts
import com.yohaku.expensetracker.ui.features.receiptCameraLabel
import com.yohaku.expensetracker.ui.features.receiptCurrencyText
import com.yohaku.expensetracker.ui.features.balanceReviewProjections
import com.yohaku.expensetracker.ui.features.ReviewComparison
import com.yohaku.expensetracker.ui.features.postingFacts
import com.yohaku.expensetracker.ui.features.rowFacts
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*

@Composable internal fun receiptCameraGuide():String {
    val label=receiptCameraLabel()
    return word("在表单点「$label」扫描小票","フォームの「$label」でレシートをスキャン")
}

@Composable internal fun CommandExecutionMode(step:StepEffect) {
    if(step.mode=="transactional")return
    YText(if(step.mode=="interactive")word("执行后由你在手机上继续","実行後に端末で続けます")else word("执行后自动进行","実行後に自動で行います"),12,
        Modifier.testTag("command-mode-${step.stepId}"),color=LocalYohaku.current.muted)
    if(step.objects.any{it.type=="followup"&&(it.after as? JsonObject)?.get("mode")==JsonPrimitive("interactive")})
        YText(word("还需要你允许系统权限","システム権限の許可が必要です"),12,color=LocalYohaku.current.warm)
}

/** Steps that leave the ledger: files, drafts, permissions. Each row names its action and does it. */
@Composable internal fun CommandFollowups(planId:String,vm:AppViewModel,focusOnAppear:Boolean=false) {
    val commands=vm.cloud?.commands?:return
    val rows by remember(planId){commands.effects(planId)}.collectAsStateWithLifecycle(emptyList())
    val plan by remember(planId){commands.observePlan(planId)}.collectAsStateWithLifecycle(null)
    val steps=remember(plan?.confirmationJson){plan?.let{commands.confirmation(it)}?.steps.orEmpty()}
    if(rows.isEmpty())return
    val requester=remember{BringIntoViewRequester()}
    LaunchedEffect(planId,focusOnAppear){if(focusOnAppear){withFrameNanos{};requester.bringIntoView()}}
    CommandSection(word("后续步骤","後続の処理"),"command-followup-status",Modifier.bringIntoViewRequester(requester)) {
        rows.forEach{row->key(row.id){
            val media=(steps.firstOrNull{it.stepId==row.stepId}?.objects?.firstOrNull{it.type=="entryDraft"}?.after as? JsonObject)?.get("requestedMedia")?.jsonPrimitive?.contentOrNull
            CommandFollowupRow(row,vm,media)
        }}
    }
}
@Composable private fun CommandFollowupRow(row:CommandEffectEntity,vm:AppViewModel,requestedMedia:String?) {
    val commands=vm.cloud!!.commands
    val payload=remember(row.payloadJson){commands.followups.payload(row)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context=LocalContext.current
    var overwrite by rememberSaveable(row.id){mutableStateOf(false)}
    LaunchedEffect(row.status){if(row.status=="DONE")overwrite=false}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null)vm.execute{commands.followups.selectExportDestination(row.id,uri)}
    }
    val permissions=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){result->
        if(result.values.any{it})vm.execute{commands.followups.completeInteraction(row.id)}
    }
    val location=payload.input["permission"]==JsonPrimitive("LOCATION")
    fun finish()=vm.execute{commands.followups.completeInteraction(row.id);vm.haptic(Haptic.Done)}
    fun retry()=vm.execute{if(!commands.followups.retry(row.id))vm.haptic(Haptic.Error)}
    fun openDraft() {
        var draftSnapshot:BookSnapshot?=null
        vm.execute(onSuccess={draftSnapshot?.let(vm::resumeEntry)}) {
            val s=vm.repository.snapshot(requireNotNull(vm.repository.dao.book(payload.bookId))).first()
            require(s.draft?.mediaSession==payload.input["mediaSession"]?.jsonPrimitive?.content){"草稿已处理或改变，请从本机草稿入口继续 / 下書きは処理済みか変更されています。端末の下書きから続けてください"}
            vm.preferences.select(payload.bookId);draftSnapshot=s
            commands.followups.completeInteraction(row.id)
        }
    }
    fun allow() {
        val required=if(location)arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION)else if(Build.VERSION.SDK_INT>=33)arrayOf(Manifest.permission.POST_NOTIFICATIONS)else emptyArray()
        if(required.isEmpty()||required.any{ContextCompat.checkSelfPermission(context,it)==PackageManager.PERMISSION_GRANTED})vm.execute{commands.followups.completeInteraction(row.id)}
        else permissions.launch(required)
    }
    val waiting=row.status=="WAITING"
    Column(Modifier.fillMaxWidth().testTag("command-followup-${row.stepId}-${payload.kind}"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                YText(if(payload.kind=="PERMISSION")(if(location)word("定位权限","位置情報の権限")else word("通知权限","通知の権限"))else commandName(payload.command),15,lineHeightMultiplier=1.4f)
                YText(when(row.status){"PENDING"->word("待执行","実行待ち");"RUNNING"->word("进行中","実行中");"DONE"->word("完成","完了");"RETRY"->word("失败","失敗");else->word("等你操作","操作待ち")},12,
                    Modifier.testTag("command-followup-state-${row.stepId}-${payload.kind}"),color=when(row.status){"RETRY","WAITING"->LocalYohaku.current.warm;"DONE"->LocalYohaku.current.muted;else->LocalYohaku.current.accent})
            }
            if(waiting&&payload.kind in setOf("DRAFT","PERMISSION"))YMenuButton(word("更多","その他"),listOf(
                YMenuItem(if(payload.kind=="DRAFT")word("已处理过","対応済み")else word("不授权并结束","許可せずに終える"),"command-followup-finish-${row.stepId}",enabled=!busy){finish()}))
        }
        if(row.status=="RETRY")row.lastError?.let{YText(localizedCommand(it),12,color=LocalYohaku.current.warm)}
        if(waiting&&payload.kind=="PERMISSION")YText(if(location)word("只在记账时使用前台定位","記録するときだけ前景の位置情報を使います")else word("允许后，提醒才会通知你","許可すると、設定した通知が届きます"),12)
        if(waiting&&payload.kind=="EXPORT")YText(word("已导出的文件不能随整份方案撤销","書き出したファイルは、プランを取り消しても残ります"),12)
        if(waiting&&requestedMedia=="RECEIPT_CAMERA")YText(receiptCameraGuide(),12,Modifier.testTag("command-followup-camera-guide"))
        val button=Modifier.fillMaxWidth()
        if(row.status=="RETRY")YButton(word("重试","再試行"),{if(payload.kind=="EXPORT")overwrite=true else retry()},button.testTag("command-followup-retry-${row.stepId}"),enabled=!busy)
        if(waiting)when(payload.kind) {
            "DRAFT"->YButton(word("打开草稿","下書きを開く"),{openDraft()},button.testTag("command-followup-open-draft"),primary=true,enabled=!busy)
            "EXPORT"->YButton(word("选择导出位置","保存先を選ぶ"),{picker.launch(null)},button.testTag("command-followup-export"),primary=true,enabled=!busy)
            "PERMISSION"->YButton(if(location)word("允许定位","位置情報を許可")else word("允许通知","通知を許可"),{allow()},button.testTag("command-followup-allow-${row.stepId}"),primary=true,enabled=!busy)
        }
    }
    if(overwrite)YSheet(word("重新导出","もう一度書き出す"),{overwrite=false},danger=true) {
        payload.input["name"]?.jsonPrimitive?.contentOrNull?.let{YText(it,14,bold=true)}
        YText(word("重试会重写同一目标文件，请先检查现有文件。","再試行は同じ保存先ファイルを上書きします。先に現在のファイルを確認してください。"),13,color=LocalYohaku.current.warm)
        YButton(word("覆盖并重新导出","上書きして書き出す"),{retry()},Modifier.fillMaxWidth().testTag("command-followup-retry-detail-${row.stepId}"),primary=true,danger=true,enabled=!busy)
    }
}

internal val workflowTypes=setOf("preference","analysisPreference","statementNoActivity","statementAssociation","statementComponents","statementRow","receiptProducts","receiptSource","receipt","receiptImage","attachment","csvBatch","csvEntry","drafts","entryDraft","followup")
internal val workflowFieldLabels=mapOf(
    "from" to ("起日" to "開始日"),"to" to ("止日" to "終了日"),"confirmedAt" to ("确认时间" to "確認日時"),
    "componentLinksJson" to ("明细与账单的对应" to "明細と請求の対応"),"suppliedAmount" to ("补录的金额" to "補記した金額"),
    "scanAutoCapture" to ("小票自动拍摄" to "レシートの自動撮影"),"scanAutoProcess" to ("小票自动裁剪" to "レシートの自動切り抜き"),
    "activeBook" to ("当前账本" to "現在の帳簿"),"automaticRates" to ("自动汇率" to "自動レート取得"),"photoOriginal" to ("照片保存方式" to "写真の保存方法"),"haptics" to ("触感反馈" to "触覚フィードバック"),"location" to ("记账时定位" to "記録時の位置情報"),"reminders" to ("提醒" to "通知"),
    "monthlyReview" to ("月度评语提醒" to "月の振り返り通知"),"enabled" to ("开启重要提醒" to "通知を有効にする"),"deadline" to ("变更截止提醒" to "変更期限の通知"),"recurring" to ("固定支出提醒" to "固定費の通知"),"budget" to ("预算提醒" to "予算の通知"),"funds" to ("资金不足提醒" to "資金不足の通知"),"repaymentDays" to ("还款提前天数" to "返済の何日前"),"deadlineDays" to ("截止提前天数" to "期限の何日前"),"recurringDays" to ("固定支出提前天数" to "固定費の何日前"),"time" to ("提醒时间" to "通知時刻"),
    "modulesJson" to ("分析模块顺序" to "分析項目の順序"),"pinnedJson" to ("置顶分析模块" to "固定する分析項目"),"sourceSummary" to ("明细行摘要" to "明細行の摘要"),"sourceDate" to ("明细行日期" to "明細行の日付"),"summary" to ("明细行摘要" to "明細行の摘要"),"direction" to ("资金方向" to "資金の方向"),"postedDate" to ("实际入账日" to "実計上日"),"occurredDate" to ("发生日" to "利用日"),"postingJson" to ("对应的记录" to "対応する記録"),
    "record_revision" to ("原记账版本" to "元記録の版"),"receipt_revision" to ("小票图片版本" to "レシート画像の版"),"recordJson" to ("商品明细" to "商品明細"),"image_ids" to ("来源图片" to "元画像"),"items" to ("商品" to "商品"),"quantity" to ("数量" to "数量"),"unit" to ("单位" to "単位"),"unit_price" to ("单价" to "単価"),"line_amount" to ("商品金额" to "商品金額"),"receipt_total" to ("票面合计" to "レシート合計"),"adjustments" to ("税费与折扣" to "税・割引"),"included_in_items" to ("已含于商品行" to "商品行に含む"),"uncertain_fields" to ("不确定字段" to "不確かな項目"),
    "requestedMedia" to ("本机补充方式" to "端末での補完方法"),"source_ref" to ("官方明细出处" to "公式明細の参照情報"),"fileName" to ("文件名" to "ファイル名"),"importedCount" to ("导入笔数" to "取込件数"),"skippedCount" to ("跳过行数" to "スキップ行数"),"rowCount" to ("源文件行数" to "元ファイルの行数"),"size" to ("文件字节数" to "ファイルのバイト数"),"mime" to ("文件格式" to "ファイル形式"),"permission" to ("系统权限" to "システム権限"),"amount" to ("金额" to "金額"),"originalCurrency" to ("原币种" to "元の通貨"))

@Composable internal fun WorkflowSummary(e:ObjectEffect,s:BookSnapshot,model:ConfirmationModel) {
    val a=e.before as? JsonObject;val b=e.after as? JsonObject
    if(e.type=="statementAssociation"){
        val value=b?:a?:return
        val file=balanceReviewProjections().find{it.batch.id==value["batchId"]?.jsonPrimitive?.content}?.file
        val row=file?.rows?.find{it.row_id==value["rowId"]?.jsonPrimitive?.content}
        val post=value["postingJson"] as? JsonObject
        if(file!=null&&row!=null&&post!=null){
            val fact=commandJson.decodeFromJsonElement<ReviewedPostingFact>(post)
            val name=if(fact.eventId !in s.visibleById&&b!=null)resolveName(fact.eventId,s,model)else null
            ReviewComparison(rowFacts(file,row,separator="\n"),postingFacts(file,fact,s,name,separator="\n"))
        }
    }
    if(e.type=="statementNoActivity") {
        val row=requireNotNull(b ?: a)
        val account=resolveName(row.getValue("accountId").jsonPrimitive.content,s,model)
        fun interval(value:JsonObject)=value.getValue("from").jsonPrimitive.content+" — "+value.getValue("to").jsonPrimitive.content
        val title=when {
            b==null -> word("撤回这次确认","今回の確認を取り消す")
            model.steps.any{it.command=="local.restoreExecution"} -> word("恢复原来的确认","元の確認に戻す")
            a==null -> word("确认这段时间没有交易","この期間に取引がないことを確認")
            else -> word("替换同一起日的确认","同じ開始日の確認を置き換える")
        }
        ThemeAuditPanel(title,Modifier.testTag("command-declaration-summary")) {
            RecordFacts(buildList {
                add(word("账户","口座") to account)
                a?.let{add(word("原区间","変更前の期間") to interval(it))}
                b?.let{add(word("变更后区间","変更後の期間") to interval(it))}
            })
        }
    }else if(e.type=="preference") {
        val key=e.key
        YText(fieldName(key)+"："+fieldValue((a?.get(key)?:JsonNull) to null,key,s.book.currency,s,model)+" → "+fieldValue((b?.get(key)?:JsonNull) to null,key,s.book.currency,s,model),13)
    }else if(e.type in setOf("drafts","entryDraft")) {
        val before=(a?.get("json") as? JsonObject)?:a;val after=(b?.get("json") as? JsonObject)?:b
        if(e.type=="drafts"&&e.after==JsonNull)YText(word("将移除已保存的记账草稿","保存済みの記録下書きを削除します"),13)
        YText(word("记账草稿：","記録の下書き：")+((after?:before)?.get("merchant")?.jsonPrimitive?.contentOrNull.orEmpty()),13)
        if(before?.get("categoryId")!=after?.get("categoryId"))RecordFacts(listOf(fieldName("categoryId") to
            (fieldValue((before?.get("categoryId")?:JsonNull) to null,"categoryId",s.book.currency,s,model)+" → "+fieldValue((after?.get("categoryId")?:JsonNull) to null,"categoryId",s.book.currency,s,model))))
    }else if(e.type=="receiptProducts") {
        val record=(b?.get("recordJson")?:a?.get("recordJson")) as? JsonObject
        YText(word("商品明细","商品明細"),14)
        val currency=record?.get("currency")?.jsonPrimitive?.contentOrNull?:s.book.currency
        record?.get("items")?.jsonArray?.take(3)?.forEach{item->
            val v=item.jsonObject
            YText((v["name"]?.jsonPrimitive?.contentOrNull?:word("名称未知","名称不明"))+" · "+(v["quantity"]?.jsonPrimitive?.contentOrNull?:"—")+" · "+(v["line_amount"]?.jsonPrimitive?.contentOrNull?.let{receiptCurrencyText(it,currency)}?:word("金额未知","金額不明")),12)
        }
        val rest=(record?.get("items")?.jsonArray?.size?:0)-3
        if(rest>0)YText(word("另有 $rest 件","ほか $rest 件"),12,color=LocalYohaku.current.muted)
    }else {
        if(e.type=="statementAssociation"&&e.after!=JsonNull)return
        val moved=model.steps.firstOrNull{step->step.objects.any{it===e||it==e}}?.objects.orEmpty().count{it.type=="entry"&&it.before!=it.after}
        val trashed=if(moved>0)word("移入回收站 $moved 笔","ごみ箱へ移動 $moved 件")else word("移入回收站","ごみ箱へ移動")
        YText(when(e.type){"statementComponents"->word("调整明细里各笔对应的账单","明細の各項目と請求の対応を変更");"analysisPreference"->word("调整分析模块和置顶","分析項目と固定表示を変更");"statementAssociation"->word("两边记录都保留","明細と記録は両方残ります");"attachment"->word("附件：","添付：")+(b?.get("name")?.jsonPrimitive?.contentOrNull?:resolveName(e.key,s,model));"entryDraft"->word("待补完草稿：","補完待ち下書き：")+(b?.get("merchant")?.jsonPrimitive?.contentOrNull.orEmpty());"csvBatch"->trashed;"receipt"->word("小票整理状态：","レシートの整理状態：")+fieldValue((a?.get("status")?:JsonNull) to null,"status",s.book.currency,s,model)+" → "+fieldValue((b?.get("status")?:JsonNull) to null,"status",s.book.currency,s,model);"receiptSource","receiptImage"->word("小票来源图片","レシートの元画像");"csvEntry"->word("导入记录归属","取込記録の所属");else->word("需要在本机继续","端末で続けてください")},13)
        if(e.type=="analysisPreference")for(key in listOf("modulesJson","pinnedJson"))RecordFacts(listOf(fieldName(key) to (fieldValue((a?.get(key)?:JsonArray(emptyList())) to null,key,s.book.currency,s,model)+" → "+fieldValue((b?.get(key)?:JsonArray(emptyList())) to null,key,s.book.currency,s,model))))
    }
}

/** User-facing projections omit storage/transport identities; comparison retains the original facts. */
internal fun workflowDisplayFacts(type:String,value:JsonElement):JsonElement {
    if(value !is JsonObject)return value
    return when(type) {
        "drafts","entryDraft"->JsonObject(((value["json"] as? JsonObject)?:value).filterKeys{it !in setOf("id","bookId","mediaSession","merchantSyncVersion","mediaInitialized")})
        "statementComponents"->JsonObject(value.filterKeys{it in setOf("accountId","componentLinksJson")})
        "statementNoActivity"->JsonObject(value.filterKeys{it in setOf("accountId","from","to")})
        "statementAssociation"->JsonObject(value.filterKeys{it in setOf("sourceDate","sourceSummary","postingJson","note","invalidatedAt")})
        "attachment"->JsonObject(value.filterKeys{it in setOf("entryId","eventId","name","fileId","size","mime")})
        "csvBatch"->JsonObject(value.filterKeys{it in setOf("fileName","accountId","rowCount","importedCount","skippedCount")})
        else->value
    }
}
