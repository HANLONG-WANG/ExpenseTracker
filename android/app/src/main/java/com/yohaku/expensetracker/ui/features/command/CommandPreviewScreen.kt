package com.yohaku.expensetracker.ui.features.command

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.cloud.statementOrigins
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.EventEntity
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

/** Repayments, borrowings and instalment changes: the step only records them, nobody tells the bank. */
private val bankCommands=listOf("financialRepayment.","financialBorrowing.","financialArrangement.","financialBatchRevolving.","financialPool.")

@Composable internal fun CommandPreviewScreen(s:BookSnapshot,vm:AppViewModel,onRecord:(EventEntity)->Unit) {
    val commands=vm.commands
    val planId by vm.commandPlanId.collectAsStateWithLifecycle()
    val observedRow by remember(planId){commands.observePlan(planId.orEmpty())}.collectAsStateWithLifecycle(null)
    val row=observedRow
    val monthly by remember(planId){vm.repository.db.monthlyDao().forPlan(planId.orEmpty())}.collectAsStateWithLifecycle(null)
    val plan=remember(row?.planJson){row?.let{runCatching{readCommandDocument<CommandPlan>(it.planJson)}.getOrNull()}}
    val undo=row?.undoOf!=null
    val answer=!undo&&plan?.steps?.isEmpty()==true
    val original by remember(row?.undoOf){commands.observePlan(row?.undoOf.orEmpty())}.collectAsStateWithLifecycle(null)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val model=remember(row?.confirmationJson){row?.let{commands.confirmation(it)}}
    var checks by remember(model){mutableStateOf<Set<String>>(emptySet())}
    var details by remember(model){mutableStateOf<CommandDetails?>(null)}
    var rejecting by rememberSaveable(planId){mutableStateOf(false)}
    LaunchedEffect(row?.sourceKey) {row?.planId?.let{id->vm.execute{val p=commands.plan(id);if(p.status=="PENDING"&&p.confirmationJson==null&&(p.undoOf!=null||readCommandDocument<CommandPlan>(p.planJson).steps.isNotEmpty())&&vm.repository.db.monthlyDao().submission(p.localId)==null)commands.preview(id)}}}

    val open=row?.status in listOf("PENDING","FAILED")
    val suggested=monthly!=null&&model==null
    val saveCopy=rememberResultCopy(row,vm)
    fun repreview(){checks=emptySet();row?.let{vm.execute{commands.preview(it.planId)}}}
    val review=monthly?.month
    val title=when {
        row==null->pageName("command-preview")
        review!=null->word("${reviewMonthName(review)}评语","${reviewMonthName(review)}の振り返り")
        answer->word("回答","回答")
        row.status=="EXECUTED"&&undo||row.status=="UNDONE"->word("已撤销","取消済み")
        undo&&open->word("撤销这份方案","このプランを取り消す")
        row.status in listOf("EXECUTED","REJECTED")->commandStatus(row.status)
        else->pageName("command-preview")
    }
    val actions=buildList {
        if(open&&!suggested)add(YMenuItem(word("重新试算","再試算"),"command-repreview",enabled=!busy){repreview()})
        if(!undo)add(YMenuItem(word("另存原始方案文件","元のプランファイルを保存"),"command-export-original",enabled=!busy){saveCopy()})
        if(open&&suggested&&!answer)add(YMenuItem(word("不采用建议","提案を採用しない"),"command-reject",danger=true,enabled=!busy){rejecting=true})
    }
    YPageHeader(title,action=if(row==null||answer||actions.isEmpty())null else {{
        YMenuButton(word("更多","その他"),actions,Modifier.testTag("command-menu"))
    }})
    if(row==null){YProgress();return}
    if(row.status in listOf("EXECUTED","UNDONE")) {
        YText(commandTime(row.undoneAt?:row.executedAt?:row.createdAt),12,color=LocalYohaku.current.muted,number=true)
        CommandFollowups(row.planId,vm,focusOnAppear=true)
    }
    if(review!=null)MonthlyReviewNote(plan,monthly!!)
    else if(undo)YText(undoTitle(original),17)
    else plan?.let{Column(Modifier.testTag(if(answer)"command-answer"else"command-message"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        if(answer){
            if(it.message.isNotBlank())YText(it.message,15,lineHeightMultiplier=1.7f)
        }else {
            val message=it.message.trim()
            val stop=message.indexOfFirst{c->c in "。！？!?\n"}
            val first=if(stop<0)message else message.take(stop+1).trimEnd()
            var expanded by rememberSaveable(planId){mutableStateOf(false)}
            var clipped by remember(message){mutableStateOf(false)}
            if(message.isNotEmpty())YText(if(expanded)message else first,15,lineHeightMultiplier=1.7f,
                maxLines=if(expanded)Int.MAX_VALUE else 2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                onTextLayout={layout->if(!expanded)clipped=layout.hasVisualOverflow})
            if(clipped || message!=first)YLink(if(expanded)word("收起","閉じる")else word("查看全文","全文を読む"),{expanded=!expanded},Modifier.testTag("command-message-toggle"))
        }
        it.questions.forEach{q->YText("• $q",13)}
    }}
    if(answer)return
    row.error?.let{YText(localizedCommand(it),13,Modifier.testTag("command-preview-error"),color=LocalYohaku.current.warm)}
    if(suggested&&!plan?.steps.isNullOrEmpty())MonthlySuggestions(row,plan!!,busy){vm.execute{commands.preview(row.planId)}}
    if(model==null&&row.status=="PENDING"&&!suggested&&row.error==null)PreviewLoading()

    val blocked=model?.steps?.singleOrNull()?.takeIf{row.status=="FAILED"&&it.missing==listOf("statement.blocked")}
    if(blocked!=null)plan?.steps?.find{it.id==blocked.stepId}?.let{step->
        BlockedStep(step,plan.withoutSteps(model.excludedSteps.toSet()+step.id).steps.size,busy,
            onSource={batch,line->vm.openCommandStatement(row.bookId,CommandStatementSource(batch,line,step.input["index"]?.jsonPrimitive?.intOrNull))},
            onExclude={checks=emptySet();vm.execute{commands.excludeBlockedStep(row.planId,step.id,row.selectionRevision)}})
    }
    val required=model?.requirements.orEmpty().filter{it.kind!=ConfirmationKind.INFORMATION}
    val anchors=remember(model){required.associate{it.key to BringIntoViewRequester()}}
    val attention=remember(model){BringIntoViewRequester()}
    if(model!=null&&blocked==null) {
        val pending=row.status=="PENDING"
        val toggles=CheckState(required,checks,pending&&!busy,if(pending)null else remember(row.checksJson){commandJson.decodeFromString<List<String>>(row.checksJson).toSet()},anchors){key,on->checks=if(on)checks+key else checks-key}
        if(model.conflicts.isNotEmpty())UndoConflicts(model,s,onRecord)
        if(model.removals.isNotEmpty()&&model.conflicts.isEmpty())UndoRemovals(model.removals)
        NetChanges(row,model,s){details=CommandDetails(model.net)}
        Attention(row,model,s,toggles,Modifier.bringIntoViewRequester(attention))
        CommandSteps(model,s){step,batch->details=CommandDetails(step.objects,batch?.actions?.get(step.stepId))}
        val facts=required.filter{it.kind==ConfirmationKind.USER_FACT&&model.batches.none{batch->batch.requirement==it}}
        if(facts.isNotEmpty()&&pending)CommandSection(word("请你确认","確認してください"),"command-facts"){facts.forEach{toggles.Row(it,model)}}
        model.batches.forEach{batch->
            val origins by remember(row.bookId,batch.batch){vm.repository.db.cloudDao().statementOrigins(row.bookId,batch.batch)}.collectAsStateWithLifecycle(emptyList())
            var page by remember{mutableStateOf<OriginalPage?>(null)}
            Box(Modifier.bringIntoViewRequester(anchors.getValue(batch.requirement.key))) {
                CommandBatchReviewPanel(batch,s.accounts.find{it.id==batch.account}?.name?:batch.account,pending,busy,
                    batch.requirement.key in checks,{value->checks=if(value)checks+batch.requirement.key else checks-batch.requirement.key},
                    onExclude={fact->checks=emptySet();vm.execute{commands.excludeFact(row.planId,batch.requirement.key,fact.id)}},
                    onSource={fact->vm.openCommandStatement(row.bookId,CommandStatementSource(batch.batch,fact.row,fact.component))},
                    onDetails={fact->details=CommandDetails(model.steps.filter{it.stepId in fact.stepIds}.flatMap{it.objects})},
                    locations={fact->StatementLocationLinks(fact.locations,origins.flatMap{it.statementOrigins(batch.batch)}){page=it}})
            }
            page?.let{StatementSourceSheet(it,vm){page=null}}
        }
        if(!pending&&required.isNotEmpty())SavedChecks(required,model,toggles)
    }
    if(model!=null&&model.excludedSteps.isNotEmpty())ExcludedSteps(row,plan,model,vm,if(open&&!busy){{checks=emptySet();vm.execute{commands.restoreFactSelection(row.planId)}}}else null)
    if(row.status=="EXECUTED"&&!undo)CommandUndoEntry(row,vm)

    if(open&&!suggested&&(model!=null||row.status=="FAILED"||row.error!=null)) {
        val coroutine=rememberCoroutineScope()
        val left=required.filterNot{it.key in checks}
        val steps=model?.steps?.size?:0
        val reject={if(!busy){if(undo)vm.execute(onSuccess={vm.openCommandPlan(row.undoOf!!)}){commands.reject(row.planId)}else rejecting=true}}
        val run={vm.execute{
            try{val result=commands.confirm(row.planId,checks,model);if(result.status=="EXECUTED")vm.haptic(if(undo)Haptic.Restored else Haptic.Done)}
            catch(e:CommandRepreviewRequired){checks=emptySet();vm.haptic(Haptic.Warning)}
        }}
        PageDock("command-dock") {
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                if(model!=null&&blocked==null&&model.executable&&steps>0)UndoPromise(model,undo)
                YActionRow {
                    YButton(if(undo)word("不撤销","取り消さない")else word("拒绝","拒否"),reject,Modifier.testTag("command-reject"),enabled=!busy)
                    val main=Modifier.then(FillActionLine).testTag("command-confirm")
                    when {
                        model==null||blocked!=null||row.status=="FAILED"||model.conflicts.isNotEmpty()->YButton(word("重新试算","再試算"),{repreview()},Modifier.testTag("command-retry"),primary=true,enabled=!busy)
                        steps==0->YButton(word("恢复全部步骤","すべての手順を戻す"),{checks=emptySet();vm.execute{commands.restoreFactSelection(row.planId)}},Modifier.testTag("command-restore-steps"),primary=true,enabled=!busy)
                        !model.executable->ReviewJump(word("缺少资料，无法执行","情報不足のため実行できません"),{coroutine.launch{attention.bringIntoView()}},main,enabled=!busy)
                        left.isNotEmpty()->ReviewJump(word("还需确认 ${left.size} 项","あと ${left.size} 件の確認が必要"),{coroutine.launch{anchors.getValue(left.first().key).bringIntoView()}},main,enabled=!busy)
                        undo->YButton(word("撤销整份方案","プラン全体を取り消す"),run,main,primary=true,danger=true,enabled=!busy)
                        else->YButton(word("执行 $steps 步","$steps 件を実行"),run,main,primary=true,enabled=!busy)
                    }
                }
            }
        }
    }
    if(rejecting)YSheet(word("不采用这份方案？","このプランを採用しませんか？"),{if(!busy)rejecting=false},danger=true) {
        YText(word("之后不能再执行，内容仍可在历史查看。","以後は実行できません。内容は履歴で確認できます。"),13,Modifier.testTag("command-reject-consequence"))
        YButton(word("拒绝方案","プランを拒否"),{vm.execute(onSuccess={rejecting=false}){commands.reject(row.planId);vm.haptic(Haptic.Removed)}},
            Modifier.fillMaxWidth().testTag("command-reject-confirm"),primary=true,danger=true,enabled=!busy)
    }
    details?.let{open->CommandEffectsSheet(open.effects,s,model!!,open.impact){details=null}}
}

