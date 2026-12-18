package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.parser.MobileVideoListParser
import red.elevated.phmobile.extractor.parser.PlaylistDirectoryParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicPlaylistsTest {
    @Test fun directoryCards() {
        for (n in listOf("playlists_directory.html", "playlists_weekly.html", "playlists_toprated.html", "playlists_gay.html")) {
            val p = PlaylistDirectoryParser.parse(Fixtures.doc(n), 1)
            assertEquals(n, 36, p.items.size)
            assertTrue(n, p.items.all { it.id > 0 && it.title.isNotBlank() && it.thumbnailUrl != null })
            assertEquals(n, 2, p.nextPage)
        }
        val first = PlaylistDirectoryParser.parse(Fixtures.doc("playlists_directory.html"), 1).items.first()
        assertEquals("Top 50 Most Viewed Videos", first.title)
        assertEquals(40, first.videoCount)
        assertNotNull(first.views)
        assertTrue(first.performers.isNotEmpty())
    }

    @Test fun favouritesPage() {
        val p = PlaylistDirectoryParser.parse(Fixtures.doc("playlists_favorites.html"), 1, "favourite playlists")
        assertEquals(1, p.items.size)
    }

    @Test fun favouritedPlaylistsAreNotOwn() {
        // The live Playlists page has a "Favorite Playlists" section (ul#favPlaylistSection, seen in a capture).
        val html = Fixtures.text("playlists.html").replaceFirst("</body>",
            """<ul class="videos row-3-thumbs user-playlist feedSize" id="favPlaylistSection"><li id="playlist_999"><div class="thumbnail-info-wrapper"><span class="title"><a href="/playlist/999">Later</a></span></div></li></ul></body>""")
        val own = red.elevated.phmobile.extractor.parser.PlaylistsParser.parse(org.jsoup.Jsoup.parse(html))
        assertTrue(own.none { it.id == 999L })
        assertTrue(own.isNotEmpty())
    }

    @Test fun playlistToken() {
        val html = Fixtures.text("playlist_public.html")
        assertNotNull(PlaylistDirectoryParser.token(org.jsoup.Jsoup.parse(html), html))
    }

    @Test fun segmentHomePagesParse() {
        for (n in listOf("gay_home.html", "lesbian_home.html", "trans_home.html", "gay_recommended.html")) {
            assertTrue(n, MobileVideoListParser.parse(Fixtures.doc(n), n, 1).items.size >= 20)
        }
        assertEquals("gay", Segment.GAY.orientation)
        assertEquals("straight", Segment.SAPPHIC.orientation)
    }
}
