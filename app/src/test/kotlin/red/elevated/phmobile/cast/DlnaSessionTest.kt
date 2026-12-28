package red.elevated.phmobile.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

class DlnaSessionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val times = DlnaSession.Times(poll = 60, hurry = 20, permission = 10_000, asking = 400, start = 5_000, refusal = 800, settle = 1_500, again = 100, giveUp = 4_000)
    private var tv = FakeTv()
    private val media = RemoteMedia("http://127.0.0.1:1/ab/video.mp4", "video/mp4", "Video", durationMs = 600_000, sizeBytes = 1000)

    @After fun end() { scope.cancel(); tv.close() }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(60_000) { block() } }

    private suspend fun session(): DlnaSession {
        val http = LanHttp(LanSockets.Plain)
        val found = Upnp.tv(http.get(tv.description).body, tv.description) ?: error("no TV")
        return DlnaSession(found, LanSockets.Plain, scope, { log += it }, times)
    }

    @Test fun playsAVideoFromBeginningToEnd() = test {
        val s = session().apply { open() }
        assertEquals("12 of 40", 30, s.device.value.volume)
        assertEquals("127.0.0.1", s.phoneAddress?.hostAddress)
        s.load(media, 0, play = true, speed = 1f, muted = false)
        assertEquals(media.url, tv.address)
        assertTrue(tv.note.orEmpty().contains("<dc:title>Video</dc:title>"))
        s.device.first { it.phase == Phase.PLAYING }
        Thread.sleep(500)
        eventually("the clocks here and there differ") { abs(tv.position() - s.device.value.positionAt(now()) / 1000.0) < 0.7 }

        s.pause()
        assertEquals(Phase.PAUSED, s.device.value.phase)
        s.seek(125_000)
        assertEquals(125_000L, s.device.value.positionAt(now()))
        s.play()
        s.device.first { it.phase == Phase.PLAYING }
        s.setVolume(50)
        assertEquals("50 % of 40", 20, tv.volume())
        tv.jumpToEnd()
        val end = s.device.first { it.phase.isOver }
        assertEquals(Phase.FINISHED, end.phase)
        s.close()
        assertEquals(listOf("SetAVTransportURI", "Play", "Pause", "Seek 00:02:05", "Play", "SetVolume 20", "Stop"), tv.commands)
    }

    @Test fun startsInTheMiddle() = test {
        tv.refusedSeeks = 2 // it is not ready to jump right after the start
        val s = session().apply { open() }
        val shown = async { s.device.first { it.phase == Phase.PLAYING } }
        val before = now()
        s.load(media, 240_000, play = true, speed = 1f, muted = false)
        fun fits(seconds: Double) = seconds in 239.0..241.0 + (now() - before) / 1000.0
        assertTrue("${tv.position()}", fits(tv.position()))
        assertTrue("never shows the beginning", fits(shown.await().positionMs / 1000.0))
        assertEquals(listOf("SetAVTransportURI", "Play", "Seek 00:04:00", "Seek 00:04:00", "Seek 00:04:00"), tv.commands)
    }

    @Test fun waitsWithAPausedVideo() = test {
        val s = session().apply { open() }
        s.load(media, 60_000, play = false, speed = 1f, muted = false)
        assertEquals(Phase.PAUSED, s.device.value.phase)
        s.seek(90_000)
        Thread.sleep(700)
        assertEquals("the TV is not told to play before the user wants it", listOf("SetAVTransportURI"), tv.commands)
        assertEquals(Phase.PAUSED, s.device.value.phase)
        assertEquals(90_000L, s.device.value.positionAt(now()))
        val before = now()
        s.play()
        assertTrue("${tv.position()}", tv.position() in 89.0..91.0 + (now() - before) / 1000.0)
    }

    /** Paused at 0:04 on the phone, then "Play" on a TV that takes a while to load. */
    @Test fun aPausedVideoGoesOnWhereItStood() = test {
        tv.loadsMs = Long.MAX_VALUE / 1_000_000 // until this test has seen the circle
        tv.lag = 2
        val s = session().apply { open() }
        s.load(media, 4_000, play = false, speed = 1f, muted = false)
        val seen = java.util.concurrent.CopyOnWriteArrayList<DeviceState>()
        val watch = launch(Dispatchers.Default) { s.device.collect { seen += it } }
        eventually { seen.lastOrNull()?.phase == Phase.PAUSED }
        val playing = async(Dispatchers.Default) { s.play() }
        eventually { seen.last().phase == Phase.BUFFERING }
        tv.loadsMs = 1
        playing.await()
        eventually { seen.last().phase == Phase.PLAYING }
        eventually("the clocks here and there differ") { abs(tv.position() - s.device.value.positionAt(now()) / 1000.0) < 0.7 }
        watch.cancel()
        assertEquals(listOf("SetAVTransportURI", "Play", "Seek 00:00:04"), tv.commands)
        assertTrue("never shows the beginning: ${seen.map { it.positionMs }}", seen.all { it.positionMs >= 4_000 })
        val phases = seen.map { it.phase }
        assertEquals("a circle, then the video", listOf(Phase.PAUSED, Phase.BUFFERING, Phase.PLAYING), phases.filterIndexed { i, p -> i == 0 || p != phases[i - 1] })
    }

    @Test fun aShortJumpDoesNotFlicker() = test {
        val s = session().apply { open() }
        s.load(media, 100_000, play = true, speed = 1f, muted = false)
        s.device.first { it.phase == Phase.PLAYING }
        tv.positionLag = 4
        for (to in listOf(104_000L, 101_000L)) {
            s.seek(to)
            repeat(12) {
                val shown = s.device.value.positionAt(now())
                assertTrue("$shown after a jump to $to", shown in to - 500..to + 2_500)
                delay(40)
            }
        }
    }

    @Test fun oldReportsDoNotFlicker() = test {
        val s = session().apply { open() }
        s.load(media, 0, play = true, speed = 1f, muted = false)
        s.device.first { it.phase == Phase.PLAYING }
        tv.lag = 3
        val seen = java.util.concurrent.CopyOnWriteArrayList<Phase>()
        val watch = async(Dispatchers.Default) { s.device.collect { seen += it.phase } }
        s.pause()
        seen.clear()
        eventually { seen.size >= 5 } // more than it lags behind
        assertEquals("no 'playing' after 'pause'", setOf(Phase.PAUSED), seen.toSet())
        s.play()
        seen.clear()
        eventually { seen.size >= 5 }
        assertFalse("no 'paused' after 'play'", Phase.PAUSED in seen)
        assertEquals(Phase.PLAYING, s.device.value.phase)
        watch.cancel()
    }

    @Test fun followsTheRemoteControlOfTheTv() = test {
        val s = session().apply { open() }
        s.load(media, 0, play = true, speed = 1f, muted = false)
        s.device.first { it.phase == Phase.PLAYING }
        tv.pauseThere()
        s.device.first { it.phase == Phase.PAUSED }
        s.play()
        s.device.first { it.phase == Phase.PLAYING }
        tv.stopThere()
        assertEquals(Phase.STOPPED, s.device.first { it.phase.isOver }.phase)
    }

    @Test fun leavesTheTvToAnotherPhone() = test {
        val s = session().apply { open() }
        s.load(media, 0, play = true, speed = 1f, muted = false)
        s.device.first { it.phase == Phase.PLAYING }
        val before = tv.questions.get()
        eventually { tv.questions.get() >= before + 2 } // by now the phone has seen its own video there
        tv.takeOver()
        assertEquals(Link.Down(CastProblem.TAKEN_OVER), s.link.first { it is Link.Down })
        s.device.first { it.phase == Phase.STOPPED }
        s.close()
        assertEquals("the other video goes on", "PLAYING", tv.state())
    }

    @Test fun aTvThatNeverStartsHasFailed() = test {
        tv.plays = false
        val s = session().apply { open() }
        s.load(media, 0, play = true, speed = 1f, muted = false)
        assertEquals(Phase.FAILED, s.device.first { it.phase.isOver }.phase)
    }

    @Test fun aRefusalIsPassedOn() = test {
        tv.refusesAddress = true
        val s = session().apply { open() }
        try { s.load(media, 0, play = true, speed = 1f, muted = false); fail("loaded") } catch (e: DeviceRefused) { assertTrue(e.message, "714" in e.message.orEmpty()) }
    }

    @Test fun comesBackAfterTheNetworkWasGone() = test {
        val s = session().apply { open() }
        s.load(media, 0, play = true, speed = 1f, muted = false)
        s.device.first { it.phase == Phase.PLAYING }
        tv.isOffline = true
        s.link.first { it == Link.Retrying }
        tv.isOffline = false
        s.link.first { it == Link.Up }
        assertEquals(Phase.PLAYING, s.device.value.phase)
        tv.isOffline = true
        assertEquals(Link.Down(CastProblem.LOST), s.link.first { it is Link.Down })
    }

    @Test fun givesTheSoundBack() = test {
        val s = session().apply { open() }
        s.load(media, 0, play = true, speed = 1f, muted = true)
        assertTrue(tv.isMuted())
        assertEquals("silent before the first picture", listOf("SetMute 1", "SetAVTransportURI", "Play"), tv.commands)
        s.close()
        assertFalse(tv.isMuted())
    }

    @Test fun leavesASilentTvSilent() = test {
        val first = session().apply { open(); setDeviceMuted(true); close() }
        assertTrue("muted with the TV's own control", tv.isMuted())
        assertTrue(first.device.value.deviceMuted)
        val s = session().apply { open() }
        s.setMuted(false) // "sound on" for the video is no reason to make the TV loud
        s.close()
        assertTrue(tv.isMuted())
    }

    @Test fun loudspeakersAreRefused() = test {
        tv.close()
        tv = FakeTv("http-get:*:audio/mpeg:*,http-get:*:audio/L16:*")
        assertEquals(CastProblem.NO_PICTURE, (runCatching { session().open() }.exceptionOrNull() as? CastException)?.problem)
    }

    @Test fun nobodyAnswers() = test {
        val s = session()
        tv.isOffline = true
        assertEquals(CastProblem.UNREACHABLE, (runCatching { s.open() }.exceptionOrNull() as? CastException)?.problem)
    }

    @Test fun strangeAnswersHaveLimits() = test {
        suspend fun outcome(readMs: Int = 10_000, answer: (java.io.OutputStream) -> Unit) =
            TinyServer { _, _, out -> answer(out) }.use { server -> runCatching { LanHttp(LanSockets.Plain, readMs = readMs).get(server.url) } }
        fun text(s: String): (java.io.OutputStream) -> Unit = { it.write(s.toByteArray()); it.flush() }
        assertEquals("abcde", outcome(answer = text("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n2;x=1\r\nde\r\n0\r\n\r\n")).getOrThrow().body)
        assertEquals("rest", outcome(answer = text("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.0 200 OK\n\nrest")).getOrThrow().body)
        val broken = listOf<(java.io.OutputStream) -> Unit>(
            text(""), text("SSH-2.0-x\r\n"), text("HTTP/1.1 200 OK\r\nContent-Length: 999999999\r\n\r\n"),
            text("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n7fffffff\r\n"), text("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n"),
            { out -> out.write("HTTP/1.1 200 OK\r\n\r\n".toByteArray()); val block = ByteArray(65_536); while (true) out.write(block) },
            { out -> out.write("HTTP/1.1 200 OK\r\n".toByteArray()); while (true) out.write("X: y\r\n".toByteArray()) },
            { out -> while (true) out.write('a'.code) },
            { out -> out.write("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nabc".toByteArray()); out.flush(); Thread.sleep(3_000) },
        )
        broken.forEachIndexed { i, answer -> assertTrue("$i", outcome(500, answer).exceptionOrNull() is java.io.IOException) }
    }
}
