package red.elevated.phmobile.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.ui.components.LeftToRight
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.ui.theme.onAccent
import kotlin.math.roundToInt

/** What the finger moves on the timeline. */
enum class PartGrip { START, END, WHOLE, WINDOW }

/** Which one a finger at [x] means, with the ends of the part at [start] and [end]. Next to an end it takes the end, anywhere else the whole part. */
internal fun gripAt(x: Float, start: Float, end: Float, reach: Float): PartGrip {
    val inside = minOf(reach / 2, (end - start) / 3)
    return when (x) {
        in start - reach..start + inside -> PartGrip.START
        in end - inside..end + reach -> PartGrip.END
        else -> PartGrip.WHOLE
    }
}

/** How many pictures the timeline shows. */
internal const val TIMELINE_PICTURES = 10

/** The ends of the part stand outside of it, so that a short one can be taken by both. */
private val HANDLE = 14.dp

/**
 * The timeline of the clip maker: [picture]s of the stretch the [part] lies in, with its two ends to drag. For a video that
 * is longer than this stretch, the whole of it is below, to move the stretch. Without TalkBack: the buttons beside it do the same.
 */
@Composable
internal fun PartPicker(
    part: ClipPart,
    /** Where the preview is, in tenths of a second. Read while drawing. */
    position: () -> Int,
    /** How often each part of the video is watched; empty: not known. */
    hotspots: List<Int>,
    enabled: Boolean,
    onChange: (ClipPart, PartGrip) -> Unit,
    /** The finger is gone; with the part as it left it. */
    onRelease: (ClipPart, PartGrip) -> Unit,
    modifier: Modifier = Modifier,
    picture: @Composable (index: Int) -> Unit,
) = LeftToRight {
    Column(modifier.fillMaxWidth().clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val current by rememberUpdatedState(part)
        val change by rememberUpdatedState(onChange)
        val release by rememberUpdatedState(onRelease)
        val accent = Accent
        val onAccent = onAccent()
        val shade = MaterialTheme.colorScheme.background.copy(alpha = 0.7f)
        Box(
            Modifier.fillMaxWidth().height(56.dp).systemGestureExclusion().pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val edge = HANDLE.toPx()
                var base = current
                var last = current
                var grip = PartGrip.WHOLE
                var moved = 0f
                detectHorizontalDragGestures(
                    onDragStart = { at ->
                        base = current
                        last = current
                        moved = 0f
                        val perTenth = (size.width - 2 * edge) / base.rules.span
                        grip = gripAt(at.x, edge + (base.start - base.window) * perTenth, edge + (base.end - base.window) * perTenth, 28.dp.toPx())
                    },
                    onDragEnd = { release(last, grip) }, onDragCancel = { release(last, grip) },
                ) { finger, dx ->
                    finger.consume()
                    moved += dx
                    val by = (moved * base.rules.span / (size.width - 2 * edge)).roundToInt()
                    last = when (grip) {
                        PartGrip.START -> base.startAt(base.start + by)
                        PartGrip.END -> base.endAt(base.end + by)
                        else -> base.movedTo(base.start + by)
                    }
                    change(last, grip)
                }
            },
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = HANDLE).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                repeat(TIMELINE_PICTURES) { i -> Box(Modifier.weight(1f).fillMaxHeight()) { picture(i) } }
            }
            Canvas(Modifier.fillMaxSize()) {
                val edge = HANDLE.toPx()
                val perTenth = (size.width - 2 * edge) / part.rules.span
                val a = edge + (part.start - part.window) * perTenth
                val b = edge + (part.end - part.window) * perTenth
                val line = 3.dp.toPx()
                drawRect(shade, Offset(edge, 0f), Size((a - edge).coerceAtLeast(0f), size.height))
                drawRect(shade, Offset(b, 0f), Size((size.width - edge - b).coerceAtLeast(0f), size.height))
                drawRect(accent, Offset(a, 0f), Size(b - a, line))
                drawRect(accent, Offset(a, size.height - line), Size(b - a, line))
                listOf(a - edge, b).forEach { x ->
                    drawRoundRect(accent, Offset(x, 0f), Size(edge, size.height), CornerRadius(4.dp.toPx()))
                    drawRoundRect(onAccent, Offset(x + edge / 2 - 1.dp.toPx(), size.height * 0.3f), Size(2.dp.toPx(), size.height * 0.4f), CornerRadius(1.dp.toPx()))
                }
                val at = position()
                if (at in part.start..part.end) {
                    val x = edge + (at - part.window) * perTenth
                    // White with a dark edge, to be seen on every picture.
                    listOf(Color(0x99000000) to 4.dp.toPx(), Color.White to 2.dp.toPx()).forEach { (color, width) ->
                        drawRect(color, Offset(x - width / 2, line), Size(width, size.height - 2 * line))
                    }
                }
            }
        }
        Times(part.window, part.windowEnd)
        if (part.canScroll) {
            val whole = part.rules.to
            val quiet = MaterialTheme.colorScheme.outlineVariant
            val shown = MaterialTheme.colorScheme.onSurfaceVariant
            HeatLine(hotspots, Modifier.padding(horizontal = HANDLE).padding(top = 8.dp))
            Canvas(
                Modifier.fillMaxWidth().height(32.dp).systemGestureExclusion()
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        detectTapGestures { at ->
                            val edge = HANDLE.toPx()
                            val there = current.windowAt(((at.x - edge) / (size.width - 2 * edge) * whole).roundToInt() - current.rules.span / 2)
                            change(there, PartGrip.WINDOW)
                            release(there, PartGrip.WINDOW)
                        }
                    }
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        var base = current
                        var last = current
                        var moved = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { base = current; last = current; moved = 0f },
                            onDragEnd = { release(last, PartGrip.WINDOW) }, onDragCancel = { release(last, PartGrip.WINDOW) },
                        ) { finger, dx ->
                            finger.consume()
                            moved += dx
                            last = base.windowAt(base.window + (moved * whole / (size.width - 2 * HANDLE.toPx())).roundToInt())
                            change(last, PartGrip.WINDOW)
                        }
                    },
            ) {
                val edge = HANDLE.toPx()
                val perTenth = (size.width - 2 * edge) / whole
                fun bar(from: Float, to: Float, height: Float, color: Color, smallest: Float = 0f) {
                    val width = maxOf(to - from, smallest)
                    val left = ((from + to - width) / 2).coerceIn(edge, maxOf(edge, size.width - edge - width))
                    drawRoundRect(color, Offset(left, (size.height - height) / 2), Size(width, height), CornerRadius(height / 2))
                }
                bar(edge, size.width - edge, 4.dp.toPx(), quiet)
                bar(edge + part.window * perTenth, edge + part.windowEnd * perTenth, 16.dp.toPx(), shown, 24.dp.toPx())
                bar(edge + part.start * perTenth, edge + part.end * perTenth, 8.dp.toPx(), accent, 8.dp.toPx())
            }
            Times(0, whole)
        }
    }
}

@Composable
private fun Times(from: Int, to: Int) = Row(Modifier.fillMaxWidth().padding(horizontal = HANDLE), horizontalArrangement = Arrangement.SpaceBetween) {
    listOf(from, to).forEach { Text(formatDuration(it / 10L), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}
