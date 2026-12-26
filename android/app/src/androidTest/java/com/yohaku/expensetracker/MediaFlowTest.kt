package com.yohaku.expensetracker

import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.yohaku.expensetracker.ui.features.scan.*
import com.yohaku.expensetracker.receipt.scan.ScanTemporaryFiles
import kotlinx.coroutines.*
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.db.*
import com.yohaku.expensetracker.data.cloud.*
import com.yohaku.expensetracker.data.command.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.flow.MutableStateFlow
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

@RunWith(AndroidJUnit4::class)
class MediaFlowTest {
    @get:Rule val ui=createAndroidComposeRule<ScanFlowTestActivity>()
    private lateinit var db:YohakuDatabase
    private lateinit var repo:LedgerRepository
    private lateinit var vm:AppViewModel
    private lateinit var root:File
    private val preferenceScope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private lateinit var preferenceFile:File
    private lateinit var prefs:AppPreferences
    private lateinit var cloud:CloudRepository
    private val sources=mutableListOf<StaticReceiptSource>()
    private var previousScanDirectories=emptySet<File>()
    private val scanRoot get()=File(instrumentation.targetContext.cacheDir,"receipt-capture")
    private fun scanDirectories()=scanRoot.listFiles().orEmpty().filter{it !in previousScanDirectories}
    private val instrumentation get()=InstrumentationRegistry.getInstrumentation()
    @Before fun open() {
        val service=instrumentation.uiAutomation.serviceInfo;service.flags=service.flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;instrumentation.uiAutomation.serviceInfo=service
        val context=instrumentation.targetContext
        root=File(File(context.filesDir,"attachments"),"ui-media-"+java.util.UUID.randomUUID()).apply{mkdirs()}
        db=Room.inMemoryDatabaseBuilder(context,YohakuDatabase::class.java).build();repo=LedgerRepository(db,mediaRoot=root)
        preferenceFile=File(context.cacheDir,"media-test-${java.util.UUID.randomUUID()}.preferences_pb")
        prefs=AppPreferences(context,PreferenceDataStoreFactory.create(scope=preferenceScope,produceFile={preferenceFile}))
        previousScanDirectories=scanRoot.listFiles().orEmpty().toSet()
        cloud=CloudRepository(context,repo,object:CloudCredentials {
            override val connection=MutableStateFlow<CloudConnectionInfo?>(null)
            override suspend fun credentials():CloudConnectionConfig?=null
            override suspend fun save(config:CloudConnectionConfig)=Unit
            override suspend fun markBound()=Unit
            override suspend fun markNeedsReconnect()=Unit
            override suspend fun clear()=Unit
        },scheduleTransfer={},scheduleAcknowledgements={},commandReferenceSnapshot={emptyList()},commandPreferences=prefs)
        vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock),cloud=cloud)
        ui.runOnIdle { ScanFlowTestActivity.content={
            ReceiptCameraHost(vm,scanFlow={ request,preferences,done,cancel ->
                ScanFlowHost(request,preferences,done,cancel,
                    sourceFactory={StaticReceiptSource(it,cameraPhoto,false,false).also(sources::add)},
                    permissionOverride=CameraPermission.GRANTED,
                    motionFactory={_,_->object:ScanMotionSource {
                        override fun start()=Unit
                        override fun isStill(nowMs:Long)=true
                        override fun close()=Unit
                    }})
            }){NativeApp(vm)}
        } }
    }
    /** The production flow uses the same static CameraX source substitute as stage 2/3. */
    private var cameraPhoto:ByteArray=byteArrayOf()
    private fun syntheticReceipt()=instrumentation.context.assets.open("receipt-scanner/flat.jpg").use{it.readBytes()}
    @After fun close(){
        ui.runOnIdle{ScanFlowTestActivity.content={};sources.forEach{it.close()}}
        vm.viewModelScope.cancel()
        runBlocking{withContext(scanReviewWorker){};preferenceScope.coroutineContext[Job]!!.cancelAndJoin()}
        db.close();root.deleteRecursively();preferenceFile.delete();scanDirectories().forEach(ScanTemporaryFiles::discard)
    }
    /** The receipt strip scrolls horizontally inside the vertically scrolling sheet; performScrollTo only scrolls the nearest scrollable parent. */
    private fun receiptAction(tag:String)=ui.onNodeWithTag("media-receipt-strip").performScrollTo().let{ui.onNodeWithTag(tag).performScrollTo()}
    private fun waitScan(tag:String) {
        ui.waitUntil(180_000){ui.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()||ui.onAllNodesWithTag("scan-review-error").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("scan-review-error").assertDoesNotExist()
        ui.onNodeWithTag(tag).assertIsDisplayed()
    }
    private fun shoot() {
        waitScan("scan-shutter")
        ui.waitUntil(30_000){ui.onAllNodes(hasTestTag("scan-shutter") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("scan-shutter").performClick()
    }
    private fun acceptScan():ByteArray {
        waitScan("scan-result")
        val result=scanDirectories().single{File(it,"automatic.jpg").isFile}.resolve("automatic.jpg").readBytes()
        ui.onNodeWithTag("scan-use").performClick()
        return result
    }
    /** Fail actual attachment writes without changing the scan cache or requiring a full disk. */
    private fun blockMediaStorage(book:String):()->Unit {
        val directory=File(root,book)
        val backup=File(root,"$book-blocked")
        val existed=directory.exists()
        if(existed)check(directory.renameTo(backup))
        directory.writeText("Not a directory")
        return { check(directory.delete());if(existed)check(backup.renameTo(directory)) }
    }
    private fun waitForFailedImport():File {
        ui.waitUntil(15000){vm.receiptScanImport.value?.status==ReceiptScanImportStatus.FAILED}
        ui.onNodeWithTag("scan-waiting-retry").assertIsDisplayed()
        return File(vm.receiptScanImport.value!!.path).also{assertTrue(it.isFile)}
    }
    private fun scanImportShot(name:String) {
        if(!visualEnabled())return
        ui.waitForIdle()
        val bitmap=instrumentation.uiAutomation.takeScreenshot()
        val folder=File(instrumentation.targetContext.filesDir,"verification/receipt-media").apply{mkdirs()}
        File(folder,"$name${InstrumentationRegistry.getArguments().getString("captureSuffix", "")}.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
    private fun nodes(root:AccessibilityNodeInfo?):List<AccessibilityNodeInfo> = if(root==null)emptyList()else listOf(root)+(0 until root.childCount).flatMap{nodes(root.getChild(it))}
    private fun systemNodes()=nodes(instrumentation.uiAutomation.rootInActiveWindow)
    private fun systemClick(text:String,long:Boolean=false,rootOnly:Boolean=false) {
        fun matches(node:AccessibilityNodeInfo):Boolean {
            if(!(node.text?.toString()?.equals(text,true)==true||node.contentDescription?.toString()?.equals(text,true)==true))return false
            if(!rootOnly)return true
            var parent=node.parent
            while(parent!=null){if(parent.viewIdResourceName?.endsWith("/roots_list")==true)return true;parent=parent.parent}
            return false
        }
        var previous=android.graphics.Rect();var stableSince=0L;var selected:AccessibilityNodeInfo?=null
        try{ui.waitUntil(15000){
            val node=systemNodes().firstOrNull(::matches)
            node?.refresh()
            val bounds=android.graphics.Rect();node?.getBoundsInScreen(bounds)
            val time=android.os.SystemClock.uptimeMillis()
            if(bounds!=previous){previous=android.graphics.Rect(bounds);stableSince=time}
            selected=node
            node!=null&&!bounds.isEmpty&&time-stableSince>=150
        }
        }catch(e:ComposeTimeoutException){
            val folder=File(instrumentation.targetContext.getExternalFilesDir(null),"phase-b-p13-system-failure").apply{mkdirs()}
            File(folder,"picker.txt").writeText("Missing: $text\n"+systemNodes().joinToString("\n"){it.text.toString()+" | "+it.contentDescription+" | "+it.viewIdResourceName})
            val bitmap=instrumentation.uiAutomation.takeScreenshot();File(folder,"picker.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle();throw e
        }
        val node=selected!!
        val bounds=android.graphics.Rect();node.getBoundsInScreen(bounds)
        println("System touch $text at $bounds")
        val command=if(long)"input swipe ${bounds.centerX()} ${bounds.centerY()} ${bounds.centerX()} ${bounds.centerY()} 650"else "input tap ${bounds.centerX()} ${bounds.centerY()}"
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use{it.readBytes()}
    }
    private fun pickFiles(names:List<String>) {
        ui.waitUntil(15000){systemNodes().any{it.packageName?.toString()?.contains("documentsui")==true}}
        if(systemNodes().none{it.text?.toString()==names.first()}) {
            val navigation=systemNodes().firstOrNull{it.contentDescription?.toString()?.contains("navigation",true)==true||it.contentDescription?.toString()?.contains("roots",true)==true||it.viewIdResourceName?.endsWith("/toolbar") == true&&it.isClickable}
            if(navigation!=null)navigation.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            else error("Document navigation missing: "+systemNodes().mapNotNull{it.text?.toString()?:it.contentDescription?.toString()}.joinToString())
            systemClick("Yohaku Verification Files",rootOnly=true)
        }
        ui.waitUntil(15000){systemNodes().any{it.text?.toString()==names.first()}}
        if(systemNodes().any{it.contentDescription?.toString()=="List view"})systemClick("List view")
        instrumentation.uiAutomation.waitForIdle(300,5000)
        systemClick(names.first(),long=names.size>1)
        if(names.size>1) {
            ui.waitUntil(15000){systemNodes().any{it.text?.toString()=="1 selected"}}
            names.drop(1).forEach{systemClick(it)}
            println("Picker selection: "+systemNodes().mapNotNull{it.text?.toString()?:it.contentDescription?.toString()}.joinToString())
            systemClick("Select")
        }
        ui.waitUntil(15000){systemNodes().none{it.packageName?.toString()?.contains("documentsui")==true}&&!vm.busy.value}
    }
    private fun tap(text:String) {
        ui.waitUntil(10000){ui.onAllNodes(hasText(text) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()&&!vm.busy.value}
        ui.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
    }
    private fun openFile(id:String) {
        ui.waitUntil(10000){!vm.busy.value&&android.view.inspector.WindowInspector.getGlobalWindowViews().size==2}
        val node=ui.onNodeWithTag("media-file-$id");node.performScrollTo();ui.waitForIdle()
        val density=instrumentation.targetContext.resources.displayMetrics.density
        val header=ui.onNode(hasTestTag("sheet-header") and hasAnyAncestor(hasAnyDescendant(hasTestTag("media-file-$id")))).getUnclippedBoundsInRoot().bottom.value
        val scroll=ui.onNode(hasTestTag("sheet-scroll") and hasAnyDescendant(hasTestTag("media-file-$id")))
        val top=node.getUnclippedBoundsInRoot().top.value
        if(top<header+8)scroll.performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-(header+8-top)*density)}
        ui.waitForIdle()
        val bottom=node.getUnclippedBoundsInRoot().bottom.value
        val viewport=scroll.getUnclippedBoundsInRoot().bottom.value
        if(bottom>viewport)scroll.performSemanticsAction(SemanticsActions.ScrollBy){it(0f,(bottom-viewport+8)*density)}
        ui.waitForIdle();node.performClick()
    }
    private fun closePreview()=ui.onNode(hasTestTag("sheet-close") and hasAnyAncestor(hasAnyDescendant(hasTestTag("media-preview-meta")))).performClick()
    private fun shot(name:String) {
        if (!visualEnabled()) return
        val scroll=ui.onNode(hasTestTag("sheet-scroll") and hasAnyDescendant(hasTestTag("media-preview-meta")))
        scroll.performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)};ui.waitForIdle()
        val file=File(instrumentation.targetContext.getExternalFilesDir(null),"phase-b-p13/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{ui.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG,100,it)}
    }
    private fun externalShot(name:String) {
        if (!visualEnabled()) return
        ui.waitUntil(10000){android.view.inspector.WindowInspector.getGlobalWindowViews().size==3}
        ui.onNode(hasTestTag("sheet-scroll") and hasAnyDescendant(hasTestTag("media-preview-meta"))).performSemanticsAction(SemanticsActions.ScrollBy){it(0f,-100000f)}
        ui.waitForIdle();instrumentation.uiAutomation.waitForIdle(400,5000)
        val bitmap=instrumentation.uiAutomation.takeScreenshot();val file=File(instrumentation.targetContext.getExternalFilesDir(null),"phase-b-p13-external/$name.png");file.parentFile!!.mkdirs()
        file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
    }
    @Test fun chooserAlwaysWrapsGetContentAndParsesMultipleOrSingleUris() {
        val context=instrumentation.targetContext
        val first=android.net.Uri.parse("content://test/one");val second=android.net.Uri.parse("content://test/two")
        for(mime in listOf("image/*","*/*")) {
            val contract=MediaPickerContract(mime,"选择应用 / アプリを選択")
            val chooser=contract.createIntent(context,Unit)
            assertEquals(android.content.Intent.ACTION_CHOOSER,chooser.action)
            @Suppress("DEPRECATION") val request=chooser.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
            assertEquals(android.content.Intent.ACTION_GET_CONTENT,request.action);assertEquals(mime,request.type)
            assertTrue(request.hasCategory(android.content.Intent.CATEGORY_OPENABLE));assertTrue(request.getBooleanExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE,false))
            val multiple=android.content.Intent().apply{clipData=android.content.ClipData.newRawUri("one",first).apply{addItem(android.content.ClipData.Item(second))}}
            assertEquals(listOf(first,second),contract.parseResult(android.app.Activity.RESULT_OK,multiple))
            assertEquals(listOf(first),contract.parseResult(android.app.Activity.RESULT_OK,android.content.Intent().setData(first)))
            assertTrue(contract.parseResult(android.app.Activity.RESULT_CANCELED,multiple).isEmpty())
        }
    }
    @Test fun photoDefaultToggleProgressAndBatchSummaryAcrossThemes() {
        val context=instrumentation.targetContext
        val previous=runBlocking{vm.preferences.photoSaveOriginal.first()}
        fun source(name:String,mime:String,bytes:ByteArray):android.net.Uri {
            val file=File(context.filesDir,"attachments/ui-source-$name").apply{writeBytes(bytes)}
            return androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",file,name).buildUpon().appendQueryParameter("mime",mime).build()
        }
        val png=java.io.ByteArrayOutputStream().also{out->Bitmap.createBitmap(40,20,Bitmap.Config.ARGB_8888).apply{eraseColor(android.graphics.Color.GREEN);compress(Bitmap.CompressFormat.PNG,100,out);recycle()}}.toByteArray()
        try {
            for((theme,language) in testLooks(this@MediaFlowTest)) {
                runBlocking{vm.preferences.setPhotoSaveOriginal(false)}
                val book=runBlocking {
                    val id=repo.createBook("照片 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
                    repo.saveAccount(id,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01");repo.saveCategory(id,"生活",EntryKind.EXPENSE,null);vm.preferences.select(id);id
                }
                ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value&&vm.photoSaveOriginal.value==false}
                ui.runOnIdle{vm.navigate("settings")}
                ui.onNodeWithTag("settings-photo-storage").performScrollTo().performClick()
                ui.onNodeWithTag("photo-storage-true").performScrollTo().performClick()
                ui.waitUntil(10000){vm.photoSaveOriginal.value==true&&!vm.busy.value}
                if(visualEnabled()) {
                    ui.waitForIdle();android.os.SystemClock.sleep(350) // Compose idleness does not wait for the dialog window fade.
                    val bitmap=instrumentation.uiAutomation.takeScreenshot();val folder=File(context.filesDir,"verification/media-import").apply{mkdirs()}
                    File(folder,"$theme-$language-setting.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
                }
                ui.onNodeWithTag("sheet-close").performClick()
                val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
                ui.runOnIdle{vm.startEntry(snapshot);vm.changeEntry(book,vm.entry.value!!.copy(categoryId=snapshot.categories.first().id));vm.navigate("entry")}
                ui.onNodeWithTag("entry-notes-toggle").performScrollTo().performClick()
                val toggle=ui.onNodeWithTag("media-preserve-original")
                toggle.performScrollTo().assertIsOn()
                ui.waitUntil(10000){!vm.busy.value}
                val image=source("photo.png","image/png",png)
                ui.runOnIdle{vm.importFiles(context,book,listOf(image),true)}
                ui.waitUntil(10000){!vm.busy.value&&vm.entry.value?.receiptFileIds?.size==1}
                val original=runBlocking{repo.dao.file(book,vm.entry.value!!.receiptFileIds.single())!!}
                assertArrayEquals(png,repo.mediaFile(original).readBytes())
                toggle.performScrollTo().performClick().assertIsOff()
                assertTrue(runBlocking{vm.preferences.photoSaveOriginal.first()})
                val bad=source("broken.png","image/png",byteArrayOf(1,2,3))
                val missing=source("missing.txt","text/plain",byteArrayOf(0));File(context.filesDir,"attachments/ui-source-missing.txt").delete()
                runBlocking{repo.mediaWrites.lock()}
                try {
                    ui.runOnIdle{vm.importFiles(context,book,listOf(image,missing,bad,image),false)}
                    ui.waitUntil(10000){vm.mediaImportProgress.value?.current==1}
                    ui.onNodeWithTag("media-import-progress").performScrollTo().assertTextEquals(if(language=="ja")"取り込み中 1/4"else"正在导入 1/4")
                    if(visualEnabled()) {
                        val bitmap=instrumentation.uiAutomation.takeScreenshot();val folder=File(context.filesDir,"verification/media-import").apply{mkdirs()}
                        File(folder,"$theme-$language-progress.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
                    }
                }finally{repo.mediaWrites.unlock()}
                ui.waitUntil(15000){!vm.busy.value&&vm.entry.value?.attachmentIds?.size==3}
                val files=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}.files.filter{it.id in vm.entry.value!!.attachmentIds}
                assertEquals(2,files.count{it.mime=="image/jpeg"});assertEquals(1,files.count{it.mime=="image/png"})
                val notice=vm.notice.value!!;assertTrue(notice.zh.contains("已导入 3 个文件"));assertTrue(notice.zh.contains("1 张图片无法优化"));assertTrue(notice.zh.contains("失败 1 个"))
                ui.onNodeWithText(if(language=="ja")notice.ja else notice.zh).assertExists()
                assertNull(vm.mediaImportProgress.value)
                ui.runOnIdle{vm.leaveEntry(book,false,"home")};ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            }
        }finally{runBlocking{vm.preferences.setPhotoSaveOriginal(previous)};listOf("photo.png","broken.png","missing.txt").forEach{File(context.filesDir,"attachments/ui-source-$it").delete()}}
    }
    private fun startMediaDraft(theme:String="magazine",language:String="zh"):String {
        val book=runBlocking {
            val id=repo.createBook("小票 $theme $language",Currency.JPY,theme,language)
            repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
            repo.saveAccount(id,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
            repo.saveCategory(id,"生活",EntryKind.EXPENSE,null);prefs.select(id);id
        }
        ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book&&!vm.busy.value&&vm.photoSaveOriginal.value!=null}
        val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
        ui.runOnIdle{vm.startEntry(snapshot);vm.changeEntry(book,vm.entry.value!!.copy(categoryId=snapshot.categories.first().id,amount="100",merchant="扫描测试"));vm.navigate("entry")}
        ui.waitUntil(10000){!vm.busy.value}
        return book
    }
    @Test fun cameraCapturesOneReceiptThroughImportAndRemovesTemporaryFile() {
        cameraPhoto=syntheticReceipt()
        val book=startMediaDraft()
        ui.runOnIdle{vm.setMediaImportOption(vm.entry.value!!.mediaSession,true)}
        ui.onNodeWithTag("media-take-receipt").performScrollTo().performClick()
        shoot();val processed=acceptScan()
        ui.waitUntil(15000){!vm.busy.value&&vm.entry.value?.receiptFileIds?.size==1}
        val stored=runBlocking{repo.dao.file(book,vm.entry.value!!.receiptFileIds.single())!!}
        assertEquals("image/jpeg",stored.mime);assertArrayEquals(processed,repo.mediaFile(stored).readBytes())
        assertFalse(cameraPhoto.contentEquals(processed));assertTrue(scanDirectories().isEmpty())
        ui.onNodeWithTag("media-take-receipt").performScrollTo().performClick()
        waitScan("scan-camera");ui.onNodeWithTag("scan-back").performClick()
        ui.waitUntil{!vm.busy.value};assertEquals(1,vm.entry.value!!.receiptFileIds.size);assertTrue(scanDirectories().isEmpty())
    }
    @Test fun failedCameraImportRetainsPhotoAndRecreationDoesNotDuplicateRetryAcrossLooks() {
        cameraPhoto=syntheticReceipt()
        runBlocking{prefs.setScanAutoProcess(false)}
        for((theme,language) in testLooks(this)) {
            val book=startMediaDraft(theme,language)
            ui.runOnIdle{vm.setMediaImportOption(vm.entry.value!!.mediaSession,true)}
            val unblock=blockMediaStorage(book)
            val photo:File
            try {
                ui.onNodeWithTag("media-take-receipt").performScrollTo().performClick();shoot()
                photo=waitForFailedImport()
                assertArrayEquals(cameraPhoto,photo.readBytes())
                assertTrue(vm.entry.value!!.receiptFileIds.isEmpty())
                assertTrue(runBlocking{repo.snapshot(repo.dao.book(book)!!).first().files.isEmpty()})
                ui.activityRule.scenario.recreate()
                assertEquals(photo,waitForFailedImport())
                scanImportShot("$theme-$language-scan-import-failed")
            } finally {unblock()}
            // Hold real repository I/O while recreating the Activity during the retry.
            runBlocking{repo.mediaWrites.lock()}
            try {
                ui.onNodeWithTag("scan-waiting-retry").performClick()
                ui.waitUntil{vm.receiptScanImport.value?.status==ReceiptScanImportStatus.IMPORTING}
                assertArrayEquals(cameraPhoto,photo.readBytes())
                ui.activityRule.scenario.recreate()
                ui.onNodeWithTag("scan-review-waiting").assertIsDisplayed()
                ui.onNodeWithTag("scan-waiting-cancel").assertIsNotEnabled()
                scanImportShot("$theme-$language-scan-import-pending")
            } finally {repo.mediaWrites.unlock()}
            ui.waitUntil(15000){!vm.busy.value&&vm.entry.value?.receiptFileIds?.size==1}
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,saved.files.size)
            assertArrayEquals(cameraPhoto,repo.mediaFile(saved.files.single()).readBytes())
            assertFalse(photo.parentFile!!.exists());assertTrue(scanDirectories().isEmpty())
            ui.runOnIdle{vm.leaveEntry(book,false,"home")};ui.waitUntil{vm.entry.value==null&&!vm.busy.value}
        }
    }
    @Test fun unprocessedCameraOriginalFollowsBothStorageOptions() {
        cameraPhoto=java.io.ByteArrayOutputStream().also{out->Bitmap.createBitmap(2400,4800,Bitmap.Config.ARGB_8888).apply{eraseColor(android.graphics.Color.WHITE);compress(Bitmap.CompressFormat.JPEG,95,out);recycle()}}.toByteArray()
        runBlocking{prefs.setScanAutoProcess(false)}
        val book=startMediaDraft()
        for((index,original) in listOf(false,true).withIndex()) {
            ui.runOnIdle{vm.setMediaImportOption(vm.entry.value!!.mediaSession,original)}
            ui.onNodeWithTag("media-take-receipt").performScrollTo().performClick();shoot()
            ui.waitUntil(15000){!vm.busy.value&&vm.entry.value?.receiptFileIds?.size==index+1}
            ui.onNodeWithTag("scan-review").assertDoesNotExist()
            val stored=runBlocking{repo.dao.file(book,vm.entry.value!!.receiptFileIds[index])!!}
            val file=repo.mediaFile(stored)
            if(original)assertArrayEquals(cameraPhoto,file.readBytes())else {
                val size=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}.also{android.graphics.BitmapFactory.decodeFile(file.path,it)}
                assertEquals(2000,minOf(size.outWidth,size.outHeight));assertFalse(cameraPhoto.contentEquals(file.readBytes()))
            }
            assertTrue(scanDirectories().isEmpty())
        }
    }
    @Test fun processingReplacesImageAtItsPositionAndSavingCreatesNewRevision() {
        val book=startMediaDraft();val draft=vm.entry.value!!
        val bytes=syntheticReceipt()
        val ids=runBlocking{(1..3).map{repo.importMedia(book,draft.mediaSession,"album-$it.jpg","image/jpeg",true,true){bytes.inputStream()}.id}}
        ui.runOnIdle{vm.changeEntry(book,vm.entry.value!!.copy(receiptFileIds=ids))}
        ui.waitUntil{!vm.busy.value}
        ui.entryAction("entry-save-button").performClick()
        ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
        val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()};val event=saved.events.single()
        ui.runOnIdle{vm.editEntry(saved,event)};ui.waitUntil{!vm.busy.value}
        runBlocking{prefs.setScanAutoProcess(false)} // Explicit processing must still open review.
        ui.runOnIdle{vm.setMediaImportOption(vm.entry.value!!.mediaSession,true)}
        receiptAction("media-receipt-${ids[0]}").performClick()
        ui.onNodeWithTag("media-image-next").performScrollTo().performClick()
        ui.onNodeWithTag("media-receipt-process-${ids[1]}").assertIsDisplayed().performClick()
        waitScan("scan-result");assertTrue(vm.busy.value)
        ui.activityRule.scenario.recreate();waitScan("scan-result")
        val unblock=blockMediaStorage(book)
        val processed:ByteArray
        val retained:File
        try {
            processed=acceptScan()
            retained=waitForFailedImport()
            assertArrayEquals(processed,retained.readBytes())
            assertEquals(ids,vm.entry.value!!.receiptFileIds)
            assertTrue(File(retained.parentFile,"original.jpg").isFile)
        } finally {unblock()}
        ui.onNodeWithTag("scan-waiting-retry").performClick()
        ui.waitUntil(10000){!vm.busy.value&&vm.entry.value?.receiptFileIds?.get(1)!=ids[1]}
        assertFalse(retained.parentFile!!.exists())
        val replacement=vm.entry.value!!.receiptFileIds[1]
        assertEquals(listOf(ids[0],replacement,ids[2]),vm.entry.value!!.receiptFileIds)
        val current=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
        assertArrayEquals(processed,repo.mediaFile(current.files.single{it.id==replacement}).readBytes())
        assertEquals(ids,current.entryReceiptImages(event.id).map{it.id})
        assertArrayEquals(bytes,repo.mediaFile(current.files.single{it.id==ids[1]}).readBytes())
        ui.entryAction("entry-save-button").performClick();ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
        val after=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
        assertEquals(2,after.receipts.single().revision)
        assertEquals(listOf(ids[0],replacement,ids[2]),after.entryReceiptImages(event.id).map{it.id})
        assertEquals(ids,after.receiptImages.filter{it.revision==1}.sortedBy{it.position}.map{it.fileId})
        assertArrayEquals(bytes,repo.mediaFile(after.files.single{it.id==ids[1]}).readBytes());assertTrue(scanDirectories().isEmpty())
    }
    @Test fun restoredScanImportsToOriginalDraftEvenWithDifferentOpenBook() {
        cameraPhoto=syntheticReceipt()
        val original=startMediaDraft();val session=vm.entry.value!!.mediaSession
        ui.runOnIdle{vm.setMediaImportOption(session,true)}
        ui.onNodeWithTag("media-take-receipt").performScrollTo().performClick();shoot();waitScan("scan-result")
        val unblock=blockMediaStorage(original)
        val processed:ByteArray
        val retained:File
        val other:String
        try {
            processed=acceptScan();retained=waitForFailedImport()
            other=runBlocking{repo.createBook("另一账本",Currency.JPY).also{repo.updateBook(repo.dao.book(it)!!.copy(initialized=true));prefs.select(it)}}
            // Drop the old ViewModel as process recreation would; saved state must restore the OUTPUT and target.
            ui.runOnIdle{vm.viewModelScope.cancel()}
            assertArrayEquals(processed,retained.readBytes())
        } finally {unblock()}
        // The restored pending output can now be imported; startup media collection must see normal storage.
        ui.runOnIdle{vm=AppViewModel(repo,prefs,testReferenceRates(prefs,repo.clock))}
        ui.activityRule.scenario.recreate()
        ui.waitUntil(15000){!vm.busy.value&&runBlocking{repo.dao.storedDraft(original)?.let{repo.json.decodeFromString<EntryDraft>(it.json).receiptFileIds.size==1}==true}}
        val restored=runBlocking{repo.json.decodeFromString<EntryDraft>(repo.dao.storedDraft(original)!!.json)}
        assertEquals(session,restored.mediaSession);assertEquals(1,restored.receiptFileIds.size)
        assertArrayEquals(processed,repo.mediaFile(runBlocking{repo.dao.file(original,restored.receiptFileIds.single())!!}).readBytes())
        assertNull(runBlocking{repo.dao.storedDraft(other)});assertNull(vm.entry.value);assertTrue(scanDirectories().isEmpty())
    }
    @Test fun cloudReceiptCameraFollowupOpensScanAndKeepsDraftTarget() {
        cameraPhoto=syntheticReceipt()
        val book=startMediaDraft()
        ui.runOnIdle{vm.leaveEntry(book,false,"home")};ui.waitUntil{vm.entry.value==null&&!vm.busy.value}
        val commands=cloud.commands
        val row=runBlocking {
            val s=repo.snapshot(repo.dao.book(book)!!).first()
            fun step(id:String,name:String,input:String)=CommandStep(id,name,1,commandJson.parseToJsonElement(input).jsonObject)
            val plan=CommandPlan("yohaku.command-plan",1,java.util.UUID.randomUUID().toString(),book,commands.registry.catalogDigest,
                repo.commandExports(book,RecordScope(),prefs).context.contextDigest,steps=listOf(
                    step("capture","preferences.scanAutoCapture","""{"enabled":true}"""),
                    step("process","preferences.scanAutoProcess","""{"enabled":false}"""),
                    step("draft","entry.prepareDraft","""{"set":{"account":"${s.accounts.single().id}","category":"${s.categories.first().id}","merchant":"云端扫描"},"media":"RECEIPT_CAMERA"}""")))
            commands.receive(commandClaim(plan),"https://example.test",plan.context_digest).also{commands.preview(it.planId)}
        }
        ui.runOnIdle{vm.openCommandPlan(row.planId)}
        ui.waitUntil(10000){ui.onAllNodesWithTag("command-step-draft").fetchSemanticsNodes().isNotEmpty()}
        for(step in listOf("capture","process","draft"))ui.press("command-step-$step-toggle")
        ui.onNodeWithTag("command-step-capture").assert(hasAnyDescendant(hasText("小票自动拍摄",substring=true)))
        ui.onNodeWithTag("command-step-process").assert(hasAnyDescendant(hasText("小票自动裁剪",substring=true)))
        ui.onNodeWithTag("command-draft-field-media").assert(hasAnyDescendant(hasText("拍小票",substring=true)))
        runBlocking{commands.confirm(row.planId,commandChecks(commands.confirmation(commands.plan(row.planId))!!))}
        ui.waitUntil(10000){ui.onAllNodesWithTag("command-followup-open-draft").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithTag("command-followup-camera-guide").assertTextContains("拍小票",substring=true)
        ui.onNodeWithTag("command-followup-open-draft").performScrollTo().performClick()
        ui.waitUntil(10000){vm.entry.value!=null&&!vm.busy.value&&vm.route.value=="entry"}
        val session=vm.entry.value!!.mediaSession
        ui.onNodeWithTag("media-take-receipt").performScrollTo().performClick();waitScan("scan-camera")
        ui.activityRule.scenario.recreate();waitScan("scan-camera")
        val unblock=blockMediaStorage(book)
        try {
            shoot();val retained=waitForFailedImport()
            assertArrayEquals(cameraPhoto,retained.readBytes())
            assertEquals(session,vm.entry.value!!.mediaSession)
        } finally {unblock()}
        ui.onNodeWithTag("scan-waiting-retry").performClick()
        ui.waitUntil(10000){!vm.busy.value&&vm.entry.value?.receiptFileIds?.size==1}
        assertEquals(session,vm.entry.value!!.mediaSession)
        val stored=runBlocking{repo.json.decodeFromString<EntryDraft>(repo.dao.storedDraft(book)!!.json)}
        assertEquals(session,stored.mediaSession);assertEquals(vm.entry.value!!.receiptFileIds,stored.receiptFileIds)
        assertTrue(runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}.events.isEmpty())
        assertTrue(scanDirectories().isEmpty())
    }
    @Test fun receiptProcessingActionsAcrossLooks() {
        for((theme,language) in testLooks(this)) {
            val book=startMediaDraft(theme,language);val draft=vm.entry.value!!;val bytes=syntheticReceipt()
            val ids=runBlocking{(1..3).map{repo.importMedia(book,draft.mediaSession,"receipt-$it.jpg","image/jpeg",true,true){bytes.inputStream()}.id}}
            ui.runOnIdle{vm.changeEntry(book,vm.entry.value!!.copy(receiptFileIds=ids))};ui.waitUntil{!vm.busy.value}
            receiptAction("media-receipt-next-${ids[0]}").assertIsEnabled()
            ui.onNodeWithTag("media-receipt-remove-${ids[0]}").assertIsDisplayed()
            fun capture(name:String) {
                if(!visualEnabled())return
                ui.waitForIdle();android.os.SystemClock.sleep(350)
                val bitmap=instrumentation.uiAutomation.takeScreenshot()
                val folder=File(instrumentation.targetContext.filesDir,"verification/receipt-media").apply{mkdirs()}
                File(folder,"$theme-$language-$name${InstrumentationRegistry.getArguments().getString("captureSuffix", "")}.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            }
            capture("actions")
            ui.onNodeWithTag("media-receipt-${ids[0]}").performClick()
            ui.onNodeWithTag("media-receipt-process-${ids[0]}").assertIsDisplayed()
                .assertTextContains(if(language=="ja")"切り抜き"else"裁剪",substring=true)
            capture("crop")
            ui.runOnIdle{vm.leaveEntry(book,false,"home")};ui.waitUntil{vm.entry.value==null&&!vm.busy.value}
        }
    }
    /** A saved record without receipts takes its first ones on the detail page; storage follows the global photo setting. */
    @Test fun recordDetailAddsFirstReceiptsWithGlobalPhotoSetting() {
        val context=instrumentation.targetContext;val previous=runBlocking{vm.preferences.photoSaveOriginal.first()}
        val png=java.io.ByteArrayOutputStream().also{out->Bitmap.createBitmap(40,20,Bitmap.Config.ARGB_8888).apply{eraseColor(android.graphics.Color.BLUE);compress(Bitmap.CompressFormat.PNG,100,out);recycle()}}.toByteArray()
        val pick=File(context.filesDir,"attachments/ui-source-record.png").apply{writeBytes(png)}
        val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".files",pick,"record.png").buildUpon().appendQueryParameter("mime","image/png").build()
        cameraPhoto=syntheticReceipt()
        fun current()=(vm.state.value as? AppState.Ready)?.snapshot
        fun openDetail(event:String){ui.runOnIdle{vm.navigate("home")};ui.revealOnPage("event-$event").performClick();ui.waitUntil(10000){vm.route.value=="detail"}}
        try {
            for((theme,language) in testLooks(this@MediaFlowTest)) {
                val (book,picked,shot)=runBlocking {
                    val id=repo.createBook("补小票 $theme $language",Currency.JPY,theme,language);repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
                    val account=repo.saveAccount(id,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01");val category=repo.saveCategory(id,"生活",EntryKind.EXPENSE,null)
                    repo.saveEntry(id,EntryDraft(accountId=account,categoryId=category,amount="300",date="2026-10-14",merchant="选图补票"))
                    repo.saveEntry(id,EntryDraft(accountId=account,categoryId=category,amount="400",date="2026-10-15",merchant="拍照补票"))
                    val events=repo.snapshot(repo.dao.book(id)!!).first().events
                    vm.preferences.select(id);Triple(id,events.first{it.merchant=="选图补票"}.id,events.first{it.merchant=="拍照补票"}.id)
                }
                runBlocking{vm.preferences.setPhotoSaveOriginal(true)}
                ui.waitUntil(10000){current()?.book?.id==book&&!vm.busy.value&&vm.photoSaveOriginal.value==true}
                openDetail(picked)
                ui.onNodeWithTag("record-add-receipts").performScrollTo().assertIsEnabled()
                if(visualEnabled()) {
                    ui.waitForIdle();android.os.SystemClock.sleep(600) // Compose idleness does not wait for the sheet's entrance animation.
                    val bitmap=instrumentation.uiAutomation.takeScreenshot();val folder=File(context.filesDir,"verification/media-import").apply{mkdirs()}
                    File(folder,"$theme-$language-record-upload.png").outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
                }
                val revision=current()!!.events.first{it.id==picked}.revision
                ui.runOnIdle{vm.importRecordReceipts(context,book,picked,listOf(uri,uri))}
                ui.waitUntil(10000){!vm.busy.value&&current()?.entryReceiptImages(picked)?.size==2}
                val s=current()!!
                assertEquals(1,s.receipts.single{it.eventId==picked}.revision)
                assertEquals(revision,s.events.first{it.id==picked}.revision)
                s.entryReceiptImages(picked).forEach{assertArrayEquals(png,repo.mediaFile(it).readBytes())}
                ui.onAllNodesWithTag("record-add-receipts").assertCountEquals(0)
                ui.runOnIdle{vm.error.value=null;vm.importRecordReceipts(context,book,picked,listOf(uri))}
                ui.waitUntil(10000){!vm.busy.value&&vm.error.value!=null}
                assertEquals(2,current()!!.entryReceiptImages(picked).size);ui.runOnIdle{vm.error.value=null}

                runBlocking{vm.preferences.setPhotoSaveOriginal(false)}
                ui.waitUntil(10000){vm.photoSaveOriginal.value==false}
                openDetail(shot)
                ui.onNodeWithTag("record-take-receipt").performScrollTo().performClick()
                shoot();waitScan("scan-result");ui.activityRule.scenario.recreate()
                val unblock=blockMediaStorage(book)
                val processed:ByteArray
                val retained:File
                try {
                    processed=acceptScan();retained=waitForFailedImport()
                    assertArrayEquals(processed,retained.readBytes())
                    assertTrue(runBlocking{repo.snapshot(repo.dao.book(book)!!).first().entryReceiptImages(shot).isEmpty()})
                    ui.activityRule.scenario.recreate()
                    assertEquals(retained,waitForFailedImport())
                } finally {unblock()}
                ui.onNodeWithTag("scan-waiting-retry").performClick()
                ui.waitUntil(15000){!vm.busy.value&&current()?.entryReceiptImages(shot)?.size==1}
                assertFalse(retained.parentFile!!.exists())
                val stored=current()!!.entryReceiptImages(shot).single()
                assertEquals("image/jpeg",stored.mime)
                val size=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}.also{android.graphics.BitmapFactory.decodeFile(repo.mediaFile(stored).path,it)}
                val raw=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}.also{android.graphics.BitmapFactory.decodeByteArray(processed,0,processed.size,it)}
                val expected=optimizedPhotoSize(raw.outWidth,raw.outHeight,true)
                assertEquals(expected.width,size.outWidth);assertEquals(expected.height,size.outHeight)
                assertEquals(1,current()!!.receipts.single{it.eventId==shot}.revision)
                assertTrue(scanDirectories().isEmpty())
                ui.onAllNodesWithTag("record-take-receipt").assertCountEquals(0)
            }
        }finally{runBlocking{vm.preferences.setPhotoSaveOriginal(previous)};pick.delete()}
    }
    @Test fun actualDocumentsImagesAudioAndSeparateUidReadOnlyViewer() {
        org.junit.Assume.assumeTrue("Requires system=true", testOption("system"))
        for((theme,language) in testLooks(this@MediaFlowTest)) {
            fun text(zh:String,ja:String)=if(language=="ja")ja else zh
            println("Media combination: $theme $language")
            val book=runBlocking {
                val id=repo.createBook("媒体 $theme $language",Currency.JPY,theme=theme,language=language)
                repo.updateBook(repo.dao.book(id)!!.copy(initialized=true))
                val account=repo.saveAccount(id,"现金",AccountType.CASH,Currency.JPY,Money(Currency.JPY,10000),"2026-10-01")
                val category=repo.saveCategory(id,"生活",EntryKind.EXPENSE,null)
                repo.saveEntry(id,EntryDraft(accountId=account,categoryId=category,amount="1000",date="2026-10-14",merchant="有小票的一笔"));vm.preferences.select(id);id
            }
            ui.waitUntil(10000){(vm.state.value as? AppState.Ready)?.snapshot?.book?.id==book}
            val snapshot=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            ui.runOnIdle{vm.editEntry(snapshot,snapshot.events.single())}
            ui.onNodeWithTag("media-add-attachments").performScrollTo().performClick()
            pickFiles(listOf("receipt-1.png","tone.wav","notes.yohaku","broken.jpg","unknown.yohaku"))
            ui.waitUntil(15000){vm.entry.value?.attachmentIds?.size==5&&!vm.busy.value}
            ui.onNodeWithTag("media-add-receipts").performScrollTo().performClick()
            pickFiles(listOf("receipt-1.png","receipt-2.png"))
            ui.waitUntil(15000){vm.entry.value?.receiptFileIds?.size==2&&!vm.busy.value}
            val d=vm.entry.value!!
            ui.entryAction("entry-save-button").performClick()
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
            val saved=runBlocking{repo.snapshot(repo.dao.book(book)!!).first()}
            assertEquals(1,saved.events.size);assertEquals(9000L,saved.balance(saved.accounts.single()));assertEquals(5,saved.entryAttachments(saved.events.single().id).size);assertEquals(2,saved.entryReceiptImages(saved.events.single().id).size)
            ui.runOnIdle{vm.editEntry(saved,saved.events.single())}
            val image=saved.files.first{it.id in d.attachmentIds&&it.originalName.startsWith("receipt-1.")}
            openFile(image.id)
            ui.waitUntil(10000){ui.onAllNodesWithTag("media-image").fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("media-image").performTouchInput{pinch(center,center+androidx.compose.ui.geometry.Offset(5f,5f),center-androidx.compose.ui.geometry.Offset(70f,70f),center+androidx.compose.ui.geometry.Offset(70f,70f))}
            ui.waitUntil(10000){ui.onNodeWithTag("media-image").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.StateDescription]!="100%"}
            ui.onNodeWithTag("media-image-zoom").assert(hasContentDescription(text("还原","元のサイズ"))).performClick()
            ui.onNodeWithTag("media-image").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription,"100%"))
            for(size in listOf("250%","100%")) {
                ui.onNodeWithTag("media-image").performTouchInput{doubleClick()}
                ui.onNodeWithTag("media-image").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription,size))
            }
            shot("$theme-$language-image");closePreview()
            val audio=saved.files.first{it.id in d.attachmentIds&&it.mime=="audio/wav"}
            openFile(audio.id)
            ui.waitUntil(10000){ui.onAllNodesWithTag("media-audio-play").fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Disabled)==null&&ui.onAllNodesWithTag("media-audio-play").fetchSemanticsNodes().isNotEmpty()}
            tap(text("播放","再生"))
            ui.waitUntil(10000){ui.onNodeWithTag("media-audio-position").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text.startsWith("1s")}
            tap(text("暂停","一時停止"))
            val currentPosition=ui.onNodeWithTag("media-audio-progress").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo].current
            ui.onNodeWithTag("media-audio-progress").performTouchInput{swipe(androidx.compose.ui.geometry.Offset(width*currentPosition/8000f,center.y),androidx.compose.ui.geometry.Offset(width*.6f,center.y),300)}
            ui.onNodeWithTag("media-audio-position").assertTextEquals("4s / 8s")
            tap(text("播放","再生"))
            ui.waitUntil(10000){ui.onNodeWithTag("media-audio-position").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text.startsWith("5s")}
            tap(text("暂停","一時停止"));shot("$theme-$language-audio");closePreview()
            val broken=saved.files.first{it.id in d.attachmentIds&&it.originalName=="broken.jpg"}
            openFile(broken.id)
            ui.waitUntil(10000){ui.onAllNodesWithText(text("无法解码这张图片","この画像を読み込めません"),substring=true).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("media-preview-error").assertTextEquals(text("无法解码这张图片","この画像を読み込めません"))
            ui.onNodeWithTag("media-external-open").assertIsEnabled();closePreview()
            val unknown=saved.files.first{it.id in d.attachmentIds&&it.originalName=="unknown.yohaku"}
            openFile(unknown.id)
            ui.onNodeWithTag("media-external-open").performScrollTo().performClick()
            ui.waitUntil(10000){ui.onAllNodesWithText(text("没有可以打开此格式的应用","この形式を開くアプリがありません"),substring=true).fetchSemanticsNodes().isNotEmpty()}
            ui.onNodeWithTag("media-preview-error").assertTextEquals(text("没有可以打开此格式的应用","この形式を開くアプリがありません"))
            externalShot("$theme-$language-no-viewer")
            closePreview()
            ui.waitUntil(10000){ui.onAllNodesWithTag("media-external-cover").fetchSemanticsNodes().isEmpty()}
            val document=saved.files.first{it.id in d.attachmentIds&&it.mime=="application/x-yohaku-verification"}
            openFile(document.id)
            ui.onNodeWithTag("media-external-cover").assertExists()
            externalShot("$theme-$language-document")
            ui.onNodeWithTag("media-external-open").performScrollTo().performClick()
            ui.waitUntil(10000){systemNodes().any{it.contentDescription?.toString()=="media-verification-result"}}
            val result=systemNodes().first{it.contentDescription?.toString()=="media-verification-result"}.text.toString()
            assertTrue(result.contains("READ_OK"));assertTrue(result.contains("WRITE_BLOCKED=true"));assertTrue(result.contains("SHA256="+document.checksum));assertTrue(result.contains("NAME=notes.yohaku"));assertNotEquals(android.os.Process.myUid(),result.substringAfter("UID=").trim().toInt());println(result)
            android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("input keyevent 4")).use{it.readBytes()}
            ui.waitUntil(10000){systemNodes().any{it.packageName?.toString()==instrumentation.targetContext.packageName}}
            ui.waitForIdle();closePreview()
            ui.runOnIdle{vm.leaveEntry(book,false,"ledger")}
            ui.waitUntil(10000){vm.entry.value==null&&!vm.busy.value}
        }
    }
}
