package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.serialization.encodeToString
import java.lang.Math.addExact
import java.lang.Math.subtractExact
import java.time.LocalDate

data class FinancialCreditLimitChange(val account:AccountEntity,val before:AccountCreditLimit,val after:AccountCreditLimit)

data class FinancialExpenseChange(val month:String,val beforeMinor:Long,val afterMinor:Long)
class FinancialLedgerReview internal constructor(
    internal val before:FinancialReviewState,val change:PreparedLedgerChange?,val contract:DebtContractEntity?,
    val borrowingInput:FinancialBorrowingInput?,val repaymentInput:FinancialRepaymentInput?,
    val balances:List<AccountBalanceChange>,val expenses:List<FinancialExpenseChange>,val after:BookSnapshot,val planImpacts:List<FinancialPlanImpact>,val limitImpacts:List<FinancialCreditLimitChange>,val unallocatedPrincipalMinor:Long, val firstPool:FinancialPredictionReview?=null,val clearingNote:String?=null,
    val affectedDeclarations:List<StatementNoActivityEntity> = emptyList(), val priorPayments:List<PreparedLedgerChange> = emptyList()
)

private fun BookSnapshot.projectFinance(change:PreparedLedgerChange):BookSnapshot {
    val e=change.event
    val nextEvents=events.filter{it.id!=e.id}+e
    val live=nextEvents.filter{it.deletedAt==null}.map{it.id}.toSet()
    val all=storedPostings.filter{it.eventId!=e.id}+change.postings
    return copy(events=nextEvents,storedPostings=all,postings=all.filter{it.confirmed&&it.eventId in live},
        settlements=settlements.filter{it.eventId!=e.id}+change.settlement,
        expenseComponents=expenseComponents.filter{it.eventId!=e.id}+change.components,
        contracts=if(change.contract==null)contracts else contracts.filter{it.id!=change.contract.id}+change.contract,
        repayments=if(change.repayment==null)repayments else repayments.filter{it.eventId!=e.id}+change.repayment,
        repaymentAllocations=if(change.repayment==null)repaymentAllocations else repaymentAllocations.filter{it.eventId!=e.id}+change.repaymentAllocations)
}
private suspend fun LedgerRepository.financialReview(state:FinancialReviewState,change:PreparedLedgerChange?,contract:DebtContractEntity?,borrow:FinancialBorrowingInput?,repay:FinancialRepaymentInput?,poolRequest:FinancialPredictionInput?=null,clearingNote:String?=null,priorPayments:List<PreparedLedgerChange> = emptyList()):FinancialLedgerReview {
    val before=state.ledger;val next=if(change!=null)(priorPayments+change).fold(before){s,c->s.projectFinance(c)}else {val value=requireNotNull(contract);before.copy(contracts=before.contracts.filter{it.id!=value.id}+value)}
    val balances=before.accounts.mapNotNull{a->val old=before.balance(a);val after=next.balance(a);if(old==after)null else AccountBalanceChange(a,old,after)}
    val changedIds=priorPayments.mapTo(mutableSetOf()){it.event.id}
    change?.let{changedIds+=it.event.id}
    val months=((before.expenseComponents+next.expenseComponents).filter{it.eventId in changedIds}.map{it.date.take(7)}+
        listOfNotNull(change?.before?.takeIf{it.kind==EntryKind.EXPENSE.name}?.date?.take(7))).distinct()
    val expenses=months.map{FinancialExpenseChange(it,before.monthExpense(it),next.monthExpense(it))}
    val nextFinance=state.finance.copy(contracts=next.contracts,repayments=next.repayments,repaymentAllocations=next.repaymentAllocations)
    val asOf=LocalDate.now(clock).toString()
    val limits=before.accounts.filter{a->state.limits.configs.any{it.accountId==a.id}}.mapNotNull{a->
        val old=accountCreditLimit(before,state.finance,state.limits,a.id,asOf)
        val updated=accountCreditLimit(next,nextFinance,state.limits,a.id,asOf)
        if(old==updated)null else FinancialCreditLimitChange(a,old,updated)
    }
    val impacts=financialPlanImpacts(state,next,change,contract,changedIds)
    // Other payments keep their own state; the preview only answers for the one being recorded.
    val forecast=nextFinance.copy(plans=nextFinance.plans.map{p->impacts.firstOrNull{it.original.id==p.id&&it.updatesPrediction}?.forecast?.plan?:p})
    val unallocated=change?.repayment?.let{next.unallocatedPrincipalByPayment(forecast,it.debtAccountId)[it.eventId]}?:0
    val firstPool=poolRequest?.let {
        require(borrow?.mode==FinanceMode.CREDIT_LINE && !borrow.opening && borrow.accountId==it.accountId && it.mode==borrow.mode && it.planId==null)
        prepareFinancialPool(state.copy(ledger=next,finance=nextFinance),it)
    }
    fun review(invalidated:List<StatementNoActivityEntity>)=FinancialLedgerReview(state,change,contract,borrow,repay,balances,
        expenses,next,impacts,limits,unallocated,firstPool,clearingNote,invalidated,priorPayments)
    val prepared=review(emptyList())
    if(repay==null)return prepared
    val invalidated=previewDeclarationWrite(before,state.finance){writeFinancialLedger(prepared)}
    return if(invalidated.isEmpty())prepared else review(invalidated)
}
private fun requireMoney(money:Money,currency:String,positive:Boolean=false) {
    require(money.currency.name==currency&&if(positive)money.minor>0 else money.minor>=0){"请核对币种与金额 / 通貨と金額を確認してください"}
}
private fun feeBase(book:BookEntity,fee:Money,base:Money?):Money {
    val result=if(fee.currency.name==book.currency)fee else if(fee.minor==0L)Money(Currency.valueOf(book.currency),0)else requireNotNull(base){"请填写费用的本位币统计金额 / 手数料の基準通貨集計額を入力してください"}
    requireMoney(result,book.currency)
    return result
}

