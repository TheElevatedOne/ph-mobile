package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.model.PlaylistCard
import red.elevated.phmobile.extractor.model.PlaylistDetail
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.filter.ContentFilter
import red.elevated.phmobile.extractor.model.ChannelSummary
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Playlist
import red.elevated.phmobile.extractor.model.RateResult
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.jsoup.nodes.Document

/** `GET /users/<name>/playlists` — the user's own playlist sections (the header dropdown is ignored). */
object PlaylistsParser {
    fun parse(doc: Document): List<Playlist> {
        // `#favPlaylistSection` holds other people's playlists the user favourited: not the user's own.
        val sections = doc.select("ul.user-playlist[id]:not(#playListHeaderSection):not(#favPlaylistSection)")
        if (sections.isEmpty() && doc.selectFirst("#playListHeaderSection") == null) {
            throw ExtractorException.ParseFailure("playlists", "ul.user-playlist")
        }
        return sections.flatMap { ul ->
            val private = ul.id().contains("private", ignoreCase = true)
            ul.select("li[id^=playlist_]").mapNotNull { li ->
                val id = li.id().removePrefix("playlist_").toLongOrNull() ?: return@mapNotNull null
                val img = li.selectFirst("img.largeThumb")
                Playlist(
                    id = id,
                    title = Text.clean(li.selectFirst(".thumbnail-info-wrapper .title a")?.text()) ?: "Playlist $id",
                    videoCount = li.selectFirst(".playlist-videos .number span")?.text()?.trim()?.toIntOrNull(),
                    thumbnailUrl = listOf("data-mediumthumb", "data-thumb_url", "src").firstNotNullOfOrNull { a ->
                        img?.attr(a)?.takeIf { it.startsWith("http") }
                    },
                    isPrivate = private,
                )
            }
        }.distinctBy { it.id }
    }
}

/** `GET /channels?page=N` */
object ChannelsDirectoryParser {
    fun parse(doc: Document, page: Int): Page<ChannelSummary> {
        // `/channels` (landing page): `#allChannelsSection li.mainChannels`; `/channels?o=…`: `li.wrap` in
        // `#filterChannelsSection`, or `#alphabeticChannelSection` for A–Z.
        // `/channels/search`: `li.wrap` in `#searchChannelsSection`.
        val list = doc.selectFirst("#filterChannelsSection, #alphabeticChannelSection, #allChannelsSection, #searchChannelsSection")
            ?: throw ExtractorException.ParseFailure("channels", "#filterChannelsSection")
        val items = list.select("li.mainChannels, li.wrap").mapNotNull { li ->
            // The picture is a link of the same class, without text.
            val a = li.select("a.usernameLink[href^=/channels/]").firstOrNull { it.hasText() } ?: return@mapNotNull null
            ChannelSummary(
                name = Text.clean(a.text()) ?: return@mapNotNull null,
                path = a.attr("href"),
                imageUrl = li.selectFirst(".avatar img")?.attr("src")?.takeIf { it.startsWith("http") },
                rank = li.selectFirst(".rank span")?.text()?.filter { it.isDigit() }?.toIntOrNull(),
            )
        }
        return Page(items, page, VideoListParser.nextPage(doc, page))
    }
}

/** JSON lists: `/api/v2/playlist/<id>/videos`, `/api/v2/playlist/videos_watchlater`. */
object PlaylistVideosJsonParser {
    fun parse(body: String, page: Int): Page<VideoSummary> {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).obj() }.getOrNull()
            ?: throw ExtractorException.ParseFailure("playlist videos", "JSON body")
        val arr = o["videos"] as? JsonArray ?: throw ExtractorException.ParseFailure("playlist videos", "videos")
        var filtered = 0
        val items = arr.mapNotNull { el ->
            val v = el as? JsonObject ?: return@mapNotNull null
            // Paid/locked entries: premium flag, pay-per-view, or a lock overlay.
            if (v["premium"].bool() == true || v["isPaidView"].bool() == true || !v["showLock"].str().isNullOrBlank()) {
                filtered++
                return@mapNotNull null
            }
            val vkey = v["vkey"].str() ?: return@mapNotNull null
            VideoSummary(
                id = v["id"].long(),
                viewKey = vkey,
                title = v["title"].str() ?: return@mapNotNull null,
                thumbnailUrl = v["xSmallThumbNew"].str() ?: v["thumb"].str(),
                previewUrl = null,
                durationSeconds = v["duration"].int(),
                views = null,
                uploader = null,
            )
        }.distinctBy { it.viewKey }
        val next = o["pagination"].obj()?.get("nextPage").int()?.takeIf { it > page }
        return Page(items, page, next, filtered)
    }
}