private class CommandDetails(val effects:List<ObjectEffect>,val impact:StatementPeriodImpact?=null)

/** The facts and risks the user has to accept one by one; [saved] is what was accepted when the plan ran. */
private class CheckState(val required:List<ConfirmationRequirement>,val checks:Set<String>,val enabled:Boolean,val saved:Set<String>?,val anchors:Map<String,BringIntoViewRequester>,val onCheck:(String,Boolean)->Unit) {
    @Composable fun Row(requirement:ConfirmationRequirement,model:ConfirmationModel,numbered:Boolean=false) {
        val number=model.steps.indexOfFirst{it.stepId==requirement.stepId}+1
        val text=(if(numbered)word("步骤 $number · ","ステップ ${number}・")else "")+commandRequirementText(requirement,model)
        val index=required.filter{r->model.batches.none{it.requirement==r}}.indexOf(requirement)
        if(saved!=null)YText(text,13,color=LocalYohaku.current.warm)
        else YToggle(text,requirement.key in checks,{onCheck(requirement.key,it)},Modifier.bringIntoViewRequester(anchors.getValue(requirement.key)).testTag("command-check-$index"),enabled=enabled)
    }
}

/** A jump to the outstanding check, visually distinct from both rejecting and executing a plan. */
@Composable private fun ReviewJump(label:String,onClick:()->Unit,modifier:Modifier,enabled:Boolean) {
    val t=LocalYohaku.current
    val surface=when(t.id){
        "magazine"->Modifier.drawBehind{drawLine(t.accent,Offset(0f,size.height),Offset(size.width,size.height),2.dp.toPx())}
        "journal"->Modifier.background(t.accent.copy(alpha=.12f)).drawBehind{drawLine(t.accent,Offset.Zero,Offset(0f,size.height),3.dp.toPx())}
        else->Modifier.background(t.soft,RoundedCornerShape(16.dp))
    }
    val color=if(enabled)t.accent else t.muted
    Row(modifier.then(surface).clickable(enabled=enabled,role=Role.Button,onClick=onClick).heightIn(min=46.dp).padding(horizontal=10.dp,vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(7.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically){
        YIcon("locate",Modifier.size(18.dp),color)
        YText(label,if(t.id=="journal")14 else 13,color=color,bold=true,lineHeightMultiplier=1.35f)
    }
}

@Composable private fun PreviewLoading() {
    Column(Modifier.fillMaxWidth().testTag("command-loading").padding(vertical=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        YText(word("正在用你的账本试算…","あなたの帳簿で試算しています…"),14)
        YProgress()
    }
}

@Composable private fun UndoPromise(model:ConfirmationModel,undo:Boolean) {
    val possible=!undo&&model.steps.all{it.undo.available}
    YText(when {
        undo->word("撤销后不能再次撤销","取り消した後、元には戻せません")
        possible->word("执行后可整份撤销；之后再改动相关记录就不能撤销了","実行後はまとめて取り消せます。関連する記録を後で変更すると取り消せません")
        else->word("执行后不能撤销","実行後は取り消せません")
    },12,Modifier.testTag("command-undo-note"),color=if(possible)LocalYohaku.current.muted else LocalYohaku.current.warm,lineHeightMultiplier=1.5f)
}

@Composable private fun NetChanges(row:CommandPlanEntity,model:ConfirmationModel,s:BookSnapshot,onDetails:()->Unit) {
    val context=model.context
    val changed=model.net.filter{it.before!=it.after}
    val done=row.status in listOf("EXECUTED","UNDONE")
    CommandSection(if(model.conflicts.isNotEmpty())word("原本会恢复的内容","復元する予定だった内容")else if(done)word("改变了什么","変わった内容")else if(model.executable)word("会改变什么","変わる内容")else word("目前能算出的变化","今わかっている変化"),"command-net",
        info=word("余额按已确认的入账计算；欠款与额度用账户币种，预算用账本币种。之后的付款与资金走势是预测，截至 ${context.throughDate}。不知道的金额写“未知”，不当作 0。\n试算日期 ${context.asOfDate}（${context.zoneId}）",
            "残高は確定した計上額で計算します。残債と利用枠は口座の通貨、予算は帳簿の通貨です。今後の支払と資金の推移は予測で、${context.throughDate} まで計算します。わからない金額は「不明」とし、0 として扱いません。\n試算日 ${context.asOfDate}（${context.zoneId}）")) {
        val counts=listOfNotNull(changed.count{it.type=="entry"}.takeIf{it>0}?.let{word("$it 笔记录","記録 $it 件")},
            changed.count{it.type=="account"}.takeIf{it>0}?.let{word("$it 个账户","口座 $it 件")},
            changed.count{it.type=="bill"}.takeIf{it>0}?.let{word("$it 期付款","支払 $it 回")})
        if(counts.isNotEmpty())YText(counts.joinToString(" · "),17,number=true,lineHeightMultiplier=1.4f)
        val shown=changed.filter{it.type in setOf("balance","budget","creditLimit","bill","activityBalance","budgetSetting")&&commandSummaryChanged(it)}
        shown.take(6).forEach{EffectSummary(it,s,model)}
        if(changed.isEmpty())YText(word("账本里的数字不变","帳簿の数値は変わりません"),13)
        CommandEstimates(model.net,s,model)
        val rest=changed.size-minOf(shown.size,6)
        if(model.net.isNotEmpty())YLink(if(rest>0&&shown.isNotEmpty())word("另有 $rest 项","ほか $rest 件")else word("逐项核对","項目ごとに確認"),onDetails,Modifier.testTag("command-net-details"),arrow=true)
    }
}

/** Each notice appears once. A risk that needs the user's word carries its own switch. */
@Composable private fun Attention(row:CommandPlanEntity,model:ConfirmationModel,s:BookSnapshot,toggles:CheckState,modifier:Modifier) {
    val undo=row.undoOf!=null
    val pending=row.status=="PENDING"
    val risks=remember(model){commandRisks(model.net)}
    val accepted=toggles.required.filter{it.kind==ConfirmationKind.RISK}
    val blockers=model.steps.flatMap{step->step.risks.filter{it.detail!=null&&it.detail in step.missing}}.distinct()
    fun plain(risk:CommandRisk)=risk.copy(requiresConfirmation=false)
    // The switch already states the balance, so the bare notice for the same risk is left out.
    val stated=model.steps.flatMap{step->step.risks.filter{risk->accepted.any{it.stepId==step.stepId&&it.conditionDigest==digest(encoded(risk))}}}.map(::plain).toSet()
    val notices=(risks.filterNot{plain(it) in stated}+blockers).distinctBy(::plain)
    val unknown=(model.unknown+model.steps.flatMap{it.missing}).distinct().filterNot{field->notices.any{it.detail==field}}
    val permanent=if(undo||!pending)emptyList()else model.steps.withIndex().filterNot{it.value.undo.available}
    val bank=model.steps.any{step->bankCommands.any{step.command.startsWith(it)}}
    if(notices.isEmpty()&&accepted.isEmpty()&&unknown.isEmpty()&&permanent.isEmpty()&&!bank)return
    CommandSection(word("要注意什么","注意すること"),"command-risks",modifier,warning=true) {
        accepted.forEach{toggles.Row(it,model,numbered=accepted.size>1)}
        CommandRiskNotices(notices,s,model)
        unknown.forEach{FinancialIssueRow(it,commandIssue(it),13)}
        if(permanent.isNotEmpty())Column(Modifier.testTag("command-permanent"),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            YText(word("这些步骤执行后不能撤销","実行後に取り消せない手順"),13,bold=true)
            permanent.forEach{(index,step)->YText(commandStepName(index+1,step.command)+"\n"+(if(LocalLanguage.current=="ja")step.undo.ja else step.undo.zh),12)}
        }
        if(bank)YText(word("只更新本机账本，不会替你向银行或金融平台办理","端末の帳簿だけを更新します。銀行・返済先での手続きは行いません"),13,Modifier.testTag("command-boundary"))
    }
}

@Composable private fun CommandSteps(model:ConfirmationModel,s:BookSnapshot,onDetails:(StepEffect,CommandFactBatch?)->Unit) {
    val finalRisks=remember(model){commandRisks(model.net).map{it.copy(requiresConfirmation=false)}.toSet()}
    val unnamed=word("关联对象","関連する対象")
    CommandSection(word("步骤 ${model.steps.size}","手順 ${model.steps.size}"),"command-steps") {
        Column(verticalArrangement=Arrangement.spacedBy(if(LocalYohaku.current.id=="objects")8.dp else 0.dp)) {
            model.steps.forEachIndexed{index,step->key(step.stepId) {
                var open by rememberSaveable(step.stepId){mutableStateOf(false)}
                val targets=step.targets.distinct()
                val note=if(targets.size==1)resolveName(targets.single(),s,model).takeIf{it!=unnamed}.orEmpty()else if(targets.isNotEmpty())word("${targets.size} 项","${targets.size} 件")else ""
                val passing=step.risks.filterNot{it.copy(requiresConfirmation=false) in finalRisks||it.requiresConfirmation||it.detail in step.missing}
                CommandStepCard(index+1,commandName(step.command),note,"command-step-${step.stepId}",open,{open=!open},step.command=="entry.prepareDraft",step.risks.size+step.missing.count{field->step.risks.none{it.detail==field}}) {
                    val batch=model.batches.firstOrNull{step.stepId in it.actions}
                    CommandExecutionMode(step)
                    StepSummary(step,s,model){onDetails(step,batch)}
                    if(passing.isNotEmpty()) {
                        YText(word("只在执行到这一步时出现","この手順の時点だけの状態"),12,color=LocalYohaku.current.muted)
                        CommandRiskNotices(passing,s,model)
                    }
                    CommandFinancialComparison(step,s,model)
                    if(step.objects.isNotEmpty())YLink(word("详情","詳細"),{onDetails(step,batch)},Modifier.testTag("command-details-${step.stepId}"),arrow=true)
                }
            }}
        }
    }
}

@Composable private fun SavedChecks(required:List<ConfirmationRequirement>,model:ConfirmationModel,toggles:CheckState) {
    var open by rememberSaveable{mutableStateOf(false)}
    YDisclosure(word("执行时的确认","実行時の確認"),open,{open=!open},summary=word("${required.size} 项","${required.size} 件"),toggleTag="command-saved-checks") {
        required.forEach{requirement->YText((if(requirement.key in toggles.saved.orEmpty())"✓ "else"— ")+commandRequirementText(requirement,model),13)}
    }
}

/** Statement data moved under this step, so it cannot run; the rest of the plan still can. */
@Composable private fun BlockedStep(step:CommandStep,rest:Int,busy:Boolean,onSource:(String,String?)->Unit,onExclude:()->Unit) {
    CommandSection(word("这一步现在做不了","この手順は今は実行できません"),"command-blocked",warning=true) {
        YText(commandName(step.command),15)
        val line=step.evidence?.row?:step.input["row"]?.jsonPrimitive?.contentOrNull
        step.statementBatch()?.let{batch->YLink(word("查看明细","明細を見る"),{onSource(batch,line)},Modifier.testTag("command-blocked-source"),arrow=true)}
        YButton(if(rest>0)word("去掉这一步，继续其余 $rest 步","この手順を外して残り $rest 件を続ける")else word("去掉这一步","この手順を外す"),onExclude,Modifier.fillMaxWidth().testTag("command-exclude-blocked"),enabled=!busy)
        YText(word("依赖它的步骤也会一起去掉","この手順に依存する手順もまとめて外します"),12,color=LocalYohaku.current.muted)
    }
}

@Composable private fun ExcludedSteps(row:CommandPlanEntity,plan:CommandPlan?,model:ConfirmationModel,vm:AppViewModel,onRestore:(()->Unit)?) {
    CommandSection(word("已去掉的步骤 ${model.excludedSteps.size}","外した手順 ${model.excludedSteps.size}"),"command-excluded") {
        val batches by remember(row.bookId){vm.repository.db.fileWorkflowDao().statements(row.bookId)}.collectAsStateWithLifecycle(emptyList())
        val originals=remember(batches,model.excludedSteps){batches.filter{b->plan?.steps.orEmpty().any{it.id in model.excludedSteps&&it.statementBatch()==b.id}}
            .associate{it.id to com.yohaku.expensetracker.data.files.FileProtocols.statement(it.originalJson)}}
        plan?.steps?.filter{it.id in model.excludedSteps}?.forEach{step->
            val file=originals[step.statementBatch()]
            val sourceRow=step.evidence?.row?:step.input["row"]?.jsonPrimitive?.contentOrNull
            val original=file?.rows?.find{it.row_id==sourceRow}
            val label=original?.let{listOf(it.date,it.summary,receiptCurrencyText(it.settlement.amount,it.settlement.currency)).joinToString(" · ")}
                ?:file?.source?:word("依赖它的步骤","依存する手順")
            ExcludedCommandStep(commandName(step.command)+" · "+label)
        }
        onRestore?.let{YLink(word("恢复全部步骤","すべての手順を戻す"),it,Modifier.testTag("command-restore-all"))}
    }
}

/** What stands in the way of undoing: the value the plan left, the value there now, and where to look. */
@Composable private fun UndoConflicts(model:ConfirmationModel,s:BookSnapshot,onRecord:(EventEntity)->Unit) {
    CommandSection(word("这些内容后来改过，不能撤销","後から変更されたため取り消せません"),"command-undo-conflicts",warning=true) {
        YText(word("尚未撤销任何内容","まだ何も取り消していません"),13)
        model.conflicts.forEach{conflict->
            val label=model.removals.firstOrNull{it.key==conflict.key}?.name?:when(conflict.type) {
                "statement_no_activity"->{
                    val effect=model.net.find{it.type=="statementNoActivity"&&"statement_no_activity:"+it.key==conflict.key}
                    val declaration=(effect?.before as? JsonObject)?:(effect?.after as? JsonObject)
                    declaration?.let{resolveName(it.getValue("accountId").jsonPrimitive.content,s,model)+" · "+it.getValue("from").jsonPrimitive.content+" – "+it.getValue("to").jsonPrimitive.content}
                }
                "monthly_plans","monthlyPlan"->word("月度计划","月の計画")
                "account","accounts","accountUsage"->s.accounts.firstOrNull{it.id==conflict.key}?.name
                "entry","entryDetails"->s.events.firstOrNull{it.id==conflict.key}?.let{"${it.date} · ${it.merchant}"}
                else->null
            }?:conflict.reference?.targetName?:resolveName(conflict.key,s,model)
            val entry=s.visibleEvents.firstOrNull{it.id==conflict.key}
            Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                val reference=conflict.reference
                if(reference!=null)CommandChange(label,emptyList()){YText(word("又被用在：","ほかで使用：")+undoObjectType(reference.table)+" · "+reference.name,13,color=LocalYohaku.current.warm)}
                else CommandChange(label,listOf(CommandDelta(commandConflictField(conflict.field)+word("（执行后 → 现在）","（実行直後 → 現在）"),
                    commandConflictValue(conflict.expected,conflict,s,model),commandConflictValue(conflict.current,conflict,s,model))))
                entry?.let{YLink(word("查看记录","記録を見る"),{onRecord(it)},arrow=true)}
            }
        }
    }
}

/** Tables that only exist to carry something the user knows by another name. */
private val userTables=setOf("accounts","events","categories","merchants","merchant_locations","friends","books","entry_templates","budgets","activities","activity_reserves","recurrences","expected_incomes","treats",
    "debt_contracts","financial_repayments","financial_rules","financial_plans","financial_arrangements","credit_limit_groups","monthly_plans","drafts","financial_drafts","receipts","statement_no_activity","balance_observations")
@Composable private fun UndoRemovals(removals:List<UndoRemoval>) {
    val (known,support)=removals.partition{it.table in userTables}
    var open by rememberSaveable{mutableStateOf(false)}
    @Composable fun Line(removed:UndoRemoval)=YText(undoObjectType(removed.table)+" · "+removed.name+(removed.number?.let{" · #$it"}?:""),13,Modifier.testTag("command-remove-${removed.key}"))
    CommandSection(word("撤销会删除 ${known.size} 项","取り消すと ${known.size} 件を削除します"),"command-undo-removals") {
        known.forEach{Line(it)}
        if(support.isNotEmpty())YDisclosure(word("以及相关附属资料","付随するデータ"),open,{open=!open},summary=word("${support.size} 项","${support.size} 件"),toggleTag="command-undo-support"){support.forEach{Line(it)}}
    }
}

@Composable private fun CommandUndoEntry(row:CommandPlanEntity,vm:AppViewModel) {
    val commands=vm.commands
    val availability=remember(row){commands.undoAvailability(row)}
    val effects by remember(row.planId){commands.effects(row.planId)}.collectAsStateWithLifecycle(emptyList())
    val busy by vm.busy.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().testTag("command-undo-availability-${row.planId}").padding(top=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        val waiting=effects.any{it.status!="DONE"}
        YText(if(!availability.available)(if(LocalLanguage.current=="ja")availability.ja else availability.zh)
            else if(waiting)word("完成上面的后续步骤后才能撤销","上の後続処理が終わると取り消せます")
            else word("之后改动过相关记录就不能撤销了","関連する記録を変更すると取り消せなくなります"),12,color=LocalYohaku.current.muted)
        if(availability.available)YButton(if(row.origin=="local")word("撤销这次规则保存","今回の条件保存を取り消す")else word("撤销整份方案","プラン全体を取り消す"),{
            vm.execute{val inverse=commands.prepareUndo(row.planId);commands.preview(inverse.planId);vm.openCommandPlan(inverse.planId)}
        },Modifier.testTag("command-undo-${row.planId}"),enabled=!busy&&!waiting,danger=true)
    }
}

/** Saves the file the assistant returned, unchanged, to a folder the user picks. */
@Composable private fun rememberResultCopy(row:CommandPlanEntity?,vm:AppViewModel):()->Unit {
    val context=LocalContext.current
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null&&row!=null)vm.execute {
            val text=readCommandJson(row.planJson)
            com.yohaku.expensetracker.data.files.writeNewTreeDocument(context,uri,"yohaku-command-result.json","application/json"){it.write(text.toByteArray(Charsets.UTF_8))}
        }
    }
    return {picker.launch(null)}
}
