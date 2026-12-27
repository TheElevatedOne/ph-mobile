package red.elevated.phmobile.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class RelayTest {
    private val video = Random(7).nextBytes(3_000_000)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val log = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val relay = Relay(InetAddress.getLoopbackAddress(), scope) { log += it }
    private val client = OkHttpClient()

    /** The signature the site wants to see in the address; anything else is answered with 403. */
    @Volatile private var signature = "a"
    /** Hangs up after so many bytes of every answer. */
    @Volatile private var breaksAfter = Int.MAX_VALUE
    private val site = TinyServer { head, _, out ->
        val from = head["range"]?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
        when {
            "sig=$signature" !in head.first -> out.reply("403 Forbidden", ByteArray(0))
            from >= video.size -> out.reply("416 Range Not Satisfiable", ByteArray(0), "Content-Range: bytes */${video.size}")
            else -> {
                out.write("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $from-${video.size - 1}/${video.size}\r\nContent-Length: ${video.size - from}\r\n\r\n".toByteArray())
                out.write(video, from, minOf(video.size - from, breaksAfter))
                out.flush()
            }
        }
    }
    private val asked = AtomicInteger()
    private fun source() = WebSource(client, "${site.url}v.mp4?sig=a") { asked.incrementAndGet(); "${site.url}v.mp4?sig=$signature" }

    @After fun end() { relay.close(); scope.cancel(); site.close(); client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll() }

    private class Answer(val status: String, val headers: Map<String, String>, val body: ByteArray)

    /** A device of its own, not OkHttp: what counts is what goes over the wire. */
    private fun ask(address: String, method: String = "GET", vararg headers: String): Answer {
        val url = address.toHttpUrl()
        return Socket(url.host, url.port).use { s ->
            s.getOutputStream().write((listOf("$method ${url.encodedPath} HTTP/1.1", "Host: ${url.host}:${url.port}", *headers).joinToString("\r\n") + "\r\n\r\n").toByteArray())
            val input = BufferedInputStream(s.getInputStream())
            val status = HttpHead.line(input)
            val found = generateSequence { HttpHead.line(input).takeIf { it.isNotEmpty() } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            Answer(status, found, input.readBytes())
        }
    }

    private fun part(from: Int, to: Int) = video.copyOfRange(from, to + 1)

    @Test fun handsOutTheWholeFileAndAnyPart() {
        val url = relay.publish(source())
        val whole = ask(url)
        assertEquals("HTTP/1.1 200 OK", whole.status)
        assertArrayEquals(video, whole.body)
        assertEquals("video/mp4", whole.headers["content-type"])
        assertEquals("bytes", whole.headers["accept-ranges"])
        assertEquals(video.size.toString(), whole.headers["content-length"])
        assertTrue(whole.headers["contentfeatures.dlna.org"].orEmpty().startsWith("DLNA.ORG_OP=01"))

        fun range(header: String, from: Int, to: Int) {
            val a = ask(url, "GET", "Range: $header")
            assertEquals(header, "HTTP/1.1 206 Partial Content", a.status)
            assertEquals("bytes $from-$to/${video.size}", a.headers["content-range"])
            assertArrayEquals(header, part(from, to), a.body)
        }
        val last = video.size - 1
        range("bytes=0-", 0, last)
        range("bytes=0-0", 0, 0)
        range("bytes=1000-1999", 1000, 1999)
        range("bytes=2999990-", 2_999_990, last)
        range("bytes=2999990-99999999", 2_999_990, last)
        range("bytes=-500", last - 499, last)
        range("bytes=-99999999", 0, last)
        val behind = ask(url, "GET", "Range: bytes=3000000-")
        assertEquals("HTTP/1.1 416 Range Not Satisfiable", behind.status)
        assertEquals("bytes */3000000", behind.headers["content-range"])
        for (odd in listOf("bytes=5-1", "bytes=-", "bytes=1-2,5-6", "chars=1-2", "bytes=x-")) assertEquals(odd, "HTTP/1.1 200 OK", ask(url, "GET", "Range: $odd").status)
    }

    @Test fun answersTheQuestionsBeforeTheVideo() {
        val url = relay.publish(source())
        val head = ask(url, "HEAD")
        assertEquals("HTTP/1.1 200 OK", head.status)
        assertEquals(video.size.toString(), head.headers["content-length"])
        assertEquals(0, head.body.size)
        val may = ask(url, "OPTIONS", "Origin: https://www.gstatic.com", "Access-Control-Request-Headers: range")
        assertEquals("HTTP/1.1 204 No Content", may.status)
        assertEquals("*", may.headers["access-control-allow-origin"])
        assertEquals("Range", may.headers["access-control-allow-headers"])
        assertEquals("HTTP/1.1 405 Method Not Allowed", ask(url, "POST").status)
    }

    @Test fun knowsNothingButTheCurrentVideo() {
        val first = relay.publish(source())
        val requests = site.requests.size
        val base = "http://127.0.0.1:${relay.port}"
        for (path in listOf("/", "/video.mp4", first.substringAfter(base).dropLast(1), "/00000000000000000000000000000000/video.mp4", "/../v.mp4")) {
            assertEquals(path, "HTTP/1.1 404 Not Found", ask(base + path).status)
        }
        assertEquals("the site was not asked for any of them", requests, site.requests.size)
        assertTrue("128 random bits", Regex("$base/[0-9a-f]{32}/video\\.mp4").matches(first))
        val second = relay.publish(source())
        assertNotEquals(first, second)
        assertEquals("HTTP/1.1 404 Not Found", ask(first).status)
        assertEquals("HTTP/1.1 200 OK", ask(second, "HEAD").status)
        relay.withdraw()
        assertEquals("HTTP/1.1 404 Not Found", ask(second).status)
        relay.close()
        assertTrue(runCatching { ask(second) }.exceptionOrNull() is IOException)
    }

    @Test fun theNextVideoEndsTheLastOne() {
        val url = relay.publish(source()).toHttpUrl()
        Socket(url.host, url.port).use { s ->
            s.receiveBufferSize = 10_000
            s.getOutputStream().write("GET ${url.encodedPath} HTTP/1.0\r\n\r\n".toByteArray())
            s.getInputStream().read()
            relay.publish(source())
            assertTrue("the old one went on", runCatching { s.getInputStream().readBytes().size }.getOrDefault(0) < video.size)
        }
    }

    @Test fun getsANewAddressWhenTheOldOneHasExpired() {
        val url = relay.publish(source())
        assertEquals(10, ask(url, "GET", "Range: bytes=0-9").body.size)
        assertEquals(0, asked.get())
        signature = "b"
        assertArrayEquals(part(10, 19), ask(url, "GET", "Range: bytes=10-19").body)
        assertArrayEquals(part(20, 29), ask(url, "GET", "Range: bytes=20-29").body)
        assertEquals("asked once and remembered", 1, asked.get())
    }

    @Test fun saysSoWhenTheSiteHasNoVideo() {
        val url = relay.publish(WebSource(client, "${site.url}v.mp4?sig=wrong") { null })
        assertEquals("HTTP/1.1 502 Bad Gateway", ask(url).status)
        val still = relay.publish(WebSource(client, "${site.url}v.mp4?sig=wrong") { "${site.url}v.mp4?sig=wrong2" })
        assertEquals("HTTP/1.1 502 Bad Gateway", ask(still).status)
    }

    @Test fun goesOnWhereTheSiteHungUp() {
        breaksAfter = 700_000
        val a = ask(relay.publish(source()), "GET", "Range: bytes=100-")
        assertArrayEquals(part(100, video.size - 1), a.body)
        assertTrue(site.requests.size >= 5)
    }

    @Test fun handsOutADownload() {
        val opened = AtomicInteger()
        val url = relay.publish(FileSource(object : LocalVideo {
            override val length = video.size.toLong()
            override fun open(from: Long): InputStream {
                opened.incrementAndGet()
                return video.inputStream(from.toInt(), video.size - from.toInt()).let { s -> object : InputStream() {
                    override fun read() = s.read()
                    override fun read(b: ByteArray, off: Int, len: Int) = s.read(b, off, len)
                    override fun close() { opened.decrementAndGet() }
                } }
            }
        }))
        assertArrayEquals(part(500_000, 600_000), ask(url, "GET", "Range: bytes=500000-600000").body)
        assertArrayEquals(part(video.size - 7, video.size - 1), ask(url, "GET", "Range: bytes=-7").body)
        assertEquals("HTTP/1.1 416 Range Not Satisfiable", ask(url, "GET", "Range: bytes=3000000-3000001").status)
        eventually("a file stayed open") { opened.get() == 0 }
    }

    @Test fun manyConnectionsAndRubbishDoNoHarm() {
        val url = relay.publish(source()).toHttpUrl()
        val idle = List(30) { Socket(url.host, url.port) } // open and say nothing
        idle.forEachIndexed { i, s -> runCatching { s.getOutputStream().write(ByteArray(i * 50) { (it * 7).toByte() }); if (i % 3 == 0) s.getOutputStream().write("\r\n\r\n".toByteArray()) } }
        assertArrayEquals(part(5, 9), ask(url.toString(), "GET", "Range: bytes=5-9").body)
        idle.forEach { it.close() }
        assertFalse(log.any { "video" in it })
    }
}
