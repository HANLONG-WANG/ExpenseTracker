package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.command.*
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.yohaku.expensetracker.data.db.YohakuDatabase
import com.yohaku.expensetracker.data.db.BookEntity
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import com.yohaku.expensetracker.ui.features.command.CommandEffectsSheet
import com.yohaku.expensetracker.ui.theme.YohakuTheme
import kotlinx.serialization.json.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class CommandMoneyFactsUiTest {
    @get:Rule val ui=createComposeRule()

    @get:Rule(order=-2) val preferences=TestAppPreferencesRule()

    @Test fun retainedStatementFactsExecuteAndUndoAcrossLooks() {
        val inst=InstrumentationRegistry.getInstrumentation()
        val context=inst.targetContext
        val db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        val repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-11-20T03:00:00Z"),ZoneId.of("Asia/Tokyo")))
        val vm=AppViewModel(repo,preferences.preferences,testReferenceRates(preferences.preferences,repo.clock))
        val commands=vm.commands
        fun tap(tag:String){
            ui.waitUntil(20000){!vm.busy.value&&ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
            ui.press(tag)
        }
        fun capture(name:String,tag:String){
            ui.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            if(!visualEnabled())return
            ui.waitForIdle();inst.uiAutomation.waitForIdle(350,5000)
            val folder=File(context.getExternalFilesDir(null),"command-money-facts").also{it.mkdirs()}
            val bitmap=inst.uiAutomation.takeScreenshot()
            File(folder,"$name.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
            bitmap.recycle()
        }
        try {
            ui.setContent{NativeApp(vm)}
            for((theme,language) in testLooks(this)){
                val book=runBlocking{
                    repo.createBook("照合",Currency.JPY,theme,language,startDate="2026-11-01").also{
                        repo.updateBook(repo.dao.book(it)!!.copy(initialized=true));vm.preferences.select(it)
                    }
                }
                val batch=repo.id()
                val source=runBlocking{
                    val card=repo.saveAccount(book,"生活カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
                    val bank=repo.saveAccount(book,"青空銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,30000),"2026-11-01")
                    val rule=FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-11-01","Asia/Tokyo",BillingRule(30,true,1,5,bank))
                    repo.commitFinancialRule(repo.previewFinancialRule(book,card,rule))
                    val rows=listOf("980" to "書店","620" to "喫茶").mapIndexed{i,(amount,name)->
                        StatementRow(repo.id(),"2026-11-10","out",FileMoney("JPY",amount),name,source_ref="p1 L${i+1}",payment=StatementPayment("single"))
                    }
                    StatementFile("yohaku.statement",1,batch,book,card,"JPY","2026-11-01","2026-11-20","posted_date",true,"利用明細",emptyList(),rows)
                }
                val raw=FileProtocols.json.encodeToString(source)
                val plan=runBlocking{
                    repo.saveStatement(book,repo.previewStatement(book,raw))
                    val category=repo.saveCategory(book,"日常",EntryKind.EXPENSE,null)
                    val steps=source.rows.mapIndexed{i,row->CommandStep("purchase$i","statement.supplement",1,buildJsonObject{
                        put("batch",batch);put("row",row.row_id);put("occurredDate",row.date);put("postedDate",row.date)
                        put("set",buildJsonObject{put("category",category);put("cardPaymentChoice","SINGLE")})
                    })}+CommandStep("annotate","entry.update",1,commandJson.parseToJsonElement(
                        """{"targets":{"ids":[{"ref":"purchase1","output":"entry"}]},"set":{"note":"receipt"}}""").jsonObject)
                    val input=CommandPlan("yohaku.command-plan",1,repo.id(),book,commands.registry.catalogDigest,"a".repeat(64),steps=steps)
                    commands.receive(commandClaim(input),"https://example.test",input.context_digest)
                }
                val original=runBlocking{commands.preview(plan.planId)}
                val group=original.batches.single()
                assertEquals(2,group.facts.size)
                assertEquals(1,original.requirements.count{it.kind==ConfirmationKind.USER_FACT})
                ui.runOnIdle{vm.openCommandPlan(plan.planId)}
                val toggle="command-batch-check-$batch"
                tap(toggle);ui.onNodeWithTag(toggle).assertIsOn()
                capture("$theme-$language-4c-batch-switch",toggle)
                tap("command-exclude-"+group.facts.single{it.row==source.rows[1].row_id}.id)
                ui.waitUntil(20000){!vm.busy.value&&runBlocking{commands.confirmation(commands.plan(plan.planId))?.excludedSteps?.size==2}}
                ui.onNodeWithTag(toggle).assertIsOff()
                ui.onNodeWithTag("command-confirm").assert(hasText(if(language=="ja")"あと 1 件の確認が必要"else"还需确认 1 项"))
                val retained=runBlocking{commands.confirmation(commands.plan(plan.planId))!!}
                val impact=retained.batches.single().impact
                assertEquals(listOf("purchase0"),retained.steps.map{it.stepId})
                assertEquals(980L,impact.current.after.minor)
                assertEquals(0L,impact.following.after.minor)
                assertEquals(29020L,impact.banks.single().change.after.minor)
                assertTrue(runCatching{runBlocking{commands.confirm(plan.planId,commandChecks(original))}}.isFailure)
                capture("$theme-$language-4c-retained-impact","command-batch-impact-$batch")
                tap(toggle);tap("command-confirm")
                ui.waitUntil(20000){!vm.busy.value&&runBlocking{commands.plan(plan.planId).status=="EXECUTED"}}
                capture("$theme-$language-4c-undo","command-undo-"+plan.planId)
                runBlocking {
                    commands.confirm(plan.planId,commandChecks(retained))
                    assertEquals(980L,repo.snapshot(repo.dao.book(book)!!).first().visibleEvents.single().amountMinor)
                    val inverse=commands.prepareUndo(plan.planId)
                    commands.confirm(inverse.planId,commandChecks(commands.preview(inverse.planId)))
                    assertTrue(repo.snapshot(repo.dao.book(book)!!).first().visibleEvents.isEmpty())
                    assertEquals(raw,db.fileWorkflowDao().statement(book,batch)!!.originalJson)
                }
            }
        }finally{vm.viewModelScope.cancel();db.close()}
    }

    @Test fun mixedCurrencyReviewAcrossLooks() {
        fun j(text:String)=commandJson.parseToJsonElement(text)
        val repayment=ObjectEffect("repayment","payment",
            j("""{"currency":"JPY","sourceCurrency":"USD","principalMinor":20000,"feeMinor":1000,"feeBaseMinor":10000,"sourceFeeMinor":100,"sourceFeeBaseMinor":700}"""),
            j("""{"currency":"JPY","sourceCurrency":"USD","principalMinor":21000,"feeMinor":2000,"feeBaseMinor":12000,"sourceFeeMinor":200,"sourceFeeBaseMinor":1500}"""))
        val contract=ObjectEffect("contract","contract",
            j("""{"currency":"JPY","fundingAccountId":"funds","fundingCurrency":"USD","separateFeeCurrency":"USD","receivedMinor":19000,"withheldFeeMinor":1000,"withheldFeeBaseMinor":5000,"separateFeeMinor":200,"separateFeeBaseMinor":1400}"""),
            j("""{"currency":"JPY","fundingAccountId":"funds","fundingCurrency":"USD","separateFeeCurrency":"USD","receivedMinor":20000,"withheldFeeMinor":2000,"withheldFeeBaseMinor":6000,"separateFeeMinor":300,"separateFeeBaseMinor":2100}"""))
        val details=ObjectEffect("entryDetails","payment",
            buildJsonObject{put("repayment",repayment.before)},buildJsonObject{put("repayment",repayment.after)})
        val userText=ObjectEffect("entry","entry",j("""{"name":"NORMAL","note":"@小王 代付午餐","zoneId":"Asia/Tokyo"}"""),
            j("""{"name":"ME","note":"INCOME","zoneId":"Asia/Shanghai"}"""))
        val cases=listOf(
            Triple("billing-month",ObjectEffect("entry","purchase",j("""{"cardBillingMonth":"2026-10"}"""),j("""{"cardBillingMonth":"2026-11"}""")),listOf("2026-10 → 2026-11")),
            Triple("user-text",userText,listOf("NORMAL → ME","@小王 代付午餐 → INCOME","Asia/Tokyo → Asia/Shanghai")),
            Triple("repayment",repayment,listOf("CN¥100.00 → CN¥120.00","US$1.00 → US$2.00","CN¥7.00 → CN¥15.00")),
            Triple("borrowing",contract,listOf("US$190.00 → US$200.00","CN¥50.00 → CN¥60.00","US$2.00 → US$3.00","CN¥14.00 → CN¥21.00")),
            Triple("nested-repayment",details,listOf("¥20,000 → ¥21,000","CN¥100.00 → CN¥120.00","US$1.00 → US$2.00"))
        )
        val theme=mutableStateOf("magazine");val language=mutableStateOf("zh");val case=mutableIntStateOf(0)
        ui.setContent {
            YohakuTheme(theme.value,language.value) {
                key(theme.value,language.value,case.intValue) {
                    val effect=cases[case.intValue].second
                    val snapshot=BookSnapshot(BookEntity("book","跨币种","CNY","2026-11-01",theme.value,language.value),emptyList(),emptyList(),emptyList(),emptyList(),null)
                    val model=ConfirmationModel(ExecutionContext("2026-11-02","Asia/Tokyo","2027-11-03"),emptyList(),listOf(effect))
                    CommandEffectsSheet(listOf(effect),snapshot,model) {}
                }
            }
        }
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        for((t,l) in testLooks(this))for((index,fixture) in cases.withIndex()) {
            ui.runOnIdle{theme.value=t;language.value=l;case.intValue=index}
            for((field,text) in fixture.third.withIndex()) {
                // Time zones and versions are kept apart from what the user decides by.
                if(ui.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty())ui.press("command-facts-technical-${fixture.second.key}")
                ui.onNodeWithText(text).performScrollTo().assertIsDisplayed()
                if(visualEnabled()&&(field==0||field==fixture.third.lastIndex)) {
                    ui.waitForIdle()
                    val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix").orEmpty()
                    val folder=File(instrumentation.targetContext.getExternalFilesDir(null),"command-money-facts").also{it.mkdirs()}
                    val bitmap=instrumentation.uiAutomation.takeScreenshot()
                    File(folder,"$t-$l-${fixture.first}-$field$suffix.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
                    bitmap.recycle()
                }
            }
        }
    }
}