suspend fun LedgerRepository.previewBorrowing(bookId:String,input:FinancialBorrowingInput,poolRequest:FinancialPredictionInput?=null):FinancialLedgerReview=db.withTransaction {
    val state=financialReviewState(bookId);val s=state.ledger
    val debt=requireNotNull(s.accounts.firstOrNull{it.id==input.accountId&&it.type==AccountType.LOAN.name&&it.active}){"请选择本账本的贷款账户 / この帳簿のローン口座を選択してください"}
    require(input.mode in listOf(FinanceMode.FIXED_LOAN,FinanceMode.CREDIT_LINE)&&input.name.isNotBlank())
    requireMoney(input.principal,debt.currency,true);LocalDate.parse(input.date)
    val old=input.contractId?.let{requireNotNull(s.contracts.firstOrNull{c->c.id==it&&c.accountId==debt.id})}
    require(old==null||old.fundingEventId==input.eventId&&((old.fundingEventId==null)==input.opening)){"合同来源不可改换 / 契約の対象は変更できません"}
    if(input.eventId!=null && old==null)require(state.finance.plans.none{
        it.active && it.sourceEventId==input.eventId && it.mode!=input.mode.name
    }){"已有计划的借款方式须与原计划一致 / 借入方式は既存の予定と一致させてください"}
    if(old!=null) {
        if(old.mode!=input.mode.name)require(state.finance.plans.none{it.active && it.origin=="POOL" && it.accountId==debt.id && it.mode==old.mode}){
            "这笔借款已归入共同月还，请先核对计划归属 / この借入は共通月払いの対象です。予定の帰属を先に確認してください"
        }
        val linked=state.finance.contractPlans.filter{it.contractId==old.id}.map{it.planId}.toSet()
        require(state.finance.plans.filter{it.active&&state.finance.arrangements.none{a->a.originalPlanId==it.id||a.targetPlanId==it.id}&&(it.id in linked||old.fundingEventId!=null&&it.sourceEventId==old.fundingEventId)}.all{it.mode==input.mode.name}){"已有计划的借款方式不能直接改换，请记录已办理变更 / 既存プランの借入方式は直接変更できません。手続き済みの変更を記録してください"}
    }
    /** Also covers a contract added to a borrowing whose plan has already been repaid. */
    fun requireRepaid(contract:DebtContractEntity)=require(s.contractUnallocated(state.finance.copy(contracts=state.finance.contracts.filter{it.id!=contract.id}+contract),contract)>=0){
        "合同本金小于已还本金，请先核对还款记录 / 契約元金が充当済み返済元金を下回っています。返済記録を先に確認してください"}
    if(input.opening) {
        require(input.date<=debt.openingDate){"期初合同日期不能晚于账户期初 / 期首契約日は口座の期首日以前にしてください"}
        require(input.eventId==null&&input.received==null&&input.withheldFee==null&&input.separateFee==null){"期初合同只补已有本金，不重新记录到账或费用 / 期首契約は既存元金のみ補完し、入金・手数料を再記録しません"}
        val used=s.contracts.filter{it.accountId==debt.id&&it.fundingEventId==null&&it.id!=old?.id}.fold(0L){sum,c->addExact(sum,c.principalMinor)}
        require(input.principal.minor<=subtractExact(debt.openingMinor,used)){"本金超过尚未分配的期初欠款 / 元金が未割当ての期首残高を超えています"}
        val contract=DebtContractEntity(bookId,old?.id?:id(),debt.id,input.name.trim(),input.mode.name,debt.currency,input.principal.minor,input.date,null,null,null,null,null,null,null,null,old?.createdAt?:clock.millis(),(old?.revision?:0)+1)
        requireRepaid(contract)
        return@withTransaction financialReview(state,null,contract,input,null)
    }
    val funds=requireNotNull(s.accounts.firstOrNull{it.id==input.fundingAccountId&&it.active&&!AccountType.valueOf(it.type).debt}){"请选择实际到账资金账户 / 実際の入金先資金口座を選択してください"}
    val received=requireNotNull(input.received){"请填写实际到账金额 / 実入金額を入力してください"};requireMoney(received,funds.currency)
    input.withheldFee?.let{requireMoney(it,debt.currency)
        if(funds.currency==debt.currency)require(addExact(received.minor,it.minor)==input.principal.minor){"到账与预扣费用合计不等于合同本金 / 入金額と天引手数料の合計が契約元金と一致しません"}}
    val previous=input.eventId?.let{requireNotNull(s.visibleEvents.firstOrNull{e->e.id==it&&e.kind==EntryKind.BORROWING.name&&e.accountId==debt.id})}
    if(previous!=null&&old==null)require(s.storedPostings.any{it.eventId==previous.id&&it.accountId==debt.id&&it.confirmed&&it.deltaMinor==input.principal.minor&&it.date==input.date}&&s.storedPostings.any{it.eventId==previous.id&&it.accountId==funds.id&&it.confirmed&&it.deltaMinor==received.minor&&it.date==input.date}){"已有借入须与实际账户、日期和金额一致 / 既存の借入は実口座・日付・金額を一致させてください"}
    val previousReceipt=previous?.let{e->s.storedPostings.firstOrNull{it.eventId==e.id&&it.id==e.id+":received"}}
    val receivedDate=input.receivedDate?:previousReceipt?.date?.takeIf{it!=previous?.date}?:input.date
    LocalDate.parse(receivedDate)
    val event=EventEntity(bookId,previous?.id?:id(),EntryKind.BORROWING.name,debt.id,null,input.principal.minor,debt.currency,0,input.date,input.name.trim(),input.note,revision=(previous?.revision?:0)+1,createdAt=previous?.createdAt?:clock.millis())
    val postings=mutableListOf(PostingEntity(bookId,event.id+":principal",event.id,debt.id,input.principal.minor,debt.currency,input.date),PostingEntity(bookId,event.id+":received",event.id,funds.id,received.minor,funds.currency,receivedDate))
    val components=mutableListOf<ExpenseComponentEntity>()
    val withheldBase=input.withheldFee?.let{feeBase(s.book,it,input.withheldFeeBase)}
    if(input.withheldFee!=null&&input.withheldFee.minor>0)components+=ExpenseComponentEntity(bookId,event.id+":withheld",event.id,debt.id,input.withheldFee.minor,debt.currency,withheldBase!!.minor,input.date,true,"WITHHELD",input.withheldFee.minor,debt.currency)
    var separateBase:Money?=null
    input.separateFee?.let{fee->
        val payer=requireNotNull(s.accounts.firstOrNull{it.id==(input.separateFeeAccountId?:funds.id)&&it.active&&!AccountType.valueOf(it.type).debt}){"请选择另付费用账户 / 別払い手数料の口座を選択してください"}
        requireMoney(fee,payer.currency);separateBase=feeBase(s.book,fee,input.separateFeeBase)
        if(fee.minor>0) {
            postings+=PostingEntity(bookId,event.id+":separate",event.id,payer.id,-fee.minor,payer.currency,input.date)
            components+=ExpenseComponentEntity(bookId,event.id+":separate",event.id,payer.id,fee.minor,payer.currency,separateBase!!.minor,input.date,true,"SEPARATE",fee.minor,payer.currency)
        }
    }
    val contract=DebtContractEntity(bookId,old?.id?:id(),debt.id,input.name.trim(),input.mode.name,debt.currency,input.principal.minor,input.date,event.id,funds.id,received.minor,input.withheldFee?.minor,withheldBase?.minor,input.separateFee?.minor,input.separateFee?.let{input.separateFeeAccountId?:funds.id},separateBase?.minor,old?.createdAt?:clock.millis(),(old?.revision?:0)+1)
    requireRepaid(contract)
    val settlement=SettlementEntity(bookId,event.id,input.principal.minor,debt.currency,true,input.date,"manual",input.date,input.principal.minor,0,expectedAccountCurrency=debt.currency)
    val change=PreparedLedgerChange(previous,event,settlement,postings,components=components,contract=contract)
    financialReview(state,change,contract,input,null,poolRequest)
}

