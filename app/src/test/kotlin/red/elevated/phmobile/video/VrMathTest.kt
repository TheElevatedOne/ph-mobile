package red.elevated.phmobile.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import red.elevated.phmobile.extractor.model.VrFormat

class VrMathTest {
    private val quarter = (PI / 2).toFloat()

    /** Where the middle of the picture points to. */
    private fun ahead(m: FloatArray) = listOf(-m[2], -m[5], -m[8])

    private fun near(expected: List<Float>, actual: List<Float>) = expected.zip(actual).forEach { (e, a) -> assertEquals("$expected / $actual", e, a, 1e-5f) }

    @Test
    fun rightAndUpPointThere() {
        near(listOf(0f, 0f, -1f), ahead(VrMath.look(0f, 0f)))
        near(listOf(1f, 0f, 0f), ahead(VrMath.look(quarter, 0f)))
        near(listOf(0f, 1f, 0f), ahead(VrMath.look(0f, quarter)))
        near(listOf(0.5f, 0.70710677f, -0.5f), ahead(VrMath.look(quarter / 2, quarter / 2)))
    }

    @Test
    fun aTurnAndItsWayBackAreNone() {
        val m = VrMath.look(0.7f, -0.4f)
        near(VrMath.NONE.toList(), VrMath.times(VrMath.back(m), m).toList())
    }

    @Test
    fun theShorterSideShowsTheAngle() {
        val (right, up) = VrMath.edges(1600, 800, quarter)
        near(listOf(2f, 1f), listOf(right, up))
        val (r, u) = VrMath.edges(800, 1600, quarter)
        near(listOf(1f, 2f), listOf(r, u))
    }

    @Test
    fun thePictureFollowsTheFinger() {
        val look = VrLook(VrFormat(180, VrFormat.Eyes.LEFT_RIGHT))
        // To the right: what was left of the middle comes into it.
        look.drag(100f, 0f, 1000f)
        assertTrue(look.yaw < 0f)
        look.drag(0f, 100f, 1000f)
        assertTrue(look.pitch > 0f)
        repeat(100) { look.drag(-500f, -500f, 1000f) }
        assertEquals("no further than the video goes", quarter, look.yaw, 1e-4f)
        assertTrue(look.pitch > -quarter)
        var told = false
        look.changed = { told = it }
        look.center()
        assertTrue(told)
        assertEquals(0f, look.yaw, 0f)
        assertEquals(0f, look.pitch, 0f)
    }

    @Test
    fun allAroundGoesOnAndOn() {
        val look = VrLook(VrFormat(360, VrFormat.Eyes.LEFT_RIGHT))
        repeat(100) {
            look.drag(-500f, 0f, 1000f)
            assertTrue(look.yaw in -PI.toFloat()..PI.toFloat())
        }
    }

    @Test
    fun zoomHasItsEnds() {
        val look = VrLook(VrFormat(360, VrFormat.Eyes.LEFT_RIGHT))
        repeat(50) { look.zoom(1.5f) }
        assertEquals(VrLook.NEAR, look.fov, 0f)
        repeat(50) { look.zoom(0.5f) }
        assertEquals(VrLook.FAR, look.fov, 0f)
    }
}
