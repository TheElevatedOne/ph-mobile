package red.elevated.phmobile.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import red.elevated.phmobile.cast.CastNamespace.CONNECTION
import red.elevated.phmobile.cast.CastNamespace.MEDIA
import red.elevated.phmobile.cast.CastNamespace.RECEIVER
import java.io.IOException
import java.net.InetAddress
import kotlin.math.roundToInt

/**
 * Plays videos on a Chromecast, a Google TV or a TV with it built in, with the Cast protocol (version 2) and without
 * Google's library: it starts Google's own "default media receiver" on the device and tells it what to load. When the
 * Wi-Fi drops for a moment the video goes on over there; the session comes back to it as soon as the network does.
 */
internal class ChromecastSession(
    private val hosts: List<InetAddress>,
    private val port: Int,
    private val sockets: LanSockets,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    private val times: Times = Times(),
) : RemoteSession {

    /** How long to wait, in milliseconds; tests use shorter times. */
    class Times(
        val connect: Int = 5_000,
        val answer: Long = 10_000,
        val launch: Long = 20_000,
        /** Somebody has to get up, find the remote control and press "Allow". */
        val permission: Long = 90_000,
        val load: Long = 30_000,
        val beat: Long = 5_000,
        val silence: Int = 16_000,
        val poll: Long = 10_000,
        val giveUp: Long = 60_000,
    )

    /** The program running on the device that takes the videos. */
    private class App(val session: String, val transport: String)

    private val _link = MutableStateFlow<Link>(Link.Up)
    override val link: StateFlow<Link> = _link.asStateFlow()
    private val _device = MutableStateFlow(DeviceState())
    override val device: StateFlow<DeviceState> = _device.asStateFlow()
    override val phoneAddress: InetAddress? get() = channel?.localAddress

    @Volatile private var channel: CastChannel? = null
    /** Null until the program runs, and again when it is gone. */
    private val app = MutableStateFlow<App?>(null)
    @Volatile private var launched = false
    @Volatile private var launchError: String? = null
    /** The video in the device's numbering, from the answer to the load request numbered [loadRequest]. */
    @Volatile private var mediaId: Int? = null
    @Volatile private var loadRequest = 0
    @Volatile private var closing = false
    private var jobs = emptyList<Job>()

    // ---- connection ----

    override suspend fun open() {
        val first = dial() ?: throw CastException(CastProblem.UNREACHABLE, "no connection")
        channel = first
        try {
            first.ask(RECEIVER, CastChannel.DEVICE, "GET_STATUS", times.answer)
            val started = startReceiver(first)
            first.tell(CONNECTION, started.transport, "CONNECT")
        } catch (e: Exception) {
            first.close()
            throw if (e is IOException && e !is CastException) CastException(CastProblem.UNREACHABLE, e.message.orEmpty(), e) else e
        }
        _link.value = Link.Up
        jobs = listOf(
            scope.launch { stayConnected(first) },
            scope.launch {
                // The device only reports changes; asking now and then keeps the position honest.
                while (true) {
                    delay(times.poll)
                    if (_device.value.phase == Phase.PLAYING || _device.value.phase == Phase.BUFFERING) tellMedia("GET_STATUS")
                }
            },
        )
    }

    /** Tries the device's addresses one after the other. */
    private suspend fun dial(): CastChannel? {
        for (host in hosts) {
            val socket = try {
                CastChannel.dial(sockets, host, port, times.connect)
            } catch (e: IOException) {
                log("no connection (${if (host is java.net.Inet6Address) "IPv6" else "IPv4"}): $e")
                continue
            }
            return CastChannel(socket, scope, times.beat, times.silence, ::onMessage).apply {
                start()
                tell(CONNECTION, CastChannel.DEVICE, "CONNECT")
            }
        }
        return null
    }

    private suspend fun startReceiver(ch: CastChannel): App {
        launchError = null
        launched = true
        ch.tell(RECEIVER, CastChannel.DEVICE, "LAUNCH") { put("requestId", ch.nextId()); put("appId", RECEIVER_APP) }
        val started = withTimeoutOrNull(times.permission) {
            // Without a question to the people in the room the program has to be there within [Times.launch].
            withTimeoutOrNull(times.launch) { outcome(ch) } ?: if (_link.value == Link.Asking) outcome(ch) else null
        }
        launchError?.let { reason ->
            log("the receiver did not start: $reason")
            throw CastException(if (reason in NOT_ALLOWED) CastProblem.NOT_ALLOWED else CastProblem.NO_RECEIVER, reason)
        }
        return started ?: throw CastException(if (_link.value == Link.Asking) CastProblem.NOT_ALLOWED else CastProblem.NO_RECEIVER, "the receiver did not start in time")
    }

    /** The started program, or null when there will be none. */
    private suspend fun outcome(ch: CastChannel): App? {
        while (true) {
            app.value?.let { return it }
            if (launchError != null) return null
            if (ch.closed.isCompleted) throw IOException("the connection was closed")
            delay(50)
        }
    }

    private suspend fun stayConnected(first: CastChannel) {
        var current = first
        while (true) {
            val why = current.closed.await()
            if (closing || _link.value is Link.Down) return
            log("connection lost: $why")
            _link.value = Link.Retrying
            current = reconnect() ?: return
            _link.value = Link.Up
            log("connected again")
        }
    }

    private suspend fun reconnect(): CastChannel? {
        val end = now() + times.giveUp
        var pause = 300L
        while (now() < end && !closing) {
            val next = dial()
            if (next != null) try {
                val mine = app.value ?: return down(CastProblem.STOPPED_THERE)
                val status = next.ask(RECEIVER, CastChannel.DEVICE, "GET_STATUS", times.answer)
                if (apps(status).none { it.text("sessionId") == mine.session }) {
                    next.close()
                    return down(CastProblem.STOPPED_THERE)
                }
                next.tell(CONNECTION, mine.transport, "CONNECT")
                channel = next
                if (mediaId != null) next.tell(MEDIA, mine.transport, "GET_STATUS") { put("requestId", next.nextId()) }
                return next
            } catch (e: Exception) {
                next.close()
                if (e !is IOException) throw e
                log("not back yet: $e")
            }
            delay(pause)
            pause = (pause * 2).coerceAtMost(4_000)
        }
        return down(CastProblem.LOST)
    }

    private fun down(problem: CastProblem): CastChannel? {
        if (!closing) _link.value = Link.Down(problem)
        return null
    }

    override suspend fun close() {
        closing = true
        jobs.forEach { it.cancel() }
        val ch = channel ?: return
        val mine = app.value
        if (!ch.closed.isCompleted) {
            // Only what this phone started is ended: the program is gone from the list when somebody else took over.
            if (mine != null) runCatching { ch.ask(RECEIVER, CastChannel.DEVICE, "STOP", 2_000) { put("sessionId", mine.session) } }
            ch.tell(CONNECTION, CastChannel.DEVICE, "CLOSE")
            ch.hangUp()
        }
    }

    // ---- what the device says ----

    private fun onMessage(namespace: String, source: String, body: JsonObject) {
        val type = body.text("type")
        when (namespace) {
            RECEIVER -> when (type) {
                "RECEIVER_STATUS" -> onReceiverStatus(body)
                "LAUNCH_ERROR" -> { launchError = body.text("reason") ?: "unknown reason"; log("launch error: $launchError") }
                "LAUNCH_STATUS" -> {
                    log("launch status: ${body.text("status")}")
                    if (body.text("status") == "USER_PENDING_AUTHORIZATION") _link.value = Link.Asking
                    if (body.text("status") == "USER_NOT_ALLOWED") launchError = "NOT_ALLOWED"
                }
            }
            MEDIA -> if (source == app.value?.transport) when (type) {
                "MEDIA_STATUS" -> onMediaStatus(body)
                "ERROR", "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST", "INVALID_PLAYER_STATE" ->
                    log("media: $type ${body.text("reason").orEmpty()} ${body.int("detailedErrorCode") ?: ""}")
            }
            // The program on the device ended: the next receiver status says what is there instead.
            CONNECTION -> if (type == "CLOSE" && source == app.value?.transport) channel?.let { it.tell(RECEIVER, CastChannel.DEVICE, "GET_STATUS") { put("requestId", it.nextId()) } }
        }
    }

    private fun apps(body: JsonObject): List<JsonObject> = body.part("status")?.parts("applications").orEmpty()

    private fun onReceiverStatus(body: JsonObject) {
        val status = body.part("status") ?: return
        status.part("volume")?.let { v ->
            _device.update {
                it.copy(
                    volume = if (v.text("controlType") == "fixed") null else v.number("level")?.let { l -> (l * 100).roundToInt().coerceIn(0, 100) } ?: it.volume,
                    deviceMuted = v.flag("muted") ?: it.deviceMuted,
                )
            }
        }
        val mine = app.value
        val running = apps(body)
        if (mine == null) {
            if (!launched) return
            val started = running.firstOrNull { it.text("appId") == RECEIVER_APP && it.parts("namespaces").any { n -> n.text("name") == MEDIA } } ?: return
            app.value = App(started.text("sessionId") ?: return, started.text("transportId") ?: return)
        } else if (running.none { it.text("sessionId") == mine.session }) {
            if (!closing) log("the receiver is gone; there is now: ${running.joinToString { it.text("appId").orEmpty().take(40) }}")
            leave(CastProblem.STOPPED_THERE)
        }
    }

    /** Something else is shown on the device now: nothing there belongs to this phone any more. */
    private fun leave(problem: CastProblem) {
        app.value = null
        launched = false
        if (!closing) _link.value = Link.Down(problem) // the reason first, then what it leads to
        _device.update { it.copy(phase = Phase.STOPPED, positionMs = it.positionAt(now()), at = now()) }
    }

    private fun onMediaStatus(body: JsonObject) {
        val list = body.parts("status")
        if (loadRequest != 0 && body.int("requestId") == loadRequest) mediaId = list.firstOrNull()?.int("mediaSessionId")
        val id = mediaId ?: return
        val s = list.firstOrNull { it.int("mediaSessionId") == id }
        if (s == null) {
            // Another phone gave the same program another video.
            if (list.any { it.text("playerState") != "IDLE" }) leave(CastProblem.TAKEN_OVER)
            return
        }
        val phase = when (s.text("playerState")) {
            "PLAYING" -> Phase.PLAYING
            "PAUSED" -> Phase.PAUSED
            "BUFFERING", "LOADING" -> Phase.BUFFERING
            "IDLE" -> when (s.text("idleReason")) {
                "FINISHED" -> Phase.FINISHED
                "ERROR" -> Phase.FAILED
                "CANCELLED", "INTERRUPTED" -> Phase.STOPPED
                else -> Phase.BUFFERING // accepted, not started yet
            }
            else -> return
        }
        if (phase.isOver) log("the video ended: ${s.text("idleReason")}")
        val commands = s.int("supportedMediaCommands")
        _device.update { old ->
            val time = now()
            val position = s.number("currentTime")?.let { (it * 1000).toLong() }
            old.copy(
                phase = phase,
                // At the end the device may report 0; the last position it was at says more.
                positionMs = if (position == null || (phase.isOver && position == 0L)) old.positionAt(time) else position.coerceAtLeast(0),
                at = time,
                durationMs = s.part("media")?.number("duration")?.takeIf { it > 0 }?.let { (it * 1000).toLong() } ?: old.durationMs,
                speed = s.number("playbackRate")?.toFloat()?.takeIf { it > 0 } ?: old.speed,
                canSeek = commands?.let { it and COMMAND_SEEK != 0 } ?: old.canSeek,
                canSpeed = commands?.let { it and COMMAND_SPEED != 0 } ?: old.canSpeed,
                muted = s.part("volume")?.flag("muted") ?: old.muted,
            )
        }
    }

    // ---- commands ----

    override suspend fun load(media: RemoteMedia, positionMs: Long, play: Boolean, speed: Float, muted: Boolean) {
        val ch = live()
        val mine = app.value ?: throw IOException("the receiver is gone")
        val number = ch.nextId()
        mediaId = null
        loadRequest = number
        _device.update { it.copy(phase = Phase.BUFFERING, positionMs = positionMs, at = now(), durationMs = media.durationMs, speed = speed, muted = false) }
        val answer = ch.ask(MEDIA, mine.transport, "LOAD", times.load, number) {
            put("sessionId", mine.session)
            putJsonObject("media") {
                put("contentId", media.url)
                put("contentUrl", media.url)
                put("contentType", media.type)
                put("streamType", "BUFFERED")
                media.durationMs?.let { put("duration", it / 1000.0) }
                // The receiver takes HLS pieces for MPEG-TS unless it is told otherwise.
                media.mp4Pieces?.let { put("hlsSegmentFormat", if (it) "fmp4" else "ts"); put("hlsVideoSegmentFormat", if (it) "fmp4" else "mpeg2_ts") }
                putJsonObject("metadata") { put("metadataType", 0); put("title", media.title) }
            }
            put("autoplay", play && !muted) // the sound can only be turned off once the video is there
            put("currentTime", positionMs / 1000.0)
            if (speed != 1f) put("playbackRate", speed.coerceIn(MIN_SPEED, MAX_SPEED))
        }
        val type = answer.text("type")
        if (type != "MEDIA_STATUS" || mediaId == null) throw DeviceRefused("$type ${answer.int("detailedErrorCode") ?: ""}".trim())
        if (muted) {
            setMuted(true)
            if (play) play()
        }
    }

    override suspend fun play() = media("PLAY")
    override suspend fun pause() = media("PAUSE")
    override suspend fun seek(positionMs: Long) = media("SEEK") { put("currentTime", positionMs / 1000.0) }
    override suspend fun stop() { if (mediaId != null) media("STOP") }
    override suspend fun setSpeed(speed: Float) = media("SET_PLAYBACK_RATE") { put("playbackRate", speed.coerceIn(MIN_SPEED, MAX_SPEED)) }
    override suspend fun setMuted(muted: Boolean) = media("SET_VOLUME") { putJsonObject("volume") { put("muted", muted) } }
    override suspend fun setVolume(percent: Int) = receiver("SET_VOLUME") { putJsonObject("volume") { put("level", percent.coerceIn(0, 100) / 100.0) } }
    override suspend fun setDeviceMuted(muted: Boolean) = receiver("SET_VOLUME") { putJsonObject("volume") { put("muted", muted) } }

    private suspend fun media(type: String, fill: JsonObjectBuilder.() -> Unit = {}) {
        val ch = live()
        val mine = app.value ?: throw IOException("the receiver is gone")
        val id = mediaId ?: throw DeviceRefused("no video is loaded")
        val answer = ch.ask(MEDIA, mine.transport, type, times.answer) { put("mediaSessionId", id); fill() }
        if (answer.text("type") != "MEDIA_STATUS") throw DeviceRefused("$type: ${answer.text("type")} ${answer.text("reason").orEmpty()}".trim())
    }

    private suspend fun receiver(type: String, fill: JsonObjectBuilder.() -> Unit) {
        val answer = live().ask(RECEIVER, CastChannel.DEVICE, type, times.answer, fill = fill)
        if (answer.text("type") != "RECEIVER_STATUS") throw DeviceRefused("$type: ${answer.text("type")}")
    }

    private fun tellMedia(type: String) {
        val ch = channel ?: return
        ch.tell(MEDIA, app.value?.transport ?: return, type) { put("requestId", ch.nextId()) }
    }

    /** The connection, once there is one again. */
    private suspend fun live(): CastChannel {
        val l = link.first { it == Link.Up || it is Link.Down }
        if (l is Link.Down) throw CastException(l.problem, "the connection is over")
        return channel ?: throw IOException("not connected")
    }

    companion object {
        const val PORT = 8009
        /** Google's "default media receiver", on every device. */
        private const val RECEIVER_APP = "CC1AD845"
        private val NOT_ALLOWED = setOf("NOT_ALLOWED", "CANCELLED", "USER_NOT_ALLOWED", "USER_DENIED")
        private const val COMMAND_SEEK = 2
        private const val COMMAND_SPEED = 8192
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
    }
}
