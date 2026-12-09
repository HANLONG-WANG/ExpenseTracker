package com.yohaku.expensetracker.data.command

import com.yohaku.expensetracker.data.cloud.cloudJson
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.SchemaFormat
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.LocalDate

@Serializable private data class RecordsGrant(val format:String,val version:Int,val book_id:String,val scope:RecordScope)
@Serializable private data class NoActivityInput(val account:String,@SchemaFormat("date") val from:String,@SchemaFormat("date") val to:String)

@OptIn(ExperimentalSerializationApi::class)
internal suspend fun CommandRun.readUploadedRecordsScope():RecordScope {
    val missing="需要本次任务已上传的范围记录 / この依頼で送信した範囲指定の記録が必要です"
    val dao=ledger.db.cloudDao()
    val task=requireNotNull(dao.task(localId)){missing}
    val plan=requireNotNull(ledger.db.commandDao().plan(planId))
    require(task.purpose=="command" && task.bookId==bookId && task.taskId==plan.taskId && task.origin==plan.origin){missing}
    val name="yohaku-records-v1.json"
    val upload=requireNotNull(dao.transfers(localId).singleOrNull{it.name==name && !it.supplement && !it.fileId.isNullOrBlank() && it.uploadedAt!=null}){missing}
    val root=requireNotNull(sourceRoot){missing}.canonicalFile
    val directory=File(root,localId)
    val file=File(directory,name)
    require(directory.parentFile==root && file.canonicalFile==file && File(upload.path).canonicalFile==file &&
        file.isFile && file.length()==upload.size){missing}
    val digest=MessageDigest.getInstance("SHA-256")
    val grant=DigestInputStream(file.inputStream().buffered(),digest).use{cloudJson.decodeFromStream<RecordsGrant>(it)}
    require(digest.digest().joinToString(""){"%02x".format(it)}==upload.sha256 &&
        grant.format=="yohaku.records" && grant.version==1 && grant.book_id==bookId){missing}
    require(recordScopeSelector(grant.scope)!=null){missing}
    return grant.scope
}

internal class NoActivityAdapter:LedgerAdapter() {
    override val capability=ledgerCapability("statement.confirmNoActivity",descriptorSchema(NoActivityInput.serializer().descriptor),
        defaults="account, from and to required. Literal existing account ID and inclusive ISO dates.",
        prerequisites="Uploaded records must authorize the account and the complete new and replaced intervals. Bank or credit account, from opening through the review date. No source rows, components, issues or ledger postings.",
        description="Ask the user to confirm zero transactions for this interval on the phone. A declaration with the same start date is replaced. Withdraw just this declaration in reconciliation history, or undo the whole command in command history. MANUAL declarations are made on the phone.",
        example="""{"account":"bank-id","from":"2026-11-01","to":"2026-11-15"}""").let{it.copy(confirmationTypes=it.confirmationTypes+ConfirmationKind.USER_FACT)}

    override fun validate(input:JsonObject) {
        val v=commandJson.decodeFromJsonElement<NoActivityInput>(input)
        require(v.account.isNotBlank() && LocalDate.parse(v.from)<=LocalDate.parse(v.to))
    }

    override suspend fun execute(step:CommandStep,run:CommandRun):StepEffect {
        val v=commandJson.decodeFromJsonElement<NoActivityInput>(step.input)
        val scope=run.recordsScope()
        val outside="区间超出本次记录授权 / 指定期間がこの依頼の記録範囲外です"
        require((scope.mode!="account" || scope.account==v.account) &&
            (scope.from==null || scope.from<=v.from) && (scope.through==null || v.to<=scope.through)){outside}
        val account=run.state().ledger.accounts.singleOrNull{it.id==v.account}
        require(account!=null && !run.isGenerated(v.account) && account.type in setOf("BANK","CREDIT") &&
            v.from>=account.openingDate && v.to<=run.context.asOfDate){"请核对账户类型、开户日及截至日 / 口座種別・開設日・基準日を確認してください"}
        val facts=run.ledger.evaluateStatementDeclaration(run.bookId,v.account,v.from,v.to)
        val old=facts.previous
        require(old==null || scope.through==null || old.to<=scope.through){outside}
        val saved=run.ledger.confirmNoActivity(run.bookId,v.account,v.from,v.to,facts)
        require(saved is StatementDeclarationResult.Saved){"区间内有分录、原件明细或疑点，请在手机核对 / 期間内の計上・原本明細・不明点を端末で照合してください"}
        val condition=buildJsonObject {
            put("interval",step.input);put("accountName",account.name);put("type",account.type);put("openingDate",account.openingDate)
            put("sources",encoded(facts.sourceTimes))
            put("previousTo",old?.to)
            put("previousVersion",old?.let{run.declarationVersions[Triple(it.accountId,it.from,it.confirmedAt)]?.let(::JsonPrimitive) ?: JsonPrimitive(it.confirmedAt)} ?: JsonNull)
        }
        run.declarationVersions[Triple(v.account,v.from,saved.declaration.confirmedAt)]=step.id
        val interval="${v.from} — ${v.to}"
        val fact=requirement(step.id,ConfirmationKind.USER_FACT,condition,
            "我已核对${account.name}在 $interval 无交易。"+(old?.let{"将替换 ${it.from} — ${it.to} 的声明。"}.orEmpty()),
            "${account.name} の $interval に取引がないことを確認しました。"+(old?.let{"${it.from} — ${it.to} の確認を置き換えます。"}.orEmpty()))
        return StepEffect(step.id,step.command,listOf(v.account),emptyList(),listOf(fact))
    }
}