suspend fun LedgerRepository.previewRepayment(bookId:String,input:FinancialRepaymentInput):FinancialLedgerReview=db.withTransaction {
    prepareRepayment(financialReviewState(bookId),input)
}

internal suspend fun LedgerRepository.prepareRepayment(state:FinancialReviewState,requested:FinancialRepaymentInput):FinancialLedgerReview {
    val s=state.ledger
    val unit=Currency.valueOf(requireNotNull(s.accounts.find{it.id==requested.debtAccountId}){"请选择本账本债务账户 / この帳簿の債務口座を選択してください"}.currency)
    require(requested.platformConfirmed || requested.allocations.none{it.finalBillFeeMinor!=null}){
        "提前结清需确认平台明细 / 繰上完済には返済先の明細の確認が必要です"
    }
    if(requested.platformConfirmed)require(!requested.cashOnly && listOf(requested.received,requested.principal,requested.interest,requested.fee,requested.clearingDate).all{it!=null} && requested.allocations.all{it.principalMinor!=null&&it.interestMinor!=null&&it.feeMinor!=null}){
        "请填写平台实收、本金、利息、费用和还款确认日 / 受取額・元金・利息・手数料・返済日を入力してください"
    }
    val today=LocalDate.now(clock)
    val period=state.periodClearingPlan(requested,unit,today)
    val prior=period?.prior.orEmpty().map{input->singleRepaymentChange(state,input,unit).first}
    val targets=state.contractDebitTargets(period?.current?:requested)
    val (change,input,missing)=singleRepaymentChange(state,targets,unit,requested)
    return financialReview(state,change,null,null,input,clearingNote=period?.note?:missing,priorPayments=prior)
}

