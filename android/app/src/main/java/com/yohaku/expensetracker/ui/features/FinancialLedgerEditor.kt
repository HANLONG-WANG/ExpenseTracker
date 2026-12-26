package com.yohaku.expensetracker.ui.features

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.time.LocalDate

private fun amount(currency:String,value:Long?)=value?.let{Money(Currency.valueOf(currency),it).decimal.toPlainString()}.orEmpty()
private fun money(currency:String,value:String)=value.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(currency))}
@Serializable private data class BorrowingDraft(
    val name:String="",val mode:String=FinanceMode.FIXED_LOAN.name,val principal:String="",val date:String,
    val funds:String?=null,val received:String="",val withheld:String="",val withheldBase:String="",
    val separatePayer:String?=null,val separate:String="",val separateBase:String="",val note:String="",val receivedDate:String?=null
)

@Composable internal fun FinancialBorrowingEditor(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,onClose:()->Unit,opening:Boolean=false,contract:DebtContractEntity?=null,eventId:String?=contract?.fundingEventId,statementSeed:StatementSupplementSeed?=null,onRules:(()->Unit)?=null) {
    FinancialDraftHost(s,FinancialDraftContext("BORROW",account.id,targetId=eventId,contractId=contract?.id,opening=opening,statement=statementSeed),vm,onClose){FinancialBorrowingEditorContent(s,account,vm,onClose,opening,contract,eventId,statementSeed,onRules)}
}

