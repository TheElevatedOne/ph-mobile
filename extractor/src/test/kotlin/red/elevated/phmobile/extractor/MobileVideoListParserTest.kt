package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.parser.MobileVideoListParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileVideoListParserTest {
    private fun page(name: String, p: Int = 1) = MobileVideoListParser.parse(Fixtures.doc(name), name, p)

    @Test fun mainListsUseTheLargeThumbnails() {
        for (n in listOf("mobile_home.html", "mobile_video_list.html", "mobile_video_paged.html", "mobile_search.html",
            "mobile_channel_videos.html", "mobile_pornstar_videos.html")) {
            val pg = page(n)
            assertTrue("$n: ${pg.items.size} items", pg.items.size >= 20)
            assertTrue(n, pg.items.all { it.thumbnailUrl?.startsWith("https://") == true })
            // Most items carry the 480×270 rendition (a few older videos use the CDN's other URL style).
            assertTrue(n, pg.items.any { it.thumbnailUrl!!.contains("rs:fit:480:270") })
            assertTrue(n, pg.items.all { it.title.isNotBlank() && it.viewKey.isNotBlank() })
            assertEquals(n, pg.items.size, pg.items.map { it.viewKey }.distinct().size)
        }
    }

    @Test fun fieldsAndPaging() {
        val pg = page("mobile_video_paged.html", 2)
        assertEquals("next", 3, pg.nextPage)
        val v = pg.items.firstOrNull { it.uploader != null && it.views != null }
        assertNotNull("item with uploader and views", v)
        assertNotNull("duration", v!!.durationSeconds)
        assertNotNull("preview", v.previewUrl)
        assertTrue("uploader path", v.uploader!!.path!!.startsWith("/"))
        assertEquals("search next", 2, page("mobile_search.html").nextPage)
    }

    @Test fun subscriptionFeed() {
        val pg = page("mobile_subscriptions.html")
        assertTrue("${pg.items.size} items", pg.items.size >= 5)
        assertTrue(pg.items.any { it.uploader?.path != null })
    }
}
