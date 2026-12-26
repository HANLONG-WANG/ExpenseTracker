package com.yohaku.expensetracker

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class CardPaymentTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val clock=Clock.fixed(Instant.parse("2026-10-15T00:00:00Z"),ZoneId.of("Asia/Tokyo"))
    private data class Setup(val repo:LedgerRepository,val book:String,val card:String,val bank:String,val category:String) {
        fun draft(amount:String="1000",date:String="2026-10-15",choice:String?="SINGLE",periods:String="")=EntryDraft(accountId=card,categoryId=category,amount=amount,date=date,merchant="買物",cardPaymentChoice=choice,cardPaymentPeriods=periods)
        suspend fun snapshot()=repo.snapshot(repo.dao.book(book)!!).first()
    }
    private suspend fun setup(db:YohakuDatabase):Setup {
        val r=LedgerRepository(db,clock);val b=r.createBook("カード",Currency.JPY)
        val card=r.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        val bank=r.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-10-01")
        val cat=r.saveCategory(b,"生活",EntryKind.EXPENSE,null)
        val v=Setup(r,b,card,bank,cat)
        r.commitFinancialRule(r.previewFinancialRule(b,card,rule(v,FinanceMode.SINGLE)))
        r.commitFinancialRule(r.previewFinancialRule(b,card,rule(v,FinanceMode.INSTALLMENT)))
        return v
    }
    private fun rule(v:Setup,mode:FinanceMode,automatic:Boolean?=null,effective:String="2026-10-01")=FinancialRuleVersion("",v.book,v.card,mode,effective,"Asia/Tokyo",BillingRule(20,true,1,5,v.bank),installment=if(mode==FinanceMode.INSTALLMENT)InstallmentRule(listOf(2,3),InstallmentFeeMethod.TOTAL_AMOUNT,totalFeeMinor=60,principalRemainder=RemainderPlacement.LAST,feeRemainder=RemainderPlacement.LAST,roundingMode="HALF_UP")else null,revolving=if(mode==FinanceMode.REVOLVING)RevolvingRule(automatic=automatic)else null)
    @Test fun sourceDatesAndPaymentModesCreateOneObligationWithoutDuplicatingPurchaseAndAggregateByDebitMonth()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db);val r=v.repo
            val one=r.saveEntry(v.book,v.draft("1000","2026-10-20"))
            val two=r.saveEntry(v.book,v.draft("2000","2026-10-21"))
            val split=r.saveEntry(v.book,v.draft("3000",choice="INSTALLMENT",periods="3"))
            val unknown=r.saveEntry(v.book,v.draft("400",choice=null))
            val f=db.financialDao().graph(v.book).first()!!;val s=v.snapshot();val summary=s.financialAccountSummary(f,v.card,"2026-10-15")
            assertEquals(4,s.events.size);assertEquals(6400L,s.balance(s.accounts.first{it.id==v.card}));assertEquals(6400L,s.monthExpense("2026-10"));assertEquals(20000L,s.balance(s.accounts.first{it.id==v.bank}))
            assertEquals("2026-11-05",f.bills.single{it.planId==f.plans.single{p->p.sourceEventId==one}.id}.date)
            assertEquals("2026-12-05",f.bills.single{it.planId==f.plans.single{p->p.sourceEventId==two}.id}.date)
            assertEquals(2020L,summary.rows.filter{it.bill.date.startsWith("2026-11")}.statementTotals().totalMinor)
            assertEquals(20L,summary.rows.filter{it.bill.date.startsWith("2026-11")}.statementTotals().feeMinor)
            assertEquals(3020L,summary.rows.filter{it.bill.date.startsWith("2026-12")}.statementTotals().totalMinor)
            assertEquals(listOf(unknown),summary.unplanned.map{it.id});assertEquals(3,f.bills.count{it.planId==f.plans.single{p->p.sourceEventId==split}.id})
            assertEquals(3,f.plans.size);assertTrue(f.plans.all{it.origin=="CARD_ENTRY"})
            val batch=r.previewSinglePayments(v.book,v.card,listOf(unknown))
            assertEquals("2026-11-05",batch.changes.single().forecast!!.bills.single().date)
            assertNull(r.dao.event(v.book,unknown)!!.cardPaymentChoice)
            assertTrue(r.commitSinglePayments(batch));assertFalse(r.commitSinglePayments(batch))
            assertEquals("SINGLE",r.dao.event(v.book,unknown)!!.cardPaymentMode)
            val next=db.financialDao().graph(v.book).first()!!
            assertEquals(1,next.plans.count{it.sourceEventId==unknown})
            assertEquals(s.storedPostings,v.snapshot().storedPostings)
        }finally{db.close()}
    }
    @Test fun refundReschedulesItsPurchaseWhenSavedTrashedAndRestored()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db);val r=v.repo
            val purchase=r.saveEntry(v.book,v.draft("757"))
            suspend fun check(due:Long) {
                val state=r.financialReviewState(v.book)
                val plan=state.finance.plans.single{it.sourceEventId==purchase}
                assertEquals(due,state.finance.bills.single{it.planId==plan.id&&it.active}.totalMinor)
                assertFalse(r.financialPredictionStale(state.ledger,state.finance,plan))
            }
            suspend fun refund(minor:Long)=Money(Currency.JPY,minor).let{r.saveRefund(v.book,RefundInput(purchase,it,v.card,it,it,"2026-10-15",true))}
            check(757)
            val refund=refund(200)
            check(557)
            r.deleteEntry(v.book,refund);check(757)
            r.restoreEntry(v.book,refund);check(557)
            refund(557);check(0)
        }finally{db.close()}
    }
    @Test fun movingTheRuleStartSchedulesEarlierPurchasesAndCanBeUndone()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db);val r=v.repo
            val purchase=r.saveEntry(v.book,v.draft("757","2026-09-28"))
            suspend fun reason():String? {
                val state=r.financialReviewState(v.book);val s=state.ledger;val card=s.accounts.first{it.id==v.card}
                return s.debtAttentionItems(card,state.finance,s.financialAccountSummary(state.finance,v.card,"2026-10-15"),"2026-10-15").singleOrNull()?.reason
            }
            suspend fun rule()=db.financialDao().storedRules(v.book,v.card).single{it.mode=="SINGLE"}
            val before=rule()
            assertEquals("CARD_RULE_STARTS_LATER",reason())
            val review=r.previewRuleStart(v.book,v.card,FinanceMode.SINGLE,"2026-09-28")
            assertEquals(listOf("2026-11-05"),review.periods.map{it.date})
            assertTrue(r.commitRuleStart(review));assertFalse(r.commitRuleStart(review))
            // Never checked against a bill: the same version simply starts earlier.
            assertEquals(before.id to before.version,rule().let{it.id to it.version});assertEquals("2026-09-28",rule().effectiveFrom)
            assertNull(reason());assertNotNull(db.financialDao().graph(v.book).first()!!.plans.singleOrNull{it.active&&it.sourceEventId==purchase})
            r.undoLocalReview(v.book,ruleStartScope(v.card),db.fileWorkflowDao().localUndoToken(v.book,ruleStartScope(v.card)).first()!!)
            assertEquals(before,rule());assertEquals("CARD_RULE_STARTS_LATER",reason())
        }finally{db.close()}
    }
    @Test fun statementMethodCorrectionRebuildsOriginalAndComponentKeepsItsPageAndLine()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try{
            val v=setup(db);val r=v.repo
            val event=r.saveEntry(v.book,v.draft("3000"))
            val row=StatementRow(r.id(),"2026-10-15","out",FileMoney("JPY","3000"),"買物",payment=StatementPayment("installment",installment_count=3))
            val location=StatementLocation(r.id(),2,4)
            val source=StatementFile("yohaku.statement",1,r.id(),v.book,v.card,"JPY","2026-10-01","2026-10-31","posted_date",true,"原本",emptyList(),
                listOf(row),StatementInfo(original_period="2026-10",components=listOf(StatementComponent("fee",locations=listOf(location)))))
            val raw=r.json.encodeToString(StatementFile.serializer(),source)
            r.saveStatement(v.book,r.previewStatement(v.book,raw))
            val association=r.previewStatementActions(v.book,source.file_id,listOf(StatementAction.Associate(row.row_id,"$event:settlement")))
            assertEquals(listOf("STATEMENT_COMPONENT_PENDING"),association.impact.current.before.issues)
            assertEquals(association.impact.current.before,association.impact.current.after)
            val review=r.previewStatementActions(v.book,source.file_id,listOf(StatementAction.Method(row.row_id,"$event:settlement","INSTALLMENT",3)))
            assertEquals(3000L,review.impact.current.before.minor);assertEquals(1020L,review.impact.current.after.minor)
            assertEquals(1020L,review.impact.following.after.minor)
            assertEquals(3,review.periods.count{it.second!=null});assertTrue(r.commitStatementActions(review))
            val state=r.financialReviewState(v.book)
            val scope="batch:"+source.file_id
            val token=requireNotNull(db.fileWorkflowDao().localUndoToken(v.book,scope).first())
            val dates=r.localReviewEdits(v.book,scope,token).getValue(ReviewEdit.BILL)
            assertTrue(dates.containsAll(state.finance.bills.filter{it.active}.map{it.date}))
            val bill=state.finance.bills.single{it.active&&it.number==1}
            val link=r.previewStatementActions(v.book,source.file_id,listOf(StatementAction.Component(0,bill.id,null,"20")))
            assertTrue(r.commitStatementActions(link));assertFalse(r.commitStatementActions(link))
            val batch=db.fileWorkflowDao().statement(v.book,source.file_id)!!
            val composition=state.periodComposition(v.card,YearMonth.parse("2026-10"),LocalDate.now(clock),listOf(batch))
            assertEquals(1020L,composition.knownMinor)
            assertFalse("STATEMENT_COMPONENT_PENDING" in composition.unknown)
            val evidence=composition.evidence.single()
            assertTrue(evidence.active);assertEquals(listOf(location),evidence.locations);assertEquals("20",evidence.amount!!.amount)
            assertEquals(raw,batch.originalJson);assertEquals(1,v.snapshot().events.size)
        }finally{db.close()}
    }

    @Test fun explicitMonthMovesOverduePredictionWithoutFeeAndPreservesPurchaseDate()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db)
            val event=v.repo.saveEntry(v.book,v.draft())
            val r=LedgerRepository(db,Clock.fixed(Instant.parse("2026-11-07T00:00:00Z"),ZoneOffset.UTC))
            val source=com.yohaku.expensetracker.data.files.StatementFile("yohaku.statement",1,r.id(),v.book,v.card,"JPY","2026-10-01","2026-10-31","posted_date",true,"照合",emptyList(),emptyList(),
                StatementInfo(original_period="2026-10",closing_date="2026-10-14"))
            val raw=r.json.encodeToString(com.yohaku.expensetracker.data.files.StatementFile.serializer(),source)
            r.saveStatement(v.book,r.previewStatement(v.book,raw))
            val posting=v.snapshot().reconciliationPostings().single()
            assertNull(v.snapshot().statementMoveTarget(source.copy(statement_info=null),posting))
            val review=r.previewStatementActions(v.book,source.file_id,listOf(StatementAction.Move(posting.postingId,"2026-11")))
            assertEquals(1000L,review.impact.current.before.minor);assertEquals(0L,review.impact.current.after.minor)
            assertEquals(0L,review.impact.following.before.minor);assertEquals(1000L,review.impact.following.after.minor)
            assertEquals(19000L,review.impact.banks.single().change.before.minor);assertEquals(20000L,review.impact.banks.single().change.after.minor)
            assertTrue(r.commitStatementActions(review));assertFalse(r.commitStatementActions(review))
            val moved=r.dao.event(v.book,event)!!
            assertEquals("2026-10-15",moved.date);assertEquals("2026-11",moved.cardBillingMonth);assertNull(moved.cardPaymentFeeMinor)
            r.saveEntry(v.book,v.snapshot().editingEntryDraft(moved).copy(note="追記"))
            val bill=db.financialDao().graph(v.book).first()!!.bills.single{it.active}
            assertEquals("2026-12-05",bill.date);assertEquals(0L,bill.feeMinor);assertFalse(bill.confirmed)
            r.commitFinancialBillConfirmation(r.previewFinancialBillConfirmation(v.book,bill.id,KnownBillInput(bill.date,1000,1000,0,v.bank)))
            assertTrue(runCatching{r.moveCardBillingMonth(v.book,event,"2026-12")}.isFailure)
            assertEquals("2026-11",r.dao.event(v.book,event)!!.cardBillingMonth)
        }finally{db.close()}
    }

    @Test fun automaticChoiceRetainsPurchaseRuleAndRechecksRelevantRuleWhenPreviewIsSaved()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db);val r=v.repo
            val first=r.commitFinancialRule(r.previewFinancialRule(v.book,v.card,rule(v,FinanceMode.REVOLVING,false)))!!
            val draft=v.draft(choice="ACCOUNT_RULE")
            val event=r.saveEntry(v.book,draft)
            assertEquals("SINGLE",r.dao.event(v.book,event)!!.cardPaymentMode);assertEquals(first,r.dao.event(v.book,event)!!.cardPaymentRuleId)
            val pending=r.previewEntry(v.book,draft.copy(amount="800"))
            val second=r.commitFinancialRule(r.previewFinancialRule(v.book,v.card,rule(v,FinanceMode.REVOLVING,true)))!!
            assertNull(r.commitEntryReview(v.book,pending))
            r.saveEntry(v.book,draft.copy(id=event,note="補足"))
            assertEquals(first,r.dao.event(v.book,event)!!.cardPaymentRuleId);assertEquals("SINGLE",r.dao.event(v.book,event)!!.cardPaymentMode)
            r.saveEntry(v.book,draft.copy(id=event,cardPaymentRecheck=true))
            assertEquals(second,r.dao.event(v.book,event)!!.cardPaymentRuleId);assertEquals("REVOLVING",r.dao.event(v.book,event)!!.cardPaymentMode)
            val next=r.saveEntry(v.book,draft)
            assertEquals(second,r.dao.event(v.book,next)!!.cardPaymentRuleId);assertEquals("REVOLVING",r.dao.event(v.book,next)!!.cardPaymentMode)
            val explicit=r.saveEntry(v.book,v.draft(choice="INSTALLMENT",periods="2"))
            assertEquals("INSTALLMENT",r.dao.event(v.book,explicit)!!.cardPaymentMode)
            val unsupported=r.saveEntry(v.book,v.draft(choice="INSTALLMENT",periods="4"))
            assertTrue(db.financialDao().plans(v.book,v.card).none{it.active&&it.sourceEventId==unsupported})
            assertTrue(v.snapshot().financialAccountSummary(db.financialDao().graph(v.book).first()!!,v.card,"2026-10-15").unplanned.any{it.id==next})
            r.saveDraft(v.book,draft.copy(cardPaymentChoice="INSTALLMENT",cardPaymentPeriods="3"))
            assertEquals("3",v.snapshot().draft!!.cardPaymentPeriods)
        }finally{db.close()}
    }
    @Test fun correctingOnlyLocalPredictionsPreservesVersionsAndPendingPaymentsDoNotRequireTheSameCashTwice()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db);val r=v.repo;val d=v.draft("3000")
            val source=r.saveEntry(v.book,d)
            val original=db.financialDao().plans(v.book,v.card).single()
            r.saveEntry(v.book,d.copy(id=source,cardPaymentChoice="INSTALLMENT",cardPaymentPeriods="3"))
            val f=db.financialDao().graph(v.book).first()!!
            assertFalse(f.plans.first{it.id==original.id}.active);assertEquals(2,db.financialDao().planRevisions(v.book,original.id).first().size)
            val current=f.plans.single{it.active};val bill=f.bills.first{it.planId==current.id&&it.number==1}
            r.commitFinancialLedger(r.previewRepayment(v.book,FinancialRepaymentInput(v.bank,v.card,Money(Currency.JPY,500),"2026-10-15",Money(Currency.JPY,500),Money(Currency.JPY,480),Money(Currency.JPY,0),Money(Currency.JPY,20),cashOnly=true,allocations=listOf(RepaymentAllocationInput(bill.id,null,480,0,20)))))
            var s=v.snapshot();var summary=s.financialAccountSummary(db.financialDao().graph(v.book).first()!!,v.card,"2026-10-15")
            val row=summary.rows.single{it.bill.id==bill.id}
            assertEquals(1020L,row.outstanding.totalMinor);assertEquals(500L,row.pendingTotalMinor);assertEquals(520L,row.cashRequiredMinor)
            r.commitFinancialBillConfirmation(r.previewFinancialBillConfirmation(v.book,bill.id,KnownBillInput("2026-12-05",1020,1000,20,v.bank)))
            r.saveEntry(v.book,d.copy(id=source,cardPaymentChoice="INSTALLMENT",cardPaymentPeriods="3",amount="3300"))
            assertEquals("2026-12-05",db.financialDao().bill(v.book,bill.id)!!.date)
            s=v.snapshot();summary=s.financialAccountSummary(db.financialDao().graph(v.book).first()!!,v.card,"2026-10-15")
            assertEquals(2040L,summary.rows.filter{it.bill.date.startsWith("2026-12")}.statementTotals().totalMinor)
            assertEquals(3300L,s.balance(s.accounts.first{it.id==v.card}));assertEquals(19500L,s.balance(s.accounts.first{it.id==v.bank}));assertEquals(2,s.events.size)
            assertTrue(r.financialPredictionStale(s,db.financialDao().graph(v.book).first()!!,current))
        }finally{db.close()}
    }
    @Test fun versionNineteenUpgradeKeepsUnknownOldChoicesAndSourcePredictionFailureRollsBackThePurchase()=runBlocking {
        val name="card-payment-upgrade.db";context.deleteDatabase(name)
        var db=Room.databaseBuilder(context,YohakuDatabase::class.java,name).build()
        try {
            var v=setup(db);val oldEvent=v.repo.saveEntry(v.book,v.draft(choice=null))
            db.close();val old=SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE)
            try{val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("room-v19-schema.json").bufferedReader().readText()).getJSONObject("database");old.execSQL("UPDATE room_master_table SET identity_hash=? WHERE id=42",arrayOf(schema.getString("identityHash")));old.execSQL("DROP TABLE IF EXISTS financial_drafts");restoreFixtureDatabase(old,19)}finally{old.close()}
            db=Room.databaseBuilder(context,YohakuDatabase::class.java,name).addMigrations(*ALL_MIGRATIONS).build();v=v.copy(repo=LedgerRepository(db,clock))
            assertNull(v.repo.dao.event(v.book,oldEvent)!!.cardPaymentMode)
            db.openHelper.writableDatabase.execSQL("CREATE TRIGGER reject_card_plan BEFORE INSERT ON financial_plan_revisions BEGIN SELECT RAISE(ABORT,'atomic source plan'); END")
            try{v.repo.saveEntry(v.book,v.draft());fail("transaction must fail")}catch(_:android.database.sqlite.SQLiteException){}
            assertEquals(1,v.snapshot().events.size);assertTrue(db.financialDao().plans(v.book,v.card).isEmpty())
            db.openHelper.writableDatabase.execSQL("DROP TRIGGER reject_card_plan")
            val saved=v.repo.saveEntry(v.book,v.draft(choice="INSTALLMENT",periods="3"))
            db.close();db=Room.databaseBuilder(context,YohakuDatabase::class.java,name).build();v=v.copy(repo=LedgerRepository(db,clock))
            assertEquals(3,v.repo.dao.event(v.book,saved)!!.cardPaymentPeriods);assertEquals(2,v.snapshot().events.size);assertEquals(3,db.financialDao().graph(v.book).first()!!.bills.size)
        }finally{db.close();context.deleteDatabase(name)}
    }
    @Test fun trashingRetiresUnprotectedCardPredictionKeepsConfirmedBillAndRestoreRegenerates()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db);val r=v.repo
            suspend fun graph()=db.financialDao().graph(v.book).first()!!
            val open=r.saveEntry(v.book,v.draft("1000","2026-10-21"))
            val confirmed=r.saveEntry(v.book,v.draft("2000","2026-10-10"))
            val bill=graph().let{f->f.bills.single{it.planId==f.plans.single{p->p.sourceEventId==confirmed}.id}}
            r.commitFinancialBillConfirmation(r.previewFinancialBillConfirmation(v.book,bill.id,KnownBillInput(bill.date,bill.totalMinor,bill.principalMinor,bill.feeMinor,v.bank)))
            val openPlan=graph().plans.single{it.sourceEventId==open}
            r.deleteEntry(v.book,open);r.deleteEntry(v.book,confirmed)
            var f=graph()
            assertFalse(f.plans.single{it.id==openPlan.id}.active);assertTrue(f.bills.none{it.planId==openPlan.id&&it.active})
            assertEquals(open,db.financialDao().planRevisions(v.book,openPlan.id).first().single{it.reason=="SOURCE_TRASHED"}.causeEventId)
            val kept=f.plans.single{it.active&&it.sourceEventId==confirmed};assertTrue(f.bills.single{it.planId==kept.id&&it.active}.confirmed)
            r.restoreEntry(v.book,open)
            f=graph()
            val restored=f.plans.single{it.active&&it.sourceEventId==open}
            assertNotEquals(openPlan.id,restored.id);assertEquals(listOf("2026-12-05" to 1000L),f.bills.filter{it.planId==restored.id&&it.active}.map{it.date to it.totalMinor})
            assertFalse(r.financialPredictionStale(v.snapshot(),f,restored))
        }finally{db.close()}
    }
    @Test fun recurringForecastIsReplacedByMatchingRecordedCardBills()=runBlocking {
        for(choice in listOf("SINGLE","INSTALLMENT","BONUS")) {
            val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
            try {
                val v=setup(db);val r=v.repo
                val single=rule(v,FinanceMode.SINGLE).copy(billing=BillingRule(15,true,1,10,v.bank),bonusPayments=listOf(BonusPaymentWindow(12,1,12,31,3,10)))
                r.commitFinancialRule(r.previewFinancialRule(v.book,v.card,single))
                val recurrence=r.saveRecurrence(v.book,RecurrenceInput("Galaxy Care",v.card,v.category,Money(Currency.JPY,1091),null,false,RecurrenceFrequency.MONTHLY,"2026-12-01",endDate="2026-12-01",cardPaymentChoice=choice,cardPaymentPeriods=if(choice=="INSTALLMENT")3 else null))
                r.ensureOccurrences(v.book,"2026-12")
                val s=v.snapshot();val f=db.financialDao().graph(v.book).first()!!
                val forecast=s.cashTimeline(f,LocalDate.now(clock),LocalDate.parse("2027-04-30")).steps.map{it.item}
                val occurrence=s.occurrences.single{it.recurrenceId==recurrence}
                // The purchase itself is reminded on its own date; the bank-debit forecast is not a reminder.
                r.dao.putBook(r.dao.book(v.book)!!.copy(initialized=true))
                val file=java.io.File(context.cacheDir,"card-reminder-${java.util.UUID.randomUUID()}.preferences_pb")
                val prefs=AppPreferences(context,androidx.datastore.preferences.core.PreferenceDataStoreFactory.create(scope=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+kotlinx.coroutines.Dispatchers.IO),produceFile={file}))
                val reminders=r.reminderItems(prefs).filter{it.bookId==v.book&&it.kind=="RECURRING"}
                assertEquals(listOf("occurrence:${occurrence.id}" to occurrence.scheduledDate),reminders.map{it.key to it.date})
                file.delete()
                val event=r.saveEntry(v.book,s.occurrenceDraft(occurrence,s.recurrences.single{it.id==recurrence}))
                val after=v.snapshot();val next=db.financialDao().graph(v.book).first()!!
                val plan=next.plans.single{it.sourceEventId==event&&it.origin=="CARD_ENTRY"}
                val bills=next.bills.filter{it.planId==plan.id}.sortedBy{it.number}
                assertEquals(forecast.map{it.date},bills.map{it.date})
                assertEquals(forecast.map{it.amountMinor},bills.map{it.totalMinor})
                assertEquals(forecast.map{it.accountId},bills.map{it.paymentAccountId})
                val actual=after.cashTimeline(next,LocalDate.now(clock),LocalDate.parse("2027-04-30")).steps.map{it.item}
                assertTrue(actual.all{it.kind=="BILL"});assertEquals(forecast.map{it.accountDeltaMinor},actual.map{it.accountDeltaMinor})
            }finally{db.close()}
        }
    }
    @Test fun mergingAReceivedPaymentWithAnInstallmentPurchaseKeepsThePurchaseAndItsPlan()=runBlocking {
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        try {
            val v=setup(db);val r=v.repo
            val split=r.saveEntry(v.book,v.draft("3000",choice="INSTALLMENT",periods="3"))
            val salary=r.saveCategory(v.book,"収入",EntryKind.INCOME,null)
            val received=r.saveEntry(v.book,EntryDraft(kind=EntryKind.INCOME,accountId=v.bank,categoryId=salary,amount="3000",date="2026-10-15",merchant="チャージ"))
            val before=db.financialDao().graph(v.book).first()!!;val s=v.snapshot()
            val draft=s.convertedTransferDraft(s.events.single{it.id==received}).let{s.withTransferCounterpart(it,s.transferCounterparts(it).single())}
            val review=r.previewEntry(v.book,draft)
            assertEquals(received,review.change.replaced!!.id)
            assertEquals(split,r.commitEntryReview(v.book,review))
            val after=v.snapshot();val transfer=after.visibleEvents.single()
            assertEquals(EntryKind.TRANSFER.name,transfer.kind);assertEquals("INSTALLMENT",transfer.cardPaymentMode);assertEquals(3,transfer.cardPaymentPeriods);assertEquals("チャージ",transfer.merchant)
            assertNotNull(after.events.single{it.id==received}.deletedAt)
            assertEquals(3000L,after.balance(after.accounts.first{it.id==v.card}));assertEquals(23000L,after.balance(after.accounts.first{it.id==v.bank}))
            val graph=db.financialDao().graph(v.book).first()!!
            assertEquals(before.plans.single{it.active}.id,graph.plans.single{it.active}.id)
            fun bills(f:FinancialGraph)=f.bills.filter{it.active}.sortedBy{it.number}.map{it.date to it.principalMinor}
            assertEquals(bills(before),bills(graph))
        }finally{db.close()}
    }
}
