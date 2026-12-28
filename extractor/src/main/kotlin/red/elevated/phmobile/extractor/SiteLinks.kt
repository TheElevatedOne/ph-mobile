package red.elevated.phmobile.extractor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** What a link to the site points at, as far as the app can show it. */
sealed interface SiteLink {
    /** A video, or a clip cut from one (`/view_clip.php`, see `isClipKey`). */
    data class Video(val viewKey: String, /** Where to begin, `&t=` as the site's own "Start at" writes it. */ val startSeconds: Int? = null) : SiteLink
    data class Short(val viewKey: String) : SiteLink
    data class Gif(val id: Long) : SiteLink
    data class Album(val id: Long) : SiteLink
    data class Photo(val id: Long) : SiteLink
    /** A channel (`/channels/…`) or a performer (`/model/…`, `/pornstar/…`) page; [path] is the page's root. */
    data class Uploader(val path: String, val name: String) : SiteLink
    data class Playlist(val id: Long) : SiteLink
    /** `/categories/<slug>` or `/video?c=<id>`, as the category list links them. */
    data class Category(val path: String, val name: String) : SiteLink
    data class Search(val query: String) : SiteLink
    data class GifSearch(val query: String) : SiteLink
    data class PhotoSearch(val query: String) : SiteLink
    data object Home : SiteLink
}

/**
 * Maps a site URL (any language subdomain, `m.`, http or https) to a [SiteLink]. Null for other hosts and for
 * pages the app has no screen for (user profiles, uploads, account pages…).
 */
object SiteLinks {
    private val KEY = Regex("[A-Za-z0-9]{4,40}")
    private val SLUG = Regex("[A-Za-z0-9_.%-]{1,120}")

    fun isSiteHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "pornhub.com" || h.endsWith(".pornhub.com")
    }

    fun parse(url: String): SiteLink? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        if (!isSiteHost(u.host)) return null
        val seg = u.pathSegments.filter { it.isNotEmpty() }
        val first = seg.firstOrNull()?.lowercase() ?: return SiteLink.Home
        val second = seg.getOrNull(1)
        fun id() = second?.toLongOrNull()?.takeIf { it > 0 }
        fun query() = u.queryParameter("search")?.trim()?.takeIf { it.isNotEmpty() }
        return when (first) {
            "view_video.php", "view_clip.php" -> u.queryParameter("viewkey")?.takeIf { KEY.matches(it) }?.let { SiteLink.Video(it, u.queryParameter("t")?.toIntOrNull()?.takeIf { t -> t > 0 }) }
            "embed" -> second?.takeIf { KEY.matches(it) }?.let { SiteLink.Video(it) }
            "shorties" -> second?.takeIf { KEY.matches(it) && it != "tag" }?.let(SiteLink::Short)
            "gif" -> id()?.let(SiteLink::Gif)
            "album" -> id()?.let(SiteLink::Album)
            "photo" -> id()?.let(SiteLink::Photo)
            "playlist" -> id()?.let(SiteLink::Playlist)
            "channels", "model", "pornstar", "users" -> second?.takeIf { SLUG.matches(it) }?.let { SiteLink.Uploader("/$first/$it", if (first == "users") it else title(it)) }
            "categories" -> second?.takeIf { SLUG.matches(it) }?.let { SiteLink.Category("/categories/$it", title(it)) }
            "gifs" -> if (second == "search") query()?.let(SiteLink::GifSearch) else null
            "albums" -> query()?.let(SiteLink::PhotoSearch)
            "video" -> when {
                second == "search" -> query()?.let(SiteLink::Search)
                second == null && u.queryParameter("c")?.toIntOrNull() != null -> SiteLink.Category("/video?c=${u.queryParameter("c")}", "Category")
                else -> null
            }
            else -> null
        }
    }

    /** "big-tits" → "Big Tits", used until the page itself supplies the real name. */
    private fun title(slug: String): String =
        slug.replace('-', ' ').replace('_', ' ').split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}
