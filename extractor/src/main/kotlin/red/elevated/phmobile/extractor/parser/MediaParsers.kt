package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.Album
import red.elevated.phmobile.extractor.model.AlbumSummary
import red.elevated.phmobile.extractor.model.GifDetail
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.LinkRef
import red.elevated.phmobile.extractor.model.MyClip
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.PhotoDetail
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.RateResult
import red.elevated.phmobile.extractor.model.Short
import red.elevated.phmobile.extractor.model.ShortTag
import red.elevated.phmobile.extractor.model.ShortsPage
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Pagination of the GIF / album lists: no `page_next` there, only numbered links after `page_current`. */
internal object NumberedPagination {
    fun nextPage(doc: Document, current: Int): Int? =
        VideoListParser.nextPage(doc, current)
            ?: doc.select(".pagination3 li.page_number a[href]")
                .mapNotNull { Text.queryParam(it.attr("href"), "page")?.toIntOrNull() }
                .filter { it > current }.minOrNull()
}

private val idRx = Regex("""/(?:gif|album|photo)/(\d+)""")
private fun idFrom(href: String?): Long? = href?.let { idRx.find(it)?.groupValues?.get(1)?.toLongOrNull() }
private fun percent(text: String?): Int? = text?.let { Regex("""(\d{1,3})\s*%""").find(it)?.groupValues?.get(1)?.toIntOrNull() }
private fun http(s: String?): String? = s?.takeIf { it.startsWith("http") }

object GifListParser {
    /** `/gifs?o=…` (`#gifRecentSection`) and `/gifs/search` (`#gifsSearchResults`): `ul.gifs > li#gif<id>`. */
    fun parse(doc: Document, pageName: String, page: Int): Page<GifSummary> {
        // Profile GIF pages (desktop): `ul#moreData.gifs` (all) or `ul#fromVideosGifsSection` (from their videos).
        val list = doc.selectFirst("ul#moreData.gifs, ul#fromVideosGifsSection, ul.gifs")
            // A profile without GIFs has the site's "nothing here" box instead of a list, and the page after its last one has neither.
            ?: if (page > 1 || doc.selectFirst(".emptyIcon.gifs, .emptyBoxWrapper, .emptyBlockSpace") != null) return Page(emptyList(), page, null)
            else throw ExtractorException.ParseFailure(pageName, "ul.gifs")
        val seen = HashSet<Long>()
        val items = list.select("li[id^=gif] > a[href^=/gif/]").mapNotNull { a -> item(a) }.filter { seen.add(it.id) }
        // Long lists of a profile have a button for more instead of numbers. It stays on every page, so the first empty one is the end.
        val more = (page + 1).takeIf { items.isNotEmpty() && doc.selectFirst("button#moreDataBtn") != null }
        return Page(items, page, NumberedPagination.nextPage(doc, page) ?: more)
    }

    /** One tile: the link holds the still image and the `.gifPreviewWrapper` with the clip URLs. */
    fun item(a: Element): GifSummary? {
        val id = idFrom(a.attr("href")) ?: return null
        val img = a.selectFirst("img")
        val clip = a.selectFirst("[data-mp4]")
        val title = Text.clean(a.attr("title")) ?: Text.clean(a.selectFirst(".gifTitle")?.text())
            ?: Text.clean(img?.attr("alt"))?.removeSuffix(" gif") ?: ""
        return GifSummary(
            id = id,
            title = title,
            posterUrl = http(img?.attr("data-static-url")) ?: http(clip?.attr("data-jpg")) ?: http(img?.attr("src")),
            mp4Url = http(clip?.attr("data-mp4")) ?: http(clip?.attr("data-fallback")),
            webmUrl = http(clip?.attr("data-webm")),
        )
    }
}

/**
 * Clips people cut from videos: `/clips` and `/myclips` (`li.verticalVideoBox`), and `/pornstar/<x>/clips`
 * (`li.profileBoxClip`), each linking `/view_clip.php?viewkey=p…`. The person named is the one who cut it.
 */
object ClipListParser {
    private const val ITEM = "li.verticalVideoBox, li.profileBoxClip, li.myCompilationsBoxClip"

