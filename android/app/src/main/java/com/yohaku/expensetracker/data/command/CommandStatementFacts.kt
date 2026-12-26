package com.yohaku.expensetracker.data.command

import com.yohaku.expensetracker.data.cloud.statementOrigins
import com.yohaku.expensetracker.data.db.StatementBatchEntity
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.SchemaRange
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.YearMonth

@Serializable data class CommandBatchFact(val id:String,val row:String?,val component:Int?,val originalPeriod:String?,
    val sourceRef:String?,val locations:List<StatementLocation>,val zh:String,val ja:String,val stepIds:List<String>,val rowNumber:Int?=null)
@Serializable data class CommandFactBatch(val batch:String,val account:String,val source:String,val version:String,
    val facts:List<CommandBatchFact>,val actions:Map<String,StatementPeriodImpact>,val impact:StatementPeriodImpact,
    val requirement:ConfirmationRequirement)

internal val rowCommands=setOf("statement.accept","statement.unlink","statement.supplement","statement.confirmActual","statement.openingDebt")
internal fun CommandStep.statementBatch():String?=if(command in rowCommands||command=="statement.componentLink")
    input.getValue("batch").jsonPrimitive.content else evidence?.batch

internal fun CommandStep.validateStatementEvidence() {
    val source=evidence?:return
    require(source.batch.isNotBlank()&&source.row.isNotBlank()&&source.sourceVersion.matches(Regex("[a-f0-9]{64}")))
    require(command=="entry.update" && input["targets"]?.jsonObject?.get("ids")?.jsonArray?.size==1) {
        "每条官方明细证据只能对应一笔明确的账本记录 / 公式明細の各行に帳簿の記録を1件ずつ指定してください"
    }
}

private fun JsonElement.references():Set<String> = when(this) {
    is JsonObject->if(keys==setOf("ref","output"))setOf(getValue("ref").jsonPrimitive.content) else values.flatMap{it.references()}.toSet()
    is JsonArray->flatMap{it.references()}.toSet()
    else->emptySet()
}

/** Walk the original, topologically ordered plan. Propagate an exclusion through references
 * and explicit business dependencies, including dependencies without an output reference. */
internal fun CommandPlan.withoutSteps(excluded:Set<String>):CommandPlan {
    val dropped=excluded.toMutableSet()
    val lastAssociation=mutableMapOf<Pair<String,String>,CommandStep>()
    return copy(steps=steps.filter { step->
        val dependencies=step.input.references()+step.depends_on
        val key=if(step.command in rowCommands)step.input.getValue("batch").jsonPrimitive.content to step.input.getValue("row").jsonPrimitive.content else null
        val prior=key?.let(lastAssociation::get)
        val usesPrior=step.command=="statement.unlink"||step.command=="statement.supplement"&&prior?.command=="statement.unlink"
        if(dependencies.any{it in dropped}||usesPrior&&prior?.id in dropped)dropped.add(step.id)
        if(key!=null&&step.command in setOf("statement.accept","statement.supplement","statement.unlink"))lastAssociation[key]=step
        step.id !in dropped
    })
}

@Serializable private data class OpeningCommand(val batch:String,val row:String,val included:Boolean)
internal class OpeningDebtAdapter:LedgerAdapter() {
    override val capability=ledgerCapability("statement.openingDebt",descriptorSchema(OpeningCommand.serializer().descriptor),
        defaults="Explicit batch, row, included. false releases an existing opening-balance association.",
        prerequisites="Pre-opening credit purchase with openingEligible=true and no existing association. Use componentLink when an opening bill is identified.",
        description="Mark a source purchase as already included in the opening debt without creating an entry or a bill. Phone batch USER_FACT is required.",
        example="""{"batch":"batch-id","row":"row-id","included":true}""").let{it.copy(confirmationTypes=it.confirmationTypes+ConfirmationKind.USER_FACT)}
    override fun validate(input:JsonObject){commandJson.decodeFromJsonElement<OpeningCommand>(input)}
    override suspend fun execute(step:CommandStep,run:CommandRun):StepEffect {
        val v=commandJson.decodeFromJsonElement<OpeningCommand>(step.input)
        val before=run.state()
        val batch=requireNotNull(run.ledger.db.fileWorkflowDao().statement(run.bookId,v.batch))
        run.ledger.applyStatementAction(run.bookId,v.batch,StatementAction.Opening(v.row,v.included))
        return effect(step,run,before,setOf(batch.accountId))
    }
}

