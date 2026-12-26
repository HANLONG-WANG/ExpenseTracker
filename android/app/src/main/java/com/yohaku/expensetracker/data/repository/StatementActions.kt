package com.yohaku.expensetracker.data.repository

import androidx.room.withTransaction
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.reconcile.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import java.time.LocalDate
import java.time.YearMonth

internal sealed interface StatementAction {
    val rowId:String?
    data class Form(override val rowId:String,val prepared:PreparedLedgerChange,val seed:StatementSupplementSeed,
        val existingPosting:String?=null,val financial:FinancialLedgerReview?=null):StatementAction
    data class Bill(override val rowId:String,val posting:String):StatementAction
    data class Unlink(override val rowId:String):StatementAction
    data class Associate(override val rowId:String,val posting:String,val note:String=""):StatementAction
    data class Amount(override val rowId:String,val posting:String):StatementAction
    data class Method(override val rowId:String,val posting:String,val choice:String,val periods:Int?,val paymentMonth:String="",val fee:String=""):StatementAction
    data class Add(val seed:StatementSupplementSeed,val category:String,val baseAmount:String="",val method:String?=seed.row.payment?.method?.uppercase(),val periods:Int?=seed.row.payment?.installment_count,
        /** Null keeps the statement's own wording. [occurrence] is the waiting bill this row pays. */
        val merchant:String?=null,val merchantId:String?=null,val occurrence:String?=null,
        val paymentMonth:String="",val fee:String="",val merchantEdited:Boolean=false,val categoryChosen:Boolean=false):StatementAction {
        override val rowId get()=seed.row.row_id
    }
    data class Move(val posting:String,val month:String,override val rowId:String?=null):StatementAction
    data class Opening(override val rowId:String,val included:Boolean,val reconfirm:Boolean=false):StatementAction
    /** The row was misread. It stops counting anywhere until restored. */
    data class Ignore(override val rowId:String,val ignored:Boolean):StatementAction
    data class Component(val index:Int,val billId:String?,override val rowId:String?,val suppliedAmount:String?=null):StatementAction
}

internal fun BookSnapshot.statementCategorySuggestion(row:StatementRow,kind:EntryKind,merchant:MerchantEntity?=null):String? =
    visibleEvents.filter{it.kind==kind.name && (merchant!=null && merchantByEvent[it.id]==merchant.id ||
        it.merchant.isNotBlank() && normalizedMerchantName(it.merchant)==normalizedMerchantName(row.summary))}
        .sortedWith(compareByDescending<EventEntity>{it.date}.thenByDescending{it.createdAt})
        .firstNotNullOfOrNull{it.categoryId?.takeIf(::categoryEnabled)}

internal data class StatementActionBasis(val state:FinancialReviewState,val batches:List<StatementBatchEntity>,
    val decisions:List<StatementDecisionEntity>,val today:LocalDate,val paymentDraft:EntryDraft?)
internal data class StatementActionReview(val basis:StatementActionBasis,val batchId:String,val actions:List<StatementAction>,
    val token:String,val impact:StatementPeriodImpact,val periods:List<Pair<FinancialBillEntity?,FinancialBillEntity?>>,
    val affectedDeclarations:List<StatementNoActivityEntity>)

internal suspend fun LedgerRepository.statementBasis(bookId:String,actions:List<StatementAction> = emptyList()):StatementActionBasis {
    // The normal financial snapshot omits drafts. Recheck the specific one this confirmation will consume.
    val links=actions.filterIsInstance<StatementAction.Add>().mapNotNull{it.occurrence}
    val paymentDraft=if(links.isEmpty())null else dao.storedDraft(bookId)?.let{json.decodeFromString<EntryDraft>(it.json)}
        ?.takeIf{draft->links.any{draft.isOccurrencePaymentDraft(it)}}
    return StatementActionBasis(financialReviewState(bookId),db.fileWorkflowDao().statements(bookId).first(),
        db.fileWorkflowDao().decisions(bookId).first(),LocalDate.now(clock),paymentDraft)
}

internal fun StatementComponent.needsPeriodLink()=kind in setOf("installment","carryover","interest","fee","revolving")

internal fun StatementFile.componentEvidence():List<StatementComponent> {
    val listed=statement_info?.components.orEmpty()
    val linked=listed.mapNotNull{it.row_id}.toSet()
    return listed+rows.filter{it.row_id !in linked&&(it.payment?.installment_number?:1)>1}.map{
        StatementComponent("installment",it.current_share,it.row_id,payment=it.payment,source_ref=it.source_ref,locations=it.locations)
    }
}

