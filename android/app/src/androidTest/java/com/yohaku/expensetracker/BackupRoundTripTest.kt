package com.yohaku.expensetracker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.backup.*
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.files.*
import kotlinx.serialization.encodeToString
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.finance.*
import kotlinx.serialization.json.*
import com.yohaku.expensetracker.domain.merchant.*
import com.yohaku.expensetracker.domain.reminders.ReminderPreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Isolated files: exercises the production snapshot, migration preparation and replacement code,
 * without terminating the instrumentation process or touching the installed user's database. */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripTest {
    private suspend fun savePreferences(prefs:AppPreferences,book:String) {
        prefs.setScanAutoCapture(true)
        prefs.setScanAutoProcess(false)
        prefs.select(book)
        prefs.setPhotoSaveOriginal(true)
        prefs.setHapticsEnabled(false)
        prefs.setAutomaticReferenceRates(false)
        prefs.setForegroundLocation(book,true)
        prefs.saveReminderSettings(book,ReminderPreferences(enabled=true,time="10:15"))
    }
    private val exportedAt=java.time.Instant.parse("2026-12-20T01:02:03Z")
    private suspend fun prepareOnUsedDevice(context:android.content.Context,stage:File,manifest:BackupManifest,prefs:AppPreferences,current:File) {
        prefs.recordBackupExport(exportedAt);prefs.setScanZoom2x(true)
        prepareRestore(context,stage,manifest,current)
    }
    /** The backup knows neither the export time nor the zoom; both belong to this device and outlive the replacement. */
    private suspend fun assertRestoredPreferences(expected:BackupPreferences,prefs:AppPreferences) {
        assertEquals(expected,prefs.backup())
        assertEquals(exportedAt,prefs.lastBackupExport.first());assertTrue(prefs.scanZoom2x.first())
    }
    private suspend fun saveLimitEvidence(repo:LedgerRepository,book:String,card:String,date:String):Pair<CreditLimitObservationEntity,CreditLimitConfigEntity> {
        val observedAt=repo.clock.instant().atZone(repo.clock.zone).toOffsetDateTime().toString()
        val observed=repo.previewCreditLimitObservation(book,card,null,"TOTAL",50000,observedAt)
        assertTrue(repo.commitCreditLimit(observed))
        val adoption=LimitBasisCheck(LimitBasisDecision.ADOPT_OBSERVATION,null,"当日明細",observed.observation!!.id)
        val limit=repo.previewCreditLimit(book,CreditLimitInput(card,100000,null,null,CreditLimitSharing.TOTAL_ONLY,null,
            date,date,50000,null,null,LimitRecovery.MANUAL,CreditLimitUsageBasis.PRINCIPAL_ONLY,
            repo.clock.zone.id,CreditLimitUsageStart.TRANSACTION_DATE,basisCheck=adoption))
        assertTrue(repo.commitCreditLimit(limit))
        return requireNotNull(observed.observation) to requireNotNull(limit.config)
    }
    private suspend fun assertRestoredLimitEvidence(db:YohakuDatabase,book:String,expected:Pair<CreditLimitObservationEntity,CreditLimitConfigEntity>) {
        val restored=db.creditLimitDao().graph(book).first()!!
        assertEquals(expected,restored.observations.single() to restored.configs.single())
    }

    @Test fun oldBackupUsesSameCleanupOnStagingCopy()=runBlocking<Unit> {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,"backup-v39-${UUID.randomUUID()}").apply{mkdirs()}
        try {
            val source=File(root,"database/yohaku.db").apply{parentFile!!.mkdirs()}
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(source,null).use{merchantV39Fixture(it)}
            val prefs=File(root,"preferences.json").apply{writeText("{}")}
            val manifest=BackupManifest("yohaku.backup",1,"old",1,39,"2026-11-01T00:00:00Z",emptyList(),0,0,
                listOf(source,prefs).map{BackupEntry(it.relativeTo(root).path,it.length(),BackupArchive.sha256(it))})
            prepareRestore(context,root,manifest)
            val restored=openYohakuDatabase(context,File(root,"ready/yohaku.db").path)
            try{assertMerchantV40Fixture(restored)}finally{restored.close()}
            android.database.sqlite.SQLiteDatabase.openDatabase(source.path,null,android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use{assertEquals(39,it.version)}
            assertEquals(manifest.entries.first().sha256,BackupArchive.sha256(source))
        }finally{root.deleteRecursively()}
    }

    @Test fun exportMutateRestorePreservesWholeApplicationData()=runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val root=File(context.cacheDir,"backup-test-${UUID.randomUUID()}").apply{mkdirs()}
        val layout=RestoreLayout(File(root,"yohaku.db"),File(root,"attachments"),File(root,"app.preferences_pb"),File(root,"journal"))
        var db=openYohakuDatabase(context,layout.database.path)
        var scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        fun preferences()=AppPreferences(context,PreferenceDataStoreFactory.create(scope=scope,produceFile={layout.preferences}))
        var prefs=preferences()
        try {
            var repo=LedgerRepository(db,mediaRoot=layout.attachments)
            val book=repo.createBook("日常 / 日々",Currency.JPY,"journal","ja",budgetMinor=50000)
            val other=repo.createBook("旅行",Currency.CNY,"objects","zh")
            val account=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,80000),"2026-10-01")
            val card=repo.saveAccount(book,"自動カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01",defaultCardPayment="ACCOUNT_RULE",statementReminderEnabled=false)
            val settings=FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",
                billing=BillingRule(31,true,1,27,account,true),billingBaseOnly=true)
            val settingsId=checkNotNull(repo.commitFinancialRule(repo.previewFinancialRule(book,card,settings)))
            fun yen(n:Long)=Money(Currency.JPY,n)
            val today=java.time.LocalDate.now(repo.clock)
            val limitEvidence=saveLimitEvidence(repo,book,card,today.toString())
            val loan=repo.saveAccount(book,"共同月額",AccountType.LOAN,Currency.JPY,yen(0),today.toString())
            val percent=PercentagePayment(listOf(RateTier(300000,"0.0361"),RateTier(1000000,"0.0253"),RateTier(null,"0.0199")),
                1000,"UP",listOf(5,15,25,31),RuleEvidence.RULE_PAGE)
            val loanRule=FinancialRuleVersion("",book,loan,FinanceMode.CREDIT_LINE,today.toString(),"Asia/Tokyo",
                BillingRule(paymentDay=25,paymentAccountId=account,shiftWeekend=true,shiftHolidays=true),
                revolving=RevolvingRule(method=PaymentMethod.BALANCE_TIERS,tierBalanceDate=TierBalanceDate.LAST_BORROWING,tierPaymentIncludesFees=true,percentagePayment=percent))
            val loanRuleId=requireNotNull(repo.commitFinancialRule(repo.previewFinancialRule(book,loan,loanRule)))
            val receipt=FinancialBorrowingInput(loan,"借入",FinanceMode.CREDIT_LINE,yen(250000),today.toString(),account,yen(250000))
            val due=today.plusMonths(1).withDayOfMonth(25).toString()
            val poolTerms=FinancialScheduleTerms(today.toString(),listOf(due),listOf(AccrualWindow(today.toString(),due)))
            val draw=repo.previewBorrowing(book,receipt,FinancialPredictionInput(loan,"共同月額",FinanceMode.CREDIT_LINE,poolTerms,paymentAccountId=account,
                pool=FinancialPoolInput(0,PoolSourceDate.TRANSACTION,minimumPaymentOnly=true)))
            requireNotNull(repo.commitFinancialLedger(draw))
            val poolId=requireNotNull(draw.firstPool).plan.id
            val creditPlan=checkNotNull(repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(book,ManualFinancialPlanInput(card,"既知の請求",com.yohaku.expensetracker.domain.finance.FinanceMode.SINGLE,
                listOf(KnownBillInput("2026-10-21",50000,50000,0,account)),50000,true))))
            val creditBill=db.financialDao().bills(book,creditPlan).single()
            val payment=FinancialRepaymentInput(account,card,yen(50120),"2026-10-21",principal=yen(50000),
                interest=yen(0),fee=yen(0),sourceFee=yen(0),paymentEvidence="10/21 引落明細",allocations=listOf(com.yohaku.expensetracker.domain.finance.RepaymentAllocationInput(billId=creditBill.id,credited=yen(3000),creditEvidence="明細 A")))
            val paymentId=checkNotNull(repo.commitFinancialLedger(repo.previewRepayment(book,payment)))
            val wait=StatementWait(book,card,"UNASSIGNED_OPENING","2026-11-30")
            prefs.waitForStatement(wait)
            val category=repo.saveCategory(book,"食事",EntryKind.EXPENSE,null)
            val event=EventEntity(book,"event",EntryKind.EXPENSE.name,account,category,1000,"JPY",1000,"2026-10-20","お店","備考",budgetExcluded=true)
            repo.dao.putEvent(event)
            val cardEvent=event.copy(id="card-event",accountId=card,cardPaymentChoice="SINGLE",cardPaymentMode="SINGLE",cardBillingMonth="2026-11")
            repo.dao.putEvent(cardEvent)
            repo.dao.putTemplate(EntryTemplateEntity(book,"template","旅行","EXPENSE",category,account,"JPY",createdAt=1,budgetExcluded=true))
            repo.dao.putPostings(listOf(PostingEntity(book,"posting",event.id,account,-1000,"JPY",event.date)))
            val original=File(layout.attachments,"$book/image.png").apply{parentFile!!.mkdirs()}
            Bitmap.createBitmap(3,3,Bitmap.Config.ARGB_8888).also{bitmap->original.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()}
            val blob=FileBlobEntity(book,"image","$book/image.png","原图.png","image/png",original.length(),BackupArchive.sha256(original))
            repo.dao.putFile(blob)
            repo.dao.putAttachments(listOf(AttachmentLinkEntity(book,"link",event.id,blob.id)))
            repo.dao.putReceipt(ReceiptEntity(book,"receipt",event.id,1))
            repo.dao.putReceiptImages(listOf(ReceiptImageEntity(book,"receipt",1,0,blob.id)))
            savePreferences(prefs,book)
            val monthlyPlan=MonthlyPlanEntity(book,"月の計画を原文のまま保存")
            val monthlyReview=MonthlyReviewEntity(book,"2026-10","monthly-task","{\"plan\":\"snapshot\"}",1)
            db.monthlyDao().savePlan(monthlyPlan);db.monthlyDao().insert(monthlyReview)
            val merchantOperation=MerchantOperationEntity(book,"merchant-operation",1,MerchantOperationType.RENAME,MerchantOperationSource.LOCAL,
                sourceMerchantId="former-merchant",sourceMerchantName="旧店",targetMerchantName="お店",counts=MerchantImpactCounts(affectedRecords=1,renamedRecords=1))
            val merchantImpact=MerchantOperationImpactEntity(book,merchantOperation.id,MerchantObjectType.EVENT,event.id,"旧店","お店")
            db.withTransaction { repo.writeMerchantOperationInTransaction(merchantOperation,listOf(merchantImpact),changed=true) }
            db.csvImportDao().putBatch(CsvBatchEntity(book,"csv","input.csv","hash",1,1,1,0,account))
            val csvSource=CsvBatchEventEntity(book,event.id,"csv","original-source-key")
            db.csvImportDao().putEvents(listOf(csvSource))
            val localId=repo.id()
            val sourceId=repo.id()
            val originalSource=File(root,"cloud/$localId/source-0").apply{parentFile!!.mkdirs();writeText("saved original bytes")}
            val source=CloudFile(sourceId,"input","page.png",originalSource.length(),BackupArchive.sha256(originalSource),"image/png")
            val location=StatementLocation(sourceId,1,2)
            val evidence=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY","2026-10-01","2026-10-31","posted_date",true,"原件",emptyList(),
                listOf(StatementRow(repo.id(),"2026-10-02","out",FileMoney("JPY","500"),"利用",locations=listOf(location))))
            val raw=FileProtocols.json.encodeToString(evidence)
            repo.saveStatement(book,repo.previewStatement(book,raw))
            db.cloudDao().insertTask(CloudTaskEntity(localId,book,"statement","10月",card,null,"https://example.test",localId,"{}",taskId="source-task",createdAt=1,updatedAt=2))
            db.cloudDao().insertTransfers(listOf(CloudTransferEntity(localId,0,source.name,originalSource.path,source.size,source.sha256,"image/png",fileId=source.id)))
            db.cloudDao().insertImport(CloudImportEntity("source-key",localId,"source-task","result",2,"result-sha",evidence.file_id,3,cloudJson.encodeToString(listOf(source))))
            val commands=CommandRepository(repo)
            val row=evidence.rows.single()
            val step=CommandStep("purchase","statement.supplement",1,buildJsonObject{
                put("batch",evidence.file_id);put("row",row.row_id);put("occurredDate",row.date);put("postedDate",row.date)
                put("set",buildJsonObject{put("category",category)})
            })
            val plan=CommandPlan("yohaku.command-plan",1,repo.id(),book,commands.registry.catalogDigest,"a".repeat(64),steps=listOf(step))
            commands.receive(commandClaim(plan),"https://example.test",plan.context_digest)
            val review=commands.preview(plan.plan_id).batches.single()
            commands.excludeFact(plan.plan_id,review.requirement.key,review.facts.single().id)
            val reading=BalanceObservationEntity(book,"reading",card,"2026-10-02","TIME","10:15","PRINCIPAL","JPY",-500,"カードアプリ",3)
            db.fileWorkflowDao().insertObservation(reading)
            val requestFile=evidence.copy(file_id=repo.id(),from="2026-11-01",to="2026-11-01",
                rows=listOf(StatementRow(repo.id(),"2026-11-01","out",FileMoney("JPY","7000"),"請求明細")),
                statement_info=StatementInfo(original_period="2026-10",scope="whole_period",status="confirmed",
                    payment_date="2026-11-05",total=FileMoney("JPY","7000")))
            repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(requestFile)))
            val request=FinancialRequestInput(requestId(book,card,"2026-10","JPY"),card,"2026-10","JPY",0,
                "2026-11-05",account,"platform",7000,"confirmed","gross","2026-10-31T20:00:00+09:00","period",emptyList(),sourceBatchId=requestFile.file_id)
            repo.commitRequest(repo.previewRequest(book,request))
            repo.commitRequest(repo.previewRequest(book,request.copy(expectedVersion=1,paymentDate="2026-11-06",dateSource="manual")))
            val versions=db.financialDao().graph(book).first()!!.requests.sortedBy{it.version}
            val expectedPrefs=prefs.backup()
            assertEquals(listOf(wait),expectedPrefs.statementWaits)
            val expected=repo.snapshot(repo.dao.book(book)!!).first()
            val expectedBooks=repo.books.first()
            val seen=repo.evaluateStatementDeclaration(book,account,today.toString(),today.toString())
            val manual=(repo.confirmStatementDeclaration(book,account,seen.from,seen.to,StatementDeclarationMode.MANUAL,
                seen,seen.postings.map{it.member()}.toSet()) as StatementDeclarationResult.Saved).declaration
            val archive=File(root,"backup.yohaku")
            archive.outputStream().use{BackupService(context,repo,prefs).export(it)}
            // Change each storage domain after export, including a new book that restore must remove.
            suspend fun mutateAfterBackup() {
                repo.updateBook(repo.dao.book(book)!!.copy(name="Changed"))
                repo.dao.putAccount(repo.dao.account(book,card)!!.copy(defaultCardPayment="SINGLE",statementReminderEnabled=true))
                val supplemented=payment.copy(eventId=paymentId,sourceFee=yen(120),received=yen(50000),paymentEvidence="銀行手数料明細")
                assertEquals(paymentId,repo.commitFinancialLedger(repo.previewRepayment(book,supplemented)))
                assertEquals(0L,db.financialDao().repayment(book,paymentId)!!.unexplainedMinor)
                prefs.waitForStatement(wait.copy(until="2026-12-31"))
                repo.createBook("Only after backup",Currency.USD)
                repo.dao.putEvent(event.copy(note="Changed"))
                db.monthlyDao().savePlan(monthlyPlan.copy(text="Changed"));db.monthlyDao().update(monthlyReview.copy(planId="Changed"))
                db.fileWorkflowDao().deleteObservation(book,reading.id)
                commands.restoreFactSelection(plan.plan_id)
                original.writeText("Changed image")
                prefs.setScanAutoCapture(false);prefs.setScanAutoProcess(true);prefs.setPhotoSaveOriginal(false);prefs.setHapticsEnabled(true);prefs.setAutomaticReferenceRates(true);prefs.saveReminderSettings(book,ReminderPreferences(time="12:30"))
            }
            mutateAfterBackup()
            val stage=File(root,"import")
            val manifest=archive.inputStream().use{BackupArchive.extract(it,stage,BACKUP_SCHEMA_VERSION)}
            assertEquals(setOf(book,other),manifest.books.map{it.id}.toSet())
            prepareOnUsedDevice(context,stage,manifest,prefs,layout.preferences)
            db.close();scope.coroutineContext[Job]!!.cancelAndJoin()
            RestoreFiles.replace(layout,stage)
            db=openYohakuDatabase(context,layout.database.path)
            assertEquals(manual,db.fileWorkflowDao().noActivity(book).first().single{it.accountId==account && it.from==manual.from})
            scope=CoroutineScope(SupervisorJob()+Dispatchers.IO);prefs=preferences()
            repo=LedgerRepository(db,mediaRoot=layout.attachments)
            assertEquals(expectedBooks,repo.books.first())
            assertEquals(expected,repo.snapshot(repo.dao.book(book)!!).first())
            assertRestoredPreferences(expectedPrefs,prefs)
            assertRestoredLimitEvidence(db,book,limitEvidence)
            suspend fun assertRestoredFinance(){
                val recovered=db.financialDao().graph(book).first()!!
                assertEquals(loanRule.copy(id=loanRuleId),recovered.storedRules.single{it.id==loanRuleId}.definition())
                val minimum=recovered.bills.single{it.planId==poolId}
                assertEquals(10000L,minimum.totalMinor);assertNull(minimum.principalMinor)
                assertEquals(250000L,repo.json.decodeFromString<FinancialCalculationBasis>(minimum.basisJson!!).minimumBasisMinor)
                assertEquals(draw.change!!.event.id,poolInput(recovered.plans.single{it.id==poolId})!!.facts!!.sources.single().eventId)
                assertEquals(settings.copy(id=settingsId),recovered.storedRules.single{it.id==settingsId}.definition())
                assertEquals(versions,recovered.requests.sortedBy{it.version})
                assertEquals(requestFile.rows.map{it.row_id},recovered.currentRequests().single().facts().sourceRows)
                assertEquals("2026-11-06",recovered.currentRequests().single().paymentDate)
                assertEquals(listOf(reading),db.fileWorkflowDao().observations(book).first())
                assertEquals(cardEvent,repo.dao.event(book,cardEvent.id))
            }
            assertRestoredFinance()
            val restoredOrigin=db.cloudDao().statementOrigins(book,evidence.file_id).first().single().statementOrigins(evidence.file_id).single()
            assertEquals(2,restoredOrigin.receipt.resultVersion)
            val retained=CommandRepository(repo).preview(plan.plan_id)
            assertEquals(listOf(step.id),retained.excludedSteps);assertFalse(retained.executable)
            assertEquals(raw,db.fileWorkflowDao().statement(book,evidence.file_id)!!.originalJson)
            val pointer=restoredOrigin.sources.single()
            assertEquals(source,pointer.file)
            assertEquals(originalSource,pointer.verifiedFile(root))
            assertNull(pointer.verifiedFile(File(root,"new-device")))
            assertTrue(manifest.entries.none{it.sha256==source.sha256})
            assertFalse(repo.dao.account(book,card)!!.statementReminderEnabled)
            assertEquals("ACCOUNT_RULE",repo.dao.account(book,card)!!.defaultCardPayment)
            assertRestoredRepayment(repo,book,account,paymentId,creditBill.id,payment.paymentEvidence,expected)
            val restored=prefs.statementWaits.first().single()
            assertTrue(restored.hides(book,card,wait.reason,"2026-11-29"))
            assertFalse(restored.hides(book,card,wait.reason,"2026-11-30"))
            assertEquals(blob.checksum,BackupArchive.sha256(repo.mediaFile(blob)))
            assertNotNull(BitmapFactory.decodeFile(repo.mediaFile(blob).path))
            assertEquals(monthlyPlan,db.monthlyDao().plan(book));assertEquals(monthlyReview,db.monthlyDao().review(book,"2026-10"))
            assertEquals(merchantOperation,db.merchantHistoryDao().operation(book,merchantOperation.id))
            assertEquals(merchantImpact,db.merchantHistoryDao().impacts(book,merchantOperation.id,10).single())
            db.openHelper.readableDatabase.query("SELECT sourceMatchKey FROM csv_batch_events WHERE bookId=? AND eventId=?",arrayOf(book,event.id)).use {
                assertTrue(it.moveToFirst());assertEquals(csvSource.sourceMatchKey,it.getString(0))
            }
            assertFalse(layout.journal.exists())
        }finally{db.close();scope.coroutineContext[Job]!!.cancelAndJoin();root.deleteRecursively()}
    }
    private suspend fun assertRestoredRepayment(repo:LedgerRepository,book:String,account:String,paymentId:String,billId:String,evidence:String?,expected:BookSnapshot) {
        val db=repo.db
        val repayment=db.financialDao().repayment(book,paymentId)!!
        val credit=db.financialDao().repaymentAllocations(book,paymentId).single()
        assertEquals(billId,credit.billId);assertEquals(3000L,credit.creditedMinor)
        assertEquals("JPY",credit.creditedCurrency);assertEquals("明細 A",credit.creditEvidence);assertEquals(3000L,credit.principalMinor)
        assertEquals(120L,repayment.unexplainedMinor);assertEquals("JPY",repayment.unexplainedCurrency)
        assertEquals("DERIVED",repayment.clearingSource.name);assertFalse(repayment.legacyPending);assertEquals(50000L,repayment.receivedMinor);assertEquals(0L,repayment.interestMinor)
        assertEquals(0L,repayment.sourceFeeMinor);assertEquals(evidence,repayment.paymentEvidence)
        assertTrue(expected.expenseComponents.none{it.eventId==paymentId})
        val exported=repo.commandExports(book,RecordScope("account",account=account)).records!!.records.single{it.id==paymentId}.financial!!
        assertEquals(JsonPrimitive("DERIVED"),exported["clearingSource"]);assertEquals(JsonPrimitive(false),exported["platformConfirmed"])
        assertEquals(JsonPrimitive(120L),exported["unexplainedMinor"])
        assertEquals(JsonPrimitive("JPY"),exported["unexplainedCurrency"])
        assertEquals(JsonPrimitive(evidence),exported["paymentEvidence"])
    }
}
