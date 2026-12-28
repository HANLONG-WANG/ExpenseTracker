package com.yohaku.expensetracker.data.cloud

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.domain.model.Currency
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.platform.CloudAckWorker
import com.yohaku.expensetracker.platform.CloudTransferWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * Free-text rules for converted files. The app already shows amounts, differences and unknown values, so the assistant
 * only adds what the user cannot see on the page; restated rules and disclaimers would surface as warnings.
 */
internal const val STATEMENT_TASK_RULES="""- 日期：银行账户用流水上的入账日（date_basis=posted_date）；信用卡用明细上列出的日期，通常是利用日（occurred_date）。收支方向按金额栏（支出/入金、正负号）判断。按资料格式判断即可，只有资料本身确实看不出时才要求补充。
- request_amount_basis=true 时，原件明确写有抵付前总额或还款后剩余时填 statement_info.amount_basis=gross/remaining，原件的截至时点（含时区）填 amount_as_of。缺依据留空。
- 本任务声明 $STATEMENT_EVIDENCE_PROFILE（context.statement_output）。complete 只表示 from–to 的交易覆盖，rows 仅放按 date_basis 落在区间内的真实收支。
- 只有原件明确期间且明示零笔时才可返回 rows=[]、complete=true。空白、缺页或无法判断实际期间时设 needs_info 请求补资料，不借用目标日期。单笔详情或局部截图按可见范围填 from/to，设 complete=false；范围有限本身不写 issues，真实辨识疑点逐条照录。
- from/to 按原件实际范围填写。原件印有查询期间或对象期间时照填；截图在边界外还能看到相邻交易（列表连续未断）时，from 可填到该交易的次日、to 可填到该交易的前一日，边界外的行不放入 rows；两者都没有时按首末笔交易日填写，不用 statement_target 的范围补足。
- 按原件提取 statement_info 的 original_period（照抄原件印的账期月，日本卡常为付款月，不要换算）及原件所列 period_from/period_to、closing_date、payment_date（原件印有结账日、扣款日时必须填写，手机据此确定结账月）、本金、费用、合计；scope 区分 whole_period / single_installment / unspecified；status 为 provisional / confirmed / unspecified。未说明不能推为暂定或确定。
- components_complete 单独表示本期应付组成是否齐全。components 列当期份额、息费或往期结转，引用本批 row_id 或原利用日、原期及来源。payment 可写 method、installment_number、installment_count；行的当期份额填 current_share。
- 余额核对需保留原件可见的行后余额、页行和明确发生时刻（occurred_at 含偏移）。发生时刻不代表银行入账先后；不要用截图上传顺序、数组位置或自拟时间补足同日顺序。
- 从任务输入复制 locations[].file_id，补图可保留原资料已有的页行引用，page / line 从 1 起，保留已有 source_ref。opening_balance / closing_balance 须带原件日期，balance_after 按行的 date；银行存款为正、透支为负；信用卡和贷款欠款为正、溢缴为负（out 增加欠款）。仅有本期应付总额时不可当作账户余额，收支金额仍非负。
- statement_target 是手机正在核查的目标（month 是当前页面月份，paymentDate 是扣款日，batchId/rowId 是补图原批行）。按截图实际范围填结果，不把请求范围当作已覆盖事实。仅转换为可归档资料，不生成账务操作。
- 补图时（statement_target 含 batchId）合并原资料与新增截图，返回完整的一份结果以替换原批次。file_id 可沿用，未变化的行保留 row_id。原资料无法取得时请求补充资料。
- issues 只写看了页面也看不出、需要用户处理的具体问题（例如某行摘要看不清），每条一句并指明哪一行；没有就留空数组。不要写规则说明或免责声明，不要写“无法核对/无法验证”类的话；匹配和差额由手机计算。
- 分析说明一两句话：结果和需要用户看的点。"""
internal const val RECEIPT_TASK_RULES="""- 看不清的名称、数量、单价、金额留空（null），不要猜。uncertain_fields 只列填了值但不确定的字段，留空的字段不要列。
- complete 只表示票面上的商品是否都已列出，与日期、店名无关。
- statement_target 是手机正在核查的目标（month 是当前页面月份，paymentDate 是扣款日，batchId/rowId 是补图原批行）。按截图实际范围填结果，不把请求范围当作已覆盖事实。仅转换为可归档资料，不生成账务操作。
- issues 只写看了页面也看不出、需要用户处理的问题：某行可能读错、票面数字互相对不上、图片缺了一部分可能漏掉商品。每条一句并指明哪一行；没有就留空数组。
- 不要核对日期和店名；不要写与原记录的金额差（手机会计算并显示）；不要解释某个字段为什么未知；不要写“未修改原交易”之类的说明。
- 分析说明一两句话：整理结果和需要用户看的点。"""

internal class CloudBlockedException(message:String):IllegalStateException(message)
// Reserve even optional generated names, so a user source cannot masquerade as a monthly summary.
private val commandGeneratedNames=setOf("yohaku-command-protocol-v1.md","yohaku-capabilities-v1.json","yohaku-command-plan-v1.schema.json","yohaku-ledger-context-v1.json","yohaku-records-v1.json","yohaku-monthly-review-v1.json")

