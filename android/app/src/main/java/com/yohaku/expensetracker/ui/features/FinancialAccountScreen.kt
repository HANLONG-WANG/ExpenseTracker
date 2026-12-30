package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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

@Composable internal fun FinancialAccountScreen(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,initialTab:String="overview",onRecord:(EventEntity)->Unit={},initialMonth:String?=null,requestId:Long=0,modifier:Modifier=Modifier,onBack:()->Unit={vm.back()},head:@Composable ()->Unit={},onAll:()->Unit={},onRisk:(String)->Unit={},onAccount:()->Unit={},menu:(@Composable ()->Unit)?=null) {
    val graph by vm.financialState.collectAsStateWithLifecycle()
    val readFailure by vm.financialReadFailure.collectAsStateWithLifecycle()
    val finance=graph?.takeIf{it.book.id==s.book.id}
    var path by rememberSaveable(s.book.id,account.id){mutableStateOf(FinancialDestination.from(initialTab).copy(planId=null,periodId=null).path)}
    val destination=FinancialDestination.from(path)
    val tab=destination.path
    // Reached from the overview, so Back returns there instead of leaving the account.
    var fromOverview by rememberSaveable(account.id){mutableStateOf(false)}
    var revealToDo by remember(account.id){mutableStateOf(false)}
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
            FinancialAccountBar(account.name,(if(selectedPeriod!=null)word("期次明细","各回の明細")else if(selectedPlan!=null)word("计划详情","プラン詳細")else if(editMode!=null || resume?.kind=="RULE")financialTaskLabel("manage/rules")else if(destination.page!=null)financialTaskLabel(tab)else null),{back()},
                info=if(tab=="manage/rules")word("≈ 表示预计，实际扣款以平台账单为准。","≈ は予測で、実際の引落しは明細で確定します。")else null,
                action=menu.takeIf{destination.page==null&&selectedPlan==null&&editMode==null&&resume?.kind!="RULE"})
            FinancialTaskTabs(if(periodReturn=="statement"||planReturn=="statement")"statement"else destination.tab){
                // The bills tab opens on the month that is actually due next.
                if(tab=="overview"){fromOverview=true;if(it=="statement")finance?.let{f->
                    s.financialAccountSummary(f,account.id,vm.today.value.toString(),f.plans.filter{p->vm.repository.financialPredictionStale(s,f,p)}.map{p->p.id}.toSet()).nextDate?.let{d->statementMonth=d.take(7)}
                }}
                navigate(it);editMode=null;resumedDraft=null;limitRuleReturn=null;limitDraftReturn=null;vm.financialRuleReview.value=null}
        }
        Spacer(Modifier.height(when(LocalYohaku.current.id){"journal"->14.dp;"objects"->16.dp;else->12.dp}))
        // Do not measure a restored scroll position against the temporary loading placeholder.
        if(finance==null) {
            Column(Modifier.padding(pageContentPadding())) {
                val failure=readFailure
                if(failure==null)YProgress(Modifier.testTag("finance-loading"))
                else ReadFailure(word("财务资料读取失败","お金の情報を読み込めません"),failure,vm::retryRead)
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
    if(resume?.kind=="RULE"){FinancialDraftResume(s,account,finance,resume,vm,{resumedDraft=null},{openAdjustmentDraft(it)},onLimits={openRuleLimits(requireNotNull(resume.mode))});return@content}
    editMode?.let{raw->val mode=FinanceMode.valueOf(raw);val latest=ruleSourceDate?.let{rules.cardRule(account.id,it,raw)}?:rules.filter{it.mode==raw&&ruleSourceDate==null}.maxByOrNull{it.version}
        FinancialRuleEditor(s,account,mode,latest?.let{vm.repository.json.decodeFromString<FinancialRuleVersion>(it.json)}?:ruleSourceDate?.let{FinancialRuleVersion("",s.book.id,account.id,mode,it,com.yohaku.expensetracker.domain.model.Currency.valueOf(account.currency).billingZone)},vm,{editMode=null;ruleSourceDate=null},onLimits={openRuleLimits(mode.name)});return@content}
    if(tab=="overview") {
        fun openTask(target:String){fromOverview=true;navigate(target)}
        val toDo=remember{BringIntoViewRequester()}
        LaunchedEffect(revealToDo){
            if(revealToDo){withFrameNanos{};toDo.bringIntoView();revealToDo=false}
        }
        FinancialAccountOverview(s,account,finance,vm,{month->statementMonth=month;openTask("statement")},{movementTarget=vm.repository.json.encodeToString<RepaymentAnchor>(it);movement="repay-anchor"},
            {openTask("plans")},onRecord,{navigate("manage/contracts",returnTo="overview")},onAll,onRisk,
            {debtReason=it},{reconciliationPlan=it},{e->if(s.repayments.any{it.eventId==e.id}){movementTarget=e.id;movement="repay-edit"}else onRecord(e)},{navigate("manage/limits",returnTo="overview")},
            onPeriod={bill->openTask("plans/${bill.planId}/${bill.id}");periodReturn="overview"},toDoModifier=Modifier.bringIntoViewRequester(toDo))
        FinancialDraftList(s,account,vm,{resumedDraft=vm.repository.json.encodeToString(it)},onOpen={navigate("manage/drafts",returnTo="overview")})
    }else if(tab=="statement") {
        FinancialStatements(s,account,finance,vm,statementMonth,{statementMonth=it},{navigate("plans")},{batchDate=it},
            onPeriod={id->val bill=finance.bills.first{it.id==id};navigate("plans/${bill.planId}/$id");periodReturn="statement"},
            onRepayDate={movementTarget=it;movement="repay-date"},onToDo={revealToDo=true;navigate("overview")},onRecord=onRecord)
    }else if(tab=="manage/limits") {
        if(limitRuleReturn!=null)YButton(word("返回计算规则","計算条件へ戻る"),{returnFromLimits()},Modifier.testTag("finance-return-rule"))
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
                if(rule==null)YText(word("未设置","未設定"),t.type.body,color=t.muted)
                else {
                    val summary=billingSummary(rule.billing)?:rule.loanMethod?.let{financeLabel(it.name)}
                        ?:rule.revolving?.method?.let{financeLabel(it.name)}
                    summary?.let{YText(it,t.type.body)}
                    FinancialReadiness(rule.readiness()){ {ruleSourceDate=null;editMode=mode.name} }
                    finance.repeatedRuleDeviation(rule.id)?.let{deviation->
                        val label=when(deviation.amount){ComparedAmount.FEE->word("费用","手数料");ComparedAmount.PRINCIPAL->word("本金","元金");ComparedAmount.TOTAL->word("合计","合計")}
                        val amount=(if(deviation.minor>0)"+"else "")+Money(currency,deviation.minor).display()
                        YLink(if(deviation.minor>0)word("${label}连续两期比预计多，本期 $amount","${label}が2回続けて予測より多い・今回 $amount")else word("${label}连续两期比预计少，本期 $amount","${label}が2回続けて予測より少ない・今回 $amount"),
                            {ruleSourceDate=null;editMode=mode.name},Modifier.testTag("finance-deviation-${mode.name}"),arrow=true)
                    }
                    YText(financeLabel(finance.ruleValidationStatus(rule.id)),t.type.label,Modifier.testTag("finance-validation-${rule.id}"),color=t.muted)
                }
            }
        }
        UndoRuleStart(vm,s.book.id,account.id)
        if(account.type==AccountType.LOAN.name)YLink(word("上传还款规则，由云端填写","返済条件をアップロードしてクラウドで入力"),{vm.navigate("command-submit")},Modifier.testTag("finance-rule-cloud"),arrow=true)
        val versions=rules+finance.storedRules.filter{it.accountId==account.id&&it.mode==BILLING_BASE}
        if(versions.isNotEmpty()) {
            YDisclosure(word("历史版本","過去のバージョン"),history,{history=!history},summary=word("${versions.size} 个","${versions.size} 件"),toggleTag="finance-rule-history") {
            versions.sortedWith(compareBy<FinancialRuleEntity>{it.mode}.thenByDescending{it.version}).forEach{version->Panel {
                YText(financeLabel(version.mode)+" · "+word("${version.effectiveFrom} 起","${version.effectiveFrom} から"),LocalYohaku.current.type.body)
                if(version.mode!=BILLING_BASE) {
                    FinancialReadiness(version.definition().readiness())
                    YText(financeLabel(finance.ruleValidationStatus(version.id)),LocalYohaku.current.type.label)
                }
                YLink(if(historyVersion==version.id)word("收起","閉じる")else word("查看条件","条件を見る"),{historyVersion=if(historyVersion==version.id)null else version.id},Modifier.testTag("finance-rule-version-${version.id}"))
                if(historyVersion==version.id) {
                    val definition=version.definition()
                    RecordFacts(listOf(word("版本","バージョン") to version.version.toString(),word("时区","タイムゾーン") to definition.zoneId))
                    definition.billingBaseId?.let{id->YText(word("沿用账户的账单日设置","口座の締日設定を使用")+" · "+word("第${finance.storedRules.single{it.id==id}.version}版","第${finance.storedRules.single{it.id==id}.version}版"),LocalYohaku.current.type.label)}
                    FinancialRuleFacts(definition,s,finance.bills,history=true)
                    BillingExample(definition.billing,definition.effectiveFrom)
                    val saved by produceState<String?>(null,version.id){value=vm.repository.db.commandDao().source("local-rule:${version.id}")?.planId}
                    saved?.let{id->YLink(word("撤销这次保存","この保存を取り消す"),{vm.execute{
                        val undo=vm.commands.prepareUndo(id);vm.commands.preview(undo.planId);vm.openCommandPlan(undo.planId)
                    }},Modifier.testTag("rule-undo-${version.id}"))}
                }
            }}}
        }
    }else if(tab=="manage/contracts") {
        YButton(word("记录借入","借入を記録"),{movementTarget=null;movement="borrow"},Modifier.testTag("finance-add-borrowing"),primary=true,enabled=!busy)
        YButton(word("补充记账前的借款","記録開始前の借入を追加"),{movementTarget=null;movement="opening"},Modifier.testTag("finance-add-opening-contract"),enabled=!busy)
        finance.contracts.filter{it.accountId==account.id}.forEach{c->Panel(Modifier.testTag("finance-contract-${c.id}")) {
            val linked=finance.contractPlans.any{it.contractId==c.id}
            val editable=c.fundingEventId==null||s.events.firstOrNull{it.id==c.fundingEventId}?.deletedAt==null
            fun link(){if(savedContract!=c.id)createdPlan=null;contractLink=c.id}
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){YText(c.name,18);YText(financeLabel(c.mode)+" · "+md(c.date),LocalYohaku.current.type.label,color=LocalYohaku.current.muted)}
                YMenuButton(word("${c.name} 的更多操作","${c.name} のその他の操作"),listOfNotNull(
                    YMenuItem(word("编辑","編集"),"finance-edit-contract-${c.id}",enabled=!busy){movementTarget=c.id;movement=if(c.fundingEventId==null)"opening"else "borrow"}.takeIf{editable},
                    YMenuItem(word("关联计划","プランを関連付け"),"finance-relink-contract-${c.id}",enabled=!busy){link()}.takeIf{linked}).ifEmpty{return@Row},Modifier.testTag("finance-contract-menu-${c.id}"))
            }
            FinancialContractFacts(s,finance,c)
            if(savedContract==c.id&&createdPlan!=null&&finance.contractPlans.none{it.planId==createdPlan&&it.contractId==c.id})YText(word("计划已保存，还没关联到这份合同","プランは保存済みですが、この契約に未関連です"),12,color=LocalYohaku.current.accent)
            val funding=c.fundingEventId?.let{id->s.events.firstOrNull{it.id==id}}
            if(funding?.deletedAt!=null)YText(word("借入记录在回收站，合同和还款仍保留。","借入記録はごみ箱にあります。契約と返済は残っています。"),12,color=LocalYohaku.current.warm)
            YActionRow {
                YButton(word("还款","返済する"),{movementTarget=c.id;movement="repay-contract"},Modifier.testTag("finance-repay-contract-${c.id}"),enabled=!busy)
                if(!linked)YButton(word("关联计划","プランを関連付け"),{link()},Modifier.testTag("finance-link-contract-${c.id}"),enabled=!busy)
            }
        }}
    }else if(tab=="manage/records") {
        YButton(word("记录还款","返済を記録"),{movementTarget=null;movement="repay-unassigned"},Modifier.fillMaxWidth().testTag("finance-add-repayment"),primary=true,enabled=!busy)
        val unallocated=s.repaymentPrincipalNeedingAllocation(finance,account.id)
        if(unallocated!=0L)YText(word("已还本金中未分配：","返済元金の未割当て：")+Money(currency,unallocated).display(),12,color=LocalYohaku.current.warm)
        if(s.repayments.none{it.debtAccountId==account.id&&it.eventId in s.visibleById})YEmpty(word("还没有还款记录","返済の記録はまだありません"),inline=true)
        s.repayments.filter{it.debtAccountId==account.id}.mapNotNull{p->s.visibleEvents.firstOrNull{it.id==p.eventId}?.let{it to p}}.sortedByDescending{it.first.date}.forEach{(e,p)->
            var open by rememberSaveable(e.id){mutableStateOf(false)}
            val state=if(p.legacyPending||p.principalMinor==null)word("欠款未减","残債未反映")else word("已减欠款","残債に反映済み")
            YDisclosure(e.date+" · "+s.accountMoney(e).display(),open,{open=!open},toggleTag="finance-repayment-${e.id}",summary=state){
                FinancialRepaymentFacts(s,e,p,vm)
                YButton(word("编辑","編集"),{movementTarget=e.id;movement="repay-edit"},Modifier.testTag("finance-edit-repayment-${e.id}"),enabled=!busy)
            }
        }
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
        if(choosing)YSheet(word("更改哪一笔？","どの支払を変更しますか？"),{choosing=false}){
            candidates.forEach{row->
                FinancialCompactRow(row.plan.name,listOf(row).cashLabel(currency),md(row.bill.date),"finance-compare-candidate-${row.plan.id}"){
                    choosing=false;arrangementPlan=row.plan.id
                }
            }
        }
        val drafts by remember(s.book.id,account.id){vm.repository.db.financialDao().drafts(s.book.id,account.id)}.collectAsStateWithLifecycle(emptyList())
        val pages=listOfNotNull("contracts".takeIf{account.type==AccountType.LOAN.name},"records","rules","limits","history","drafts".takeIf{drafts.isNotEmpty()})
        pages.forEach{id->FinancialDirectoryRow(id,financialTaskLabel("manage/$id")+if(id=="drafts")" · ${drafts.size}"else ""){navigate("manage/$id")}}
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
        FinancialDirectoryRow("history-rules",word("计算规则的修改","計算条件の変更")){history=true;navigate("rules",returnTo="manage/history")}
        FinancialDirectoryRow("history-limits",word("额度设置的修改","利用枠設定の変更")){navigate("limits",returnTo="manage/history")}
        PlanGroups(finance.plans.filter{it.accountId==account.id&&it.listedAsPlan}){plan->
            FinancialDirectoryRow("history-plan",plan.name,"finance-plan-history-${plan.id}"){planHistory=plan.id}
        }
    }else if(tab=="plans") {
        val plans=finance.plans.filter{it.accountId==account.id&&it.active&&it.listedAsPlan}
        if(selectedPlan==null) {
            YButton(word("添加还款安排","返済予定を追加"),{addArrangement=true},Modifier.testTag("finance-add-arrangement"),primary=true,enabled=!busy)
            if(plans.isEmpty())YEmpty(word("暂无期初、分期或循环计划","期首・分割・リボの予定はありません"))
            PlanGroups(plans){plan->FinancialPlanSummary(s,finance,plan,vm,{selectedPlan=plan.id})}
            val archived=finance.plans.filter{it.accountId==account.id&&!it.active&&it.origin!="POOL_MEMBER"&&it.listedAsPlan}
            if(archived.isNotEmpty())YDisclosure(word("已替换的计划","置き換え済みの予定"),archivedPlans,{archivedPlans=!archivedPlans},toggleTag="finance-archived-open",summary=archived.size.toString()){
                archived.forEach{p->FinancialCompactRow(p.name,"",financeLabel(p.mode),"finance-archived-${p.id}"){selectedPlan=p.id}}
            }
        } else finance.plans.firstOrNull{it.id==selectedPlan}?.let{plan->
            val bill=finance.bills.firstOrNull{it.id==selectedPeriod&&it.planId==plan.id}
            if(bill!=null)StatementEvidenceLink(vm,StatementImportSeed(s.book.id,account.id,
                "",month=bill.date.take(7),paymentDate=bill.date,billId=bill.id))
            if(bill!=null)FinancialPlanPeriod(s,finance,plan,bill,vm,{movementTarget=it;movement="repay-bill"},{confirming=it},onRecord,onPayment={movementTarget=it.id;movement="repay-edit"},onPlan={planReturn=periodReturn?:planReturn;periodReturn=null;selectedPeriod=null},onCompare={arrangementPlan=plan.id},onHistory={planHistory=plan.id},onReconcile={reconciliationPlan=it},onRecalculate={recalculate(plan)})
            else FinancialPlanDetail(s,finance,plan,vm,{selectedPeriod=it},{planHistory=it},{poolPaymentPlan=it},{arrangementPlan=it},
                {recalculate(plan)},{reconciliationParents=emptyList();reconciliationPlan=it})
        }
    }

    resume?.let{context->FinancialDraftResume(s,account,finance,context,vm,{resumedDraft=null},{openAdjustmentDraft(it)},{bill->
        resumedDraft=null
        if(context.kind=="POOL")poolBillReturn=context.targetId.orEmpty() else if(context.kind=="ARRANGEMENT_REVIEW")reconciliationReturn=context.targetId
        confirming=bill
    },{parent->reconciliationParents=listOfNotNull(context.targetId);resumedDraft=null;reconciliationPlan=parent},onPlanSaved={id,contract->planSaved(id,contract)},onPool={id->batchPoolReturn=context.targetId;resumedDraft=null;poolTarget=id.orEmpty()})}
    batchDate?.let{date->BatchRevolvingEditor(s,account,finance,date,vm,{batchDate=null},{id->batchPoolReturn=date;batchDate=null;poolTarget=id.orEmpty()})}
    poolTarget?.let{id->FinancialPoolEditor(s,account,finance,finance.plans.firstOrNull{it.id==id},vm,{poolTarget=null;batchDate=batchPoolReturn;batchPoolReturn=null;arrangementPlan=arrangementReturn;arrangementReturn=null;poolPaymentPlan=poolPaymentReturn;poolPaymentReturn=null},{bill->poolBillReturn=id;poolTarget=null;confirming=bill},onRule={poolTarget=null;navigate("rules",returnTo="plans");editMode=(if(account.type==AccountType.CREDIT.name)FinanceMode.REVOLVING else FinanceMode.CREDIT_LINE).name})}
    poolPaymentPlan?.let{id->finance.plans.firstOrNull{it.id==id&&it.active&&it.origin=="POOL"}?.let{plan->FinancialPoolPaymentEditor(s,account,finance,plan,vm,{poolPaymentPlan=null},{poolPaymentReturn=id;poolPaymentPlan=null;poolTarget=id},{bill->poolPaymentReturn=id;poolPaymentPlan=null;confirming=bill})}}
    reconciliationPlan?.let{id->finance.plans.firstOrNull{it.id==id}?.let{plan->FinancialReconciliationEditor(s,account,finance,plan,vm,{reconciliationPlan=reconciliationParents.lastOrNull();reconciliationParents=reconciliationParents.dropLast(1)},{bill->reconciliationReturn=id;reconciliationPlan=null;confirming=bill},{parent->reconciliationParents=reconciliationParents+id;reconciliationPlan=parent})}}
    arrangementPlan?.let{id->finance.plans.firstOrNull{it.id==id}?.let{FinancialArrangementEditor(s,account,finance,it,vm,{arrangementPlan=null},{pool->arrangementReturn=id;arrangementPlan=null;poolTarget=pool},{bill->arrangementReturn=id;arrangementPlan=null;confirming=bill},{arrangementPlan=null;recalculate(it)})}}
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
        onBill={id->debtReason=null;val b=finance.bills.first{it.id==id};navigate("plans/${b.planId}/$id");periodReturn="overview"},
        onContracts={debtReason=null;navigate("manage/contracts",returnTo="overview")},onAccount={debtReason=null;onAccount()})}
    if(addArrangement)FinancialAddArrangement({addArrangement=false;if(createContract!=null){contractLink=createContract;createContract=null}},{addArrangement=false;manual=true},{addArrangement=false;prediction=""},{addArrangement=false;poolTarget=finance.plans.firstOrNull{it.accountId==account.id&&it.active&&it.origin=="POOL"}?.id?:""},contract=createContract!=null)
    contractLink?.let{id->finance.contracts.firstOrNull{it.id==id}?.let{c->
        FinancialContractPlanPicker(s,finance,c,vm,createdPlan,{contractLink=null},{createContract=c.id;contractLink=null;addArrangement=true},
            {p->vm.execute(onSuccess={vm.haptic(Haptic.Done);contractLink=null;createdPlan=null}){vm.repository.linkFinancialContractPlan(s.book.id,c.id,p)}})
    }}
    prediction?.let{id->FinancialPredictionEditor(s,account,finance,if(id.isEmpty())null else finance.plans.first{it.id==id},vm,{prediction=null;if(createContract!=null){contractLink=createContract;createContract=null}},finance.contracts.firstOrNull{it.id==createContract},{id,contract->planSaved(id,contract)})}
    if(manual)ManualFinancialPlanEditor(s,account,vm,{openingBill=false;manual=false;if(createContract!=null){contractLink=createContract;createContract=null}},finance.contracts.firstOrNull{it.id==createContract},{id,contract->planSaved(id,contract)},opening=openingBill)
    confirming?.let{id->finance.bills.firstOrNull{it.id==id}?.let{FinancialBillConfirmationEditor(s,account.id,it,currency,vm,{confirming=null;if(poolBillReturn!=null){poolTarget=poolBillReturn;poolBillReturn=null}else{arrangementPlan=arrangementReturn;arrangementReturn=null;poolPaymentPlan=poolPaymentReturn;poolPaymentReturn=null;reconciliationPlan=reconciliationReturn;reconciliationReturn=null}})}}
        }
        }
        }
    }
}

