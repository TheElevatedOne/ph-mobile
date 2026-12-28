package red.elevated.phmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import red.elevated.phmobile.data.HideRule.Kind
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary
import java.io.File

class HideRulesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun video(title: String, key: String = "k$title", name: String = "Fox", path: String? = "/model/fox") =
        VideoSummary(null, key, title, null, null, 60, 1, UploaderRef(name, path, UploaderType.MODEL))

    private val hiker = VideoSummary(1, "k1", "A walk", null, null, 60, 5, null)

    @Test fun watchedVideosAreLeftOutWhenAskedFor() {
        val off = HideMatcher(HideState(), seen = { true })
        assertTrue(off.isEmpty)
        val on = HideMatcher(HideState(on = false, watched = true), seen = { it == "k2" })
        assertFalse(on.hides(hiker))
        assertTrue(on.hides(hiker.copy(watched = true))) // the site's mark
        assertTrue(on.hides(hiker.copy(viewKey = "k2"))) // the phone's own history
    }

    private fun hides(rule: String, title: String, kind: Kind = Kind.WORD) = HideMatcher(HideState(rules = listOf(HideRule(kind, rule)))).hides(video(title))

    @Test fun wholeWordsOnly() {
        assertTrue(hides("snow", "Snow in the park"))
        assertTrue(hides("snow", "First SNOW!"))
        assertTrue(hides("snow", "rain/snow-storm"))
        assertFalse(hides("snow", "Snowman in the park"))
        assertFalse(hides("snow", "Best of 2026"))
    }

    @Test fun aStarLeavesTheEndOpen() {
        assertTrue(hides("snow*", "Snowman in the park"))
        assertTrue(hides("snow*", "snow"))
        assertFalse(hides("snow*", "Early sunsnow"))
    }

    @Test fun phrasesAccentsAndCase() {
        assertTrue(hides("snow white", "The Snow-White story"))
        assertFalse(hides("snow white", "white snow"))
        assertTrue(hides("pratele", "Dva přátelé v zimě"))
        assertTrue(hides("ЗИМА", "Белая зима"))
    }

    @Test fun languagesWithoutSpaces() {
        assertTrue(hides("雪", "北海道の雪まつり"))
        assertFalse(hides("雨", "北海道の雪まつり"))
    }

    @Test fun nothingToLookFor() {
        val rules = HideRules(folder.root)
        assertNull(rules.add(Kind.WORD, "  "))
        assertNull(rules.add(Kind.WORD, "*"))
        assertNull(rules.add(Kind.WORD, "!?"))
        assertTrue(rules.matcher.value.isEmpty)
        assertFalse(rules.hides(video("Anything !?")))
    }

    @Test fun uploadersByPageAndByName() {
        val byPage = HideRules(folder.newFolder("a")).apply { assertNotNull(add(UploaderRef("Fox", "/model/fox", UploaderType.MODEL))) }
        assertTrue(byPage.hides(video("A", path = "/model/fox", name = "Renamed")))
        assertFalse("another page with the same name", byPage.hides(video("A", path = "/channels/fox")))
        val byName = HideRules(folder.newFolder("b")).apply { add(Kind.UPLOADER, "sweet fox") }
        assertTrue(byName.hides(video("A", name = "Sweet Fox", path = null)))
        assertTrue(byName.hides(video("A", name = "SF", path = "/pornstar/sweet-fox")))
        assertFalse("the whole name", byName.hides(video("A", name = "Sweet Foxes")))
        assertFalse(byName.hides(video("sweet fox", name = "Other", path = "/model/other")))
        assertFalse(byName.hides(video("A").copy(uploader = null)))
    }

    @Test fun tagsOfOpenedVideosAndTheTitleOfOthers() {
        val rules = HideRules(folder.root)
        rules.learnTags("k1", listOf("winter")) // nobody asked for tags yet
        rules.add(Kind.TAG, "winter")
        assertFalse(rules.hides(video("Snow", key = "k1")))
        rules.learnTags("k1", listOf("Winter", "park"))
        rules.learnTags("k2", listOf("summer"))
        assertTrue(rules.hides(video("Snow", key = "k1")))
        assertFalse("its tags are known, the title doesn't count", rules.hides(video("Winter song", key = "k2")))
        assertTrue(rules.hides(video("Winter song", key = "k3")))
        rules.flush()
        val again = HideRules(folder.root)
        assertTrue(again.hides(video("Snow", key = "k1")))
        again.remove(again.state.value.rules.single())
        again.flush()
        assertFalse("without a rule for tags none are kept", File(folder.root, "hide-rules/tags.json").exists())
    }

    @Test fun aRuleIsKeptOnceAndCanComeBack() {
        val rules = HideRules(folder.root)
        rules.add(Kind.WORD, "one"); rules.add(Kind.WORD, "two"); rules.add(Kind.WORD, "three")
        assertNull(rules.add(Kind.WORD, " Two "))
        val two = rules.state.value.rules[1]
        rules.remove(two)
        assertFalse(rules.hides(video("Two")))
        rules.restore(two, 1)
        rules.restore(two, 1)
        assertEquals(listOf("three", "two", "one"), rules.state.value.rules.map { it.text })
        rules.flush()
        assertEquals(rules.state.value, HideRules(folder.root).state.value)
    }

    @Test fun offHidesNothing() {
        val rules = HideRules(folder.root).apply { add(Kind.WORD, "snow") }
        rules.setOn(false)
        assertFalse(rules.hides(video("Snow")))
        assertEquals("switched off, not forgotten", 1, rules.state.value.rules.size)
        rules.add(Kind.WORD, "rain") // somebody who hides something wants it hidden
        assertTrue(rules.hides(video("Snow")))
    }

    @Test fun pagesSayHowManyWereLeftOut() {
        val rules = HideRules(folder.root).apply { add(Kind.WORD, "snow") }
        val page = Page(listOf(video("Snow"), video("Rain"), video("More snow")), page = 1, nextPage = 2, filtered = 1)
        val left = rules.filter(page)
        assertEquals(listOf("Rain"), left.items.map { it.title })
        assertEquals(3, left.filtered)
        assertEquals(2, left.nextPage)
    }

    @Test fun aBackupAddsItsRules() {
        val from = HideRules(folder.newFolder("a")).apply { add(Kind.WORD, "snow"); add(Kind.TAG, "rain") }
        val to = HideRules(folder.newFolder("b")).apply { add(Kind.WORD, "SNOW"); add(Kind.UPLOADER, "Fox") }
        to.importJson(from.exportJson())
        assertEquals(listOf("Fox", "SNOW", "rain"), to.state.value.rules.map { it.text })
    }

    @Test fun manyRulesStayFast() {
        val m = HideMatcher(HideState(rules = (1..300).map { HideRule(Kind.WORD, "word$it") }))
        val videos = List(3000) { video("A title of the usual length with number $it and é in it") }
        val start = System.nanoTime()
        assertEquals(0, videos.count(m::hides))
        val ms = (System.nanoTime() - start) / 1e6
        assertTrue("100 pages took $ms ms", ms < 1500)
    }
}
