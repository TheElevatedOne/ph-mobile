package red.elevated.phmobile.video

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.extractor.ClipsApi
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.GifSource
import red.elevated.phmobile.extractor.model.MadeGif

@OptIn(ExperimentalCoroutinesApi::class)
class GifMakerTest {
    private class Site : ClipsApi {
        val asked = mutableListOf<String>()
        var answer = CompletableDeferred(Unit)
        var fails: Exception? = null
        private suspend fun ask(what: String) { asked += what; answer.await(); fails?.let { fails = null; throw it } }

        override suspend fun gifSource(viewKey: String): GifSource { ask("open $viewKey"); return GifSource(viewKey, 95, "/upload") }
        override suspend fun makeGif(source: GifSource, startSeconds: Int, seconds: Int, title: String, tags: List<String>): MadeGif {
            ask("make ${source.viewKey} $startSeconds+$seconds $title $tags")
            return MadeGif(77, "https://pictures.example/77.gif", null, "/delete")
        }
        override suspend fun deleteGif(gif: MadeGif) = ask("delete ${gif.id}")
    }

    private val site = Site()
    private val said = mutableListOf<String>()
    private fun TestScope.maker() = GifMaker(
        { site }, "ph1", 42.0, "The title of the video", listOf("Snow", "4k"), backgroundScope, StandardTestDispatcher(testScheduler),
        onError = { e, unseen -> said += "${e.javaClass.simpleName} unseen=$unseen" }, onMade = { unseen -> said += "made unseen=$unseen" },
    )

    @Test fun makesAGif() = runTest {
        val maker = maker()
        assertNull("not known yet", maker.state.value.part)
        maker.load(); maker.load(); runCurrent()
        maker.load(); runCurrent()
        assertEquals(370 to 420, maker.state.value.part?.let { it.start to it.end })
        maker.setPart(maker.state.value.part!!.endAt(450))
        maker.next()
        maker.make(); runCurrent()
        assertEquals("without tags nothing is sent", listOf("open ph1"), site.asked)
        maker.toggleTag("snow"); maker.toggleTag(" #old | trees ")
        assertTrue(maker.state.value.tagsFit)
        maker.setTitle("  A quiet morning ")
        maker.make(); runCurrent()
        assertEquals("make ph1 37+8 A quiet morning [snow, old trees]", site.asked.last())
        assertEquals(GifMaker.Page.DONE, maker.state.value.page)
        var deleted = false
        maker.delete { deleted = true }
        assertFalse(deleted)
        runCurrent()
        assertTrue(deleted)
        assertEquals("delete 77", site.asked.last())
        assertEquals(listOf("made unseen=false"), said)
    }

    @Test fun aTagIsAddedAndTakenAway() = runTest {
        val maker = maker()
        maker.toggleTag("Snow"); maker.toggleTag("trees"); maker.toggleTag("  ")
        maker.toggleTag("SNOW")
        assertEquals(listOf("trees"), maker.state.value.tags)
        assertFalse(maker.state.value.tagsFit)
    }

    @Test fun aTypedTagNeedsNoPlus() = runTest {
        val maker = maker()
        maker.toggleTag("snow")
        maker.setTyped("tr")
        assertTrue(maker.state.value.tagsFit)
        maker.setTyped("SNOW ")
        assertFalse("the same tag again", maker.state.value.tagsFit)
        maker.setTyped("# trees")
        assertEquals(listOf("snow"), maker.state.value.tags)
        assertEquals(listOf("snow", "trees"), maker.state.value.allTags)
        maker.addTyped()
        assertEquals(listOf("snow", "trees"), maker.state.value.tags)
        assertEquals("", maker.state.value.typed)
    }

    @Test fun nothingChangesWhileTheSiteWorks() = runTest {
        val maker = maker()
        maker.load(); runCurrent(); maker.next()
        maker.toggleTag("a"); maker.toggleTag("b")
        site.answer = CompletableDeferred()
        maker.make(); runCurrent()
        maker.toggleTag("c"); maker.back(); maker.make(); runCurrent()
        assertEquals(listOf("a", "b"), maker.state.value.tags)
        assertEquals("made only once", 2, site.asked.size)
        maker.leave()
        site.answer.complete(Unit); runCurrent()
        assertEquals("the user hears that it is public", listOf("made unseen=true"), said)
    }

    @Test fun aRefusalIsSaid() = runTest {
        val maker = maker()
        site.fails = ExtractorException.RateLimited(5)
        maker.load(); runCurrent()
        assertTrue(maker.state.value.error is ExtractorException.RateLimited)
        maker.load(); runCurrent()
        assertNull(maker.state.value.error)
        maker.next(); maker.toggleTag("a"); maker.toggleTag("b")
        site.fails = ExtractorException.ActionFailed("Please choose another title.")
        maker.make(); runCurrent()
        assertEquals("Please choose another title.", maker.state.value.error?.message)
        assertEquals(GifMaker.Page.DETAILS, maker.state.value.page)
    }
}
