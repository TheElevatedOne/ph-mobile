package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.parser.VideoItemParser
import red.elevated.phmobile.extractor.parser.VideoListParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoListParserTest {
    private fun parse(name: String, page: Int = 1) = VideoListParser.parse(Fixtures.doc(name), name, page)

    @Test
    fun categoryPage() {
        val p = parse("video_list_category.html")
        assertEquals(30, p.items.size)
        assertEquals(2, p.nextPage)
        val first = p.items.first()
        val ads = Fixtures.doc("video_list_category.html").select("#videoCategory li.js_promoItem").size
        assertTrue(ads > 0)
        assertEquals(ads, p.filtered) // li.js_promoItem ad slots inside #videoCategory
        assertTrue(p.items.all { it.title.isNotBlank() && it.thumbnailUrl!!.startsWith("https://") })
        // An item from the capture with known values:
        val known = p.items.single { it.viewKey == "6884d9ad1ebb4" }
        assertTrue(known.durationSeconds!! > 0)
        assertTrue(known.views!! > 0)
        assertTrue(known.previewUrl!!.contains("180P_225K_") && known.previewUrl!!.contains(".webm"))
        assertTrue(p.items.mapNotNull { it.uploader }.any { it.type == UploaderType.MODEL && it.verified })
    }

    @Test
    fun theTickIsFoundWhereverTheCardHasIt() {
        for (name in listOf("home.html", "search.html", "recommended.html", "video_with_pornstars.html")) {
            val cards = Fixtures.doc(name).select(VideoItemParser.ITEM_SELECTOR)
            val ticked = cards.filter { it.selectFirst(VideoItemParser.VERIFIED) != null }.mapTo(HashSet()) { it.attr("data-video-vkey") }
            assertTrue(name, ticked.isNotEmpty())
            val verified = cards.mapNotNull(VideoItemParser::parse).filter { it.uploader?.verified == true }.mapTo(HashSet()) { it.viewKey }
            assertTrue("$name: ${ticked.size} with a tick, found ${verified.size}", ticked == verified)
        }
    }

    @Test
    fun headerDropdownsAreIgnored() {
        // #hottestMenuSection / #recommMenuSection hold 2 items each; they must not leak into results.
        val p = parse("video_list_category.html")
        val doc = Fixtures.doc("video_list_category.html")
        val dropdownKeys = doc.select("#hottestMenuSection li[data-video-vkey], #recommMenuSection li[data-video-vkey]")
            .map { it.attr("data-video-vkey") }.toSet()
        assertTrue(dropdownKeys.isNotEmpty())
        val resultKeys = doc.select("#videoCategory li[data-video-vkey]").map { it.attr("data-video-vkey") }.toSet()
        assertTrue(p.items.all { it.viewKey in resultKeys })
    }

    @Test
    fun homeFeed() {
        val p = parse("home.html")
        assertTrue(p.items.size >= 50)
        assertEquals(2, p.nextPage)
    }

    @Test
    fun pagedListKnowsNextPage() {
        val p = parse("video_list_paged.html", page = 3)
        assertEquals(4, p.nextPage)
        assertTrue(p.items.size > 30)
    }

    @Test
    fun searchDropsAdsAndPremium() {
        val p = parse("search.html")
        val doc = Fixtures.doc("search.html")
        val ads = doc.select("#videoSearchResult li.js_promoItem").size
        assertTrue(ads > 0)
        assertEquals(ads, p.filtered)
        assertEquals(2, p.nextPage)
        // Premium items live in #bottomVideos next to an ad; they must never reach the results.
        val premiumKeys = doc.select("li[data-video-vkey]:has(i.premiumIcon)").map { it.attr("data-video-vkey") }
        assertEquals(3, premiumKeys.size)
        assertTrue(p.items.none { it.viewKey in premiumKeys })
        val bottom = VideoListParser.parseItems(doc.selectFirst("#bottomVideos")!!)
        assertTrue(bottom.first.none { it.viewKey in premiumKeys })
        assertEquals(3 + doc.select("#bottomVideos li.js_promoItem").size, bottom.second) // premium + ads
    }

    @Test
    fun otherContainers() {
        assertTrue(parse("video_incategories.html").items.size >= 30)
        assertEquals(36, parse("channel_videos.html").items.size)
        assertTrue(parse("pornstar_videos.html").items.size >= 40)
        val fav = parse("favorites.html")
        assertEquals(4, fav.items.size)
        assertNull(fav.nextPage)
        assertEquals(4, parse("liked_videos.html").items.size)
    }

    @Test
    fun missingContainerIsParseFailure() {
        val e = runCatching { VideoListParser.parse(Fixtures.doc("categories.html"), "x", 1) }.exceptionOrNull()
        assertNotNull(e)
        assertTrue(e is ExtractorException.ParseFailure)
    }
}
