package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import java.time.YearMonth

@Serializable private data class PredictionPeriodDraft(override val date:String,override val start:String,override val end:String,val override:Boolean=false,val principal:String="",val fee:String="",val calendarId:String=java.util.UUID.randomUUID().toString(),override val typed:Set<String> = emptySet()):DatedPeriod
private data class PredictionSource(val id:String?,val mode:String)

@Composable internal fun FinancialPredictionEditor(s:BookSnapshot,account:AccountEntity,finance:FinancialGraph,old:FinancialPlanEntity?,vm:AppViewModel,onClose:()->Unit,contract:DebtContractEntity?=null,onSaved:((String,String?)->Unit)?=null) {
    FinancialDraftHost(s,FinancialDraftContext("PREDICTION",account.id,targetId=old?.id),vm,onClose){FinancialPredictionEditorContent(s,account,finance,old,vm,onClose,contract,onSaved)}
}

@Composable private fun FinancialPredictionEditorContent(s:BookSnapshot,account:AccountEntity,finance:FinancialGraph,old:FinancialPlanEntity?,vm:AppViewModel,onClose:()->Unit,contract:DebtContractEntity?=null,onSaved:((String,String?)->Unit)?=null) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val contractId by financialField<String?>("contractId"){if(draftSession.resumed)null else contract?.id}
    val sourceContract=s.contracts.firstOrNull{it.id==contractId}
    val currency=Currency.valueOf(account.currency)
    val saved=remember(old?.id){old?.termsJson?.let{vm.repository.json.decodeFromString<FinancialPredictionInput>(it)}}
    val incoming=finance.currentArrangements.firstOrNull{it.targetPlanId==old?.id}
    val existingBills=finance.bills.filter{it.planId==old?.id&&it.active}.sortedBy{it.number}
    val today=LocalDate.now(vm.repository.clock).toString()
    val initialStart=incoming?.effectiveDate?:saved?.terms?.agreementDate?:old?.sourceEventId?.let{id->s.events.firstOrNull{it.id==id}?.date}?:sourceContract?.date?:account.openingDate
    var name by financialField("name"){old?.name.orEmpty()}
    var mode by financialField("mode"){old?.mode?:sourceContract?.mode?:if(account.type==AccountType.CREDIT.name)FinanceMode.SINGLE.name else FinanceMode.FIXED_LOAN.name}
    var source by financialField("source"){if(if(old!=null)old.sourceEventId!=null else sourceContract?.let{it.fundingEventId!=null}!=false)"EVENT"else"OPENING"}
    var eventId by financialField("eventId"){old?.sourceEventId?:sourceContract?.fundingEventId}
    var principal by financialField("principal"){(old?.principalMinor?:sourceContract?.takeIf{it.fundingEventId==null}?.principalMinor)?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()}
    var agreement by financialField("agreement"){initialStart}
    var count by financialField("count"){saved?.terms?.paymentDates?.size?.toString()?:existingBills.size.takeIf{it>0}?.toString().orEmpty()}
    var firstPeriod by financialField("firstPeriod"){saved?.terms?.firstPeriodNumber?.toString().orEmpty()}
    var remainingFee by financialField("remainingFee"){saved?.terms?.remainingFeeMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()}
    var bank by financialField("bank"){saved?.paymentAccountId?:existingBills.firstOrNull()?.paymentAccountId}
    var bankTyped by financialField("bankTyped"){old!=null}
    var firstDate by financialField("firstDate"){saved?.terms?.paymentDates?.firstOrNull()?:existingBills.firstOrNull()?.date?:today}
    var firstEnd by financialField("firstEnd"){saved?.terms?.accrualWindows?.firstOrNull()?.end?:today}
    // Changing the purchase or method only moves the dates nobody has set by hand.
    var firstDateTyped by financialField("firstDateTyped"){old!=null}
    var firstEndTyped by financialField("firstEndTyped"){old!=null}
    fun ruleFor(date:String)=finance.rules.filter{it.accountId==account.id&&it.mode==mode&&it.effectiveFrom<=date}.maxWithOrNull(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenBy{it.version})?.definition()
    var encoded by financialField("encoded"){
        val auto=saved?.terms?.let{monthlyCandidates(it.paymentDates.size,LocalDate.parse(it.agreementDate),LocalDate.parse(firstDate),LocalDate.parse(firstEnd),ruleFor(it.agreementDate),FinanceMode.valueOf(mode))}.orEmpty()
        vm.repository.json.encodeToString(saved?.terms?.paymentDates?.mapIndexed{i,date->val w=saved.terms.accrualWindows.getOrNull(i);val o=saved.terms.overrides.firstOrNull{it.number==i+1}
        PredictionPeriodDraft(date,w?.start?:initialStart,w?.end?:date,o!=null,o?.principalMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty(),o?.feeMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty(),typed=handSetDates(date,w,auto[i]))}.orEmpty())}
    val rows=remember(encoded){vm.repository.json.decodeFromString<List<PredictionPeriodDraft>>(encoded)}
    // This is a fresh user confirmation, not a resumable draft field.
    var arrangementConfirmed by remember{mutableStateOf(if(old!=null)true else null)}
    var calendar by remember{mutableStateOf<YDateSelection?>(null)}
    val event=if(source=="EVENT")s.visibleById[eventId]else null
    val baseDate=if(source=="EVENT"&&incoming==null)event?.date else agreement
    val activeMode=FinanceMode.valueOf(mode)
    val revolving=activeMode in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review by vm.financialPredictionReview.collectAsStateWithLifecycle()
    var refreshed by remember{mutableStateOf(false)}
    var openingDate by remember(old?.id){mutableStateOf<String?>(null)}
    if(openingDate!=null){
        OpeningCorrectionSheet(s,finance,openingCheck(account,null,finance,openingDate),vm){
            openingDate=null
            if(draftSession.consumed)onClose()
        }
        return
    }
    val activeReview=review?.takeIf{it.plan.bookId==s.book.id&&it.plan.accountId==account.id}
    val t=LocalYohaku.current
    val targets=remember{FormTargets()}
    var dropping by remember{mutableStateOf(false)}
    var switching by remember{mutableStateOf<PredictionSource?>(null)}
    val scheduleOpen=rememberSaveable{mutableStateOf(false)}
    fun periodCount()=if(mode==FinanceMode.SINGLE.name)1 else count.periodCount()
    fun reschedule(release:(Int,String)->Boolean={_,_->false}) {
        val current=vm.repository.json.decodeFromString<List<PredictionPeriodDraft>>(encoded)
        val start=(if(source=="EVENT"&&incoming==null)s.visibleById[eventId]?.date else agreement)?:return
        val dates=monthlyCandidates(schedulePeriods(periodCount(),current.size),LocalDate.parse(start),LocalDate.parse(firstDate),LocalDate.parse(firstEnd),ruleFor(start),FinanceMode.valueOf(mode))
        encoded=vm.repository.json.encodeToString(mergeSchedule(current,dates,release){row,date,window,typed->
            row?.copy(date=date,start=window.start,end=window.end,typed=typed)?:PredictionPeriodDraft(date,window.start,window.end)})
        calendar=null
    }
    fun suggestDates(date:String) {
        // A method without its own rule still follows the account's billing days.
        val rule=ruleFor(date)?:finance.storedRules.billingBase(account.id,date)?.definition()
        val billing=rule?.billing?.takeIf{it.issues().isEmpty()}
        val dates=billing?.let{billingDates(LocalDate.parse(date),it)}
        val chosen=s.visibleById[eventId]?.takeIf{source=="EVENT"&&it.date==date}
        // A purchase listed by another period's original starts there.
        val month=chosen?.cardBillingMonth?.let(YearMonth::parse)
        if(!firstDateTyped)firstDate=(if(billing==null||dates==null)today
            else if(mode==FinanceMode.SINGLE.name&&chosen!=null)runCatching{recordedSinglePaymentDate(chosen,rule)}.getOrDefault(dates.paymentDate)
            else month?.let{billing.paymentCandidate(dayInMonth(it.plusMonths(requireNotNull(billing.paymentMonthOffset).toLong()),requireNotNull(billing.paymentDay)))}?:dates.paymentDate).toString()
        if(!firstEndTyped)firstEnd=(if(billing==null||dates==null)today else month?.let{dayInMonth(it,requireNotNull(billing.closingDay))}?:dates.closingDate).toString()
        if(!bankTyped)bank=billing?.paymentAccountId
    }
    val selectedSource=if(source=="OPENING")"OPENING" else eventId
    val selectedContract=sourceContract?.takeIf{(it.fundingEventId?:"OPENING")==selectedSource}
    fun changeSource(next:PredictionSource,keepAmounts:Boolean) {
        switching=null
        firstDateTyped=false;firstEndTyped=false;bankTyped=false
        arrangementConfirmed=null
        source=if(next.id=="OPENING")"OPENING" else "EVENT"
        eventId=next.id.takeIf{source=="EVENT"}
        mode=next.mode
        agreement=s.visibleById[eventId]?.date?:sourceContract?.takeIf{source=="OPENING"&&it.fundingEventId==null}?.date?:account.openingDate
        if(!keepAmounts)encoded="[]"
        if(next.id==null){bank=null;firstDate=today;firstEnd=today;calendar=null;return}
        suggestDates(agreement)
        reschedule{_,_->true}
    }
    fun chooseSource(id:String?) {
        if(id==selectedSource)return
        val chosen=s.visibleById[id]
        val nextMode=if(chosen!=null)s.contracts.firstOrNull{it.fundingEventId==id}?.mode?:chosen.cardPaymentMode
            else sourceContract?.takeIf{it.fundingEventId==null&&id=="OPENING"}?.mode
        val next=PredictionSource(id,nextMode?:mode)
        if(rows.any{it.principal.isNotBlank()||it.fee.isNotBlank()})switching=next else changeSource(next,false)
    }
    LaunchedEffect(Unit){if(encoded=="[]"&&source=="EVENT"&&eventId!=null)draftSession.initialize{suggestDates(agreement);reschedule()}}
    val periods=periodCount()?.let(rows::take).orEmpty()
    // Platform amounts and leftover fees typed for an instalment plan do not follow it into another method.
    val overriding=old!=null||activeMode==FinanceMode.INSTALLMENT
    val feeKnown=source=="OPENING"&&activeMode==FinanceMode.INSTALLMENT
    val dropped=rows.withIndex().filter{(i,p)->p.override&&(i>=periods.size||!overriding)}.map{it.index+1}
    val autoName=selectedContract?.name?:(event?.merchant?.ifBlank{event.note}).orEmpty().ifBlank{account.name}+" · "+financeLabel(mode)
    val gaps=buildList {
        if(source=="EVENT"&&event==null)add(FormGap("source",word("为哪笔钱做计划","どの金額のプランか")))
        if(arrangementConfirmed==null)add(FormGap("confirmed",word("平台是否已经这样安排","返済先で適用済みか")))
        if(source=="OPENING"&&(principal.minorOrNull(currency)?:0)<=0)add(FormGap("principal",word("还剩多少本金","残りの元金")))
        if(periodCount()==null)add(FormGap("count",word("期数","回数")))
        if(source=="OPENING"&&activeMode!=FinanceMode.SINGLE&&(firstPeriod.toIntOrNull()?:0)<=0)add(FormGap("count",word("从原合同第几期起","元の契約の何回目からか")))
        if(overriding)periods.forEachIndexed{i,p->if(p.override&&(p.principal.minorOrNull(currency)==null||p.fee.minorOrNull(currency)==null))add(FormGap("prediction-period-$i",word("第${i+1}期的平台金额","第${i+1}回の返済先金額")))}
    }
    fun preview() {
        encoded=vm.repository.json.encodeToString(if(overriding)periods else periods.map{it.copy(override=false,principal="",fee="")})
        vm.execute {
            val terms=(saved?.terms?:FinancialScheduleTerms(agreement,emptyList())).copy(
                agreementDate=requireNotNull(baseDate),paymentDates=periods.map{it.date},accrualWindows=if(revolving)periods.map{AccrualWindow(it.start,it.end)}else emptyList(),
                overrides=periods.mapIndexedNotNull{i,p->if(overriding&&p.override)PeriodOverride(i+1,Money.parse(p.principal,currency).minor,Money.parse(p.fee,currency).minor)else null},
                firstPeriodNumber=when {
                    activeMode==FinanceMode.SINGLE->1
                    source=="EVENT"->saved?.terms?.firstPeriodNumber?:1
                    else->firstPeriod.toInt()
                },remainingFeeMinor=remainingFee.takeIf{(old!=null||feeKnown)&&it.isNotBlank()}?.let{Money.parse(it,currency).minor})
            val input=FinancialPredictionInput(account.id,name.ifBlank{autoName},activeMode,terms,eventId.takeIf{source=="EVENT"},if(source=="OPENING")Money.parse(principal,currency).minor else null,bank,old?.id,true)
            refreshed=false;vm.financialReviewRefreshed.value=false;vm.financialPredictionReview.value=vm.repository.previewFinancialPrediction(s.book.id,input)
        }
    }
    val moreOpen=rememberSaveable{mutableStateOf(false)}
    val editIssue=targets.returnToField{target->
        vm.financialPredictionReview.value=null
        if(target.startsWith("date-"))scheduleOpen.value=true
        if(target=="agreement"||target=="fees")moreOpen.value=true
    }
    val fixes:FinancialIssueActions={code->
        val target=when(code) {
            "plan.clearingBeforeSource"->"agreement".takeIf{source=="OPENING"}
            "plan.accrualBeforeAgreement"->"date-"+periods.indexOfFirst{it.start<baseDate.orEmpty()}.coerceAtLeast(0)
            "plan.paymentBeforeAccrualEnd"->"date-"+periods.indexOfFirst{it.date<it.end}.coerceAtLeast(0)
            "plan.billBeforeSource","prediction.dates"->"date-0"
            "plan.billDateOrder"->"date-"+(1..periods.lastIndex).firstOrNull{periods[it].date<=periods[it-1].date}.let{it?:0}
            "plan.overlappingIntervals"->"date-"+(1..periods.lastIndex).firstOrNull{periods[it].start<=periods[it-1].end}.let{it?:0}
            "prediction.openingPrincipal","plan.clearedExceedsSource"->"principal".takeIf{source=="OPENING"}
            "prediction.firstPeriodNumber"->"count".takeIf{source=="OPENING"&&activeMode!=FinanceMode.SINGLE}
            "plan.remainingFees"->"fees".takeIf{feeKnown}
            "billing.paymentAccount","pool.paymentAccount"->"bank"
            else->null
        }
        target?.let{field->{editIssue(field)}}
    }
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState()
    LaunchedEffect(activeReview){if(activeReview!=null)reviewScroll.scrollTo(0)}
    FinancialFlow(word("按利率和期数算","利率と回数から計算"),step=if(activeReview!=null)1 else 0,
        showActions=arrangementConfirmed!=false,showSteps=arrangementConfirmed!=false,
        onClose={vm.financialPredictionReview.value=null;onClose()},onBack={vm.financialPredictionReview.value=null},
        scrollState=if(activeReview!=null)reviewScroll else formScroll,actions={
            if(activeReview!=null)FinancialPredictionReviewActions(activeReview,vm,
                onSaved={if(onSaved!=null)onSaved(activeReview.plan.id,selectedContract?.id)else onClose()},
                onStale={vm.financialPredictionReview.value=null;refreshed=true;vm.financialReviewRefreshed.value=true})
            else {
                FormGapHint(gaps,targets){if(it.startsWith("prediction-period-"))scheduleOpen.value=true}
                YButton(word("预览","確認する"),{if(dropped.isEmpty())preview()else dropping=true},Modifier.testTag("prediction-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
            }
        }) {
        if(activeReview!=null)FinancialPredictionReviewContent(activeReview,vm,fixes){date->
            vm.financialPredictionReview.value=null
            openingDate=date
        }else {
        FinancialDraftNotice()
        if(refreshed)FinanceRefreshed()
        if(contract!=null&&contractId!=contract.id)ReviewWarning(word("打开的是以前的草稿，没有套用这份合同。要新建，请先完成或删除草稿。","以前の下書きを開いています。この契約の内容は反映していません。新しく作るには、下書きを完了または削除してください。"))
        if(old==null) {
            val sources=s.visibleEvents.filter{e->e.accountId==account.id&&!e.historicalIncluded&&e.isFinancialSource(account)&&(e.id==eventId||finance.plans.none{it.active&&it.sourceEventId==e.id})}
            YSelect(word("为哪笔钱做计划","どの金額のプランか"),selectedSource,listOf(null to word("请选择","選択してください"),"OPENING" as String? to word("建账前已有的欠款","記帳前からの残債"))+
                sources.map{e->e.id as String? to md(e.date)+" · "+e.merchant.ifBlank{e.note}+" · "+s.accountMoney(e).display()},{chooseSource(it)},targets.at("source").testTag("prediction-source"))
        }
        if(old==null)Column(targets.at("confirmed"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            YText(word("这份安排是","この返済予定は"),t.type.label,color=t.muted)
            YRadioRow(word("平台已经这样安排","返済先ですでに適用中"),arrangementConfirmed==true,{arrangementConfirmed=true},Modifier.testTag("prediction-current-arrangement"))
            YRadioRow(word("只是想试算","試算したいだけ"),arrangementConfirmed==false,{arrangementConfirmed=false},Modifier.testTag("prediction-trial"))
            if(arrangementConfirmed==false)ReviewWarning(word("试算不在这里保存。先记下平台现在的计划，再到计划里选“更改付款方式 → 先算算看”。","試算はここでは保存できません。先に現在のプランを記録し、プランの「支払方法を変更 → 先に試算」を使ってください。"))
        }
        if(arrangementConfirmed==false)return@FinancialFlow
        PlanNameField(name,{name=it},"prediction-name",autoName)
        if(old==null) {
            val modes=(if(account.type==AccountType.CREDIT.name)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE)).filter{it !in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)||finance.plans.none{p->p.accountId==account.id&&p.active&&p.origin=="POOL"}}
            YSelect(word("还款方式","返済方式"),mode,modes.map{it.name to financeLabel(it.name)},{mode=it;baseDate?.let(::suggestDates);reschedule()},Modifier.testTag("prediction-mode"))
        }else YText(financeLabel(mode)+if(source=="EVENT")" · "+(event?.let{it.date+" · "+it.merchant+" · "+s.accountMoney(it).display()}?:word("原记录已删除，请先核对","元の記録が削除されています。先に確認してください"))else "",t.type.body,color=if(source=="EVENT"&&event==null)t.warm else t.muted)
        if(source=="EVENT"&&event!=null&&s.settlements.any{it.originalEventId==event.id&&it.confirmed})YStatusTag(word("退款会自动扣除","返金は自動で差し引きます"))
        if(source=="OPENING") {
            YField(word("还剩多少本金","残りの元金"),principal,{principal=it},targets.at("principal").testTag("prediction-principal"),numeric=true)
            if(finance.plans.any{it.active&&it.id!=old?.id&&it.accountId==account.id&&it.sourceEventId==null&&it.origin!="POOL"&&it.origin!="ARRANGEMENT"})YText(word("不要重复填写已在别的计划里的本金","ほかのプランに含まれる元金は入れないでください"),t.type.label,color=t.warm)
        }
        if(activeMode!=FinanceMode.SINGLE)Row(targets.at("count"),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            YField(word("分几期","回数"),count,{if(it!=count){count=it;reschedule()}},Modifier.weight(1f).testTag("prediction-count"),numeric=true)
            if(source=="OPENING")YField(word("从原合同第几期起","元の契約の何回目からか"),firstPeriod,{firstPeriod=it},Modifier.weight(1f).testTag("prediction-first-period"),numeric=true)
        }
        YDateFields(listOf(YDateField("firstDate",word("第一次付款日","初回支払日"),firstDate,upcoming=true)),calendar,{calendar=it},{_,v->firstDate=v;firstDateTyped=true;reschedule{i,field->i==0&&field=="date"}},group="first-date")
        YSelect(word("付款账户","引落口座"),bank,listOf(null to word("按规则","条件どおり"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to (it.name+" · "+it.currency)},{bank=it;bankTyped=true},targets.at("bank"),columns=2)
        ScheduleDisclosure(periods.map{it.date},"prediction-schedule","prediction-generate",{reschedule{_,_->true}},expanded=scheduleOpen) {
            periods.forEachIndexed{i,row->key(row.calendarId){Column(targets.at("date-$i").testTag("prediction-period-$i"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                fun change(edit:PredictionPeriodDraft.()->PredictionPeriodDraft){encoded=vm.repository.json.edited<List<PredictionPeriodDraft>>(encoded){now->now.mapIndexed{n,p->if(n==i)p.edit()else p}}}
                YText(word("第${i+1}期","第${i+1}回"),t.type.label,color=t.muted)
                YDateFields(listOfNotNull(YDateField("date",word("付款日","支払日"),row.date,upcoming=true),YDateField("start",word("计费开始","計算開始"),row.start).takeIf{revolving},YDateField("end",word("计费截止","計算終了"),row.end).takeIf{revolving}),calendar,{calendar=it},{field,value->
                    change{(if(field=="date")copy(date=value)else if(field=="start")copy(start=value)else copy(end=value)).copy(typed=typed+field)}
                },group="period-${row.calendarId}")
                if(activeMode==FinanceMode.INSTALLMENT) {
                    YToggle(word("用平台给的金额","返済先の金額を使う"),row.override,{change{copy(override=it)}})
                    if(row.override)Row(targets.at("prediction-period-$i"),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        YField(word("本金","元金"),row.principal,{change{copy(principal=it)}},Modifier.weight(1f),numeric=true)
                        YField(word("费用","手数料"),row.fee,{change{copy(fee=it)}},Modifier.weight(1f),numeric=true)
                    }
                }
            }}}
        }
        if(source=="OPENING"||revolving)FinancialFullDetails("prediction-more",word("更多条件","その他の条件"),if(feeKnown&&remainingFee.isBlank())word("剩余费用未填","残り手数料は未入力")else "",state=moreOpen) {
            if(feeKnown)FeeField(word("还剩多少费用","残りの手数料"),remainingFee,{remainingFee=it},targets.at("fees").testTag("prediction-remaining-fee"))
            Box(targets.at("agreement")){YDateFields(listOfNotNull(YDateField("agreement",word("合同日或建账日","契約日・記帳開始日"),agreement).takeIf{source!="EVENT"},YDateField("firstEnd",word("首次计费截止日","初回計算終了日"),firstEnd).takeIf{revolving}),calendar,{calendar=it},{i,v->if(i=="agreement"){agreement=v;reschedule()}else {firstEnd=v;firstEndTyped=true;reschedule{n,field->n==0&&field=="end"}}})}
        }
        }
    }
    switching?.let{next->
        YSheet(word("切换计划来源？","プランの対象を変更しますか？"),{switching=null}) {
            YText(word("付款日期会重新排定。清除后，原来逐期填写的本金和费用将丢失。","支払日を組み直します。金額を消すと、各回に入力した元金と手数料は失われます。"),t.type.body)
            if(next.id!=null&&next.mode==FinanceMode.INSTALLMENT.name)
                YButton(word("沿用逐期金额","各回の金額を引き継ぐ"),{changeSource(next,true)},Modifier.testTag("prediction-source-keep"))
            YButton(word("清除金额并切换","金額を消して変更"),{changeSource(next,false)},Modifier.testTag("prediction-source-clear"),danger=true)
        }
    }
    if(dropping)YSheet(if(overriding)word("移除后面几期？","後の回を削除しますか？")else word("移除已填的金额？","入力した金額を削除しますか？"),{dropping=false},danger=true) {
        val numbers=dropped.joinToString("、")
        YText(if(overriding)word("期数改为 ${periods.size} 期，第 $numbers 期已填的平台金额会被移除。","回数を ${periods.size} 回にすると、第 $numbers 回に入力した返済先の金額が削除されます。")
            else word("${financeLabel(mode)}不用平台的逐期金额，第 $numbers 期已填的会被移除。","${financeLabel(mode)}では各回の返済先金額を使わないため、第 $numbers 回に入力した金額が削除されます。"),t.type.body)
        YButton(word("移除并继续","削除して続ける"),{dropping=false;preview()},Modifier.testTag("prediction-drop-confirm"),primary=true,danger=true)
    }
}
