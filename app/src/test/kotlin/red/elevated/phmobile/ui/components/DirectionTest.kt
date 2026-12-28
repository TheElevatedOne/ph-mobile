package red.elevated.phmobile.ui.components

import java.text.Bidi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionTest {
    private val line = listOf("9 views", "3 years ago")

    @Test fun leftToRightNothingIsAdded() =
        assertEquals("9 views · 3 years ago", line.inOneLine(rightToLeft = false))

    @Test fun rightToLeftLatinPartsAreIsolated() =
        assertEquals("\u200F\u20669 views\u2069 · \u20663 years ago\u2069", line.inOneLine(rightToLeft = true))

    @Test fun onePartAloneHasNothingBetween() = assertEquals("9 views", line.take(1).inOneLine(rightToLeft = false))

    /** Seen on the video page: "Model One  1.2K views  1 day ago  95% liked" with the number behind the views. */
    @Test fun rightToLeftPartsAndNumbersStandInTheirOrder() {
        val parts = listOf("Model One", "\u0661\u066B\u0662 \u0623\u0644\u0641", "1 day ago", "\u0623\u0639\u062C\u0628 \u0669\u0665%", "5:18")
        val text = parts.inOneLine(rightToLeft = true)
        val bidi = Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        assertEquals(1, bidi.baseLevel)
        // Android (AndroidBidi.directions) gets a line wrong that has a third level in it.
        assertTrue((0 until bidi.runCount).all { bidi.getRunLevel(it) <= 2 })
        val latin = (0 until bidi.runCount).filter { bidi.getRunLevel(it) == 2 }.map { text.substring(bidi.getRunStart(it), bidi.getRunLimit(it)) }
        assertEquals(listOf("Model One", "\u0661\u066B\u0662", "1 day ago", "\u0669\u0665", "5:18"), latin)
    }

    @Test fun aPictureInFrontOfANameDoesNotCount() =
        assertEquals("\u200F\u200F\uD83D\uDE00 \u0623\u200F", listOf("\uD83D\uDE00 \u0623").inOneLine(rightToLeft = true))
}
