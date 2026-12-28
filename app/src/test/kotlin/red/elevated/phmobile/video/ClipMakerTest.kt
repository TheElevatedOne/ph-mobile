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
import red.elevated.phmobile.extractor.Refusal
import red.elevated.phmobile.extractor.model.ClipDraft
import red.elevated.phmobile.extractor.model.ClipShape
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.MyClip

@OptIn(ExperimentalCoroutinesApi::class)
class ClipMakerTest {
    /** The site: writes down what it is asked, and answers when [answer] lets it. */
    private class Site : ClipsApi {
        val asked = mutableListOf<String>()
        var answer = CompletableDeferred(Unit)
        var fails: Exception? = null
        private suspend fun ask(what: String) { asked += what; answer.await(); fails?.let { fails = null; throw it } }

        override suspend fun cutClip(source: ClipSource, shape: ClipShape, left: Float, startSeconds: Double, endSeconds: Double, draft: ClipDraft?): ClipDraft {
            ask("cut $startSeconds-$endSeconds $shape $left into ${draft?.id}")
            return ClipDraft(draft?.id ?: "d1", "c${asked.size}", "A title from the site")
        }
        override suspend fun setClipCover(source: ClipSource, draft: ClipDraft, seconds: Double): String { ask("cover $seconds of ${draft.clipId}"); return "https://pictures.example/$seconds.jpg" }
        override suspend fun publishClip(source: ClipSource, draft: ClipDraft, title: String) = ask("publish ${draft.id} as $title")
        override suspend fun deleteClip(clip: MyClip) = ask("delete ${clip.id} with ${clip.token}")
    }

    private val site = Site()
    private val said = mutableListOf<String>()
    private fun TestScope.maker(vertical: Boolean = false) = ClipMaker(
        { site }, ClipSource(5, "The title of the video", 600, vertical, 0.0, "token"), 100.0, backgroundScope, StandardTestDispatcher(testScheduler),
        onError = { e, unseen -> said += "${e.javaClass.simpleName} unseen=$unseen" }, onPublished = { unseen -> said += "published unseen=$unseen" },
    )

    @Test fun makesAClip() = runTest {
        val maker = maker()
        assertEquals(700 to 1000, maker.state.value.part.let { it.start to it.end })
        maker.setPart(maker.state.value.part.startAt(805))
        maker.next()
        assertEquals(ClipMaker.Work.CUTTING, maker.state.value.work)
        runCurrent()
        assertEquals(ClipMaker.Page.DETAILS, maker.state.value.page)
        assertEquals("A title from the site", maker.state.value.title)
        maker.setCover(850)
        assertEquals("until the site has made the picture", null to 850, maker.state.value.let { it.coverUrl to it.cover })
        runCurrent()
        assertEquals("https://pictures.example/85.0.jpg", maker.state.value.coverUrl)
        maker.setTitle("My own\ntitle ")
        maker.publish()
        runCurrent()
        assertEquals(ClipMaker.Page.DONE, maker.state.value.page)
        maker.leave()
        runCurrent()
        assertEquals(listOf("cut 80.5-100.0 LANDSCAPE 0.5 into null", "cover 85.0 of c1", "publish d1 as My own title"), site.asked)
        assertEquals(listOf("published unseen=false"), said)
    }

    @Test fun anUprightVideoIsCutUpright() = runTest {
        val maker = maker(vertical = true)
        maker.next(); runCurrent()
        assertEquals("cut 70.0-100.0 PORTRAIT 0.5 into null", site.asked.single())
    }

    @Test fun goingBackChangesTheSameDraft() = runTest {
        val maker = maker()
        maker.next(); runCurrent()
        maker.setTitle("My own title")
        maker.back()
        maker.next(); runCurrent()
        assertEquals("nothing was changed, so nothing is cut again", 1, site.asked.size)
        assertEquals(ClipMaker.Page.DETAILS, maker.state.value.page)
        maker.back()
        maker.setShape(ClipShape.PORTRAIT)
        maker.setLeft(0.25f)
        maker.next(); runCurrent()
        assertEquals("cut 70.0-100.0 PORTRAIT 0.25 into d1", site.asked.last())
        assertEquals("what the user wrote stays", "My own title", maker.state.value.title)
    }

