package com.yohaku.expensetracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.widget.ImageView
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.LifecycleOwner
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.yohaku.expensetracker.data.repository.AppPreferences
import com.yohaku.expensetracker.receipt.scan.ScanPoint
import com.yohaku.expensetracker.receipt.scan.ScanRegressionPhotos
import com.yohaku.expensetracker.ui.features.scan.*
import com.yohaku.expensetracker.ui.theme.YohakuTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.opencv.core.MatOfByte
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** Real preview inference over synthetic assets; no camera permission, hardware, or personal photos.
 * The same production host owns Back, preferences, motion gate, capture, cleanup and fullscreen UI.
 */
class ScanCameraFlowTest {
    @get:Rule val ui = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "scan-test-${UUID.randomUUID()}").apply { mkdirs() }
    private val preferenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val storage = PreferenceDataStoreFactory.create(scope = preferenceScope, produceFile = { File(root, "app.preferences_pb") })
    private val prefs = AppPreferences(context, storage)
    private val photo by lazy { InstrumentationRegistry.getInstrumentation().context.assets.open("receipt-scanner/flat.jpg").use { it.readBytes() } }
    private val sources = mutableListOf<StaticReceiptSource>()
    private val transferred = mutableListOf<File>()
    private val still: (Context, () -> Unit) -> ScanMotionSource = { _, _ -> object : ScanMotionSource {
        override fun start() = Unit
        override fun isStill(nowMs: Long) = true
        override fun close() = Unit
    } }
    private fun source(c: Context, infer: Boolean = false, deferCapture: Boolean = false, supports2x: Boolean = true): StaticReceiptSource =
        StaticReceiptSource(c, photo, infer, deferCapture, supports2x).also { sources.add(it) }

    @After fun cleanup() {
        ui.runOnIdle { sources.forEach { it.close() } }
        transferred.forEach { it.parentFile!!.deleteRecursively() }
        runBlocking { preferenceScope.coroutineContext[Job]!!.cancelAndJoin() }
        root.deleteRecursively()
    }

    private fun points(count: Int) = SemanticsMatcher.expectValue(ScanContourPoints, count)
    private fun toggle(tag: String) = ui.onNode(isToggleable() and hasAnyAncestor(hasTestTag(tag)))
    private fun waitForSource() {
        ui.waitUntil(30_000) { sources.lastOrNull()?.let { it.started && !it.closed } == true }
        ui.waitUntil(10_000) { ui.onAllNodes(hasTestTag("scan-shutter") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun staticReceiptShowsContourHintsAndAutomaticProgressAcrossLooks() {
        var theme by mutableStateOf("magazine")
        var language by mutableStateOf("zh")
        var captured = 0
        ui.setContent {
            YohakuTheme(theme, language) {
                ScanCameraHost(ScanCameraRequest("test-draft"), prefs, {}, { f, _ -> transferred.add(f); captured++ },
                    sourceFactory = { source(it, infer = true) }, permissionOverride = CameraPermission.GRANTED, motionFactory = still)
            }
        }
        waitForSource()
        ui.waitUntil(90_000) { sources.single().inferred != null || sources.single().failure != null }
        sources.single().failure?.let { throw AssertionError("Static preview failed", it) }
        val source = sources.single()
        assertTrue(source.inferred!!.outline.size > 4)
        assertEquals(setOf("CPU"), source.inferred!!.actualEps.values.toSet())
        ui.onNodeWithTag("scan-zoom-2x").performClick().assertIsSelected()
        for ((t, l) in testLooks(this)) {
            ui.runOnIdle { theme = t; language = l; source.emit(ScanHint.NONE) }
            ui.onNodeWithTag("scan-viewfinder").assertIsDisplayed().assertHeightIsAtLeast(200.dp)
            ui.onNodeWithTag("scan-shutter").assertIsDisplayed()
            ui.onNodeWithTag("scan-outline").assert(points(source.inferred!!.outline.size))
            // captureToImage synchronizes with the finite frame loop on the auto-advancing mainClock.
            shot("$t-$l-viewfinder")
            ui.runOnIdle { source.emit(ScanHint.STEADY) }
            ui.onNodeWithTag("scan-hint").assertTextEquals(if (l == "ja") "動かさずにお待ちください" else "拿稳")
            ui.onNodeWithTag("scan-outline").assert(points(source.inferred!!.outline.size))
            shot("$t-$l-hint")
            runBlocking { prefs.setScanAutoCapture(true) }
            toggle("scan-auto-capture").assertIsOn()
            ui.runOnIdle { source.emit(ScanHint.NONE) }
            ui.runOnIdle { source.emit(ScanHint.NONE, timestamp = source.lastTimestamp + 400) }
            ui.onNodeWithTag("scan-auto-progress").assertRangeInfoEquals(androidx.compose.ui.semantics.ProgressBarRangeInfo(.5f, 0f..1f))
            ui.onNodeWithTag("scan-hint").assertDoesNotExist()
            shot("$t-$l-progress")
            ui.onNodeWithTag("scan-viewfinder").performTouchInput { click(percentOffset(.56f, .38f)) }
            ui.onNodeWithTag("scan-focus").assertIsDisplayed()
            ui.onNodeWithTag("scan-auto-progress").assertDoesNotExist()
            shot("$t-$l-focus")
            ui.runOnIdle { source.focusRequests.last().second() }
            ui.mainClock.advanceTimeBy(1000)
            ui.onNodeWithTag("scan-focus").assertDoesNotExist()
            runBlocking { prefs.setScanAutoCapture(false) }
            toggle("scan-auto-capture").assertIsOff()
        }
        assertEquals(0, captured)
    }

    @Test fun zoomSelectionResetsHoldAndRestoresOnlyOnSupportedCameras() {
        var open by mutableStateOf(true)
        var supports2x = true
        runBlocking { prefs.setScanAutoCapture(true) }
        ui.setContent {
            YohakuTheme("magazine", "zh") {
                if (open) ScanCameraHost(ScanCameraRequest("zoom"), prefs, { open = false }, { _, _ -> fail("Unexpected capture") },
                    sourceFactory = { source(it, supports2x = supports2x) }, permissionOverride = CameraPermission.GRANTED, motionFactory = still)
            }
        }
        waitForSource()
        val first = sources.single()
        ui.onNodeWithTag("scan-zoom").assertIsDisplayed()
        ui.onNodeWithTag("scan-zoom-1x").assertIsSelected()
        ui.runOnIdle { first.emit(ScanHint.CLOSER) }
        ui.onNodeWithTag("scan-hint").assertTextEquals("切到 2× 或靠近一些")
        toggle("scan-auto-capture").assertIsOn()
        ui.runOnIdle {
            first.emit(ScanHint.NONE)
            first.emit(ScanHint.NONE, first.lastTimestamp + 400)
        }
        ui.onNodeWithTag("scan-auto-progress").assertIsDisplayed()
        ui.onNodeWithTag("scan-zoom-2x").performClick().assertIsSelected()
        ui.onNodeWithTag("scan-auto-progress").assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(listOf(1f, 2f), first.zoomRatios)
            first.emit(ScanHint.NONE, first.lastTimestamp + 400)
        }
        ui.onNodeWithTag("scan-auto-progress").assertDoesNotExist()
        ui.runOnIdle { first.emit(ScanHint.CLOSER) }
        ui.onNodeWithTag("scan-hint").assertTextEquals("靠近一些")
        ui.waitUntil { runBlocking { prefs.scanZoom2x.first() } }

        ui.onNodeWithTag("scan-back").performClick()
        ui.runOnIdle { open = true }
        waitForSource()
        ui.onNodeWithTag("scan-zoom-2x").assertIsSelected()
        ui.runOnIdle { assertEquals(listOf(2f), sources.last().zoomRatios) }
        ui.onNodeWithTag("scan-back").performClick()
        ui.runOnIdle { supports2x = false; open = true }
        waitForSource()
        ui.onNodeWithTag("scan-zoom").assertDoesNotExist()
        ui.runOnIdle {
            assertFalse(2f in sources.last().zoomRatios)
            sources.last().emit(ScanHint.CLOSER)
        }
        ui.onNodeWithTag("scan-hint").assertTextEquals("靠近一些")
    }

    @Test fun incompleteFramesAndUnexpectedFailureDoNotInterruptAnalysis() {
        ui.setContent {
            YohakuTheme("magazine", "zh") {
                ScanCameraHost(ScanCameraRequest("frame-sequence"), prefs, {}, { _, _ -> fail("Unexpected capture") },
                    sourceFactory = { source(it) }, permissionOverride = CameraPermission.GRANTED, motionFactory = still)
            }
        }
        waitForSource()
        val source = sources.single()
        val frames = listOf(ScanRegressionPhotos.empty(), ScanRegressionPhotos.corner(),
            ScanRegressionPhotos.insufficientGeometry(), byteArrayOf(1, 2, 3), photo)
        for ((index, bytes) in frames.withIndex()) {
            ui.runOnIdle { source.analyzePhoto(bytes) }
            ui.waitUntil(90_000) { source.completedFrames == index + 1 }
            ui.onNodeWithTag("scan-camera-error").assertDoesNotExist()
            ui.onNodeWithTag("scan-shutter").assertIsEnabled()
            assertFalse(source.closed)
            assertEquals(1, sources.size) // No retry/recreation was needed.
            assertEquals(if (index >= 3) 1 else 0, source.failedFrames)
            if (index == 0 || index == 2) ui.onNodeWithTag("scan-outline").assert(points(0))
        }
        ui.onNodeWithTag("scan-outline").assert(points(128))
        assertEquals(4, source.deliveredFrames)
        ui.onNodeWithTag("scan-debug").assertTextContains("dropped 1", substring = true)
    }

    @Test fun switchesPersistAcrossReopeningAndManualShutterExportsBothProcessingModes() {
        var open by mutableStateOf(true)
        val outputs = mutableListOf<Boolean>()
        ui.setContent {
            YohakuTheme("magazine", "zh") {
                if (open) ScanCameraHost(ScanCameraRequest("record-42"), prefs, { open = false }, { file, process ->
                    transferred.add(file); outputs.add(process); open = false
                }, sourceFactory = { source(it) }, permissionOverride = CameraPermission.GRANTED, motionFactory = still)
            }
        }
        waitForSource()
        toggle("scan-auto-capture").assertIsOff().performClick()
        toggle("scan-auto-process").assertIsOn().performClick()
        ui.waitUntil { runBlocking { prefs.scanAutoCapture.first() && !prefs.scanAutoProcess.first() } }
        ui.onNodeWithTag("scan-back").performClick()
        ui.runOnIdle { assertTrue(sources.single().closed); open = true }
        waitForSource()
        toggle("scan-auto-capture").assertIsOn()
        toggle("scan-auto-process").assertIsOff()
        ui.onNodeWithTag("scan-shutter").performClick()
        ui.waitUntil { outputs.size == 1 }
        assertEquals(listOf(false), outputs)
        assertArrayEquals(photo, transferred[0].readBytes())
        assertTrue(sources.last().closed)
        ui.runOnIdle { open = true }
        waitForSource()
        toggle("scan-auto-process").performClick()
        ui.waitUntil { runBlocking { prefs.scanAutoProcess.first() } }
        ui.onNodeWithTag("scan-shutter").performClick()
        ui.waitUntil { outputs.size == 2 }
        assertEquals(listOf(false, true), outputs)
        assertArrayEquals(photo, transferred[1].readBytes())
    }

    @Test fun permissionDenialPermanentDenialAndNoCameraShowActionableUi() {
        var permission by mutableStateOf(CameraPermission.DENIED)
        var theme by mutableStateOf("journal")
        var language by mutableStateOf("ja")
        ui.setContent {
            YohakuTheme(theme, language) {
                ScanCameraHost(ScanCameraRequest("permission-test"), prefs, {}, { _, _ -> fail("Unexpected capture") },
                    sourceFactory = { source(it) }, permissionOverride = permission, motionFactory = still)
            }
        }
        for ((t, l) in testLooks(this)) {
            ui.runOnIdle { theme = t; language = l; permission = CameraPermission.DENIED }
            ui.onNodeWithTag("scan-permission").assertIsDisplayed()
            ui.onNodeWithTag("scan-request-permission").assertIsDisplayed()
            shot("$t-$l-permission-denied")
            ui.runOnIdle { permission = CameraPermission.PERMANENTLY_DENIED }
            ui.onNodeWithTag("scan-open-settings").assertIsDisplayed()
            shot("$t-$l-permission-settings")
        }
        assertTrue(sources.isEmpty())
        ui.runOnIdle { permission = CameraPermission.PERMANENTLY_DENIED }
        ui.onNodeWithTag("scan-open-settings").assertIsDisplayed()
        ui.onNodeWithTag("scan-request-permission").assertDoesNotExist()
        ui.runOnIdle { permission = CameraPermission.GRANTED; language = "ja" }
        waitForSource()
        ui.runOnIdle { sources.single().listener!!.failed(CameraIssue.NO_CAMERA) }
        ui.onNodeWithTag("scan-camera-error").assertTextContains("背面カメラ", substring = true)
        ui.onNodeWithTag("scan-shutter").assertIsNotEnabled()
        for ((t, l) in testLooks(this)) {
            ui.runOnIdle { theme = t; language = l; sources.single().listener!!.failed(CameraIssue.NO_CAMERA) }
            shot("$t-$l-no-camera")
            ui.runOnIdle { sources.single().listener!!.failed(CameraIssue.FAILED) }
            shot("$t-$l-camera-error")
        }
    }

    @Test fun backReleasesSourceAndDeletesPendingAndLateCaptureFiles() {
        var open by mutableStateOf(true)
        var exits = 0
        var captures = 0
        ui.setContent {
            YohakuTheme("objects", "zh") {
                if (open) ScanCameraHost(ScanCameraRequest("cancel-test"), prefs, { open = false; exits++ }, { _, _ -> captures++ },
                    sourceFactory = { source(it, deferCapture = true) }, permissionOverride = CameraPermission.GRANTED, motionFactory = still)
            }
        }
        waitForSource()
        ui.onNodeWithTag("scan-shutter").performClick()
        val first = sources.single()
        val path = requireNotNull(first.pendingFile)
        assertTrue(path.exists())
        ui.onNodeWithTag("scan-zoom-2x").assertIsNotEnabled()
        ui.onNodeWithTag("scan-back").performClick()
        ui.runOnIdle {
            assertTrue(first.closed); assertFalse(path.exists())
            first.completeCapture() // Simulate a file being written after cancellation.
            assertFalse(path.exists()); assertFalse(path.parentFile!!.exists())
            open = true
        }
        waitForSource()
        ui.onNodeWithTag("scan-shutter").performClick()
        val second = sources.last()
        Espresso.pressBack()
        ui.runOnIdle {
            assertTrue(second.closed)
            second.completeCapture()
            assertFalse(second.pendingFile!!.exists())
        }
        assertEquals(2, exits)
        assertEquals(0, captures)
    }

    @Test fun automaticCaptureWaitsForLatestFocusThenRestartsAndCannotRepeat() {
        runBlocking { prefs.setScanAutoCapture(true) }
        var captures = 0
        ui.setContent {
            YohakuTheme("magazine", "zh") {
                ScanCameraHost(ScanCameraRequest("auto-test"), prefs, {}, { f, _ -> transferred.add(f); captures++ },
                    sourceFactory = { source(it) }, permissionOverride = CameraPermission.GRANTED, motionFactory = still)
            }
        }
        waitForSource(); toggle("scan-auto-capture").assertIsOn()
        val source = sources.single()
        ui.runOnIdle { source.emit(ScanHint.NONE) }
        ui.runOnIdle { source.emit(ScanHint.NONE, timestamp = source.lastTimestamp + 400) }
        ui.onNodeWithTag("scan-auto-progress").assertIsDisplayed()
        ui.onNodeWithTag("scan-zoom-1x").performTouchInput { click() }
        assertTrue(source.focusRequests.isEmpty())
        val preview = ui.onNodeWithTag("scan-viewfinder")
        preview.performTouchInput { click(center) }
        preview.performTouchInput { click(percentOffset(.7f, .35f)) }
        ui.onNodeWithTag("scan-auto-progress").assertDoesNotExist()
        ui.onNodeWithTag("scan-shutter").assertIsEnabled()
        ui.runOnIdle {
            assertEquals(2, source.focusRequests.size)
            val point = source.focusRequests.last().first
            assertEquals(source.view.width * .7f, point.x, 1f)
            assertEquals(source.view.height * .35f, point.y, 1f)
            source.focusRequests.first().second()
            source.emit(ScanHint.NONE, source.lastTimestamp + 400)
            source.emit(ScanHint.NONE, source.lastTimestamp + 400)
        }
        ui.onNodeWithTag("scan-auto-progress").assertDoesNotExist()
        ui.runOnIdle {
            source.focusRequests.last().second()
            source.emit(ScanHint.NONE)
            source.emit(ScanHint.NONE, source.lastTimestamp + 400)
        }
        ui.onNodeWithTag("scan-auto-progress").assertIsDisplayed()
        ui.runOnIdle { source.emit(ScanHint.NONE, timestamp = source.lastTimestamp + 400) }
        ui.waitUntil { captures == 1 }
        assertTrue(source.closed)
        ui.runOnIdle { source.emit(ScanHint.NONE, timestamp = source.lastTimestamp + 1000) }
        assertEquals(1, captures)
    }

    private fun shot(name: String) {
        if (!visualEnabled()) return
        val directory = File(context.filesDir, "verification/receipt-camera${InstrumentationRegistry.getArguments().getString("captureSuffix", "")}").apply { mkdirs() }
        ui.onNodeWithTag("scan-camera").captureToImage().asAndroidBitmap().let { bitmap ->
            File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}

/** Test-only static ImageView, with the exact file also returned by the replaceable shutter. */
internal class StaticReceiptSource(
    context: Context, private val jpeg: ByteArray, private val infer: Boolean, private val deferCapture: Boolean,
    private val supports2x: Boolean = true,
) : ScanCameraSource {
    override val view = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)) }
    private val main = ContextCompat.getMainExecutor(context)
    private val worker = Executors.newSingleThreadExecutor()
    private var processor: ScanFrameProcessor? = null
    var listener: ScanCameraListener? = null
    var started = false
    @Volatile var closed = false
    @Volatile var inferred: ScanCameraFrame? = null
    @Volatile var failure: Throwable? = null
    @Volatile var completedFrames = 0
    @Volatile var deliveredFrames = 0
    private val frameFailures = ScanFrameFailures { _, error -> failure = error }
    val failedFrames get() = frameFailures.count
    var pendingFile: File? = null
    private var captureCallback: ((Result<Unit>) -> Unit)? = null
    var lastTimestamp = 0L
    val zoomRatios = mutableListOf<Float>()
    val focusRequests = mutableListOf<Pair<Offset, () -> Unit>>()
    override fun start(owner: LifecycleOwner, listener: ScanCameraListener) {
        this.listener = listener
        view.doOnLayout {
            if (closed) return@doOnLayout
            listener.ready(true, supports2x); started = true
            if (infer) analyzePhoto(jpeg)
        }
    }
    fun analyzePhoto(photo: ByteArray) {
        worker.execute {
            frameFailures.dropping(SystemClock.elapsedRealtime()) {
                val engine = processor ?: ScanFrameProcessor(context = view.context).also { processor = it }
                val bytes = MatOfByte(*photo); val full = Imgcodecs.imdecode(bytes, Imgcodecs.IMREAD_COLOR); val small = Mat()
                try {
                    val scale = 960.0 / maxOf(full.cols(), full.rows())
                    Imgproc.resize(full, small, Size(), scale, scale)
                    val (preview, contour) = engine.analyze(small, SystemClock.elapsedRealtime())
                    val width = small.cols(); val height = small.rows()
                    main.execute {
                        if (!closed) {
                            val displayScale = maxOf(view.width.toDouble()/width, view.height.toDouble()/height)
                            val dx = (view.width - width*displayScale)/2; val dy = (view.height-height*displayScale)/2
                            inferred = ScanCameraFrame(contour.points.map { ScanPoint(((it.x*width+.5)*displayScale+dx)/view.width, ((it.y*height+.5)*displayScale+dy)/view.height) },
                                scanHint(preview,width,height,contour.stable),SystemClock.elapsedRealtime(),5.5,preview.diagnostics.actualEps, frameFailures.count)
                            emit(inferred!!.hint)
                            deliveredFrames++
                        }
                    }
                } finally { small.release(); full.release(); bytes.release() }
            }
            main.execute { completedFrames++ } // Queued after any delivered overlay.
        }
    }
    fun emit(hint: ScanHint, timestamp: Long = SystemClock.elapsedRealtime()) {
        lastTimestamp = timestamp
        // Non-inference scenarios test orchestration with an already-classified frame.
        val base = inferred ?: ScanCameraFrame(emptyList(), hint, timestamp, 5.5, mapOf("encoder" to "CPU", "decoder" to "CPU"))
        listener?.frame(base.copy(hint=hint, timestampMs=timestamp))
    }
    override fun capture(file: File, result: (Result<Unit>) -> Unit) {
        pendingFile = file; captureCallback = result
        file.writeBytes(jpeg)
        if (!deferCapture) completeCapture()
    }
    fun completeCapture() {
        val file = requireNotNull(pendingFile)
        file.parentFile!!.mkdirs(); file.writeBytes(jpeg)
        captureCallback?.invoke(Result.success(Unit)); captureCallback = null
    }
    override fun torch(enabled: Boolean) = Unit
    override fun focusAt(x: Float, y: Float, onFinished: () -> Unit) {
        focusRequests.add(Offset(x, y) to onFinished)
    }
    override fun setZoomRatio(ratio: Float, onApplied: () -> Unit) {
        zoomRatios.add(ratio)
        onApplied()
    }
    override fun close() {
        if (closed) return
        closed = true
        worker.execute { processor?.close(); processor = null }
        worker.shutdown()
    }
}
