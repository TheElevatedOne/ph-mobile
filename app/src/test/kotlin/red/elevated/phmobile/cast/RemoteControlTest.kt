package red.elevated.phmobile.cast

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

/** Does what it is told, a little late, and writes it down. */
internal class PretendSession : RemoteSession {
    override val link = MutableStateFlow<Link>(Link.Up)
    override val device = MutableStateFlow(DeviceState(volume = 30))
    @Volatile override var phoneAddress: InetAddress? = InetAddress.getLoopbackAddress()
    val done = CopyOnWriteArrayList<String>()
    @Volatile var slow = 0L
    @Volatile var refuses = emptySet<String>()
    @Volatile var breaksOnce = false
    @Volatile var hold: CompletableDeferred<Unit>? = null

    private suspend fun act(what: String, change: (DeviceState) -> DeviceState) {
        delay(slow)
        if (breaksOnce) { breaksOnce = false; throw IOException("the connection broke") }
        if (what in refuses) throw DeviceRefused(what)
        // One step for [report]: a test that has seen the note must not have its report overwritten by what belongs to the note.
        synchronized(done) {
            done += what
            device.update { change(it).copy(at = now()) }
        }
    }

    override suspend fun open() = Unit
    override suspend fun load(media: RemoteMedia, positionMs: Long, play: Boolean, speed: Float, muted: Boolean) {
        device.update { it.copy(phase = Phase.BUFFERING, positionMs = positionMs, at = now(), durationMs = media.durationMs) }
        hold?.await()
        act("load ${media.url} at ${positionMs / 1000}${if (play) "" else " paused"}${if (muted) " muted" else ""}${if (speed != 1f) " ×$speed" else ""}") {
            it.copy(phase = if (play) Phase.PLAYING else Phase.PAUSED, positionMs = positionMs, muted = muted, speed = speed, canSpeed = true)
        }
    }
    override suspend fun play() = act("play") { it.copy(phase = Phase.PLAYING) }
    override suspend fun pause() = act("pause") { it.copy(phase = Phase.PAUSED) }
    override suspend fun seek(positionMs: Long) = act("seek ${positionMs / 1000}") { it.copy(positionMs = positionMs) }
    override suspend fun stop() = act("stop") { it.copy(phase = Phase.STOPPED) }
    override suspend fun setSpeed(speed: Float) = act("speed $speed") { it.copy(speed = speed) }
    override suspend fun setMuted(muted: Boolean) = act("muted $muted") { it.copy(muted = muted) }
    override suspend fun setVolume(percent: Int) = act("volume $percent") { it.copy(volume = percent) }
    override suspend fun setDeviceMuted(muted: Boolean) = act("device muted $muted") { it.copy(deviceMuted = muted) }
    override suspend fun close() = Unit

    fun report(phase: Phase, positionMs: Long = device.value.positionMs) = synchronized(done) {
        device.update { it.copy(phase = phase, positionMs = positionMs, at = now()) }
    }
}

class RemoteControlTest {
    private val session = PretendSession()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = CopyOnWriteArrayList<String>()
    private var expiresAt: Long? = null
    private var hasFile = true
    private val control = RemoteControl(session, scope, { log += it }) { video ->
        listOfNotNull(
            RemoteControl.Way("direct", expiresAt) { RemoteMedia("${video.title}.m3u8", "x", "Video", durationMs = video.durationMs) },
            RemoteControl.Way("relay") { if (hasFile) RemoteMedia("${video.title}.mp4", "x", "Video", durationMs = video.durationMs) else null },
        )
    }
    private val video = CastVideo("a", durationMs = 600_000)
    private val state get() = control.state.value

    @After fun end() { scope.cancel() }

    private fun expect(vararg done: String) {
        runCatching { eventually { session.done.toList() == done.toList() } }
        assertEquals(done.toList(), session.done.toList())
    }

    @Test fun wishesShowAtOnce() {
        session.hold = CompletableDeferred()
        control.load(video, 100_000, true)
        assertEquals(Phase.BUFFERING, state.phase)
        assertTrue(state.playWhenReady)
        assertEquals(100_000L, state.positionAt(now() + 9_000))
        assertEquals(600_000L, state.durationMs)
        session.hold?.complete(Unit)
        eventually { state.phase == Phase.PLAYING }
        session.slow = 150
        control.play(false)
        assertFalse(state.playWhenReady)
        control.seek(300_000)
        assertEquals("stands still while it jumps", 300_000L, state.positionAt(now() + 9_000))
        control.setVolume(55)
        assertEquals(55, state.volume)
        control.setMuted(true)
        assertTrue(state.muted)
        eventually { state.phase == Phase.PAUSED && state.positionMs == 300_000L && session.done.size == 5 }
        assertEquals(setOf("load a.m3u8 at 100", "pause", "volume 55", "muted true", "seek 300"), session.done.toSet())
    }

    @Test fun onlyTheNewestWishIsSent() {
        control.load(video, 0, true)
        expect("load a.m3u8 at 0")
        session.slow = 300
        for (i in 1..50) { control.seek(i * 1000L); control.setVolume(i) }
        repeat(5) { control.changeVolume(-5) }
        assertEquals(25, state.volume)
        eventually { session.done.lastOrNull { it.startsWith("seek") } == "seek 50" && "volume 25" in session.done }
        assertTrue("${session.done}", session.done.size <= 15)
        // An old report in between must not show: the bar would jump back and forth.
        assertEquals(50, state.positionMs / 1000)
    }

    @Test fun triesTheNextWayWhenTheDeviceRefuses() {
        session.refuses = setOf("load a.m3u8 at 7")
        control.load(video, 7_000, true)
        expect("load a.mp4 at 7")
        eventually { state.phase == Phase.PLAYING }
    }