internal fun cloudRetryable(error:Exception):Boolean = when(error) {
    is CloudHttpException -> error.status == 429 || error.status >= 500 || error.uncertainTaskLookup
    is IOException -> true
    else -> false
}

class CloudRepository(private val context:Context, private val ledger:LedgerRepository,
    private val store:CloudCredentials=CloudConnectionStore(context),
    private val apiFactory:(CloudConnectionConfig)->CloudApi={ CloudApi(it.baseUrl,it) },
    private val scheduleTransfer:(String)->Unit={CloudTransferWorker.enqueue(context,it)},
    private val scheduleAcknowledgements:(retryNow:Boolean)->Unit={CloudAckWorker.enqueue(context,it)},
    private val commandReferenceSnapshot:(suspend (CommandPlan)->List<com.yohaku.expensetracker.domain.currency.ReferenceRateSnapshot>)?=null,
    private val commandPreferences:AppPreferences=AppPreferences(context)) {
    private val rateService by lazy { ReferenceRates(commandPreferences,clock=ledger.clock) }
    val commands by lazy { CommandRepository(ledger,referenceSnapshot={plan->
        if(commandReferenceSnapshot!=null)commandReferenceSnapshot.invoke(plan)else {
            val currencies=(ledger.dao.accounts(plan.book_id).first().map{Currency.valueOf(it.currency)}+
                listOf(Currency.valueOf(requireNotNull(ledger.dao.storedBook(plan.book_id)).currency))+
                plan.steps.filter{it.command=="account.save"}.map{Currency.valueOf(it.input.getValue("currency").jsonPrimitive.content)}+
                plan.steps.flatMap{step->
                    fun currencies(value:JsonElement):List<Currency> = when(value){
                        is JsonObject->value.flatMap{(key,v)->if(key=="currency"&&v is JsonPrimitive&&v.isString)listOf(Currency.valueOf(v.content))else currencies(v)}
                        is JsonArray->value.flatMap{currencies(it)}
                        else->emptyList()
                    }
                    currencies(step.input)
                }).toSet()
            currencies.flatMap{from->currencies.filter{it!=from}.map{to->from to to}}
                .mapNotNull{(from,to)->rateService.lookup(from,to).rate}
        }
    },enqueueAcks={scheduleAcknowledgements(false)},preferences=commandPreferences,sourceRoot=File(context.filesDir,"cloud"),applicationContext=context.applicationContext) }
    private val db=ledger.db
    private val dao=db.cloudDao()
    private val locks=ConcurrentHashMap<String,Mutex>()
    private val connectionLock=Mutex()
    private val root=File(context.filesDir,"cloud")
    private val confirmedStatuses=setOf("queued","analyzing","review","ready")
    val connection:StateFlow<CloudConnectionInfo?> = store.connection
    fun parseConfig(raw:String):CloudConnectionConfig = parseCloudConnectionConfig(raw,
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
    suspend fun bind(config:CloudConnectionConfig) = connectionLock.withLock {
        val validated=parseConfig(cloudJson.encodeToString(config))
        store.save(validated)
        authenticated(apiFactory(validated)) { it.types() }
        store.markBound()
        resumePending()
    }
    suspend fun testConnection() = connectionLock.withLock {
        val config=store.credentials() ?: error("请先导入连接配置 / 接続設定を読み込んでください")
        authenticated(apiFactory(config)) { it.types() }
        if(connection.value?.let { !it.bound || it.needsReconnect } == true) {
            store.markBound()
            resumePending()
        }
    }
    suspend fun unbind() = connectionLock.withLock { store.clear() }
    fun tasks(bookId:String):Flow<List<CloudTaskView>> = dao.tasks(bookId).map { rows ->
        rows.map { cloudTaskView(it.task,it.transfers,it.imports,it.acks) }
    }
    private suspend fun credentials():CloudConnectionConfig {
        val config=store.credentials() ?: throw CloudBlockedException("请先连接云端 / クラウドに接続してください")
        if(connection.value?.bound != true || connection.value?.needsReconnect != false)throw CloudBlockedException("请重新连接云端 / クラウドに再接続してください")
        return config
    }
    private suspend fun api(task:CloudTaskEntity):CloudApi {
        val config=credentials()
        if(config.baseUrl != task.origin)throw CloudBlockedException("任务绑定的站点不同，请连接原站点 / タスクの接続先が異なります。元のサイトに接続してください")
        return apiFactory(config)
    }
    private suspend fun <T> authenticated(api:CloudApi, action:suspend (CloudApi)->T):T = try { action(api) }
        catch(e:CloudHttpException) { if(e.status==401)store.markNeedsReconnect(); throw e }
    private suspend fun row(localId:String) = dao.task(localId) ?: error("云任务不存在 / クラウドタスクがありません")
    private fun now()=ledger.clock.millis()
    private fun id()=UUID.randomUUID().toString()
    private suspend fun <T> locked(localId:String, action:suspend ()->T):T = withContext(Dispatchers.IO) {
        locks.getOrPut(localId) { Mutex() }.withLock { action() }
    }
    private suspend fun remember(localId:String, remote:CloudTask) {
        val task=row(localId)
        check(task.taskId == remote.id && task.type == remote.type) { "云任务关联不一致 / クラウドタスクの関連が一致しません" }
        val stage = when {
            task.connectionBlocked || task.missing -> task.resumeStage()
            task.stage == "BLOCKED" && remote.status in confirmedStatuses + "archived" -> "SUBMITTED"
            else -> task.stage
        }
        dao.updateTask(task.copy(stage=stage,remoteStatus=remote.status,inputRevision=remote.inputRevision,
            remoteJson=cloudJson.encodeToString(remote),lastError=task.lastError.takeIf { stage.startsWith("TRANSFER_ERROR:") },updatedAt=now()))
        if(task.missing && dao.pendingAcks().any{it.localId==localId})scheduleAcknowledgements(false)
    }
    internal suspend fun recordFailure(localId:String, error:Exception, block:Boolean=true) {
        if(error is CloudHttpException && error.status==401)store.markNeedsReconnect()
        val task=dao.task(localId) ?: return
        val stage = when {
            error is CloudBlockedException || error is CloudHttpException && error.status==401 ->
                if(task.stage.startsWith("TRANSFER_ERROR:")) task.stage else "CONNECTION:"+task.resumeStage()
            error is CloudHttpException && error.taskMissing -> "MISSING:"+task.resumeStage()
            block && !cloudRetryable(error) -> "TRANSFER_ERROR:"+task.resumeStage()
            else -> task.stage
        }
        dao.updateTask(task.copy(stage=stage,
            lastError=error.message ?: "云端操作失败 / クラウド操作に失敗しました",updatedAt=now()))
    }
    private suspend fun <T> taskOperation(localId:String, block:Boolean=false, action:suspend ()->T):T = locked(localId) {
        try { action() } catch(e:CancellationException) { throw e }
        catch(e:Exception) { recordFailure(localId,e,block); throw e }
    }
    private fun createBody(type:String,title:String,instructions:String,context:JsonObject):String {
        require(title.trim().length in 1..150) { "标题须为1至150个字符 / タイトルは1～150文字にしてください" }
        require(instructions.length<=20000) { "说明不能超过20000个字符 / 説明は20000文字以内にしてください" }
        return buildJsonObject { put("type",type); put("title",title.trim()); put("instructions",instructions); put("context",context) }.toString()
    }
    private suspend fun prepare(bookId:String,type:String,title:String,instructions:String,accountId:String?=null,
        bundleId:String?=null,taskContext:JsonObject,purpose:String="analysis",monthly:MonthlyReviewBundle?=null, files:suspend (String,File)->List<CloudTransferEntity>):String = withContext(Dispatchers.IO) {
        val config=credentials()
        check(ledger.dao.book(bookId)!=null) { "账本不存在 / 帳簿がありません" }
        createBody(type,title,instructions,taskContext)
        val localId=id(); val directory=File(root,localId)
        check(directory.mkdirs()) { "无法创建云任务目录 / タスクの保存先を作成できません" }
        var persisted=false
        try {
            val transfers=files(localId,directory)
            require(transfers.size in 1..200) { "每个任务需要1至200份文件 / タスクには1～200個のファイルが必要です" }
            val uploadContext=when {
                type=="receipt"->JsonObject(taskContext+("parts" to JsonPrimitive(transfers.size)))
                purpose in setOf("command","monthly-review")->JsonObject(taskContext+("source_files" to JsonArray(
                    transfers.filter{it.picked}.map{JsonPrimitive(it.name)})))
                else->taskContext
            }
            val request=createBody(type,title,instructions,
                if(type=="general"&&purpose=="analysis")uploadContext else JsonObject(uploadContext+("currencies" to JsonArray(emptyList()))))
            val timestamp=now()
            db.withTransaction {
                monthly?.let{check(db.monthlyDao().review(bookId,it.summary.month)==null){"本月已经提交，请查看或重试原任务 / この月は送信済みです。元のタスクを確認・再試行してください"}}
                dao.insertTask(CloudTaskEntity(localId,bookId,type,title.trim(),accountId,bundleId,config.baseUrl,
                    localId,request,createdAt=timestamp,updatedAt=timestamp,purpose=purpose))
                dao.insertTransfers(transfers)
                monthly?.let{db.monthlyDao().insert(MonthlyReviewEntity(bookId,it.summary.month,localId,storeCommandJson(cloudJson.encodeToString(it)),timestamp))}
            }
            persisted=true
            enqueue(localId); localId
        } finally { if(!persisted)directory.deleteRecursively() }
    }
    private fun uniqueName(raw:String,used:MutableSet<String>,position:Int):String {
        val base=raw.map { if(it=='/' || it=='\\' || it.isISOControl()) '_' else it }.joinToString("").trim().ifEmpty { "file" }.take(180)
        var name=base; var prefix=position+1
        while(name in used || name in setOf(".","..")) { val start="${prefix++.toString().padStart(2,'0')}-"; name=start+base.take(180-start.length) }
        used+=name; return name
    }
    private fun copySources(localId:String,directory:File,sources:List<Uri>,existing:List<CloudTransferEntity> = emptyList(),supplement:Boolean=false,reservedNames:Set<String> = emptySet()):List<CloudTransferEntity> {
        require(sources.isNotEmpty() && sources.size+existing.size<=200) { "请选择文件，每任务最多200份 / ファイルを選択してください。1タスク200個までです" }
        val used=(existing.map { it.name }+reservedNames).toMutableSet()
        val outputs=mutableListOf<CloudTransferEntity>()
        try {
            sources.forEach { uri ->
                var name=uri.lastPathSegment.orEmpty()
                context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst())name=it.getString(0).orEmpty() }
                val position=existing.size+outputs.size
                name=uniqueName(name,used,position)
                val mime=context.contentResolver.getType(uri) ?: "application/octet-stream"
                val file=File(directory,"source-$position")
                var size=0L; val digest=MessageDigest.getInstance("SHA-256")
                try {
                    val input=context.contentResolver.openInputStream(uri) ?: error("无法读取所选文件 / 選択したファイルを読み込めません")
                    input.use { source -> file.outputStream().use { output ->
                        val buffer=ByteArray(65536)
                        while(true) { val n=source.read(buffer); if(n<0)break
                            size+=n; require(size<CLOUD_FILE_LIMIT) { "每份文件必须小于100 MB / 各ファイルは100 MB未満にしてください" }
                            digest.update(buffer,0,n); output.write(buffer,0,n)
                        }
                    } }
                    require(size>0) { "不能上传空文件 / 空のファイルはアップロードできません" }
                    outputs+=CloudTransferEntity(localId,position,name,file.path,size,digest.digest().joinToString("") { "%02x".format(it) },mime,supplement=supplement)
                } catch(e:Exception) { file.delete(); throw e }
            }
            return outputs
        } catch(e:Exception) { outputs.forEach { File(it.path).delete() }; throw e }
    }
    suspend fun prepareStatementTask(bookId:String,accountId:String,sources:List<Uri>,title:String,note:String,target:StatementRequestTarget?=null):String {
        require(target==null || target.bookId==bookId && target.accountId==accountId)
        val account=ledger.dao.account(bookId,accountId) ?: error("账户不存在 / 口座がありません")
        val previous=target?.batchId?.let{batchId->
            require(db.fileWorkflowDao().statement(bookId,batchId)?.accountId==accountId){"原批次不属于该账户 / 元の資料がこの口座に属していません"}
            dao.statementOrigins(bookId,batchId).first().flatMap{it.imports}.filter{it.localRef==batchId}
                .maxWithOrNull(compareBy<CloudImportEntity>{it.importedAt}.thenBy{it.resultVersion})
                ?.let{StatementResultRef(it.taskId,it.resultId,it.resultVersion)}
        }
        val instructions="目标账户：${account.id}，名称：${account.name}，币种：${account.currency}。仅返回该账户的一份 yohaku.statement v1。\n$STATEMENT_TASK_RULES\n$note"
        return prepare(bookId,"statement",title,instructions,accountId=accountId,taskContext=buildJsonObject {
            put("book_id",bookId); put("account_id",accountId); put("account_currency",account.currency)
            target?.let{put("statement_target",cloudJson.encodeToJsonElement(it.copy(previousResult=previous)))}
            put("statement_output", STATEMENT_EVIDENCE_PROFILE); put("request_amount_basis",true); put("account_type",account.type)
        }) { localId,directory ->
            require(sources.size<200) { "须为账户标识保留一个文件位置 / 口座識別ファイルの枠を1つ残してください" }
            val copied=copySources(localId,directory,sources)
            val identifiers=File(directory,"identifiers.json")
            identifiers.writeText(FileProtocols.json.encodeToString(ledger.importIdentifiers(bookId).let{ids->ids.copy(accounts=listOf(ids.accounts.single{it.account_id==accountId}))}),Charsets.UTF_8)
            require(identifiers.length()<2_000_000) { "账户标识文件过大 / 口座識別ファイルが大きすぎます" }
            val name=uniqueName("yohaku-import-identifiers-$bookId.json",copied.map { it.name }.toMutableSet(),copied.size)
            copied+CloudTransferEntity(localId,copied.size,name,identifiers.path,identifiers.length(),sha256(identifiers),"application/json")
        }
    }
    suspend fun prepareGeneralTask(bookId:String,sources:List<Uri>,title:String,note:String):String =
        prepare(bookId,"general",title,"请分析所附资料，以UTF-8文本返回结果。\n$note",taskContext=buildJsonObject { put("book_id",bookId) }) {
            localId,directory -> copySources(localId,directory,sources)
        }
    suspend fun prepareCommandTask(bookId:String,sources:List<Uri>,title:String,request:String,bundle:CommandExportBundle,monthly:MonthlyReviewBundle?=null):String {
        require(bundle.context.book_id==bookId&&bundle.records?.book_id?.let{it==bookId}!=false)
        monthly?.let{require(it.context==bundle.context&&it.summary.book_id==bookId&&bundle.records==null&&sources.isEmpty());require(java.time.YearMonth.parse(it.summary.month)<java.time.YearMonth.now(ledger.clock))}
        val purpose=if(monthly==null)"command"else"monthly-review"
        val instructions=request+"\n按附件 yohaku-command-protocol-v1.md 的约定，只返回一份 yohaku.command-plan v1 JSON。涉及流水时标明批行来源、前序步骤及金额依赖，事实由手机重算后确认。"
        return prepare(bookId,"general",title,instructions,taskContext=buildJsonObject{
            put("book_id",bookId);put("yohaku_protocol","yohaku.command-task");put("protocol_version",1);put("purpose",purpose);monthly?.let{put("month",it.summary.month)}
            bundle.context.items.firstOrNull{it.kind=="book"}?.values?.get("language")?.let{put("language",it)}
            put("context_digest",bundle.context.contextDigest)
        },purpose=purpose,monthly=monthly) {localId,directory->
            val texts=linkedMapOf("yohaku-command-protocol-v1.md" to context.assets.open("yohaku-command-protocol-v1.md").bufferedReader(Charsets.UTF_8).use{it.readText()},
                "yohaku-capabilities-v1.json" to commands.registry.export().toString(),
                "yohaku-command-plan-v1.schema.json" to commands.registry.planSchema().toString(),
                "yohaku-ledger-context-v1.json" to cloudJson.encodeToString(bundle.context))
            monthly?.let{texts["yohaku-monthly-review-v1.json"]=cloudJson.encodeToString(it.summary)}
            bundle.records?.let{texts["yohaku-records-v1.json"]=cloudJson.encodeToString(it)}
            val generated=texts.entries.mapIndexed{index,(name,text)->
                val file=File(directory,name);file.writeText(text,Charsets.UTF_8)
                require(file.length()<CLOUD_FILE_LIMIT)
                CloudTransferEntity(localId,index,name,file.path,file.length(),sha256(file),if(name.endsWith(".md"))"text/markdown"else"application/json")
            }
            generated+if(sources.isEmpty())emptyList()else copySources(localId,directory,sources,generated,reservedNames=commandGeneratedNames)
        }
    }
    suspend fun receiveCommand(claim:CloudClaim):CommandPlanEntity=locked(claim.localId) {
        val task=validateClaim(claim,"general",allowImported=true)
        require(task.purpose in setOf("command","monthly-review"))
        val digest=cloudJson.parseToJsonElement(task.requestJson).jsonObject.getValue("context").jsonObject.getValue("context_digest").jsonPrimitive.content
        commands.receive(claim,task.origin,digest)
    }
    suspend fun prepareReceiptTask(bookId:String,receiptIds:Set<String>,title:String,note:String):String {
        val bundleId=id()
        val instructions="返回一份 yohaku.receipt-items v1，原样复制 bundle_id、book_id、record_id、receipt_id、record_revision、receipt_revision 和图片ID。\n$RECEIPT_TASK_RULES\n$note"
        val localId=prepare(bookId,"receipt",title,instructions,bundleId=bundleId,taskContext=buildJsonObject {
            put("book_id",bookId); put("bundle_id",bundleId)
        }) { operation,directory ->
            val parts=writeReceiptArchives(bundleId,bookId,ledger.receiptArchiveSources(bookId,receiptIds),directory,95_000_000)
            require(parts.all { it.length() in 1 until CLOUD_FILE_LIMIT }) {
                "单张小票的图片超过上传限制，请减少该小票的图片 / 1枚のレシートの画像がアップロード上限を超えています。画像を減らしてください"
            }
            parts.mapIndexed { index,part ->
                val name="yohaku-receipts-$bundleId-${index+1}-of-${parts.size}.zip"
                val file=File(directory,name); check(part.renameTo(file)) { "无法保存小票包 / レシートZIPを保存できません" }
                val manifest=ZipFile(file).use { zip -> zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader(Charsets.UTF_8).use { it.readText() } }
                CloudTransferEntity(operation,index,name,file.path,file.length(),sha256(file),"application/zip",manifest)
            }
        }
        return localId
    }
    suspend fun addSupplement(localId:String,sources:List<Uri>) = taskOperation(localId) {
        refreshUnlocked(localId)
        val task=row(localId)
        check(task.remoteStatus=="needs_info") { "仅待补资料任务可补充文件 / 追加資料待ちのタスクのみ追加できます" }
        val additions=copySources(localId,File(root,localId),sources,dao.transfers(localId),true,
            reservedNames=if(task.purpose in setOf("command","monthly-review"))commandGeneratedNames else emptySet())
        try { db.withTransaction {
            dao.insertTransfers(additions); dao.updateTask(task.copy(stage="UPLOADING",lastError=null,updatedAt=now()))
        } } catch(e:Exception) { additions.forEach { File(it.path).delete() }; throw e }
        enqueue(localId)
    }
    fun enqueue(localId:String) { scheduleTransfer(localId) }
    private suspend fun refreshUnlocked(localId:String):CloudTask {
        val task=row(localId); val taskId=task.taskId ?: error("任务尚未创建 / タスクは未作成です")
        val remote=authenticated(api(task)) { it.task(taskId) }; remember(localId,remote); return remote
    }
    suspend fun refresh(localId:String) { taskOperation(localId) { refreshUnlocked(localId) } }
    /** A full refresh on page entry also checks interrupted and missing tasks. */
    internal suspend fun refreshActive(bookId:String,poll:CloudPoll?=null) = withContext(Dispatchers.IO) {
        val origin=connection.value?.origin
        for(task in dao.active(bookId)) {
            if(task.origin!=origin)continue
            if(poll!=null && cloudTaskView(task,emptyList(),emptyList(),emptyList()).poll!=poll)continue
            try { refresh(task.localId) } catch(e:CancellationException) { throw e }
            catch(_:Exception) { /* refresh has persisted the per-task error. */ }
        }
    }
    private suspend fun registerSubmitted(localId:String,remote:CloudTask) = db.withTransaction {
        val task=row(localId); val transfers=dao.transfers(localId)
        check(transfers.all { transfer -> remote.files.any { it.role=="input" && it.name==transfer.name && it.sha256==transfer.sha256 } }) {
            "云端缺少预定文件，不能确认完整提交 / 予定ファイルが不足しているため送信完了を確認できません"
        }
        transfers.mapNotNull { it.manifestJson }.forEach { ledger.recordSavedReceiptExport(FileProtocols.receiptBundle(it)) }
        dao.updateTask(task.copy(stage="SUBMITTED",lastError=null,updatedAt=now()))
    }
    internal suspend fun advance(localId:String) = taskOperation(localId,true) {
        var task=row(localId)
        task=task.copy(attempts=task.attempts+1,lastError=null,updatedAt=now()); dao.updateTask(task)
        val api=api(task)
        if(task.stage!=task.resumeStage()) { task=task.copy(stage=task.resumeStage(),lastError=null,updatedAt=now()); dao.updateTask(task) }
        if(task.stage!="SUBMITTED"&&(task.type!="general"||task.purpose in setOf("command","monthly-review"))){
            val checked=task.negotiateCurrencies(authenticated(api){it.types()},dao.transfers(localId))
            if(checked!=task){task=checked;dao.updateTask(task)}
        }
        if(task.taskId==null) {
            val created=authenticated(api) { it.createTask(task.idempotencyKey,task.requestJson) }
            task=task.copy(taskId=created.id,stage="UPLOADING",updatedAt=now())
            dao.updateTask(task)
        }
        val taskId=checkNotNull(task.taskId)
        var remote=authenticated(api) { it.task(taskId) }; remember(localId,remote)
        val needsSubmit=task.stage!="SUBMITTED"
        for(transfer in dao.transfers(localId)) {
            if(transfer.fileId!=null)continue
            val match=remote.files.find { it.role=="input" && it.name==transfer.name && it.sha256==transfer.sha256 }
            val fileId=if(match!=null)match.id else {
                check(remote.status in setOf("uploading","needs_info")) { "任务已离开上传状态，资料尚未完整上传 / アップロード状態が終了し、資料が不足しています" }
                val file=File(transfer.path)
                check(file.isFile && file.length()==transfer.size && sha256(file)==transfer.sha256) { "内部文件已变化，请重新准备任务 / 保存ファイルが変わりました。タスクを作り直してください" }
                dao.updateTransfer(transfer.copy(attempts=transfer.attempts+1))
                try { authenticated(api) { it.uploadFile(taskId,transfer.name,file,transfer.size,transfer.sha256,transfer.mime) } }
                catch(e:IOException) {
                    if(e is CloudHttpException && e.status !in setOf(400,409,404) && !cloudRetryable(e))throw e
                    remote=authenticated(api) { it.task(taskId) }; remember(localId,remote)
                    remote.files.find { it.role=="input" && it.name==transfer.name && it.sha256==transfer.sha256 }?.id ?: throw e
                }
            }
            val current=dao.transfers(localId).first { it.position==transfer.position }
            dao.updateTransfer(current.copy(fileId=fileId,uploadedAt=now()))
        }
        remote=authenticated(api) { it.task(taskId) }; remember(localId,remote)
        if(remote.status in setOf("uploading","needs_info") && needsSubmit) {
            remote=try { authenticated(api) { it.submit(taskId) } }
                catch(e:CloudHttpException) {
                    if(e.status !in setOf(404,409))throw e
                    val detail=authenticated(api) { it.task(taskId) }; remember(localId,detail)
                    if(e.status!=409 || detail.status !in confirmedStatuses)throw e
                    detail
                }
            remember(localId,remote)
        }
        if(remote.status in confirmedStatuses)registerSubmitted(localId,remote)
    }
    suspend fun claim(localId:String):CloudClaim = taskOperation(localId) {
        val remote=refreshUnlocked(localId); val task=row(localId)
        val result=remote.claimableResult() ?: error("暂无可领取结果 / 受け取れる結果がありません")
        val metadata=remote.files.firstOrNull { it.id==result.fileId && it.role=="result" } ?: error("结果文件资料缺失 / 結果ファイル情報がありません")
        check(task.purpose in setOf("command","monthly-review")||dao.imported(importKey(task.origin,remote.id,result.id,metadata.sha256))==null) { "结果已导入 / 結果は取込済みです" }
        if(task.type=="receipt")registerSubmitted(localId,remote)
        val directory=File(root,localId); check(directory.isDirectory || directory.mkdirs())
        val dest=File.createTempFile("result-", ".txt",directory)
        try {
            try { authenticated(api(task)) { it.downloadFile(result.fileId,metadata.size,metadata.sha256,dest) } }
            catch(e:CloudIntegrityException) {
                try { refreshUnlocked(localId) } catch(refresh:Exception) { if(refresh is CancellationException)throw refresh; e.addSuppressed(refresh) }
                throw e
            } catch(e:CloudHttpException) {
                if(e.status in setOf(404,409))refreshUnlocked(localId)
                throw e
            }
            val text=try { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(dest.readBytes())).toString() }
                catch(_:java.nio.charset.CharacterCodingException) { error("结果不是有效UTF-8文本 / 結果は有効なUTF-8テキストではありません") }
            CloudClaim(localId,task.bookId,task.type,remote.id,result.id,result.version,metadata.sha256,dest,text,result.summary,result.validation.warnings,task.purpose,
                if(task.type=="statement")task.statementTarget() else null)
        } catch(e:Exception) { dest.delete(); throw e }
    }
    private suspend fun statementSources(task:CloudTaskEntity):List<CloudFile> {
        val remote = cloudJson.decodeFromString<CloudTask>(requireNotNull(task.remoteJson))
        val identifiers=dao.transfers(task.localId).filter{File(it.path).name=="identifiers.json"}
        return remote.files.filter{file->
            file.role=="input"&&identifiers.none{it.fileId==file.id || it.name==file.name&&it.sha256==file.sha256}
        }
    }
    private suspend fun statementOutput(task: CloudTaskEntity): FileProtocols.StatementTask {
        val context=cloudJson.parseToJsonElement(task.requestJson).jsonObject["context"]?.jsonObject
        val sourceIds=statementSources(task).mapTo(mutableSetOf()){it.id}
        task.statementTarget()?.batchId?.let { id->
            val batch=db.fileWorkflowDao().statement(task.bookId,id)
            if(batch!=null && batch.accountId==task.accountId){
                val old=FileProtocols.statement(batch.originalJson)
                val evidence=old.rows.flatMap{it.locations.orEmpty()} + old.statement_info?.locations.orEmpty() +
                    old.statement_info?.components.orEmpty().flatMap{it.locations.orEmpty()} +
                    old.opening_balance?.locations.orEmpty() + old.closing_balance?.locations.orEmpty()
                evidence.mapTo(sourceIds){it.file_id}
            }
        }
        return FileProtocols.StatementTask.fromContext(context,sourceIds)
    }
    suspend fun previewClaimedStatement(claim: CloudClaim): StatementImportPreview {
        val task=validateClaim(claim,"statement")
        return ledger.previewStatement(task.bookId,claim.text,statementOutput(task),task.statementTarget()?.batchId).also{
            require(it.file.account_id==task.accountId){"流水账户与任务不同 / 明細の口座が依頼と異なります"}
        }
    }
    private suspend fun validateClaim(claim:CloudClaim,type:String,allowImported:Boolean=false):CloudTaskEntity {
        val task=row(claim.localId)
        require(task.bookId==claim.bookId && task.type==type && claim.type==type && task.taskId==claim.taskId) { "领取目标不一致 / 受取先が一致しません" }
        val remote=task.remoteJson?.let { cloudJson.decodeFromString<CloudTask>(it) }
        val result=remote?.results?.find { it.id==claim.resultId && it.version==claim.resultVersion }
        require(result!=null && remote.files.any { it.id==result.fileId && it.role=="result" && it.sha256==claim.sha256 }) { "领取结果关联不一致 / 受け取った結果の関連が一致しません" }
        if(type=="statement")require(remote.claimableResult()?.id==claim.resultId){"输入或结果版本已变化，请重新领取 / 入力・結果の版が変わりました。再度受け取ってください"}
        val sha=MessageDigest.getInstance("SHA-256").digest(claim.text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        require(sha==claim.sha256) { "领取内容已变化 / 受け取った内容が変わりました" }
        if(type!="general"||task.purpose in setOf("command","monthly-review"))
            cloudJson.parseToJsonElement(claim.text.removePrefix("\uFEFF")).requireCurrencies(task.currencyScope())
        check(allowImported||dao.imported(importKey(task.origin,claim.taskId,claim.resultId,claim.sha256))==null) { "结果已导入 / 結果は取込済みです" }
        return task
    }
    private suspend fun recordImport(task:CloudTaskEntity,claim:CloudClaim,localRef:String) {
        dao.insertImport(CloudImportEntity(importKey(task.origin,claim.taskId,claim.resultId,claim.sha256),task.localId,
            claim.taskId,claim.resultId,claim.resultVersion,claim.sha256,localRef,now(),
            if(task.type=="statement")cloudJson.encodeToString(statementSources(task)) else null))
        dao.insertAck(CloudAckEntity(task.localId,claim.resultId,"imported",claim.taskId,now()))
    }
    suspend fun saveClaimedStatement(claim:CloudClaim,preview:StatementImportPreview,acceptOverlap:Boolean):String = locked(claim.localId) {
        val saved=db.withTransaction {
            val task=validateClaim(claim,"statement")
            require(preview.originalJson==claim.text && preview.file.account_id==task.accountId) { "流水账户或预览内容不一致 / 明細の口座またはプレビュー内容が一致しません" }
            val batchId=ledger.saveStatement(task.bookId,preview,acceptOverlap,statementOutput(task),reuseIdentical=true,targetBatchId=task.statementTarget()?.batchId)
            recordImport(task,claim,batchId); batchId
        }
        scheduleAcknowledgements(false); saved
    }
    /** Download only the original identified in the saved import, using the task's bound origin and checksum. */
    suspend fun fetchStatementSource(source:StatementSource):File=locked(source.localId) {
        withContext(Dispatchers.IO) {
            val task=row(source.localId)
            val dest=source.localFile(context.filesDir)
            check(dest.parentFile!!.isDirectory||dest.parentFile!!.mkdirs())
            authenticated(api(task)){it.downloadFile(source.file.id,source.file.size,source.file.sha256,dest)}
            dest
        }
    }
    suspend fun saveClaimedReceiptItems(claim:CloudClaim,preview:ReceiptBackfillPreview,acceptStale:Boolean,acceptReplacement:Boolean) = locked(claim.localId) {
        db.withTransaction {
            val task=validateClaim(claim,"receipt")
            require(preview.originalJson==claim.text && preview.file.bundle_id==task.bundleId) { "小票批次或预览内容不一致 / レシートバッチまたはプレビュー内容が一致しません" }
            ledger.saveReceiptItems(task.bookId,preview,acceptStale,acceptReplacement)
            recordImport(task,claim,checkNotNull(task.bundleId))
        }
        scheduleAcknowledgements(false)
    }
    suspend fun recordGeneralSaved(claim:CloudClaim,savedName:String) = locked(claim.localId) {
        require(savedName.isNotBlank()) { "保存名称不能为空 / 保存名を入力してください" }
        db.withTransaction { val task=validateClaim(claim,"general"); recordImport(task,claim,savedName) }
        scheduleAcknowledgements(false)
    }
    /** Caller reports an actual failed save attempt; cancelling a preview must not call this. */
    suspend fun reportFailed(claim:CloudClaim) = locked(claim.localId) {
        db.withTransaction {
            validateClaim(claim,claim.type)
            dao.insertAck(CloudAckEntity(claim.localId,claim.resultId,"failed",claim.taskId,now()))
        }
        scheduleAcknowledgements(false)
    }
    /** Only for a task the site never had, or no longer has. What it already brought into the book keeps its task and files. */
    suspend fun discard(localId:String) = locked(localId) {
        val task=row(localId)
        check(task.taskId==null || task.missing) { "已创建的云任务不能本地丢弃 / 作成済みのクラウドタスクは破棄できません" }
        check(dao.importCount(localId)==0) { "这个任务的结果已导入，不能删除 / 結果を取り込んだタスクは削除できません" }
        check(db.commandDao().openPlans(localId)==0) { "这个任务的方案还没确认，仍可在方案历史里办理，不能删除 / このタスクのプランは未確認で、プランの履歴からまだ実行できるため削除できません" }
        val directory=File(root,localId)
        check(!directory.exists() || directory.deleteRecursively()) { "无法清理任务文件 / タスクファイルを削除できません" }
        db.withTransaction {db.monthlyDao().discardUnsubmitted(localId);dao.deleteAcks(localId);dao.deleteTask(localId)}
    }
    internal suspend fun resumePending() {
        commands.followups.resume()
        val config=store.credentials() ?: return
        if(connection.value?.let { it.bound && !it.needsReconnect } != true)return
        dao.connectionBlocked(config.baseUrl).forEach { localId ->
            locked(localId) {
                val task=dao.task(localId) ?: return@locked
                if(task.connectionBlocked || task.stage=="BLOCKED") {
                    // Old BLOCKED rows lost their stage. A needs_info task is waiting for the user
                    // unless local supplement files still need uploading. Do not submit it on bind.
                    val stage=if(task.stage=="BLOCKED" && task.remoteStatus=="needs_info") {
                        val additions=dao.transfers(localId).filter { it.supplement }
                        when {
                            additions.isEmpty() -> "SUBMITTED"
                            additions.any { it.fileId==null } -> "UPLOADING"
                            else -> return@locked // Cannot tell whether the last supplement was submitted.
                        }
                    } else task.resumeStage()
                    dao.updateTask(task.copy(stage=stage,lastError=null,updatedAt=now()))
                }
            }
        }
        dao.unfinished().filter { it.origin==config.baseUrl }.forEach { enqueue(it.localId) }
        if(dao.pendingAcks().isNotEmpty())scheduleAcknowledgements(false)
    }
    fun retryAcknowledgements() = scheduleAcknowledgements(true)
    internal suspend fun sendPendingAcks():Boolean {
        var retry=false
        for(ack in dao.pendingAcks()) {
            try {
                locked(ack.localId) {
                    val task=row(ack.localId)
                    if(task.missing)return@locked
                    authenticated(api(task)) { it.ack(ack.taskId,ack.resultId,ack.status) }
                    db.withTransaction {
                        dao.updateAck(ack.copy(sentAt=now(),lastError=null))
                        if(task.connectionBlocked)dao.updateTask(task.copy(stage=task.resumeStage(),lastError=null,updatedAt=now()))
                    }
                }
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                if(e is CloudHttpException && e.status==409) {
                    try { refresh(ack.localId) } catch(refresh:Exception) { if(refresh is CancellationException)throw refresh }
                    dao.updateAck(ack.copy(sentAt=now(),lastError="回执版本冲突，请核对云端状态 / 受領通知のバージョンが競合しています。クラウドの状態を確認してください"))
                } else {
                    if(e is CloudBlockedException || e is CloudHttpException && e.status==401)
                        locked(ack.localId) { recordFailure(ack.localId,e) }
                    if(e is CloudHttpException && e.status==404) {
                        try { refresh(ack.localId) } catch(refresh:Exception) { if(refresh is CancellationException)throw refresh }
                    }
                    dao.updateAck(ack.copy(lastError=e.message ?: "回执失败 / 受領通知に失敗しました"))
                    retry=retry || cloudRetryable(e)
                    if(e is CloudHttpException && e.status==401)break
                }
            }
        }
        return retry
    }
}
