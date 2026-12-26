package com.yohaku.expensetracker


import com.yohaku.expensetracker.ui.haptics.Haptic
import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.cloud.*
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.ui.features.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class StatementFileWorkflowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private val recorder=RecordingHapticOutput()
    private lateinit var vm:AppViewModel
    private val folders=mutableListOf<String>()
    @get:Rule val testName=org.junit.rules.TestName()
    private var cloud:CloudRepository?=null
    private val uploaded=mutableListOf<File>()
    private val mounted=androidx.compose.runtime.mutableStateOf(true)
    @Before fun open() {
        val service=instrumentation.uiAutomation.serviceInfo;service.flags=service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;instrumentation.uiAutomation.serviceInfo=service
        val context=instrumentation.targetContext
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        repo=LedgerRepository(db,Clock.fixed(Instant.parse("2026-10-16T00:00:00Z"),ZoneOffset.UTC))
        if(testName.methodName=="statementUploadsStayAtSourceAndIncludeLoans")
            cloud=CloudRepository(context,repo,CommandFlowTest.Credentials(),scheduleTransfer={},scheduleAcknowledgements={})
        vm=AppViewModel(repo,testPreferences.preferences, testReferenceRates(testPreferences.preferences,repo.clock),cloud=cloud);runBlocking{vm.preferences.setHapticsEnabled(true)};ui.setContent{if(mounted.value)NativeApp(vm,haptics=recorder)}
    }
    /** The page observes the database until it leaves the screen, so it goes first. */
    @After fun close(){
        ui.runOnIdle{mounted.value=false};ui.waitForIdle()
        runBlocking{vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()}
        db.close();uploaded.forEach{it.deleteRecursively()};folders.forEach{shell("rm -r /sdcard/Download/$it")}
    }
    private fun shell(command:String):ByteArray=ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use{it.readBytes()}
    private fun nodes(node:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> = if(node==null)emptyList()else listOf(node)+(0 until node.childCount).flatMap{nodes(node.getChild(it))}
    private fun systemNodes()=nodes(instrumentation.uiAutomation.rootInActiveWindow)
    private fun systemClick(label:String) {
        try { ui.waitUntil(15000){systemNodes().any{it.text?.toString()?.equals(label,true)==true||it.contentDescription?.toString()?.equals(label,true)==true}} }
        catch(e:ComposeTimeoutException){
            println("System picker missing $label: "+systemNodes().joinToString(" | "){it.text.toString()+" / "+it.contentDescription.toString()})
            shot("picker-failure");throw e
        }
        instrumentation.uiAutomation.waitForIdle(300,5000)
        val node=systemNodes().first{it.text?.toString()?.equals(label,true)==true||it.contentDescription?.toString()?.equals(label,true)==true}
        val bounds=android.graphics.Rect();node.getBoundsInScreen(bounds)
        shell("input tap ${bounds.centerX()} ${bounds.centerY()}")
    }
    private fun openFolder(folder:String) {
        ui.waitUntil(15000){systemNodes().any{it.packageName?.toString()?.contains("documentsui")==true}}
        instrumentation.uiAutomation.waitForIdle(500,5000)
        if(systemNodes().any{it.text?.toString()==folder&&it.viewIdResourceName?.endsWith("/breadcrumb_text")==true})return
        if(systemNodes().none{it.text?.toString()==folder}&&systemNodes().any{it.text?.toString()=="Download"}) {
            systemClick("Download")
        }else if(systemNodes().none{it.text?.toString()==folder}) {
            val navigation=systemNodes().firstOrNull{it.contentDescription?.toString()?.contains("roots",true)==true||it.contentDescription?.toString()?.contains("navigation",true)==true}
            navigation?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            systemClick("Downloads")
        }
        systemClick(folder)
    }
    private fun pageClick(tag:String) {
        ui.revealOnPage(tag)
        click(tag)
    }
    private fun click(tag:String) {
        finishFinancialInputBeforeTap(ui,tag)
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
        val node=ui.onNodeWithTag(tag);node.scrollIfScrollable();ui.waitForIdle()
        val scrolls=ui.onAllNodes(hasTestTag("sheet-scroll") and hasAnyDescendant(hasTestTag(tag)))
        if(scrolls.fetchSemanticsNodes().isNotEmpty()) {
            val scroll=scrolls.onLast()
            val header=ui.onAllNodes(hasTestTag("sheet-header") and hasAnyAncestor(hasAnyDescendant(hasTestTag(tag)))).onLast()
            val top=node.getUnclippedBoundsInRoot().top.value
            val boundary=header.getUnclippedBoundsInRoot().bottom.value
            if(top<boundary+8)scroll.performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(boundary+8-top)*instrumentation.targetContext.resources.displayMetrics.density)}
            ui.waitForIdle()
            val bottom=node.getUnclippedBoundsInRoot().bottom.value
            val viewport=scroll.getUnclippedBoundsInRoot().bottom.value
            if(bottom>viewport)scroll.performSemanticsAction(SemanticsActions.ScrollBy){it(0f,(bottom-viewport+8)*instrumentation.targetContext.resources.displayMetrics.density)}
        }
        ui.waitForIdle();node.performClick()
    }
    private fun shot(name:String) {
        if (!visualEnabled()) return
        ui.waitForIdle();instrumentation.uiAutomation.waitForIdle(400,5000)
        val bitmap=instrumentation.uiAutomation.takeScreenshot()
        val file=File(instrumentation.targetContext.getExternalFilesDir(null),"phase-d-statements-${if(instrumentation.targetContext.resources.configuration.screenWidthDp<=360)"narrow"else"standard"}/$name.png").apply{parentFile!!.mkdirs()}
        file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }

    @Test fun statementUploadsStayAtSourceAndIncludeLoans(){
        for((theme,language) in testLooks(this)){
            val book=runBlocking{repo.createBook("明細",Currency.JPY,theme,language,"2026-09-01")}
            val bank=runBlocking{repo.saveAccount(book,"青空銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,5000),"2026-09-01")}
            val loan=runBlocking{repo.saveAccount(book,"教育ローン",AccountType.LOAN,Currency.JPY,Money(Currency.JPY,1000),"2026-09-01")}
            val period=StatementPeriodTarget(book,bank,"2026-09-01","2026-09-30")
            runBlocking{repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)}
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            val resolver=instrumentation.targetContext.contentResolver
            val name="yohaku-$theme-$language.png"
            val folder="stage5-"+repo.id()
            folders+=folder
            val uri=requireNotNull(resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,android.content.ContentValues().apply{
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"image/png")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Download/$folder")
            }))
            fun submit(inline:Boolean){
                click("statement-target-files")
                ui.waitUntil(15000){systemNodes().any{it.packageName?.toString()?.contains("documentsui")==true}}
                instrumentation.uiAutomation.waitForIdle(350,5000)
                if(systemNodes().none{it.text?.toString()==name})openFolder(folder)
                systemClick(name)
                click("statement-target-submit")
                if(!inline)ui.waitUntil(10000){ui.onAllNodesWithTag("statement-submitted").fetchSemanticsNodes().isNotEmpty()}
            }
            try {
                requireNotNull(resolver.openOutputStream(uri)).use{Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it)}
                ui.runOnIdle{vm.openStatementPeriod(period)}
                click("statement-due-import-$bank-2026-09-30")
                ui.onNodeWithTag("statement-upload-account").assertDoesNotExist()
                shot("$theme-$language-stage5-period-upload")
                submit(inline=true)
                val local=runBlocking{requireNotNull(cloud).tasks(book).first{it.isNotEmpty()}.single().task.localId}
                ui.waitUntil(10000){ui.onAllNodesWithTag("statement-view-$local").fetchSemanticsNodes().isNotEmpty()}
                assertEquals("statements",vm.route.value);assertEquals(period,vm.statementPeriod.value)
                shot("$theme-$language-stage5-submitted")
                click("statement-view-$local")
                assertEquals("cloud",vm.route.value)
                click("statement-cloud-start");click("select-trigger-"+if(language=="ja")"口座" else "账户")
                val option=ui.onNode(hasText("教育ローン · JPY") and isSelectable())
                option.performScrollTo()
                shot("$theme-$language-stage5-loan-picker")
                option.performClick();submit(inline=false)
                val views=runBlocking{requireNotNull(cloud).tasks(book).first()}
                assertNull(views.single{it.task.accountId==loan}.task.statementTarget())
                val targeted=views.single{it.task.accountId==bank}.task
                assertEquals(period.from,targeted.statementTarget()!!.from)
                views.forEach{uploaded+=File(instrumentation.targetContext.filesDir,"cloud/"+it.task.localId)}
                // Local cached states reproduce a restored device before any connection is available.
                runBlocking{
                    fun cached(id:String,status:String)=cloudJson.encodeToString(CloudTask(id,"statement",status,1,emptyList(),emptyList(),emptyList()))
                    val dao=db.cloudDao()
                    dao.updateTask(targeted.copy(stage="SUBMITTED",remoteJson=cached("queued","queued")))
                    val extra=targeted.copy(localId=repo.id(),title="9月補足",stage="SUBMITTED",remoteJson=cached("needs","needs_info"))
                    dao.insertTask(extra)
                    val cross=StatementRequestTarget(book,bank,"",from="2026-09-25",to="2026-10-04")
                    val body=kotlinx.serialization.json.buildJsonObject{put("context",kotlinx.serialization.json.buildJsonObject{put("statement_target",cloudJson.encodeToJsonElement(StatementRequestTarget.serializer(),cross))})}
                    dao.insertTask(extra.copy(localId=repo.id(),title="9–10月明細",requestJson=body.toString()))
                }
                ui.runOnIdle{vm.openStatementPeriod(period)}
                ui.onNodeWithTag("statement-account-tasks").performScrollTo().assert(hasAnyDescendant(hasText("2026-09-25 — 2026-10-04",substring=true)))
                shot("$theme-$language-stage5-account-range")
                ui.onNodeWithText("9月補足",substring=true).performScrollTo()
                shot("$theme-$language-stage5-working-info")
                click("select-trigger-"+if(language=="ja")"照合口座" else "核对账户")
                ui.onNode(hasText("教育ローン",substring=true) and isSelectable()).performScrollTo().performClick()
                ui.onNodeWithTag("statement-account-tasks").performScrollTo()
                    .assert(hasAnyDescendant(hasText("教育ローン",substring=true)))
                shot("$theme-$language-stage5-account-only")
            }finally{resolver.delete(uri,null,null)}
        }
    }

    @Test fun balanceTraceOpeningPreviewAndAccountRiskAcrossLooks() {
        val day="2026-10-10"
        for((theme,language) in testLooks(this)){
            val book=runBlocking{repo.createBook("残高照合",Currency.JPY,theme,language,"2026-10-01")}
            val category=runBlocking{repo.saveCategory(book,"食費",EntryKind.EXPENSE,null)}
            fun sample(name:String,ordered:Boolean,early:Boolean):Pair<String,String> = runBlocking {
                val bank=repo.saveAccount(book,name,AccountType.BANK,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")
                fun row(amount:Int,hour:String,title:String,after:Int?)=StatementRow(repo.id(),day,"out",FileMoney("JPY",amount.toString()),title,
                    occurred_at=if(ordered)"${day}T${hour}:00:00+09:00"else null,balance_after=after?.let{FileMoney("JPY",it.toString())})
                val start=if(early)950 else 1000
                val rows=listOf(row(100,"09","朝食",null),row(200,"12","昼食",start-300))
                val f=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY",day,day,"occurred_date",true,name,emptyList(),rows.reversed(),
                    opening_balance=StatementBalance(day,FileMoney("JPY",start.toString())),closing_balance=StatementBalance(day,FileMoney("JPY",(start-300).toString())))
                val actual=rows.mapIndexed{i,row->repo.saveEntry(book,EntryDraft(accountId=bank,categoryId=category,amount=if(i==1&&!early)"180"else row.settlement.amount,
                    date=day,merchant=row.summary))}
                repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(f)))
                if(!early)repo.acceptStatementDifference(repo.previewStatementDifference(book,f.file_id,rows.last().row_id,actual.last()+":settlement","通帳照合"))
                if(early)repo.saveEntry(book,EntryDraft(accountId=bank,categoryId=category,amount="900",date="2026-10-20",merchant="家賃"))
                bank to f.file_id
            }
            val (_,rowBatch)=sample("中央銀行",true,false)
            val (_,intervalBatch)=sample("郵便口座",false,false)
            val (bank,openingBatch)=sample("生活口座",true,true)
            runBlocking{repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            fun show(batch:String){ui.runOnIdle{vm.selectedStatementBatch.value=batch;vm.navigate("statements")}}
            fun capture(tag:String,name:String){
                ui.revealOnPage(tag).performScrollTo()
                shot("$theme-$language-4b-$name")
            }
            show(rowBatch);capture("balance-first-row","first-row")
            show(intervalBatch);capture("balance-interval","interval")
            ui.onNodeWithTag("balance-first-row").assertDoesNotExist()
            ui.onNodeWithTag("balance-opening-preview").assertDoesNotExist()
            ui.runOnIdle{vm.navigate("accounts")}
            click("account-$bank")
            capture("balance-gap-$bank","account-gap")
            ui.runOnIdle{vm.navigate("forecast")}
            ui.waitUntil(10000){ui.onAllNodesWithTag("cash-risk-open-$bank").fetchSemanticsNodes().isNotEmpty()}
            ui.onNode(hasTestTag("risk-balance-gap") and hasAnyAncestor(hasTestTag("cash-risk-$bank"))).performScrollTo()
            shot("$theme-$language-4b-risk-gap")
            click("cash-risk-open-$bank")
            ui.waitUntil(10000){ui.onAllNodesWithTag("balance-gap-$bank").fetchSemanticsNodes().isNotEmpty()}
            click("sheet-close")
            show(openingBatch);pageClick("balance-evidence-exhausted");pageClick("balance-opening-preview")
            ui.waitUntil(10000){ui.onAllNodesWithText("¥200 → ¥250").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithText("¥200 → ¥250").performScrollTo()
            shot("$theme-$language-4b-opening-preview")
            assertEquals(1000L,runBlocking{repo.dao.account(book,bank)!!.openingMinor})
            click("balance-edit-opening")
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.find{it.id==bank}?.openingMinor==950L}
            ui.revealOnPage("balance-comparison")
            ui.onNodeWithTag("balance-opening-preview").assertDoesNotExist()
            assertEquals(3,runBlocking{repo.snapshot(repo.dao.book(book)!!).first().postings.count{it.accountId==bank}})
        }
    }

    @Test fun periodCompositionStatusRevisionBankAndCommandAcrossLooks(){
        for((theme,language) in testLooks(this)){
            val (file,bill,v)=runBlocking{
                val book=repo.createBook("月次請求",Currency.JPY,theme,language,"2026-10-01")
                val bank=repo.saveAccount(book,"青空銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,33000),"2026-10-01")
                val card=repo.saveAccount(book,"秋カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                repo.commitFinancialRule(repo.previewFinancialRule(book,card,FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",BillingRule(31,true,1,5,bank))))
                val cat=repo.saveCategory(book,"日用品",EntryKind.EXPENSE,null)
                repo.saveEntry(book,EntryDraft(accountId=card,categoryId=cat,date="2026-10-12",amount="12000",merchant="百貨店",cardPaymentChoice="SINGLE"))
                val f=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY","2026-10-01","2026-10-15","posted_date",false,"10月請求書",
                    listOf("p.2"),listOf(StatementRow(repo.id(),"2026-10-12","out",FileMoney("JPY","12000"),"百貨店",payment=StatementPayment("single"))),
                    StatementInfo(total=FileMoney("JPY","10000"),payment_date="2026-11-05",original_period="2026-10",scope="whole_period",status="confirmed",
                        components_complete=false,amount_basis="gross",amount_as_of="2026-10-15T12:00:00+09:00"))
                repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(f)))
                val v=FinancialRequestInput(requestId(book,card,"2026-10","JPY"),card,"2026-10","JPY",0,"2026-11-05",bank,"platform",
                    10000,"confirmed","gross",f.statement_info!!.amount_as_of,"period",emptyList(),sourceBatchId=f.file_id)
                repo.commitRequest(repo.previewRequest(book,v))
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
                Triple(f,repo.financialReviewState(book).finance.bills.single().id,v)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==file.book_id}
            ui.runOnIdle{vm.selectedStatementBatch.value=file.file_id;vm.navigate("statements")}
            pageClick("statement-open-request")
            fun capture(tag:String,name:String){
                ui.waitUntil(10000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}
                ui.onNodeWithTag(tag).performScrollTo().assertIsDisplayed();shot("$theme-$language-5-$name")
            }
            val shortfall = if(language=="ja") "返済先が少ない ¥2,000" else "平台少 ¥2,000"
            fun checkStatus(tag:String) {
                val panel=ui.onNodeWithTag(tag)
                panel.assert(hasAnyDescendant(hasText(shortfall)))
                panel.assert(hasAnyDescendant(hasText(if(language=="ja")"未照合" else "没核",substring=true) or hasText(if(language=="ja")"明細は照合中" else "明细未核完")))
            }
            capture("request-status","status")
            checkStatus("request-status")
            ui.onNodeWithTag("request-supplement").assertExists()
            click("request-composition");click("request-bill-"+bill)
            capture("request-bill-details","composition")
            click("request-bill-"+bill)
            capture("request-bank","bank")
            click("request-edit")
            ui.onNode(hasTestTag("date-field-0") and hasAnyAncestor(hasTestTag("request-date"))).performScrollTo().performClick()
            ui.onNodeWithContentDescription("2026-11-06").performScrollTo().performClick()
            ui.onNodeWithTag("request-date").assert(hasAnyDescendant(hasText("2026-11-06")))
            capture("request-date","revision")
            ui.onNode(hasTestTag("date-field-0") and hasAnyAncestor(hasTestTag("request-as-of"))).performScrollTo().performClick()
            ui.onNodeWithContentDescription("2026-10-14").performScrollTo().performClick()
            ui.onNodeWithTag("request-preview").assertIsNotEnabled()
            click("request-time-restore")
            ui.onNodeWithTag("request-preview").assertIsEnabled()
            // The form names what the preview still needs, and submits only what it shows.
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            fun amount(value:String)=ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("request-amount"))).performScrollTo().performTextReplacement(value)
            fun waits(label:String){ui.onNodeWithTag("form-gaps").assertTextEquals(text("还差：","未入力：")+label);ui.onNodeWithTag("request-preview").assertIsNotEnabled()}
            click("request-amount-manual");amount("12.5")
            waits(text("有效的平台金额","返済先の正しい金額"))
            amount("10000");androidx.test.espresso.Espresso.closeSoftKeyboard()
            click("request-amount-status-1");click("request-contents")
            val coverage=text("包含哪些账单","含まれる請求")
            click("select-trigger-$coverage");click("select-option-$coverage-2")
            waits(coverage);shot("$theme-$language-5-request-gap")
            click("select-trigger-$coverage");click("select-option-$coverage-1")
            ui.onNodeWithTag("form-gaps").assertDoesNotExist()
            amount("");androidx.test.espresso.Espresso.closeSoftKeyboard()
            ui.onNodeWithTag("request-amount-status").assertDoesNotExist();ui.onNodeWithTag("request-basis").assertDoesNotExist()
            click("request-preview")
            ui.waitUntil(10000){ui.onAllNodesWithTag("request-confirm").fetchSemanticsNodes().isNotEmpty()}
            ui.onAllNodesWithText(text("暂定","暫定"),substring=true).assertCountEquals(0)
            shot("$theme-$language-5-request-blank");click("sheet-close")
            click("sheet-close");click("request-abandon")
            ui.onNodeWithTag("request-funding").assert(hasAnyDescendant(hasText("11/5", substring=true)))
            click("sheet-close")
            val plan=runBlocking{
                val revise=v.copy(expectedVersion=1,dateSource="manual",paymentDate="2026-11-06")
                val digest=repo.commandExports(file.book_id,RecordScope()).context.contextDigest
                val cmd=CommandPlan("yohaku.command-plan",1,repo.id(),file.book_id,vm.commands.registry.catalogDigest,digest,
                    steps=listOf(CommandStep("revise","financialRequest.confirm",1,encoded(revise).jsonObject)))
                vm.commands.receive(commandClaim(cmd,resultId=cmd.plan_id,localId=cmd.plan_id),"https://example.test",cmd.context_digest)
            }
            assertEquals(plan.error, "PENDING", plan.status)
            ui.runOnIdle{vm.openCommandPlan(plan.planId)}
            ui.waitUntil(15000) {
                ui.onAllNodes(hasTestTag("command-steps") or hasTestTag("command-preview-error")).fetchSemanticsNodes().isNotEmpty()
            }
            val trial=runBlocking { vm.commands.plan(plan.planId) }
            assertEquals(trial.error, "PENDING", trial.status)
            val effect=vm.commands.confirmation(trial)!!.steps.single().objects.single { it.type=="requestPeriod" }
            assertEquals("2026-11-06", effect.after.jsonObject.getValue("paymentDate").jsonPrimitive.content)
            ui.press("command-step-revise-toggle")
            capture("command-request-period","command")
            checkStatus("command-request-period")
        }
    }

    @Test fun openingCorrectionAcrossLooks(){
        for((theme,language) in testLooks(this))for(complete in listOf(false,true)){
            val (source,input)=runBlocking{repo.openingSample(theme,language,complete,openingMinor=if(complete)6500 else 5000)}
            val book=source.book_id
            runBlocking{repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.openStatementBatch(source.file_id,StatementPeriodTarget(book,source.account_id,"2026-09-01","2026-09-30"))}
            val prefix="$theme-$language-opening"
            val tag="review-opening-"+source.rows.first().row_id
            ui.revealOnPage(tag).assertIsEnabled();shot("$prefix-row")
            ui.revealOnPage("review-group-6")
            ui.revealOnPage(if(complete)"opening-complete" else "opening-partial")
            ui.revealOnPage("opening-correct");shot("$prefix-panel-$complete")
            if(!complete){
                pageClick("statement-open-request")
                ui.onNodeWithTag("request-explain").performScrollTo()
                shot("$prefix-unknown")
                click("request-basis-remaining");ui.waitUntil(10000){ui.onAllNodesWithTag("request-basis").fetchSemanticsNodes().isNotEmpty()}
                shot("$prefix-basis");click("sheet-close");click("request-abandon");click("sheet-close")
                continue
            }
            pageClick("opening-correct");shot("$prefix-start")
            ui.onNodeWithTag("opening-save").assertIsNotEnabled()
            ui.onNodeWithTag("opening-keep").assertTextContains("1,000",substring=true)
            ui.onNodeWithTag("opening-sync").assertTextContains("1,500",substring=true)
            click("opening-keep");shot("$prefix-keep")
            ui.onNodeWithTag("opening-save").assertIsEnabled()
            click("opening-save")
            ui.waitUntil(10000){vm.financialState.value?.let{f->f.plans.find{it.id==input.planId}?.principalMinor==3500L&&f.bills.find{it.planId==input.planId}?.principalMinor==3500L}==true}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.find{it.id==source.account_id}?.openingMinor==6500L}
            ui.waitUntil(10000){ui.onAllNodesWithTag("opening-save").fetchSemanticsNodes().isEmpty()}
            ui.revealOnPage("opening-complete").assertTextContains("一致",substring=true);shot("$prefix-done")
            pageClick(tag);ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            shot("$prefix-mark");click("review-confirm")
            // Marking the row moves the page on to the next one by itself.
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("statement-row-"+source.rows.last().row_id).fetchSemanticsNodes().isNotEmpty()}
            shot("$prefix-next")
            ui.revealOnPage("review-opening-"+source.rows.last().row_id).assertIsEnabled()
            pageClick("statement-open-request");click("request-repay");click("debit-correct")
            for(key in listOf("total","principal"))ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("finance-actual-$key"))).performScrollTo().performTextReplacement("4000")
            click("finance-bill-preview")
            ui.onNodeWithTag("retained-issue").performScrollTo().assertTextContains("4,000",substring=true)
            ui.onNodeWithTag("retained-opening").performScrollTo()
            shot("$prefix-retained");click("retained-opening")
            ui.onNodeWithTag("opening-target").assertExists()
            click("sheet-close");click("sheet-close");click("finance-debit-unpaid");click("sheet-close")
        }
    }

    @Test fun supplementKeepsSelectionAndLinksOnlyOnRequest() {
        for((theme,language) in testLooks(this)){
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val book=runBlocking{repo.createBook("補記",Currency.JPY,theme=theme,language=language)}
            val card=runBlocking{repo.saveAccount(book,"秋カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,3000),"2026-10-01")}
            val category=runBlocking{repo.saveCategory(book,"通信費",EntryKind.EXPENSE,null)}
            fun row(date:String,name:String)=StatementRow(repo.id(),date,"out",FileMoney("JPY","980"),name,event_hint="expense")
            val payment=row("2026-10-12","CARD SERVICE");val other=row("2026-10-13","CAFE")
            val file=StatementFile("yohaku.statement",1,repo.id(),book,card,"JPY","2026-09-20","2026-10-31","occurred_date",true,"カード",emptyList(),
                listOf(payment,other,row("2026-09-20","A"),row("2026-09-25","B")))
            fun state()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            runBlocking {
                val bank=repo.saveAccount(book,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,33000),"2026-10-01")
                val rule=FinancialRuleVersion("",book,card,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",BillingRule(31,true,1,5,bank))
                repo.commitFinancialRule(repo.previewFinancialRule(book,card,rule))
                val merchant=repo.saveMerchant(book,"Mobile")
                repo.saveRecurrence(book,RecurrenceInput("月額",card,category,Money(Currency.JPY,980),null,false,RecurrenceFrequency.MONTHLY,payment.date,endDate=payment.date,
                    merchant="Mobile",merchantId=merchant))
                val current=repo.snapshot(repo.dao.book(book)!!).first()
                repo.saveDraft(book,current.occurrencePaymentDraft(current.pendingOccurrences().single()))
                repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(file)))
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true));vm.preferences.select(book)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.openStatementBatch(file.file_id)}
            pageClick("statement-supplement-${payment.row_id}")
            val link="statement-supplement-occurrence"
            ui.onNodeWithTag(link).assertIsOff()
            click(link)
            ui.onNodeWithTag("statement-supplement-merchant").assertTextContains("Mobile")
            click(link)
            ui.onNodeWithTag("statement-supplement-merchant").assertTextContains(payment.summary)
            ui.onNodeWithTag("review-add").assertIsNotEnabled()
            click(link)
            ui.onNodeWithTag("statement-supplement-merchant").performScrollTo().performTextReplacement("SIM")
            val method=text("付款方式","支払方法");val month=text("付款月","支払月")
            click("select-trigger-$method");click("select-option-$method-5")
            click("select-trigger-$month");click("select-option-$month-1")
            ui.onNodeWithTag("card-payment-month").performScrollTo()
            shot("$theme-$language-supplement-month")
            click("review-add");click("review-choose-more")
            pageClick("review-compact-${other.row_id}");pageClick("statement-supplement-${other.row_id}")
            ui.onNodeWithTag(link).assertDoesNotExist()
            click("sheet-close")
            pageClick("review-opening-all");click("sheet-close")
            pageClick("review-preview-chosen")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-clear-payment-draft").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("review-clear-payment-draft").performScrollTo()
            shot("$theme-$language-supplement-draft")
            click("review-confirm")
            ui.waitUntil(10000){!vm.busy.value&&state().visibleEvents.isNotEmpty()}
            val saved=state();val event=saved.visibleEvents.single()
            assertEquals("SIM",event.merchant);assertEquals(category,event.categoryId)
            assertEquals("2026-12",event.cardPaymentMonth)
            assertNull(saved.draft);assertEquals(event.id,saved.occurrences.single().eventId)
        }
    }

    @Test fun stage4GroupsCandidatesAndTwoPeriodPreviewsAcrossLooks() {
        for((theme,language) in testLooks(this)){
            val b=runBlocking{repo.createBook("原件照合",Currency.JPY,theme=theme,language=language)}
            val card=runBlocking{repo.saveAccount(b,"秋カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")}
            val bank=runBlocking{repo.saveAccount(b,"青空銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,33000),"2026-10-01")}
            val cat=runBlocking{repo.saveCategory(b,"食費",EntryKind.EXPENSE,null)}
            fun entry(date:String,amount:String,name:String)=runBlocking{repo.saveEntry(b,EntryDraft(accountId=card,categoryId=cat,date=date,amount=amount,merchant=name,cardPaymentChoice="SINGLE"))}
            runBlocking{
                val rule=com.yohaku.expensetracker.domain.finance.FinancialRuleVersion("",b,card,FinanceMode.SINGLE,"2026-10-01","Asia/Tokyo",
                    com.yohaku.expensetracker.domain.finance.BillingRule(31,true,1,5,bank))
                repo.commitFinancialRule(repo.previewFinancialRule(b,card,rule))
                val installments=rule.copy(mode=FinanceMode.INSTALLMENT,installment=InstallmentRule(listOf(3),
                    InstallmentFeeMethod.TOTAL_AMOUNT,totalFeeMinor=0,principalRemainder=RemainderPlacement.LAST,
                    feeRemainder=RemainderPlacement.LAST,roundingMode="HALF_UP"))
                repo.commitFinancialRule(repo.previewFinancialRule(b,card,installments))
            }
            val free=entry("2026-10-12","980","書店")
            val occupied=entry("2026-10-12","980","書店")
            val only=entry("2026-10-16","560","パン")
            entry("2026-10-10","3000","百貨店")
            val pageId=repo.id()
            fun row(date:String,amount:String,name:String,line:Int)=StatementRow(repo.id(),date,"out",FileMoney("JPY",amount),name,source_ref="p.1 · L$line",locations=listOf(StatementLocation(pageId,1,line)))
            val held=row("2026-10-12","980","書店 A",1)
            val ambiguous=row("2026-10-12","980","書店 B オンライン月会費",2).copy(event_hint="expense")
            // A second free record keeps row B ambiguous after the explicit reservation.
            entry("2026-10-12","980","書店")
            val fee=row("2026-10-11","100","手数料",5)
            val twins=listOf(6,7).map{row("2026-10-04","127","QUICPay",it)}
            val rival=row("2026-10-12","980","文具店",8)
            val rows=listOf(held,ambiguous,rival,row("2026-10-06","620","スーパー",3),
                row("2026-10-10","3000","百貨店",4).copy(payment=StatementPayment("installment",installment_count=3)),fee)+twins
            val source=StatementFile("yohaku.statement",1,repo.id(),b,card,"JPY","2026-10-01","2026-10-31","posted_date",true,"10 月",emptyList(),rows,
                StatementInfo(original_period="2026-10",closing_date="2026-10-15",components=listOf(StatementComponent("fee",fee.settlement,fee.row_id,source_ref=fee.source_ref))))
            runBlocking{
                repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(source)))
                val earlier=source.copy(file_id=repo.id(),from="2026-09-01",to="2026-09-30",source="前月原件",rows=emptyList(),statement_info=null)
                repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(earlier)))
                repo.acceptStatementDifference(repo.previewStatementDifference(b,source.file_id,held.row_id,"$occupied:settlement",""))
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b)
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.selectedStatementBatch.value=source.file_id;vm.navigate("statements")}
            pageClick("statement-batch");shot("$theme-$language-batch-picker");pageClick("statement-batch")
            ui.revealOnPage("statement-summary");shot("$theme-$language-4a-batch")
            fun progress()=ui.revealOnPage("statement-progress").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].single()
            val before=progress()
            pageClick("review-compact-${twins[0].row_id}")
            ui.revealOnPage("statement-row-${twins[0].row_id}").assertExists()
            shot("$theme-$language-current")

            ui.revealOnPage("review-compact-${twins[1].row_id}").assertTextContains(if(language=="ja")"7 行目" else "第 7 行",substring=true)
            shot("$theme-$language-compact")
            pageClick("statement-matched-toggle")
            assertTrue(before.contains("${rows.size}"));assertEquals(before,progress())
            for(index in 1..5){
                val group=ui.revealOnPage("review-group-$index")
                val page=ui.onNodeWithTag("page-scroll")
                val offset=(group.getUnclippedBoundsInRoot().top-page.getUnclippedBoundsInRoot().top).value
                page.performSemanticsAction(SemanticsActions.ScrollBy){it(0f,offset*instrumentation.targetContext.resources.displayMetrics.density)}
                shot("$theme-$language-4a-group-$index")
            }
            pageClick("review-compact-${rows[4].row_id}")
            ui.revealOnPage("review-method-${rows[4].row_id}").assertIsEnabled()
            pageClick("review-method-${rows[4].row_id}")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            shot("$theme-$language-4a-method");click("sheet-close")
            pageClick("review-compact-${ambiguous.row_id}")
            ui.revealOnPage("review-link-${ambiguous.row_id}").assertIsNotEnabled()
            ui.onNodeWithTag("review-candidate-${ambiguous.row_id}-$occupied:settlement").assertIsNotEnabled()
            ui.revealOnPage("review-reference-${ambiguous.row_id}-${rival.row_id}").assertExists()
            shot("$theme-$language-competition")
            ui.revealOnPage("statement-supplement-${ambiguous.row_id}").assertIsEnabled()
            shot("$theme-$language-candidate-add")
            pageClick("statement-supplement-${ambiguous.row_id}")
            val methodLabel=if(language=="ja")"支払方法" else "付款方式"
            click("select-trigger-$methodLabel");click("select-option-$methodLabel-1")
            ui.onNodeWithTag("statement-supplement-estimated").performScrollTo()
            shot("$theme-$language-method-missing");click("sheet-close")
            ui.revealOnPage("review-reference-${ambiguous.row_id}-${held.row_id}")
            shot("$theme-$language-occupied")
            pageClick("review-reference-${ambiguous.row_id}-${held.row_id}")
            ui.revealOnPage("statement-open-record-${held.row_id}").assertTextContains("書店",substring=true)
            shot("$theme-$language-associated")
            pageClick("statement-decision-${held.row_id}")
            ui.onNode(hasTestTag("review-comparison") and hasAnyAncestor(hasTestTag("sheet-scroll"))).performScrollTo()
            shot("$theme-$language-association-details");click("statement-unlink")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            ui.onNode(hasTestTag("review-comparison") and hasAnyAncestor(hasTestTag("sheet-scroll"))).assertExists();shot("$theme-$language-unlink");click("review-confirm")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isEmpty()}
            ui.revealOnPage("review-link-${held.row_id}").assertIsNotEnabled()
            ui.onNodeWithTag("review-comparison").assertDoesNotExist()
            shot("$theme-$language-after-unlink")
            pageClick("review-undo")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-undo-changes").fetchSemanticsNodes().isNotEmpty()}
            shot("$theme-$language-undo-contents");click("review-undo-confirm")
            ui.waitUntil(10000){!vm.busy.value&&runBlocking{db.fileWorkflowDao().decisions(b).first().any{it.rowId==held.row_id}}}
            pageClick("review-reference-${held.row_id}-${ambiguous.row_id}")
            pageClick("review-candidate-${ambiguous.row_id}-$free:settlement")
            ui.revealOnPage("review-comparison").assertExists()
            shot("$theme-$language-4a-candidates")
            pageClick("review-link-${ambiguous.row_id}")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            ui.onNode(hasTestTag("review-comparison") and hasAnyAncestor(hasTestTag("sheet-scroll"))).assertExists()
            ui.onNode(hasTestTag("review-comparison") and hasAnyAncestor(hasTestTag("sheet-scroll"))).performScrollTo().assert(hasAnyDescendant(hasText("書店 B",substring=true)))
            shot("$theme-$language-associate-preview")
            ui.onNodeWithTag("review-impact-issues").assertTextContains(if(language=="ja")"請求内訳を要確認"else "金额构成待核",substring=true)
            ui.onNodeWithTag("statement-impact").assert(hasAnyDescendant(hasText(if(language=="ja")"請求と残高は変わりません"else "账单和余额不变")))
            shot("$theme-$language-4a-impact");click("sheet-close")
            ui.revealOnPage("review-move-$only:settlement");shot("$theme-$language-4a-ledger-only")
            pageClick("review-move-$only:settlement")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            shot("$theme-$language-4a-next-period");click("sheet-close")
            pageClick("statement-more");shot("$theme-$language-batch-actions");click("statement-sides");click("sheet-close")
            runBlocking{repo.saveEntry(b,EntryDraft(id=occupied,accountId=card,categoryId=cat,date="2026-10-12",amount="1050",merchant="書店",cardPaymentChoice="SINGLE"))}
            pageClick("review-compact-${held.row_id}")
            pageClick("review-menu-${held.row_id}");click("statement-decision-${held.row_id}")
            shot("$theme-$language-invalidated")
            click("statement-unlink");click("review-confirm")
            ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isEmpty()}
            ui.revealOnPage("review-undo").performClick();click("review-undo-confirm")
            ui.waitUntil(10000){!vm.busy.value&&runBlocking{db.fileWorkflowDao().decisions(b).first().any{it.rowId==held.row_id}}}
            // A listed purchase the user keeps in another period stays open until it follows the original.
            val market=rows.single{it.summary=="スーパー"}
            val elsewhere=runBlocking{repo.saveEntry(b,EntryDraft(accountId=card,categoryId=cat,date=market.date,amount="620",merchant="スーパー",cardPaymentChoice="SINGLE",cardBillingMonth="2026-12"))}
            pageClick("review-compact-${market.row_id}")
            ui.revealOnPage("statement-period-conflict-${market.row_id}").assertTextContains(if(language=="ja")"12月期"else "12 月期",substring=true)
            ui.onNodeWithTag("statement-status-${market.row_id}").assertTextEquals(if(language=="ja")"取引一致・締め月を要確認" else "交易匹配，账期待核")
            shot("$theme-$language-4a-period-conflict")
            pageClick("review-align-${market.row_id}")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()};click("review-confirm")
            ui.waitUntil(10000){!vm.busy.value&&runBlocking{repo.dao.event(b,elsewhere)!!.cardBillingMonth=="2026-10"}}
        }
    }

    @Test fun savedStatementManualDifferenceSupplementAndDuplicateAcrossThemesAndLanguages() {
        for((theme,language) in testLooks(this@StatementFileWorkflowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val book=runBlocking {
                val b=repo.createBook("银行核对 $theme $language",Currency.JPY,theme=theme,language=language)
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
                val account=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val category=repo.saveCategory(b,"生活",EntryKind.EXPENSE,null)
                repo.saveCategory(b,"日用品",EntryKind.EXPENSE,category)
                for(amount in listOf("990","1010","1200"))repo.saveEntry(b,EntryDraft(accountId=account,categoryId=category,amount=amount,date="2026-10-14",merchant="店"))
                vm.preferences.select(b);b
            }
            fun state()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            val folder="YohakuS-"+repo.id();folders+=folder;shell("mkdir -p /sdcard/Download/$folder")
            val ids=runBlocking{repo.importIdentifiers(book)}
            val account=ids.accounts.single()
            val source=StatementFile("yohaku.statement",1,repo.id(),ids.book_id,account.account_id,account.currency,"2026-10-01","2026-10-31","posted_date",true,"銀行CSV",emptyList(),
                listOf("990","1010","950","500").map{amount->StatementRow(repo.id(),"2026-10-14","out",FileMoney(account.currency,amount),"原始摘要",occurred_date="2026-10-14",posted_date="2026-10-14")})
            val raw=FileProtocols.json.encodeToString(source)
            val batch=runBlocking{repo.saveStatement(book,repo.previewStatement(book,raw))}
            ui.runOnIdle{vm.selectedStatementBatch.value=batch;vm.navigate("statements")}
            assertEquals(3,state().events.size)
            val result=state().reviewStatements(runBlocking{db.fileWorkflowDao().statements(book).first()},emptyList()).single()
            assertEquals(2,result.result.exact.size);assertEquals(2,result.result.exact.map{it.postingId}.distinct().size)
            val diff=source.rows[2]
            pageClick("statement-details-${diff.row_id}")
            click("statement-difference-menu");click("statement-evidence-${diff.row_id}")
            ui.onNodeWithTag("statement-target").assert(hasAnyDescendant(hasText("10月1日 — 31日",substring=true)))
            ui.onNodeWithTag("info-"+text("上传银行明细","銀行明細をアップロード")).performClick()
            ui.onNodeWithTag("info-note").assertIsDisplayed()
            shot("$theme-$language-statement-image-hint")
            instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            ui.waitUntil(5000){ui.onAllNodesWithTag("info-note").fetchSemanticsNodes().isEmpty()}
            val screenshot=android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val resolver=instrumentation.targetContext.contentResolver
            val name="page-$theme-$language.png"
            val uri=requireNotNull(resolver.insert(screenshot,android.content.ContentValues().apply{
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"image/png")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Download/$folder")}))
            try {
                requireNotNull(resolver.openOutputStream(uri)).use{out->android.graphics.Bitmap.createBitmap(8,8,android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)}
                click("statement-target-files")
                ui.waitUntil(15000){systemNodes().any{it.packageName?.toString()?.contains("documentsui")==true}}
                instrumentation.uiAutomation.waitForIdle(500,5000)
                // DocumentsUI may open on Recent, where the new file is already listed.
                if(systemNodes().none{it.text?.toString()==name})openFolder(folder)
                systemClick(name)
                ui.waitUntil(10000){ui.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()}
                shot("$theme-$language-difference-picker")
            }finally{resolver.delete(uri,null,null)}
            // Opened from this batch, the sheet does not link back to it.
            ui.onAllNodesWithTag("statement-target-batch-$batch").assertCountEquals(0)
            click("sheet-close")
            assertEquals(batch,vm.selectedStatementBatch.value)
            shot("$theme-$language-original-period")
            pageClick("statement-details-${diff.row_id}")
            click("statement-preview-difference")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            assertTrue(runBlocking{db.fileWorkflowDao().decisions(book).first().isEmpty()})
            shot("$theme-$language-difference")
            recorder.clear();click("review-confirm")
            ui.waitUntil(10000){!vm.busy.value&&runBlocking{db.fileWorkflowDao().decisions(book).first().size==1}}
            ui.waitUntil(10000){recorder.calls.isNotEmpty()}
            assertEquals(listOf(Triple(theme,Haptic.Done,1f)),recorder.calls.toList())
            pageClick("statement-matched-toggle")
            ui.revealOnPage("statement-status-${diff.row_id}").assertTextContains(text("已关联","関連付け済み"),substring=true)
            pageClick("statement-matched-toggle");shot("$theme-$language-next")
            val missing=source.rows[3]
            pageClick("statement-supplement-${missing.row_id}");click("statement-supplement-kind-0")
            ui.onNodeWithTag("form-gaps").assertTextEquals(text("还差：分类","未入力：カテゴリ"));ui.onNodeWithTag("review-add").assertIsNotEnabled()
            shot("$theme-$language-supplement-gap")
            click("select-trigger-"+text("分类","カテゴリ"))
            shot("$theme-$language-supplement-category")
            val child=state().categories.single{it.name=="日用品"&&it.parentId!=null}
            click("category-select-option-${child.id}")
            click("review-add")
            assertEquals(3,state().events.size)
            click("review-confirm")
            ui.waitUntil(10000){!vm.busy.value&&state().events.size==4}
            val after=state()
            assertEquals(6300L,after.balance(after.accounts.single()))
            val matched=after.reviewStatements(runBlocking{db.fileWorkflowDao().statements(book).first()},runBlocking{db.fileWorkflowDao().decisions(book).first()}).single()
            assertEquals(2,matched.result.exact.size);assertEquals(2,matched.decisions.count{it.active})
            shot("$theme-$language-reconciled")
            pageClick("statement-batch-period")
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-summary").fetchSemanticsNodes().isEmpty()}
            ui.runOnIdle{vm.openStatementBatch(batch)}
            ui.revealOnPage("statement-batch-complete").performScrollTo().assertTextEquals(
                text("这份明细已全部对上","この明細はすべて照合済み"))
            shot("$theme-$language-reopened-complete")
            assertEquals(batch,runBlocking{repo.previewStatement(book,raw)}.duplicateBatchId)
            assertEquals(1,runBlocking{db.fileWorkflowDao().statements(book).first().size})
            if(theme=="objects"&&language=="ja") {
                pageClick("statement-more");click("statement-export-original");openFolder(folder);systemClick("Use this folder");systemClick("Allow")
                val exported="/sdcard/Download/$folder/yohaku-statement-${source.file_id}.json"
                ui.waitUntil(15000){!vm.busy.value&&shell("cat $exported").toString(Charsets.UTF_8)==FileProtocols.json.encodeToString(source)}
                val decision=runBlocking{db.fileWorkflowDao().decisions(book).first().single{it.rowId==diff.row_id}}
                val original=after.events.first{e->after.storedPostings.any{it.id==decision.postingId&&it.eventId==e.id}}
                runBlocking{repo.saveEntry(book,EntryDraft(id=original.id,accountId=account.account_id,categoryId=original.categoryId,amount="1300",date=original.date,merchant=original.merchant))}
                ui.revealOnPage("statement-status-${diff.row_id}").assertTextEquals("記録が変わったため再照合")
                pageClick("review-menu-${diff.row_id}");click("statement-decision-${diff.row_id}");shot("objects-ja-changed-decision")
                click("statement-unlink");click("review-confirm")
                runBlocking{repo.saveEntry(book,EntryDraft(id=original.id,accountId=account.account_id,categoryId=original.categoryId,amount="1200",date=original.date,merchant=original.merchant))}
                val partial=source.copy(file_id=repo.id(),complete=false,issues=listOf("转换缺行・要確認"),rows=listOf(source.rows.last().copy(row_id=repo.id(),settlement=FileMoney("JPY","999"))))
                val partialPreview=runBlocking{repo.previewStatement(book,FileProtocols.json.encodeToString(partial))}
                assertEquals(listOf(batch),partialPreview.overlappingBatchIds)
                val partialBatch=runBlocking{repo.saveStatement(book,partialPreview,acceptOverlap=true)}
                ui.runOnIdle{vm.selectedStatementBatch.value=partialBatch}
                val partialReview=state().reviewStatements(runBlocking{db.fileWorkflowDao().statements(book).first()},runBlocking{db.fileWorkflowDao().decisions(book).first()}).first{it.file.file_id==partial.file_id}
                assertTrue(partialReview.result.ledgerOnly.isEmpty());assertTrue(partialReview.result.uncovered.isNotEmpty())
                pageClick("statement-more");click("statement-delete");click("statement-delete-confirm")
                ui.waitUntil(10000){!vm.busy.value&&runBlocking{db.fileWorkflowDao().statements(book).first().size==1}}
                ui.runOnIdle{vm.selectedStatementBatch.value=source.file_id}
            }
            pageClick("statement-more");click("statement-delete");recorder.clear();click("statement-delete-confirm")
            ui.waitUntil(10000){!vm.busy.value&&runBlocking{db.fileWorkflowDao().statements(book).first().isEmpty()}}
            ui.waitUntil(10000){recorder.calls.isNotEmpty()}
            assertEquals(listOf(Triple(theme,Haptic.Removed,1f)),recorder.calls.toList())
            assertTrue(runBlocking{db.fileWorkflowDao().decisions(book).first().isEmpty()})
            assertEquals(4,state().events.size);assertEquals(6300L,state().balance(state().accounts.single()))
            println("Statement file workflow passed: $theme $language; saved statement → exact 1:1/manual difference → normal supplement → duplicate rejected; ledger preserved on deletion")
        }
    }
    /** Opened from the October period: one original lies wholly in November, the other reaches into it. */
    @Test fun rowsOutsideTheOpenedPeriodSaveWithNoticeAndUndo() {
        for((theme,language) in testLooks(this))for(from in listOf("2026-11-01","2026-10-20")) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val b=runBlocking{repo.createBook("账期外 $from",Currency.JPY,theme=theme,language=language)}
            val account=runBlocking{repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")}
            val category=runBlocking{repo.saveCategory(b,"生活",EntryKind.EXPENSE,null)}
            fun row(date:String,amount:String,name:String)=StatementRow(repo.id(),date,"out",FileMoney("JPY",amount),name,occurred_date=date,posted_date=date)
            val inside=if(from<"2026-11-01")listOf(row("2026-10-25","700","期内"))else emptyList()
            val first=row("2026-11-10","321","餐饮A");val second=row("2026-11-10","321","餐饮B");val extra=row("2026-11-12","450","売店")
            val source=StatementFile("yohaku.statement",1,repo.id(),b,account,"JPY",from,"2026-11-30","posted_date",true,"銀行CSV",emptyList(),inside+listOf(first,second,extra))
            val posting=runBlocking{
                val events=(0..1).map{repo.saveEntry(b,EntryDraft(accountId=account,categoryId=category,amount="321",date="2026-11-10",merchant="餐饮$it"))}
                repo.saveStatement(b,repo.previewStatement(b,FileProtocols.json.encodeToString(source)))
                repo.updateBook(repo.dao.book(b)!!.copy(initialized=true));vm.preferences.select(b)
                "${events.first()}:settlement"
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==b}
            ui.runOnIdle{vm.openStatementBatch(source.file_id,StatementPeriodTarget(b,account,"2026-10-01","2026-10-31"))}
            fun links()=runBlocking{db.fileWorkflowDao().statement(b,source.file_id)!!.links()}
            fun decided()=runBlocking{db.fileWorkflowDao().decisions(b).first().map{it.rowId}}
            /** Confirms, expects the notice instead of the error sheet, then takes the change back from the notice. */
            fun saveAndUndo(name:String,shown:String?=null,applied:()->Boolean) {
                click("review-confirm")
                ui.waitUntil(10000){!vm.busy.value&&applied()}
                assertNull(vm.error.value)
                ui.waitUntil(10000){ui.onAllNodesWithTag("theme-toast").fetchSemanticsNodes().isNotEmpty()}
                shown?.let{tag->ui.waitUntil(5000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()}}
                shot("$theme-$language-outside-$from-$name")
                ui.onNodeWithTag("toast-undo").performClick()
                ui.waitUntil(10000){!vm.busy.value&&!applied()};assertNull(vm.error.value)
            }
            if(inside.isEmpty())ui.revealOnPage("review-position").assertTextEquals("1 / 3")
            else {
                ui.revealOnPage("review-position").assertTextEquals("1 / 1")
                pageClick("review-compact-${first.row_id}")
                ui.onNodeWithTag("review-position").assertDoesNotExist()
            }
            pageClick("review-candidate-${first.row_id}-$posting");pageClick("review-link-${first.row_id}")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            // In the queue the next row comes up; outside it the handled row stays with its result.
            saveAndUndo("link","statement-row-${if(inside.isEmpty())second.row_id else first.row_id}"){first.row_id in decided()}

            if(ui.onAllNodesWithTag("statement-row-${extra.row_id}").fetchSemanticsNodes().isEmpty())pageClick("review-compact-${extra.row_id}")
            pageClick("statement-supplement-${extra.row_id}");click("statement-supplement-kind-0")
            click("select-trigger-"+text("分类","カテゴリ"));click("category-select-option-$category");click("review-add")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            saveAndUndo("add"){extra.row_id in decided()}

            if(ui.onAllNodesWithTag("statement-row-${extra.row_id}").fetchSemanticsNodes().isEmpty())pageClick("review-compact-${extra.row_id}")
            pageClick("review-menu-${extra.row_id}");click("statement-ignore-${extra.row_id}")
            ui.waitUntil(10000){ui.onAllNodesWithTag("review-confirm").fetchSemanticsNodes().isNotEmpty()}
            saveAndUndo("ignore"){extra.row_id in links().ignoredRows}
        }
    }
    private fun confirmNormalEntryReview() {
        ui.waitUntil(10000){!vm.busy.value&&vm.entryReview.value!=null}
        ui.onNode(hasText("確認して保存")and hasClickAction()).performScrollTo().performClick()
        ui.waitUntil(10000){!vm.busy.value&&vm.entry.value==null&&vm.entryReview.value==null}
    }
    @Test fun separateTransferFeeKeepsPostingIdentityAcrossThemes() {
        for((theme,language) in testLooks(this@StatementFileWorkflowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            val ids=runBlocking {
                val book=repo.createBook("手续费",Currency.JPY,theme=theme,language=language)
                repo.updateBook(repo.dao.book(book)!!.copy(initialized=true))
                val bank=repo.saveAccount(book,"银行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val target=repo.saveAccount(book,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                val transfer=repo.previewEntry(book,EntryDraft(kind=EntryKind.TRANSFER,accountId=bank,toAccountId=target,amount="1000",toAmount="1000",
                    date="2026-10-15",toDate="2026-10-15",fromConfirmed=false,toConfirmed=false,feePosition=TransferFeePosition.SEPARATE,
                    feeAccountId=bank,feeAmount="10",feeCurrency=Currency.JPY,feeDate="2026-10-15",feeConfirmed=false))
                val event=requireNotNull(repo.commitEntryReview(book,transfer))
                vm.preferences.select(book);listOf(book,bank,event)
            }
            val (book,bank,event)=ids
            val row=StatementRow(repo.id(),"2026-10-15","out",FileMoney("JPY","15"),"手续费",posted_date="2026-10-15")
            val file=StatementFile("yohaku.statement",1,repo.id(),book,bank,"JPY","2026-10-01","2026-10-31","posted_date",false,"银行",emptyList(),listOf(row))
            runBlocking{repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(file)))}
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            ui.runOnIdle{vm.selectedStatementBatch.value=file.file_id;vm.navigate("statements")}
            pageClick("statement-actual-${row.row_id}")
            // The transfer and its fee both wait to be booked, so neither is chosen for the user.
            ui.onAllNodesWithTag("statement-confirm-actual-$event").assertCountEquals(0)
            ui.onAllNodesWithTag("statement-confirm-actual-$event-fee").assertCountEquals(0)
            shot("$theme-$language-separate-fee-candidates")
            click("statement-pending-$event:fee");click("statement-confirm-actual-$event-fee")
            ui.waitUntil(10000){vm.entry.value?.id==event}
            assertEquals("1000",vm.entry.value!!.amount);assertEquals("15",vm.entry.value!!.feeAmount)
            assertFalse(vm.entry.value!!.fromConfirmed);assertTrue(vm.entry.value!!.feeConfirmed)
            shot("$theme-$language-separate-fee-editor")
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){!vm.busy.value&&vm.entryReview.value!=null}
            ui.onNode(hasText(text("确认并保存","確認して保存"))and hasClickAction()).performScrollTo().performClick()
            ui.waitUntil(10000){!vm.busy.value&&vm.entry.value==null&&vm.entryReview.value==null}
            val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1000L,snapshot.events.single().amountMinor)
            assertEquals(15L,snapshot.expenseComponents.single().amountMinor)
            assertEquals(9985L,snapshot.balance(snapshot.accounts.first{it.id==bank}))
        }
    }

    @Test fun actualSettlementTransferAndBillInfoUseNormalExplicitReviews() {
        val ids=runBlocking {
            val b=repo.createBook("実計上と請求",Currency.JPY,theme="objects",language="ja")
            repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
            val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val target=repo.saveAccount(b,"別銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
            val category=repo.saveCategory(b,"生活",EntryKind.EXPENSE,null)
            val fx=repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,originalCurrency=Currency.CNY,amount="100.00",accountAmount="2000",baseAmount="2000",date="2026-10-14",settlementDate="2026-10-15",settlementConfirmed=false,merchant="外貨購入"))
            vm.preferences.select(b);listOf(b,bank,target,fx)
        }
        val book=ids[0];val bank=ids[1];val target=ids[2];val fx=ids[3]
        fun state()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
        fun source(account:String,row:StatementRow?,info:StatementInfo?=null)=StatementFile("yohaku.statement",1,repo.id(),book,account,"JPY","2026-10-01","2026-10-31","posted_date",false,"実際の明細",emptyList(),listOfNotNull(row),info)
        fun save(file:StatementFile)=runBlocking{repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(file)))}
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
        val row=StatementRow(repo.id(),"2026-10-15","out",FileMoney("JPY","2150"),"外貨購入",original=FileMoney("CNY","100.00"),occurred_date="2026-10-14",posted_date="2026-10-15")
        val file=source(bank,row);save(file)
        ui.runOnIdle{vm.selectedStatementBatch.value=file.file_id;vm.navigate("statements")}
        pageClick("statement-actual-${row.row_id}");click("statement-confirm-actual-$fx")
        ui.waitUntil(10000){vm.entry.value?.id==fx}
        assertFalse(state().settlements.single().confirmed);assertEquals(10000L,state().balance(state().accounts.first{it.id==bank}))
        ui.entryAction("entry-save-button").performClick()
        ui.waitUntil(10000){vm.entryReview.value!=null}
        assertFalse(state().settlements.single().confirmed)
        confirmNormalEntryReview()
        var snapshot=state()
        assertEquals(1,snapshot.events.size);assertEquals(10000L,snapshot.events.single().amountMinor)
        assertEquals(2150L,snapshot.events.single().baseMinor);assertEquals(2000L,snapshot.settlements.single().expectedAccountMinor)
        assertEquals(7850L,snapshot.balance(snapshot.accounts.first{it.id==bank}))
        assertEquals(1,snapshot.matchStatements(runBlocking{db.fileWorkflowDao().statements(book).first()})[file.file_id]!!.exact.size)
        shot("objects-ja-actual-fx")
        val transfer=runBlocking{repo.commitEntryReview(book,repo.previewEntry(book,EntryDraft(kind=EntryKind.TRANSFER,accountId=bank,toAccountId=target,amount="1000",toAmount="1000",date="2026-10-14",toDate="2026-10-16",fromConfirmed=true,toConfirmed=false)))!!}
        val arrival=StatementRow(repo.id(),"2026-10-16","in",FileMoney("JPY","1000"),"振替入金",occurred_date="2026-10-14",posted_date="2026-10-16",event_hint="transfer")
        val transferFile=source(target,arrival);save(transferFile)
        ui.runOnIdle{vm.selectedStatementBatch.value=transferFile.file_id}
        pageClick("statement-actual-${arrival.row_id}");click("statement-confirm-actual-$transfer")
        ui.entryAction("entry-save-button").performClick();confirmNormalEntryReview()
        snapshot=state()
        assertEquals(2,snapshot.events.size);assertEquals(6850L,snapshot.balance(snapshot.accounts.first{it.id==bank}));assertEquals(1000L,snapshot.balance(snapshot.accounts.first{it.id==target}))
        val posted=snapshot.reconciliationPostings().filter{it.eventId==transfer}
        val result=snapshot.matchStatements(runBlocking{db.fileWorkflowDao().statements(book).first()})[transferFile.file_id]!!
        assertEquals(listOf(posted.first{it.accountId==target}.postingId),result.exact.map{it.postingId})
        assertTrue(result.ledgerOnly.isEmpty())
        val card=runBlocking{repo.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")}
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.any{it.id==card}==true}
        val plan=runBlocking{repo.commitManualFinancialPlan(repo.previewManualFinancialPlan(book,ManualFinancialPlanInput(card,"既知の請求",FinanceMode.SINGLE,listOf(KnownBillInput("2026-11-27",1000,1000,0,bank)),opening=true)))!!}
        val bill=runBlocking{db.financialDao().bills(book,plan).single()}
        val billFile=source(card,null,StatementInfo(FileMoney("JPY","1000"),FileMoney("JPY","50"),FileMoney("JPY","1050"),"2026-11-28",scope="single_installment",status="confirmed"));save(billFile)
        assertEquals(1000L,runBlocking{db.financialDao().bills(book,plan).single().totalMinor})
        ui.runOnIdle{vm.selectedStatementBatch.value=billFile.file_id}
        pageClick("statement-confirm-bill-info");click("statement-bill-${bill.id}");click("finance-bill-preview")
        ui.waitUntil(10000){!vm.busy.value&&vm.financialBillReview.value!=null}
        assertEquals(1050L,vm.financialBillReview.value!!.bill.totalMinor)
        assertEquals(1000L,runBlocking{db.financialDao().bills(book,plan).single().totalMinor})
        click("finance-bill-confirm")
        ui.waitUntil(10000){!vm.busy.value&&runBlocking{db.financialDao().bills(book,plan).single().totalMinor==1050L}}
        val confirmed=runBlocking{db.financialDao().bills(book,plan).single()}
        assertEquals(50L,confirmed.feeMinor);assertEquals(1000L,confirmed.principalMinor);assertEquals("2026-11-28",confirmed.date)
        snapshot=state();assertEquals(2,snapshot.events.size);assertEquals(6850L,snapshot.balance(snapshot.accounts.first{it.id==bank}))
        println("Statement actual confirmations passed: FX keeps original/estimate; transfer confirms one side; bill info only enters explicit normal bill review")
    }

    @Test fun typeHandoffsKeepExistingDraftAndUseRefundTransferAndRepaymentForms() {
        for((theme,language) in testLooks(this))checkTypeHandoffs(theme,language)
    }

    private fun checkTypeHandoffs(theme:String,language:String) {
        fun text(zh:String,ja:String)=if(language=="ja")ja else zh
        val ids=runBlocking {
            val b=repo.createBook("補記の種類",Currency.JPY,theme=theme,language=language)
            repo.updateBook(repo.dao.book(b)!!.copy(initialized=true))
            val bank=repo.saveAccount(b,"銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            val target=repo.saveAccount(b,"別銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
            val card=repo.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,1000),"2026-10-01")
            repo.saveAccount(b,"ローン",AccountType.LOAN,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
            val category=repo.saveCategory(b,"生活",EntryKind.EXPENSE,null)
            val expense=repo.saveEntry(b,EntryDraft(accountId=bank,categoryId=category,amount="500",date="2026-10-14",merchant="元購入"))
            vm.preferences.select(b);listOf(b,bank,target,card,expense)
        }
        val book=ids[0]
        fun state()=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&vm.financialState.value?.book?.id==book}
        val outgoing=StatementRow(repo.id(),"2026-10-15","out",FileMoney("JPY","1000"),"支払",occurred_date="2026-10-14",posted_date="2026-10-15")
        val refund=outgoing.copy(row_id=repo.id(),direction="in",settlement=FileMoney("JPY","200"),summary="返金")
        val borrowing=refund.copy(row_id=repo.id(),settlement=FileMoney("JPY","3800"),summary="借入金")
        val file=StatementFile("yohaku.statement",1,repo.id(),book,ids[1],"JPY","2026-10-01","2026-10-31","posted_date",false,"銀行",emptyList(),listOf(outgoing,refund,borrowing))
        runBlocking{repo.saveStatement(book,repo.previewStatement(book,FileProtocols.json.encodeToString(file)));repo.saveDraft(book,EntryDraft(amount="77",merchant="残した下書き"))}
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.draft!=null}
        ui.runOnIdle{vm.selectedStatementBatch.value=file.file_id;vm.navigate("statements")}
        fun choose(row:StatementRow,index:Int) {pageClick("statement-supplement-${row.row_id}");click("statement-supplement-kind-$index")}
        choose(outgoing,1);click("statement-start-supplement")
        ui.onNodeWithTag("draft-resume").assertExists()
        assertEquals("77",state().draft!!.amount);assertEquals(1,state().events.size)
        shot("$theme-$language-existing-draft")
        ui.onNodeWithTag("draft-replace").assert(hasText(text("放弃草稿，按明细行记账","下書きを破棄して明細行から記録"))).performClick()
        ui.waitUntil(10000){!vm.busy.value&&vm.entry.value?.kind==EntryKind.TRANSFER}
        assertEquals(ids[1],vm.entry.value!!.accountId);assertEquals("1000",vm.entry.value!!.amount);assertNull(vm.entry.value!!.toAccountId)
        ui.runOnIdle{vm.leaveEntry(book,false,"statements")}
        ui.waitUntil(10000){vm.entry.value==null}
        click("sheet-close")
        pageClick("review-compact-${refund.row_id}");choose(refund,3)
        ui.onNodeWithTag("form-gaps").assertTextEquals(text("还差：原消费","未入力：元の支出"));ui.onNodeWithTag("statement-start-supplement").assertIsNotEnabled()
        click("select-trigger-"+text("原消费","元の支出"))
        click("select-option-"+text("原消费","元の支出")+"-1");click("statement-start-supplement")
        ui.waitUntil(10000){vm.entry.value?.kind==EntryKind.REFUND}
        assertEquals(ids[4],vm.entry.value!!.originalEventId);assertEquals("200",vm.entry.value!!.amount)
        ui.runOnIdle{vm.leaveEntry(book,false,"statements")}
        ui.waitUntil(10000){vm.entry.value==null}
        click("sheet-close")
        pageClick("review-compact-${outgoing.row_id}");choose(outgoing,2)
        click("select-trigger-"+text("还给","返済先"));click("select-option-"+text("还给","返済先")+"-1")
        click("statement-start-supplement")
        ui.waitUntil(10000){ui.onAllNodesWithTag("finance-flow").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("finance-flow").assertIsDisplayed()
        ui.onNodeWithText(text("记录还款","返済を記録")).assertExists();shot("$theme-$language-repayment-handoff")
        click("finance-repay-other")
        ui.onNodeWithTag("field-"+text("备注","メモ")).assertTextEquals("")
        assertEquals(1,state().events.size);assertEquals(9500L,state().balance(state().accounts.first{it.id==ids[1]}))
        ui.onNodeWithTag("finance-flow-close").performClick()
        ui.onNodeWithTag("sheet-header").assertDoesNotExist()
        pageClick("review-compact-${borrowing.row_id}");choose(borrowing,2)
        ui.onNodeWithTag("statement-supplement-kind-2").assertIsSelected().assertTextContains(text("借入","借入"))
        ui.onNodeWithTag("date-field-0").assert(hasText("2026-10-14"))
        ui.onNodeWithTag("date-field-1").assert(hasText("2026-10-15"))
        ui.onNodeWithTag("sheet-scroll").performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-10000f)}
        ui.onNode(hasText("¥3,800",substring=true) and hasAnyAncestor(hasTestTag("sheet-body-content"))).assertIsDisplayed()
        shot("$theme-$language-statement-borrowing-option")
        click("select-trigger-"+text("借款账户","借入口座"));click("select-option-"+text("借款账户","借入口座")+"-1");click("statement-start-supplement")
        ui.waitUntil(10000){ui.onAllNodesWithTag("finance-borrow-preview").fetchSemanticsNodes().isNotEmpty()}
        val preview=ui.onNode(hasTestTag("finance-borrow-preview") and hasAnyAncestor(hasTestTag("finance-flow-actions")))
        preview.assertIsDisplayed().performClick()
        ui.waitUntil(10000){vm.financialLedgerReview.value?.borrowingInput!=null}
        val input=vm.financialLedgerReview.value!!.borrowingInput!!
        assertEquals(borrowing.summary,input.name);assertEquals("",input.note)
        assertEquals("2026-10-14",input.date);assertEquals("2026-10-15",input.receivedDate)
        assertEquals(ids[1],input.fundingAccountId);assertEquals(3800L,input.received!!.minor)
        ui.waitUntil(10000){!vm.busy.value&&ui.onAllNodes(hasTestTag("finance-ledger-confirm") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("finance-ledger-confirm").assertIsDisplayed().performClick()
        ui.waitUntil(10000){!vm.busy.value&&state().contracts.isNotEmpty()&&vm.statementReturn.value==null}
        val checked=state().reviewStatements(runBlocking{db.fileWorkflowDao().statements(book).first()},runBlocking{db.fileWorkflowDao().decisions(book).first()}).single()
        val posting=state().storedPostings.single{it.id==checked.decisions.single{it.active&&it.saved.rowId==borrowing.row_id}.saved.postingId}
        assertEquals(ids[1],posting.accountId);assertEquals("2026-10-15",posting.date);assertEquals(3800L,posting.deltaMinor)
        ui.onNodeWithTag("statement-status-${borrowing.row_id}").assertIsDisplayed()
        runBlocking{repo.commitAccountOperation(repo.previewAccountOperation(book,ids[1],AccountOperation.DEACTIVATE))}
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.accounts?.firstOrNull{it.id==ids[1]}?.active==false}
        pageClick("review-compact-${outgoing.row_id}")
        ui.revealOnPage("statement-row-${outgoing.row_id}")
        ui.onNodeWithTag("statement-supplement-${outgoing.row_id}").assertDoesNotExist()
        ui.onNodeWithTag("statement-candidates-${outgoing.row_id}").assertDoesNotExist()
    }

}
