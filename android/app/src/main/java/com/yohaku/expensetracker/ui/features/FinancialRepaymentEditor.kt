package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import java.time.LocalDate

private fun amount(currency:String,value:Long?)=value?.let{Money(Currency.valueOf(currency),it).decimal.toPlainString()}.orEmpty()
private fun money(currency:String,value:String)=value.takeIf{it.isNotBlank()}?.let{Money.parse(it,Currency.valueOf(currency))}

@Composable internal fun FinancialRepaymentEditor(s:BookSnapshot,account:AccountEntity,finance:FinancialGraph,vm:AppViewModel,
    onClose:()->Unit,anchor:RepaymentAnchor=RepaymentAnchor.Account,resume:FinancialDraftContext?=null) {
    val today=LocalDate.now(vm.repository.clock).toString()
    val stale=remember(s,finance){finance.plans.filter{vm.repository.financialPredictionStale(s,finance,it)}.map{it.id}.toSet()}
    val summary=remember(s,finance,account.id,today,stale){s.financialAccountSummary(finance,account.id,today,stale)}
    val items=summary.debits
    var selection by androidx.compose.runtime.saveable.rememberSaveable(account.id,anchor){mutableStateOf<String?>(null)}
    val target=selection?.let{vm.repository.json.decodeFromString<RepaymentAnchor>(it)}?:resume?.repaymentTarget()?:anchor
    val scope=remember(s,summary,target){s.resolveRepaymentScope(target,summary,items)}
    if(scope.choices.isNotEmpty() && resume==null){
        YSheet(word("选择这次扣款","今回の引落を選択"),onClose){
            scope.choices.forEach{choice->
                val bank=s.accounts.find{it.id==choice.payer}
                val label=bank?.name?:word("付款账户待核","支払口座を要確認")
                FinancialCompactRow(label,financialAmount(Currency.valueOf(account.currency),choice.suggestedMinor),
                    listOfNotNull(choice.date,choice.rows.singleOrNull()?.plan?.name?:word("${choice.rows.size} 项账单","請求 ${choice.rows.size} 件")).joinToString(" · "),
                    "finance-repay-group-${choice.payer?:choice.rows.firstOrNull()?.bill?.id}"){
                    selection=vm.repository.json.encodeToString<RepaymentAnchor>(choice.choiceAnchor?:RepaymentAnchor.Debit(requireNotNull(choice.date),choice.payer,choice.memberIds.sorted()))
                }
            }
        };return
    }
    if(target is RepaymentAnchor.Debit && scope.memberIds.isEmpty() && resume==null){
        YSheet(word("本次扣款","今回の引落"),onClose){YText(word("这次扣款不用再准备。","この引落の準備は完了しています。"),14)};return
    }
    val context=resume?.takeIf{selection==null}?:FinancialDraftContext("REPAY",account.id,
        targetId=scope.event,billId=(target as? RepaymentAnchor.Bill)?.id?.takeIf{scope.resolvedAnchor==null},contractId=scope.contract,
        statement=scope.source,requestId=scope.request?.requestId,
        repaymentAnchor=when{
            scope.resolvedAnchor!=null->scope.resolvedAnchor
            target==RepaymentAnchor.Account && scope.memberIds.isNotEmpty()->RepaymentAnchor.Debit(requireNotNull(scope.date),scope.payer,scope.memberIds.sorted())
            target is RepaymentAnchor.Debit || target is RepaymentAnchor.Period || target is RepaymentAnchor.Date || target==RepaymentAnchor.Unassigned->target
            else->null
        })
    FinancialDraftHost(s,context,vm,onClose){
        val session=requireNotNull(LocalFinancialDraft.current)
        fun leave(){
            vm.financialLedgerReview.value=null
            if(session.consumed || !session.hasInput)onClose() else vm.execute(onSuccess=onClose){session.flush()}
        }
        FinancialRepaymentEditorContent(s,account,finance,vm,{leave()},scope,summary.rows,stale,today){
            selection=vm.repository.json.encodeToString<RepaymentAnchor>(scope.source?.let{seed->RepaymentAnchor.Source(seed.copy(originalEventId=it))}?:RepaymentAnchor.Event(it))
        }
    }
}