    fun parse(doc: Document, page: Int): Page<VideoSummary> {
        // A pornstar's page has a second section with a few clips by other members, and a link to all of them.
        val others = doc.select(".videoSection:has(a[href$=/clips/by-community])").flatMapTo(HashSet()) { it.select(ITEM) }
        // `/clips` lists the portrait ones as above, and the others, which are most of them, as a plain `li` in a second list.
        return Page(doc.select("$ITEM, ul.clipsListing > li").filterNot { it in others }.mapNotNull(::item).distinctBy { it.viewKey }, page, NumberedPagination.nextPage(doc, page))
    }

    /** The own clips: each has a `<v-clip-action-menu id token>` for deleting it. */
    fun mine(doc: Document, page: Int): Page<MyClip> {
        val items = doc.select(ITEM).ifEmpty { doc.select(".myClipsPage li") }.mapNotNull { li ->
            val menu = li.selectFirst("v-clip-action-menu")
            MyClip(item(li) ?: return@mapNotNull null, menu?.attr("id")?.ifEmpty { null }, menu?.attr("token")?.ifEmpty { null })
        }.distinctBy { it.video.viewKey }
        return Page(items, page, NumberedPagination.nextPage(doc, page))
    }

    private fun item(li: Element): VideoSummary? {
        val key = Text.queryParam(li.selectFirst("a[href*=view_clip.php]")?.attr("href"), "viewkey") ?: return null
        val img = li.selectFirst("img")
        return VideoSummary(
            id = null,
            viewKey = key,
            title = Text.clean(li.selectFirst(".title a")?.text()) ?: Text.clean(img?.attr("alt")) ?: return null,
            thumbnailUrl = http(img?.attr("src")) ?: http(img?.attr("data-src")),
            // A plain file for the portrait ones, HLS for the others, which previews don't play.
            previewUrl = http(img?.attr("data-mediabook"))?.takeUnless { ".m3u8" in it },
            durationSeconds = Text.parseDuration((li.selectFirst(".vertical-video-info .time") ?: li.selectFirst("var.duration, .time"))?.text()),
            views = Text.parseCount(li.selectFirst(".videoViews var, .videoViews, .clipperInfo .views var")?.text()),
            uploader = li.selectFirst(".userNameInfo a, .clippedBy a, .usernameWrap a, .clipperInfo .usernameWrapper a")?.let { u ->
                val path = u.attr("href").substringAfter("pornhub.com").ifEmpty { null }
                Text.clean(u.text())?.let { UploaderRef(it, path, VideoItemParser.uploaderType(path)) }
            },
        )
    }
}

