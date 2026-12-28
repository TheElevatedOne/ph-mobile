package red.elevated.phmobile.cast

import android.annotation.SuppressLint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** The conversations ("namespaces") held over one connection. */
internal object CastNamespace {
    const val CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    const val HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val RECEIVER = "urn:x-cast:com.google.cast.receiver"
    const val MEDIA = "urn:x-cast:com.google.cast.media"
}

/**
 * The encrypted connection to a Chromecast. It pairs answers with questions, answers the device's heartbeat and sends its
 * own; without a sign of life for [silenceMs] it is over. It is used once: after [closed] a new one has to be made.
 */
internal class CastChannel(
    private val socket: Socket,
    private val scope: CoroutineScope,
    private val beatMs: Long,
    silenceMs: Int,
    /** Every message to this phone, in order, before the question it may answer goes on. */
    private val onMessage: (namespace: String, source: String, body: JsonObject) -> Unit,
) {
    /** Completed with the reason when the connection is over. */
    val closed = CompletableDeferred<String>()
    val localAddress: InetAddress? = socket.localAddress

    private val sender = "sender-" + (100_000..999_999).random()
    private val ids = AtomicInteger(0)
    private val questions = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()
    private val outbox = Channel<CastMessage>(capacity = 128)
    private var writer: Job? = null

    init { socket.soTimeout = silenceMs }

    fun start() {
        scope.launch(Dispatchers.IO) { read() }
        writer = scope.launch(Dispatchers.IO) { write() }
        scope.launch { while (!closed.isCompleted) { delay(beatMs); tell(CastNamespace.HEARTBEAT, DEVICE, "PING") } }
    }

    fun nextId(): Int = ids.incrementAndGet()

    /** Sends without waiting for an answer. */
    fun tell(namespace: String, to: String, type: String, fill: JsonObjectBuilder.() -> Unit = {}) {
        val body = buildJsonObject { put("type", type); fill() }
        val put = outbox.trySend(CastMessage(sender, to, namespace, body.toString()))
        // Closed is not full: while [hangUp] sends the rest, a heartbeat must not cut it off.
        if (put.isFailure && !put.isClosed) close("the device does not take messages any more")
    }

    /** Sends and waits for the message that carries the same number. */
    suspend fun ask(namespace: String, to: String, type: String, limitMs: Long, id: Int = nextId(), fill: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        val answer = CompletableDeferred<JsonObject>()
        questions[id] = answer
        try {
            if (closed.isCompleted) throw IOException("the connection is closed")
            tell(namespace, to, type) { put("requestId", id); fill() }
            return withTimeoutOrNull(limitMs) { answer.await() } ?: throw IOException("no answer to $type")
        } finally {
            questions.remove(id)
        }
    }

    fun close(why: String = "closed") {
        if (!closed.complete(why)) return
        outbox.close()
        socket.closeQuietly()
        questions.values.forEach { it.completeExceptionally(IOException("the connection was closed: $why")) }
    }

    /** Closes after everything told so far is on its way. */
    suspend fun hangUp() {
        outbox.close()
        withTimeoutOrNull(1_000) { writer?.join() }
        close()
    }

    private suspend fun write() {
        try {
            val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
            for (message in outbox) message.writeTo(out)
        } catch (e: IOException) {
            close(e.toString())
        }
    }

    private fun read() {
        try {
            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            while (true) {
                val message = CastMessage.readFrom(input)
                if (message.destination != sender && message.destination != "*") continue
                val body = runCatching { Json.parseToJsonElement(message.payload) as? JsonObject }.getOrNull() ?: continue
                if (message.namespace == CastNamespace.HEARTBEAT) {
                    if (body.text("type") == "PING") tell(CastNamespace.HEARTBEAT, message.source, "PONG")
                    continue
                }
                onMessage(message.namespace, message.source, body)
                body.int("requestId")?.let { questions[it]?.complete(body) }
            }
        } catch (e: Exception) { // whatever a device sends, it ends the connection and not the app
            close(e.toString())
        }
    }

    companion object {
        /** The device itself, as opposed to the program running on it. */
        const val DEVICE = "receiver-0"

        /**
         * A Chromecast signs its own certificate, so there is nothing to check it against. The encryption keeps others in
         * the network from reading along; it is no proof of which device answers.
         */
        @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
        private object AnyDevice : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        private val tls: SSLContext by lazy { SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(AnyDevice), null) } }

        /** Connects and agrees on the encryption; the caller closes the socket. */
        suspend fun dial(sockets: LanSockets, host: InetAddress, port: Int, timeoutMs: Int): Socket {
            val plain = sockets.open(host, port, timeoutMs)
            try {
                return withTimeoutOrNull(2L * timeoutMs) {
                    withContext(Dispatchers.IO) {
                        plain.soTimeout = timeoutMs
                        val secure = tls.socketFactory.createSocket(plain, host.hostAddress, port, true) as SSLSocket
                        secure.startHandshake()
                        secure
                    }
                } ?: throw IOException("no answer in time")
            } catch (e: Exception) {
                plain.closeQuietly()
                throw e
            }
        }
    }
}

// Reading JSON from a device: a missing or wrong value is null, never an error.
internal fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
internal fun JsonObject.flag(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
internal fun JsonObject.part(key: String): JsonObject? = this[key] as? JsonObject
internal fun JsonObject.parts(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
