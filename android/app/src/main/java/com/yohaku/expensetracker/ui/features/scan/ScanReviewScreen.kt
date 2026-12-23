package com.yohaku.expensetracker.ui.features.scan

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.ui.components.*
import com.yohaku.expensetracker.receipt.scan.ScanGeometryUnavailable
import com.yohaku.expensetracker.ui.theme.*
import kotlinx.coroutines.*
import java.io.File

@Composable internal fun ScanReviewScreen(
    state: ScanReviewState, onState: (ScanReviewState) -> Unit, source: ScanPhotoSource,
    onUse: (File) -> Unit, onLeave: () -> Unit, onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var images by remember { mutableStateOf<ScanReviewImages?>(null) }
    var busy by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var geometryUnavailable by remember { mutableStateOf(false) }
    var operation by remember { mutableStateOf(ScanReviewOperation.LOAD) }
    var attempt by remember { mutableIntStateOf(0) }
    val currentState by rememberUpdatedState(state)
    val update by rememberUpdatedState(onState)
    fun run(action: ScanReviewOperation) { operation = action; busy = true; attempt++ }
    LaunchedEffect(attempt) {
        busy = true; failed = false; geometryUnavailable = false
        try {
            val (next, loaded) = withContext(scanReviewWorker) { loadScanReview(context, currentState, operation) }
            images = loaded; update(next)
        } catch (e: CancellationException) { throw e }
        catch (e: ScanGeometryUnavailable) {
            // Automatic processing returns NotDetected; a manual render keeps its editable draft.
            android.util.Log.i("ScanReview", "Contour needs adjustment: ${e.message}")
            geometryUnavailable = true
        }
        catch (e: Exception) { android.util.Log.e("ScanReview", "Receipt processing failed", e); failed = true }
        finally { busy = false }
    }
    ScanReviewPage(state, images, busy, failed, source, onUse = { onUse(state.result) }, onLeave, onCancel,
        onChange = { failed = false; geometryUnavailable = false; onState(state.copy(draft = it)) },
        onEdit = { onState(state.copy(editing = true, draft = state.accepted ?: state.automatic)) },
        onRender = { run(ScanReviewOperation.RENDER) }, onRestore = { run(ScanReviewOperation.RESTORE) }, onRetry = { run(operation) },
        onCancelEdit = { geometryUnavailable = false; failed = false; onState(state.copy(editing = false, draft = state.accepted ?: state.automatic)) },
        geometryUnavailable = geometryUnavailable)
}

/** Production presentation also used for deterministic in-flight screenshots, without delaying inference. */
@Composable internal fun ScanReviewPage(
    state: ScanReviewState, images: ScanReviewImages?, busy: Boolean, failed: Boolean, source: ScanPhotoSource,
    onUse: () -> Unit, onLeave: () -> Unit, onCancel: () -> Unit,
    onChange: (com.yohaku.expensetracker.receipt.scan.ScanContour) -> Unit,
    onEdit: () -> Unit, onRender: () -> Unit, onRestore: () -> Unit, onRetry: () -> Unit, onCancelEdit: () -> Unit,
    geometryUnavailable: Boolean = false,
) {
    val editable = state.editing && images != null && state.draft != null
    Column(Modifier.fillMaxSize().scanPaper().safeDrawingPadding().padding(16.dp).testTag("scan-review"),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScanHeading(if (state.editing) word("调整轮廓", "輪郭を調整") else word("确认小票", "レシートを確認"),
            word("关闭", "閉じる"), "scan-review-close", onCancel)
        ScanFrame(Modifier.weight(1f).fillMaxWidth().testTag("scan-result-frame")) {
            if (images != null && !busy && (!failed || editable)) {
                if (state.editing) ScanContourCanvas(images.original, requireNotNull(state.frame), requireNotNull(state.draft), onChange, Modifier.fillMaxSize())
                else images.result?.let { ScanResultImage(it, Modifier.fillMaxSize()) }
            }
            if (busy) ScanStatus(word("正在处理…", "補正中…"), Modifier.testTag("scan-review-processing"), processing = true)
            if (failed && !editable) ScanStatus(word("无法读取或处理照片，请重试", "写真を読み込み・補正できませんでした。再試行してください"),
                Modifier.testTag("scan-review-error"), action = { YButton(word("重试", "再試行"), onRetry, Modifier.testTag("scan-review-retry")) })
        }
        if (!busy && (!failed || editable)) {
            if (state.editing) ScanCaption(
                if (failed) word("处理失败，请调整边框后再应用", "補正できませんでした。枠を調整して適用してください")
                else if (geometryUnavailable) word("按这个边框无法裁剪，请调整左右边缘和上下端线", "この枠では補正できません。左右の縁と上下の端を調整してください")
                else if (state.notDetected && !state.hasResult) word("没找到小票，请拖动边框", "レシートが見つかりません。枠をドラッグしてください")
                else word("拖动控制点贴合边缘 · 拖动时放大", "点を縁に合わせる・ドラッグ中に拡大"),
                Modifier.fillMaxWidth().testTag("scan-review-hint"), attention = failed || geometryUnavailable || (state.notDetected && !state.hasResult))
        }
        ScanReviewActions(state, busy, failed && !editable, source, onUse, onLeave, onEdit, onRender, onRestore, onCancelEdit)
    }
}