@Composable private fun FinancialBorrowingEditorContent(s:BookSnapshot,account:AccountEntity,vm:AppViewModel,onClose:()->Unit,opening:Boolean=false,contract:DebtContractEntity?=null,eventId:String?=contract?.fundingEventId,statementSeed:StatementSupplementSeed?=null,onRules:(()->Unit)?=null) {
    val graph by vm.financialState.collectAsStateWithLifecycle()
    val previousMode=eventId?.let{source->graph?.plans?.firstOrNull{it.active && it.sourceEventId==source}?.mode}
    val original=eventId?.let{id->s.events.firstOrNull{it.id==id}}
    val legacyReceipt=if(contract==null&&original!=null)s.storedPostings.firstOrNull{it.eventId==original.id&&it.deltaMinor>=0&&s.accounts.any{a->a.id==it.accountId&&!AccountType.valueOf(a.type).debt}}else null
    var encoded by financialField("encoded"){vm.repository.json.encodeToString(
        BorrowingDraft(contract?.name?:original?.merchant.orEmpty(),contract?.mode?:previousMode?:FinanceMode.CREDIT_LINE.name,amount(account.currency,contract?.principalMinor?:original?.amountMinor),contract?.date?:original?.date?:if(opening)account.openingDate else LocalDate.now(vm.repository.clock).toString(),
            (contract?.fundingAccountId?:legacyReceipt?.accountId),amount(s.accounts.firstOrNull{it.id==(contract?.fundingAccountId?:legacyReceipt?.accountId)}?.currency?:account.currency,contract?.receivedMinor?:legacyReceipt?.deltaMinor),amount(account.currency,contract?.withheldFeeMinor),amount(s.book.currency,contract?.withheldFeeBaseMinor),contract?.separateFeeAccountId,
            amount(s.accounts.firstOrNull{it.id==contract?.separateFeeAccountId}?.currency?:account.currency,contract?.separateFeeMinor),amount(s.book.currency,contract?.separateFeeBaseMinor),original?.note.orEmpty(),eventId?.let{id->s.storedPostings.firstOrNull{it.id==id+":received"}?.date?.takeIf{it!=original?.date}}).let{draft->
            if(statementSeed==null)draft else {
                val seed=statementSeed.borrowingSeed(account.currency)
                draft.copy(name=seed.name,date=seed.date,receivedDate=seed.receivedDate,
                    funds=seed.funds,received=seed.received,principal=seed.principal)
            }
        }
    )}
    val d=vm.repository.json.decodeFromString<BorrowingDraft>(encoded)
    fun update(change:BorrowingDraft.()->BorrowingDraft){encoded=vm.repository.json.edited(encoded,change)}
    val funds=s.accounts.filter{it.active&&!AccountType.valueOf(it.type).debt}
    val currency=s.accounts.firstOrNull{it.id==d.funds}?.currency?:account.currency
    val today=LocalDate.now(vm.repository.clock).toString()
    val candidate=graph?.poolBillingCandidate(account,FinanceMode.CREDIT_LINE,maxOf(today,d.date),ruleDate=d.date)
    var editingRules by rememberSaveable{mutableStateOf(false)}
    if(editingRules) {
        PoolRuleEditor(s,account,requireNotNull(graph),FinanceMode.CREDIT_LINE,d.date,vm){editingRules=false}
        return
    }
    val hasPool=graph?.plans.orEmpty().any{it.accountId==account.id && it.active && it.origin=="POOL"}
    val members=graph?.plans.orEmpty().filter{it.accountId==account.id && it.active && it.mode==FinanceMode.CREDIT_LINE.name}
    var createPool by financialField("createPool"){false}
    var adopt by financialField("adoptPool"){false}
    var poolOpening by financialField("poolOpening"){if(account.openingMinor==0L)"0" else ""}
    var firstDate by financialField<String?>("poolFirstDate"){null}
    val firstPayment=firstDate?:candidate?.payment?.toString()
    val feeCurrency=s.accounts.firstOrNull{it.id==(d.separatePayer?:d.funds)}?.currency?:currency
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review by vm.financialLedgerReview.collectAsStateWithLifecycle()
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState()
    LaunchedEffect(review){if(review!=null)reviewScroll.scrollTo(0)}
    val r=review?.takeIf{it.borrowingInput?.accountId==account.id&&it.before.ledger.book.id==s.book.id}
    val t=LocalYohaku.current
    val targets=remember{FormTargets()}
    val editIssue=targets.returnToField{vm.financialLedgerReview.value=null}
    val fixes:FinancialIssueActions={code->
        when {
            code in setOf("plan.clearingBeforeSource","plan.billBeforeSource","plan.accrualBeforeAgreement","pool.sourceBeforeStart")->{ {editIssue("date")} }
            code in setOf("plan.clearedExceedsSource","CONTRACT_PRINCIPAL","SOURCE_CHANGED")->{ {editIssue("principal")} }
            else->null
        }
    }
    // Existing plans have their own editors, even when this borrowing also creates a pool.
    val firstPoolFixes:FinancialIssueActions={code->
        when {
            code.substringBefore('.') in setOf("rule","revolving","billing","interest")||code=="prediction.cannotSettle"||code=="pool.paymentAccount"->{
                {vm.financialLedgerReview.value=null;if(onRules!=null)onRules()else editingRules=true}
            }
            code=="pool.opening"||code=="prediction.openingPrincipal"->{ {editIssue("poolOpening")} }
            code in setOf("pool.retainedDates","plan.paymentBeforeAccrualEnd","plan.billDateOrder","prediction.dates")->{ {editIssue("firstPayment")} }
            else->fixes(code)
        }
    }
    val account0=Currency.valueOf(account.currency)
    val autoName=word("借款 ","借入 ")+md(d.date)
    val rule=candidate?.rule
    val minimumOnly=rule?.revolving?.percentagePayment!=null&&rule.revolving.interest.issues().isNotEmpty()
    val ruleReady=rule?.revolving!=null&&if(minimumOnly)rule.supportsMinimumPayment() else rule.readiness()==RuleReadiness.Complete
    val poolReady=ruleReady&&firstPayment!=null&&candidate?.bank!=null
    val withPool=createPool&&poolReady&&!hasPool&&!opening&&d.mode==FinanceMode.CREDIT_LINE.name
    val principalMinor=d.principal.minorOrNull(account0)
    val receivedMinor=d.received.minorOrNull(Currency.valueOf(currency))
    // A fee in another currency needs its value in the book's currency before it can be counted.
    val book0=Currency.valueOf(s.book.currency)
    val withheldNeedsBase=account0!=book0&&(d.withheld.minorOrNull(account0)?:0)>0
    val separateNeedsBase=feeCurrency!=s.book.currency&&(d.separate.minorOrNull(Currency.valueOf(feeCurrency))?:0)>0
    val withheldBaseLabel=word("折合","換算額")+" "+s.book.currency+word("（预扣费用）","（天引き分）")
    val separateBaseLabel=word("折合","換算額")+" "+s.book.currency+word("（另付费用）","（別払い分）")
    var fees by rememberSaveable{mutableStateOf(false)}
    val gaps=buildList {
        if((principalMinor?:0)<=0)add(FormGap("principal",word("借了多少","借入額")))
        if(!opening) {
            // Never filled in from the principal: the lender may have kept a fee.
            if(receivedMinor==null)add(FormGap("received",word("到账多少","入金額")))
            if(d.funds==null)add(FormGap("funds",word("到账账户","入金口座")))
            if(withheldNeedsBase&&d.withheldBase.minorOrNull(book0)==null)add(FormGap("withheldBase",withheldBaseLabel))
            if(separateNeedsBase&&d.separateBase.minorOrNull(book0)==null)add(FormGap("separateBase",separateBaseLabel))
        }
        if(withPool&&poolOpening.minorOrNull(account0)==null)add(FormGap("pool",word("期初循环欠款","期首の循環残高")))
        if(withPool&&members.isNotEmpty()&&!adopt)add(FormGap("pool",word("合并已有的循环计划","既存の循環プランの統合")))
    }
    FinancialFlow(if(opening)word("补充建账前的借款","記帳前の借入を追加")else word("记录借入","借入を記録"),step=if(r!=null)1 else 0,
        onClose={vm.financialLedgerReview.value=null;onClose()},onBack={vm.financialLedgerReview.value=null},
        scrollState=if(r!=null)reviewScroll else formScroll,actions={
            if(r!=null)FinancialLedgerReviewActions(r,vm,onClose)else {
        FormGapHint(gaps,targets){if(it=="withheldBase"||it=="separateBase")fees=true}
        YButton(word("预览","確認する"),{vm.execute {
            val input=FinancialBorrowingInput(account.id,d.name.ifBlank{autoName},FinanceMode.valueOf(d.mode),requireNotNull(money(account.currency,d.principal)),d.date,
                if(opening)null else d.funds,if(opening)null else money(currency,d.received),if(opening)null else money(account.currency,d.withheld),if(opening)null else money(s.book.currency,d.withheldBase),
                if(opening)null else d.separatePayer,if(opening)null else money(feeCurrency,d.separate),if(opening)null else money(s.book.currency,d.separateBase),opening,eventId,contract?.id,d.note,d.receivedDate)
            vm.financialReviewRefreshed.value=false;vm.financialLedgerReview.value=vm.repository.previewBorrowing(s.book.id,input,if(withPool){
                val seed=requireNotNull(candidate)
                val rule=requireNotNull(seed.rule)
                val start=LocalDate.parse(maxOf(account.openingDate,rule.effectiveFrom))
                val payment=LocalDate.parse(requireNotNull(firstPayment))
                require(payment>=LocalDate.parse(d.date)){"首期付款日早于借入日 / 初回返済日が借入日より前です"}
                val rows=monthlyCandidates(12,start,payment,seed.end?.coerceIn(start,payment)?:payment,rule,FinanceMode.CREDIT_LINE)
                FinancialPredictionInput(account.id,account.name,FinanceMode.CREDIT_LINE,FinancialScheduleTerms(account.openingDate,rows.map{it.first},rows.map{it.second},firstPeriodNumber=seed.number),
                    paymentAccountId=seed.bank,pool=FinancialPoolInput(requireNotNull(money(account.currency,poolOpening)).minor,PoolSourceDate.TRANSACTION,adoptExisting=adopt,
                    minimumPaymentOnly=minimumOnly))
            }else null)
        }},Modifier.testTag("finance-borrow-preview"),primary=true,enabled=!busy&&gaps.isEmpty())
            }
        }) {
        if(r!=null){FinancialLedgerReviewContent(r,vm,onClose,fixes,firstPoolFixes);return@FinancialFlow}
        FinancialDraftNotice()
        statementSeed?.let{StatementFundingSource(s,it)}
        PlanNameField(d.name,{update{copy(name=it)}},"finance-borrow-name",autoName,word("合同名称","契約名"))
        if(opening)YText(word("已包含在账户的期初欠款里，不会再加一次","口座の期首残債に含まれるため、二重には加算しません"),t.type.label,color=t.muted)
        YSegments(listOf(FinanceMode.FIXED_LOAN.name,FinanceMode.CREDIT_LINE.name).map{it to financeLabel(it)},d.mode,{update{copy(mode=it)}},Modifier.testTag("finance-borrow-mode"),"finance-borrow-mode")
        YField(word("借了多少","借入額"),d.principal,{update{copy(principal=it)}},targets.at("principal").testTag("finance-borrow-principal"),numeric=true)
        if(!opening) {
            YField(word("到账多少","入金額"),d.received,{update{copy(received=it)}},targets.at("received").testTag("finance-borrow-received"),numeric=true)
            // The gap is a question, never an assumption: only a tap turns it into a fee.
            val gap=if(currency==account.currency&&principalMinor!=null&&receivedMinor!=null)principalMinor-receivedMinor else 0
            if(gap>0&&d.withheld.isBlank()&&d.separate.isBlank())Row(Modifier.testTag("finance-borrow-gap"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                YText(word("差 ${Money(account0,gap).display()}，是手续费吗？","差額 ${Money(account0,gap).display()} は手数料ですか？"),t.type.body,Modifier.weight(1f),number=true)
                YLink(word("是","はい"),{update{copy(withheld=Money(account0,gap).decimal.toPlainString())}},Modifier.testTag("finance-borrow-gap-fee"))
                YText(word("不确定就先不选","不明ならそのまま"),t.type.label,color=t.muted)
            }
            YSelect(word("到账账户","入金口座"),d.funds,listOf(null to word("请选择","選択してください"))+funds.map{it.id as String? to (it.name+" · "+it.currency)},{update{copy(funds=it,received=if(s.accounts.firstOrNull{a->a.id==it}?.currency==currency)received else "",separatePayer=null,separate="",separateBase="")}},targets.at("funds").testTag("finance-borrow-funds"),columns=2)
        }
        Box(targets.at("date")){YDateFields(listOfNotNull(YDateField("date",word("借入日期","借入日"),d.date),YDateField("receipt",word("到账日","入金日"),d.receivedDate?:d.date).takeIf{!opening&&(statementSeed!=null||d.receivedDate!=null)}),dateOwner,{dateOwner=it},{i,v->update{if(i=="date")copy(date=v)else copy(receivedDate=v)}})}
        if(!opening) {
            fun shown(value:String,unit:String)=value.minorOrNull(Currency.valueOf(unit))?.let{Money(Currency.valueOf(unit),it).display()}
            YDisclosure(word("费用与备注","手数料とメモ"),fees,{fees=!fees},toggleTag="finance-borrow-more",summary=listOfNotNull(word("预扣 ","天引き ")+(shown(d.withheld,account.currency)?:word("未知","不明")),shown(d.separate,feeCurrency)?.let{word("另付 ","別払い ")+it}).joinToString(" · ")) {
                FeeField(word("到账前扣掉的费用","天引きの手数料"),d.withheld,{update{copy(withheld=it)}},Modifier.testTag("finance-borrow-withheld"))
                if(withheldNeedsBase)YField(withheldBaseLabel,d.withheldBase,{update{copy(withheldBase=it)}},targets.at("withheldBase"),numeric=true)
                FeeField(word("另外付的费用","別に払った手数料"),d.separate,{update{copy(separate=it)}},Modifier.testTag("finance-borrow-separate"))
                if((d.separate.minorOrNull(Currency.valueOf(feeCurrency))?:0)>0||d.separatePayer!=null) {
                    YSelect(word("从哪个账户付","支払口座"),d.separatePayer,listOf(null to word("同到账账户","入金口座と同じ"))+funds.map{it.id as String? to it.name},{update{copy(separatePayer=it,separate="",separateBase="")}},columns=2)
                    if(feeCurrency!=s.book.currency)YField(separateBaseLabel,d.separateBase,{update{copy(separateBase=it)}},targets.at("separateBase"),numeric=true)
                }
                if(statementSeed==null&&d.receivedDate==null)YLink(word("到账日和借入日不同","入金日が借入日と違う"),{update{copy(receivedDate=date)}})
                YField(word("备注","メモ"),d.note,{update{copy(note=it)}})
            }
        }
        if(!opening && d.mode==FinanceMode.CREDIT_LINE.name && !hasPool)Column(targets.at("pool"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(poolReady){
                YToggle(word("同时建立每月还款计划","毎月の返済プランも作る"),createPool,{createPool=it},Modifier.testTag("borrow-create-pool"))
                if(createPool){
                    YField(word("期初循环欠款（本金）","期首の循環残高（元金）"),poolOpening,{poolOpening=it},targets.at("poolOpening").testTag("borrow-pool-opening"),numeric=true,labelAccessory={YLink(word("没有","なし"),{poolOpening="0"})})
                    Box(targets.at("firstPayment")){YDateFields(listOf(YDateField("first",word("第一次扣款（以平台为准）","初回の引落（返済先を優先）"),requireNotNull(firstPayment),upcoming=true)),dateOwner,{dateOwner=it},{_,v->firstDate=v},group="borrow-pool-date")}
                    if(members.isNotEmpty())YToggle(word("合并已有的 ${members.size} 个循环计划","既存の循環プラン ${members.size} 件を統合"),adopt,{adopt=it},Modifier.testTag("borrow-pool-adopt"))
                }
            }else {
                val missing=listOfNotNull(word("还款规则","返済条件").takeIf{!ruleReady},word("首期付款日","初回返済日").takeIf{firstPayment==null},word("付款账户","引落口座").takeIf{candidate?.bank==null}).joinToString("、")
                Row(Modifier.testTag("borrow-pool-missing"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    YText(word("每月还款计划：缺","毎月の返済プランに不足：")+missing,t.type.body,Modifier.weight(1f),color=t.muted)
                    YLink(word("去补齐","条件を補う"),onRules?:{editingRules=true},Modifier.testTag("borrow-pool-rules"),arrow=true)
                }
            }
        }
    }
}

@Composable internal fun repaymentTypeLabel(type:RepaymentType)=when(type){RepaymentType.NORMAL->word("正常还款","通常返済");RepaymentType.PARTIAL->word("部分还款","一部返済");RepaymentType.EARLY->word("提前还款","繰上返済");RepaymentType.SETTLEMENT->word("结清","完済")}

@Composable internal fun FinancialLedgerReviewContent(r:FinancialLedgerReview,vm:AppViewModel,onClose:()->Unit,actions:FinancialIssueActions={null},firstPoolActions:FinancialIssueActions={null},afterTargets:@Composable ()->Unit={}) {
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    val draftSession=LocalFinancialDraft.current
    val seed=draftSession?.context?.statement
    var issue by remember(r,seed){mutableStateOf<String?>(null)}
    LaunchedEffect(r,seed){
        draftSession?.statementTrial=null
        if(draftSession!=null && seed!=null && seed.batchId!=null)try{
            val action=StatementAction.Form(seed.row.row_id,requireNotNull(r.change),seed,financial=r)
            draftSession.statementTrial=vm.repository.previewStatementActions(seed.bookId,seed.batchId,listOf(action))
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){issue=e.message}
    }
    issue?.let{YText(bilingual(it),12,color=LocalYohaku.current.warm)}
    draftSession?.statementTrial?.takeIf{(it.actions.singleOrNull() as? StatementAction.Form)?.financial===r}?.let{ReviewImpactPanel(it.impact)}
    DeclarationImpact(if(seed!=null)draftSession.statementTrial?.affectedDeclarations.orEmpty() else r.affectedDeclarations,r.before.ledger)
    if(refreshed)FinanceRefreshed()
    r.borrowingInput?.let{BorrowingReview(r,it,vm,firstPoolActions)}
    val input=r.repaymentInput
    if(input==null) {
        LedgerBalanceChanges(r)
        FinancialLedgerPlanImpacts(r,vm,actions)
        LedgerLimitChanges(r)
        FinancialFullDetails(title=word("全部资料","すべての情報")){r.contract?.let{FinancialBorrowingFacts(r.after,it)}}
    }else RepaymentReview(r,input,vm,actions,afterTargets)
}

@Composable private fun BorrowingReview(r:FinancialLedgerReview,input:FinancialBorrowingInput,vm:AppViewModel,actions:FinancialIssueActions) {
    val t=LocalYohaku.current
    val unknown=word("未知","不明")
    Column(Modifier.testTag("finance-borrow-review"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        YText(input.name,t.type.section)
        RecordFacts(listOfNotNull(word("借了多少","借入額") to input.principal.display(),
            (word("到账多少","入金額") to (input.received?.display()?:unknown)).takeIf{!input.opening},
            (word("到账日","入金日") to r.change?.postings?.firstOrNull{it.id.endsWith(":received")}?.date.orEmpty()).takeIf{!input.opening},
            (word("到账前扣掉的费用","天引きの手数料") to (input.withheldFee?.display()?:unknown)).takeIf{!input.opening},
            input.separateFee?.takeIf{!input.opening&&it.minor!=0L}?.let{word("另外付的费用","別に払った手数料") to it.display()}))
        if(input.mode==FinanceMode.CREDIT_LINE && !input.opening){
            val impact=r.planImpacts.firstOrNull{it.original.origin=="POOL"}
            val pool=r.firstPool?:impact?.forecast
            val memberPlans=r.before.finance.plans.filter{it.accountId==input.accountId && it.mode==input.mode.name && it.active}.map{it.id}.toSet()
            val beforeBills=r.before.finance.bills.filter{it.active && it.planId in memberPlans}
            val today=LocalDate.now(vm.repository.clock).toString()
            val afterBills=(pool?.bills.orEmpty()+pool?.input?.pool?.facts?.retained.orEmpty().map{it.bill}).distinctBy{it.id}
            val next=afterBills.filter{it.active && it.date>=today}.minByOrNull{it.date}
            val old=beforeBills.filter{it.date==next?.date}.takeIf{it.isNotEmpty()}?.sumOf{it.totalMinor}
            val nextAmount=next?.let{b->afterBills.filter{it.active && it.date==b.date}.sumOf{it.totalMinor}}
            val currency=input.principal.currency
            val rule=next?.ruleVersionId?.let{id->r.before.finance.rules.firstOrNull{it.id==id}}
            val amount=nextAmount?.let{Money(currency,it).display()}?:unknown
            FinancialReviewSection(word("每月还款","毎月の返済"),Modifier.testTag("borrow-pool-summary")){
                if(pool!=null){
                    val first=old?.let{Money(currency,it).display()}?:if(r.firstPool!=null && pool.input.pool?.openingMinor==0L && r.before.ledger.contracts.none{it.accountId==input.accountId})Money(currency,0).display() else unknown
                    RecordFacts(listOfNotNull(word("下次预计还款","次回の予測返済額") to if(old!=null&&old==nextAmount)amount+word("（不变）","（変わりなし）")else "$first → $amount",
                        next?.let{word("付款日","支払日") to md(it.date)+word("（以平台为准）","（返済先を優先）")}))
                    next?.basisJson?.let{vm.repository.json.decodeFromString<FinancialCalculationBasis>(it)}?.minimumBasisMinor?.let{n->
                        val percent=rule?.definition()?.revolving?.percentagePayment
                        val rate=percent?.tiers?.firstOrNull{it.upToMinor==null || n<=it.upToMinor}?.rate?.toBigDecimal()
                        if(rate!=null)YText(Money(currency,n).display()+" × "+rate.movePointRight(2).stripTrailingZeros().toPlainString()+"% = "+
                            java.text.DecimalFormat("#,##0.####",java.text.DecimalFormatSymbols(java.util.Locale.JAPAN)).format(Money(currency,n).decimal.multiply(rate))+" → "+amount,t.type.label,color=t.muted,number=true)
                    }
                    (r.firstPool?.calculation as? Calculation.Incomplete)?.let{FinancialReadiness(RuleReadiness.Incomplete(it.fields),actions=actions)}
                }else YText(word("只记到账，不建立还款计划","入金だけを記録し、返済プランは作りません"),t.type.body)
            }
        }
    }
}

/** Three layers: what happens, what to watch out for, then everything it was derived from. */
@Composable private fun RepaymentReview(r:FinancialLedgerReview,input:FinancialRepaymentInput,vm:AppViewModel,actions:FinancialIssueActions,afterTargets:@Composable ()->Unit) {
    val t=LocalYohaku.current
    val currency=Currency.valueOf(r.after.accounts.first{it.id==input.debtAccountId}.currency)
    val unknown=word("未知","不明")
    fun value(n:Long?)=n?.let{Money(currency,it).display()}?:unknown
    val today=LocalDate.now(vm.repository.clock).toString()
    val changedPlans=r.planImpacts.filter{it.updatesPrediction}
    val graph=r.before.finance.copy(plans=r.before.finance.plans.map{p->changedPlans.find{it.original.id==p.id}?.forecast?.plan?:p},repayments=r.after.repayments,repaymentAllocations=r.after.repaymentAllocations,
        bills=r.before.finance.bills.filter{b->changedPlans.none{it.original.id==b.planId}}+changedPlans.flatMap{it.nextBills})
    fun summary(s:BookSnapshot,f:FinancialGraph):FinancialAccountSummary {
        val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
        return s.financialAccountSummary(f,input.debtAccountId,today,stale)
    }
    val before=remember(r){summary(r.before.ledger,r.before.finance)}
    val after=remember(r){summary(r.after,graph)}
    val source=r.after.accounts.first{it.id==input.sourceAccountId}
    val debt=r.after.accounts.first{it.id==input.debtAccountId}
    val cashBefore=Money(input.paid.currency,r.before.ledger.balance(source))
    val cashAfter=Money(input.paid.currency,r.after.balance(source))
    val payment=requireNotNull(r.change?.repayment)
    val firstGap by produceState<String?>(null,r){
        val rates=vm.referenceRates.store.referenceRateCache().rates
        fun first(s:BookSnapshot,f:FinancialGraph):String? {
            val day=LocalDate.parse(today)
            val stale=f.plans.filter{vm.repository.financialPredictionStale(s,f,it)}.map{it.id}.toSet()
            return s.cashTimeline(f,day,day.plusDays(90),stale,rates).accountRisks().find{it.opening.account.id==source.id}?.firstRiskDate
        }
        val previous=first(r.before.ledger,r.before.finance)
        value=first(r.after,graph)?.takeIf{it>today && (previous==null||it<previous)}
    }
    val unallocated=r.unallocatedPrincipalMinor
    val warnings=listOfNotNull(
        word("扣款后余额为负 · ${cashAfter.display()}","引落後の残高がマイナスです · ${cashAfter.display()}").takeIf{cashAfter.minor<0},
        firstGap?.let{word("${source.name} 从 $it 就开始不够","${source.name} は $it から不足します")},
        word("本次只记扣款，不会减少欠款。","今回は出金のみ記録し、債務は減りません。").takeIf{payment.clearingSource==ClearingSource.NONE&&input.cashOnly},
        r.clearingNote?.takeIf{payment.clearingSource!=ClearingSource.NONE||input.cashOnly}?.let{bilingual(it)},
        word("有一笔账单能抵多少还没确认，暂时仍按待付准备","充当額が未確定の請求があり、当面は未払いとして準備します").takeIf{input.allocations.any{a->a.credited==null&&listOf(a.principalMinor,a.interestMinor,a.feeMinor).any{it==null}}},
        word("实际换算金额还没确认，暂时仍按待付准备","実際の換算額が未確定のため、当面は未払いとして準備します").takeIf{input.allocations.any{it.credited!=null}&&input.paid.currency!=currency&&input.received==null&&input.explainedInSource==null},
        word("还有 ${value(unallocated)} 本金没选算在哪期","充当先が未定の元金が ${value(unallocated)} あります").takeIf{unallocated>0})
    Column(Modifier.testTag("finance-repay-review-targets"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
            YText(word("从 ${source.name} 扣 · ","${source.name} から引落 · ")+md(input.date),t.type.body,color=t.muted)
            YText(input.paid.display(),t.type.number,number=true)
        }
        RecordFacts(listOf(word("欠款本金","残債の元金") to value(r.before.ledger.balance(debt))+" → "+value(r.after.balance(debt)),
            word("${source.name} 余额","${source.name} の残高") to cashBefore.display()+" → "+cashAfter.display()))
        if(cashBefore==cashAfter && r.before.ledger.storedPostingsByEvent[input.eventId].orEmpty().any{it.accountId==source.id && it.currency==input.paid.currency.name && it.deltaMinor== -input.paid.minor})
            YText(if(source.type==AccountType.BANK.name)word("复用已记的银行扣款，余额不变","記録済みの引落を使うため、残高は変わりません")
                else word("复用已记的付款，余额不变","記録済みの支払を使うため、残高は変わりません"),t.type.body)
        if(warnings.isNotEmpty())ReviewWarning(warnings.joinToString("\n"),Modifier.testTag("finance-repay-review-warnings"))
        val billIds=(input.allocations.mapNotNull{it.billId}+r.priorPayments.flatMap{c->c.repaymentAllocations.mapNotNull{it.billId}}).toSet()
        val bills=r.before.finance.bills.filter{it.id in billIds}
        if(bills.isNotEmpty()){
            val remaining=bills.map{r.after.billOutstanding(graph.bills.find{next->next.id==it.id}?:it)}
            val settled=remaining.count{it.settled}
            val partial=remaining.count{!it.settled && (it.paidPrincipalMinor>0 || it.paidFeeMinor>0)}
            val unpaid=bills.size-settled-partial
            YText(if(settled==1 && bills.size==1)word("1 笔账单已结清","請求 1 件を精算済み")
                else if(settled==bills.size)word("${bills.size} 笔账单全部结清","請求 ${bills.size} 件すべて精算済み")
                else listOfNotNull(word("已结清 $settled 笔","精算済み ${settled} 件").takeIf{settled>0},
                    word("部分结清 $partial 笔","一部支払済み ${partial} 件").takeIf{partial>0},
                    word("待付 $unpaid 笔","未払い ${unpaid} 件").takeIf{unpaid>0}).joinToString(" · "),t.type.body+1)
        }
        val settledFees=input.allocations.filter{it.finalBillFeeMinor!=null}
        val saved=settledFees.mapNotNull{a->before.rows.find{it.bill.id==a.billId}?.let{row->
            r.before.ledger.billOutstanding(row.bill,input.eventId).feeMinor?.let{(it-a.interestMinor!!-a.feeMinor!!).coerceAtLeast(0)}}}.sum()
        if(saved>0)YText(word("减免息费，不计支出","免除された利息・手数料（支出に含めません）")+" · "+value(saved),t.type.body,color=t.accent)
        if(input.allocations.isEmpty())YText(word("没有算到具体账单或合同","個別の請求・契約には充当していません"),t.type.body)
    }
    afterTargets()
    LedgerBalanceChanges(r)
    if(input.allocations.isNotEmpty())FinancialFullDetails("finance-repay-review-expand",word("逐笔明细","充当の明細"),word("${input.allocations.size} 项","${input.allocations.size} 件")) {
        input.allocations.forEachIndexed{index,a->
            val frame=when(t.id){
                "journal"->Modifier.drawBehind{drawLine(t.accent,Offset.Zero,Offset(0f,size.height),2.dp.toPx())}.padding(start=10.dp,top=4.dp,bottom=8.dp)
                "objects"->Modifier.background(t.surface,RoundedCornerShape(9.dp)).padding(10.dp)
                else->Modifier.drawBehind{drawLine(t.line,Offset.Zero,Offset(size.width,0f),1.dp.toPx())}.padding(vertical=9.dp)
            }
            Column(Modifier.fillMaxWidth().testTag("repayment-review-row-$index").then(frame),verticalArrangement=Arrangement.spacedBy(4.dp)){
                a.billId?.let{id->r.before.finance.bills.first{it.id==id}.let{b->
                    YText(r.before.finance.plans.first{it.id==b.planId}.let{billDetailName(it.name,it.origin)}+" · "+word("第${b.number}期","第${b.number}回")+" · "+b.date,t.type.label)
                    val prior=before.rows.find{it.bill.id==id};val next=after.rows.find{it.bill.id==id}
                    val outstandingBefore=r.before.ledger.billOutstanding(b).knownTotalMinor
                    val outstandingAfter=r.after.billOutstanding(next?.bill?:b).knownTotalMinor
                    RecordFacts(listOfNotNull(word("待付","未払額") to value(outstandingBefore)+" → "+value(outstandingAfter),
                        (word("还需准备","これから必要な資金") to value(prior?.rollingMinor)+" → "+value(next?.rollingMinor)).takeIf{prior?.rollingMinor!=outstandingBefore||next?.rollingMinor!=outstandingAfter}))
                }}
                a.contractId?.let{id->r.before.finance.contracts.first{it.id==id}.let{c->
                    YText(c.name,t.type.label)
                    RecordFacts(listOf(word("合同剩余本金","契約の残元金") to value(r.before.ledger.contractRemaining(r.before.finance,c))+" → "+value(r.after.contractRemaining(r.before.finance.copy(contracts=r.after.contracts,repayments=r.after.repayments,repaymentAllocations=r.after.repaymentAllocations),c))))
                }}
                a.credited?.let{RecordFacts(listOf(word("能抵掉","充当できる額") to it.display(),word("依据","根拠") to a.creditEvidence.orEmpty()))}
                a.finalBillFeeMinor?.let{YText(word("本期结清，累计实付息费 ","この回は完済・支払った利息と手数料の累計 ")+value(it),t.type.label)}
                YText(repaymentComposition(value(a.principalMinor),value(a.interestMinor),value(a.feeMinor)),t.type.label)
            }
        }
        for(req in after.requests.filter{q->input.allocations.any{it.billId in q.covered}}){
            val prior=before.requests.find{it.request.requestId==req.request.requestId}
            RecordFacts(listOf(req.request.originalPeriod+word(" 整期还需准备"," 期間全体で必要な資金") to value(prior?.minor)+" → "+value(req.minor)))
        }
        for(prior in r.priorPayments){
            val earlier=requireNotNull(prior.repayment)
            RecordFacts(listOf(word("同时修改的扣款 ","同時に修正する引落 ")+md(prior.event.date) to value(prior.event.amountMinor),
                word("本金 / 息费","元金 / 利息・手数料") to value(earlier.principalMinor)+" / "+value(earlier.interestMinor!!+earlier.feeMinor!!)))
        }
    }
    if(r.planImpacts.isNotEmpty())FinancialFullDetails("finance-plan-impacts",word("计划变化","プランの変化"),r.planImpacts.joinToString("、"){it.original.name}){FinancialLedgerPlanImpacts(r,vm,actions)}
    if(r.limitImpacts.isNotEmpty())FinancialFullDetails("finance-limit-impacts",word("额度变化","利用枠の変化")){LedgerLimitChanges(r)}
    FinancialFullDetails(title=word("全部资料","すべての情報")) {
        Column(Modifier.testTag("finance-repay-review-summary"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            YText(repaymentTypeLabel(input.type),t.type.body)
            FinancialRepaymentFacts(r.after,r.change.event,payment)
            RecordFacts(listOfNotNull(input.sourceFee?.let{word("付款时另付的费用","支払時の別手数料") to it.display()},
                payment.periodCreditMinor?.let{word("只算到本期、没选账单","この期間のみに充当") to Money(input.paid.currency,it).display()},
                payment.platformConfirmationDate?.let{word("平台确认日","返済先の確認日") to it}))
        }
    }
}

@Composable private fun LedgerBalanceChanges(r:FinancialLedgerReview) {
    val rows=r.balances.filter{it.account.id!=r.repaymentInput?.sourceAccountId && it.account.id!=r.repaymentInput?.debtAccountId}
    if(r.repaymentInput!=null&&rows.isEmpty()&&r.expenses.isEmpty())return
    val base=Currency.valueOf(r.after.book.currency)
    val changes=rows.map{b->val c=Currency.valueOf(b.account.currency);b.account.name to Money(c,b.before).display()+" → "+Money(c,b.after).display()}+
        r.expenses.map{e->"${e.month.takeLast(2).toInt()}"+word(" 月支出"," 月の支出") to Money(base,e.beforeMinor).display()+" → "+Money(base,e.afterMinor).display()}
    RecordFacts(changes.ifEmpty{listOf(word("账户余额","口座残高") to word("不变","変化なし"))})
}

@Composable private fun LedgerLimitChanges(r:FinancialLedgerReview) {
    r.limitImpacts.forEach{impact->
        val currency=Currency.valueOf(impact.account.currency)
        fun amount(n:Long?)=n?.let{Money(currency,it).display()}?:"?"
        val label=impact.account.name+word(" 预计可用额度 ≈"," 予測利用可能額 ≈")
        RecordFacts(listOf(label to amount(impact.before.effectiveTotalMinor)+" → "+amount(impact.after.effectiveTotalMinor)),info=mapOf(label to word("按共用关系算出的预计值，不是现金，平台何时恢复额度以平台为准。","共通枠を考慮した見込みで、現金ではありません。枠の回復時期は返済先によります。")))
        impact.after.issues.forEach{YText(limitLabel(it),LocalYohaku.current.type.label,color=LocalYohaku.current.warm)}
    }
}

@Composable internal fun repaymentComposition(principal:String,interest:String,fee:String)=
    word("本金 $principal · 利息 $interest · 费用 $fee","元金 $principal · 利息 $interest · 手数料 $fee")

@Composable internal fun clearingLabel(source:ClearingSource)=when(source){
    ClearingSource.NONE->word("只记扣款","引落のみ記録")
    ClearingSource.DERIVED->word("按实际扣款推算","実際の引落から計算")
    ClearingSource.PLATFORM->word("平台已确认","返済先が確定")
}

@Composable internal fun FinancialRepaymentFacts(s:BookSnapshot,event:EventEntity,p:FinancialRepaymentEntity,vm:AppViewModel?=null) {
    val debt=s.accounts.first{it.id==p.debtAccountId}
    val unknown=word("未知","不明")
    fun value(n:Long?)=n?.let{Money(Currency.valueOf(debt.currency),it).display()}?:unknown
    YText(clearingLabel(p.clearingSource),LocalYohaku.current.type.label,color=LocalYohaku.current.accent)
    RecordFacts(listOfNotNull(word("实际扣款","実際の引落額") to Money(Currency.valueOf(event.currency),event.amountMinor).display(),word("还到","返済先") to debt.name,word("减少欠款","残債を減らす額") to value(p.receivedMinor),word("已还本金","返済元金") to value(p.principalMinor),word("已付利息","支払利息") to value(p.interestMinor),word("平台费用","返済先手数料") to value(p.feeMinor),word("算作哪天还的","返済の適用日") to (p.clearingDate?:word("等平台确认","返済先の確定待ち")),
        p.sourceFeeMinor?.takeIf{it!=0L}?.let{word("扣款里含的付款手续费","引落額に含む振込手数料") to Money(Currency.valueOf(event.currency),it).display()}))
    PaymentDifferenceFacts(p,Currency.valueOf(event.currency))
    if(vm!=null&&p.unexplainedMinor!=null&&p.unexplainedMinor!=0L)StatementEvidenceLink(vm,StatementImportSeed(s.book.id,event.accountId,
        "",
        month=event.date.take(7),paymentDate=event.date))
    p.linkedTransferEventId?.let{RecordFacts(listOf(word("先前的换汇或转账","先行する両替・振替") to transferLabel(s,it)))}
}

@Composable private fun PaymentDifferenceFacts(payment:FinancialRepaymentEntity,source:Currency) {
    val difference=payment.unexplainedMinor?.let{Money(Currency.valueOf(requireNotNull(payment.unexplainedCurrency)),it).display()}
    val rows=listOfNotNull(payment.explainedInSourceMinor?.let{word("折合扣款币种","引落通貨への換算") to Money(source,it).display()},
        if(payment.unexplainedMinor==0L)null else word("扣款与还款的差额","引落と返済の差額") to (difference?:word("还没说明","未記入")),
        payment.paymentEvidence?.let{word("核对依据","照合の根拠") to it})
    if(rows.isNotEmpty())RecordFacts(rows)
}

@Composable internal fun FinancialBorrowingFacts(s:BookSnapshot,c:DebtContractEntity) {
    val unknown=word("未知","不明")
    fun display(currency:String,n:Long?)=n?.let{Money(Currency.valueOf(currency),it).display()}?:unknown
    RecordFacts(listOf(word("借了多少","借入額") to display(c.currency,c.principalMinor),word("借款方式","借入方式") to financeLabel(c.mode),word("借入日期","借入日") to c.date))
    if(c.fundingEventId==null)YStatusTag(word("建账前已有","記帳前からの契約"))
    else {
        val funds=s.accounts.first{it.id==c.fundingAccountId}
        RecordFacts(listOf(word("到账账户","入金口座") to funds.name,word("到账日","入金日") to (s.storedPostingsByEvent[c.fundingEventId]?.firstOrNull{it.id.endsWith(":received")}?.date?:c.date),word("到账多少","入金額") to display(funds.currency,c.receivedMinor),word("到账前扣掉的费用","天引きの手数料") to display(c.currency,c.withheldFeeMinor),word("另外付的费用","別に払った手数料") to display(s.accounts.firstOrNull{it.id==c.separateFeeAccountId}?.currency?:funds.currency,c.separateFeeMinor)))
    }
}

@Composable internal fun FinancialLedgerReviewActions(r:FinancialLedgerReview,vm:AppViewModel,onClose:()->Unit,enabled:Boolean=true,onStale:()->Unit={}) {
    val draftSession=requireNotNull(LocalFinancialDraft.current)
    val busy by vm.busy.collectAsStateWithLifecycle()
    val seed=draftSession.context.statement
    val trial=draftSession.statementTrial?.takeIf{(it.actions.singleOrNull() as? StatementAction.Form)?.financial===r}
    YButton(word("确认保存实际记录","実際の記録を保存"),{var saved=false;vm.execute(onSuccess={
            if(saved){
                onClose()
                vm.financialRecordSaved(seed)
            }
        }) {
            saved=commitFinancialDraft(draftSession){
                if(seed?.batchId!=null)r.change?.event?.id?.takeIf{vm.repository.commitStatementActions(requireNotNull(trial))}
                else vm.repository.commitFinancialLedger(r)
            }!=null
            if(saved)vm.financialLedgerReview.value=null else {
                vm.financialLedgerReview.value=if(r.borrowingInput!=null && r.firstPool==null)vm.repository.previewBorrowing(r.before.ledger.book.id,r.borrowingInput)else null
                onStale()
                vm.financialReviewRefreshed.value=true
            }
        }},Modifier.testTag("finance-ledger-confirm"),primary=true,enabled=enabled&&(r.firstPool==null || r.firstPool.calculation is Calculation.Ready)&&!busy&&(seed?.batchId==null||trial!=null))
}
