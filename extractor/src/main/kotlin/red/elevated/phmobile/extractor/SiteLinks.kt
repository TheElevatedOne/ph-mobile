package red.elevated.phmobile.extractor

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.SpecialList
import red.elevated.phmobile.extractor.model.SpokenLanguage

/** What a link to the site points at, as far as the app can show it. */
sealed interface SiteLink {
    /** The part of the site the link leads into (`/gay/…`); null when it names none, or its page shows it anyway. */
    val segment: Segment? get() = null

    /** A video, or a clip cut from one (`/view_clip.php`, see `isClipKey`). */
    data class Video(val viewKey: String, /** Where to begin, `&t=` as the site's own "Start at" writes it. */ val startSeconds: Int? = null) : SiteLink
    data class Short(val viewKey: String) : SiteLink
    data class Gif(val id: Long) : SiteLink
    data class Album(val id: Long) : SiteLink
    data class Photo(val id: Long) : SiteLink
    /** A channel (`/channels/…`) or a performer (`/model/…`, `/pornstar/…`) page; [path] is the page's root. */
    data class Uploader(val path: String, val name: String) : SiteLink
    data class Playlist(val id: Long) : SiteLink
    /** `/categories/<slug>` or `/video?c=<id>`, as the category list links them, in the order the link names. */
    data class Category(val path: String, val name: String) : SiteLink
    /** A list of videos that is neither: `/video` in some order, a [SpecialList], a [SpokenLanguage]. */
    data class Videos(val path: String) : SiteLink
    data class Search(val query: String, override val segment: Segment? = null) : SiteLink
    data class GifSearch(val query: String, override val segment: Segment? = null) : SiteLink
    data class PhotoSearch(val query: String) : SiteLink
    /** One of the site's directories, or ([SiteSection.HOME]) the front page of a part of it. */
    data class Section(val section: SiteSection, override val segment: Segment? = null) : SiteLink
    data class Place(val place: SitePlace) : SiteLink
    data object Home : SiteLink
}

/** Pages of the site there is one of each. */
enum class SitePlace { CLIPS, COMMUNITY, CONTESTS, HALL_OF_FAME, RANDOM_VIDEO }

/**
 * Maps a site URL (any language subdomain, `m.`, http or https) to a [SiteLink]. Null for other hosts and for
 * pages the app has no screen for (uploads, account pages, help…). Covers what the site's own sitemap page links.
 */
object SiteLinks {
    private val KEY = Regex("[A-Za-z0-9]{4,40}")
    private val SLUG = Regex("[A-Za-z0-9_.%-]{1,120}")
    private val LIST_PARAMS = listOf("c", "o", "t", "cc", "p", "hd", "min_duration", "max_duration")
    private val VALUE = Regex("[A-Za-z0-9_-]{1,20}")

    fun isSiteHost(host: String?): Boolean {
        val h = host?.lowercase() ?: return false
        return h == "pornhub.com" || h.endsWith(".pornhub.com")
    }

