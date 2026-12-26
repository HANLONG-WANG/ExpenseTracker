package com.yohaku.expensetracker

import com.yohaku.expensetracker.data.files.*
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.time.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CommandFinanceExecutionTest {
    private lateinit var db:YohakuDatabase
    private lateinit var r:LedgerRepository
    private lateinit var commands:CommandRepository
    private var now=Instant.parse("2026-11-02T03:00:00Z")
    private val clock=object:Clock(){override fun getZone()=ZoneId.of("Asia/Tokyo");override fun withZone(zone:ZoneId):Clock=Clock.fixed(now,zone);override fun instant()=now}
    @Before fun open(){db=Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,YohakuDatabase::class.java).build();r=LedgerRepository(db,clock);commands=CommandRepository(r)}
    @After fun close(){db.close()}
    private fun step(id:String,name:String,input:String)=CommandStep(id,name,1,commandJson.parseToJsonElement(input).jsonObject)
    private fun ref(step:String,role:String)="""{"ref":"$step","output":"$role"}"""
    private suspend fun setup():Pair<String,String>{val b=r.createBook("金融组合",Currency.JPY,startDate="2026-11-01");return b to r.saveAccount(b,"银行・銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,300000),"2026-11-01")}
    private suspend fun card(b:String,name:String,amount:Long)=r.saveAccount(b,name,AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,amount),"2026-11-01")
    private suspend fun receive(b:String,steps:List<CommandStep>):CommandPlanEntity {
        val p=CommandPlan("yohaku.command-plan",1,UUID.randomUUID().toString(),b,commands.registry.catalogDigest,r.commandExports(b,RecordScope()).context.contextDigest,"金融与额度组合",steps=steps)
        return commands.receive(commandClaim(p,resultId=p.plan_id,localId=p.plan_id),"https://example.test",p.context_digest)
    }
    private suspend fun cycle(b:String,steps:List<CommandStep>,verify:suspend (ConfirmationModel,FinancialReviewState)->Unit) {
        val original=CommandUndoJournal(r,b).snapshot();val row=receive(b,steps);assertEquals(row.error,"PENDING",row.status)
        val preview=commands.preview(row.planId);assertTrue(preview.conflicts.toString()+preview.steps.filter{it.missing.isNotEmpty()}.map{it.stepId to it.missing},preview.executable);assertTrue(preview.steps.all{it.undo.available});assertEquals(original,CommandUndoJournal(r,b).snapshot())
        now=now.plusSeconds(2);val rerun=commands.preview(row.planId);assertNull(CommandConfirmationComparator.firstDifference(preview,rerun))
        commands.confirm(row.planId,commandChecks(rerun));verify(rerun,r.financialReviewState(b,preserveLedgerInputs=true))
        undo(b,row.planId,original)
    }
    private suspend fun undo(b:String,id:String,original:Map<String,Pair<String,JsonObject>>) {
        val executed=CommandUndoJournal(r,b).snapshot();val inverse=commands.prepareUndo(id);val model=commands.preview(inverse.planId)
        assertTrue(model.conflicts.toString(),model.executable);assertEquals(executed,CommandUndoJournal(r,b).snapshot())
        commands.confirm(inverse.planId,commandChecks(model));assertEquals(original,CommandUndoJournal(r,b).snapshot());assertEquals("UNDONE",commands.plan(id).status)
        db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use{assertFalse(it.moveToFirst())}
    }
    @Test fun wholePeriodRevisionsReplaceOnlyCoveredBillsAndUndoRestoresDates()=runBlocking<Unit> {
        val (book,bank)=setup()
        val card=card(book,"引落額",0)
        val rule=FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",BillingRule(30,true,1,10,bank))
        r.commitFinancialRule(r.previewFinancialRule(book,card,rule))
        val category=r.saveCategory(book,"買物",EntryKind.EXPENSE,null)
        for((name,amount) in listOf("A" to "12000","B" to "500"))
            r.saveEntry(book,EntryDraft(accountId=card,categoryId=category,amount=amount,date="2026-11-02",merchant=name,cardPaymentChoice="SINGLE"))
        val initial=r.financialReviewState(book)
        val bill=initial.finance.bills.single{it.totalMinor==12000L}
        val period="2026-11"
        val request=requestId(book,card,period,"JPY")
        val input=FinancialRequestInput(request,card,period,"JPY",0,"2026-12-10",bank,"manual",10000,"confirmed","gross",
            "2026-11-02T12:00:00+09:00","selected",listOf(bill.id))
        fun command(v:FinancialRequestInput)=CommandStep("period","financialRequest.confirm",1,encoded(v).jsonObject)
        val today=LocalDate.parse("2026-11-02")
        fun debits(state:FinancialReviewState)=state.ledger.cashTimeline(state.finance,today,today.plusMonths(2)).steps.map{it.item}
        for(amount in listOf(10000L,14000L)){
            val file=StatementFile("yohaku.statement",1,r.id(),book,card,"JPY","2026-11-01","2026-11-30","posted_date",false,"請求書",
                listOf("p.2"),emptyList(),StatementInfo(original_period=period,payment_date=input.paymentDate,scope="whole_period",status="confirmed",
                    total=FileMoney("JPY",amount.toString()),components_complete=false))
            r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(StatementFile.serializer(),file)),acceptOverlap=true)
            val v=input.copy(amountMinor=amount,dateSource="platform",sourceBatchId=file.file_id)
            cycle(book,listOf(command(v))){model,state->
                val effect=model.steps.single().objects.single{it.type=="requestPeriod"}.after.jsonObject
                assertFalse(effect.getValue("detailsVerified").jsonPrimitive.boolean)
                assertEquals(amount,debits(state).single{it.kind=="REQUEST"}.amountMinor)
                assertTrue(debits(state).single{it.kind=="REQUEST"}.pendingRequestDetails)
                assertEquals(500L,debits(state).single{it.kind=="BILL"}.amountMinor)
                assertEquals(amount+500,state.ledger.financialAccountSummary(state.finance,card,today.toString()).nextNeed)
            }
        }
        r.commitRequest(r.previewRequest(book,input))
        val revised=input.copy(expectedVersion=1,paymentDate="2026-12-14")
        cycle(book,listOf(command(revised))){_,state->
            assertEquals(2,state.finance.requests.size)
            assertEquals(listOf("2026-12-14"),debits(state).filter{it.kind=="REQUEST"}.map{it.date})
            assertTrue(debits(state).none{it.id=="bill:"+bill.id})
        }
        assertEquals("2026-12-10",debits(r.financialReviewState(book)).single{it.kind=="REQUEST"}.date)
    }

    @Test fun matchingPeriodTotalsNeverConfirmOffsettingUnreviewedRows()=runBlocking<Unit> {
        val (book,bank)=setup()
        val card=card(book,"請求照合",0)
        r.commitFinancialRule(r.previewFinancialRule(book,card,FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",BillingRule(30,true,1,10,bank))))
        val category=r.saveCategory(book,"生活",EntryKind.EXPENSE,null)
        for((i,n) in listOf(1000,2000).withIndex())r.saveEntry(book,EntryDraft(accountId=card,categoryId=category,
            amount=n.toString(),date="2026-11-02",merchant="store$i",cardPaymentChoice="SINGLE"))
        val rows=listOf("1300","1700").mapIndexed{i,n->StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY",n),"store$i",payment=StatementPayment("single"))}
        val source=StatementFile("yohaku.statement",1,r.id(),book,card,"JPY","2026-11-01","2026-11-30","posted_date",true,"請求書",emptyList(),rows,
            StatementInfo(total=FileMoney("JPY","3000"),original_period="2026-11",payment_date="2026-12-10",scope="whole_period",status="confirmed",components_complete=true))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(StatementFile.serializer(),source)))
        val v=FinancialRequestInput(requestId(book,card,"2026-11","JPY"),card,"2026-11","JPY",0,"2026-12-10",bank,"platform",3000,"confirmed","gross",
            "2026-11-30T20:00:00+09:00","period",emptyList(),sourceBatchId=source.file_id)
        val review=r.previewRequest(book,v)
        assertTrue(review.detail.totalsMatch);assertFalse(review.detail.detailsVerified)
        assertTrue(review.detail.pendingRows.containsAll(rows.map{it.row_id}));assertTrue(review.detail.verifiedBills.isEmpty())
        assertTrue(runCatching{r.previewRequest(book,v.copy(confirmBillIds=review.detail.composition.bills.map{it.bill.id}))}.isFailure)
        r.commitRequest(review)
        assertTrue(r.financialReviewState(book).finance.bills.none{it.confirmed})
        // Replace the incomplete comparison with the individually evidenced statement, without a printed total.
        r.undoLocalReview(book,"request:"+v.requestId,db.fileWorkflowDao().localUndo(book,"request:"+v.requestId)!!.token)
        r.deleteStatement(book,source.file_id)
        val exact=source.copy(file_id=r.id(),rows=rows.mapIndexed{i,row->row.copy(settlement=FileMoney("JPY",listOf("1000","2000")[i]))},
            statement_info=source.statement_info!!.copy(total=null))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(StatementFile.serializer(),exact)))
        val batch=v.copy(sourceBatchId=exact.file_id,amountMinor=null,confirmBillIds=review.detail.composition.bills.map{it.bill.id})
        val checked=r.previewRequest(book,batch)
        assertTrue(checked.detail.detailsVerified);assertFalse(checked.detail.totalsMatch);assertEquals(3000L,checked.detail.localMinor)
        r.commitRequest(checked)
        assertTrue(r.financialReviewState(book).finance.bills.all{it.confirmed})
        r.undoLocalReview(book,"request:"+v.requestId,db.fileWorkflowDao().localUndo(book,"request:"+v.requestId)!!.token)
        assertTrue(r.financialReviewState(book).finance.bills.none{it.confirmed})
        assertNotNull(db.fileWorkflowDao().statement(book,exact.file_id))
    }

    @Test fun existingDebitPartialEvidenceThenClearingUsesSamePostingAndUndoRestoresBothStages()=runBlocking<Unit> {
        val (book,bank)=setup()
        val debt=card(book,"二期",4800)
        fun yen(n:Long)=Money(Currency.JPY,n)
        val plan=checkNotNull(r.commitManualFinancialPlan(r.previewManualFinancialPlan(book,ManualFinancialPlanInput(debt,"二期",FinanceMode.SINGLE,
            listOf(KnownBillInput("2026-11-10",3000,2900,100,bank),KnownBillInput("2026-12-10",2000,1900,100,bank)),4800,true))))
        val (a,b)=db.financialDao().bills(book,plan).sortedBy{it.date}
        val cat=r.saveCategory(book,"仮払",EntryKind.EXPENSE,null)
        val debit=r.saveEntry(book,EntryDraft(accountId=bank,categoryId=cat,amount="5000",date="2026-11-02"))
        val state=r.financialReviewState(book)
        val posting=state.ledger.reconciliationPostings().single{it.eventId==debit}.postingId
        val row=StatementRow(r.id(),"2026-11-02","out",FileMoney("JPY","5000"),"引落")
        val file=StatementFile("yohaku.statement",1,r.id(),book,bank,"JPY",row.date,row.date,"posted_date",false,"銀行",emptyList(),listOf(row))
        r.saveStatement(book,r.previewStatement(book,FileProtocols.json.encodeToString(StatementFile.serializer(),file)))
        r.acceptStatementDifference(r.previewStatementDifference(book,file.file_id,row.row_id,posting,"通帳"))
        val pending=FinancialRepaymentInput(bank,debt,yen(5000),row.date,cashOnly=true,eventId=debit,sourceFee=yen(0),
            allocations=listOf(RepaymentAllocationInput(billId=a.id,credited=yen(3000),creditEvidence="返済明細 A"),
                RepaymentAllocationInput(billId=b.id)))
        fun command(name:String,v:FinancialRepaymentInput)=CommandStep("repay",name,1,JsonObject(encoded(v).jsonObject-"platformConfirmed"))
        fun verify(s:FinancialReviewState,principal:Long,due:List<Long>,reserve:List<Long>){
            val ledger=s.ledger
            assertEquals(1,ledger.postings.count{it.accountId==bank&&it.deltaMinor<0})
            assertEquals(295000L,ledger.balance(ledger.accounts.single{it.id==bank}))
            assertEquals(principal,ledger.balance(ledger.accounts.single{it.id==debt}))
            val bills=ledger.financialAccountSummary(s.finance,debt,row.date).rows
            assertEquals(due,bills.map{it.outstanding.totalMinor})
            assertEquals(reserve,bills.map{it.cashRequiredMinor})
            val original=ledger.reviewStatements(s.finance.statementBatches,s.finance.statementDecisions).single().decisions.single()
            assertTrue(original.active);assertEquals(posting,original.saved.postingId)
        }
        val duplicate=pending.copy(eventId=null)
        assertThrows(IllegalArgumentException::class.java){runBlocking{r.previewRepayment(book,duplicate)}}
        val blocked=receive(book,listOf(command("financialRepayment.save",duplicate)))
        assertThrows(IllegalArgumentException::class.java){runBlocking{commands.preview(blocked.planId)}}
        val initial=CommandUndoJournal(r,book).snapshot()
        val first=receive(book,listOf(command("financialRepayment.save",pending)))
        val preview=commands.preview(first.planId);assertTrue(preview.executable)
        commands.confirm(first.planId,commandChecks(preview))
        val partial=r.financialReviewState(book)
        verify(partial,4800,listOf(3000L,2000L),listOf(0L,2000L))
        assertEquals(2000L,partial.ledger.repayments.single().unexplainedMinor)
        val complete=pending.copy(cashOnly=false,received=yen(5000),principal=yen(4800),interest=yen(200),fee=yen(0),clearingDate=row.date,
            expectedEventRevision=partial.ledger.visibleById.getValue(debit).revision,
            allocations=listOf(pending.allocations.first().copy(principalMinor=2900,interestMinor=100,feeMinor=0),
                RepaymentAllocationInput(billId=b.id,principalMinor=1900,interestMinor=100,feeMinor=0,credited=yen(2000),creditEvidence="返済明細 B")))
        cycle(book,listOf(command("financialRepayment.confirm",complete))){_,cleared->
            verify(cleared,0,listOf(0L,0L),listOf(0L,0L));assertEquals(0L,cleared.ledger.repayments.single().unexplainedMinor)
        }
        verify(r.financialReviewState(book),4800,listOf(3000L,2000L),listOf(0L,2000L))
        undo(book,first.planId,initial)
        assertEquals("EXPENSE",r.financialReviewState(book).ledger.visibleById.getValue(debit).kind)
    }

    @Test fun earlyDeferredFeeAndWaiverUseActualChargesAndUndoTogether()=runBlocking<Unit>{
        val (book,bank)=setup()
        val card=card(book,"カード",10000)
        r.commitFinancialRule(r.previewFinancialRule(book,card,FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",BillingRule(30,true,1,10,bank))))
        val category=r.saveCategory(book,"買物",EntryKind.EXPENSE,null)
        val event=r.saveEntry(book,EntryDraft(accountId=card,categoryId=category,amount="30000",date="2026-11-02",cardPaymentChoice="DEFERRED",cardPaymentMonth="2027-02"))
        val plan=r.commitManualFinancialPlan(r.previewManualFinancialPlan(book,ManualFinancialPlanInput(card,"分割",FinanceMode.INSTALLMENT,
            listOf(KnownBillInput("2026-12-10",10400,10000,400,bank)),10000,true)))!!
        val f=r.financialReviewState(book).finance
        val deferred=f.bills.single{it.planId==f.plans.single{p->p.sourceEventId==event}.id}
        val installment=f.bills.single{it.planId==plan}
        val payment=FinancialRepaymentInput(bank,card,Money(Currency.JPY,40300),"2026-11-02",clearingDate="2026-11-02",type=RepaymentType.EARLY,
            allocations=listOf(RepaymentAllocationInput(deferred.id,null,30000,0,300,finalBillFeeMinor=300),RepaymentAllocationInput(installment.id,null,10000,0,0,finalBillFeeMinor=0)))
        cycle(book,listOf(CommandStep("repay","financialRepayment.confirm",1,JsonObject(encoded(payment).jsonObject-"platformConfirmed")))){_,saved->
            val p=saved.ledger.repayments.single()
            assertEquals(40300L,p.receivedMinor);assertEquals(40000L,p.principalMinor);assertEquals(300L,p.feeMinor)
            assertTrue(saved.ledger.financialAccountSummary(saved.finance,card,p.clearingDate!!).rows.all{it.outstanding.settled&&it.cashRequiredMinor==0L})
        }
    }

    @Test fun pendingRepaymentRejectsOverAllocationLocallyAndThroughCloudCommand()=runBlocking<Unit> {
        val (b,bank)=setup();val debt=card(b,"待确认",2000)
        val plan=checkNotNull(r.commitManualFinancialPlan(r.previewManualFinancialPlan(b,ManualFinancialPlanInput(debt,"两期",FinanceMode.SINGLE,
            listOf(KnownBillInput("2026-12-10",1000,1000,0,bank),KnownBillInput("2027-01-10",1000,1000,0,bank)),2000,true))))
        val bills=db.financialDao().bills(b,plan)
        val input=FinancialRepaymentInput(bank,debt,Money(Currency.JPY,1000),"2026-11-02",principal=Money(Currency.JPY,1000),
            allocations=bills.map{RepaymentAllocationInput(billId=it.id,principalMinor=1000,interestMinor=0,feeMinor=0)})
        val before=CommandUndoJournal(r,b).snapshot()
        assertThrows(IllegalArgumentException::class.java){runBlocking{r.previewRepayment(b,input)}}
        val payload=commandJson.encodeToJsonElement(FinancialRepaymentInput.serializer(),input).jsonObject.filterKeys{it!="platformConfirmed"}
        val row=receive(b,listOf(CommandStep("pending","financialRepayment.save",1,JsonObject(payload))))
        assertThrows(IllegalArgumentException::class.java){runBlocking{commands.preview(row.planId)}}
        assertEquals(before,CommandUndoJournal(r,b).snapshot())
        val valid=input.copy(received=Money(Currency.JPY,1000),interest=Money(Currency.JPY,0),fee=Money(Currency.JPY,0),
            allocations=input.allocations.map{it.copy(principalMinor=500)})
        val validPayload=commandJson.encodeToJsonElement(FinancialRepaymentInput.serializer(),valid).jsonObject.filterKeys{it!="platformConfirmed"}
        val accepted=receive(b,listOf(CommandStep("pending","financialRepayment.save",1,JsonObject(validPayload))))
        val preview=commands.preview(accepted.planId);assertTrue(preview.executable)
        commands.confirm(accepted.planId,commandChecks(preview))
        val state=r.financialReviewState(b);assertFalse(state.ledger.repayments.single().platformConfirmed)
        assertEquals(299000L,state.ledger.balance(state.ledger.accounts.first{it.id==bank}))
        assertEquals(1000L,state.ledger.cashTimeline(state.finance,LocalDate.parse("2026-11-02"),LocalDate.parse("2027-01-31")).steps.filter{it.item.kind=="BILL"}.sumOf{it.item.amountMinor!!})
    }
    @Test fun trashingCardPurchaseThroughCloudRetiresItsPredictionAndUndoRestoresIt()=runBlocking<Unit> {
        val (b,bank)=setup();val c=card(b,"一次付卡",0)
        r.commitFinancialRule(r.previewFinancialRule(b,c,FinancialRuleVersion("",b,c,FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",BillingRule(15,true,1,10,bank))))
        val cat=r.saveCategory(b,"生活",EntryKind.EXPENSE,null)
        val e=r.saveEntry(b,EntryDraft(accountId=c,categoryId=cat,amount="1000",date="2026-11-02",merchant="買物",cardPaymentChoice="SINGLE"))
        val plan=db.financialDao().graph(b).first()!!.plans.single{it.sourceEventId==e}
        cycle(b,listOf(step("trash","entry.lifecycle","""{"entry":"$e","operation":"TRASH"}"""))){_,s->
            assertFalse(s.finance.plans.single{it.id==plan.id}.active);assertTrue(s.finance.bills.none{it.planId==plan.id&&it.active})
        }
        assertTrue(db.financialDao().graph(b).first()!!.plans.single{it.id==plan.id}.active)
    }
    @Test fun repaymentRestoreCannotReuseBillCapacityLocallyOrThroughCloudCommand()=runBlocking<Unit> {
        val (b,bank)=setup();val debt=card(b,"还款恢复",1000)
        val plan=checkNotNull(r.commitManualFinancialPlan(r.previewManualFinancialPlan(b,ManualFinancialPlanInput(debt,"账单",FinanceMode.SINGLE,
            listOf(KnownBillInput("2026-12-10",1000,1000,0,bank)),1000,true))))
        val bill=db.financialDao().bills(b,plan).single()
        val input=FinancialRepaymentInput(bank,debt,Money(Currency.JPY,1000),"2026-11-02",Money(Currency.JPY,1000),Money(Currency.JPY,1000),Money(Currency.JPY,0),Money(Currency.JPY,0),
            platformConfirmed=true,clearingDate="2026-11-02",allocations=listOf(RepaymentAllocationInput(billId=bill.id,principalMinor=1000,interestMinor=0,feeMinor=0)))
        val first=checkNotNull(r.commitFinancialLedger(r.previewRepayment(b,input)));r.deleteEntry(b,first)
        val stale=r.previewEntryLifecycle(b,first,EntryLifecycleOperation.RESTORE)
        val second=checkNotNull(r.commitFinancialLedger(r.previewRepayment(b,input)))
        assertFalse(r.commitEntryLifecycle(stale))
        val before=CommandUndoJournal(r,b).snapshot()
        assertThrows(IllegalArgumentException::class.java){runBlocking{r.restoreEntry(b,first)}}
        val row=receive(b,listOf(step("restore","entry.lifecycle","""{"entry":"$first","operation":"RESTORE"}""")))
        assertThrows(IllegalArgumentException::class.java){runBlocking{commands.preview(row.planId)}}
        assertEquals(before,CommandUndoJournal(r,b).snapshot())
        r.deleteEntry(b,second)
        val preview=commands.preview(row.planId);assertTrue(preview.executable)
        commands.confirm(row.planId,commandChecks(preview))
        val state=r.financialReviewState(b);assertEquals(first,state.ledger.visibleEvents.single().id)
        assertEquals(0L,state.ledger.billOutstanding(bill).totalMinor)
    }
    @Test fun multipleCardsInstallmentsPoolFactsBindToChangedObjectsAndWholeUndo()=runBlocking<Unit> {
        val (b,bank)=setup();val a=card(b,"分期卡",12000);val c=card(b,"循环卡",10000)
        val steps=commandFinanceSteps(bank,a,c);val row=receive(b,steps);val before=CommandUndoJournal(r,b).snapshot()
        val first=commands.preview(row.planId);assertTrue(first.executable);assertEquals(before,CommandUndoJournal(r,b).snapshot())
        assertEquals(2,first.requirements.count{it.kind==ConfirmationKind.USER_FACT})
        try{commands.confirm(row.planId,emptySet());fail("phone facts required")}catch(_:IllegalArgumentException){}
        assertEquals(before,CommandUndoJournal(r,b).snapshot())
        now=now.plusSeconds(2);assertNull(CommandConfirmationComparator.firstDifference(first,commands.preview(row.planId)))
        r.saveAccount(b,"已核对的新卡名",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,10000),"2026-11-01",c)
        val changed=CommandUndoJournal(r,b).snapshot()
        try{commands.confirm(row.planId,commandChecks(first));fail("changed fact must invalidate old checks")}catch(_:CommandRepreviewRequired){}
        assertNull(commands.confirmation(commands.plan(row.planId)));assertEquals(changed,CommandUndoJournal(r,b).snapshot())
        val fresh=commands.preview(row.planId);assertNotEquals(commandChecks(first),commandChecks(fresh))
        try{commands.confirm(row.planId,commandChecks(first));fail("old declaration binding must not carry over")}catch(_:IllegalArgumentException){}
        commands.confirm(row.planId,commandChecks(fresh));val state=r.financialReviewState(b)
        assertEquals(2,state.finance.plans.size);assertEquals(4,state.finance.bills.size);assertEquals(120L,state.finance.bills.sumOf{it.feeMinor?:0})
        assertTrue(fresh.net.any{it.type=="cashForecast"&&it.before!=it.after})
        assertTrue(fresh.requirements.filter{it.kind==ConfirmationKind.USER_FACT}.all{it.zh.contains("2026-11-01")})
        assertTrue(fresh.requirements.any{it.zh.contains(Money(Currency.JPY,12000).display())})
        undo(b,row.planId,changed)
    }
    @Test fun documentedMinimumRuleBorrowingAndPoolUndoAsOneBatch()=runBlocking<Unit> {
        val (book,bank)=setup()
        val loan=r.saveAccount(book,"借入先",AccountType.LOAN,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
        val protocol=InstrumentationRegistry.getInstrumentation().targetContext.assets.open("yohaku-command-protocol-v1.md").bufferedReader().use{it.readText()}
        val rule=protocol.substringAfter("### 循环贷款共同月还").substringAfter("```json").substringBefore("```").replace("bank-id",bank)
        cycle(book,listOf(step("terms","financialRule.addVersion","""{"account":"$loan","rule":$rule}"""),
            step("draw","financialBorrowing.save","""{"accountId":"$loan","name":"借入","mode":"CREDIT_LINE","principal":{"currency":"JPY","minor":250000},"date":"2026-11-02","fundingAccountId":"$bank","received":{"currency":"JPY","minor":250000}}"""),
            step("pool","financialPool.save","""{"accountId":"$loan","name":"共同月还","mode":"CREDIT_LINE","openingMinor":0,"sourceDate":"TRANSACTION","candidateCount":2,"minimumPaymentOnly":true}""")
        )){review,state->
            assertTrue(review.requirements.any{it.kind==ConfirmationKind.USER_FACT})
            val bill=state.finance.bills.single{it.active}
            assertEquals(10000L,bill.totalMinor);assertNull(bill.principalMinor)
            assertEquals(1,state.finance.contracts.size)
            assertTrue(state.finance.contractPlans.isEmpty())
        }
    }
    @Test fun unknownLastBillPrincipalBlocksTheWholePredictionBatch()=runBlocking<Unit> {
        val (b,bank)=setup();val a=card(b,"未知拆分",10000)
        val rule=FinancialRuleVersion("",b,a,FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",billing=BillingRule(31,true,1,27,bank))
        r.commitFinancialRule(r.previewFinancialRule(b,a,rule))!!
        val plan=r.commitManualFinancialPlan(r.previewManualFinancialPlan(b,ManualFinancialPlanInput(a,"已知总额",FinanceMode.SINGLE,
            listOf(KnownBillInput("2026-12-27",5000,paymentAccountId=bank)),principalMinor=10000,opening=true)))!!
        val before=CommandUndoJournal(r,b).snapshot()
        val row=receive(b,listOf(
            step("budget","budget.save","""{"month":"2026-11","amount":{"currency":"JPY","minor":12345}}"""),
            step("forecast","financialPrediction.save","""{"account":"$a","name":"已知总额","mode":"SINGLE","plan":"$plan","openingPrincipalMinor":10000,"terms":{"agreementDate":"2026-11-01","paymentDates":["2026-12-27"]}}""")))
        val preview=commands.preview(row.planId)
        assertFalse(preview.executable)
        assertEquals(listOf("plan.confirmedPrincipal"),preview.steps.single{it.stepId=="forecast"}.missing)
        assertEquals(before,CommandUndoJournal(r,b).snapshot())
        try{commands.confirm(row.planId,commandChecks(preview));fail("incomplete prediction must block the batch")}catch(_:IllegalStateException){}
        assertEquals(before,CommandUndoJournal(r,b).snapshot())
        val bill=db.financialDao().bills(b,plan).single()
        assertEquals(5000L,bill.totalMinor);assertNull(bill.principalMinor);assertNull(bill.feeMinor)
        assertFalse(db.financialDao().plan(b,plan)!!.complete)
    }

    @Test fun arrangedPredictionRecalculationKeepsFeesAndRejectsPreAgreementInterest()=runBlocking<Unit> {
        val (b,bank)=setup();val a=card(b,"办理后重算",0);val category=r.saveCategory(b,"购物",EntryKind.EXPENSE,null)
        val event=r.saveEntry(b,EntryDraft(accountId=a,categoryId=category,amount="10000",date="2026-11-01"))
        val original=r.commitManualFinancialPlan(r.previewManualFinancialPlan(b,ManualFinancialPlanInput(a,"原一次付",FinanceMode.SINGLE,
            listOf(KnownBillInput("2026-12-10",10000,10000,0,bank)),10000,true,sourceEventId=event)))!!
        val rule=FinancialRuleVersion("",b,a,FinanceMode.REVOLVING,"2026-11-01","Asia/Tokyo",billing=BillingRule(30,true,1,10,bank),
            revolving=RevolvingRule(InterestRule("0.12",ChargeFrequency.DAILY,BalanceBasis.EVENT_BALANCE,true,true,365,ChargeRounding.PERIOD_TOTAL,"DOWN",FirstCharge.NORMAL),PaymentMethod.FIXED_PRINCIPAL,5000,allocation=AllocationOrder.FEES_FIRST,automatic=false))
        r.commitFinancialRule(r.previewFinancialRule(b,a,rule))!!
        val terms=FinancialScheduleTerms("2026-11-02",listOf("2026-12-10","2027-01-10"),listOf(AccrualWindow("2026-11-02","2026-11-30"),AccrualWindow("2026-12-01","2026-12-30")))
        val plan=r.commitFinancialArrangement(r.previewFinancialArrangement(b,FinancialArrangementInput(original,"已办理循环",FinanceMode.REVOLVING,terms,bank,OriginalFeeTreatment.RETAIN,300)),"2026-11-02T00:00:00Z",true)!!
        val saved=r.json.decodeFromString<FinancialPredictionInput>(db.financialDao().plan(b,plan)!!.termsJson!!)
        val before=CommandUndoJournal(r,b).snapshot()
        fun forecast(t:FinancialScheduleTerms)=step("forecast","financialPrediction.save","""{"account":"$a","name":"已办理循环","mode":"REVOLVING","plan":"$plan","sourceEvent":"$event","paymentAccount":"$bank","terms":${encoded(t)}}""")
        val budget=step("budget","budget.save","""{"month":"2026-11","amount":{"currency":"JPY","minor":12345}}""")
        for(fees in listOf(emptyList(),listOf(AdditionalPeriodFee(1,100)))) {
            val row=receive(b,listOf(budget,forecast(saved.terms.copy(additionalFees=fees))))
            assertThrows(IllegalArgumentException::class.java){runBlocking{commands.preview(row.planId)}}
            assertEquals(before,CommandUndoJournal(r,b).snapshot())
        }
        val invalid=receive(b,listOf(budget,forecast(saved.terms.copy(accrualWindows=listOf(AccrualWindow("2026-11-01","2026-11-30"))+terms.accrualWindows.drop(1)))))
        val preview=commands.preview(invalid.planId)
        assertFalse(preview.executable)
        assertEquals(listOf("plan.accrualBeforeAgreement"),preview.steps.single{it.stepId=="forecast"}.missing)
        assertEquals(before,CommandUndoJournal(r,b).snapshot())
        assertThrows(IllegalStateException::class.java){runBlocking{commands.confirm(invalid.planId,commandChecks(preview))}}
        assertEquals(before,CommandUndoJournal(r,b).snapshot())
        val originalBills=db.financialDao().bills(b,plan).sortedBy{it.number}
        val candidates=step("forecast","financialPrediction.save","""{"account":"$a","name":"已办理循环","mode":"REVOLVING","plan":"$plan","sourceEvent":"$event","paymentAccount":"$bank","candidates":{"agreementDate":"2026-11-02","count":2,"firstDate":"2026-12-10","firstEnd":"2026-11-30","firstPeriodNumber":1}}""")
        cycle(b,listOf(candidates)) {_,state->
            val definition=r.json.decodeFromString<FinancialPredictionInput>(state.finance.plans.first{it.id==plan}.termsJson!!)
            assertEquals(saved.terms.additionalFees,definition.terms.additionalFees)
            assertEquals("2026-11-02",definition.terms.accrualWindows.first().start)
            assertEquals(originalBills.map{it.totalMinor},state.finance.bills.filter{it.planId==plan}.sortedBy{it.number}.map{it.totalMinor})
        }
    }

    @Test fun paymentRemainderIsExplainedOnTheOriginalDebitAndUndoesTogether()=runBlocking<Unit> {
        val (book,bank)=setup()
        val debt=card(book,"カード",50000)
        val amounts=""""sourceAccountId":"$bank","debtAccountId":"$debt","date":"2026-11-02","paid":{"currency":"JPY","minor":50120},"principal":{"currency":"JPY","minor":50000},"interest":{"currency":"JPY","minor":0},"fee":{"currency":"JPY","minor":0}"""
        cycle(book,listOf(
            step("payment","financialRepayment.save","""{$amounts,"paymentEvidence":"銀行明細"}"""),
            step("receipt","financialRepayment.confirm","""{$amounts,"eventId":${ref("payment","entry")},"received":{"currency":"JPY","minor":50000},"clearingDate":"2026-11-03","sourceFee":{"currency":"JPY","minor":120},"paymentEvidence":"振込手数料明細"}""")
        )){model,state->
            val pending=model.steps.single{it.stepId=="payment"}.objects.single{it.type=="repayment"}.after.jsonObject
            assertEquals(JsonPrimitive(120),pending["unexplainedMinor"]);assertEquals(JsonPrimitive(50000),pending["receivedMinor"]);assertEquals(JsonPrimitive("DERIVED"),pending["clearingSource"])
            assertEquals(JsonPrimitive("JPY"),pending["unexplainedCurrency"])
            val confirm=model.steps.single{it.stepId=="receipt"}
            assertTrue(confirm.requirements.any{it.kind==ConfirmationKind.USER_FACT})
            val after=confirm.objects.single{it.type=="repayment"}.after.jsonObject
            assertEquals(JsonPrimitive(0),after["unexplainedMinor"]);assertEquals(JsonPrimitive("振込手数料明細"),after["paymentEvidence"])
            assertEquals(1,state.ledger.events.size);assertEquals(249880L,state.ledger.balance(state.ledger.accounts.first{it.id==bank}))
            assertEquals(120L,state.ledger.monthExpense("2026-11"))
            assertEquals(0L,state.finance.repayments.single().interestMinor)
        }
    }

    @Test fun manualBorrowingContractAllocationAndRepayment()=runBlocking<Unit> {
        val (b,bank)=setup();val loan=r.saveAccount(b,"贷款",AccountType.LOAN,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
        cycle(b,listOf(
            step("borrow","financialBorrowing.save","""{"accountId":"$loan","name":"购置借款","mode":"FIXED_LOAN","principal":{"currency":"JPY","minor":30000},"date":"2026-11-02","fundingAccountId":"$bank","received":{"currency":"JPY","minor":30000}}"""),
            step("manual","financialManualPlan.save","""{"accountId":"$loan","name":"三期已知计划","mode":"FIXED_LOAN","sourceEventId":${ref("borrow","entry")},"principalMinor":30000,"complete":true,"periods":[{"date":"2026-12-10","totalMinor":10000,"principalMinor":10000,"feeMinor":0,"paymentAccountId":"$bank"},{"date":"2027-01-10","totalMinor":10000,"principalMinor":10000,"feeMinor":0,"paymentAccountId":"$bank"},{"date":"2027-02-10","totalMinor":10000,"principalMinor":10000,"feeMinor":0,"paymentAccountId":"$bank"}]}"""),
            step("link","financialContract.linkPlan","""{"contractId":${ref("borrow","contract")},"planId":${ref("manual","prediction")}}"""),
            step("bill","financialBill.resolve","""{"planId":${ref("manual","prediction")},"number":1}"""),
            step("pending","financialRepayment.save","""{"sourceAccountId":"$bank","debtAccountId":"$loan","paid":{"currency":"JPY","minor":10000},"date":"2026-11-02"}"""),
            step("paid","financialRepayment.confirm","""{"eventId":${ref("pending","entry")},"sourceAccountId":"$bank","debtAccountId":"$loan","paid":{"currency":"JPY","minor":10000},"date":"2026-11-02","received":{"currency":"JPY","minor":10000},"principal":{"currency":"JPY","minor":10000},"interest":{"currency":"JPY","minor":0},"fee":{"currency":"JPY","minor":0},"clearingDate":"2026-11-02","type":"PARTIAL","allocations":[{"billId":${ref("bill","bill")},"contractId":${ref("borrow","contract")},"principalMinor":10000,"interestMinor":0,"feeMinor":0}]}"""),
            step("allocation","financialRepaymentAllocation.resolve","""{"eventId":${ref("paid","entry")},"billId":${ref("bill","bill")}}"""))) {model,state->
            assertEquals(20000L,state.ledger.contractRemaining(state.finance,state.finance.contracts.single()));assertEquals(320000L,state.ledger.balance(state.ledger.accounts.single{it.id==bank}))
            val pendingDebt=model.steps.single{it.stepId=="pending"}.objects.single{it.type=="balance"&&it.key==loan}
            assertEquals(pendingDebt.before,pendingDebt.after)
            assertEquals(1,state.finance.contractPlans.size);assertEquals(1,state.finance.repaymentAllocations.size)
            val repaymentFacts=model.steps.single{it.stepId=="paid"}.objects.single{it.type=="repayment"}.after.jsonObject
            assertEquals(JsonPrimitive("JPY"),repaymentFacts["sourceCurrency"])
            val contractFacts=model.steps.single{it.stepId=="borrow"}.objects.single{it.type=="contract"}.after.jsonObject
            assertEquals(JsonPrimitive("JPY"),contractFacts["fundingCurrency"])
            assertTrue(model.net.any{it.type=="contractBalance"&&it.after.jsonObject["remainingMinor"]==JsonPrimitive(20000)})
        }
    }
    @Test fun totalOnlyBillThenActualSplitRebuildsTheLaterPeriodAndUndoesTogether()=runBlocking<Unit> {
        val (book,bank)=setup();val debt=card(book,"分期",12000)
        val prefix=commandFinanceSteps(bank,debt).filter{it.id in setOf("splitRule","split")}
        val billRef=ref("first","bill")
        cycle(book,prefix+listOf(
            step("first","financialBill.resolve","""{"planId":${ref("split","prediction")},"number":1}"""),
            step("total","financialBill.confirm","""{"billId":$billRef,"bill":{"date":"2026-12-10","totalMinor":7000,"paymentAccountId":"$bank"}}"""),
            step("splitActual","financialBill.confirm","""{"billId":$billRef,"bill":{"date":"2026-12-10","totalMinor":7000,"principalMinor":6950,"feeMinor":50,"paymentAccountId":"$bank"}}""")
        )){model,state->
            val impacts=model.steps.mapNotNull{step->step.objects.firstOrNull{it.type=="billConfirmation"}?.after?.jsonObject}
            assertEquals(listOf("plan.confirmedPrincipal","confirmation.changed"),impacts.map{it.getValue("kind").jsonPrimitive.content})
            assertEquals(5050L,state.finance.bills.single{it.number==2}.principalMinor)
            assertFalse(r.financialPredictionStale(state.ledger,state.finance,state.finance.plans.single()))
        }
    }

    @Test fun unknownDeferredFeeIsNotARuleDiscrepancy()=runBlocking<Unit> {
        val (book,bank)=setup()
        val card=card(book,"カード",0)
        r.commitFinancialRule(r.previewFinancialRule(book,card,FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",BillingRule(30,true,1,10,bank))))
        val category=r.saveCategory(book,"買物",EntryKind.EXPENSE,null)
        r.saveEntry(book,EntryDraft(accountId=card,categoryId=category,amount="1100",date="2026-11-02",cardPaymentChoice="DEFERRED",cardPaymentMonth="2027-02"))
        val bill=r.financialReviewState(book).finance.bills.single()
        val pending=r.commandExports(book,RecordScope()).context.items.single{it.id==bill.id}.values
        assertEquals(JsonNull,pending["totalMinor"])
        assertEquals(JsonPrimitive(1100),pending["principalMinor"])
        val proposal=receive(book,listOf(step("confirm","financialBill.confirm",
            """{"billId":"${bill.id}","bill":{"date":"${bill.date}","totalMinor":1130,"principalMinor":1100,"feeMinor":30,"paymentAccountId":"$bank"}}""")))
        val impact=commands.preview(proposal.planId).net.single{it.type=="bill" && it.key==bill.id}
        assertEquals(JsonNull,impact.before.jsonObject.commandBillTotal())
        assertEquals(JsonPrimitive(1130),impact.after.jsonObject.commandBillTotal())
        val review=r.previewFinancialBillConfirmation(book,bill.id,KnownBillInput(bill.date,1130,1100,30,bank))
        assertNull(review.totalDifferenceMinor)
        assertTrue(r.commitFinancialBillConfirmation(review))
        val command=receive(book,listOf(step("check","financialRule.validate","""{"billId":"${bill.id}"}""")))
        assertThrows(IllegalArgumentException::class.java){runBlocking{commands.preview(command.planId)}}
        val rule=requireNotNull(bill.ruleVersionId)
        val legacy=FinancialRuleValidationEntity(book,r.id(),rule,bill.id,review.bill.revision,0,null,30,false,now.toEpochMilli())
        db.financialDao().insertValidation(legacy)
        val state=r.financialReviewState(book).finance
        assertEquals("INCOMPLETE",state.ruleValidationStatus(rule))
        assertEquals("DIFFERENT",state.copy(validations=listOf(legacy.copy(dateChanged=true))).ruleValidationStatus(rule))
        val context=r.commandExports(book,RecordScope()).context.items
        assertEquals(JsonPrimitive(true),context.single{it.id==bill.id}.values["predictedFeeUnknown"])
        assertEquals(JsonPrimitive(1130),context.single{it.id==bill.id}.values["totalMinor"])
        assertEquals(JsonNull,context.single{it.id==legacy.id}.values["totalDifferenceMinor"])
        val correction=receive(book,listOf(step("correct","financialBill.confirm",
            """{"billId":"${bill.id}","bill":{"date":"${bill.date}","totalMinor":1150,"principalMinor":1100,"feeMinor":50,"paymentAccountId":"$bank"}}""")))
        val preview=commands.preview(correction.planId)
        // The net projection keeps unchanged rows, including the original validation.
        val historical=preview.net.single{it.type=="ruleValidation"&&it.key==legacy.id}
        assertEquals(historical.before,historical.after)
        assertEquals(JsonNull,historical.after.jsonObject["totalDifferenceMinor"])
        assertEquals(JsonNull,historical.after.jsonObject["feeDifferenceMinor"])
        commands.confirm(correction.planId,commandChecks(preview))
        val corrected=r.commandExports(book,RecordScope()).context.items
        assertEquals(JsonPrimitive(1150),corrected.single{it.id==bill.id}.values["totalMinor"])
        assertEquals(JsonNull,corrected.single{it.id==legacy.id}.values["totalDifferenceMinor"])
        assertEquals("UNVERIFIED",r.financialReviewState(book).finance.ruleValidationStatus(rule))
    }

    @Test fun ruleValidationAndAppliedArrangementReconciliation()=runBlocking<Unit> {
        val (b,bank)=setup();val a=card(b,"分期卡",12000)
        val prefix=commandFinanceSteps(bank,a,card(b,"循环卡",10000)).filter{it.id in setOf("splitRule","split")}
        cycle(b,prefix+listOf(
            step("first","financialBill.resolve","""{"planId":${ref("split","prediction")},"number":1}"""),
            step("bill","financialBill.confirm","""{"billId":${ref("first","bill")},"bill":{"date":"2026-12-10","totalMinor":6060,"principalMinor":6000,"feeMinor":60,"paymentAccountId":"$bank"}}"""),
            step("check","financialRule.validate","""{"billId":${ref("first","bill")}}"""),
            step("arrange","financialArrangement.record","""{"input":{"planId":${ref("split","prediction")},"name":"平台新安排","mode":"INSTALLMENT","terms":{"agreementDate":"2026-11-02","paymentDates":["2026-12-10","2027-01-10"],"firstPeriodNumber":1},"paymentAccountId":"$bank","originalFeeTreatment":"CANCELLED_BY_PLATFORM","changeFeeMinor":0},"appliedAt":"2026-11-02T00:00:00Z"}"""),
            step("second","financialBill.resolve","""{"planId":${ref("split","prediction")},"number":2}"""),
            step("reconcile","financialArrangement.reconcile","""{"planId":${ref("arrange","prediction")},"effectiveDate":"2026-11-02","principalMinor":12000,"bills":[{"billId":${ref("first","bill")},"principalMinor":0,"feeMinor":0},{"billId":${ref("second","bill")},"principalMinor":0,"feeMinor":0}],"refunds":[]}"""))) {model,state->
            val impact=model.steps.single{it.stepId=="bill"}.objects.single{it.type=="billConfirmation"}.after.jsonObject
            assertEquals("confirmation.original",impact.getValue("kind").jsonPrimitive.content)
            assertEquals("confirmation.unchanged",impact.getValue("periods").jsonArray.single().jsonObject.getValue("reason").jsonPrimitive.content)
            assertEquals(1,state.finance.validations.size);assertEquals(0L,state.finance.validations.single().totalDifferenceMinor)
            assertEquals(1,state.finance.arrangements.size);assertNotNull(state.finance.plans.single{it.name=="平台新安排"}.reconciliationJson)
            assertTrue(model.steps.single{it.stepId=="reconcile"}.requirements.any{it.kind==ConfirmationKind.USER_FACT})
        }
    }
    @Test fun observationAndExplicitAdoptionAreSeparateUndoableSteps()=runBlocking<Unit> {
        val (b,_)=setup();val card=card(b,"カード",0)
        cycle(b,listOf(
            step("read","creditLimitObservation.record","""{"accountId":"$card","scope":"TOTAL","availableMinor":7800,"observedAt":"2026-11-01T09:00:00+09:00"}"""),
            step("use","creditLimit.save","""{"accountId":"$card","totalMinor":10000,"installmentMinor":null,"revolvingMinor":null,"sharing":"TOTAL_ONLY","combinedMinor":null,"effectiveFrom":"2026-11-02","basisDate":"2026-11-01","usedTotalMinor":2200,"usedInstallmentMinor":null,"usedRevolvingMinor":null,"recovery":"MANUAL","usageBasis":"PRINCIPAL_ONLY","usageStart":"TRANSACTION_DATE","zoneId":"Asia/Tokyo","basisCheck":{"decision":"ADOPT_OBSERVATION","observationId":${ref("read","observation")},"previousConfigId":null,"evidence":"11/01 明細"}}""")
        )){model,state->
            val obs=state.limits.observations.single();val config=state.limits.configs.single()
            assertEquals(obs.id,r.json.decodeFromString<LimitAnchor>(config.basisJson).check?.observationId)
            assertTrue(model.steps.last().requirements.any{it.kind==ConfirmationKind.USER_FACT})
            assertEquals(7800L,accountCreditLimit(state.ledger,state.finance,state.limits,card,"2026-11-02").effectiveTotalMinor)
        }
    }

    @Test fun sharedLimitsRecoveryVoidAndActualObservation()=runBlocking<Unit> {
        val (b,bank)=setup();val a=card(b,"卡一",10000);val c=card(b,"卡二",20000)
        cycle(b,listOf(
            step("limit","creditLimit.save","""{"accountId":"$a","totalMinor":100000,"installmentMinor":null,"revolvingMinor":null,"sharing":"TOTAL_ONLY","combinedMinor":null,"effectiveFrom":"2026-11-01","basisDate":"2026-11-01","usedTotalMinor":10000,"usedInstallmentMinor":null,"usedRevolvingMinor":null,"recovery":"MANUAL","usageBasis":"PRINCIPAL_ONLY","zoneId":"Asia/Tokyo"}"""),
            step("group","creditLimitGroup.save","""{"name":"家庭共享额度","currency":"JPY","totalMinor":200000,"usedMinor":30000,"basisDate":"2026-11-01","accountIds":["$a","$c"]}"""),
            step("paid","financialRepayment.confirm","""{"sourceAccountId":"$bank","debtAccountId":"$a","paid":{"currency":"JPY","minor":1000},"date":"2026-11-02","received":{"currency":"JPY","minor":1000},"principal":{"currency":"JPY","minor":1000},"interest":{"currency":"JPY","minor":0},"fee":{"currency":"JPY","minor":0},"clearingDate":"2026-11-02"}"""),
            step("recovery","creditLimitRecovery.confirm","""{"accountId":"$a","eventId":${ref("paid","entry")},"date":"2026-11-02","principalMinor":1000,"installmentMinor":null,"revolvingMinor":null}"""),
            step("void","creditLimitRecovery.void","""{"recoveryId":${ref("recovery","recovery")}}"""),
            step("recheck","creditLimitRecovery.confirm","""{"accountId":"$a","eventId":${ref("paid","entry")},"date":"2026-11-02","principalMinor":1000,"installmentMinor":null,"revolvingMinor":null}"""),
            step("observe","creditLimitObservation.record","""{"groupId":${ref("group","group")},"scope":"TOTAL","availableMinor":171000,"observedAt":"2026-11-02T01:00:00Z"}"""))) {model,state->
            assertEquals(2,state.limits.members.size);assertEquals(2,state.limits.recoveries.size);assertEquals(1,state.limits.recoveries.count{it.voidedAt!=null});assertEquals(171000L,state.limits.observations.single().availableMinor)
            assertTrue(model.steps.single{it.stepId=="observe"}.requirements.any{it.kind==ConfirmationKind.USER_FACT})
        }
    }
    @Test fun poolPaymentBatchConversionAndAuditedRestoration()=runBlocking<Unit> {
        val (b,bank)=setup();val a=card(b,"循环卡",10000);val category=r.saveCategory(b,"购物",EntryKind.EXPENSE,null)
        // Existing single source/manual bill is deliberately outside the command's ownership.
        val event=r.saveEntry(b,EntryDraft(accountId=a,categoryId=category,amount="2000",date="2026-11-01"))
        val single=checkNotNull(r.commitManualFinancialPlan(r.previewManualFinancialPlan(b,ManualFinancialPlanInput(a,"一次付",FinanceMode.SINGLE,listOf(KnownBillInput("2026-12-10",2000,2000,0,bank)),2000,true,sourceEventId=event))))
        val prefix=commandFinanceSteps(bank,card(b,"分期卡",12000),a).filter{it.id in setOf("poolRule","pool")}
        val steps=prefix+listOf(
            step("payment","financialPool.changePayment","""{"input":{"planId":${ref("pool","prediction")},"effectiveDate":"2026-11-02","setting":{"fromPaymentDate":"2026-12-10","method":"FIXED_PRINCIPAL","paymentMinor":6000},"feeMinor":0},"appliedAt":"2026-11-02T00:00:00Z"}"""),
            step("convert","financialBatchRevolving.apply","""{"input":{"accountId":"$a","paymentDate":"2026-12-10","planIds":["$single"],"principalMinor":2000,"poolId":${ref("pool","prediction")},"effectiveDate":"2026-11-02","feeMinor":0},"appliedAt":"2026-11-02T00:00:00Z"}"""),
            step("restore","financialBatchRevolving.undo","""{"undoGroupId":${ref("convert","batch")}}"""))
        cycle(b,steps) {model,state->
            assertTrue(state.finance.arrangements.isEmpty());assertTrue(state.finance.billAdjustments.isEmpty())
            assertTrue(state.finance.plans.single{it.id==single}.active);assertTrue(state.finance.plans.any{it.origin=="CANCELLED_ARRANGEMENT"})
            assertEquals(3,model.steps.count{it.stepId in setOf("payment","convert","restore")})
        }
        // Later form input is a real external reference missed by the former plan/bill-only guard.
        val original=CommandUndoJournal(r,b).snapshot()
        val applied=receive(b,steps.dropLast(1));val model=commands.preview(applied.planId)
        val done=commands.confirm(applied.planId,commandChecks(model))
        val execution=readCommandExecution(requireNotNull(done.executionJson))
        val group=execution.outputs.getValue("convert").getValue("batch")
        val target=db.financialDao().graph(b).first()!!.arrangements.single().targetPlanId
        val draft=FinancialDraftContext("ARRANGEMENT_REVIEW",a,targetId=target)
        r.storeFinancialDraft(draft,b,"{}","existing-form")
        val withDraft=CommandUndoJournal(r,b).snapshot()
        val blocked=receive(b,listOf(step("budget","budget.save","""{"month":"2026-11","amount":{"currency":"JPY","minor":12345}}"""),step("restore","financialBatchRevolving.undo","""{"undoGroupId":"$group"}""")))
        try{commands.preview(blocked.planId);fail("external reconciliation draft must block the whole batch")}catch(_:IllegalArgumentException){}
        assertEquals(withDraft,CommandUndoJournal(r,b).snapshot())
        val inverse=commands.prepareUndo(applied.planId);assertFalse(commands.preview(inverse.planId).executable)
        r.discardFinancialDraft(b,draft.slot())
        // Reuse the local inverse after the external reference is deliberately removed.
        val retry=commands.preview(inverse.planId);assertTrue(retry.executable);commands.confirm(inverse.planId,commandChecks(retry))
        assertEquals(original,CommandUndoJournal(r,b).snapshot())
    }
    @Test fun financialDraftCategoryMigrationPreservesAllOtherFormValues()=runBlocking<Unit> {
        val (b,bank)=setup();val old=r.saveCategory(b,"旧收入",EntryKind.INCOME,null);val next=r.saveCategory(b,"新收入",EntryKind.INCOME,null)
        val context=FinancialDraftContext("EXPECTED",bank)
        r.storeFinancialDraft(context,b,"""{"category":"$old","name":"奖金","amount":"1234","note":"继续填写"}""","original-basis")
        cycle(b,listOf(step("draft","financialDraft.reclassify","""{"sourceCategoryId":"$old","categoryId":"$next"}"""))) {model,_->
            val draft=requireNotNull(db.financialDao().draft(b,context.slot()));assertEquals("original-basis",draft.basis)
            assertEquals(JsonPrimitive(next),commandJson.parseToJsonElement(draft.valuesJson).jsonObject["category"]);assertTrue(draft.valuesJson.contains("继续填写"));assertTrue(model.net.any{it.type=="financialDraft"})
        }
    }
}
