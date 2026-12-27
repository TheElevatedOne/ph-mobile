package red.elevated.phmobile.cast

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/** A certificate that nobody trusts, made anew for every test run, like the one a Chromecast makes for itself. */
internal val throwawayTls: SSLContext by lazy {
    val file = File.createTempFile("device", ".p12").also { it.delete(); it.deleteOnExit() }
    val tool = File(System.getProperty("java.home"), "bin/keytool").path
    val made = ProcessBuilder(
        tool, "-genkeypair", "-alias", "device", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=pretend device", "-validity", "2",
        "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "throwaway", "-keypass", "throwaway",
    ).redirectErrorStream(true).start()
    val said = made.inputStream.bufferedReader().readText()
    check(made.waitFor() == 0) { said }
    val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "throwaway".toCharArray()) } }
    file.delete()
    val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "throwaway".toCharArray()) }
    SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
}

/** Answers like a Chromecast with the default media receiver, on this computer, with a clock instead of a picture. */
internal class FakeChromecast : Closeable {
    val address: InetAddress = InetAddress.getLoopbackAddress()
    private val server: ServerSocket = throwawayTls.serverSocketFactory.createServerSocket(0, 5, address)
    val port: Int get() = server.localPort

    /** The commands in order: `LOAD`, `PAUSE` … Status questions and heartbeats are left out. */
    val commands = CopyOnWriteArrayList<String>()
    val loads = CopyOnWriteArrayList<JsonObject>()
    @Volatile var pings = 0
    @Volatile var connections = 0

    /** Which addresses it cannot play. */
    @Volatile var refuses: (String) -> Boolean = { false }
    /** Somebody in the room has to allow the phone; then [allow] starts the receiver. */
    @Volatile var asksThere = false
    @Volatile var answersPings = true
    /** Neither takes new connections nor keeps the old ones. */
    @Volatile var isOffline = false
        set(value) { field = value; if (value) drop() }

    private class Media(val id: Int, val url: String, val duration: Double) {
        var state = "BUFFERING"
        var idleReason: String? = null
        var position = 0.0
        var since = System.nanoTime()
        var rate = 1.0
        var muted = false
        val time: Double get() = (position + if (state == "PLAYING") (System.nanoTime() - since) / 1e9 * rate else 0.0).coerceAtMost(duration)
        fun change(state: String, position: Double = time) { this.position = position; since = System.nanoTime(); this.state = state }
    }

    private class Peer(val socket: Socket, val out: DataOutputStream) { var sender = "" }

    private val peers = CopyOnWriteArrayList<Peer>()
    private var session: String? = null
    private var media: Media? = null
    private var ids = 0
    private var level = 0.4
    private var muted = false
    private var pendingLaunch: Pair<Peer, Int>? = null

