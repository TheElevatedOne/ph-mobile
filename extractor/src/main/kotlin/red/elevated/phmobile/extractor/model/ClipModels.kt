package red.elevated.phmobile.extractor.model

import kotlinx.serialization.Serializable

/** `/clips?o=`. */
@Serializable
enum class ClipSort(val param: String?) { NEWEST(null), MOST_VIEWED("mv"), TOP_RATED("tr") }

/** What the clip maker needs to know about a video. A video only has it where its uploader allows clips. */
@Serializable
data class ClipSource(
    val videoId: Long,
    val title: String,
    val durationSeconds: Int,
    val isVertical: Boolean,
    /** Where the site's own intro ends: a clip can't begin before it. */
    val introSeconds: Double,
    /** Secret; goes into the `X-Token` header of every call. */
    val token: String,
) {
    /** The site's editor starts half a second after the intro. */
    val earliestStart: Double get() = if (introSeconds > 0) introSeconds + 0.5 else 0.0

    companion object {
        const val MAX_SECONDS = 180
        val TITLE_LENGTH = 10..115
    }
}

/** Portrait cuts a tall strip out of a wide video, landscape keeps the whole picture. */
enum class ClipShape { PORTRAIT, LANDSCAPE }

/** What the site's GIF maker needs to know about a video. [uploadUrl] holds a token. Secret. */
class GifSource(val viewKey: String, val durationSeconds: Int, internal val uploadUrl: String) {
    companion object {
        /** How long a GIF can be, in seconds. */
        val SECONDS = 1..10
        val TITLE_LENGTH = 5..75
        const val MIN_TAGS = 2
    }
}

/** A GIF the site has just made. [deleteUrl] takes it off the site again. */
class MadeGif(val id: Long, val gifUrl: String?, val imageUrl: String?, val deleteUrl: String?)

/** A clip the site has cut but not published yet. */
data class ClipDraft(val id: String, val clipId: String, val suggestedTitle: String?)

/** One of the account's own clips (`/myclips`). [id] and [token] are for deleting it. */
@Serializable
data class MyClip(val video: VideoSummary, val id: String?, val token: String?)