/** `GET /video/get_media?…` → progressive MP4 variants (signed, bound to the client IP). */
object GetMediaParser {
    fun parse(body: String): List<StreamVariant> {
        val arr = runCatching { InlineJson.json.parseToJsonElement(body) as? JsonArray }.getOrNull()
            ?: throw ExtractorException.ParseFailure("get_media", "JSON array")
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val url = o["videoUrl"].str()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            if (o["format"].str() != "mp4") return@mapNotNull null
            StreamVariant(
                format = StreamFormat.MP4,
                height = o["quality"].int() ?: minOf(o["height"].int() ?: 0, o["width"].int() ?: Int.MAX_VALUE),
                width = o["width"].int(),
                url = url,
                isDefault = o["defaultQuality"].bool() ?: false,
            )
        }.sortedByDescending { it.height }
    }
}

object PlaylistActionParser {
    /** `POST /api/v2/playlist/create` → the new playlist. */
    fun created(body: String): Playlist {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).obj() }.getOrNull()
            ?: throw ExtractorException.ParseFailure("playlist create", "JSON body")
        if (o["success"].bool() == false || o["id"] == null) {
            throw ExtractorException.ActionFailed(o["message"].str() ?: o["error"].str() ?: "Playlist could not be created")
        }
        return Playlist(
            id = o["id"].long() ?: throw ExtractorException.ParseFailure("playlist create", "id"),
            title = o["title"].str().orEmpty(),
            videoCount = o["videoCount"].int(),
            thumbnailUrl = (o["urlThumbnails"] as? JsonArray)?.firstOrNull().obj()?.get("thumb").str(),
            isPrivate = o["status"].str() == "private",
        )
    }
}

/** `POST /api/v1/video/rate` → `{"id":…,"value":"1|814|0","msg":"Thanks!"}` (value = vote|likes|dislikes). */
object RateParser {
    fun parse(body: String): RateResult {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).obj() }.getOrNull()
            ?: throw ExtractorException.ParseFailure("rate", "JSON body")
        val parts = o["value"].str()?.split('|').orEmpty()
        return RateResult(parts.getOrNull(1)?.toIntOrNull(), parts.getOrNull(2)?.toIntOrNull(), o["msg"].str())
    }
}

/** Logout link in the header profile menu: `.logOutOverlay a[href*=/user/logout]`. */
object LogoutLinkParser {
    fun parse(doc: Document): String? =
        doc.selectFirst(".logOutOverlay a[href*=/user/logout], a[href*=/user/logout]")?.attr("href")
            ?.takeUnless { ContentFilter.isExternalUrl(it) }
}

/**
 * Public playlist cards: the directory (`/playlists`, `/gay/playlists`, …) and `/users/<u>/playlists/favorites`.
 * Each card is `div.playlistWrapperUpdated`: title link `/playlist/<id>`, `img.playlistThumb`, views and favourite
 * counts in `.ratingWrapper`, the video count in `.thumbCountUpdated`, performers in `.modelsList`.
 */
