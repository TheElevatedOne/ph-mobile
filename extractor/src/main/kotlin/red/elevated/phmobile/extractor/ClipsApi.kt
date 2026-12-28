package red.elevated.phmobile.extractor

import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import red.elevated.phmobile.extractor.http.FetchResult
import red.elevated.phmobile.extractor.model.ClipDraft
import red.elevated.phmobile.extractor.model.ClipShape
import red.elevated.phmobile.extractor.model.ClipSort
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.GifSource
import red.elevated.phmobile.extractor.model.MadeGif
import red.elevated.phmobile.extractor.model.MyClip
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.parser.ClipListParser
import red.elevated.phmobile.extractor.parser.InlineJson
import red.elevated.phmobile.extractor.parser.bool
import red.elevated.phmobile.extractor.parser.int
import red.elevated.phmobile.extractor.parser.long
import red.elevated.phmobile.extractor.parser.obj
import red.elevated.phmobile.extractor.parser.str
import java.util.Locale
import kotlin.math.roundToInt

/** Clips: short pieces people cut out of videos (`/clips`, `/gay/clips`, `/lesbian/clips`), and the site's maker for them. */
interface ClipsApi {
    suspend fun clips(sort: ClipSort = ClipSort.NEWEST, production: Production = Production.ALL, page: Int = 1): Page<VideoSummary> = unsupported("Clips")

    /** The account's own clips. */
    suspend fun myClips(page: Int = 1): Page<MyClip> = unsupported("Clips")

    suspend fun deleteClip(clip: MyClip): Unit = unsupported("Clips")

    /** [count] small pictures of the three minutes from [startSeconds] on, for the maker's timeline. */
    suspend fun clipFrames(source: ClipSource, startSeconds: Double, count: Int): List<String> = unsupported("Clips")

    /**
     * Has the site cut a clip. [left] is where a portrait strip begins, 0 (left edge) to 1 (right edge). Nothing is
     * public until [publishClip]. Pass the [draft] of an earlier try to change it instead of making another.
     */
    suspend fun cutClip(
        source: ClipSource, shape: ClipShape, left: Float, startSeconds: Double, endSeconds: Double, draft: ClipDraft? = null,
    ): ClipDraft = unsupported("Clips")

    /** Takes the picture at [seconds] of the video as the clip's cover and gives its address. */
    suspend fun setClipCover(source: ClipSource, draft: ClipDraft, seconds: Double): String? = unsupported("Clips")

    suspend fun publishClip(source: ClipSource, draft: ClipDraft, title: String): Unit = unsupported("Clips")

    /** The site's GIF maker, opened for a video. */
    suspend fun gifSource(viewKey: String): GifSource = unsupported("GIF maker")

    /** Has the site make a GIF; it is public at once. [seconds], [title] and [tags] as [GifSource] allows. Takes up to a minute. */
    suspend fun makeGif(source: GifSource, startSeconds: Int, seconds: Int, title: String, tags: List<String>): MadeGif = unsupported("GIF maker")
    suspend fun deleteGif(gif: MadeGif): Unit = unsupported("GIF maker")
}

internal class SiteClips(private val core: SiteCore) : ClipsApi {
    override suspend fun clips(sort: ClipSort, production: Production, page: Int): Page<VideoSummary> {
        val q = Query().add("p", production.param).add("o", sort.param).page(page)
        // There are none of their own for trans (404).
        val root = core.segment.effective(SiteSection.VIDEOS).prefix + "/clips"
        return ClipListParser.parse(core.fetchDoc(root + q, "clips").first, page)
    }

    override suspend fun myClips(page: Int): Page<MyClip> = ClipListParser.mine(core.fetchDoc("/myclips" + Query().page(page), "my clips").first, page)

    override suspend fun deleteClip(clip: MyClip) {
        val id = clip.id ?: throw ExtractorException.ParseFailure("my clips", "v-clip-action-menu")
        val r = core.http.postJson("${core.base}/compilations/delete", buildJsonObject { put("id", id) }.toString(), "${core.base}/myclips",
            mapOf("X-Token" to (clip.token ?: core.token())))
        if (answer(r)["success"].bool() != true) throw ExtractorException.ParseFailure("delete clip", "success")
    }

    override suspend fun clipFrames(source: ClipSource, startSeconds: Double, count: Int): List<String> {
        val q = Query().add("video_id", "${source.videoId}").add("start_time", seconds(startSeconds)).add("num_thumbs", "$count")
        return (call(source, "GET", "/clips/timeline$q", null)["thumb_urls"] as? JsonArray).orEmpty().mapNotNull { it.str() }
    }

    /**
     * The site's editor measures in its own pixels, whatever the video's size: a wide video is 1137 across, the portrait
     * strip 354 of them, and `coordinate_y` is the strip's right edge (read off the editor on 2026-12-27; the addresses of
     * finished clips carry the same proportions).
     */
    override suspend fun cutClip(source: ClipSource, shape: ClipShape, left: Float, startSeconds: Double, endSeconds: Double, draft: ClipDraft?): ClipDraft {
        val portrait = shape == ClipShape.PORTRAIT
        val x = if (portrait && !source.isVertical) (left.coerceIn(0f, 1f) * (EDITOR_WIDTH - STRIP_WIDTH)).roundToInt() else 0
        val cut = buildJsonObject {
            put("video_id", source.videoId)
            put("coordinate_x", x); put("coordinate_y", x + STRIP_WIDTH)
            put("width", STRIP_WIDTH); put("height", if (portrait) PORTRAIT_HEIGHT else LANDSCAPE_HEIGHT)
            put("start_time", tenths(startSeconds)); put("end_time", tenths(endSeconds))
        }
        val clip = call(source, "POST", "/clips/create", cut)["clip_id"].str() ?: throw ExtractorException.ParseFailure("clip", "clip_id")
        val clips = buildJsonObject { put("clips", JsonArray(listOf(idValue(clip)))) }
        val id = if (draft != null) draft.id.also { call(source, "PATCH", "/compilations/$it/update", clips) }
        else call(source, "POST", "/compilations/create", clips)["compilation_id"].str() ?: throw ExtractorException.ParseFailure("clip", "compilation_id")
        val title = draft?.suggestedTitle ?: call(source, "GET", "/compilations/$id?fields=title", null)["data"].obj()?.get("title").str()?.trim()
        return ClipDraft(id, clip, title)
    }

