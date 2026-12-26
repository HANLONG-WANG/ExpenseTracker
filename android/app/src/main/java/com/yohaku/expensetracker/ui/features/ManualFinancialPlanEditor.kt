package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.LocalDate

@Serializable internal data class KnownBillDraft(override val date:String,override val total:String="",override val principal:String="",override val fee:String="",val paymentAccountId:String?=null,override val calendarId:String=java.util.UUID.randomUUID().toString(),val monthlyDay:Int?=null):StatedPeriod {
    fun input(currency:Currency,split:PeriodSplit)=KnownBillInput(date,Money.parse(total,currency).minor,split.principal,split.fee,paymentAccountId)

    // Keep the original day even when adding one period at a time across February.
    fun repeatMonthly(count:Int):List<KnownBillDraft> {
        val first=LocalDate.parse(date)
        val day=monthlyDay?:first.dayOfMonth
        return (1..count).map{copy(date=monthlyDate(first,it.toLong(),day).toString(),monthlyDay=day,calendarId=java.util.UUID.randomUUID().toString())}
    }
}

@Composable internal fun ManualFinancialPlanEditor(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,onClose:()->Unit,contract:DebtContractEntity?=null,onSaved:((String,String?)->Unit)?=null,opening:Boolean=false) {
    FinancialDraftHost(s,FinancialDraftContext("MANUAL",account.id,opening=opening),vm,onClose){ManualFinancialPlanEditorContent(s,account,vm,onClose,contract,onSaved)}
}

