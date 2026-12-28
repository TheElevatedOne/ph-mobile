package red.elevated.phmobile.data

import android.content.Context
import androidx.annotation.StringRes
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.Refusal
import red.elevated.phmobile.vpn.VpnDownException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Everything that can go wrong and that the app has words for. The names are stored with failed changes and downloads,
 * so they stay as they are.
 */
enum class Problem(@StringRes val text: Int) {
    RATE_LIMITED(R.string.error_rate_limited),
    SESSION_EXPIRED(R.string.error_session_expired),
    NOT_SIGNED_IN(R.string.error_not_signed_in),
    PRIVATE_MODE(R.string.error_private_mode),
    REGION(R.string.error_region),
    REGION_VIDEO(R.string.error_region_video),
    REGION_AGE_CHECK(R.string.error_region_age_check),
    NOT_FOUND(R.string.error_not_found),
    PAID(R.string.error_paid),
    SITE_CHANGED(R.string.error_site_changed),
    NOT_SUPPORTED(R.string.error_not_supported),
    HTTP(R.string.error_http),
    REFUSED(R.string.error_refused),
    // The cause is named (timeout, reset, DNS …): "check your connection" alone hid real site and connection problems.
    NETWORK_TIMEOUT(R.string.error_network_timeout),
    NETWORK_OFFLINE(R.string.error_network_offline),
    NETWORK_REFUSED(R.string.error_network_refused),
    NETWORK_TLS(R.string.error_network_tls),
    NETWORK_OTHER(R.string.error_network_other),
    VPN_DOWN(R.string.error_vpn_down),

    // The site refused an action without saying why.
    RATING(R.string.error_rating),
    FAVORITE(R.string.error_favorite),
    WATCH_LATER_SAVE(R.string.error_watch_later_save),
    WATCH_LATER_REMOVE(R.string.error_watch_later_remove),
    LIKE_REMOVE(R.string.error_like_remove),
    SUBSCRIPTION(R.string.error_subscription),
    NO_SUBSCRIBE_BUTTON(R.string.error_no_subscribe_button),
    COMMENT(R.string.error_comment),
    COMMENT_VOTE(R.string.error_comment_vote),
    COMMENT_DELETE(R.string.error_comment_delete),
    PLAYLIST_CREATE(R.string.error_playlist_create),
    PLAYLIST_RENAME(R.string.error_playlist_rename),
    PLAYLIST_DELETE(R.string.error_playlist_delete),
    PLAYLIST_REMOVE(R.string.error_playlist_remove),
    PLAYLIST_NOT_YOURS(R.string.error_playlist_not_yours),
    TITLE_SHORT(R.string.error_title_short),
    TITLE_CHARACTERS(R.string.error_title_characters),
    TAGS(R.string.error_tags),
    CANNOT_WRITE_TO_MEMBER(R.string.error_cannot_write),
    BANNED_WORDS(R.string.error_banned_words),
    BAD_CHARACTERS(R.string.error_bad_characters),
    TEXT_LONG(R.string.error_text_long),
    CLIP_EXISTS(R.string.error_clip_exists),
    ACCOUNT_SETTING(R.string.error_account_setting),
    MESSAGE_REQUEST(R.string.error_message_request),
    MUTE(R.string.error_mute),
    NOT_INTERESTED(R.string.error_not_interested),

    DOWNLOAD_LINK_EXPIRED(R.string.error_download_link_expired),
    DOWNLOAD_NO_LINK(R.string.error_download_no_link),
    DOWNLOAD_RESUME(R.string.error_download_resume),
    DOWNLOAD_CUT_OFF(R.string.error_download_cut_off),
    DOWNLOAD_FOLDER(R.string.error_download_folder),
    DOWNLOAD_CREATE(R.string.error_download_create),
    DOWNLOAD_WRITE(R.string.error_download_write),

    BACKUP_WRITE(R.string.error_backup_write),
    BACKUP_READ(R.string.error_backup_read),
    BACKUP_NOT_OURS(R.string.error_backup_not_ours),
    BACKUP_PASSWORD(R.string.error_backup_password),
    ;

    companion object {
        /** What `:extractor` says itself when the site gives no reason. It has no resources, so its words are matched here. */
        val EXTRACTOR: Map<String, Problem> = mapOf(
            "Unavailable in your region" to REGION,
            "This video is not available in your country" to REGION_VIDEO,
            "This region requires the site's own age verification" to REGION_AGE_CHECK,
            "Rating failed" to RATING,
            "Favourite failed" to FAVORITE,
            "Could not save to Watch Later" to WATCH_LATER_SAVE,
            "Remove from Watch later failed" to WATCH_LATER_REMOVE,
            "Remove like failed" to LIKE_REMOVE,
            "Subscription failed" to SUBSCRIPTION,
            "Comment failed" to COMMENT,
            "Comment vote failed" to COMMENT_VOTE,
            "Delete comment failed" to COMMENT_DELETE,
            "Report failed" to REFUSED,
            "Remove from history failed" to REFUSED,
            "Playlist could not be created" to PLAYLIST_CREATE,
            "Rename failed" to PLAYLIST_RENAME,
            "Delete playlist failed" to PLAYLIST_DELETE,
            "Remove from playlist failed" to PLAYLIST_REMOVE,
            "Only your own playlists can be edited" to PLAYLIST_NOT_YOURS,
            "Title must be at least 3 characters" to TITLE_SHORT,
            "Title must not contain < or >" to TITLE_CHARACTERS,
            "At least 2 tags of 3–20 characters" to TAGS,
            "Settings failed" to ACCOUNT_SETTING,
            "Request failed" to MESSAGE_REQUEST,
            "Mute failed" to MUTE,
            "Not interested failed" to NOT_INTERESTED,
        )
    }
}

