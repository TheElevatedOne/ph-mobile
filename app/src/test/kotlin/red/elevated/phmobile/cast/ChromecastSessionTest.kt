package red.elevated.phmobile.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** Waits until [condition] holds; most things here happen on other threads. The limit is for a very busy computer. */
internal fun eventually(what: String = "it never happened", limitMs: Long = 15_000, condition: () -> Boolean) {
    val end = now() + limitMs
    while (!condition()) { if (now() > end) fail(what); Thread.sleep(10) }
}

/** Runs [start], which makes a video play from second [from], and gives a check of where it may be since then, however slow the computer is. */
internal suspend fun clock(from: Double, speed: Double = 1.0, start: suspend () -> Unit): (what: String, seconds: () -> Double) -> Unit {
    val before = now()
    start()
    val after = now()
    return { what, seconds ->
        val least = from + (now() - after) / 1000.0 * speed
        val found = seconds()
        val most = from + (now() - before) / 1000.0 * speed
        assertTrue("$what: $found is not between $least and $most", found in least - 0.1..most + 0.1)
    }
}

class ChromecastSessionTest {
    private val device = FakeChromecast()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = java.util.concurrent.CopyOnWriteArrayList<String>()
    /** Long enough for a busy computer, except where a test waits for the end of it. */
    private fun times(connect: Int = 5_000, launch: Long = 5_000) =
        ChromecastSession.Times(connect = connect, answer = 5_000, launch = launch, permission = 10_000, load = 5_000, beat = 100, silence = 2_000, poll = 200, giveUp = 4_000)
    private fun newSession(port: Int = device.port, times: ChromecastSession.Times = times()) = ChromecastSession(listOf(device.address), port, LanSockets.Plain, scope, { log += it }, times)
    private val session = newSession()
    private val media = RemoteMedia("https://cdn.example/master.m3u8?h=1&e=2", "application/x-mpegURL", "Video", mp4Pieces = true, durationMs = 600_000)
    private val state get() = session.device.value

    @After fun end() { scope.cancel(); device.close() }

    private fun test(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(60_000) { block() } }

    @Test fun playsAVideoFromBeginningToEnd() = test {
        session.open()
        assertEquals(40, state.volume)
        assertEquals(device.address, session.phoneAddress)
        val place = clock(90.0, 1.5) { session.load(media, 90_000, play = true, speed = 1.5f, muted = false) }
        val load = device.loads.single()
        val sent = load.part("media") ?: error("no media")
        assertEquals(media.url, sent.text("contentId"))
        assertEquals("application/x-mpegURL", sent.text("contentType"))
        assertEquals("BUFFERED", sent.text("streamType"))
        assertEquals("fmp4", sent.text("hlsVideoSegmentFormat"))
        assertEquals("Video", sent.part("metadata")?.text("title"))
        assertEquals(90.0, load.number("currentTime"))
        assertEquals(1.5, load.number("playbackRate"))
        assertEquals(Phase.PLAYING, state.phase)
        assertEquals(600_000L, state.durationMs)
        assertTrue(state.canSeek && state.canSpeed)

        // The clock runs one and a half times as fast, here as there.
        Thread.sleep(600)
        place("here") { state.positionAt(now()) / 1000.0 }
        place("there") { device.position() ?: 0.0 }

        session.pause()
        assertEquals(Phase.PAUSED, state.phase)
        session.seek(300_000)
        assertEquals(300_000L, state.positionAt(now() + 5_000))
        session.setSpeed(3f) // more than a Chromecast can
        session.play()
        assertEquals(2f, state.speed)
        session.setMuted(true)
        assertTrue(state.muted && !state.deviceMuted)
        session.setVolume(65)
        assertEquals(65, state.volume)
        assertEquals(0.65, device.volume(), 0.001)
        session.setDeviceMuted(true)
        assertTrue(state.deviceMuted)

        device.finish()
        session.device.first { it.phase == Phase.FINISHED }
        assertEquals(600_000L, state.positionMs)
        session.close()
        // Nobody answers "CLOSE": it is on its way when the phone is done.
        eventually { "CLOSE" in device.commands }
        assertEquals(listOf("LAUNCH", "LOAD", "PAUSE", "SEEK 300.0", "SET_PLAYBACK_RATE 2.0", "PLAY", "SET_VOLUME {\"muted\":true}", "SET_VOLUME", "SET_VOLUME", "STOP", "CLOSE"), device.commands)
    }