@Composable private fun ManualFinancialPlanEditorContent(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,onClose:()->Unit,contract:DebtContractEntity?=null,onSaved:((String,String?)->Unit)?=null) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val contractId by financialField<String?>("contractId"){if(draftSession.resumed)null else contract?.id}
    val sourceContract=s.contracts.firstOrNull{it.id==contractId}
    val currency=Currency.valueOf(account.currency)
    var name by financialField("name"){sourceContract?.name.orEmpty()}
    var mode by financialField("mode"){sourceContract?.mode?:if(account.type==AccountType.CREDIT.name)FinanceMode.SINGLE.name else FinanceMode.FIXED_LOAN.name}
    var origin by financialField("origin"){if(draftSession.context.opening)"OPENING" else if(sourceContract==null)"MANUAL"else if(sourceContract.fundingEventId==null)"OPENING"else "EVENT"}
    var sourceEvent by financialField<String?>("sourceEvent"){sourceContract?.fundingEventId}
    var principal by financialField("principal"){sourceContract?.principalMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()}
    // The amount last filled in from the chosen record; anything else in the field was typed.
    var filledPrincipal by financialField("filledPrincipal"){principal}
    var complete by financialField<Boolean?>("complete"){null}
    var encoded by financialField("encoded"){vm.repository.json.encodeToString(listOf(KnownBillDraft(LocalDate.now(vm.repository.clock).toString())))}
    val periods=remember(encoded){vm.repository.json.decodeFromString<List<KnownBillDraft>>(encoded)}
    fun edit(change:(List<KnownBillDraft>)->List<KnownBillDraft>){encoded=vm.repository.json.edited(encoded,change)}
    fun update(index:Int,change:KnownBillDraft.()->KnownBillDraft)=edit{rows->rows.mapIndexed{i,p->if(i==index)p.change()else p}}
    var bank by financialField<String?>("bank"){periods.first().paymentAccountId}
    var repeating by rememberSaveable{mutableStateOf(false)}
    var repeatTo by rememberSaveable{mutableStateOf("12")}
    var opened by rememberSaveable{mutableStateOf<String?>(null)}
    var activeDate by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review by vm.manualFinancialPlanReview.collectAsStateWithLifecycle()
    val r=review?.takeIf{it.plan.accountId==account.id&&it.plan.bookId==s.book.id}
    var selectAmount by remember(r){mutableStateOf<String?>(null)}
    fun extend(count:Int,select:Boolean=false)=edit{rows->
        val added=rows.last().repeatMonthly(count)
        selectAmount=if(select)added.single().calendarId else null
        rows+added
    }
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState()
    LaunchedEffect(r){if(r!=null)reviewScroll.scrollTo(0)}
    val t=LocalYohaku.current
    val targets=remember{FormTargets()}
    val event=s.visibleEvents.firstOrNull{it.id==sourceEvent&&origin=="EVENT"}
    val modeName=financeLabel(mode)
    val autoName=(event?.let{it.merchant.ifBlank{it.note}}?.ifBlank{null}?:account.name)+" "+modeName
    val planned=principal.minorOrNull(currency)
    val divided=planned?.takeIf{it>0}
    val splits=periods.splits(currency,divided,complete)
    val gaps=buildList {
        if(origin=="EVENT"&&event==null)add(FormGap("source",word("为哪笔钱做计划","どの金額のプランか")))
        if((planned?:0)<=0&&(complete==true||principal.isNotBlank()))add(FormGap("principal",word("总本金","元金の合計")))
        addAll(periodGaps(periods,splits,divided,complete,currency))
    }
    FinancialFlow(word("录入已知的还款计划","決まっている返済予定を入力"),step=if(r!=null)1 else 0,
        onClose={vm.manualFinancialPlanReview.value=null;onClose()},onBack={vm.manualFinancialPlanReview.value=null},
        scrollState=if(r!=null)reviewScroll else formScroll,actions={
            if(r!=null)ManualFinancialPlanReviewActions(r,vm){id->if(onSaved!=null)onSaved(id,contractId)else onClose()}else {
        FormGapHint(gaps,targets){it.gapPeriod()?.let{id->opened=id}}
        YButton(word("预览","確認する"),{
            val input=ManualFinancialPlanInput(account.id,name.ifBlank{autoName},FinanceMode.valueOf(mode),periods.mapIndexed{i,p->p.input(currency,splits[i])},planned,complete==true,origin=="OPENING",if(origin=="EVENT")sourceEvent else null)
            vm.execute {
                vm.financialReviewRefreshed.value=false
                vm.manualFinancialPlanReview.value=vm.repository.previewManualFinancialPlan(s.book.id,input)
            }
        },Modifier.testTag("finance-plan-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
            }
        }) {
        if(r!=null){ManualFinancialPlanReviewContent(r,vm);return@FinancialFlow}
        FinancialDraftNotice()
        if(contract!=null&&contractId!=contract.id)ReviewWarning(word("打开的是以前的草稿，没有套用这份合同。要新建，请先完成或删除草稿。","以前の下書きを開いています。この契約の内容は反映していません。新しく作るには、下書きを完了または削除してください。"))
        PlanNameField(name,{name=it},"finance-plan-name",autoName)
        val sources=s.visibleEvents.filter{it.isFinancialSource(account)}
        YSelect(word("为哪笔钱做计划","どの金額のプランか"),if(origin=="EVENT")sourceEvent else origin,
            listOf("MANUAL" as String? to word("其他（不关联记录）","その他（記録と関連付けない）"),"OPENING" as String? to word("建账前已有的欠款","記帳前からの残債"))+
                sources.map{it.id as String? to md(it.date)+" · "+it.merchant.ifBlank{it.note}+" · "+s.accountMoney(it).display()},
            {id->
                val picked=sources.firstOrNull{it.id==id}
                val own=sourceContract?.takeIf{it.fundingEventId==null&&id=="OPENING"}?.principalMinor
                val auto=(picked?.let(s::accountMoney)?:own?.let{Money(currency,it)})?.decimal?.toPlainString().orEmpty()
                origin=if(picked!=null)"EVENT"else requireNotNull(id);sourceEvent=picked?.id
                if(principal.isBlank()||principal==filledPrincipal)principal=auto
                filledPrincipal=auto
            },targets.at("source").testTag("finance-plan-source"))
        val modes=if(account.type==AccountType.CREDIT.name)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE)
        YSelect(word("还款方式","返済方式"),mode,modes.map{it.name to financeLabel(it.name)},{mode=it},Modifier.testTag("finance-plan-mode"))
        YField(word("总本金","元金の合計"),principal,{principal=it},targets.at("principal").testTag("finance-plan-principal"),numeric=true,placeholder=word("未知","不明"))
        YSelect(word("付款账户","引落口座"),bank,listOf(null to word("未定","未定"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to (it.name+" · "+it.currency)},
            {next->val old=bank;bank=next;edit{rows->rows.map{if(it.paymentAccountId==old)it.copy(paymentAccountId=next)else it}}},Modifier.testTag("finance-plan-bank"),columns=2)
        Column(verticalArrangement=Arrangement.spacedBy(if(t.id=="objects")8.dp else 2.dp)) {
            periods.forEachIndexed{i,p->key(p.calendarId) {
                val differs=p.paymentAccountId!=bank
                PeriodAmountRow(i+1,p,{update(i){copy(total=it)}},"finance-known-period-$i","finance-known-$i-total",opened==p.calendarId,{opened=if(opened==p.calendarId)null else p.calendarId},
                    targets,activeDate,{activeDate=it},{date->update(i){copy(date=date,monthlyDay=null)}},selectOnCreation=selectAmount==p.calendarId,
                    note=if(differs)s.accounts.firstOrNull{it.id==p.paymentAccountId}?.name?:word("账户未定","口座未定")else "") {
                    KnownBillDetails(s,p,{update(i,it)},"finance-known-$i",splits[i],currency,targets,principalRequired=complete==true)
                    if(periods.size>1)YLink(word("移除这一期","この回を削除"),{edit{rows->rows.filterIndexed{n,_->n!=i}}},Modifier.testTag("finance-known-$i-remove"),danger=true)
                }
            }}
            Row(horizontalArrangement=Arrangement.spacedBy(18.dp),verticalAlignment=Alignment.CenterVertically) {
                YLink(word("＋ 下一期","＋ 次の回"),{extend(1,select=true)},Modifier.testTag("finance-plan-add-period"),haptic=Haptic.Step)
                YLink(word("按月重复","毎月くり返す"),{repeating=!repeating},Modifier.testTag("finance-plan-repeat"))
            }
            if(repeating)Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Bottom) {
                YField(word("一共几期","全部で何回"),repeatTo,{repeatTo=it},Modifier.weight(1f).testTag("finance-plan-repeat-count"),numeric=true)
                val more=(repeatTo.periodCount()?:0)-periods.size
                YButton(if(more>0)word("再加 $more 期","あと $more 回追加")else word("再加几期","回を追加"),{extend(more);repeating=false},Modifier.testTag("finance-plan-repeat-apply"),enabled=more>0,inline=true)
            }
        }
        ScheduleEnd(complete,{complete=it},"finance-plan-complete")
    }
}