private fun LedgerRepository.singleRepaymentChange(state:FinancialReviewState,targets:FinancialRepaymentInput,unit:Currency,
    requested:FinancialRepaymentInput=targets):Triple<PreparedLedgerChange,FinancialRepaymentInput,String?> {
    val s=state.ledger
    val bookId=s.book.id
    val clearing=deriveRepaymentClearing(targets,unit,state.repaymentSuggestions(targets,LocalDate.now(clock).toString()))
    require(!requested.platformConfirmed || clearing.source==ClearingSource.PLATFORM){clearing.missing.orEmpty()}
    require(requested.platformConfirmationDate==null || requested.platformConfirmed)
    requested.platformConfirmationDate?.let(LocalDate::parse)
    val clearedInput=clearing.input
    val input=clearedInput.copy(sourceFee=clearedInput.effectiveSourceFee(unit.name))
    val applied=clearing.source!=ClearingSource.NONE
    val old=input.eventId?.let{requireNotNull(s.visibleEvents.firstOrNull{e->e.id==it&&e.kind in listOf(EntryKind.REPAYMENT.name,EntryKind.EXPENSE.name)}){"请选择有效的已有付款记录 / 有効な既存の支払記録を選択してください"}}
    val source=requireNotNull(s.accounts.firstOrNull{it.id==input.sourceAccountId&&(it.active||old?.accountId==it.id)&&!AccountType.valueOf(it.type).debt}){"请选择实际付款资金账户 / 実際の支払資金口座を選択してください"}
    val debt=requireNotNull(s.accounts.firstOrNull{it.id==input.debtAccountId&&AccountType.valueOf(it.type).debt}){"请选择本账本的债务账户 / この帳簿の債務口座を選択してください"}
    requireMoney(input.paid,source.currency,true);LocalDate.parse(input.date)
    listOfNotNull(input.received,input.principal,input.interest,input.fee).forEach{requireMoney(it,debt.currency)}
    input.clearingDate?.let{LocalDate.parse(it)}
    require(input.expectedEventRevision==null || old?.revision==input.expectedEventRevision){"付款版本已变化，请重新核对 / 支払記録が改訂されました。再確認してください"}
    require((input.requestId==null)==(input.requestVersion==null))
    if(input.requestId!=null)require(state.finance.currentRequests().any{it.requestId==input.requestId&&it.version==input.requestVersion&&it.accountId==debt.id}){
        "本期扣款信息有更新，请返回核对 / 引落情報が更新されました。戻って確認してください"
    }
    if(old==null) {
        val candidates=s.repaymentDebitCandidates(source.id,input.date,input.paid)
        require(candidates.map{DebitCandidate(it.id,it.revision)}.toSet()==input.separateDebitCandidates.toSet()){
            "存在相同出账，请复用原记录或核实为另一笔实扣 / 同じ出金があります。元の記録を使用するか、別の出金であることを確認してください"
        }
    }
    val originalPayment=s.repayments.firstOrNull{it.eventId==old?.id}
    if(old?.kind==EntryKind.REPAYMENT.name && originalPayment==null){
        val priorClearing=s.postings.filter{it.eventId==old.id && it.accountId!=source.id && it.deltaMinor<0}
        require(priorClearing.isEmpty() || applied && priorClearing.all{it.accountId==debt.id}){
            "原付款已计入本金，请保留原债务账户并核对金额构成 / 元の支払は元金に反映済みです。債務口座はそのままで、金額の内訳を確認してください"
        }
    }
    require(originalPayment==null||originalPayment.debtAccountId==debt.id){"请在原债务账户补证 / 元の債務口座で根拠を追記してください"}
    val priorDebit=old?.let{e->s.storedPostingsByEvent[e.id].orEmpty().singleOrNull{it.confirmed&&it.accountId==e.accountId&&it.deltaMinor<0}}
    if(old!=null&&s.repayments.none{it.eventId==old.id}) {
        require(old.accountId==source.id&&priorDebit!=null&&priorDebit.currency==source.currency&&priorDebit.deltaMinor== -input.paid.minor&&priorDebit.date==input.date){"关联付款须与实际账户、日期和金额一致 / 関連する支払は実口座・日付・金額を一致させてください"}
    }
    if(old?.kind==EntryKind.EXPENSE.name) {
        require(old.accountId==source.id&&s.accountMoney(old)==input.paid&&s.settlements.firstOrNull{it.eventId==old.id}?.confirmed!=false&&s.storedPostings.any{it.eventId==old.id&&it.accountId==source.id&&it.confirmed&&it.deltaMinor== -input.paid.minor&&it.date==input.date}){"关联付款须与实际账户、日期和金额一致 / 関連する支払は実口座・日付・金額を一致させてください"}
        require(s.settlements.none{it.originalEventId==old.id}&&s.eventActivities.none{it.eventId==old.id}&&s.occurrences.none{it.eventId==old.id}&&s.treats.none{it.eventId==old.id}&&s.reserveUses.none{it.eventId==old.id}){"这笔支出有退款或活动等关联，请先处理关联 / この支出には返金・シーン等の関連があります。先に関連を整理してください"}
    }
    input.linkedTransferEventId?.let{id->require(s.transfers.any{it.eventId==id&&it.toAccountId==source.id&&s.visibleEvents.any{e->e.id==id}}){"请选择转入付款账户的本账本换汇记录 / 支払口座への振替・両替記録を選択してください"}}
    if(applied) {
        require(input.received!=null&&input.principal!=null&&input.interest!=null&&input.fee!=null&&input.clearingDate!=null){"确认还款需填写实收、本金、利息、费用和日期，已知为零请明确填写0 / 返済確定には受取額・元金・利息・手数料・日付を入力し、ゼロは0を明示してください"}
        require(addExact(input.principal.minor,addExact(input.interest.minor,input.fee.minor))==input.received.minor){"金额构成合计与平台实收不符 / 金額の内訳の合計と返済先の受取額が一致しません"}
    }
    input.sourceFee?.let{requireMoney(it,source.currency);require(it.minor<=input.paid.minor){"付款端费用不能超过实付金额 / 出金側の手数料は実際の支払額以内にしてください"}}
    val periodCredit=state.periodCredit(input,LocalDate.now(clock))
    val difference=input.unexplainedPayment(debt.currency)
    val unexplained=if(periodCredit!=null){
        val assigned=input.allocations.sumOf{it.principalMinor!!+it.interestMinor!!+it.feeMinor!!}
        val explained=maxOf(input.received?.minor?:0,assigned+periodCredit)
        Money(input.paid.currency,input.paid.minor-(input.sourceFee?.minor?:0)-explained)
    }else difference
    val event=EventEntity(bookId,old?.id?:id(),EntryKind.REPAYMENT.name,source.id,null,input.paid.minor,source.currency,0,input.date,old?.merchant.orEmpty(),input.note,revision=(old?.revision?:0)+1,createdAt=old?.createdAt?:clock.millis())
    val posts=mutableListOf(PostingEntity(bookId,priorDebit?.id?:event.id+":paid",event.id,source.id,-input.paid.minor,source.currency,input.date))
    val components=mutableListOf<ExpenseComponentEntity>()
    var platformFeeBase:Money?=null
    if(applied) {
        if(input.principal!!.minor>0)posts+=PostingEntity(bookId,event.id+":cleared",event.id,debt.id,-input.principal.minor,debt.currency,input.clearingDate!!)
        val fees=Money(Currency.valueOf(debt.currency),addExact(input.interest!!.minor,input.fee!!.minor))
        platformFeeBase=feeBase(s.book,fees,input.feeBase)
        if(fees.minor>0)components+=ExpenseComponentEntity(bookId,event.id+":platform-fees",event.id,debt.id,fees.minor,debt.currency,platformFeeBase.minor,input.date,true,"INCLUDED_PAYMENT",fees.minor,debt.currency)
    }
    val sourceFeeBase=input.sourceFee?.let{feeBase(s.book,it,input.sourceFeeBase)}
    if(input.sourceFee!=null&&input.sourceFee.minor>0)components+=ExpenseComponentEntity(bookId,event.id+":source-fee",event.id,source.id,input.sourceFee.minor,source.currency,sourceFeeBase!!.minor,input.date,true,"INCLUDED_FROM",input.sourceFee.minor,source.currency)
    val original=originalPayment
    val repayment=FinancialRepaymentEntity(bookId,event.id,debt.id,input.received?.minor,input.principal?.minor,input.interest?.minor,input.fee?.minor,platformFeeBase?.minor,input.clearingDate.takeIf{applied},input.platformConfirmed,input.type.name,input.linkedTransferEventId,original?.originalInputJson?:json.encodeToString(requested),input.sourceFee?.minor,sourceFeeBase?.minor,
        unexplained?.minor,unexplained?.currency?.name,input.explainedInSource?.minor,input.paymentEvidence?.trim()?.takeIf{it.isNotEmpty()},
        input.requestId?:original?.requestId,input.requestVersion?:original?.requestVersion,clearing.source,
        if(input.platformConfirmed)input.platformConfirmationDate?:original?.platformConfirmationDate?:input.clearingDate else null,
        legacyPending=false,periodPaymentDate=input.periodPaymentDate,periodCreditMinor=periodCredit)
    val allocations=prepareRepaymentAllocations(state,event.id,debt,input,applied)
    val prior=s.settlements.firstOrNull{it.eventId==event.id}
    val settlement=SettlementEntity(bookId,event.id,input.paid.minor,source.currency,true,input.date,"manual",input.date,prior?.expectedAccountMinor?:input.paid.minor,0,expectedAccountCurrency=source.currency)
    val change=PreparedLedgerChange(old,event,settlement,posts,components=components,repayment=repayment,repaymentAllocations=allocations)
    return Triple(change,input,clearing.missing)
}

