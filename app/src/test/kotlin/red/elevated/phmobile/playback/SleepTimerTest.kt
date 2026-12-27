package red.elevated.phmobile.playback

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class SleepTimerTest {
    private class Player : SleepTarget {
        override var volume = 1f
        override var playing = true
        override var untilEndMs: Long? = null
        override fun pause() { playing = false }
    }

    private val player = Player()
    private var now = 1_000L
    private var slept = 0
    /** The test moves the clock and calls tick() itself, so the timer's own loop never gets to run. */
    private object Never : CoroutineDispatcher() { override fun dispatch(context: CoroutineContext, block: Runnable) = Unit }
    private val timer = SleepTimer(CoroutineScope(Never), player, onSlept = { slept++ }, clock = { now })

    private fun at(seconds: Int) { now = 1_000L + seconds * 1000L; timer.tick() }

    @Test fun pausesWhenTheTimeIsUp() {
        timer.set(SleepSetting.After(15))
        assertEquals(SleepState(SleepSetting.After(15), 900_000), timer.state.value)
        at(600)
        assertEquals(300_000L, timer.state.value.leftMs)
        assertTrue(player.playing)
        at(900)
        assertFalse(player.playing)
        assertEquals(SleepState(), timer.state.value)
        assertEquals(1, slept)
    }

    @Test fun theSoundGoesDownAndComesBack() {
        player.volume = 0.8f
        timer.set(SleepSetting.After(15))
        at(889)
        assertEquals(0.8f, player.volume, 0f)
        at(892)
        assertEquals(0.8f * 0.64f, player.volume, 0.001f)
        at(895)
        assertEquals(0.8f * 0.25f, player.volume, 0.001f)
        at(899)
        assertTrue(player.volume < 0.01f)
        at(900)
        assertEquals("ready for the next time", 0.8f, player.volume, 0f)
    }

    @Test fun moreTimeBringsTheSoundBack() {
        timer.set(SleepSetting.After(15))
        at(897)
        assertTrue(player.volume < 0.2f)
        timer.extend()
        assertEquals(1f, player.volume, 0f)
        assertEquals(SleepSetting.After(30), timer.state.value.setting)
        assertEquals(903_000L, timer.state.value.leftMs)
        at(900)
        assertTrue(player.playing)
        at(1800)
        assertFalse(player.playing)
    }

    @Test fun theUsersVolumeCountsDuringTheFade() {
        timer.set(SleepSetting.After(15))
        at(895)
        player.volume = 0.6f // the user turned it up again
        at(896)
        assertEquals(0.6f * 0.16f, player.volume, 0.001f)
        at(900)
        assertEquals(0.6f, player.volume, 0f)
        // Muted in the last moment: stays muted.
        player.playing = true
        now = 1_000
        timer.set(SleepSetting.After(15))
        at(898)
        player.volume = 0f
        at(900)
        assertEquals(0f, player.volume, 0f)
    }

    @Test fun switchingItOffBringsTheSoundBack() {
        timer.set(SleepSetting.After(15))
        at(898)
        timer.set(SleepSetting.Off)
        assertEquals(1f, player.volume, 0f)
        at(2000)
        assertTrue(player.playing)
        assertEquals(0, slept)
    }

    @Test fun endOfVideoStopsWhatWouldFollow() {
        assertFalse("off: the next video may start", timer.videoEnded())
        timer.set(SleepSetting.EndOfVideo)
        assertNull("the length isn't known yet", timer.state.value.leftMs)
        player.untilEndMs = 60_000
        timer.tick()
        assertEquals(60_000L, timer.state.value.leftMs)
        player.untilEndMs = 5_000
        timer.tick()
        assertEquals(0.25f, player.volume, 0.001f)
        assertTrue(timer.videoEnded())
        assertEquals(1f, player.volume, 0f)
        assertEquals(SleepState(), timer.state.value)
        assertFalse("only once", timer.videoEnded())
        timer.extend() // off: nothing to extend
        assertEquals(SleepState(), timer.state.value)
    }

    @Test fun aPausedVideoNeedsNoMessage() {
        timer.set(SleepSetting.After(15))
        player.playing = false
        at(900)
        assertEquals(0, slept)
        assertEquals(SleepState(), timer.state.value)
    }
}