@Composable private fun FinancialRepaymentEditorContent(s:BookSnapshot,account:AccountEntity,finance:FinancialGraph,vm:AppViewModel,onClose:()->Unit,
    scope:RepaymentScope,statement:List<FinancialStatementRow>,stale:Set<String>,initialDate:String,onOriginal:(String)->Unit) {
    val eventId=scope.event
    val targets=scope.rows
    val statementSeed=scope.source
    val request=scope.request
    val contractId=scope.contract
    val old=s.repayments.firstOrNull{it.eventId==eventId}
    val event=s.events.firstOrNull{it.id==eventId}
    val (proposalBook,proposalGraph)=remember(s,finance,eventId){s.withoutRepayment(finance,eventId)}
    val proposalRows=remember(proposalBook,proposalGraph,statement){
        if(eventId==null)statement else proposalBook.statementRows(proposalGraph,
            proposalGraph.plans.filter{it.active&&it.accountId==account.id},stale,initialDate)
    }
    val proposals=remember(proposalRows,stale){proposalRows.associate{it.bill.id to repaymentSuggestion(it,it.plan.id in stale)}}
    fun suggestion(id:String?)=proposals[id]
    val currency=Currency.valueOf(account.currency)
    val initialSource=scope.payer?.takeIf{id->s.accounts.any{(it.active||event?.accountId==id)&&it.id==id}}
    val initialCurrency=s.accounts.firstOrNull{it.id==initialSource}?.currency
    val scheduled=scope.date?:old?.periodPaymentDate
    val initialPaymentDate=scope.actualDate?:scheduled?:initialDate
    val basis=suggestionBasis(scope,initialCurrency,event)
    fun freshDraft():RepaymentDraft {
        var draft=RepaymentDraft(source=initialSource,paid=scope.actualPaid?.decimal?.toPlainString().orEmpty(),date=initialPaymentDate,
            received=amount(account.currency,old?.receivedMinor.takeUnless{old?.clearingSource==ClearingSource.DERIVED}),principal=amount(account.currency,old?.principalMinor),
            interest=amount(account.currency,old?.interestMinor),fee=amount(account.currency,old?.feeMinor),feeBase=amount(s.book.currency,old?.feeBaseMinor),
            confirmed=old?.hasPlatformEvidence==true,confirmationChoice=old?.hasPlatformEvidence,periodOnly=old?.periodCreditMinor!=null,platformDate=old?.platformConfirmationDate,clearingDate=old?.clearingDate?:initialPaymentDate,
            type=old?.paymentType?:RepaymentType.NORMAL.name,sourceFee=amount(event?.currency?:account.currency,old?.sourceFeeMinor),sourceFeeBase=amount(s.book.currency,old?.sourceFeeBaseMinor),
            explainedInSource=amount(event?.currency?:account.currency,old?.explainedInSourceMinor),paymentEvidence=old?.paymentEvidence.orEmpty(),
            rows=if(old!=null)s.repaymentAllocations.filter{it.eventId==eventId}.map{AllocationDraft(it.billId,it.contractId,amount(account.currency,it.principalMinor),amount(account.currency,it.interestMinor),amount(account.currency,it.feeMinor),amount(account.currency,it.creditedMinor),it.creditEvidence.orEmpty(),it.finalBillFeeMinor!=null)}
                else listOfNotNull(contractId?.let{AllocationDraft(contractId=it)}),
            linkedTransfer=old?.linkedTransferEventId,existing=eventId,note=event?.note.orEmpty(),interestManual=old!=null,debitObserved=event!=null,receiptEntered=old?.receivedMinor!=null && old.clearingSource!=ClearingSource.DERIVED,eventRevision=statementSeed?.reviewedEventRevision?:event?.revision,requestVersion=request?.version)
        draft=draft.copy(singleTarget=draft.canShareComposition())
        if(targets.isNotEmpty() && old==null) {
            draft=repaymentDateDraft(draft,targets,stale,currency,initialCurrency==account.currency)
        }
        if(old==null && (scope.memberIds.isNotEmpty() || request!=null || targets.isNotEmpty())){
            val paid=amount(account.currency,scope.suggestedMinor.takeIf{initialCurrency==account.currency})
            if(draft.paid!=paid && (request!=null || scope.memberIds.any{it.startsWith("period:")}))draft=draft.copy(principal="",interest="",fee="",
                rows=draft.rows.map{it.copy(principal="",interest="",fee="")})
            draft=draft.copy(paid=paid)
        }
        scope.actualPaid?.let{actual->draft=draft.copy(paid=actual.decimal.toPlainString(),debitObserved=true)}
        if(event==null && statementSeed?.row?.direction=="in")draft=draft.copy(received=statementSeed.row.settlement.amount)
        val unallocated=if(old!=null && draft.rows.isNotEmpty()){
            val totals=draft.allocate(draft.rows,currency)
            buildSet {
                if(draft.principal.isNotBlank() && draft.principal!=totals.principal)add("principal")
                if(draft.interest.isNotBlank() && draft.interest!=totals.interest)add("interest")
                if(draft.fee.isNotBlank() && draft.fee!=totals.fee)add("fee")
            }
        }else emptySet()
        return draft.copy(suggestion=draft.snapshot(basis),paidManual=false,enteredComponents=unallocated)
    }
    var encoded by financialField("encoded",basis){vm.repository.json.encodeToString(freshDraft())}
    fun currencyOf(id:String?)=s.accounts.find{it.id==id}?.currency
    fun follows(draft:RepaymentDraft)=statementSeed==null && currencyOf(draft.source)==account.currency
    /** What is stored now. Callbacks start from this, never from [d], which only belongs to the frame that drew it. */
    fun current()=vm.repository.json.decodeFromString<RepaymentDraft>(encoded).resumed(currency){follows(it)}
    val d=remember(encoded,s){current()}
    val sameCurrency=currencyOf(d.source)==account.currency
    var needsConfirmation by remember{mutableStateOf(false)}
    val pool=proposalGraph.plans.firstOrNull{it.active&&it.origin=="POOL"&&it.accountId==account.id}
    val onlyPool=remember(proposalBook,proposalGraph,pool){
        pool!=null&&poolInput(pool)?.let{proposalBook.poolHoldsAllDebt(proposalGraph,account.id,pool.mode,it.openingMinor)}==true
    }
    fun poolSettlement(date:String)=proposalBook.poolSettlement(proposalGraph,account.id,proposalRows,date)
    fun startPoolSettlement(now:RepaymentDraft)=now.copy(settlePool=true,interest=if(old==null)"" else now.interest,
        fee=now.fee.ifBlank{"0"},enteredComponents=emptySet(),received="",receiptEntered=false,cashOnly=false,
        confirmationChoice=true,platformDate=now.platformDate?:initialDate)
    fun store(draft:RepaymentDraft){encoded=vm.repository.json.encodeToString(draft)}
    fun update(follow:Boolean=false,change:(RepaymentDraft)->RepaymentDraft){
        val (next,reconfirm)=current().edit(currency,old!=null,follow,{follows(it)},{poolSettlement(it)},change)
        reconfirm?.let{needsConfirmation=it}
        store(next)
    }
    fun allocate(rows:(RepaymentDraft)->List<AllocationDraft>)=update(follow=true){now->now.allocate(rows(now),currency)}
    fun row(index:Int,change:(AllocationDraft)->AllocationDraft)=allocate{now->now.rows.mapIndexed{i,a->if(i==index)change(a)else a}}
    /** A single target shares the amounts above, so its other details change without reallocating. */
    fun rowDetail(index:Int,change:(AllocationDraft)->AllocationDraft){
        if(current().singleTarget==true)update{now->now.copy(rows=now.rows.map(change))} else row(index,change)
    }
    fun allocation(id:String?):AllocationDraft {
        val parts=suggestion(id)
        return AllocationDraft(billId=id,principal=amount(account.currency,parts?.principal),
            interest=amount(account.currency,parts?.interest),fee=amount(account.currency,parts?.fee))
    }
    val source=s.accounts.firstOrNull{it.id==d.source}
    val sourceCurrency=source?.currency?:s.book.currency
    val funds=s.accounts.filter{(it.active||event?.accountId==it.id)&&!AccountType.valueOf(it.type).debt}
    val bills=statement.map{it.bill}
    val selectedIds=d.rows.mapNotNull{it.billId}.toSet()
    val candidates=proposalRows.filter{it.bill.id in selectedIds || it.outstanding.hasUnpaidObligation&&it.rollingMinor!=0L}
    val early=d.type in listOf("EARLY","SETTLEMENT")
    val settlementRows=if(early && account.type=="CREDIT")candidates.filter{
        it.bill.id in selectedIds && it.plan.mode in setOf("SINGLE","INSTALLMENT") && it.outstanding.principalMinor!=null
    }.associateBy{it.bill.id} else emptyMap()
    var waiving by remember{mutableStateOf(false)}
    if(waiving)RepaymentBillPicker(settlementRows.values.toList(),emptyList(),emptySet(),emptySet(),currency,{suggestion(it)?.paid},{waiving=false},BillPickerUse.WAIVE){chosen,_->
        fun waived(now:RepaymentDraft)=now.rows.map{a->if(a.billId in chosen)a.copy(interest=amount(account.currency,0),fee=amount(account.currency,0),settleBill=true) else a}
        if(current().singleTarget==true)update(follow=true){now->
            val rows=waived(now)
            now.copy(rows=rows,interest=rows.single().interest,fee=rows.single().fee,
                enteredComponents=now.enteredComponents-setOf("interest","fee"),interestManual=false,interestDerived=false)
        }else allocate{waived(it)}
        waiving=false
    }
    val contracts=finance.contracts.filter{it.accountId==account.id}
    fun contractOrder(id:String?):AllocationOrder? {
        val bill=bills.find{it.id==id&&it.confirmed}?:return null
        val rule=finance.rules.find{it.id==bill.ruleVersionId}?:return null
        val terms=vm.repository.json.decodeFromString<FinancialRuleVersion>(rule.json)
        return terms.revolving?.allocation?:terms.allocation
    }
    val currentSuggestion=suggestion(d.rows.singleOrNull()?.billId)
    val paidSuggestion=currentSuggestion.takeIf{sourceCurrency==account.currency}
    var details by financialField("repaymentDetails"){false}
    var links by financialField("repaymentLinks"){old!=null||d.linkedTransfer!=null||d.existing!=null}
    var multiple by financialField("repaymentMultiple"){old!=null && d.singleTarget!=true}
    var other by financialField("repaymentOther"){d.note.isNotBlank()}
    var editParts by remember{mutableStateOf(false)}
    // Saving a same-currency payment stores its empty payer fee as zero, which says nothing the user entered.
    fun entered(value:String)=value.isNotBlank()&&!(sameCurrency&&value.toBigDecimalOrNull()?.signum()==0)
    val filledParts=listOf(d.sourceFee,d.sourceFeeBase).count(::entered)+listOf(d.explainedInSource,d.paymentEvidence).count{it.isNotBlank()}+(if(d.clearingDate!=d.date)1 else 0)
    var moreParts by remember{mutableStateOf(sourceCurrency!=account.currency||filledParts>0)}
    val busy by vm.busy.collectAsStateWithLifecycle()
    val review by vm.financialLedgerReview.collectAsStateWithLifecycle()
    val refreshed by vm.financialReviewRefreshed.collectAsStateWithLifecycle()
    var dateOwner by remember{mutableStateOf<YDateSelection?>(null)}
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val formScroll=rememberScrollState();val reviewScroll=rememberScrollState()
    LaunchedEffect(review){if(review!=null)reviewScroll.scrollTo(0)}
    fun selectTarget(value:String?) {
        val targetBill=value?.removePrefix("bill:")?.takeIf{value.startsWith("bill:")}
        val targetContract=value?.removePrefix("contract:")?.takeIf{value.startsWith("contract:")}
        val next=suggestion(targetBill)
        val payer=current().source?:statement.firstOrNull{it.bill.id==targetBill}?.cashAccountId?.takeIf{id->funds.any{it.id==id}}
        val currency=currencyOf(payer)
        update(follow=next?.split==true && request==null){now->
            now.copy(source=payer,paid=if(now.debitObserved || now.paidEdited || request!=null)now.paid else amount(currency?:account.currency,next?.paid?.takeIf{currency==account.currency}),
                principal=amount(account.currency,next?.principal),interest=amount(account.currency,next?.interest),interestManual=false,fee=amount(account.currency,next?.fee),
                enteredComponents=emptySet(),interestDerived=false,singleTarget=true,allocationsEdited=false,settlePool=false,rows=if(value==null)emptyList()else listOf(AllocationDraft(targetBill,targetContract)))
        }
        if(next?.split!=true||currency!=account.currency)details=true
    }
    val possibleDebits=remember(s,d.source,d.date,d.paid,eventId){
        val paid=runCatching{money(sourceCurrency,d.paid)}.getOrNull()
        if(eventId==null && paid!=null)s.repaymentDebitCandidates(d.source,d.date,paid)else emptyList()
    }
    val debitKey=listOf(d.source,d.date,d.paid,possibleDebits.map{it.id to it.revision}).joinToString("/")
    var separateDebit by androidx.compose.runtime.saveable.rememberSaveable(debitKey){mutableStateOf(false)}
    val chooseDebit=possibleDebits.isNotEmpty()&&d.existing==null&&!separateDebit
    val canSaveActual=d.date<=initialDate && !chooseDebit
    fun suggestedRow(a:AllocationDraft):Boolean {
        if(old!=null || d.confirmed || d.allocationsEdited || d.enteredComponents.isNotEmpty())return false
        val split=suggestion(a.billId)?:return false
        return a.principal==amount(account.currency,split.principal) &&
            a.interest==amount(account.currency,split.interest) && a.fee==amount(account.currency,split.fee)
    }
    val receipt=d.receipt(currency)
    val missingLabels=listOf(word("目标","充当先"),word("本金","元金"),word("利息","利息"),word("费用","手数料"))
    fun missing(a:AllocationDraft)=listOf(a.billId==null&&a.contractId==null,a.principal.isBlank(),a.interest.isBlank(),a.fee.isBlank())
    fun rowName(a:AllocationDraft)=candidates.find{it.bill.id==a.billId}?.let{it.plan.name to it}?.let{(name,row)->name+" · "+md(row.bill.date)}
        ?:contracts.find{it.id==a.contractId}?.name?:"—"
    val unresolvedRows=d.rows.indices.filter{true in missing(d.rows[it])}
    fun missingText(index:Int)=missing(d.rows[index]).let{gaps->missingLabels.filterIndexed{i,_->gaps[i]}.joinToString(" / ")}
    val r=review?.takeIf{it.repaymentInput?.debtAccountId==account.id&&it.before.ledger.book.id==s.book.id}
    val priorPayments=s.recordedPeriodPayments(account.id,targets.map{it.bill.id}.toSet(),request?.requestId,scheduled,scope.payer)
    var debitAnswered by financialField("debitAnswered"){false}
    val overdue=scheduled!=null && scheduled<initialDate && old==null && event==null && statementSeed==null
    var correcting by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf<String?>(null)}
    var correctedBill by remember{mutableStateOf<KnownBillDraft?>(null)}
    var pickingCorrection by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(false)}
    // A bill amount raised from this form is part of the same correction, so the draft keeps what was typed.
    var keepDraft by remember{mutableStateOf(false)}
    correcting?.let{id->
        FinancialBillConfirmationEditor(s,account.id,finance.bills.first{it.id==id},currency,vm,{correcting=null;correctedBill=null},correctedBill)
        return
    }
    if(pickingCorrection){
        RepaymentBillPicker(targets,emptyList(),emptySet(),emptySet(),currency,{suggestion(it)?.paid},{pickingCorrection=false},BillPickerUse.CORRECT){chosen,_->
            pickingCorrection=false;correcting=chosen.single()
        }
        return
    }
    fun correct(id:String?){if(id!=null)correcting=id else pickingCorrection=true}
    if(overdue && priorPayments.isEmpty() && !debitAnswered && "encoded" !in requireNotNull(LocalFinancialDraft.current).fields){
        RepaymentDebitCheck(s,account,finance,vm,scope,proposals,stale,initialDate,{same->
            debitAnswered=true;update{now->if(same)now.copy(debitObserved=true) else now.copy(paid="",debitObserved=true)}
        },{correct(it)},onClose)
        return
    }
    val outdated="encoded" in requireNotNull(LocalFinancialDraft.current).fields && d.suggestion?.basis!=basis
    var refreshedPaid by remember(basis){mutableStateOf<String?>(null)}
    val fresh=if(outdated)freshDraft()else null
    if(fresh!=null)LaunchedEffect(basis,encoded){
        val now=current()
        if(keepDraft){store(now.copy(suggestion=fresh.suggestion));keepDraft=false}
        else if(now.untouched){refreshedPaid=now.paid;update{it.reallocated(fresh)};vm.financialLedgerReview.value=null}
    }
    fun minor(value:String,unit:String=account.currency)=runCatching{money(unit,value)?.minor}.getOrNull()
    val required=word("必填，没有填 0","必須・ない場合は 0")
    val feeBaseLabel=word("利息及平台费用统计合计","利息・返済先手数料の集計合計")
    val sourceFeeBaseLabel=word("付款端费用统计金额","出金側手数料の集計額")
    val creditedLabel=word("本目标已知可抵额","この対象に充当できる確認額")
    val creditEvidenceLabel=word("目标归属依据（凭据或明细行）","帰属の根拠（証憑・明細行）")
    val parts=listOf(minor(d.principal),minor(d.interest),minor(d.fee))
    // Interest and fees that reduce the debt are counted in the book's currency.
    val clears=!d.cashOnly&&(d.confirmed||null !in parts&&(sameCurrency||d.explainedInSource.isNotBlank()&&d.paymentEvidence.isNotBlank()))
    val feeBaseNeeded=clears&&account.currency!=s.book.currency&&(parts[1]?:0)+(parts[2]?:0)>0
    // Each missing item with the note its field shows once the hint was tapped.
    val gaps=buildList {
        fun need(key:String,label:String,note:String=required)=add(FormGap(key,label) to note)
        if(source==null)need("source",word("实际付款账户","実際の支払口座"),word("请选择付款账户","支払口座を選択してください"))
        if((minor(d.paid,sourceCurrency)?:0)<=0)need("paid",word("实际扣款总额","実出金総額"),word("请填写实际扣款金额","実出金額を入力してください"))
        if(d.confirmed) {
            if(minor(receipt)==null)need("received",word("平台实际收到","返済先の実受取額"))
            if(minor(d.principal)==null)need("principal",word("已还本金","返済元金"))
            if(minor(d.interest)==null)need("interest",word("实付利息","実支払利息"))
            if(minor(d.fee)==null)need("fee",word("平台费用","返済先手数料"))
        }
        if(feeBaseNeeded&&minor(d.feeBase,s.book.currency)==null)need("feeBase",feeBaseLabel,word("必填","必須"))
        if(sourceCurrency!=s.book.currency&&(minor(d.sourceFee,sourceCurrency)?:0)>0&&minor(d.sourceFeeBase,s.book.currency)==null)need("sourceFeeBase",sourceFeeBaseLabel,word("必填","必須"))
        if(!d.confirmed && d.rows.any{it.settleBill})need("basis",word("按平台明细记录","返済先の明細での記録"),word("结清要按平台明细记录","完済は返済先の明細どおりに記録します"))
        d.rows.forEachIndexed{i,a->
            // A single target shares the amounts above, which are already listed there.
            if(a.billId==null&&a.contractId==null || d.confirmed&&d.singleTarget!=true&&true in missing(a))need("row-$i",rowName(a)+" "+missingText(i),word("待补：","未入力：")+missingText(i))
            if(a.credited.isBlank()!=a.creditEvidence.isBlank())need("credit-$i",if(a.credited.isBlank())creditedLabel else creditEvidenceLabel,word("请同时填写目标可抵额和归属依据","対象の充当可能額と帰属の根拠を併記してください"))
        }
    }
    val issues=gaps.associate{(gap,note)->gap.target to note}
    val singleRow=d.rows.singleOrNull()?.let{a->proposalRows.find{it.bill.id==a.billId}}
    val overages=if(d.cashOnly||d.periodOnly)emptyList()else d.rows.filterNot{it.settleBill}.mapNotNull{a->
        proposalRows.find{it.bill.id==a.billId}?.let{row->billOverage(row,a,currency,stated=d.confirmed)?.let{row to it}}
    }
    var checked by remember{mutableStateOf(false)}
    val fields=remember{FormTargets()}
    fun Modifier.anchor(key:String)=then(fields.at(key))
    val movement=rememberCoroutineScope()
    var openRow by remember{mutableStateOf<Int?>(null)}
    var openRowMore by remember{mutableStateOf<Int?>(null)}
    /** Unfolds the section a field sits in. */
    fun unfold(key:String){
        if(key in setOf("received","principal","interest","fee","basis","feeBase","sourceFeeBase"))details=true
        if(key=="sourceFeeBase"||key=="clearingDate"){details=true;moreParts=true}
        if(key.startsWith("row-")||key.startsWith("credit-")){multiple=true;openRow=key.substringAfter('-').toInt()}
        if(key.startsWith("credit-"))openRowMore=openRow
    }
    fun reveal(key:String){
        unfold(key)
        movement.launch{withFrameNanos{};withFrameNanos{};fields.show(key)}
    }
    @Composable fun Issue(key:String){if(checked)issues[key]?.let{YText(it,12,Modifier.testTag("repay-issue-$key"),color=LocalYohaku.current.danger)}}
    fun preview(){
        focus.clearFocus();keyboard?.hide()
        // Attested amounts are saved as they are, so a bill that is too small has to be raised first.
        if(d.confirmed&&overages.isNotEmpty()){reveal("over");return}
        vm.execute {
            val suggested=d.rows.any(::suggestedRow)
            fun allocationInput(a:AllocationDraft):RepaymentAllocationInput {
                val infer=suggestedRow(a)
                fun part(v:String)=money(account.currency,v)?.minor.takeUnless{infer}
                val interest=part(a.interest)
                val fee=part(a.fee)
                val finalFee=if(a.settleBill){
                    val bill=proposalRows.first{it.bill.id==a.billId}
                    Math.addExact(bill.outstanding.paidFeeMinor,Math.addExact(requireNotNull(interest),requireNotNull(fee)))
                }else null
                return RepaymentAllocationInput(a.billId,a.contractId,part(a.principal),interest,fee,money(account.currency,a.credited),a.creditEvidence.ifBlank{null},finalFee)
            }
            val input=FinancialRepaymentInput(requireNotNull(d.source),account.id,requireNotNull(money(sourceCurrency,d.paid)),d.date,
                money(account.currency,if(suggested)"" else if(d.confirmed)receipt else d.received),money(account.currency,if(suggested)"" else d.principal),money(account.currency,if(suggested)"" else d.interest),money(account.currency,if(suggested)"" else d.fee),money(s.book.currency,d.feeBase),
                d.confirmed,d.clearingDate,RepaymentType.valueOf(d.type),money(sourceCurrency,d.sourceFee),money(s.book.currency,d.sourceFeeBase),d.rows.map(::allocationInput),d.linkedTransfer,d.existing,d.note,
                explainedInSource=if(sameCurrency)null else money(sourceCurrency,d.explainedInSource),paymentEvidence=d.paymentEvidence.ifBlank{null},
                cashOnly=d.cashOnly,periodPaymentDate=scheduled.takeIf{d.periodOnly},platformConfirmationDate=if(d.confirmed)d.platformDate?:d.clearingDate else null,separateDebitCandidates=if(separateDebit)possibleDebits.map{DebitCandidate(it.id,it.revision)}else emptyList(),expectedEventRevision=d.eventRevision,requestId=request?.requestId?:old?.requestId,requestVersion=d.requestVersion?:request?.version?:old?.requestVersion)
            vm.financialReviewRefreshed.value=false;vm.financialLedgerReview.value=vm.repository.previewRepayment(s.book.id,input)
        }
    }
    var choosing by remember{mutableStateOf(false)}
    if(choosing)RepaymentBillPicker(candidates,contracts,selectedIds,d.rows.filter{it.billId==null}.mapNotNull{it.contractId}.toSet(),currency,{suggestion(it)?.paid},{choosing=false}){chosen,named->
        fun kept(now:RepaymentDraft)=now.rows.filter{it.billId in chosen || it.billId==null&&it.contractId in named}
        val rows=current().rows;val retained=kept(current())
        val added=chosen.filterNot{id->rows.any{it.billId==id}}.map{allocation(it)}+named.filter{id->retained.none{it.billId==null&&it.contractId==id}}.map{AllocationDraft(contractId=it)}
        if(chosen.size+named.size>1)allocate{now->kept(now)+added}
        else if(added.isNotEmpty() || retained.size!=rows.size)selectTarget(chosen.singleOrNull()?.let{"bill:$it"}?:named.singleOrNull()?.let{"contract:$it"})
        choosing=false
    }
    val editIssue=fields.returnToField{key->vm.financialLedgerReview.value=null;unfold(key)}
    val fixes:FinancialIssueActions={code->
        when(code){
            "plan.clearingBeforeSource"->{ {editIssue("clearingDate")} }
            "plan.clearedExceedsSource","plan.clearedExceedsBill","plan.retainedBillExceedsPrincipal","pool.repaymentShare"->{ {editIssue("basis")} }
            else->null
        }
    }
    FinancialFlow(word("记录还款","返済を記録"),step=if(r!=null)1 else 0,
        onClose={vm.financialLedgerReview.value=null;onClose()},onBack={vm.financialLedgerReview.value=null},
        scrollState=if(r!=null)reviewScroll else formScroll,actions={
            if(r!=null) {
                if(!canSaveActual&&!chooseDebit)YText(word("${md(d.date)} 扣款后才能保存","${md(d.date)} の引落後に保存できます"),13,Modifier.testTag("repay-not-yet"))
                FinancialLedgerReviewActions(r,vm,onClose,enabled=canSaveActual,onStale={update{now->now.copy(confirmationChoice=false)}})
            }else {
                if(chooseDebit)YLink(word("先确认是否已记过这笔扣款","この引落が記録済みか先に確認"),{reveal("existing")},Modifier.testTag("repay-check-existing"))
                FormGapHint(gaps.map{it.first},fields){checked=true;unfold(it)}
                YButton(word("预览","確認へ進む"),{preview()},Modifier.fillMaxWidth().testTag("finance-repay-preview"),primary=true,enabled=!busy&&!chooseDebit&&gaps.isEmpty())
            }
        }) {
        fun paidLabel(value:String)=runCatching{money(sourceCurrency,value)?.display()}.getOrNull()?:value.ifBlank{"—"}
        if(r!=null){
            if(canSaveActual)FinancialLedgerReviewContent(r,vm,onClose,fixes){
                val input=r.repaymentInput!!
                val payment=r.change?.repayment
                if(payment?.clearingSource==ClearingSource.NONE && !d.cashOnly)FinancialRepaymentSummary(word("保存后不会减少欠款","保存しても債務は減りません"),"repay-not-clearing"){
                    r.clearingNote?.let{YText(word(it.substringBefore(" / "),it.substringAfter(" / ")),13,color=LocalYohaku.current.warm)}
                    if(!d.periodOnly && sameCurrency && scheduled!=null && d.rows.size>1){
                        val free=input.paid.minor-(input.sourceFee?.minor?:0)-input.allocations.sumOf{(it.principalMinor?:0)+(it.interestMinor?:0)+(it.feeMinor?:0)}
                        if(free>0)YText(word("还有 ${Money(currency,free).display()} 未分配","${Money(currency,free).display()} が未充当です"),16,bold=true)
                        if(input.periodPaymentDate==null)YButton(word("归入本期","今回の期間に充当"),{
                            update{now->now.copy(periodOnly=true)};vm.financialLedgerReview.value=null
                        },Modifier.fillMaxWidth().testTag("repayment-period-only"))
                        val unresolved=d.rows.filter{it.billId!=null && it.credited.isBlank() && (suggestedRow(it)||it.principal.isBlank())}
                        if(unresolved.isNotEmpty())YSelect(word("归入某张账单","特定の請求に充当"),null as String?,
                            listOf(null to word("选择账单","請求を選択"))+unresolved.map{it.billId to rowName(it)},{id->
                                if(id==null)return@YSelect
                                val selected=unresolved.single{it.billId==id}.copy(principal="",interest="",fee="")
                                update{now->now.copy(rows=now.rows.filter{row->unresolved.none{it.billId==row.billId}}+selected,principal="",interest="",fee="",singleTarget=false,allocationsEdited=false)}
                                vm.financialLedgerReview.value=null
                            })
                        YButton(word("逐项填写","個別に入力"),{multiple=true;vm.financialLedgerReview.value=null},Modifier.fillMaxWidth().testTag("repay-fill-rows"))
                    }
                    YButton(word("按平台明细记录","返済先の明細どおりに記録"),{
                        update{now->now.copy(confirmationChoice=true,cashOnly=false,platformDate=now.platformDate?:initialDate)};details=true;vm.financialLedgerReview.value=null
                    },Modifier.fillMaxWidth().testTag("repay-use-platform"))
                    if(d.rows.any{it.billId!=null})YButton(word("清空手填，按账单推算","入力を消して請求から計算"),{
                        update{now->
                            val rows=now.rows.map{if(it.billId!=null)allocation(it.billId).copy(contractId=it.contractId) else AllocationDraft(contractId=it.contractId)}
                            now.allocate(rows,currency,reset=true).copy(singleTarget=rows.size==1,allocationsEdited=false,confirmationChoice=false,cashOnly=false,type=if(now.settlePool)"NORMAL" else now.type)
                        }
                        vm.financialLedgerReview.value=null
                    },Modifier.fillMaxWidth().testTag("repay-use-bills"))
                }
            }
            else FinancialRepaymentSummary(word("预计扣款","引落予定"),"finance-repay-scheduled-preview") {
                val input=requireNotNull(r.repaymentInput)
                YText(source?.name.orEmpty()+" · "+input.paid.display(),18)
                input.allocations.mapNotNull{a->bills.firstOrNull{it.id==a.billId}}.forEach{bill->
                    YText(md(bill.date)+" · "+finance.plans.first{it.id==bill.planId}.name+" · "+word("第${bill.number}期","第${bill.number}回"),13)
                }
            }
            return@FinancialFlow
        }
        if(fresh!=null && !d.untouched && !keepDraft){
            val amount=paidLabel(d.paid)
            val latest=paidLabel(fresh.paid)
            ReviewWarning(word("草稿保存后账单有变化","下書き保存後に請求が変わりました")+"\n"+
                word("草稿实扣 $amount · 最新建议 $latest","下書きの引落額 $amount・最新の見込み $latest")+
                if(d.suggestion!=null&&d.paidEdited)"\n"+word("你填写的实扣会保留","入力した引落額はそのまま残します")else "",Modifier.testTag("debit-stale"))
            YButton(word("按最新账单重新分配","最新の請求で充当し直す"),{update{it.reallocated(fresh)}},Modifier.testTag("debit-refresh"))
            YLink(word("保留草稿","下書きのまま"),{store(current().copy(suggestion=fresh.suggestion))},Modifier.testTag("debit-keep"))
        }
        refreshedPaid?.let{
            ReviewWarning(word("账单已变化，金额与分配已按最新账单更新","請求が変わったため、金額と充当を最新の請求で更新しました")+"：${paidLabel(it)} → ${paidLabel(d.suggestion?.paid.orEmpty())}",Modifier.testTag("debit-updated"))
        }
        if(refreshed)FinanceRefreshed()
        if(chooseDebit)Column(Modifier.anchor("existing")){
            FinancialRepaymentSummary(word("这笔扣款已经记过了吗？","この引落は記録済みですか？"),"finance-repay-existing-options"){
                possibleDebits.forEach{e->
                    YButton(e.merchant.ifBlank{word("未命名","名称なし")}+" · "+md(e.date)+" · "+s.accountMoney(e).display(),{
                        if(s.repayments.any{it.eventId==e.id})onOriginal(e.id)
                        else update{now->now.copy(existing=e.id,eventRevision=e.revision,debitObserved=true)}
                    },Modifier.fillMaxWidth().testTag("finance-repay-use-"+e.id),enabled=s.repayments.none{it.eventId==e.id&&it.debtAccountId!=account.id})
                }
                YButton(word("都不是","どれでもない"),{separateDebit=true},Modifier.fillMaxWidth().testTag("finance-repay-separate"))
            }
        }
        if(eventId==null&&statementSeed==null)priorPayments.forEach{e->
            YButton(word("查看原付款","元の支払を見る")+" · "+md(e.date)+" · "+s.accountMoney(e).display(),{onOriginal(e.id)},Modifier.fillMaxWidth())
        }
        val single=d.rows.singleOrNull()
        val targetName=when{
            d.settlePool->word("循环余额全额","循環残高の全額")
            d.rows.isEmpty()->word("不指定账单","請求を指定しない")
            single!=null->rowName(single)+(suggestion(single.billId)?.paid?.let{" · "+Money(currency,it).display()}.orEmpty())
            else->word("${d.rows.size} 项账单","請求 ${d.rows.size} 件")
        }
        Column(Modifier.testTag("finance-repay-target")){
            YSelectTrigger(word("还款目标","返済の対象"),choosing,{choosing=true}){
                YText(targetName,if(LocalYohaku.current.id=="journal")15 else 13,Modifier.weight(1f),lineHeightMultiplier=1.4f)
            }
        }
        YSegments(RepaymentType.entries.map{it.name to word(when(it){RepaymentType.NORMAL->"正常";RepaymentType.PARTIAL->"部分";RepaymentType.EARLY->"提前";RepaymentType.SETTLEMENT->"结清"},
            when(it){RepaymentType.NORMAL->"通常";RepaymentType.PARTIAL->"一部";RepaymentType.EARLY->"繰上";RepaymentType.SETTLEMENT->"完済"})},d.type,{type->
            if(type==d.type)return@YSegments
            val advance=type in listOf("EARLY","SETTLEMENT")
            update(follow=advance){now->
                var next=now.copy(type=type)
                if(now.settlePool)next=next.reallocated(freshDraft())
                if(!advance)next=next.copy(rows=next.rows.map{it.copy(settleBill=false)})
                else {
                    if(statementSeed==null)next=next.earlyDate(initialDate)
                    if(type=="SETTLEMENT" && next.targetsPool(poolSettlement(next.clearingDate),onlyPool))
                        next=startPoolSettlement(next)
                }
                next
            }
            if(advance)multiple=true
            if(current().settlePool)details=true
        },Modifier.testTag("repay-type"),tag="repay-type")
        if(early && !d.settlePool) {
            if(d.type=="SETTLEMENT" && pool!=null){
                val payoff=remember(proposalBook,proposalGraph,proposalRows,d.clearingDate){poolSettlement(d.clearingDate)}
                if(payoff!=null)YButton(word("结清循环余额","循環残高を完済")+" · "+Money(currency,payoff.principalMinor).display(),{
                    update(follow=true){startPoolSettlement(it)}
                    details=true
                },Modifier.fillMaxWidth().testTag("repay-settle-pool"))
                else if(d.rows.isEmpty()||d.rows.all{a->proposalRows.any{it.bill.id==a.billId&&it.plan.mode==pool.mode}})
                    YText(word("循环计划的剩余本金未知，请先重算计划，或手动填写。","循環プランの残元金が不明です。先に再計算するか、手入力してください。"),13,color=LocalYohaku.current.warm)
            }
            YActionRow{
                if(candidates.isNotEmpty())YButton(word("选择账单","請求を選ぶ"),{choosing=true},Modifier.testTag("repay-pick-bills"))
                if(settlementRows.isNotEmpty())YButton(word("免息费结清","利息・手数料なしで完済"),{waiving=true},Modifier.testTag("repay-waive"))
            }
            val count=d.rows.count{it.settleBill}
            if(count>0)YText(word("按实付息费结清 $count 期","実際の利息・手数料で $count 回分を完済"),13,color=LocalYohaku.current.accent)
        }
        Column(Modifier.anchor("source")){
            YSelect(word("实际付款账户","実際の支払口座"),d.source,listOf(null to word("请选择","選択してください"))+funds.map{it.id as String? to (it.name+" · "+it.currency)},{
                val newCurrency=currencyOf(it)
                update(follow=current().allocationsEdited && newCurrency==account.currency){now->
                    val changedCurrency=newCurrency!=(currencyOf(now.source)?:s.book.currency)
                    now.copy(source=it,paid=when{now.source==null && now.paid.isBlank() && newCurrency==account.currency->amount(account.currency,scope.suggestedMinor);changedCurrency->"";else->now.paid},sourceFee=if(changedCurrency)"" else now.sourceFee,
                        sourceFeeBase=if(changedCurrency)"" else now.sourceFeeBase,existing=eventId,eventRevision=now.eventRevision.takeIf{eventId!=null},
                        linkedTransfer=null,debitObserved=false,
                        paymentEvidence=if(changedCurrency)"" else now.paymentEvidence,explainedInSource=if(changedCurrency)"" else now.explainedInSource,
                        paidManual=if(changedCurrency)false else now.paidManual)
                }
                if(newCurrency!=null&&newCurrency!=account.currency){details=true;moreParts=true}
            },columns=2)
            Issue("source")
        }
        val billAmount=(if(d.singleTarget==true)currentSuggestion?.paid else scope.suggestedMinor.takeUnless{d.allocationsEdited})?.takeIf{sameCurrency&&old==null&&!outdated}
        Column(Modifier.anchor("paid")){
            YField(word("实际扣款总额","実出金総額")+" · "+sourceCurrency,d.paid,{
                if(it!=current().paid)update{now->now.copy(paid=it,paidManual=true)}
                if(paidSuggestion?.differsFromPaid(it,Currency.valueOf(sourceCurrency))==true){details=true;editParts=true}
            },numeric=true,info=billAmount?.let{word("账单金额已扣除分到本期、但还没减少欠款的付款。","請求額からは、今回に充当済みでまだ残債に反映していない支払を差し引いています。")})
            if(billAmount!=null && billAmount!=minor(d.paid))YLink(word("账单 ${Money(currency,billAmount).display()}","請求額 ${Money(currency,billAmount).display()}"),
                {update{now->now.copy(paid=amount(account.currency,billAmount),paidManual=false)}},Modifier.testTag("repay-use-bill-amount"))
            Issue("paid")
        }
        Column(Modifier.testTag("finance-repay-payment-date")) {
            YDateFields(listOf(YDateField("date",word("实际付款日期","実際の支払日"),d.date)),dateOwner,{dateOwner=it},{_,v->update{now->now.copy(date=v,dateManual=true,clearingDate=if(now.clearingDate==now.date)v else now.clearingDate)}},group="payment")
            if(old==null && scheduled!=null && scheduled!=d.date)YLink(word("约定 ${md(scheduled)}","予定日 ${md(scheduled)}"),
                {update{now->now.copy(date=scheduled,dateManual=true,clearingDate=if(now.clearingDate==now.date)scheduled else now.clearingDate)}},Modifier.testTag("repay-use-bill-date"))
        }
        FinancialRepaymentSummary(word("金额构成","金額の内訳"),"finance-repay-allocation-summary"){
            val unknown=word("未知","不明")
            fun display(value:String)=runCatching{money(account.currency,value)?.display()}.getOrNull()?:unknown
            if(d.cashOnly)YText(word("只记扣款，不会减少欠款","引落だけを記録し、債務は減りません"),13,color=LocalYohaku.current.warm)
            else {
                YText(repaymentComposition(display(d.principal),display(d.interest),display(d.fee)),13)
                if(!d.periodOnly) {
                    val total=sumAmounts(currency,listOf(d.principal,d.interest,d.fee))
                    val assigned=if(d.settlePool)total else sumAmounts(currency,d.rows.flatMap{listOf(it.principal,it.interest,it.fee)})
                    RepaymentBalance(currency,minor(d.paid).takeIf{sameCurrency},minor(d.sourceFee.ifBlank{"0"}),minor(receipt),minor(total),minor(assigned)){
                        if(it!="paid")editParts=true
                        reveal(it)
                    }
                    if(unresolvedRows.isNotEmpty()&&d.rows.size>1){
                        YText(word("${unresolvedRows.size} 项金额未填","${unresolvedRows.size} 件の金額が未入力"),13,Modifier.testTag("repay-unresolved"),color=LocalYohaku.current.warm)
                        unresolvedRows.forEach{i->YLink(rowName(d.rows[i])+" · "+missingText(i),{reveal("row-$i")},Modifier.testTag("repay-unresolved-$i"))}
                    }
                    val reset=d.rows.isNotEmpty()&&!d.settlePool&&(d.manualReceipt||d.enteredComponents.isNotEmpty())
                    val follow=(d.rows.isNotEmpty()||d.settlePool)&&d.paidEdited&&sameCurrency&&!d.debitObserved&&d.existing==null&&statementSeed==null
                    if(reset||follow)YActionRow{
                        if(reset)YLink(word("恢复自动合计","自動集計に戻す"),{
                            update(follow=true){now->now.allocate(now.rows,currency,reset=true).copy(singleTarget=now.singleTarget)}
                        },Modifier.testTag("repay-reset-totals"))
                        if(follow)YLink(word("更新实扣","実出金額を更新"),{update(follow=true){now->now.copy(paidManual=false)}},Modifier.testTag("repay-follow-parts"))
                    }
                }
            }
            if(!d.cashOnly&&!d.periodOnly){
                // With several bills, the name opens the row the notice is about.
                @Composable fun BillLineLink(row:FinancialStatementRow){
                    val index=d.rows.indexOfFirst{it.billId==row.bill.id}
                    if(d.rows.size>1)YLink(rowName(d.rows[index]),{reveal("row-$index")},Modifier.testTag("repay-open-row-$index"),arrow=true)
                }
                if(d.singleTarget==true)singleRow?.let{BillRefundHint(s,it,currency){value->update(follow=true){now->now.copy(principal=amount(account.currency,value),enteredComponents=now.enteredComponents+"principal")}}}
                // Raising the bill is part of the same correction, so it stays in sight while the bill rows are folded.
                Column(Modifier.anchor("over"),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    overages.forEach{(row,over)->
                        BillLineLink(row)
                        BillOverageNotice(row,over,currency){keepDraft=true;correctedBill=over.raised;correcting=row.bill.id}
                    }
                    if(!d.settlePool)d.rows.mapNotNull{a->proposalRows.find{it.bill.id==a.billId}}.filter{row->!row.bill.confirmed&&(row.outstanding.feeUnknown||suggestion(row.bill.id)?.principal==null)&&overages.none{it.first===row}}.forEach{row->
                        val gap=if(row.outstanding.feeUnknown)word("账单的息费未知","請求の利息・手数料が不明")else word("账单金额未知","請求額が不明")
                        BillLineLink(row)
                        YText(gap,13,Modifier.testTag("repay-bill-unknown-${row.bill.id}"),color=LocalYohaku.current.warm)
                        YButton(word("按官方明细确认这期","公式明細どおりに確定"),{
                            correctedBill=if(d.confirmed)statedBill(row,d.rows.first{it.billId==row.bill.id},currency)else null
                            keepDraft=correctedBill!=null;correct(row.bill.id)
                        },Modifier.testTag("repay-bill-confirm-${row.bill.id}"))
                    }
                }
            }
            if(needsConfirmation)YText(word("扣款信息已变更，请重新确认平台明细。","引落情報が変わりました。返済先の明細を再確認してください。"),12,color=LocalYohaku.current.warm)
        }
        val basisMode=if(d.cashOnly)2 else if(d.confirmed)1 else 0
        val basisNames=listOf(word("按账单推算","請求から計算"),word("按平台明细","返済先の明細"),word("只记扣款","引落のみ"))
        fun short(value:String)=runCatching{money(account.currency,value)?.display()}.getOrNull()?:"?"
        val charges=sumAmounts(currency,listOf(d.interest,d.fee))
        YDisclosure(word("填写金额构成","金額の内訳を入力"),details,{details=!details},Modifier.anchor("basis"),toggleTag="finance-repay-details",
            summary=basisNames[basisMode]+if(d.cashOnly){if(d.principal.isNotBlank()||d.received.isNotBlank())word(" · 已填写"," · 入力あり") else ""} else word(" · 本金 ${short(d.principal)} · 息费 ${short(charges)}"," · 元金 ${short(d.principal)} · 利息等 ${short(charges)}")){
            YSegments(basisNames.withIndex().map{it.index to it.value},basisMode,{mode->
                update{now->now.copy(confirmationChoice=mode==1,cashOnly=mode==2,platformDate=if(mode==1)now.platformDate?:initialDate else null)}
            },Modifier.testTag("repay-basis"),tag="repay-basis")
            Issue("basis")
            if(d.cashOnly)YText(word("保存后不会减少欠款","保存しても債務は減りません"),13,color=LocalYohaku.current.warm)
            else {
                val unknownParts=listOf(d.principal,d.interest,d.fee).any{it.isBlank()}
                val fields=d.confirmed||editParts||unknownParts||d.enteredComponents.isNotEmpty()||d.receiptEntered||!sameCurrency
                if(currentSuggestion?.split==false)YText(word("账单的利息和费用未知，请按实际填写。","請求の利息・手数料が不明です。実際の額を入力してください。"),12,color=LocalYohaku.current.warm)
                if(!fields){
                    RecordFacts(listOf(word("本金","元金") to short(d.principal),word("利息","利息") to short(d.interest),word("费用","手数料") to short(d.fee)))
                    YLink(word("修改","修正"),{editParts=true},Modifier.testTag("repay-edit-parts"))
                }else {
                    fun part(name:String,change:(RepaymentDraft)->RepaymentDraft)=update(follow=current().let{it.rows.isNotEmpty()||it.settlePool}){now->
                        change(now).let{it.copy(enteredComponents=it.enteredComponents+name)}
                    }
                    Column(Modifier.anchor("received")){
                        YField(word("平台实际收到","返済先の実受取額")+" · "+account.currency,receipt,{if(it!=current().receipt(currency))update(follow=true){now->now.copy(received=it,receiptEntered=true,explainedInSource="")}},numeric=true,
                            placeholder=if(!d.confirmed)word("本金＋利息＋费用（自动）","元金＋利息＋手数料（自動）") else null)
                        Issue("received")
                    }
                    Column(Modifier.anchor("principal")){
                        YField(word("已还本金","返済元金")+" · "+account.currency,d.principal,{if(!current().settlePool)part("principal"){now->now.copy(principal=it)}},numeric=true,readOnly=d.settlePool)
                        Issue("principal")
                    }
                    Column(Modifier.anchor("interest")){
                        FeeField(word("实付利息","実支払利息")+" · "+account.currency,d.interest,{part("interest"){now->now.copy(interest=it,interestManual=true,interestDerived=false)}},
                            placeholder=if(d.confirmed)word("必填","必須")else word("未知","不明"))
                        Issue("interest")
                    }
                    Column(Modifier.anchor("fee")){
                        FeeField(word("平台费用","返済先手数料")+" · "+account.currency,d.fee,{part("fee"){now->now.copy(fee=it)}},
                            placeholder=if(d.confirmed)word("必填","必須")else word("未知","不明"))
                        Issue("fee")
                    }
                }
                if(account.currency!=s.book.currency)Column(Modifier.anchor("feeBase")){
                    YField(feeBaseLabel+" · "+s.book.currency,d.feeBase,{update{now->now.copy(feeBase=it)}},numeric=true)
                    Issue("feeBase")
                }
                if(d.confirmed)YDateFields(listOf(YDateField("platform",word("平台确认日","返済先の確認日"),d.platformDate?:d.clearingDate)),dateOwner,{dateOwner=it},{_,v->update{now->now.copy(platformDate=v)}},group="platform")
            }
            YDisclosure(word("更多明细","その他の明細"),moreParts,{moreParts=!moreParts},toggleTag="repay-more-parts",
                summary=if(filledParts>0)word("已填 $filledParts 项","$filledParts 件入力済み") else ""){
                YField(word("总扣款内含付款端费用","実出金総額に含む出金側手数料")+" · "+sourceCurrency,d.sourceFee,{update(follow=current().let{now->now.rows.isNotEmpty()&&!now.periodOnly}){now->now.copy(sourceFee=it)}},numeric=true,placeholder=if(sameCurrency)"0" else null)
                if(sourceCurrency!=s.book.currency)Column(Modifier.anchor("sourceFeeBase")){
                    YField(sourceFeeBaseLabel+" · "+s.book.currency,d.sourceFeeBase,{update{now->now.copy(sourceFeeBase=it)}},numeric=true)
                    Issue("sourceFeeBase")
                }
                if(!sameCurrency)YField(word("实收或已知金额构成折合付款币种","受取額・確認済みの内訳の支払通貨換算額")+" · "+sourceCurrency,d.explainedInSource,{update{now->now.copy(explainedInSource=it)}},numeric=true)
                YField(word("付款核对凭据","支払照合の根拠"),d.paymentEvidence,{update{now->now.copy(paymentEvidence=it)}})
                Column(Modifier.anchor("clearingDate").testTag("finance-repay-clearing-date")) { YDateFields(listOf(YDateField("clearingDate",word("还款生效日","返済の適用日"),d.clearingDate)),dateOwner,{dateOwner=it},{_,v->update{now->now.copy(clearingDate=v)}},group="clearing") }
            }
        }
        val assignedTotal=sumAmounts(currency,d.rows.flatMap{listOf(it.principal,it.interest,it.fee)})
        if(!d.settlePool||d.rows.isNotEmpty())YDisclosure(word("账单","請求"),multiple,{multiple=!multiple},toggleTag="finance-repay-multiple-targets",
            summary=if(d.periodOnly)word("归入本期","今回の期間に充当") else if(d.singleTarget!=true&&d.rows.isNotEmpty())listOfNotNull(word("${d.rows.size} 项","${d.rows.size} 件"),minor(assignedTotal)?.let{Money(currency,it).display()}).joinToString(" · ") else targetName){
            if(d.periodOnly){
                YText(word("已归入本期，未指定账单","今回の期間に充当済み・請求は未指定"),13)
                YLink(word("改为指定账单","請求を指定する"),{update{now->now.copy(periodOnly=false)}},Modifier.testTag("repay-leave-period"))
            }
            val principalLeft=if(d.settlePool)null else minor(d.principal)?.let{all->minor(sumAmounts(currency,d.rows.map{it.principal}))?.let{all-it}?:all.takeIf{d.rows.isEmpty()}}
            if(principalLeft!=null&&principalLeft>0)YText(word("${Money(currency,principalLeft).display()} 本金未分配，不会自动结清账单","元金 ${Money(currency,principalLeft).display()} は未充当です。請求は自動で精算されません"),13,Modifier.testTag("repay-unassigned"),color=LocalYohaku.current.warm)
            if(d.settlePool&&d.rows.isNotEmpty())YText(word("其余本金归入循环计划","残りの元金は循環プランに充当します"),13)
            d.rows.forEachIndexed{i,a->
                val target=proposalRows.find{it.bill.id==a.billId}
                val total=minor(sumAmounts(currency,listOf(a.principal,a.interest,a.fee)))
                val open=openRow==i||d.singleTarget==true
                @Composable fun body(){
                    Issue("row-$i")
                    if(d.singleTarget!=true)target?.let{BillRefundHint(s,it,currency){value->row(i){row->row.copy(principal=amount(account.currency,value))}}}
                    if(a.billId in settlementRows)SettlementToggle(a){settle->rowDetail(i){row->row.copy(settleBill=settle)}}
                    if(d.singleTarget!=true){
                        YField(word("分配本金","充当元金"),a.principal,{row(i){row->row.copy(principal=it)}},numeric=true)
                        YField(word("分配利息","充当利息"),a.interest,{row(i){row->row.copy(interest=it)}},numeric=true)
                        YField(word("分配费用","充当手数料"),a.fee,{row(i){row->row.copy(fee=it)}},numeric=true)
                    }
                    val more=openRowMore==i
                    YDisclosure(word("更多","その他"),more,{openRowMore=if(more)null else i},toggleTag="repay-row-more-$i",summary=listOfNotNull(contracts.find{it.id==a.contractId&&a.billId!=null}?.name,a.credited.takeIf{it.isNotBlank()}).joinToString(" · ")){
                        if(contracts.isNotEmpty()&&a.billId!=null)YSelect(word("目标合同","対象の契約"),a.contractId,listOf(null to word("不指定","指定なし"))+contracts.map{it.id as String? to it.name},{id->
                            rowDetail(i){row->row.copy(contractId=id,credited="",creditEvidence="")}
                        })
                        val confirmed=suggestion(a.billId).takeIf{bills.find{b->b.id==a.billId}?.confirmed==true}
                        Column(Modifier.anchor("credit-$i"),verticalArrangement=Arrangement.spacedBy(14.dp)){
                            CreditEvidenceFields(a,account.currency,creditedLabel,creditEvidenceLabel,contractOrder(a.billId),confirmed){change->
                                if(current().singleTarget==true)update{now->change(now.rows.single()).let{now.copy(rows=listOf(it),principal=it.principal,interest=it.interest,fee=it.fee)}}
                                else row(i,change)
                            }
                            Issue("credit-$i")
                        }
                        if(d.singleTarget==true && a.credited.isNotBlank())YButton(word("只确认还的是这张账单，金额构成以后补","充当先だけ確認し、内訳は後で補う"),{
                            update{now->now.copy(rows=now.rows.map{it.copy(principal="",interest="",fee="")},principal="",interest="",fee="",
                                received="",receiptEntered=false,interestDerived=false,confirmationChoice=false,enteredComponents=emptySet())}
                        },Modifier.fillMaxWidth())
                        if(d.singleTarget==true)YButton(word("单独填写分配额","充当額を個別に入力"),{update{now->now.copy(singleTarget=false,allocationsEdited=true)};openRow=0},Modifier.testTag("finance-repay-independent"),haptic=Haptic.ToggleOn)
                    }
                    if(!d.settlePool)YLink(word("移除","外す"),{openRow=null;openRowMore=null;allocate{now->now.rows.filterIndexed{n,_->n!=i}}},Modifier.testTag("repay-row-remove-$i"),danger=true)
                }
                Column(Modifier.fillMaxWidth().anchor("row-$i").testTag("finance-repay-allocation-$i")){
                    if(d.singleTarget==true)Column(verticalArrangement=Arrangement.spacedBy(14.dp)){body()}
                    else YDisclosure(rowName(a),open,{openRow=if(open)null else i},toggleTag="finance-repay-row-$i",
                        summary=if(true in missing(a))word("待补：","未入力：")+missingText(i) else (if(a.settleBill)word("结清 ","完済 ") else word("分配 ","充当 "))+(total?.let{Money(currency,it).display()}?:"—")){body()}
                }
            }
            if(!early&&!d.settlePool)YButton(word("选择账单","請求を選ぶ"),{choosing=true},Modifier.fillMaxWidth().testTag("repay-pick-bills"),enabled=candidates.isNotEmpty()||contracts.isNotEmpty())
        }
        val transfers=s.transfers.filter{it.toAccountId==d.source&&it.eventId in s.visibleById}
        val reused=d.existing?.let{s.visibleById[it]}
        YDisclosure(word("关联","関連付け"),links,{links=!links},toggleTag="finance-repay-link-existing",summary=listOfNotNull(
            reused?.takeIf{eventId==null}?.let{it.merchant.ifBlank{word("已有付款","既存の支払")}+" · "+md(it.date)},d.linkedTransfer?.let{transferLabel(s,it)}).ifEmpty{listOf(word("无","なし"))}.joinToString(" / ")) {
            if(eventId==null) {
                val payments=s.visibleEvents.mapNotNull{e->
                    if(e.kind !in listOf(EntryKind.EXPENSE.name,EntryKind.REPAYMENT.name) || s.repayments.any{it.eventId==e.id} || funds.none{it.id==e.accountId})return@mapNotNull null
                    val debit=s.storedPostingsByEvent[e.id].orEmpty().singleOrNull{it.accountId==e.accountId && it.confirmed && it.deltaMinor== -s.accountMoney(e).minor}
                    debit?.let{e to it}
                }
                YSelect(word("付款来源","支払の記録"),d.existing,listOf(null to word("记录新的实际付款","新しい支払を記録"))+
                    payments.map{(e,p)->e.id as String? to (p.date+" · "+e.merchant+" · "+s.accountMoney(e).display())},{id->
                    val payment=payments.firstOrNull{it.first.id==id}
                    val event=payment?.first
                    val debit=payment?.second
                    update{now->now.copy(existing=id,eventRevision=event?.revision,source=event?.accountId?:now.source,paid=debit?.let{amount(it.currency,-it.deltaMinor)}?:now.paid,
                        date=debit?.date?:now.date,clearingDate=debit?.date?:now.clearingDate,debitObserved=debit!=null,explainedInSource="",
                        sourceFee=if(event?.accountId==now.source)now.sourceFee else "",sourceFeeBase=if(event?.accountId==now.source)now.sourceFeeBase else "")}
                    details=true
                })
            }
            if(d.existing!=null)YText(word("不会重复扣款","重複して出金しません"),12)
            YSelect(word("先前的换汇或转账","先行する両替・振替"),d.linkedTransfer,listOf(null to word("不关联","関連付けない"))+transfers.map{it.eventId as String? to transferLabel(s,it.eventId)},{update{now->now.copy(linkedTransfer=it)}},Modifier.testTag("repay-linked-transfer"))
        }
        YDisclosure(word("备注","メモ"),other,{other=!other},toggleTag="finance-repay-other",summary=d.note){
            YField(word("备注","メモ"),d.note,{update{now->now.copy(note=it)}})
        }

        FinancialDraftNotice()
        statementSeed?.let{StatementFundingSource(s,it)}
    }
}