private fun LedgerRepository.prepareRepaymentAllocations(state:FinancialReviewState,eventId:String,debt:AccountEntity,input:FinancialRepaymentInput,applied:Boolean):List<FinancialRepaymentAllocationEntity> {
    val s=state.ledger;val f=state.finance
    require(input.allocations.map{it.billId to it.contractId}.distinct().size==input.allocations.size){"同一笔付款不能重复关联同一笔待付 / 同じ支払を同じ未払いに重複関連付けできません"}
    val contractOf=f.allocationContracts()
    val previous=s.repaymentAllocations.filter{it.eventId==eventId}.associateBy{it.billId to contractOf(it)}
    val revision=(s.visibleById[eventId]?.revision?:0)+1
    val allocations=input.allocations.mapIndexed{index,a->
        require((a.billId!=null||a.contractId!=null)&&listOfNotNull(a.principalMinor,a.interestMinor,a.feeMinor).all{it>=0})
        if(applied)require(a.principalMinor!=null&&a.interestMinor!=null&&a.feeMinor!=null&&addExact(a.principalMinor!!,addExact(a.interestMinor!!,a.feeMinor!!))>0){"请填写完整且大于 0 的还款分配 / 内訳をすべて入力し、0より大きい額を充当してください"}
        val bill=a.billId?.let{id->requireNotNull(f.bills.firstOrNull{it.id==id&&it.active&&f.plans.any{p->p.id==it.planId&&p.accountId==debt.id}}){"账单不属于本债务账户 / 請求はこの債務口座のものではありません"}}
        val billContract=bill?.let{f.contractForBill(it)}
        require(a.contractId==null||billContract==null||a.contractId==billContract){"账单与所选合同不一致 / 請求と選択した契約が一致しません"}
        val contractId=a.contractId?:billContract
        val billPlan=bill?.let{b->f.plans.first{it.id==b.planId}}
        if(billPlan?.origin=="POOL"&&contractId!=null)require(f.contracts.firstOrNull{it.id==contractId}?.mode==billPlan.mode||f.poolArrangements(billPlan.id).any{change->json.decodeFromString<FinancialArrangementBaseline>(change.baselineJson).contractId==contractId}){"此合同尚未并入该循环池，请先核对归属 / この契約はこの循環プールに未統合です。帰属を先に確認してください"}
        contractId?.let{id->require(f.contracts.any{it.id==id&&it.accountId==debt.id}){"合同不属于本债务账户 / 契約はこの債務口座のものではありません"}}
        // Paying a pool off replaces the interest predicted for the period in progress, on cards and loans alike.
        val poolSettled=input.type==RepaymentType.SETTLEMENT && billPlan?.origin in setOf("POOL","POOL_RETAINED")
        if(a.finalBillFeeMinor!=null)require(input.platformConfirmed && (poolSettled || debt.type=="CREDIT" &&
            input.type in setOf(RepaymentType.EARLY,RepaymentType.SETTLEMENT) && billPlan?.mode in setOf("SINGLE","INSTALLMENT"))){
            "请在提前还款或结清时确认该期平台明细 / 繰上返済・完済時に返済先の明細を確認してください"
        }
        val credit=a.credited
        require((credit==null)==a.creditEvidence.isNullOrBlank()){"请同时填写目标可抵额和归属依据 / 対象の充当可能額と帰属の根拠を併記してください"}
        if(credit!=null){
            requireMoney(credit,debt.currency)
            val parts=listOfNotNull(a.principalMinor,a.interestMinor,a.feeMinor)
            require((parts.size==3 && parts.sum()==credit.minor) || (parts.size<3 && parts.sum()<=credit.minor)){
                "目标可抵额与分项不符 / 対象の充当可能額と内訳が一致しません"
            }
        }
        val allocationId=previous[bill?.id to contractId]?.id?:"$eventId:allocation:$revision:$index"
        FinancialRepaymentAllocationEntity(debt.bookId,allocationId,eventId,bill?.id,contractId,a.principalMinor,a.interestMinor,a.feeMinor,
            credit?.minor,credit?.currency?.name,a.creditEvidence?.trim()?.takeIf{it.isNotEmpty()},a.finalBillFeeMinor)
    }
    require(allocations.map{it.billId to it.contractId}.distinct().size==allocations.size){"同一笔待付被重复分配 / 同じ未払いに重複充当されています"}
    require(repaymentAllocationsWithinAmounts(allocations,input.principal?.minor,input.interest?.minor,input.fee?.minor,input.received?.minor,
        input.paid.minor.takeIf{input.paid.currency.name==debt.currency}?.let{subtractExact(it,input.sourceFee?.minor?:0)})) {
        "分配超过已知付款或还款金额，请先核对分配 / 充当額が既知の支払・返済額を超えています。充当を確認してください"
    }
    val credits=s.pendingCredits()
    for((billId,rows) in allocations.filter{it.billId!=null}.groupBy{requireNotNull(it.billId)}){
        if(rows.none{it.creditedMinor!=null})continue
        val other=s.repaymentAllocations.filter{it.billId==billId&&it.eventId!=eventId}.sumOf{credits[it.id]?:0}
        val bill=f.bills.first{it.id==billId}
        val cap=if(rows.any{it.finalBillFeeMinor!=null})null else s.billOutstanding(bill,eventId).knownTotalMinor
        require(cap==null||rows.sumOf{it.creditedMinor?:it.componentTotal()?:0}<=subtractExact(cap,other)){
            "目标可抵额超过本期剩余待付 / 対象の充当可能額がこの回の残額を超えています"
        }
    }
    if(input.eventId!=null)s.requireSettlementShares(setOf(eventId),if(applied)allocations else emptyList())
    if(applied)s.validateRepaymentAllocationCapacity(f,eventId,allocations,json)
    return allocations
}