/** Keep the processed image undistorted inside the theme's paper/window mount. */
@Composable private fun ScanResultImage(bitmap: android.graphics.Bitmap, modifier: Modifier) {
    Image(bitmap.asImageBitmap(), word("处理后的小票", "補正したレシート"), modifier.padding(8.dp).testTag("scan-result"), contentScale = ContentScale.Fit)
}

@Composable private fun ScanReviewActions(
    state: ScanReviewState, busy: Boolean, failed: Boolean, source: ScanPhotoSource,
    onUse: () -> Unit, onLeave: () -> Unit, onEdit: () -> Unit, onRender: () -> Unit, onRestore: () -> Unit, onCancelEdit: () -> Unit,
) {
    val t = LocalYohaku.current
    val primary: @Composable (Modifier) -> Unit = { modifier ->
        YButton(if (state.editing) word("应用调整", "調整を適用") else word("使用", "使用する"),
            if (state.editing) onRender else onUse, modifier.testTag(if (state.editing) "scan-render" else "scan-use"),
            primary = true, enabled = !busy && !failed && (state.editing || state.hasResult))
    }
    val leave: @Composable (Modifier) -> Unit = { modifier ->
        YButton(if (source == ScanPhotoSource.CAMERA) word("重拍", "撮り直す") else word("取消", "キャンセル"),
            onLeave, modifier.testTag("scan-review-leave"))
    }
    val edit: @Composable (Modifier) -> Unit = { modifier ->
        YButton(word("调整轮廓", "輪郭を調整"), onEdit, modifier.testTag("scan-edit"), enabled = !busy && !failed && state.initialized)
    }
    Column(verticalArrangement = Arrangement.spacedBy(if (t.id == "objects") 10.dp else 8.dp)) {
        if (state.editing) {
            primary(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                YButton(word("恢复自动结果", "自動補正に戻す"), onRestore, Modifier.weight(1f).fillMaxHeight().testTag("scan-restore"), enabled = !busy && state.automatic != null)
                if (state.hasResult) YButton(word("取消调整", "調整をキャンセル"), onCancelEdit, Modifier.weight(1f).fillMaxHeight().testTag("scan-cancel-edit"), enabled = !busy)
                if (!state.hasResult || source == ScanPhotoSource.CAMERA) leave(Modifier.weight(1f).fillMaxHeight())
            }
        } else when (t.id) {
            "journal" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { edit(Modifier.weight(1f)); leave(Modifier.weight(1f)) }
                primary(Modifier.fillMaxWidth())
            }
            "objects" -> {
                edit(Modifier.fillMaxWidth())
                // YButton primary normally fills a row; its own box bounds the physical button.
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(2f)) { primary(Modifier.fillMaxWidth()) }
                    leave(Modifier.weight(1f))
                }
            }
            else -> {
                primary(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { edit(Modifier.weight(1f)); leave(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable internal fun ScanReviewWaiting(failed: Boolean, retry: () -> Unit, cancel: () -> Unit, cancellable: Boolean = true) {
    Column(Modifier.fillMaxSize().scanPaper().safeDrawingPadding().padding(16.dp).testTag("scan-review-waiting"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScanFrame(Modifier.weight(1f).fillMaxWidth()) {
            ScanStatus(if (failed) word("照片读取或保存失败，请重试", "写真を読み込み・保存できませんでした。再試行してください") else word("正在准备照片…", "写真を準備中…"), processing = !failed,
                action = if (failed) { { YButton(word("重试", "再試行"), retry, Modifier.testTag("scan-waiting-retry")) } } else null)
        }
        YButton(word("取消", "キャンセル"), cancel, Modifier.fillMaxWidth().testTag("scan-waiting-cancel"), enabled = cancellable)
    }
}