/** A row's posting belongs to this statement's period; a listed-but-missing purchase can be carried to the next period
 * for that original to confirm. The original, not the purchase date or the closing boundary, decides. */
internal fun BookSnapshot.statementMoveTarget(file:StatementFile,post:ReconcilePosting,row:StatementRow?=null):String? {
    val event=visibleById[post.eventId]?:return null
    if(!post.credit||post.direction!="out"||event.accountId!=post.accountId||!event.movableCardPurchase())return null
    val current=post.billingMonth?:return null
    val month=file.statedClosingMonth(cardRules)?:return null
    if(row!=null)return month.takeIf{it!=current}
    return YearMonth.parse(month).plusMonths(1).toString().takeIf{current==month}
}

/** The month the user picked in this form, which this save must not replace with the original's. */
private fun StatementAction.Form.chosenMonth()=prepared.event.cardBillingMonth?.takeIf{it!=prepared.before?.cardBillingMonth}

internal class StatementActionFailure(val action:StatementAction,cause:Exception):IllegalArgumentException(cause.message,cause)

private suspend fun LedgerRepository.applyStatementActions(basis:StatementActionBasis,batchId:String,actions:List<StatementAction>) {
    val s=basis.state.ledger
    val known=s.statementBillingLinks(s.reviewStatements(basis.batches,basis.decisions))
    for(action in actions){
        try {applyStatementAction(s.book.id,batchId,action)}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:Exception){throw StatementActionFailure(action,e)}
    }
    syncStatementBillingMonths(s.book.id,known,
        except=actions.filterIsInstance<StatementAction.Form>().filter{it.chosenMonth()!=null}.map{it.prepared.event.id}.toSet())
}

