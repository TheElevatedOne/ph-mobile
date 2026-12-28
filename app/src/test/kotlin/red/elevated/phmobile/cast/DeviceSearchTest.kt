package red.elevated.phmobile.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread

class DeviceSearchTest {
    private val v4 = InetAddress.getByName("192.168.1.30")
    private val v6 = InetAddress.getByName("fe80::1")

    @Test fun readsWhatAChromecastSaysAboutItself() {
        val text = mapOf("id" to "0123456789abcdef", "md" to "Chromecast", "fn" to "Obývačka", "ca" to "4101", "rs" to "")
        val d = DeviceSearch.chromecast("Chromecast-0123456789abcdef", text, listOf(v6, v4), 8009, null) ?: error("no device")
        assertEquals("Obývačka", d.name)
        assertEquals("cast:0123456789abcdef", d.id)
        assertEquals(DeviceKind.CHROMECAST, d.kind)
        assertEquals("IPv4 goes first", listOf(v4, v6), (d.target as CastDevice.Cast).hosts)
    }

    @Test fun leavesOutLoudspeakersAndBrokenAnswers() {
        // A loudspeaker, a group of them; a device that does not say what it can do stays in the list.
        assertNull(DeviceSearch.chromecast("s", mapOf("fn" to "Mini", "ca" to "2052"), listOf(v4), 8009, null))
        assertNull(DeviceSearch.chromecast("s", mapOf("fn" to "Group", "ca" to "199172"), listOf(v4), 32000, null))
        assertEquals("s", DeviceSearch.chromecast("s", emptyMap(), listOf(v4), 8009, null)?.name)
        assertNull(DeviceSearch.chromecast("s", mapOf("fn" to "TV"), emptyList(), 8009, null))
        assertNull(DeviceSearch.chromecast("s", mapOf("fn" to "TV"), listOf(v4), 0, null))
    }

    @Test fun addressesAsPeopleTypeThem() {
        fun parsed(text: String) = DeviceAddress.parse(text)?.let { Triple(it.host, it.port, it.description?.toString()) }
        assertEquals(Triple("192.168.1.20", null, null), parsed(" 192.168.1.20 "))
        assertEquals(Triple("192.168.1.20", 8009, null), parsed("192.168.1.20:8009"))
        assertEquals(Triple("tv.fritz.box", null, null), parsed("tv.fritz.box"))
        assertEquals(Triple("fe80::1%wlan0", 8009, null), parsed("[fe80::1%wlan0]:8009"))
        assertEquals(Triple("10.0.2.2", 8200, "http://10.0.2.2:8200/d.xml"), parsed("http://10.0.2.2:8200/d.xml"))
        for (wrong in listOf("", "  ", "my tv", "192.168.1.20:99999", "192.168.1.20:", "https://192.168.1.20/", "ftp://a/b", "a:b:c", "http://", "x/y")) assertNull(wrong, DeviceAddress.parse(wrong))
    }

    /** The question goes out and the answer comes back over real sockets; the wrong answers in between do no harm. */
    @Test fun asksOverUdpUntilCancelled() = runBlocking {
        val tv = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val questions = java.util.concurrent.atomic.AtomicInteger()
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(2000), 2000)
            runCatching {
                while (true) {
                    tv.receive(packet)
                    questions.incrementAndGet()
                    for (text in listOf("rubbish", "HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nLOCATION: http://10.9.9.9/\r\n\r\n",
                        "HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nLOCATION: http://127.0.0.1:81/d.xml\r\n\r\n")) {
                        tv.send(DatagramPacket(text.toByteArray(), text.length, packet.socketAddress))
                    }
                }
            }
        }
        val found = java.util.concurrent.CopyOnWriteArrayList<HttpUrl>()
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val asking = async(Dispatchers.IO) { Ssdp.ask(socket, InetSocketAddress(tv.localAddress, tv.localPort)) { found += it } }
        // It asks again, in case the first question was lost.
        withTimeout(20_000) { while (questions.get() < 2 || found.size < 2) delay(10) }
        asking.cancel()
        assertTrue("it ends with the coroutine", runCatching { asking.await() }.exceptionOrNull() is CancellationException)
        tv.close()
        assertEquals(setOf("http://127.0.0.1:81/d.xml".toHttpUrl()), found.toSet())
        assertTrue(socket.isClosed)
    }

    /** The socket can be closed a moment before the search has noticed that it was cancelled. */
    @Test fun aClosedSocketIsNoFailure() = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress())
        val asking = async(Dispatchers.IO) { Ssdp.ask(socket, InetSocketAddress(InetAddress.getLoopbackAddress(), 9)) { } }
        delay(100)
        socket.close()
        withTimeout(10_000) { asking.await() }
    }

    @Test fun asksOneAddressAndStopsAfterItsAnswer() = runBlocking {
        DatagramSocket(0, InetAddress.getLoopbackAddress()).use { tv ->
            thread(isDaemon = true) {
                runCatching {
                    val packet = DatagramPacket(ByteArray(2000), 2000).also(tv::receive)
                    val text = "HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\nLOCATION: http://127.0.0.1:81/d.xml\r\n\r\n"
                    tv.send(DatagramPacket(text.toByteArray(), text.length, packet.socketAddress))
                }
            }
            val socket = DatagramSocket(0, InetAddress.getLoopbackAddress())
            val before = now()
            assertEquals("http://127.0.0.1:81/d.xml".toHttpUrl(), Ssdp.first(socket, InetSocketAddress(tv.localAddress, tv.localPort), 5_000))
            assertTrue(socket.isClosed)
            assertTrue("it waited on although it had the answer", now() - before < 4_500)
            val nobody = DatagramSocket(0, InetAddress.getLoopbackAddress())
            assertNull(Ssdp.first(nobody, InetSocketAddress(tv.localAddress, tv.localPort), 300))
            assertTrue(nobody.isClosed)
        }
    }

    // ---- HLS ----

    @Test fun tellsMp4PiecesFromTs() = runBlocking {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=4000000,RESOLUTION=1280x720\nindex-v1-a1.m3u8?h=x&e=1\n"
        fun list(map: Boolean) = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n" + (if (map) "#EXT-X-MAP:URI=\"init-v1-a1.mp4\"\n" else "") + "#EXTINF:4.0,\nseg-1\n#EXT-X-ENDLIST\n"
        TinyServer { head, _, out ->
            val path = head.first.split(' ')[1]
            when {
                "gone" in path -> out.reply("403 Forbidden", ByteArray(0))
                "master" in path -> out.reply("200 OK", master.toByteArray())
                else -> out.reply("200 OK", list("mp4" in path).toByteArray())
            }
        }.use { server ->
            val client = OkHttpClient()
            suspend fun ask(path: String) = HlsInfo.mp4Pieces(client, server.url.resolve(path).toString())
            assertEquals(true, ask("/mp4/master.m3u8?h=x&e=1"))
            assertEquals("the signature stays with the address", "GET /mp4/index-v1-a1.m3u8?h=x&e=1 HTTP/1.1", server.requests.last().first)
            assertEquals(false, ask("/ts/master.m3u8"))
            assertEquals(false, ask("/ts/index.m3u8"))
            assertNull(ask("/gone/master.m3u8"))
            assertNull(HlsInfo.mp4Pieces(client, "not an address"))
            client.dispatcher.executorService.shutdown()
        }
        assertNull(HlsInfo.pieces("<html>"))
        assertFalse(HlsInfo.pieces("#EXTM3U\n#EXTINF:4,\na.ts") ?: true)
    }
}