@Composable internal fun KnownBillFields(s:BookSnapshot,p:KnownBillDraft,onChange:(KnownBillDraft.()->KnownBillDraft)->Unit,activeDate:YDateSelection?,onDateOwner:(YDateSelection?)->Unit,tag:String,split:PeriodSplit,currency:Currency,targets:FormTargets,totalPlaceholder:String?=null) {
    YField(word("本期金额","今回の金額"),p.total,{onChange{copy(total=it)}},targets.at("total-${p.calendarId}").testTag("$tag-total"),numeric=true,placeholder=totalPlaceholder)
    Box(targets.at("date-${p.calendarId}")){YDateFields(listOf(YDateField("date",word("付款日","支払日"),p.date,upcoming=true)),activeDate,onDateOwner,{_,v->onChange{copy(date=v,monthlyDay=null)}},group="bill-${p.calendarId}")}
    KnownBillDetails(s,p,onChange,tag,split,currency,targets)
}

@Composable private fun KnownBillDetails(s:BookSnapshot,p:KnownBillDraft,onChange:(KnownBillDraft.()->KnownBillDraft)->Unit,tag:String,split:PeriodSplit,currency:Currency,targets:FormTargets,principalRequired:Boolean=false) {
    Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Bottom) {
        YField(word("其中本金","うち元金"),p.principal,{onChange{copy(principal=it)}},targets.at("principal-${p.calendarId}").weight(1f).testTag("$tag-principal"),numeric=true,placeholder=splitPlaceholder(split.principal,currency,principalRequired))
        YField(word("其中息费","うち利息・手数料"),p.fee,{onChange{copy(fee=it)}},targets.at("fee-${p.calendarId}").weight(1f).testTag("$tag-fee"),numeric=true,placeholder=splitPlaceholder(split.fee,currency))
    }
    YSelect(word("付款账户","引落口座"),p.paymentAccountId,listOf(null to word("未定","未定"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to (it.name+" · "+it.currency)},{onChange{copy(paymentAccountId=it)}},Modifier.testTag("$tag-bank"),columns=2)
}

@Composable private fun ManualFinancialPlanReviewContent(r:ManualFinancialPlanReview,vm:AppViewModel) {
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    val currency=Currency.valueOf(r.plan.currency)
    if(refreshed)FinanceRefreshed()
    FinancialPlanChangeSummary(r.plan.name,FinancialDisplayFacts.plan(null,r.plan,emptyList(),r.bills),currency)
    FinancialFullDetails { r.bills.forEach{FinancialBillFacts(it,currency)} }
}

@Composable private fun ManualFinancialPlanReviewActions(r:ManualFinancialPlanReview,vm:AppViewModel,onSaved:(String)->Unit) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    YButton(word("保存计划","プランを保存"),{var saved=false;vm.execute(onSuccess={if(saved)onSaved(r.plan.id)}) {
        saved=commitFinancialDraft(draftSession){vm.repository.commitManualFinancialPlan(r)}!=null
        if(saved)vm.manualFinancialPlanReview.value=null else {
            val input=ManualFinancialPlanInput(r.plan.accountId,r.plan.name,FinanceMode.valueOf(r.plan.mode),r.bills.map{KnownBillInput(it.date,it.totalMinor,it.principalMinor,it.feeMinor,it.paymentAccountId)},r.plan.principalMinor,r.plan.complete,r.plan.origin=="OPENING",r.plan.sourceEventId)
            vm.manualFinancialPlanReview.value=vm.repository.previewManualFinancialPlan(r.plan.bookId,input);vm.financialReviewRefreshed.value=true
        }
    }},Modifier.testTag("finance-plan-confirm"),primary=true,enabled=!busy)
}
