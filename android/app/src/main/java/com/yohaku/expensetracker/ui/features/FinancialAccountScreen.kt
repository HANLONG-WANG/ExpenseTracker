package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.encodeToString

@Composable internal fun FinancialAccountScreen(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,initialTab:String="overview",onRecord:(EventEntity)->Unit={},initialMonth:String?=null,requestId:Long=0,modifier:Modifier=Modifier,onBack:()->Unit={vm.back()},head:@Composable ()->Unit={},onAll:()->Unit={},onRisk:(String)->Unit={}) {
    val graph by vm.financialState.collectAsStateWithLifecycle()
    val readFailure by vm.financialReadFailure.collectAsStateWithLifecycle()
    val finance=graph?.takeIf{it.book.id==s.book.id}
    var path by rememberSaveable(s.book.id,account.id){mutableStateOf(FinancialDestination.from(initialTab).copy(planId=null,periodId=null).path)}
    val destination=FinancialDestination.from(path)
    val tab=destination.path
    var fromOverview by rememberSaveable(account.id){mutableStateOf(false)}
    var pageReturn by rememberSaveable(s.book.id,account.id){mutableStateOf("manage")}
    var selectedPlan by rememberSaveable(s.book.id,account.id){mutableStateOf(FinancialDestination.from(initialTab).planId)}
    var selectedPeriod by rememberSaveable(s.book.id,account.id){mutableStateOf(FinancialDestination.from(initialTab).periodId)}
    var planReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var periodReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var addArrangement by rememberSaveable(s.book.id,account.id){mutableStateOf(false)}
    var createContract by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var savedContract by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var createdPlan by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    fun navigate(target:String,returnTo:String="manage") {
        val next=FinancialDestination.from(target)
        selectedPlan=next.planId;selectedPeriod=next.periodId;periodReturn=null;planReturn=null;addArrangement=false
        path=next.copy(planId=null,periodId=null).path
        pageReturn=returnTo
    }
    var consumedRequest by rememberSaveable(s.book.id,account.id){mutableStateOf(requestId)}
    var statementMonth by rememberSaveable(s.book.id,account.id){mutableStateOf(initialMonth?:java.time.YearMonth.now(vm.repository.clock).toString())}
    var limitDraftReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var limitSourceReturn by rememberSaveable(s.book.id,account.id){mutableStateOf("manage/rules")}
    var limitPageReturn by rememberSaveable(s.book.id,account.id){mutableStateOf("manage")}
    var limitRuleReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var ruleSourceDate by rememberSaveable(account.id){mutableStateOf<String?>(null)}
    var openingBill by rememberSaveable(account.id){mutableStateOf(false)}
    var debtReason by rememberSaveable(account.id){mutableStateOf(initialTab.substringAfter("attention/","").ifEmpty{null})}
    var editMode by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var arrangementReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var arrangementPlan by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var batchDate by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var batchPoolReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var poolTarget by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var poolBillReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var poolPaymentPlan by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var poolPaymentReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var reconciliationPlan by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var reconciliationParents by rememberSaveable(s.book.id,account.id){mutableStateOf<List<String>>(emptyList())}
    var reconciliationReturn by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var prediction by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var recalculateRequest by rememberSaveable(s.book.id,account.id){mutableStateOf(initialTab.substringAfter("recalculate/","").ifEmpty{null})}
    var movement by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var movementTarget by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var contractLink by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var manual by rememberSaveable(s.book.id,account.id){mutableStateOf(false)}
    var confirming by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var planHistory by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var resumedDraft by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var historyVersion by rememberSaveable(s.book.id,account.id){mutableStateOf<String?>(null)}
    var archivedPlans by rememberSaveable(s.book.id,account.id){mutableStateOf(false)}
    var history by rememberSaveable(s.book.id,account.id){mutableStateOf(false)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val currency=Currency.valueOf(account.currency)
    val scrolls=rememberSaveableStateHolder()
    val resume=resumedDraft?.let{vm.repository.json.decodeFromString<FinancialDraftContext>(it)}
    fun openAdjustmentDraft(context:FinancialDraftContext) {
        resumedDraft=null
        when(context.kind) {
            "POOL_PAYMENT"->poolPaymentPlan=requireNotNull(context.targetId)
            "ARRANGEMENT"->arrangementPlan=requireNotNull(context.targetId)
        }
    }
    fun planSaved(id:String,contractId:String?) {
        manual=false;openingBill=false;prediction=null;resumedDraft=null;createContract=null
        if(contractId!=null){navigate("manage/contracts");contractLink=contractId;savedContract=contractId;createdPlan=id}else{navigate("plans");selectedPlan=id}
    }
    fun returnFromLimits() {
        if(limitDraftReturn!=null)resumedDraft=limitDraftReturn else editMode=limitRuleReturn
        limitDraftReturn=null;limitRuleReturn=null
        navigate(limitSourceReturn,limitPageReturn)
    }
    fun back() {
        when {
            editMode!=null || resume?.kind=="RULE" -> {vm.financialRuleReview.value=null;editMode=null;resumedDraft=null}
            tab=="manage/limits" && limitRuleReturn!=null -> returnFromLimits()
            selectedPeriod!=null -> {val source=periodReturn;if(source!=null)navigate(source)else selectedPeriod=null}
            selectedPlan!=null -> {if(planReturn!=null)navigate(requireNotNull(planReturn))else selectedPlan=null}
            addArrangement -> addArrangement=false
            destination.page!=null -> navigate(pageReturn)
            fromOverview&&tab!="overview" -> navigate("overview")
            else -> onBack()
        }
    }
    LaunchedEffect(requestId) {
        if(consumedRequest!=requestId) {
            debtReason=initialTab.substringAfter("attention/","").ifEmpty{null}
            recalculateRequest=initialTab.substringAfter("recalculate/","").ifEmpty{null}
            fromOverview=false; navigate(initialTab)
            initialMonth?.let{statementMonth=it}
            editMode=null;resumedDraft=null;limitRuleReturn=null;limitDraftReturn=null
            movement=null;movementTarget=null;contractLink=null;manual=false;prediction=null;createContract=null;createdPlan=null;savedContract=null
            confirming=null;planHistory=null;poolTarget=null;poolPaymentPlan=null;arrangementPlan=null
            batchDate=null;reconciliationPlan=null;reconciliationParents=emptyList()
            poolBillReturn=null;batchPoolReturn=null;arrangementReturn=null;poolPaymentReturn=null;reconciliationReturn=null
            consumedRequest=requestId
        }
    }
    BackHandler(enabled=fromOverview&&tab!="overview" || selectedPlan!=null || addArrangement || destination.page!=null || editMode!=null || resume?.kind=="RULE"){back()}
    Column(modifier.fillMaxSize()) screen@{
        head()
        Column(Modifier.padding(pageContentPadding())) {
            FinancialAccountBar(account.name,(if(selectedPeriod!=null)word("期次明细","各回の明細")else if(selectedPlan!=null)word("计划详情","プラン詳細")else if(editMode!=null || resume?.kind=="RULE")financialTaskLabel("manage/rules")else if(destination.page!=null)financialTaskLabel(tab)else null),::back,
                info=if(tab=="manage/rules")word("≈ 表示预计，实际扣款以平台账单为准。没有规则时只展示已知安排。","≈ は予測で、実際の引落しは明細で確定します。条件がない場合は既知の予定だけを表示します。")else null)
            if(tab!="overview")FinancialTaskTabs(if(periodReturn=="statement"||planReturn=="statement")"statement"else destination.tab){navigate(it);editMode=null;resumedDraft=null;limitRuleReturn=null;limitDraftReturn=null;vm.financialRuleReview.value=null}
        }
        Spacer(Modifier.height(when(LocalYohaku.current.id){"journal"->14.dp;"objects"->16.dp;else->12.dp}))
        // Do not measure a restored scroll position against the temporary loading placeholder.
        if(finance==null) {
            Column(Modifier.padding(pageContentPadding())) {
                YText(readFailure?:word("正在读取金融资料…","金融情報を読込中…"),12,Modifier.testTag(if(readFailure==null)"finance-loading"else "finance-load-failure"))
                YButton(word("重新读取","再読込"),vm::retryRead)
            }
            return@screen
        }
        val scrollKey=if(editMode!=null || resume?.kind=="RULE") "rule-editor-${editMode?:resume?.mode}" else if(selectedPeriod!=null)"period-$selectedPeriod" else if(selectedPlan!=null)"plan-$selectedPlan" else tab
        scrolls.SaveableStateProvider(s.book.id+"/"+account.id+"/"+scrollKey) {
        val scroll=rememberSaveable(saver=ScrollState.Saver){ScrollState(0)}
        Column(Modifier.weight(1f).verticalScroll(scroll).testTag("page-scroll")) {
        Column(Modifier.padding(pageContentPadding()).padding(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(15.dp)) content@{
    fun recalculate(plan:FinancialPlanEntity) {
        when {
            plan.origin=="POOL"->poolTarget=plan.id
            plan.origin=="POOL_RETAINED"->poolTarget=requireNotNull(finance.reconciliationPool(plan)?:finance.plans.firstOrNull{it.accountId==plan.accountId&&it.active&&it.origin=="POOL"}).id
            vm.repository.arrangementBaselineIssue(s,finance,plan)!=null->{reconciliationParents=emptyList();reconciliationPlan=plan.id}
            else->prediction=plan.id
        }
    }
    LaunchedEffect(recalculateRequest) {
        recalculateRequest?.let{id->finance.plans.firstOrNull{it.id==id&&it.active}?.let(::recalculate);recalculateRequest=null}
    }
    val rules=finance.rules.filter{it.accountId==account.id}
    val modes=if(account.type==AccountType.CREDIT.name)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE)
    fun openRuleLimits(mode:String) {
        limitRuleReturn=mode;limitDraftReturn=resumedDraft;limitSourceReturn=path;limitPageReturn=pageReturn
        resumedDraft=null;editMode=null;navigate("limits");vm.financialRuleReview.value=null
    }
    if(resume?.kind=="RULE"){FinancialDraftResume(s,account,finance,resume,vm,{resumedDraft=null},::openAdjustmentDraft,onLimits={openRuleLimits(requireNotNull(resume.mode))});return@content}
    editMode?.let{raw->val mode=FinanceMode.valueOf(raw);val latest=ruleSourceDate?.let{rules.cardRule(account.id,it,raw)}?:rules.filter{it.mode==raw&&ruleSourceDate==null}.maxByOrNull{it.version}
        FinancialRuleEditor(s,account,mode,latest?.let{vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json)}?:ruleSourceDate?.let{FinancialRuleVersion("",s.book.id,account.id,mode,it,if(account.currency=="CNY")"Asia/Shanghai" else "Asia/Tokyo")},vm,{editMode=null;ruleSourceDate=null},onLimits={openRuleLimits(mode.name)});return@content}
    if(tab=="overview") {
        fun openTask(target:String){fromOverview=true;navigate(target)}
        FinancialAccountOverview(s,account,finance,vm,{month->statementMonth=month;openTask("statement")},{movementTarget=vm.repository.json.encodeToString<RepaymentAnchor>(it);movement="repay-anchor"},
            {openTask("plans")},onRecord,{navigate("manage/contracts")},onAll,onRisk,{openTask("manage")},
            {debtReason=it},{reconciliationPlan=it},{e->if(s.repayments.any{it.eventId==e.id}){movementTarget=e.id;movement="repay-edit"}else onRecord(e)},{navigate("manage/limits",returnTo="overview")})
        FinancialDraftList(s,account,vm,{resumedDraft=vm.repository.json.encodeToString(it)},onOpen={navigate("manage/drafts",returnTo="overview")})
    }else if(tab=="statement") {
        FinancialStatements(s,account,finance,vm,statementMonth,{statementMonth=it},{navigate("plans")},{batchDate=it},onPeriod={id->val bill=finance.bills.first{it.id==id};navigate("plans/${bill.planId}/$id");periodReturn="statement"},onRepayDate={movementTarget=it;movement="repay-date"})
    }else if(tab=="manage/limits") {
        if(limitRuleReturn!=null)YButton(word("返回规则草稿","条件の下書きへ戻る"),{returnFromLimits()},Modifier.testTag("finance-return-rule"))
        CreditLimitSection(s,account,finance,vm,onRecord)
    }else if(tab=="manage/rules") {
        AccountBaseVersions(s,account,finance,vm)
        modes.forEach{mode->
            val latest=rules.filter{it.mode==mode.name}.maxByOrNull{it.version}
            val rule=latest?.let{vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json)}
            Panel(Modifier.testTag("finance-mode-${mode.name}")) {
                val t=LocalYohaku.current
                Row(verticalAlignment=Alignment.CenterVertically) {
                    YText(financeLabel(mode.name),t.type.section,Modifier.weight(1f))
                    YLink(if(rule==null)word("填写","設定")else word("修改","変更"),{ruleSourceDate=null;editMode=mode.name},Modifier.testTag("finance-edit-${mode.name}"),arrow=true)
                }
                if(rule==null)YText(word("还没填写","未設定"),t.type.body,color=t.muted)
                else {
                    YText(word("${rule.effectiveFrom} 起","${rule.effectiveFrom} から"),t.type.body,number=true)
                    FinancialReadiness(rule.readiness())
                    finance.repeatedRuleDeviation(rule.id)?.let{deviation->
                        val label=when(deviation.amount){ComparedAmount.FEE->word("费用","手数料");ComparedAmount.PRINCIPAL->word("本金","元金");ComparedAmount.TOTAL->word("合计","合計")}
                        ReviewWarning(word("连续两期实际账单和预计不同，本期${label}差 ${Money(Currency.valueOf(account.currency),deviation.minor).display()}。检查取整和计息设置。","2回続けて実際の請求と予測が違います。今回の${label}の差は ${Money(Currency.valueOf(account.currency),deviation.minor).display()} です。端数処理と計息の設定を確認してください。"))
                    }
                    YText(financeLabel(finance.ruleValidationStatus(rule.id)),t.type.label,Modifier.testTag("finance-validation-${rule.id}"),color=t.muted)
                }
            }
        }
        UndoLocalReview(vm,s.book.id,ruleStartScope(account.id))
        if(account.type==AccountType.LOAN.name)YLink(word("有规则说明页？让云端帮忙填写","条件の説明ページがあれば、クラウドで入力"),{vm.navigate("command-submit")},Modifier.testTag("finance-rule-cloud"),arrow=true)
        val versions=rules+finance.storedRules.filter{it.accountId==account.id&&it.mode==BILLING_BASE}
        if(versions.isNotEmpty()) {
            YDisclosure(word("历史版本","過去のバージョン"),history,{history=!history},summary=word("${versions.size} 个","${versions.size} 件"),toggleTag="finance-rule-history") {
            versions.sortedWith(compareBy<FinancialRuleEntity>{it.mode}.thenByDescending{it.version}).forEach{version->Panel {
                YText(financeLabel(version.mode)+" · "+word("第${version.version}版","第${version.version}版"),LocalYohaku.current.type.body)
                YText(word("${version.effectiveFrom} 起","${version.effectiveFrom} から"),LocalYohaku.current.type.label,number=true)
                if(version.mode!=BILLING_BASE) {
                    FinancialReadiness(version.definition().readiness())
                    YText(financeLabel(finance.ruleValidationStatus(version.id)),LocalYohaku.current.type.label)
                }
                YLink(if(historyVersion==version.id)word("收起","閉じる")else word("查看条件","条件を見る"),{historyVersion=if(historyVersion==version.id)null else version.id},Modifier.testTag("finance-rule-version-${version.id}"))
                if(historyVersion==version.id) {
                    val definition=version.definition()
                    definition.billingBaseId?.let{id->YText(word("沿用账户账期","口座共通の条件を使用")+" · "+word("第${finance.storedRules.single{it.id==id}.version}版","第${finance.storedRules.single{it.id==id}.version}版"),LocalYohaku.current.type.label)}
                    FinancialRuleFacts(definition,s,finance.bills)
                    BillingExample(definition.billing,definition.effectiveFrom)
                    val saved by produceState<String?>(null,version.id){value=vm.repository.db.commandDao().source("local-rule:${version.id}")?.planId}
                    saved?.let{id->YLink(word("撤销这次保存","この保存を取り消す"),{vm.execute{
                        val undo=vm.commands.prepareUndo(id);vm.commands.preview(undo.planId);vm.openCommandPlan(undo.planId)
                    }},Modifier.testTag("rule-undo-${version.id}"))}
                }
            }}}
        }
    }else if(tab=="manage/contracts") {
        YButton(word("＋ 记录实际借入","＋ 実際の借入を記録"),{movementTarget=null;movement="borrow"},Modifier.testTag("finance-add-borrowing"),primary=true,enabled=!busy)
        YButton(word("补充期初合同","期首契約を補完"),{movementTarget=null;movement="opening"},Modifier.testTag("finance-add-opening-contract"),enabled=!busy)
        finance.contracts.filter{it.accountId==account.id}.forEach{c->Panel(Modifier.testTag("finance-contract-${c.id}")) {
            YText(c.name,18);YText(financeLabel(c.mode)+" · "+c.date,11)
            FinancialContractFacts(s,finance,c)
            if(savedContract==c.id&&createdPlan!=null&&finance.contractPlans.none{it.planId==createdPlan&&it.contractId==c.id})YText(word("计划已保存，尚未关联","プランは保存済み・未関連です"),12,color=LocalYohaku.current.accent)
            val funding=c.fundingEventId?.let{id->s.events.firstOrNull{it.id==id}}
            if(funding?.deletedAt!=null)YText(word("借入记录已在回收站；独立还款和合同资料仍保留。","借入記録はごみ箱にあります。独立した返済・契約情報は保持しています。"),11,color=LocalYohaku.current.warm)
            YActionRow {
                if(c.fundingEventId==null||funding?.deletedAt==null)YButton(word("编辑合同 / 借入","契約・借入を編集"),{movementTarget=c.id;movement=if(c.fundingEventId==null)"opening"else "borrow"},enabled=!busy)
                YButton(word("关联已有计划","既存プランを関連付け"),{if(savedContract!=c.id)createdPlan=null;contractLink=c.id},Modifier.testTag("finance-link-contract-${c.id}"),enabled=!busy)
                YButton(word("对这份合同还款","この契約へ返済"),{movementTarget=c.id;movement="repay-contract"},Modifier.testTag("finance-repay-contract-${c.id}"),enabled=!busy)
            }
        }}
    }else if(tab=="manage/records") {
        YButton(word("＋ 记录实际还款","＋ 実際の返済を記録"),{movementTarget=null;movement="repay-unassigned"},Modifier.testTag("finance-add-repayment"),primary=true,enabled=!busy)
        s.repayments.filter{it.debtAccountId==account.id}.mapNotNull{p->s.visibleEvents.firstOrNull{it.id==p.eventId}?.let{it to p}}.sortedByDescending{it.first.date}.forEach{(e,p)->Panel {
            YText(e.date,14);FinancialRepaymentFacts(s,e,p,vm)
            YButton(word("核对 / 编辑还款","返済を確認・編集"),{movementTarget=e.id;movement="repay-edit"},Modifier.testTag("finance-edit-repayment-${e.id}"),enabled=!busy)
        }}
        val unallocated=s.repaymentPrincipalNeedingAllocation(finance,account.id)
        if(unallocated!=0L)YText(word("还没算到具体期次的已还本金：","充当先が未定の返済元金：")+Money(currency,unallocated).display(),12,color=LocalYohaku.current.warm)
    }else if(tab=="manage") {
        val today by vm.today.collectAsStateWithLifecycle()
        val candidates=remember(s,finance,today,account.id){
            val stale=finance.plans.filter{vm.repository.financialPredictionStale(s,finance,it)}.map{it.id}.toSet()
            val summary=s.financialAccountSummary(finance,account.id,today.toString(),stale)
            val covered=summary.nextRequests.flatMap{it.covered}.toSet()
            (summary.next+summary.rows.filter{it.bill.id in covered}).distinctBy{it.plan.id}.filter{r->
                r.plan.origin=="POOL"||r.plan.origin!="POOL_RETAINED"&&finance.arrangements.none{it.originalPlanId==r.plan.id}
            }
        }
        var choosing by rememberSaveable{mutableStateOf(false)}
        if(candidates.isNotEmpty())YButton(word("更改付款方式","支払方法を変更"),{choosing=true},Modifier.testTag("finance-overview-compare"))
        if(choosing)YSheet(word("选择付款安排","支払予定を選択"),{choosing=false}){
            candidates.forEach{row->
                FinancialCompactRow(row.plan.name,listOf(row).cashLabel(currency),row.bill.date,"finance-compare-candidate-${row.plan.id}"){
                    choosing=false;arrangementPlan=row.plan.id
                }
            }
        }
        val pages=if(account.type==AccountType.LOAN.name)listOf("contracts","records","rules","limits","history","drafts") else listOf("records","rules","limits","history","drafts")
        pages.forEach{id->FinancialDirectoryRow(id,financialTaskLabel("manage/$id")){navigate("manage/$id")}}
    }else if(tab=="manage/drafts") {
        FinancialDraftList(s,account,vm,{resumedDraft=vm.repository.json.encodeToString(it)},alwaysExpanded=true)
    }else if(tab=="manage/history") {
        finance.arrangements.filter{change->finance.plans.any{it.id==change.originalPlanId&&it.accountId==account.id}}.forEach{change->
            val target=finance.plans.first{it.id==change.targetPlanId}
            val original=finance.plans.first{it.id==change.originalPlanId}
            ThemeAuditPanel(original.name+" → "+target.name){
                vm.repository.arrangementBaselineIssue(s,finance,target)?.let{ReviewWarning(confirmationReason(it))}
                YActionRow {
                    if(target.origin!="POOL_RETAINED"||finance.reconciliationPool(target)!=null)
                        YLink(word("重新核对","再確認"),{reconciliationPlan=target.id},Modifier.testTag("finance-reconcile-${target.id}"),arrow=true)
                    original.sourceEventId?.let{s.visibleById[it]}?.let{event->YLink(word("原消费或借入","元の利用・借入"),{onRecord(event)},arrow=true)}
                    YLink(word("改之前的版本","変更前の履歴"),{planHistory=original.id},arrow=true)
                    YLink(word("改之后的版本","変更後の履歴"),{planHistory=target.id},Modifier.testTag("finance-arrangement-history-${change.id}"),arrow=true)
                }
            }
        }
        FinancialBatchHistoryList(s.book.id,account.id,vm,{id->navigate("plans");selectedPlan=id;planReturn="manage/history"})
        FinancialDirectoryRow("history-rules",word("计算规则的版本","計算条件の履歴")){history=true;navigate("rules",returnTo="manage/history")}
        FinancialDirectoryRow("history-limits",word("额度设置的版本","利用枠設定の履歴")){navigate("limits",returnTo="manage/history")}
        finance.plans.filter{it.accountId==account.id&&it.mode!="SINGLE"}.forEach{plan->
            FinancialDirectoryRow(plan.id,word("${plan.name} 的版本","${plan.name} の履歴"),"finance-plan-history-${plan.id}"){planHistory=plan.id}
        }
    }else if(tab=="plans") {
        val plans=finance.plans.filter{it.accountId==account.id&&it.active&&it.mode!="SINGLE"}
        if(selectedPlan==null) {
            YButton(word("添加还款安排","返済予定を追加"),{addArrangement=true},Modifier.testTag("finance-add-arrangement"),primary=true,enabled=!busy)
            if(plans.isEmpty())YEmpty(word("暂无多期计划；一次付消费请在账单页查看。","複数回の予定はありません。一括払いの利用は請求ページで確認できます。"))
            plans.forEach{plan->FinancialPlanSummary(s,finance,plan,vm,{selectedPlan=plan.id})}
        val archived=finance.plans.filter{it.accountId==account.id&&!it.active&&it.origin!="POOL_MEMBER"&&it.mode!="SINGLE"}
        if(archived.isNotEmpty()) {
            YDisclosure(word("已停用的计划","終了したプラン"),archivedPlans,{archivedPlans=!archivedPlans},summary=word("${archived.size} 个","${archived.size} 件"),toggleTag="finance-archived-open") {
                archived.forEach{p->FinancialDirectoryRow(p.id,p.name+" · "+financeLabel(p.mode),"finance-archived-${p.id}"){selectedPlan=p.id}}
            }
        }
        } else finance.plans.firstOrNull{it.id==selectedPlan}?.let{plan->
            val bill=finance.bills.firstOrNull{it.id==selectedPeriod&&it.planId==plan.id}
            if(bill!=null)StatementEvidenceLink(vm,StatementImportSeed(s.book.id,account.id,
                "",month=bill.date.take(7),paymentDate=bill.date,billId=bill.id))
            if(bill!=null)FinancialPlanPeriod(s,finance,plan,bill,vm,{movementTarget=it;movement="repay-bill"},{confirming=it},onRecord,onPayment={movementTarget=it.id;movement="repay-edit"},onPlan={planReturn=periodReturn?:planReturn;periodReturn=null;selectedPeriod=null},onCompare={arrangementPlan=plan.id},onHistory={planHistory=plan.id},onReconcile={reconciliationPlan=it})
            else FinancialPlanDetail(s,finance,plan,vm,{selectedPeriod=it},{planHistory=it},{poolPaymentPlan=it},{arrangementPlan=it},
                {recalculate(plan)},{reconciliationParents=emptyList();reconciliationPlan=it})
        }
    }

    resume?.let{context->FinancialDraftResume(s,account,finance,context,vm,{resumedDraft=null},::openAdjustmentDraft,{bill->
        resumedDraft=null
        if(context.kind=="POOL")poolBillReturn=context.targetId.orEmpty() else if(context.kind=="ARRANGEMENT_REVIEW")reconciliationReturn=context.targetId
        confirming=bill
    },{parent->reconciliationParents=listOfNotNull(context.targetId);resumedDraft=null;reconciliationPlan=parent},onPlanSaved=::planSaved,onPool={id->batchPoolReturn=context.targetId;resumedDraft=null;poolTarget=id.orEmpty()})}
    batchDate?.let{date->BatchRevolvingEditor(s,account,finance,date,vm,{batchDate=null},{id->batchPoolReturn=date;batchDate=null;poolTarget=id.orEmpty()})}
    poolTarget?.let{id->FinancialPoolEditor(s,account,finance,finance.plans.firstOrNull{it.id==id},vm,{poolTarget=null;batchDate=batchPoolReturn;batchPoolReturn=null;arrangementPlan=arrangementReturn;arrangementReturn=null;poolPaymentPlan=poolPaymentReturn;poolPaymentReturn=null},{bill->poolBillReturn=id;poolTarget=null;confirming=bill},onRule={poolTarget=null;navigate("rules",returnTo="plans");editMode=(if(account.type==AccountType.CREDIT.name)FinanceMode.REVOLVING else FinanceMode.CREDIT_LINE).name})}
    poolPaymentPlan?.let{id->finance.plans.firstOrNull{it.id==id&&it.active&&it.origin=="POOL"}?.let{plan->FinancialPoolPaymentEditor(s,account,finance,plan,vm,{poolPaymentPlan=null},{poolPaymentReturn=id;poolPaymentPlan=null;poolTarget=id},{bill->poolPaymentReturn=id;poolPaymentPlan=null;confirming=bill})}}
    reconciliationPlan?.let{id->finance.plans.firstOrNull{it.id==id}?.let{plan->FinancialReconciliationEditor(s,account,finance,plan,vm,{reconciliationPlan=reconciliationParents.lastOrNull();reconciliationParents=reconciliationParents.dropLast(1)},{bill->reconciliationReturn=id;reconciliationPlan=null;confirming=bill},{parent->reconciliationParents=reconciliationParents+id;reconciliationPlan=parent})}}
    arrangementPlan?.let{id->finance.plans.firstOrNull{it.id==id}?.let{FinancialArrangementEditor(s,account,finance,it,vm,{arrangementPlan=null},{pool->arrangementReturn=id;arrangementPlan=null;poolTarget=pool},{bill->arrangementReturn=id;arrangementPlan=null;confirming=bill})}}
    planHistory?.let{id->finance.plans.firstOrNull{it.id==id}?.let{FinancialPlanHistory(it,vm,{planHistory=null},{planId->planHistory=null;val source=tab;navigate("plans");selectedPlan=planId;if(source=="manage/history")planReturn=source})}}
    movement?.let{kind->
        if(kind in listOf("borrow","opening"))FinancialBorrowingEditor(s,account,vm,{movement=null},kind=="opening",finance.contracts.firstOrNull{it.id==movementTarget},onRules={movement=null;navigate("rules",returnTo="manage/contracts");editMode=FinanceMode.CREDIT_LINE.name})
        else FinancialRepaymentEditor(s,account,finance,vm,{movement=null},when(kind){
            "repay-anchor"->vm.repository.json.decodeFromString<RepaymentAnchor>(requireNotNull(movementTarget))
            "repay-edit"->RepaymentAnchor.Event(requireNotNull(movementTarget))
            "repay-bill"->RepaymentAnchor.Bill(requireNotNull(movementTarget))
            "repay-contract"->RepaymentAnchor.Contract(requireNotNull(movementTarget))
            "repay-date"->RepaymentAnchor.Date(requireNotNull(movementTarget))
            "repay-unassigned"->RepaymentAnchor.Unassigned
            else->RepaymentAnchor.Account
        })
    }
    debtReason?.let{reason->DebtReasonSheet(s,account,finance,vm,reason,{debtReason=null},
        onRecord={e->debtReason=null;if(e.kind in listOf("EXPENSE","TRANSFER")&&s.draft==null)vm.editEntry(s,e)else onRecord(e)},
        onRule={mode,date->debtReason=null;ruleSourceDate=date;navigate("rules",returnTo="overview");editMode=mode},
        onPlan={id->debtReason=null;if(id==null){openingBill=true;manual=true} else navigate("plans/$id",returnTo="overview")},
        onBill={id->debtReason=null;val b=finance.bills.first{it.id==id};navigate("plans/${b.planId}/$id");periodReturn="overview"})}
    if(addArrangement)FinancialAddArrangement({addArrangement=false;if(createContract!=null){contractLink=createContract;createContract=null}},{addArrangement=false;manual=true},{addArrangement=false;prediction=""},{addArrangement=false;poolTarget=finance.plans.firstOrNull{it.accountId==account.id&&it.active&&it.origin=="POOL"}?.id?:""},contract=createContract!=null)
    contractLink?.let{id->finance.contracts.firstOrNull{it.id==id}?.let{c->
        FinancialContractPlanPicker(s,finance,c,vm,createdPlan,{contractLink=null},{createContract=c.id;contractLink=null;addArrangement=true},
            {p->vm.execute(onSuccess={vm.haptic(Haptic.Done);contractLink=null;createdPlan=null}){vm.repository.linkFinancialContractPlan(s.book.id,c.id,p)}})
    }}
    prediction?.let{id->FinancialPredictionEditor(s,account,finance,if(id.isEmpty())null else finance.plans.first{it.id==id},vm,{prediction=null;if(createContract!=null){contractLink=createContract;createContract=null}},finance.contracts.firstOrNull{it.id==createContract},::planSaved)}
    if(manual)ManualFinancialPlanEditor(s,account,vm,{openingBill=false;manual=false;if(createContract!=null){contractLink=createContract;createContract=null}},finance.contracts.firstOrNull{it.id==createContract},::planSaved,opening=openingBill)
    confirming?.let{id->finance.bills.firstOrNull{it.id==id}?.let{FinancialBillConfirmationEditor(s,account.id,it,currency,vm,{confirming=null;if(poolBillReturn!=null){poolTarget=poolBillReturn;poolBillReturn=null}else{arrangementPlan=arrangementReturn;arrangementReturn=null;poolPaymentPlan=poolPaymentReturn;poolPaymentReturn=null;reconciliationPlan=reconciliationReturn;reconciliationReturn=null}})}}
        }
        }
        }
    }
}

