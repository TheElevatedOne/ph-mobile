package red.elevated.phmobile.extractor

/** Typed failures. The app maps each one to a user-facing state. */
sealed class ExtractorException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No login cookie at all. */
    class NotLoggedIn : ExtractorException("Not logged in")

    /** We had a login cookie but the site treats us as logged out. */
    class SessionExpired : ExtractorException("Session expired")

    class RateLimited(val retryAfterSeconds: Long?) : ExtractorException("Rate limited by the site")

    /** A selector or inline JSON blob was not found; the [page] parser needs fixing. */
    class ParseFailure(val page: String, val selector: String, cause: Throwable? = null) :
        ExtractorException("Could not parse $page (missing $selector)", cause)

    class GeoBlocked(reason: String) : ExtractorException(reason)

    class NotFound(val url: String) : ExtractorException("Not found: $url")

    /** Premium / paid / locked content. The app hides it. */
    class PaidContent : ExtractorException("Paid content is not supported")

    /** The feature needs a capture we don't have yet (see docs/site-map.md §11). */
    class Unsupported(feature: String) : ExtractorException("$feature is not supported yet (needs a HAR capture)")

    class Network(cause: Throwable) : ExtractorException(cause.message ?: "Network error", cause)

    class Http(val code: Int, val url: String) : ExtractorException("HTTP $code")

    /** A write action returned a failure payload. */
    class ActionFailed(message: String) : ExtractorException(message)

    /** The site has a code for why it didn't take a text. */
    class Refused(val reason: Refusal) : ExtractorException("Refused by the site: $reason")

    /** The same part of the video was cut before; [path] is that clip's page. */
    class DuplicateClip(val title: String?, val path: String?) : ExtractorException("This clip exists already")
}

enum class Refusal { CANNOT_WRITE_TO_MEMBER, BANNED_WORDS, BAD_CHARACTERS, TOO_LONG, OTHER }
