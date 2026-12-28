package red.elevated.phmobile.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.model.CurrentUser
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import java.lang.reflect.Proxy

/** Changes on their way to the site, with a pretend site and a clock that runs at once. */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncQueueTest {
    @get:Rule val folder = TemporaryFolder()

    /** What arrived, and what the site refuses or no longer has. Only the calls the queue makes are answered. */
    private class Site(nothing: SiteApi) : SiteApi by nothing {
        val got = mutableListOf<String>()
        val playlists = mutableSetOf(1L, 2L)
        val videos = mutableSetOf("a", "b", "c")
        var refuse: (String) -> Exception? = { null }
        var signedIn = true

        private fun take(what: String) { refuse(what)?.let { throw it }; got += what }

        override suspend fun currentUser() = if (signedIn) CurrentUser("me", "/users/me") else throw ExtractorException.SessionExpired()
        override suspend fun playlistVideos(playlistId: Long, page: Int) =
            if (playlistId in playlists) Page(emptyList<VideoSummary>(), 1, null) else throw ExtractorException.NotFound("/playlist")
        override suspend fun addToPlaylist(playlistId: Long, video: VideoDetail): Int {
            if (playlistId !in playlists) throw ExtractorException.Http(400, "/playlist/video")
            take("add ${video.viewKey} to $playlistId")
            return 1
        }
        override suspend fun setFavourite(video: VideoDetail, favourite: Boolean): Boolean { take("favourite ${video.viewKey} $favourite"); return true }
        override suspend fun video(viewKey: String): VideoDetail {
            if (viewKey !in videos) throw ExtractorException.NotFound("/view_video.php")
            return VideoDetail(
                id = viewKey.hashCode().toLong(), viewKey = viewKey, title = viewKey, durationSeconds = 60, views = null, likes = null, dislikes = null, addedText = null, uploadDate = null,
                thumbnailUrl = null, uploader = null, categories = emptyList(), tags = emptyList(), pornstars = emptyList(), streams = emptyList(), streamsExpireAt = null,
                isVertical = false, width = null, height = null, seekThumbnails = null, isFavourite = false, commentCount = null, comments = emptyList(), related = emptyList(),
                recommended = emptyList(), actionToken = "t",
            )
        }
    }

    private val site = Site(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SiteApi::class.java)) { _, m, _ -> throw UnsupportedOperationException(m.name) } as SiteApi)
    private fun video(key: String) = VideoSummary(id = key.hashCode().toLong(), viewKey = key, title = "Video $key", thumbnailUrl = null, previewUrl = null, durationSeconds = 60, views = 1, uploader = null)

    private var app: Job? = null

    /** Starts the app, after closing the one that ran. */
    private fun TestScope.queue(): SyncQueue {
        app?.cancel(); runCurrent()
        val job = Job(backgroundScope.coroutineContext[Job]).also { app = it }
        val d = StandardTestDispatcher(testScheduler)
        return SyncQueue(folder.root, CoroutineScope(job + d), { site }, { "me" }, io = d).also { it.load(); runCurrent() }
    }
    private fun TestScope.wait(seconds: Int) { advanceTimeBy(seconds * 1000L); runCurrent() }
    private val SyncQueue.pending get() = state.value.pending

    @Test fun aChangeGoesOnAfterTheAppWasClosed() = runTest {
        site.refuse = { ExtractorException.Network(java.io.IOException("offline")) }
        queue().addToPlaylist(video("a"), 1, "One"); runCurrent()
        val again = queue()
        assertEquals("One", again.pending.single().playlist)
        assertTrue(again.status.value is SyncStatus.Offline)
        site.refuse = { null }
        wait(20)
        assertEquals(listOf("add a to 1"), site.got)
        assertTrue(again.pending.isEmpty())
    }

    @Test fun aDeletedPlaylistDoesNotKeepTheChange() = runTest {
        val q = queue()
        site.playlists -= 1L
        q.addToPlaylist(video("a"), 1, "One")
        q.addToPlaylist(video("b"), 2, "Two")
        wait(30)
        assertTrue(q.pending.isEmpty())
        assertEquals("the other one still arrives", listOf("add b to 2"), site.got)
        assertEquals(listOf("a"), q.state.value.gone.map { it.video.viewKey })
        q.goneSeen(); runCurrent()
        assertTrue("told once", queue().state.value.gone.isEmpty())
    }

    @Test fun aDeletedVideoLeavesTheFavourites() = runTest {
        val q = queue()
        site.videos -= "a"
        q.setFavourite(video("a"), true)
        wait(30)
        assertTrue(q.pending.isEmpty() && q.state.value.favourites.isEmpty())
        assertEquals(1, q.state.value.gone.size)
    }

    @Test fun whatTheSiteRefusesStaysAndHoldsNothingUp() = runTest {
        site.refuse = { if (it.startsWith("add a")) ExtractorException.Http(400, "/x") else null }
        val q = queue()
        q.addToPlaylist(video("a"), 1)
        q.addToPlaylist(video("b"), 1)
        wait(60)
        assertEquals(listOf("add b to 1"), site.got)
        val a = q.pending.single()
        assertTrue(a.failed && !a.waits)
        assertEquals(SyncQueue.MAX_ATTEMPTS, a.attempts)
        assertNull("nothing left to do", q.status.value)
        site.refuse = { null }
        q.retry(a.id); wait(5)
        assertEquals(listOf("add b to 1", "add a to 1"), site.got)
        assertTrue(q.pending.isEmpty())
    }

    @Test fun aWaitingChangeCanBeRemovedAndPutBack() = runTest {
        val q = queue()
        q.pause(); runCurrent()
        q.setFavourite(video("a"), true); q.addToPlaylist(video("b"), 1, "One"); runCurrent()
        val (favourite, playlist) = q.pending
        q.remove(listOf(favourite)); runCurrent()
        assertEquals(listOf(playlist), q.pending)
        assertTrue("the phone forgets it too", q.state.value.favourites.isEmpty())
        q.putBack(favourite); runCurrent()
        assertEquals(listOf("a"), q.state.value.favourites.map { it.viewKey })
        q.remove(q.pending); runCurrent()
        assertTrue(q.pending.isEmpty())
        q.syncNow(); wait(30)
        assertTrue("nothing was sent", site.got.isEmpty())
    }

    @Test fun deletingAPlaylistInTheAppDropsWhatWaitedForIt() = runTest {
        val q = queue()
        q.pause(); q.addToPlaylist(video("a"), 1); q.addToPlaylist(video("b"), 2); runCurrent()
        q.forgetPlaylist(1); runCurrent()
        assertEquals(listOf(2L), q.pending.map { it.playlistId })
        assertTrue(q.state.value.gone.isEmpty())
    }

    @Test fun onePageWithoutTheLoginIsNotASignOut() = runTest {
        site.refuse = { ExtractorException.SessionExpired() }
        val q = queue()
        q.addToPlaylist(video("a"), 1); wait(60)
        assertTrue("the login works, so it is this change", q.pending.single().failed)
        site.signedIn = false
        q.addToPlaylist(video("b"), 1); wait(300)
        assertFalse("kept until the user signs in again", q.pending.last().failed)
        assertTrue(q.status.value is SyncStatus.SessionExpired)
    }

    @Test fun resettingTheAppLeavesNothing() = runTest {
        val q = queue()
        q.pause(); q.addToPlaylist(video("a"), 1); q.setFavourite(video("b"), true); runCurrent()
        assertTrue(folder.root.listFiles().orEmpty().any { it.name.startsWith("local_") })
        q.wipeAll(); wait(60)
        assertEquals(LocalState(), q.state.value)
        assertTrue(folder.root.listFiles().orEmpty().none { it.name.startsWith("local_") })
        assertTrue("nothing was sent", site.got.isEmpty())
    }

    @Test fun aDamagedFileIsPutAside() = runTest {
        val q = queue()
        q.pause(); q.addToPlaylist(video("a"), 1); runCurrent()
        val file = folder.root.listFiles().orEmpty().single { it.name.startsWith("local_") }
        file.writeText(file.readText().dropLast(5))
        assertTrue(queue().pending.isEmpty())
        assertTrue(folder.root.listFiles().orEmpty().any { it.name.endsWith(".broken") })
    }
}
