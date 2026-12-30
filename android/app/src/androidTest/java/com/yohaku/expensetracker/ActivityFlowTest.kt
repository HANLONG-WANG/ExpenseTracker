package com.yohaku.expensetracker

import com.yohaku.expensetracker.ui.haptics.Haptic
import android.graphics.Bitmap
import android.os.Parcel
import androidx.compose.runtime.saveable.SaverScope
import com.yohaku.expensetracker.platform.desktop.DesktopTarget
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class ActivityFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    @get:Rule(order=1) val failureArtifacts=RegressionFailureArtifacts(ui)
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private val recorder=RecordingHapticOutput()
    private lateinit var vm:AppViewModel
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-14T00:00:00Z"),ZoneOffset.UTC))
        vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock));runBlocking{vm.preferences.setHapticsEnabled(true)};ui.setContent{NativeApp(vm,haptics=recorder)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun tap(text:String) {
        ui.waitUntil(10000){ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
        ui.onNodeWithText(text).performScrollTo().performClick()
    }
    private fun shot(name:String,sheet:Boolean,cover:Boolean=false,reset:Boolean=true) {
        if (!visualEnabled()) return
        if(reset)ui.onNodeWithTag(if(sheet)"sheet-scroll"else"page-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
        if(cover)ui.onNodeWithTag("activity-cover").performScrollTo()
        ui.waitForIdle()
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"phase-b-p11/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.contains("friend")||name.endsWith("-keyboard")) {
            val screen=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{screen.compress(Bitmap.CompressFormat.PNG,100,it)}
            screen.recycle()
        }
    }
    private fun clearHeader(node:SemanticsNodeInteraction):SemanticsNodeInteraction {
        node.performScrollTo();ui.waitForIdle()
        val top=node.getUnclippedBoundsInRoot().top.value
        val header=ui.onNodeWithTag("sheet-header",useUnmergedTree=true).getUnclippedBoundsInRoot().bottom.value
        if(top<header+8) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
            ui.waitForIdle()
        }
        return node
    }
    private fun imeVisible()=android.view.inspector.WindowInspector.getGlobalWindowViews().any{view->
        androidx.core.view.ViewCompat.getRootWindowInsets(view)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true
    }
    @Test fun featuredActivityKeepsDefaultDestinationAndShowsRefundedNet() {
        val (book,selected,event)=runBlocking {
            val book=repo.createBook("生活",Currency.JPY,startDate="2026-10-01")
            repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
            repo.setActivityMode(book,true)
            val current=repo.saveActivity(book,"秋季","2026-10-01","2026-10-31",null)
            val selected=repo.saveActivity(book,"冬季","2026-12-01","2026-12-31",null)
            val account=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val category=repo.saveCategory(book,"交通",EntryKind.EXPENSE,null)
            val event=repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,activityId=selected,amount="303",date="2026-10-13"))
            val refund=Money(Currency.JPY,3)
            repo.saveRefund(book,RefundInput(event,refund,account,refund,refund,"2026-10-14",true))
            repo.setActivityMode(book,true,current)
            vm.preferences.select(book)
            Triple(book,selected,event)
        }
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
        ui.runOnIdle{vm.navigate("life")}
        ui.press("life-pin")
        ui.press("life-pin-$selected")
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("life-pin-auto").fetchSemanticsNodes().isEmpty()}
        assertEquals(selected,runBlocking{vm.preferences.featuredActivity(book).first()})
        val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
        assertEquals(snapshot.availableActivities.single{it.name=="秋季"}.id,snapshot.features?.activeActivityId)
        ui.press("activity-open-$selected")
        ui.waitUntil(10000){ui.onAllNodesWithTag("event-$event").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("event-$event").assertTextContains("−¥300").assertTextContains("已退 ¥3",substring=true)
    }

    @Test fun advancePaymentAndGlobalEntryKeepTheirOwnDestination() {
        for((theme,language) in testLooks(this)) {
            val (book,trip,hotel)=runBlocking {
                val book=repo.createBook("旅行",Currency.JPY,theme,language,"2026-10-01",100000)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"旅行账户",AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
                val hotel=repo.saveCategory(book,"住宿",EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val trip=repo.saveActivity(book,"2027新年旅行","2026-12-31","2027-01-03",Money(Currency.JPY,58000),true)
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=hotel,amount="12399",date="2026-10-13",merchant="Agoda",activityId=trip))
                vm.preferences.select(book)
                Triple(book,trip,hotel)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("life/$trip")}
            shot("$theme-$language-trip",false)
            ui.press("activity-category-detail-add")
            ui.press("activity-category-picker-close")
            ui.onNodeWithTag("sheet-close").assertDoesNotExist()
            ui.press("nav-add")
            ui.waitUntil(10000){ui.onAllNodesWithTag("entry-destination").fetchSemanticsNodes().isNotEmpty()}
            ui.onNode(hasText("日常") and hasAnyAncestor(hasTestTag("entry-destination"))).assertIsDisplayed()
            ui.runOnIdle{vm.leaveEntry(book,false,"life/$trip")}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value&&(vm.state.value as AppState.Ready).snapshot?.draft==null}
            ui.press("activity-record")
            ui.waitUntil(10000){vm.entry.value?.activityId==trip}
            ui.onNodeWithTag("entry-payment-date").assertTextContains("2026-10-14")
            ui.press("entry-payment-date")
            ui.press("entry-activity-start")
            assertEquals("2026-12-31",vm.entry.value!!.date)
            assertEquals(vm.entry.value!!.date,vm.entry.value!!.settlementDate)
            ui.press(hasText("住宿") and hasClickAction() and hasAnyAncestor(hasTestTag("category-group-$hotel")))
            ui.waitUntil(10000){ui.onAllNodesWithTag("entry-amount").fetchSemanticsNodes().isNotEmpty()}
            if(testOption("phaseBKeyboard"))ui.waitUntil(10000){imeVisible()}
            ui.onNode(hasText("2027新年旅行") and hasAnyAncestor(hasTestTag("entry-destination"))).assertIsDisplayed()
            ui.onNodeWithTag("entry-payment-date").assertTextContains("2026-12-31").assertIsDisplayed()
            shot("$theme-$language-trip-keyboard",true,reset=false)
            ui.runOnIdle{vm.leaveEntry(book,false,"life/$trip")}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val entry=(vm.state.value as AppState.Ready).snapshot!!.activityExpenses(trip).single()
            ui.press("event-"+entry.id)
            ui.press("record-trash-preview")
            ui.press("confirm-entry-lifecycle")
            ui.waitUntil(10000){!vm.busy.value&&vm.route.value=="life/$trip"}
            ui.onNodeWithTag("activity-record").assertExists()
        }
    }

    @Test fun activitiesModeReserveAndOtherPayerInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@ActivityFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val values=runBlocking {
                val book=repo.createBook("活動 $theme $language",Currency.JPY,startDate="2026-10-01",budgetMinor=100000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
                val category=repo.saveCategory(book,"生活",EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,"秋の旅","2026-10-01","2026-10-31",Money(Currency.JPY,40000))
                val friend=repo.saveFriend(book,"朋友A");repo.addParticipant(book,activity,friend)
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="6000",date="2026-10-14",merchant="晚餐",activityId=activity,treatEnabled=true,treatFriends=listOf(friend)))
                val merchant=repo.saveMerchant(book,"晚餐")
                repo.saveMerchant(book,"夜の喫茶",id=merchant)
                vm.preferences.select(book);book to activity
            }
            val (book,activity)=values
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.navigate("life")}
            shot("$theme-$language-list",false)
            ui.press("activity-open-$activity")
            shot("$theme-$language-cover",false,true)
            ui.pressMenu("activity-more","activity-record-here")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.features?.activeActivityId==activity&&!vm.busy.value}
            shot("$theme-$language-activity",false)
            // The ledger moves while a form is open: the first save only shows the new figures, the second one saves.
            fun saveAfterChange(save:String,shotName:String) {
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag(save).fetchSemanticsNodes().isNotEmpty()}
                runBlocking{val latest=repo.dao.book(book)!!;repo.dao.putBook(latest.copy(budgetMinor=latest.budgetMinor!!+1))}
                val before=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
                recorder.clear();ui.press(save)
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("form-review-changed").fetchSemanticsNodes().isNotEmpty()&&recorder.calls.isNotEmpty()}
                assertNull(vm.error.value)
                val unchanged=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
                assertEquals(before.activities,unchanged.activities);assertEquals(before.reserves,unchanged.reserves);assertEquals(before.treats,unchanged.treats)
                assertEquals(listOf(Triple(theme,Haptic.Warning,1f)),recorder.calls.toList())
                shot("$theme-$language-$shotName-stale",true,reset=false)
                ui.press(save)
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag(save).fetchSemanticsNodes().isEmpty()&&recorder.calls.size==2}
                assertEquals(listOf(Haptic.Warning,Haptic.Done),recorder.calls.map{it.second})
            }
            ui.pressMenu("activity-more","activity-edit")
            ui.onNodeWithTag("activity-budget").performScrollTo().performTextReplacement("45000")
            saveAfterChange("activity-save","activity")
            assertEquals(45000L,runBlocking{repo.dao.activity(book,activity)!!.budgetMinor})
            ui.press("activity-add-reserve")
            val keyboard=InstrumentationRegistry.getArguments().getString("phaseBKeyboard")=="true"
            ui.press("reserve-save")
            ui.onAllNodesWithTag("activity-field-error").assertCountEquals(2)
            assertNull(vm.error.value)
            val reserveName=ui.onNodeWithTag("reserve-name")
            if(keyboard){clearHeader(reserveName).performTouchInput{click()};ui.waitUntil(10000){imeVisible()}}
            reserveName.performScrollTo().performTextReplacement("住宿")
            ui.onNodeWithTag("reserve-amount").performScrollTo().performTextReplacement("20000")
            ui.onNode(hasText("¥0 → ¥20,000") and hasAnyAncestor(hasTestTag("sheet-scroll"))).assertExists()
            if(keyboard) {
                val save=ui.onNodeWithTag("reserve-save").assertIsDisplayed()
                val viewport=ui.onNodeWithTag("sheet-scroll").getUnclippedBoundsInRoot()
                val button=save.getUnclippedBoundsInRoot()
                assertTrue("Reserve save docks below the scroll viewport",button.top>=viewport.bottom)
                val view=android.view.inspector.WindowInspector.getGlobalWindowViews().first{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}
                val status=androidx.core.view.ViewCompat.getRootWindowInsets(view)!!.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top/view.resources.displayMetrics.density
                assertTrue("Sheet title stays below the Android status bar",ui.onNodeWithTag("sheet-header",useUnmergedTree=true).getUnclippedBoundsInRoot().top.value>=status)
                assertTrue("Save clears the sticky sheet header",button.top>=ui.onNodeWithTag("sheet-header",useUnmergedTree=true).getUnclippedBoundsInRoot().bottom)
                shot("$theme-$language-reserve-keyboard",true,reset=false)
            }
            saveAfterChange("reserve-save","reserve")
            assertEquals("住宿",runBlocking{repo.dao.reserves(book).single().name})
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.reserves?.size==1&&!vm.busy.value}
            ui.press("activity-other-paid")
            ui.onNodeWithTag("field-"+text("这次是什么","何の支払？")).performScrollTo().performTextReplacement("午餐")
            ui.press("split-mode-1")
            val currencyLabel=text("币种","通貨")
            ui.press("select-trigger-$currencyLabel");ui.press("select-option-$currencyLabel-${Currency.USD.ordinal}")
            ui.onNodeWithTag("treat-amount").performScrollTo().performTextReplacement("20")
            ui.onNodeWithTag("treat-base").performScrollTo().performTextReplacement("3000")
            ui.press("treat-save")
            ui.onAllNodesWithTag("activity-field-error").assertCountEquals(2)
            assertNull(vm.error.value)
            val mineAmount=ui.onNodeWithTag("field-"+text("你","あなた")+" · USD")
            if(keyboard) {
                clearHeader(mineAmount).performTouchInput{click()}
                ui.waitUntil(10000){imeVisible()}
                ui.waitForIdle()
                val field=ui.onNodeWithTag("field-group-"+text("你","あなた")+" · USD",useUnmergedTree=true)
                ui.waitUntil(5000){field.getUnclippedBoundsInRoot().bottom<=ui.onNodeWithTag("entry-save-dock").getUnclippedBoundsInRoot().top}
                shot("$theme-$language-shares-keyboard",true,reset=false)
            }
            mineAmount.performScrollTo().performTextReplacement("10")
            val friendAmount=ui.onNodeWithTag("field-朋友A · USD")
            friendAmount.performScrollTo().performTextReplacement("10")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            clearHeader(friendAmount)
            shot("$theme-$language-treat-amounts",true,reset=false)
            ui.press("split-mode-2")
            val percentage=ui.onNodeWithTag("field-"+text("你","あなた")+" · %")
            percentage.assertTextEquals("")
            percentage.performScrollTo().performTextReplacement("35")
            ui.settleKeyboard()
            ui.press("split-mode-1")
            mineAmount.assertTextContains("10")
            friendAmount.assertTextContains("10")
            ui.press("split-mode-2")
            percentage.assertTextContains("35")
            ui.press("split-mode-1")
            saveAfterChange("treat-save","treat")
            assertEquals("午餐",runBlocking{repo.snapshot(repo.dao.book(book)!!).first().treats.single{it.eventId==null}.name})
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.treats?.size==2&&!vm.busy.value}
            ui.press("friend-balance-card")
            ui.onNode(hasText(text("你多替对方承担","あなたが多く負担")) and hasAnyAncestor(hasTestTag("sheet-scroll"))).performScrollTo().assertExists()
            ui.onNodeWithTag("lead-amount").assertTextEquals("¥1,500")
            ui.onNode(hasText("夜の喫茶") and hasAnyAncestor(hasTestTag("sheet-scroll"))).performScrollTo().assertExists()
            ui.onNode(hasText("晚餐") and hasAnyAncestor(hasTestTag("sheet-scroll"))).assertDoesNotExist()
            val mine=ui.onNode(hasText(text("我请客","ごちそうした")) and hasClickAction()).getUnclippedBoundsInRoot()
            val theirs=ui.onNode(hasText(text("别人请我","ごちそうになった")) and hasClickAction()).getUnclippedBoundsInRoot()
            if(mine.right<=theirs.left)assertEquals(mine.bottom.value-mine.top.value,theirs.bottom.value-theirs.top.value,1.5f)
            shot("$theme-$language-friend",true,reset=false)
            val other=runBlocking{repo.snapshot(repo.dao.book(book)!!).first().treats.single{it.eventId==null}}
            ui.press("pair-treat-${other.id}")
            ui.press("treat-edit")
            ui.press("sheet-close")
            ui.onNodeWithTag("treat-edit").assertExists()
            ui.press("sheet-close")
            ui.onNodeWithTag("pair-treat-${other.id}").assertExists()
            ui.press("sheet-close")
            val s=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,s.events.size);assertEquals(194000L,s.balance(s.accounts.single()));assertEquals(1500L,s.friendBalances(activity).single().difference)
            assertEquals(20000L,s.budgetProjection("2026-10").activityReserveMinor)
            ui.runOnIdle{vm.navigate("friends")}
            shot("$theme-$language-friend-directory",false)
            ui.onNodeWithTag("friend-roster-"+s.friends.single().id).performScrollTo().performClick()
            shot("$theme-$language-friend-detail",false)
            ui.press("friend-edit")
            ui.onNodeWithTag("friend-name").performTextReplacement("朋友B")
            ui.press("sheet-close")
            ui.onNodeWithTag("activity-discard").assertExists()
            ui.press("activity-discard")
            ui.press("friend-activity-$activity")
            ui.onNodeWithTag("lead-amount").assertTextEquals("¥1,500")
            ui.onNodeWithTag("sheet-close").performClick()
            ui.runOnIdle{vm.editEntry(s,s.events.single())}
            ui.waitUntil(10000){vm.entry.value?.id==s.events.single().id}
            assertTrue(vm.entry.value!!.treatEnabled);assertEquals(s.allocations.filter{it.treatId==s.treats.first{t->t.eventId!=null}.id}.mapNotNull{it.friendId},vm.entry.value!!.treatFriends)
            ui.onNodeWithTag("toggle-"+text("我请客，记录朋友份额","ごちそうした分を記録")).performScrollTo().assertIsOn()
            ui.entryAction("entry-save-button").performClick()
            tap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val edited=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,edited.events.size);assertEquals(1,edited.postings.size);assertEquals(1500L,edited.friendBalances(activity).single().difference)
            ui.runOnIdle{vm.navigate("life")}
            ui.press("activity-recording-exit")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.features?.activeActivityId==null&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("life/$activity")}
            val treatId=edited.treats.single{it.eventId==null}.id
            val restoreTag="restore-treat-$treatId"
            ui.press("activity-treat-$treatId");ui.press("treat-remove")
            ui.onNodeWithText(text("往来里减去朋友A替你承担的 ¥1,500","朋友Aがあなたの分として負担した ¥1,500 を往来から除きます")).assertExists()
            shot("$theme-$language-treat-remove",true)
            ui.press("treat-remove-confirm-$treatId")
            ui.press("activity-removed-treats")
            ui.waitUntil(10000){ui.onAllNodesWithTag(restoreTag).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            ui.onNodeWithTag(restoreTag).performScrollTo()
            shot("$theme-$language-treat-deleted",false,reset=false)

            // Disabling also exits recording mode. The history stays readable.
            ui.pressMenu("activity-more","activity-record-here")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.features?.activeActivityId==activity&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("life")}
            ui.pressMenu("activity-list-more","activity-mode-toggle")
            ui.waitUntil(10000){ui.onAllNodesWithTag("activity-mode-off").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            assertNull((vm.state.value as AppState.Ready).snapshot!!.features!!.activeActivityId)
            ui.runOnIdle{vm.navigate("life/$activity")}
            ui.press("activity-removed-treats")
            ui.onNodeWithTag(restoreTag).assertDoesNotExist()
            ui.onNodeWithTag("reserve-release-"+s.reserves.single().id).assertDoesNotExist()
            shot("$theme-$language-treat-readonly",false,reset=false)
            ui.press("activity-mode-enable")
            ui.waitUntil(10000){ui.onAllNodesWithTag(restoreTag).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            ui.press(restoreTag)
            ui.waitUntil(10000){ui.onAllNodesWithTag(restoreTag).fetchSemanticsNodes().isEmpty()&&!vm.busy.value}
            ui.onNodeWithTag("activity-treat-$treatId").performScrollTo().assertIsDisplayed()
            assertEquals(1500L,runBlocking{repo.snapshot(repo.dao.book(book)!!).first().friendBalances(activity).single().difference})
        }
    }
    @Test fun crossMonthReserveAndEndedActivityRuleInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@ActivityFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,activity,reserveId)=runBlocking {
                val book=repo.createBook("旅 $theme $language",Currency.JPY,startDate="2026-10-01",budgetMinor=100000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,text("银行","銀行"),AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
                val category=repo.saveCategory(book,text("交通","交通費"),EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,text("秋季旅行","秋の旅"),"2026-10-01","2026-11-30",Money(Currency.JPY,40000))
                val reserve=ReserveInput(activity,text("住宿","宿泊"),"2026-10-20",Money(Currency.JPY,10000))
                assertTrue(repo.commitReserve(repo.previewReserve(book,reserve)))
                repo.saveRecurrence(book,RecurrenceInput(text("交通月票","定期券"),account,category,Money(Currency.JPY,2000),
                    null,false,RecurrenceFrequency.MONTHLY,"2026-10-20",endDate="2026-12-20",activityId=activity))
                repo.ensureOccurrences(book,"2026-11")
                repo.ensureOccurrences(book,"2026-12")
                vm.preferences.select(book)
                Triple(book,activity,repo.dao.reserves(book).single().id)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("life/$activity")}
            ui.press("reserve-$reserveId")
            ui.onNodeWithTag("date-field-0").performScrollTo().performClick()
            ui.onNodeWithContentDescription(text("下一月","次の月")).performScrollTo().performClick()
            ui.onNodeWithContentDescription("2026-11-20").performScrollTo().performClick()
            val sheet=hasAnyAncestor(hasTestTag("sheet-scroll"))
            for(month in listOf(10,11))ui.onNode(hasText("2026年$month"+text("月还能花","月の使える額")) and sheet).performScrollTo().assertExists()
            shot("$theme-$language-reserve-cross-month",true)
            ui.press("reserve-save")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("sheet-close").fetchSemanticsNodes().isEmpty()}
            assertEquals("2026-11-20",runBlocking{repo.dao.reserves(book).single().date})
            ui.pressMenu("activity-more","activity-end")
            for(line in listOf(text("结束后不能重新开启","終了すると再開できません"),text("1 条固定支出仅在活动期间内生效","固定費 1 件はシーンの期間内のみ有効です"),text("撤下期间外的 1 笔待付","期間外の支払予定 1 件を取り下げ")))
                ui.onNodeWithText(line).assertExists()
            shot("$theme-$language-activity-end-preview",true,reset=false)
            ui.press("confirm-activity-end")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.activities?.any{it.id==activity&&it.ended}==true&&!vm.busy.value}
            val november=runBlocking{repo.dao.occurrences(book).single{it.scheduledDate=="2026-11-20"}}
            ui.pressMenu("activity-more","activity-edit")
            ui.press("date-field-1")
            ui.onNodeWithContentDescription("2026-11-19").performScrollTo().performClick()
            ui.press("activity-save")
            ui.onNodeWithTag("activity-withdraw-${november.id}").assertExists()
            ui.onNode(hasText("¥2,000 → ¥0") and sheet).assertExists()
            shot("$theme-$language-activity-withdraw",true)
            ui.onNodeWithTag("sheet-close").performClick()
            assertEquals("PENDING",runBlocking{repo.dao.occurrence(book,november.id)!!.status})
            ui.press("activity-save")
            ui.press("activity-confirm-withdraw")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.occurrences?.any{it.id==november.id&&it.status=="WITHDRAWN"}==true&&!vm.busy.value}
            ui.press("activity-record")
            ui.press("entry-payment-date")
            ui.press(hasContentDescription(text("下一月","次の月")))
            ui.onNodeWithContentDescription("2026-11-20").assertIsNotEnabled()
            ui.onNodeWithTag("calendar-input").performScrollTo().performTextReplacement("20261120")
            ui.onNodeWithTag("calendar-range-error").assertExists()
            ui.onNodeWithTag("calendar-input-take").assertDoesNotExist()
            ui.settleKeyboard()
            shot("$theme-$language-ended-calendar",true)
            ui.press(hasContentDescription("2026-11-19"))
            assertEquals("2026-11-19",vm.entry.value!!.date)
            ui.runOnIdle{vm.leaveEntry(book,false,"life")}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
        }
    }

    @Test fun creatingFromEmptyLifeEnablesOnceAndWaitsForAName() {
        for((theme,language) in testLooks(this@ActivityFlowTest)) {
            val book=runBlocking {
                val id=repo.createBook("生活",Currency.JPY,startDate="2026-10-01",theme=theme,language=language)
                repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
                vm.preferences.select(id)
                id
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("life")}
            ui.onNodeWithTag("activity-list-more").assertDoesNotExist()
            ui.onNodeWithTag("activity-create").assertTextContains(if(language=="ja")"オンにしてシーンを作成"else"开启并创建活动")
            shot("$theme-$language-activity-disabled-empty",false)
            ui.press("activity-create")
            ui.waitUntil(10000){ui.onAllNodesWithTag("activity-save").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            ui.onNodeWithTag("activity-field-error").assertDoesNotExist()
            shot("$theme-$language-activity-new",true)
            ui.press("activity-save")
            ui.onNodeWithTag("activity-field-error").assertExists()
            val name=ui.onNodeWithTag("field-"+if(language=="ja")"シーン名"else"活动名称")
            name.performTextReplacement("休日")
            name.assertTextEquals("休日")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            ui.waitUntil(10000){!imeVisible()}
            ui.onNodeWithTag("activity-save").assertIsEnabled()
            ui.press("activity-save")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.availableActivities?.singleOrNull()?.name=="休日"&&!vm.busy.value}
            ui.press("page-back")
            ui.press("activity-create")
            name.assertTextEquals("")
            ui.onNodeWithTag("activity-field-error").assertDoesNotExist()
            ui.press("sheet-close")
        }
    }

    @Test fun amountDraftSurvivesAndroidParcel() {
        val scope=object:SaverScope { override fun canBeSaved(value:Any)=true }
        for(draft in listOf(mapOf("food" to "0","rail" to ""),emptyMap())) {
            val parcel=Parcel.obtain()
            try {
                val saved=with(amountMapSaver){scope.save(draft)}
                parcel.writeValue(saved)
                parcel.setDataPosition(0)
                @Suppress("UNCHECKED_CAST")
                val restored=parcel.readValue(javaClass.classLoader) as Map<String,String>
                assertEquals(draft,amountMapSaver.restore(restored))
            }finally{parcel.recycle()}
        }
    }

    @Test fun categoryBudgetsAddParentAndChildSaveOverTotalAndRemove() {
        for((theme,language) in testLooks(this@ActivityFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("分类预算 $theme $language",Currency.JPY,startDate="2026-10-01",theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val parent=repo.saveCategory(book,"餐饮",EntryKind.EXPENSE,null)
                val child=repo.saveCategory(book,"咖啡",EntryKind.EXPENSE,parent)
                val unused=repo.saveCategory(book,"交通",EntryKind.EXPENSE,null)
                val account=repo.saveAccount(book,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                repo.saveTemplate(book,TemplateInput("车票",EntryKind.EXPENSE,unused,account,Currency.JPY))
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,"秋の旅","2026-10-01","2026-10-31",Money(Currency.JPY,5000))
                vm.preferences.select(book);listOf(book,activity,parent,child,unused)
            }
            val (book,activity,parent,child,unused)=ids
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("life/$activity")}
            ui.pressMenu("activity-more","activity-edit")
            ui.onAllNodes(hasTestTag("activity-category-row-$parent")).assertCountEquals(0)
            clearHeader(ui.onNodeWithTag("activity-category-section"))
            shot("$theme-$language-category-empty",true,reset=false)
            fun tagTap(tag:String){ui.onNodeWithTag(tag).performScrollTo().performClick()}
            tagTap("activity-category-add")
            tagTap("activity-category-option-$parent")
            ui.onNodeWithTag("activity-category-option-$parent").assertIsOn()
            ui.press("sheet-close")
            ui.press(hasText(text("继续填写","入力を続ける")) and hasClickAction())
            tagTap("activity-category-option-$parent")
            ui.onNodeWithTag("activity-category-option-$parent").assertIsOff()
            tagTap("activity-category-option-$parent")
            ui.onNodeWithTag("activity-category-picker-close").assertIsDisplayed()
            shot("$theme-$language-category-picker",true,reset=false)
            tagTap("activity-category-option-$child")
            tagTap("activity-category-option-$unused")
            ui.press("activity-category-picker-close")
            ui.waitUntil(10000){ui.onAllNodes(hasTestTag("activity-category-amount-$parent") and isFocused()).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("activity-category-amount-$parent").performTextReplacement("6000")
            ui.onNodeWithTag("activity-category-amount-$child").performTextReplacement("2000")
            // A real desktop intent goes through home and removes the entire activity page.
            val template=(vm.state.value as AppState.Ready).snapshot!!.templates.single()
            ui.runOnIdle{vm.openDesktopBook(DesktopTarget(book,template.id))}
            ui.waitUntil(10000){!vm.busy.value&&vm.route.value=="entry"&&vm.entry.value!=null}
            ui.press("sheet-close")
            ui.waitUntil(10000){!vm.busy.value&&vm.route.value=="home"}
            ui.press("nav-life")
            ui.press("activity-open-$activity")
            ui.waitUntil(10000){ui.onAllNodesWithTag("activity-save").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("activity-category-amount-$child").assertTextContains("2000")
            ui.onNodeWithTag("activity-category-amount-$unused").performTextReplacement("100")
            ui.onNodeWithTag("activity-category-amount-$unused").performTextClearance()
            ui.press("activity-save")
            ui.onNodeWithTag("activity-field-error").assertExists()
            ui.onNodeWithTag("activity-category-amount-$unused").performTextReplacement("0")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            ui.onNode(hasText(text("超出总预算","総予算を超過")) and hasAnyAncestor(hasTestTag("activity-category-summary"))).performScrollTo().assertExists()
            ui.onNode(hasText("¥6,000") and hasAnyAncestor(hasTestTag("activity-category-summary"))).assertExists()
            clearHeader(ui.onNodeWithTag("activity-category-row-$parent"))
            shot("$theme-$language-category-editor",true,reset=false)
            fun save() {
                ui.press("activity-save")
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("sheet-close").fetchSemanticsNodes().isEmpty()}
                assertNull(vm.error.value)
            }
            fun budgets()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first().activityBudgets.filter{it.activityId==activity}.associate{it.categoryId to it.amountMinor}}
            save()
            assertEquals(mapOf(parent to 6000L,child to 2000L,unused to 0L),budgets())
            ui.onNodeWithTag("budget-category-list").performScrollTo()
            shot("$theme-$language-category-detail",false,reset=false)
            tagTap("budget-category-$child")
            ui.waitUntil(10000){ui.onAllNodes(hasTestTag("activity-category-amount-$child") and isFocused()).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("activity-category-amount-$child").assertIsFocused()
            ui.onNodeWithTag("activity-budget").assertDoesNotExist()
            ui.onNodeWithTag("activity-category-amount-$unused").performTextClearance()
            ui.press("activity-save")
            assertEquals(0L,budgets()[unused])
            ui.press("sheet-close")
            ui.onNodeWithTag("activity-discard").assertExists()
            ui.press("sheet-close")
            tagTap("activity-category-remove-$unused")
            tagTap("activity-category-remove-$parent")
            ui.onNodeWithTag("activity-category-row-$parent").assertDoesNotExist()
            save()
            assertEquals(mapOf(child to 2000L),budgets())
            ui.onNodeWithTag("budget-category-$child").performScrollTo()
            shot("$theme-$language-category-single",false,reset=false)
            tagTap("activity-category-detail-add")
            ui.onNodeWithTag("activity-category-picker").assertExists()
            ui.onNodeWithTag("activity-category-option-$child").assertIsNotEnabled()
            ui.onNodeWithTag("sheet-close").performClick()
            runBlocking{repo.setActivityMode(book,false)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.features?.activityMode==false}
            ui.onNodeWithTag("budget-category-$child").assertHasNoClickAction()
            ui.onNodeWithTag("activity-category-detail-add").assertDoesNotExist()
        }
    }

    @Test fun friendsAreAddedFromTheFormsThatSplitWithoutLosingInput() {
        for((theme,language) in testLooks(this@ActivityFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("添加 $theme $language",Currency.JPY,startDate="2026-10-01",theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-10-01")
                val category=repo.saveCategory(book,"餐饮",EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,"周末聚餐","2026-10-01","2026-10-31",null)
                val known=repo.saveFriend(book,"朋友A");vm.preferences.select(book);listOf(book,category,activity,known)
            }
            val book=ids[0];val activity=ids[2];val known=ids[3]
            fun snapshot()=(vm.state.value as AppState.Ready).snapshot!!
            fun friend(name:String)=snapshot().friends.single{it.name==name}.id
            fun addNamed(name:String) {
                ui.onNodeWithTag("field-"+text("新朋友的名字","新しい友達の名前")).performScrollTo().performTextReplacement(name)
                ui.settleKeyboard();ui.onNodeWithTag("friends-add").performScrollTo().performClick()
                ui.waitUntil(10000){!vm.busy.value&&snapshot().friends.any{it.name==name}&&ui.onAllNodesWithTag("friends-add").fetchSemanticsNodes().isEmpty()}
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            // An expense in an activity nobody has joined yet: one friend from the list, one new name.
            ui.runOnIdle{vm.startEntry(snapshot(),activityId=activity)};ui.waitUntil(10000){vm.entry.value!=null&&!vm.busy.value}
            ui.runOnIdle{vm.changeEntry(book,vm.entry.value!!.copy(categoryId=ids[1],amount="6000",note="两人份",treatEnabled=true));vm.navigate("entry")}
            shot("$theme-$language-friend-split-empty",true,reset=false)
            ui.onNodeWithTag("split-add-friend").performScrollTo().performClick()
            ui.onNodeWithTag("friend-choice-$known").performScrollTo().performClick();shot("$theme-$language-friend-split-add",true)
            addNamed("朋友C")
            ui.onNodeWithTag("split-friend-$known").performScrollTo().assertIsOn()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.Checkbox))
            ui.onNodeWithTag("split-friend-"+friend("朋友C")).assertIsOn()
            ui.onNodeWithTag("split-add-friend").assertExists();shot("$theme-$language-friend-split-added",true,reset=false)
            assertEquals("6000",vm.entry.value!!.amount);assertEquals("两人份",vm.entry.value!!.note)
            ui.press("split-mode-1")
            val mine=ui.onNodeWithTag("field-"+text("你","あなた")+" · JPY")
            mine.performScrollTo().performTextReplacement("2000")
            ui.settleKeyboard()
            ui.press("split-mode-2")
            ui.press("entry-payment-date")
            ui.press("sheet-close")
            ui.press("split-mode-1")
            mine.assertTextContains("2000")
            ui.press("split-mode-0")
            ui.entryAction("entry-save-button").performClick();tap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value&&snapshot().allocations.size==3}
            // Adding someone to the split keeps the payer until a deliberate switch.
            ui.runOnIdle{vm.navigate("life/$activity")}
            ui.onNodeWithTag("activity-other-paid").performScrollTo().performClick()
            ui.press("treat-save")
            ui.onNodeWithTag("activity-field-error").assertExists()
            assertNull(vm.error.value)
            ui.onNodeWithTag("treat-payer-$known").assertIsSelected()
            ui.onNodeWithTag("treat-amount").performScrollTo().performTextReplacement("2000")
            ui.settleKeyboard();ui.onNodeWithTag("payer-add-friend").performScrollTo().performClick();addNamed("朋友D")
            ui.onNodeWithTag("treat-payer-$known").assertIsSelected()
            ui.onNodeWithTag("treat-payer-"+friend("朋友D")).assertIsNotSelected()
            shot("$theme-$language-friend-payer-kept",true)
            ui.press("treat-payer-"+friend("朋友D"))
            ui.onNodeWithTag("treat-payer-"+friend("朋友D")).performScrollTo().assertIsSelected()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role,Role.RadioButton))
            ui.onNodeWithTag("split-friend-"+friend("朋友D")).assertIsOn()
            ui.onNodeWithTag("treat-amount").assertTextContains("2000");shot("$theme-$language-friend-payer-added",true)
            ui.press("treat-save")
            ui.waitUntil(10000){!vm.busy.value&&snapshot().treats.any{it.payerFriendId==friend("朋友D")}}
        }
    }
    @Test fun friendShortcutsPreselectSecondFriendProtectDraftAndSaveOnlyOnce() {
        for((theme,language) in testLooks(this@ActivityFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("快捷 $theme $language",Currency.JPY,startDate="2026-09-01",theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-09-01")
                val category=repo.saveCategory(book,"餐饮",EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,"九月旅途","2026-09-01","2026-09-30",Money(Currency.JPY,40000))
                val first=repo.saveFriend(book,"朋友A");val second=repo.saveFriend(book,"朋友B")
                repo.addParticipant(book,activity,first);repo.addParticipant(book,activity,second)
                repo.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="6000",date="2026-09-14",activityId=activity,treatEnabled=true,treatFriends=listOf(first,second)))
                vm.preferences.select(book);listOf(book,account,category,activity,first,second)
            }
            val book=ids[0];val account=ids[1];val category=ids[2];val activity=ids[3];val first=ids[4];val second=ids[5]
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            fun openPair(){ui.runOnIdle{vm.openActivityFriend.value=activity to second;vm.navigate("life/$activity")};ui.waitUntil(10000){ui.onAllNodesWithTag("sheet-close").fetchSemanticsNodes().isNotEmpty()}}
            openPair();shot("$theme-$language-friend-shortcut-pair",true);tap(text("别人请我","ごちそうになった"))
            ui.onNodeWithTag("treat-payer-$second").assertIsSelected()
            ui.onNodeWithTag("field-"+text("这次是什么","何の支払？")).performScrollTo().performTextReplacement("旅途午餐")
            ui.onNodeWithTag("treat-amount").performScrollTo().performTextReplacement("2000")
            shot("$theme-$language-friend-shortcut-other",true)
            ui.press("treat-save")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.treats?.size==2&&!vm.busy.value}
            val old=EntryDraft(accountId=account,categoryId=category,amount="123",note="未保存旧记录")
            runBlocking{repo.saveDraft(book,old)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.draft?.mediaSession==old.mediaSession}
            openPair();tap(text("我请客","ごちそうした"));ui.onNodeWithTag("draft-resume").performClick()
            assertEquals(old.mediaSession,vm.entry.value!!.mediaSession);assertEquals("123",vm.entry.value!!.amount);assertNull(vm.entry.value!!.activityId)
            ui.runOnIdle{vm.leaveEntry(book,true,"life")};ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            openPair();tap(text("我请客","ごちそうした"));ui.onNodeWithTag("draft-replace").performClick()
            ui.waitUntil(10000){vm.entry.value?.activityId==activity&&!vm.busy.value}
            assertTrue(vm.entry.value!!.treatEnabled);assertEquals(listOf(second),vm.entry.value!!.treatFriends)
            assertEquals("2026-09-30",vm.entry.value!!.date)
            ui.onNode(hasText("餐饮") and hasClickAction() and hasAnyAncestor(hasTestTag("category-group-$category"))).performScrollTo().performClick()
            val keyboard=InstrumentationRegistry.getArguments().getString("phaseBKeyboard")=="true"
            val amount=ui.onNodeWithTag("field-"+text("金额","金額")+" · JPY")
            if(keyboard){clearHeader(amount).performTouchInput{click()};ui.waitUntil(10000){imeVisible()}}
            amount.performScrollTo().performTextReplacement("10000")
            val save=ui.entryAction("entry-save-button")
            if(keyboard) {
                assertTrue("Save remains above the real keyboard",save.getUnclippedBoundsInRoot().bottom<=ui.onNodeWithTag("sheet-scroll").getUnclippedBoundsInRoot().bottom)
                shot("$theme-$language-friend-shortcut-me-keyboard",true,reset=false)
                save.performTouchInput{click()}
            }else save.performClick()
            tap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            assertEquals("life/$activity",vm.route.value)
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(2,saved.events.size);assertEquals(2,saved.postings.size);assertEquals(84000L,saved.balance(saved.accounts.single()))
            assertEquals(2000L,saved.friendBalances(activity).first{it.friend.id==first}.difference)
            val pair=saved.friendBalances(activity).first{it.friend.id==second}
            assertEquals(7000L,pair.iGive);assertEquals(1000L,pair.theyGive);assertEquals(6000L,pair.difference)
            assertEquals("2026-09-30",saved.treats.single{it.payerFriendId==second}.date)
            assertEquals("2026-09-30",saved.events.single{it.amountMinor==10000L}.date)
        }
    }

}