@Composable internal fun FinancialBillFacts(bill:FinancialBillEntity,currency:Currency,showAmountStatus:Boolean=true) {
    val t=LocalYohaku.current
    YText(word("第${bill.number}期","第${bill.number}回")+" · "+bill.date,t.type.body,number=true)
    if(showAmountStatus)YText(if(bill.confirmed)word("平台已确认","返済先が確定")else word("预测","予測"),t.type.label,color=t.accent)
    FinancialBillAmounts(bill,currency)
}

@Composable internal fun FinancialBillAmounts(bill:FinancialBillEntity,currency:Currency) {
    val unknown=word("未知","不明")
    fun money(value:Long?)=value?.let{Money(currency,it).display()}
    RecordFacts(listOfNotNull(word("合计","合計") to (if(bill.hasUnknownPredictedFee())word("未知（手续费没填）","不明（手数料未入力）")else Money(currency,bill.totalMinor).display()),
        word("本金","元金") to (money(bill.principalMinor)?:unknown),word("息费","利息・手数料") to (money(bill.feeMinor)?:unknown),
        bill.predictedTotalMinor?.takeIf{bill.confirmed}?.let{word("原来的预测","元の予測") to (if(bill.predictedFeeWasUnknown())unknown else money(it))+bill.predictedDate?.let{d->" · "+d}.orEmpty()}))
}

