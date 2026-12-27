package red.elevated.phmobile.cast

import android.content.Context
import android.net.Network
import androidx.annotation.StringRes
import okhttp3.HttpUrl
import red.elevated.phmobile.R
import java.io.InputStream
import java.net.InetAddress

enum class DeviceKind(@StringRes val label: Int) { CHROMECAST(R.string.cast_kind_chromecast), DLNA(R.string.cast_kind_dlna) }

/** A device in the home network that can show the video. */
class CastDevice internal constructor(
    /** The same for the same device in every search. */
    val id: String,
    val name: String,
    val model: String?,
    val kind: DeviceKind,
    internal val target: Target,
) {
    internal sealed interface Target
    /** An address that was typed in and is still being asked what it is. */
    internal data object Unknown : Target
    internal class Cast(val hosts: List<InetAddress>, val port: Int, val network: Network? = null) : Target
    internal class Dlna(val description: HttpUrl, val tv: DlnaTv) : Target
}

/** Why streaming does not work, for the user; the device's name goes into the text. */
enum class CastProblem(@StringRes val text: Int) {
    UNREACHABLE(R.string.cast_problem_unreachable),
    NO_RECEIVER(R.string.cast_problem_no_receiver),
    NOT_ALLOWED(R.string.cast_problem_not_allowed),
    NO_PICTURE(R.string.cast_problem_no_picture),
    CANNOT_PLAY(R.string.cast_problem_cannot_play),
    NO_FILE(R.string.cast_problem_no_file),
    NO_ACCESS(R.string.cast_problem_no_access),
    LOST(R.string.cast_problem_lost),
    STOPPED_THERE(R.string.cast_problem_stopped_there),
    TAKEN_OVER(R.string.cast_problem_taken_over),
    BAD_ADDRESS(R.string.cast_problem_bad_address),
    NOBODY_THERE(R.string.cast_problem_nobody_there),
    /** The site's address of the video is too old; the app loads the page again, the user sees nothing of it. */
    EXPIRED(R.string.cast_problem_cannot_play),
}

/** A [problem] with a device, ready to be shown. */
data class CastNotice(val problem: CastProblem, val device: String) {
    fun text(context: Context): String = context.getString(problem.text, device)
}

/** A video file on the phone. */
interface LocalVideo {
    val length: Long
    /** Its bytes, beginning with the one numbered [from]. */
    fun open(from: Long): InputStream
}

/** A video as streaming needs it; the app makes it from what is open in the player. */
class CastVideo(
    /** The real name. It only leaves the phone when the user allows it. */
    val title: String,
    val durationMs: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    /** The HLS address the phone itself plays; a Chromecast can load it directly. */
    val hls: String? = null,
    /** Unix seconds after which [hls] stops working. */
    val hlsExpiresAt: Long? = null,
    /** Asks the site for the address of the video as one MP4 file, `fresh` when the last one has expired; null when there is none. */
    val mp4: (suspend (fresh: Boolean) -> String?)? = null,
    /** A download, which needs no address at all. */
    val file: LocalVideo? = null,
)