internal suspend fun LedgerRepository.applyStatementAction(bookId:String,batchId:String,action:StatementAction) {
    val state=financialReviewState(bookId)
    val s=state.ledger
    val files=db.fileWorkflowDao()
    val batch=requireNotNull(files.statement(bookId,batchId))
    val file=FileProtocols.statement(batch.originalJson)
    val row=action.rowId?.let{id->file.rows.single{it.row_id==id}}
    val review=s.reviewStatements(files.statements(bookId).first(),files.decisions(bookId).first()).single{it.batch.id==batchId}
    suspend fun target(id:String):ReconcilePosting {
        previewStatementDifference(bookId,batchId,requireNotNull(row).row_id,id,"")
        return s.reconciliationPostings().single{it.postingId==id}
    }
    suspend fun save(d:EntryDraft):PreparedLedgerChange {
        val change=prepareEntryDraft(s,d)
        require(change.merchantConflict==null)
        // The statement decides these facts, so they never become the user's entry defaults.
        writeChange(change.copy(skipsDefaults=true))
        return change
    }
    suspend fun bind(postingId:String) {
        val source=requireNotNull(row)
        bindStatementPosting(financialReviewState(bookId).ledger,batchId,source,postingId,
            review.decisions.find{it.saved.rowId==source.row_id}?.saved?.note.orEmpty())
    }
    when(action) {
        is StatementAction.Form->{
            val seed=action.seed
            val change=action.prepared
            require(seed.bookId==bookId&&seed.batchId==batchId&&seed.row==row&&seed.accountId==file.account_id)
            require(change.event.kind==seed.kind.name)
            val live=change.before?.let{s.visibleById[it.id]}
            require(live==change.before){"记录已变化，请重新预览 / 記録が変わりました。再確認してください"}
            val reviewed=seed.reviewedPostingId
            if(reviewed!=null){
                val posting=s.reconciliationPostings().single{it.postingId==reviewed}
                val original=review.decisions.find{it.saved.rowId==seed.row.row_id}
                require(seed.kind==EntryKind.REPAYMENT && posting.eventId==live?.id && live?.revision==seed.reviewedEventRevision &&
                    (original?.takeIf{it.active}?.saved?.postingId==reviewed || review.result.exact.any{it.rowId==seed.row.row_id&&it.postingId==reviewed})){
                    "明细行与账本记录的关联已变化，请重新核对 / 明細行と帳簿の記録の関連が変わりました。再照合してください"
                }
                require(change.postings.any{it.id==reviewed&&it.accountId==posting.accountId&&it.currency==posting.currency&&
                    it.date==posting.postedDate&&it.deltaMinor==s.storedPostings.single{p->p.id==reviewed}.deltaMinor}){
                    "请保留已记出账的账户、日期、币种和金额 / 計上済みの出金口座・日付・通貨・金額を保持してください"
                }
                check(commitFinancialLedger(requireNotNull(action.financial))!=null)
                // Freeze the pre-conversion facts for an automatic match too. Changed facts then
                // surface on this same row for explicit review, even if another candidate matches.
                if(original==null)bindStatementPosting(s,batchId,seed.row,reviewed)
                return
            }
            require(review.decisions.none{it.saved.rowId==seed.row.row_id}){"请先重新核对原关联 / 元の関連を先に再照合してください"}
            requireOpenFinancialStatementRow(seed,s)
            val posted=change.postings.filter{it.accountId==seed.accountId&&it.confirmed&&it.date==seed.postedDate&&
                it.currency==file.account_currency&&(action.existingPosting==null||it.id==action.existingPosting)}
            val amount=Money.parse(seed.row.settlement.amount,Currency.valueOf(file.account_currency)).minor
            val debt=AccountType.valueOf(s.accounts.single{it.id==seed.accountId}.type).debt
            val delta=if((seed.row.direction=="out")==debt)amount else -amount
            val match=posted.singleOrNull{it.deltaMinor==delta}
            require(match!=null){"请保留明细行的账户、收支方向、入账日和金额 / 明細行の口座・入出金の区分・計上日・金額を変更しないでください"}
            val existing=action.existingPosting
            if(existing!=null){
                require(s.storedPostings.any{it.id==existing&&it.eventId==change.event.id})
                val projections=s.reviewStatements(files.statements(bookId).first(),files.decisions(bookId).first())
                projections.requireAvailablePosting(batchId,action.rowId,existing)
            }
            if(change.before!=null && action.financial?.repaymentInput!=null){
                val previous=s.storedPostings.single{it.id==match.id&&it.eventId==change.before.id}
                s.reviewStatements(files.statements(bookId).first(),files.decisions(bookId).first()).requireAvailablePosting(batchId,seed.row.row_id,previous.id)
            }
            if(action.financial!=null)check(commitFinancialLedger(action.financial)!=null)else {
                val savedAt=nextEntrySaveTime(s)
                writeChange(change.withSaveTime(savedAt).copy(skipsDefaults=true),savedAt=savedAt)
            }
            // A bill confirmed from this original would contradict another month chosen by the user.
            if(action.chosenMonth().let{it==null||it==file.statedClosingMonth(s.cardRules)})applySinglePurchaseBill(review.counted,seed.row,change.event)
            bind(match.id)
        }
        is StatementAction.Bill->{
            require(review.result.exact.any{it.rowId==action.rowId && it.postingId==action.posting} ||
                review.decisions.any{it.active && it.saved.rowId==action.rowId && it.saved.postingId==action.posting})
            val event=s.visibleById.getValue(s.storedPostings.single{it.id==action.posting}.eventId)
            check(applySinglePurchaseBill(review.counted,requireNotNull(row),event)){"官方明细或账单已变化，请重新核对 / 公式明細または請求が変わりました。再確認してください"}
            bind(action.posting)
        }
        is StatementAction.Unlink->{
            require(review.decisions.any{it.saved.rowId==action.rowId}){"关联已变化，请重新核对 / 関連が変わりました。再確認してください"}
            files.clearDecision(bookId,batchId,action.rowId)
        }
        is StatementAction.Associate->acceptStatementDifference(previewStatementDifference(bookId,batchId,action.rowId,action.posting,action.note))
        is StatementAction.Move->{
            val post=if(row!=null)target(action.posting) else {
                require(action.posting in review.result.ledgerOnly){"官方明细的覆盖范围或关联已变化 / 公式明細の対象範囲・関連が変わりました"}
                s.reconciliationPostings().single{it.postingId==action.posting}
            }
            require(s.statementMoveTarget(file,post,row)==action.month){"请核对官方明细中的账期与结账日 / 公式明細の請求月と締日を確認してください"}
            moveCardBillingMonth(bookId,post.eventId,action.month)
            if(review.decisions.any{it.active&&it.saved.rowId==action.rowId&&it.saved.postingId==action.posting})bind(action.posting)
        }
        is StatementAction.Add->{
            val seed=action.seed
            require(seed.bookId==bookId&&seed.batchId==batchId&&seed.kind in setOf(EntryKind.EXPENSE,EntryKind.INCOME))
            requireOpenFinancialStatementRow(seed,s)
            requireNotNull(row)
            val draft=s.statementSupplementDraft(seed)
            val d=draft.copy(categoryId=action.category,merchant=action.merchant?:row.summary,merchantId=action.merchantId,baseAmount=draft.baseAmount.ifBlank{action.baseAmount},
                cardPaymentChoice=action.method,cardPaymentPeriods=action.periods?.toString().orEmpty(),
                cardPaymentMonth=action.paymentMonth,cardPaymentFee=action.fee)
            s.requireStatementSupplementFacts(seed,d)
            val change=save(d)
            applySinglePurchaseBill(review.counted,row,change.event)
            bind(change.postings.single().id)
            action.occurrence?.let{linkOccurrenceBatch(bookId,listOf(it to change.event.id))}
        }
        is StatementAction.Amount->{
            val post=target(action.posting)
            val e=s.visibleById.getValue(post.eventId)
            val d=s.editingEntryDraft(e)
            val amount=requireNotNull(row).settlement.amount
            val changed=if(e.kind=="TRANSFER")when(post.postingId) {
                e.id+":from"->d.copy(amount=amount)
                e.id+":to"->d.copy(toAmount=amount)
                e.id+":fee"->d.copy(feeAccountAmount=amount,feeAmount=if(d.feeCurrency?.name==post.currency)amount else d.feeAmount,
                    feeBaseAmount=if(s.book.currency==post.currency)amount else d.feeBaseAmount)
                else->error("无法确定转账端 / 振替の対象側が不明です")
            }else {
                require(e.kind in setOf("INCOME","EXPENSE","REFUND")){"请使用正式金融表单 / 金融専用フォームを使用してください"}
                d.withStatementAmount(post.currency,amount).copy(baseAmount=if(s.book.currency==post.currency)amount else d.baseAmount)
            }
            val change=save(changed)
            val written=change.postings.single{it.id==post.postingId}
            require(Money.parse(amount,Currency.valueOf(written.currency)).minor==kotlin.math.abs(written.deltaMinor)){
                "原金额含转账费用，请核对金额构成 / 振替手数料を含む金額の内訳を確認してください"
            }
            // Association is a separate fact. Refresh only the previously accepted link.
            if(review.decisions.any{it.active&&it.saved.rowId==row.row_id&&it.saved.postingId==post.postingId})bind(post.postingId)
        }
        is StatementAction.Method->{
            val post=target(action.posting)
            val event=s.visibleById.getValue(post.eventId)
            require(event.accountId==file.account_id&&post.credit&&post.direction=="out"&&action.choice in setOf("SINGLE","INSTALLMENT","REVOLVING","BONUS","DEFERRED"))
            val d=s.editingEntryDraft(event).copy(cardPaymentChoice=action.choice,cardPaymentPeriods=action.periods?.toString().orEmpty(),
                cardPaymentMonth=action.paymentMonth,cardPaymentFee=action.fee)
            save(d)
        }
        is StatementAction.Opening->{
            val source=requireNotNull(row)
            val links=batch.links()
            require(source.row_id !in links.ignoredRows)
            val updated=if(action.included){
                val account=s.accounts.single{it.id==file.account_id}
                val evidence=requireNotNull(account.openingEvidence(file,source))
                require(review.result.exact.none{it.rowId==source.row_id} && review.decisions.none{it.saved.rowId==source.row_id})
                require(source.row_id !in links.reservedOpeningRows(file) || action.reconfirm && source.row_id in links.openingRows && source.row_id !in review.openingRows)
                links.openingRows+(source.row_id to evidence)
            }else{
                require(source.row_id in links.openingRows)
                links.openingRows-source.row_id
            }
            files.updateComponentLinks(bookId,batchId,links.copy(openingRows=updated).stored())
        }
        is StatementAction.Ignore->{
            val source=requireNotNull(row)
            val links=batch.links()
            if(action.ignored)require(review.decisions.none{it.saved.rowId==source.row_id} && source.row_id !in links.reservedOpeningRows(file)){
                "请先解除这行的关联 / 先にこの明細の関連を解除してください"
            }else require(source.row_id in links.ignoredRows)
            files.updateComponentLinks(bookId,batchId,links.copy(ignoredRows=if(action.ignored)links.ignoredRows+source.row_id else links.ignoredRows-source.row_id).stored())
        }
        is StatementAction.Component->{
            val c=file.componentEvidence()[action.index]
            require(c.row_id==action.rowId)
            require(action.billId==null || c.row_id !in batch.links().run{openingRows.keys+ignoredRows})
            val links=batch.componentLinks().toMutableMap()
            val key=action.index.toString()
            if(action.billId==null)links.remove(key) else {
                val bill=s.componentTargets(state.finance,file,c).single{it.id==action.billId}
                if(c.kind=="purchase"){
                    require(review.result.exact.none{it.rowId==c.row_id} && review.decisions.none{it.saved.rowId==c.row_id})
                    require(links.none{(index,link)->index!=key && link.billId==bill.id && file.componentEvidence()[index.toInt()].kind=="purchase"}){
                        "此期初账单已关联另一笔消费 / この期首請求は別の利用明細に関連付け済みです"
                    }
                }
                val plan=state.finance.plans.single{it.id==bill.planId&&it.active&&it.accountId==file.account_id}
                require(c.amount==null||c.amount.currency==plan.currency)
                val supplied=action.suppliedAmount?.takeIf{it.isNotBlank()}?.let{
                    require(c.amount==null&&Money.parse(it,Currency.valueOf(plan.currency)).minor>=0)
                    FileMoney(plan.currency,it)
                }
                links[key]=StatementComponentLink(bill.id,bill.revision,supplied)
            }
            files.updateComponentLinks(bookId,batchId,batch.links().copy(components=links).stored())
        }
    }
}

