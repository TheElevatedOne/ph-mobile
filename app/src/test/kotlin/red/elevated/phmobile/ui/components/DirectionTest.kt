package red.elevated.phmobile.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class DirectionTest {
    private val line = listOf("9 views", "3 years ago")

    @Test fun leftToRightNothingIsAdded() =
        assertEquals("9 views · 3 years ago", line.inOneLine(rightToLeft = false))

    @Test fun rightToLeftEveryPartKeepsItsDirection() =
        assertEquals("\u200F\u20689 views\u2069 · \u20683 years ago\u2069", line.inOneLine(rightToLeft = true))

    @Test fun onePartAloneHasNothingBetween() = assertEquals("9 views", line.take(1).inOneLine(rightToLeft = false))
}
