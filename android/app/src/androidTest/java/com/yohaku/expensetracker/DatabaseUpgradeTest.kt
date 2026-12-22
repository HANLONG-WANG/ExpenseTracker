package com.yohaku.expensetracker

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.merchant.*
import com.yohaku.expensetracker.domain.csv.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.data.command.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseUpgradeTest {

    @Test fun version51KeepsCashAndBatchAppliesOnlyReviewedLegacyPayments()=runBlocking<Unit>{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="legacy-clearing-51.db"
        context.deleteDatabase(name)
        val current=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val r=LedgerRepository(current)
        fun yen(n:Long)=Money(Currency.JPY,n)
        val book=r.createBook("返済",Currency.JPY)
        val bank=r.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,yen(5000),"2026-01-01")
        val card=r.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,yen(3000),"2026-01-01")
        val input=com.yohaku.expensetracker.domain.finance.FinancialRepaymentInput(bank,card,yen(100),"2026-02-01",
            yen(100),yen(100),yen(0),yen(0))
        val pending=r.commitFinancialLedger(r.previewRepayment(book,input.copy(cashOnly=true)))!!
        val confirmed=r.commitFinancialLedger(r.previewRepayment(book,input.copy(date="2026-02-02",platformConfirmed=true,clearingDate="2026-02-03")))!!
        current.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{
            restoreFixtureDatabase(it,51,"com.yohaku.expensetracker.data.db.YohakuDatabase/51.json")
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try{
            val repo=LedgerRepository(db)
            val dao=db.financialDao()
            assertEquals("PLATFORM",dao.repayment(book,confirmed)!!.clearingSource.name)
            assertEquals("2026-02-03",dao.repayment(book,confirmed)!!.platformConfirmationDate)
            val review=repo.previewLegacyClearing(book,card)
            assertEquals(pending,review.rows.single().event.id);assertEquals(yen(100),review.rows.single().principal)
            assertTrue(dao.repayment(book,pending)!!.legacyPending)
            repo.applyLegacyClearing(review)
            assertEquals("DERIVED",dao.repayment(book,pending)!!.clearingSource.name)
            assertTrue(repo.previewLegacyClearing(book,card).rows.isEmpty())
            val s=repo.financialReviewState(book).ledger
            assertEquals(4800L,s.balance(s.accounts.first{it.id==bank}));assertEquals(2800L,s.balance(s.accounts.first{it.id==card}))
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version53StatementSavesNoLongerActAsEntryDefaults()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="entry-defaults-v53.db"
        context.deleteDatabase(name)
        val current=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        var now=java.time.Instant.parse("2026-10-20T00:00:00Z")
        val repo=LedgerRepository(current,object:java.time.Clock(){override fun getZone()=java.time.ZoneOffset.UTC;override fun withZone(zone:java.time.ZoneId)=this;override fun instant()=now})
        val book=repo.createBook("默认账户",Currency.JPY,startDate="2026-10-01")
        val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
        val category=repo.saveCategory(book,"日用",EntryKind.EXPENSE,null)
        val draft=EntryDraft(accountId=bank,categoryId=category,amount="100",date="2026-10-10")
        val manual=repo.saveEntry(book,draft);val chosenAt=repo.snapshot(repo.dao.book(book)!!).first().defaultSaveTimes.getValue(manual)
        now=now.plusSeconds(60);repo.saveEntry(book,draft.copy(id=manual,rateSource="statement"))
        val supplement=repo.saveEntry(book,draft.copy(rateSource="statement"))
        current.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{
            restoreFixtureDatabase(it,53,"com.yohaku.expensetracker.data.db.YohakuDatabase/53.json")
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val s=LedgerRepository(db).let{it.snapshot(it.dao.book(book)!!).first()}
            assertEquals(chosenAt,s.defaultSaveTimes.getValue(manual));assertNull(s.defaultSaveTimes.getValue(supplement))
            // An undo journal written before the re-marking still matches the live revision.
            val journal=CommandUndoJournal(LedgerRepository(db),book)
            val live=journal.snapshot().values.single{(table,row)->table=="revisions"&&row["eventId"]==JsonPrimitive(supplement)}.second
            val change=UndoRowChange("revisions",buildJsonObject{put("bookId",book);put("id",live.getValue("id"))},null,JsonObject(live+("fromTemplate" to JsonPrimitive(0))))
            assertTrue(journal.conflicts(journal.migratedRecord(UndoRecord(emptyList(),emptyList(),emptyList(),listOf(change),version=3,databaseVersion=53))).none{it.type=="revisions"})
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version52KeepsTheLegacyDeclarationAndUndoVersion()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="declaration-v52.db"
        context.deleteDatabase(name)
        val original=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val repo=LedgerRepository(original)
        val book=repo.createBook("照合",Currency.JPY)
        val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        val old=StatementNoActivityEntity(book,bank,"2026-10-01","2026-10-31",10)
        original.fileWorkflowDao().putNoActivity(old)
        original.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{
            restoreFixtureDatabase(it,52,"com.yohaku.expensetracker.data.db.YohakuDatabase/52.json")
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            assertEquals(old,db.fileWorkflowDao().noActivity(book).first().single())
            val key=buildJsonObject{put("bookId",book);put("accountId",bank);put("from",old.from)}
            val after=JsonObject(key+mapOf("to" to JsonPrimitive(old.to),"confirmedAt" to JsonPrimitive(10)))
            val record=UndoRecord(emptyList(),emptyList(),emptyList(),listOf(UndoRowChange("statement_no_activity",key,null,after)),version=3,databaseVersion=52)
            val upgraded=CommandUndoJournal(LedgerRepository(db),book).migratedRecord(record).rows.single().after
            assertEquals(JsonNull,upgraded["mode"]);assertEquals(JsonNull,upgraded["manualSnapshotJson"])
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version50AddsNoActivityAlongsideExistingSkips()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="no-activity-v50.db"
        context.deleteDatabase(name)
        val current=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val repo=LedgerRepository(current)
        val book=repo.createBook("照合",Currency.JPY)
        val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        val skip=StatementReviewSkipEntity(book,bank,"2026-10-31",1)
        current.fileWorkflowDao().putReviewSkips(listOf(skip))
        current.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use {
            restoreFixtureDatabase(it,50,"com.yohaku.expensetracker.data.db.YohakuDatabase/50.json")
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val dao=db.fileWorkflowDao()
            assertEquals(listOf(skip),dao.reviewSkips(book).first())
            assertTrue(dao.noActivity(book).first().isEmpty())
            val row=StatementNoActivityEntity(book,bank,"2026-11-01","2026-11-01",2)
            dao.putNoActivity(row)
            assertEquals(listOf(row),dao.noActivity(book).first())
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version49UndoRestoresOriginalAllocationAndDetectsNewEvidence()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="repayment-v49.db"
        context.deleteDatabase(name)
        val first=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val r=LedgerRepository(first)
        val book=r.createBook("旧充当",Currency.JPY)
        val bank=r.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-01-01")
        val card=r.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,1000),"2026-01-01")
        val plan=checkNotNull(r.commitManualFinancialPlan(r.previewManualFinancialPlan(book,ManualFinancialPlanInput(card,"請求",
            com.yohaku.expensetracker.domain.finance.FinanceMode.SINGLE,listOf(KnownBillInput("2026-02-01",1000,1000,0,bank)),1000,true))))
        val bill=first.financialDao().bills(book,plan).single().id
        val id=checkNotNull(r.commitFinancialLedger(r.previewRepayment(book,com.yohaku.expensetracker.domain.finance.FinancialRepaymentInput(
            bank,card,Money(Currency.JPY,500),"2026-02-01",cashOnly=true,allocations=listOf(com.yohaku.expensetracker.domain.finance.RepaymentAllocationInput(billId=bill))))))
        first.close()
        val table="financial_repayment_allocations"
        val change=SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{old->
            restoreFixtureDatabase(old,49,"com.yohaku.expensetracker.data.db.YohakuDatabase/49.json")
            fun allocation()=old.rawQuery("SELECT * FROM $table WHERE eventId=?",arrayOf(id)).use{cursor->
                check(cursor.moveToFirst())
                buildJsonObject{cursor.columnNames.forEachIndexed{i,key->put(key,when(cursor.getType(i)){
                    android.database.Cursor.FIELD_TYPE_INTEGER->JsonPrimitive(cursor.getLong(i))
                    android.database.Cursor.FIELD_TYPE_NULL->JsonNull
                    else->JsonPrimitive(cursor.getString(i))
                })}}
            }
            val before=allocation()
            old.execSQL("UPDATE $table SET principalMinor=300 WHERE eventId=?",arrayOf(id))
            UndoRowChange(table,buildJsonObject{put("bookId",book);put("id",before.getValue("id"))},before,allocation())
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try{
            val repo=LedgerRepository(db);val journal=CommandUndoJournal(repo,book)
            val run=CommandRun(repo,book,ExecutionContext("2026-02-01","Asia/Tokyo","2027-02-01"))
            val current=run.undoValue("entryDetails",id).jsonObject
            val legacyPayment=JsonObject(current.getValue("repayment").jsonObject-
                setOf("clearingSource","platformConfirmationDate","legacyPending","periodPaymentDate","periodCreditMinor","requestId","requestVersion"))
            val legacy=JsonObject(current+mapOf("repayment" to legacyPayment,"repaymentAllocations" to JsonArray(listOf(change.after))))
            val record=UndoRecord(emptyList(),listOf(UndoGuard("entryDetails",id,legacy)),emptyList(),listOf(change),version=3,databaseVersion=49)
            val upgraded=journal.migratedRecord(record)
            assertEquals(current,upgraded.guards.single().after)
            assertNull(db.financialDao().repaymentAllocations(book,id).single().creditedMinor)
            assertTrue(journal.conflicts(upgraded).isEmpty())
            val sql=db.openHelper.writableDatabase
            sql.execSQL("UPDATE $table SET creditedMinor=300,creditedCurrency='JPY',creditEvidence='later' WHERE eventId=?",arrayOf(id))
            assertTrue(journal.conflicts(upgraded).isNotEmpty())
            sql.execSQL("UPDATE $table SET creditedMinor=NULL,creditedCurrency=NULL,creditEvidence=NULL WHERE eventId=?",arrayOf(id))
            db.withTransaction{journal.restore(CommandRun(repo,book,ExecutionContext("2026-02-01","Asia/Tokyo","2027-02-01"),record))}
            assertNull(db.financialDao().repaymentAllocations(book,id).single().principalMinor)
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version47PlanKeepsOriginalSelectionAndUndo()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="selection-v47.db"
        context.deleteDatabase(name)
        val old=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val repo=LedgerRepository(old)
        val book=repo.createBook("旧方案",Currency.JPY)
        val account=repo.saveAccount(book,"通帳",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-11-01")
        val commands=CommandRepository(repo)
        val input=buildJsonObject{put("account",account);put("type","BANK");put("name","改名");put("currency","JPY");put("openingMinor",1000);put("openingDate","2026-11-01")}
        val plan=CommandPlan("yohaku.command-plan",1,repo.id(),book,commands.registry.catalogDigest,"a".repeat(64),steps=listOf(CommandStep("edit","account.save",1,input)))
        commands.receive(commandClaim(plan),"https://example.test",plan.context_digest)
        val executed=commands.confirm(plan.plan_id,commandChecks(commands.preview(plan.plan_id)))
        val execution=readCommandExecution(executed.executionJson!!)
        old.commandDao().update(executed.copy(executionJson=storeCommandJson(commandJson.encodeToString(execution.copy(undo=execution.undo!!.copy(databaseVersion=47))))))
        old.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{
            restoreFixtureDatabase(it,47,"com.yohaku.expensetracker.data.db.YohakuDatabase/47.json")
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val upgraded=CommandRepository(LedgerRepository(db))
            assertEquals("[]",upgraded.plan(plan.plan_id).excludedStepsJson)
            val undo=upgraded.prepareUndo(plan.plan_id)
            upgraded.confirm(undo.planId,commandChecks(upgraded.preview(undo.planId)))
            assertEquals("通帳",db.dao().account(book,account)!!.name)
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version48JournalSurvivesNewPeriodReceiptTable()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="period-v48.db"
        context.deleteDatabase(name)
        val old=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val repo=LedgerRepository(old)
        val book=repo.createBook("旧方案",Currency.JPY)
        val account=repo.saveAccount(book,"通帳",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-11-01")
        val commands=CommandRepository(repo)
        val input=buildJsonObject{put("account",account);put("type","BANK");put("name","改名");put("currency","JPY");put("openingMinor",1000);put("openingDate","2026-11-01")}
        val plan=CommandPlan("yohaku.command-plan",1,repo.id(),book,commands.registry.catalogDigest,"a".repeat(64),steps=listOf(CommandStep("edit","account.save",1,input)))
        commands.receive(commandClaim(plan),"https://example.test",plan.context_digest)
        val executed=commands.confirm(plan.plan_id,commandChecks(commands.preview(plan.plan_id)))
        val execution=readCommandExecution(executed.executionJson!!)
        old.commandDao().update(executed.copy(executionJson=storeCommandJson(commandJson.encodeToString(execution.copy(undo=execution.undo!!.copy(databaseVersion=48))))))
        old.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{
            restoreFixtureDatabase(it,48,"com.yohaku.expensetracker.data.db.YohakuDatabase/48.json")
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val upgraded=CommandRepository(LedgerRepository(db))
            assertTrue(db.financialDao().graph(book).first()!!.requests.isEmpty())
            val undo=upgraded.prepareUndo(plan.plan_id)
            upgraded.confirm(undo.planId,commandChecks(upgraded.preview(undo.planId)))
            assertEquals("通帳",db.dao().account(book,account)!!.name)
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version46OpeningUndoPreservesNewExternalReading()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="balance-v46.db"
        context.deleteDatabase(name)
        val current=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val r=LedgerRepository(current)
        val b=r.createBook("残高",Currency.JPY)
        val second=r.saveAccount(b,"Other",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-01-01")
        val a=r.saveAccount(b,"Bank",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-01-01")
        current.close()
        val after=SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{old->
            restoreFixtureDatabase(old,46,"com.yohaku.expensetracker.data.db.YohakuDatabase/46.json")
            old.execSQL("UPDATE accounts SET openingMinor=900 WHERE bookId=? AND id=?",arrayOf(b,a))
            old.rawQuery("SELECT * FROM accounts WHERE bookId=? AND id=?",arrayOf(b,a)).use{c->
                check(c.moveToFirst())
                buildJsonObject{c.columnNames.forEachIndexed{i,key->put(key,when(c.getType(i)){
                    android.database.Cursor.FIELD_TYPE_INTEGER->JsonPrimitive(c.getLong(i))
                    android.database.Cursor.FIELD_TYPE_NULL->JsonNull
                    else->JsonPrimitive(c.getString(i))
                })}}
            }
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try{
            val ledger=LedgerRepository(db)
            assertTrue(db.fileWorkflowDao().observations(b).first().isEmpty())
            val account=requireNotNull(ledger.dao.account(b,a))
            ledger.saveBalanceObservation(account,"2026-01-02",ReadingPoint.CLOSE,null,BalanceBasis.FUNDS,Money(Currency.JPY,950),"銀行通帳")
            val related=db.fileWorkflowDao().observations(b).first().single()
            val reading=related.copy(id="other-note",accountId=second)
            db.fileWorkflowDao().insertObservation(reading)
            val key=buildJsonObject{put("bookId",b);put("id",a)}
            val change=UndoRowChange("accounts",key,JsonObject(after+("openingMinor" to JsonPrimitive(1000))),after)
            val usage=buildJsonObject{put("references",buildJsonObject{});put("draftKeys",buildJsonArray{})}
            val record=UndoRecord(emptyList(),listOf(UndoGuard("account",a,encoded(account)),UndoGuard("accountUsage",a,usage)),emptyList(),listOf(change),version=3,databaseVersion=46)
            val journal=CommandUndoJournal(ledger,b)
            val run=CommandRun(ledger,b,ExecutionContext("2026-11-10","Asia/Tokyo","2027-11-10"),record)
            assertTrue(run.undoConflicts(record).any{it.type=="accountUsage" && it.field.contains("balance_observations")})
            db.fileWorkflowDao().deleteObservation(b,related.id)
            assertTrue(run.undoConflicts(record).isEmpty())
            db.withTransaction{journal.restore(run)}
            assertEquals(1000L,ledger.dao.account(b,a)!!.openingMinor)
            assertEquals(reading,db.fileWorkflowDao().observations(b).first().single())
            assertTrue(ledger.accountUsage(b,second).inUse)
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version45OldEntryUndoProtectsActualBillingMonth()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="period-v45.db"
        context.deleteDatabase(name)
        val current=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val ledger=LedgerRepository(current)
        val b=ledger.createBook("締め月",Currency.JPY)
        val card=ledger.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-01-01")
        val cat=ledger.saveCategory(b,"本",EntryKind.EXPENSE,null)
        val id=ledger.saveEntry(b,EntryDraft(accountId=card,categoryId=cat,amount="500",date="2026-10-31",note="before"))
        current.close()
        val change=SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{old->
            restoreFixtureDatabase(old,45,"com.yohaku.expensetracker.data.db.YohakuDatabase/45.json")
            old.execSQL("UPDATE events SET note='after' WHERE id=?",arrayOf(id))
            val after=old.rawQuery("SELECT * FROM events WHERE id=?",arrayOf(id)).use{c->
                check(c.moveToFirst())
                buildJsonObject{c.columnNames.forEachIndexed{i,key->put(key,when(c.getType(i)){
                    android.database.Cursor.FIELD_TYPE_INTEGER->JsonPrimitive(c.getLong(i))
                    android.database.Cursor.FIELD_TYPE_NULL->JsonNull
                    else->JsonPrimitive(c.getString(i))
                })}}
            }
            UndoRowChange("events",buildJsonObject{put("bookId",b);put("id",id)},JsonObject(after+("note" to JsonPrimitive("before"))),after)
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try{
            val r=LedgerRepository(db)
            val event=r.dao.event(b,id)!!
            assertNull(event.cardBillingMonth)
            val prior=UndoGuard("entry",id,JsonObject(encoded(event).jsonObject-"cardBillingMonth"))
            val record=UndoRecord(emptyList(),listOf(prior),emptyList(),listOf(change),version=3,databaseVersion=45)
            val run=CommandRun(r,b,ExecutionContext("2026-11-10","Asia/Tokyo","2027-11-10"),record)
            assertTrue(run.undoConflicts(record).isEmpty())
            val journal=CommandUndoJournal(r,b)
            r.dao.putEvent(event.copy(cardBillingMonth="2026-11"))
            assertTrue(journal.conflicts(journal.migratedRecord(record)).any{it.field=="cardBillingMonth"})
            r.dao.putEvent(event)
            db.withTransaction{journal.restore(run)}
            assertEquals("before",r.dao.event(b,id)!!.note)
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version43PaymentKeepsUnknownsAndRestoresItsPreUpgradeEdit()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="payment-v43.db"
        context.deleteDatabase(name)
        val current=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val repo=LedgerRepository(current)
        val book=repo.createBook("旧付款",Currency.JPY)
        val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,80000),"2026-01-01")
        val card=repo.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,50000),"2026-01-01")
        val id=checkNotNull(repo.commitFinancialLedger(repo.previewRepayment(book,com.yohaku.expensetracker.domain.finance.FinancialRepaymentInput(
            bank,card,Money(Currency.JPY,50120),"2026-11-01",principal=Money(Currency.JPY,50000)))))
        current.close()
        val change=SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{old->
            restoreFixtureDatabase(old,43,"com.yohaku.expensetracker.data.db.YohakuDatabase/43.json")
            fun payment()=old.rawQuery("SELECT * FROM financial_repayments WHERE eventId=?",arrayOf(id)).use{cursor->
                check(cursor.moveToFirst())
                buildJsonObject {
                    cursor.columnNames.forEachIndexed{i,key->put(key,when(cursor.getType(i)){
                        android.database.Cursor.FIELD_TYPE_INTEGER->JsonPrimitive(cursor.getLong(i))
                        android.database.Cursor.FIELD_TYPE_NULL->JsonNull
                        else->JsonPrimitive(cursor.getString(i))
                    })}
                }
            }
            val before=payment()
            old.execSQL("UPDATE financial_repayments SET paymentType='PARTIAL' WHERE eventId=?",arrayOf(id))
            UndoRowChange("financial_repayments",buildJsonObject{put("bookId",book);put("eventId",id)},before,payment())
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val ledger=LedgerRepository(db)
            val journal=CommandUndoJournal(ledger,book)
            val run=CommandRun(ledger,book,ExecutionContext("2026-11-10","Asia/Tokyo","2027-11-10"))
            val details=run.undoValue("entryDetails",id).jsonObject
            val newColumns=setOf("unexplainedMinor","unexplainedCurrency","explainedInSourceMinor","paymentEvidence")
            val previousDetails=JsonObject(details+("repayment" to JsonObject(details.getValue("repayment").jsonObject-newColumns)))
            val relationType="finance:financial_repayments"
            val relations=run.undoValue(relationType,id).jsonObject
            val oldRelations=JsonObject(relations+("financial_repayments" to JsonArray(listOf(change.after))))
            val guards=listOf(UndoGuard("entryDetails",id,previousDetails),UndoGuard(relationType,id,oldRelations))
            val old=UndoRecord(emptyList(),guards,emptyList(),listOf(change),version=3,databaseVersion=43)
            val migrated=journal.migratedRecord(old)
            assertEquals(details,migrated.guards.first().after)
            assertEquals(relations,migrated.guards.last().after)
            assertNull(db.financialDao().repayment(book,id)!!.unexplainedMinor)
            assertTrue(journal.conflicts(migrated).isEmpty())
            db.openHelper.writableDatabase.execSQL("UPDATE financial_repayments SET paymentEvidence='new receipt' WHERE eventId=?",arrayOf(id))
            assertTrue(journal.conflicts(migrated).any{it.field=="paymentEvidence"})
            db.openHelper.writableDatabase.execSQL("UPDATE financial_repayments SET paymentEvidence=NULL WHERE eventId=?",arrayOf(id))
            db.withTransaction{journal.restore(CommandRun(ledger,book,ExecutionContext("2026-11-10","Asia/Tokyo","2027-11-10"),old))}
            assertEquals("NORMAL",db.financialDao().repayment(book,id)!!.paymentType)
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version42CardDefaultsAndPreUpgradeAccountUndo()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="account-default-v42.db";context.deleteDatabase(name)
        val current=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        current.dao().putBook(BookEntity("b","Before","JPY","2026-01-01"))
        current.dao().putAccount(AccountEntity("b","bank","Bank","BANK","JPY",1000,"2026-01-01"))
        current.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{old->
            restoreFixtureDatabase(old,42,"com.yohaku.expensetracker.data.db.YohakuDatabase/42.json")
            old.execSQL("INSERT INTO accounts(bookId,id,name,type,currency,openingMinor,openingDate,active) VALUES ('b','card','Before','CREDIT','JPY',0,'2026-01-01',1)")
            old.execSQL("UPDATE accounts SET name='After' WHERE bookId='b' AND id='card'")
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val repo=LedgerRepository(db)
            assertEquals("SINGLE",repo.dao.account("b","card")!!.defaultCardPayment)
            assertNull(repo.dao.account("b","bank")!!.defaultCardPayment)
            assertTrue(repo.dao.account("b","bank")!!.statementReminderEnabled)
            val journal=CommandUndoJournal(repo,"b")
            val after=commandJson.parseToJsonElement("""{"bookId":"b","id":"card","name":"After","type":"CREDIT","currency":"JPY","openingMinor":0,"openingDate":"2026-01-01","active":1}""").jsonObject
            val before=JsonObject(after+("name" to JsonPrimitive("Before")))
            val key=JsonObject(after.filterKeys{it in setOf("bookId","id")})
            val guard=UndoGuard("account","card",JsonObject(after+("active" to JsonPrimitive(true))))
            val record=UndoRecord(emptyList(),listOf(guard),emptyList(),listOf(UndoRowChange("accounts",key,before,after)),version=3,databaseVersion=42)
            val migrated=journal.migratedRecord(record)
            assertTrue(journal.conflicts(migrated).isEmpty())
            val card=repo.dao.account("b","card")!!
            assertEquals(encoded(card),migrated.guards.single().after)
            repo.dao.setStatementReminder("b","card",false)
            assertTrue(journal.conflicts(migrated).any{it.field=="statementReminderEnabled"})
            repo.dao.putAccount(card.copy(defaultCardPayment="ACCOUNT_RULE"))
            assertTrue(journal.conflicts(migrated).any{it.field=="defaultCardPayment"})
            repo.dao.putAccount(card)
            db.withTransaction{journal.restore(CommandRun(repo,"b",ExecutionContext("2026-11-10","Asia/Tokyo","2027-11-10"),record))}
            assertEquals(card.copy(name="Before"),repo.dao.account("b","card"))
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version39BackfillsOriginalCsvKeysAndUpgradesUndoExpectations()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val current=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val sources=try {
            val repo=LedgerRepository(current)
            val book=repo.createBook("CSV source",Currency.CNY,startDate="2026-01-01")
            val account=repo.saveAccount(book,"Cash",AccountType.CASH,Currency.CNY,Money(Currency.CNY,100000),"2026-01-01")
            val document=CsvParser.read("日期,金额,类别,商户,备注\n2026/10/01,-12.34,Food,喫茶,原始备注\n2026/10/02,56.78,Income,返金,第二行".toByteArray())
            val settings=CsvParser.guess(document).copy(accountId=account,rule="SIGN",dateFormat="yyyy/MM/dd",noteAsMerchant=false,columns=mapOf("date" to 0,"amount" to 1,"category" to 2,"merchant" to 3,"note" to 4))
            repo.importCsv(book,"source.csv","hash",document,settings,emptyMap(),repo.csvPreview(book,document,settings,emptyMap()))
            current.openHelper.readableDatabase.query("SELECT c.sourceMatchKey,r.afterJson FROM csv_batch_events c JOIN revisions r ON r.bookId=c.bookId AND r.eventId=c.eventId AND r.version=1").use{c->buildList{while(c.moveToNext())add(c.getString(0) to c.getString(1))}}
        }finally{current.close()}
        assertEquals(2,sources.size)
        val name="csv-source-upgrade-v39.db";context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null).use{old->
            merchantV39Fixture(old)
            old.execSQL("INSERT INTO csv_batches (bookId,id,fileName,sha256,createdAt,rowCount,importedCount,skippedCount,accountId) VALUES ('b','csv','source.csv','hash',1,3,3,0,'bank')")
            for(index in 0..2) {
                val id="csv-$index"
                old.execSQL("INSERT INTO events (bookId,id,kind,accountId,categoryId,amountMinor,currency,baseMinor,date,merchant,note,historicalIncluded,revision) VALUES ('b',?,'EXPENSE','bank',NULL,9999,'JPY',9999,'2026-11-01','Changed','edited note',0,2)",arrayOf(id))
                old.execSQL("INSERT INTO csv_batch_events (bookId,eventId,batchId) VALUES ('b',?,'csv')",arrayOf(id))
                if(index<2)old.execSQL("INSERT INTO revisions (bookId,id,eventId,version,timestamp,afterJson) VALUES ('b',?,?,1,1,?)",arrayOf("r-$index",id,sources[index].second))
            }
        }
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val repo=LedgerRepository(db);val sql=db.openHelper.writableDatabase
            sql.query("SELECT eventId,sourceMatchKey FROM csv_batch_events WHERE batchId='csv' ORDER BY eventId").use{c->
                for(index in 0..2){assertTrue(c.moveToNext());if(index<2)assertEquals(sources[index].first,c.getString(1))else assertTrue(c.isNull(1))}
            }
            val journal=CommandUndoJournal(repo,"b")
            val row=buildJsonObject{put("bookId","b");put("eventId","csv-0");put("batchId","csv")}
            val oldRecord=UndoRecord(emptyList(),emptyList(),emptyList(),rows=listOf(UndoRowChange("csv_batch_events",buildJsonObject{put("bookId","b");put("eventId","csv-0")},null,row)),version=3,databaseVersion=39)
            val migrated=journal.migratedRecord(oldRecord)
            assertEquals(JsonPrimitive(sources[0].first),migrated.rows.single().after["sourceMatchKey"])
            assertTrue(journal.conflicts(migrated).toString(),journal.conflicts(migrated).isEmpty())
            sql.execSQL("UPDATE csv_batch_events SET sourceMatchKey='changed later' WHERE eventId='csv-0'")
            assertTrue(journal.conflicts(migrated).any{it.field=="sourceMatchKey"})
            sql.execSQL("UPDATE csv_batch_events SET sourceMatchKey=? WHERE eventId='csv-0'",arrayOf(sources[0].first))
            db.withTransaction { journal.restore(CommandRun(repo,"b",ExecutionContext("2026-11-10","Asia/Tokyo","2027-11-10"),migrated)) }
            sql.query("SELECT COUNT(*) FROM csv_batch_events WHERE eventId='csv-0'").use{it.moveToFirst();assertEquals(0,it.getInt(0))}
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version39AddsHistoryAndCleanupWithAtomicHistoryAndBookPurge()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-merchants-39-40.db";context.deleteDatabase(name)
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("com.yohaku.expensetracker.data.db.YohakuDatabase/39.json").bufferedReader().readText()).getJSONObject("database")
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i);val table=entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length()?:0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
            }
            val queries=schema.getJSONArray("setupQueries")
            for(i in 0 until queries.length())old.execSQL(queries.getString(i))
            old.execSQL("INSERT INTO books (id,name,currency,startDate,theme,language,initialized,budgetMinor,setupStep,archived,deletedAt) VALUES ('b','Existing','JPY','2026-01-01','journal','ja',1,NULL,4,0,NULL)")
            old.execSQL("INSERT INTO accounts (bookId,id,name,type,currency,openingMinor,openingDate,active) VALUES ('b','bank','Bank','BANK','JPY',1000,'2026-01-01',1)")
            old.execSQL("INSERT INTO events (bookId,id,kind,accountId,categoryId,amountMinor,currency,baseMinor,date,merchant,note,historicalIncluded,revision) VALUES ('b','e','EXPENSE','bank',NULL,100,'JPY',100,'2026-01-01','Coffee','',0,1)")
            old.execSQL("INSERT INTO merchants (bookId,id,name,note,active) VALUES ('b','m','Coffee','old note',0)")
            old.execSQL("INSERT INTO csv_batches (bookId,id,fileName,sha256,createdAt,rowCount,importedCount,skippedCount,accountId,undoGroupId) VALUES ('b','batch','input.csv','hash',1,1,1,0,'bank',NULL)")
            old.execSQL("INSERT INTO csv_batch_events (bookId,eventId,batchId) VALUES ('b','e','batch')")
            old.version=39
        }finally{old.close()}
        // Same migration entry point as prepareRestore's staged database copy.
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val repo=LedgerRepository(db);val dao=db.merchantHistoryDao()
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version)
            assertEquals(100L,repo.dao.event("b","e")!!.amountMinor)
            assertEquals("Coffee",repo.dao.event("b","e")!!.merchant)
            assertEquals("m",repo.dao.eventMerchant("b","e")!!.merchantId)
            assertFalse(repo.dao.merchant("b","m")!!.active)
            db.openHelper.readableDatabase.query("SELECT sourceMatchKey FROM csv_batch_events").use{assertTrue(it.moveToFirst());assertTrue(it.isNull(0))}
            assertEquals(1,dao.page("b",10).size)
            val operation=MerchantOperationEntity("b","operation",System.currentTimeMillis()+1000,MerchantOperationType.RENAME,MerchantOperationSource.LOCAL,
                sourceMerchantId="m",sourceMerchantName="Coffee",targetMerchantId="m",targetMerchantName="Tea",
                sourceBefore=MerchantProfile("Coffee","old note",false),sourceAfter=MerchantProfile("Tea","old note",false),
                counts=MerchantImpactCounts(affectedRecords=1,renamedRecords=1))
            val impact=MerchantOperationImpactEntity("b",operation.id,MerchantObjectType.EVENT,"e","Coffee","Tea","m","m")
            db.withTransaction {
                assertFalse(repo.writeMerchantOperationInTransaction(operation,listOf(impact),changed=false))
            }
            assertEquals(1,dao.page("b",10).size)
            val failed=runCatching { db.withTransaction {
                repo.dao.putEvent(repo.dao.event("b","e")!!.copy(merchant="Tea"))
                repo.writeMerchantOperationInTransaction(operation,listOf(impact),changed=true)
                error("Rollback business and history together")
            } }
            assertTrue(failed.isFailure);assertEquals(1,dao.page("b",10).size);assertTrue(dao.impacts("b",operation.id,10).isEmpty())
            assertEquals("Coffee",repo.dao.event("b","e")!!.merchant)
            db.withTransaction { repo.writeMerchantOperationInTransaction(operation,listOf(impact),changed=true) }
            assertEquals(operation,dao.page("b",1).single());assertEquals(MerchantOperationType.HISTORY_CLEANUP,dao.page("b",1,1).single().type)
            // Merchant history includes cleanup rows matched through their impact IDs, even
            // when the operation itself has no single source/target merchant.
            val related=dao.forMerchant("b","m",10)
            assertEquals(listOf(operation,dao.page("b",1,1).single()),related)
            assertEquals(MerchantOperationType.HISTORY_CLEANUP,related.last().type)
            assertEquals(operation,dao.forObject("b",MerchantObjectType.EVENT,"e",10).first())
            assertEquals(impact,dao.impacts("b",operation.id,10).single())
            db.withTransaction {
                repo.dao.clearEventMerchant("b","e")
                db.openHelper.writableDatabase.execSQL("DELETE FROM events WHERE bookId='b' AND id='e'")
                repo.dao.deleteMerchant("b","m")
            }
            assertEquals(operation,dao.forObject("b",MerchantObjectType.EVENT,"e",10).first())
            assertEquals(related,dao.forMerchant("b","m",10))
            val other=repo.createBook("Other",com.yohaku.expensetracker.domain.model.Currency.JPY)
            db.withTransaction { repo.writeMerchantOperationInTransaction(operation.copy(bookId=other),listOf(impact.copy(bookId=other)),true) }
            assertTrue(repo.commitBookOperation(repo.previewBookOperation("b",BookOperation.TRASH)))
            assertTrue(repo.commitBookOperation(repo.previewBookOperation("b",BookOperation.PURGE)))
            assertTrue(dao.page("b",10).isEmpty());assertTrue(dao.impacts("b",operation.id,10).isEmpty())
            assertEquals(1,dao.page(other,10).size);assertEquals(1,dao.impacts(other,operation.id,10).size)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version39OrganizesHistoryAndRetainsPendingPlaces()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="merchant-cleanup-v39.db";context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null).use{merchantV39Fixture(it)}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            assertMerchantV40Fixture(db)
            val repo=LedgerRepository(db);val s=repo.snapshot(repo.dao.book("b")!!).first()
            assertEquals(900L,s.balance(s.accounts.single()))
            assertEquals(1,s.recordedPlaces("Ｃａｆｅ").size)
            val count=db.merchantHistoryDao().impacts("b","merchant-history-v40",100).size
            repo.saveEntry("b",s.editingEntryDraft(s.events.single{it.id=="e"}).copy(note="ordinary save"))
            val after=repo.snapshot(repo.dao.book("b")!!).first()
            assertEquals(s.eventPlaces,after.eventPlaces)
            assertEquals(count,db.merchantHistoryDao().impacts("b","merchant-history-v40",100).size)
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version38AddsBudgetExclusionDefaultFalseToEventsAndTemplates()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-budget-38-39.db";context.deleteDatabase(name)
        val initial=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        val repo=LedgerRepository(initial)
        val book=repo.createBook("Existing",com.yohaku.expensetracker.domain.model.Currency.JPY)
        val account=repo.saveAccount(book,"Bank",com.yohaku.expensetracker.domain.model.AccountType.BANK,com.yohaku.expensetracker.domain.model.Currency.JPY,com.yohaku.expensetracker.domain.model.Money(com.yohaku.expensetracker.domain.model.Currency.JPY,1000),"2026-01-01")
        val category=repo.saveCategory(book,"Food",com.yohaku.expensetracker.domain.model.EntryKind.EXPENSE,null)
        val event=repo.saveEntry(book,com.yohaku.expensetracker.domain.model.EntryDraft(accountId=account,categoryId=category,amount="100"))
        initial.dao().putTemplate(EntryTemplateEntity(book,"t","Meal","EXPENSE",category,account,"JPY",createdAt=1))
        initial.close()
        val old=SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE)
        try {
            restoreFixtureDatabase(old,38,"com.yohaku.expensetracker.data.db.YohakuDatabase/38.json")
        }finally{old.close()}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val snapshot=LedgerRepository(db).snapshot(db.dao().book(book)!!).first()
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version)
            assertEquals(event,snapshot.events.single().id);assertEquals(100L,snapshot.events.single().amountMinor)
            assertFalse(snapshot.events.single().budgetExcluded);assertFalse(snapshot.templates.single().budgetExcluded)
            db.dao().putEvent(snapshot.events.single().copy(budgetExcluded=true))
            db.dao().putTemplate(snapshot.templates.single().copy(budgetExcluded=true))
            val updated=LedgerRepository(db).snapshot(db.dao().book(book)!!).first()
            assertTrue(updated.events.single().budgetExcluded);assertTrue(updated.templates.single().budgetExcluded)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version37AddsMonthlyPlanAndReviewWithoutChangingExistingRows()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-monthly-37-38.db";context.deleteDatabase(name)
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("com.yohaku.expensetracker.data.db.YohakuDatabase/37.json").bufferedReader().readText()).getJSONObject("database")
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i);val table=entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length()?:0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
            }
            val queries=schema.getJSONArray("setupQueries")
            for(i in 0 until queries.length())old.execSQL(queries.getString(i))
            old.execSQL("INSERT INTO books (id,name,currency,startDate,theme,language,initialized,budgetMinor,setupStep,archived,deletedAt) VALUES ('monthly-book','Existing','JPY','2026-01-01','journal','ja',1,50000,4,0,NULL)")
            old.execSQL("INSERT INTO command_plans (planId,bookId,localId,origin,taskId,resultId,resultVersion,sha256,sourceKey,planJson,contextDigest,status,checksJson,createdAt) VALUES ('p','monthly-book','local','https://example.test','task','result',1,'sha','source','{}','digest','PENDING','[]',1)")
            old.version=37
        }finally{old.close()}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version)
            assertEquals("Existing",db.dao().book("monthly-book")!!.name);assertEquals(50000L,db.dao().book("monthly-book")!!.budgetMinor)
            assertEquals("PENDING",db.commandDao().plan("p")!!.status)
            assertNull(db.monthlyDao().plan("monthly-book"));assertTrue(db.monthlyDao().history("monthly-book").first().isEmpty())
            val plan=com.yohaku.expensetracker.data.command.MonthlyPlanEntity("monthly-book","原文を保存")
            val review=com.yohaku.expensetracker.data.command.MonthlyReviewEntity("monthly-book","2026-10","submission","{}",2,"p")
            db.monthlyDao().savePlan(plan);db.monthlyDao().insert(review)
            assertEquals(plan,db.monthlyDao().plan("monthly-book"));assertEquals(review,db.monthlyDao().review("monthly-book","2026-10"))
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version36AddsUndoIdentityAndPreservesExecutedPlan()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-command-36-37.db";context.deleteDatabase(name)
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        val execution="""{"outputs":{},"generatedIds":{}}"""
        try {
            val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("com.yohaku.expensetracker.data.db.YohakuDatabase/36.json").bufferedReader().readText()).getJSONObject("database")
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i);val table=entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length()?:0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
            }
            val queries=schema.getJSONArray("setupQueries")
            for(i in 0 until queries.length())old.execSQL(queries.getString(i))
            old.execSQL("INSERT INTO command_plans (planId,bookId,localId,origin,taskId,resultId,resultVersion,sha256,sourceKey,planJson,contextDigest,status,checksJson,createdAt,executedAt,executionJson) VALUES ('p','b','local','https://example.test','task','result',1,'sha','source','{}','digest','EXECUTED','[]',1,2,?)",arrayOf(execution))
            old.execSQL("INSERT INTO cloud_imports (importKey,localId,taskId,resultId,resultVersion,sha256,localRef,importedAt) VALUES ('source','local','task','result',1,'sha','p',2)")
            old.version=36
        }finally{old.close()}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version)
            val row=db.commandDao().plan("p")!!
            assertEquals("EXECUTED",row.status);assertEquals(2L,row.executedAt);assertEquals(execution,row.executionJson)
            assertNull(row.undoOf);assertNull(row.undoneAt);assertNotNull(db.cloudDao().imported("source"))
            val commands=com.yohaku.expensetracker.data.command.CommandRepository(LedgerRepository(db))
            assertFalse(commands.undoAvailability(row).available)
            val compressed=row.copy(executionJson=com.yohaku.expensetracker.data.command.storeCommandJson(execution))
            assertFalse(commands.undoAvailability(compressed).available)
            assertEquals(com.yohaku.expensetracker.data.command.readCommandExecution(execution),
                com.yohaku.expensetracker.data.command.readCommandExecution(compressed.executionJson!!))
            val inverse=row.copy(planId="undo",sourceKey="local-undo:p",status="PENDING",undoOf="p",executedAt=null)
            db.commandDao().insert(inverse);assertEquals(inverse,db.commandDao().undoFor("p"))
            db.commandDao().update(row.copy(status="UNDONE",undoneAt=3))
            assertEquals(3L,db.commandDao().plan("p")!!.undoneAt)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version35AddsCommandTablesAndPreservesExistingCloudTask()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-command-35-36.db";context.deleteDatabase(name)
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("com.yohaku.expensetracker.data.db.YohakuDatabase/35.json").bufferedReader().readText()).getJSONObject("database")
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i);val table=entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length()?:0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
            }
            val queries=schema.getJSONArray("setupQueries")
            for(i in 0 until queries.length())old.execSQL(queries.getString(i))
            old.execSQL("INSERT INTO books (id,name,currency,startDate,theme,language,initialized,budgetMinor,setupStep,archived,deletedAt) VALUES ('b','Existing','JPY','2026-01-01','journal','ja',1,NULL,4,0,NULL)")
            old.execSQL("INSERT INTO cloud_tasks (localId,bookId,type,title,accountId,bundleId,origin,idempotencyKey,requestJson,taskId,stage,remoteStatus,inputRevision,remoteJson,lastError,createdAt,updatedAt,attempts) VALUES ('task','b','general','Old',NULL,NULL,'https://example.test','key','{}',NULL,'PREPARED',NULL,NULL,NULL,NULL,1,1,0)")
            old.version=35
        }finally{old.close()}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version)
            assertEquals("Existing",db.dao().book("b")!!.name)
            assertEquals("analysis",db.cloudDao().task("task")!!.purpose)
            assertTrue(db.commandDao().history("b").first().isEmpty())
            val plan=com.yohaku.expensetracker.data.command.CommandPlanEntity("p","b","task","https://example.test","remote","result",1,"sha","source","{}","digest",createdAt=2)
            db.commandDao().insert(plan);assertEquals(plan,db.commandDao().plan("p"))
            val effect=com.yohaku.expensetracker.data.command.CommandEffectEntity("e","p","s","post-commit","{}")
            db.commandDao().enqueue(effect);assertEquals(listOf(effect),db.commandDao().pendingEffects())
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun versions33And34RestoreThroughBackupDatabaseWithExistingData()=runBlocking {
        for(version in listOf(33,34)) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-places-$version-35.db";context.deleteDatabase(name)
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("com.yohaku.expensetracker.data.db.YohakuDatabase/$version.json").bufferedReader().readText()).getJSONObject("database")
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i);val table=entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",table))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length()?:0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
            }
            val queries=schema.getJSONArray("setupQueries")
            for(i in 0 until queries.length())old.execSQL(queries.getString(i))
            old.execSQL("INSERT INTO books (id,name,currency,startDate,theme,language,initialized,budgetMinor,setupStep,archived,deletedAt) VALUES ('b','Existing','JPY','2026-01-01','journal','ja',1,10000,4,0,NULL)")
            old.execSQL("INSERT INTO accounts (bookId,id,name,type,currency,openingMinor,openingDate,active) VALUES ('b','bank','銀行','BANK','JPY',50000,'2026-01-01',1)")
            old.execSQL("INSERT INTO categories (bookId,id,name,kind,parentId,favorite,active,icon) VALUES ('b','food','食費','EXPENSE',NULL,0,1,NULL)")
            old.execSQL("INSERT INTO recurrences (bookId,id,name,accountId,categoryId,currency,amountMinor,baseMinor,estimated,frequency,anchorDate,endDate,active,activityId) VALUES ('b','r','家賃','bank','food','JPY',2000,2000,0,'MONTHLY','2026-10-01',NULL,1,NULL)")
            old.execSQL("INSERT INTO events (bookId,id,kind,accountId,categoryId,amountMinor,currency,baseMinor,date,merchant,note,historicalIncluded,revision) VALUES ('b','e','EXPENSE','bank','food',500,'JPY',500,'2026-10-01','原名','旧记录',0,1)")
            old.version=version
        }finally{old.close()}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            val repo=LedgerRepository(db)
            val book=db.dao().book("b")!!;val s=repo.snapshot(book).first();val rule=s.recurrences.single()
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version);assertEquals("Existing",book.name)
            assertEquals(50000L,s.accounts.single().openingMinor);assertEquals(2000L,rule.amountMinor)
            assertEquals("",rule.merchant);assertEquals("",rule.note);assertNull(rule.merchantId);assertNull(rule.cardPaymentChoice);assertNull(rule.cardPaymentPeriods)
            assertEquals("原名",s.events.single().merchant);assertEquals(500L,s.events.single().amountMinor)
            assertTrue(s.eventPlaces.isEmpty())
            assertTrue(s.templates.isEmpty())
            db.dao().putTemplate(EntryTemplateEntity("b","t","水","EXPENSE","food","bank","JPY",createdAt=1))
            assertEquals("t",db.dao().templates("b").single().id)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
        }
    }

    @Test fun version32KeepsLimitRecoveryOnPaymentDay()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-credit-options-32-33.db";context.deleteDatabase(name)
        var db=Room.databaseBuilder(context,YohakuDatabase::class.java,name).build()
        try {
            val repo=LedgerRepository(db);val book=repo.createBook("カード",com.yohaku.expensetracker.domain.model.Currency.JPY)
            val card=repo.saveAccount(book,"カード",com.yohaku.expensetracker.domain.model.AccountType.CREDIT,com.yohaku.expensetracker.domain.model.Currency.JPY,com.yohaku.expensetracker.domain.model.Money(com.yohaku.expensetracker.domain.model.Currency.JPY,0),"2026-01-01")
            db.creditLimitDao().insertConfig(CreditLimitConfigEntity(book,"limit",card,1,"2026-01-01","JPY",10000,null,null,"TOTAL_ONLY",null,"2026-01-01",0,null,null,"{\"movements\":[]}","PAYMENT_DATE","PRINCIPAL_ONLY","TRANSACTION_DATE","Asia/Tokyo",0))
            db.close()
            val old=SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE)
            try {restoreFixtureDatabase(old,32)}finally{old.close()}
            db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
            val config=db.creditLimitDao().graph(book).first()!!.configs.single()
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version);assertEquals(0,config.recoveryDelayDays);assertEquals("PAYMENT_DATE",config.recovery)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }

    @Test fun version31BackfillsCategoryIcons()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-icons-31-32.db"
        context.deleteDatabase(name)
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("room-v31-schema.json").bufferedReader().readText()).getJSONObject("database")
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i)
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length()?:0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
            }
            val queries=schema.getJSONArray("setupQueries")
            for(i in 0 until queries.length())old.execSQL(queries.getString(i))
            old.execSQL("INSERT INTO books (id,name,currency,startDate,theme,language,initialized,budgetMinor,setupStep,archived,deletedAt) VALUES ('csv-book','Existing','JPY','2024-01-01','journal','ja',1,1000,4,0,NULL)")
            old.execSQL("INSERT INTO categories (bookId,id,name,kind,parentId,favorite,active) VALUES ('csv-book','coffee','咖啡','EXPENSE',NULL,0,1),('csv-book','misc','生活杂项','EXPENSE',NULL,0,1),('csv-book','transport','交通','EXPENSE',NULL,0,1),('csv-book','train','电车','EXPENSE','transport',0,1),('csv-book','unmatched','未命名','EXPENSE',NULL,0,1)")
            old.version=31
        }finally{old.close()}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            assertEquals("Existing",db.dao().book("csv-book")!!.name)
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version)
            assertEquals("coffee",db.dao().category("csv-book","coffee")!!.icon)
            assertEquals("category",db.dao().category("csv-book","misc")!!.icon)
            assertEquals("train",db.dao().category("csv-book","transport")!!.icon)
            assertNull(db.dao().category("csv-book","train")!!.icon)
            assertNull(db.dao().category("csv-book","unmatched")!!.icon)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }
    @Test fun version29AddsCsvTablesAndKeepsExistingLedger()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="upgrade-csv-29-30.db"
        context.deleteDatabase(name)
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("room-v29-schema.json").bufferedReader().readText()).getJSONObject("database")
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i)
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length()?:0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
            }
            val queries=schema.getJSONArray("setupQueries")
            for(i in 0 until queries.length())old.execSQL(queries.getString(i))
            old.execSQL("INSERT INTO books (id,name,currency,startDate,theme,language,initialized,budgetMinor,setupStep,archived,deletedAt) VALUES ('csv-book','Existing','JPY','2024-01-01','journal','ja',1,1000,4,0,NULL)")
            old.version=29
        }finally{old.close()}
        val db=com.yohaku.expensetracker.data.backup.openYohakuDatabase(context,name)
        try {
            assertEquals("Existing",db.dao().book("csv-book")!!.name)
            assertEquals(DATABASE_VERSION,db.openHelper.readableDatabase.version)
            assertTrue(db.csvImportDao().batches("csv-book").first().isEmpty())
            db.csvImportDao().putProfile(CsvProfileEntity("csv-book","header","{}"))
            assertEquals("{}",db.csvImportDao().profile("csv-book","header")!!.settingsJson)
            db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
        }finally{db.close();context.deleteDatabase(name)}
    }
    @Test fun firstVersionUpgradesWithoutErasingBookOrPostings()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val name="upgrade-verification.db"
        context.deleteDatabase(name)
        val schema=JSONObject(instrumentation.context.assets.open("room-v1-schema.json").bufferedReader().readText()).getJSONObject("database")
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i)
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length() ?: 0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
            }
            val setup=schema.getJSONArray("setupQueries")
            for(i in 0 until setup.length())old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO books VALUES ('b','生活','JPY','2026-10-01','journal','ja',1,15000)")
            old.execSQL("INSERT INTO accounts VALUES ('b','a','现金','CASH','JPY',10000,'2026-10-01',1)")
            old.execSQL("INSERT INTO categories VALUES ('b','c','餐饮','EXPENSE',NULL,0,1)")
            old.execSQL("INSERT INTO events VALUES ('b','e','EXPENSE','a','c',500,'JPY',500,'2026-10-13','喫茶と余白','',0,1,NULL)")
            old.execSQL("INSERT INTO postings VALUES ('b','p','e','a',-500,'JPY','2026-10-13',1)")
            old.version=1
        }finally{old.close()}
        val db=Room.databaseBuilder(context,YohakuDatabase::class.java,name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val repo=LedgerRepository(db)
            val book=repo.dao.book("b")!!
            val snapshot=repo.snapshot(book).first()
            assertEquals(2,book.setupStep);assertEquals("journal",book.theme);assertEquals("ja",book.language)
            assertEquals(15000L,book.budgetMinor)
            assertEquals("e",snapshot.events.single().id)
            assertEquals("c",snapshot.events.single().categoryId)
            assertEquals(9500L,snapshot.balance(snapshot.accounts.single()))
        }finally{db.close();context.deleteDatabase(name)}
    }
    @Test fun fourthVersionKeepsOriginalPredictionAndSettlementCurrency()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val name="upgrade-currency-verification.db"
        context.deleteDatabase(name)
        val schema=JSONObject(instrumentation.context.assets.open("room-v4-schema.json").bufferedReader().readText()).getJSONObject("database")
        val old=SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name),null)
        try {
            val entities=schema.getJSONArray("entities")
            for(i in 0 until entities.length()) {
                val entity=entities.getJSONObject(i)
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
                val indices=entity.optJSONArray("indices")
                for(j in 0 until (indices?.length() ?: 0))old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",entity.getString("tableName")))
            }
            val setup=schema.getJSONArray("setupQueries")
            for(i in 0 until setup.length())old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO books VALUES ('b','外币','JPY','2026-09-01','magazine','zh',1,100000,4)")
            old.execSQL("INSERT INTO accounts VALUES ('b','a','卡','CREDIT','JPY',0,'2026-09-01',1)")
            old.execSQL("INSERT INTO categories VALUES ('b','c','购物','EXPENSE',NULL,0,1)")
            old.execSQL("INSERT INTO events VALUES ('b','e','EXPENSE','a','c',10000,'USD',15100,'2026-09-10','Shop','',0,2,NULL,1)")
            old.execSQL("INSERT INTO postings VALUES ('b','p','e','a',15100,'JPY','2026-09-12',1)")
            old.execSQL("INSERT INTO settlements VALUES ('b','e',15100,'JPY',1,'2026-09-12','manual','2026-09-10',15000,15000,NULL)")
            old.version=4
        }finally{old.close()}
        val db=Room.databaseBuilder(context,YohakuDatabase::class.java,name).addMigrations(*ALL_MIGRATIONS).build()
        try {
            val repo=LedgerRepository(db)
            val snapshot=repo.snapshot(repo.dao.book("b")!!).first()
            assertEquals(15100L,snapshot.balance(snapshot.accounts.single()))
            assertEquals("USD",snapshot.events.single().currency)
            assertEquals(15000L,snapshot.settlements.single().expectedMoney().minor)
            assertEquals("JPY",snapshot.settlements.single().expectedMoney().currency.name)
            assertEquals("",snapshot.settlements.single().manualRate)
        }finally{db.close();context.deleteDatabase(name)}
    }

}