/** A deferred purchase with no reported fee has only a principal estimate, not a bill total. */
internal fun FinancialBillEntity.confirmationDraft(currency:Currency):KnownBillDraft {
    fun amount(value:Long?)=value?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()
    val unknownFee=hasUnknownPredictedFee()
    return KnownBillDraft(date,amount(totalMinor.takeUnless{unknownFee}),amount(principalMinor),amount(feeMinor.takeUnless{unknownFee}),paymentAccountId)
}

internal fun KnownBillDraft.withConfirmationTotal(currency:Currency):KnownBillDraft {
    if(total.isNotBlank())return this
    val principalMinor=principal.minorOrNull(currency)?:return this
    val feeMinor=fee.minorOrNull(currency)?:return this
    if(principalMinor>Long.MAX_VALUE-feeMinor)return this
    return copy(total=Money(currency,principalMinor+feeMinor).decimal.toPlainString())
}

@Composable internal fun FinancialBillConfirmationEditor(s:BookSnapshot,accountId:String,bill:FinancialBillEntity,currency:Currency,vm:AppViewModel,onClose:()->Unit,initial:KnownBillDraft?=null) {
    FinancialDraftHost(s,FinancialDraftContext("BILL",accountId,billId=bill.id),vm,onClose){FinancialBillConfirmationEditorContent(s,bill,currency,vm,onClose,initial)}
}

