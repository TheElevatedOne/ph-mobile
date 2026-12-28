package red.elevated.phmobile.preview

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import red.elevated.phmobile.extractor.DesktopLists
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.VideoSummary

/**
 * The newest address of every preview the lists brought. The site signs these addresses for less than an hour, while a list can
 * stay open all day, and its phone pages often bring addresses that have ended already. [renew] then asks for the desktop
 * page of that list ([DesktopLists]), and if the video isn't there any more, for the videos of its uploader ([byUploader]).
 */
class PreviewAddresses(
    private val now: () -> Long = System::currentTimeMillis,
    private val byUploader: suspend (UploaderRef) -> List<VideoSummary> = { emptyList() },
) {
    /** One page of a list. */
    private class Source(val again: suspend () -> List<VideoSummary>) {
        val turn = Mutex()
        var askedAt: Long? = null
    }

    private class Known(val url: String, val source: Source)

    private val uploaders = HashMap<String, Source>()

    private val known = object : LinkedHashMap<String, Known>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Known>) = size > MOST
    }

    /** A page of a list has come. [again] asks the site for the same page. */
    fun learn(videos: List<VideoSummary>, again: suspend () -> List<VideoSummary>) = learn(videos, Source(again))

    private fun learn(videos: List<VideoSummary>, source: Source) = synchronized(known) {
        for (v in videos) v.previewUrl?.let { url ->
            val before = known[v.viewKey]?.url?.takeIf { (endOf(it) ?: Long.MAX_VALUE) > (endOf(url) ?: Long.MAX_VALUE) }
            known[v.viewKey] = Known(before ?: url, source)
        }
    }

    /** Another account: its lists are others. */
    fun clear() = synchronized(known) { known.clear(); uploaders.clear() }

    /** Null when the video has no preview. */
    fun of(video: VideoSummary): String? = newest(video.viewKey)?.url ?: video.previewUrl

    private fun newest(key: String) = synchronized(known) { known[key] }

    fun hasEnded(url: String): Boolean = endOf(url)?.let { it <= now() + 5_000 } == true

    /**
     * An address for [video] that is newer than [old]. Null when neither its list nor its uploader has the video any more. Asks
     * at most once a minute for a page, and fails like the list itself when the site can't be reached.
     */
    suspend fun renew(video: VideoSummary, old: String): String? {
        val list = newest(video.viewKey)?.source ?: return null
        ask(list, video, old)?.let { return it }
        val uploader = video.uploader ?: return null
        val path = uploader.path ?: return null
        return ask(synchronized(known) { uploaders.getOrPut(path) { Source { byUploader(uploader) } } }, video, old)
    }

    private suspend fun ask(source: Source, video: VideoSummary, old: String): String? = source.turn.withLock {
        fun newer() = newest(video.viewKey)?.url?.takeIf { it != old }
        // Another list, or another video of the same page, may have brought it meanwhile.
        newer()?.takeIf { !hasEnded(it) }?.let { return@withLock it }
        val last = source.askedAt
        if (last == null || now() - last >= PAUSE_MS) {
            source.askedAt = now()
            try {
                learn(withContext(DesktopLists) { source.again() }, source)
            } catch (_: ExtractorException.ParseFailure) {
                // This page looks different on the desktop: the other way is left.
            }
        }
        newer()
    }

    companion object {
        private const val MOST = 1_500
        private const val PAUSE_MS = 60_000L
        private val END = Regex("""(?:[?&]validto=|\bexp(?:=|%3[dD]))(\d{9,11})(?!\d)""")

        /** When the site stops giving out the file at [url], in milliseconds since 1970; null when the address doesn't say. */
        internal fun endOf(url: String): Long? = END.find(url)?.groupValues?.get(1)?.toLongOrNull()?.times(1000)
    }
}
