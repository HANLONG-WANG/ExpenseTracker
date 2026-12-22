package com.yohaku.expensetracker

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

/** The card closes on the 20th and debits on the 5th of the next month. */
@RunWith(AndroidJUnit4::class)
class StatementBillingMonthTest {
    private class Ledger(val db:YohakuDatabase,val repo:LedgerRepository,val book:String,val card:String,val bank:String,val category:String) {
        fun draft(date:String,amount:String="1000",choice:String?="SINGLE",month:String?=null)=EntryDraft(accountId=card,categoryId=category,amount=amount,
            date=date,merchant="買物$amount",cardPaymentChoice=choice,cardBillingMonth=month)
        suspend fun snapshot()=repo.snapshot(repo.dao.book(book)!!).first()
        suspend fun month(event:String)=repo.dao.event(book,event)!!.cardBillingMonth
        suspend fun bill(event:String):FinancialBillEntity? {
            val f=db.financialDao().graph(book).first()!!
            return f.plans.singleOrNull{it.active&&it.sourceEventId==event}?.let{p->f.bills.single{it.active&&it.planId==p.id}}
        }
        suspend fun edit(event:String)=snapshot().let{it.editingEntryDraft(it.visibleById.getValue(event))}
        fun row(date:String,amount:String="1000")=StatementRow(repo.id(),date,"out",FileMoney("JPY",amount),"買物$amount")
        /** Labelled by payment month, as Japanese originals are; only the debit date proves the closing month. */
        fun original(from:String,to:String,debit:String,vararg rows:StatementRow)=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY",from,to,
            "occurred_date",true,"照合",emptyList(),rows.toList(),StatementInfo(original_period=debit.take(7),payment_date=debit,scope="whole_period"))
        suspend fun import(file:StatementFile)=repo.saveStatement(book,repo.previewStatement(book,repo.json.encodeToString(StatementFile.serializer(),file)),acceptOverlap=true)
        suspend fun reviews()=snapshot().reviewStatements(db.fileWorkflowDao().statements(book).first(),db.fileWorkflowDao().decisions(book).first())
        suspend fun evidence()=StatementEvidence(snapshot(),reviews(),db.financialDao().graph(book).first(),emptyList())
    }
    private fun rule(l:Ledger,billing:BillingRule=BillingRule(20,true,1,5,l.bank))=
        FinancialRuleVersion("",l.book,l.card,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",billing)
    private fun ledger(now:String="2026-10-15",withRule:Boolean=true,block:suspend Ledger.()->Unit)=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,YohakuDatabase::class.java).build()
        try {
            val r=LedgerRepository(db,Clock.fixed(Instant.parse(now+"T00:00:00Z"),ZoneId.of("Asia/Tokyo")));val b=r.createBook("カード",Currency.JPY)
            val card=r.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-21")
            val bank=r.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-09-21")
            val l=Ledger(db,r,b,card,bank,r.saveCategory(b,"生活",EntryKind.EXPENSE,null))
            if(withRule)r.commitFinancialRule(r.previewFinancialRule(b,card,rule(l)))
            l.block()
        }finally{db.close()}
    }
    private suspend fun fails(block:suspend ()->Unit)=assertTrue(runCatching{block()}.exceptionOrNull() is IllegalArgumentException)

    @Test fun everySavePathFollowsTheOriginalButKeepsAMonthTheUserChose()=ledger {
        val before=repo.saveEntry(book,draft("2026-10-18"))
        val same=repo.saveEntry(book,draft("2026-10-25","1500"))
        val november=import(original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-18"),row("2026-10-25","1500"),
            row("2026-10-17","2000"),row("2026-10-16","3000"),row("2026-10-15","4000"),row("2026-10-14","5000")))
        assertEquals("2026-11",month(before));assertEquals("2026-12-05",bill(before)!!.date)
        // Listed in the period its date gives: the month is recorded without touching the forecast.
        assertEquals("2026-11",month(same));assertEquals(1,db.financialDao().graph(book).first()!!.plans.count{it.sourceEventId==same})

        val form=repo.saveEntry(book,draft("2026-10-17","2000"))
        val batch=db.withTransaction{repo.writeEntryBatchInTransaction(snapshot(),listOf(draft("2026-10-16","3000"))).single().event.id}
        for(event in listOf(form,batch)){assertEquals("2026-11",month(event));assertEquals("2026-12-05",bill(event)!!.date)}

        val chosen=repo.saveEntry(book,draft("2026-10-15","4000",month="2026-12"))
        assertEquals("2026-12",month(chosen));assertEquals("2027-01-05",bill(chosen)!!.date)
        // Handling another row of the same original leaves the user's choice alone.
        val listed=reviews().single().file.rows.single{it.settlement.amount=="5000"}
        val seed=StatementSupplementSeed(book,card,listed,EntryKind.EXPENSE,listed.date,listed.date,batchId=november)
        val supplement=snapshot().statementSupplementDraft(seed).copy(categoryId=category,cardPaymentChoice="SINGLE",cardBillingMonth="2026-12")
        val review=repo.previewStatementActions(book,november,listOf(StatementAction.Form(listed.row_id,repo.prepareEntry(book,supplement),seed)))
        assertTrue(repo.commitStatementActions(review))
        assertEquals("2026-12",month(chosen))
        assertEquals("2026-12",month(snapshot().visibleEvents.single{it.amountMinor==5000L}.id))
        // The kept month is an open difference until the user follows the original.
        val open=reviews().single().periodConflicts.filterValues{it==chosen}.keys.single()
        repo.commitStatementActions(repo.previewStatementActions(book,november,listOf(StatementAction.Move("$chosen:settlement","2026-11",open))))
        assertEquals("2026-11",month(chosen));assertTrue(open !in reviews().single().periodConflicts)
        repo.saveEntry(book,edit(chosen).copy(cardBillingMonth="2026-12"))
        // Clearing the choice on a listed purchase returns it to the original's period.
        repo.saveEntry(book,edit(chosen).copy(cardBillingMonth=null))
        assertEquals("2026-11",month(chosen))
    }

    @Test fun formCannotMoveConfirmedBillsButCanReDateOverdueForecasts()=ledger("2026-11-07") {
        val event=repo.saveEntry(book,draft("2026-10-15"))
        assertEquals("2026-11-05",bill(event)!!.date)
        repo.saveEntry(book,edit(event).copy(cardBillingMonth="2026-11"))
        val moved=bill(event)!!
        assertEquals("2026-12-05",moved.date)
        repo.commitFinancialBillConfirmation(repo.previewFinancialBillConfirmation(book,moved.id,KnownBillInput(moved.date,1000,1000,0,bank)))
        assertNotNull(snapshot().billingMonthHold(db.financialDao().graph(book).first()!!,event))
        fails{repo.saveEntry(book,edit(event).copy(cardBillingMonth="2026-12"))}
        fails{repo.saveEntry(book,edit(event).copy(cardBillingMonth=null))}
        // Neither can another payment method, an unconfirmed one or another card drop the settled period.
        fails{repo.saveEntry(book,edit(event).copy(cardPaymentChoice=null))}
        fails{repo.saveEntry(book,edit(event).copy(cardPaymentChoice="REVOLVING"))}
        fails{repo.saveEntry(book,snapshot().withRememberedCardPayment(edit(event).copy(accountId=bank)))}
        // October's settled bill stays October's even when a replacement rule would now date the purchase in November.
        val settled=repo.saveEntry(book,draft("2026-10-16","900"));val october=bill(settled)!!
        repo.commitFinancialBillConfirmation(repo.previewFinancialBillConfirmation(book,october.id,KnownBillInput(october.date,900,900,0,bank)))
        repo.commitFinancialRule(repo.previewFinancialRule(book,card,rule(this,BillingRule(10,true,1,5,bank))))
        fails{repo.saveEntry(book,edit(settled).copy(cardBillingMonth="2026-11"))}
        repo.saveEntry(book,edit(event).copy(note="追記"))
        assertEquals("2026-11",month(event));assertEquals(moved.date,bill(event)!!.date)
        // The original of another period cannot move it either, and importing still succeeds.
        val january=import(original("2026-10-01","2027-01-20","2027-02-05",row("2026-10-15")))
        assertEquals("2026-11",month(event))
        // The difference stays stated, and the January total cannot count it as verified.
        val review=reviews().single{it.batch.id==january}
        assertEquals(listOf(event),review.periodConflicts.values.toList())
        val graph=db.financialDao().graph(book).first()!!
        assertTrue(StatementReviewRows(review,graph).openPeriodConflicts.isEmpty())
        val request=FinancialRequestInput(requestId(book,card,"2027-01","JPY"),card,"2027-01","JPY",0,"2027-02-05",bank,"platform",1000,"confirmed","gross",null,"period",emptyList(),sourceBatchId=january)
        assertTrue(review.file.rows.single().row_id in snapshot().requestDetail(graph,request,LocalDate.parse("2026-11-07"),reviews()).pendingRows)
    }

    @Test fun purchasesWithoutAForecastDoNotBlockTheOriginal()=ledger(withRule=false) {
        repo.commitFinancialRule(repo.previewFinancialRule(book,card,rule(this).copy(billingBaseOnly=true)))
        val unscheduled=repo.saveEntry(book,draft("2026-10-18"))
        assertNull(bill(unscheduled))
        import(original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-18")))
        assertEquals("2026-11",month(unscheduled));assertNull(bill(unscheduled))
    }

    @Test fun carriedPurchaseIsAwaitedInItsNewPeriodUntilAnOriginalListsIt()=ledger("2026-12-22") {
        val event=repo.saveEntry(book,draft("2026-10-18"));val posting="$event:settlement"
        val october=import(original("2026-09-21","2026-10-20","2026-11-05"))
        suspend fun pending(end:String)=evidence().statementPeriods(LocalDate.parse("2026-12-22"),emptyList()).single{it.accountId==card&&it.end.toString()==end}
            .let{it.status to it.todos.postings.map{p->p.posting.id}}
        assertEquals(StatementPeriodStatus.PENDING to listOf(posting),pending("2026-10-20"))
        // November's document reaches back into October but proves nothing about October's purchases.
        val early=repo.saveEntry(book,draft("2026-10-02","300"));repo.commitStatementActions(repo.previewStatementActions(book,october,listOf(StatementAction.Move("$early:settlement","2026-11"))))
        repo.commitStatementActions(repo.previewStatementActions(book,october,listOf(StatementAction.Move(posting,"2026-11"))))
        assertEquals(StatementPeriodStatus.COMPLETE to emptyList<String>(),pending("2026-10-20"))
        // The November original only spans its own transactions and still lacks the purchase.
        val november=original("2026-10-25","2026-11-20","2026-12-05",row("2026-11-01","700"))
        repo.saveEntry(book,draft("2026-11-01","700"))
        val batch=import(november)
        assertEquals(setOf(posting,"$early:settlement"),reviews().single{it.batch.id==batch}.result.ledgerOnly.toSet())
        assertEquals(setOf(posting,"$early:settlement"),pending("2026-11-20").second.toSet())
        assertEquals("2026-12",snapshot().let{s->s.statementMoveTarget(november,s.reconciliationPostings().single{it.postingId==posting})})
        // Once listed it is settled in both views.
        import(original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-18")))
        assertTrue(reviews().all{posting !in it.result.ledgerOnly})
        assertEquals(listOf("$early:settlement"),pending("2026-10-20").second+pending("2026-11-20").second)
        assertTrue(snapshot().statementBillingLinks(reviews()).any{it.postingId==posting})
    }

    @Test fun savedAssociationsStayValidAfterTheirPurchaseMoves()=ledger {
        val event=repo.saveEntry(book,draft("2026-10-18"));val posting="$event:settlement"
        val file=original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-20"))
        val batch=import(file)
        assertNull(month(event))
        assertTrue(repo.commitStatementActions(repo.previewStatementActions(book,batch,listOf(StatementAction.Associate(file.rows.single().row_id,posting)))))
        assertEquals("2026-11",month(event))
        assertTrue(reviews().single().decisions.single().active)
    }

    @Test fun switchingCardsUsesTheMonthChosenForTheNewCard()=ledger {
        val other=repo.saveAccount(book,"別カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-21")
        val event=repo.saveEntry(book,draft("2026-10-18",month="2026-11"))
        val switched=snapshot().withRememberedCardPayment(edit(event).copy(accountId=other))
        assertNull(switched.cardBillingMonth)
        repo.saveEntry(book,switched.copy(cardBillingMonth="2026-12"))
        assertEquals("2026-12",month(event))
        // A purchase without a confirmed payment method has no statement month.
        repo.saveEntry(book,edit(event).copy(cardPaymentChoice=null))
        assertNull(month(event))
    }

    @Test fun yearEndDeferredPaymentIsNotStaleAfterItsBusinessDayShift()=ledger(withRule=false) {
        repo.commitFinancialRule(repo.previewFinancialRule(book,card,rule(this,BillingRule(20,true,1,31,bank,shiftHolidays=true))))
        val event=repo.saveEntry(book,draft("2026-10-18",choice="DEFERRED").copy(cardPaymentMonth="2026-12",cardPaymentFee="0"))
        assertEquals("2027-01-04",bill(event)!!.date)
        val state=repo.financialReviewState(book)
        assertNull(predictionEvidenceIssue(state.ledger,state.finance,state.finance.plans.single{it.active},true))
        // Losing the fee keeps the last fee-inclusive estimate for the same contractual month.
        repo.saveEntry(book,edit(event).copy(cardPaymentFee="100"));repo.saveEntry(book,edit(event).copy(cardPaymentFee=""))
        val row=snapshot().financialAccountSummary(db.financialDao().graph(book).first()!!,card,"2026-10-15").rows.single()
        assertEquals(1100L,row.cashRequiredMinor)
    }

    @Test fun exportedOriginalNamesTheSamePeriodAsItsRequest()=ledger("2026-12-22") {
        val batch=import(original("2026-10-21","2026-11-20","2026-12-05",row("2026-11-01")).let{
            it.copy(statement_info=it.statement_info!!.copy(total=FileMoney("JPY","1000")))})
        val item=repo.commandExports(book,RecordScope("account","2026-10-01","2026-12-31",card)).records!!.workflows.single{it.id==batch&&it.kind=="statement_batch"}.values
        val period=item.getValue("originalPeriod").jsonPrimitive.content
        assertEquals("2026-11",period)
        assertEquals("2026-12",item.getValue("printedPeriod").jsonPrimitive.content)
        assertEquals(requestId(book,card,period,"JPY"),item.getValue("requestId").jsonPrimitive.content)
        assertEquals("2026-11",db.financialDao().graph(book).first()!!.statementTotalsByDebitDate().values.single().month)
    }

    @Test fun overduePlanOfAnotherPaymentMethodDoesNotBlockTheOriginal()=ledger("2026-11-07") {
        val installment=InstallmentRule(listOf(3),InstallmentFeeMethod.TOTAL_AMOUNT,totalFeeMinor=60,principalRemainder=RemainderPlacement.LAST,feeRemainder=RemainderPlacement.LAST,roundingMode="HALF_UP")
        repo.commitFinancialRule(repo.previewFinancialRule(book,card,rule(this).copy(mode=FinanceMode.INSTALLMENT,installment=installment)))
        val event=repo.saveEntry(book,draft("2026-10-15","3000"))
        repo.saveEntry(book,edit(event).copy(cardPaymentChoice="INSTALLMENT",cardPaymentPeriods="3"))
        assertEquals("SINGLE",db.financialDao().graph(book).first()!!.plans.single{it.active}.mode)
        val batch=import(original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-15","3000")))
        assertNull(month(event))
        assertEquals(listOf(event),reviews().single{it.batch.id==batch}.periodConflicts.values.toList())
    }

    @Test fun overduePlanLeftOnTheOldCardDoesNotBlockTheNewCardsOriginal()=ledger("2026-11-07") {
        val other=repo.saveAccount(book,"別カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-21")
        repo.commitFinancialRule(repo.previewFinancialRule(book,other,rule(this).copy(accountId=other)))
        val event=repo.saveEntry(book,draft("2026-10-15"))
        repo.saveEntry(book,edit(event).copy(accountId=other))
        import(original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-15")).copy(account_id=other))
        assertNull(month(event))
        assertEquals(listOf(event),reviews().single().periodConflicts.values.toList())
    }

    @Test fun anotherCardsFeeRowDoesNotMoveThePurchase()=ledger {
        val other=repo.saveAccount(book,"手数料カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-09-21")
        repo.commitFinancialRule(repo.previewFinancialRule(book,other,rule(this).copy(accountId=other)))
        val cash=repo.saveAccount(book,"電子マネー",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-09-21")
        val event=db.withTransaction{repo.writeEntryBatchInTransaction(snapshot(),listOf(EntryDraft(kind=EntryKind.TRANSFER,date="2026-10-18",toDate="2026-10-18",accountId=card,toAccountId=cash,amount="1000",toAmount="1000",
            fromConfirmed=true,toConfirmed=true,cardPaymentChoice="SINGLE",feePosition=TransferFeePosition.SEPARATE,feeAmount="100",feeAccountAmount="100",feeBaseAmount="100",
            feeCurrency=Currency.JPY,feeAccountId=other,feeDate="2026-10-18",feeConfirmed=true))).single().event.id}
        import(original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-18","100")).copy(account_id=other))
        assertEquals(1,reviews().single().result.exact.size)
        assertNull(month(event));assertEquals("2026-11-05",bill(event)!!.date)
    }

    @Test fun bulkOneTimePaymentUsesTheListedPeriod()=ledger("2026-10-20") {
        val event=repo.saveEntry(book,draft("2026-10-18",choice=null))
        import(original("2026-10-01","2026-11-20","2026-12-05",row("2026-10-18")))
        val review=repo.previewSinglePayments(book,card,listOf(event))
        assertEquals("2026-12-05",review.changes.single().forecast!!.bills.single().date)
        assertTrue(repo.commitSinglePayments(review))
        assertEquals("2026-11",month(event));assertEquals("2026-12-05",bill(event)!!.date)
    }
}