    override suspend fun setClipCover(source: ClipSource, draft: ClipDraft, seconds: Double): String? {
        call(source, "PATCH", "/compilations/${draft.id}/update", buildJsonObject {
            put("thumbnail_clip_id", idValue(draft.clipId)); put("thumbnail_offset", tenths(seconds))
        })
        return call(source, "GET", "/compilations/${draft.id}/thumbnail", null)["url"].str()
    }

    override suspend fun publishClip(source: ClipSource, draft: ClipDraft, title: String) {
        call(source, "PATCH", "/compilations/${draft.id}/update", buildJsonObject { put("title", title.trim()) })
        call(source, "GET", "/compilations/${draft.id}/complete", null)
        // The site needs a moment to put the clip together; its own editor asks every two seconds, for half a minute.
        repeat(15) {
            val status = runCatching { call(source, "GET", "/compilations/${draft.id}?fields=status", null)["data"].obj()?.get("status").int() }.getOrNull()
            if ((status ?: 0) > 0) return
            delay(2_000)
        }
    }

    override suspend fun gifSource(viewKey: String): GifSource {
        val (_, html) = core.fetchDoc("/gifgenerator" + Query().add("viewkey", viewKey), "GIF maker")
        val o = InlineJson.extract(html, GIF_CONFIG).obj() ?: throw ExtractorException.ParseFailure("GIF maker", "GIF_GENERATE")
        return GifSource(viewKey, o["videoDuration"].int() ?: 0, o["uploadUrl"].str() ?: throw ExtractorException.ParseFailure("GIF maker", "uploadUrl"))
    }

    override suspend fun makeGif(source: GifSource, startSeconds: Int, seconds: Int, title: String, tags: List<String>): MadeGif {
        require(seconds in GifSource.SECONDS && tags.size >= GifSource.MIN_TAGS) { "bad GIF" }
        val form = mapOf(
            "id" to source.viewKey, "duration" to "$seconds", "start" to "$startSeconds",
            // The page takes a leading # off the title and joins tags with |, the words of one tag with +.
            "title" to title.trim().trimStart('#').trim(), "tags" to tags.joinToString("|") { it.trim().replace(Regex("[\\s-]+"), "+") },
        )
        val r = core.checked(core.http.postForm(core.absolute(source.uploadUrl), form, "${core.base}/gifgenerator" + Query().add("viewkey", source.viewKey)))
        val o = runCatching { InlineJson.json.parseToJsonElement(r.body) }.getOrNull().obj() ?: throw ExtractorException.ParseFailure("GIF maker", "JSON")
        if (o["status"].str() != "PASS") {
            val why = o["message"].str() ?: throw ExtractorException.ParseFailure("GIF maker", "status")
            throw ExtractorException.ActionFailed(why)
        }
        return MadeGif(o["id"].long() ?: throw ExtractorException.ParseFailure("GIF maker", "id"), o["gif"].str() ?: o["gifMax"].str(), o["jpgMax"].str(), o["deleteLink"].str())
    }

    override suspend fun deleteGif(gif: MadeGif) {
        core.checked(core.http.get(core.absolute(gif.deleteUrl ?: throw ExtractorException.ParseFailure("GIF maker", "deleteLink")), "${core.base}/gifgenerator"))
    }

    private suspend fun call(source: ClipSource, method: String, path: String, body: JsonObject?): JsonObject {
        val token = mapOf("X-Token" to source.token)
        val url = core.base + path
        val r = when (method) {
            "GET" -> core.http.get(url, referer = "${core.base}/", xhr = true, extra = token)
            "POST" -> core.http.postJson(url, body.toString(), "${core.base}/", token)
            else -> core.http.send(method, url, body.toString(), "${core.base}/", token)
        }
        return answer(r)
    }

    /** The JSON of an answer. A refusal carries its reason in the body: a clip that exists, or what is wrong with the title. */
    private fun answer(r: FetchResult): JsonObject {
        val o = runCatching { InlineJson.json.parseToJsonElement(r.body) }.getOrNull().obj()
        if (r.code in 400..499 && o != null) {
            o["duplicate_compilation"].obj()?.let { throw ExtractorException.DuplicateClip(it["title"].str(), it["url"].str()) }
            (o["errors"] as? JsonArray)?.firstOrNull()?.str()?.let { throw ExtractorException.ActionFailed(it) }
        }
        core.checked(r)
        return o ?: throw ExtractorException.ParseFailure("clip", "JSON")
    }

    private fun idValue(id: String) = id.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(id)
    private fun tenths(seconds: Double) = (seconds * 10).roundToInt() / 10.0
    private fun seconds(s: Double) = String.format(Locale.ROOT, "%.1f", s)

    private companion object {
        val GIF_CONFIG = Regex("""var\s+GIF_GENERATE\s*=""")
        const val EDITOR_WIDTH = 1137
        const val STRIP_WIDTH = 354
        const val PORTRAIT_HEIGHT = 711
        const val LANDSCAPE_HEIGHT = 198
    }
}
