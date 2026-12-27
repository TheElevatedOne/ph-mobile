package red.elevated.phmobile.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CropFrameTest {
    @Test fun startsWithTheLargestSquareInTheMiddle() {
        assertEquals(Triple(500, 0, 1000), CropFrame(2000, 1000).cut())
        assertEquals(Triple(0, 500, 1000), CropFrame(1000, 2000).cut())
        assertEquals(Triple(0, 0, 640), CropFrame(640, 640).cut())
    }

    @Test fun movingThePictureRightShowsMoreOfItsLeft() {
        val left = CropFrame(2000, 1000).moved(0.2f, 0f).cut()
        assertEquals(Triple(300, 0, 1000), left)
    }

    @Test fun thePictureAlwaysCoversTheWindow() {
        val frame = CropFrame(2000, 1000).moved(9f, 9f)
        assertEquals(Triple(0, 0, 1000), frame.cut())
        assertEquals(0.5f, frame.x, 1e-6f)
        assertEquals(0f, frame.y, 1e-6f)
        // Zooming out again brings the edge back to the window.
        val out = CropFrame(1000, 1000).zoomed(4f).moved(-9f, 0f).zoomed(1f)
        assertEquals(Triple(0, 0, 1000), out.cut())
    }

    @Test fun zoomKeepsWhatIsUnderTheFingers() {
        val before = CropFrame(1000, 1000).zoomed(2f)
        val after = before.zoomed(4f, atX = 0.25f, atY = -0.25f)
        fun pixel(f: CropFrame, x: Float, y: Float) = f.cut().let { (l, t, side) -> (l + (x + 0.5f) * side) to (t + (y + 0.5f) * side) }
        val (x1, y1) = pixel(before, 0.25f, -0.25f)
        val (x2, y2) = pixel(after, 0.25f, -0.25f)
        assertEquals(x1, x2, 2f)
        assertEquals(y1, y2, 2f)
    }

    @Test fun zoomHasLimits() {
        assertEquals(CropFrame.MAX_ZOOM, CropFrame(100, 100).zoomed(99f).zoom, 0f)
        assertEquals(1f, CropFrame(100, 100).zoomed(0.1f).zoom, 0f)
    }

    @Test fun theCutIsAlwaysInsideThePicture() {
        val random = Random(1)
        repeat(2000) {
            var f = CropFrame(random.nextInt(1, 3000), random.nextInt(1, 3000))
            repeat(6) { f = f.zoomed(f.zoom * random.nextFloat() * 3, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f).moved(random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1) }
            val (left, top, side) = f.cut()
            assertTrue("$f", side >= 1 && left >= 0 && top >= 0 && left + side <= f.width && top + side <= f.height)
        }
    }
}
