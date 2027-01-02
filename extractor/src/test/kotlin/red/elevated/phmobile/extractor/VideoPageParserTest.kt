package red.elevated.phmobile.extractor

import org.junit.Assert.assertNull
import red.elevated.phmobile.extractor.model.VrFormat
import red.elevated.phmobile.extractor.model.ActionMark
import red.elevated.phmobile.extractor.model.CaptionTrack
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.parser.PageGuard
import red.elevated.phmobile.extractor.parser.VideoPageParser
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoPageParserTest {
    private fun parse(name: String) = Fixtures.text(name).let { VideoPageParser.parse(Jsoup.parse(it, "https://www.pornhub.com/"), it) }

    @Test
    fun theSpokenLanguage() {
        val html = Fixtures.text("video_channel.html")
        assertTrue(parse("video_channel.html").languages.isEmpty())
        val with = html.replaceFirst("""<div class="tagsWrapper">""", """<div class="langSpokenWrapper"><p>Language Spoken</p><a class="item" href="https://www.pornhub.com/language/spanish">spanish</a></div><div class="tagsWrapper">""")
        assertEquals(listOf("spanish"), VideoPageParser.parse(Jsoup.parse(with, "https://www.pornhub.com/"), with).languages.map { it.slug })
    }

    @Test
    fun closedCaptions() {
        val html = Fixtures.text("video_channel.html")
        assertNull(parse("video_channel.html").captions)
        val with = html.replace(""""video_duration":1903,""", """"video_duration":1903,"closedCaptionsFile":"\/video\/caption\/123?language_id=1&caption_type=0","captionType":0,""")
        assertEquals(CaptionTrack("/video/caption/123?language_id=1&caption_type=0", auto = false), VideoPageParser.parse(Jsoup.parse(with, "https://www.pornhub.com/"), with).captions)
    }

    @Test
    fun marksToJumpTo() {
        assertEquals(
            listOf(ActionMark("Kissing", 15), ActionMark("Talk: slow", 170), ActionMark("Dance", 402)),
            VideoPageParser.marks("Kissing:15,Dance:402,Talk: slow:170,Kissing:15,Late:900,:20,Odd", 723),
        )
        assertTrue(VideoPageParser.marks("", 723).isEmpty())
        assertTrue(parse("video_channel.html").marks.isEmpty())
    }

    @Test
    fun howAVrVideoWasFilmed() {
        val html = Fixtures.text("video_channel.html")
        fun of(props: String): VrFormat? = "<script>var vrProps = $props, isVr = 1;</script>".let { VideoPageParser.parse(Jsoup.parse(html + it, "https://www.pornhub.com/"), html.replace("vrProps", "x") + it).vr }
        assertEquals(VrFormat(180, VrFormat.Eyes.LEFT_RIGHT), of("""{"enabled":true,"projection":3,"stereoSrc":true,"stereoType":1}"""))
        assertEquals(VrFormat(360, VrFormat.Eyes.TOP_BOTTOM), of("""{"enabled":true,"projection":2,"stereoSrc":true,"stereoType":4}"""))
        assertEquals(VrFormat(180, VrFormat.Eyes.ONE), of("""{"enabled":1,"projection":1,"stereoSrc":false,"stereoType":0}"""))
        assertNull(of("""{"enabled":0}"""))
        assertNull(parse("video_channel.html").vr)
    }

    @Test
    fun channelVideo() {
        val v = parse("video_channel.html")
        assertEquals(492730915L, v.id)
        assertEquals("6accc083dcd86", v.viewKey)
        assertEquals("Hard asshole penetration for a teen", v.title)
        assertEquals(1903, v.durationSeconds)
        assertEquals(2_000L, v.views)
        assertEquals(12, v.likes)
        assertEquals(1, v.dislikes)
        assertEquals(92, v.ratingPercent)
        assertFalse(v.isFavourite)
        assertFalse(v.isVertical)
        assertEquals(1920, v.width)
        assertEquals(1080, v.height)
        assertEquals(UploaderType.CHANNEL, v.uploader?.type)
        assertTrue(v.categories.any { it.name == "Anal" && it.path == "/video?c=35" })
        assertTrue(v.tags.any { it.name == "anal penetration" })
        assertEquals(0, v.commentCount)
        assertTrue(v.related.isNotEmpty())
        assertTrue(v.recommended.isNotEmpty())
        assertNotNull(v.actionToken)
        assertTrue(v.uploaderAvatar!!.startsWith("https://ei.phncdn.com/"))
        val sub = v.subscription!!
        assertEquals(45221L, sub.id)
        assertFalse(sub.subscribed)
        assertTrue(sub.subscribeUrl.startsWith("/channel/subscribe_add_json?id=45221"))
    }

    @Test
    fun modelSubscriptionUsesUserEndpoint() {
        val v = parse("video_vertical.html")
        assertTrue(v.subscription!!.subscribeUrl.startsWith("/user/subscribe_add_json?"))
    }

    @Test
    fun streamsAreHlsSortedAndExpire() {
        val v = parse("video_channel.html")
        assertEquals(listOf(1080, 720, 480, 240), v.streams.map { it.height })
        assertTrue(v.streams.all { it.format == StreamFormat.HLS && it.url.contains("master.m3u8") })
        assertEquals(720, v.streams.single { it.isDefault }.height)
        // e = page time + 3600
        assertEquals(1794860699L, v.streamsExpireAt)
    }

    @Test
    fun seekThumbnails() {
        val s = parse("video_channel.html").seekThumbnails!!
        assertEquals(9, s.intervalSeconds)
        assertEquals(5, s.columns)
        assertEquals(5, s.rows)
        assertEquals(160, s.frameWidth)
        assertTrue(s.sprites.size > 1)
    }

    @Test
    fun pornstarsAndComments() {
        val v = parse("video_with_pornstars.html")
        assertEquals("Futanari Petite Facial - Ava Amira & Lexi Lore", v.title)
        assertTrue(v.pornstars.isNotEmpty())
        assertTrue(v.pornstars.all { it.path.startsWith("/pornstar/") || it.path.startsWith("/model/") })
        assertTrue(v.comments.isNotEmpty())
        val c = v.comments.first()
        assertEquals("IvyHearttttttttt", c.author)
        assertEquals("early morning and im ready to come", c.message)
        assertEquals(2, c.votes)
        assertEquals("2026-08-20T19:38:43+00:00", v.uploadDate)
    }

    @Test
    fun premiumPageIsPaidContent() {
        val html = Fixtures.text("video_channel.html").replace("\"isPremium\":0", "\"isPremium\":1")
        val e = runCatching { VideoPageParser.parse(Jsoup.parse(html), html) }.exceptionOrNull()
        assertTrue(e is ExtractorException.PaidContent)
    }

    /** What Texas and other states get instead of every page. */
    @Test
    fun letterAboutAgeVerification() {
        fun check(body: String) = runCatching { PageGuard.checkDocument(Jsoup.parse("<body>$body</body>"), requireLogin = false, hadLoginCookie = false) }.exceptionOrNull()
        val letter = """<a class="button-notice" href="#">Notice to Users</a><p>Dear user,</p>"""
        assertTrue(check(letter) is ExtractorException.GeoBlocked)
        assertNull(check("""$letter<ul class="videoList"><li data-video-vkey="1"></li></ul>"""))
    }

    @Test
    fun geoBlockedPage() {
        val html = Fixtures.text("video_channel.html")
            .replace("\"video_unavailable_country\":\"false\"", "\"video_unavailable_country\":\"true\"")
        val e = runCatching { VideoPageParser.parse(Jsoup.parse(html), html) }.exceptionOrNull()
        assertTrue(e is ExtractorException.GeoBlocked)
    }

    @Test
    fun missingFlashvarsIsParseFailure() {
        val html = Fixtures.text("categories.html")
        val e = runCatching { VideoPageParser.parse(Jsoup.parse(html), html) }.exceptionOrNull()
        assertTrue(e is ExtractorException.ParseFailure)
    }
}
