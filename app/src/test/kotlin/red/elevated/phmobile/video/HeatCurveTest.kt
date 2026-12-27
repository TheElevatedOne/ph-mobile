package red.elevated.phmobile.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HeatCurveTest {
    /** Like the site's: a huge beginning, then a hill in the middle of an even line. */
    private fun video(parts: Int, peak: Int) = List(parts) { i ->
        when {
            i == 0 -> 745_074
            i == 1 -> 9_000
            else -> 1_500 + if (abs(i - peak) < 6) (6 - abs(i - peak)) * 400 else 0
        }
    }

    @Test fun nothingForShortOrEmptyLists() {
        assertEquals(0, HeatCurve.of(emptyList()).size)
        assertEquals(0, HeatCurve.of(listOf(5, 4, 3)).size)
        assertEquals(0, HeatCurve.of(List(50) { 0 }).size)
    }

    @Test fun nothingWhenEveryPartIsWatchedAlike() {
        assertEquals(0, HeatCurve.of(List(50) { 700 }).size)
    }

    @Test fun theBeginningDoesNotFlattenTheRest() {
        val line = HeatCurve.of(video(80, peak = 40))
        assertEquals(80, line.size)
        assertEquals(40, line.indices.maxBy { line[it] })
        assertEquals(1f, line.max(), 1e-6f)
        assertTrue("the beginning is as low as the rest: ${line[0]}", line[0] < 0.3f)
    }

    @Test fun aSingleSpikeIsDropped() {
        val counts = video(80, peak = 40).toMutableList().also { it[60] = 11_606 }
        val line = HeatCurve.of(counts)
        assertEquals(40, line.indices.maxBy { line[it] })
        assertTrue(line[60] < 0.3f)
    }

    @Test fun longVideosGetNoMorePoints() {
        val line = HeatCurve.of(video(1_440, peak = 1_200)) // two hours
        assertEquals(100, line.size)
        assertTrue(abs(line.indices.maxBy { line[it] } - 83) <= 1)
    }

    @Test fun everyHeightIsBetweenZeroAndOne() {
        listOf(listOf(1, 0, 0, 0, 9, 9, 9, 0), listOf(-5, 3, 8, -1, 4, 4, 4), List(300) { (it * 7919) % 1000 }).forEach { counts ->
            val line = HeatCurve.of(counts)
            assertTrue("$counts", line.all { it in 0f..1f })
        }
    }

    @Test fun theLeastWatchedPartStaysVisible() {
        assertTrue(HeatCurve.of(video(80, peak = 40)).min() > 0f)
    }
}
