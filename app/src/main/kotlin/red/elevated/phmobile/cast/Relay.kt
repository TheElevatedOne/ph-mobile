package red.elevated.phmobile.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import kotlin.coroutines.resumeWithException

/** A file the relay can hand out from any position. */
internal interface RelaySource {
    /** An open file; [total] is the length of the whole of it. */
    class Part(val stream: InputStream, val total: Long, private val onClose: () -> Unit = {}) : Closeable {
        private var isOpen = true
        override fun close() {
            if (!isOpen) return
            isOpen = false
            runCatching { stream.close() }
            onClose()
        }
    }

    val type: String

    /** Opens the file at the byte [from]; an [IOException] when that is not possible. */
    suspend fun open(from: Long): Part
}

/** The answer to a request to the site; the request ends with the coroutine. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { waiting ->
    waiting.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (waiting.isActive) waiting.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) { waiting.resume(response) { _, late, _ -> late.close() } }
    })
}

/**
 * The video from the site, fetched by the phone. When the address has expired, [again] gets a new one, so the TV does not
 * notice that the site's addresses are only good for an hour.
 */
internal class WebSource(private val client: OkHttpClient, address: String, private val again: suspend () -> String?) : RelaySource {
    override val type = "video/mp4"
    private val turn = Mutex()
    private var current = address

    override suspend fun open(from: Long): RelaySource.Part {
        var failed: String? = null
        while (true) {
            val url = address(failed)
            val request = Request.Builder().url(url).header("Range", "bytes=$from-").header("Accept-Encoding", "identity").build()
            val response = client.newCall(request).await()
            val length = response.body.contentLength()
            val size = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            val total = when (response.code) {
                206 -> size ?: (from + length).takeIf { length >= 0 }
                200 -> length.takeIf { from == 0L && it >= 0 }
                else -> null
            }
            if (total != null) return RelaySource.Part(response.body.byteStream(), total) { response.close() }
            response.close()
            if (response.code == 416 && size != null) throw OutOfRange(size)
            if (failed != null || response.code !in EXPIRED) throw IOException("the site answered ${response.code}")
            failed = url
        }
    }

    /** The address in use; a new one when that is the one that [failed]. Several connections ask for it only once. */
    private suspend fun address(failed: String?): String = turn.withLock {
        if (current == failed) current = again() ?: throw IOException("the site gives no address for this video")
        current
    }

    private companion object { val EXPIRED = setOf(400, 401, 403, 404, 410) }
}

/** A download on the phone. */
internal class FileSource(private val file: LocalVideo) : RelaySource {
    override val type = "video/mp4"
    override suspend fun open(from: Long): RelaySource.Part {
        val total = file.length
        if (from >= total) throw OutOfRange(total)
        return RelaySource.Part(file.open(from), total)
    }
}

internal class OutOfRange(val total: Long) : IOException("behind the end of the file")

/**
 * Passes the current video on to a device that cannot load it by itself: most TVs only take MP4 files over plain http, and
 * the site ties the addresses of its MP4 files to the phone. It is a web server on the phone's own address in the home
 * network, on a random port, and lives as long as the connection to the device. It knows a single file under an address
 * with 128 random bits in it; everything else is answered with 404.
 */
internal class Relay(val host: InetAddress, private val scope: CoroutineScope, private val log: (String) -> Unit = {}) : Closeable {
    private class Entry(val path: String, val source: RelaySource)
    /** A connection. [isKnown] = it asked for the right address. */
    private class Guest(val socket: Socket) {
        lateinit var job: Job
        @Volatile var isKnown = false
        fun drop() { job.cancel(); socket.closeQuietly() }
    }

    private val server = ServerSocket().apply { reuseAddress = false; bind(InetSocketAddress(host, 0), 16) }
    private val guests = LinkedHashSet<Guest>()
    @Volatile private var entry: Entry? = null
    @Volatile private var closed = false

    val port: Int get() = server.localPort
    /** A video can be fetched right now. */
    val isOpen: Boolean get() = entry != null

    init { scope.launch(Dispatchers.IO) { accept() } }