object GifPageParser {
    fun parse(doc: Document, html: String): GifDetail {
        val main = doc.selectFirst(".js-mainGif[data-mp4], .gifWebMWrapper[data-mp4]")
            ?: throw ExtractorException.ParseFailure("gif page", ".js-mainGif")
        val cfg = InlineJson.extract(html, Regex("""var\s+GIF_VIEW\s*""")).obj()
        val id = doc.selectFirst("#currentId")?.attr("value")?.toLongOrNull()
            ?: idFrom(doc.selectFirst("meta[property=og:url]")?.attr("content"))
            ?: throw ExtractorException.ParseFailure("gif page", "#currentId")
        val info = doc.selectFirst("section.userContentInfo")
        val from = info?.selectFirst(".fromVideo a[href*=view_video.php]")
        val up = info?.selectFirst("#thumbs-up, .js-thumbsUp")
        val down = info?.selectFirst("#thumbs-down, .js-thumbsDown")
        val tags = info?.select("a.tagItem[href]").orEmpty().mapNotNull { a ->
            val term = Text.queryParam(a.attr("href"), "search")?.let { java.net.URLDecoder.decode(it, Charsets.UTF_8) } ?: return@mapNotNull null
            LinkRef(Text.clean(a.text())?.removeSuffix(" gifs") ?: term, term)
        }
        val creator = info?.selectFirst(".tagDetails a[href^=/users/], .tagDetails a[href^=/model/], .tagDetails a[href^=/channels/], .tagDetails a[href^=/pornstar/]")
            ?.let { VideoItemParser.parseUploader(it) }
        // `#relatedBlock` until 2026-12; now the strip of previous and next GIFs under the clip.
        val related = doc.select("#relatedBlock a.gifItem[href^=/gif/], #thumbSliderWrapper a.gifItem[href^=/gif/]")
            .mapNotNull { GifListParser.item(it) }.distinctBy { it.id }.filter { it.id != id }
        return GifDetail(
            id = id,
            title = Text.clean(main.attr("data-gif-title")) ?: Text.clean(doc.selectFirst("meta[property=og:title]")?.attr("content")) ?: "",
            posterUrl = http(main.attr("data-jpg")) ?: http(doc.selectFirst("meta[property=og:image]")?.attr("content")),
            mp4Url = http(main.attr("data-mp4")) ?: http(main.attr("data-fallback")),
            webmUrl = http(main.attr("data-webm")),
            gifUrl = http(main.attr("data-gif")),
            views = Text.parseCount(info?.selectFirst(".views span")?.text()),
            ratingPercent = percent(info?.selectFirst("#js-votePercent")?.text()),
            likes = up?.attr("data-current")?.toIntOrNull(),
            dislikes = down?.attr("data-current")?.toIntOrNull(),
            addedText = Text.clean(info?.selectFirst(".added")?.text())?.takeUnless(Text::isBogusAge),
            sourceVideo = from?.let { a -> LinkRef(Text.clean(a.text()) ?: "", a.attr("href")) },
            sourceTimestamp = Text.clean(info?.selectFirst(".fromVideo .tstamp")?.text()),
            tags = tags,
            creator = creator,
            isFavourite = cfg?.get("isFav").bool() ?: false,
            voteUrl = up?.attr("data-vote-url")?.ifEmpty { null },
            favouriteUrl = cfg?.get("favUrl").str(),
            related = related,
        )
    }
}

object AlbumListParser {
    /** The row of tags above the list (`.albumTags`, phone layout). */
    fun tags(doc: Document): List<String> =
        doc.select(".albumTags a[href*=search=]").mapNotNull { Text.clean(it.text()) }.distinctBy { it.lowercase() }

    /**
     * `/albums/…`: `li#albumphoto<id>` tiles. Mobile layout (`#albumListResults`): `img` + `a.albumInfoTitle`,
     * `.photos`, `.rating`. Desktop layout: `.photoAlbumListBlock[data-bkg]` + `.title-album`,
     * `.album-photo-counter`, `.album-photo-percentage`. Both have been served to the same user agent.
     */
    fun parse(doc: Document, pageName: String, page: Int): Page<AlbumSummary> {
        val tiles = doc.select("li[id^=albumphoto]")
        if (tiles.isEmpty() && doc.selectFirst("#albumListResults, .photoAlbumListContainer, ul.albumList") == null) {
            throw ExtractorException.ParseFailure(pageName, "li[id^=albumphoto]")
        }
        val seen = HashSet<Long>()
        val items = tiles.mapNotNull { li ->
            val link = li.selectFirst("a[href^=/album/]") ?: return@mapNotNull null
            val id = idFrom(link.attr("href")) ?: return@mapNotNull null
            val img = li.selectFirst("img")
            val block = li.selectFirst("[data-bkg]")
            AlbumSummary(
                id = id,
                title = Text.clean(li.selectFirst("a.albumInfoTitle, .title-album")?.text())
                    ?: Text.clean(block?.attr("title")) ?: Text.clean(img?.attr("alt")) ?: "",
                coverUrl = http(img?.attr("src")) ?: http(img?.attr("data-src")) ?: http(block?.attr("data-bkg")),
                photoCount = Regex("""\d+""").find(li.selectFirst(".photos, .album-photo-counter")?.text().orEmpty())?.value?.toIntOrNull(),
                ratingPercent = percent(li.selectFirst(".rating, .album-photo-percentage")?.text()),
            )
        }.filter { seen.add(it.id) }
        return Page(items, page, NumberedPagination.nextPage(doc, page))
    }
}

