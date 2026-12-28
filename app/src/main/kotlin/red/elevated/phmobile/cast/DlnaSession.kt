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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetAddress
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Plays videos on a TV with DLNA ("UPnP AVTransport"). Such a TV takes commands but never reports by itself, so it is
 * asked every second how far it is.
 */
internal class DlnaSession(
    private val tv: DlnaTv,
    sockets: LanSockets,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    private val times: Times = Times(),
) : RemoteSession {

    /** How long to wait, in milliseconds; tests use shorter times. */
    class Times(
        val poll: Long = 1_000,
        /** The same while something is about to change: after a command, and while the TV loads. */
        val hurry: Long = 300,
        /** Some TVs ask "Allow this phone?" and only answer when somebody has. */
        val permission: Int = 60_000,
        /** After this long the user is told to look at the TV. */
        val asking: Long = 4_000,
        /** From the start command to the first picture. */
        val start: Long = 40_000,
        /** A TV that still says "stopped" this long after the start command does not play the file. */
        val refusal: Long = 12_000,
        /** Just after a command a TV may still report the state before it. */
        val settle: Long = 4_000,
        val again: Long = 1_500,
        val giveUp: Long = 60_000,
    )

    /** The video the TV was given, and what is known about it beyond the TV's reports. */
    private class Playing(address: String) {
        /** The end of the video's address, which nothing else on the TV has. */
        val mark = address.substringAfter("://").substringAfter('/')
        /** The TV tells the address of what it plays, so another one means another video. */
        @Volatile var isRecognised = false
        /** Loaded but not started; the TV is only told to play when the user wants it to. */
        @Volatile var parkedAt: Long? = null
        /** The TV has begun at 0:00 and is sent here as soon as it plays. */
        @Volatile var startsAt: Long? = null
        @Volatile var startedAt = 0L
        /** The TV has shown it. */
        @Volatile var ran = false
        /** What the last command leads to; until [expectedUntil] other reports are taken for old ones. */
        @Volatile var expected: Phase? = null
        @Volatile var expectedUntil = 0L
        @Volatile var jump: Jump? = null

        /** What the TV says now may be old already in a moment. */
        val isChanging: Boolean get() = parkedAt == null && (startsAt != null || expected != null || jump != null)

        fun expect(phase: Phase, forMs: Long) { expectedUntil = now() + forMs; expected = phase }
    }

    /** A jump the TV was asked for. */
    private class Jump(private val from: Long, private val to: Long, forMs: Long) {
        private val since = now()
        private val until = since + forMs

        /** For a while a TV still reports the place it came from, or 0:00 because it loads. */
        fun isOld(reported: Long, time: Long): Boolean {
            val off = abs(reported - to)
            val before = reported.coerceIn(from, from + (time - since).coerceAtLeast(0))
            return time < until && (off > NEAR_MS || abs(reported - before) < off)
        }
    }

    private val _link = MutableStateFlow<Link>(Link.Up)
    override val link: StateFlow<Link> = _link.asStateFlow()
    private val _device = MutableStateFlow(DeviceState())
    override val device: StateFlow<DeviceState> = _device.asStateFlow()
    @Volatile override var phoneAddress: InetAddress? = null
        private set

    /** Every connection shows by which of its addresses the TV knows the phone. */
    private val http = LanHttp({ host, port, timeoutMs -> sockets.connect(host, port, timeoutMs).also { phoneAddress = it.localAddress } })
    /** One command at a time: many TVs drop the second one. */
    private val turn = Mutex()
    private var poller: Job? = null
    private var maxVolume = 100
    @Volatile private var playing: Playing? = null
    /** The TV was made silent from here, so it gets its sound back at the end. */
    @Volatile private var silenced = false

    // ---- connection ----

    override suspend fun open() {
        try {
            transport("GetTransportInfo")
        } catch (e: IOException) {
            throw CastException(CastProblem.UNREACHABLE, e.message.orEmpty(), e)
        }
        val types = tv.connection?.let { s -> runCatching { call(s, "GetProtocolInfo")["Sink"] }.getOrNull() }.orEmpty()
            .split(',').mapNotNull { it.split(':').getOrNull(2)?.trim()?.lowercase() }.distinct()
        log("it plays: ${types.joinToString(" ").take(300)}")
        if (types.isNotEmpty() && types.none { it.startsWith("video/") || it == "*" }) throw CastException(CastProblem.NO_PICTURE, "sound only")
        maxVolume = tv.rendering?.description?.let { url -> runCatching { highestVolume(http.get(url).body) }.getOrNull() } ?: 100
        readVolume()
        poller = scope.launch { watch() }
    }

    private fun highestVolume(description: String): Int? = Xml.parse(description)?.all("stateVariable")?.firstOrNull { it.value("name") == "Volume" }
        ?.child("allowedValueRange")?.value("maximum")?.toIntOrNull()?.takeIf { it > 0 }

    override suspend fun close() {
        poller?.cancel()
        val mine = playing
        playing = null
        if (_link.value is Link.Down) return
        withTimeoutOrNull(4_000) {
            if (mine != null && mine.parkedAt == null) runCatching { transport("Stop") }
            if (silenced) runCatching { rendering("SetMute", "Channel" to "Master", "DesiredMute" to "0") }
        }
    }

    // ---- what the TV says ----

    /** Waits until it is time to ask again: not for long while something changes. */
    private suspend fun rest() {
        repeat((times.poll / times.hurry).toInt().coerceAtLeast(1)) {
            delay(times.hurry)
            val mine = playing ?: return@repeat
            if (mine.isChanging || (mine.parkedAt == null && _device.value.phase == Phase.BUFFERING)) return
        }
    }

    private suspend fun watch() {
        var silentSince = 0L
        var asked = now()
        while (_link.value !is Link.Down) {
            rest()
            // Nothing to follow: now and then a look whether it is still there.
            val everything = now() - asked >= 5 * times.poll
            if (!everything && (playing == null || playing?.parkedAt != null)) continue
            try {
                look()
                if (everything) { asked = now(); readVolume() }
                if (silentSince != 0L) log("the TV answers again")
                silentSince = 0L
                if (_link.value == Link.Retrying) _link.value = Link.Up
            } catch (_: DeviceRefused) {
                // Some refuse to tell anything while they load; the next round is soon.
            } catch (e: IOException) {
                if (silentSince == 0L) { silentSince = now(); log("the TV does not answer: $e") }
                val silence = now() - silentSince
                if (silence > times.giveUp) { _link.value = Link.Down(CastProblem.LOST); return }
                if (silence > times.giveUp / 12) _link.value = Link.Retrying
            }
        }
    }

    private suspend fun look() {
        val mine = playing
        val info = transport("GetTransportInfo")
        if (mine == null) return
        val place = try { transport("GetPositionInfo") } catch (_: DeviceRefused) { emptyMap() }
        if (playing !== mine) return // it was given another video meanwhile
        val address = place["TrackURI"].orEmpty()
        if (mine.mark in address) mine.isRecognised = true
        else if (mine.isRecognised && address.startsWith("http")) {
            log("the TV plays something else")
            _link.value = Link.Down(CastProblem.TAKEN_OVER)
            return _device.update { it.copy(phase = Phase.STOPPED, positionMs = it.positionAt(now()), at = now()) }
        }
        val time = now()
        val before = _device.value
        val duration = Upnp.millis(place["TrackDuration"])?.takeIf { it > 0 } ?: before.durationMs
        val phase = settled(mine, reported(mine, info, before.positionAt(time), duration, time), time).let {
            if (it == Phase.PLAYING) mine.ran = true
            // It shows the first seconds and has not come to the right place yet.
            if (it == Phase.PLAYING && mine.startsAt != null) Phase.BUFFERING else it
        }
        if (phase.isOver && !before.phase.isOver) {
            log("the video ended: ${info["CurrentTransportState"]} ${info["CurrentTransportStatus"].orEmpty()} at ${before.positionAt(time) / 1000} of ${duration?.div(1000)} s")
        }
        val position = Upnp.millis(place["RelTime"])
        _device.update { it.copy(phase = phase, positionMs = position(mine, it.positionAt(time), phase, position, time), at = time, durationMs = duration) }
    }

    private fun reported(mine: Playing, info: Map<String, String>, position: Long, duration: Long?, time: Long): Phase {
        val phase = when (info["CurrentTransportState"]) {
            "PLAYING" -> Phase.PLAYING
            "PAUSED_PLAYBACK" -> Phase.PAUSED
            "STOPPED", "NO_MEDIA_PRESENT" -> when {
                mine.parkedAt != null -> Phase.PAUSED
                !mine.ran -> if (time - mine.startedAt > times.refusal) Phase.FAILED else Phase.BUFFERING
                duration != null && position >= duration - END_MS -> Phase.FINISHED
                else -> Phase.STOPPED
            }
            else -> Phase.BUFFERING // TRANSITIONING
        }
        val stuck = phase == Phase.BUFFERING && !mine.ran && time - mine.startedAt > times.start
        return if (stuck || (info["CurrentTransportStatus"] == "ERROR_OCCURRED" && phase != Phase.PLAYING)) Phase.FAILED else phase
    }

    /** Right after "play" a TV may still say "paused", and the other way round. */
    private fun settled(mine: Playing, phase: Phase, time: Long): Phase {
        val expected = mine.expected ?: return phase
        if (phase == expected || phase == Phase.FAILED || time > mine.expectedUntil) {
            mine.expected = null
            return phase
        }
        return if (expected == Phase.PLAYING) Phase.BUFFERING else expected
    }

    private fun position(mine: Playing, expected: Long, phase: Phase, reported: Long?, time: Long): Long {
        (mine.parkedAt ?: mine.startsAt)?.let { return it }
        val isOld = reported != null && mine.jump?.isOld(reported, time) == true
        if (!isOld) mine.jump = null
        if (reported == null || isOld || phase.isOver) return expected
        // TVs count in whole seconds; following every small difference would make the seek bar tremble.
        return if (abs(reported - expected) < ROUNDING_MS) expected else reported
    }

    private suspend fun readVolume() {
        val volume = runCatching { rendering("GetVolume", "Channel" to "Master") }.getOrNull()?.get("CurrentVolume")?.toIntOrNull()
        val mute = runCatching { rendering("GetMute", "Channel" to "Master") }.getOrNull()?.get("CurrentMute")
        val silent = mute == "1" || mute.equals("true", ignoreCase = true)
        if (!silent) silenced = false
        _device.update { it.copy(volume = volume?.let { v -> (v * 100f / maxVolume).roundToInt().coerceIn(0, 100) }, deviceMuted = silent, muted = silent) }
    }

    // ---- commands ----

    override suspend fun load(media: RemoteMedia, positionMs: Long, play: Boolean, speed: Float, muted: Boolean) {
        val before = playing
        playing = null
        if (muted) runCatching { setMuted(true) }
        _device.update { it.copy(phase = Phase.BUFFERING, positionMs = positionMs, at = now(), durationMs = media.durationMs, speed = 1f, canSpeed = false) }
        val hint = scope.launch { delay(times.asking); _link.value = Link.Asking }
        try {
            // Many TVs take no new address while they still play the old one.
            if (before != null) runCatching { transport("Stop") }
            try {
                give(media)
            } catch (_: DeviceRefused) {
                runCatching { transport("Stop") } // another app's video may be in the way
                give(media)
            }
            val mine = Playing(media.url).apply { parkedAt = positionMs }
            playing = mine
            if (play) start(mine, positionMs) else _device.update { it.copy(phase = Phase.PAUSED) }
        } finally {
            hint.cancel()
            if (_link.value == Link.Asking) _link.value = Link.Up
        }
    }

    private suspend fun give(media: RemoteMedia) =
        transport("SetAVTransportURI", "CurrentURI" to media.url, "CurrentURIMetaData" to Upnp.note(media), readMs = times.permission)

    private suspend fun start(mine: Playing, from: Long) {
        mine.startedAt = now()
        mine.startsAt = from.takeIf { it >= START_MS }
        mine.parkedAt = null
        report(mine) { it.copy(phase = Phase.BUFFERING, positionMs = from, at = now()) }
        command(mine, "Play", "Speed" to "1", readMs = times.permission)
        mine.startedAt = now()
        if (from < START_MS) return
        try {
            // Hardly any TV starts in the middle: it has to play before it can jump.
            withTimeoutOrNull(times.start) { device.first { it.phase.isOver || playing !== mine || mine.ran } }
            repeat(4) {
                if (!mine.ran || playing !== mine || device.value.phase.isOver) return
                try {
                    return seek(from)
                } catch (e: DeviceRefused) {
                    delay(times.again)
                }
            }
        } finally {
            mine.startsAt = null // after four refusals it goes on from the beginning
        }
    }

    override suspend fun play() {
        val mine = playing ?: throw DeviceRefused("no video is loaded")
        mine.parkedAt?.let { return start(mine, it) }
        mine.expect(Phase.PLAYING, times.settle)
        command(mine, "Play", "Speed" to "1")
    }

    override suspend fun pause() {
        val mine = playing ?: throw DeviceRefused("no video is loaded")
        if (mine.parkedAt != null) return
        mine.expect(Phase.PAUSED, times.settle)
        try { command(mine, "Pause") } catch (e: DeviceRefused) { mine.expected = null; throw e }
        report(mine) { it.copy(phase = Phase.PAUSED, positionMs = it.positionAt(now()), at = now()) }
    }

    override suspend fun seek(positionMs: Long) {
        val mine = playing ?: throw DeviceRefused("no video is loaded")
        if (mine.parkedAt == null) {
            val from = if (mine.startsAt == null) device.value.positionAt(now()) else 0
            mine.jump = Jump(from, positionMs, times.settle)
            command(mine, "Seek", "Unit" to "REL_TIME", "Target" to Upnp.time(positionMs))
        } else mine.parkedAt = positionMs
        report(mine) { it.copy(positionMs = positionMs, at = now()) }
    }

    override suspend fun stop() {
        playing = null
        _device.update { it.copy(phase = Phase.STOPPED, positionMs = it.positionAt(now()), at = now()) }
        transport("Stop")
    }

    /** TVs offer this at most for running through a film without sound, so it is not used. */
    override suspend fun setSpeed(speed: Float) { throw DeviceRefused("the speed cannot be changed") }

    /** The sound of one video cannot be turned off here, only that of the TV. */
    override suspend fun setMuted(muted: Boolean) {
        if (muted == _device.value.deviceMuted) return
        if (!muted && !silenced) return // somebody made the TV silent on purpose
        setDeviceMuted(muted)
        silenced = muted
    }

    override suspend fun setVolume(percent: Int) {
        val value = percent.coerceIn(0, 100)
        rendering("SetVolume", "Channel" to "Master", "DesiredVolume" to (value * maxVolume / 100f).roundToInt().toString())
        _device.update { it.copy(volume = value) }
    }

    override suspend fun setDeviceMuted(muted: Boolean) {
        rendering("SetMute", "Channel" to "Master", "DesiredMute" to if (muted) "1" else "0")
        if (!muted) silenced = false
        _device.update { it.copy(deviceMuted = muted, muted = muted) }
    }

    /** A command for one video. It is not sent any more when the TV has got the next one before its turn comes. */
    private suspend fun command(mine: Playing, action: String, vararg arguments: Pair<String, String>, readMs: Int = ANSWER_MS) =
        call(tv.transport, action, "InstanceID" to "0", *arguments, readMs = readMs, isWanted = { playing === mine })

    private fun report(mine: Playing, change: (DeviceState) -> DeviceState) { if (playing === mine) _device.update(change) }

    private suspend fun transport(action: String, vararg arguments: Pair<String, String>, readMs: Int = ANSWER_MS) =
        call(tv.transport, action, "InstanceID" to "0", *arguments, readMs = readMs)

    private suspend fun rendering(action: String, vararg arguments: Pair<String, String>) =
        call(tv.rendering ?: throw DeviceRefused("no volume control"), action, "InstanceID" to "0", *arguments)

    private suspend fun call(
        service: UpnpService, action: String, vararg arguments: Pair<String, String>, readMs: Int = ANSWER_MS, isWanted: () -> Boolean = { true },
    ): Map<String, String> = turn.withLock {
        if (!isWanted()) throw DeviceRefused("$action comes too late")
        val headers = listOf("CONTENT-TYPE: text/xml; charset=\"utf-8\"", "SOAPACTION: \"${service.type}#$action\"")
        val answer = http.post(service.control, headers, Upnp.command(service.type, action, arguments.asList()), readMs)
        if (answer.code != 200) {
            val (code, words) = Upnp.refusal(answer.body)
            val reason = "$action: ${answer.code}, UPnP ${code ?: "?"} ${words.orEmpty().take(120)}".trim()
            log(reason)
            throw DeviceRefused(reason)
        }
        Upnp.answer(answer.body, action).orEmpty()
    }

    private companion object {
        const val ANSWER_MS = 10_000
        /** A video that stops this close to its end has ended by itself. */
        const val END_MS = 5_000L
        const val ROUNDING_MS = 1_800L
        const val NEAR_MS = 5_000L
        /** Less than this is not worth a jump. */
        const val START_MS = 3_000L
    }
}
