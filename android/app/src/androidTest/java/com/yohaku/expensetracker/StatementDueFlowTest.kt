package com.yohaku.expensetracker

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
    private fun setup(instant:String) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse(instant),ZoneOffset.UTC))
        val prefs=testPreferences.preferences;vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock));ui.setContent{if(mounted.value)NativeApp(vm,haptics=RecordingHapticOutput())}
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
    private fun workspace() { tap("header-settings");tap("settings-statements") }
    private fun home(book:String) {
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book && !vm.busy.value}
        ui.runOnIdle{vm.navigate("home")}
    }
    private suspend fun save(file:StatementFile) {
        repo.saveStatement(file.book_id,repo.previewStatement(file.book_id,FileProtocols.json.encodeToString(file)))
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
            tap("statement-period-review")
            ui.onNode(hasText("ロピア") and hasAnyAncestor(hasTestTag("statement-declaration-sheet"))).performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("no-activity-confirm")
                .assertTextContains(if(language=="ja")"この期間はこの 1 件のみと確認" else "确认，本期只有这 1 笔")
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
            ui.waitUntil(10000){ui.onAllNodesWithTag("account-review-period").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("account-review-period").assertTextContains("$start — $end",substring=true)
            tap("account-review")
            ui.revealOnPage("statement-complete-$card-$end").assertExists()
            tap("statement-due-history")
            val revoke="no-activity-revoke-$card-$start"
            ui.onNodeWithTag(revoke).performScrollTo()
            shot("$theme-$language-mufg-history")
            tap(revoke)
            ui.waitUntil(10000){ui.onAllNodesWithTag(revoke).fetchSemanticsNodes().isEmpty()}
            tap("sheet-close")
            home(book)
            ui.waitUntil(10000){dueLine().isNotEmpty()}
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
            tap(revoke)
            ui.waitUntil(10000){ui.onAllNodesWithTag(revoke).fetchSemanticsNodes().isEmpty()}
            tap("sheet-close")
            runBlocking {
                val category=repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)
                repo.saveEntry(book,EntryDraft(accountId=bank,categoryId=category,amount="100",date=day,note="早餐"))
            }
            tap(gap)
            ui.waitUntil(10000){ui.onAllNodesWithTag("no-activity-conflicts").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("no-activity-confirm").assertIsNotEnabled()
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
            val ja=language=="ja"
            val october="$card-2026-10-31"
            home(book)
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            ui.onNodeWithTag("home-statement-due").assertTextContains(if(ja)"銀行 10月明細" else "銀行 10月流水",substring=true)
                .assertTextContains(if(ja)"カード 10月請求分" else "カード 10月账单",substring=true)
            workspace()
            val accountLabel=if(ja)"照合口座" else "核对账户"
            val periodLabel=if(ja)"照合期間" else "选择账期"
            tap("select-trigger-$accountLabel")
            ui.onNode(hasText("銀行") and hasClickAction() and hasAnyAncestor(hasTestTag("select-menu-frame"))).performClick()
            tap("select-trigger-$periodLabel");tap("select-option-$periodLabel-1")
            val september="$bank-2026-09-30"
            ui.onNodeWithTag("statement-period-review").performScrollTo()
            shot("$theme-$language-workspace-no-batch")
            tap("statement-due-import-$september")
            ui.onNodeWithTag("statement-target").assertExists()
            val target=requireNotNull(vm.statementImportSeed.value)
            assertEquals(bank,target.accountId);assertEquals("2026-09-10",target.from);assertEquals("2026-09-30",target.to)
            tap("sheet-close")
            // The October account view shows an independent issue even after another file covers the whole period.
            fun importBank(to:String,complete:Boolean,issues:List<String> =emptyList())=runBlocking {
                val f=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY","2026-10-01",to,"posted_date",complete,"通帳",issues,emptyList())
                db.fileWorkflowDao().insertStatement(StatementBatchEntity(book,f.file_id,bank,f.file_id,FileProtocols.json.encodeToString(f),0))
            }
            importBank("2026-10-15",true);importBank("2026-10-31",false);importBank("2026-10-31",true,listOf("缺页"))
            tap("select-trigger-$periodLabel");tap("select-option-$periodLabel-0")
            ui.onNodeWithText("2026-10-16 — 2026-10-31").assertExists()
            importBank("2026-10-31",true)
            tap("statement-period-review")
            ui.onNode(hasText("缺页") and hasAnyAncestor(hasTestTag("statement-declaration-sheet"))).assertExists()
            ui.onNodeWithTag("no-activity-confirm").assertIsNotEnabled()
            tap("sheet-close")
            home(book);tap("home-statement-due")
            tap("select-trigger-$accountLabel")
            ui.onNode(hasText("銀行") and hasClickAction() and hasAnyAncestor(hasTestTag("select-menu-frame"))).performClick()
            val disable="statement-due-disable-$bank-2026-10-31"
            tap(disable);tap("statement-due-cancel")
            assertTrue(runBlocking{repo.dao.account(book,bank)!!}.statementReminderEnabled)
            tap(disable);tap("statement-due-confirm")
            tap("statement-due-skip-$october");tap("statement-due-cancel")
            assertTrue(runBlocking{db.fileWorkflowDao().reviewSkips(book).first()}.isEmpty())
            tap("statement-due-skip-$october");tap("statement-due-confirm")
            ui.waitUntil(10000){dueLine().isEmpty() && !vm.busy.value}
            workspace();tap("statement-due-history")
            tap("statement-restore-$october");tap("sheet-close")
            home(book)
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            tap("home-statement-due")
            ui.onNodeWithTag("statement-due-$october").assertExists()
            tap("statement-due-skip-$october");tap("statement-due-confirm")
            ui.waitUntil(10000){dueLine().isEmpty() && !vm.busy.value}
            runBlocking{
                assertTrue(repo.commitAccountOperation(repo.previewAccountOperation(book,card,AccountOperation.DELETE)))
                assertTrue(db.fileWorkflowDao().reviewSkips(book).first().isEmpty())
            }
        }
    }
}
