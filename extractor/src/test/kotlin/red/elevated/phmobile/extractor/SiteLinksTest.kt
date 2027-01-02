package red.elevated.phmobile.extractor

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.SiteSection

class SiteLinksTest {
    private fun p(u: String) = SiteLinks.parse(u)

    @Test fun videos() {
        assertEquals(SiteLink.Video("ph5f1a2b3c4d5e6"), p("https://www.pornhub.com/view_video.php?viewkey=ph5f1a2b3c4d5e6&pkey=1"))
        assertEquals(SiteLink.Video("abc123def"), p("http://de.pornhub.com/view_video.php?viewkey=abc123def"))
        assertEquals(SiteLink.Video("abc123def", 130), p("https://www.pornhub.com/view_video.php?viewkey=abc123def&t=130"))
        assertEquals(SiteLink.Video("abc123def"), p("https://www.pornhub.com/view_video.php?viewkey=abc123def&t=later"))
        assertEquals(SiteLink.Video("abc123def"), p("https://m.pornhub.com/embed/abc123def"))
        assertEquals(SiteLink.Short("67a0b1c2d3e4f"), p("https://www.pornhub.com/shorties/67a0b1c2d3e4f"))
        assertEquals(SiteLink.Video("p6a0b1c2d3e4f"), p("https://www.pornhub.com/view_clip.php?viewkey=p6a0b1c2d3e4f"))
        assertNull(p("https://www.pornhub.com/shorties/tag"))
        assertNull(p("https://www.pornhub.com/view_video.php"))
    }

    @Test fun media() {
        assertEquals(SiteLink.Gif(12345), p("https://www.pornhub.com/gif/12345"))
        assertEquals(SiteLink.Album(678), p("https://www.pornhub.com/album/678"))
        assertEquals(SiteLink.Photo(91011), p("https://fr.pornhub.com/photo/91011"))
        assertEquals(SiteLink.Playlist(4242), p("https://www.pornhub.com/playlist/4242"))
        assertNull(p("https://www.pornhub.com/gif/notanumber"))
    }

    @Test fun pages() {
        assertEquals(SiteLink.Uploader("/channels/some-studio", "Some Studio"), p("https://www.pornhub.com/channels/some-studio/videos?o=mr"))
        assertEquals(SiteLink.Uploader("/model/jane-doe", "Jane Doe"), p("https://www.pornhub.com/model/jane-doe"))
        assertEquals(SiteLink.Uploader("/pornstar/jane-doe", "Jane Doe"), p("https://www.pornhub.com/pornstar/jane-doe/videos"))
        assertEquals(SiteLink.Category("/categories/big-tits", "Big Tits"), p("https://www.pornhub.com/categories/big-tits"))
        assertEquals(SiteLink.Category("/video?c=13", "Category"), p("https://www.pornhub.com/video?c=13"))
        assertEquals(SiteLink.Home, p("https://www.pornhub.com/"))
    }

    @Test fun searches() {
        assertEquals(SiteLink.Search("red head"), p("https://www.pornhub.com/video/search?search=red+head"))
        assertEquals(SiteLink.GifSearch("kiss"), p("https://www.pornhub.com/gifs/search?search=kiss"))
        assertEquals(SiteLink.PhotoSearch("beach"), p("https://www.pornhub.com/albums/female-straight-uncategorized?search=beach"))
        assertNull(p("https://www.pornhub.com/video/search"))
    }