/** A [Problem] the app found itself. [detail] fills the placeholder of its text. */
class ProblemException(val problem: Problem, val detail: String? = null, cause: Throwable? = null) :
    IOException(listOfNotNull(problem.name, detail).joinToString(" "), cause)

/** What went wrong, in words. A message that comes from the site itself is shown as it is. */
fun Context.errorText(e: Throwable): String = errorText(errorCode(e))

/**
 * The words for a stored [errorCode]. Everything else stays as it is: messages of the site, and the English words that
 * versions before 2.0 stored.
 */
fun Context.errorText(code: String): String {
    val (problem, detail) = readErrorCode(code) ?: return code
    return getString(problem.text, detail)
}

/** What [errorCode] made: the problem and its detail (empty for none); null for words. */
internal fun readErrorCode(code: String): Pair<Problem, String>? {
    val (name, detail) = CODE.matchEntire(code)?.destructured ?: return null
    return Problem.entries.firstOrNull { it.name == name }?.let { it to detail }
}

/** An error in a form that can be stored and put into words later, when the app may be in another language. */
fun errorCode(e: Throwable): String = when (e) {
    is ProblemException -> code(e.problem, e.detail)
    is ExtractorException.RateLimited -> code(Problem.RATE_LIMITED)
    is ExtractorException.SessionExpired -> code(Problem.SESSION_EXPIRED)
    is ExtractorException.NotLoggedIn -> code(Problem.NOT_SIGNED_IN)
    is ExtractorException.GeoBlocked -> code(Problem.EXTRACTOR[e.message] ?: Problem.REGION)
    is ExtractorException.NotFound -> code(Problem.NOT_FOUND)
    is ExtractorException.PaidContent -> code(Problem.PAID)
    is ExtractorException.ParseFailure -> code(Problem.SITE_CHANGED, e.page)
    is ExtractorException.Unsupported -> code(Problem.NOT_SUPPORTED)
    is ExtractorException.Http -> code(Problem.HTTP, e.code.toString())
    is ExtractorException.Network -> networkCode(e) ?: otherCause(e)
    is ExtractorException.Refused -> code(when (e.reason) {
        Refusal.CANNOT_WRITE_TO_MEMBER -> Problem.CANNOT_WRITE_TO_MEMBER
        Refusal.BANNED_WORDS -> Problem.BANNED_WORDS
        Refusal.BAD_CHARACTERS -> Problem.BAD_CHARACTERS
        Refusal.TOO_LONG -> Problem.TEXT_LONG
        Refusal.OTHER -> Problem.REFUSED
    })
    is ExtractorException.DuplicateClip -> code(Problem.CLIP_EXISTS, e.title.orEmpty())
    is ExtractorException.ActionFailed -> said(e.message) ?: code(Problem.REFUSED)
    else -> networkCode(e) ?: said(e.message) ?: e.javaClass.simpleName
}

private val CODE = Regex("@([A-Z_]+)(?: (.*))?", RegexOption.DOT_MATCHES_ALL)

private fun code(problem: Problem, detail: String? = null) = "@" + listOfNotNull(problem.name, detail).joinToString(" ")

/** The extractor's own words become a code, the site's words stay. */
private fun said(message: String?): String? = message?.ifBlank { null }?.let { m -> Problem.EXTRACTOR[m]?.let { code(it) } ?: m }

private fun root(e: Throwable): Throwable = generateSequence(e) { it.cause }.last()

private fun networkCode(e: Throwable): String? = when (val root = root(e)) {
    is SocketTimeoutException -> code(Problem.NETWORK_TIMEOUT)
    is VpnDownException -> code(Problem.VPN_DOWN)
    is UnknownHostException -> code(Problem.NETWORK_OFFLINE)
    is ConnectException -> code(Problem.NETWORK_REFUSED)
    is SSLException -> code(Problem.NETWORK_TLS, root.message.orEmpty().take(60))
    else -> null
}

private fun otherCause(e: Throwable): String {
    val root = root(e)
    return code(Problem.NETWORK_OTHER, "${root.javaClass.simpleName}: ${root.message.orEmpty().take(80)}".trimEnd(':', ' '))
}
