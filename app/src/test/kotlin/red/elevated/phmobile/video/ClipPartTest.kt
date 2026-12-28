package red.elevated.phmobile.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ClipPartTest {
    /** A clip of a video of [seconds], whose intro ends at [from]. */
    private fun clip(seconds: Double, from: Double = 0.0) = ClipPart.Rules.of(from, seconds, 3..180, 180, 1)
    private fun ClipPart.times() = "$window: $start-$end"

    @Test fun startsWithTheLastThirtySeconds() {
        assertEquals("1200: 1950-2250", ClipPart.before(225.0, 30, clip(1000.0)).times())
        assertEquals("at the beginning the first ones", "0: 0-300", ClipPart.before(4.0, 30, clip(1000.0)).times())
        assertEquals("not before the intro is over", "55: 55-355", ClipPart.before(4.0, 30, clip(1000.0, 5.5)).times())
        assertEquals("8200: 9700-10000", ClipPart.before(1200.0, 30, clip(1000.0)).times())
    }

    @Test fun aShortVideoIsTakenWhole() {
        val part = ClipPart.before(7.0, 30, clip(12.4))
        assertEquals("0: 0-124", part.times())
        assertFalse(part.canScroll)
        assertEquals("one that is shorter than a clip may be", "0: 0-20", ClipPart.before(1.0, 30, clip(2.0)).times())
        assertEquals("0: 0-20", ClipPart.before(1.0, 30, clip(2.0)).startAt(15).times())
    }

    @Test fun theEndsKeepTheirDistance() {
        val part = ClipPart(clip(1000.0), 1000, 1500, 1800)
        assertEquals("1000: 1200-1800", part.startAt(1200).times())
        assertEquals("the end goes along", "1000: 1790-1820", part.startAt(1790).times())
        assertEquals("not out of the window", "1000: 2770-2800", part.startAt(5000).times())
        assertEquals("1000: 1000-1800", part.startAt(-50).times())
        assertEquals("1000: 1470-1500", part.endAt(1500).times())
        assertEquals("1000: 1000-1030", part.endAt(0).times())
        assertEquals("1000: 1500-2800", part.endAt(9000).times())
    }

    @Test fun theWholePartMoves() {
        val part = ClipPart(clip(1000.0), 1000, 1500, 1800)
        assertEquals("1000: 2500-2800", part.movedTo(2700).times())
        assertEquals("1000: 1000-1300", part.movedTo(3).times())
        assertTrue(part.canScroll)
        assertEquals("its place on the timeline stays", "4000: 4500-4800", part.windowAt(4000).times())
        assertEquals("8200: 8700-9000", part.windowAt(99_999).times())
    }

    @Test fun aGifHasWholeSecondsAndAtMostTen() {
        val rules = ClipPart.Rules.of(0.0, 95.7, 1..10, 30, 10)
        val part = ClipPart.before(42.3, 5, rules)
        assertEquals("250: 370-420", part.times())
        assertEquals("the end is taken along", "250: 300-400", part.startAt(301).times())
        assertEquals("250: 440-540", part.endAt(538).times())
        assertEquals("950 is the last whole second", "650: 940-950", part.windowAt(9999).startAt(9999).times())
    }

    @Test fun stepsGoOnPastTheWindow() {
        val part = ClipPart(clip(1000.0), 1000, 1000, 1100)
        assertEquals("995: 995-1100", part.stepped(ofStart = true, steps = -1, by = 5).times())
        assertEquals("1000: 1000-1105", part.stepped(ofStart = false, steps = 1, by = 5).times())
        assertEquals("1005: 2770-2805", ClipPart(clip(1000.0), 1000, 2770, 2800).stepped(ofStart = false, steps = 1, by = 5).times())
        assertEquals("three minutes stay three minutes", "995: 995-2795", ClipPart(clip(1000.0), 1000, 1000, 2800).stepped(ofStart = true, steps = -1, by = 5).times())
        val last = ClipPart(clip(1000.0), 8200, 9000, 10_000)
        assertEquals(last, last.stepped(ofStart = false, steps = 1, by = 5))
    }

    @Test fun whateverIsDoneItStaysAPartTheSiteTakes() {
        val random = Random(7)
        repeat(300) {
            val from = random.nextDouble(8.0)
            val rules = if (random.nextBoolean()) clip(from + 1 + random.nextDouble(900.0), from) else ClipPart.Rules.of(0.0, 1 + random.nextDouble(200.0), 1..10, 30, 10)
            var part = ClipPart.before(random.nextDouble(1000.0), 30, rules)
            repeat(40) {
                val time = random.nextInt(-500, 11_000)
                part = when (random.nextInt(6)) {
                    0 -> part.startAt(time)
                    1 -> part.endAt(time)
                    2 -> part.movedTo(time)
                    3 -> part.windowAt(time)
                    4 -> part.stepped(random.nextBoolean(), random.nextInt(-3, 4), rules.step * 5)
                    else -> part
                }
                val about = "$part"
                assertTrue(about, part.length in rules.shortest..rules.longest)
                assertTrue(about, part.window >= rules.from && part.windowEnd <= rules.to)
                assertTrue(about, part.start >= part.window && part.end <= part.windowEnd)
                assertEquals(about, 0, (part.start - rules.from) % rules.step)
                assertEquals(about, 0, (part.end - rules.from) % rules.step)
            }
        }
    }

    @Test fun aFingerTakesTheEndItIsNextTo() {
        fun grip(x: Float) = gripAt(x, start = 100f, end = 106f, reach = 40f)
        assertEquals(PartGrip.START, grip(70f))
        assertEquals(PartGrip.WHOLE, grip(103f))
        assertEquals(PartGrip.END, grip(130f))
        assertEquals(PartGrip.WHOLE, grip(300f))
        assertEquals(PartGrip.START, gripAt(115f, 100f, 900f, 40f))
        assertEquals(PartGrip.WHOLE, gripAt(500f, 100f, 900f, 40f))
    }
}
