package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.parser.AlbumListParser
import red.elevated.phmobile.extractor.parser.AlbumPageParser
import red.elevated.phmobile.extractor.parser.GifListParser
import red.elevated.phmobile.extractor.parser.GifPageParser
import red.elevated.phmobile.extractor.parser.MediaRateParser
import red.elevated.phmobile.extractor.parser.PhotoGridParser
import red.elevated.phmobile.extractor.parser.PhotoPageParser
import red.elevated.phmobile.extractor.parser.ShortsParser
import red.elevated.phmobile.extractor.model.StreamFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaParsersTest {
    @Test
    fun gifList() {
        val p = GifListParser.parse(Fixtures.doc("gifs_list.html"), "gifs", 1)
        assertEquals(33, p.items.size)
        val first = p.items.first()
        assertEquals(55374931L, first.id)
        assertEquals("deppp", first.title)
        assertTrue(first.mp4Url!!.contains("55374931a.mp4"))
        assertTrue(first.webmUrl!!.contains(".webm"))
        assertTrue(first.posterUrl!!.endsWith(".jpg"))
        assertEquals(2, p.nextPage)
    }

    @Test
    fun gifSearch() {
        val p = GifListParser.parse(Fixtures.doc("gifs_search.html"), "gif search", 1)
        assertTrue(p.items.size > 20)
        assertTrue(p.items.all { it.mp4Url != null })
        assertEquals(2, p.nextPage)
    }

    @Test
    fun gifPage() {
        val f = Fixtures.text("gif.html")
        val g = GifPageParser.parse(Fixtures.doc("gif.html"), f)
        assertEquals(55374991L, g.id)
        assertEquals("cummouth", g.title)
        assertTrue(g.mp4Url!!.contains("55374991a.mp4"))
        assertEquals(48, g.likes)
        assertEquals(5, g.dislikes)
        assertEquals(91, g.ratingPercent)
        assertEquals(15_061L, g.views)
        assertEquals("/view_video.php?viewkey=ph6144cf54c4f34", g.sourceVideo?.path)
        assertEquals("16:25", g.sourceTimestamp)
        assertEquals(listOf("pov", "sri lanka sex lk", "deepthroat"), g.tags.map { it.path })
        assertEquals("deepthroat", g.tags.last().name)
        assertEquals("djohn2020", g.creator?.name)
        assertFalse(g.isFavourite)
        assertTrue(g.voteUrl!!.startsWith("/api/v1/gif/55374991/rate?token="))
        assertTrue(g.favouriteUrl!!.startsWith("/api/v1/gif/55374991/favourite?token="))
        assertTrue(g.related.size > 5)
    }

    @Test
    fun albumsMobileLayout() {
        val p = AlbumListParser.parse(Fixtures.doc("albums_search.html"), "albums", 1)
        assertEquals(36, p.items.size)
        assertTrue(p.items.all { it.title.isNotEmpty() && it.coverUrl != null })
        assertTrue(p.items.any { it.photoCount != null && it.ratingPercent != null })
        assertEquals(2, p.nextPage)
        val p2 = AlbumListParser.parse(Fixtures.doc("albums_page2.html"), "albums", 2)
        assertEquals(36, p2.items.size)
        assertEquals(3, p2.nextPage)
        // The site repeats some albums across pages (seen in the capture); the lists still differ.
        assertTrue(p.items.map { it.id } != p2.items.map { it.id })
    }

    @Test
    fun album() {
        val a = AlbumPageParser.parse(Fixtures.doc("album.html"), 74885811L, 1)
        assertEquals("Watch me", a.title)
        assertEquals("Libidoru", a.owner?.name)
        assertEquals("/model/libidoru", a.owner?.path)
        assertEquals(6, a.photos.items.size)
        assertEquals(829248171L, a.photos.items.first().id)
        assertTrue(a.photos.items.first().imageUrl!!.contains("original_829248171"))
        assertNull(a.photos.nextPage)
        assertEquals(14_006L, a.views)
    }

    @Test
    fun photo() {
        val p = PhotoPageParser.parse(Fixtures.doc("photo.html"), Fixtures.text("photo.html"))
        assertEquals(830707451L, p.id)
        assertEquals(74885811L, p.albumId)
        assertEquals("Watch me", p.albumTitle)
        assertEquals(830707121L, p.previousId)
        assertEquals(840482521L, p.nextId)
        assertTrue(p.imageUrl!!.contains("original_830707451"))
        assertEquals(7, p.likes)
        assertEquals(1, p.dislikes)
        assertEquals(88, p.ratingPercent)
        assertEquals(1_681L, p.views)
        assertFalse(p.isFavourite)
        assertTrue(p.favouriteUrl!!.contains("/photo/830707451/favourite"))
        assertTrue(p.removeFavouriteUrl!!.contains("/remove_favourite"))
        assertEquals("Libidoru", p.owner?.name)
    }

    @Test
    fun favouritePhotos() {
        val p = PhotoGridParser.parse(Fixtures.doc("photo_favorites.html"), 1)
        assertEquals(4, p.items.size)
        assertEquals(681417245L, p.items.first().id)
        assertEquals(100, p.items.first().ratingPercent)
        assertEquals(403L, p.items.first().views)
    }

    @Test
    fun rateAndFavouriteResponses() {
        val r = MediaRateParser.parse(Fixtures.text("gif_rate.json"))
        assertEquals(48, r.likes)
        assertEquals(0, r.dislikes)
        assertEquals(7, MediaRateParser.parse(Fixtures.text("photo_rate.json")).likes)
        assertNull(MediaRateParser.favourite(Fixtures.text("photo_favourite.json")))
        assertEquals(true, MediaRateParser.favourite("""{"toggle":1}"""))
    }

    @Test
    fun shortsPage() {
        val html = Fixtures.text("shorties.html")
        assertEquals(4221175786L, ShortsParser.seed(html))
        assertEquals(10, ShortsParser.offset(html))
        // The page's own first batch.
        val first = ShortsParser.embedded(html)
        assertEquals(5, first.size) // the fixture keeps 5 of the page's 10
        assertTrue(first.all { it.streams.isNotEmpty() && it.viewKey.isNotEmpty() })
        assertNotNull(Fixtures.doc("shorties.html").selectFirst("#shorties[data-token]"))
    }

    @Test
    fun shortsTagFeed() {
        val p = ShortsParser.parse(Fixtures.text("shorties_tag.json"), 0, null)
        assertEquals(48, p.offset)
        assertNotNull(p.seed)
        assertTrue(p.items.size in 10..24)
        val s = p.items.first()
        assertTrue(p.items.any { it.uploaderId != null })
        assertEquals(470030505L, s.videoId)
        assertEquals("6847be53c2cb4", s.viewKey)
        assertEquals(565, s.likes)
        assertEquals(26, s.dislikes)
        assertEquals(-1, s.userVote)
        assertEquals("Sunny Ass", s.uploaderName)
        assertEquals("/model/sunny-ass", s.uploaderPath)
        assertTrue(s.streams.isNotEmpty() && s.streams.all { it.format == StreamFormat.HLS })
        assertTrue(s.tags.any { it.slug == "blonde" && it.type == "category" })
    }

    @Test
    fun shortsMainFeedShape() {
        // The main feed answers {videos: […], offset, seed} (shorties bundle: `e.videos`, `i.offset`, `i.seed`).
        val p = ShortsParser.parse("""{"seed":5,"offset":20,"videos":[{"videoId":1,"vkey":"abc","videoTitle":"t","type":"video"},{"type":"ad"}]}""", 10, null)
        assertEquals(1, p.items.size)
        assertEquals(20, p.offset)
        assertEquals(5L, p.seed)
    }

    @Test
    fun shortsStartAtTheAction() {
        fun start(extra: String) = ShortsParser.parse(
            """{"videos":[{"videoId":1,"vkey":"abc","videoTitle":"t","type":"video","intro":true,"trackingTimeWatched":{"video_duration":794}$extra}]}""", 0, null,
        ).items.single().startMs
        // The site's own point wins (minus the 3.05 s intro, as its player does).
        assertEquals(96_000L - 3_050, start(""","pre_seek_time":96,"hottest_point_timestamp":101,"imageUrl":"https://x/rs:fill:360:640/vts:612?h=1""""))
        assertEquals(101_000L, start(""","pre_seek_time":0,"hottest_point_timestamp":101"""))
        // No point given: the poster's frame.
        assertEquals(612_000L, start(""","pre_seek_time":0,"hottest_point_timestamp":0,"imageUrl":"https://x/rs:fill:360:640/vts:612?h=1""""))
        // Nothing: just past the intro.
        assertEquals(3_050L, start(""","pre_seek_time":0"""))
        val s = ShortsParser.parse("""{"videos":[{"videoId":1,"vkey":"a","type":"video","intro":true}]}""", 0, null).items.single()
        assertEquals(3_050L, s.introMs)
    }

    @Test
    fun shortClipsPlayFromTheStart() {
        val s = ShortsParser.parse(
            """{"videos":[{"videoId":1,"vkey":"a","type":"video","intro":false,"trackingTimeWatched":{"video_duration":30},"imageUrl":"https://x/vts:12"}]}""", 0, null,
        ).items.single()
        assertEquals(0L, s.startMs)
    }
}
