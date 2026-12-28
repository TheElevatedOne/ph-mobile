package red.elevated.phmobile.extractor

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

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

    @Test fun userProfile() {
        assertEquals(SiteLink.Uploader("/users/someone", "someone"), p("https://www.pornhub.com/users/someone/videos"))
    }

    @Test fun ignored() {
        assertNull(p("https://www.example.com/view_video.php?viewkey=abc123def"))
        assertNull(p("https://notpornhub.com/view_video.php?viewkey=abc123def"))
        assertNull(p("not a url"))
    }
}
