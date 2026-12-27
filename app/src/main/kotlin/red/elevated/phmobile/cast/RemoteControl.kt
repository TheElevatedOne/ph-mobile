package red.elevated.phmobile.cast

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

/** The video on the device as the app shows it: what the device reported last, with the user's newest wishes on top. */
data class RemoteState(
    val phase: Phase = Phase.IDLE,
    val playWhenReady: Boolean = false,
    /** Where it was at the time [at]; see [positionAt]. */
    val positionMs: Long = 0,
    val at: Long = 0,
    val durationMs: Long? = null,
    val speed: Float = 1f,
    val canSeek: Boolean = true,
    val canSpeed: Boolean = false,
    /** The sound of this video is off. */
    val muted: Boolean = false,
    /** Of the whole device, 0–100; null when it cannot be set from here. */
    val volume: Int? = null,
    val deviceMuted: Boolean = false,
    /** Set together with [Phase.FAILED]. */
    val problem: CastProblem? = null,
) {
    val isMoving: Boolean get() = phase == Phase.PLAYING && playWhenReady

    fun positionAt(time: Long): Long {
        val moved = if (isMoving) ((time - at) * speed).toLong().coerceAtLeast(0) else 0
        return (positionMs + moved).coerceIn(0, durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }
}

/**
 * Plays videos on a connected device. Its calls return at once and may come from the main thread: a wish shows in [state]
 * immediately and is handed to the device in the background. Of several quick wishes of one kind only the newest is sent,
 * so dragging a slider does not flood the TV. When the device refuses a video, the next way of getting it there is tried.
 */
internal class RemoteControl(
    private val session: RemoteSession,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    /** The ways to get a video to this device, the best one first. */
    private val ways: (CastVideo) -> List<Way>,
) {
    class Way(
        val name: String,
        /** Unix seconds after which the address is too old for the device to go on. */
        val expiresAt: Long? = null,
        /** Null when this way does not exist for the video after all; a [CastException] says why it cannot be used. */
        val open: suspend () -> RemoteMedia?,
    ) {
        val isExpired: Boolean get() = expiresAt != null && System.currentTimeMillis() / 1000 > expiresAt - 60
    }

    private enum class Stage { EMPTY, LOADING, RUNNING, ENDED, STOPPED, FAILED }

    /** Something the user wants. It is shown from the moment it is said until the device has done it. */
    private inner class Wish<T : Any>(val needsVideo: Boolean = true, private val send: suspend (T) -> Unit) {
        private var waiting: T? = null
        private var sending: T? = null
        private var again = false
        val shown: T? get() = waiting ?: sending
        val isWaiting: Boolean get() = waiting != null

        fun say(value: T) { waiting = value; again = true }
        fun forget() { waiting = null }
        fun take() { sending = waiting; waiting = null }
        suspend fun fulfil() { sending?.let { send(it) } }
        fun done() { sending = null }
        /** The connection broke meanwhile: once more, unless there is a newer wish by now. */
        fun repeatOnce() { if (again && waiting == null) waiting = sending; again = false }
    }

    private val lock = Any()
    /** Counts the videos: what still comes from the one before has to change nothing any more. */
    private var ticket = 0
    private var stage = Stage.EMPTY
    private var video: CastVideo? = null
    private var place = 0L
    private var wantsPlay = false
    private var wantsMuted = false
    private var wantedSpeed = 1f
    private var problem: CastProblem? = null
    @Volatile private var repeat = false

    private val seek = Wish<Long> { session.seek(it) }
    private val play = Wish<Boolean> { if (it) session.play() else session.pause() }
    private val speed = Wish<Float> { session.setSpeed(it) }
    private val muted = Wish<Boolean> { session.setMuted(it) }
    private val volume = Wish<Int>(needsVideo = false) { session.setVolume(it) }
    private val deviceMuted = Wish<Boolean>(needsVideo = false) { session.setDeviceMuted(it) }
    private val wishes = listOf(volume, deviceMuted, muted, seek, play, speed)
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private var job: Job? = null
    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state.asStateFlow()

    private val workers = listOf(
        scope.launch { session.device.collect { publish() } },
        scope.launch { for (signal in wake) while (fulfilOne()) Unit },
    )

    // ---- wishes ----

    fun load(video: CastVideo, positionMs: Long, play: Boolean) = change {
        this.video = video
        place = positionMs.coerceAtLeast(0)
        wantsPlay = play
        problem = null
        stage = Stage.LOADING
        forgetWishes()
        val mine = ++ticket
        replaceJob { bring(video, mine) }
    }

    /** Loads the video again where it is now, for example because the phone has a new address. */
    fun reload() {
        val (again, at) = synchronized(lock) { (video ?: return) to state.value }
        if (at.phase in setOf(Phase.BUFFERING, Phase.PLAYING, Phase.PAUSED)) load(again, at.positionAt(now()), at.playWhenReady)
    }

    fun play(on: Boolean) {
        val over = synchronized(lock) { video.takeIf { on && stage == Stage.ENDED } }
        if (over != null) return load(over, 0, true) // from the beginning
        change { wantsPlay = on; if (stage == Stage.RUNNING) play.say(on) }
    }

    fun seek(positionMs: Long) {
        val over = synchronized(lock) { video.takeIf { stage == Stage.ENDED } }
        if (over != null) return load(over, positionMs, state.value.playWhenReady)
        change { place = positionMs.coerceAtLeast(0); if (stage == Stage.RUNNING) seek.say(place) }
    }

    fun setSpeed(value: Float) = change { wantedSpeed = value; if (stage == Stage.RUNNING) speed.say(value) }

    fun setMuted(on: Boolean) = change { wantsMuted = on; if (stage == Stage.RUNNING) muted.say(on) }

    fun setVolume(percent: Int) = change { volume.say(percent.coerceIn(0, 100)) }

    fun changeVolume(by: Int) = change { (volume.shown ?: session.device.value.volume)?.let { volume.say((it + by).coerceIn(0, 100)) } }

    fun setDeviceMuted(on: Boolean) = change { deviceMuted.say(on) }

    /** At its end the video starts again. */
    fun setRepeat(on: Boolean) { repeat = on }

    fun stop() = change {
        val shown = stage == Stage.LOADING || stage == Stage.RUNNING
        stage = Stage.EMPTY
        problem = null
        video = null
        ticket++
        forgetWishes()
        replaceJob { if (shown) attempt("stop") { session.stop() } }
    }

    fun close() {
        job?.cancel()
        workers.forEach { it.cancel() }
    }

    private inline fun change(block: () -> Unit) {
        synchronized(lock) { block() }
        publish()
        wake.trySend(Unit)
    }

    private fun replaceJob(block: suspend () -> Unit) {
        val before = job
        job = scope.launch { before?.cancelAndJoin(); block() }
    }

    private suspend fun fulfilOne(): Boolean {
        val wish = synchronized(lock) { wishes.firstOrNull { it.isWaiting && (!it.needsVideo || stage == Stage.RUNNING) }?.also { it.take() } } ?: return false
        try {
            wish.fulfil()
        } catch (e: IOException) {
            log("refused: $e")
            if (e !is DeviceRefused && session.link.value !is Link.Down) synchronized(lock) { wish.repeatOnce() }
        } finally {
            synchronized(lock) { wish.done() }
            publish()
        }
        return true
    }

    private fun forgetWishes() = wishes.filter { it.needsVideo }.forEach { it.forget() }

    private suspend fun attempt(what: String, block: suspend () -> Unit) {
        try { block() } catch (e: IOException) { log("$what: $e") }
    }

    // ---- the video ----

    /** Tries one way after the other until the video plays; returns when it is over. */
    private suspend fun bring(video: CastVideo, mine: Int) {
        var problem = CastProblem.NO_FILE
        for (way in ways(video)) {
            if (way.isExpired) return end(mine, Stage.FAILED, CastProblem.EXPIRED)
            val media = try {
                way.open() ?: continue
            } catch (e: IOException) {
                log("${way.name}: $e")
                problem = (e as? CastException)?.problem ?: CastProblem.CANNOT_PLAY
                continue
            }
            problem = CastProblem.CANNOT_PLAY
            log("loading: ${way.name}")
            if (!follow(way, media, mine)) return
        }
        end(mine, Stage.FAILED, problem)
    }

    /** Loads and watches one video. True = the device does not play it this way. */
    private suspend fun follow(way: Way, media: RemoteMedia, mine: Int): Boolean {
        while (true) {
            val start = synchronized(lock) {
                if (mine != ticket) return false
                stage = Stage.LOADING
                Start(place, wantsPlay, wantedSpeed, wantsMuted)
            }
            publish()
            try {
                session.load(media, start.place, start.play, start.speed, start.muted)
            } catch (e: CastException) {
                return false // the session is over, and says so itself
            } catch (e: IOException) {
                log("${way.name}: $e")
                // Without a connection the device may never have heard of the video.
                if (e is DeviceRefused || session.link.value == Link.Up) return true
                continue
            }
            synchronized(lock) {
                if (mine != ticket) return false
                stage = Stage.RUNNING
                // What was wished while it loaded:
                if (place != start.place) seek.say(place)
                if (wantsPlay != start.play) play.say(wantsPlay)
                if (wantedSpeed != start.speed || (session.device.value.canSpeed && session.device.value.speed != wantedSpeed)) speed.say(wantedSpeed)
                if (wantsMuted != start.muted) muted.say(wantsMuted)
            }
            publish()
            wake.trySend(Unit)
            val last = session.device.first { it.phase.isOver }
            log("${way.name}: ${last.phase} at ${last.positionMs / 1000} s")
            when (last.phase) {
                Phase.FINISHED -> {
                    if (!repeat) { end(mine, Stage.ENDED); return false }
                    synchronized(lock) { if (mine == ticket) { place = 0; wantsPlay = true } }
                }
                Phase.FAILED -> {
                    synchronized(lock) { if (mine == ticket && last.positionMs > 0) place = last.positionMs }
                    if (way.isExpired) { end(mine, Stage.FAILED, CastProblem.EXPIRED); return false }
                    return true
                }
                else -> { end(mine, Stage.STOPPED); return false }
            }
        }
    }

    private class Start(val place: Long, val play: Boolean, val speed: Float, val muted: Boolean)

    private fun end(mine: Int, stage: Stage, problem: CastProblem? = null) {
        synchronized(lock) {
            if (mine != ticket) return
            this.stage = stage
            this.problem = problem
            if (stage == Stage.STOPPED) wantsPlay = false
            forgetWishes()
        }
        publish()
    }

    // ---- what is shown ----

    private fun publish(): Unit = synchronized(lock) {
        val d = session.device.value
        val time = now()
        val running = stage == Stage.RUNNING && !d.phase.isOver
        // Somebody may have used the TV's own remote control: then the app follows.
        if (running && play.shown == null) when (d.phase) { Phase.PLAYING -> wantsPlay = true; Phase.PAUSED -> wantsPlay = false; else -> Unit }
        if (running && seek.shown == null) place = d.positionAt(time)
        _state.value = RemoteState(
            phase = when (stage) {
                Stage.EMPTY -> Phase.IDLE
                Stage.LOADING -> Phase.BUFFERING
                Stage.RUNNING -> if (running && d.phase != Phase.IDLE) d.phase else Phase.BUFFERING
                Stage.ENDED -> Phase.FINISHED
                Stage.STOPPED -> Phase.STOPPED
                Stage.FAILED -> Phase.FAILED
            },
            playWhenReady = play.shown ?: wantsPlay,
            positionMs = if (stage == Stage.ENDED) d.durationMs ?: place else seek.shown ?: place,
            at = time,
            durationMs = (if (running) d.durationMs else null) ?: video?.durationMs ?: d.durationMs,
            speed = speed.shown ?: if (running) d.speed else wantedSpeed,
            canSeek = !running || d.canSeek,
            canSpeed = d.canSpeed,
            muted = muted.shown ?: if (running) d.muted else wantsMuted,
            volume = d.volume?.let { volume.shown ?: it },
            deviceMuted = deviceMuted.shown ?: d.deviceMuted,
            problem = problem,
        )
    }
}
