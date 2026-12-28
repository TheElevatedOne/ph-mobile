package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import org.jsoup.nodes.Document

/** Hidden fields of the logged-out page's sign-in form (`form.js-loginForm`, site-map §2). */
data class LoginForm(val token: String, val redirect: String, val from: String)

/** Outcome of `POST /front/authenticate`. */
sealed interface LoginResult {
    data class Success(val username: String) : LoginResult
    /** Wrong credentials, locked account, …: the site's own message. */
    data class Rejected(val message: String) : LoginResult
    /** Two-step verification, captcha or anything else the site wants a browser for. */
    data class NeedsBrowser(val reason: String) : LoginResult
}

object LoginFormParser {
    fun parse(doc: Document): LoginForm? {
        val form = doc.selectFirst("form.js-loginForm:has(input[name=token])") ?: return null
        fun v(name: String) = form.selectFirst("input[name=$name]")?.attr("value").orEmpty()
        val token = v("token").ifEmpty { return null }
        return LoginForm(token = token, redirect = v("redirect"), from = v("from").ifEmpty { "pc_login_modal_:index" })
    }
}

/**
 * `{"success":"1","message":"","redirect":…,"username":…}` on success (captured);
 * the site's JS also handles `twoStepVerification` and a non-empty `message` (login-form.js / signup-form.js).
 */
object LoginResponseParser {
    fun parse(body: String): LoginResult {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw ExtractorException.ParseFailure("login", "JSON body")
        val success = o.flag("success")
        val message = (o["message"] as? JsonPrimitive)?.contentOrNull.orEmpty().replace(Regex("<[^>]*>"), "").trim()
        return when {
            o.flag("twoStepVerification") -> LoginResult.NeedsBrowser("The site asks for a verification code.")
            o.flag("captcha") || o.containsKey("captchaRequired") -> LoginResult.NeedsBrowser("The site asks for a captcha.")
            success -> LoginResult.Success((o["username"] as? JsonPrimitive)?.contentOrNull.orEmpty())
            message.isNotBlank() -> LoginResult.Rejected(message)
            else -> LoginResult.Rejected("Sign-in failed.")
        }
    }

    private fun JsonObject.flag(key: String): Boolean {
        val p = this[key] as? JsonPrimitive ?: return false
        return p.booleanOrNull ?: (p.contentOrNull == "1" || p.contentOrNull.equals("true", true))
    }
}

/** What the owner's playlist page exposes for editing (playlist-view-pc.js, site-map §5). */
data class PlaylistEditInfo(
    val id: Long,
    val title: String,
    val description: String,
    /** `a|b|c`, as the update call expects. */
    val tags: String,
    /** `public` / `private` / `unlisted`, with the page's `_albums` suffix removed. */
    val status: String,
    val updateUrl: String,
    val deleteUrl: String?,
    val actionBaseUrl: String,
)

object PlaylistEditParser {
    private fun jsVar(html: String, name: String): String? =
        Regex("""\b$name\s*=\s*["']([^"']+)["']""").findAll(html).lastOrNull()?.groupValues?.get(1)

    /** Null on somebody else's playlist. The form is on every playlist's page; only the owner gets the button that opens it. */
    fun parse(doc: Document, html: String): PlaylistEditInfo? {
        if (doc.selectFirst("#js-editPlaylistTrigger") == null) return null
        val title = doc.selectFirst("#js-editPlaylistTitle") ?: return null
        val id = doc.selectFirst("#js-editPlaylistId")?.attr("value")?.toLongOrNull()
            ?: throw ExtractorException.ParseFailure("playlist", "#js-editPlaylistId")
        // The page lists the v1 and then the v2 URLs; the later assignment is the one the site uses.
        val update = jsVar(html, "playlistUpdateUrl") ?: throw ExtractorException.ParseFailure("playlist", "playlistUpdateUrl")
        return PlaylistEditInfo(
            id = id,
            title = title.attr("value"),
            description = doc.selectFirst("#js-editPlaylistDescription")?.text().orEmpty(),
            // The tag editor is a Vue component filled by JS; the page's context tags carry the same list.
            tags = doc.selectFirst("[data-context-tag]")?.attr("data-context-tag").orEmpty()
                .split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("|"),
            status = doc.selectFirst("#js-status")?.attr("value").orEmpty().removeSuffix("_albums").ifEmpty { "private" },
            updateUrl = update,
            deleteUrl = jsVar(html, "playlistDeleteUrl"),
            actionBaseUrl = jsVar(html, "playlistActionBaseUrl") ?: "/api/v2/playlist/",
        )
    }

    /** What takes all videos out of the playlist, or only the watched ones; also on the page of Watch later. */
    fun emptyUrl(html: String, watchedOnly: Boolean): String? =
        if (watchedOnly) Regex(""""ajaxRemoveWatched"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)?.replace("\\/", "/")
        else jsVar(html, "removeAllVideosFromPlaylist")
}

/** `PUT …/update` → `{"success":1,"message":"Success!","toaster":{…}}`; same shape assumed for delete/remove. */
object PlaylistEditResponseParser {
    fun check(body: String, what: String) {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: if (body.isBlank()) return else throw ExtractorException.ParseFailure(what, "JSON body")
        val s = (o["success"] as? JsonPrimitive)?.contentOrNull
        if (s == "1" || s.equals("true", true)) return
        val msg = (o["message"] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
            ?: ((o["toaster"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull
        throw ExtractorException.ActionFailed(msg ?: "$what failed")
    }
}

/**
 * `POST /api/v1/comment/add` → `{"status":"PASS","statusMessage":…,"id":"<uuid>","comment":…,"deleteLink":…,"voteUp":…}`;
 * a reply answers with `"id":0` and empty links (captured 2026-12-16). Anything but PASS carries the reason in `statusMessage`.
 */
object CommentResponseParser {
    fun parse(body: String, text: String, itemId: String): red.elevated.phmobile.extractor.model.Comment {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw ExtractorException.ParseFailure("comment", "JSON body")
        fun str(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull?.ifBlank { null }
        if (!str("status").equals("PASS", true)) throw ExtractorException.ActionFailed(str("statusMessage") ?: str("message") ?: "Comment failed")
        val id = str("id")?.takeIf { it != "0" }
        return red.elevated.phmobile.extractor.model.Comment(
            author = "You", authorPath = null, dateText = "now",
            message = str("comment") ?: text, votes = 0,
            id = id, rateUrl = str("voteUp"), replyUrl = null, itemId = itemId, deleteUrl = str("deleteLink"),
        )
    }
}
