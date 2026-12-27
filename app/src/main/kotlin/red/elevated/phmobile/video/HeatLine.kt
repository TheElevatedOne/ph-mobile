package red.elevated.phmobile.video

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.ui.theme.Accent
import kotlin.math.max
import kotlin.math.min

/** Turns the site's counts of how often each part of a video is watched into a line that can be read at a glance. */
object HeatCurve {
    /** More points than this can't be told apart on the width of a phone. */
    private const val POINTS = 100

    /**
     * Heights from 0 to 1, evenly spread over the video; empty when there is nothing worth drawing.
     * [counts]: one number per few seconds (`flashvars.hotspots` has one per 5 s).
     */
    fun of(counts: List<Int>): FloatArray {
        // The site ignores lists this short as well.
        if (counts.size <= 3) return FloatArray(0)
        // Everybody watches the beginning: the first two counts are hundreds of times higher than the rest.
        val raw = FloatArray(counts.size) { max(0, counts[max(it, 2)]).toFloat() }
        // Single numbers stick out without a reason: the middle one of three neighbours drops them, a real peak is wider.
        val calm = FloatArray(raw.size) { i -> middle(raw[max(i - 1, 0)], raw[i], raw[min(i + 1, raw.lastIndex)]) }
        val line = smooth(smooth(thin(calm)))
        val low = line.min()
        val high = line.max()
        if (high <= 0f || high - low < high * 0.02f) return FloatArray(0)
        // The least watched part keeps a little height, so that the line has no holes.
        val floor = low * 0.8f
        return FloatArray(line.size) { (line[it] - floor) / (high - floor) }
    }

    private fun middle(a: Float, b: Float, c: Float): Float = max(min(a, b), min(max(a, b), c))

    /** At most [POINTS] values, each the average of its share. */
    private fun thin(v: FloatArray): FloatArray {
        if (v.size <= POINTS) return v
        return FloatArray(POINTS) { i ->
            val from = i * v.size / POINTS
            val to = max(from + 1, (i + 1) * v.size / POINTS)
            var sum = 0f
            for (k in from until to) sum += v[k]
            sum / (to - from)
        }
    }

    private fun smooth(v: FloatArray) = FloatArray(v.size) { i -> (v[max(i - 1, 0)] + 2 * v[i] + v[min(i + 1, v.lastIndex)]) / 4 }
}

/**
 * The parts of a video that are watched most, as a small filled curve. It belongs right above the seek bar with the same
 * width ([ThinSeekBar] draws its line at its bottom edge). Draws nothing, but keeps its height, when the site has no counts.
 *
 * The curve is worked out once per video and its shape once per size, so a moving seek bar costs nothing here.
 */
@Composable
fun HeatLine(counts: List<Int>, modifier: Modifier = Modifier, color: Color = Accent) {
    val curve = remember(counts) { HeatCurve.of(counts) }
    Spacer(
        modifier.fillMaxWidth().height(24.dp).drawWithCache {
            if (curve.isEmpty()) return@drawWithCache onDrawBehind { }
            val step = size.width / (curve.size - 1)
            fun y(i: Int) = size.height * (1f - curve[i])
            val shape = Path().apply {
                moveTo(0f, size.height)
                lineTo(0f, y(0))
                // Each point only bends the line; it runs through the middles between them, which makes it round.
                for (i in 0 until curve.lastIndex) quadraticTo(i * step, y(i), (i + 0.5f) * step, (y(i) + y(i + 1)) / 2)
                lineTo(size.width, y(curve.lastIndex))
                lineTo(size.width, size.height)
                close()
            }
            val fill = Brush.verticalGradient(listOf(color.copy(alpha = 0.75f), color.copy(alpha = 0.35f)))
            onDrawBehind { drawPath(shape, fill) }
        },
    )
}