object PhotoGridParser {
    /** Photo tiles of an album page or a favourites list: `ul.albumList a.albumPictures[href^=/photo/]`. */
    fun parse(doc: Document, page: Int): Page<PhotoSummary> {
        val seen = HashSet<Long>()
        val items = doc.select("ul.albumList li").mapNotNull { li ->
            val a = li.selectFirst("a.albumPictures[href^=/photo/]") ?: return@mapNotNull null
            val id = idFrom(a.attr("href")) ?: return@mapNotNull null
            PhotoSummary(
                id = id,
                imageUrl = http(a.attr("data-bkg")) ?: http(a.selectFirst("img")?.attr("src")),
                ratingPercent = percent(li.selectFirst(".rating")?.text()),
                views = Text.parseCount(li.selectFirst(".views")?.text()),
            )
        }.filter { seen.add(it.id) }
        return Page(items, page, NumberedPagination.nextPage(doc, page))
    }
}

object AlbumPageParser {
    fun parse(doc: Document, albumId: Long, page: Int): Album {
        val top = doc.selectFirst("#albumWrapper") ?: throw ExtractorException.ParseFailure("album page", "#albumWrapper")
        val title = Text.clean(top.selectFirst("#pageTitle")?.ownText()?.removePrefix(":"))
            ?: Text.clean(top.selectFirst("#pageTitle")?.text()?.substringAfter(':'))
        return Album(
            id = albumId,
            title = title ?: "",
            owner = top.selectFirst("a.usernameLink")?.let { VideoItemParser.parseUploader(it) },
            ratingPercent = percent(top.selectFirst(".usersTop .rating, .underThumb .rating")?.text()),
            views = Text.parseCount(top.selectFirst(".usersTop .views, .underThumb .views")?.text()),
            tags = top.select(".tagsContent .tags a[href*=search=]").mapNotNull { a ->
                val term = Text.queryParam(a.attr("href"), "search")?.let { java.net.URLDecoder.decode(it, Charsets.UTF_8) } ?: return@mapNotNull null
                LinkRef(Text.clean(a.text()) ?: term, term)
            },
            photos = PhotoGridParser.parse(doc, page),
        )
    }
}

object PhotoPageParser {
    fun parse(doc: Document, html: String): PhotoDetail {
        val cfg = InlineJson.extract(html, Regex("""var\s+ALBUM_SHOW_IMAGE\s*""")).obj()
            ?: throw ExtractorException.ParseFailure("photo page", "ALBUM_SHOW_IMAGE")
        val img = doc.selectFirst(".centerImage img")
        val id = cfg["photoId"].long() ?: throw ExtractorException.ParseFailure("photo page", "ALBUM_SHOW_IMAGE.photoId")
        val albumLink = doc.selectFirst("#pageTitle a[href^=/album/]")
        val details = doc.selectFirst(".ratingDetails")
        return PhotoDetail(
            id = id,
            imageUrl = http(img?.attr("data-image")) ?: http(img?.attr("src")) ?: http(doc.selectFirst("meta[property=og:image]")?.attr("content")),
            albumId = idFrom(albumLink?.attr("href")),
            albumTitle = Text.clean(albumLink?.text()),
            previousId = idFrom(doc.selectFirst(".navArrow.arrowLeft")?.attr("href")),
            nextId = idFrom(doc.selectFirst(".navArrow.arrowRight")?.attr("href")),
            views = Text.parseCount(details?.selectFirst(".views span")?.text()),
            ratingPercent = percent(details?.selectFirst(".rating")?.text()),
            addedText = Text.clean(details?.selectFirst(".date")?.text())?.takeUnless(Text::isBogusAge),
            owner = doc.selectFirst(".fromDetails a.usernameLink")?.let { VideoItemParser.parseUploader(it) },
            likes = cfg["currentUp"].int(),
            dislikes = cfg["currentDown"].int(),
            isFavourite = cfg["isFavorite"].bool() ?: false,
            rateUrl = cfg["rateUp"].str(),
            favouriteUrl = cfg["favoriteUrl"].str(),
            removeFavouriteUrl = cfg["favoriteUrlRemove"].str(),
        )
    }
}