@Composable internal fun FinancialBillFacts(bill:FinancialBillEntity,currency:Currency,showAmountStatus:Boolean=true) {
    val t=LocalYohaku.current
    val unknown=word("未知","不明")
    fun money(value:Long?)=value?.let{Money(currency,it).display()}
    YText(word("第${bill.number}期","第${bill.number}回")+" · "+bill.date,t.type.body,number=true)
    if(showAmountStatus)YText(if(bill.confirmed)word("平台已确认","返済先が確定")else word("预测","予測"),t.type.label,color=t.accent)
    RecordFacts(listOfNotNull(word("合计","合計") to (if(bill.hasUnknownPredictedFee())word("未知（手续费没填）","不明（手数料未入力）")else Money(currency,bill.totalMinor).display()),
        word("本金","元金") to (money(bill.principalMinor)?:unknown),word("息费","利息・手数料") to (money(bill.feeMinor)?:unknown),
        bill.predictedTotalMinor?.takeIf{bill.confirmed}?.let{word("原来的预测","元の予測") to money(it)+" · "+bill.predictedDate}))
}

@Composable internal fun FinancialBillConfirmationEditor(s:BookSnapshot,accountId:String,bill:FinancialBillEntity,currency:Currency,vm:AppViewModel,onClose:()->Unit,initial:KnownBillDraft?=null) {
    FinancialDraftHost(s,FinancialDraftContext("BILL",accountId,billId=bill.id),vm,onClose){FinancialBillConfirmationEditorContent(s,bill,currency,vm,onClose,initial)}
}

