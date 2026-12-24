package com.yohaku.expensetracker.ui.features.scan

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.yohaku.expensetracker.receipt.scan.*
import com.yohaku.expensetracker.ui.components.rememberLatest
import com.yohaku.expensetracker.ui.theme.*
import kotlin.math.*

// Instrumentation also uses this action to exercise dragging and the magnifier.
internal val MoveScanHandle = SemanticsPropertyKey<AccessibilityAction<(Int, Float, Float, Boolean) -> Boolean>>("MoveScanHandle")
internal val ScanContourValue = SemanticsPropertyKey<ScanContour>("ScanContourValue")
internal val ScanMagnifierVisible = SemanticsPropertyKey<Boolean>("ScanMagnifierVisible")

@Composable internal fun ScanContourCanvas(
    bitmap: Bitmap, frame: ScanEditFrame, contour: ScanContour, onChange: (ScanContour) -> Unit, modifier: Modifier,
) {
    val t = LocalYohaku.current
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val current by rememberUpdatedState(contour)
    val changed by rememberLatest(onChange)
    var active by remember { mutableIntStateOf(-1) }
    var dragPosition by remember { mutableStateOf(Offset.Zero) }
    val description = word("拖动左右边框上的控制点调整小票轮廓", "左右の枠の点をドラッグして輪郭を調整")
    fun move(id: Int, x: Float, y: Float, dragging: Boolean): Boolean {
        if (id !in 0..9) return false
        val next = ScanContourEditor.move(current, frame, id < 5, id % 5, ScanPoint(x.toDouble(), y.toDouble()))
        active = if (dragging) id else -1
        changed(next)
        return true
    }
    BoxWithConstraints(modifier) {
        Canvas(Modifier.fillMaxSize().testTag("scan-contour-editor").semantics {
            contentDescription = description
            this[ScanContourValue] = contour
            this[ScanMagnifierVisible] = active >= 0
            this[MoveScanHandle] = AccessibilityAction(description, ::move)
        }.pointerInput(frame) {
            fun fit() = min(size.width.toFloat() / frame.width, size.height.toFloat() / frame.height)
            fun origin(scale: Float) = Offset((size.width - frame.width * scale) / 2, (size.height - frame.height * scale) / 2)
            detectDragGestures(onDragStart = { touch ->
                val scale = fit(); val offset = origin(scale)
                val handles = current.left + current.right
                val nearest = handles.indices.minBy { (Offset(handles[it].x.toFloat(), handles[it].y.toFloat()) * scale + offset - touch).getDistance() }
                val distance = (Offset(handles[nearest].x.toFloat(), handles[nearest].y.toFloat()) * scale + offset - touch).getDistance()
                active = if (distance <= 32.dp.toPx()) nearest else -1
                if (active >= 0) dragPosition = Offset(handles[active].x.toFloat(), handles[active].y.toFloat())
            }, onDragEnd = { active = -1 }, onDragCancel = { active = -1 }) { change, delta ->
                if (active >= 0) {
                    change.consume()
                    dragPosition += delta / fit()
                    move(active, dragPosition.x, dragPosition.y, true)
                }
            }
        }) {
            val scale = min(size.width / frame.width, size.height / frame.height)
            val offset = Offset((size.width - frame.width * scale) / 2, (size.height - frame.height * scale) / 2)
            fun project(p: ScanPoint) = Offset(p.x.toFloat(), p.y.toFloat()) * scale + offset
            drawImage(image, dstOffset = IntOffset(offset.x.roundToInt(), offset.y.roundToInt()),
                dstSize = IntSize((frame.width * scale).roundToInt(), (frame.height * scale).roundToInt()), filterQuality = FilterQuality.High)
            val outline = contour.outline()
            // Keep receipt lettering clear: no translucent fill inside the editable area.
            // Curves and ends are separate rendering functions so themes can replace each independently.
            scanSide(outline.take(64).map(::project), t)
            scanSide(outline.drop(64).map(::project), t)
            scanEnd(project(contour.top.left), project(contour.top.right), contour.topInFrame, t)
            scanEnd(project(contour.bottom.left), project(contour.bottom.right), contour.bottomInFrame, t)
            (contour.left + contour.right).forEachIndexed { i, p -> scanHandle(project(p), i == active, t) }
            if (active >= 0) scanMagnifier(image, project((contour.left + contour.right)[active]), offset,
                Size(frame.width * scale, frame.height * scale), t)
        }
        val scale = minOf(maxWidth / frame.width, maxHeight / frame.height)
        val left = (maxWidth - scale * frame.width) / 2
        val top = (maxHeight - scale * frame.height) / 2
        val step = min(frame.width, frame.height) * .01f
        val directions = listOf(
            Triple(word("左移", "左へ"), -step, 0f), Triple(word("右移", "右へ"), step, 0f),
            Triple(word("上移", "上へ"), 0f, -step), Triple(word("下移", "下へ"), 0f, step)
        )
        (contour.left + contour.right).forEachIndexed { id, point ->
            val side = if (id < 5) word("左边缘", "左の縁") else word("右边缘", "右の縁")
            val label = word("${side}控制点 ${id % 5 + 1}", "${side}の点 ${id % 5 + 1}")
            Box(Modifier.offset(
                x = (left + scale * point.x.toFloat() - 12.dp).coerceIn(0.dp, (maxWidth-24.dp).coerceAtLeast(0.dp)),
                y = (top + scale * point.y.toFloat() - 12.dp).coerceIn(0.dp, (maxHeight-24.dp).coerceAtLeast(0.dp))
            ).size(24.dp).focusable().semantics {
                contentDescription = label
                customActions = directions.map { (name, dx, dy) ->
                    CustomAccessibilityAction(name) {
                        val handle = (current.left + current.right)[id]
                        move(id, handle.x.toFloat() + dx, handle.y.toFloat() + dy, false)
                    }
                }
            })
        }
    }
}