/** `{"success":1,"message":…,"id":…,"value":"<vote>|<likes>|<dislikes>"}` from the GIF and photo rate APIs. */
object MediaRateParser {
    fun parse(body: String): RateResult {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw ExtractorException.ParseFailure("rate", "JSON")
        if (o["success"].int() != 1) throw ExtractorException.ActionFailed(o["message"].str() ?: "Rating failed")
        val parts = o["value"].str()?.split('|').orEmpty()
        return RateResult(parts.getOrNull(1)?.toIntOrNull(), parts.getOrNull(2)?.toIntOrNull(), o["message"].str())
    }

    /** Photo favourite add / remove and GIF favourite: `success` 1, or the GIF API's `toggle`. */
    fun favourite(body: String): Boolean? {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        o["toggle"].int()?.let { return it == 1 }
        if (o["success"].int() == 0) throw ExtractorException.ActionFailed(o["message"].str() ?: "Favourite failed")
        return null
    }
}

object ShortsParser {
    /** Page variables of `/shorties`: `ddSeed`, `ddOffset` (the page's own token comes from `[data-token]`). */
    fun seed(html: String): Long? = Regex("""ddSeed\s*=\s*(\d+)""").find(html)?.groupValues?.get(1)?.toLongOrNull()
    fun offset(html: String): Int? = Regex("""ddOffset\s*=\s*(\d+)""").find(html)?.groupValues?.get(1)?.toIntOrNull()

    /** The first batch, inside the page: `JSON_SHORTIES = insertAfterNthPosition([…], prerollObject, AD_POSITION)`. */
    fun embedded(html: String): List<Short> {
        val arr = InlineJson.extract(html, Regex("""JSON_SHORTIES\s*=\s*(?:insertAfterNthPosition\s*\(\s*)?(?=\[)""")) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { (it as? JsonObject)?.let(::item) }
    }

    /**
     * Feed JSON. `/shorties/tag/<slug>` answers `{seed, offset, shortiesWatchPageData: […]}`; the main feed
     * `/shorties/get` answers `{videos: […]}` (the site's script reads `e.videos` and hands both lists to the
     * same renderer, so the items have the same shape).
     */
    fun parse(body: String, fallbackOffset: Int?, fallbackSeed: Long?): ShortsPage {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw ExtractorException.ParseFailure("shorts", "JSON")
        val list = (o["shortiesWatchPageData"] ?: o["videos"]) as? JsonArray ?: JsonArray(emptyList())
        val items = list.mapNotNull { (it as? JsonObject)?.let(::item) }
        return ShortsPage(items, o["offset"].int() ?: fallbackOffset, o["seed"].long() ?: fallbackSeed, o["totalCount"].int())
    }

    fun item(o: JsonObject): Short? {
        if ((o["type"].str() ?: "video") != "video") return null // ads and promos
        val vkey = o["vkey"].str() ?: return null
        val streams = (o["mediaDefinitions"] as? JsonArray).orEmpty().mapNotNull { e ->
            val d = e.obj() ?: return@mapNotNull null
            val url = d["videoUrl"].str()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            if (d["format"].str() != "hls") return@mapNotNull null
            StreamVariant(StreamFormat.HLS, d["height"].int() ?: 0, d["width"].int(), url, d["defaultQuality"].bool() ?: false)
        }
        return Short(
            videoId = o["videoId"].long() ?: return null,
            viewKey = vkey,
            title = Text.clean(o["videoTitle"].str()) ?: "",
            posterUrl = http(o["imageUrl"].str()) ?: http(o["largePreviewUrl"].str()),
            streams = streams,
            likes = o["likeNumber"].int(),
            dislikes = o["dislikeNumber"].int(),
            commentCount = o["commentCount"].int(),
            isFavourite = o["isFavorite"].bool() ?: false,
            userVote = o["userVoteDetail"].int() ?: -1,
            uploaderName = Text.clean(o["name"].str()),
            uploaderPath = o["profileUrl"].str()?.substringAfter("pornhub.com", "")?.ifEmpty { null },
            uploaderAvatar = http(o["avatar"].str()),
            uploaderId = o["entityId"].str()?.toLongOrNull() ?: o["entityId"].int()?.toLong(),
            isSubscribed = o["isSubscribed"].bool() ?: false,
            uploaderType = o["entityType"].str(),
            uploaderVerified = o["badges"].obj()?.get("verified").bool() == true,
            tags = (o["pillsData"] as? JsonArray).orEmpty().mapNotNull { p ->
                val po = p.obj() ?: return@mapNotNull null
                ShortTag(po["name"].str() ?: return@mapNotNull null, po["slug"].str() ?: return@mapNotNull null, po["type"].str() ?: "tag")
            },
            startMs = startMs(o),
            introMs = if (o["intro"].bool() == true) INTRO_MS else 0,
            durationSeconds = o["trackingTimeWatched"].obj()?.get("video_duration").int(),
        )
    }

