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
import java.time.*

@Serializable private data class ArrangementDateDraft(override val date:String,override val start:String,override val end:String,override val total:String="",override val principal:String="",override val fee:String="",override val calendarId:String=java.util.UUID.randomUUID().toString(),override val typed:Set<String> = emptySet()):DatedPeriod,StatedPeriod
@Serializable private data class PoolTransferDraft(val billId:String,val principal:String="",val cancelFee:String="")
@Serializable private data class ClearingMoveDraft(val allocationId:String,val destination:String?=null,val principal:String="0",val interest:String="0",val fee:String="0")

@Composable internal fun FinancialArrangementEditor(s:BookSnapshot,account:AccountEntity,finance:FinancialGraph,old:FinancialPlanEntity,vm:AppViewModel,onClose:()->Unit,onPoolReview:(String)->Unit,onPoolBill:(String)->Unit,onRecalculate:()->Unit) {
    FinancialDraftHost(s,FinancialDraftContext("ARRANGEMENT",account.id,targetId=old.id),vm,onClose){FinancialArrangementEditorContent(s,account,finance,old,vm,onClose,onPoolReview,onPoolBill,onRecalculate)}
}

@Composable private fun FinancialArrangementEditorContent(s:BookSnapshot,account:AccountEntity,finance:FinancialGraph,old:FinancialPlanEntity,vm:AppViewModel,onClose:()->Unit,onPoolReview:(String)->Unit,onPoolBill:(String)->Unit,onRecalculate:()->Unit) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val currency=Currency.valueOf(account.currency)
    val today=LocalDate.now(vm.repository.clock).toString()
    val defaultName=old.name+if(old.origin=="POOL")word(" · 分出安排","・分割した予定")else ""
    var name by financialField("name"){defaultName}
    var mode by financialField("mode"){if(account.type==AccountType.CREDIT.name)FinanceMode.INSTALLMENT.name else FinanceMode.FIXED_LOAN.name}
    var effective by financialField("effective"){today}
    var count by financialField("count"){""}
    var limitDirection by financialField("loanLimitDirection"){""}
    var firstPeriod by financialField("firstPeriod"){"1"}
    val nextDue=finance.bills.filter{it.planId==old.id&&it.active&&it.date>=today}.minOfOrNull{it.date}?:LocalDate.parse(today).plusMonths(1).toString()
    var firstDate by financialField("firstDate"){nextDue}
    // Changing the method only moves the dates nobody has set by hand.
    var firstDateTyped by financialField("firstDateTyped"){false}
    var firstEndTyped by financialField("firstEndTyped"){false}
    var singleDateBasis by financialField("singleDateBasis"){"RULE"}
    var singleMonth by financialField("singleMonth"){""}
    var firstEnd by financialField("firstEnd"){today}
    var bank by financialField("bank"){finance.bills.firstOrNull{it.planId==old.id&&it.active}?.paymentAccountId}
    var treatment by financialField<String?>("treatment"){null}
    var fee by financialField("fee"){""}
    var loanLimitDelta by financialField("loanLimitDelta"){""}
    var encoded by financialField("encoded"){"[]"}
    var manual by financialField("manual"){true}
    var manualComplete by financialField<Boolean?>("manualComplete"){null}
    var movesJson by financialField("clearingMoves"){"[]"}
    val clearingMoves=vm.repository.json.decodeFromString<List<ClearingMoveDraft>>(movesJson)
    var poolPartsJson by financialField("poolParts"){"[]"}
    var unbilled by financialField("poolUnbilled"){""}
    val poolParts=vm.repository.json.decodeFromString<List<PoolTransferDraft>>(poolPartsJson)
    val poolBills=if(old.origin=="POOL")finance.bills.filter{it.active&&it.date>=effective&&(it.planId==old.id||poolInput(old)?.facts?.retained?.any{r->r.bill.id==it.id}==true)}.sortedBy{it.date}else emptyList()
    val overdueBills=if(old.origin=="POOL")finance.bills.filter{it.active&&it.planId==old.id&&it.date<effective&&!s.billOutstanding(it).settled}.sortedBy{it.date}else emptyList()
    fun editPoolParts(change:(List<PoolTransferDraft>)->List<PoolTransferDraft>){poolPartsJson=vm.repository.json.edited(poolPartsJson,change)}
    fun changePoolPart(id:String,change:PoolTransferDraft.()->PoolTransferDraft)=editPoolParts{now->now.map{if(it.billId==id)it.change()else it}}
    val laterClearings=arrangementLaterAllocations(s,finance,old,effective).filter{old.origin!="POOL"||it.billId in poolParts.map{p->p.billId}}
    fun editMoves(change:(List<ClearingMoveDraft>)->List<ClearingMoveDraft>){movesJson=vm.repository.json.edited(movesJson,change)}
    fun changeMove(index:Int,change:ClearingMoveDraft.()->ClearingMoveDraft)=editMoves{now->now.mapIndexed{i,row->if(i==index)row.change()else row}}
    val rows=remember(encoded){vm.repository.json.decodeFromString<List<ArrangementDateDraft>>(encoded)}
    val selected=FinanceMode.valueOf(mode)
    val revolving=selected in listOf(FinanceMode.REVOLVING,FinanceMode.CREDIT_LINE)
    var owner by remember{mutableStateOf<YDateSelection?>(null)}
    var mergeFeeDate by financialField<String?>("mergeFeeDate"){null}
    var mergeIncluded by financialField("mergeFeeIncluded"){false}
    // An account keeps one common pool, so a change into its mode always joins it.
    val destinationPool=finance.plans.firstOrNull{old.origin!="POOL"&&it.accountId==account.id&&it.origin=="POOL"&&it.active&&it.mode==mode}
    val destinationInput=destinationPool?.termsJson?.let{vm.repository.json.decodeFromString<FinancialPredictionInput>(it)}
    val merging=destinationPool!=null
    val byAmounts=manual&&!merging
    val mergeRows=destinationInput?.terms?.paymentDates?.mapIndexed{i,date->ArrangementDateDraft(date,destinationInput.terms.accrualWindows[i].start,destinationInput.terms.accrualWindows[i].end)}?.filter{it.date>=effective}.orEmpty()
    var applying by remember(s.book.id,old.id){mutableStateOf(false)}
    var exception by remember(s.book.id,old.id){mutableStateOf(false)}
    var appliedInstant by financialField("appliedInstant"){vm.repository.clock.instant().toString()}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val value by vm.financialArrangementReview.collectAsStateWithLifecycle()
    val review=value?.takeIf{it.original.id==old.id&&it.original.bookId==s.book.id}
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState();val applyScroll=rememberScrollState()
    LaunchedEffect(review,applying){if(applying)applyScroll.scrollTo(0)else if(review!=null)reviewScroll.scrollTo(0)}
    val t=LocalYohaku.current
    val targets=remember{FormTargets()}
    var dropping by remember{mutableStateOf(false)}
    var openPeriod by remember{mutableStateOf<String?>(null)}

    fun ruleFor(selectedMode:String,date:String)=finance.rules.filter{it.accountId==account.id&&it.mode==selectedMode&&it.effectiveFrom<=date}.maxWithOrNull(compareBy<FinancialRuleEntity>{it.effectiveFrom}.thenBy{it.version})?.definition()
    fun periodCount()=if(mode==FinanceMode.SINGLE.name)1 else count.periodCount()
    fun reschedule(release:(Int,String)->Boolean={_,_->false}) {
        val current=vm.repository.json.decodeFromString<List<ArrangementDateDraft>>(encoded)
        val dates=monthlyCandidates(schedulePeriods(periodCount(),current.size),LocalDate.parse(effective),LocalDate.parse(firstDate),LocalDate.parse(firstEnd),ruleFor(mode,effective).takeUnless{manual},FinanceMode.valueOf(mode))
        encoded=vm.repository.json.encodeToString(mergeSchedule(current,dates,release){row,date,window,typed->
            row?.copy(date=date,start=window.start,end=window.end,typed=typed)?:ArrangementDateDraft(date,window.start,window.end)})
        owner=null
    }
    /** The one payment date a card gives a lump sum, or why it cannot be told yet. */
    fun singleDate():Pair<LocalDate?,String?> {
        val basis=if(singleDateBasis=="BONUS")s.visibleEvents.firstOrNull{it.id==old.sourceEventId}?.date?:effective else effective
        val rule=(if(singleDateBasis=="RULE")ruleFor("SINGLE",basis)else finance.rules.cardRule(account.id,basis,"SINGLE")?.definition())?.takeIf{it.billing?.issues()?.isEmpty()==true}
            ?:return null to "一次付的计算规则还不完整 / 一括払いの計算条件が未完成です"
        val date=LocalDate.parse(basis)
        return when(singleDateBasis) {
            "BONUS"->bonusPaymentDate(date,rule.bonusPayments).let{it to if(it==null)"计算规则里还没有奖金月付款日 / 計算条件にボーナス払いの支払日がありません" else null}
            "DEFERRED"->{
                val month=runCatching{YearMonth.parse(singleMonth)}.getOrNull()?:return null to null
                runCatching{deferredPaymentDate(date,month,rule.billing!!)}.fold({it to null},{null to it.message})
            }
            else->billingDates(date,rule.billing!!).paymentDate to null
        }
    }
    fun fillFirstDate() {
        // A method without its own rule still follows the account's billing days.
        val billed=(ruleFor(mode,effective)?:finance.storedRules.billingBase(account.id,effective)?.definition())?.billing?.takeIf{it.issues().isEmpty()}
            ?.let{billingDates(LocalDate.parse(effective),it)}
        val date=if(account.type==AccountType.CREDIT.name&&mode==FinanceMode.SINGLE.name)singleDate().first else billed?.paymentDate
        if(!firstDateTyped)firstDate=date?.toString()?:nextDue
        if(!firstEndTyped)firstEnd=billed?.closingDate?.toString()?:today
    }
    /** Choosing how a lump sum is dated replaces a date set by hand. */
    fun followSingleBasis(){firstDateTyped=false;fillFirstDate();reschedule{i,field->i==0&&field=="date"}}
    LaunchedEffect(Unit){if(encoded=="[]")reschedule()}

    val periods=periodCount()?.let(rows::take).orEmpty()
    val dropped=rows.drop(periods.size).withIndex().filter{it.value.run{total.isNotBlank()||principal.isNotBlank()||this.fee.isNotBlank()}}.map{periods.size+it.index+1}
    val laterFees=(if(old.origin=="POOL")poolBills else finance.bills.filter{it.planId==old.id&&it.active&&it.date>=effective}).map{s.billOutstanding(it).feeMinor}
    val feesRemain=laterFees.any{it==null||it!=0L}
    val feeMinor=fee.minorOrNull(currency)
    val mergeBills=finance.bills.filter{bill->merging&&bill.active&&bill.date==mergeFeeDate&&(bill.planId==destinationPool.id||destinationInput?.pool?.facts?.retained?.any{r->r.bill.id==bill.id}==true)}
    val unassigned=laterClearings.filter{source->clearingMoves.none{it.allocationId==source.id}}
    val unbilledMinor=unbilled.minorOrNull(currency)
    // Later repayments are split exactly as they were made, whichever period each part goes to.
    val missplit=laterClearings.any{source->val parts=clearingMoves.filter{it.allocationId==source.id}
        fun differs(own:Long?,part:(ClearingMoveDraft)->String)=parts.map{part(it).minorOrNull(currency)}.let{n->n.all{it!=null}&&n.sumOf{it!!}!=own}
        parts.isNotEmpty()&&(differs(source.principalMinor){it.principal}||differs(source.interestMinor){it.interest}||differs(source.feeMinor){it.fee})}
    // The principal the typed periods divide, by the same calculation the review uses.
    val transferred=(if(!byAmounts)null else if(old.origin=="POOL")poolParts.map{it.principal.minorOrNull(currency)}.takeIf{parts->parts.all{it!=null}}?.sumOf{it!!}?.plus(unbilledMinor?:0)
        else if(unassigned.isNotEmpty()||clearingMoves.any{it.destination==null||it.principal.minorOrNull(currency)==null})null
        else clearingMoves.filter{it.destination=="ORIGINAL"}.sumOf{it.principal.minorOrNull(currency)!!}.let{kept->remember(s,finance,old,effective,kept){arrangementAvailablePrincipal(s,finance,old,effective,kept)}})?.takeIf{it>0}
    val splits=periods.splits(currency,transferred,manualComplete)
    val more=rememberSaveable{mutableStateOf(false)}
    val editIssue=targets.returnToField{target->
        vm.financialArrangementReview.value=null
        if(target=="first")more.value=true
    }
    fun fieldFix(target:String):()->Unit={editIssue(target)}
    val fixes:FinancialIssueActions={code->
        when(code){
            "arrangement.poolChoice","arrangement.poolChanged","arrangement.manualMerge"->fieldFix("mode")
            "arrangement.refreshOriginal"->{ {vm.financialArrangementReview.value=null;onRecalculate()} }
            "arrangement.refreshPool","pool.mergeHorizon"->destinationPool?.let{pool->{vm.financialArrangementReview.value=null;onPoolReview(pool.id)}}
            "pool.mergeFeeDate","pool.mergeFeeConfirmation"->fieldFix("merge").takeIf{merging}
            "arrangement.poolSelection","arrangement.poolFees","arrangement.partialAmount"->fieldFix("transfer").takeIf{old.origin=="POOL"}
            "arrangement.originalFees"->fieldFix("treatment").takeIf{feesRemain}
            "arrangement.changeFee"->fieldFix("fee")
            "arrangement.limitDelta"->fieldFix("limit").takeIf{limitDirection.isNotEmpty()}
            "arrangement.effectiveBeforeOriginal","plan.accrualBeforeAgreement","plan.billBeforeSource","plan.paymentBeforeAccrualEnd","plan.billDateOrder"->fieldFix("date")
            "arrangement.poolClearingChoice","arrangement.clearingChanged","arrangement.laterClearing","arrangement.clearingSplit","arrangement.clearingExceedsBill"->fieldFix("clearing").takeIf{laterClearings.isNotEmpty()||clearingMoves.isNotEmpty()}
            "prediction.firstPeriodNumber"->fieldFix("first").takeIf{!merging&&!manual&&selected!=FinanceMode.SINGLE}
            "arrangement.originalBreakdown","plan.confirmedPrincipal","plan.overduePrincipal"->finance.bills.firstOrNull{it.active&&it.planId==old.id&&it.principalMinor==null}?.let{bill->{vm.financialArrangementReview.value=null;onPoolBill(bill.id)}}
            else->null
        }
    }
    val gaps=buildList {
        if(old.origin=="POOL"&&poolParts.isEmpty()&&(unbilledMinor?:0)==0L)add(FormGap("transfer",word("转出多少","移す額")))
        poolParts.forEach{part->if(part.principal.minorOrNull(currency)==null)add(FormGap("transfer",word("转出金额","移す額")))
            if(treatment==OriginalFeeTreatment.CANCELLED_BY_PLATFORM.name&&part.cancelFee.minorOrNull(currency)==null)add(FormGap("transfer",word("取消的费用","取り消す手数料")))}
        if(merging){if(mergeRows.isEmpty())add(FormGap("merge",word("循环计划的付款日","循環プランの支払日")))}
        else if(periodCount()==null)add(FormGap("count",word("期数","回数")))
        else if(selected==FinanceMode.SINGLE&&singleDateBasis=="DEFERRED"&&runCatching{YearMonth.parse(singleMonth)}.isFailure)add(FormGap("date",word("付款月份","支払月")))
        if(!merging&&!manual&&selected!=FinanceMode.SINGLE&&(firstPeriod.toIntOrNull()?:0)<=0)add(FormGap("first",word("从第几期开始计费","計算を始める回")))
        if(byAmounts){
            addAll(periodGaps(periods,splits,transferred,manualComplete,currency))
            if(manualComplete==null&&periods.isNotEmpty())add(FormGap("periods",word("后面还有没有","以降の有無")))
        }
        if(feeMinor==null)add(FormGap("fee",word("变更费用","変更手数料")))
        if(merging&&(feeMinor?:0)>0&&mergeRows.none{it.date==mergeFeeDate})add(FormGap("merge",word("变更费算进哪次付款","変更手数料を加える支払日")))
        if(feesRemain&&treatment==null)add(FormGap("treatment",word("原计划剩余费用","元のプランの残り手数料")))
        if(limitDirection.isNotEmpty()&&loanLimitDelta.minorOrNull(currency)==null)add(FormGap("limit",if(limitDirection=="RELEASE")word("释放多少额度","空く枠の額")else word("多占用多少额度","増える枠の額")))
        if(unassigned.isNotEmpty()||clearingMoves.any{it.destination==null})add(FormGap("clearing",word("还款算在哪期","返済をどの回に充てるか")))
        if(clearingMoves.any{m->listOf(m.principal,m.interest,m.fee).any{it.minorOrNull(currency)==null}})add(FormGap("clearing",word("拆开的还款金额","分けた返済の金額")))
        else if(missplit)add(FormGap("clearing",word("拆开的还款与原来的金额不符","分けた返済が元の金額と一致しません"),problem=true))
    }
    fun input():FinancialArrangementInput {
        val paymentRows=if(merging)mergeRows else periods
        val moves=clearingMoves.map{move->val destination=requireNotNull(move.destination);ArrangementClearingMove(move.allocationId,if(destination=="ORIGINAL"||destination.startsWith("POOL:"))null else destination.toInt(),Money.parse(move.principal,currency).minor,Money.parse(move.interest,currency).minor,Money.parse(move.fee,currency).minor,destination.takeIf{it.startsWith("POOL:")}?.removePrefix("POOL:"))}
        val resolved=treatment?.let(OriginalFeeTreatment::valueOf)?:OriginalFeeTreatment.RETAIN
        return FinancialArrangementInput(old.id,name.ifBlank{defaultName},selected,FinancialScheduleTerms(effective,paymentRows.map{it.date},if(revolving&&!byAmounts)paymentRows.map{AccrualWindow(it.start,it.end)}else emptyList(),
            firstPeriodNumber=if(merging)destinationInput!!.terms.firstPeriodNumber else if(selected==FinanceMode.SINGLE||manual)1 else firstPeriod.toInt()),if(merging)destinationInput?.paymentAccountId else bank,resolved,fee.takeIf{it.isNotBlank()}?.let{Money.parse(it,currency).minor},clearingMoves=moves,
            mergePoolId=destinationPool?.id,mergeFeeDate=mergeFeeDate.takeIf{merging&&(feeMinor?:0)>0},mergeFeeIncludedInRetained=merging&&(feeMinor?:0)>0&&mergeIncluded,
            loanLimitDeltaMinor=loanLimitDelta.takeIf{limitDirection.isNotEmpty()&&it.isNotBlank()}?.let{val n=Money.parse(it,currency).minor;if(limitDirection=="RELEASE")Math.negateExact(n)else n},
            manualPeriods=if(byAmounts)periods.mapIndexed{i,r->KnownBillInput(r.date,Money.parse(r.total,currency).minor,splits[i].principal,splits[i].fee,bank)}else null,manualComplete=byAmounts&&manualComplete==true,
            poolSelection=if(old.origin=="POOL")PoolArrangementSelection(poolParts.map{part->PoolBillTransfer(part.billId,Money.parse(part.principal,currency).minor,if(resolved==OriginalFeeTreatment.CANCELLED_BY_PLATFORM)part.cancelFee.takeIf{it.isNotBlank()}?.let{Money.parse(it,currency).minor}else null)},unbilled.takeIf{it.isNotBlank()}?.let{Money.parse(it,currency).minor}?:0)else null)
    }
    fun preview() {
        encoded=vm.repository.json.encodeToString(periods)
        vm.execute{val request=input();vm.financialReviewRefreshed.value=false;exception=false
            vm.financialArrangementReview.value=vm.repository.previewFinancialArrangement(s.book.id,request.copy(referenceRates=cashReferenceRates(s,finance,vm.referenceRates)))}
    }
    fun save(r:FinancialArrangementReview) {
        val stamp=appliedInstant;val late=exception;var saved=false
        vm.execute(onSuccess={if(saved){vm.financialArrangementReview.value=null;onClose()}else applying=false}) {
            saved=commitFinancialDraft(draftSession){vm.repository.commitFinancialArrangement(r,stamp,true,late)}!=null
            if(!saved){vm.financialArrangementReview.value=vm.repository.previewFinancialArrangement(s.book.id,r.input);vm.financialReviewRefreshed.value=true}
        }
    }
    FinancialFlow(word("更改付款方式","支払方法の変更"),step=if(applying)2 else if(review!=null)1 else 0,processing=!byAmounts,
        onClose={vm.financialArrangementReview.value=null;exception=false;onClose()},
        onBack={if(applying){applying=false;exception=false}else vm.financialArrangementReview.value=null},
        scrollState=if(applying)applyScroll else if(review!=null)reviewScroll else formScroll,actions={
            val late=review?.deadlines?.any{Instant.parse(appliedInstant)>it.instant()}==true
            when {
                review==null->{
                    FormGapHint(gaps,targets){if(it=="first")more.value=true;it.gapPeriod()?.let{id->openPeriod=id}}
                    YButton(if(byAmounts)word("核对","確認する")else word("比较现在和改后","現在と変更後を比較"),{if(dropped.isEmpty())preview()else dropping=true},Modifier.testTag("arrangement-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
                }
                !applying&&!byAmounts->YButton(word("已在平台办理，记录结果","返済先で手続き済み・結果を記録"),{applying=true;exception=false},Modifier.testTag("arrangement-record-applied"),primary=true,enabled=!busy&&review.calculation is Calculation.Ready)
                else->{
                    if(late)YToggle(word("平台已接受期限外变更","返済先が期限後の変更を受理した"),exception,{exception=it},Modifier.testTag("arrangement-exception"))
                    YButton(word("平台已办理，保存","返済先で手続き済み・保存"),{save(review)},Modifier.testTag("arrangement-confirm"),primary=true,enabled=!busy&&review.calculation is Calculation.Ready&&(!late||exception))
                }
            }
        }) {
        if(review==null) {
            FinancialDraftNotice()
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                PlanNameField(name,{name=it},"arrangement-name",defaultName)
                YText(old.name+" · "+financeLabel(old.mode)+" → "+financeLabel(mode),t.type.label,color=t.muted)
            }
            if(!merging)YSegments(listOf(true to word("平台已给方案","返済先の提示あり"),false to word("先算算看","先に試算")),manual,{manual=it;reschedule()},Modifier.testTag("arrangement-manual"),"arrangement-manual")
            val modes=if(account.type==AccountType.CREDIT.name)listOf(FinanceMode.SINGLE,FinanceMode.INSTALLMENT,FinanceMode.REVOLVING)else listOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE)
            YSelect(word("新付款方式","新しい支払方式"),mode,modes.filter{old.origin!="POOL"||it.name!=old.mode}.map{it.name to financeLabel(it.name)},{mode=it;mergeFeeDate=null;mergeIncluded=false;fillFirstDate();reschedule()},targets.at("mode"))
            val single=account.type==AccountType.CREDIT.name&&selected==FinanceMode.SINGLE
            Column(targets.at("date"),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                if(single) {
                    YSelect(word("付款日怎么定","支払日の決め方"),singleDateBasis,listOf("RULE" to word("下一次扣款","次回の引落"),"BONUS" to word("奖金月","ボーナス月"),"DEFERRED" to word("指定月份","指定月")),{singleDateBasis=it;followSingleBasis()})
                    if(singleDateBasis=="DEFERRED")YField(word("付款月份","支払月"),singleMonth,{if(it!=singleMonth){singleMonth=it;followSingleBasis()}},placeholder="2027-01")
                    singleDate().second?.let{YText(bilingual(it),t.type.body,Modifier.testTag("arrangement-single-date-issue"),color=t.warm)}
                }
                YDateFields(listOfNotNull(YDateField("effective",word("从哪天起","適用開始日"),effective),YDateField("firstDate",word("第一次付款日","初回支払日"),firstDate,upcoming=true).takeIf{!merging}),owner,{owner=it},{i,v->
                    if(i=="effective"){effective=v;if(single)fillFirstDate();reschedule()}
                    else {firstDate=v;firstDateTyped=true;reschedule{n,field->n==0&&field=="date"}}
                })
            }
            if(!merging&&selected!=FinanceMode.SINGLE)YField(word("期数","回数"),count,{if(it!=count){count=it;reschedule()}},targets.at("count"),numeric=true)
            if(merging)Column(targets.at("merge")){MergePoolCard(destinationPool.name,mergeRows.map{it.date},account.currency){
                if((feeMinor?:0)>0) {
                    YSelect(word("变更费算进哪次付款","変更手数料を加える支払日"),mergeFeeDate,listOf(null to word("请选择","選択してください"))+mergeRows.map{it.date as String? to it.date},{mergeFeeDate=it;mergeIncluded=false},Modifier.testTag("arrangement-merge-fee-date"))
                    // Only a bill whose amount is already fixed can have the fee inside it.
                    mergeBills.forEach{bill->
                        val fixed=bill.confirmed||s.repaymentAllocations.any{it.billId==bill.id}||bill.planId!=destinationPool.id
                        YText(md(bill.date)+word(" 这笔的费用：","の請求の手数料：")+financialAmount(currency,bill.feeMinor),t.type.body,number=true)
                        if(fixed)YSegments(listOf(false to word("还没包含","まだ含まない"),true to word("已包含变更费","変更手数料を含む")),mergeIncluded,{mergeIncluded=it},Modifier.testTag("arrangement-merge-fee-included"),"arrangement-merge-fee-included")
                        if(fixed&&!mergeIncluded)YLink(word("去改这笔账单","この請求を修正"),{onPoolBill(bill.id)},Modifier.testTag("arrangement-merge-bill-${bill.id}"),arrow=true)
                    }
                }
                YLink(word("查看循环还款计划","リボ・循環返済プランを確認"),{onPoolReview(destinationPool.id)},Modifier.testTag("arrangement-merge-open-pool"),arrow=true)
            }}
            if(old.origin=="POOL")Column(targets.at("transfer"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                ThemeSection(word("转出多少","移す額"))
                overdueBills.forEach{bill->YText(md(bill.date)+" · "+financialAmount(currency,s.billOutstanding(bill).principalMinor)+word(" · 逾期，不能转出"," ・延滞のため移せません"),t.type.body,color=t.muted,number=true)}
                poolBills.forEach{bill->
                    val index=poolParts.indexOfFirst{it.billId==bill.id};val due=s.billOutstanding(bill)
                    YToggle(md(bill.date)+" · "+(due.principalMinor?.let{Money(currency,it).display()}?:word("本金未知","元金不明")),index>=0,{on->
                        editPoolParts{now->now.filter{it.billId!=bill.id}+listOfNotNull(PoolTransferDraft(bill.id,due.principalMinor?.let{Money(currency,it).decimal.toPlainString()}.orEmpty()).takeIf{on})}
                    },Modifier.testTag("pool-transfer-select-${bill.id}"))
                    if(index>=0)Column(Modifier.padding(start=16.dp).testTag("pool-transfer-part-${bill.id}"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        val part=poolParts[index]
                        YField(word("转出本金","移す元金"),part.principal,{changePoolPart(bill.id){copy(principal=it)}},Modifier.testTag("pool-transfer-principal-$index"),numeric=true)
                        if(treatment==OriginalFeeTreatment.CANCELLED_BY_PLATFORM.name)FeeField(word("平台取消的费用","返済先が取り消す手数料"),part.cancelFee,{changePoolPart(bill.id){copy(cancelFee=it)}},Modifier.testTag("pool-transfer-fee-$index"))
                    }
                }
                poolParts.filter{part->poolBills.none{it.id==part.billId}}.forEach{part->
                    ReviewWarning(word("选过的一笔账单已不能转出","選択済みの請求が移せなくなりました")){YLink(word("移除","選択から外す"),{editPoolParts{now->now.filter{it.billId!=part.billId}}})}
                }
                YField(word("还没排期的本金转出","未予定の元金から移す額"),unbilled,{unbilled=it},Modifier.testTag("pool-transfer-unbilled"),numeric=true,placeholder=word("不转出","移さない"))
                val moved=poolParts.sumOf{it.principal.minorOrNull(currency)?:0}+(unbilledMinor?:0)
                val listed=poolBills.sumOf{s.billOutstanding(it).principalMinor?:0}
                if(moved>0)YText(word("转出 ","移す ")+Money(currency,moved).display()+word("，已排期的留下 ","・予定済みの残り ")+Money(currency,(listed-(moved-(unbilledMinor?:0))).coerceAtLeast(0)).display(),t.type.body,number=true)
            }
            if(feesRemain)Column(targets.at("treatment"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                YText(word("原计划剩余费用","元のプランの残り手数料")+if(laterFees.any{it==null})"" else " · "+Money(currency,laterFees.sumOf{it!!}).display(),t.type.label,color=t.muted,number=true)
                YRadioRow(word("平台继续收","返済先が引き続き請求"),treatment==OriginalFeeTreatment.RETAIN.name,{treatment=OriginalFeeTreatment.RETAIN.name},Modifier.testTag("arrangement-fees-retain"))
                YRadioRow(word("平台已取消","返済先が取消済み"),treatment==OriginalFeeTreatment.CANCELLED_BY_PLATFORM.name,{treatment=OriginalFeeTreatment.CANCELLED_BY_PLATFORM.name},Modifier.testTag("arrangement-fees-cancel"))
            }
            FeeField(word("变更费用","変更手数料"),fee,{fee=it},targets.at("fee").testTag("arrangement-fee"))
            if(!merging)YSelect(word("付款账户","引落口座"),bank,listOf(null to word("未确定","未定"))+s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}.map{it.id as String? to (it.name+" · "+it.currency)},{bank=it},columns=2)
            if(byAmounts&&periods.isNotEmpty())Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                ThemeSection(word("每期金额","各回の金額"),word("重新按月排期","月ごとに並べ直す"),{reschedule{_,_->true}},linkTag="arrangement-generate")
                periods.forEachIndexed{i,row->key(row.calendarId){
                    fun changeRow(change:ArrangementDateDraft.()->ArrangementDateDraft){encoded=vm.repository.json.edited<List<ArrangementDateDraft>>(encoded){now->now.mapIndexed{k,r->if(k==i)r.change()else r}}}
                    PeriodAmountRow(i+1,row,{changeRow{copy(total=it)}},"arrangement-period-$i","arrangement-manual-total-$i",openPeriod==row.calendarId,{openPeriod=if(openPeriod==row.calendarId)null else row.calendarId},
                        targets,owner,{owner=it},{date->changeRow{copy(date=date,typed=typed+"date")}},
                        note=if(i==0&&feeMinor!=null&&feeMinor>0) {
                            val amount=row.total.minorOrNull(currency)
                            val charge=word("变更费 ","変更手数料 ")+Money(currency,feeMinor).display()
                            if(amount==null)"+ $charge" else Money(currency,amount).display()+" + "+charge+" = "+Money(currency,Math.addExact(amount,feeMinor)).display()
                        }else "") {
                        YField(word("其中本金","うち元金"),row.principal,{changeRow{copy(principal=it)}},targets.at("principal-${row.calendarId}").testTag("arrangement-manual-principal-$i"),numeric=true,placeholder=splitPlaceholder(splits[i].principal,currency,manualComplete==true))
                        FeeField(word("其中利息费用","うち利息・手数料"),row.fee,{changeRow{copy(fee=it)}},targets.at("fee-${row.calendarId}").testTag("arrangement-manual-fee-$i"),placeholder=splitPlaceholder(splits[i].fee,currency))
                    }
                }}
                Box(targets.at("periods")){ScheduleEnd(manualComplete,{manualComplete=it},"arrangement-manual-complete")}
            }
            if(!merging&&!manual)ScheduleDisclosure(periods.map{it.date},"arrangement-schedule","arrangement-generate",{reschedule{_,_->true}}) {
                periods.forEachIndexed{i,row->key(row.calendarId){Column(Modifier.testTag("arrangement-period-$i"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    YText(word("第${i+1}期","第${i+1}回"),t.type.label,color=t.muted)
                    YDateFields(listOfNotNull(YDateField("date",word("付款日","支払日"),row.date,upcoming=true),YDateField("start",word("计费开始","計算開始"),row.start).takeIf{revolving},YDateField("end",word("计费截止","計算終了"),row.end).takeIf{revolving}),owner,{owner=it},{j,v->
                        encoded=vm.repository.json.edited<List<ArrangementDateDraft>>(encoded){now->now.mapIndexed{k,r->if(k!=i)r else (if(j=="date")r.copy(date=v)else if(j=="start")r.copy(start=v)else r.copy(end=v)).copy(typed=r.typed+j)}}},group="period-${row.calendarId}")
                }}}
            }
            if(!merging&&!manual&&selected!=FinanceMode.SINGLE)FinancialFullDetails("arrangement-more",word("更多条件","その他の条件"),state=more) {
                YField(word("从第几期开始计费","計算を始める回"),firstPeriod,{firstPeriod=it},targets.at("first").testTag("arrangement-first-period"),numeric=true)
                if(revolving)YDateFields(listOf(YDateField("firstEnd",word("首次计费截止日","初回計算終了日"),firstEnd)),owner,{owner=it},{_,v->firstEnd=v;firstEndTyped=true;reschedule{i,field->i==0&&field=="end"}},group="first-end")
            }
            if(account.type==AccountType.LOAN.name)Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){YText(word("循环额度","循環枠"),t.type.label,color=t.muted);YInfo(word("循环额度","循環枠"),word("换还款方式不等于释放额度。选“不清楚”时额度预计会标为待核对，之后可以按平台显示的已用额度更正。","返済方式を変えても枠が空くとは限りません。「不明」の場合、枠の予測は要確認になります。後で返済先の利用中の額で修正できます。"))}
                YSegments(listOf("" to word("不清楚","不明"),"RELEASE" to word("释放","空く"),"USE" to word("多占用","増える")),limitDirection,{limitDirection=it},Modifier.testTag("arrangement-loan-limit"),"arrangement-loan-limit")
                if(limitDirection.isNotEmpty())YField(if(limitDirection=="RELEASE")word("释放多少","空く額")else word("多占用多少","増える額"),loanLimitDelta,{loanLimitDelta=it},targets.at("limit").testTag("arrangement-loan-limit-delta"),numeric=true)
            }
            if(laterClearings.isNotEmpty()||clearingMoves.isNotEmpty())Column(targets.at("clearing"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                ThemeSection(word("这些还款算在哪期","この返済をどの回に充てるか"),info=word("${effective} 当天及以前的还款按改之前的计划处理。这里只改算在哪一期，已付的钱不变。","${effective} 当日までの返済は変更前のプランで処理します。充当先だけを選び、支払った金額は変わりません。"))
                val choices=listOfNotNull(("ORIGINAL" as String? to word("留在原账单","元の請求のまま")))+(if(merging)mergeRows.map{"POOL:DATE:${it.date}" as String? to (word("循环计划 · ","循環プラン・")+it.date)}else periods.indices.map{(it+1).toString() as String? to word("新计划第${it+1}期","新プラン第${it+1}回")})
                laterClearings.forEach{source->Column(Modifier.fillMaxWidth().testTag("arrangement-clearing-${source.id}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    val payment=s.repayments.first{it.eventId==source.eventId}
                    val total=source.principalMinor!!+source.interestMinor!!+source.feeMinor!!
                    val options=if(source.billId==null)choices.drop(1)else choices
                    fun text(n:Long)=Money(currency,n).decimal.toPlainString()
                    YText(payment.clearingDate?.let(::md).orEmpty()+word(" 已还 "," 返済 ")+Money(currency,total).display(),t.type.body+1,number=true)
                    val assigned=clearingMoves.withIndex().filter{it.value.allocationId==source.id}
                    if(assigned.isEmpty())YSelect(word("算在哪期","充当先"),null,listOf(null to word("请选择","選択してください"))+options,{choice->if(choice!=null)editMoves{it+ClearingMoveDraft(source.id,choice,text(source.principalMinor),text(source.interestMinor),text(source.feeMinor))}},Modifier.testTag("arrangement-clearing-target-${source.id}"))
                    assigned.forEach{(index,move)->
                        YSelect(word("算在哪期","充当先"),move.destination,listOf(null to word("请选择","選択してください"))+options,{changeMove(index){copy(destination=it)}},Modifier.testTag("arrangement-clearing-destination-$index"))
                        if(assigned.size>1) {
                            YField(word("本金","元金"),move.principal,{changeMove(index){copy(principal=it)}},Modifier.testTag("arrangement-clearing-principal-$index"),numeric=true)
                            YField(word("利息","利息"),move.interest,{changeMove(index){copy(interest=it)}},Modifier.testTag("arrangement-clearing-interest-$index"),numeric=true)
                            YField(word("费用","手数料"),move.fee,{changeMove(index){copy(fee=it)}},Modifier.testTag("arrangement-clearing-fee-$index"),numeric=true)
                            YLink(word("移除这部分","この分を削除"),{editMoves{now->now.filterIndexed{i,_->i!=index}}})
                        }
                    }
                    if(assigned.isNotEmpty()) {
                        val left=total-assigned.sumOf{(_,m)->listOf(m.principal,m.interest,m.fee).sumOf{it.minorOrNull(currency)?:0}}
                        if(left!=0L)YText(if(left>0)word("还差 ","残り ")+Money(currency,left).display()+word(" 未分配"," が未充当")else word("多分配了 ","超過 ")+Money(currency,-left).display(),t.type.body,Modifier.testTag("arrangement-clearing-left-${source.id}"),color=t.warm,number=true)
                        YLink(word("拆到另一期","別の回にも分ける"),{editMoves{it+ClearingMoveDraft(source.id)}},Modifier.testTag("arrangement-clearing-add-${source.id}"))
                    }
                }}
                if(clearingMoves.any{m->laterClearings.none{it.id==m.allocationId}})ReviewWarning(word("还款有变化，之前的选择已失效","返済が変わったため、以前の選択は無効です")){YLink(word("移除旧选择","以前の選択を削除"),{editMoves{now->now.filter{m->laterClearings.any{it.id==m.allocationId}}}})}
            }
            if(byAmounts)FinancialTimeField(appliedInstant,ZoneId.of(ruleFor(mode,effective)?.zoneId?:vm.repository.clock.zone.id),owner,{owner=it},{appliedInstant=it})
        }else if(!applying) {
            if(refreshed)FinanceRefreshed()
            FinancialArrangementComparisonContent(review,currency,s,vm,fixes)
        }else {
            YText(review.input.name,t.type.section)
            RecordFacts(listOf(word("转入本金","移す元金") to Money(currency,review.target!!.principalMinor!!).display(),word("从哪天起","適用開始日") to review.input.terms.agreementDate,word("变更费用","変更手数料") to Money(currency,review.input.changeFeeMinor!!).display(),word("账户余额","口座残高") to word("不变","変化なし")))
            RecordOnlyNotice(undoable=false)
            FinancialTimeField(appliedInstant,ZoneId.of(review.zoneId),owner,{owner=it},{appliedInstant=it})
        }
    }
    if(dropping)YSheet(word("移除后面几期？","後の回を削除しますか？"),{dropping=false},danger=true) {
        YText(word("期数改为 ${periods.size} 期，第 ${dropped.joinToString("、")} 期已填的金额会被移除。","回数を ${periods.size} 回にすると、第 ${dropped.joinToString("、")} 回に入力した金額が削除されます。"),t.type.body)
        YButton(word("移除并继续","削除して続ける"),{dropping=false;preview()},Modifier.testTag("arrangement-drop-confirm"),primary=true,danger=true)
    }
}

/** The common pool this change joins: a clipped card, a taped envelope, a labelled drawer. */
@Composable private fun MergePoolCard(name:String,dates:List<String>,currency:String,content:@Composable ColumnScope.()->Unit) {
    ThemeAuditPanel(word("并入：","統合先：")+name,Modifier.testTag("arrangement-merge-pool")) {
        if(dates.isNotEmpty())YText(scheduleLabel(dates)+" · "+currency,LocalYohaku.current.type.label,color=LocalYohaku.current.muted,number=true)
        content()
    }
}

@Composable private fun FinancialArrangementComparisonContent(r:FinancialArrangementReview,currency:Currency,s:BookSnapshot,vm:AppViewModel,actions:FinancialIssueActions) {
    val t=LocalYohaku.current
    val finance=r.before.finance
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        YText(r.input.name,t.type.section)
        YText(financeLabel(r.original.mode)+" → "+financeLabel(r.input.mode.name),t.type.label,color=t.muted)
    }
    when(val result=r.calculation) {
        is Calculation.Incomplete->FinancialReadiness(RuleReadiness.Incomplete(result.fields),word("还不能比较","まだ比較できません"),actions)
        is Calculation.Unsupported->FinancialCalculationResult(result,currency,compact=true)
        is Calculation.CannotSettle->FinancialCalculationResult(result,currency,compact=true)
        is Calculation.Ready->Unit
    }
    val c=r.comparison?.takeIf{r.calculation is Calculation.Ready}
    val expired=r.deadlines.filter{vm.repository.clock.instant()>it.instant()}
    c?.let{ArrangementFigures(it,currency,if(r.input.mergeFeeIncludedInRetained)word("平台账单已经把变更费算在里面，分不出原来的费用，所以算不出总差额。","返済先の請求に変更手数料が含まれ、元の費用と分けられないため、総額の差を計算できません。")else null)}
    ComparisonDoubts(listOfNotNull(
        word("没有设置变更截止时间，以平台为准","変更の締切が未設定です。返済先の案内に従ってください").takeIf{r.deadlines.isEmpty()},
        expired.firstOrNull()?.let{word("变更期限已过（","変更期限を過ぎています（")+FinancialDisplayFacts.time(it.instant(),ZoneId.of(it.zoneId),LocalLanguage.current)+word("）","）")},
        word("后面还有没列出的期次","記載していない回が残っています").takeIf{r.input.manualPeriods!=null&&!r.input.manualComplete},
        word("额度会释放多少未知","枠がどれだけ空くか不明です").takeIf{r.input.loanLimitDeltaMinor==null&&s.accounts.first{it.id==r.original.accountId}.type==AccountType.LOAN.name})+c?.doubts(currency).orEmpty())
    (r.deadlines-expired.toSet()).forEach{RecordFacts(listOf(word("变更截止","変更の締切") to FinancialDisplayFacts.time(it.instant(),ZoneId.of(it.zoneId),LocalLanguage.current)))}
    RecordFacts(listOfNotNull(word("变更费用","変更手数料") to (r.input.changeFeeMinor?.let{Money(currency,it).display()}?:word("未知","不明")),
        r.input.loanLimitDeltaMinor?.let{(if(it<0)word("释放额度","空く枠")else word("多占用额度","増える利用中の額")) to Money(currency,kotlin.math.abs(it)).display()},
        word("账户余额","口座残高") to word("不变","変化なし")))
    r.input.mergePoolId?.let{id->Column(Modifier.testTag("pool-merge-review")){RecordFacts(listOfNotNull(word("并入","統合先") to finance.plans.first{it.id==id}.name,r.input.mergeFeeDate?.let{word("变更费付款日","変更手数料の支払日") to it+if(r.input.mergeFeeIncludedInRetained)word("（账单已包含）","（請求に含む）")else ""}))}}
    r.input.poolSelection?.let{selection->Column(Modifier.testTag("pool-transfer-review"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        ThemeSection(word("从循环计划转出","循環プランから移す分"))
        selection.bills.forEach{part->val bill=finance.bills.first{it.id==part.billId}
            RecordFacts(listOf(md(bill.date)+" · "+word("第${bill.number}期","第${bill.number}回") to Money(currency,part.principalMinor).display()+
                if(r.input.originalFeeTreatment==OriginalFeeTreatment.CANCELLED_BY_PLATFORM)word(" · 取消费用 "," ・手数料取消 ")+(part.cancelledFeeMinor?.let{Money(currency,it).display()}?:word("未知","不明"))else ""))
        }
        if(selection.unbilledPrincipalMinor>0)RecordFacts(listOf(word("还没排期的本金","未予定の元金") to Money(currency,selection.unbilledPrincipalMinor).display()))
    }}
    r.clearingChanges.forEach{change->Column(Modifier.fillMaxWidth().testTag("arrangement-clearing-review-${change.original.id}"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        val event=s.events.first{it.id==change.original.eventId}
        YText(md(event.date)+word(" 的还款 "," の返済 ")+s.accountMoney(event).display(),t.type.body+1,number=true)
        RecordFacts(change.replacements.map{row->
            val newBill=(r.bills+r.mergedPool?.bills.orEmpty()).firstOrNull{it.id==row.billId}
            val bill=newBill?:finance.bills.firstOrNull{it.id==row.billId}
            val owner=if(r.input.mergePoolId!=null&&bill?.planId==r.input.mergePoolId)word("循环计划","循環プラン")else if(newBill!=null)word("新计划","新プラン")else word("原账单","元の請求")
            owner+" · "+(bill?.let{word("第${it.number}期","第${it.number}回")+" · "+md(it.date)}?:word("原合同","元の契約")) to repaymentComposition(Money(currency,row.principalMinor!!).display(),Money(currency,row.interestMinor!!).display(),Money(currency,row.feeMinor!!).display())
        })
    }}
    if(c!=null){
        FinancialDateComparison(c,currency,s)
        FundingComparison(c,s)
    }
}
