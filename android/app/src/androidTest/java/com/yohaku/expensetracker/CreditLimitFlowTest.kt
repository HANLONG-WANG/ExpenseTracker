package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.finance.*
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
class CreditLimitFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    private lateinit var restoration:StateRestorationTester
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-15T00:00:00Z"),ZoneId.of("Asia/Tokyo")))
        vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock))
        restoration=StateRestorationTester(ui)
        restoration.setContent{NativeApp(vm)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private fun tapTag(tag:String,ancestor:String?=null) {
        finishFinancialInputBeforeTap(ui,tag)
        val matcher=if(ancestor==null)hasTestTag(tag)else hasTestTag(tag) and hasAnyAncestor(hasTestTag(ancestor))
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNode(matcher)
        if(tag!="finance-back" && !(tag in listOf("header-book","header-settings") && ui.onAllNodesWithTag("finance-navigation").fetchSemanticsNodes().isNotEmpty()))node.scrollIfScrollable();ui.waitForIdle()
        if(ui.onAllNodesWithTag("sheet-header").fetchSemanticsNodes().isNotEmpty()) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val header=ui.onNodeWithTag("sheet-header").getUnclippedBoundsInRoot().bottom.value
            val top=node.getUnclippedBoundsInRoot().top.value
            if(top<header+8)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
        }
        ui.waitForIdle()
        if(ui.onAllNodesWithTag("sheet-scroll").fetchSemanticsNodes().isNotEmpty()) {
            val density=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
            val bottom=node.getUnclippedBoundsInRoot().bottom.value
            val viewport=ui.onNodeWithTag("sheet-scroll").getUnclippedBoundsInRoot().bottom.value
            if(bottom>viewport)ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,(bottom-viewport+8)*density)}
        }
        ui.waitForIdle();node.performClick();ui.waitForIdle()
    }
    private fun textField(label:String,ancestor:String?=null):SemanticsNodeInteraction {
        val matcher=hasTestTag("field-$label")
        return ui.onNode(if(ancestor==null)matcher else matcher and hasAnyAncestor(hasTestTag(ancestor)))
    }
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val file=File(context.getExternalFilesDir(null),"phase-c-limits/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
        if(name.endsWith("-ime")||name.endsWith("-history")) {
            val bitmap=InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(file.parentFile,"$name-screen.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
    }
    @Test fun limitsObservationsAndSharedPoolSaveWithoutCashInEveryThemeAndLanguage() {
        for((theme,language) in testLooks(this@CreditLimitFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val (book,card,other)=runBlocking {
                val b=repo.createBook("利用枠 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val a=repo.saveAccount(b,"カード A",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,4000),"2026-10-01")
                val o=repo.saveAccount(b,"カード B",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                for((id,used) in listOf(a to 4000L,o to 0L))repo.commitCreditLimit(repo.previewCreditLimit(b,CreditLimitInput(id,10000,null,null,CreditLimitSharing.TOTAL_ONLY,null,"2026-10-15","2026-10-15",used,null,null,LimitRecovery.MANUAL,CreditLimitUsageBasis.PRINCIPAL_ONLY,"Asia/Tokyo",CreditLimitUsageStart.TRANSACTION_DATE)))
                vm.preferences.select(b);Triple(b,a,o)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")}
            tapTag("account-$card");tapTag("finance-tab-manage");tapTag("finance-manage-limits")
            ui.waitUntil(10000){vm.creditLimitState.value?.book?.id==book}
            shot("$theme-$language-limits")
            tapTag("limit-configure")
            val total=textField(text("总额度","総枠"));total.performScrollTo()
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true")tapTag("field-"+text("总额度","総枠"))
            total.performTextReplacement("12000")
            textField(text("当前已用","現在の利用中の額")).performScrollTo().performTextReplacement("4000")
            if(InstrumentationRegistry.getArguments().getString("realIme")=="true") {
                ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().any{androidx.core.view.ViewCompat.getRootWindowInsets(it)?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime())==true}}
                shot("$theme-$language-limit-form-ime")
            }
            tapTag("limit-preview");ui.onNodeWithTag("limit-confirm").assertExists();ui.onAllNodesWithText("¥12,000",substring=true).assertCountEquals(1);shot("$theme-$language-limit-review")
            runBlocking{repo.saveAccount(book,"カード A 更新",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,4000),"2026-10-01",card)}
            tapTag("limit-confirm")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("limit-preview").fetchSemanticsNodes().isNotEmpty()}
            assertEquals(1,runBlocking{db.creditLimitDao().graph(book).first()!!.configs.count{it.accountId==card}})
            textField(text("总额度","総枠")).assertTextEquals("12000")
            tapTag("limit-preview");tapTag("limit-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.creditLimitState.value?.configs?.count{it.accountId==card}==2}
            tapTag("limit-observe")
            textField(text("可用额","利用可能額")).performScrollTo().performTextReplacement("7800")
            tapTag("limit-fact-preview");ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("finance-time-observation-preview").fetchSemanticsNodes().isNotEmpty()};ui.onNodeWithTag("finance-time-observation-preview").assertTextContains("2026年10月15日 09:00",substring=true)
            ui.onNodeWithTag("limit-observation-available").assertTextEquals(text("可用额 ¥7,800","利用可能額 ¥7,800"))
            shot("$theme-$language-limit-observation-preview");tapTag("limit-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.creditLimitState.value?.observations?.size==1}
            val observation=vm.creditLimitState.value!!.observations.single()
            assertEquals(repo.clock.instant(),Instant.parse(observation.observedAt))
            assertEquals(ZoneOffset.ofHours(9),OffsetDateTime.parse(observation.observedAt).offset)
            tapTag("limit-advanced");tapTag("limit-group-add")
            textField(text("名称","名前")).performScrollTo().performTextReplacement("共同枠")
            textField(text("共享总额度","共通の総枠")).performScrollTo().performTextReplacement("15000")
            textField(text("当前已用","現在の利用中の額")).performScrollTo().performTextReplacement("4000")
            ui.onNodeWithTag("limit-group-preview").assertIsNotEnabled()
            ui.onNode(hasText("カード B") and hasClickAction()).performScrollTo().performClick()
            tapTag("limit-group-preview");ui.onAllNodesWithText("¥15,000",substring=true).assertCountEquals(1);shot("$theme-$language-shared-review");tapTag("limit-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.creditLimitState.value?.groups?.size==1}
            ui.onNodeWithTag("limit-estimate").performScrollTo();shot("$theme-$language-limits-saved")
            tapTag("limit-history");shot("$theme-$language-limit-history")
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(4000L,saved.balance(saved.accounts.first{it.id==card}));assertEquals(0L,saved.balance(saved.accounts.first{it.id==other}));assertTrue(saved.events.isEmpty())
            assertEquals(7800L,runBlocking{db.creditLimitDao().graph(book).first()!!.observations.single().availableMinor})
            val payment=runBlocking {
                val bank=saved.accounts.first{it.name=="銀行"}.id
                repo.commitFinancialLedger(repo.previewRepayment(book,FinancialRepaymentInput(bank,card,Money(Currency.JPY,1000),"2026-10-15",Money(Currency.JPY,1000),Money(Currency.JPY,1000),Money(Currency.JPY,0),Money(Currency.JPY,0),platformConfirmed=true,clearingDate="2026-10-15")))!!
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.repayments?.any{it.eventId==payment}==true}
            tapTag("limit-recover-$payment")
            textField(text("恢复的本金","回復した元金")).performScrollTo().performTextReplacement("400")
            tapTag("limit-fact-preview");shot("$theme-$language-recovery-review");tapTag("limit-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.creditLimitState.value?.recoveries?.size==1}
            ui.onNodeWithTag("limit-recovery-$payment").performScrollTo().assert(hasAnyDescendant(hasText("¥400",substring=true)))
            shot("$theme-$language-recovery-row")
            tapTag("limit-void-${vm.creditLimitState.value!!.recoveries.single().id}")
            tapTag("limit-void-confirm")
            ui.waitUntil(10000){!vm.busy.value&&vm.creditLimitState.value?.recoveries?.single()?.voidedAt!=null}
            val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,after.events.size);assertEquals(3000L,after.balance(after.accounts.first{it.id==card}));assertEquals(9000L,after.balance(after.accounts.first{it.name=="銀行"}))
            assertNull(vm.error.value)
        }
    }
    @Test fun threeSharingRelationshipsUseConfiguredCapsAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val (book,card)=runBlocking {
                val b=repo.createBook("额度关系 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val a=repo.saveAccount(b,"Card",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                vm.preferences.select(b);b to a
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-$card");tapTag("finance-tab-manage");tapTag("finance-manage-limits")
            ui.waitUntil(10000){ui.onAllNodesWithTag("limit-estimate").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("limit-estimate").assert(hasAnyDescendant(hasText(if(language=="ja")"利用枠が未設定"else"还没设置额度")))
            for((index,sharing) in CreditLimitSharing.entries.withIndex()) {
                runBlocking{repo.commitCreditLimit(repo.previewCreditLimit(book,CreditLimitInput(card,100000,
                    80000L.takeIf{sharing==CreditLimitSharing.SEPARATE_CAPS},60000L.takeIf{sharing==CreditLimitSharing.SEPARATE_CAPS},sharing,
                    70000L.takeIf{sharing==CreditLimitSharing.SHARED_SUBPOOL},"2026-10-15","2026-10-15",10000,
                    2000L.takeIf{sharing!=CreditLimitSharing.TOTAL_ONLY},3000L.takeIf{sharing!=CreditLimitSharing.TOTAL_ONLY},
                    LimitRecovery.MANUAL,CreditLimitUsageBasis.PRINCIPAL_ONLY,"Asia/Tokyo",CreditLimitUsageStart.TRANSACTION_DATE)))}
                ui.waitUntil(10000){vm.creditLimitState.value?.configs?.count{it.accountId==card}==index+1}
                val subLimits=when(sharing) {
                    CreditLimitSharing.TOTAL_ONLY->emptyMap()
                    CreditLimitSharing.SEPARATE_CAPS->mapOf("INSTALLMENT" to "≈ ¥78,000","REVOLVING" to "≈ ¥57,000")
                    CreditLimitSharing.SHARED_SUBPOOL->mapOf("SHARED" to "≈ ¥65,000")
                }
                for(tag in listOf("INSTALLMENT","REVOLVING","SHARED")) {
                    val expected=subLimits[tag]
                    ui.waitUntil(10000){ui.onAllNodesWithTag("limit-sub-$tag").fetchSemanticsNodes().isNotEmpty()==(expected!=null)}
                    if(expected!=null)ui.onNodeWithTag("limit-sub-$tag").assert(hasAnyDescendant(hasText(expected)))
                }
                ui.onAllNodes(hasText("¥100,000",substring=true) and hasAnyAncestor(hasTestTag("limit-estimate"))).assertCountEquals(1)
                val suffix=sharing.name.lowercase().replace('_','-')
                ui.onNodeWithTag("limit-estimate").performScrollTo();shot("$theme-$language-limit-$suffix")
            }
            val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertTrue(snapshot.events.isEmpty());assertEquals(0L,snapshot.balance(snapshot.accounts.first{it.id==card}))
        }
    }

    @Test fun datedObservationAdoptionAndLateEntryAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val (book,card,category)=runBlocking{
                val b=repo.createBook("カード $theme $language",Currency.JPY,theme,language,startDate="2026-10-01")
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val a=repo.saveAccount(b,"カード A",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                repo.commitCreditLimit(repo.previewCreditLimit(b,CreditLimitInput(a,10000,null,null,CreditLimitSharing.TOTAL_ONLY,null,
                    "2026-10-15","2026-10-15",null,null,null,LimitRecovery.MANUAL,CreditLimitUsageBasis.PRINCIPAL_ONLY,"Asia/Tokyo",CreditLimitUsageStart.TRANSACTION_DATE)))
                repo.commitCreditLimit(repo.previewCreditLimitObservation(b,a,null,"TOTAL",7800,"2026-10-15T09:00:00+09:00"))
                val cat=repo.saveCategory(b,"生活",EntryKind.EXPENSE,null)
                vm.preferences.select(b);Triple(b,a,cat)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("accounts")};tapTag("account-$card");tapTag("finance-tab-manage");tapTag("finance-manage-limits")
            ui.onNodeWithTag("limit-cap-only").performScrollTo().assertTextContains("¥10,000")
            shot("$theme-$language-stage9-total-only")
            val obs=vm.creditLimitState.value!!.observations.single()
            tapTag("limit-adopt-${obs.id}")
            val label=if(language=="ja")"確認根拠" else "核实依据"
            textField(label).performScrollTo().performTextReplacement("10/15 · JPY 2,200")
            textField(if(language=="ja")"現在の利用中の額" else "当前已用").performScrollTo().performTextReplacement("2200")
            tapTag("limit-preview");ui.onNodeWithTag("limit-confirm").assertExists()
            shot("$theme-$language-stage9-adoption-preview");tapTag("limit-confirm")
            ui.waitUntil(10000){!vm.busy.value && vm.creditLimitState.value?.configs?.size==2}
            runBlocking{repo.saveEntry(book,EntryDraft(accountId=card,categoryId=category,amount="200",date="2026-10-14"))}
            ui.waitUntil(10000){ui.onAllNodesWithTag("limit-check-late").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("limit-check-late").performScrollTo()
            shot("$theme-$language-stage9-backdated")
            tapTag("limit-late-included")
            tapTag("limit-late-change");tapTag("limit-late-decision-0")
            ui.onNodeWithTag("limit-late-change").assertExists()
            ui.onNodeWithTag("limit-late-decision-0").assertDoesNotExist()
            shot("$theme-$language-stage9-backdated-evidence")
            tapTag("limit-late-change");tapTag("limit-late-decision-1")
            restoration.emulateSavedInstanceStateRestore()
            ui.waitUntil(10000){ui.onAllNodesWithTag("limit-late-change").fetchSemanticsNodes().isNotEmpty()}
            tapTag("limit-late-change")
            ui.onNodeWithTag("limit-late-decision-1").assertIsSelected()
            tapTag("limit-late-later")
            val config=vm.creditLimitState.value!!.configs.maxBy{it.version}
            assertEquals(2200L,config.usedTotalMinor)
            assertEquals(obs.id,repo.json.decodeFromString<LimitAnchor>(config.basisJson).check?.observationId)
        }
    }

}
