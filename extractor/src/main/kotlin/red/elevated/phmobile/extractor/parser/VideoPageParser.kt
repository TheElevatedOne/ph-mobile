package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.filter.ContentFilter
import red.elevated.phmobile.extractor.model.ActionMark
import red.elevated.phmobile.extractor.model.CaptionTrack
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.LinkRef
import red.elevated.phmobile.extractor.model.SpokenLanguage
import red.elevated.phmobile.extractor.model.SeekThumbnails
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VrFormat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.jsoup.nodes.Document

/** `GET /view_video.php?viewkey=…` → [VideoDetail]. */
object VideoPageParser {
    private const val PAGE = "video page"
    private val FLASHVARS = Regex("""var\s+flashvars_(\d+)\s*=""")
    private val RATINGS = Regex("""WIDGET_RATINGS_LIKE_FAV\s*=""")
    private val VIDEO_SHOW = Regex("""VIDEO_SHOW\s*=""")
    private val CLIPS_DATA = Regex("""CLIPS_DATA\s*=""")
    private val VR_PROPS = Regex("""\bvrProps\s*=""")

    fun parse(doc: Document, html: String): VideoDetail {
        val idMatch = FLASHVARS.find(html) ?: throw ExtractorException.ParseFailure(PAGE, "var flashvars_<id>")
        // Clip pages assign the variable twice: first only `{nextVideo}`, then the player's real settings.
        val flash = FLASHVARS.findAll(html).mapNotNull { InlineJson.extractAt(html, it).obj() }
            .let { all -> all.firstOrNull { "mediaDefinitions" in it } ?: all.firstOrNull() }
            ?: throw ExtractorException.ParseFailure(PAGE, "flashvars JSON")
        val ratings = InlineJson.extract(html, RATINGS).obj()
        val show = InlineJson.extract(html, VIDEO_SHOW).obj()

        if (flash["video_unavailable_country"].bool() == true) {
            throw ExtractorException.GeoBlocked("This video is not available in your country")
        }
        if (ContentFilter.isPaidVideoPage(
                isPremium = show?.get("isPremium").bool() ?: ratings?.get("isPremium").bool(),
                locked = show?.get("locked").bool(),
                saleVideo = show?.get("saleVideo").bool(),
                isPurchased = show?.get("isPurchased").bool(),
            )
        ) throw ExtractorException.PaidContent()
        if (flash["video_unavailable"].bool() == true) throw ExtractorException.NotFound(doc.location())

        val id = idMatch.groupValues[1].toLong()
        // On a clip's page the player links the full video; the clip's own key is in the page address.
        val clipKey = listOf(doc.selectFirst("link[rel=canonical]")?.attr("href"), doc.location())
            .firstNotNullOfOrNull { u -> u?.takeIf { "view_clip.php" in it }?.let { Text.queryParam(it, "viewkey") } }
        val viewKey = clipKey
            ?: show?.get("vkey").str()
            ?: ratings?.get("vkey").str()
            ?: Text.queryParam(flash["link_url"].str(), "viewkey")
            ?: throw ExtractorException.ParseFailure(PAGE, "viewkey")

        val streams = parseStreams(flash["mediaDefinitions"] as? JsonArray)
        val ldJson = doc.select("script[type=application/ld+json]")
            .firstNotNullOfOrNull { runCatching { InlineJson.json.parseToJsonElement(it.data()).obj() }.getOrNull()?.takeIf { o -> o["@type"].str() == "VideoObject" } }
        val biggest = streams.maxByOrNull { it.height }

        return VideoDetail(
            id = id,
            viewKey = viewKey,
            title = Text.clean(doc.selectFirst("h1#videoTitle")?.text())
                ?: Text.clean(doc.selectFirst("h1.title")?.text()).takeIf { clipKey != null } ?: flash["video_title"].str()
                ?: throw ExtractorException.ParseFailure(PAGE, "h1#videoTitle"),
            durationSeconds = flash["video_duration"].int(),
            views = Text.parseCount(doc.selectFirst(".ratingInfo .views .count")?.text()),
            likes = ratings?.get("currentUp").int(),
            dislikes = ratings?.get("currentDown").int(),
            addedText = Text.clean(doc.selectFirst(".ratingInfo .videoInfo")?.text())?.takeUnless(Text::isBogusAge),
            uploadDate = ldJson?.get("uploadDate").str(),
            thumbnailUrl = flash["image_url"].str(),
            uploader = parseUploader(doc),
            categories = links(doc, ".categoriesWrapper a.item"),
            tags = links(doc, ".tagsWrapper a.isTag, .tagsWrapper a.item"),
            pornstars = links(doc, ".pornstarsWrapper a.pstar-list-btn"),
            streams = streams,
            streamsExpireAt = streams.firstNotNullOfOrNull { Text.queryParam(it.url, "e")?.toLongOrNull()?.takeIf { e -> e > 0 } },
            isVertical = flash["isVertical"].bool() ?: biggest?.let { (it.width ?: 0) < it.height } ?: false,
            width = biggest?.width,
            height = biggest?.height,
            seekThumbnails = parseSeekThumbs(flash["thumbs"].obj(), flash["video_duration"].int()),
            isFavourite = ratings?.get("isFavourite").bool() ?: false,
            commentCount = doc.selectFirst("#cmtWrapper .cmtHeader h2 span")?.text()?.filter { it.isDigit() }?.toIntOrNull(),
            comments = parseComments(doc),
            commentAddUrl = if (clipKey != null) null else doc.selectFirst("form#mainCommentForm[action*=/comment/add]")?.attr("action")?.ifEmpty { null },
            fullVideo = if (clipKey == null) null else Text.queryParam(flash["link_url"].str(), "viewkey")
                ?.let { LinkRef(flash["video_title"].str() ?: "Full video", "/view_video.php?viewkey=$it") },
            related = doc.selectFirst("#relatedVideosListing")?.let { VideoListParser.parseItems(it).first }.orEmpty(),
            recommended = doc.selectFirst("#recommendedVideosListing")?.let { VideoListParser.parseItems(it).first }.orEmpty(),
            inPlaylists = PlaylistDirectoryParser.underVideo(doc),
            languages = doc.select(".langSpokenWrapper a[href*=/language/]").mapNotNull { a ->
                a.attr("href").substringAfter("/language/").substringBefore('?').let { slug -> SpokenLanguage.entries.firstOrNull { it.slug == slug } }
            },
            // A clip's page carries a token too, but for the site's clip calls, not the video ones.
            actionToken = if (clipKey != null) null else ratings?.get("token").str(),
            uploaderAvatar = doc.selectFirst(".video-detailed-info .userAvatar img")?.attr("src")?.takeIf { it.startsWith("http") },
            subscription = SubscriptionParser.parse(doc.selectFirst(".video-detailed-info button[data-subscribe-url]")),
            progressiveSource = (flash["mediaDefinitions"] as? JsonArray)?.firstNotNullOfOrNull { el ->
                (el as? JsonObject)?.takeIf { it["format"].str() == "mp4" }?.get("videoUrl").str()
            },
            hotspots = (flash["hotspots"] as? JsonArray).orEmpty().mapNotNull { it.int() },
            clipSource = if (clipKey == null) clipSource(html) else null,
            marks = marks(flash["actionTags"].str(), flash["video_duration"].int()),
            vr = InlineJson.extract(html, VR_PROPS).obj()?.let(::vrFormat),
            // `closedCaptionsFile` is only there where the video has captions; the site's player reads `captionType` 1 as "auto-generated".
            captions = flash["closedCaptionsFile"].str()?.takeIf { it.startsWith("/") }?.let { CaptionTrack(it, flash["captionType"].int() == 1) },
        )
    }

