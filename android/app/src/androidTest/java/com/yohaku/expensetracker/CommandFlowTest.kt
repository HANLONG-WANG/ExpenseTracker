package com.yohaku.expensetracker

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.files.*
import com.yohaku.expensetracker.data.command.*
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.repository.*
import com.yohaku.expensetracker.domain.model.*
import com.yohaku.expensetracker.domain.finance.*
import com.yohaku.expensetracker.ui.features.*
import com.yohaku.expensetracker.ui.haptics.Haptic
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.time.*

@RunWith(AndroidJUnit4::class)
class CommandFlowTest {
    @get:Rule(order=-2) val testPreferences=TestAppPreferencesRule()
    @get:Rule val ui=createComposeRule()
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db:YohakuDatabase
    private lateinit var r:LedgerRepository
    private lateinit var cloud:CloudRepository
    private lateinit var vm:AppViewModel
    private val haptics=RecordingHapticOutput()
    private val sentAcks=java.util.concurrent.CopyOnWriteArrayList<String>()
    private val ackSchedules=java.util.concurrent.atomic.AtomicInteger(0)
    private val taskDirectories=mutableListOf<File>()
    internal class Credentials:CloudCredentials {
        private val config=CloudConnectionConfig("test","https://example.test","test-device","test-platform","OAI-Sites-Authorization",1)
        override val connection=MutableStateFlow<CloudConnectionInfo?>(CloudConnectionInfo(config.baseUrl,config.id,1,true,false))
        override suspend fun credentials()=config
        override suspend fun save(config:CloudConnectionConfig) {}
        override suspend fun markBound() {}
        override suspend fun markNeedsReconnect() {}
        override suspend fun clear(){connection.value=null}
    }
    private val credentials=Credentials()
    private val statementResponses=java.util.concurrent.ConcurrentHashMap<String,Pair<ByteArray,String?>>()
    private fun api(config:CloudConnectionConfig)=CloudApi(config.baseUrl,config){url->
        object:java.net.HttpURLConnection(url) {
            private val body=java.io.ByteArrayOutputStream()
            override fun connect() {}
            override fun disconnect() {}
            override fun usingProxy()=false
            override fun getResponseCode()=200
            override fun getContentType()=if(statementResponses[url.path]?.second!=null)"application/octet-stream" else "application/json"
            override fun getHeaderField(name:String?)=if(name=="X-Content-SHA256")statementResponses[url.path]?.second else null
            override fun getOutputStream():java.io.OutputStream=body
            override fun getInputStream():java.io.InputStream {
                statementResponses[url.path]?.let{return it.first.inputStream()}
                check(url.path.endsWith("/ack")){"Unexpected test request: ${url.path}"}
                sentAcks+=body.toString("UTF-8")
                return java.io.ByteArrayInputStream("{}".toByteArray())
            }
        }
    }
    private val mounted=androidx.compose.runtime.mutableStateOf(true)
    @Before fun open() {
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build()
        r=LedgerRepository(db,Clock.fixed(Instant.parse("2026-11-02T03:00:00Z"),ZoneId.of("Asia/Tokyo")))
        cloud=CloudRepository(context,r,credentials,apiFactory=::api,scheduleTransfer={},scheduleAcknowledgements={ackSchedules.incrementAndGet();Unit},commandReferenceSnapshot={emptyList()},commandPreferences=testPreferences.preferences)
        vm=AppViewModel(r,testPreferences.preferences,testReferenceRates(testPreferences.preferences,r.clock),cloud=cloud)
        assertSame(vm.preferences,cloud.commands.preferences)
        assertSame(vm.preferences,vm.referenceRates.store)
        runBlocking{vm.preferences.setHapticsEnabled(true)}
        ui.setContent{if(mounted.value)NativeApp(vm,haptics=haptics)}
    }
    /** The page observes the database until it leaves the screen, so it goes first. */
    @After fun close(){
        ui.runOnIdle{mounted.value=false};ui.waitForIdle()
        runBlocking{vm.viewModelScope.coroutineContext[Job]!!.cancelAndJoin()}
        db.close();taskDirectories.forEach{it.deleteRecursively()}
    }
    private fun tap(tag:String){ui.waitUntil(15000){!vm.busy.value&&ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()};ui.press(tag)}
    /** The main action states what is still open instead of going grey. */
    private fun assertChecksLeft(language:String,count:Int)=ui.onNodeWithTag("command-confirm").assert(hasText(if(language=="ja")"あと $count 件の確認が必要"else"还需确认 $count 项"))
    private fun openSteps(vararg ids:String)=ids.forEach{ui.press("command-step-$it-toggle")}
    private fun shot(name:String,sheet:Boolean=false) {
        if(!visualEnabled())return
        ui.waitForIdle();InstrumentationRegistry.getInstrumentation().uiAutomation.waitForIdle(350,5000)
        val suffix=InstrumentationRegistry.getArguments().getString("captureSuffix").orEmpty()
        val file=File(context.getExternalFilesDir(null),"cloud-command-stage-1/$name$suffix.png");file.parentFile!!.mkdirs()
        val image=if(sheet)InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() else ui.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        if(sheet)image.recycle()
    }
    private fun alignCommandStep(tag:String) {
        val step=ui.onNodeWithTag(tag)
        step.performScrollTo();ui.waitForIdle()
        val viewport=ui.onNodeWithTag("page-scroll")
        val offset=step.getUnclippedBoundsInRoot().top.value-viewport.getUnclippedBoundsInRoot().top.value-12f
        viewport.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy){it(0f,offset*context.resources.displayMetrics.density)}
        ui.waitForIdle()
    }
    @Test fun statementClaimsKeepVersionedOriginalsAndGuardMonthlyHeaders() {
        for((theme,language) in testLooks(this)) checkStatementClaims(theme,language)
    }
    private fun checkStatementClaims(theme:String,language:String) {
        val book=runBlocking{r.createBook("照合",Currency.JPY,theme,language).also{r.updateBook(r.dao.book(it)!!.copy(initialized=true));vm.preferences.select(it)}}
        val account=runBlocking{r.saveAccount(book,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")}
        val root=File(context.cacheDir,"exports/"+r.id()).apply{mkdirs()};taskDirectories+=root
        fun uri(file:File)=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",file)
        val first=File(root,"original.png")
        first.outputStream().use{Bitmap.createBitmap(10,10,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,it)}
        val target=StatementRequestTarget(book,account,"照合",month="2026-10",from="2026-10-01",to="2026-10-31",paymentDate="2026-11-27")
        val local=runBlocking{cloud.prepareStatementTask(book,account,listOf(uri(first)),"10月","照合",target)}
        taskDirectories+=File(context.filesDir,"cloud/$local")
        val taskId=r.id()
        val dao=db.cloudDao()
        val original=runBlocking{dao.task(local)!!}
        assertEquals(account,cloudJson.parseToJsonElement(original.requestJson).jsonObject["context"]!!.jsonObject["statement_target"]!!.jsonObject["accountId"]!!.jsonPrimitive.content)
        val sourceIds=mutableListOf<String>()
        val previousResults=mutableListOf<CloudResult>()
        val resultFiles=mutableListOf<CloudFile>()
        fun publish(version:Int,build:(List<String>)->StatementFile):StatementFile=runBlocking {
            val inputs=dao.transfers(local).map{transfer->
                val id=transfer.fileId?:r.id()
                dao.updateTransfer(transfer.copy(fileId=id,uploadedAt=r.clock.millis()))
                if(File(transfer.path).name=="source-${transfer.position}"&&id !in sourceIds)sourceIds+=id
                statementResponses["/api/v1/files/$id"]=File(transfer.path).readBytes() to transfer.sha256
                CloudFile(id,"input",transfer.name,transfer.size,transfer.sha256,transfer.mime)
            }
            val file=build(sourceIds)
            val body=File(root,"result-$version.json").apply{writeText(FileProtocols.json.encodeToString(file))}
            val metadata=CloudFile(r.id(),"result",body.name,body.length(),sha256(body),"application/json")
            val result=CloudResult(r.id(),version,inputs.size,metadata.id,"ready",false,CloudValidation(emptyList(),emptyList()))
            resultFiles+=metadata;previousResults+=result
            val remote=CloudTask(taskId,"statement","ready",inputs.size,inputs+resultFiles,previousResults.toList(),emptyList())
            val raw=cloudJson.encodeToString(remote)
            statementResponses["/api/v1/tasks/$taskId"]=raw.toByteArray() to null
            statementResponses["/api/v1/files/${metadata.id}"]=body.readBytes() to metadata.sha256
            dao.updateTask(original.copy(taskId=taskId,stage="SUBMITTED",remoteStatus="ready",remoteJson=raw))
            file
        }
        val monthly=publish(1){ids->
            val location=StatementLocation(ids.first(),1,3)
            StatementFile("yohaku.statement",1,r.id(),book,account,"JPY","2026-10-01","2026-10-31","posted_date",false,"カード明細",emptyList(),
                listOf(StatementRow(r.id(),"2026-10-03","out",FileMoney("JPY","1000"),"利用",locations=listOf(location))),
                StatementInfo(total=FileMoney("JPY","1000"),payment_date="2026-11-27",scope="whole_period",status="confirmed"))
        }
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
        // A ready header from a pre-upgrade service must still pass this particular task's output rules.
        runBlocking {
            val task=dao.task(local)!!
            val body=cloudJson.parseToJsonElement(task.requestJson).jsonObject
            val legacy=JsonObject(body+("context" to JsonObject(body.getValue("context").jsonObject-"statement_output")))
            dao.updateTask(task.copy(requestJson=legacy.toString()))
            val received=cloud.claim(local)
            val failure=runCatching{cloud.previewClaimedStatement(received)}.exceptionOrNull()
            assertTrue(failure is FileValidationException)
            dao.updateTask(task)
        }
        // Completed tasks are collapsed on the desk, and what a card holds shows once it is opened.
        fun expandTask(tag:String){
            if(ui.onAllNodesWithTag("cloud-expand-$local").fetchSemanticsNodes().isEmpty())tap("cloud-completed-toggle")
            if(ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty())tap("cloud-expand-$local")
        }
        fun openArchived(id:String){
            expandTask("cloud-open-batch-$id")
            tap("cloud-open-batch-$id")
        }
        fun claim(){ui.runOnIdle{vm.navigate("cloud")};tap("cloud-claim-$local");ui.waitUntil(10000){ui.onAllNodesWithTag("statement-preview").fetchSemanticsNodes().isNotEmpty()}}
        claim()
        ui.waitUntil(10000){ui.onAllNodes(hasTestTag("statement-guide-toggle") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("statement-guide-toggle").assertIsOff().performScrollTo()
        shot("$theme-$language-claim-guide",sheet=true)
        tap("statement-archive-only")
        // Archiving says so without opening the collapsed completed section by hand.
        ui.waitUntil(10000){vm.notice.value!=null}
        openArchived(monthly.file_id)
        ui.revealOnPage("statement-row-"+monthly.rows.single().row_id).performScrollTo()
        shot("$theme-$language-stage5-batch-priority")
        ui.revealOnPage("statement-summary")
        shot("$theme-$language-received-period")
        ui.revealOnPage("statement-open-request")
        ui.onAllNodesWithTag("statement-confirm-bill-info").assertCountEquals(0)
        fun openPage(location:StatementLocation,name:String) {
            val tag="statement-location-${location.file_id}-${location.page}-${location.line}"
            ui.revealOnPage(tag);tap(tag)
            ui.waitUntil(10000){ui.onAllNodesWithTag("statement-original-image").fetchSemanticsNodes().isNotEmpty()}
            ui.onNode(hasText(name) and hasAnyAncestor(hasTestTag("sheet-header"))).assertExists()
            if(name.endsWith(".pdf")){
                val bitmap=ui.onNodeWithTag("statement-original-image").captureToImage().asAndroidBitmap()
                assertEquals(android.graphics.Color.YELLOW,bitmap.getPixel(bitmap.width/2,bitmap.height/2))
            }
            tap("sheet-close")
        }
        ui.revealOnPage("statement-details-toggle");tap("statement-details-toggle")
        ui.revealOnPage("statement-sources");tap("statement-sources")
        ui.waitUntil(10000){ui.onAllNodesWithTag("statement-thumbnail-${sourceIds.first()}",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
        shot("$theme-$language-original-list",sheet=true)
        tap("sheet-close")
        openPage(monthly.rows.single().locations!!.single(),first.name)
        val second=File(root,"supplement.pdf")
        val pdf=android.graphics.pdf.PdfDocument()
        try {
            for(i in 1..2){val page=pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(80,120,i).create())
                page.canvas.drawColor(if(i==1)android.graphics.Color.WHITE else android.graphics.Color.YELLOW);pdf.finishPage(page)}
            second.outputStream().use(pdf::writeTo)
        }finally{pdf.close()}
        runBlocking {
            val more=cloudJson.decodeFromString<CloudTask>(requireNotNull(dao.task(local)!!.remoteJson)).copy(status="needs_info")
            statementResponses["/api/v1/tasks/$taskId"]=cloudJson.encodeToString(more).toByteArray() to null
            cloud.addSupplement(local,listOf(uri(second)))
        }
        val single=publish(2){ids->monthly.copy(file_id=r.id(),statement_info=monthly.statement_info!!.copy(scope="single_installment",
            components=listOf(StatementComponent("installment",FileMoney("JPY","1000"),locations=listOf(StatementLocation(ids.last(),2,4))))))}
        ui.runOnIdle{vm.navigate("cloud")}
        expandTask("cloud-continue-period-$local")
        ui.onNodeWithTag("cloud-continue-period-$local").performScrollTo()
        val imported=(if(language=="ja")"取込済み " else "已导入 ")+"2026-10-01 — 2026-10-31"
        ui.waitUntil(10000){ui.onAllNodesWithText(imported,substring=true).fetchSemanticsNodes().isNotEmpty()}
        shot("$theme-$language-stage5-desk-link")
        tap("cloud-continue-period-$local")
        val period=StatementPeriodTarget(book,account,target.from,target.to)
        assertEquals(period,vm.statementPeriod.value)
        val claimTag="statement-claim-$local"
        ui.onNodeWithTag(claimTag).performScrollTo()
        shot("$theme-$language-stage5-cloud-return-ready")
        val info=credentials.connection.value
        credentials.connection.value=null
        ui.onNodeWithTag(claimTag).assertIsNotEnabled()
        ui.onNodeWithTag("statement-reconnect").performScrollTo()
        shot("$theme-$language-stage5-reconnect");tap("statement-reconnect")
        tap("cloud-config-manual");ui.onNodeWithTag("cloud-config-text").assertExists();tap("sheet-close")
        credentials.connection.value=info
        tap(claimTag);tap("statement-accept-overlap");tap("statement-guide-toggle");tap("statement-confirm-import")
        ui.waitUntil(10000){vm.statementGuide.value!=null && vm.selectedStatementBatch.value==monthly.file_id}
        assertTrue(runBlocking{db.fileWorkflowDao().noActivity(book).first()}.isEmpty())
        ui.runOnIdle{vm.navigate("cloud")}
        assertNull(vm.statementGuide.value)
        openArchived(single.file_id)
        ui.revealOnPage("statement-confirm-bill-info")
        openPage(single.rows.single().locations!!.single(),first.name)
        ui.revealOnPage("review-compact-component-0").performClick()
        openPage(single.statement_info!!.components!!.single().locations!!.single(),second.name)
        val secondPage=single.statement_info.components!!.single().locations!!.single()
        val storedSecond=runBlocking{dao.transfers(local).first{it.fileId==secondPage.file_id}}
        File(storedSecond.path).writeBytes(ByteArray(storedSecond.size.toInt())) // Identical size, wrong digest.
        val secondTag="statement-location-${secondPage.file_id}-2-4"
        ui.revealOnPage(secondTag);tap(secondTag)
        ui.waitUntil(10000){ui.onAllNodesWithTag("statement-original-missing").fetchSemanticsNodes().isNotEmpty()}
        tap("statement-original-retrieve")
        ui.waitUntil(10000){ui.onAllNodesWithTag("statement-original-image").fetchSemanticsNodes().isNotEmpty()}
        assertEquals(storedSecond.sha256,sha256(File(storedSecond.path)))
        tap("sheet-close")
        val repeat=publish(3){single.copy(file_id=r.id())}
        claim();tap("statement-confirm-import")
        ui.waitUntil(10000){vm.route.value=="statements"&&!vm.busy.value}
        assertEquals(single.file_id,vm.selectedStatementBatch.value)
        runBlocking {
            assertNull(db.fileWorkflowDao().statement(book,repeat.file_id))
            val originalSources=dao.statementOrigins(book,monthly.file_id).first().single().statementOrigins(monthly.file_id).single().sources
            assertEquals(listOf(first.name),originalSources.map{it.file.name})
            val versions=dao.statementOrigins(book,single.file_id).first().single().statementOrigins(single.file_id)
            assertEquals(listOf(2,3),versions.map{it.receipt.resultVersion})
            assertEquals(listOf(first.name,second.name),versions.last().sources.map{it.file.name})
            val followup=cloud.prepareStatementTask(book,account,listOf(uri(second)),"再照合","補足",target.copy(batchId=single.file_id))
            taskDirectories+=File(context.filesDir,"cloud/$followup")
            val parent=dao.task(followup)!!.statementTarget()!!.previousResult
            assertEquals(StatementResultRef(taskId,versions.last().receipt.resultId,3),parent)
        }
    }

    /** Entry labels never break inside a word; a file name breaks between its parts, one without parts ends in …, and opening the card shows all of it. */
    @Test fun cloudDeskKeepsWordsWhole() {
        val short="sample-statement";val long="statement_2026_12_platinum_card_monthly_export.csv";val solid="statementexportforplatinumcarddecember2026"
        for((theme,language) in testLooks(this)) {
            val ja=language=="ja"
            val ids=runBlocking {
                val b=r.createBook("cloud",Currency.JPY,theme,language).also{r.updateBook(r.dao.book(it)!!.copy(initialized=true))}
                r.saveAccount(b,"カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,0),"2026-10-01")
                fun waiting(title:String,status:String,reason:String?=null,site:String="https://example.test"):CloudTaskEntity {
                    val events=reason?.let{listOf(CloudEvent(message=it))}.orEmpty()
                    val remote=cloudJson.encodeToString(CloudTask(r.id(),"general",status,1,emptyList(),emptyList(),events))
                    return CloudTaskEntity(r.id(),b,"general",title,null,null,site,r.id(),"{}",stage="SUBMITTED",remoteStatus=status,remoteJson=remote,createdAt=r.clock.millis(),updatedAt=r.clock.millis())
                }
                val tasks=listOf(waiting(short,"needs_info"),waiting(long,"needs_info",if(ja)"11月の明細を追加してください"else"请补充 11 月明细"),waiting(solid,"needs_info",site="https://files.example.test"),waiting("$short-november","analyzing"))
                tasks.forEach{db.cloudDao().insertTask(it)}
                vm.preferences.select(b);b to tasks.map{it.localId}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==ids.first&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("cloud")}
            ui.waitUntil(15000){ui.onAllNodesWithTag("cloud-expand-${ids.second.last()}").fetchSemanticsNodes().isNotEmpty()}
            fun layout(tag:String,text:String):androidx.compose.ui.text.TextLayoutResult {
                val found=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                ui.onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag)) and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult),useUnmergedTree=true)
                    .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult){it(found)}
                return found.single()
            }
            fun lines(tag:String,text:String)=layout(tag,text).let{shown->(0 until shown.lineCount).map{shown.layoutInput.text.text.substring(shown.getLineStart(it),shown.getLineEnd(it)).filter{ch->ch!='\u200b'&&ch!='\u2060'}}}
            ui.onNodeWithTag("statement-cloud-start").assertIsDisplayed()
            ui.onNodeWithTag("cloud-stopped-${ids.second[1]}",useUnmergedTree=true).assertTextContains(if(ja)"11月の明細"else"11 月明细",substring=true)
            ui.onNodeWithTag("cloud-stopped-${ids.second[2]}",useUnmergedTree=true).assertTextContains("files.example.test",substring=true)
            shot("$theme-$language-cloud-desk")
            for((tag,label,words) in listOf(Triple("statement-cloud-start",if(ja)"公式明細を送る"else"上传官方明细",if(ja)"明細 送る"else"上传 明细"),
                Triple("command-new",if(ja)"クラウドに記帳を頼む"else"让云端帮我记账",if(ja)"記帳 頼む"else"云端 记账"),
                Triple("cloud-new-general",if(ja)"ファイルを分析"else"分析文件",if(ja)"分析"else"分析 文件"))) {
                val shown=lines(tag,label)
                words.split(" ").forEach{word->assertTrue("$theme $language $word in $shown",shown.any{word in it})}
            }
            val (first,second,third)=ids.second
            assertEquals("$theme $language",listOf(short),lines("cloud-expand-$first",short))
            layout("cloud-expand-$third",solid).let{assertTrue("$theme $language",it.lineCount==1&&it.isLineEllipsized(0))}
            for((id,title) in listOf(second to long,third to solid)) {
                tap("cloud-expand-$id")
                layout("cloud-expand-$id",title).let{assertFalse("$theme $language $title",(0 until it.lineCount).any(it::isLineEllipsized))}
            }
            lines("cloud-expand-$second",long).let{shown->assertTrue("$theme $language $shown",shown.dropLast(1).all{it.endsWith("_")})}
            ui.onNodeWithTag("cloud-expand-$second").performScrollTo()
            shot("$theme-$language-cloud-long-name")
            ui.onNodeWithTag("cloud-expand-${ids.second.last()}").performScrollTo();shot("$theme-$language-cloud-ongoing")
        }
    }

    @Test fun monthlyPlanSubmissionReviewHistoryAndAnswerAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val ja=language=="ja"
            val original=if(ja)"食費は月3万円以内。先に貯蓄を確保する。"else"每月餐饮控制在三万日元内，先储蓄再消费。"
            val book=runBlocking {
                val b=r.createBook(if(ja)"日々の暮らし"else"日常生活",Currency.JPY,theme,language,startDate="2026-09-01",budgetMinor=10000)
                r.updateBook(r.dao.book(b)!!.copy(initialized=true))
                val a=r.saveAccount(b,if(ja)"生活口座"else"生活账户",AccountType.BANK,Currency.JPY,Money(Currency.JPY,20000),"2026-09-01")
                val parent=r.saveCategory(b,if(ja)"食事"else"餐饮",EntryKind.EXPENSE,null)
                val expense=r.saveCategory(b,if(ja)"昼食"else"午餐",EntryKind.EXPENSE,parent)
                val income=r.saveCategory(b,if(ja)"給与"else"工资",EntryKind.INCOME,null)
                r.saveEntry(b,EntryDraft(kind=EntryKind.EXPENSE,accountId=a,categoryId=expense,amount="1200",date="2026-10-10"))
                r.saveEntry(b,EntryDraft(kind=EntryKind.INCOME,accountId=a,categoryId=income,amount="5000",date="2026-10-20"))
                vm.preferences.select(b);b
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("cloud")}
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-history").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("command-history").performScrollTo();shot("$theme-$language-command-entry-links")
            ui.runOnIdle{vm.navigate("budget")}
            ui.waitUntil(15000){ui.onAllNodesWithTag("budget-monthly-history").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("budget-monthly-history").performScrollTo();shot("$theme-$language-budget-monthly-links")
            tap("budget-monthly-plan")
            ui.waitUntil(15000){ui.onAllNodesWithTag("monthly-plan-text").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("monthly-plan-save").assertIsNotEnabled()
            shot("$theme-$language-monthly-plan-empty")
            ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("monthly-plan-text"))).performScrollTo().performTextReplacement(original)
            androidx.test.espresso.Espresso.closeSoftKeyboard();ui.waitForIdle()
            ui.onNodeWithTag("monthly-plan").performScrollTo();shot("$theme-$language-monthly-plan")
            tap("monthly-plan-save");ui.waitUntil(15000){vm.route.value=="budget"&&!vm.busy.value}
            assertEquals(original,runBlocking{db.monthlyDao().plan(book)!!.text})
            val connection=credentials.connection.value
            credentials.connection.value=null
            tap("budget-monthly-history");tap("monthly-ask-2026-10")
            tap("monthly-connect")
            ui.onNodeWithTag("cloud-config-paste").assertIsDisplayed()
            tap("sheet-close")
            credentials.connection.value=connection
            assertEquals("2026-10",vm.monthlyReviewMonth.value)
            ui.waitUntil(15000){ui.onAllNodes(hasTestTag("monthly-submit-confirm") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
            // The notification route must select the same book/month and show the same prefilled page.
            val reminder=com.yohaku.expensetracker.domain.reminders.ReminderItem(book,"monthly-review:2026-10","MONTHLY_REVIEW","2026-11-01","JPY",null,"月评 / 振り返り",targetMonth="2026-10")
            ui.runOnIdle{vm.navigate("home");vm.openReminderBook(book,commandJson.encodeToString(reminder))}
            ui.waitUntil(15000){!vm.busy.value&&vm.route.value=="monthly-submit"&&ui.onAllNodes(hasTestTag("monthly-submit-confirm") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
            assertEquals("2026-10",vm.monthlyReviewMonth.value)
            tap("monthly-toggle-accounts")
            ui.onNodeWithText("月末").performScrollTo().assertIsDisplayed()
            shot("$theme-$language-monthly-balances")
            tap("monthly-toggle-categories")
            ui.onAllNodesWithText(if(ja)"食事 / 昼食" else "餐饮 / 午餐",substring=true).onFirst().performScrollTo().assertIsDisplayed()
            ui.onNodeWithTag("monthly-submit").performScrollTo();shot("$theme-$language-monthly-submit")
            tap("monthly-submit-confirm");ui.waitUntil(15000){vm.route.value=="monthly-history"&&!vm.busy.value}
            val row=runBlocking {
                val task=cloud.tasks(book).first().single().task
                taskDirectories+=File(context.filesDir,"cloud/${task.localId}")
                assertEquals("monthly-review",task.purpose)
                val taskContext=cloudJson.parseToJsonElement(task.requestJson).jsonObject.getValue("context").jsonObject
                assertEquals("2026-10",taskContext.getValue("month").jsonPrimitive.content)
                val transfers=db.cloudDao().transfers(task.localId)
                assertEquals(setOf("yohaku-command-protocol-v1.md","yohaku-capabilities-v1.json","yohaku-command-plan-v1.schema.json","yohaku-ledger-context-v1.json","yohaku-monthly-review-v1.json"),transfers.map{it.name}.toSet())
                assertEquals(cloud.commands.registry.planSchema(),commandJson.parseToJsonElement(File(transfers.single{it.name=="yohaku-command-plan-v1.schema.json"}.path).readText()))
                val summary=commandJson.decodeFromString<MonthlySummary>(File(transfers.single{it.name=="yohaku-monthly-review-v1.json"}.path).readText())
                assertEquals(original,summary.monthlyPlan);assertEquals(1200L,summary.expenseMinor)
                val message=if(ja)"収入に対して支出を抑えられました。先に貯蓄を確保する計画を続けましょう。必要なら翌月の予算を調整できます。"else"本月消费低于收入，也在预算以内。可以继续先储蓄再消费；如有需要，可调整下个月的预算。"
                val plan=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),book,cloud.commands.registry.catalogDigest,taskContext.getValue("context_digest").jsonPrimitive.content,message,steps=listOf(CommandStep("budget","budget.save",1,commandJson.parseToJsonElement("""{"month":"2026-11","amount":{"currency":"JPY","minor":12000}}""").jsonObject)))
                val claim=commandClaim(plan,localId=task.localId).copy(purpose="monthly-review")
                val remote=CloudTask(claim.taskId,"general","ready",1,listOf(CloudFile("result-file","result","result.json",claim.text.toByteArray().size.toLong(),claim.sha256)),listOf(CloudResult(claim.resultId,1,1,"result-file","ready",false,CloudValidation(emptyList(),emptyList()))),emptyList())
                db.cloudDao().updateTask(task.copy(taskId=claim.taskId,remoteStatus="ready",stage="SUBMITTED",inputRevision=1,remoteJson=cloudJson.encodeToString(remote)))
                cloud.receiveCommand(claim)
            }
            tap("monthly-history-2026-10")
            ui.waitUntil(15000){!vm.busy.value&&ui.onAllNodesWithTag("monthly-review").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("command-confirm").assertDoesNotExist()
            ui.onNodeWithTag("monthly-review").performScrollTo();shot("$theme-$language-monthly-review")
            tap("monthly-preview-suggestions")
            ui.waitUntil(15000){!vm.busy.value&&ui.onAllNodesWithTag("command-step-budget").fetchSemanticsNodes().isNotEmpty()}
            runBlocking{assertTrue(r.commitBudget(r.previewBudget(book,"2026-11",null,Money(Currency.JPY,11000))))}
            haptics.clear();tap("command-confirm")
            ui.waitUntil(15000){!vm.busy.value&&haptics.calls.isNotEmpty()}
            assertEquals(listOf(Haptic.Warning),haptics.calls.map{it.second});assertNull(vm.error.value)
            assertEquals("PENDING",runBlocking{cloud.commands.plan(row.planId).status})
            haptics.clear();tap("monthly-preview-suggestions")
            ui.waitUntil(15000){!vm.busy.value&&ui.onAllNodesWithTag("command-step-budget").fetchSemanticsNodes().isNotEmpty()}
            assertTrue(haptics.calls.isEmpty())
            tap("command-confirm");ui.waitUntil(15000){!vm.busy.value&&runBlocking{cloud.commands.plan(row.planId).status=="EXECUTED"}}
            ui.runOnIdle{vm.navigate("monthly-history")}
            ui.waitUntil(15000){ui.onAllNodesWithTag("monthly-history-2026-10").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("monthly-history-2026-10").performScrollTo();shot("$theme-$language-monthly-history")
            val answer=runBlocking {
                val p=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),book,cloud.commands.registry.catalogDigest,r.commandExports(book,RecordScope()).context.contextDigest,if(ja)"10月の純支出は1,200円です。収入5,000円から差し引くと3,800円残ります。"else"10月净消费为1,200日元。收入5,000日元，收支结余为3,800日元。",steps=emptyList())
                cloud.commands.receive(commandClaim(p,resultId="answer-$theme-$language"),"https://example.test",p.context_digest)
            }
            ui.runOnIdle{vm.openCommandPlan(answer.planId)}
            ui.waitUntil(15000){!vm.busy.value&&ui.onAllNodesWithTag("command-answer").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("command-confirm").assertDoesNotExist();ui.onNodeWithTag("command-repreview").assertDoesNotExist()
            ui.onNodeWithTag("command-answer").performScrollTo();shot("$theme-$language-answer")
            ui.runOnIdle{vm.navigate("command-history")};tap("command-open-${answer.planId}")
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-answer").fetchSemanticsNodes().isNotEmpty()}
        }
    }

    @Test fun submitReceiveReviewCheckConfirmAndHistory() {
        for((theme,language) in testLooks(this)) {
            val (book,bank)=runBlocking {
                val b=r.createBook("办理 $theme $language",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(b)!!.copy(initialized=true))
                val a=r.saveAccount(b,"扣款口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-11-01")
                vm.preferences.select(b);b to a
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.navigate("command-submit")}
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-request").fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
            ui.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("command-request"))).performScrollTo().performTextReplacement("根据截图建信用卡、规则和期初预测")
            ui.settleKeyboard()
            ui.onNodeWithTag("command-upload-summary").performScrollTo();shot("$theme-$language-submit")
            ui.waitUntil(15000){ui.onAllNodes(hasTestTag("command-submit") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
            tap("command-submit")
            ui.waitUntil(15000){vm.route.value=="cloud"&&!vm.busy.value}
            val row=runBlocking {
                val task=cloud.tasks(book).first().single().task
                taskDirectories+=File(context.filesDir,"cloud/${task.localId}")
                assertEquals("general",task.type);assertEquals("command",task.purpose)
                val transfers=db.cloudDao().transfers(task.localId)
                assertEquals(setOf("yohaku-command-protocol-v1.md","yohaku-capabilities-v1.json","yohaku-command-plan-v1.schema.json","yohaku-ledger-context-v1.json"),transfers.map{it.name}.toSet())
                assertEquals(cloud.commands.registry.planSchema(),commandJson.parseToJsonElement(File(transfers.single{it.name=="yohaku-command-plan-v1.schema.json"}.path).readText()))
                val exported=commandJson.decodeFromString<LedgerContextExport>(File(transfers.single{it.name=="yohaku-ledger-context-v1.json"}.path).readText())
                val plan=commandCardPlan(book,bank,cloud.commands.registry.catalogDigest,exported.contextDigest).withCommandCreditLimit()
                val claim=commandClaim(plan,localId=task.localId)
                val remote=CloudTask(claim.taskId,"general","ready",1,listOf(CloudFile("result-file","result","result.json",claim.text.toByteArray().size.toLong(),claim.sha256)),
                    listOf(CloudResult(claim.resultId,1,1,"result-file","ready",false,CloudValidation(emptyList(),emptyList()))),emptyList())
                db.cloudDao().updateTask(task.copy(taskId=claim.taskId,remoteStatus="ready",stage="SUBMITTED",inputRevision=1,remoteJson=cloudJson.encodeToString(remote)))
                // Fixed cloud result through the production receiving entry, with no website/network.
                cloud.receiveCommand(claim)
            }
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            ui.waitUntil(20000){!vm.busy.value&&ui.onAllNodesWithTag("command-step-forecast").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("command-net").performScrollTo();shot("$theme-$language-preview")
            val model=runBlocking{cloud.commands.confirmation(cloud.commands.plan(row.planId))!!}
            assertTrue(model.requirements.any{it.kind==ConfirmationKind.USER_FACT})
            assertTrue(model.requirements.none{it.kind==ConfirmationKind.RISK})
            assertChecksLeft(language,model.requirements.count{it.kind!=ConfirmationKind.INFORMATION})
            model.requirements.filter{it.kind!=ConfirmationKind.INFORMATION}.indices.forEach{tap("command-check-$it")}
            shot("$theme-$language-checks")
            haptics.clear();tap("command-confirm")
            ui.waitUntil(15000){!vm.busy.value&&haptics.calls.isNotEmpty()}
            assertEquals(listOf(Haptic.Done),haptics.calls.map{it.second})
            runBlocking {
                assertEquals("EXECUTED",cloud.commands.plan(row.planId).status)
                assertEquals(30000L,db.financialDao().graph(book).first()!!.bills.single().totalMinor)
                assertEquals(1,db.cloudDao().pendingAcks().count{it.localId==row.localId&&it.status=="imported"})
                ackSchedules.set(0)
                val restarted=CloudRepository(context,r,credentials,apiFactory=::api,scheduleTransfer={},scheduleAcknowledgements={ackSchedules.incrementAndGet();Unit},commandReferenceSnapshot={emptyList()},commandPreferences=testPreferences.preferences)
                restarted.resumePending()
                assertTrue(ackSchedules.get()>0)
                assertFalse(restarted.sendPendingAcks())
                assertTrue(db.cloudDao().pendingAcks().none{it.localId==row.localId})
                assertTrue(sentAcks.any{commandJson.parseToJsonElement(it).jsonObject["status"]?.jsonPrimitive?.content=="imported"})
            }
            ui.runOnIdle{vm.navigate("command-history")}
            ui.waitUntil(10000){ui.onAllNodesWithTag("command-open-${row.planId}").fetchSemanticsNodes().isNotEmpty()}
            shot("$theme-$language-history")
            tap("command-open-${row.planId}");tap("command-undo-${row.planId}")
            ui.waitUntil(20000){!vm.busy.value&&ui.onAllNodesWithTag("command-undo-removals").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("command-undo-removals").performScrollTo()
            shot("$theme-$language-card-undo-preview")
            haptics.clear();tap("command-confirm")
            ui.waitUntil(15000){!vm.busy.value&&haptics.calls.isNotEmpty()}
            assertEquals(listOf(Haptic.Restored),haptics.calls.map{it.second})
            runBlocking<Unit>{assertEquals("UNDONE",cloud.commands.plan(row.planId).status);assertTrue(db.financialDao().graph(book).first()!!.plans.isEmpty())}
            ui.runOnIdle{vm.navigate("command-history")}
            ui.waitUntil(10000){ui.onAllNodes(hasText(if(language=="ja")"取消済み"else"已撤销",substring=true) and (hasTestTag("command-open-${row.planId}") or hasAnyAncestor(hasTestTag("command-open-${row.planId}")))).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("command-open-${row.planId}").performScrollTo()
            shot("$theme-$language-card-undo-history")
        }
    }
    @Test fun undoPreviewConfirmAndHistory() {
        for((theme,language) in testLooks(this)) {
            val (book,row)=runBlocking {
                val b=r.createBook("撤销 $theme $language",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(b)!!.copy(initialized=true))
                val bank=r.saveAccount(b,"生活口座",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-11-01")
                val old=r.saveCategory(b,"日常 / 日々",EntryKind.EXPENSE,null)
                val next=r.saveCategory(b,"咖啡 / コーヒー",EntryKind.EXPENSE,null)
                repeat(20){r.saveEntry(b,EntryDraft(accountId=bank,categoryId=old,amount="500",date="2026-11-01",merchant="珈琲店 $it"))}
                val plan=commandCardPlan(b,bank,cloud.commands.registry.catalogDigest,r.commandExports(b,RecordScope()).context.contextDigest).copy(
                    message=if(language=="ja")"コーヒーの記録をまとめて分類"else"批量调整咖啡记录分类",
                    steps=listOf(CommandStep("recat","entry.update",1,encoded(EntryUpdateInput(EntryTargets(select=EntrySelector(category=old)),EntryCategorySet(next))).jsonObject)))
                val received=cloud.commands.receive(commandClaim(plan,"undo-$theme-$language",localId="undo-$theme-$language"),"https://example.test",plan.context_digest)
                val model=cloud.commands.preview(received.planId);cloud.commands.confirm(received.planId,commandChecks(model))
                vm.preferences.select(b);b to received
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            tap("command-undo-${row.planId}")
            ui.waitUntil(20000){!vm.busy.value&&vm.commandPlanId.value!=row.planId&&ui.onAllNodesWithTag("command-step-restore_objects").fetchSemanticsNodes().isNotEmpty()}
            openSteps("restore_objects")
            ui.onNodeWithTag("command-category-restoration").performScrollTo()
            ui.onNodeWithText(if(language=="ja")"20 件のカテゴリを元に戻します"else"20 笔记录将恢复分类").assertIsDisplayed()
            val inSummary=hasAnyAncestor(hasTestTag("command-category-restoration"))
            ui.onAllNodes(hasText("珈琲店",substring=true) and inSummary).assertCountEquals(3)
            ui.onAllNodes(hasText("咖啡 / コーヒー") and inSummary).assertCountEquals(3)
            ui.onAllNodes(hasText("日常 / 日々") and inSummary).assertCountEquals(3)
            shot("$theme-$language-undo-preview")
            tap("command-confirm")
            ui.waitUntil(15000){!vm.busy.value}
            runBlocking<Unit> {
                val original=cloud.commands.plan(row.planId)
                assertEquals("UNDONE",original.status);assertNotNull(original.undoneAt)
                assertEquals("EXECUTED",cloud.commands.plan(vm.commandPlanId.value!!).status)
                assertEquals(20,r.snapshot(r.dao.book(book)!!).first().events.count{event->
                    r.dao.category(book,event.categoryId!!)!!.name=="日常 / 日々"
                })
            }
            ui.runOnIdle{vm.navigate("command-history")}
            ui.waitUntil(10000){ui.onAllNodesWithTag("command-open-${row.planId}").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("command-open-${row.planId}").performScrollTo()
            ui.onAllNodes(hasText(if(language=="ja")"取消済み"else"已撤销",substring=true) and (hasTestTag("command-open-${row.planId}") or hasAnyAncestor(hasTestTag("command-open-${row.planId}")))).onFirst().assertExists()
            ui.onNodeWithText(if(language=="ja")"「コーヒーの記録をまとめて分類」を取り消す"else"撤销「批量调整咖啡记录分类」").assertExists()
            ui.onNodeWithTag("command-undo-${row.planId}").assertDoesNotExist()
            shot("$theme-$language-undo-history")
        }
    }

    @Test fun ledgerCombinationPreviewAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val row=runBlocking {
                val book=r.createBook("日常の帳簿",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(book)!!.copy(initialized=true))
                val account=r.saveAccount(book,"钱包・お財布",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-11-01")
                vm.preferences.select(book)
                fun step(id:String,name:String,input:String)=CommandStep(id,name,1,commandJson.parseToJsonElement(input).jsonObject)
                val plan=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),book,cloud.commands.registry.catalogDigest,r.commandExports(book,RecordScope()).context.contextDigest,
                    message=if(language=="ja")"日常の記録をまとめて作成"else"整理日常账本",steps=listOf(
                        step("category","category.save","""{"name":"午餐・ランチ","kind":"EXPENSE","favorite":true}"""),
                        step("merchant","merchant.save","""{"name":"駅前カフェ","note":"车站旁・駅のそば"}"""),
                        step("entry","entry.create","""{"account":"$account","category":{"ref":"category","output":"category"},"merchantId":{"ref":"merchant","output":"merchant"},"merchant":"駅前カフェ","amount":{"currency":"JPY","minor":900},"note":"午餐・ランチ"}""")))
                cloud.commands.receive(commandClaim(plan),"https://example.test",plan.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==row.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-step-entry").fetchSemanticsNodes().isNotEmpty()}
            openSteps("merchant","entry")
            alignCommandStep("command-step-merchant")
            ui.onNodeWithText(if(language=="ja")"お店の整理範囲"else"商户整理范围").assertExists()
            shot("$theme-$language-merchant-scope-preview")
            ui.onNodeWithTag("command-step-entry").performScrollTo()
            shot("$theme-$language-ledger-preview")
            ui.onNodeWithTag("command-details-entry").performScrollTo().performClick()
            ui.waitForIdle()
            // The detail uses the same theme-specific RecordFacts layout and translated labels.
            ui.onAllNodesWithText(if(language=="ja")"記録"else"记录",substring=true).onFirst().assertExists()
            ui.runOnIdle{vm.navigate("home")}
        }
    }

    @Test fun merchantOriginalNamePreviewAcrossLooks() {
        for((theme,language) in testLooks(this))for(assign in listOf(false,true)) {
            val row=runBlocking {
                val book=r.createBook("日常の帳簿",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(book)!!.copy(initialized=true))
                val account=r.saveAccount(book,"钱包・お財布",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-11-01")
                val category=r.saveCategory(book,"咖啡・コーヒー",EntryKind.EXPENSE,null)
                val raw=r.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="900",date="2026-11-02",merchant="駅前珈琲",capturedPlace=CapturedPlace(35.0,139.0,5.0)))
                val trash=r.saveEntry(book,EntryDraft(accountId=account,categoryId=category,amount="800",date="2026-11-02",merchant="駅前珈琲"))
                r.dao.putEvent(r.dao.event(book,trash)!!.copy(deletedAt=r.clock.millis()))
                r.saveRefund(book,RefundInput(raw,Money(Currency.JPY,100),account,Money(Currency.JPY,100),Money(Currency.JPY,100),"2026-11-02",true))
                r.saveTemplate(book,TemplateInput("Coffee",EntryKind.EXPENSE,category,account,Currency.JPY,merchant="駅前珈琲"))
                r.saveRecurrence(book,RecurrenceInput("Coffee",account,category,Money(Currency.JPY,100),null,false,RecurrenceFrequency.MONTHLY,"2026-11-02",merchant="駅前珈琲"))
                r.saveDraft(book,EntryDraft(merchant="駅前珈琲"))
                val target=if(assign)r.saveMerchant(book,"駅前カフェ",active=false)else null
                vm.preferences.select(book)
                val input=buildJsonObject{put("originalName","駅前珈琲");if(target==null)put("name","駅前カフェ")else put("targetMerchant",target)}
                val plan=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),book,cloud.commands.registry.catalogDigest,r.commandExports(book,RecordScope()).context.contextDigest,
                    message=if(language=="ja")"元の名前を整理"else"整理原名记录",steps=listOf(CommandStep("merchant","merchant.save",1,input)))
                cloud.commands.receive(commandClaim(plan),"https://example.test",plan.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==row.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            tap("command-step-merchant-toggle")
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-merchant-impact").fetchSemanticsNodes().isNotEmpty()}
            alignCommandStep("command-step-merchant")
            ui.onNodeWithText("駅前珈琲 → 駅前カフェ").assertExists()
            ui.onNodeWithText(if(language=="ja")"未整理の位置：1"else"待整理位置：1").assertExists()
            ui.onAllNodes(hasText("：0",substring=true) and hasAnyAncestor(hasTestTag("command-merchant-impact"))).assertCountEquals(0)
            shot("$theme-$language-merchant-original-${if(assign)"assign"else"create"}")
            ui.runOnIdle{vm.navigate("home")}
        }
    }

    @Test fun financeCombinationPreviewAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val row=runBlocking {
                val b=r.createBook("金融组合・金融プラン",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(b)!!.copy(initialized=true))
                val bank=r.saveAccount(b,"银行・銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,300000),"2026-11-01")
                vm.preferences.select(b)
                val p=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),b,cloud.commands.registry.catalogDigest,r.commandExports(b,RecordScope()).context.contextDigest,
                    message=if(language=="ja")"2枚のカードの分割と残高プールを確認してください。返済先で確認した事実だけをチェックしてください。"else"请核对两张卡的分期和余额池，只勾选你已在平台核实的事实。",steps=commandFinanceSteps(bank).let{base->
                        base.take(4)+base[3].copy(id="poolRuleV2",input=commandJson.parseToJsonElement(base[3].input.toString().replace("5000","6000")).jsonObject)+base.drop(4)+
                            CommandStep("payment","financialPool.changePayment",1,commandJson.parseToJsonElement("""{"input":{"planId":{"ref":"pool","output":"prediction"},"effectiveDate":"2026-11-02","setting":{"fromPaymentDate":"2026-12-10","method":"FIXED_PRINCIPAL","paymentMinor":7000},"feeMinor":0},"appliedAt":"2026-11-02T00:00:00Z"}""").jsonObject)
                    })
                cloud.commands.receive(commandClaim(p,resultId=p.plan_id,localId=p.plan_id),"https://example.test",p.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==row.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-step-pool").fetchSemanticsNodes().isNotEmpty()}
            assertChecksLeft(language,3)
            ui.onNodeWithTag("command-check-0").performScrollTo().assertIsDisplayed()
            // Screenshot intentionally includes the concrete account/amount/date declarations.
            shot("$theme-$language-finance-preview")
            tap("command-check-0");assertChecksLeft(language,2)
            tap("command-check-1");assertChecksLeft(language,1)
            tap("command-check-2");ui.onAllNodes(hasText(if(language=="ja")"件の確認が必要"else"还需确认",substring=true)).assertCountEquals(0)
            openSteps("pool","poolRuleV2","payment")
            val firstPeriod=if(language=="ja")"第1回"else"第1期"
            val splitBill="分期卡・分割カード · 两期分期・2回分割 · ${firstPeriod} · 2026-12-10"
            val poolBill="循环卡・リボカード · 共同余额池・共通残高プール · ${firstPeriod} · 2026-12-10"
            alignCommandStep("command-step-pool")
            ui.onNode(hasText("2026-12-10 · ¥6,000") and hasAnyAncestor(hasTestTag("command-step-pool"))).assertIsDisplayed()
            shot("$theme-$language-finance-pool")
            tap("command-details-pool")
            ui.onNode(hasText((if(language=="ja")"各回の支払"else"逐期付款")+" · "+poolBill) and hasAnyAncestor(hasTestTag("sheet-scroll"))).performScrollTo().assertIsDisplayed()
            tap("sheet-close")
            ui.onNode(hasTestTag("finance-rule-diff-revolving.paymentMinor") and hasAnyAncestor(hasTestTag("command-step-poolRuleV2"))).performScrollTo().assert(hasAnyDescendant(hasText("¥5,000 → ¥6,000")))
            alignCommandStep("command-step-poolRuleV2")
            shot("$theme-$language-cloud-rule-new-version-diff")
            ui.onNode(hasText("2026-12-10 · ¥6,000 → 2026-12-10 · ¥7,000") and hasAnyAncestor(hasTestTag("command-step-payment"))).assertExists()
            ui.onNode(hasTestTag("finance-comparison-changes-only") and hasAnyAncestor(hasTestTag("command-step-payment"))).assertDoesNotExist()
            ui.onNodeWithTag("command-payment-through")
                .assert(hasAnyDescendant(hasText(if(language=="ja")"2026-12-10 までの支払累計"else "截至 2026-12-10 的累计扣款")))
                .assert(hasAnyDescendant(hasText(if(language=="ja")"増える ¥1,000"else "多付 ¥1,000")))
            alignCommandStep("command-finance-comparison")
            ui.onNode(hasTestTag("finance-comparison-row-2026-12-10") and hasAnyAncestor(hasTestTag("command-step-payment"))).assertIsDisplayed()
            shot("$theme-$language-cloud-comparison-changed-dates")
            for(label in listOf(splitBill,poolBill))ui.onAllNodes(hasText(label,substring=true) and hasAnyAncestor(hasTestTag("command-net"))).assertCountEquals(1)
            ui.onNode(hasText(splitBill,substring=true) and hasAnyAncestor(hasTestTag("command-net"))).performScrollTo()
            shot("$theme-$language-finance-net")
            ui.runOnIdle{vm.navigate("home")}
        }
    }


    @Test fun batchUndoAndLimitRelationshipsUseArchivedFinancialFactsAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val row=runBlocking {
                val x=batchHistoryFixture(r,theme,language)
                val group=r.commitBatchRevolving(r.previewBatchRevolving(x.book,BatchRevolvingInput(x.card,"2026-12-10",x.sources,16400,x.pool,"2026-11-02",0)),"2026-11-02T01:59:42.123456789Z",true)!!
                val limitSteps=CreditLimitSharing.entries.mapIndexed{index,sharing->
                    val input=CreditLimitInput(x.card,100000,80000L.takeIf{sharing==CreditLimitSharing.SEPARATE_CAPS},60000L.takeIf{sharing==CreditLimitSharing.SEPARATE_CAPS},sharing,70000L.takeIf{sharing==CreditLimitSharing.SHARED_SUBPOOL},"2026-11-02","2026-11-02",16400,0L.takeIf{sharing!=CreditLimitSharing.TOTAL_ONLY},0L.takeIf{sharing!=CreditLimitSharing.TOTAL_ONLY},LimitRecovery.MANUAL,CreditLimitUsageBasis.PRINCIPAL_ONLY,"Asia/Tokyo",CreditLimitUsageStart.TRANSACTION_DATE)
                    CommandStep("limits$index","creditLimit.save",1,commandJson.encodeToJsonElement(CreditLimitInput.serializer(),input).jsonObject)
                }
                val steps=listOf(CommandStep("undoConversion","financialBatchRevolving.undo",1,buildJsonObject{put("undoGroupId",group)}))+limitSteps+
                    CommandStep("observe","creditLimitObservation.record",1,buildJsonObject{put("accountId",x.card);put("scope","TOTAL");put("availableMinor",83600);put("observedAt","2026-11-02T02:30:47.123Z")})
                val plan=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),x.book,cloud.commands.registry.catalogDigest,r.commandExports(x.book,RecordScope()).context.contextDigest,steps=steps)
                vm.preferences.select(x.book)
                cloud.commands.receive(commandClaim(plan,resultId=plan.plan_id,localId=plan.plan_id),"https://example.test",plan.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==row.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            openSteps("undoConversion","observe",*CreditLimitSharing.entries.indices.map{"limits$it"}.toTypedArray())
            ui.waitUntil(15000){ui.onAllNodesWithTag("finance-batch-undo-summary").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("finance-batch-undo-summary").assert(hasAnyDescendant(hasText("Grocery · ¥6,800")))
            ui.onNodeWithTag("finance-batch-undo-summary").assert(hasAnyDescendant(hasText("Train · ¥9,600")))
            ui.onNodeWithTag("finance-batch-undo-summary").assert(hasAnyDescendant(hasText("¥16,400")))
            ui.onNode(SemanticsMatcher("restored payments"){it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.TestTag){""}.startsWith("finance-batch-restore-")}).performScrollTo().performClick();ui.waitForIdle()
            val restoredTops=listOf("Grocery","Train","Monthly").map{name->ui.onNode(hasText(name) and hasAnyAncestor(hasTestTag("finance-batch-undo-summary"))).getUnclippedBoundsInRoot().top.value}
            assertTrue(restoredTops.zipWithNext().all{(before,after)->before<after})
            alignCommandSection("finance-batch-undo-summary");shot("$theme-$language-cloud-batch-undo-summary")
            for((index,sharing) in CreditLimitSharing.entries.withIndex()) {
                val section="command-step-limits$index"
                ui.onNode(hasTestTag("finance-limit-relationship") and hasAnyAncestor(hasTestTag(section))).assertExists()
                if(sharing==CreditLimitSharing.TOTAL_ONLY)for(label in listOf(if(language=="ja")"└ 分割の上限"else"└ 分期上限",if(language=="ja")"└ リボの上限"else"└ 循环还款上限"))
                    ui.onAllNodes(hasText(label) and hasAnyAncestor(hasTestTag(section))).assertCountEquals(0)
                ui.onAllNodes(hasText("¥100,000",substring=true) and hasAnyAncestor(hasTestTag(section))).assertCountEquals(1)
                if(sharing==CreditLimitSharing.SHARED_SUBPOOL)for(amount in listOf("¥80,000","¥60,000"))
                    ui.onNode(hasText(amount+" → "+if(language=="ja")"削除済み"else"已移除") and hasAnyAncestor(hasTestTag(section))).assertExists()
                alignCommandSection(section);shot("$theme-$language-cloud-limit-${sharing.name.lowercase().replace('_','-')}")
            }
            alignCommandSection("command-step-observe");shot("$theme-$language-cloud-limit-observation-preview")
            ui.onNodeWithTag("command-step-observe").assert(hasAnyDescendant(hasText("2026年11月2日 02:30",substring=true)))
            assertChecksLeft(language,runBlocking{commandChecks(cloud.commands.confirmation(cloud.commands.plan(row.planId))!!)}.size)
            // Preview only: archival batch restoration has not changed live arrangements.
            assertEquals(2,runBlocking{db.financialDao().graph(row.bookId).first()!!.arrangements.size})
            ui.runOnIdle{vm.navigate("home")}
        }
    }

    @Test fun repaymentPreviewShowsCashClearingAndTargetsBeforeCompleteFactsAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val row=runBlocking {
                val b=r.createBook("还款预览・返済プレビュー",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(b)!!.copy(initialized=true))
                val bank=r.saveAccount(b,"银行・銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,300000),"2026-11-01")
                val card=r.saveAccount(b,"卡・カード",AccountType.CREDIT,Currency.JPY,Money(Currency.JPY,10000),"2026-11-01")
                val plan=r.commitManualFinancialPlan(r.previewManualFinancialPlan(b,ManualFinancialPlanInput(card,"本期・当期",com.yohaku.expensetracker.domain.finance.FinanceMode.SINGLE,listOf(KnownBillInput("2026-11-05",10000,10000,0,bank)),principalMinor=10000,opening=true)))!!
                val bill=db.financialDao().bills(b,plan).single().id
                fun step(id:String,command:String,extra:String)=CommandStep(id,command,1,commandJson.parseToJsonElement("""{"sourceAccountId":"$bank","debtAccountId":"$card","paid":{"currency":"JPY","minor":10000},"date":"2026-11-02","principal":{"currency":"JPY","minor":10000},"interest":{"currency":"JPY","minor":0},"fee":{"currency":"JPY","minor":0},"allocations":[{"billId":"$bill","principalMinor":10000,"interestMinor":0,"feeMinor":0}]$extra}""").jsonObject)
                val p=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),b,cloud.commands.registry.catalogDigest,r.commandExports(b,RecordScope()).context.contextDigest,
                    steps=listOf(step("pending","financialRepayment.save",""),step("cleared","financialRepayment.confirm", ""","eventId":{"ref":"pending","output":"entry"},"received":{"currency":"JPY","minor":10000},"clearingDate":"2026-11-02"""")))
                vm.preferences.select(b)
                cloud.commands.receive(commandClaim(p,resultId=p.plan_id,localId=p.plan_id),"https://example.test",p.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==row.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            openSteps("pending","cleared")
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-repayment-pending").fetchSemanticsNodes().isNotEmpty()}
            val pending="command-repayment-pending";val cleared="command-repayment-cleared"
            ui.onNodeWithTag(pending).assert(hasAnyDescendant(hasText(if(language=="ja")"実際の引落から計算"else"按实际扣款推算")))
            ui.onNodeWithTag(cleared).assert(hasAnyDescendant(hasText(if(language=="ja")"返済先が確定"else"平台已确认")))
            for(tag in listOf(pending,cleared)) {
                ui.onNodeWithTag(tag).assert(hasAnyDescendant(hasTestTag("command-repayment-headline") and hasText("银行・銀行",substring=true) and hasText("¥10,000",substring=true)))
                ui.onNodeWithTag(tag).assert(hasAnyDescendant(hasText(if(language=="ja")"元金 ¥10,000 · 利息 ¥0 · 手数料 ¥0"else"本金 ¥10,000 · 利息 ¥0 · 费用 ¥0")))
                ui.onNodeWithTag(tag).assert(hasAnyDescendant(hasText("本期・当期",substring=true)))
                alignCommandSection(tag.replace("command-repayment-","command-step-"));shot("$theme-$language-$tag")
            }
            assertChecksLeft(language,2)
            assertTrue(runBlocking{r.snapshot(r.dao.book(row.bookId)!!).first().events.isEmpty()})
            ui.runOnIdle{vm.navigate("home")}
        }
    }

    @Test fun planningCombinationPreviewAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val row=runBlocking {
                val b=r.createBook("旅行与日常・旅と日常",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(b)!!.copy(initialized=true))
                val a=r.saveAccount(b,"银行・銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,300000),"2026-11-01")
                val c=r.saveCategory(b,"餐饮・食事",EntryKind.EXPENSE,null)
                vm.preferences.select(b)
                fun step(id:String,name:String,input:String)=CommandStep(id,name,1,commandJson.parseToJsonElement(input).jsonObject)
                val p=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),b,cloud.commands.registry.catalogDigest,r.commandExports(b,RecordScope()).context.contextDigest,
                    message=if(language=="ja")"月予算と京都旅行の確保、定期支払と入金予定を確認してください。"else"请核对月预算、京都旅行预留、周期支出与预计收入。",steps=listOf(
                        step("month","budget.save","""{"month":"2026-11","amount":{"currency":"JPY","minor":120000}}"""),
                        step("mode","activity.setMode","""{"enabled":true}"""),
                        step("activity","activity.save","""{"name":"京都旅行","start":"2026-11-02","end":"2026-11-05","budget":{"currency":"JPY","minor":50000},"categoryBudgets":[{"category":"$c","amount":{"currency":"JPY","minor":20000}}]}"""),
                        step("reserve","activityReserve.save","""{"activity":{"ref":"activity","output":"activity"},"name":"旅馆・宿泊","date":"2026-11-02","amount":{"currency":"JPY","minor":12000}}"""),
                        step("friend","friend.save","""{"name":"小林"}"""),
                        step("participant","activityParticipant.add","""{"activity":{"ref":"activity","output":"activity"},"friend":{"ref":"friend","output":"friend"}}"""),
                        step("treat","activityTreat.save","""{"activity":{"ref":"activity","output":"activity"},"payer":{"ref":"friend","output":"friend"},"name":"晚餐・夕食","date":"2026-11-02","total":{"currency":"JPY","minor":6000},"base":{"currency":"JPY","minor":6000},"shares":[{"friend":null},{"friend":{"ref":"friend","output":"friend"}}]}"""),
                        step("rule","recurrence.save","""{"name":"订阅・サブスク","account":"$a","category":"$c","frequency":"MONTHLY","anchorDate":"2026-11-02","amount":{"currency":"JPY","minor":1000}}"""),
                        step("income","expectedIncome.save","""{"name":"工资・給与","amount":{"currency":"JPY","minor":250000},"date":"2026-11-25","account":"$a"}""")))
                cloud.commands.receive(commandClaim(p),"https://example.test",p.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==row.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-step-reserve").fetchSemanticsNodes().isNotEmpty()}
            openSteps("mode","reserve")
            ui.onNodeWithTag("command-step-mode").performScrollTo().assert(hasAnyDescendant(hasText(if(language=="ja")"はい"else"是")))
            shot("$theme-$language-planning-mode-preview")
            ui.onNodeWithTag("command-step-reserve").performScrollTo()
            ui.onAllNodesWithText(if(language=="ja")"シーンの残額"else"活动余量",substring=true).onFirst().assertExists()
            shot("$theme-$language-planning-preview")
            ui.onNodeWithTag("command-details-reserve").performScrollTo().performClick()
            ui.waitForIdle()
            ui.onAllNodesWithText(if(language=="ja")"確保額"else"预留",substring=true).onFirst().assertExists()
            ui.runOnIdle{vm.navigate("home")}
        }
    }

    private fun alignCommandSection(tag:String) {
        val section=ui.onNodeWithTag(tag)
        section.performScrollTo();ui.waitForIdle()
        val page=ui.onNodeWithTag("page-scroll")
        val offset=section.getUnclippedBoundsInRoot().top.value-page.getUnclippedBoundsInRoot().top.value-8f
        val density=context.resources.displayMetrics.density
        page.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy){it(0f,offset*density)}
        ui.waitForIdle()
    }

    @Test fun noActivityReplacementAndUndoAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val plan=runBlocking {
                val book=r.createBook("流水核对・明細照合",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(book)!!.copy(initialized=true))
                val bank=r.saveAccount(book,"青空銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,0),"2026-11-01")
                r.confirmNoActivity(book,bank,"2026-11-01","2026-11-01")
                vm.preferences.select(book)
                val directory=File(context.filesDir,"cloud/"+r.id());taskDirectories+=directory
                val source=uploadCommandRecords(r,directory,book,RecordScope("account",account=bank))
                val step=CommandStep("empty","statement.confirmNoActivity",1,buildJsonObject{
                    put("account",bank);put("from","2026-11-01");put("to","2026-11-02")
                })
                val input=CommandPlan("yohaku.command-plan",1,r.id(),book,cloud.commands.registry.catalogDigest,"a".repeat(64),steps=listOf(step))
                cloud.commands.receive(commandClaim(input,localId=source.localId),"https://example.test",input.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==plan.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(plan.planId)}
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-step-empty").fetchSemanticsNodes().isNotEmpty()}
            openSteps("empty")
            alignCommandSection("command-declaration-summary")
            shot("$theme-$language-no-activity-replace")
            assertChecksLeft(language,1)
            tap("command-check-0");shot("$theme-$language-no-activity-check")
            tap("command-confirm");tap("command-undo-"+plan.planId)
            ui.waitUntil(20000){!vm.busy.value&&ui.onAllNodesWithTag("command-step-restore_objects").fetchSemanticsNodes().isNotEmpty()}
            openSteps("restore_objects")
            alignCommandSection("command-declaration-summary")
            shot("$theme-$language-no-activity-undo")
            tap("command-confirm")
            ui.waitUntil(15000){runBlocking{cloud.commands.plan(plan.planId).status=="UNDONE"}}
        }
    }

    @Test fun followupPreviewAndStatusAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val row=runBlocking {
                val b=r.createBook("文件与偏好・ファイルと設定",Currency.JPY,theme,language,startDate="2026-11-01")
                r.updateBook(r.dao.book(b)!!.copy(initialized=true))
                val account=r.saveAccount(b,"银行・銀行",AccountType.BANK,Currency.JPY,Money(Currency.JPY,100000),"2026-11-01")
                val category=r.saveCategory(b,"日常・日々",EntryKind.EXPENSE,null)
                val entry=r.saveEntry(b,EntryDraft(accountId=account,categoryId=category,amount="950",date="2026-11-02",merchant="超市・スーパー"))
                vm.preferences.select(b);vm.preferences.setPhotoSaveOriginal(false)
                val local=java.util.UUID.randomUUID().toString();val directory=File(context.filesDir,"cloud/$local").apply{mkdirs()};taskDirectories+=directory
                db.cloudDao().insertTask(CloudTaskEntity(local,b,"general","文件",null,null,"https://example.test",local,"{}",createdAt=0,updatedAt=0,purpose="command"))
                db.cloudDao().insertTransfers(listOf(CloudTransferEntity(local,0,"receipt.jpg",File(directory,"source-0").path,3,sha256("abc"),"image/jpeg",fileId="uploaded-source",uploadedAt=0)))
                fun step(id:String,name:String,input:String)=CommandStep(id,name,1,commandJson.parseToJsonElement(input).jsonObject)
                val plan=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),b,cloud.commands.registry.catalogDigest,r.commandExports(b,RecordScope(),vm.preferences).context.contextDigest,
                    message=if(language=="ja")"写真の保存方法を変更し、補完する下書きと添付を用意します。"else"修改照片保存方式，准备待补完的草稿并附上源文件。",steps=listOf(
                        step("photo","preferences.photoStorage","""{"original":true}"""),
                        step("draft","entry.prepareDraft","""{"set":{"account":"$account","amount":{"currency":"JPY","minor":1200},"date":"2026-11-02","merchant":"超市・スーパー","note":"请补全分类・カテゴリを補完"}}"""),
                        step("attach","attachment.attachSource","""{"entry":"$entry","sourceName":"receipt.jpg"}""")))
                cloud.commands.receive(commandClaim(plan,localId=local),"https://example.test",plan.context_digest).also{cloud.commands.preview(it.planId)}
            }
            ui.waitUntil(15000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==row.bookId&&!vm.busy.value}
            ui.runOnIdle{vm.openCommandPlan(row.planId)}
            ui.waitUntil(15000){ui.onAllNodesWithTag("command-step-draft").fetchSemanticsNodes().isNotEmpty()}
            openSteps("photo","draft")
            ui.onNodeWithTag("command-mode-photo").assertTextEquals(if(language=="ja")"実行後に自動で行います"else"执行后自动进行")
            ui.onNodeWithTag("command-mode-draft").assertTextEquals(if(language=="ja")"実行後に端末で続けます"else"执行后由你在手机上继续")
            alignCommandSection("command-step-photo")
            ui.onNodeWithTag("command-mode-photo").assertIsDisplayed()
            ui.onNodeWithTag("command-mode-draft").assertIsDisplayed()
            shot("$theme-$language-followup-preview")
            ui.onNodeWithTag("command-step-draft").assert(hasAnyDescendant(hasText(if(language=="ja")"実行後に下書きを開き、ご自身で保存します"else"执行后打开草稿，由你保存")))
            ui.onNodeWithTag("command-draft-field-amount").assert(hasAnyDescendant(hasText(receiptCurrencyText("1200","JPY"))))
            ui.onNodeWithTag("command-draft-field-account").assert(hasAnyDescendant(hasText("银行・銀行")))
            ui.onNodeWithTag("command-draft-missing").assertTextEquals(if(language=="ja")"入力が必要：カテゴリ"else"待补：分类")
            ui.onNodeWithTag("command-draft-field-date").assert(hasAnyDescendant(hasText("2026-11-02")))
            ui.onNodeWithTag("command-draft-field-note").assert(hasAnyDescendant(hasText("请补全分类・カテゴリを補完")))
            // The sibling attachment belongs to an existing record, never to this new draft.
            ui.onNodeWithTag("command-draft-field-files").assertDoesNotExist()
            alignCommandSection("command-draft-preview-draft")
            shot("$theme-$language-followup-draft")
            tap("command-confirm")
            ui.waitUntil(15000){!vm.busy.value&&ui.onAllNodesWithTag("command-followup-retry-attach").fetchSemanticsNodes().isNotEmpty()}
            val effects=runBlocking{db.commandDao().planEffects(row.planId)}
            assertEquals(listOf("DONE","WAITING","RETRY"),effects.map{it.status})
            val undo=runBlocking{cloud.commands.undoAvailability(cloud.commands.plan(row.planId))}
            assertTrue(undo.zh.contains("步骤 2 · 准备待补完的记账草稿"))
            assertTrue(undo.ja.contains("ステップ 2 · 補完が必要な記録下書きを用意"))
            assertFalse(undo.zh.contains("步骤 draft"));assertFalse(undo.ja.contains("ステップ draft"))
            alignCommandSection("command-followup-status")
            val states=listOf("photo-PREFERENCE","draft-DRAFT","attach-ATTACHMENT")
            val labels=if(language=="ja")listOf("完了","操作待ち","失敗")else listOf("完成","等你操作","失败")
            for((state,label) in states.zip(labels))ui.onNodeWithTag("command-followup-state-$state").assertTextEquals(label).assertIsDisplayed()
            ui.onNodeWithTag("command-followup-retry-attach").assertIsEnabled().assertIsDisplayed()
            // Assert full visibility in one viewport BEFORE capturing; database status alone is insufficient.
            val viewport=ui.onNodeWithTag("page-scroll").getUnclippedBoundsInRoot()
            for(tag in states.map{"command-followup-state-$it"}+"command-followup-retry-attach") {
                val bounds=ui.onNodeWithTag(tag).getUnclippedBoundsInRoot()
                assertTrue("$theme/$language: $tag clipped above",bounds.top>=viewport.top)
                assertTrue("$theme/$language: $tag clipped below",bounds.bottom<=viewport.bottom)
            }
            shot("$theme-$language-followup-status")
            haptics.clear();tap("command-followup-retry-attach")
            ui.waitUntil(15000){!vm.busy.value&&haptics.calls.isNotEmpty()}
            assertEquals(listOf(Haptic.Error),haptics.calls.map{it.second});assertNull(vm.error.value)
            ui.runOnIdle{vm.navigate("home")}
        }
    }

}