    /** Makes [source] the one file there is and returns its address. The address of the one before stops working. */
    fun publish(source: RelaySource): String {
        val random = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(Locale.ROOT, it) }
        entry = Entry("/$random/video.mp4", source)
        dropAll()
        return "http://${host.forUrl()}:$port/$random/video.mp4"
    }

    /** Nothing is handed out until the next [publish]. */
    fun withdraw() {
        entry = null
        dropAll()
    }

    override fun close() {
        entry = null
        synchronized(guests) { closed = true }
        server.closeQuietly()
        dropAll()
    }

    private fun dropAll() { synchronized(guests) { guests.toList().also { guests.clear() } }.forEach { it.drop() } }

    private fun accept() {
        while (!closed) {
            val guest = Guest(try { server.accept() } catch (_: IOException) { break })
            guest.job = scope.launch(Dispatchers.IO, CoroutineStart.LAZY) {
                try {
                    answer(guest)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) { // a strange request must not end the app
                    if (e !is SocketException && !closed) log("relay: $e")
                }
            }
            guest.job.invokeOnCompletion { synchronized(guests) { guests -= guest }; guest.socket.closeQuietly() }
            val leaves = synchronized(guests) {
                guests += guest
                when {
                    // While the relay is being closed somebody can still come in; nobody gets an answer any more.
                    closed -> guest
                    // Devices open a few connections at a time and forget to close them: the oldest one goes, strangers first.
                    guests.size > MAX_CONNECTIONS -> guests.firstOrNull { !it.isKnown } ?: guests.first()
                    else -> null
                }?.also { guests -= it }
            }
            leaves?.drop()
            guest.job.start() // does nothing if it was the one that had to go
        }
    }

    private suspend fun answer(guest: Guest) {
        val socket = guest.socket
        socket.soTimeout = READ_MS
        socket.keepAlive = true
        val head = HttpHead.read(BufferedInputStream(socket.getInputStream()))
        val (method, path) = head.first.split(' ').let { it[0] to it.getOrNull(1).orEmpty() }
        val out = socket.getOutputStream()
        fun reply(status: String, vararg headers: String) {
            val lines = listOf("HTTP/1.1 $status", *headers, "Access-Control-Allow-Origin: *", "Access-Control-Expose-Headers: Content-Length, Content-Range, Accept-Ranges", "Connection: close")
            out.write(lines.joinToString("\r\n", postfix = "\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }

        val file = entry?.takeIf { MessageDigest.isEqual(it.path.toByteArray(), path.toByteArray()) }
        if (file == null) return reply("404 Not Found", "Content-Length: 0")
        guest.isKnown = true
        when (method) {
            "GET", "HEAD" -> Unit
            // A Chromecast is a web browser: it asks first whether it may.
            "OPTIONS" -> return reply("204 No Content", "Access-Control-Allow-Methods: GET, HEAD", "Access-Control-Allow-Headers: Range", "Access-Control-Allow-Private-Network: true", "Access-Control-Max-Age: 3600")
            else -> return reply("405 Method Not Allowed", "Allow: GET, HEAD", "Content-Length: 0")
        }
        val range = Range.parse(head["range"])
        val first = try {
            file.source.open(range.from ?: 0)
        } catch (e: OutOfRange) {
            return reply("416 Range Not Satisfiable", "Content-Range: bytes */${e.total}", "Content-Length: 0")
        } catch (e: IOException) {
            log("relay: no video: $e")
            return reply("502 Bad Gateway", "Content-Length: 0")
        }
        // "The last n bytes" can only be found when the length is known.
        val start = range.last?.let { (first.total - it).coerceAtLeast(0) } ?: range.from ?: 0
        val end = minOf(range.to ?: Long.MAX_VALUE, first.total - 1)
        val part = if (range.last == null || start == 0L) first else { first.close(); file.source.open(start) }
        try {
            val headers = arrayOf(
                "Content-Type: ${file.source.type}", "Accept-Ranges: bytes", "Content-Length: ${end - start + 1}", "Cache-Control: no-store",
                "transferMode.dlna.org: Streaming", "contentFeatures.dlna.org: ${Upnp.FEATURES}",
            )
            if (range.isWhole) reply("200 OK", *headers) else reply("206 Partial Content", "Content-Range: bytes $start-$end/${first.total}", *headers)
            if (method == "GET") pass(file, part, start, end, out)
        } finally {
            part.close()
        }
    }

    /**
     * Copies the bytes [start] to [end]. While a TV has enough it stops reading, for minutes when the video is paused, and
     * the site hangs up meanwhile: then the file is opened again where it broke off, and the TV notices nothing.
     */
    private suspend fun pass(file: Entry, first: RelaySource.Part, start: Long, end: Long, out: OutputStream) {
        var part = first
        var at = start
        var failures = 0
        val buffer = ByteArray(64 * 1024)
        try {
            while (at <= end) {
                val count = try {
                    part.stream.read(buffer, 0, minOf(buffer.size.toLong(), end - at + 1).toInt())
                } catch (e: IOException) {
                    -1
                }
                if (count <= 0) {
                    if (closed || entry !== file || ++failures > MAX_FAILURES) throw IOException("the video broke off at byte $at")
                    part.close()
                    delay(300L * (failures - 1))
                    part = try { file.source.open(at) } catch (e: IOException) { if (failures == MAX_FAILURES) throw e else continue }
                    continue
                }
                failures = 0
                out.write(buffer, 0, count)
                at += count
            }
            out.flush()
        } finally {
            part.close()
        }
    }

    /** What a device wants to have: from-to, everything after [from], the [last] n bytes, or the whole file. */
    internal class Range(val from: Long?, val to: Long?, val last: Long?) {
        val isWhole: Boolean get() = from == null && last == null

        companion object {
            private val WHOLE = Range(null, null, null)
            private val PATTERN = Regex("bytes=(\\d{0,18})-(\\d{0,18})")

            /** Anything unusual, several ranges for example, counts as no range at all; HTTP allows that. */
            fun parse(header: String?): Range {
                val (from, to) = PATTERN.matchEntire(header?.replace(" ", "").orEmpty())?.destructured ?: return WHOLE
                return when {
                    from.isEmpty() && to.isEmpty() -> WHOLE
                    from.isEmpty() -> Range(null, null, to.toLong())
                    to.isNotEmpty() && to.toLong() < from.toLong() -> WHOLE
                    else -> Range(from.toLong(), to.toLongOrNull(), null)
                }
            }
        }
    }

    private companion object {
        const val MAX_CONNECTIONS = 8
        const val MAX_FAILURES = 5
        const val READ_MS = 20_000
    }
}
