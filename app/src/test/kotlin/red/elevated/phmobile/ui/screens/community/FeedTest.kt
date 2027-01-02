package red.elevated.phmobile.ui.screens.community

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.data.HideMatcher
import red.elevated.phmobile.data.HideRule
import red.elevated.phmobile.data.HideState
import red.elevated.phmobile.data.UploaderKind
import red.elevated.phmobile.extractor.model.FeedItem
import red.elevated.phmobile.extractor.model.FeedItemKind
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.VideoSummary
import java.io.IOException

class FeedTest {
    private fun post(id: String?, by: String, text: String?) = FeedItem(FeedItemKind.POST, "stream_posts_users", id, ProfileCard(by, "/users/$by", null), "", "1 day ago", text = text, votes = 0)
    private fun video(key: String) = VideoSummary(null, key, key, null, null, null, null, null)
    private fun rows(vararg items: FeedItem) = foldRepeats(addPage(emptyList(), items.toList()))

    @Test fun theSameWordsInARowBecomeOneRow() {
        val r = rows(post("1", "ann", "Visit my page!"), post("2", "ann", "visit  my page"), post("3", "ann", "Visit my page!!!"), post("4", "bob", "Visit my page!"), post("5", "ann", "Visit my page!"))
        assertEquals(listOf(2, 0, 0), r.map { it.same.size })
        assertEquals("1", r.first().first.item.id)
        // Other words, and entries without any, stay apart.
        assertEquals(2, rows(post("1", "ann", "One"), post("2", "ann", "Two")).size)
        assertEquals(2, rows(post("1", "ann", null), post("2", "ann", null)).size)
        assertEquals(1, rows(post("1", "ann", "***"), post("2", "ann", " *** ")).size)
    }

    @Test fun theSameCommentOnSeveralVideosStandsOnce() {
        val item = post("1", "ann", null).copy(videos = listOf(video("a"), video("b"), video("c"), video("d")), remarks = mapOf("a" to "Nice!", "b" to "nice", "d" to "Where is it?"))
        assertEquals(listOf("Nice!" to listOf("a", "b"), null to listOf("c"), "Where is it?" to listOf("d")), item.videosByRemark().map { (t, l) -> t to l.map { it.viewKey } })
    }

    @Test fun anEntryThatComesAgainIsLeftOut() {
        val one = addPage(emptyList(), listOf(post("1", "ann", "x"), post("2", "bob", "y")))
        val two = addPage(one, listOf(post("2", "bob", "y"), post("3", "cid", "z")))
        assertEquals(listOf("1", "2", "3"), two.map { it.item.id })
        // Without a number nobody can tell; both stay, and a list needs different keys.
        val none = addPage(emptyList(), listOf(post(null, "ann", "x"), post(null, "ann", "x")))
        assertEquals(2, none.map { it.key }.toSet().size)
    }

    @Test fun votes() {
        val e = FeedEntry("k", post("1", "ann", "x").copy(votes = 10))
        assertEquals(11, e.voted(1).item.votes)
        assertEquals(9, e.voted(1).voted(0).item.votes)
        assertEquals(e, e.voted(0).voted(null))
    }

