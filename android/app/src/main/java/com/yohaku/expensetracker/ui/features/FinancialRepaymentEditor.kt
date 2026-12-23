package com.yohaku.expensetracker.ui.features

import com.yohaku.expensetracker.ui.haptics.Haptic
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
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
        YSheet(word("本次扣款","今回の引落"),onClose){YText(word("这次扣款已无需备款。","この引落の準備は完了しています。"),14)};return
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
        FinancialRepaymentEditorContent(s,account,finance,vm,::leave,scope,summary.rows,stale,today){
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
    // Supplement the original payment against the bill before its own pending credit.
    val proposalRows=remember(s,finance,statement,old){
        if(old==null)statement else {
            val book=s.copy(repayments=s.repayments.filterNot{it.eventId==eventId},repaymentAllocations=s.repaymentAllocations.filterNot{it.eventId==eventId})
            val graph=finance.copy(repayments=book.repayments,repaymentAllocations=book.repaymentAllocations)
            book.statementRows(graph,graph.plans.filter{it.active&&it.accountId==account.id},stale,initialDate)
        }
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
        if(statementSeed!=null && event==null){
            draft=draft.copy(note=statementSeed.row.summary)
            if(statementSeed.row.direction=="in")draft=draft.copy(received=statementSeed.row.settlement.amount)
        }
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
    val stored=remember(encoded){vm.repository.json.decodeFromString<RepaymentDraft>(encoded)}
    val normalized=remember(stored){
        val draft=if(stored.singleTarget==null)stored.copy(singleTarget=stored.canShareComposition())else stored
        // Resume independent allocations saved by the old editor with stale header suggestions.
        if(draft.paidManual==null && draft.singleTarget==false && draft.existing==null && !draft.periodOnly &&
            draft.suggestion!=null && draft.rows!=draft.suggestion.rows){
            val restored=draft.allocate(draft.rows,currency).copy(paidManual=draft.paidEdited)
            if(statementSeed==null && s.accounts.find{it.id==draft.source}?.currency==account.currency)restored.followReceipt(currency) else restored
        }else draft
    }
    val payerCurrency=s.accounts.firstOrNull{it.id==normalized.source}?.currency?.let(Currency::valueOf)
    val sameCurrency=payerCurrency==currency
    // Pre-v52 drafts could suggest platform confirmation automatically. Only an explicit choice attests it.
    val d=normalized.copy(confirmed=normalized.confirmationChoice==true,received=normalized.received.takeUnless{normalized.suggestedReceipt}.orEmpty(),suggestedReceipt=false)
    var needsConfirmation by remember{mutableStateOf(false)}
    fun update(value:RepaymentDraft,follow:Boolean=false){
        var next=value.withReceiptInterest(currency).withSingleAllocation()
        if(follow && statementSeed==null && s.accounts.find{it.id==next.source}?.currency==account.currency)
            next=next.followReceipt(currency)
        if(d.explainedInSource.isNotBlank() && !next.manualReceipt &&
            listOf(next.principal,next.interest,next.fee)!=listOf(d.principal,d.interest,d.fee)) {
            next=next.copy(explainedInSource="")
        }
        // Changing previously attested bank facts requires a fresh clearing decision.
        if(next.confirmationChoice!=d.confirmationChoice)needsConfirmation=false
        if((old!=null||d.debitObserved||next.existing!=d.existing) && d.confirmationChoice==true && next.confirmationChoice==true && (next.source!=d.source || next.date!=d.date ||
                next.paid.toBigDecimalOrNull()?.stripTrailingZeros()!=d.paid.toBigDecimalOrNull()?.stripTrailingZeros() ||
                d.sourceFee.isNotBlank() && next.sourceFee!=d.sourceFee || d.existing!=next.existing)) {
            next=next.copy(confirmationChoice=null);needsConfirmation=true
        }
        encoded=vm.repository.json.encodeToString(next)
    }
    fun allocate(rows:List<AllocationDraft>,reset:Boolean=false) {
        val next=d.allocate(rows,currency,reset)
        update(next,follow=true)
    }
    fun row(index:Int,value:AllocationDraft){allocate(d.rows.mapIndexed{i,a->if(i==index)value else a})}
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
    fun label(row:FinancialStatementRow):String {
        val purchase=row.plan.sourceEventId?.let{s.visibleById[it]?.date}
        val due=suggestion(row.bill.id)?.paid?.let{Money(currency,it).display()}
        return listOfNotNull(row.plan.name,row.bill.number.toString(),row.bill.date,purchase,due).joinToString(" · ")
    }
    val early=d.type in listOf("EARLY","SETTLEMENT")
    val settlementRows=if(early && account.type=="CREDIT")candidates.filter{
        it.bill.id in selectedIds && it.plan.mode in setOf("SINGLE","INSTALLMENT") && it.outstanding.principalMinor!=null
    }.associateBy{it.bill.id} else emptyMap()
    var waiving by remember{mutableStateOf(false)}
    if(waiving)RepaymentBillPicker(settlementRows.values.toList(),emptySet(),::label,{waiving=false},waive=true){chosen->
        val rows=d.rows.map{a->if(a.billId in chosen)a.copy(interest=amount(account.currency,0),fee=amount(account.currency,0),settleBill=true) else a}
        if(d.singleTarget==true)update(d.copy(rows=rows,interest=rows.single().interest,fee=rows.single().fee,
            enteredComponents=d.enteredComponents-setOf("interest","fee"),interestManual=false,interestDerived=false),follow=true)
        else allocate(rows)
        waiving=false
    }
    var choosing by remember{mutableStateOf(false)}
    if(choosing)RepaymentBillPicker(candidates,selectedIds,::label,{choosing=false}){chosen->
        val retained=d.rows.filter{it.billId in chosen || it.billId==null&&it.contractId!=null}
        allocate(retained+chosen.filterNot{it in selectedIds}.map(::allocation))
        choosing=false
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
    var other by financialField("repaymentOther"){old!=null||d.type!=RepaymentType.NORMAL.name||d.note.isNotBlank()}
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
        val payer=d.source?:statement.firstOrNull{it.bill.id==targetBill}?.cashAccountId?.takeIf{id->funds.any{it.id==id}}
        val currency=s.accounts.firstOrNull{it.id==payer}?.currency
        update(d.copy(source=payer,paid=if(d.debitObserved || d.paidEdited || request!=null)d.paid else amount(currency?:account.currency,next?.paid?.takeIf{currency==account.currency}),principal=amount(account.currency,next?.principal),interest=amount(account.currency,next?.interest),interestManual=false,fee=amount(account.currency,next?.fee),enteredComponents=emptySet(),interestDerived=false,rows=if(value==null)emptyList()else listOf(AllocationDraft(targetBill,targetContract))),follow=next?.split==true && request==null)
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
    val unresolvedRows=d.rows.mapIndexedNotNull{i,a->
        val missing=listOf(a.billId==null&&a.contractId==null,a.principal.isBlank(),a.interest.isBlank(),a.fee.isBlank())
        if(missing.none{it})null else {
            val target=candidates.find{it.bill.id==a.billId}
            val name=target?.let{"${it.plan.name} · ${it.bill.date} · "}.orEmpty()
            "#${i+1}  "+name+missingLabels.filterIndexed{index,_->missing[index]}.joinToString(" / ")
        }
    }
    val r=review?.takeIf{it.repaymentInput?.debtAccountId==account.id&&it.before.ledger.book.id==s.book.id}
    val priorPayments=s.recordedPeriodPayments(account.id,targets.map{it.bill.id}.toSet(),request?.requestId,scheduled,scope.payer)
    var debitAnswered by financialField("debitAnswered"){false}
    val overdue=scheduled!=null && scheduled<initialDate && old==null && event==null && statementSeed==null
    var correcting by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf<String?>(null)}
    correcting?.let{id->
        FinancialBillConfirmationEditor(s,account.id,finance.bills.first{it.id==id},currency,vm,{correcting=null})
        return
    }
    @Composable fun correction(){
        if(targets.size==1)YLink(word("纠正账单实数","請求の実額を訂正"),{correcting=targets.single().bill.id},Modifier.testTag("debit-correct"))
        else if(targets.isNotEmpty())YSelect(word("纠正账单实数","請求の実額を訂正"),null as String?,
            listOf(null to word("选择要纠正的账单","訂正する請求を選択"))+targets.map{it.bill.id as String? to (it.plan.name+" · "+it.bill.date)},{correcting=it})
    }
    if(overdue && priorPayments.isEmpty() && !debitAnswered && "encoded" !in requireNotNull(LocalFinancialDraft.current).fields){
        val date=requireNotNull(scheduled)
        val all=balanceReviewProjections()
        val original=remember(finance,date){finance.statementTotalsByDebitDate()[account.id to date]?.takeIf{it.status=="confirmed"&&it.money.currency==currency}}
        val cycle=remember(original,date,s.cardRules,account){
            if(original==null)null else statementCycles(account,s.cardRules).takeWhile{it.start.toString()<=date}.singleOrNull{
                if(original.month!=null)it.closingMonth.toString()==original.month else it.paymentDate.toString()==date
            }
        }
        val local=remember(s,finance,all,cycle,initialDate){
            cycle?.let{
                val saved=finance.currentRequests().find{it.accountId==account.id&&it.originalPeriod==cycle.closingMonth.toString()}
                val today=LocalDate.parse(initialDate)
                if(saved!=null)s.requestDetail(finance,saved.input(),today,all,saved).localMinor
                else s.periodComposition(finance,account.id,cycle.closingMonth,today,finance.statementBatches).periodLocalTotal(0)
            }
        }
        val difference=if(original!=null&&local!=null)original.money.minor-local else null
        val mismatch=difference!=null&&difference!=0L
        FinancialFlow(word("扣了吗？","引き落とされましたか？"),0,onClose,onClose,showActions=false,actions={}){
            FinancialRepaymentSummary(account.name,"finance-debit-check"){
                RecordFacts(listOf(word("原约定日 · 已逾期","引落予定日・期日超過") to scheduled.orEmpty(),
                    word("付款账户","支払口座") to (source?.name?:word("未确定","未定"))))
                if(original!=null){
                    val closing=original.closing?.let{md(it)}
                    ReviewComparison(original.money.display()+if(closing!=null)"\n"+account.name+word(" · $closing 结账","・$closing 締め") else "",
                        financialAmount(currency,local),word("原件确定额","原本の確定額"),word("账本本期合计","帳簿の今回分合計"))
                    if(mismatch)RecordFacts(listOf(word("相差","差額") to signedMoney(currency,requireNotNull(difference))))
                }
                RecordFacts(listOf(word("本次建议扣款","今回の引落見込") to financialAmount(currency,scope.suggestedMinor)))
                if(targets.size>1)YText(word("含 ${targets.size} 项账单","請求 ${targets.size} 件分"),13)
                if(targets.size>1){
                    var expanded by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf(false)}
                    YLink(if(expanded)word("收起组成 ▴","内訳を閉じる ▴")else word("查看组成 ▾","内訳を見る ▾"),{expanded=!expanded},Modifier.testTag("finance-debit-parts"))
                    if(expanded)targets.forEach{row->
                        val amount=suggestion(row.bill.id)?.paid?.let{financialAmount(currency,it)} ?: word("金额未知","金額不明")
                        YText(billDetailName(row.plan.name,row.plan.origin)+" · "+row.bill.date+" · "+amount,13)
                    }
                }
            }
            if(mismatch){
                ReviewWarning(word("原件确定额和账本本期合计不一致。可能是账本缺记录、期初金额有误，或原件口径不同。建议先回核对页查看。","原本の確定額と帳簿の今回分合計が一致しません。未記録の取引、期首金額の誤り、または原本の基準の違いが考えられます。先に照合画面で確認してください。"))
                YButton(word("回核对页查看","照合画面で確認"),{
                    val period=requireNotNull(cycle)
                    onClose();vm.openStatementPeriod(StatementPeriodTarget(s.book.id,account.id,period.start.toString(),period.end.toString()))
                },Modifier.fillMaxWidth().testTag("debit-review-period"),primary=true)
            }
            val suggested=financialAmount(currency,scope.suggestedMinor)
            YButton(if(scope.suggestedMinor==null)word("已按此金额扣款","この金額で引落済み")else word("已按 $suggested 扣款","$suggested で引落済み"),{debitAnswered=true;update(d.copy(debitObserved=true))},
                Modifier.fillMaxWidth().testTag("finance-debit-as-shown"),primary=!mismatch,enabled=d.paid.isNotEmpty())
            YButton(word("扣了，但金额不同","別の金額で引落済み"),{debitAnswered=true;update(d.copy(paid="",debitObserved=true))},
                Modifier.fillMaxWidth().testTag("finance-debit-different"))
            YButton(word("还没扣","まだ引き落とされていない"),onClose,Modifier.fillMaxWidth().testTag("finance-debit-unpaid"))
            correction()
        };return
    }
    val outdated="encoded" in requireNotNull(LocalFinancialDraft.current).fields && d.suggestion?.basis!=basis
    var refreshedPaid by remember(basis){mutableStateOf<String?>(null)}
    val fresh=if(outdated)freshDraft()else null
    if(fresh!=null && d.untouched)LaunchedEffect(basis,encoded){
        refreshedPaid=d.paid
        update(d.reallocated(fresh))
        vm.financialLedgerReview.value=null
    }
    FinancialFlow(word("记录还款","返済を記録"),step=if(r!=null)1 else 0,
        onClose={vm.financialLedgerReview.value=null;onClose()},onBack={vm.financialLedgerReview.value=null},
        scrollState=if(r!=null)reviewScroll else formScroll,actions={
            if(r!=null)FinancialLedgerReviewActions(r,vm,onClose,enabled=canSaveActual,onStale={update(d.copy(confirmationChoice=false))})else {
                YButton(word("预览实际还款","実際の返済を確認"),{focus.clearFocus();keyboard?.hide();vm.execute {
            val suggested=d.rows.any(::suggestedRow)
            require(d.rows.none{it.billId==null && it.contractId==null}){"请选择分配目标或移除空行 / 充当先を選ぶか空の行を削除してください"}
            require(!d.confirmed || unresolvedRows.isEmpty()){"请补齐分配明细 / 充当明細を入力してください\n"+unresolvedRows.joinToString("\n")}
            require(d.confirmed || d.rows.none{it.settleBill}){"请先确认平台提供的结清明细 / 返済先の完済明細を確認してください"}
            fun allocationInput(a:AllocationDraft):RepaymentAllocationInput {
                val infer=suggestedRow(a)
                fun part(v:String)=money(account.currency,v)?.minor.takeUnless{infer}
                val interest=part(a.interest)
                val fee=part(a.fee)
                val finalFee=if(a.settleBill){
                    val bill=requireNotNull(settlementRows[a.billId])
                    Math.addExact(bill.outstanding.paidFeeMinor,Math.addExact(requireNotNull(interest),requireNotNull(fee)))
                }else null
                return RepaymentAllocationInput(a.billId,a.contractId,part(a.principal),interest,fee,money(account.currency,a.credited),a.creditEvidence.ifBlank{null},finalFee)
            }
            val input=FinancialRepaymentInput(requireNotNull(d.source){"请选择付款账户 / 支払口座を選択してください"},account.id,requireNotNull(money(sourceCurrency,d.paid)){"请填写实际扣款总额 / 実出金総額を入力してください"},d.date,money(account.currency,if(d.confirmed)receipt else d.received),money(account.currency,d.principal).takeUnless{suggested},money(account.currency,d.interest).takeUnless{suggested},money(account.currency,d.fee).takeUnless{suggested},money(s.book.currency,d.feeBase),d.confirmed,d.clearingDate,RepaymentType.valueOf(d.type),money(sourceCurrency,d.sourceFee),money(s.book.currency,d.sourceFeeBase),
                d.withSingleAllocation().rows.filterNot{d.periodOnly && (suggestedRow(it) || it.principal.isBlank() || it.interest.isBlank() || it.fee.isBlank())}.map(::allocationInput),d.linkedTransfer,eventId?:d.existing,d.note,money(sourceCurrency,d.explainedInSource),d.paymentEvidence.ifBlank{null},
                cashOnly=d.cashOnly,periodPaymentDate=scheduled.takeIf{d.periodOnly},platformConfirmationDate=if(d.confirmed)d.platformDate?:d.clearingDate else null,separateDebitCandidates=if(separateDebit)possibleDebits.map{DebitCandidate(it.id,it.revision)}else emptyList(),expectedEventRevision=d.eventRevision,requestId=request?.requestId?:old?.requestId,requestVersion=d.requestVersion?:request?.version?:old?.requestVersion)
            vm.financialReviewRefreshed.value=false;vm.financialLedgerReview.value=vm.repository.previewRepayment(s.book.id,input)
        }},Modifier.fillMaxWidth().testTag("finance-repay-preview"),primary=true,enabled=!busy&&!chooseDebit)
            }
        }) {
        if(r!=null){
            if(canSaveActual){
                val input=r.repaymentInput!!
                if(!d.periodOnly && sameCurrency && scheduled!=null && d.rows.size>1 && r.change?.repayment?.clearingSource==ClearingSource.NONE){
                    if(input.periodPaymentDate==null)YButton(word("分配到本期，不指定账单","今回は期間のみに充当"),{
                        update(d.copy(periodOnly=true));vm.financialLedgerReview.value=null
                    },Modifier.testTag("repayment-period-only"))
                    val unresolved=d.rows.filter{it.billId!=null && it.credited.isBlank() && (suggestedRow(it)||it.principal.isBlank())}
                    if(unresolved.isNotEmpty())YSelect(word("将剩余实扣分配给账单","残りの実出金を充当する請求"),null as String?,
                        listOf(null to word("选择可归属的账单","充当先の請求を選択"))+unresolved.map{a->val bill=bills.first{it.id==a.billId}
                            bill.id as String? to (finance.plans.first{it.id==bill.planId}.name+" · "+bill.date)
                        },{id->
                            if(id==null)return@YSelect
                            val retained=d.rows-unresolved.toSet()
                            val selected=unresolved.single{it.billId==id}
                            update(d.copy(rows=retained+selected.copy(principal="",interest="",fee=""),principal="",interest="",fee="",singleTarget=false,allocationsEdited=false))
                            vm.financialLedgerReview.value=null
                        })
                    else YText(word("当前没有待选账单，可在独立分配中添加目标。","選択できる請求がありません。個別充当で対象を追加できます。"),12)
                    YLink(word("分别填写分配额","個別の充当額を入力"),{multiple=true;vm.financialLedgerReview.value=null})
                }
                FinancialLedgerReviewContent(r,vm,onClose)
            }
            else FinancialRepaymentSummary(word("预计扣款","引落予定"),"finance-repay-scheduled-preview") {
                val input=requireNotNull(r.repaymentInput)
                YText(source?.name.orEmpty()+" · "+input.paid.display(),18)
                input.allocations.mapNotNull{a->bills.firstOrNull{it.id==a.billId}}.forEach{bill->
                    YText(bill.date+" · "+finance.plans.first{it.id==bill.planId}.name+" · "+word("第${bill.number}期","第${bill.number}回"),13)
                }
                YText(word("银行实际出账后，返回核对实扣金额与日期即可保存。","銀行から実際に引き落とされたら、戻って実出金額と日付を確認して保存できます。"),12)
            }
            return@FinancialFlow
        }
        fun paidLabel(value:String)=runCatching{money(sourceCurrency,value)?.display()}.getOrNull()?:value.ifBlank{"—"}
        if(fresh!=null && !d.untouched){
            val amount=paidLabel(d.paid)
            val latest=paidLabel(fresh.paid)
            ReviewWarning(word("草稿保存后账单有变化","下書き保存後に請求が変わりました")+"\n"+
                word("草稿实扣 $amount · 最新建议 $latest","下書きの引落額 $amount・最新の見込み $latest")+
                if(d.suggestion!=null&&d.paidEdited)"\n"+word("你填写的实扣会保留","入力した引落額はそのまま残します")else "",Modifier.testTag("debit-stale"))
            YButton(word("按最新账单重新分配","最新の請求で充当し直す"),{update(d.reallocated(fresh))},Modifier.testTag("debit-refresh"))
            YLink(word("保留草稿","下書きのまま"),{encoded=vm.repository.json.encodeToString(d.copy(suggestion=fresh.suggestion))},Modifier.testTag("debit-keep"))
        }
        refreshedPaid?.let{
            ReviewWarning(word("账单已变化，金额与分配已按最新账单更新","請求が変わったため、金額と充当を最新の請求で更新しました")+"：${paidLabel(it)} → ${paidLabel(d.suggestion?.paid.orEmpty())}",Modifier.testTag("debit-updated"))
        }
        if(d.debitObserved)YText(word("已选：","選択済み：")+listOf(d.date,source?.name?:"—",paidLabel(d.paid)).joinToString(" · "),14,Modifier.testTag("debit-selected"),bold=true)
        if(refreshed)FinanceRefreshed()
        if(chooseDebit){
            FinancialRepaymentSummary(word("核对已记银行出账","計上済みの出金を確認"),"finance-repay-existing-options"){
                possibleDebits.forEach{e->
                    YButton(word("复用这笔出账","この出金を使用")+" · "+e.merchant.ifBlank{e.date}+" · "+s.accountMoney(e).display(),{
                        if(s.repayments.any{it.eventId==e.id})onOriginal(e.id)
                        else update(d.copy(existing=e.id,eventRevision=e.revision,debitObserved=true))
                    },Modifier.fillMaxWidth().testTag("finance-repay-use-"+e.id),enabled=s.repayments.none{it.eventId==e.id&&it.debtAccountId!=account.id})
                }
                YLink(word("已核实是另一笔实扣","別の引落であることを確認"),{separateDebit=true})
            }
        }
        if(eventId==null&&statementSeed==null){
            priorPayments.forEach{e->YButton(word("查看原付款","元の支払を見る")+" · "+e.date+" · "+s.accountMoney(e).display(),{onOriginal(e.id)},Modifier.fillMaxWidth())}
            if(overdue)correction()
        }
        if(d.singleTarget==true) {
            val target=d.rows.singleOrNull()
            YSelect(word("还款目标","返済の対象"),target?.billId?.let{"bill:$it"}?:target?.contractId?.let{"contract:$it"},
                listOf(null to (account.name+" · "+word("不指定账单","請求を指定しない")))+
                    candidates.map{"bill:${it.bill.id}" as String? to label(it)}+
                    contracts.map{"contract:${it.id}" as String? to it.name},::selectTarget,Modifier.testTag("finance-repay-target"))
        }else YText(account.name+" · "+word("分到 ${d.rows.size} 项账单","${d.rows.size} 件の請求に充当"),14)
        YSelect(word("实际付款账户","実際の支払口座"),d.source,listOf(null to word("请选择","選択してください"))+funds.map{it.id as String? to (it.name+" · "+it.currency)},{
            val newCurrency=s.accounts.find{a->a.id==it}?.currency
            val changedCurrency=newCurrency!=sourceCurrency
            update(d.copy(source=it,paid=when{d.source==null && d.paid.isBlank() && newCurrency==account.currency->amount(account.currency,scope.suggestedMinor);changedCurrency->"";else->d.paid},sourceFee=if(changedCurrency)"" else d.sourceFee,
                sourceFeeBase=if(changedCurrency)"" else d.sourceFeeBase,existing=eventId,eventRevision=d.eventRevision.takeIf{eventId!=null},
                linkedTransfer=null,debitObserved=false,
                paymentEvidence=if(changedCurrency)"" else d.paymentEvidence,explainedInSource=if(changedCurrency)"" else d.explainedInSource,
                paidManual=if(changedCurrency)false else d.paidManual),follow=d.allocationsEdited && newCurrency==account.currency)
            if(s.accounts.firstOrNull{a->a.id==it}?.currency!=account.currency)details=true
        },columns=2)
        YField(word("实际扣款总额","実出金総額")+" · "+sourceCurrency,d.paid,{
            if(it!=d.paid)update(d.copy(paid=it,paidManual=true))
            if(paidSuggestion?.differsFromPaid(it,Currency.valueOf(sourceCurrency))==true)details=true
        },numeric=true)
        if(!outdated&&refreshedPaid==null&&old==null&&currentSuggestion?.paid!=null)YText(word("本期已知待付建议：","当期の既知の未払推奨額：")+Money(Currency.valueOf(account.currency),currentSuggestion.paid).display()+word("。已扣除分配到本期但尚未计入清偿的付款，请核对实际付款。","。この回に割り当てた返済未反映の支払額を差し引いています。実支払額をご確認ください。"),11)
        Column(Modifier.testTag("finance-repay-payment-date")) { YDateFields(listOf(YDateField("date",word("实际付款日期","実際の支払日"),d.date)),dateOwner,{dateOwner=it},{_,v->update(d.copy(date=v,dateManual=true,clearingDate=if(d.suggestedReceipt || d.clearingDate==d.date)v else d.clearingDate))},group="payment") }
        if(old==null && (request!=null || d.rows.isNotEmpty()) && scheduled!=null)
            YText(word("账单约定扣款日 $scheduled。请以银行实际日期为准。","請求の引落予定日は $scheduled です。銀行の実出金日を確認してください。"),12)
        if(!early && account.type=="CREDIT" && old==null && d.rows.isNotEmpty())
            YLink(word("提前还款","繰上返済"),{
                update(d.copy(type="EARLY").let{if(statementSeed==null)it.earlyDate(initialDate) else it})
                multiple=true;other=true
            },Modifier.testTag("repay-early"))
        FinancialRepaymentSummary(word("组成摘要","内訳の概要"),"finance-repay-allocation-summary"){
            val unknown=word("未知","不明")
            fun display(value:String)=runCatching{money(account.currency,value)?.display()}.getOrNull()?:unknown
            YText(repaymentComposition(display(d.principal),display(d.interest),display(d.fee)),13)
            if(receipt.isNotBlank()){
                val receiptLabel=when{
                    d.manualReceipt->word("平台实收","返済先の受取額")
                    d.confirmed->word("平台实收 · 自动合计","返済先の受取額・自動計算")
                    else->word("预计实收 · 自动合计","受取見込額・自動計算")
                }
                YText(receiptLabel+"  "+display(receipt),15,bold=true)
            }
            if(d.rows.isNotEmpty()&&!d.periodOnly) {
                val total=sumAmounts(currency,listOf(d.principal,d.interest,d.fee))
                val assigned=sumAmounts(currency,d.rows.flatMap{listOf(it.principal,it.interest,it.fee)})
                fun minor(value:String)=runCatching{money(account.currency,value)?.minor}.getOrNull()
                fun difference(left:String,right:String):String? {
                    val diff=(minor(left)?:return null)-(minor(right)?:return null)
                    return if(diff==0L)null else Money(currency,diff).display()
                }
                difference(total,assigned)?.let{YText(word("组成减去分配合计","内訳と充当合計の差額")+"  "+it,12,color=LocalYohaku.current.warm)}
                difference(receipt,total)?.let{YText(word("实收减去组成合计","受取額と内訳合計の差額")+"  "+it,12,color=LocalYohaku.current.warm)}
                if(sameCurrency)difference(d.paid,sumAmounts(currency,listOf(receipt,d.sourceFee.ifBlank{"0"})))?.let{
                    YText(word("实扣扣除实收及付款端费用后相差","実出金額と受取額・出金側手数料の差額")+"  "+it,12,color=LocalYohaku.current.warm)
                }
                if(unresolvedRows.isNotEmpty())YText(word("以下项目待补","未入力の項目")+"\n"+unresolvedRows.joinToString("\n"),12,color=LocalYohaku.current.warm)
                if(d.manualReceipt || d.enteredComponents.isNotEmpty())YLink(word("恢复按分配自动合计","充当額の自動集計に戻す"),{
                    update(d.allocate(d.rows,currency,reset=true).copy(singleTarget=d.singleTarget),follow=true)
                },Modifier.testTag("repay-reset-totals"))
                if(d.paidEdited && sameCurrency && !d.debitObserved && d.existing==null && statementSeed==null)
                    YLink(word("按实收和付款端费用更新实扣","受取額と出金側手数料から実出金額を更新"),{update(d.copy(paidManual=false),follow=true)})
            }
            if(needsConfirmation)YText(word("扣款信息已变更，请重新确认平台明细。","引落情報が変わりました。返済先の明細を再確認してください。"),12,color=LocalYohaku.current.warm)
            if(early)YText(repaymentTypeLabel(RepaymentType.valueOf(d.type))+" · "+
                if(d.confirmed)word("已核对平台明细","返済先の明細を確認済み") else word("请按平台金额核对各期息费","各回の利息・手数料を明細と照合してください"),12)
            if(settlementRows.isNotEmpty()) {
                YButton(word("选择免息费结清的期次","利息・手数料なしで完済する回を選択"),{waiving=true;details=true},Modifier.fillMaxWidth().testTag("repay-waive"))
                val count=d.rows.count{it.settleBill}
                if(count>0)YText(word("按实付息费结清 $count 期","実際の利息・手数料で $count 回分を完済")+
                    if(d.confirmed)"" else word("，请确认平台明细。","。返済先の明細を確認してください。"),12,color=LocalYohaku.current.accent)
            }
        }
        if(d.periodOnly)YLink(word("已分配到本期 · 修改归属","期間に充当済み・帰属を変更"),{update(d.copy(periodOnly=false));multiple=true})
        YActionRow {
            YButton(word("清偿组成（按账单推导）","返済内訳（請求から算出）")+if(details)" −"else" +",{details=!details},Modifier.testTag("finance-repay-details"))
            YButton(word("关联已有付款或转账","既存の支払・振替に関連付け")+if(links)" −"else" +",{links=!links},Modifier.testTag("finance-repay-link-existing"))
            YButton(word("分配到多个目标","複数の対象へ充当")+if(multiple)" −"else" +",{multiple=!multiple},Modifier.testTag("finance-repay-multiple-targets"))
            YButton(word("还款类型与备注","返済種別・メモ")+if(other)" −"else" +",{other=!other},Modifier.testTag("finance-repay-other"))
        }
        if(details) {
            YToggle(word("这是平台给出的明细","返済先が提示した明細です"),d.confirmed,{
                update(d.copy(confirmationChoice=it,cashOnly=false,platformDate=if(it)d.platformDate?:initialDate else null))
            },Modifier.testTag("finance-repay-cleared"))
            YToggle(word("只记录付款","支払のみ記録"),d.cashOnly,{update(d.copy(cashOnly=it,confirmationChoice=if(it)false else d.confirmationChoice))})
            if(d.singleTarget==true && d.rows.size==1){
                val a=d.rows.single()
                if(a.billId in settlementRows)SettlementToggle(a){update(d.copy(rows=listOf(it)))}
                CreditEvidenceFields(a,account.currency,contractOrder(a.billId),currentSuggestion.takeIf{bills.find{b->b.id==a.billId}?.confirmed==true}){v->update(d.copy(rows=listOf(v),principal=v.principal,interest=v.interest,fee=v.fee))}
                if(a.credited.isNotBlank())YButton(word("只确认归属，清偿组成待补","帰属のみ確認・返済内訳は保留"),{
                    update(d.copy(rows=listOf(a.copy(principal="",interest="",fee="")),principal="",interest="",fee="",
                        received="",suggestedReceipt=false,receiptEntered=false,interestDerived=false,confirmationChoice=false,enteredComponents=emptySet()))
                },Modifier.fillMaxWidth())
            }
            if(currentSuggestion?.split==false)YText(word("账单利息/费用未知，请按实际组成填写。","請求の利息・手数料が不明です。実際の内訳を入力してください。"),11,color=LocalYohaku.current.warm)
            YText(word("未知留空，已知为零填 0。实扣与组成不同的部分留在这笔付款上待查；取得凭据后可编辑原付款补齐。","不明は空欄、判明したゼロは0を入力。実出金と内訳の差額はこの支払に残ります。根拠が揃ったら元の支払を編集できます。"),11)
            YField(word("平台实际收到","返済先の実受取額")+" · "+account.currency,receipt,{if(it!=receipt)update(d.copy(received=it,suggestedReceipt=false,receiptEntered=true,explainedInSource=""),follow=true)},numeric=true,
                placeholder=if(!d.confirmed && !d.cashOnly)word("本金＋利息＋费用（自动）","元金＋利息＋手数料（自動）") else null)
            YField(word("清偿本金","返済元金")+" · "+account.currency,d.principal,{update(d.copy(principal=it,enteredComponents=d.enteredComponents+"principal"),follow=d.rows.isNotEmpty())},numeric=true)
            YField(word("实付利息","実支払利息")+" · "+account.currency,d.interest,{update(d.copy(interest=it,interestManual=true,interestDerived=false,enteredComponents=d.enteredComponents+"interest"),follow=d.rows.isNotEmpty())},numeric=true)
            YField(word("平台费用","返済先手数料")+" · "+account.currency,d.fee,{update(d.copy(fee=it,enteredComponents=d.enteredComponents+"fee"),follow=d.rows.isNotEmpty())},numeric=true)
            if(account.currency!=s.book.currency)YField(word("利息及平台费用统计合计","利息・返済先手数料の集計合計")+" · "+s.book.currency,d.feeBase,{update(d.copy(feeBase=it))},numeric=true)
            YField(word("总扣款内含付款端费用","実出金総額に含む出金側手数料")+" · "+sourceCurrency,d.sourceFee,{update(d.copy(sourceFee=it),follow=d.rows.isNotEmpty()&&!d.periodOnly)},numeric=true,placeholder=if(sameCurrency)"0" else null)
            if(!sameCurrency)YField(word("实收或已知组成折合付款币种","受取額・既知内訳の支払通貨換算額")+" · "+sourceCurrency,d.explainedInSource,{update(d.copy(explainedInSource=it))},numeric=true)
            YField(word("付款核对凭据","支払照合の根拠"),d.paymentEvidence,{update(d.copy(paymentEvidence=it))})
            if(sourceCurrency!=s.book.currency)YField(word("付款端费用统计金额","出金側手数料の集計額")+" · "+s.book.currency,d.sourceFeeBase,{update(d.copy(sourceFeeBase=it))},numeric=true)
            Column(Modifier.testTag("finance-repay-clearing-date")) { YDateFields(listOf(YDateField("clearingDate",word("清偿生效日","返済の適用日"),d.clearingDate)),dateOwner,{dateOwner=it},{_,v->update(d.copy(clearingDate=v))},group="clearing") }
        }
        if(details && d.confirmed)YDateFields(listOf(YDateField("platform",word("平台确认日","返済先の確認日"),d.platformDate?:d.clearingDate)),dateOwner,{dateOwner=it},{_,v->update(d.copy(platformDate=v))},group="platform")
        if(links) {
            if(eventId==null) {
                val candidates=s.visibleEvents.mapNotNull{e->
                    if(e.kind !in listOf(EntryKind.EXPENSE.name,EntryKind.REPAYMENT.name) || s.repayments.any{it.eventId==e.id} || funds.none{it.id==e.accountId})return@mapNotNull null
                    val debit=s.storedPostingsByEvent[e.id].orEmpty().singleOrNull{it.accountId==e.accountId && it.confirmed && it.deltaMinor== -s.accountMoney(e).minor}
                    debit?.let{e to it}
                }
                YSelect(word("付款来源","支払の記録"),d.existing,listOf(null to word("记录新的实际付款","新しい支払を記録"))+
                    candidates.map{(e,p)->e.id as String? to (p.date+" · "+e.merchant+" · "+s.accountMoney(e).display())},{id->
                    val payment=candidates.firstOrNull{it.first.id==id}
                    val event=payment?.first
                    val debit=payment?.second
                    update(d.copy(existing=id,eventRevision=event?.revision,source=event?.accountId?:d.source,paid=debit?.let{amount(it.currency,-it.deltaMinor)}?:d.paid,
                        date=debit?.date?:d.date,clearingDate=debit?.date?:d.clearingDate,debitObserved=debit!=null,explainedInSource="",
                        sourceFee=if(event?.accountId==d.source)d.sourceFee else "",sourceFeeBase=if(event?.accountId==d.source)d.sourceFeeBase else ""))
                    details=true
                })
            }else YText(word("编辑原付款，保留记录编号；不会重复扣款。","元の支払を編集し、記録IDを保持。重複出金はしません。"),11)
            if(d.existing!=null)YText(word("保留已有付款编号与原扣款，请核对账户、日期和金额。","既存支払のID・出金を保持。口座・日付・金額をご確認ください。"),11)
            val transfers=s.transfers.filter{it.toAccountId==d.source&&s.visibleEvents.any{e->e.id==it.eventId}}
            YSelect(word("关联先前换汇 / 转账","先行する両替・振替に関連付け"),d.linkedTransfer,listOf(null to word("不关联 / 直接付款","関連なし・直接支払"))+transfers.map{it.eventId as String? to (s.events.first{e->e.id==it.eventId}.date+" · "+it.eventId.take(8))},{update(d.copy(linkedTransfer=it))})
        }
        if(multiple) {
            if(candidates.isNotEmpty())YButton(word("按扣款日或计划选择账单","引落日・プラン別に請求を選ぶ"),{choosing=true},Modifier.fillMaxWidth().testTag("repay-pick-bills"))
            YText(word("单目标沿用上面的组成；启用独立分配后可分别填写各目标。未分配本金不会自动结清账单。","単一対象は上の内訳を使用。個別充当を有効にすると対象別に入力できます。未充当元金で請求を自動精算しません。"),11)
            if(d.singleTarget==true)YButton(word("启用独立分配","個別充当を有効にする"),{update(d.copy(singleTarget=false))},Modifier.testTag("finance-repay-independent"),haptic=Haptic.ToggleOn)
            else d.rows.forEachIndexed{i,a->FinancialRepaymentSummary(word("分配目标 ${i+1}","充当先 ${i+1}"),"finance-repay-allocation-$i") {
                if(d.rows.size>4 && a.billId!=null){
                    var expanded by remember(a.billId){mutableStateOf(false)}
                    val target=candidates.find{it.bill.id==a.billId}
                    YLink((target?.let(::label)?:a.billId)+if(expanded)" −" else " +",{expanded=!expanded})
                    if(!expanded){
                        val total=sumAmounts(currency,listOf(a.principal,a.interest,a.fee))
                        YText((if(a.settleBill)word("提前结清","繰上完済") else word("本次分配","今回の充当額"))+" · "+
                            (money(account.currency,total)?.display()?:word("待补齐","要入力")),13)
                        return@FinancialRepaymentSummary
                    }
                }
                YSelect(word("目标账单","対象の請求"),a.billId,listOf(null to word("不指定账单","請求を指定しない"))+candidates.filter{it.bill.id==a.billId || it.bill.id !in selectedIds}.map{it.bill.id as String? to label(it)},{id->row(i,allocation(id))})
                if(a.billId in settlementRows)SettlementToggle(a){row(i,it)}
                if(contracts.isNotEmpty())YSelect(word("目标合同","対象の契約"),a.contractId,listOf(null to word("按账单关联 / 不指定","請求の関連先・指定なし"))+contracts.map{it.id as String? to it.name},{row(i,a.copy(contractId=it,credited="",creditEvidence=""))})
                CreditEvidenceFields(a,account.currency,contractOrder(a.billId),suggestion(a.billId).takeIf{bills.find{b->b.id==a.billId}?.confirmed==true}){row(i,it)}
                YField(word("分配本金","充当元金"),a.principal,{row(i,a.copy(principal=it))},numeric=true)
                YField(word("分配利息","充当利息"),a.interest,{row(i,a.copy(interest=it))},numeric=true)
                YField(word("分配费用","充当手数料"),a.fee,{row(i,a.copy(fee=it))},numeric=true)
                YButton(word("移除此分配","この充当を削除"),{allocate(d.rows.filterIndexed{n,_->n!=i})},enabled=!busy)
            }}
            YActionRow {
                YButton(word("＋ 添加清偿目标","＋ 充当先を追加"),{allocate(d.rows+AllocationDraft())},Modifier.testTag("finance-repay-add-allocation"),enabled=!busy)
            }
        }
        if(other) {
            YSelect(word("还款类型","返済種別"),d.type,RepaymentType.entries.map{it.name to repaymentTypeLabel(it)},{update(d.copy(type=it).let{next->
                if(it in listOf("EARLY","SETTLEMENT")) { if(statementSeed==null)next.earlyDate(initialDate) else next }
                else next.copy(rows=next.rows.map{a->a.copy(settleBill=false)})
            })})
            YField(word("备注","メモ"),d.note,{update(d.copy(note=it))})
        }

        FinancialDraftNotice()
        statementSeed?.let{StatementFundingSource(s,it)}
    }
}