object PlaylistDirectoryParser {
    fun parse(doc: Document, page: Int, pageName: String = "playlists"): red.elevated.phmobile.extractor.model.Page<red.elevated.phmobile.extractor.model.PlaylistCard> {
        val cards = doc.select("div.playlistWrapperUpdated")
        val items = cards.mapNotNull { w ->
            val link = w.selectFirst(".title a[href*=/playlist/]") ?: w.selectFirst("a[href*=/playlist/]") ?: return@mapNotNull null
            val id = Regex("""/playlist/(\d+)""").find(link.attr("href"))?.groupValues?.get(1)?.toLongOrNull() ?: return@mapNotNull null
            val img = w.selectFirst("img.playlistThumb, img")
            red.elevated.phmobile.extractor.model.PlaylistCard(
                id = id,
                title = Text.clean(link.text()) ?: Text.clean(img?.attr("alt")) ?: "Playlist $id",
                thumbnailUrl = listOf(img?.attr("src"), img?.attr("data-src"), img?.attr("data-mediumthumb")).firstOrNull { it != null && it.startsWith("http") },
                videoCount = w.selectFirst(".thumbCountUpdated span")?.text()?.let { Text.parseCount(it)?.toInt() },
                views = Text.parseCount(w.selectFirst(".ratingWrapper .views span")?.text()),
                favourites = Text.parseCount(w.selectFirst(".ratingWrapper .favourites span")?.text()),
                performers = w.select(".modelsList a").mapNotNull { Text.clean(it.text()) },
            )
        }.distinctBy { it.id }
        if (items.isEmpty() && cards.isEmpty() && doc.selectFirst(".playlistsList, #playlistsList, .emptyPlaylist, .noResults") == null && pageName == "playlists") {
            throw ExtractorException.ParseFailure(pageName, "div.playlistWrapperUpdated")
        }
        return red.elevated.phmobile.extractor.model.Page(items, page, NumberedPagination.nextPage(doc, page) ?: VideoListParser.nextPage(doc, page))
    }

    /** "Playlists containing …" under a video: `#under-player-playlists li#playlist_<id>`. */
    fun underVideo(doc: Document): List<PlaylistCard> = doc.select("#under-player-playlists li[id^=playlist_]").mapNotNull { li ->
        val id = li.id().substringAfter('_').toLongOrNull() ?: return@mapNotNull null
        val img = li.selectFirst("img")
        PlaylistCard(
            id = id,
            title = Text.clean(li.selectFirst(".playlistTitleBlock a")?.text()) ?: Text.clean(img?.attr("alt")) ?: return@mapNotNull null,
            thumbnailUrl = listOf("data-mediumthumb", "data-thumb_url", "src").firstNotNullOfOrNull { k -> img?.attr(k)?.takeIf { it.startsWith("http") } },
            videoCount = li.selectFirst(".playlist-videos .number span")?.text()?.let { Text.parseCount(it)?.toInt() },
            views = Text.parseCount(li.selectFirst(".playlistDetailBlock .views var")?.text()),
            favourites = Text.parseCount(li.selectFirst(".playlistDetailBlock .favorited")?.ownText()),
            owner = Text.clean(li.selectFirst(".usernameLink")?.text()),
        )
    }

    /** The head of a playlist's page: who made it, its tags and what is written about it. */
    fun detail(doc: Document, html: String, id: Long): PlaylistDetail {
        val about = doc.selectFirst("#js-aboutPlaylistTabView")
        val own = PlaylistEditParser.parse(doc, html)
        return PlaylistDetail(
            id = id,
            // On the owner's page the element of that name is a button, "Watch Playlist".
            title = Text.clean(own?.title) ?: Text.clean(doc.selectFirst("h1.playlistTitle")?.text()),
            owner = about?.selectFirst(".usernameWrap a[href]")?.let { VideoItemParser.parseUploader(it) },
            views = Text.parseCount(doc.selectFirst("#viewsRatings .count")?.text()),
            ratingPercent = doc.selectFirst("#playlistTopHeader .rating")?.text()?.filter { it.isDigit() }?.toIntOrNull(),
            tags = about?.select(".js-tagsWrap a").orEmpty().mapNotNull { Text.clean(it.text()) }.distinct(),
            // The text may stand behind the word "Description:" in a span of its own.
            description = Text.clean(own?.description) ?: Text.clean(about?.selectFirst(".js-playlistDescription")?.ownText()),
            isOwn = own != null,
            isPrivate = own != null && own.status != "public",
        )
    }

    /** The action token of a playlist page (`playlistFavouriteRemoveUrl = "…?token=…"`, or the page's data-token). */
    fun token(doc: Document, html: String): String? =
        Regex("""favourite_remove\?token=([A-Za-z0-9_\-.%]+)""").find(html)?.groupValues?.get(1)
            ?: doc.selectFirst("[data-token]")?.attr("data-token")?.ifEmpty { null }
}
