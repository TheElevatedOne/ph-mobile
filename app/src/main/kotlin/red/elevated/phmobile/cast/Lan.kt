package red.elevated.phmobile.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Opens a connection to a device in the home network. On the phone it leaves through the Wi-Fi (see [LanNetwork]) even
 * when a VPN or mobile data is the usual way out.
 */
internal fun interface LanSockets {
    @Throws(IOException::class)
    fun connect(host: InetAddress, port: Int, timeoutMs: Int): Socket

    companion object {
        val Plain = LanSockets { host, port, timeoutMs -> Socket().connected(host, port, timeoutMs) }

        fun Socket.connected(host: InetAddress, port: Int, timeoutMs: Int): Socket = try {
            tcpNoDelay = true
            connect(InetSocketAddress(host, port), timeoutMs)
            this
        } catch (e: Exception) {
            closeQuietly()
            throw e
        }
    }
}

/** [LanSockets.connect] off the main thread; a connection that comes too late for a cancelled coroutine is closed. */
internal suspend fun LanSockets.open(host: InetAddress, port: Int, timeoutMs: Int): Socket {
    var made: Socket? = null
    try {
        return withContext(Dispatchers.IO) { connect(host, port, timeoutMs).also { made = it } }
    } catch (e: CancellationException) {
        made?.closeQuietly()
        throw e
    }
}

internal fun Closeable.closeQuietly() { runCatching { close() } }

/** Milliseconds that only ever go forward, for "where is the video now". */
internal fun now(): Long = System.nanoTime() / 1_000_000

/** An address without its zone and brackets around IPv6, as it stands in a URL. */
internal fun InetAddress.forUrl(): String = hostAddress.orEmpty().substringBefore('%').let { if (':' in it) "[$it]" else it }

/**
 * Lets [block] read from a connection that ends with it. Reading does not notice when the coroutine is cancelled, so the
 * connection is closed then, which makes a waiting read fail at once.
 */
internal suspend fun <T> Socket.useCancellable(block: (Socket) -> T): T = coroutineScope {
    val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { closeQuietly() } }
    try {
        withContext(Dispatchers.IO) { block(this@useCancellable) }
    } catch (e: IOException) {
        ensureActive() // when it was closed for that reason, it is the end and no failure
        throw e
    } finally {
        closer.cancel()
    }
}

/**
 * The HTTP client for TVs: one request per connection, no redirects, answers of limited size. The app's own client is
 * not used on purpose: it would tell the TV which site the app belongs to, and Android allows it no unencrypted http.
 */
internal class LanHttp(private val sockets: LanSockets, private val connectMs: Int = 4_000, private val readMs: Int = 10_000) {
    class Answer(val code: Int, val body: String)

    suspend fun get(url: HttpUrl): Answer = request(url, "GET", emptyList(), "")

    suspend fun post(url: HttpUrl, headers: List<String>, body: String, readMs: Int = this.readMs): Answer = request(url, "POST", headers, body, readMs)

    private suspend fun request(url: HttpUrl, method: String, headers: List<String>, body: String, readMs: Int = this.readMs): Answer {
        if (url.isHttps) throw IOException("https is not used in the home network")
        return withTimeoutOrNull(connectMs + 2L * readMs) {
            val host = withContext(Dispatchers.IO) { InetAddress.getByName(url.host) }
            val socket = sockets.open(host, url.port, connectMs)
            socket.useCancellable { s ->
                s.soTimeout = readMs
                val content = body.toByteArray(Charsets.UTF_8)
                val head = buildString {
                    append("$method ${url.encodedPath}${url.encodedQuery?.let { "?$it" }.orEmpty()} HTTP/1.1\r\n")
                    append("HOST: ${if (':' in url.host) "[${url.host}]" else url.host}:${url.port}\r\n")
                    headers.forEach { append(it).append("\r\n") }
                    if (method == "POST") append("CONTENT-LENGTH: ${content.size}\r\n")
                    append("CONNECTION: close\r\n\r\n")
                }
                s.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1) + content); flush() }
                readAnswer(BufferedInputStream(s.getInputStream()))
            }
        } ?: throw IOException("no answer in time")
    }

    private fun readAnswer(input: InputStream): Answer {
        var head = HttpHead.read(input)
        while (head.status in 100..199) head = HttpHead.read(input)
        val bytes = when {
            head["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> readChunks(input)
            else -> input.readUpTo(head["content-length"]?.toLongOrNull() ?: Long.MAX_VALUE)
        }
        return Answer(head.status, String(bytes, Charsets.UTF_8).removePrefix("\uFEFF"))
    }

    private fun InputStream.readUpTo(length: Long): ByteArray {
        if (length != Long.MAX_VALUE && length > MAX_BODY) throw IOException("an answer of $length bytes is too long")
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < length) {
            val n = read(buffer, 0, minOf(buffer.size.toLong(), length - out.size()).toInt())
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BODY) throw IOException("the answer is too long")
        }
        return out.toByteArray()
    }

    private fun readChunks(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val size = HttpHead.line(input).substringBefore(';').trim().toIntOrNull(16) ?: throw IOException("a broken answer")
            if (size == 0) return out.toByteArray()
            if (size < 0 || out.size() + size > MAX_BODY) throw IOException("the answer is too long")
            val chunk = input.readUpTo(size.toLong())
            if (chunk.size < size) throw IOException("the answer ends in the middle")
            out.write(chunk)
            HttpHead.line(input)
        }
    }

    private companion object { const val MAX_BODY = 512 * 1024 }
}

/** The first line and the headers of a request or an answer, read with limits. Header names are in lower case. */
internal class HttpHead(val first: String, private val headers: Map<String, String>) {
    operator fun get(name: String): String? = headers[name]

    /** Of an answer: 200, 404 … */
    val status: Int get() = first.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("not an HTTP answer")

    companion object {
        private const val MAX_LINE = 8 * 1024
        private const val MAX_HEADERS = 100

        fun read(input: InputStream): HttpHead {
            var first = line(input)
            if (first.isEmpty()) first = line(input) // some leave an empty line from the message before
            val headers = HashMap<String, String>()
            repeat(MAX_HEADERS) {
                val l = line(input)
                if (l.isEmpty()) return HttpHead(first, headers)
                val colon = l.indexOf(':')
                if (colon > 0) headers.putIfAbsent(l.substring(0, colon).trim().lowercase(), l.substring(colon + 1).trim())
            }
            throw IOException("too many headers")
        }

        /** One line without its end; the connection closing before it is an error. */
        fun line(input: InputStream): String {
            val out = StringBuilder()
            while (true) {
                val c = input.read()
                when {
                    c < 0 -> throw IOException("the connection was closed")
                    c == '\n'.code -> return out.toString().removeSuffix("\r")
                    out.length >= MAX_LINE -> throw IOException("a line is too long")
                    else -> out.append(c.toChar())
                }
            }
        }
    }
}
