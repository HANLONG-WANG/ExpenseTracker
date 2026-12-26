package com.yohaku.expensetracker

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.YohakuDatabase
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.domain.model.*
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadFailureUiTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private lateinit var db:YohakuDatabase
    private lateinit var vm:AppViewModel
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    @Test fun databaseReadFailureShowsErrorInsteadOfEndlessStartup(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        // Fault is confined to this disposable database, before any UI subscription.
        db.openHelper.writableDatabase.execSQL("DROP TABLE books")
        val prefs=testPreferences.preferences;runBlocking{prefs.clearSetup()}
        vm=AppViewModel(LedgerRepository(db),prefs, testReferenceRates(prefs))
        ui.setContent{NativeApp(vm)}
        ui.waitUntil(10000){vm.state.value is AppState.Failure}
        ui.onNodeWithText("无法读取账本").assertIsDisplayed()
        ui.onNodeWithTag("startup-brand").assertDoesNotExist()
    }
    @Test fun retryReadsExistingRecordsAfterTemporaryFailureWithoutReset(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val repo=LedgerRepository(db);val prefs=testPreferences.preferences
        val bookId=runBlocking{
            prefs.clearSetup()
            val id=repo.createBook("原有账本",Currency.JPY)
            repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
            val account=repo.saveAccount(id,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            repo.saveCategory(id,"餐饮",EntryKind.EXPENSE,null)
            repo.saveEntry(id,EntryDraft(accountId=account,categoryId=repo.dao.categories(id).first().single().id,amount="300",merchant="原有记录"))
            prefs.select(id);id
        }
        val before=runBlocking{repo.snapshot(repo.dao.book(bookId)!!).first()}
        // Rename preserves rows and relationships; only this disposable DB is affected.
        db.openHelper.writableDatabase.execSQL("ALTER TABLE books RENAME TO temporarily_unavailable_books")
        vm=AppViewModel(repo,prefs, testReferenceRates(prefs,repo.clock));ui.setContent{NativeApp(vm)}
        ui.waitUntil(10000){vm.state.value is AppState.Failure}
        ui.onNodeWithTag("read-error-details").assertDoesNotExist()
        ui.onNodeWithTag("read-error-toggle").performScrollTo().performClick()
        ui.onNodeWithTag("read-error-details").performScrollTo().assertIsDisplayed()
        val firstFailure=vm.state.value
        ui.onNodeWithTag("retry-read").performScrollTo().performClick()
        ui.waitUntil(10000){vm.state.value is AppState.Failure&&vm.state.value!==firstFailure}
        db.openHelper.writableDatabase.execSQL("ALTER TABLE temporarily_unavailable_books RENAME TO books")
        ui.onNodeWithTag("retry-read").performScrollTo().performClick()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==bookId}
        ui.onNodeWithTag("read-failure").assertDoesNotExist()
        ui.onNodeWithText("原有记录").assertExists()
        val after=runBlocking{repo.snapshot(repo.dao.book(bookId)!!).first()}
        assertEquals(before.book,after.book)
        assertEquals(before.events,after.events)
        assertEquals(before.accounts,after.accounts)
        assertEquals(9700L,after.balance(after.accounts.single()))
        assertEquals(1,runBlocking{repo.dao.revisions(bookId,after.events.single().id).first()}.size)
    }
    @Test fun creditLimitRetryKeepsTheOpenAccountTab(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val repo=LedgerRepository(db);val prefs=testPreferences.preferences
        val card=runBlocking{
            val book=repo.createBook("日常",Currency.JPY)
            repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
            prefs.select(book)
            repo.saveAccount(book,"卡",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
        }
        // Only the credit limit graph reads recoveries on this screen.
        val sql=db.openHelper.writableDatabase
        sql.execSQL("ALTER TABLE credit_limit_recoveries RENAME TO unavailable_recoveries")
        vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        vm.openAccountPage(card,"rules","manage")
        ui.setContent{NativeApp(vm)}
        ui.waitUntil(10000){ui.onAllNodesWithTag("finance-manage-limits").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("finance-manage-limits").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("error-close").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("error-close").performScrollTo().performClick()
        ui.onNodeWithTag("read-failure").performScrollTo().assertIsDisplayed()
        sql.execSQL("ALTER TABLE unavailable_recoveries RENAME TO credit_limit_recoveries")
        ui.onNodeWithTag("read-retry").performScrollTo().performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag("limit-estimate").fetchSemanticsNodes().isNotEmpty()}
        assertNull(vm.creditLimitReadFailure.value)
    }
    @Test fun invalidSetupDataShowsFailureAndRestoresKnownLanguageAfterRetry(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val storage=testPreferences.storage
        val prefs=testPreferences.preferences
        val saved=SetupDraft(step=1,name="途中の帳簿",budget="68000",theme="journal",language="ja")
        runBlocking{prefs.saveSetup(saved)}
        vm=AppViewModel(LedgerRepository(db),prefs, testReferenceRates(prefs));ui.setContent{NativeApp(vm)}
        ui.waitUntil(10000){vm.setupDraft.value==saved}
        ui.onNodeWithTag("field-帳簿名").performScrollTo().assertTextEquals("途中の帳簿")
        runBlocking{storage.edit{it[stringPreferencesKey("first_setup")]="{invalid json"}}
        ui.waitUntil(10000){vm.state.value is AppState.Failure}
        ui.onNodeWithText("帳簿を読み込めません").assertIsDisplayed()
        assertEquals(saved,vm.setupDraft.value)
        assertEquals("{invalid json",runBlocking{storage.data.first()[stringPreferencesKey("first_setup")]})
        runBlocking{prefs.saveSetup(saved)}
        ui.onNodeWithTag("retry-read").performScrollTo().performClick()
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.firstSetup==saved}
        ui.onNodeWithTag("field-帳簿名").performScrollTo().assertTextEquals("途中の帳簿")
        ui.onNodeWithTag("field-月予算（任意）").performScrollTo().assertTextEquals("68000")
        assertTrue(runBlocking{vm.repository.books.first()}.isEmpty())
    }
    /** Camera or another app stops collection past the 5 s sharing timeout; resuming must not fall back to startup (which drops open sheets and scroll). */
    @Test fun resumedSubscriptionKeepsReadyStateInsteadOfStartup(){
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val repo=LedgerRepository(db);val prefs=testPreferences.preferences
        val bookId=runBlocking{prefs.clearSetup();val id=repo.createBook("后台返回",Currency.JPY);repo.updateBook(repo.dao.book(id)!!.copy(initialized=true));prefs.select(id);id}
        vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))
        runBlocking {
            withTimeout(10000){vm.state.first{(it as? AppState.Ready)?.snapshot?.book?.id==bookId}}
            delay(5500)
            val seen=mutableListOf<AppState>()
            val collector=launch(Dispatchers.Default){vm.state.collect{seen+=it}}
            delay(1500);collector.cancelAndJoin()
            assertTrue(seen.isNotEmpty());assertTrue(seen.toString(),seen.none{it==AppState.Loading})
        }
    }
}
