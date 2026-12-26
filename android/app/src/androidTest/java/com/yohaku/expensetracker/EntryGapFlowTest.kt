package com.yohaku.expensetracker

import android.graphics.Bitmap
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

/** The record forms and the template editor name what is missing instead of failing after the save. */
@RunWith(AndroidJUnit4::class)
class EntryGapFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    @get:Rule(order=1) val failureArtifacts=RegressionFailureArtifacts(ui)
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    @Before fun open() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-14T03:00:00Z"),ZoneOffset.UTC))
        vm=AppViewModel(repo,testPreferences.preferences,testReferenceRates(testPreferences.preferences,repo.clock));ui.setContent{NativeApp(vm)}
    }
    @After fun close(){vm.viewModelScope.cancel();db.close()}
    private class Fixture(val book:String,val card:String,val bank:String,val purchase:String)
    private fun fixture(theme:String,language:String):Fixture {
        val made=runBlocking {
            val book=repo.createBook("日常 $theme $language",Currency.JPY,theme,language,startDate="2026-10-01");repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
            val card=repo.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
            val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,50000),"2026-10-01")
            repo.saveAccount(book,"現金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,5000),"2026-10-01")
            val food=repo.saveCategory(book,"餐饮",EntryKind.EXPENSE,null)
            val purchase=repo.saveEntry(book,EntryDraft(accountId=bank,categoryId=food,amount="1200",date="2026-10-10",merchant="喫茶"))
            vm.preferences.select(book);Fixture(book,card,bank,purchase)
        }
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.let{it.book.id==made.book&&it.events.size==1}==true}
        return made
    }
    private fun snapshot(book:String)=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
    private fun type(tag:String,value:String){ui.onNodeWithTag(tag).performScrollTo();ui.onNodeWithTag(tag).performTextReplacement(value);ui.settleKeyboard()}
    private fun shot(name:String) {
        if(!visualEnabled())return
        ui.settleKeyboard()
        val auto=InstrumentationRegistry.getInstrumentation().uiAutomation;auto.waitForIdle(300,5000)
        val file=File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null),"entry-gaps/$name.png");file.parentFile!!.mkdirs()
        val screen=auto.takeScreenshot();file.outputStream().use{screen.compress(Bitmap.CompressFormat.PNG,100,it)};screen.recycle()
    }
    private fun change(book:String,edit:(EntryDraft)->EntryDraft){ui.runOnIdle{vm.changeEntry(book,edit(vm.entry.value!!))};ui.waitForIdle()}
    private fun stops(tag:String,text:String) {
        ui.entryAction("entry-save-button").performClick()
        ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        ui.waitForIdle();ui.onNodeWithTag(tag).assertTextEquals(text).assertIsDisplayed()
        assertNull(vm.error.value);assertNotNull(vm.entry.value)
    }
    @Test fun templateEditorListsWhatIsMissingAndGoesToIt() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val f=fixture(theme,language)
            ui.runOnIdle{vm.navigate("templates")}
            ui.onNodeWithTag("template-add").performClick()
            ui.waitUntil(10000){ui.onAllNodesWithTag("form-gaps").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("form-gaps").performScrollTo().assertTextEquals(text("还差：","未入力：")+text("模板名称、分类","テンプレート名、カテゴリ"))
            ui.onNodeWithTag("template-save").performScrollTo().assertIsNotEnabled()
            shot("$theme-$language-template-empty")
            ui.onNodeWithTag("form-gaps").performClick();ui.waitForIdle();ui.onNodeWithTag("template-name").assertIsDisplayed()
            type("field-"+text("模板名称","テンプレート名"),"毎月の本")
            ui.onNodeWithTag("template-category").performScrollTo().performClick()
            ui.waitForIdle();ui.onNode(hasText("餐饮") and hasClickAction()).performScrollTo().performClick()
            fun choose(label:String,option:String){ui.onNodeWithTag("select-trigger-$label").performScrollTo().performClick();ui.onNode(hasText(option) and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role,androidx.compose.ui.semantics.Role.RadioButton)).performScrollTo().performClick()}
            choose(text("账户","口座"),"カード");choose(text("付款方式","支払方法"),text("分期","分割払い"))
            ui.onNodeWithTag("form-gaps").performScrollTo().assertTextEquals(text("还差：分期次数","未入力：分割回数"))
            shot("$theme-$language-template-periods")
            type("field-"+text("分期次数","分割回数"),"3")
            ui.onNodeWithTag("form-gaps").assertDoesNotExist()
            ui.onNodeWithTag("template-save").performScrollTo().assertIsEnabled().performClick()
            ui.waitUntil(10000){snapshot(f.book).templates.singleOrNull()?.cardPaymentPeriods==3}
        }
    }
    @Test fun recordFormsStopBesideTheMissingField() {
        for((theme,language) in testLooks(this)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val f=fixture(theme,language)
            // Instalments without a count, for the record and for a template made from it.
            ui.runOnIdle{vm.startEntry((vm.state.value as AppState.Ready).snapshot!!)}
            ui.waitUntil(10000){vm.entry.value!=null&&!vm.busy.value}
            change(f.book){it.copy(accountId=f.card,categoryId=snapshot(f.book).categories.first{c->c.name=="餐饮"}.id,amount="3000")}
            // Another account brings its remembered payment method, so the method is chosen after it.
            change(f.book){it.copy(cardPaymentChoice="INSTALLMENT",cardPaymentPeriods="")}
            ui.runOnIdle{vm.navigate("entry")}
            stops("entry-issue",text("请填写分期次数","分割回数を入力してください"));shot("$theme-$language-entry-periods")
            fun triggerTop(label:String)=ui.onNodeWithTag("select-trigger-$label").getUnclippedBoundsInRoot().top
            assertEquals(triggerTop(text("付款账户","支払口座")),triggerTop(text("平台当前付款方式","現在の支払方法")))
            ui.onNodeWithTag("entry-save-template").performScrollTo().performClick();ui.waitForIdle()
            ui.onNodeWithTag("template-save").assertDoesNotExist();ui.onNodeWithTag("entry-issue").assertIsDisplayed()
            // A method the card has no terms for leads to the card's settings.
            change(f.book){it.copy(cardPaymentChoice="DEFERRED")}
            stops("entry-issue",text("请先填写一次付的账单日与扣款日","先に一括払いの締日と引落日を入力してください"));ui.onNodeWithTag("entry-issue-rules").assertExists();shot("$theme-$language-entry-card-rule")
            change(f.book){it.copy(accountId=null,cardPaymentChoice=null)}
            stops("entry-issue",text("请选择账户","口座を選択してください"))
            change(f.book){it.copy(accountId=f.bank)}
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value};assertEquals(2,snapshot(f.book).events.size)
            // A fee charged elsewhere needs its account, even while the fee section is folded.
            ui.runOnIdle{vm.startTransfer((vm.state.value as AppState.Ready).snapshot!!,f.bank)}
            ui.waitUntil(10000){ui.onAllNodesWithTag("transfer-form").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            change(f.book){it.copy(toAccountId=null)}
            stops("transfer-issue",text("请选择账户","口座を選んでください"));shot("$theme-$language-transfer-account")
            val cash=snapshot(f.book).accounts.first{it.name=="現金"}.id
            change(f.book){it.copy(toAccountId=cash,amount="1000",toAmount="1000",feeAmount="100",feePosition=TransferFeePosition.SEPARATE,feeAccountId=null)}
            stops("transfer-issue",text("请选择手续费账户","手数料の口座を選択してください"));shot("$theme-$language-transfer-fee")
            ui.runOnIdle{vm.discardEntry(f.book)}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            ui.runOnIdle{val s=(vm.state.value as AppState.Ready).snapshot!!;vm.startRefund(s,s.eventById.getValue(f.purchase))}
            ui.waitUntil(10000){ui.onAllNodesWithTag("refund-amount").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            ui.onNodeWithTag("refund-edit-arrival").performScrollTo().performClick()
            type("field-"+text("实际到账","実際の入金額")+" · JPY","950")
            type("field-"+text("退款金额","返金額")+" · JPY","1000")
            assertEquals("950",vm.entry.value!!.accountAmount)
            shot("$theme-$language-refund-independent")
            change(f.book){it.copy(amount="",accountAmount="")}
            stops("refund-issue",text("请填写退款金额","返金額を入力してください"));shot("$theme-$language-refund")
            ui.runOnIdle{vm.discardEntry(f.book)}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
        }
    }
}
