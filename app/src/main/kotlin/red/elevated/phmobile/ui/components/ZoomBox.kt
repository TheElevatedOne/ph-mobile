package red.elevated.phmobile.ui.components

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Where a zoomed picture stands: how large it is, and how far its middle is from the middle of the box. */
internal data class Zoom(val scale: Float = 1f, val offset: Offset = Offset.Zero) {
    /**
     * [times] as large, with the spot under [at] (measured from the middle of the box) staying where it is, then moved by
     * [pan]. The picture's edges never come away from the edges of the [box]. [picture]: its own size, unknown until loaded.
     */
    fun by(times: Float, at: Offset, pan: Offset, box: IntSize, picture: Size): Zoom {
        val to = (scale * times).coerceIn(1f, MOST)
        return Zoom(to, at - (at - offset) * (to / scale) + pan).within(box, picture)
    }

    fun within(box: IntSize, picture: Size): Zoom {
        val r = reach(box, picture)
        return copy(offset = Offset(offset.x.coerceIn(-r.x, r.x), offset.y.coerceIn(-r.y, r.y)))
    }

    /** How far the picture can be moved to each side. */
    private fun reach(box: IntSize, picture: Size): Offset {
        val shown = if (!picture.isSpecified || picture.width <= 0 || picture.height <= 0) Size(box.width.toFloat(), box.height.toFloat())
        else picture * minOf(box.width / picture.width, box.height / picture.height)
        return Offset(((shown.width * scale - box.width) / 2).coerceAtLeast(0f), ((shown.height * scale - box.height) / 2).coerceAtLeast(0f))
    }

    /** Whether a finger moving by [move] still moves the picture, or is at its edge already. */
    fun canMove(move: Offset, box: IntSize, picture: Size): Boolean {
        if (scale <= 1f) return false
        val r = reach(box, picture)
        return if (abs(move.x) > abs(move.y)) (if (move.x > 0) offset.x < r.x - 1 else offset.x > 1 - r.x) else (if (move.y > 0) offset.y < r.y - 1 else offset.y > 1 - r.y)
    }

    companion object {
        const val MOST = 5f
        const val DOUBLE_TAP = 2.5f
    }
}

/**
 * Pinch or double-tap to zoom in on that spot, drag to look around while zoomed, up to the edges of the picture. From an
 * edge on, a swipe belongs to what is around this box, such as a pager with the next picture.
 *
 * [picture]: the size of the picture itself, so that no empty border counts as a part of it. [shown] false: back to its usual
 * size, because another one is looked at. [onZoomed] tells whether it is larger than that.
 */
@Composable
internal fun ZoomBox(
    modifier: Modifier = Modifier,
    picture: Size = Size.Unspecified,
    shown: Boolean = true,
    onTap: () -> Unit = {},
    onZoomed: (Boolean) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    var zoom by remember { mutableStateOf(Zoom()) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    var moving by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val real by rememberUpdatedState(picture)
    val zoomed by rememberUpdatedState(onZoomed)
    val tapped by rememberUpdatedState(onTap)
    fun put(z: Zoom) {
        val was = zoom.scale > 1f
        zoom = z
        if (was != z.scale > 1f) zoomed(z.scale > 1f)
    }
    fun fromMiddle(at: Offset) = Offset(at.x - box.width / 2f, at.y - box.height / 2f)
    fun glide(to: Zoom) {
        val from = zoom
        moving?.cancel()
        moving = scope.launch { animate(0f, 1f) { t, _ -> put(if (t >= 1f) to else Zoom(from.scale + (to.scale - from.scale) * t, lerp(from.offset, to.offset, t))) } }
    }
    LaunchedEffect(shown) { if (!shown) { moving?.cancel(); put(Zoom()) } }
    val gestures = rememberTransformableState { centroid, change, pan, _ ->
        moving?.cancel()
        put(zoom.by(change, fromMiddle(centroid), pan, box, real))
    }
    Box(
        modifier.clipToBounds().onSizeChanged { box = it; put(zoom.within(it, real)) }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { tapped() },
                    onDoubleTap = { at -> glide(if (zoom.scale > 1f) Zoom() else zoom.by(Zoom.DOUBLE_TAP, fromMiddle(at), Offset.Zero, box, real)) },
                )
            }
            .transformable(gestures, canPan = { zoom.canMove(it, box, real) })
            .graphicsLayer { scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.offset.x; translationY = zoom.offset.y },
        content = content,
    )
}
