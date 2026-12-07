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

    @Test fun confirmAndRevokeMissingDayAcrossLooks() {
        setup("2026-12-03T03:00:00Z")
        for((theme,language) in testLooks(this@StatementDueFlowTest)) {
            val day="2026-11-01"
            val (book,bank,batch)=runBlocking {
                val book=repo.createBook("生活",Currency.JPY,theme,language,startDate=day)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),day)
                val balance=FileMoney("JPY","1000")
                val file=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY","2026-11-02","2026-11-30","posted_date",true,"test",emptyList(),emptyList(),
                    opening_balance=StatementBalance("2026-11-02",balance))
                val previous=file.copy(file_id=repo.id(),from="2026-10-31",to="2026-10-31",opening_balance=null,
                    closing_balance=StatementBalance("2026-10-31",balance))
                for(statement in listOf(previous,file)) {
                    db.fileWorkflowDao().insertStatement(StatementBatchEntity(book,statement.file_id,bank,statement.file_id,FileProtocols.json.encodeToString(statement),0))
                }
                vm.preferences.select(book)
                Triple(book,bank,file.file_id)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("home")}
            fun tap(tag:String)=ui.onNodeWithTag(tag).performScrollTo().performClick()
            val gap="no-activity-gap-$bank-$day"
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            tap("home-statement-due")
            ui.onNodeWithTag(gap).performScrollTo();shot("$theme-$language-gap-card")
            tap(gap)
            ui.onNodeWithText(if(language=="ja")"前後の残高が一致" else "余额前后衔接",substring=true).assertExists()
            shot("$theme-$language-gap-confirm")
            tap("no-activity-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-due-history").fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodesWithTag(gap).fetchSemanticsNodes().isEmpty()&&!vm.busy.value}
            tap("sheet-close")
            ui.runOnIdle{vm.selectedStatementBatch.value=batch;vm.navigate("statements")}
            ui.revealOnPage("statement-summary")
            ui.onNodeWithText(if(language=="ja")"取引なしを確認済み" else "已确认无交易",substring=true).assertExists()
            shot("$theme-$language-gap-statement")
            ui.runOnIdle{vm.navigate("home")}
            tap("home-statement-due")
            val revoke="no-activity-revoke-$bank-$day"
            ui.onNodeWithTag(revoke).assertExists()
            shot("$theme-$language-gap-history")
            tap(revoke)
            ui.waitUntil(10000){ui.onAllNodesWithTag(revoke).fetchSemanticsNodes().isEmpty()&&!vm.busy.value}
            tap("sheet-close")
            ui.onNodeWithTag(gap).assertExists()
            runBlocking {
                val category=repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)
                repo.saveEntry(book,EntryDraft(accountId=bank,categoryId=category,amount="100",date=day,note="早餐"))
            }
            tap(gap)
            ui.waitUntil(10000){ui.onAllNodesWithTag("no-activity-conflicts").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("no-activity-confirm").assertDoesNotExist()
            shot("$theme-$language-gap-conflicts")
            tap("sheet-close")
            tap("sheet-close")
        }
    }

    @Test fun closedUncoveredPeriodsShowOnHomeUntilImportedOrSkipped() {
        setup("2026-11-13T03:00:00Z")
        for((theme,language) in testLooks(this@StatementDueFlowTest)) {
            val (book,bank,card)=runBlocking {
                val b=repo.createBook("生活",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.saveAccount(b,"現金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,100),"2026-01-01")
                repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-09-10")
                repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-20")
                vm.preferences.select(b)
                val accounts=repo.dao.accounts(b).first()
                Triple(b,accounts.first{it.type=="BANK"}.id,accounts.first{it.type=="CREDIT"}.id)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("home")}
            // The summary previews the newest two periods across accounts.
            ui.waitUntil(10000){dueLine().isNotEmpty()}
            val ja=language=="ja"
            ui.onNodeWithTag("home-statement-due").assertTextContains(if(ja)"銀行 10月明細" else "銀行 10月流水",substring=true)
                .assertTextContains(if(ja)"カード 10月請求分" else "カード 10月账单",substring=true)
            ui.onNodeWithTag("home-statement-due").performScrollTo();shot("$theme-$language-line")
            // A legible first half and a full-range but incomplete screenshot leave the second half due.
            fun importBank(to:String,complete:Boolean,issues:List<String> =emptyList())=runBlocking {
                val file=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY","2026-10-01",to,"posted_date",complete,"test",issues,emptyList())
                db.fileWorkflowDao().insertStatement(StatementBatchEntity(book,file.file_id,bank,file.file_id,FileProtocols.json.encodeToString(file),0))
            }
            importBank("2026-10-15",true)
            importBank("2026-10-31",false)
            importBank("2026-10-31",true,listOf("缺页"))
            ui.onNodeWithTag("home-statement-due").performClick()
            ui.waitUntil(10000){ui.onAllNodes(hasTestTag("statement-due-missing-$bank-2026-10-31") and hasText("2026-10-16 — 2026-10-31",substring=true)).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("sheet-close").performClick()
            importBank("2026-10-31",true) // September still has no evidence.
            fun tap(tag:String)=ui.onNodeWithTag(tag).performScrollTo().performClick()
            val september="$bank-2026-09-30"
            val october="$card-2026-10-31"
            tap("home-statement-due")
            ui.onNodeWithTag("statement-due-$september").assertExists()
            shot("$theme-$language-sheet")
            tap("statement-due-import-$september")
            ui.onNodeWithTag("statement-target").assertExists()
            val target=requireNotNull(vm.statementImportSeed.value)
            assertEquals(bank,target.accountId);assertEquals("2026-09-10",target.from);assertEquals("2026-09-30",target.to)
            tap("sheet-close")
            tap("home-statement-due")
            tap("statement-due-disable-$september")
            shot("$theme-$language-disable")
            tap("statement-due-cancel")
            assertTrue(runBlocking{repo.dao.account(book,bank)!!}.statementReminderEnabled)
            tap("statement-due-disable-$september")
            tap("statement-due-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-due-$september").fetchSemanticsNodes().isEmpty()&&!vm.busy.value}
            tap("statement-due-skip-$october")
            shot("$theme-$language-skip")
            tap("statement-due-cancel")
            fun skips()=db.query("SELECT periodEnd FROM statement_review_skips WHERE bookId=?",arrayOf(book)).use{c->buildList{while(c.moveToNext())add(c.getString(0))}}
            assertTrue(skips().isEmpty())
            tap("statement-due-skip-$october")
            tap("statement-due-confirm")
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-due-history").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            assertEquals(listOf("2026-10-31"),skips())
            tap("statement-due-history")
            ui.onNodeWithText("2026-10-31").assertExists()
            shot("$theme-$language-history")
            tap("sheet-close")
            tap("home-statement-due")
            ui.onNodeWithText("2026-10-31").assertExists()
            tap("sheet-close")
            // A skip is not account usage: the unused card still deletes, taking its skips with it.
            runBlocking{assertTrue(repo.commitAccountOperation(repo.previewAccountOperation(book,card,AccountOperation.DELETE)))}
            assertEquals(emptyList<String>(),skips())
        }
    }
}
