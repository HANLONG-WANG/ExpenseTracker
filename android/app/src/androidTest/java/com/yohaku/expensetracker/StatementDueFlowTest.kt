package com.yohaku.expensetracker

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yohaku.expensetracker.ui.components.YSheet
import com.yohaku.expensetracker.ui.theme.YohakuTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.finance.BillingRule
import com.yohaku.expensetracker.domain.finance.FinanceMode
import com.yohaku.expensetracker.domain.finance.FinancialRuleVersion
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import com.yohaku.expensetracker.data.cloud.*
import kotlinx.serialization.encodeToString
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.time.*

class StatementDueFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    @get:Rule(order=1) val failureArtifacts=RegressionFailureArtifacts(ui)
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    private val mounted=androidx.compose.runtime.mutableStateOf(true)
    private fun setup(instant:String,overlay:@Composable ()->Unit={}) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse(instant),ZoneOffset.UTC))
        val prefs=testPreferences.preferences;val offline=CommandFlowTest.Credentials().apply{connection.value=null}
        vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock),cloud=CloudRepository(context,repo,offline,commandPreferences=prefs));ui.setContent{if(mounted.value){NativeApp(vm,haptics=RecordingHapticOutput());overlay()}}
    }
    @After fun close(){
        ui.runOnIdle { mounted.value=false }
        ui.waitForIdle()
        runBlocking { vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin() }
        db.close()
    }
    private fun shot(name:String) {
        if(!visualEnabled())return
        val i=InstrumentationRegistry.getInstrumentation();ui.waitForIdle();i.uiAutomation.waitForIdle(350,5000)
        val image=i.uiAutomation.takeScreenshot();val dir=File(i.targetContext.filesDir,"verification/statement-due").apply{mkdirs()}
        File(dir,"$name.png").outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)};image.recycle()
    }
    private fun dueLine()=ui.onAllNodesWithTag("home-statement-due").fetchSemanticsNodes()

    private fun tap(tag:String) {
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag(tag).scrollIfScrollable().performClick()
    }
    private suspend fun addTask(book:String,account:String,from:String,to:String,status:String):String {
        val id=repo.id()
        val request=StatementRequestTarget(book,account,"",from=from,to=to)
        val remote=CloudTask(id,"statement",status,1,emptyList(),emptyList(),emptyList())
        db.cloudDao().insertTask(CloudTaskEntity(id,book,"statement","原件核对",account,null,"https://example.test",id,
            """{"context":{"statement_target":${FileProtocols.json.encodeToString(request)}}}""",taskId=id,
            remoteJson=FileProtocols.json.encodeToString(remote),createdAt=1,updatedAt=1))
        return id
    }
    private fun workspace() { ui.runOnIdle{vm.navigate("settings")};tap("settings-statements") }
    private fun home(book:String) {
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book && !vm.busy.value}
        ui.runOnIdle{vm.navigate("home")}
    }
    private suspend fun save(file:StatementFile) {
        repo.saveStatement(file.book_id,repo.previewStatement(file.book_id,FileProtocols.json.encodeToString(file)))
    }

    @Test fun offlineManualPeriodAcrossLooks() {
        val repayment=mutableStateOf<FinancialLedgerReview?>(null)
        setup("2026-12-03T03:00:00Z"){
            repayment.value?.let{review->
                val book=(vm.state.collectAsStateWithLifecycle().value as? AppState.Ready)?.snapshot?.book
                if(book!=null)YohakuTheme(book.theme,book.language){
                    YSheet(if(book.language=="ja")"返済の確認" else "还款预览",{repayment.value=null}){
                        FinancialLedgerReviewContent(review,vm,{repayment.value=null})
                    }
                }
            }
        }
        val start="2026-11-01";val day="2026-11-12";val end="2026-11-30"
        for((theme,language) in testLooks(this)){
            val book=runBlocking{repo.createBook("生活",Currency.JPY,theme,language,startDate=start)}
            val bank=runBlocking{repo.saveAccount(book,"みずほ",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-07-01",statementReminderEnabled=false)}
            val category=runBlocking{repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)}
            val draft=EntryDraft(accountId=bank,categoryId=category,date=day,amount="820",merchant="喫茶店")
            val event=runBlocking{
                val id=repo.saveEntry(book,draft)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
                id
            }
            val first=runBlocking{repo.dao.eventPostings(book,event).single().id}
            runBlocking{
                addTask(book,bank,"2026-12-01","2026-12-31","queued")
                db.fileWorkflowDao().putReviewSkips(listOf(StatementReviewSkipEntity(book,bank,"2026-07-31",1)))
                val spanning=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY","2026-08-01","2026-09-30","posted_date",true,"夏の明細",emptyList(),
                    listOf(StatementRow(repo.id(),"2026-09-09","out",FileMoney("JPY","100"),"店")))
                save(spanning)
                save(spanning.copy(file_id=repo.id(),from="2026-10-01",to="2026-10-02",complete=false,rows=emptyList()))
            }
            home(book);workspace()
            val picker=if(language=="ja")"照合期間" else "选择账期"
            tap("select-trigger-$picker");shot("$theme-$language-period-menu");tap("select-option-$picker-1")
            val period=StatementPeriodTarget(book,bank,start,end)
            tap("statement-more")
            ui.onNodeWithTag("statement-reminder-toggle").performScrollTo().assertIsOff()
            shot("$theme-$language-reminder-enable");tap("statement-reminder-toggle")
            ui.waitUntil(10000){runBlocking{repo.dao.account(book,bank)!!}.statementReminderEnabled};tap("sheet-close")
            tap("statement-period-review")
            tap("manual-check-$first")
            shot("$theme-$language-manual-check")
            tap("manual-edit-$first")
            ui.runOnIdle{vm.changeEntry(book,requireNotNull(vm.entry.value).copy(amount="880",accountAmount="880",baseAmount="880"))}
            fun finishEntry(){
                ui.entryAction("entry-save-button").performClick()
                ui.waitUntil(10000){vm.route.value=="statements" || vm.entryReview.value!=null}
                if(vm.entryReview.value!=null)tap("entry-review-confirm")
                ui.waitUntil(10000){vm.route.value=="statements"}
                assertEquals(period,vm.statementPeriod.value)
            }
            finishEntry()
            tap("statement-period-review")
            ui.onNodeWithTag("manual-check-$first").assertIsOff()
            shot("$theme-$language-edit-return");tap("manual-check-$first")
            tap("manual-add");tap("manual-add-expense")
            ui.runOnIdle{
                val new=requireNotNull(vm.entry.value)
                assertEquals(bank,new.accountId);assertEquals(end,new.date)
                vm.changeEntry(book,new.copy(categoryId=category,amount="350",merchant="パン屋"))
                vm.finishCategoryPick()
            }
            finishEntry()
            tap("statement-period-review")
            val second=runBlocking{repo.evaluateStatementDeclaration(book,bank,start,end).postings.single{it.posting.id!=first}.posting.id}
            ui.onNodeWithTag("manual-check-$first").assertIsOn()
            tap("manual-check-all")
            ui.onNodeWithTag("manual-check-$second").assertIsOn()
            shot("$theme-$language-add-return")
            ui.onNodeWithTag("manual-period-claim").assertExists()
            shot("$theme-$language-manual-confirm");tap("no-activity-confirm")
            val complete="statement-complete-$bank-$end"
            ui.waitUntil(10000){ui.onAllNodesWithTag(complete).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag(complete).performScrollTo();shot("$theme-$language-manual-complete")
            tap("statement-due-history");tap("statement-history-$bank-$start");shot("$theme-$language-manual-history");tap("no-activity-revoke-$bank-$start")
            shot("$theme-$language-withdraw-preview");tap("sheet-close");tap("sheet-close")
            val payment=runBlocking{
                val card=repo.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,3000),start,statementReminderEnabled=false)
                repo.previewRepayment(book,com.yohaku.expensetracker.domain.finance.FinancialRepaymentInput(bank,card,Money(Currency.JPY,700),day,cashOnly=true))
            }
            assertEquals(bank,payment.affectedDeclarations.single().accountId)
            ui.runOnIdle{repayment.value=payment}
            ui.onNodeWithTag("statement-declaration-impact").performScrollTo()
            shot("$theme-$language-repayment-impact");tap("sheet-close")
            ui.runOnIdle{
                val current=requireNotNull((vm.state.value as AppState.Ready).snapshot)
                vm.editEntry(current,current.visibleById.getValue(event))
                vm.changeEntry(book,requireNotNull(vm.entry.value).copy(amount="850",accountAmount="850",baseAmount="850"))
            }
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entryReview.value!=null}
            assertEquals(bank,vm.entryReview.value!!.affectedDeclarations.single().accountId)
            ui.onNodeWithTag("statement-declaration-impact").performScrollTo()
            shot("$theme-$language-entry-impact");tap("entry-review-confirm")
            ui.waitUntil(10000){vm.route.value=="statements" && ui.onAllNodesWithTag(complete).fetchSemanticsNodes().isEmpty()}
            ui.onNodeWithText(if(language=="ja")"内容変更のため再照合が必要" else "已失效，需重新核对",substring=true).performScrollTo()
            ui.onNodeWithTag("manual-change-reason").performScrollTo().assertTextContains("喫茶店",substring=true).assertTextContains("¥880 → ¥850",substring=true)
            shot("$theme-$language-manual-invalid")
            val mixed=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY",start,end,"posted_date",false,"秋",emptyList(),
                listOf(StatementRow(repo.id(),day,"out",FileMoney("JPY","850"),"喫茶店")))
            runBlocking{save(mixed)}
            ui.runOnIdle{vm.openStatementBatch(mixed.file_id,period)}
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-summary").fetchSemanticsNodes().isNotEmpty()}
            ui.revealOnPage("statement-check-posting-$second")
            shot("$theme-$language-check-posting")
            tap("statement-check-posting-$second")
            ui.waitUntil(10000){ui.onAllNodesWithTag("manual-matched").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("manual-matched").assertExists()
            ui.onNodeWithTag("manual-check-$second").assertIsOff()
            shot("$theme-$language-manual-mixed")
            tap("manual-matched")
            ui.onNodeWithTag("manual-check-$first").assertIsOn()
            shot("$theme-$language-prechecked")
            tap("manual-check-$second")
            tap("no-activity-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag(complete).fetchSemanticsNodes().isNotEmpty()}
            ui.runOnIdle{vm.openStatementBatch(mixed.file_id,period)}
            ui.onNodeWithTag("statement-check-posting-$second").assertDoesNotExist()
        }
    }

    @Test fun mufgTargetedImportReviewsAllBatchesOnlyAfterReconciliation() {
        val preview=mutableStateOf<StatementImportPreview?>(null)
        val start="2026-10-28"
        val end="2026-11-15"
        val day="2026-11-07"
        setup("2026-11-18T03:00:00Z"){
            preview.value?.let{p->
                val snapshot=(vm.state.collectAsStateWithLifecycle().value as? AppState.Ready)?.snapshot
                if(snapshot!=null && snapshot.book.id==p.file.book_id)YohakuTheme(snapshot.book.theme,snapshot.book.language){
                    YSheet(if(snapshot.book.language=="ja")"取込プレビュー" else "导入预览",{preview.value=null}){
                        StatementPreviewContent(snapshot,vm,p,StatementImportSeed(p.file.book_id,p.file.account_id,"",from=start,to=end),
                            vm.busy.collectAsStateWithLifecycle().value,{preview.value=null},{preview.value=null})
                    }
                }
            }
        }
        for((theme,language) in testLooks(this))for(alreadyMatched in listOf(true,false)) {
            val book=runBlocking{repo.createBook("生活",Currency.JPY,theme,language,startDate=start)}
            val (card,category)=runBlocking{
                val bank=repo.saveAccount(book,"引落口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),start,statementReminderEnabled=false)
                val card=repo.saveAccount(book,"MUFG",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),start)
                repo.commitFinancialRule(repo.previewFinancialRule(book,card,FinancialRuleVersion("",book,card,FinanceMode.SINGLE,start,"Asia/Tokyo",
                    BillingRule(15,true,1,10,bank))))
                val category=repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)
                suspend fun purchase(date:String,merchant:String,amount:String){
                    repo.saveEntry(book,EntryDraft(accountId=card,categoryId=category,date=date,amount=amount,merchant=merchant,cardPaymentChoice="SINGLE"))
                }
                val prior="2026-11-02"
                purchase(prior,"喫茶店","820")
                save(StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY",prior,prior,"occurred_date",false,"MUFG",emptyList(),
                    listOf(StatementRow(repo.id(),prior,"out",FileMoney("JPY","820"),"喫茶店",payment=StatementPayment("single")))))
                if(alreadyMatched)purchase(day,"ロピア","5330")
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
                card to category
            }
            home(book)
            val row=StatementRow(repo.id(),day,"out",FileMoney("JPY","5330"),"ロピア",posted_date=day,
                event_hint="expense",payment=StatementPayment("single"))
            val partial=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY",day,day,"occurred_date",false,"MUFG",emptyList(),listOf(row))
            fun show(file:StatementFile) {
                val next=runBlocking{repo.previewStatement(book,FileProtocols.json.encodeToString(file))}
                ui.runOnIdle{preview.value=next}
            }
            if(alreadyMatched) {
                show(partial.copy(from=start,to=end,complete=true,rows=emptyList(),source="対象期間 取引 0 件"))
                ui.onNodeWithTag("statement-explicit-zero").assertExists()
                ui.onNodeWithTag("statement-guide-toggle").assertDoesNotExist()
                show(partial.copy(issues=listOf("取引摘要が不鮮明")))
                ui.onNodeWithTag("statement-guide-toggle").assertIsNotEnabled()
                ui.onNodeWithTag("statement-confirm-import").assertIsEnabled()
                ui.onNodeWithTag("statement-conversion-issues").assert(hasAnyDescendant(hasText("取引摘要が不鮮明")))
            }
            show(partial)
            val estimate=if(alreadyMatched){
                if(language=="ja")"すべて一致しています" else "全部对得上"
            }else if(language=="ja")"取込後に確認：明細 1 行" else "导入后要处理：明细 1 行"
            ui.waitUntil(10000){ui.onAllNodesWithText(estimate).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("statement-guide-toggle").assertIsOff().performScrollTo()
            if(alreadyMatched)shot("$theme-$language-import-guide")
            tap("statement-guide-toggle");tap("statement-confirm-import")
            if(!alreadyMatched) {
                tap("statement-supplement-${row.row_id}")
                assertNotNull(vm.statementGuide.value)
                ui.onNodeWithTag("statement-supplement-estimated").performScrollTo()
                shot("$theme-$language-source-missing")
                tap("select-trigger-"+if(language=="ja")"カテゴリ" else "分类")
                tap("category-select-option-$category")
                tap("review-add");tap("review-confirm")
            }
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-declaration-sheet").fetchSemanticsNodes().isNotEmpty()}
            tap("statement-list-done")
            for(name in listOf("喫茶店","ロピア"))ui.onNode(hasText(name) and hasAnyAncestor(hasTestTag("statement-declaration-sheet"))).assertExists()
            val dao=db.fileWorkflowDao()
            assertTrue(runBlocking{dao.noActivity(book).first()}.isEmpty())
            val batches=runBlocking{dao.statements(book).first()}
            assertEquals(2,batches.size)
            assertEquals(partial,FileProtocols.statement(batches.single{it.id==partial.file_id}.originalJson))
            if(alreadyMatched) {
                tap("sheet-close")
                assertNull(vm.statementGuide.value)
                ui.onNodeWithTag("statement-declaration-sheet").assertDoesNotExist()
                tap("statement-period-review")
            }
            tap("no-activity-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-complete-$card-$end").fetchSemanticsNodes().isNotEmpty()}
            val declaration=runBlocking{dao.noActivity(book).first().single()}
            assertEquals(start,declaration.from);assertEquals(end,declaration.to);assertNull(vm.statementGuide.value)
        }
    }

    @Test fun mufgSingleRowConfirmCompleteAndRevokeAcrossLooks() {
        setup("2026-11-18T03:00:00Z")
        for((theme,language) in testLooks(this)) {
            val start="2026-10-28"
            val day="2026-11-07"
            val end="2026-11-15"
            val (book,card)=runBlocking {
                val book=repo.createBook("生活",Currency.JPY,theme,language,startDate=start)
                val bank=repo.saveAccount(book,"引落口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),start,statementReminderEnabled=false)
                val card=repo.saveAccount(book,"MUFG",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),start)
                repo.commitFinancialRule(repo.previewFinancialRule(book,card,FinancialRuleVersion("",book,card,FinanceMode.SINGLE,start,"Asia/Tokyo",
                    BillingRule(15,true,1,10,bank))))
                val category=repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)
                repo.saveEntry(book,EntryDraft(accountId=card,categoryId=category,date=day,amount="5330",merchant="ロピア",cardPaymentChoice="SINGLE"))
                save(StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY",day,day,"occurred_date",false,"MUFG",emptyList(),
                    listOf(StatementRow(repo.id(),day,"out",FileMoney("JPY","5330"),"ロピア",payment=StatementPayment("single")))))
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
                book to card
            }
            home(book)
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            ui.onNodeWithTag("home-statement-due").performScrollTo();shot("$theme-$language-mufg-home")
            tap("home-statement-due")
            ui.onNodeWithTag("statement-due-$card-$end").assertExists()
            shot("$theme-$language-mufg-period")
            tap("statement-period-review");tap("statement-list-done")
            ui.onNode(hasText("ロピア") and hasAnyAncestor(hasTestTag("statement-declaration-sheet"))).performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("no-activity-confirm")
                .assertTextContains(if(language=="ja")"この期間の照合を完了" else "完成本期核对")
                .assertIsEnabled()
            shot("$theme-$language-mufg-checklist")
            tap("no-activity-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-complete-$card-$end").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("statement-complete-$card-$end").performScrollTo()
            shot("$theme-$language-mufg-complete")
            tap("statement-period-done")
            ui.waitUntil(10000){dueLine().isEmpty()}
            val confirmed=runBlocking{db.fileWorkflowDao().noActivity(book).first().single()}
            assertEquals(start,confirmed.from);assertEquals(end,confirmed.to)
            tap("nav-accounts");tap("account-$card")
            ui.waitUntil(10000){ui.onAllNodesWithTag("account-review").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("account-review").assert(hasText(rangeText(start,end),substring=true))
            tap("account-review")
            ui.revealOnPage("statement-complete-$card-$end").assertExists()
            tap("statement-due-history")
            val revoke="no-activity-revoke-$card-$start"
            tap("statement-history-$card-$start")
            ui.onNodeWithTag(revoke).performScrollTo()
            shot("$theme-$language-mufg-history")
            tap(revoke);tap("statement-withdraw-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag(revoke).fetchSemanticsNodes().isEmpty()}
            tap("sheet-close")
            home(book)
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            val (needsInfo,imported)=runBlocking {
                val full=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY",start,end,"occurred_date",true,"MUFG 全期間",emptyList(),emptyList(),
                    closing_balance=StatementBalance(end,FileMoney("JPY","6000")))
                repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(full)),acceptOverlap=true)
                val needs=addTask(book,card,day,day,"needs_info")
                val task=addTask(book,card,day,day,"queued")
                db.cloudDao().insertImport(CloudImportEntity(repo.id(),task,task,repo.id(),1,"hash",full.file_id,1))
                needs to task
            }
            ui.runOnIdle{vm.openStatementPeriod(StatementPeriodTarget(book,card,start,end))}
            ui.revealOnPage("statement-complete-$card-$end").assertExists()
            shot("$theme-$language-source-balance")
            tap("statement-basis-$card-$end")
            ui.onNodeWithText("MUFG 全期間").performScrollTo()
            ui.onNodeWithTag("statement-task-$needsInfo").assertExists()
            ui.onNodeWithTag("statement-task-$imported").performScrollTo()
            shot("$theme-$language-related-tasks")
        }
    }

    @Test fun periodKeepsRemainingRowsAndReturnsToItsSource() {
        setup("2026-12-03T03:00:00Z")
        for((theme,language) in testLooks(this)) {
            val day="2026-11-07"
            val book=runBlocking{repo.createBook("生活",Currency.JPY,theme,language,startDate="2026-10-01")}
            val card=runBlocking{repo.saveAccount(book,"MUFG",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")}
            val category=runBlocking{repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)}
            val row=StatementRow(repo.id(),day,"out",FileMoney("JPY","5330"),"ロピア",event_hint="expense",
                payment=StatementPayment("single"),current_share=FileMoney("JPY","5330"))
            val other=row.copy(row_id=repo.id(),date="2026-11-24",summary="喫茶店",settlement=FileMoney("JPY","820"),current_share=FileMoney("JPY","820"))
            val file=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY",day,other.date,"occurred_date",false,"MUFG",emptyList(),listOf(row,other),
                StatementInfo(payment_date="2026-12-10",original_period="2026-11",scope="whole_period",status="confirmed"))
            runBlocking {
                repo.saveAccount(book,"引落口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01",statementReminderEnabled=false)
                save(file);repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
            }
            home(book);tap("home-statement-due")
            val period=vm.statementPeriod.value
            assertEquals("2026-11-30",period?.to)
            tap("statement-period-todo")
            tap("statement-supplement-${row.row_id}")
            val ja=language=="ja"
            ui.onNodeWithTag("date-field-1").assertTextContains(day)
            ui.onNodeWithText(if(ja)"計上日・推定" else "入账日 · 推算").assertExists()
            shot("$theme-$language-date-suggestion")
            tap("select-trigger-"+if(ja)"カテゴリ" else "分类")
            tap("category-select-option-$category")
            tap("review-add");tap("review-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-supplement-${other.row_id}").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("statement-row-${other.row_id}").performScrollTo()
            shot("$theme-$language-next-row")
            val bill=runBlocking{repo.financialReviewState(book).finance.bills.single()}
            assertEquals("2026-12-10",bill.confirmedDate);assertEquals(5330L,bill.confirmedTotalMinor)
            val pending=runBlocking{repo.saveEntry(book,EntryDraft(accountId=card,categoryId=category,date=other.date,
                settlementDate=other.date,settlementConfirmed=false,amount="800",merchant=other.summary,cardPaymentChoice="SINGLE"))}
            tap("statement-actual-${other.row_id}")
            ui.onNodeWithTag("date-field-0").performScrollTo().assertTextContains(other.date)
            ui.onNodeWithTag("statement-confirm-actual-$pending").assertIsEnabled().assertTextContains(if(ja)"11/24 に計上" else "按 11/24 入账")
            shot("$theme-$language-existing-date")
            tap("sheet-close")
            ui.revealOnPage("statement-open-request").performClick()
            ui.onNodeWithText(if(ja)"12/10 引落" else "12/10 扣款").assertExists()
            shot("$theme-$language-request-title");tap("sheet-close")
            ui.revealOnPage("statement-summary").performScrollTo();shot("$theme-$language-batch-counts")
            ui.revealOnPage("statement-matched-toggle").performClick()
            ui.revealOnPage("statement-open-record-${row.row_id}").performClick()
            ui.entryAction("record-edit-button").performClick()
            ui.runOnIdle{vm.changeEntry(book,requireNotNull(vm.entry.value).copy(note="照合メモ"))}
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.route.value=="statements" || vm.entryReview.value!=null}
            if(vm.entryReview.value!=null)tap("entry-review-confirm")
            ui.waitUntil(10000){vm.route.value=="statements"}
            assertEquals(file.file_id,vm.selectedStatementBatch.value)
            ui.runOnIdle{vm.navigate("cloud");vm.openStatementBatch(file.file_id,period);vm.back()}
            assertEquals("cloud",vm.route.value)
            ui.runOnIdle{vm.back()}
            assertEquals(file.file_id,vm.selectedStatementBatch.value)
            ui.runOnIdle{vm.back()}
            assertNull(vm.selectedStatementBatch.value);assertEquals(period,vm.statementPeriod.value)
            val periodLabel=if(ja)"照合期間" else "选择账期"
            tap("select-trigger-$periodLabel");tap("select-option-$periodLabel-1")
            tap("statement-period-review");tap("no-activity-confirm")
            tap("statement-period-done")
            assertEquals(period,vm.statementPeriod.value)
            ui.runOnIdle{vm.back()};assertEquals("home",vm.route.value)
        }
    }

    @Test fun confirmAndRevokeMissingDayAcrossLooks() {
        setup("2026-12-03T03:00:00Z")
        for((theme,language) in testLooks(this)) {
            val day="2026-11-01"
            val (book,bank)=runBlocking {
                val book=repo.createBook("生活",Currency.JPY,theme,language,startDate=day)
                val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),day)
                val balance=FileMoney("JPY","1000")
                val file=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY","2026-11-02","2026-11-30","posted_date",true,"通帳",emptyList(),emptyList(),
                    opening_balance=StatementBalance("2026-11-02",balance))
                val previous=file.copy(file_id=repo.id(),from="2026-10-31",to="2026-10-31",opening_balance=null,
                    closing_balance=StatementBalance("2026-10-31",balance))
                for(statement in listOf(previous,file)) {
                    db.fileWorkflowDao().insertStatement(StatementBatchEntity(book,statement.file_id,bank,statement.file_id,FileProtocols.json.encodeToString(statement),0))
                }
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
                book to bank
            }
            home(book)
            tap("home-statement-due")
            val gap="no-activity-gap-$bank-$day"
            tap(gap)
            ui.onNodeWithText(if(language=="ja")"前後の残高が一致" else "余额前后衔接",substring=true).assertExists()
            shot("$theme-$language-gap-confirm")
            tap("no-activity-confirm");tap("statement-period-done")
            workspace()
            tap("statement-due-history")
            val revoke="no-activity-revoke-$bank-$day"
            tap("statement-history-$bank-$day");tap(revoke);tap("statement-withdraw-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag(revoke).fetchSemanticsNodes().isEmpty()}
            tap("sheet-close")
            runBlocking {
                val category=repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)
                repo.saveEntry(book,EntryDraft(accountId=bank,categoryId=category,amount="100",date=day,note="早餐"))
            }
            tap(gap)
            ui.waitUntil(10000){ui.onAllNodesWithTag("no-activity-conflicts").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("no-activity-confirm").assertDoesNotExist()
            shot("$theme-$language-gap-conflicts")
            tap("sheet-close")
        }
    }

    @Test fun closedUncoveredPeriodsShowOnHomeUntilImportedOrSkipped() {
        setup("2026-11-13T03:00:00Z")
        for((theme,language) in testLooks(this)) {
            val (book,bank,card)=runBlocking {
                val b=repo.createBook("生活",Currency.JPY,theme,language,startDate="2026-09-10")
                val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-09-10")
                val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-20")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b)
                Triple(b,bank,card)
            }
            val newBank=runBlocking{
                val id=repo.saveAccount(book,"新口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
                addTask(book,id,"2026-11-01","2026-11-30","queued")
                id
            }
            val ja=language=="ja"
            val october="$card-2026-10-31"
            home(book)
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            ui.onNodeWithTag("home-statement-due").assertTextContains("銀行",substring=true).assertTextContains("カード",substring=true)
                .assertTextContains(if(ja)"未照合 3 期" else "3 期待核",substring=true)
            workspace()
            val accountLabel=if(ja)"照合口座" else "核对账户"
            val periodLabel=if(ja)"照合期間" else "选择账期"
            tap("select-trigger-$accountLabel")
            ui.onNode(hasText("新口座 · ",substring=true) and hasClickAction() and hasAnyAncestor(hasTestTag("select-menu-frame"))).performClick()
            ui.onNodeWithTag("statement-due-$newBank-2026-11-30").assertDoesNotExist()
            tap("select-trigger-$periodLabel");tap("select-option-$periodLabel-0")
            ui.onNodeWithTag("statement-period-status").assertTextContains(if(ja)"進行中" else "进行中",substring=true)
            tap("select-trigger-$accountLabel")
            tap("statement-pending-filter")
            shot("$theme-$language-account-filter")
            ui.onNode(hasText("銀行 · ",substring=true) and hasClickAction() and hasAnyAncestor(hasTestTag("select-menu-frame"))).performClick()
            tap("select-trigger-$periodLabel");tap("select-option-$periodLabel-1")
            val september="$bank-2026-09-30"
            ui.onNodeWithTag("statement-period-review").performScrollTo()
            shot("$theme-$language-workspace-no-batch")
            tap("statement-due-import-$september")
            ui.onNodeWithTag("statement-target").assertExists()
            val target=requireNotNull(vm.statementUpload.value?.target)
            assertEquals(bank,target.accountId);assertEquals("2026-09-10",target.from);assertEquals("2026-09-30",target.to)
            tap("sheet-close")
            // The October account view shows an independent issue even after another file covers the whole period.
            fun importBank(to:String,complete:Boolean,issues:List<String> =emptyList())=runBlocking {
                val f=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY","2026-10-01",to,"posted_date",complete,"通帳",issues,emptyList())
                db.fileWorkflowDao().insertStatement(StatementBatchEntity(book,f.file_id,bank,f.file_id,FileProtocols.json.encodeToString(f),0))
            }
            importBank("2026-10-15",true);importBank("2026-10-31",false);importBank("2026-10-31",true,listOf("缺页"))
            tap("select-trigger-$periodLabel");tap("select-option-$periodLabel-0")
            ui.onNodeWithTag("no-activity-gap-$bank-2026-10-16").assertHasClickAction()
            importBank("2026-10-31",true)
            tap("statement-period-review")
            ui.onNode(hasText("缺页") and hasAnyAncestor(hasTestTag("statement-declaration-sheet"))).assertExists()
            ui.onNodeWithTag("no-activity-confirm").assertDoesNotExist();ui.onNodeWithTag("no-activity-conflicts").assertExists()
            tap("sheet-close")
            home(book);tap("home-statement-due")
            tap("select-trigger-$accountLabel")
            ui.onNode(hasText("銀行 · ",substring=true) and hasClickAction() and hasAnyAncestor(hasTestTag("select-menu-frame"))).performClick()
            tap("statement-more")
            ui.onNodeWithTag("statement-reminder-toggle").assertIsOn();shot("$theme-$language-disable")
            tap("statement-reminder-toggle")
            ui.waitUntil(10000){!runBlocking{repo.dao.account(book,bank)!!}.statementReminderEnabled}
            tap("sheet-close")
            tap("select-trigger-$accountLabel")
            ui.onNode(hasText("カード · ",substring=true) and hasClickAction() and hasAnyAncestor(hasTestTag("select-menu-frame"))).performClick()
            tap("statement-due-skip-$october")
            ui.waitUntil(10000){dueLine().isEmpty() && !vm.busy.value}
            assertEquals(card,vm.statementPeriod.value?.accountId)
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-period-restore").fetchSemanticsNodes().isNotEmpty()}
            shot("$theme-$language-skipped")
            tap("statement-due-history")
            tap("statement-restore-$october");tap("sheet-close")
            home(book)
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            tap("home-statement-due")
            ui.onNodeWithTag("statement-due-$october").assertExists()
            tap("statement-due-skip-$october")
            ui.waitUntil(10000){dueLine().isEmpty() && !vm.busy.value}
            tap("nav-accounts");tap("account-$bank")
            ui.openAccountMenu("account-detail-edit")
            ui.onNodeWithTag("account-statement-reminder").performScrollTo().assertIsOff()
            shot("$theme-$language-reminder-setting")
            tap("sheet-close")
            runBlocking{
                assertTrue(repo.commitAccountOperation(repo.previewAccountOperation(book,card,AccountOperation.DELETE)))
                assertTrue(db.fileWorkflowDao().reviewSkips(book).first().isEmpty())
            }
        }
    }
}
