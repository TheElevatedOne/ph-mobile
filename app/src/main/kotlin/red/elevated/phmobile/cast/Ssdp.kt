package red.elevated.phmobile.cast

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/** Finds DLNA TVs: a question to everybody in the network, which every TV answers with the address of its description. */
internal object Ssdp {
    const val PORT = 1900
    private const val TV = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private const val RECEIVE_MS = 500

    /** The address that everybody listens to. */
    val everybody: InetSocketAddress get() = InetSocketAddress(InetAddress.getByAddress(byteArrayOf(239.toByte(), 255.toByte(), 255.toByte(), 250.toByte())), PORT)

    fun question(to: InetSocketAddress): ByteArray = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: ${to.address.forUrl()}:${to.port}\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: 2\r\n")
        append("ST: $TV\r\n\r\n")
    }.toByteArray(Charsets.US_ASCII)

    /**
     * Where the description of the TV is that sent [answer]. It has to be on the device the answer came from: nobody in
     * the network gets the phone to open an address somewhere else.
     */
    fun location(answer: String, from: InetAddress): HttpUrl? {
        val lines = answer.lineSequence().map { it.trim() }.toList()
        if (!Regex("HTTP/1\\.[01] 200\\b.*", RegexOption.IGNORE_CASE).matches(lines.first())) return null
        fun header(name: String) = lines.firstOrNull { it.startsWith("$name:", ignoreCase = true) }?.substring(name.length + 1)?.trim()
        if (header("ST")?.contains(":device:MediaRenderer:") != true) return null
        val url = header("LOCATION")?.toHttpUrlOrNull()?.takeIf { !it.isHttps } ?: return null
        return url.takeIf { it.host == from.hostAddress.orEmpty().substringBefore('%') }
    }

    /** The first answer of the one device at [to], or null when it gives none within [limitMs]. */
    suspend fun first(socket: DatagramSocket, to: InetSocketAddress, limitMs: Long): HttpUrl? =
        withTimeoutOrNull(limitMs) { channelFlow { ask(socket, to) { trySend(it) } }.firstOrNull() }

    /**
     * Asks [to] through [socket] and passes on every answer, until the coroutine is cancelled. Packets get lost, so it asks
     * three times in the first seconds and then now and again for TVs that are switched on meanwhile.
     */
    suspend fun ask(socket: DatagramSocket, to: InetSocketAddress, found: (HttpUrl) -> Unit) = coroutineScope {
        val closer = launch(start = CoroutineStart.UNDISPATCHED) { try { awaitCancellation() } finally { socket.close() } }
        try {
            withContext(Dispatchers.IO) {
                val question = question(to)
                val packet = DatagramPacket(ByteArray(4096), 4096)
                socket.soTimeout = RECEIVE_MS
                val pauses = longArrayOf(0, 700, 1_500)
                var asked = 0
                var next = now()
                while (isActive) {
                    if (now() >= next) {
                        socket.send(DatagramPacket(question, question.size, to))
                        next = now() + (pauses.getOrNull(++asked) ?: 5_000)
                    }
                    try {
                        packet.length = packet.data.size
                        socket.receive(packet)
                        location(String(packet.data, 0, packet.length, Charsets.UTF_8), packet.address)?.let(found)
                    } catch (_: SocketTimeoutException) {
                        // Nobody answered in this half second.
                    }
                }
            }
        } catch (e: IOException) {
            // A closed socket is the end of the search and no failure. It can be closed a moment before this side has
            // noticed that nobody waits for answers any more.
            if (!socket.isClosed) throw e
        } finally {
            closer.cancel()
        }
    }
}