    /** `POST /shorties/getVideo` → one Short with the feed's item shape (a `/shorties/<vkey>` link). */
    fun single(body: String): Short? =
        runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull()?.let { o -> item(o) ?: o["video"].obj()?.let(::item) }

    /** `POST /shorties/userProfile` → `{subscribersNumber, videoCount, entityType, videoList: [{title, imageUrl, link, duration, vkey}]}`. */
    fun uploaderList(body: String): List<VideoSummary> {
        val o = runCatching { InlineJson.json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw ExtractorException.ParseFailure("uploader's Shorts", "JSON")
        return (o["videoList"] as? JsonArray).orEmpty().mapNotNull { el ->
            val v = el.obj() ?: return@mapNotNull null
            VideoSummary(
                id = null,
                viewKey = v["vkey"].str() ?: return@mapNotNull null,
                title = Text.clean(v["title"].str()) ?: "",
                thumbnailUrl = http(v["imageUrl"].str()),
                previewUrl = null,
                durationSeconds = Text.parseDuration(v["duration"].str()),
                views = null,
                uploader = null,
            )
        }.distinctBy { it.viewKey }
    }

    /** The site player's `introTime`: the branded clip in front of each Short's stream. */
    const val INTRO_MS = 3_050L

    /**
     * Where a Short starts, in ms. The site's player (shorties-mobile-base bundle) starts at `pre_seek_time`
     * minus the intro and never inside the intro (`timeRanges` start = `introTime`). Most feed items carry
     * `pre_seek_time` 0 though, and the feed is full of whole scenes (10+ minutes), so when the site gives no point:
     * `hottest_point_timestamp`, then the frame the site picked for the Short's poster (`imageUrl` …`/vts:<s>`),
     * which is the action, not the opening.
     */
    fun startMs(o: JsonObject): Long {
        val intro = if (o["intro"].bool() == true) INTRO_MS else 0L
        val duration = o["trackingTimeWatched"].obj()?.get("video_duration").int()?.times(1000L)
        fun ok(ms: Long) = ms > intro && (duration == null || ms < duration - 3_000)
        val preSeek = o["pre_seek_time"].double()?.let { (it * 1000).toLong() - intro }
        if (preSeek != null && ok(preSeek)) return preSeek
        val hottest = o["hottest_point_timestamp"].double()?.let { (it * 1000).toLong() }
        if (hottest != null && ok(hottest)) return hottest
        val poster = Regex("""/vts:(\d+(?:\.\d+)?)""").find(o["imageUrl"].str().orEmpty())?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toLong() }
        // Only for longer videos: a real short clip should play from its start.
        if (poster != null && duration != null && duration > 45_000 && ok(poster)) return poster
        return intro
    }

    /** `/shorties/rate` answers with the new counts; the shape wasn't captured with a body, so only success is read. */
    fun token(body: String): String? =
        runCatching { InlineJson.json.parseToJsonElement(body).jsonObject["token"].str() }.getOrNull()
}

/** `viewkey` of a `/view_video.php?viewkey=…` link (GIF source videos). */
fun viewKeyOf(path: String?): String? = Text.queryParam(path, "viewkey")?.takeIf { it.matches(Regex("[A-Za-z0-9]+")) }