@Serializable private data class ComponentCommand(val batch:String,@SchemaRange(minimum=0) val index:Int,
    val bill:String?,val revision:Int?=null,val suppliedAmount:String?=null)
internal class StatementComponentAdapter:LedgerAdapter() {
    override val capability=ledgerCapability("statement.componentLink",descriptorSchema(ComponentCommand.serializer().descriptor),
        defaults="batch/index/bill required. bill=null releases this component. For a link supply the selected bill revision; suppliedAmount is an optional decimal in bill currency for a missing source amount.",
        prerequisites="Select a component and a candidate bill in this batch/account/period from scoped records. A pre-opening purchase may link to its matching opening debt bill. The current bill revision must match.",
        description="Link one original component to an existing bill revision or release its link. Preserve all source evidence; phone batch USER_FACT and two-period preview.",
        example="""{"batch":"batch-id","index":0,"bill":"bill-id","revision":1}""").let{it.copy(confirmationTypes=it.confirmationTypes+ConfirmationKind.USER_FACT)}
    override fun validate(input:JsonObject) {
        val v=commandJson.decodeFromJsonElement<ComponentCommand>(input)
        require(v.index>=0 && if(v.bill==null)v.revision==null&&v.suppliedAmount==null else (v.revision?:0)>0)
    }
    override suspend fun execute(step:CommandStep,run:CommandRun):StepEffect {
        val v=commandJson.decodeFromJsonElement<ComponentCommand>(step.input)
        val batch=requireNotNull(run.ledger.db.fileWorkflowDao().statement(run.bookId,v.batch))
        val file=FileProtocols.statement(batch.originalJson)
        val source=file.componentEvidence()[v.index]
        val before=run.state()
        require(source.needsPeriodLink() || source.kind=="purchase" && (
            v.bill==null && v.index.toString() in batch.componentLinks() ||
            before.ledger.openingPurchaseTargets(before.finance,file,source).any{it.id==v.bill}))
        if(v.bill!=null)require(before.finance.bills.single{it.id==v.bill}.revision==v.revision){"账单版本已变化 / 請求の版が変わりました"}
        else require(v.index.toString() in batch.componentLinks())
        run.ledger.applyStatementAction(run.bookId,v.batch,StatementAction.Component(v.index,v.bill,source.row_id,v.suppliedAmount))
        return effect(step,run,before,setOf(batch.accountId))
    }
}