/** Compare adjacent amounts, never net discrepancies that can cancel each other out. */
@Composable private fun RepaymentBalance(currency:Currency,paid:Long?,sourceFee:Long?,receipt:Long?,total:Long?,assigned:Long?,focus:(String)->Unit){
    fun amount(value:Long)=Money(currency,value).display()
    val differences=mutableListOf<Pair<String,String>>()
    val expected=if(receipt!=null&&sourceFee!=null&&sourceFee<=Long.MAX_VALUE-receipt)receipt+sourceFee else null
    fun compare(left:Long?,right:Long?,target:String,more:String,less:String){
        if(left==null||right==null||left==right)return
        differences+=target to ((if(left>right)more else less)+" "+amount(Math.abs(left-right)))
    }
    compare(paid,expected,"paid",word("实扣多了","実出金の超過"),word("实扣还差","実出金の不足"))
    compare(receipt,total,"received",word("实收多于金额构成合计","受取額が内訳より多い"),word("实收少于金额构成合计","受取額が内訳より少ない"))
    compare(total,assigned,"principal",word("金额构成合计多于分配","内訳が充当額より多い"),word("金额构成合计少于分配","内訳が充当額より少ない"))
    if(paid!=null&&expected!=null&&sourceFee!=null&&receipt!=null){
        val fee=sourceFee.takeIf{it>0}?.let{word(" + 付款手续费 "," ＋ 振込手数料 ")+amount(it)}.orEmpty()
        val sign=if(paid==expected)" = " else " ≠ "
        YText(word("实扣 ","実出金 ")+amount(paid)+sign+word("实收 ","受取額 ")+amount(receipt)+fee,13)
        val amounts=listOfNotNull(paid-sourceFee,receipt,total,assigned)
        val larger=amounts.max()
        if(larger>0)SpendMeter(amounts.min().toFloat()/larger)
    }
    @Composable fun difference(item:Pair<String,String>){
        YLink(item.second,{focus(item.first)},Modifier.testTag("repay-gap-${item.first}"),arrow=true)
    }
    if(differences.size==1)difference(differences.single())
    else if(differences.size>1){
        var expanded by remember{mutableStateOf(false)}
        YDisclosure(word("${differences.size} 处差额","差額 ${differences.size} 件"),expanded,{expanded=!expanded},
            summary=differences.first().second,toggleTag="repay-differences"){
            differences.forEach{difference(it)}
        }
    }
}