    @Test fun whatTheUserHidesIsLeftOut() {
        val seen = video("a").copy(title = "Snow at the harbor")
        val other = video("b").copy(title = "Rain")
        val rules = HideMatcher(HideState(rules = listOf(HideRule(HideRule.Kind.WORD, "snow"), HideRule(HideRule.Kind.UPLOADER, "Bob", "/users/bob"))))
        val hidden = Hidden(rules, setOf("c"))
        val ann = post("1", "ann", null).copy(videos = listOf(seen, other, video("c")))
        assertEquals(listOf("b"), ann.without(hidden)?.videos?.map { it.viewKey })
        assertNull("Nothing is left of it.", ann.copy(videos = listOf(seen)).without(hidden))
        assertEquals("Its words are left.", 0, ann.copy(videos = listOf(seen), text = "Look!").without(hidden)?.videos?.size)
        assertNull(post("2", "bob", "Snow").without(hidden))
        val own = ann.copy(videos = listOf(seen), removeUrl = "/feed/remove")
        assertTrue("What the user did stays whole.", own.without(hidden) === own)
        assertEquals("Words hide videos, not posts.", "Snow", post("3", "cid", "Snow").without(hidden)?.text)
        val r = rows(post("2", "bob", "x"), post("4", "bob", "x"), post("3", "cid", "Snow"), post("5", "cid", "Snow"))
        assertEquals(listOf("3" to 1), r.without(hidden).map { it.first.item.id to it.same.size })
        assertTrue(r.without(Hidden(HideMatcher(HideState()), emptySet())) === r)
    }

    @Test fun kindsOfUploadersHideNoMembers() {
        val hidden = Hidden(HideMatcher(HideState(kinds = setOf(UploaderKind.AMATEUR, UploaderKind.VERIFIED_AMATEUR))), emptySet())
        val ann = post("1", "ann", "Hello")
        assertTrue(ann.without(hidden) === ann)
        assertNull(ann.copy(author = ann.author.copy(path = "/model/ann", verified = true)).without(hidden))
        val star = ann.copy(author = ann.author.copy(path = "/pornstar/ann", verified = true))
        assertTrue(star.without(hidden) === star)
    }

    // ---- The list ----

    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private var reported = 0
    private var told = 0

    private fun list(fetch: (Int) -> Page<FeedItem>) = FeedList(scope, { reported++ }, { told++ }) { fetch(it) }

    @Test fun pagesAreAddedUntilTheLast() {
        val l = list { p -> Page(listOf(post("$p", "ann$p", "text $p")), p, if (p < 3) p + 1 else null) }
        assertEquals(1, l.state.value.rows.size)
        assertTrue(l.state.value.more)
        l.more(); l.more(); l.more()
        assertEquals(3, l.state.value.rows.size)
        assertFalse(l.state.value.more || l.state.value.loading)
        l.refresh()
        assertEquals(1, l.state.value.rows.size)
    }

    @Test fun aPageOfTheSameAdvertisementStopsTheLoading() {
        val l = list { p -> Page((1..5).map { post("$p-$it", "ann", "Visit my page!") }, p, p + 1) }
        assertFalse(l.state.value.ask)
        l.more()
        assertTrue(l.state.value.ask)
        assertEquals(9, l.state.value.rows.single().same.size)
    }

    @Test fun afterAnErrorTheSamePageIsTriedAgain() {
        var broken = false
        val asked = ArrayList<Int>()
        val l = list { p -> asked += p; if (broken) throw IOException("off"); Page(listOf(post("$p", "ann$p", null)), p, p + 1) }
        broken = true
        l.more()
        assertTrue(l.state.value.error is IOException)
        assertEquals(1, reported)
        assertEquals(1, l.state.value.rows.size)
        broken = false
        l.retry()
        assertNull(l.state.value.error)
        assertEquals(listOf(1, 2, 2), asked)
        assertEquals(0, told)
        // What was there stays when it can't be loaded again, and goes on where it was.
        broken = true
        l.refresh()
        assertEquals(1, told)
        assertNull(l.state.value.error)
        assertEquals(2, l.state.value.rows.size)
        broken = false
        l.more()
        assertEquals(listOf(1, 2, 2, 1, 3), asked)
    }

    @Test fun anEntryChangesWhereItIs() {
        val l = list { p -> Page(listOf(post("1", "ann", "x"), post("2", "bob", "y")), p, null) }
        val e = l.state.value.rows[1].first
        l.change(e.key) { it.voted(1) }
        assertEquals(1, l.state.value.rows[1].first.item.votes)
        l.change(e.key) { null }
        assertEquals(listOf("1"), l.state.value.rows.map { it.first.item.id })
    }
}