    @Test fun namesThePieceFormatOnlyIfItIsNotTheUsualOne() = test {
        session.open()
        for ((pieces, told) in listOf(true to "fmp4", false to null, null to null)) {
            session.load(media.copy(mp4Pieces = pieces), 0, play = true, speed = 1f, muted = false)
            assertEquals(told, device.loads.last().part("media")?.text("hlsSegmentFormat"))
            assertEquals(told, device.loads.last().part("media")?.text("hlsVideoSegmentFormat"))
        }
    }

    @Test fun aMutedVideoIsSilentFromTheFirstMoment() = test {
        session.open()
        session.load(media, 0, play = true, speed = 1f, muted = true)
        assertEquals(false, device.loads.single().flag("autoplay"))
        assertEquals(listOf("LAUNCH", "LOAD", "SET_VOLUME {\"muted\":true}", "PLAY"), device.commands)
        assertEquals(Phase.PLAYING, state.phase)
    }

    @Test fun saysWhenTheDeviceRefuses() = test {
        device.refuses = { true }
        session.open()
        try {
            session.load(media, 0, play = true, speed = 1f, muted = false)
            fail("loaded")
        } catch (e: DeviceRefused) {
            assertTrue(e.message, e.message.orEmpty().contains("LOAD_FAILED 104"))
        }
        // It is still there for the next one.
        device.refuses = { false }
        session.load(media, 0, play = false, speed = 1f, muted = false)
        assertEquals(Phase.PAUSED, state.phase)
        device.breakVideo()
        val broken = session.device.first { it.phase == Phase.FAILED }
        assertEquals("the place is kept although the device says 0", 0L, broken.positionMs)
    }

    @Test fun keepsThePlaceWhenAVideoBreaksOff() = test {
        session.open()
        val before = now()
        session.load(media, 200_000, play = true, speed = 1f, muted = false)
        device.breakVideo()
        val broken = session.device.first { it.phase == Phase.FAILED }.positionMs
        assertTrue("$broken", broken in 199_900..200_100 + now() - before)
    }

    @Test fun comesBackAfterTheNetworkWasGone() = test {
        session.open()
        val place = clock(100.0) { session.load(media, 100_000, play = true, speed = 1f, muted = false) }
        device.isOffline = true
        session.link.first { it == Link.Retrying }
        val paused = async { session.pause() } // waits for the connection
        Thread.sleep(700)
        place("the video goes on over there") { state.positionAt(now()) / 1000.0 }
        device.isOffline = false
        session.link.first { it == Link.Up }
        paused.await()
        assertEquals("PAUSED", device.state())
        assertEquals(Phase.PAUSED, state.phase)
        assertEquals("the receiver was not started again", 1, device.commands.count { it == "LAUNCH" })
        assertEquals("nor the video loaded", 1, device.loads.size)
    }

    @Test fun givesUpWhenTheDeviceStaysAway() = test {
        session.open()
        device.isOffline = true
        assertEquals(Link.Down(CastProblem.LOST), session.link.first { it is Link.Down })
        try { session.setVolume(3); fail("sent") } catch (e: CastException) { assertEquals(CastProblem.LOST, e.problem) }
        session.close()
    }

    @Test fun noticesASilentDevice() = test {
        session.open()
        eventually { device.pings >= 3 }
        device.answersPings = false
        eventually("a dead connection was not noticed") { device.connections >= 2 }
        device.answersPings = true
        session.link.first { it == Link.Up }
    }

