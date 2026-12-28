package red.elevated.phmobile.data

import kotlinx.coroutines.delay
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.SiteApi

/**
 * The way through an album: all its pages for the list of photos, then one photo after another, each from its own page,
 * because the album itself only has small ones. What is done is in the entry, so a paused or interrupted download goes on
 * with the photo it stopped at. Photos the site no longer has are left out.
 */
internal class AlbumDownload(
    private val api: SiteApi,
    /** Stores what has changed. Throws when the download was paused or cancelled meanwhile. */
    private val save: (DownloadMeta) -> Unit,
    /** Between two requests for pages, so that a long album does not press the site. */
    private val pause: suspend () -> Unit = { delay(PAUSE_MS) },
    /** Loads the picture at an address and puts it into the album's folder as the photo with this number. */
    private val fetch: suspend (url: String, number: Int, album: DownloadMeta) -> Stored,
) {
    class Stored(val address: String, val bytes: Long)

    suspend fun run(start: DownloadMeta): DownloadMeta {
        val album = start.mediaId ?: throw ProblemException(Problem.NOT_FOUND)
        var meta = start
        if (meta.photoIds.isEmpty()) {
            meta = meta.copy(photoIds = photos(album), photosDone = 0, photosMissing = 0, bytes = 0, cover = null)
            if (meta.photoIds.isEmpty()) throw ProblemException(Problem.NOT_FOUND)
            save(meta)
        }
        while (meta.photosDone < meta.photoIds.size) {
            val stored = photo(meta)
            meta = meta.copy(
                photosDone = meta.photosDone + 1, photosMissing = meta.photosMissing + if (stored == null) 1 else 0,
                bytes = meta.bytes + (stored?.bytes ?: 0), cover = meta.cover ?: stored?.address,
            )
            save(meta)
            if (meta.photosDone < meta.photoIds.size) pause()
        }
        if (meta.photosMissing == meta.photoIds.size) throw ProblemException(Problem.NOT_FOUND)
        return meta
    }

    private suspend fun photos(album: Long): List<Long> {
        val ids = LinkedHashSet<Long>()
        var page: Int? = 1
        while (page != null) {
            val photos = api.album(album, page).photos
            // Behind the last page the site may repeat it.
            if (!ids.addAll(photos.items.map { it.id })) break
            page = photos.nextPage
            if (page != null) pause()
        }
        return ids.toList()
    }

    private suspend fun photo(meta: DownloadMeta): Stored? = try {
        val url = api.photo(meta.photoIds[meta.photosDone]).imageUrl ?: throw ProblemException(Problem.DOWNLOAD_NO_LINK)
        fetch(url, meta.photosDone + 1, meta)
    } catch (e: ExtractorException.NotFound) {
        null
    } catch (e: ExtractorException.ParseFailure) {
        if (othersAreFine(meta)) null else throw e
    } catch (e: ProblemException) {
        // The address is fresh from the page: the picture behind it is gone.
        val gone = (e.problem == Problem.HTTP || e.problem == Problem.DOWNLOAD_LINK_EXPIRED) && e.detail in GONE
        if (gone || (e.problem == Problem.DOWNLOAD_NO_LINK && othersAreFine(meta))) null else throw e
    }

    /** A page without a picture here and there does not stop an album. If the first few all have none, the site has changed. */
    private fun othersAreFine(meta: DownloadMeta) = meta.photosMissing < FEW || meta.photosDone > meta.photosMissing

    companion object {
        private const val PAUSE_MS = 250L
        private const val FEW = 3
        private val GONE = setOf("404", "410")
    }
}
