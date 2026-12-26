package com.yohaku.expensetracker

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.command.RecordScope
import com.yohaku.expensetracker.data.command.commandExports
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatementReviewStorageTest {
    private val context get()=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var book:String
    private lateinit var account:String
    private lateinit var category:String
    @Before fun open()=runBlocking {
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build();repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-10-20T00:00:00Z"),java.time.ZoneOffset.UTC))
        book=repo.createBook("照合",Currency.JPY)
        account=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
        category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
    }
    @After fun close(){db.close()}
    private fun draft(id:String?=null,amount:String="1000",date:String="2026-10-14")=EntryDraft(id=id,accountId=account,categoryId=category,amount=amount,date=date)
    private fun file(amount:String)=StatementFile("yohaku.statement",1,repo.id(),book,account,"JPY","2026-10-01","2026-10-31","posted_date",true,"銀行",emptyList(),listOf(StatementRow(repo.id(),"2026-10-14","out",FileMoney("JPY",amount),"原文")))
    private suspend fun save(file:StatementFile,overlap:Boolean=false)=repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(file)),overlap)
    private suspend fun state()=repo.snapshot(repo.dao.book(book)!!).first()
    @Test fun manualObservationSurvivesAndRecalculatesAfterRealSupplement()=runBlocking {
        val bank=requireNotNull(repo.dao.account(book,account))
        repo.saveBalanceObservation(bank,"2026-10-14",ReadingPoint.CLOSE,null,BalanceBasis.FUNDS,Money(Currency.JPY,9000),"通帳")
        val readings=db.fileWorkflowDao().observations(book).first()
        suspend fun accountEvidence()=state().compareBalances(emptyList(),readings).getValue(account)
        assertEquals((-1000).toBigInteger(),accountEvidence().gap!!.reading.difference)
        assertTrue(state().postings.isEmpty())
        assertEquals(10000L,state().cashBalanceAt(bank,"2026-10-14"))
        repo.saveEntry(book,draft())
        assertNull(accountEvidence().gap)
        assertEquals(readings,db.fileWorkflowDao().observations(book).first())
        assertEquals(1,state().postings.size)
    }
    @Test fun manualAcceptanceRetainsDifferenceReservesPostingAndRechecksChangedFacts()=runBlocking {
        val event=repo.saveEntry(book,draft())
        val source=file("950");save(source)
        val posting=state().reconciliationPostings().single()
        val review=repo.previewStatementDifference(book,source.file_id,source.rows.single().row_id,posting.postingId,"已检查日期与金额")
        repo.acceptStatementDifference(review)
        fun result(s:BookSnapshot,batches:List<StatementBatchEntity>,decisions:List<StatementDecisionEntity>)=s.reviewStatements(batches,decisions).first()
        var current=result(state(),db.fileWorkflowDao().statements(book).first(),db.fileWorkflowDao().decisions(book).first())
        assertTrue(current.result.exact.isEmpty());assertTrue(current.decisions.single().active)
        assertTrue(current.result.ledgerOnly.isEmpty())
        assertEquals(1,state().events.size);assertEquals(9000L,state().balance(state().accounts.single()))
        val overlapping=file("1000");save(overlapping,true)
        val projections=state().reviewStatements(db.fileWorkflowDao().statements(book).first(),db.fileWorkflowDao().decisions(book).first())
        assertTrue(projections.last().result.exact.isEmpty())
        assertEquals(listOf(overlapping.rows.single().row_id),projections.last().result.statementOnly)
        repo.saveEntry(book,draft(event,"1100"))
        current=result(state(),db.fileWorkflowDao().statements(book).first(),db.fileWorkflowDao().decisions(book).first())
        assertFalse(current.decisions.single().active)
        assertTrue(current.result.exact.isEmpty())
        repo.clearStatementDecision(book,source.file_id,source.rows.single().row_id)
        assertTrue(db.fileWorkflowDao().decisions(book).first().isEmpty())
        assertEquals(1,state().events.size)
    }
    @Test fun overlappingExactRowsCompeteAcrossBatchesUntilOneIsChosen()=runBlocking {
        repo.saveEntry(book,draft())
        val a=file("1000")
        val b=file("1000").let{it.copy(rows=listOf(it.rows.single().copy(summary="別の原件")))}
        save(a);save(b,true)
        val all=state().reviewStatements(db.fileWorkflowDao().statements(book).first(),emptyList())
        assertTrue(all.all{it.result.exact.isEmpty()})
        val id=all.first().result.differences.single().candidatePostingIds.single()
        assertEquals(2,all.first().contenders.getValue(id).size)
        assertEquals(listOf(id),all.last().result.differences.single().candidatePostingIds)
        repo.acceptStatementDifference(repo.previewStatementDifference(book,b.file_id,b.rows.single().row_id,id,"指定"))
        val now=state().reviewStatements(db.fileWorkflowDao().statements(book).first(),db.fileWorkflowDao().decisions(book).first())
        assertTrue(now.last().decisions.single().active);assertTrue(now.first().result.exact.isEmpty())
        assertEquals(listOf(a.file_id to a.rows.single().row_id),now.first().contenders[id])
        val unlink=repo.previewStatementActions(book,b.file_id,listOf(StatementAction.Unlink(b.rows.single().row_id)))
        assertEquals(1,db.fileWorkflowDao().decisions(book).first().size)
        assertTrue(repo.commitStatementActions(unlink))
        assertTrue(db.fileWorkflowDao().decisions(book).first().isEmpty())
        val scope="batch:"+b.file_id
        repo.undoLocalReview(book,scope,db.fileWorkflowDao().localUndo(book,scope)!!.token)
        assertEquals(id,db.fileWorkflowDao().decisions(book).first().single().postingId)
    }
    @Test fun convertingBothHalvesToOneTransferCarriesTheirStatementReviews()=runBlocking {
        val cash=repo.saveAccount(book,"現金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        val income=repo.saveCategory(book,"収入",EntryKind.INCOME,null)
        val out=repo.saveEntry(book,draft())
        val arrived=repo.saveEntry(book,EntryDraft(kind=EntryKind.INCOME,accountId=cash,categoryId=income,amount="1000",date="2026-10-15"))
        val source=file("950");save(source)
        val posting=state().reconciliationPostings().single{it.eventId==out}
        repo.acceptStatementDifference(repo.previewStatementDifference(book,source.file_id,source.rows.single().row_id,posting.postingId,"確認済み"))
        val before=state();val event=before.events.single{it.id==out}
        val converted=before.convertedTransferDraft(event).let{before.withTransferCounterpart(it,before.transferCounterparts(it).single())}
        assertEquals(out,repo.commitEntryReview(book,repo.previewEntry(book,converted)))
        val after=state()
        assertEquals(EntryKind.TRANSFER.name,after.visibleEvents.single().kind);assertEquals(out,after.visibleEvents.single().id)
        assertNotNull(after.events.single{it.id==arrived}.deletedAt)
        assertEquals(9000L,after.balance(after.accounts.single{it.id==account}));assertEquals(1000L,after.balance(after.accounts.single{it.id==cash}))
        assertEquals(0L,after.monthExpense("2026-10"))
        val decisions=db.fileWorkflowDao().decisions(book).first()
        assertEquals("$out:from",decisions.single().postingId)
        assertTrue(after.reviewStatements(db.fileWorkflowDao().statements(book).first(),decisions).first().decisions.single().active)
    }
    @Test fun matchingRefundToStatementAdjustsOnlyTheAmountCredited()=runBlocking {
        val purchase=repo.saveEntry(book,draft())
        val full=Money(Currency.JPY,1000)
        val refund=repo.saveRefund(book,RefundInput(purchase,full,account,full,full,"2026-10-14",true))
        val source=file("950").let{it.copy(rows=listOf(it.rows.single().copy(direction="in")))}
        save(source)
        val row=source.rows.single().row_id
        val posting=state().storedPostings.single{it.eventId==refund}.id
        val review=repo.previewStatementActions(book,source.file_id,listOf(
            StatementAction.Amount(row,posting),StatementAction.Associate(row,posting)))
        assertTrue(repo.commitStatementActions(review))
        val saved=state()
        assertEquals(1000L,saved.eventById.getValue(refund).amountMinor)
        assertEquals(950L,saved.eventById.getValue(refund).baseMinor)
        assertEquals(950L,saved.settlementByEvent.getValue(refund).accountMinor)
        assertEquals(950L,saved.postings.single{it.eventId==refund}.deltaMinor)
    }
    private suspend fun addReceipt(event:String,name:String):String {
        val receipt=repo.id();val image=repo.id();val attachment=repo.id()
        listOf(image,attachment).forEach{repo.dao.putFile(FileBlobEntity(book,it,it,name,"image/jpeg",1,"hash"))}
        repo.dao.putAttachments(listOf(AttachmentLinkEntity(book,repo.id(),event,attachment)))
        repo.dao.putReceipt(ReceiptEntity(book,receipt,event))
        repo.dao.putReceiptImages(listOf(ReceiptImageEntity(book,receipt,1,0,image)))
        val item=ReceiptItem(repo.id(),listOf(image),emptyList(),name=name,line_amount="500")
        repo.saveDirectReceiptItems(book,receipt,null,ReceiptItemsRecord(event,receipt,1,1,"JPY",listOf(image),listOf(item),emptyList(),true,emptyList()))
        return image
    }
    @Test fun localEditAfterRemovingLastReceiptImageKeepsProductsWithoutSourceLinks()=runBlocking {
        val event=repo.saveEntry(book,draft())
        addReceipt(event,"商品")
        repo.saveEntry(book,draft(event).copy(mediaInitialized=true))
        val receipt=state().receipts.single()
        val doc=requireNotNull(db.fileWorkflowDao().itemsForReceipt(book,receipt.id))
        val record=FileProtocols.json.decodeFromString<ReceiptItemsRecord>(doc.recordJson)
        repo.editReceiptItems(book,receipt.id,doc.revision,record.copy(items=listOf(record.items.single().copy(name="手工修改"))))
        val updated=requireNotNull(db.fileWorkflowDao().itemsForReceipt(book,receipt.id))
        val result=FileProtocols.json.decodeFromString<ReceiptItemsRecord>(updated.recordJson)
        assertEquals("手工修改",result.items.single().name)
        assertTrue(result.image_ids.isEmpty()&&result.items.single().image_ids.isEmpty())
        assertFalse(result.complete);assertEquals(receipt.revision,result.receipt_revision)
    }
    @Test fun transferKeepsEditableProductsAfterAllSourceImagesWereRemoved()=runBlocking {
        val cash=repo.saveAccount(book,"現金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        val category=repo.saveCategory(book,"収入",EntryKind.INCOME,null)
        val out=repo.saveEntry(book,draft())
        val received=repo.saveEntry(book,EntryDraft(kind=EntryKind.INCOME,accountId=cash,categoryId=category,amount="1000",date="2026-10-15"))
        addReceipt(out,"出金")
        repo.saveEntry(book,draft(out).copy(mediaInitialized=true))
        val s=state()
        val merged=s.withTransferCounterpart(s.convertedTransferDraft(s.eventById.getValue(received)),s.eventById.getValue(out))
        assertEquals(received,repo.commitEntryReview(book,repo.previewEntry(book,merged)))
        val receipt=requireNotNull(repo.dao.receipt(book,received))
        val document=requireNotNull(db.fileWorkflowDao().itemsForReceipt(book,receipt.id))
        val record=FileProtocols.json.decodeFromString<ReceiptItemsRecord>(document.recordJson)
        assertTrue(record.image_ids.isEmpty());assertFalse(record.complete)
        assertEquals("出金",record.items.single().name);assertTrue(record.items.single().image_ids.isEmpty())
        repo.editReceiptItems(book,receipt.id,document.revision,record.copy(issues=listOf("確認")))
        assertEquals(document.revision+1,db.fileWorkflowDao().itemsForReceipt(book,receipt.id)?.revision)
    }
    @Test fun transferKeepsBothReceiptsAndProductsAfterPurge()=runBlocking {
        val cash=repo.saveAccount(book,"現金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        val category=repo.saveCategory(book,"収入",EntryKind.INCOME,null)
        val out=repo.saveEntry(book,draft())
        val received=repo.saveEntry(book,EntryDraft(kind=EntryKind.INCOME,accountId=cash,categoryId=category,amount="1000",date="2026-10-15"))
        val outgoing=addReceipt(out,"出金");val incoming=addReceipt(received,"入金")
        val s=state()
        val draft=s.convertedTransferDraft(s.eventById.getValue(received)).copy(mediaInitialized=true,
            attachmentIds=s.entryAttachments(received).map{it.id},receiptFileIds=listOf(incoming))
        val merged=s.withTransferCounterpart(draft,s.eventById.getValue(out))
        assertEquals(listOf(incoming),repo.previewEntry(book,s.withTransferCounterpart(merged,null)).change.media!!.receiptImages)
        val preview=repo.previewEntry(book,merged)
        assertEquals(received,repo.commitEntryReview(book,preview))
        val purge=repo.previewEntryLifecycle(book,out,EntryLifecycleOperation.PURGE)
        assertEquals(0,purge.fileCount)
        assertTrue(repo.commitEntryLifecycle(purge))
        val after=state()
        assertEquals(2,after.entryAttachments(received).size)
        assertEquals(listOf(incoming,outgoing),after.entryReceiptImages(received).map{it.id})
        val receipt=after.receipts.single()
        assertEquals("SORTED",receipt.status)
        val items=FileProtocols.json.decodeFromString<ReceiptItemsRecord>(db.fileWorkflowDao().items(book).first().single().recordJson)
        assertEquals(received,items.record_id);assertEquals(receipt.id,items.receipt_id)
        assertEquals(setOf("出金","入金"),items.items.map{it.name}.toSet())
    }
    @Test fun exactReservationsAndBookAccountDirectionAndPreviewRaceAreEnforced()=runBlocking {
        val event=repo.saveEntry(book,draft())
        val exact=file("1000");save(exact)
        val other=file("950");save(other,true)
        val posting=state().reconciliationPostings().single()
        try{repo.previewStatementDifference(book,other.file_id,other.rows.single().row_id,posting.postingId,"");fail("occupied exact reused")}catch(_:IllegalArgumentException){}
        db.fileWorkflowDao().deleteStatement(book,exact.file_id)
        val review=repo.previewStatementDifference(book,other.file_id,other.rows.single().row_id,posting.postingId,"")
        repo.saveEntry(book,draft(event,"1100"))
        try{repo.acceptStatementDifference(review);fail("stale review saved")}catch(_:IllegalArgumentException){}
        val second=repo.saveAccount(book,"別口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        repo.saveEntry(book,draft().copy(accountId=second))
        val foreign=state().reconciliationPostings().first{it.accountId==second}
        try{repo.previewStatementDifference(book,other.file_id,other.rows.single().row_id,foreign.postingId,"");fail("cross account")}catch(_:IllegalArgumentException){}
        assertTrue(db.fileWorkflowDao().decisions(book).first().isEmpty())
    }
    @Test fun occurrenceDraftIsRecheckedBeforeStatementCommit()=runBlocking {
        val single=file("1000")
        val row=single.rows.single()
        val other=row.copy(row_id=repo.id(),date="2026-10-15")
        val source=single.copy(rows=listOf(row,other));save(source)
        repo.saveRecurrence(book,RecurrenceInput("月费",account,category,Money(Currency.JPY,1000),null,false,RecurrenceFrequency.MONTHLY,row.date))
        val bill=state().pendingOccurrences().single()
        val seed=StatementSupplementSeed(book,account,row,EntryKind.EXPENSE,row.date,row.date,batchId=source.file_id)
        val add=StatementAction.Add(seed,category,occurrence=bill.id)
        val duplicate=add.copy(seed=seed.copy(row=other,occurredDate=other.date,postedDate=other.date))
        try {
            repo.previewStatementActions(book,source.file_id,listOf(add,duplicate))
            fail("A payment was assigned twice")
        }catch(e:StatementActionFailure){assertEquals(duplicate,e.action)}
        val initial=repo.previewStatementActions(book,source.file_id,listOf(add))
        assertNull(initial.basis.paymentDraft)
        repo.saveDraft(book,state().occurrencePaymentDraft(bill))
        assertFalse(repo.commitStatementActions(initial))
        assertTrue(state().draft.isOccurrencePaymentDraft(bill.id))
        val refreshed=repo.previewStatementActions(book,source.file_id,listOf(add))
        assertTrue(refreshed.basis.paymentDraft.isOccurrencePaymentDraft(bill.id))
        assertTrue(repo.commitStatementActions(refreshed))
        assertNull(state().draft)
        assertEquals(state().visibleEvents.single().id,state().occurrences.single().eventId)
    }

    @Test fun supplementalPostingReopensItsBankPostingDate()=runBlocking {
        val occurred="2026-10-14";val posted="2026-10-16"
        val source=file("950").let{it.copy(from=occurred,to=occurred,date_basis="occurred_date",
            rows=listOf(it.rows.single().copy(occurred_date=occurred,posted_date=posted)))}
        save(source)
        repo.confirmNoActivity(book,account,posted,posted)
        val row=source.rows.single()
        val action=StatementAction.Add(StatementSupplementSeed(book,account,row,EntryKind.EXPENSE,occurred,posted,batchId=source.file_id),category)
        val trial=repo.previewStatementActions(book,source.file_id,listOf(action))
        assertEquals(posted,trial.affectedDeclarations.single().from)
        assertTrue(state().events.isEmpty())
        assertTrue(repo.commitStatementActions(trial))
        assertFalse(repo.evaluateStatementDeclaration(book,account,posted,posted).eligible(StatementDeclarationMode.NO_ACTIVITY))
    }

    @Test fun excludedSupplementRecomputesBankAndOneConfirmationCanBeUndoneWithSourceIntact()=runBlocking {
        val one=file("950")
        val source=one.copy(rows=one.rows+one.rows.single().copy(row_id=repo.id(),summary="別店",settlement=FileMoney("JPY","500")))
        save(source)
        val actions=source.rows.map{StatementAction.Add(StatementSupplementSeed(book,account,it,EntryKind.EXPENSE,it.date,it.date,batchId=source.file_id),category)}
        val both=repo.previewStatementActions(book,source.file_id,actions)
        assertEquals(8550L,both.impact.banks.single().change.after.minor)
        val kept=repo.previewStatementActions(book,source.file_id,actions.take(1))
        assertEquals(9050L,kept.impact.banks.single().change.after.minor)
        assertFalse(repo.commitStatementActions(both))
        assertTrue(state().events.isEmpty())
        assertTrue(repo.commitStatementActions(kept))
        assertFalse(repo.commitStatementActions(kept))
        assertFalse(repo.commitStatementActions(both))
        assertEquals(1,state().events.size)
        assertTrue(state().defaultSaveTimes.getValue(state().events.single().id)==null)
        val scope="batch:${source.file_id}"
        repo.undoLocalReview(book,scope,db.fileWorkflowDao().localUndo(book,scope)!!.token)
        assertTrue(state().events.isEmpty())
        assertTrue(db.fileWorkflowDao().decisions(book).first().isEmpty())
        assertEquals(source,FileProtocols.statement(db.fileWorkflowDao().statement(book,source.file_id)!!.originalJson))
    }

    @Test fun listedDeclarationRequiresResigningAfterAnAutomaticallyMatchedImportAndIsRevokedWithItsSource()=runBlocking {
        repo=LedgerRepository(db,java.time.Clock.fixed(java.time.Instant.parse("2026-12-02T00:00:00Z"),java.time.ZoneOffset.UTC))
        val from="2026-10-28"
        val to="2026-11-15"
        suspend fun facts()=repo.evaluateStatementDeclaration(book,account,from,to)
        suspend fun confirm(seen:StatementDeclarationEvaluation)=repo.confirmStatementDeclaration(book,account,from,to,
            StatementDeclarationMode.ALL_LISTED,seen)
        suspend fun homeAndExportValid():Pair<Boolean,Boolean> {
            val files=db.fileWorkflowDao()
            val s=state()
            val reviews=s.reviewStatements(files.statements(book).first(),files.decisions(book).first())
            val evidence=StatementEvidence(s,reviews,null,files.noActivity(book).first())
            val november=evidence.homeStatementPeriods(java.time.LocalDate.parse("2026-12-02"),emptyList()).first()
            val covered=november.gaps.none{java.time.LocalDate.parse("2026-11-07") in it.from..it.to}
            val exported=repo.commandExports(book,RecordScope("account",from,to,account)).records!!.workflows
                .single{it.kind=="statement_no_activity"}.values.getValue("valid").jsonPrimitive.boolean
            return covered to exported
        }
        fun detail(day:String,amount:String)=file(amount).let{f->f.copy(from=day,to=day,complete=false,
            rows=listOf(f.rows.single().copy(date=day,summary="ロピア")))}
        val first=detail("2026-11-07","5330")
        repo.saveEntry(book,draft(amount="5330",date=first.from));save(first)
        val seen=facts()
        assertEquals(first.rows.single(),seen.rows.single().source)
        assertEquals(seen.postings.single().posting.id,seen.rows.single().posting?.postingId)
        assertTrue(repo.confirmNoActivity(book,account,from,to,seen) is StatementDeclarationResult.Review)
        assertTrue(confirm(seen) is StatementDeclarationResult.Saved)
        val same=repo.previewStatement(book,FileProtocols.json.encodeToString(first))
        assertEquals(first.file_id,repo.saveStatement(book,same,reuseIdentical=true))
        assertEquals(true to true,homeAndExportValid())

        val previous=facts()
        repo=LedgerRepository(db,java.time.Clock.offset(repo.clock,java.time.Duration.ofSeconds(1)))
        val later=detail("2026-11-08","200")
        repo.saveEntry(book,draft(amount="200",date=later.from));save(later)
        val refreshed=(confirm(previous) as StatementDeclarationResult.Review).current
        assertEquals(2,refreshed.rows.count{it.posting!=null})
        assertTrue(refreshed.conflicts.isEmpty())
        assertEquals(false to false,homeAndExportValid())
        assertTrue(confirm(refreshed) is StatementDeclarationResult.Saved)
        assertEquals(true to true,homeAndExportValid())
        repo.deleteStatement(book,first.file_id)
        assertTrue(db.fileWorkflowDao().noActivity(book).first().isEmpty())
        assertEquals(2,state().postings.size)
    }

    @Test fun replacementChecksPreviousAbsenceEndAndTimeAndOnlyRevokesTheSelectedDeclaration()=runBlocking {
        val from="2026-10-01"
        val end="2026-10-18"
        val short="2026-10-13"
        suspend fun preview(to:String)=repo.evaluateStatementDeclaration(book,account,from,to)
        suspend fun commit(seen:StatementDeclarationEvaluation)=repo.confirmNoActivity(book,account,from,seen.to,seen)
        val replace=preview(short)
        assertTrue(commit(preview(end)) is StatementDeclarationResult.Saved)
        val changed=(commit(replace) as StatementDeclarationResult.Review).current
        assertEquals(end,changed.previous!!.to)
        repo.confirmNoActivity(book,account,"2026-10-12","2026-10-19")
        val updated=(commit(changed) as StatementDeclarationResult.Saved).declaration
        assertEquals(short,updated.to)
        val beforeRenewal=preview(end)
        assertTrue(commit(preview(short)) is StatementDeclarationResult.Saved)
        val renewed=(commit(beforeRenewal) as StatementDeclarationResult.Review).current
        assertTrue(renewed.previous!!.confirmedAt>updated.confirmedAt)
        val files=db.fileWorkflowDao()
        files.deleteNoActivity(book,account,from)
        assertEquals("2026-10-12",files.noActivity(book).first().single().from)
        val skips=listOf("2026-09-30","2026-10-31").map{StatementReviewSkipEntity(book,account,it,1)}
        files.putReviewSkips(skips)
        files.deleteReviewSkip(book,account,"2026-10-31")
        assertEquals(listOf(skips.first()),files.reviewSkips(book).first())
    }

    @Test fun sameMillisecondImportWithdrawsOnlyIntersectingDeclarationsAndSameCountCannotReusePreview()=runBlocking {
        val day="2026-10-14"
        repo.confirmNoActivity(book,account,day,day)
        repo.confirmNoActivity(book,account,"2026-10-13","2026-10-13")
        val event=repo.saveEntry(book,draft())
        val source=file("1000").copy(from=day,to=day,complete=false)
        save(source)
        val remaining=db.fileWorkflowDao().noActivity(book).first().single()
        assertEquals("2026-10-13",remaining.from)
        val before=repo.evaluateStatementDeclaration(book,account,day,day)
        repo.deleteStatement(book,source.file_id)
        repo.saveEntry(book,draft(event,"950"))
        val replacement=file("950").copy(from=day,to=day,complete=false)
        save(replacement)
        val reviewed=repo.confirmStatementDeclaration(book,account,day,day,StatementDeclarationMode.ALL_LISTED,before)
        val fresh=(reviewed as StatementDeclarationResult.Review).current
        assertEquals(replacement.rows.single(),fresh.rows.single().source)
        assertTrue(fresh.eligible(StatementDeclarationMode.ALL_LISTED))
        assertEquals(listOf(remaining),db.fileWorkflowDao().noActivity(book).first())
    }

    @Test fun version24MigrationRetainsSourceAndManualReviewPersistsWithoutLedgerMutation()=runBlocking {
        val name="review-upgrade-${repo.id()}.db"
        var disk=Room.databaseBuilder(context,YohakuDatabase::class.java,name).build()
        try {
            var r=LedgerRepository(disk)
            val b=r.createBook("旧文件资料",Currency.JPY)
            val a=r.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val c=r.saveCategory(b,"生活",EntryKind.EXPENSE,null)
            r.saveEntry(b,EntryDraft(accountId=a,categoryId=c,amount="1000",date="2026-10-14"))
            val source=file("950").copy(book_id=b,account_id=a)
            val original=FileProtocols.json.encodeToString(source)
            r.saveStatement(b,r.previewStatement(b,original));disk.close()
            SQLiteDatabase.openDatabase(context.getDatabasePath(name).path,null,SQLiteDatabase.OPEN_READWRITE).use{old->
                old.execSQL("DROP TABLE statement_decisions")
                val schema=JSONObject(InstrumentationRegistry.getInstrumentation().context.assets.open("room-v24-schema.json").bufferedReader().readText()).getJSONObject("database")
                old.execSQL("UPDATE room_master_table SET identity_hash=? WHERE id=42",arrayOf(schema.getString("identityHash")));restoreFixtureDatabase(old,24)
            }
            disk=Room.databaseBuilder(context,YohakuDatabase::class.java,name).addMigrations(*ALL_MIGRATIONS).build();r=LedgerRepository(disk)
            assertEquals(original,disk.fileWorkflowDao().statement(b,source.file_id)!!.originalJson)
            val posting=r.snapshot(r.dao.book(b)!!).first().reconciliationPostings().single()
            r.acceptStatementDifference(r.previewStatementDifference(b,source.file_id,source.rows.single().row_id,posting.postingId,"原文保留"))
            disk.close();disk=Room.databaseBuilder(context,YohakuDatabase::class.java,name).build();r=LedgerRepository(disk)
            val s=r.snapshot(r.dao.book(b)!!).first()
            val projection=s.reviewStatements(disk.fileWorkflowDao().statements(b).first(),disk.fileWorkflowDao().decisions(b).first()).single()
            assertTrue(projection.decisions.single().active);assertTrue(projection.result.exact.isEmpty())
            assertEquals("原文保留",projection.decisions.single().saved.note)
            disk.fileWorkflowDao().deleteStatement(b,source.file_id)
            assertTrue(disk.fileWorkflowDao().decisions(b).first().isEmpty());assertEquals(1,s.events.size);assertEquals(9000L,s.balance(s.accounts.single()))
        }finally{disk.close();context.deleteDatabase(name)}
    }
}
