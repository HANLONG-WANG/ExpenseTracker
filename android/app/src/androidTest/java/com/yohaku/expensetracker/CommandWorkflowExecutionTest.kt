package com.yohaku.expensetracker

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.csv.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CommandWorkflowExecutionTest {
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db:YohakuDatabase
    private lateinit var r:LedgerRepository
    private lateinit var commands:CommandRepository
    private lateinit var prefs:AppPreferences
    private lateinit var root:File
    private lateinit var preferenceScope:CoroutineScope
    private var now=Instant.parse("2026-11-02T03:00:00Z")
    private val clock=object:Clock(){override fun getZone()=ZoneId.of("Asia/Tokyo");override fun withZone(zone:ZoneId):Clock=Clock.fixed(now,zone);override fun instant()=now}
    @Before fun open() {
        root=File(context.cacheDir,"command-workflow-${UUID.randomUUID()}").apply{mkdirs()}
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        r=LedgerRepository(db,clock,File(root,"media"))
        preferenceScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=preferenceScope,produceFile={File(root,"test.preferences_pb")}))
        commands=CommandRepository(r,preferences=prefs,sourceRoot=File(root,"cloud"))
    }
    @After fun close(){preferenceScope.cancel();db.close();root.deleteRecursively()}
    private fun step(id:String,name:String,input:String)=CommandStep(id,name,1,commandJson.parseToJsonElement(input).jsonObject)
    private suspend fun setup():Triple<String,String,String> {
        val b=r.createBook("文件与设置",Currency.JPY,startDate="2026-11-01")
        val a=r.saveAccount(b,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-11-01")
        val c=r.saveCategory(b,"日常",EntryKind.EXPENSE,null)
        prefs.select(b);return Triple(b,a,c)
    }
    private suspend fun snapshot(book:String)=r.snapshot(requireNotNull(r.dao.book(book))).first()
    private suspend fun receive(book:String,steps:List<CommandStep>,localId:String=UUID.randomUUID().toString()):CommandPlanEntity {
        val plan=CommandPlan("yohaku.command-plan",1,UUID.randomUUID().toString(),book,commands.registry.catalogDigest,r.commandExports(book,RecordScope(),prefs).context.contextDigest,"文件工作流",steps=steps)
        return commands.receive(commandClaim(plan,localId=localId),"https://example.test",plan.context_digest)
    }
    private suspend fun execute(row:CommandPlanEntity):ConfirmationModel {
        val before=CommandUndoJournal(r,row.bookId).snapshot();val preferences=prefs.commandValues(row.bookId)
        val model=commands.preview(row.planId);assertTrue(model.conflicts.toString()+model.unknown,model.executable)
        assertEquals(before,CommandUndoJournal(r,row.bookId).snapshot());assertEquals(preferences,prefs.commandValues(row.bookId))
        assertTrue(db.commandDao().planEffects(row.planId).isEmpty())
        now=now.plusSeconds(2)
        commands.confirm(row.planId,commandChecks(model));return model
    }
    private suspend fun undo(row:CommandPlanEntity) {
        val original=commands.prepareUndo(row.planId);val before=CommandUndoJournal(r,row.bookId).snapshot()
        val model=commands.preview(original.planId);assertTrue(model.conflicts.toString(),model.executable)
        assertEquals(before,CommandUndoJournal(r,row.bookId).snapshot())
        commands.confirm(original.planId,commandChecks(model));assertEquals("UNDONE",commands.plan(row.planId).status)
        db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
    }
    private fun noActivity(account:String,from:String,to:String)=step("empty","statement.confirmNoActivity",
        """{"account":"$account","from":"$from","to":"$to"}""")
    private suspend fun grant(book:String,scope:RecordScope)=uploadCommandRecords(r,File(root,"cloud/"+r.id()),book,scope)

    @Test fun noActivityRequiresUploadedScopeAndRefusesOriginalRows()=runBlocking<Unit> {
        val (book,bank,_)=setup()
        val day="2026-11-01"
        val next="2026-11-02"
        val command=noActivity(bank,day,day)
        suspend fun rejected(local:String,step:CommandStep=command) {
            val plan=receive(book,listOf(step),local)
            assertTrue(runCatching{commands.preview(plan.planId)}.isFailure)
        }
        rejected(r.id())
        val upload=grant(book,RecordScope("account",day,day,bank))
        db.cloudDao().updateTransfer(upload.copy(uploadedAt=null))
        rejected(upload.localId)
        db.cloudDao().updateTransfer(upload.copy(sha256="0".repeat(64)))
        rejected(upload.localId)
        db.cloudDao().updateTransfer(upload)
        rejected(upload.localId,noActivity(bank,day,next))
        val other=r.saveAccount(book,"別口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),day)
        rejected(upload.localId,noActivity(other,day,day))
        r.confirmNoActivity(book,bank,day,next)
        rejected(upload.localId) // Shortening this same-start declaration would change an unauthorized day.
        db.fileWorkflowDao().deleteNoActivity(book,bank,day)
        val file=StatementFile("yohaku.statement",1,r.id(),book,bank,"JPY",day,day,"posted_date",false,"通帳",emptyList(),
            listOf(StatementRow(r.id(),day,"out",FileMoney("JPY","100"),"日用品")))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(file)))
        rejected(upload.localId)
        assertTrue(db.fileWorkflowDao().noActivity(book).first().isEmpty())
    }

    @Test fun noActivityBindsReviewedVersionAndUndoesCreationAndReplacement()=runBlocking<Unit> {
        val (book,bank,_)=setup()
        val day="2026-11-01";val next="2026-11-02"
        val local=grant(book,RecordScope("dates",day,next)).localId
        suspend fun plan(to:String)=receive(book,listOf(noActivity(bank,day,to)),local)
        suspend fun current()=db.fileWorkflowDao().noActivity(book).first().singleOrNull()
        val create=plan(next)
        val preview=commands.preview(create.planId)
        assertTrue(preview.batches.isEmpty())
        assertEquals(1,preview.requirements.count{it.kind==ConfirmationKind.USER_FACT})
        assertTrue(runCatching{commands.confirm(create.planId,emptySet())}.isFailure)
        now=now.plusSeconds(10)
        commands.confirm(create.planId,commandChecks(preview))
        assertEquals(next,current()?.to)
        undo(create);assertNull(current())

        r.confirmNoActivity(book,bank,day,next)
        val replace=plan(day)
        val seen=commands.preview(replace.planId)
        r.confirmNoActivity(book,bank,day,next) // Same dates, newly confirmed by the user.
        val previous=current()
        assertTrue(runCatching{commands.confirm(replace.planId,commandChecks(seen))}.exceptionOrNull() is CommandRepreviewRequired)
        assertEquals(previous,current())
        val fresh=requireNotNull(commands.confirmation(commands.plan(replace.planId)))
        assertNotEquals(commandChecks(seen),commandChecks(fresh))
        now=now.plusSeconds(10)
        commands.confirm(replace.planId,commandChecks(fresh));assertEquals(day,current()?.to)
        undo(replace);assertEquals(previous,current())

        val conflict=receive(book,listOf(noActivity(bank,day,day),noActivity(bank,day,next).copy(id="extend"),
            noActivity(bank,next,next).copy(id="second")),local)
        execute(conflict)
        r.confirmNoActivity(book,bank,day,day)
        val inverse=commands.prepareUndo(conflict.planId)
        val blocked=commands.preview(inverse.planId)
        assertFalse(blocked.executable)
        assertTrue(blocked.conflicts.any{it.type=="statement_no_activity"})
        val declarations=db.fileWorkflowDao().noActivity(book).first()
        assertEquals(2,declarations.size)
        assertTrue(runCatching{r.withdrawStatementDeclaration(previous!!)}.isFailure)
        r.withdrawStatementDeclaration(declarations.single{it.from==next})
        assertEquals(listOf(declarations.single{it.from==day}),db.fileWorkflowDao().noActivity(book).first())
    }

    @Test fun clippedDeclarationsAndPeriodsRevealOnlyTheirWindow()=runBlocking<Unit> {
        val (book,bank,category)=setup()
        now=Instant.parse("2026-12-05T03:00:00Z")
        val start="2026-11-01";val end="2026-11-30"
        r.saveEntry(book,EntryDraft(accountId=bank,categoryId=category,date=start,amount="300",merchant="書店"))
        val seen=r.evaluateStatementDeclaration(book,bank,start,end)
        assertTrue(r.confirmStatementDeclaration(book,bank,start,end,StatementDeclarationMode.MANUAL,seen,
            seen.postings.map{it.member()}.toSet()) is StatementDeclarationResult.Saved)
        r.confirmNoActivity(book,bank,"2026-11-05","2026-11-25")
        suspend fun workflows(from:String,to:String)=r.commandExports(book,RecordScope("account",from,to,bank)).records!!.workflows
            .filter{it.kind in setOf("statement_no_activity","statement_period")}
        assertEquals(JsonPrimitive("COMPLETE"),workflows(start,end).single{it.kind=="statement_period"}.values["status"])
        val current=StatementRequestTarget(book,bank,"",from="2026-12-01",to="2026-12-31")
        val local=r.id()
        db.cloudDao().insertTask(CloudTaskEntity(local,book,"statement","12月",bank,null,"https://example.test",local,
            """{"context":{"statement_target":${Json.encodeToString(current)}}}""",createdAt=1,updatedAt=1))
        assertEquals(listOf(JsonPrimitive(start)),workflows(start,"2026-12-31").filter{it.kind=="statement_period"}.map{it.values["from"]})
        val clipped=workflows("2026-11-10","2026-11-15")
        assertEquals(2,clipped.size);assertEquals(2,clipped.distinctBy{it.id}.size)
        assertEquals(setOf("accountId","from","to"),clipped.single{it.kind=="statement_no_activity"}.values.keys)
        assertEquals(JsonNull,clipped.single{it.kind=="statement_period"}.values["status"])
        val changed=StatementFile("yohaku.statement",1,r.id(),book,bank,"JPY",end,end,"posted_date",false,"後着",emptyList(),
            listOf(StatementRow(r.id(),end,"out",FileMoney("JPY","200"),"書店")))
        now=now.plusSeconds(5)
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(changed)))
        assertEquals(clipped,workflows("2026-11-10","2026-11-15"))
        val full=workflows(start,end)
        assertEquals(JsonPrimitive("MANUAL"),full.single{it.kind=="statement_no_activity" && it.values["from"]==JsonPrimitive(start)}.values["mode"])
        assertEquals(setOf(JsonPrimitive(true),JsonPrimitive(false)),full.filter{it.kind=="statement_no_activity"}.map{it.values["valid"]}.toSet())
        assertEquals(JsonPrimitive("PENDING"),full.single{it.kind=="statement_period"}.values["status"])
    }

    @Test fun actualCardMonthPatchPreviewsExecutesExportsAndUndoes()=runBlocking<Unit> {
        val (book,bank,category)=setup()
        val card=r.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
        val rule=com.yohaku.expensetracker.domain.finance.FinancialRuleVersion("",book,card,
            com.yohaku.expensetracker.domain.finance.FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",
            billing=com.yohaku.expensetracker.domain.finance.BillingRule(25,true,1,5,bank))
        r.commitFinancialRule(r.previewFinancialRule(book,card,rule))
        val id=r.saveEntry(book,EntryDraft(accountId=card,categoryId=category,date="2026-11-02",amount="1200",cardPaymentChoice="SINGLE"))
        val before=CommandUndoJournal(r,book).snapshot()
        val row=receive(book,listOf(step("cycle","entry.update","""{"targets":{"ids":["$id"]},"set":{"cardBillingMonth":"2026-12"}}""")))
        assertTrue(execute(row).requirements.any{it.kind==ConfirmationKind.USER_FACT})
        val record=r.commandExports(book,RecordScope("account",account=card)).records!!.records.single()
        assertEquals("2026-12",record.cardBillingMonth)
        assertEquals("2026-11-02",record.date);assertNull(record.cardPaymentFeeMinor)
        assertEquals("2027-01-05",db.financialDao().graph(book).first()!!.bills.single{it.active}.date)
        undo(row)
        assertEquals(before,CommandUndoJournal(r,book).snapshot())
    }

    @Test fun openingDebtAssociationWithoutForecastExportsAndUndoesWithoutPostings()=runBlocking<Unit> {
        val (book,_,_)=setup()
        val card=r.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,10000),"2026-11-01")
        val source=StatementRow(r.id(),"2026-10-17","out",FileMoney("JPY","5330"),"利用")
        val file=StatementFile("yohaku.statement",1,r.id(),book,card,"JPY",source.date,source.date,"occurred_date",true,"原本",emptyList(),listOf(source))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(file)))
        val command=receive(book,listOf(step("opening","statement.openingDebt",
            """{"batch":"${file.file_id}","row":"${source.row_id}","included":true}""")))
        assertEquals(source.row_id,execute(command).batches.single().facts.single().row)
        suspend fun associated()=r.commandExports(book,RecordScope("account",account=card)).records!!.workflows
            .single{it.kind=="statement_row" && it.id==source.row_id}.values.getValue("associationKind").jsonPrimitive.content
        assertEquals("opening",associated())
        val saved=snapshot(book)
        assertTrue(saved.postings.none{it.accountId==card})
        assertEquals(10000L,saved.balance(saved.accounts.single{it.id==card}))
        undo(command)
        assertEquals("none",associated())
    }

    @Test fun componentLinkUsesCurrentBillRevisionAndUndoKeepsOriginal()=runBlocking<Unit> {
        val (book,bank,category)=setup()
        val card=r.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
        val rule=com.yohaku.expensetracker.domain.finance.FinancialRuleVersion("",book,card,
            com.yohaku.expensetracker.domain.finance.FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",
            billing=com.yohaku.expensetracker.domain.finance.BillingRule(25,true,1,5,bank))
        r.commitFinancialRule(r.previewFinancialRule(book,card,rule))
        r.saveEntry(book,EntryDraft(accountId=card,categoryId=category,date="2026-11-02",amount="1200",cardPaymentChoice="SINGLE"))
        val file=StatementFile("yohaku.statement",1,r.id(),book,card,"JPY","2026-11-01","2026-11-30","posted_date",true,"手数料",emptyList(),emptyList(),
            statement_info=StatementInfo(original_period="2026-11",components=listOf(StatementComponent("fee",FileMoney("JPY","50"),source_ref="p2 L3"))))
        val raw=FileProtocols.json.encodeToString(file)
        r.saveStatement(book,r.previewStatement(book,raw))
        val bill=db.financialDao().graph(book).first()!!.bills.single{it.active}
        val row=receive(book,listOf(step("component","statement.componentLink",
            """{"batch":"${file.file_id}","index":0,"bill":"${bill.id}","revision":${bill.revision}}""")))
        val model=execute(row)
        assertEquals("p2 L3",model.batches.single().facts.single().sourceRef)
        assertEquals(bill.revision,db.fileWorkflowDao().statement(book,file.file_id)!!.componentLinks().getValue("0").revision)
        undo(row)
        val saved=db.fileWorkflowDao().statement(book,file.file_id)!!
        assertEquals(raw,saved.originalJson);assertTrue(saved.componentLinks().isEmpty())
    }

    @Test fun statementSupplementPreservesSourceMoneyAndForeignConfirmation()=runBlocking<Unit> {
        val (book,account,category)=setup()
        val rows=listOf(StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY","1000"),"同币种"),
            StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY","1200"),"外币",original=FileMoney("CNY","60.00")))
        val file=StatementFile("yohaku.statement",1,r.id(),book,account,"JPY","2026-11-01","2026-11-02","posted_date",true,"银行",emptyList(),rows)
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(file)))
        fun supplement(id:String,index:Int,set:String)=step(id,"statement.supplement","""{"batch":"${file.file_id}","row":"${rows[index].row_id}","occurredDate":"2026-11-02","postedDate":"2026-11-02","set":$set}""")
        val before=CommandUndoJournal(r,book).snapshot()
        val bad=receive(book,listOf(supplement("bad",0,"""{"category":"$category","amount":{"currency":"JPY","minor":2000}}""")))
        // A business-rule violation fails preview itself; nothing is written.
        val rejected=runCatching{commands.preview(bad.planId)}.exceptionOrNull()
        assertTrue(rejected is IllegalArgumentException);assertEquals("FAILED",commands.plan(bad.planId).status)
        assertEquals(before,CommandUndoJournal(r,book).snapshot())
        val good=receive(book,listOf(supplement("same",0,"""{"category":"$category"}"""),supplement("foreign",1,"""{"category":"$category"}""")))
        execute(good)
        val s=snapshot(book)
        assertEquals(listOf(1000L,1200L),s.settlements.map{it.accountMinor}.sorted())
        assertTrue(s.settlements.all{it.confirmed});assertEquals(97800L,s.balance(s.accounts.single{it.id==account}))
        assertEquals(6000L,s.events.single{it.currency=="CNY"}.amountMinor)
        undo(good);assertEquals(before,CommandUndoJournal(r,book).snapshot())
    }

    @Test fun statementRefundUsesOccurrenceAndPostingDatesIndependently()=runBlocking<Unit> {
        val (book,bank,category)=setup()
        val original=r.saveEntry(book,EntryDraft(accountId=bank,categoryId=category,amount="500",date="2026-11-01"))
        r.confirmNoActivity(book,bank,"2026-11-02","2026-11-02")
        val row=StatementRow(r.id(),"2026-11-01","in",FileMoney("JPY","200"),"退款",posted_date="2026-11-02")
        val file=StatementFile("yohaku.statement",1,r.id(),book,bank,"JPY","2026-11-01","2026-11-01","occurred_date",true,"银行",emptyList(),listOf(row))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(file)))
        val preview=execute(receive(book,listOf(step("refund","statement.supplement","""{"batch":"${file.file_id}","row":"${row.row_id}","kind":"REFUND","originalEvent":"$original","occurredDate":"2026-11-01","postedDate":"2026-11-02"}"""))))
        assertEquals("2026-11-02",preview.steps.single().risks.single{it.code=="STATEMENT_INVALIDATED"}.date)
        val s=snapshot(book);val refund=s.events.single{it.kind=="REFUND"}
        assertEquals("2026-11-01",refund.date)
        assertEquals("2026-11-02",s.settlements.single{it.eventId==refund.id}.settlementDate)
        assertEquals("2026-11-02",s.storedPostings.single{it.eventId==refund.id}.date)
    }

    @Test fun statementActualConfirmsSeparateTransferFeeWithoutChangingPrincipal()=runBlocking<Unit> {
        val (book,bank,_)=setup()
        val target=r.saveAccount(book,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
        val transfer=r.previewEntry(book,EntryDraft(kind=EntryKind.TRANSFER,accountId=bank,toAccountId=target,amount="1000",toAmount="1000",
            date="2026-11-02",toDate="2026-11-03",fromConfirmed=true,toConfirmed=false,feePosition=TransferFeePosition.SEPARATE,
            feeAccountId=bank,feeAmount="10",feeCurrency=Currency.JPY,feeDate="2026-11-02",feeConfirmed=false))
        val event=requireNotNull(r.commitEntryReview(book,transfer))
        val record=r.commandExports(book,RecordScope(mode="account",account=bank)).records!!.records.single()
        assertEquals(true,record.confirmed);assertEquals(true,record.fromConfirmed);assertEquals(false,record.toConfirmed)
        assertEquals("2026-11-02",record.fromDate);assertEquals("2026-11-03",record.toDate)
        val feePosting=record.postings.single{it.account==bank && it.deltaMinor == -10L}
        assertEquals(setOf("$event:from","$event:fee"),record.postings.filter{it.account==bank}.map{it.id}.toSet())
        val row=StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY","15"),"手续费")
        val file=StatementFile("yohaku.statement",1,r.id(),book,bank,"JPY","2026-11-01","2026-11-02","posted_date",true,"银行",emptyList(),listOf(row))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(file)))
        val plan=receive(book,listOf(step("fee","statement.confirmActual","""{"batch":"${file.file_id}","row":"${row.row_id}","entry":"$event","postingId":"${feePosting.id}","postedDate":"2026-11-02"}""")))
        execute(plan)
        val s=snapshot(book)
        assertEquals(1000L,s.events.single().amountMinor);assertEquals(1000L,s.transfers.single().toMinor)
        assertEquals(15L,s.expenseComponents.single().amountMinor);assertTrue(s.expenseComponents.single().confirmed)
        assertEquals(98985L,s.balance(s.accounts.single{it.id==bank}))
        undo(plan)
    }

    @Test fun ignoredStatementCannotSupportAnEntryUpdate()=runBlocking<Unit> {
        val (book,account,category)=setup()
        val entry=r.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="1000",date="2026-11-02"))
        val row=StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY","1000"),"消费")
        val source=StatementFile("yohaku.statement",1,r.id(),book,account,"JPY","2026-11-01","2026-11-02","posted_date",true,"银行",emptyList(),listOf(row))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(source)))
        val batch=requireNotNull(db.fileWorkflowDao().statement(book,source.file_id))
        val update=step("change","entry.update","""{"targets":{"ids":["$entry"]},"set":{"note":"核对后调整"}}""")
            .copy(evidence=StatementEvidenceRef(batch.id,row.row_id,batch.fingerprint))
        val plan=receive(book,listOf(update))
        assertTrue(commands.preview(plan.planId).executable)
        r.applyStatementAction(book,batch.id,StatementAction.Ignore(row.row_id,true))
        val error=assertThrows(IllegalArgumentException::class.java){runBlocking{commands.preview(plan.planId)}}
        assertTrue(error.message.orEmpty().contains("此行已忽略"))
        assertTrue(commands.preview(receive(book,listOf(update.copy(evidence=null))).planId).executable)
    }

    @Test fun statementsProductsAndSourceAttachmentRetryThenUndo()=runBlocking<Unit> {
        val (book,account,category)=setup()
        val draft=EntryDraft(accountId=account,categoryId=category,amount="1000",date="2026-11-02")
        r.saveDraft(book,draft)
        r.importMedia(book,draft.mediaSession,"receipt.jpg","image/jpeg",receipt=true,preserveOriginal=true){byteArrayOf(1,2,3).inputStream()}
        val entry=r.saveEntry(book,r.json.decodeFromString<EntryDraft>(r.dao.storedDraft(book)!!.json))
        val receipt=snapshot(book).receipts.single();val imageId=snapshot(book).entryReceiptImages(entry).single().id
        val source=StatementFile("yohaku.statement",1,r.id(),book,account,"JPY","2026-11-01","2026-11-02","posted_date",true,"银行",emptyList(),listOf(
            StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY","950"),"原消费"),
            StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY","300"),"补记消费")))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(source)))
        val local=UUID.randomUUID().toString();val directory=File(root,"cloud/$local").apply{mkdirs()};val file=File(directory,"source-0").apply{writeText("original-source")}
        db.cloudDao().insertTask(CloudTaskEntity(local,book,"general","源文件",null,null,"https://example.test",local,"{}",createdAt=0,updatedAt=0,purpose="command"))
        db.cloudDao().insertTransfers(listOf(CloudTransferEntity(local,0,"source.txt",file.path,file.length(),sha256("original-source"),"text/plain",fileId="uploaded-source",uploadedAt=0)))
        val before=CommandUndoJournal(r,book).snapshot()
        val row=receive(book,listOf(
            step("accept","statement.accept","""{"batch":"${source.file_id}","row":"${source.rows[0].row_id}","entry":"$entry","note":"核对差异"}"""),
            step("unlink","statement.unlink","""{"batch":"${source.file_id}","row":"${source.rows[0].row_id}"}"""),
            step("actual","statement.confirmActual","""{"batch":"${source.file_id}","row":"${source.rows[0].row_id}","entry":"$entry","postedDate":"2026-11-02"}"""),
            step("supplement","statement.supplement","""{"batch":"${source.file_id}","row":"${source.rows[1].row_id}","occurredDate":"2026-11-02","postedDate":"2026-11-02","set":{"category":"$category"}}"""),
            step("products","receipt.items.save","""{"receipt":"${receipt.id}","imageIds":["$imageId"],"items":[{"name":"牛奶","quantity":"1","unitPrice":{"currency":"JPY","minor":950},"amount":{"currency":"JPY","minor":950}}],"total":{"currency":"JPY","minor":950},"complete":true}"""),
            step("attach","attachment.attachSource","""{"entry":"$entry","sourceName":"source.txt"}""")),local)
        val preview=commands.preview(row.planId)
        assertEquals(before,CommandUndoJournal(r,book).snapshot());assertEquals("post-commit",preview.steps.last().mode)
        file.delete() // metadata still compares; the deferred physical source is unavailable.
        commands.confirm(row.planId,commandChecks(preview))
        assertEquals("RETRY",db.commandDao().planEffects(row.planId).single().status)
        assertEquals(950L,snapshot(book).events.single{it.id==entry}.amountMinor)
        assertEquals(2,snapshot(book).visibleEvents.size)
        assertEquals("牛奶",FileProtocols.json.decodeFromString<ReceiptItemsRecord>(db.fileWorkflowDao().itemsForReceipt(book,receipt.id)!!.recordJson).items.single().name)
        file.writeText("original-source")
        commands=CommandRepository(r,preferences=prefs,sourceRoot=File(root,"cloud"))
        commands.followups.retry(db.commandDao().planEffects(row.planId).single().id)
        commands.followups.resume();assertEquals(1,r.dao.attachments(book,entry).size)
        assertEquals("original-source",r.mediaFile(r.dao.file(book,r.dao.attachments(book,entry).single().fileId)!!).readText())
        undo(row)
        assertEquals(before,CommandUndoJournal(r,book).snapshot());assertTrue(r.dao.attachments(book,entry).isEmpty());assertTrue(file.exists())
        assertEquals(source,FileProtocols.statement(requireNotNull(db.fileWorkflowDao().statement(book,source.file_id)).originalJson))
        assertTrue(runCatching{commands.prepareUndo(row.planId)}.isFailure)
    }
    @Test fun allPreferencesSwitchAfterCommitAndRestoreWithConflict()=runBlocking<Unit> {
        val (book,account,category)=setup();val other=r.createBook("旅行",Currency.JPY,startDate="2026-11-01")
        val destination=r.saveCategory(book,"食品",EntryKind.EXPENSE,null)
        r.saveDraft(book,EntryDraft(accountId=account,categoryId=category,note="未补完输入",date="2026-11-02"))
        prefs.setForegroundLocation(book,true)
        prefs.saveReminderSettings(book,com.yohaku.expensetracker.domain.reminders.ReminderPreferences(enabled=true))
        val before=prefs.commandValues(book);val journal=CommandUndoJournal(r,book).snapshot()
        assertEquals(JsonPrimitive(true),before.getValue("haptics"))
        assertEquals(JsonPrimitive(false),before.getValue("scanAutoCapture"));assertEquals(JsonPrimitive(true),before.getValue("scanAutoProcess"))
        val row=receive(book,listOf(
            step("draftCategory","entryDraft.reclassify","""{"sourceCategory":"$category","category":"$destination"}"""),
            step("analysis","preferences.analysis","""{"modules":["TREND","CATEGORIES"],"pinned":["TREND"]}"""),
            step("reminders","preferences.reminders","""{"enabled":false,"monthlyReview":false,"time":"08:30","repaymentDays":[3,1],"budget":false}"""),
            step("rates","preferences.automaticRates","""{"enabled":false}"""),
            step("location","preferences.location","""{"enabled":false}"""),
            step("photos","preferences.photoStorage","""{"original":true}"""),
            step("haptics","preferences.haptics","""{"enabled":false}"""),
            step("capture","preferences.scanAutoCapture","""{"enabled":true}"""),
            step("process","preferences.scanAutoProcess","""{"enabled":false}"""),
            step("switch","book.select","""{"book":"$other"}""")))
        val preview=commands.preview(row.planId);assertEquals(book,prefs.activeBook.first());assertEquals(before,prefs.commandValues(book));assertEquals(journal,CommandUndoJournal(r,book).snapshot())
        val hapticChange=preview.steps.single{it.stepId=="haptics"}.objects.single()
        assertEquals(JsonPrimitive(true),hapticChange.before.jsonObject["haptics"]);assertEquals(JsonPrimitive(false),hapticChange.after.jsonObject["haptics"])
        for((id,key) in listOf("capture" to "scanAutoCapture","process" to "scanAutoProcess")) {
            val change=preview.steps.single{it.stepId==id}.objects.single()
            assertEquals(before.getValue(key),change.before.jsonObject[key])
            assertEquals(JsonPrimitive(key=="scanAutoCapture"),change.after.jsonObject[key])
        }
        commands.confirm(row.planId,commandChecks(preview))
        assertTrue(prefs.scanAutoCapture.first());assertFalse(prefs.scanAutoProcess.first())
        assertEquals(other,prefs.activeBook.first());assertFalse(prefs.automaticReferenceRates.first());assertTrue(prefs.photoSaveOriginal.first());assertFalse(prefs.hapticsEnabled.first())
        assertEquals("08:30",prefs.reminderSettings.first()[book]!!.time);assertFalse(book in prefs.foregroundLocationBooks.first())
        db.commandDao().planEffects(row.planId).filter{it.status=="WAITING"}.forEach{commands.followups.completeInteraction(it.id)}
        prefs.setPhotoSaveOriginal(false);prefs.setHapticsEnabled(true);prefs.setScanAutoCapture(false);prefs.setScanAutoProcess(true)
        val inverse=commands.prepareUndo(row.planId);val blocked=commands.preview(inverse.planId)
        assertFalse(blocked.executable);assertTrue(blocked.conflicts.any{it.type=="preference"&&it.key=="photoOriginal"});assertTrue(blocked.conflicts.any{it.type=="preference"&&it.key=="haptics"})
        assertTrue(blocked.conflicts.any{it.type=="preference"&&it.key=="scanAutoCapture"});assertTrue(blocked.conflicts.any{it.type=="preference"&&it.key=="scanAutoProcess"})
        assertTrue(runCatching{commands.confirm(inverse.planId,commandChecks(blocked))}.isFailure)
        prefs.setPhotoSaveOriginal(true);prefs.setHapticsEnabled(false);prefs.setScanAutoCapture(true);prefs.setScanAutoProcess(false);undo(row)
        assertEquals(before,prefs.commandValues(book));assertCommandRowsRestored(journal,CommandUndoJournal(r,book).snapshot(),restoredDraft=true)
        // An already queued v37 preference has no monthlyReview field. Upgrade uses its default.
        val legacyBefore=JsonObject(before.getValue("reminders").jsonObject.filterKeys{it!="monthlyReview"})
        val legacyAfter=JsonObject(legacyBefore+("enabled" to JsonPrimitive(false)))
        prefs.applyCommandPreference("legacy-reminders",book,"reminders",legacyBefore,legacyAfter)
        assertFalse(prefs.reminderSettings.first()[book]!!.enabled);assertTrue(prefs.reminderSettings.first()[book]!!.monthlyReview)
    }
    @Test fun csvBatchTrashRetainsLaterEditsAndUndoRestoresExactRows()=runBlocking<Unit> {
        val (book,account,category)=setup()
        val document=CsvParser.read("date,amount,note\n2026-11-02,100,one\n2026-11-02,200,two\n".toByteArray(),"UTF-8",",",true)
        val settings=CsvSettings(accountId=account,rule="EXPENSE",columns=mapOf("date" to 0,"amount" to 1,"note" to 2),defaults=mapOf("EXPENSE" to category))
        val review=r.csvPreview(book,document,settings,emptyMap());assertTrue(review.rows.toString(),review.canImport)
        val batch=r.importCsv(book,"source.csv","source-hash",document,settings,emptyMap(),review)
        val event=snapshot(book).visibleEvents.first();r.saveEntry(book,snapshot(book).editingEntryDraft(event).copy(note="后来编辑"))
        val before=CommandUndoJournal(r,book).snapshot()
        val row=receive(book,listOf(step("undoCsv","csvBatch.undo","""{"batch":"${batch.id}"}""")))
        execute(row)
        val s=snapshot(book);assertTrue(s.visibleEvents.isEmpty());assertEquals(2,s.events.size);assertEquals("后来编辑",s.events.single{it.id==event.id}.note)
        assertNotNull(db.csvImportDao().batch(book,batch.id));undo(row)
        assertEquals(before,CommandUndoJournal(r,book).snapshot())
    }
    @Test fun interruptedPreferenceWriteResumesWithoutOverwritingLaterUserChange()=runBlocking<Unit> {
        val (book,_,_)=setup()
        for((key,initial) in listOf("haptics" to true,"scanAutoCapture" to false,"scanAutoProcess" to true)) {
            var writes=0
            commands=CommandRepository(r,preferences=prefs,afterEffectWrite={writes++;throw CancellationException("simulated process stop")})
            val row=receive(book,listOf(step("preference","preferences.$key","""{"enabled":${!initial}}""")))
            val preview=commands.preview(row.planId)
            assertTrue(runCatching{commands.confirm(row.planId,commandChecks(preview))}.exceptionOrNull() is CancellationException)
            assertEquals("EXECUTED",commands.plan(row.planId).status);assertEquals("RUNNING",db.commandDao().planEffects(row.planId).single().status)
            assertEquals(JsonPrimitive(!initial),prefs.commandValues(book).getValue(key))
            when(key){"haptics"->prefs.setHapticsEnabled(initial);"scanAutoCapture"->prefs.setScanAutoCapture(initial);else->prefs.setScanAutoProcess(initial)}
            commands=CommandRepository(r,preferences=prefs)
            commands.followups.resume();commands.followups.resume()
            assertEquals(JsonPrimitive(initial),prefs.commandValues(book).getValue(key));assertEquals(1,writes);assertEquals("DONE",db.commandDao().planEffects(row.planId).single().status)
            assertEquals(2,db.commandDao().planEffects(row.planId).single().attempts)
        }
    }
    @Test fun interactiveDraftIsCreatedOnceAndNeverSubmitted()=runBlocking<Unit> {
        val (book,_,_)=setup()
        val row=receive(book,listOf(step("draft","entry.prepareDraft","""{"set":{"merchant":"待补完","note":"请补金额"}}"""),step("export","backup.export","{}")))
        val preview=execute(row);assertTrue(preview.steps.all{it.mode=="interactive"&&!it.undo.available})
        assertTrue(snapshot(book).visibleEvents.isEmpty());val draft=r.dao.storedDraft(book)!!
        assertEquals("",r.json.decodeFromString<EntryDraft>(draft.json).amount)
        commands=CommandRepository(r,preferences=prefs);commands.followups.resume()
        assertEquals(draft,r.dao.storedDraft(book));assertTrue(db.commandDao().planEffects(row.planId).all{it.status=="WAITING"})
        assertTrue(runCatching{commands.prepareUndo(row.planId)}.isFailure)
        commands.followups.completeInteraction(db.commandDao().planEffects(row.planId).first().id)
        assertTrue(snapshot(book).visibleEvents.isEmpty());assertEquals(draft,r.dao.storedDraft(book))
    }
}