// Trial writes use the authoritative action path. Only database-backed changes are allowed here.
// Rolling back the enclosing Room transaction also rolls back nested plan revisions and reservations.
private class StatementTrial(val review:StatementActionReview):RuntimeException()
internal suspend fun LedgerRepository.previewStatementActions(bookId:String,batchId:String,actions:List<StatementAction>):StatementActionReview {
    require(actions.isNotEmpty())
    try {
        db.withTransaction {
            val token=beginLocalReview(bookId,"batch:$batchId")
            val basis=statementBasis(bookId,actions)
            val batch=basis.batches.single{it.id==batchId}
            val file=FileProtocols.statement(batch.originalJson)
            val month=YearMonth.parse(file.closingMonth(basis.state.ledger.cardRules)?:file.to.take(7))
            applyStatementActions(basis,batchId,actions)
            val after=financialReviewState(bookId)
            val financial=actions.filterIsInstance<StatementAction.Form>().singleOrNull()?.financial
            val debtId=financial?.repaymentInput?.debtAccountId?:financial?.contract?.accountId
            val bank=file.account_id.takeIf{id->after.ledger.accounts.any{it.id==id&&!AccountType.valueOf(it.type).debt}}
            // A bank debit can pay an earlier card cycle. Prefer its explicitly selected bills.
            val paymentMonth=financial?.repaymentInput?.allocations?.mapNotNull{a->
                val f=basis.state.finance
                val bill=f.bills.find{it.id==a.billId}?:return@mapNotNull null
                basis.state.ledger.originalMonth(f,f.plans.first{it.id==bill.planId},bill)
            }?.distinct()?.singleOrNull()
            val impact=periodImpact(basis.state,after,debtId?:file.account_id,paymentMonth?:month,basis.today,basis.batches,
                db.fileWorkflowDao().statements(bookId).first(),bank)
            val beforeBills=basis.state.finance.bills.filter{it.active}.associateBy{it.id}
            val afterBills=after.finance.bills.filter{it.active}.associateBy{it.id}
            val related=actions.filterIsInstance<StatementAction.Method>().mapNotNull{a->
                basis.state.ledger.reconciliationPostings().find{it.postingId==a.posting}?.eventId
            }
            val plans=after.finance.plans.filter{it.sourceEventId in related}.map{it.id}.toSet()
            val periods=(beforeBills.keys+afterBills.keys).map{beforeBills[it] to afterBills[it]}.filter{(a,b)->a!=b||b?.planId in plans}
            throw StatementTrial(StatementActionReview(basis,batchId,actions.toList(),token,impact,periods,
                affectedDeclarations(basis.state.ledger,after.ledger,basis.state.finance,after.finance)))
        }
    }catch(done:StatementTrial){return done.review}
}
internal suspend fun LedgerRepository.commitStatementActions(review:StatementActionReview):Boolean=db.withTransaction {
    val bookId=review.basis.state.ledger.book.id
    val scope="batch:${review.batchId}"
    if(!isCurrentLocalReview(bookId,scope,review.token)||statementBasis(bookId,review.actions)!=review.basis)return@withTransaction false
    val applied=checkDeclarationWrite(review.basis.state.ledger,review.basis.state.finance,{it==review.affectedDeclarations}){
        withLocalReviewUndo(bookId,scope,review.batchId) {
            applyStatementActions(review.basis,review.batchId,review.actions)
        }
        true
    } ?: return@withTransaction false
    dropLocalReview(bookId,scope)
    applied
}
