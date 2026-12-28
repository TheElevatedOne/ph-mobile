package red.elevated.phmobile.demo

import kotlinx.coroutines.delay
import red.elevated.phmobile.extractor.ClipsApi
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.ClipDraft
import red.elevated.phmobile.extractor.model.ClipShape
import red.elevated.phmobile.extractor.model.ClipSort
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.GifSource
import red.elevated.phmobile.extractor.model.MadeGif
import red.elevated.phmobile.extractor.model.MyClip
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary

/**
 * Demo data for clips. Making one works as on the site: the same part twice is a duplicate, and a title with "refused"
 * in it is not taken. Deleted and new clips are remembered until the app is closed.
 */
internal class DemoClips(private val data: DemoData) : ClipsApi {
    /** What was cut, by the draft's id. */
    private class Cut(val source: ClipSource, val shape: ClipShape, val left: Float, val start: Double, val end: Double, var cover: String?)

    private val cuts = HashMap<String, Cut>()
    private val published = HashMap<String, MyClip>()
    private val mine = MutableList(5) { i -> MyClip(clip(200 + i, i + 1).copy(uploader = null), "own$i", "demo") }
    private var last = 0

    private fun clip(n: Int, number: Int) = data.video(n).copy(viewKey = "p" + n.toString(16).padStart(8, '0'), title = "Clip $number of a sample video", durationSeconds = 8 + n * 7 % 50)

    override suspend fun clips(sort: ClipSort, production: Production, page: Int): Page<VideoSummary> {
        data.slow()
        val first = (page - 1) * 20 + sort.ordinal * 300 + production.ordinal * 1000
        return Page((0 until 20).map { clip(first + it, first + it + 1) }, page, if (page < 4) page + 1 else null)
    }

    override suspend fun myClips(page: Int): Page<MyClip> {
        data.slow()
        return Page(mine.toList(), page, null)
    }

    override suspend fun deleteClip(clip: MyClip) {
        data.slow()
        mine.removeAll { it.id == clip.id }
        published.values.removeAll { it.id == clip.id }
        cuts.remove(clip.id)
    }

    override suspend fun clipFrames(source: ClipSource, startSeconds: Double, count: Int): List<String> {
        data.slow()
        return List(count) { data.thumb((startSeconds / 7).toInt() + it) }
    }

    override suspend fun cutClip(source: ClipSource, shape: ClipShape, left: Float, startSeconds: Double, endSeconds: Double, draft: ClipDraft?): ClipDraft {
        delay(1_200)
        published[part(source, startSeconds, endSeconds)]?.let { throw ExtractorException.DuplicateClip(it.video.title, "/view_clip.php?viewkey=${it.video.viewKey}") }
        val id = draft?.id ?: "demo${++last}"
        cuts[id] = Cut(source, shape, left, startSeconds, endSeconds, null)
        return ClipDraft(id, "clip$last", draft?.suggestedTitle ?: "${source.title} (the best part)")
    }

    override suspend fun setClipCover(source: ClipSource, draft: ClipDraft, seconds: Double): String {
        data.slow()
        return data.thumb(seconds.toInt()).also { cuts[draft.id]?.cover = it }
    }

    override suspend fun publishClip(source: ClipSource, draft: ClipDraft, title: String) {
        delay(1_500)
        if ("refused" in title.lowercase()) throw ExtractorException.Refused(red.elevated.phmobile.extractor.Refusal.BANNED_WORDS)
        val cut = cuts[draft.id] ?: throw ExtractorException.NotFound("clip")
        val video = clip(500 + last, last).copy(title = title, durationSeconds = (cut.end - cut.start).toInt(), thumbnailUrl = cut.cover ?: data.thumb(cut.start.toInt()), views = 0, uploader = null)
        val clip = MyClip(video, draft.id, "demo")
        mine.add(0, clip)
        published[part(source, cut.start, cut.end)] = clip
    }

    override suspend fun gifSource(viewKey: String): GifSource {
        data.slow()
        return GifSource(viewKey, if ((viewKey.removePrefix("demo").toIntOrNull() ?: 0) % 5 == 4) 12 else 20, "/demo/gif?token=t")
    }

    override suspend fun makeGif(source: GifSource, startSeconds: Int, seconds: Int, title: String, tags: List<String>): MadeGif {
        delay(3_000)
        if ("refused" in title.lowercase()) throw ExtractorException.ActionFailed("Please choose another title.")
        return MadeGif(4000L + ++last, data.thumb(startSeconds), data.thumb(startSeconds), "/demo/gif/delete?token=t")
    }

    override suspend fun deleteGif(gif: MadeGif) = data.slow()

    private fun part(source: ClipSource, start: Double, end: Double) = "${source.videoId} $start $end"
}
