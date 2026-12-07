package com.yohaku.expensetracker

import com.yohaku.expensetracker.ui.haptics.Haptic
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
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
        if(name.contains("friend")||name.endsWith("-reserve-keyboard")) {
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
            tap(text("打开活动","シーンを開く"))
            shot("$theme-$language-cover",false,true)
            tap(text("进入记录模式","記録モードを開始"))
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.features?.activeActivityId==activity&&!vm.busy.value}
            shot("$theme-$language-activity",false)
            fun confirmStale(label:String,shotName:String) {
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()}
                runBlocking{val latest=repo.dao.book(book)!!;repo.dao.putBook(latest.copy(budgetMinor=latest.budgetMinor!!+1))}
                val before=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
                recorder.clear();tap(label)
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("activity-review-refreshed").fetchSemanticsNodes().isNotEmpty()&&recorder.calls.isNotEmpty()}
                assertNull(vm.error.value)
                val unchanged=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
                assertEquals(before.activities,unchanged.activities);assertEquals(before.reserves,unchanged.reserves);assertEquals(before.treats,unchanged.treats)
                assertEquals(listOf(Triple(theme,Haptic.Warning,1f)),recorder.calls.toList())
                ui.onNodeWithTag("activity-review-refreshed").assertTextEquals(text("资料已变化，请按当前影响重新确认。","情報が変わりました。現在の影響を再確認してください。"))
                shot("$theme-$language-$shotName-stale",true)
                tap(label)
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("activity-review-refreshed").fetchSemanticsNodes().isEmpty()&&recorder.calls.size==2}
                assertEquals(listOf(Haptic.Warning,Haptic.Done),recorder.calls.map{it.second})
            }
            tap(text("编辑活动与预算","シーンと予算を編集"))
            ui.onNodeWithTag("field-"+text("总预算 / 可留空","総予算・空欄可")).performScrollTo().performTextReplacement("45000")
            tap(text("预览影响","影響を確認"))
            confirmStale(text("确认保存","保存を確定"),"activity")
            assertEquals(45000L,runBlocking{repo.dao.activity(book,activity)!!.budgetMinor})
            tap(text("＋ 预留资金","＋ 資金を確保"))
            val keyboard=InstrumentationRegistry.getArguments().getString("phaseBKeyboard")=="true"
            val reserveName=ui.onNodeWithTag("field-"+text("预留名称","確保の名前"))
            if(keyboard){clearHeader(reserveName).performTouchInput{click()};ui.waitUntil(10000){imeVisible()}}
            reserveName.performScrollTo().performTextReplacement("住宿")
            ui.onNodeWithTag("field-"+text("本位币金额","基準通貨の金額")+" · JPY").performScrollTo().performTextReplacement("20000")
            if(keyboard) {
                val preview=clearHeader(ui.onNodeWithText(text("预览影响","影響を確認")))
                val viewport=ui.onNodeWithTag("sheet-scroll").getUnclippedBoundsInRoot()
                val button=preview.getUnclippedBoundsInRoot()
                assertTrue("Preview remains above the real keyboard",button.bottom<=viewport.bottom)
                val view=android.view.inspector.WindowInspector.getGlobalWindowViews().first{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}
                val status=androidx.core.view.ViewCompat.getRootWindowInsets(view)!!.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top/view.resources.displayMetrics.density
                assertTrue("Sheet title stays below the Android status bar",ui.onNodeWithTag("sheet-header",useUnmergedTree=true).getUnclippedBoundsInRoot().top.value>=status)
                assertTrue("Preview clears the sticky sheet header",button.top>=ui.onNodeWithTag("sheet-header",useUnmergedTree=true).getUnclippedBoundsInRoot().bottom)
                shot("$theme-$language-reserve-keyboard",true,reset=false)
                clearHeader(preview).performTouchInput{click()}
            }else tap(text("预览影响","影響を確認"))
            confirmStale(text("确认","確定"),"reserve")
            assertEquals("住宿",runBlocking{repo.dao.reserves(book).single().name})
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.reserves?.size==1&&!vm.busy.value}
            tap(text("别人付款 · 记录互请","友達の支払・ごちそうを記録"))
            ui.onNodeWithTag("field-"+text("这次是什么","何の支払？")).performScrollTo().performTextReplacement("午餐")
            fun tagTap(tag:String){ui.onNodeWithTag(tag).performScrollTo().performClick()}
            val splitLabel=text("份额分配","取り分の分け方")
            tagTap("select-trigger-$splitLabel")
            tap(text("指定金额","金額指定"))
            val originalLabel=text("原始币种","元の通貨")
            tagTap("select-trigger-$originalLabel")
            tap("USD")
            ui.onNodeWithTag("field-"+text("整单金额","全体額")).performScrollTo().performTextReplacement("20")
            ui.onNodeWithTag("field-"+text("本位币折算","基準通貨への換算")+" · JPY").performScrollTo().performTextReplacement("3000")
            ui.onNodeWithTag("field-"+text("本人份额 · 原币 USD","自分の取り分 · 元通貨 USD")).performScrollTo().performTextReplacement("10")
            val friendAmount=ui.onNodeWithTag("field-"+text("朋友A份额 · 原币 USD","朋友Aの取り分 · 元通貨 USD"))
            friendAmount.performScrollTo().performTextReplacement("10")
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            clearHeader(friendAmount)
            shot("$theme-$language-treat-amounts",true,reset=false)
            tap(text("预览份额","取り分を確認"));shot("$theme-$language-portions",true)
            confirmStale(text("确认互请记录","ごちそう記録を確定"),"treat")
            assertEquals("午餐",runBlocking{repo.snapshot(repo.dao.book(book)!!).first().treats.single{it.eventId==null}.name})
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.treats?.size==2&&!vm.busy.value}
            tap(text("查看与这位朋友的明细","この友達との明細を見る"))
            ui.onNode(hasText(text("你多替对方承担","自分が多く負担")) and hasAnyAncestor(hasTestTag("sheet-scroll"))).performScrollTo().assertExists()
            ui.onNodeWithTag("lead-amount").assertTextEquals(if(theme=="journal")"¥1,500 ↗"else"¥1,500")
            ui.onNodeWithText("夜の喫茶").performScrollTo().assertExists()
            ui.onNodeWithText("晚餐",substring=false).assertDoesNotExist()
            shot("$theme-$language-friend",true,reset=false)
            ui.onNode(hasText(text("对方替我承担：","相手が自分に：")+"¥1,500") and hasAnyAncestor(hasTestTag("sheet-scroll"))).performScrollTo().assertExists()
            ui.onNodeWithTag("sheet-close").performClick()
            val s=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,s.events.size);assertEquals(194000L,s.balance(s.accounts.single()));assertEquals(1500L,s.friendBalances(activity).single().difference)
            assertEquals(20000L,s.budgetProjection("2026-10").activityReserveMinor)
            ui.runOnIdle{vm.navigate("friends")}
            shot("$theme-$language-friend-directory",false)
            ui.onNodeWithTag("friend-roster-"+s.friends.single().id).performScrollTo().performClick()
            tap("秋の旅 · 2026-10-01 — 2026-10-31")
            ui.onNodeWithTag("lead-amount").assertTextEquals(if(theme=="journal")"¥1,500 ↗"else"¥1,500")
            ui.onNodeWithTag("sheet-close").performClick()
            ui.runOnIdle{vm.editEntry(s,s.events.single())}
            ui.waitUntil(10000){vm.entry.value?.id==s.events.single().id}
            assertTrue(vm.entry.value!!.treatEnabled);assertEquals(s.allocations.filter{it.treatId==s.treats.first{t->t.eventId!=null}.id}.mapNotNull{it.friendId},vm.entry.value!!.treatFriends)
            ui.onNodeWithText(text("本人付款 · 活动内互请","自分の支払・シーンのごちそう")).performScrollTo().assertExists()
            ui.entryAction("entry-save-button").performClick()
            tap(text("确认并保存","確認して保存"))
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val edited=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,edited.events.size);assertEquals(1,edited.postings.size);assertEquals(1500L,edited.friendBalances(activity).single().difference)
            ui.runOnIdle{vm.navigate("life")}
            tap(text("退出记录模式","記録モードを終了"))
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.features?.activeActivityId==null&&!vm.busy.value}
            ui.runOnIdle{vm.openActivity.value=activity}
            val treatId=edited.treats.single{it.eventId==null}.id
            val restoreTag="restore-treat-$treatId"
            tap(text("删除这次互请","このごちそうを削除"))
            ui.onNodeWithText(text("将撤去朋友A替你承担的 ¥1,500","朋友Aがあなたの分として負担した ¥1,500 を往来から除きます。")).assertExists()
            shot("$theme-$language-treat-remove",true)
            tagTap("treat-remove-confirm-$treatId")
            ui.waitUntil(10000){ui.onAllNodesWithTag(restoreTag).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            ui.onNodeWithTag(restoreTag).performScrollTo()
            ui.onNodeWithText(text("已删除的互请","削除したごちそう"),substring=true).assertExists()
            shot("$theme-$language-treat-deleted",false,reset=false)

            val modeLabel=text("本账本活动功能","この帳簿のシーン機能")
            tap(modeLabel)
            val readOnly=text("开启活动功能后可修正、删除或恢复互请","シーン機能を有効にすると、ごちそうの修正・削除・復元ができます")
            ui.waitUntil(10000){ui.onAllNodesWithText(readOnly).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithText(readOnly).performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag(restoreTag).assertDoesNotExist()
            shot("$theme-$language-treat-readonly",false,reset=false)
            tap(modeLabel)
            ui.waitUntil(10000){ui.onAllNodesWithTag(restoreTag).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            tagTap(restoreTag)
            ui.waitUntil(10000){ui.onAllNodesWithTag(restoreTag).fetchSemanticsNodes().isEmpty()&&!vm.busy.value}
            ui.onNodeWithText(text("修正份额","取り分を修正")).performScrollTo().assertIsDisplayed()
            assertEquals(1500L,runBlocking{repo.snapshot(repo.dao.book(book)!!).first().friendBalances(activity).single().difference})
        }
    }
    @Test fun crossMonthReserveAndEndedActivityRuleInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@ActivityFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,activity,rule)=runBlocking {
                val book=repo.createBook("旅 $theme $language",Currency.JPY,startDate="2026-10-01",budgetMinor=100000,theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val account=repo.saveAccount(book,text("银行","銀行"),AccountType.BANK,Currency.JPY,Money(Currency.JPY,200000),"2026-10-01")
                val category=repo.saveCategory(book,text("交通","交通費"),EntryKind.EXPENSE,null)
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,text("秋季旅行","秋の旅"),"2026-10-01","2026-11-30",Money(Currency.JPY,40000))
                val reserve=ReserveInput(activity,text("住宿","宿泊"),"2026-10-20",Money(Currency.JPY,10000))
                assertTrue(repo.commitReserve(repo.previewReserve(book,reserve)))
                val rule=repo.saveRecurrence(book,RecurrenceInput(text("交通月票","定期券"),account,category,Money(Currency.JPY,2000),
                    null,false,RecurrenceFrequency.MONTHLY,"2026-10-20",endDate="2026-12-20",activityId=activity))
                repo.ensureOccurrences(book,"2026-12")
                vm.preferences.select(book)
                Triple(book,activity,rule)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.openActivity.value=activity;vm.navigate("life")}
            tap(text("调整预留","確保を調整"))
            ui.onNodeWithTag("date-field-0").performScrollTo().performClick()
            ui.onNodeWithContentDescription(text("下一月","次の月")).performScrollTo().performClick()
            ui.onNodeWithContentDescription("2026-11-20").performScrollTo().performClick()
            val preview=text("预览影响","影響を確認")
            tap(preview)
            val sheet=hasAnyAncestor(hasTestTag("sheet-scroll"))
            val confirm=text("确认","確定")
            val confirmButton=ui.onNode(hasText(confirm) and sheet)
            ui.waitUntil(10000){ui.onAllNodes(hasText(confirm) and sheet).fetchSemanticsNodes().isNotEmpty()}
            ui.onNode(hasText("2026-10") and sheet).assertExists()
            ui.onNode(hasText("2026-11") and sheet).assertExists()
            shot("$theme-$language-reserve-cross-month",true)
            if(visualEnabled() && confirmButton.getUnclippedBoundsInRoot().bottom>ui.onNodeWithTag("theme-sheet").getUnclippedBoundsInRoot().bottom) {
                confirmButton.performScrollTo()
                shot("$theme-$language-reserve-cross-month-bottom",true,reset=false)
            }
            tap(confirm)
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("sheet-close").fetchSemanticsNodes().isEmpty()}
            tap(text("编辑活动与预算","シーンと予算を編集"))
            tap(text("结束活动并释放预留","終了して確保を解放"))
            tap(preview)
            val impact=text("释放剩余预留。关联的 1 条启用规则只在活动期间生成待办，撤下期间外 1 项。期间内待办仍可补记。",
                "残りの確保を解放します。関連する有効なルール 1 件は期間内のみ予定を生成し、期間外の 1 件を取り下げます。期間内の予定は引き続き記帳できます。")
            ui.waitUntil(10000){ui.onAllNodesWithText(impact).fetchSemanticsNodes().isNotEmpty()}
            clearHeader(ui.onNodeWithText(impact)).assertIsDisplayed()
            shot("$theme-$language-activity-end-preview",true,reset=false)
            tap(text("确认保存","保存を確定"))
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.activities?.any{it.id==activity&&it.ended}==true&&!vm.busy.value}

            ui.runOnIdle{vm.navigate("recurring")}
            val card=hasTestTag("recurrence-rule-$rule")
            ui.onNode(card).performScrollTo()
            val period=text("限活动期间","シーン期間内のみ")+" · 2026-10-01 — 2026-11-30"
            ui.onNode(hasText(period) and hasAnyAncestor(card)).assertIsDisplayed()
            shot("$theme-$language-ended-activity-rule",false,reset=false)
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
                repo.setActivityMode(book,true)
                val activity=repo.saveActivity(book,"秋の旅","2026-10-01","2026-10-31",Money(Currency.JPY,5000))
                vm.preferences.select(book);listOf(book,activity,parent,child,unused)
            }
            val (book,activity,parent,child,unused)=ids
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.openActivity.value=activity;vm.navigate("life")}
            tap(text("编辑活动与预算","シーンと予算を編集"))
            ui.onAllNodes(hasTestTag("activity-category-row-$parent")).assertCountEquals(0)
            clearHeader(ui.onNodeWithTag("activity-category-section"))
            shot("$theme-$language-category-empty",true,reset=false)
            fun tagTap(tag:String){ui.onNodeWithTag(tag).performScrollTo().performClick()}
            fun pick(id:String) {
                tagTap("activity-category-option-$id")
                ui.onNodeWithTag("activity-category-picker").assertDoesNotExist()
                ui.waitUntil(10000){ui.onAllNodes(hasTestTag("activity-category-amount-$id") and isFocused()).fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag("activity-category-amount-$id").assertIsFocused()
            }
            tagTap("activity-category-add");pick(parent)
            ui.onNodeWithTag("activity-category-amount-$parent").performTextReplacement("6000")
            tagTap("activity-category-add")
            ui.onNodeWithTag("activity-category-option-$parent").assertIsNotEnabled()
            clearHeader(ui.onNodeWithTag("activity-category-picker-close"))
            shot("$theme-$language-category-picker",true,reset=false)
            pick(child)
            ui.onNodeWithTag("activity-category-amount-$child").performTextReplacement("2000")
            tagTap("activity-category-add");pick(unused)
            ui.onNodeWithTag("activity-category-amount-$unused").performTextReplacement("100")
            ui.onNodeWithTag("activity-category-amount-$unused").performTextClearance()
            ui.onNodeWithTag("activity-category-row-$unused").assertExists()
            androidx.test.espresso.Espresso.closeSoftKeyboard()
            ui.onNode(hasText(text("超出总预算","総予算を超過")) and hasAnyAncestor(hasTestTag("activity-category-summary"))).performScrollTo().assertExists()
            ui.onNode(hasText("¥6,000") and hasAnyAncestor(hasTestTag("activity-category-summary"))).assertExists()
            clearHeader(ui.onNodeWithTag("activity-category-row-$parent"))
            shot("$theme-$language-category-editor",true,reset=false)
            fun save() {
                tap(text("预览影响","影響を確認"));tap(text("确认保存","保存を確定"))
                ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("sheet-close").fetchSemanticsNodes().isEmpty()}
                assertNull(vm.error.value)
            }
            fun budgets()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first().activityBudgets.filter{it.activityId==activity}.associate{it.categoryId to it.amountMinor}}
            save()
            assertEquals(mapOf(parent to 6000L,child to 2000L),budgets())
            ui.onNodeWithTag("budget-category-list").performScrollTo()
            shot("$theme-$language-category-detail",false,reset=false)
            tagTap("budget-category-$child")
            ui.waitUntil(10000){ui.onAllNodes(hasTestTag("activity-category-amount-$child") and isFocused()).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("activity-category-amount-$child").assertIsFocused()
            ui.onNodeWithTag("activity-category-row-$unused").assertDoesNotExist()
            tagTap("activity-category-remove-$parent")
            ui.onNodeWithTag("activity-category-row-$parent").assertDoesNotExist()
            save()
            assertEquals(mapOf(child to 2000L),budgets())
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
            fun openPair(){ui.runOnIdle{vm.openActivityFriend.value=activity to second;vm.navigate("life")};ui.waitUntil(10000){ui.onAllNodesWithTag("sheet-close").fetchSemanticsNodes().isNotEmpty()}}
            openPair();shot("$theme-$language-friend-shortcut-pair",true);tap(text("别人请我","ごちそうになった"))
            ui.onNodeWithTag("select-trigger-"+text("付款朋友","支払った友達")).assertTextContains("朋友B",substring=true)
            ui.onNodeWithTag("field-"+text("这次是什么","何の支払？")).performScrollTo().performTextReplacement("旅途午餐")
            ui.onNodeWithTag("field-"+text("整单金额","全体額")).performScrollTo().performTextReplacement("2000")
            shot("$theme-$language-friend-shortcut-other",true)
            tap(text("预览份额","取り分を確認"));tap(text("确认互请记录","ごちそう記録を確定"))
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.treats?.size==2&&!vm.busy.value}
            val old=EntryDraft(accountId=account,categoryId=category,amount="123",note="未保存旧记录")
            runBlocking{repo.saveDraft(book,old)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.draft?.mediaSession==old.mediaSession}
            openPair();tap(text("我请客","ごちそうした"));tap(text("继续这笔草稿","下書きを続ける"))
            assertEquals(old.mediaSession,vm.entry.value!!.mediaSession);assertEquals("123",vm.entry.value!!.amount);assertNull(vm.entry.value!!.activityId)
            ui.runOnIdle{vm.leaveEntry(book,true,"life")};ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            openPair();tap(text("我请客","ごちそうした"));tap(text("放弃草稿，记新的一笔","下書きを破棄して新しく記録"))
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