suspend fun LedgerRepository.commitFinancialLedger(review:FinancialLedgerReview):String?=db.withTransaction {
    if(financialReviewState(review.before.ledger.book.id)!=review.before)return@withTransaction null
    if(review.repaymentInput==null)return@withTransaction writeFinancialLedger(review)
    checkDeclarationWrite(review.before.ledger,review.before.finance,{it==review.affectedDeclarations}){writeFinancialLedger(review)}
}

private suspend fun LedgerRepository.writeFinancialLedger(review:FinancialLedgerReview):String {
    for(impact in review.planImpacts)archiveExistingPlan(impact.original,impact.originalBills,predictionFacts(review.before.ledger,review.before.finance,impact.original.id,impact.original.sourceEventId,LocalDate.now(clock).toString()))
    // If an automatically matched debit changes one of the reviewed dates, keep its
    // previous facts on the original bank row. Matching must not select another event for it.
    if(review.repaymentInput?.eventId!=null && review.before.finance.statementBatches.isNotEmpty()){
        val before=review.before.ledger
        val old=before.reconciliationPostings().filter{it.eventId==review.repaymentInput.eventId&&it.direction=="out"}.associateBy{it.postingId}
        val after=review.after.reconciliationPostings().associateBy{it.postingId}
        val changed=old.filter{(key,post)->after[key]?.reviewFact()!=post.reviewFact()}.keys
        if(changed.isNotEmpty())for(batch in before.reviewStatements(review.before.finance.statementBatches.sortedBy{it.createdAt},review.before.finance.statementDecisions)){
            for(match in batch.result.exact.filter{it.postingId in changed})
                bindStatementPosting(before,batch.batch.id,batch.file.rows.single{it.row_id==match.rowId},match.postingId)
        }
    }
    var savedAt=nextEntrySaveTime(review.before.ledger)
    for(prior in review.priorPayments)writeChange(prior,refreshFinance=false,savedAt=savedAt++)
    val saved=review.change?.let{writeChange(it.withSaveTime(savedAt),savedAt=savedAt)}?:run{db.financialDao().putContract(review.contract!!);review.contract.id}
    writeFinancialPlanImpacts(review,review.change?.event?.id)
    review.firstPool?.let{pool->
        require(pool.calculation is Calculation.Ready)
        writeFinancialPrediction(pool,"BORROWING",saved)
    }
    return saved
}

