package red.elevated.phmobile.cast

import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.net.InetAddress

/** What the device is doing. The last three mean that this video is over there. */
enum class Phase {
    IDLE, BUFFERING, PLAYING, PAUSED,
    /** Played to its end. */
    FINISHED,
    /** The device gave up on the video. */
    FAILED,
    /** Stopped at the device: with its own remote control, or because something else is shown there now. */
    STOPPED,
    ;

    val isOver: Boolean get() = this == FINISHED || this == FAILED || this == STOPPED
}

/** What a device reported last. The position is the one at the time [at] (see [now]). */
internal data class DeviceState(
    val phase: Phase = Phase.IDLE,
    val positionMs: Long = 0,
    val at: Long = 0,
    val durationMs: Long? = null,
    val speed: Float = 1f,
    val canSeek: Boolean = true,
    val canSpeed: Boolean = false,
    /** Of the whole device, 0–100; null when it does not let others set it. */
    val volume: Int? = null,
    val deviceMuted: Boolean = false,
    /** Of this video only. */
    val muted: Boolean = false,
) {
    fun positionAt(time: Long): Long {
        val moved = if (phase == Phase.PLAYING) ((time - at) * speed).toLong().coerceAtLeast(0) else 0
        return (positionMs + moved).coerceIn(0, durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
    }
}

/** The connection to the device, apart from what it plays. */
internal sealed interface Link {
    data object Up : Link
    /** Somebody has to allow the phone at the device first. */
    data object Asking : Link
    /** Lost; the phone tries to get it back. */
    data object Retrying : Link
    data class Down(val problem: CastProblem) : Link
}

/** A video in the form the device is given. */
internal data class RemoteMedia(
    val url: String,
    /** MIME type. */
    val type: String,
    /** The name shown on the device. */
    val title: String,
    /** HLS only: the pieces are MP4 and not MPEG-TS; null = not known. */
    val mp4Pieces: Boolean? = null,
    val durationMs: Long? = null,
    val sizeBytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
)

/**
 * A connected device. Every call waits until the device has done what it was asked to, and throws an [IOException] when it
 * does not: [DeviceRefused] when it answered with a no, anything else when the connection is the reason.
 */
internal interface RemoteSession {
    val link: StateFlow<Link>
    val device: StateFlow<DeviceState>

    /** The phone's own address in the network it shares with the device. */
    val phoneAddress: InetAddress?

    suspend fun open()
    /** With [muted] not a moment of sound is heard, also at the start. */
    suspend fun load(media: RemoteMedia, positionMs: Long, play: Boolean, speed: Float, muted: Boolean)
    suspend fun play()
    suspend fun pause()
    suspend fun seek(positionMs: Long)
    suspend fun stop()
    suspend fun setSpeed(speed: Float)
    suspend fun setMuted(muted: Boolean)
    suspend fun setVolume(percent: Int)
    suspend fun setDeviceMuted(muted: Boolean)

    /** Ends the video on the device and the connection. */
    suspend fun close()
}

/** The device answered, but will not do it. */
internal class DeviceRefused(message: String) : IOException(message)

/** Streaming to the device is not possible; [problem] is the reason for the user. */
internal class CastException(val problem: CastProblem, message: String, cause: Throwable? = null) : IOException(message, cause)