    fun parse(url: String): SiteLink? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        if (!isSiteHost(u.host)) return null
        val all = u.pathSegments.filter { it.isNotEmpty() }
        // `/gay/…` and the like: the same pages of another part of the site.
        val part = all.firstOrNull()?.lowercase()?.let { first -> Segment.entries.firstOrNull { it != Segment.STRAIGHT && ("/$first" == it.homePath || "/$first" == it.prefix) } }
        if (part != null && all.size == 1) {
            // Trans has no `/video` of its own: its front page takes the order instead.
            val order = listQuery(u)
            return if (part == Segment.TRANS && order.isNotEmpty()) SiteLink.Videos(part.homePath + order) else SiteLink.Section(SiteSection.HOME, part)
        }
        val seg = if (part != null) all.drop(1) else all
        val root = part?.prefix.orEmpty()
        val first = seg.firstOrNull()?.lowercase() ?: return SiteLink.Home
        val second = seg.getOrNull(1)
        fun id() = second?.toLongOrNull()?.takeIf { it > 0 }
        fun query() = u.queryParameter("search")?.trim()?.takeIf { it.isNotEmpty() }
        fun directory(section: SiteSection) = if (second == null) SiteLink.Section(section, part) else null
        return when (first) {
            "view_video.php", "view_clip.php" -> u.queryParameter("viewkey")?.takeIf { KEY.matches(it) }?.let { SiteLink.Video(it, u.queryParameter("t")?.toIntOrNull()?.takeIf { t -> t > 0 }) }
            "embed" -> second?.takeIf { KEY.matches(it) }?.let { SiteLink.Video(it) }
            // A key has digits; `/shorties/tag` and other words are pages of their own.
            "shorties" -> if (second == null) directory(SiteSection.SHORTS) else second.takeIf { KEY.matches(it) && it.any(Char::isDigit) }?.let(SiteLink::Short)
            "gif" -> id()?.let(SiteLink::Gif)
            "album" -> id()?.let(SiteLink::Album)
            "photo" -> id()?.let(SiteLink::Photo)
            "playlist" -> id()?.let(SiteLink::Playlist)
            "channels", "model", "pornstar", "users" -> when {
                second != null -> second.takeIf { SLUG.matches(it) }?.let { SiteLink.Uploader("/$first/$it", if (first == "users") it else title(it)) }
                first == "channels" -> directory(SiteSection.CHANNELS)
                else -> null
            }
            "pornstars" -> directory(SiteSection.PORNSTARS)
            "playlists" -> directory(SiteSection.PLAYLISTS)
            "categories" -> if (second == null) directory(SiteSection.CATEGORIES)
                else second.takeIf { SLUG.matches(it) }?.let { SiteLink.Category("$root/categories/$it${listQuery(u)}", title(it)) }
            "gifs" -> if (second == "search") query()?.let { SiteLink.GifSearch(it, part) } else directory(SiteSection.GIFS)
            // The kinds of albums in the address are chosen on the page itself.
            "albums" -> query()?.let(SiteLink::PhotoSearch) ?: SiteLink.Section(SiteSection.PHOTOS, part)
            "video" -> when {
                second == "search" -> query()?.let { SiteLink.Search(it, part) }
                second == "random" -> SiteLink.Place(SitePlace.RANDOM_VIDEO)
                second != null -> null
                u.queryParameter("c")?.toIntOrNull() != null -> SiteLink.Category("$root/video${listQuery(u)}", "Category")
                else -> SiteLink.Videos("$root/video${listQuery(u)}")
            }
            "language" -> SpokenLanguage.entries.firstOrNull { it.slug == second }?.let { SiteLink.Videos(it.path + listQuery(u)) }
            "recommended" -> if (second == null) SiteLink.Home else null
            "clips" -> if (second == null) SiteLink.Place(SitePlace.CLIPS) else null
            "community" -> if (second == null) SiteLink.Place(SitePlace.COMMUNITY) else null
            "contest_hub" -> when (second) {
                null -> SiteLink.Place(SitePlace.CONTESTS)
                "hall-of-fame" -> SiteLink.Place(SitePlace.HALL_OF_FAME)
                else -> null
            }
            else -> if (second == null) SpecialList.entries.firstOrNull { it.path == "/$first" }?.let { SiteLink.Videos(it.path + listQuery(u)) } else null
        }
    }

    /** What of an address says which videos a list has and in which order; not its page, and nothing that only counts visits. */
    private fun listQuery(u: HttpUrl): String =
        LIST_PARAMS.mapNotNull { name -> u.queryParameter(name)?.takeIf { VALUE.matches(it) }?.let { "$name=$it" } }.joinToString("&").let { if (it.isEmpty()) "" else "?$it" }

    /** "big-tits" → "Big Tits", used until the page itself supplies the real name. */
    private fun title(slug: String): String =
        slug.replace('-', ' ').replace('_', ' ').split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}