    /** `actionTags`: "Missionary:170,Doggystyle:344,…", name and second. */
    internal fun marks(text: String?, duration: Int?): List<ActionMark> = text.orEmpty().split(',').mapNotNull { part ->
        val name = Text.clean(part.substringBeforeLast(':', "")) ?: return@mapNotNull null
        val at = part.substringAfterLast(':').trim().toIntOrNull()?.takeIf { it >= 0 && (duration == null || it < duration) } ?: return@mapNotNull null
        ActionMark(name, at)
    }.distinct().sortedBy { it.atSeconds }

    /** `vrProps`, read the way the site's own player does: projection 2 goes all around, everything else half; stereoType 2 and 4 are one above the other. */
    private fun vrFormat(o: JsonObject): VrFormat? {
        if (o["enabled"].bool() != true) return null
        val eyes = when {
            o["stereoSrc"].bool() != true -> VrFormat.Eyes.ONE
            o["stereoType"].int() in setOf(2, 4) -> VrFormat.Eyes.TOP_BOTTOM
            else -> VrFormat.Eyes.LEFT_RIGHT
        }
        return VrFormat(if (o["projection"].int() == 2) 360 else 180, eyes)
    }

    /** `CLIPS_DATA`: only there where the uploader lets others cut clips from the video. */
    private fun clipSource(html: String): ClipSource? {
        val o = InlineJson.extract(html, CLIPS_DATA).obj() ?: return null
        if (o["showClipEditor"].bool() == false) return null
        return ClipSource(
            videoId = o["videoId"].long() ?: return null,
            title = o["videoTitle"].str().orEmpty(),
            durationSeconds = o["videoDuration"].int() ?: return null,
            isVertical = o["isVertical"].bool() ?: false,
            introSeconds = o["phIntroLength"].double()?.takeIf { o["bypassPhIntro"].bool() == true } ?: 0.0,
            token = o["token"].str() ?: return null,
        )
    }