@Composable private fun FinancialBillConfirmationEditorContent(s:BookSnapshot,bill:FinancialBillEntity,currency:Currency,vm:AppViewModel,onClose:()->Unit,initial:KnownBillDraft?) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    var encoded by financialField("encoded"){vm.repository.json.encodeToString(initial?:bill.confirmationDraft(currency))}
    val draft=remember(encoded){vm.repository.json.decodeFromString<KnownBillDraft>(encoded)}
    val targets=remember{FormTargets()}
    val edit=targets.returnToField{vm.financialBillReview.value=null}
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
            @Composable fun change(before:Long?,after:Long?)=if(before==after)financialAmount(currency,after)else financialAmount(currency,before)+" → "+financialAmount(currency,after)
            YText(word("第${r.bill.number}期","第${r.bill.number}回")+" · "+if(r.original.date==r.bill.date)r.bill.date else r.original.date+" → "+r.bill.date,t.type.body,number=true)
            val total=change(r.original.totalMinor.takeUnless{r.original.hasUnknownPredictedFee()},r.bill.totalMinor)
            YText(total,t.type.section+4,Modifier.testTag("finance-bill-total"),number=true)
            val unset=word("未定","未定")
            fun bank(id:String?)=s.accounts.firstOrNull{it.id==id}?.name?:unset
            RecordFacts(listOfNotNull((word("扣掉已还后的待付","返済済みを引いた未払額") to change(beforeOutstanding.knownTotalMinor,afterOutstanding.knownTotalMinor)).takeIf{paid&&beforeOutstanding.knownTotalMinor!=afterOutstanding.knownTotalMinor},
                (word("本金","元金") to financialAmount(currency,r.original.principalMinor)+" → "+financialAmount(currency,r.bill.principalMinor)).takeIf{r.original.principalMinor!=r.bill.principalMinor},
                (word("息费","利息・手数料") to financialAmount(currency,r.original.feeMinor)+" → "+financialAmount(currency,r.bill.feeMinor)).takeIf{r.original.feeMinor!=r.bill.feeMinor},
                (word("付款账户","引落口座") to bank(r.original.paymentAccountId)+" → "+bank(r.bill.paymentAccountId)).takeIf{r.original.paymentAccountId!=r.bill.paymentAccountId}))
            if(paid&&afterOutstanding.totalMinor<0)ReviewWarning(word("改后会多付 ${Money(currency,-afterOutstanding.totalMinor).display()}。已经付的钱不会撤销，请另外核对退款或抵扣。","変更後は ${Money(currency,-afterOutstanding.totalMinor).display()} の過払いになります。支払済みの分は取り消されないため、返金・充当を別途確認してください。"))
            ConfirmationImpactFacts(r.kind,r.periods,r.issues-"plan.retainedBillExceedsPrincipal",r.retainedFacts,currency){code->
                when(code) {
                    "plan.confirmedPrincipal","plan.overduePrincipal"->if(r.bill.principalMinor==null)({edit("principal-${draft.calendarId}")})else null
                    "plan.clearedExceedsBill"->{ {edit("principal-${draft.calendarId}")} }
                    "plan.billBeforeSource","plan.paymentBeforeAccrualEnd","plan.billDateOrder"->{ {edit("date-${draft.calendarId}")} }
                    else->null
                }
            }
            FinancialFullDetails("finance-bill-basis",word("查看完整依据","根拠をすべて見る")) {
                YStatusTag(word("保存后为平台已确认","保存後に返済先の確定額として記録"))
                FinancialBillFacts(r.bill,currency,showAmountStatus=false)
                RecordFacts(listOfNotNull(
                    word("付款账户","引落口座") to bank(r.bill.paymentAccountId),
                    (word("已还本金","返済元金") to financialAmount(currency,beforeOutstanding.paidPrincipalMinor)).takeIf{paid},
                    (word("已付息费","支払済み利息・手数料") to financialAmount(currency,beforeOutstanding.paidFeeMinor)).takeIf{paid},
                    (word("扣掉已还后的待付","返済済みを引いた未払額") to financialAmount(currency,afterOutstanding.knownTotalMinor)).takeIf{paid}
                ))
            }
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
        val input=draft.withConfirmationTotal(currency)
        val split=listOf(input).splits(currency).single()
        val gaps=periodGaps(listOf(input),listOf(split),null,null,currency)
        KnownBillFields(s,draft,{encoded=vm.repository.json.edited(encoded,it)},date,{date=it},"finance-actual",split,currency,targets,
            totalPlaceholder=if(input.total.isNotBlank())splitPlaceholder(input.total.minorOrNull(currency),currency,required=true)
                else if(split.principal!=null)word("填写本期金额或息费","今回の金額または利息・手数料を入力")else null)
        SheetDock{Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            FormGapHint(gaps,targets)
            YButton(word("预览","確認する"),{vm.execute{vm.financialReviewRefreshed.value=false;vm.financialBillReview.value=vm.repository.previewFinancialBillConfirmation(s.book.id,bill.id,input.input(currency,split))}},Modifier.fillMaxWidth().testTag("finance-bill-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
        }}
    }
}

@Composable internal fun ConfirmationImpactFacts(kind:String,periods:List<ConfirmationPeriodImpact>,issues:List<String>,retained:List<ConfirmationRetainedFact>,currency:Currency,actions:FinancialIssueActions={null}) {
    fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:"—"
    FinancialIssueRow(kind,size=15,warning=kind.startsWith("plan."),onFix=actions(kind))
    if(kind=="rule.impact"){
        RuleImpactRows(periods,issues,retained,currency,actions)
        return
    }
    issues.filter{it!=kind}.forEach{FinancialIssueRow(it,confirmationReason(it),12,onFix=actions(it))}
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
    return if(issue!=null)planImpactIssue(issue)else if(code.startsWith("CARD_"))attentionLabel(code)else financialIssueTitle(code)
}
