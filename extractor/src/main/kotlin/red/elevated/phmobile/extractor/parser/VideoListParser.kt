package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.filter.ContentFilter
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Parses one `li.pcVideoListItem` into a [VideoSummary]. Shared by every list page. */
object VideoItemParser {
    const val ITEM_SELECTOR = "li.pcVideoListItem[data-video-vkey]"

    fun parse(li: Element): VideoSummary? {
        val vkey = li.attr("data-video-vkey").ifEmpty { return null }
        val thumbLink = li.selectFirst("a.linkVideoThumb, a.js-linkVideoThumb")
        val img = li.selectFirst("img.js-videoThumb, img.thumb, img")
        val title = Text.clean(thumbLink?.attr("title"))
            ?: Text.clean(li.selectFirst(".title a")?.text())
            ?: Text.clean(img?.attr("alt"))
            ?: return null
        val thumb = img?.attr("src")?.takeIf { it.startsWith("http") }
            ?: img?.attr("data-image")?.takeIf { it.startsWith("http") }
            ?: img?.attr("data-mediumthumb")?.takeIf { it.startsWith("http") }
        return VideoSummary(
            id = li.attr("data-video-id").toLongOrNull() ?: li.attr("data-id").toLongOrNull(),
            viewKey = vkey,
            title = title,
            thumbnailUrl = thumb,
            previewUrl = img?.attr("data-mediabook")?.takeIf { it.startsWith("http") },
            durationSeconds = Text.parseDuration(li.selectFirst("var.duration")?.text()),
            views = Text.parseCount(li.selectFirst("span.views var, .views var")?.text()),
            // The tick is beside the link on some pages, further out in the card on others.
            uploader = parseUploader(li.selectFirst(".videoUploaderBlock .usernameWrap a, .usernameWrap a"))
                ?.let { if (it.verified) it else it.copy(verified = li.selectFirst(VERIFIED) != null) },
            // On the desktop pages the mark is always there, hidden until the video was opened.
            watched = li.selectFirst(".watchedVideoText:not(.hidden), .watchedVideo") != null,
        )
    }

    fun parseUploader(a: Element?): UploaderRef? {
        a ?: return null
        val name = Text.clean(a.text()) ?: Text.clean(a.attr("title")) ?: return null
        val path = a.attr("href").ifEmpty { null }
        val verified = a.parent()?.selectFirst(VERIFIED) != null
        return UploaderRef(name, path, uploaderType(path), verified)
    }

    /** The verified tick: `.verified-icon` (desktop, older mobile pages), `.ph-icon-badge-verified` (mobile since 2026-12). */
    const val VERIFIED = ".verified-icon, .verifiedIcon, .ph-icon-badge-verified"

    fun uploaderType(path: String?): UploaderType = when {
        path == null -> UploaderType.UNKNOWN
        path.startsWith("/channels/") -> UploaderType.CHANNEL
        path.startsWith("/model/") -> UploaderType.MODEL
        path.startsWith("/pornstar/") -> UploaderType.PORNSTAR
        path.startsWith("/users/") -> UploaderType.USER
        else -> UploaderType.UNKNOWN
    }
}

/** Parses a list page: picks the right container, filters items, reads pagination. */
object VideoListParser {
    /** Main result containers, in priority order. Header dropdown lists are never used. */
    val CONTAINERS = listOf(
        "#videoSearchResult", "#singleFeedSection", "#videoCategory", "#incategoryVideos",
        "#showAllChanelVideos", "#mostRecentVideosSection", "#moreData", "#likedVideosSection",
        "#recommendedListings", "#videoPlaylist",
    )

    fun parse(doc: Document, pageName: String, page: Int, containers: List<String> = CONTAINERS): Page<VideoSummary> {
        val container = containers.firstNotNullOfOrNull { doc.selectFirst(it) }
            ?: throw ExtractorException.ParseFailure(pageName, containers.joinToString())
        val (items, filtered) = parseItems(container)
        return Page(items, page, nextPage(doc, page), filtered)
    }