@Composable private fun FinancialBillConfirmationEditorContent(s:BookSnapshot,bill:FinancialBillEntity,currency:Currency,vm:AppViewModel,onClose:()->Unit,initial:KnownBillDraft?) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    fun amount(value:Long?)=value?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()
    var encoded by financialField("encoded"){vm.repository.json.encodeToString(initial?:KnownBillDraft(bill.date,amount(bill.totalMinor),amount(bill.principalMinor),amount(bill.feeMinor),bill.paymentAccountId))}
    val draft=remember(encoded){vm.repository.json.decodeFromString<KnownBillDraft>(encoded)}
    var date by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review by vm.financialBillReview.collectAsStateWithLifecycle()
    var openingDate by remember(bill.id){mutableStateOf<String?>(null)}
    if(openingDate!=null){
        val graph by vm.financialState.collectAsStateWithLifecycle()
        graph?.let{f->
            val owner=f.plans.first{it.id==bill.planId}
            val account=s.accounts.first{it.id==owner.accountId}
            OpeningCorrectionSheet(s,f,openingCheck(account,null,f,openingDate),vm){
                openingDate=null
                if(draftSession.consumed)onClose()
            }
        }
        return
    }
    if(review?.bill?.id==bill.id&&review?.bill?.bookId==s.book.id) {
        val r=review!!
        val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
        YSheet(word("确认修改","変更を確認"),{vm.financialBillReview.value=null}) {
            if(refreshed)FinanceRefreshed()
            val t=LocalYohaku.current
            val beforeOutstanding=s.billOutstanding(r.original)
            val afterOutstanding=s.billOutstanding(r.bill)
            val paid=beforeOutstanding.paidPrincipalMinor!=0L||beforeOutstanding.paidFeeMinor!=0L
            fun change(before:Long,after:Long)=if(before==after)Money(currency,after).display()else Money(currency,before).display()+" → "+Money(currency,after).display()
            YText(word("第${r.bill.number}期","第${r.bill.number}回")+" · "+if(r.original.date==r.bill.date)r.bill.date else r.original.date+" → "+r.bill.date,t.type.body,number=true)
            YText(change(r.original.totalMinor,r.bill.totalMinor),t.type.section+4,Modifier.testTag("finance-bill-result"),number=true)
            val unset=word("未定","未定")
            fun bank(id:String?)=s.accounts.firstOrNull{it.id==id}?.name?:unset
            RecordFacts(listOfNotNull((word("扣掉已还后的待付","返済済みを引いた未払額") to change(beforeOutstanding.totalMinor,afterOutstanding.totalMinor)).takeIf{paid},
                (word("本金","元金") to financialAmount(currency,r.original.principalMinor)+" → "+financialAmount(currency,r.bill.principalMinor)).takeIf{r.original.principalMinor!=r.bill.principalMinor},
                (word("息费","利息・手数料") to financialAmount(currency,r.original.feeMinor)+" → "+financialAmount(currency,r.bill.feeMinor)).takeIf{r.original.feeMinor!=r.bill.feeMinor},
                (word("付款账户","引落口座") to bank(r.original.paymentAccountId)+" → "+bank(r.bill.paymentAccountId)).takeIf{r.original.paymentAccountId!=r.bill.paymentAccountId}))
            if(paid&&afterOutstanding.totalMinor<0)ReviewWarning(word("改后会多付 ${Money(currency,-afterOutstanding.totalMinor).display()}。已经付的钱不会撤销，请另外核对退款或抵扣。","変更後は ${Money(currency,-afterOutstanding.totalMinor).display()} の過払いになります。支払済みの分は取り消されないため、返金・充当を別途確認してください。"))
            ConfirmationImpactFacts(r.kind,r.periods,r.issues-"plan.retainedBillExceedsPrincipal",r.retainedFacts,currency)
            r.updates.filter{"plan.retainedBillExceedsPrincipal" in it.issues}.forEach{
                RetainedIssue(s,r.before.finance,it.plan,it.amounts,vm,bill.date){date->vm.financialBillReview.value=null;openingDate=date}
            }
            SheetDock{YButton(word("保存","保存"),{var saved=false;vm.execute(onSuccess={if(saved)onClose()}) {
                saved=commitFinancialDraft(draftSession){if(vm.repository.commitFinancialBillConfirmation(r))bill.id else null}!=null
                if(saved)vm.financialBillReview.value=null else {
                    vm.financialBillReview.value=vm.repository.previewFinancialBillConfirmation(s.book.id,bill.id,KnownBillInput(r.bill.date,r.bill.totalMinor,r.bill.principalMinor,r.bill.feeMinor,r.bill.paymentAccountId));vm.financialReviewRefreshed.value=true
                }
            }},Modifier.fillMaxWidth().testTag("finance-bill-confirm"),primary=true,enabled=!busy)}
        }
        return
    }
    YSheet(word("平台账单金额","返済先の請求額"),{vm.financialBillReview.value=null;onClose()},action={FinancialDraftMenu()}) {
        FinancialDraftNotice()
        KnownBillFields(s,draft,{encoded=vm.repository.json.encodeToString(it)},date,{date=it},"finance-actual")
        SheetDock{YButton(word("预览","確認する"),{val input=draft;vm.execute{vm.financialReviewRefreshed.value=false;vm.financialBillReview.value=vm.repository.previewFinancialBillConfirmation(s.book.id,bill.id,input.input(currency))}},Modifier.fillMaxWidth().testTag("finance-bill-preview"),primary=true,enabled=!busy&&draft.total.minorOrNull(currency)!=null)}
    }
}