    fun parseStreams(defs: JsonArray?): List<StreamVariant> = defs.orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val url = o["videoUrl"].str()?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
        val format = when (o["format"].str()) {
            "hls" -> StreamFormat.HLS
            "mp4" -> StreamFormat.MP4
            else -> return@mapNotNull null
        }
        // The mp4 entry is an indirection (`/video/get_media`) whose response was not captured: skip it.
        if (format == StreamFormat.MP4 && (o["remote"].bool() == true || url.contains("/video/get_media"))) return@mapNotNull null
        // Clips say height 1, width 0.56 (only the shape); their `quality` is the real height.
        val height = o["height"].int()?.takeIf { it > 1 } ?: o["quality"].int() ?: return@mapNotNull null
        StreamVariant(format, height, o["width"].int(), url, o["defaultQuality"].bool() ?: false)
    }.sortedByDescending { it.height }

    private fun parseSeekThumbs(t: JsonObject?, duration: Int?): SeekThumbnails? {
        t ?: return null
        val interval = t["samplingFrequency"].int()?.takeIf { it > 0 } ?: return null
        val (cols, rows) = t["format"].str()?.split('x')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }
            ?.let { it[0] to it[1] } ?: (5 to 5)
        val sprites = (t["spritePatterns"] as? JsonArray)?.mapNotNull { it.str() }?.takeIf { it.isNotEmpty() }
            ?: expandPattern(t["urlPattern"].str(), duration, interval, cols * rows)
            ?: return null
        return SeekThumbnails(
            sprites = sprites,
            intervalSeconds = interval,
            frameWidth = t["thumbWidth"].int() ?: 160,
            frameHeight = t["thumbHeight"].int() ?: 90,
            columns = cols,
            rows = rows,
        )
    }

    /** `…S{8}.jpg` means sprites S0..S8. */
    private fun expandPattern(pattern: String?, duration: Int?, interval: Int, perSprite: Int): List<String>? {
        pattern ?: return null
        val m = Regex("""\{(\d+)\}""").find(pattern) ?: return listOf(pattern)
        val last = m.groupValues[1].toInt()
        val count = duration?.let { (it / interval) / perSprite } ?: last
        return (0..minOf(last, count)).map { pattern.replaceRange(m.range, it.toString()) }
    }

    private fun parseUploader(doc: Document): UploaderRef? {
        val wrap = doc.selectFirst(".video-detailed-info .userInfo .usernameWrap") ?: return null
        val a = wrap.selectFirst("a") ?: return null
        val name = Text.clean(a.text()) ?: return null
        val path = a.attr("href").ifEmpty { null }
        return UploaderRef(name, path, VideoItemParser.uploaderType(path), wrap.selectFirst(".verified-icon, .verifiedIcon") != null)
    }

    private fun links(doc: Document, selector: String): List<LinkRef> = doc.select(selector).mapNotNull { a ->
        val name = Text.clean(a.text()) ?: return@mapNotNull null
        val href = a.attr("href").ifEmpty { return@mapNotNull null }
        if (ContentFilter.isExternalUrl(href)) null else LinkRef(name, href)
    }.distinctBy { it.path }

    fun parseComments(doc: Document): List<Comment> =
        doc.select("#cmtContent .commentBlock").mapNotNull { block ->
            val message = Text.clean(block.selectFirst(".commentMessage > span")?.text()) ?: return@mapNotNull null
            val user = block.selectFirst(".usernameWrap a.usernameLink") ?: block.selectFirst("a.userLink")
            val up = block.selectFirst("button.thumbsUp[data-ratingurl]")
            Comment(
                author = Text.clean(user?.text())?.takeIf { it.isNotEmpty() } ?: Text.clean(user?.selectFirst("img")?.attr("alt")) ?: "?",
                authorPath = user?.attr("href")?.ifEmpty { null },
                dateText = Text.clean(block.selectFirst(".date")?.text()),
                message = message,
                votes = block.selectFirst(".voteTotal")?.text()?.trim()?.toIntOrNull() ?: 0,
                id = up?.attr("data-id")?.ifEmpty { null },
                rateUrl = up?.attr("data-ratingurl")?.ifEmpty { null },
                // `<button class="… reply" onclick="reply('/api/v1/comment/add?…&parent=<id>&token=…', …)">`
                replyUrl = block.selectFirst(".replyBlock button.reply[onclick], button.reply[onclick]")?.attr("onclick")
                    ?.let { Regex("""reply\('([^']+/comment/add[^']*)'""").find(it)?.groupValues?.get(1) },
                itemId = up?.attr("data-itemId")?.ifEmpty { null },
                type = up?.attr("data-type")?.takeUnless { it.isEmpty() || it == "Video" },
            )
        }
}