suspend fun LedgerRepository.linkFinancialContractPlan(bookId:String,contractId:String,planId:String)=db.withTransaction {
    val state=financialReviewState(bookId)
    val contract=requireNotNull(state.finance.contracts.firstOrNull{it.id==contractId})
    val plan=requireNotNull(state.finance.plans.firstOrNull{it.id==planId&&it.accountId==contract.accountId})
    require(plan.origin!="POOL"){"账户池不绑定单一合同，请在每次还款分配中选择合同 / 口座プールは単一契約に結び付けず、返済ごとに契約を指定してください"}
    require(plan.sourceEventId==contract.fundingEventId&&plan.mode==contract.mode){"计划来源与合同不一致 / プランの対象と契約が一致しません"}
    require(state.finance.contractPlans.none{link->link.contractId==contract.id&&link.planId!=plan.id&&state.finance.plans.any{it.id==link.planId&&it.active&&state.finance.arrangements.none{a->a.originalPlanId==it.id}}}){"此合同已有当前计划，请在原计划中重算或记录已办理变更 / この契約には適用中のプランがあります。元のプランを再計算するか手続き済み変更を記録してください"}
    val previous=state.finance.contractPlans.firstOrNull{it.planId==plan.id}
    require(previous==null||previous.contractId==contract.id||state.ledger.appliedRepaymentAllocations().none{a->state.finance.bills.any{it.planId==plan.id&&it.id==a.billId}}){"此计划已有还款，不能改换合同 / このプランには返済記録があり、契約を変更できません"}
    if(previous?.contractId==contract.id)return@withTransaction
    val remaining=state.ledger.contractRemainingLinked(state.finance,contract,plan.id)
    require(remaining>=0){contractLinkExcess(contract.currency,-remaining)}
    archiveExistingPlan(plan,state.finance.bills.filter{it.planId==plan.id},predictionFacts(state.ledger,state.finance,plan.id,plan.sourceEventId,LocalDate.now(clock).toString()))
    db.financialDao().putContractPlan(FinancialContractPlanEntity(bookId,plan.id,contract.id))
    val next=plan.copy(revision=Math.addExact(plan.revision,1))
    db.financialDao().updatePlan(next)
    val linked=financialReviewState(bookId)
    archiveFinancialPlan(next,linked.finance.bills.filter{it.planId==plan.id},"CONTRACT_LINKED",facts=predictionFacts(linked.ledger,linked.finance,plan.id,plan.sourceEventId,LocalDate.now(clock).toString()))
}