private val ThemeStyle.scanInk: Color get() = when (id) { "journal" -> warm; "magazine" -> ink; else -> accent }
private fun DrawScope.scanSide(points: List<Offset>, t: ThemeStyle) {
    val path = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
    val width = if (t.id == "objects") 3.5f else 1.5f
    drawPath(path, t.surface.copy(alpha = .9f), style = Stroke((width + 2).dp.toPx()))
    drawPath(path, t.scanInk, style = Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (t.id == "journal") translate(left = 2.dp.toPx()) {
        drawPath(path, t.warm.copy(alpha = .35f), style = Stroke(.7.dp.toPx()))
    }
}
private fun DrawScope.scanEnd(a: Offset, b: Offset, inFrame: Boolean, t: ThemeStyle) {
    drawLine(t.surface.copy(alpha = .9f), a, b, 5.dp.toPx())
    drawLine(t.scanInk, a, b, (if (t.id == "objects") 3 else 1).dp.toPx(), cap = StrokeCap.Round,
        pathEffect = if (inFrame && t.id != "journal") null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
}
private fun DrawScope.scanHandle(point: Offset, active: Boolean, t: ThemeStyle) {
    val radius = (if (active) 9 else 7).dp.toPx()
    when (t.id) {
        "magazine" -> {
            val half = Offset(radius * .8f, radius * .8f); val size = Size(half.x * 2, half.y * 2)
            drawRect(t.surface, point - half, size)
            drawRect(t.ink, point - half, size, style = Stroke(1.5.dp.toPx()))
            if (active) drawRect(t.ink, point - half * .45f, size * .45f)
        }
        "journal" -> {
            drawCircle(t.surface, radius, point)
            drawOval(t.warm, point - Offset(radius, radius * .85f), Size(radius * 2, radius * 1.7f), style = Stroke(1.5.dp.toPx()))
            drawLine(t.warm, point - Offset(3.dp.toPx(), 0f), point + Offset(3.dp.toPx(), 0f), 1.dp.toPx())
            if (active) drawCircle(t.warm, radius + 3.dp.toPx(), point, style = Stroke(.8.dp.toPx()))
        }
        else -> {
            drawCircle(t.ink.copy(alpha = .2f), radius, point + Offset(0f, 2.dp.toPx()))
            drawCircle(t.surface, radius, point)
            drawCircle(t.accent, radius, point, style = Stroke(2.5.dp.toPx()))
            drawCircle(t.soft, radius * .45f, point - Offset(0f, 1.dp.toPx()))
        }
    }
}
private fun DrawScope.scanMagnifier(image: ImageBitmap, point: Offset, imageOrigin: Offset, imageSize: Size, t: ThemeStyle) {
    val color = t.scanInk; val surface = t.surface
    val radius = min(48.dp.toPx(), min(size.width, size.height) / 4)
    // Prefer above the finger; near the top move below. Clamp horizontally inside the viewport.
    val center = Offset(point.x.coerceIn(radius + 4, size.width - radius - 4),
        if (point.y - 76.dp.toPx() >= radius) point.y - 76.dp.toPx() else min(size.height - radius - 4, point.y + 76.dp.toPx()))
    val rect = androidx.compose.ui.geometry.Rect(center - Offset(radius, radius), Size(radius * 2, radius * 2))
    val lens = Path().apply {
        when (t.id) {
            "magazine" -> addRect(rect)
            "objects" -> addRoundRect(androidx.compose.ui.geometry.RoundRect(rect, androidx.compose.ui.geometry.CornerRadius(20.dp.toPx())))
            else -> addOval(rect)
        }
    }
    drawPath(lens, surface, style = Stroke(7.dp.toPx()))
    clipPath(lens) {
        drawRect(surface)
        val zoom = 2.8f
        val origin = center + (imageOrigin - point) * zoom
        drawImage(image, dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
            dstSize = IntSize((imageSize.width * zoom).roundToInt(), (imageSize.height * zoom).roundToInt()), filterQuality = FilterQuality.High)
        drawLine(color, center - Offset(12.dp.toPx(), 0f), center + Offset(12.dp.toPx(), 0f), 1.dp.toPx())
        drawLine(color, center - Offset(0f, 12.dp.toPx()), center + Offset(0f, 12.dp.toPx()), 1.dp.toPx())
        drawCircle(color, 4.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
    }
    drawPath(lens, color, style = Stroke((if (t.id == "objects") 3 else 1).dp.toPx()))
    if (t.id == "journal") drawArc(color.copy(alpha = .5f), -60f, 250f, false,
        rect.topLeft - Offset(3.dp.toPx(), 3.dp.toPx()), Size(rect.width + 6.dp.toPx(), rect.height + 6.dp.toPx()), style = Stroke(1.dp.toPx()))
}