@Composable internal fun ConfirmationImpactFacts(kind:String,periods:List<ConfirmationPeriodImpact>,issues:List<String>,retained:List<ConfirmationRetainedFact>,currency:Currency) {
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:"—"
    YText(financialIssueName(kind),15)
    if(kind=="rule.impact"){
        RuleImpactRows(periods,issues,retained,currency)
        return
    }
    issues.filter{it!=kind}.forEach{YText(confirmationReason(it),12,color=LocalYohaku.current.warm)}
    periods.forEach{p->
        RecordFacts(listOf((p.planName+" · "+(p.previousDate?.let{"$it → "}.orEmpty())+p.date+" · "+word("第${p.number}期","第${p.number}回")) to confirmationReason(p.reason),
            word("合计","合計") to (amount(p.previousMinor)+" → "+amount(p.nextMinor))))
    }
    retained.forEach{fact->
        YText(listOfNotNull(confirmationReason(fact.reason),fact.date,fact.name,fact.amountMinor?.let{Money(Currency.valueOf(fact.currency),it).display()}).joinToString(" · "),12)
    }
}

@Composable internal fun confirmationReason(code:String):String {
    val issue=FinancialPlanImpactIssue.entries.firstOrNull{it.name==code}
    return if(issue!=null)planImpactIssue(issue)else if(code.startsWith("CARD_"))attentionLabel(code)else financialIssueName(code)
}