/** A transfer or exchange named by its day, accounts and amount. */
@Composable internal fun transferLabel(s:BookSnapshot,eventId:String):String {
    val transfer=s.transfers.firstOrNull{it.eventId==eventId}
    val event=s.visibleById[eventId]
    if(transfer==null||event==null)return word("记录已移入回收站","記録はごみ箱にあります")
    fun name(id:String)=s.accounts.firstOrNull{it.id==id}?.name?:"—"
    return md(transfer.fromDate)+" · "+name(event.accountId)+" → "+name(transfer.toAccountId)+" · "+Money(Currency.valueOf(transfer.toCurrency),transfer.toMinor).display()
}

/** A confirmed bill keeps the full purchase, so a later refund has to be taken off by hand. */
@Composable private fun BillRefundHint(s:BookSnapshot,row:FinancialStatementRow,currency:Currency,onPrincipal:(Long)->Unit) {
    val refunded=row.plan.sourceEventId?.let{s.confirmedRefunds[it]}.orEmpty().filter{it.id in s.visibleById}.sumOf{refund->
        s.storedPostingsByEvent[refund.id].orEmpty().filter{it.confirmed&&it.accountId==row.plan.accountId}.sumOf{-it.deltaMinor}}
    val gross=row.plan.sourceEventId?.let{s.visibleById[it]}?.let{s.accountMoney(it).minor}
    val owed=row.outstanding.principalMinor
    if(refunded<=0||owed==null||row.plan.mode!="SINGLE"||row.bill.principalMinor!=gross)return
    val left=(owed-refunded).coerceAtLeast(0)
    YLink(word("含退款 −${Money(currency,refunded).display()}，可抵 ${Money(currency,left).display()}","返金 −${Money(currency,refunded).display()} を含む・充当可能 ${Money(currency,left).display()}"),
        {onPrincipal(left)},Modifier.testTag("repay-refund-${row.bill.id}"))
}

