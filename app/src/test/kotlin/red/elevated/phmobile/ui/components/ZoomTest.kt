package red.elevated.phmobile.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTest {
    private val box = IntSize(1000, 2000)
    /** Shown 1000 wide and 500 high. */
    private val wide = Size(2000f, 1000f)

    private fun near(x: Float, y: Float, z: Zoom) {
        assertEquals(x, z.offset.x, 0.5f)
        assertEquals(y, z.offset.y, 0.5f)
    }

    /** The spot under the finger stays there: at twice the size everything is twice as far from the middle. */
    @Test fun zoomsInOnTheFinger() {
        val z = Zoom().by(2f, Offset(200f, -300f), Offset.Zero, box, Size(1000f, 2000f))
        assertEquals(2f, z.scale)
        near(-200f, 300f, z)
        near(0f, 0f, z.by(0.5f, Offset(200f, -300f), Offset.Zero, box, Size(1000f, 2000f)))
    }

    @Test fun staysWithinTheEdgesOfThePicture() {
        val z = Zoom().by(2f, Offset(500f, 1000f), Offset(-9000f, -9000f), box, wide)
        // 2000 wide in a box of 1000, 1000 high in one of 2000.
        near(-500f, 0f, z)
        assertEquals(Zoom.MOST, Zoom().by(100f, Offset.Zero, Offset.Zero, box, wide).scale)
        assertEquals(1f, Zoom().by(0.1f, Offset.Zero, Offset.Zero, box, wide).scale)
    }

    /** At its edge the picture lets go of the finger, and the pager takes the swipe. */
    @Test fun letsGoAtTheEdge() {
        assertFalse(Zoom().canMove(Offset(10f, 0f), box, wide))
        val middle = Zoom(2f)
        assertTrue(middle.canMove(Offset(10f, 0f), box, wide))
        assertTrue(middle.canMove(Offset(-10f, 0f), box, wide))
        assertFalse("lower than the box, even when zoomed", middle.canMove(Offset(0f, 10f), box, wide))
        val right = Zoom(2f, Offset(-500f, 0f))
        assertFalse(right.canMove(Offset(-10f, 2f), box, wide))
        assertTrue(right.canMove(Offset(10f, 2f), box, wide))
    }

    @Test fun aPictureOfUnknownSizeFillsTheBox() = near(-500f, -1000f, Zoom(2f, Offset(-9000f, -9000f)).within(box, Size.Unspecified))
}
