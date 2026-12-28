package red.elevated.phmobile.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.model.Album
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.PhotoDetail
import red.elevated.phmobile.extractor.model.PhotoSummary
import java.lang.reflect.Proxy

class AlbumDownloadTest {
    private val asked = mutableListOf<String>()
    private val gone = mutableSetOf<Long>()
    private val broken = mutableSetOf<Long>()

    /** An album of seven photos on three pages; its last page comes again when a fourth is asked for. */
    private val site = object : SiteApi by (Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SiteApi::class.java)) { _, m, _ -> error(m.name) } as SiteApi) {
        override suspend fun album(id: Long, page: Int): Album {
            asked += "page $page"
            val photos = (1L..7L).chunked(3)[minOf(page, 3) - 1].map { PhotoSummary(it, null, null, null) }
            return Album(id, "Sea", null, null, null, emptyList(), Page(photos, page, page + 1))
        }

        override suspend fun photo(id: Long): PhotoDetail {
            asked += "photo $id"
            if (id in gone) throw ExtractorException.NotFound("/photo/$id")
            return PhotoDetail(id, "https://x.example/$id.jpg".takeIf { id !in broken }, 9, "Sea", null, null, null, null, null, null, null, null, false, null, null, null)
        }
    }

    private val entry = DownloadMeta("album9", "Sea", null, 0, null, id = "album9", kind = DownloadMeta.Kind.ALBUM, mediaId = 9)
    private var stored = entry
    private val files = mutableListOf<Int>()

    private fun download(save: (DownloadMeta) -> Unit = { stored = it }, fetch: suspend (String, Int, DownloadMeta) -> AlbumDownload.Stored = { _, n, _ -> files += n; AlbumDownload.Stored("/$n.jpg", 10) }) =
        AlbumDownload(site, save, pause = {}, fetch = fetch)

    @Test fun readsAllPagesThenOnePhotoAfterAnother() = runBlocking {
        val done = download().run(entry)
        assertEquals(listOf("page 1", "page 2", "page 3", "page 4") + (1..7).map { "photo $it" }, asked)
        assertEquals((1..7).toList(), files)
        assertEquals(done, stored)
        assertEquals(listOf(7, 0, 70L, "/1.jpg"), listOf(done.photosDone, done.photosMissing, done.bytes, done.cover))
    }

    @Test fun goesOnWhereItStopped() = runBlocking {
        val broken = runCatching { download(fetch = { _, n, _ -> if (n == 4) throw java.io.IOException("reset") else AlbumDownload.Stored("/$n.jpg", 10) }).run(entry) }
        assertTrue(broken.isFailure)
        assertEquals(3, stored.photosDone)
        asked.clear()
        val done = download().run(stored)
        assertEquals((4..7).map { "photo $it" }, asked)
        assertEquals(listOf(4, 5, 6, 7), files)
        assertEquals(70L, done.bytes)
    }

    @Test fun photosThatAreGoneAreLeftOut() = runBlocking {
        gone += 1
        val done = download(fetch = { _, n, _ ->
            if (n == 5) throw ProblemException(Problem.HTTP, "404")
            files += n; AlbumDownload.Stored("/$n.jpg", 10)
        }).run(entry)
        assertEquals(listOf(2, 3, 4, 6, 7), files)
        assertEquals(listOf(7, 2, "/2.jpg"), listOf(done.photosDone, done.photosMissing, done.cover))
        // Nothing left at all is an error, not an empty album.
        gone += 1L..7L
        assertEquals(Problem.NOT_FOUND, (runCatching { download().run(entry) }.exceptionOrNull() as ProblemException).problem)
    }

    @Test fun onePageWithoutAPictureIsLeftOutButNotAllOfThem() = runBlocking {
        broken += 1L
        assertEquals(listOf(7, 1), download().run(entry).let { listOf(it.photosDone, it.photosMissing) })
        broken += 1L..7L
        assertEquals(Problem.DOWNLOAD_NO_LINK, (runCatching { download().run(entry) }.exceptionOrNull() as ProblemException).problem)
    }

    @Test fun stopsWhenItWasPausedMeanwhile() = runBlocking {
        val stop = Exception("paused")
        val result = runCatching { download(save = { if (it.photosDone == 2) throw stop else stored = it }).run(entry) }
        assertEquals(stop, result.exceptionOrNull())
        assertEquals(listOf(1, 2), files)
        assertEquals(1, stored.photosDone)
    }
}