/** How far a bill has to be raised before the typed amounts fit it. */
@Composable private fun BillOverageNotice(row:FinancialStatementRow,over:BillOverage,currency:Currency,onRaise:()->Unit) {
    YText(if(over.excessMinor>0)word("比账单待付多 ${Money(currency,over.excessMinor).display()}","請求の未払額より ${Money(currency,over.excessMinor).display()} 多い")
        else word("本金或息费超过账单","元金または利息・手数料が請求を超えています"),13,Modifier.testTag("repay-over-${row.bill.id}"),color=LocalYohaku.current.warm)
    YButton(word("把账单改为 ${Money(currency,over.totalMinor).display()}","請求を ${Money(currency,over.totalMinor).display()} に修正"),onRaise,Modifier.testTag("repay-raise-${row.bill.id}"))
}

@Composable private fun CreditEvidenceFields(a:AllocationDraft,currency:String,creditedLabel:String,evidenceLabel:String,order:AllocationOrder?,suggestion:RepaymentSuggestion?,onChange:((AllocationDraft)->AllocationDraft)->Unit){
    YField(creditedLabel+" · "+currency,a.credited,{onChange{row->row.copy(credited=it)}},numeric=true)
    YField(evidenceLabel,a.creditEvidence,{onChange{row->row.copy(creditEvidence=it)}})
    if(order!=null){
        val label=if(order==AllocationOrder.FEES_FIRST)word("先息费后本金","利息・手数料を先に充当") else word("先本金后息费","元金を先に充当")
        YText(word("合同顺序","契約の充当順序")+" · "+label,12)
    }
    val unit=Currency.valueOf(currency)
    val credited=runCatching{Money.parse(a.credited,unit).minor}.getOrNull()?.takeIf{a.creditEvidence.isNotBlank()}
    val split=when{
        credited==null || suggestion==null->null
        credited==suggestion.paid && suggestion.principal!=null && suggestion.split->suggestion
        order!=null->suggestion.contractSplit(credited,order)
        else->null
    }
    if(split!=null)YButton(word("带入已核账单的金额构成","確認済み請求の内訳を反映"),{
        fun value(n:Long?)=n?.let{Money(unit,it).decimal.toPlainString()}.orEmpty()
        onChange{row->row.copy(principal=value(split.principal),interest=value(split.interest),fee=value(split.fee))}
    },Modifier.fillMaxWidth())
}


@Composable private fun SettlementToggle(row:AllocationDraft,onChange:(Boolean)->Unit){
    YToggle(word("按本次实付息费结清本期","今回の利息・手数料でこの回を完済"),row.settleBill,
        onChange,Modifier.testTag("repay-settle-"+row.billId))
}
