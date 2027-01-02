package red.elevated.phmobile.data

import kotlinx.coroutines.runBlocking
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
import red.elevated.phmobile.extractor.model.Short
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

    // ---- Kinds of uploaders ----

    private fun by(type: UploaderType, verified: Boolean = false) = hiker.copy(uploader = UploaderRef("Fox", "/x/fox", type, verified))
    private val verified = by(UploaderType.MODEL, verified = true)
    private val unverified = by(UploaderType.MODEL)
    private val pornstar = by(UploaderType.PORNSTAR, verified = true)
    private val channel = by(UploaderType.CHANNEL)

    @Test fun everyKindOfUploaderIsHiddenByItself() {
        val videos = mapOf(
            UploaderKind.VERIFIED_AMATEUR to listOf(verified, by(UploaderType.USER, verified = true)),
            UploaderKind.AMATEUR to listOf(unverified, by(UploaderType.USER)),
            UploaderKind.PORNSTAR to listOf(pornstar, by(UploaderType.PORNSTAR)),
            UploaderKind.CHANNEL to listOf(channel, by(UploaderType.CHANNEL, verified = true)),
        )
        assertEquals(UploaderKind.entries.toSet(), videos.keys)
        for (kind in UploaderKind.entries) {
            val m = HideMatcher(HideState(on = false, kinds = setOf(kind))) // the switch of the rules is another one
            assertFalse(m.isEmpty)
            for ((k, list) in videos) for (v in list) assertEquals("$kind hidden, video by $k", k == kind, m.hides(v))
        }
    }

    @Test fun anUploaderOfUnknownKindStays() {
        for (kind in UploaderKind.entries) {
            val m = HideMatcher(HideState(kinds = setOf(kind)))
            assertFalse(m.hides(hiker))
            assertFalse(m.hides(by(UploaderType.UNKNOWN)))
            assertFalse(m.hides(by(UploaderType.UNKNOWN, verified = true)))
        }
    }

    @Test fun atMostThreeKindsAreHidden() {
        val rules = HideRules(folder.newFolder("a"))
        rules.setKind(UploaderKind.CHANNEL, true)
        rules.setKind(UploaderKind.PORNSTAR, true)
        assertTrue(rules.state.value.mayHideMoreKinds)
        rules.setKind(UploaderKind.VERIFIED_AMATEUR, true)
        assertFalse(rules.state.value.mayHideMoreKinds)
        val three = setOf(UploaderKind.CHANNEL, UploaderKind.PORNSTAR, UploaderKind.VERIFIED_AMATEUR)
        rules.setKind(UploaderKind.AMATEUR, true)
        assertEquals(three, rules.state.value.kinds)
        assertFalse(rules.hides(unverified))
        rules.setKind(UploaderKind.CHANNEL, false)
        assertFalse(rules.hides(channel))
        rules.setKind(UploaderKind.AMATEUR, true)
        assertTrue(rules.hides(unverified))

        // A file or a backup that names all four hides three as well.
        val all = UploaderKind.entries.joinToString(",", """{"kinds":[""", "]}") { "\"$it\"" }
        val dir = folder.newFolder("b")
        File(dir, "hide-rules").mkdirs()
        File(dir, "hide-rules/rules.json").writeText(all)
        assertEquals(3, HideRules(dir).state.value.kinds.size)
        assertEquals(3, rules.apply { importJson(all) }.state.value.kinds.size)
        val m = HideMatcher(HideState(kinds = UploaderKind.entries.toSet()))
        assertEquals(3, listOf(verified, unverified, pornstar, channel).count(m::hides))
    }

    @Test fun kindsAreKept() {
        val rules = HideRules(folder.root)
        rules.setKind(UploaderKind.CHANNEL, true)
        rules.add(Kind.WORD, "snow")
        rules.setOn(false)
        rules.setWatched(true)
        rules.flush()
        val again = HideRules(folder.root)
        assertEquals(setOf(UploaderKind.CHANNEL), again.state.value.kinds)
        assertTrue(again.hides(channel))
        assertFalse(again.hides(pornstar))
    }

    @Test fun filesAndBackupsFromBeforeTheKinds() {
        val old = """{"on":true,"rules":[{"kind":"WORD","text":"snow"}],"watched":true}"""
        File(folder.root, "hide-rules").mkdirs()
        File(folder.root, "hide-rules/rules.json").writeText(old)
        val rules = HideRules(folder.root)
        assertEquals(listOf("snow"), rules.state.value.rules.map { it.text })
        assertTrue(rules.state.value.watched)
        assertEquals(emptySet<UploaderKind>(), rules.state.value.kinds)
        rules.setKind(UploaderKind.PORNSTAR, true)
        rules.importJson(old)
        assertEquals("An old backup says nothing about them.", setOf(UploaderKind.PORNSTAR), rules.state.value.kinds)
    }

    @Test fun membersOfTheCommunityAreNoAmateurs() {
        val m = HideMatcher(HideState(rules = listOf(HideRule(Kind.UPLOADER, "Bob", "/users/bob")), kinds = setOf(UploaderKind.AMATEUR, UploaderKind.CHANNEL)))
        fun who(name: String, type: UploaderType) = UploaderRef(name, "/users/$name", type)
        assertFalse(m.hidesPerson(who("ann", UploaderType.USER)))
        assertTrue(m.hidesPerson(who("bob", UploaderType.USER)))
        assertTrue(m.hidesPerson(who("cid", UploaderType.MODEL)))
        assertTrue(m.hidesPerson(who("dan", UploaderType.CHANNEL)))
    }

    @Test fun shortsSayWhoMadeThem() {
        fun short(path: String?, verified: Boolean) = Short(1, "k", "A walk", null, emptyList(), null, null, null, false, -1, "Fox", path, null, emptyList(), uploaderVerified = verified)
        assertEquals(UploaderKind.VERIFIED_AMATEUR, UploaderKind.of(short("/model/fox", true).uploader()))
        assertEquals(UploaderKind.AMATEUR, UploaderKind.of(short("/model/fox", false).uploader()))
        assertEquals(UploaderKind.PORNSTAR, UploaderKind.of(short("/pornstar/fox", true).uploader()))
        assertEquals(UploaderKind.CHANNEL, UploaderKind.of(short("/channels/fox", false).uploader()))
        assertNull(UploaderKind.of(short(null, true).uploader()))
    }

    @Test fun aListThatIsHiddenAsAWholeEnds() = runBlocking {
        val rules = HideRules(folder.root).apply { setKind(UploaderKind.CHANNEL, true) }
        val last = HideRules.MAX_HIDDEN_PAGES
        val all = rules.patient { Page(listOf(channel, channel), it, it + 1) }
        for (page in 1 until last) assertEquals(page + 1, all(page).nextPage)
        assertNull(all(last).nextPage)
        assertEquals("Loaded again from the start.", 2, all(1).nextPage)
        // One video in between, and the list goes on.
        val some = rules.patient { Page(if (it == 5) listOf(channel, pornstar) else listOf(channel), it, it + 1) }
        for (page in 1..last + 4) assertEquals(page + 1, some(page).nextPage)
        assertNull(some(last + 5).nextPage)
        rules.setKind(UploaderKind.CHANNEL, false)
        for (page in 1..last + 5) assertEquals(page + 1, all(page).nextPage)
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