@Composable private fun CreditEvidenceFields(a:AllocationDraft,currency:String,order:AllocationOrder?,suggestion:RepaymentSuggestion?,onChange:(AllocationDraft)->Unit){
    YField(word("本目标已知可抵额","この対象に充当できる確認額")+" · "+currency,a.credited,{onChange(a.copy(credited=it))},numeric=true)
    YField(word("目标归属依据（凭据或来源行）","帰属の根拠（証憑・明細行）"),a.creditEvidence,{onChange(a.copy(creditEvidence=it))})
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
    if(split!=null)YButton(word("补入已核账单组成","確認済み請求の内訳を反映"),{
        fun value(n:Long?)=n?.let{Money(unit,it).decimal.toPlainString()}.orEmpty()
        onChange(a.copy(principal=value(split.principal),interest=value(split.interest),fee=value(split.fee)))
    },Modifier.fillMaxWidth())
}


@Composable private fun SettlementToggle(row:AllocationDraft,change:(AllocationDraft)->Unit){
    YToggle(word("按本次实付息费结清本期","今回の利息・手数料でこの回を完済"),row.settleBill,
        {change(row.copy(settleBill=it))},Modifier.testTag("repay-settle-"+row.billId))
}

@Composable private fun RepaymentBillPicker(
    candidates:List<FinancialStatementRow>,initial:Set<String>,label:(FinancialStatementRow)->String,
    close:()->Unit,waive:Boolean=false,apply:(Set<String>)->Unit
){
    var selected by remember{mutableStateOf(initial)}
    var byPlan by remember{mutableStateOf(false)}
    val title=if(waive)word("免息费结清","利息・手数料の免除") else word("选择还款账单","返済する請求を選択")
    FinancialFlow(title,0,close,close,actions={
        YButton((if(waive)word("将所选期次息费设为 0","選んだ回の利息・手数料を 0 にする") else word("使用所选账单","選んだ請求を反映"))+" · ${selected.size}",
            {apply(selected)},Modifier.fillMaxWidth().testTag("repay-picker-apply"),primary=true,enabled=!waive||selected.isNotEmpty())
    }){
        if(waive)YText(word("仅选择平台已免除剩余息费、且本次付清剩余本金的期次。此前已付息费保留。","残りの利息・手数料が免除され、残元金を全額支払う回を選択してください。過去の支払分は残ります。"),13)
        YToggle(word("按计划分组","プラン別に表示"),byPlan,{byPlan=it},Modifier.testTag("repay-picker-by-plan"))
        candidates.groupBy{if(byPlan)it.plan.id else it.bill.date}.forEach{(key,group)->
            val ids=group.map{it.bill.id}
            val heading=if(byPlan)group.first().plan.name else key
            FinancialRepaymentSummary(heading,"repay-picker-group-$key"){
                if(group.size>1)YToggle(word("全选本组 · ${ids.size} 期","グループを全選択・${ids.size} 回分"),selected.containsAll(ids),
                    {selected=if(it)selected+ids else selected-ids.toSet()},Modifier.testTag("repay-picker-all-$key"))
                group.forEach{row->
                    val id=row.bill.id
                    YToggle(label(row),id in selected,{selected=if(it)selected+id else selected-id},Modifier.testTag("repay-picker-$id"),labelSize=13)
                }
            }
        }
    }
}