    /** The kinds of address on the site's sitemap page. */
    @Test fun listsOfVideos() {
        assertEquals(SiteLink.Videos("/video?o=mv&t=m"), p("https://www.pornhub.com/video?t=m&o=mv&page=3"))
        assertEquals(SiteLink.Videos("/video"), p("https://www.pornhub.com/video"))
        assertEquals(SiteLink.Videos("/gay/video?p=homemade"), p("https://www.pornhub.com/gay/video?p=homemade"))
        assertEquals(SiteLink.Videos("/hd?o=tr"), p("https://www.pornhub.com/hd?o=tr"))
        assertEquals(SiteLink.Videos("/described-video"), p("https://www.pornhub.com/described-video"))
        assertEquals(SiteLink.Videos("/language/czech"), p("https://www.pornhub.com/language/czech"))
        assertEquals(SiteLink.Videos("/transgender?o=lg"), p("https://www.pornhub.com/transgender?o=lg"))
        assertEquals(SiteLink.Category("/video?c=13&o=tr&t=w", "Category"), p("https://www.pornhub.com/video?c=13&o=tr&t=w"))
        assertEquals(SiteLink.Category("/gay/video?c=40", "Category"), p("https://www.pornhub.com/gay/video?c=40"))
        assertEquals(SiteLink.Category("/categories/big-tits?o=mv", "Big Tits"), p("https://www.pornhub.com/categories/big-tits?o=mv&x=1"))
        assertNull(p("https://www.pornhub.com/language/klingon"))
        assertNull(p("https://www.pornhub.com/video/incategories/a/b"))
    }

    @Test fun directories() {
        assertEquals(SiteLink.Section(SiteSection.CATEGORIES), p("https://www.pornhub.com/categories?o=al"))
        assertEquals(SiteLink.Section(SiteSection.PORNSTARS), p("https://www.pornhub.com/pornstars?l=b"))
        assertEquals(SiteLink.Section(SiteSection.CHANNELS, Segment.GAY), p("https://www.pornhub.com/gay/channels?o=rk"))
        assertEquals(SiteLink.Section(SiteSection.PLAYLISTS, Segment.TRANS), p("https://www.pornhub.com/transgender/playlists?o=mv"))
        assertEquals(SiteLink.Section(SiteSection.GIFS, Segment.SAPPHIC), p("https://www.pornhub.com/lesbian/gifs"))
        assertEquals(SiteLink.Section(SiteSection.PHOTOS), p("https://www.pornhub.com/albums/female-straight?o=mv"))
        assertEquals(SiteLink.Section(SiteSection.SHORTS), p("https://www.pornhub.com/shorties"))
    }

    @Test fun partsOfTheSite() {
        assertEquals(SiteLink.Section(SiteSection.HOME, Segment.GAY), p("https://www.pornhub.com/gayporn"))
        assertEquals(SiteLink.Section(SiteSection.HOME, Segment.SAPPHIC), p("https://www.pornhub.com/lesbian"))
        assertEquals(SiteLink.Section(SiteSection.HOME, Segment.TRANS), p("https://www.pornhub.com/transgender"))
        assertEquals(SiteLink.Search("red head", Segment.GAY), p("https://www.pornhub.com/gay/video/search?search=red+head"))
        assertEquals(SiteLink.Short("67a0b1c2d3e4f"), p("https://www.pornhub.com/gay/shorties/67a0b1c2d3e4f"))
    }

    @Test fun places() {
        assertEquals(SiteLink.Place(SitePlace.RANDOM_VIDEO), p("https://www.pornhub.com/video/random"))
        assertEquals(SiteLink.Place(SitePlace.CLIPS), p("https://www.pornhub.com/clips"))
        assertEquals(SiteLink.Place(SitePlace.COMMUNITY), p("https://www.pornhub.com/community"))
        assertEquals(SiteLink.Place(SitePlace.CONTESTS), p("https://www.pornhub.com/contest_hub"))
        assertEquals(SiteLink.Place(SitePlace.HALL_OF_FAME), p("https://www.pornhub.com/contest_hub/hall-of-fame"))
        assertEquals(SiteLink.Home, p("https://www.pornhub.com/recommended"))
        listOf("contest_hub/viewers_choice", "user/search", "user/discover", "gifgenerator", "upload", "settings", "information/terms").forEach { assertNull(it, p("https://www.pornhub.com/$it")) }
    }

    @Test fun userProfile() {
        assertEquals(SiteLink.Uploader("/users/someone", "someone"), p("https://www.pornhub.com/users/someone/videos"))
    }

    @Test fun ignored() {
        assertNull(p("https://www.example.com/view_video.php?viewkey=abc123def"))
        assertNull(p("https://notpornhub.com/view_video.php?viewkey=abc123def"))
        assertNull(p("not a url"))
    }
}