internal class CommandStatementReview(private val run:CommandRun,private val source:CommandPlanEntity,
    private val initial:FinancialReviewState,private val initialBatches:List<StatementBatchEntity>) {
    private val facts=mutableMapOf<String,MutableList<CommandBatchFact>>()
    private val actions=mutableMapOf<String,MutableMap<String,StatementPeriodImpact>>()
    private val guards=mutableMapOf<String,String>()
    private val targetVersions=mutableMapOf<String,String>()
    fun bindVersions(step:String,rows:List<UndoRowChange>) {
        val versions=rows.distinctBy{it.table to it.key}.mapNotNull{change->
            val version=change.before?.get("revision")?:return@mapNotNull null
            run.semantic(buildJsonObject{put("table",change.table);put("key",change.key);put("revision",version)})
        }.sortedBy{canonical(it).toString()}
        targetVersions[step]=digest(JsonArray(versions))
    }
    private val date=LocalDate.parse(run.context.asOfDate)
    private val files=initialBatches.associate{it.id to FileProtocols.statement(it.originalJson)}
    private fun month(file:StatementFile,rules:List<com.yohaku.expensetracker.data.db.FinancialRuleEntity>)=YearMonth.parse(file.closingMonth(rules)?:file.to.take(7))

    suspend fun add(step:CommandStep,effect:StepEffect,before:FinancialReviewState,after:FinancialReviewState,
        beforeBatches:List<StatementBatchEntity>,afterBatches:List<StatementBatchEntity>,decisions:List<com.yohaku.expensetracker.data.db.StatementDecisionEntity>) {
        val id=requireNotNull(step.statementBatch())
        val file=files.getValue(id)
        val index=step.input["index"]?.jsonPrimitive?.intOrNull.takeIf{step.command=="statement.componentLink"}
        val component=index?.let{file.componentEvidence()[it]}
        val rowId=component?.row_id?:step.evidence?.row?:step.input["row"]?.jsonPrimitive?.contentOrNull
        val projection=before.ledger.reviewStatements(beforeBatches,decisions)
        val owner=projection.single{it.batch.id==id}
        val row=rowId?.let{r->
            require(r !in owner.ignoredRows){"此行已忽略，请在流水核对中恢复此行或移除这一步 / この明細は除外済みです。明細照合で元に戻すか、この手順を外してください"}
            owner.rows.single{it.row_id==r}
        }
        val candidates=owner.result.differences.find{it.rowId==rowId}?.candidatePostingIds.orEmpty()
        val exact=owner.result.exact.find{it.rowId==rowId}?.postingId
        val manual=owner.decisions.find{it.saved.rowId==rowId}
        step.evidence?.let{ref->
            require(owner.batch.fingerprint==ref.sourceVersion){"官方明细已变化 / 公式明細が変わりました"}
            val entry=run.resolve(step.input.getValue("targets").jsonObject.getValue("ids").jsonArray.single())
            val posting=before.ledger.statementPosting(entry,file.account_id,requireNotNull(row),null)
            projection.requireAvailablePosting(id,ref.row,posting.id)
            require((exact?:manual?.takeIf{it.active}?.saved?.postingId)?.let{it==posting.id}?:true)
        }
        val locations=component?.locations.orEmpty().ifEmpty{row?.locations.orEmpty()}
        val amount=component?.amount?:row?.settlement
        val target=step.input["entry"]?.let{run.resolve(it)}?:manual?.current?.eventId?:step.evidence?.let{
            run.resolve(step.input.getValue("targets").jsonObject.getValue("ids").jsonArray.single())
        }
        val targetEvent=target?.let{before.ledger.visibleById[it]}
        val bill=step.input["bill"]?.jsonPrimitive?.contentOrNull?.let{id->before.finance.bills.find{it.id==id}}
        val targetLabel=targetEvent?.let{listOf(it.date,it.merchant.ifBlank{it.note}).filter(String::isNotBlank).joinToString(" ")}
            ?:bill?.let{before.finance.plans.single{p->p.id==it.planId}.name+" #"+it.number+" · v"+it.revision}
        val label=if(step.command=="statement.confirmActual"||step.command=="statement.supplement")"" else
            listOfNotNull(row?.date,row?.summary,amount?.let{"${it.amount} ${it.currency}"}).joinToString(" · ")
        val name=commandBusinessName(step.command)
        val patch=step.input["set"] as? JsonObject
        val billingMonth=patch?.get("cardBillingMonth")
        val method=patch?.get("cardPaymentChoice")?.jsonPrimitive?.contentOrNull
        val terms=patch?.get("cardPaymentPeriods")?.jsonPrimitive?.contentOrNull
        val change=when {
            billingMonth!=null->billingMonth.jsonPrimitive.contentOrNull?.let{"归属账期 → $it" to "請求締め月 → $it"}
                ?:("恢复按规则归期" to "条件から締め月を再計算")
            method!=null->{
                val choice=when(method){
                    "SINGLE"->"一次付" to "一括払い";"INSTALLMENT"->"分期" to "分割払い";"REVOLVING"->"循环还款" to "リボ払い"
                    "BONUS"->"奖金付" to "ボーナス払い";"DEFERRED"->"延期付款" to "支払繰延";else->method to method
                }
                (choice.first+terms?.let{" · ${it}期"}.orEmpty()) to (choice.second+terms?.let{" · ${it}回"}.orEmpty())
            }
            index!=null->if(bill==null)"解除金额构成 ${index+1} 的关联" to "内訳 ${index+1} の関連を解除"
                else "关联金额构成 ${index+1}" to "内訳 ${index+1} を関連付け"
            else->null
        }
        val requirements=effect.requirements.filter{it.kind==ConfirmationKind.USER_FACT}
        val descriptions=if(requirements.isEmpty())listOf(name) else requirements.map{it.zh to it.ja}
        val group=facts.getOrPut(id){mutableListOf()}
        descriptions.forEach{(zh,ja)->
            val identity=digest(buildJsonObject{
                put("row",rowId);put("component",index);if(step.command in setOf("statement.confirmActual","statement.supplement")) {
                    put("fact","settlement");put("postedDate",step.input.getValue("postedDate"));put("money",encoded(row?.settlement))
                }else {
                    put("command",step.command);put("target",target?.let{run.semantic(JsonPrimitive(it))}?:JsonNull)
                    put("input",if(step.command=="statement.accept")JsonObject(step.input-"note")else step.input);put("fact",zh)
                }
            })
            val fact=CommandBatchFact(identity,rowId,index,component?.let{file.componentMonth(it,before.ledger.cardRules)}?:row?.let{file.rowPeriod(it,before.ledger.cardRules)}?:file.closingMonth(before.ledger.cardRules),
                component?.source_ref?:row?.source_ref,locations,listOfNotNull(label,zh,targetLabel,change?.first).filter{it.isNotBlank()}.joinToString(" · "),
                listOfNotNull(label,ja,targetLabel,change?.second).filter{it.isNotBlank()}.joinToString(" · "),listOf(step.id),row?.let{file.rows.indexOf(it)+1})
            group+=fact
        }
        actions.getOrPut(id){linkedMapOf()}[step.id]=periodImpact(before,after,file.account_id,month(file,before.ledger.cardRules),date,beforeBatches,afterBatches)
        guards[step.id]=digest(run.semantic(buildJsonObject{
            put("targetRevision",targetEvent?.revision);put("batch",owner.batch.fingerprint);put("links",encoded(owner.batch.links()))
            put("candidates",encoded(candidates));put("exact",exact);put("manual",manual?.saved?.postingId);put("active",manual?.active)
        }))
    }

    suspend fun finish(steps:List<CommandStep>,effects:List<StepEffect>,final:FinancialReviewState,finalBatches:List<StatementBatchEntity>):List<CommandFactBatch> {
        val dependencies=digest(buildJsonObject{
            put("request",source.sourceKey);put("resultVersion",source.resultVersion);put("selectionRevision",source.selectionRevision);put("plan",source.planId);put("selection",encoded(steps))
            put("guards",encoded(guards));put("targetVersions",encoded(targetVersions));put("context",encoded(run.context))
            put("effects",encoded(effects.map{step->step.objects}))
        })
        return facts.map{(batch,items)->
            val file=files.getValue(batch)
            val version=initialBatches.single{it.id==batch}.fingerprint
            val origins=run.ledger.db.cloudDao().statementOrigins(run.bookId,batch).first().flatMap{it.statementOrigins(batch)}
            val retained=items.groupBy{it.id}.values.map{duplicates->duplicates.first().copy(stepIds=duplicates.flatMap{it.stepIds}.distinct())}
            val impact=periodImpact(initial,final,file.account_id,month(file,initial.ledger.cardRules),date,initialBatches,finalBatches)
            val requirement=requirement("batch/$batch",ConfirmationKind.USER_FACT,buildJsonObject{
                put("dependencies",dependencies);put("account",file.account_id);put("version",version);put("facts",encoded(retained))
                val plans=initial.finance.plans.filter{it.accountId==file.account_id&&it.active}.associateBy{it.id}
                put("planRevisions",encoded(plans.mapValues{it.value.revision}))
                put("billRevisions",encoded(initial.finance.bills.filter{it.planId in plans&&it.active}.associate{it.id to it.revision}))
                put("ruleVersions",encoded(initial.finance.storedRules.filter{it.accountId==file.account_id}.associate{it.id to it.version}))
                put("actions",encoded(actions.getValue(batch)));put("impact",encoded(impact))
                put("origins",JsonArray(origins.sortedBy{it.receipt.importKey}.map{origin->buildJsonObject{
                    put("receipt",origin.receipt.importKey);put("version",origin.receipt.resultVersion)
                    put("files",encoded(origin.sources.map{it.file}))
                }}))
            },"我已核对本批 ${retained.size} 条事实","このバッチの ${retained.size} 件を確認しました")
            CommandFactBatch(batch,file.account_id,file.source,version,retained,actions.getValue(batch),impact,requirement)
        }
    }
}