    @Test fun triesTheNextWayWhenItBreaksOff() {
        control.load(video, 7_000, true)
        eventually { state.phase == Phase.PLAYING }
        session.report(Phase.FAILED, 60_000)
        expect("load a.m3u8 at 7", "load a.mp4 at 60")
        session.report(Phase.FAILED, 90_000)
        eventually { state.phase == Phase.FAILED }
        assertEquals(CastProblem.CANNOT_PLAY, state.problem)
        assertEquals("a new attempt begins where it broke off", 90_000L, state.positionMs)
    }

    @Test fun saysWhenThereIsNoWay() {
        hasFile = false
        val only = RemoteControl(session, scope, { log += it }) { listOf(RemoteControl.Way("relay") { null }) }
        only.load(video, 0, true)
        eventually { only.state.value.problem == CastProblem.NO_FILE }
    }

    @Test fun asksForAFreshAddress() {
        expiresAt = System.currentTimeMillis() / 1000 - 5
        control.load(video, 33_000, true)
        eventually { state.phase == Phase.FAILED }
        assertEquals(CastProblem.EXPIRED, state.problem)
        assertEquals("not even tried", 0, session.done.size)
        expiresAt = System.currentTimeMillis() / 1000 + 61
        control.load(video, state.positionMs, true)
        expect("load a.m3u8 at 33")
        eventually { RemoteControl.Way("", expiresAt) { null }.isExpired }
        session.report(Phase.FAILED, 50_000)
        eventually { state.phase == Phase.FAILED }
        assertEquals(CastProblem.EXPIRED, state.problem)
        assertEquals(50_000L, state.positionMs)
    }

    @Test fun startsAgainAtTheEnd() {
        control.setRepeat(true)
        control.load(video, 0, true)
        eventually { state.phase == Phase.PLAYING }
        session.report(Phase.FINISHED, 600_000)
        expect("load a.m3u8 at 0", "load a.m3u8 at 0")
        control.setRepeat(false)
        eventually { state.phase == Phase.PLAYING }
        session.report(Phase.FINISHED, 600_000)
        eventually { state.phase == Phase.FINISHED }
        assertEquals(600_000L, state.positionMs)
        // Going back after the end plays again, like on the phone.
        control.seek(20_000)
        expect("load a.m3u8 at 0", "load a.m3u8 at 0", "load a.m3u8 at 20")
    }

    @Test fun theNextVideoReplacesTheOneThatStillLoads() {
        session.hold = CompletableDeferred()
        control.load(video, 50_000, true)
        eventually { session.device.value.phase == Phase.BUFFERING }
        session.hold = null // the first one goes on waiting, the next one does not
        control.load(CastVideo("b", durationMs = 60_000), 3_000, false)
        assertEquals(3_000L, state.positionMs)
        assertEquals(60_000L, state.durationMs)
        expect("load b.m3u8 at 3 paused")
        eventually { state.phase == Phase.PAUSED }
        assertEquals(3_000L, state.positionMs)
        assertFalse(state.playWhenReady)
    }

    @Test fun keepsWhatWasWishedWhileItLoaded() {
        session.hold = CompletableDeferred()
        control.load(video, 0, true)
        eventually { session.device.value.phase == Phase.BUFFERING }
        control.seek(80_000)
        control.play(false)
        control.setMuted(true)
        assertEquals(80_000L, state.positionMs)
        session.hold?.complete(Unit)
        expect("load a.m3u8 at 0", "muted true", "seek 80", "pause")
    }

    @Test fun carriesSoundAndSpeedOver() {
        control.setMuted(true)
        control.setSpeed(1.5f)
        control.load(video, 0, true)
        expect("load a.m3u8 at 0 muted ×1.5")
        eventually { state.phase == Phase.PLAYING }
        assertTrue(state.muted)
        assertEquals(1.5f, state.speed)
    }

    @Test fun followsTheDevice() {
        control.load(video, 0, true)
        eventually { state.phase == Phase.PLAYING }
        session.report(Phase.PAUSED, 9_000)
        eventually { !state.playWhenReady && state.positionMs == 9_000L }
        session.report(Phase.BUFFERING, 9_000)
        eventually { state.phase == Phase.BUFFERING }
        assertFalse("loading is no reason to call it playing", state.playWhenReady)
        session.report(Phase.PLAYING, 9_000)
        eventually { state.playWhenReady }
        session.report(Phase.STOPPED, 12_000)
        eventually { state.phase == Phase.STOPPED }
        assertFalse(state.playWhenReady)
        assertEquals(9.0, state.positionMs / 1000.0, 1.0)
    }

    @Test fun aBrokenConnectionIsNoRefusal() {
        control.load(video, 0, true)
        eventually { state.phase == Phase.PLAYING }
        session.breaksOnce = true
        control.play(false)
        expect("load a.m3u8 at 0", "pause")
        session.refuses = setOf("seek 5")
        control.seek(5_000)
        eventually { log.any { "seek 5" in it } }
        eventually("the wish stays although it was refused") { state.positionMs < 5_000 }
    }

    @Test fun stopIsSentOnlyForSomethingThatRuns() {
        control.stop()
        control.load(video, 0, true)
        eventually { state.phase == Phase.PLAYING }
        control.stop()
        assertEquals(Phase.IDLE, state.phase)
        expect("load a.m3u8 at 0", "stop")
        control.setVolume(80) // works without a video
        expect("load a.m3u8 at 0", "stop", "volume 80")
    }

    @Test fun reloadsAtTheSamePlace() {
        control.reload()
        control.load(video, 100_000, false)
        eventually { state.phase == Phase.PAUSED }
        control.reload()
        expect("load a.m3u8 at 100 paused", "load a.m3u8 at 100 paused")
    }
}