    @Test fun followsTheRemoteControlOfTheTv() = test {
        session.open()
        session.load(media, 0, play = true, speed = 1f, muted = false)
        device.pauseThere()
        session.device.first { it.phase == Phase.PAUSED }
        device.home()
        assertEquals(Link.Down(CastProblem.STOPPED_THERE), session.link.first { it is Link.Down })
        session.device.first { it.phase == Phase.STOPPED } // comes right after the reason
        session.close()
        assertFalse("nothing of others is stopped", "STOP" in device.commands)
    }

    @Test fun leavesTheDeviceToAnotherPhone() = test {
        session.open()
        session.load(media, 0, play = true, speed = 1f, muted = false)
        device.takeOver()
        assertEquals(Link.Down(CastProblem.TAKEN_OVER), session.link.first { it is Link.Down })
        session.close()
        assertFalse("the other video goes on", "STOP" in device.commands)
        assertEquals("PLAYING", device.state())
    }

    @Test fun waitsForSomebodyToPressAllow() = test {
        device.asksThere = true
        val session = newSession(times = times(launch = 500))
        val opened = async { session.open() }
        session.link.first { it == Link.Asking }
        Thread.sleep(1_000) // longer than a receiver may take that does not ask
        device.allow(true)
        opened.await()
        assertEquals(Link.Up, session.link.value)
    }

    @Test fun acceptsANo() = test {
        device.asksThere = true
        val opened = async { runCatching { session.open() } }
        session.link.first { it == Link.Asking }
        device.allow(false)
        assertEquals(CastProblem.NOT_ALLOWED, (opened.await().exceptionOrNull() as? CastException)?.problem)
    }

    @Test fun nobodyAnswers() = test {
        // A port that is taken but not listened at. One that was only closed could belong to somebody else by now.
        Socket().use { taken ->
            taken.bind(InetSocketAddress(device.address, 0))
            val e = runCatching { newSession(taken.localPort).open() }.exceptionOrNull()
            assertEquals("$e", CastProblem.UNREACHABLE, (e as? CastException)?.problem)
        }
        // Something else listens there, and it speaks no TLS.
        TinyServer { _, _, out -> out.reply("200 OK", ByteArray(0)) }.use { web ->
            val wrong = newSession(web.port, times(connect = 1_000))
            assertEquals(CastProblem.UNREACHABLE, (runCatching { wrong.open() }.exceptionOrNull() as? CastException)?.problem)
        }
    }

    @Test fun rubbishEndsTheConnectionAndNotTheApp() = test {
        session.open()
        session.load(media, 0, play = true, speed = 1f, muted = false)
        for (text in listOf("", "null", "[]", "7", "{", "{\"type\":5}", "[".repeat(30_000), "{\"type\":\"RECEIVER_STATUS\",\"status\":[1]}", "{\"type\":\"RECEIVER_STATUS\",\"status\":{\"volume\":3,\"applications\":[7,{\"sessionId\":\"session-1\"}]}}")) device.say(CastNamespace.RECEIVER, text)
        for (text in listOf("{\"type\":\"MEDIA_STATUS\"}", "{\"type\":\"MEDIA_STATUS\",\"status\":[3,{\"mediaSessionId\":\"x\"}]}")) device.say(CastNamespace.MEDIA, text)
        session.pause()
        assertEquals("messages without sense are passed over", 1, device.connections)
        device.sendRubbish(byteArrayOf(0x7f, 1, 2, 3, 4, 5))
        eventually { device.connections == 2 }
        session.link.first { it == Link.Up }
        session.play()
        assertEquals("PLAYING", device.state())
    }

    @Test fun commandsWithoutAVideoAreRefused() = test {
        session.open()
        try { session.play(); fail("played") } catch (_: DeviceRefused) { }
        session.stop()
        assertNull(device.state())
        assertEquals(0, log.count { "no answer" in it })
        try { session.seek(5); fail("jumped") } catch (_: IOException) { }
    }
}