    @Test fun aPartThatWasCutBeforeIsSaid() = runTest {
        val maker = maker()
        site.fails = ExtractorException.DuplicateClip("The other clip", "/view_clip.php?viewkey=p0000000a")
        maker.next(); runCurrent()
        val s = maker.state.value
        assertEquals("The other clip", (s.error as ExtractorException.DuplicateClip).title)
        assertEquals(ClipMaker.Page.PART, s.page)
        assertNull(s.work)
        maker.setPart(s.part.startAt(750))
        assertNull("the next try starts afresh", maker.state.value.error)
        maker.next(); runCurrent()
        assertEquals(ClipMaker.Page.DETAILS, maker.state.value.page)
    }

    @Test fun aRefusedTitleCanBeChanged() = runTest {
        val maker = maker()
        maker.next(); runCurrent()
        maker.setTitle("short")
        maker.publish(); runCurrent()
        assertEquals("too short to be sent", 1, site.asked.size)
        maker.setTitle("Words the site doesn't take")
        site.fails = ExtractorException.Refused(Refusal.BANNED_WORDS)
        maker.publish(); runCurrent()
        assertEquals(ClipMaker.Page.DETAILS, maker.state.value.page)
        assertTrue(maker.state.value.error is ExtractorException.Refused)
        maker.setTitle("Better words for it")
        maker.publish(); runCurrent()
        assertEquals(ClipMaker.Page.DONE, maker.state.value.page)
    }

    @Test fun onlyTheLastCoverMatters() = runTest {
        val maker = maker()
        maker.next(); runCurrent()
        site.answer = CompletableDeferred()
        maker.setCover(710); runCurrent()
        maker.setCover(720); maker.setCover(730); runCurrent()
        site.answer.complete(Unit); runCurrent()
        assertEquals(listOf("cover 71.0 of c1", "cover 73.0 of c1"), site.asked.drop(1))
        assertEquals("https://pictures.example/73.0.jpg", maker.state.value.coverUrl)
    }

    @Test fun publishingWaitsForTheCover() = runTest {
        val maker = maker()
        maker.next(); runCurrent()
        site.answer = CompletableDeferred()
        maker.setCover(710); runCurrent()
        maker.publish(); runCurrent()
        assertEquals("cover 71.0 of c1", site.asked.last())
        maker.setCover(720)
        assertEquals("nothing changes any more", 710, maker.state.value.cover)
        site.answer.complete(Unit); runCurrent()
        assertEquals("publish d1 as A title from the site", site.asked.last())
    }

    @Test fun leavingTakesTheDraftOffTheSite() = runTest {
        val maker = maker()
        maker.leave(); runCurrent()
        assertEquals("nothing was cut", emptyList<String>(), site.asked)
        val other = maker()
        other.next(); runCurrent()
        assertTrue(other.state.value.hasDraft)
        other.leave(); runCurrent()
        assertEquals("delete d1 with token", site.asked.last())
    }

    @Test fun leavingWhileTheSiteCuts() = runTest {
        val maker = maker()
        site.answer = CompletableDeferred()
        maker.next(); runCurrent()
        maker.leave(); runCurrent()
        assertEquals("the draft isn't known yet", 1, site.asked.size)
        site.answer.complete(Unit); runCurrent()
        assertEquals("delete d1 with token", site.asked.last())
        assertFalse(maker.state.value.hasDraft)
    }

    @Test fun leavingWhileItIsPublishedFinishesIt() = runTest {
        val maker = maker()
        maker.next(); runCurrent()
        site.answer = CompletableDeferred()
        maker.publish(); runCurrent()
        maker.leave()
        site.answer.complete(Unit); runCurrent()
        assertEquals(listOf("published unseen=true"), said)
        assertEquals("nothing is deleted", "publish d1 as A title from the site", site.asked.last())

        // And when it fails the user hears of it, and nothing is left behind.
        val other = maker()
        other.next(); runCurrent()
        site.answer = CompletableDeferred()
        other.publish(); runCurrent()
        other.leave()
        site.fails = ExtractorException.Refused(Refusal.BANNED_WORDS)
        site.answer.complete(Unit); runCurrent()
        assertEquals("Refused unseen=true", said.last())
        assertEquals("delete d1 with token", site.asked.last())
    }
}
