package red.elevated.phmobile.video

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import red.elevated.phmobile.extractor.model.VrFormat

/**
 * Turns in space as 3 × 3 matrices, row by row. Seen from the viewer x goes right, y up and z towards the viewer, so
 * straight ahead is (0, 0, −1): the middle of a VR video.
 */
internal object VrMath {
    val NONE = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    /** Looking [yaw] to the right and [pitch] up, both in radians. */
    fun look(yaw: Float, pitch: Float): FloatArray {
        val cy = cos(yaw); val sy = sin(yaw); val cp = cos(pitch); val sp = sin(pitch)
        return times(floatArrayOf(cy, 0f, -sy, 0f, 1f, 0f, sy, 0f, cy), floatArrayOf(1f, 0f, 0f, 0f, cp, -sp, 0f, sp, cp))
    }

    fun times(a: FloatArray, b: FloatArray) = FloatArray(9) { i -> val r = i / 3 * 3; val c = i % 3; a[r] * b[c] + a[r + 1] * b[c + 3] + a[r + 2] * b[c + 6] }

    /** The turn back; also the order in which OpenGL wants its numbers. */
    fun back(a: FloatArray) = FloatArray(9) { a[it % 3 * 3 + it / 3] }

    /** Where the picture's right and upper edge lie, as the tangent of the angle to them. [fov]: what the shorter side shows. */
    fun edges(width: Int, height: Int, fov: Float): Pair<Float, Float> {
        val t = tan(fov / 2)
        val shape = width.toFloat() / height.coerceAtLeast(1)
        return if (shape >= 1f) t * shape to t else t to t / shape
    }
}

/** How VR videos are shown, for as long as the app runs. */
@Stable
class VrMode {
    /** Looking into the video; false shows the picture as it was filmed. */
    var on by mutableStateOf(true)
    /** One picture for each eye. */
    var headset by mutableStateOf(false)
    /** This phone can't draw it, so there is only the picture as it was filmed. */
    var broken by mutableStateOf(false)
}

/** Where the viewer of a VR video looks. */
@Stable
class VrLook(val format: VrFormat) {
    @Volatile var yaw = 0f; private set
    @Volatile var pitch = 0f; private set
    /** The angle that the shorter side of the picture shows. */
    @Volatile var fov = FOV; private set
    /** Told about every change; the picture sets it. */
    internal var changed: (centered: Boolean) -> Unit = {}

    /** The finger went [dx], [dy] over a picture whose shorter side is [side] long; what lies under the finger stays there. */
    fun drag(dx: Float, dy: Float, side: Float) {
        if (side <= 0f) return
        val per = 2 * tan(fov / 2) / side
        val y = yaw - dx * per
        yaw = if (format.degrees >= 360) once(y) else y.coerceIn(-HALF, HALF)
        pitch = (pitch + dy * per).coerceIn(-UP, UP)
        changed(false)
    }

    /** Two fingers went apart by [factor]. */
    fun zoom(factor: Float) {
        if (factor <= 0f || factor == 1f) return
        fov = (fov / factor).coerceIn(NEAR, FAR)
        changed(false)
    }

    /** Straight ahead again, also for the way the phone is held now. */
    fun center() {
        yaw = 0f
        pitch = 0f
        fov = FOV
        changed(true)
    }

    /** The same direction within one turn. */
    private fun once(a: Float): Float {
        val full = (2 * PI).toFloat()
        return ((a + full / 2) % full + full) % full - full / 2
    }

    internal companion object {
        private fun rad(degrees: Int) = (degrees * PI / 180).toFloat()
        val FOV = rad(65)
        val NEAR = rad(30)
        val FAR = rad(100)
        private val HALF = rad(90)
        private val UP = rad(85)
    }
}