    init {
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: IOException) { break }
                if (isOffline) { socket.close(); continue }
                connections++
                thread(isDaemon = true) { talk(socket) }
            }
        }
    }

    private fun talk(socket: Socket) {
        val peer = Peer(socket, DataOutputStream(socket.getOutputStream()))
        peers += peer
        try {
            val input = DataInputStream(socket.getInputStream())
            while (true) onMessage(peer, CastMessage.readFrom(input))
        } catch (_: IOException) {
        } finally {
            peers -= peer
            socket.close()
        }
    }

    private fun send(peer: Peer, namespace: String, from: String, body: JsonObject, to: String = "*") {
        try { synchronized(peer) { CastMessage(from, to, namespace, body.toString()).writeTo(peer.out) } } catch (_: IOException) { }
    }

    @Synchronized private fun onMessage(peer: Peer, m: CastMessage) {
        val body = Json.parseToJsonElement(m.payload).jsonObject
        val type = body.text("type").orEmpty()
        val number = body.int("requestId") ?: 0
        peer.sender = m.source
        when (m.namespace) {
            CastNamespace.HEARTBEAT -> if (type == "PING") { pings++; if (answersPings) send(peer, m.namespace, m.destination, buildJsonObject { put("type", "PONG") }, m.source) }
            CastNamespace.CONNECTION -> if (type != "CONNECT") commands += type
            CastNamespace.RECEIVER -> receiver(peer, type, number, body)
            CastNamespace.MEDIA -> if (m.destination == session?.let { "transport-$it" }) media(peer, type, number, body)
        }
    }

    private fun receiver(peer: Peer, type: String, number: Int, body: JsonObject) {
        if (type != "GET_STATUS") commands += type
        when (type) {
            "GET_STATUS" -> receiverStatus(number, peer)
            "LAUNCH" -> if (asksThere) {
                pendingLaunch = peer to number
                send(peer, CastNamespace.RECEIVER, "receiver-0", buildJsonObject { put("type", "LAUNCH_STATUS"); put("launchRequestId", number); put("status", "USER_PENDING_AUTHORIZATION") })
            } else launch(number)
            "STOP" -> { if (body.text("sessionId") == session) { session = null; media = null }; receiverStatus(number) }
            "SET_VOLUME" -> { body.part("volume")?.let { v -> v.number("level")?.let { level = it }; v.flag("muted")?.let { muted = it } }; receiverStatus(number) }
        }
    }

    private fun launch(number: Int) {
        if (session == null) session = "session-${++ids}"
        receiverStatus(number)
    }

    /** Somebody pressed "Allow" (or not). */
    @Synchronized fun allow(yes: Boolean) {
        val (peer, number) = pendingLaunch ?: return
        if (yes) launch(number)
        else send(peer, CastNamespace.RECEIVER, "receiver-0", buildJsonObject { put("type", "LAUNCH_ERROR"); put("requestId", number); put("reason", "NOT_ALLOWED") })
    }

    private fun receiverStatus(number: Int, only: Peer? = null) {
        val body = buildJsonObject {
            put("type", "RECEIVER_STATUS"); put("requestId", number)
            putJsonObject("status") {
                putJsonArray("applications") {
                    addJsonObject {
                        val s = session
                        put("appId", if (s == null) "E8C28D3C" else "CC1AD845")
                        put("sessionId", s ?: "idle-screen"); put("transportId", s?.let { "transport-$it" } ?: "idle-screen")
                        putJsonArray("namespaces") { if (s != null) addJsonObject { put("name", CastNamespace.MEDIA) } }
                    }
                }
                putJsonObject("volume") { put("controlType", "attenuation"); put("level", level); put("muted", muted); put("stepInterval", 0.05) }
            }
        }
        (only?.let(::listOf) ?: peers).forEach { send(it, CastNamespace.RECEIVER, "receiver-0", body) }
    }

    private fun media(peer: Peer, type: String, number: Int, body: JsonObject) {
        if (type != "GET_STATUS") commands += type + when (type) {
            "SEEK" -> " ${body.number("currentTime")}"
            "SET_VOLUME" -> " ${body.part("volume")}"
            "SET_PLAYBACK_RATE" -> " ${body.number("playbackRate")}"
            else -> ""
        }
        if (type == "LOAD") {
            loads += body
            val asked = body.part("media") ?: return
            val url = asked.text("contentId").orEmpty()
            if (refuses(url)) return send(peer, CastNamespace.MEDIA, "transport-$session", buildJsonObject { put("type", "LOAD_FAILED"); put("requestId", number); put("detailedErrorCode", 104) })
            val new = Media(++ids, url, 600.0)
            new.rate = body.number("playbackRate") ?: 1.0
            new.change(if (body.flag("autoplay") != false) "PLAYING" else "PAUSED", body.number("currentTime") ?: 0.0)
            media = new
            return mediaStatus(number)
        }
        val now = media
        if (type != "GET_STATUS" && (now == null || body.int("mediaSessionId") != now.id)) {
            return send(peer, CastNamespace.MEDIA, "transport-$session", buildJsonObject { put("type", "INVALID_REQUEST"); put("requestId", number); put("reason", "INVALID_MEDIA_SESSION_ID") })
        }
        when (type) {
            "PLAY" -> now?.change("PLAYING")
            "PAUSE" -> now?.change("PAUSED")
            "SEEK" -> now?.let { it.change(it.state, body.number("currentTime") ?: 0.0) }
            "SET_PLAYBACK_RATE" -> now?.let { it.change(it.state); it.rate = body.number("playbackRate") ?: 1.0 }
            "SET_VOLUME" -> now?.muted = body.part("volume")?.flag("muted") ?: false
            "STOP" -> now?.let { it.change("IDLE"); it.idleReason = "CANCELLED" }
        }
        mediaStatus(number)
        if (type == "STOP") media = null
    }

    private fun mediaStatus(number: Int, extra: JsonObjectBuilder.() -> Unit = {}) {
        val m = media
        val body = buildJsonObject {
            put("type", "MEDIA_STATUS"); put("requestId", number)
            putJsonArray("status") {
                if (m != null) addJsonObject {
                    put("mediaSessionId", m.id); put("playerState", m.state); put("currentTime", m.time); put("playbackRate", m.rate)
                    m.idleReason?.let { put("idleReason", it) }
                    put("supportedMediaCommands", 12303)
                    putJsonObject("volume") { put("level", 1); put("muted", m.muted) }
                    putJsonObject("media") { put("contentId", m.url); put("duration", m.duration) }
                    extra()
                }
            }
        }
        peers.forEach { send(it, CastNamespace.MEDIA, "transport-$session", body) }
    }

    // ---- what can happen at the device ----

    /** The network breaks; the video goes on. */
    fun drop() { peers.forEach { it.socket.close() } }

    /** Somebody uses the remote control of the TV. */
    @Synchronized fun pauseThere() { media?.change("PAUSED"); mediaStatus(0) }
    @Synchronized fun home() { session = null; media = null; receiverStatus(0) }

    /** Another phone plays something in the same receiver. */
    @Synchronized fun takeOver() { media = Media(++ids, "http://other/", 60.0).apply { change("PLAYING") }; mediaStatus(0) }

    @Synchronized fun finish() { media?.let { it.change("IDLE", it.duration); it.idleReason = "FINISHED" }; mediaStatus(0) }
    @Synchronized fun breakVideo() { media?.let { it.change("IDLE", 0.0); it.idleReason = "ERROR" }; mediaStatus(0) }

    /** Something that is not Cast at all. */
    fun sendRubbish(bytes: ByteArray) { peers.forEach { p -> synchronized(p) { p.out.write(bytes); p.out.flush() } } }
    fun say(namespace: String, payload: String) { peers.forEach { p -> synchronized(p) { CastMessage("receiver-0", "*", namespace, payload).writeTo(p.out) } } }

    @Synchronized fun state(): String? = media?.state
    @Synchronized fun position(): Double? = media?.time
    @Synchronized fun volume(): Double = level

    override fun close() { server.close(); drop() }
}