    /** Returns kept items and the number dropped by [ContentFilter]. Duplicates (same vkey) are removed. */
    fun parseItems(container: Element): Pair<List<VideoSummary>, Int> {
        var filtered = 0
        val seen = HashSet<String>()
        val items = container.select("${VideoItemParser.ITEM_SELECTOR}, li.js_promoItem").mapNotNull { li ->
            if (ContentFilter.check(li) != null) {
                filtered++
                return@mapNotNull null
            }
            VideoItemParser.parse(li)?.takeIf { seen.add(it.viewKey) }
        }
        return items to filtered
    }

    /**
     * `li.page_next a` first; the home page's points at `/video` without a page, so fall back to `<link rel=next>`.
     * The mobile subscription feed and watch history only have a "Next" button (`div.page_next > a`).
     */
    fun nextPage(doc: Document, current: Int): Int? = listOf(
        doc.selectFirst(".pagination3 li.page_next a[href]")?.attr("href"),
        doc.selectFirst("link[rel=next]")?.attr("href"),
        doc.selectFirst("div.page_next a[href]")?.attr("href"),
    ).firstNotNullOfOrNull { href -> Text.queryParam(href, "page")?.toIntOrNull()?.takeIf { it > current } }
}

/**
 * Lists in the site's mobile layout (`platform=mobile`), whose thumbnails are 480×270 instead of the desktop's
 * 320×180. Items are `li[data-video-vkey]` in `ul.videoList` blocks; the page's main list is the block with the most
 * items (the others are carousels: Shorts, "most recent video", languages). Pagination uses `link[rel=next]`.
 */
object MobileVideoListParser {
    fun parse(doc: Document, pageName: String, page: Int): Page<VideoSummary> {
        val main = doc.select("ul.videoList").filterNot { it.hasClass("scrollable") || it.hasClass("modelShorties__recent__videos") }
            .maxByOrNull { ul -> ul.children().count { it.tagName() == "li" && it.hasAttr("data-video-vkey") } }
            ?.takeIf { ul -> ul.children().any { it.hasAttr("data-video-vkey") } }
            ?: throw ExtractorException.ParseFailure(pageName, "ul.videoList > li[data-video-vkey]")
        var filtered = 0
        val seen = HashSet<String>()
        val items = main.children().filter { it.tagName() == "li" && it.hasAttr("data-video-vkey") }.mapNotNull { li ->
            if (ContentFilter.check(li) != null) { filtered++; return@mapNotNull null }
            item(li)?.takeIf { seen.add(it.viewKey) }
        }
        return Page(items, page, VideoListParser.nextPage(doc, page), filtered)
    }

    fun item(li: Element): VideoSummary? {
        val vkey = li.attr("data-video-vkey").ifEmpty { return null }
        val img = li.selectFirst("img.videoThumb, img.js-videoThumb, img")
        val link = li.selectFirst("a.imageLink, a[data-webm]")
        val title = Text.clean(li.selectFirst(".title a")?.text()) ?: Text.clean(img?.attr("alt")) ?: return null
        val thumb = listOf(img?.attr("src"), img?.attr("data-path"), link?.attr("data-poster"))
            .firstOrNull { it != null && it.startsWith("http") }
        val a = li.selectFirst(".videoUploaderBlock a.uploaderLink, .videoUploaderBlock a[href]")
        val uploader = a?.let {
            val name = Text.clean(it.text()) ?: return@let null
            val path = it.attr("href").ifEmpty { null }
            val verified = li.selectFirst(VideoItemParser.VERIFIED) != null
            UploaderRef(name, path, VideoItemParser.uploaderType(path), verified)
        }
        return VideoSummary(
            id = li.attr("data-video-id").toLongOrNull(),
            viewKey = vkey,
            title = title,
            thumbnailUrl = thumb,
            previewUrl = link?.attr("data-webm")?.takeIf { it.startsWith("http") },
            // The badge holds more than the time on some cards (language, HD), so its `.time` comes first.
            durationSeconds = Text.parseDuration((li.selectFirst(".duration .time") ?: li.selectFirst(".duration"))?.text()),
            views = Text.parseCount(li.selectFirst(".views, .videoViews")?.text()?.replace(Regex("(?i)\\s*views?"), "")),
            uploader = uploader,
        )
    }
}
