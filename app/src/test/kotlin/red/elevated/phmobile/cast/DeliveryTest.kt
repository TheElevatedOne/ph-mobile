package red.elevated.phmobile.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.URI

class DeliveryTest {
    private val bytes = ByteArray(50_000) { it.toByte() }
    private val site = TinyServer { head, _, out ->
        when {
            ".m3u8" in head.first -> out.reply("200 OK", "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4,\n1.m4s\n".toByteArray())
            "old" in head.first -> out.reply("410 Gone", ByteArray(0))
            else -> out.reply("206 Partial Content", bytes, "Content-Range: bytes 0-${bytes.size - 1}/${bytes.size}")
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = OkHttpClient()
    private val session = PretendSession()
    private var isReachable = true
    private val deliveries = ArrayList<Delivery>()
    private fun delivery(kind: DeviceKind) = Delivery(kind, session, scope, client, isPhoneReachable = { isReachable }) { "Video" }.also { deliveries += it }

    private val hls = "${site.url}master.m3u8?h=x"
    private val video = CastVideo("the real title", 60_000, 1280, 720, hls, 1234, mp4 = { "${site.url}v.mp4?sig=a" })

    @After fun end() { deliveries.forEach { it.close() }; scope.cancel(); site.close(); client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll() }

    /** Loads an address like a device does. */
    private fun load(url: String): ByteArray? = try { URI(url).toURL().openStream().use { it.readBytes() } } catch (_: IOException) { null }

    @Test fun aChromecastLoadsFromTheSiteItself() = runBlocking {
        val (direct, relayed) = delivery(DeviceKind.CHROMECAST).ways(video)
        assertEquals(1234L, direct.expiresAt)
        assertEquals(RemoteMedia(hls, "application/x-mpegURL", "Video", mp4Pieces = true, durationMs = 60_000, width = 1280, height = 720), direct.open())
        assertNull("the relay gets new addresses by itself", relayed.expiresAt)
        assertEquals("video/mp4", relayed.open()?.type)
    }

    @Test fun aTvGetsTheFileFromThePhone() = runBlocking {
        val delivery = delivery(DeviceKind.DLNA)
        val media = delivery.ways(video).single().open() ?: error("nothing")
        assertEquals("http", media.url.toHttpUrl().scheme)
        assertEquals("127.0.0.1", media.url.toHttpUrl().host)
        assertFalse("the site does not show in the address", media.url.contains(site.port.toString()))
        assertEquals(bytes.size.toLong(), media.sizeBytes)
        assertEquals("Video", media.title)
        assertArrayEquals(bytes, load(media.url))

        val next = delivery.ways(CastVideo("b", mp4 = { "${site.url}b.mp4" })).single()
        assertNull("the video before is not handed out any more", load(media.url))
        assertArrayEquals(bytes, load(next.open()?.url ?: error("nothing")))
        delivery.close()
        assertNull(load(media.url))
    }

    @Test fun aDownloadNeedsNoSite() = runBlocking {
        val file = object : LocalVideo {
            override val length = 7L
            override fun open(from: Long) = "content".byteInputStream().also { it.skip(from) }
        }
        for (kind in DeviceKind.entries) {
            val media = delivery(kind).ways(CastVideo("t", hls = hls, mp4 = video.mp4, file = file)).single().open() ?: error("nothing")
            assertEquals("content", load(media.url)?.decodeToString())
        }
        assertEquals(0, site.requests.size)
    }

    @Test fun saysWhyNot() = runBlocking {
        fun problem(kind: DeviceKind, video: CastVideo): CastProblem? {
            val control = RemoteControl(session, scope, ways = delivery(kind)::ways)
            control.load(video, 0, true)
            eventually { control.state.value.phase == Phase.FAILED }
            control.close()
            return control.state.value.problem
        }
        assertEquals("clips have no MP4 file", CastProblem.NO_FILE, problem(DeviceKind.DLNA, CastVideo("t", hls = hls)))
        assertEquals(CastProblem.NO_FILE, problem(DeviceKind.DLNA, CastVideo("t", mp4 = { null })))
        assertEquals("the site's own errors are no crash", CastProblem.CANNOT_PLAY, problem(DeviceKind.DLNA, CastVideo("t", mp4 = { error("rate limited") })))
        assertEquals("nor is an address that stays too old", CastProblem.CANNOT_PLAY, problem(DeviceKind.DLNA, CastVideo("t", mp4 = { "${site.url}old.mp4" })))
        isReachable = false
        assertEquals(CastProblem.NO_ACCESS, problem(DeviceKind.DLNA, video))
        assertEquals("directly it works without", "application/x-mpegURL", delivery(DeviceKind.CHROMECAST).ways(video).first().open()?.type)
    }

    @Test fun movesWithThePhone() = runBlocking {
        val delivery = delivery(DeviceKind.DLNA)
        assertFalse(delivery.hasMoved)
        val before = delivery.ways(video).single().open()?.url ?: error("nothing")
        assertFalse(delivery.hasMoved)
        session.phoneAddress = InetAddress.getByName("127.0.0.2")
        assertTrue(delivery.hasMoved)
        val after = delivery.ways(video).single().open()?.url ?: error("nothing")
        assertEquals("127.0.0.2", after.toHttpUrl().host)
        assertFalse(delivery.hasMoved)
        assertNull(load(before))
        assertArrayEquals(bytes, load(after))
        session.phoneAddress = null
        assertTrue(runCatching { delivery.ways(video).single().open() }.exceptionOrNull() is IOException)
    }
}
