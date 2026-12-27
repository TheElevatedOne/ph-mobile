package red.elevated.phmobile.playback

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

/** When the sleep timer pauses the video. */
sealed interface SleepSetting {
    data object Off : SleepSetting
    data class After(val minutes: Int) : SleepSetting
    data object EndOfVideo : SleepSetting
}

/** [leftMs]: time until the pause; null when off, or when the length of the video isn't known yet. */
data class SleepState(val setting: SleepSetting = SleepSetting.Off, val leftMs: Long? = null)

/** What the timer needs from the player. */
interface SleepTarget {
    /** The player's own volume, 0–1. */
    var volume: Float
    val playing: Boolean
    /** Time until the video ends, at the speed it plays at; null while its length isn't known. */
    val untilEndMs: Long?
    fun pause()
}

/**
 * Pauses the video after a while or at its end, and turns the sound down over the last seconds so that the silence wakes
 * nobody. The user's volume comes back with the pause. It counts on while the video is paused, like a kitchen timer.
 *
 * Runs in [scope], which has to be on the thread of the player. [onSlept] is called when it paused a playing video.
 */
class SleepTimer(
    private val scope: CoroutineScope,
    private val target: SleepTarget,
    private val onSlept: () -> Unit = {},
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val _state = MutableStateFlow(SleepState())
    val state: StateFlow<SleepState> = _state.asStateFlow()

    private var endsAt = 0L
    private val fade = SleepFade(target)
    private var job: Job? = null

    fun set(setting: SleepSetting) {
        job?.cancel()
        fade.restore()
        endsAt = if (setting is SleepSetting.After) clock() + setting.minutes * MINUTE_MS else 0
        _state.value = SleepState(setting)
        if (setting == SleepSetting.Off) return
        tick()
        job = scope.launch { while (state.value.setting != SleepSetting.Off) { delay(pace(state.value.leftMs)); tick() } }
    }

    /** More time, also while the sound already goes down. Only for a time in minutes. */
    fun extend(minutes: Int = EXTEND_MINUTES) {
        val setting = state.value.setting as? SleepSetting.After ?: return
        endsAt += minutes * MINUTE_MS
        _state.value = SleepState(SleepSetting.After(setting.minutes + minutes))
        tick()
    }

    /**
     * Tell it when a video is over, before the next one starts or the same one starts again. True: the timer was waiting
     * for this, so nothing else may start.
     */
    fun videoEnded(): Boolean {
        if (state.value.setting != SleepSetting.EndOfVideo) return false
        stop()
        return true
    }

    /** Looks at the clock: turns the sound down, or pauses when the time is up. */
    internal fun tick() {
        val left = when (state.value.setting) {
            SleepSetting.Off -> return
            is SleepSetting.After -> endsAt - clock()
            SleepSetting.EndOfVideo -> target.untilEndMs
        }
        if (state.value.setting is SleepSetting.After && left != null && left <= 0) return stop()
        fade.apply(left)
        _state.value = state.value.copy(leftMs = left)
    }

    private fun stop() {
        val played = target.playing
        target.pause()
        fade.restore()
        _state.value = SleepState()
        job?.cancel()
        if (played) onSlept()
    }

    /** Once a second for the time on the screen, often enough for an even fade at the end. */
    private fun pace(left: Long?): Long = when {
        left == null -> 1000
        left <= SleepFade.LENGTH_MS -> 100
        else -> min(1000, left - SleepFade.LENGTH_MS).coerceAtLeast(20)
    }

    companion object {
        val MINUTES = listOf(15, 30, 45, 60)
        const val EXTEND_MINUTES = 15
        private const val MINUTE_MS = 60_000L
    }
}

/** Turns the sound down towards the end and gives it back afterwards. If the user changes the volume meanwhile, that counts. */
internal class SleepFade(private val target: SleepTarget) {
    /** The user's volume while the fade has another one set. */
    private var own: Float? = null
    private var set = 0f

    /** Whether somebody else changed the volume since the last step; a player may round what it is given. */
    private val untouched: Boolean get() = abs(target.volume - set) < 0.005f

    fun apply(leftMs: Long?) {
        if (leftMs == null || leftMs >= LENGTH_MS) return restore()
        val base = own?.takeIf { untouched } ?: target.volume
        own = base
        set = base * gain(leftMs)
        target.volume = set
    }

    fun restore() {
        own?.let { if (untouched) target.volume = it }
        own = null
    }

    companion object {
        const val LENGTH_MS = 10_000L

        /** The ear hears a square as an even way down. */
        fun gain(leftMs: Long): Float = (leftMs.toFloat() / LENGTH_MS).coerceIn(0f, 1f).let { it * it }
    }
}
