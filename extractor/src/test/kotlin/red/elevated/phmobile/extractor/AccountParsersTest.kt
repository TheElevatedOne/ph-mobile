package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.parser.CommentResponseParser
import red.elevated.phmobile.extractor.parser.ActionResponseParser
import red.elevated.phmobile.extractor.parser.ChannelsDirectoryParser
import red.elevated.phmobile.extractor.parser.GetMediaParser
import red.elevated.phmobile.extractor.parser.LogoutLinkParser
import red.elevated.phmobile.extractor.parser.PlaylistActionParser
import red.elevated.phmobile.extractor.parser.PlaylistVideosJsonParser
import red.elevated.phmobile.extractor.parser.PlaylistsParser
import red.elevated.phmobile.extractor.parser.RateParser
import red.elevated.phmobile.extractor.parser.VideoListParser
import red.elevated.phmobile.extractor.parser.VideoPageParser
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountParsersTest {
    @Test
    fun playlistsPageIgnoresHeaderDropdown() {
        val lists = PlaylistsParser.parse(Fixtures.doc("playlists.html"))
        val p = lists.single { it.id == 830384942L }
        assertEquals("playlist", p.title)
        assertEquals(2, p.videoCount)
        assertTrue(p.isPrivate)
        assertTrue(p.thumbnailUrl!!.startsWith("https://"))
        // #playListHeaderSection (site-wide dropdown) entries must not appear
        val headerIds = Fixtures.doc("playlists.html").select("#playListHeaderSection li[id^=playlist_]").map { it.id().removePrefix("playlist_").toLong() }
        assertTrue(headerIds.isNotEmpty())
        assertTrue(lists.none { it.id in headerIds })
    }

    @Test
    fun playlistPage() {
        val p = VideoListParser.parse(Fixtures.doc("playlist.html"), "playlist", 1)
        assertEquals(2, p.items.size)
        assertNull(p.nextPage)
    }

    @Test
    fun playlistCreateAndAdd() {
        val p = PlaylistActionParser.created(Fixtures.text("playlist_create.json"))
        assertEquals(830384942L, p.id)
        assertEquals("playlist", p.title)
        assertEquals(1, p.videoCount)
        assertTrue(p.isPrivate)
        assertEquals(2, ActionResponseParser.watchLater(Fixtures.text("playlist_add.json")))
    }

    @Test
    fun watchLaterJson() {
        val p = PlaylistVideosJsonParser.parse(Fixtures.text("watchlater_list.json"), 1)
        assertTrue(p.items.isNotEmpty())
        assertNull(p.nextPage)
        val v = p.items.first()
        assertEquals("f28303b3fbbc9", v.viewKey)
        assertEquals(450, v.durationSeconds)
    }

    @Test
    fun getMediaIsProgressiveMp4() {
        val s = GetMediaParser.parse(Fixtures.text("get_media.json"))
        assertTrue(s.isNotEmpty())
        assertTrue(s.all { it.format == StreamFormat.MP4 && it.url.contains(".mp4") })
        assertEquals(s.sortedByDescending { it.height }, s)
        // this capture was a vertical clip: 240 wide, 426 high → quality label is the short side
        assertEquals(240, s.last().height)
    }

    @Test
    fun rate() {
        val r = RateParser.parse(Fixtures.text("video_rate.json"))
        assertEquals(814, r.likes)
        assertEquals(0, r.dislikes)
        assertEquals("Thanks!", r.message)
    }

    @Test
    fun channelsDirectory() {
        val p = ChannelsDirectoryParser.parse(Fixtures.doc("channels_directory.html"), 1)
        assertEquals(36, p.items.size)
        assertEquals("/channels/brazzers", p.items.first().path)
        assertEquals(1, p.items.first().rank)
    }

    @Test
    fun recommended() {
        val p = VideoListParser.parse(Fixtures.doc("recommended.html"), "recommended", 1)
        assertTrue(p.items.size >= 15)
        assertEquals(2, p.nextPage)
    }

    @Test
    fun verticalVideoFromDimensions() {
        val html = Fixtures.text("video_vertical.html")
        val v = VideoPageParser.parse(Jsoup.parse(html, "https://www.pornhub.com/"), html)
        // isVertical is null on this page; dimensions (1080x1920) decide
        assertTrue(v.isVertical)
        assertEquals(1080, v.width)
        assertEquals(1920, v.height)
        assertNotNull(v.progressiveSource)
        assertTrue(v.progressiveSource!!.contains("/video/get_media"))
    }

    @Test
    fun sortedComments() {
        val c = VideoPageParser.parseComments(Fixtures.doc("comments_show.html"))
        assertEquals(6, c.size)
        assertTrue(c.all { it.message.isNotBlank() })
    }

    @Test
    fun commentActions() {
        val c = VideoPageParser.parseComments(Fixtures.doc("comments_show.html")).first()
        assertEquals("76ed94ad-8f8e-4eec-b47b-6b8a030a7738", c.id)
        assertTrue(c.rateUrl!!.startsWith("/api/v1/comment/76ed94ad-8f8e-4eec-b47b-6b8a030a7738/rate?token="))
        assertTrue(c.replyUrl!!.startsWith("/api/v1/comment/add?id=830622258&type=Video&parent=76ed94ad-"))
        assertEquals("830622258", c.itemId)
        assertNull(c.withoutLinks().rateUrl)
    }

    @Test
    fun userProfileHeader() {
        // A /users/<name> page (here the account's own favourites page) has no h1: the name is in .profileUserName.
        val ch = red.elevated.phmobile.extractor.parser.ChannelParser.parse(Fixtures.doc("favorites.html"), "/users/testuser", 1)
        assertEquals("testuser", ch.name)
        assertEquals(0L, ch.subscriberCount)
        assertTrue(ch.videos!!.items.isNotEmpty())
    }

    @Test
    fun capturedProfiles() {
        // 2026-12-16 captures: a model, a pornstar, a channel and another user's profile.
        val model = red.elevated.phmobile.extractor.parser.ChannelParser.parse(Fixtures.doc("model_videos.html"), "/model/x", 1)
        assertTrue(model.facts.any { it.startsWith("Gender:") })
        assertNotNull(model.about)
        assertTrue(model.videos!!.items.isNotEmpty())
        val star = red.elevated.phmobile.extractor.parser.ChannelParser.parse(Fixtures.doc("pornstar_videos_upload.html"), "/pornstar/x", 1)
        assertTrue(star.facts.any { it.startsWith("Height:") })
        assertFalse(star.about!!.startsWith("About"))
        val channel = red.elevated.phmobile.extractor.parser.ChannelParser.parse(Fixtures.doc("channel_videos_vi.html"), "/channels/x", 1)
        assertNotNull(channel.about)
        val user = red.elevated.phmobile.extractor.parser.ChannelParser.parse(Fixtures.doc("user_profile.html"), "/users/x", 1)
        assertEquals("testuser", user.name) // profile names are redacted to testuser
        assertNotNull(user.subscription)
    }

    @Test
    fun capturedProfileTabs() {
        val P = red.elevated.phmobile.extractor.parser.ProfileParsers
        assertTrue(P.subscriptions(Fixtures.doc("user_subscriptions.html")).size > 10)
        val stars = P.subscriptions(Fixtures.doc("user_pornstar_subscriptions.html"))
        assertTrue(stars.isNotEmpty() && stars.all { it.path.startsWith("/pornstar/") || it.path.startsWith("/model/") })
        val chans = P.subscriptions(Fixtures.doc("user_channel_subscriptions.html"))
        assertTrue(chans.isNotEmpty() && chans.all { it.path.startsWith("/channels/") && it.imageUrl != null })
        assertTrue(P.achievements(Fixtures.doc("model_achievements.html")).any { it.title.isNotBlank() })
        val stream = P.stream(Fixtures.doc("pornstar_stream.html"))
        assertTrue(stream.size > 5 && stream.any { it.videos.isNotEmpty() } && stream.all { it.text.isNotBlank() })
        assertTrue(red.elevated.phmobile.extractor.parser.GifListParser.parse(Fixtures.doc("model_gifs.html"), "g", 1).items.isNotEmpty())
        assertTrue(red.elevated.phmobile.extractor.parser.GifListParser.parse(Fixtures.doc("pornstar_gifs_video.html"), "g", 1).items.size > 20)
        assertTrue(red.elevated.phmobile.extractor.parser.PlaylistsParser.parse(Fixtures.doc("user_playlists.html")).isNotEmpty())
    }

    @Test
    fun capturedCommentForm() {
        val doc = Fixtures.doc("video_comments.html")
        val v = VideoPageParser.parse(doc, Fixtures.text("video_comments.html"))
        assertTrue(v.commentAddUrl!!.startsWith("/api/v1/comment/add?id="))
        assertTrue(v.comments.isNotEmpty() && v.comments.all { it.rateUrl != null && it.replyUrl != null })
    }

    @Test
    fun commentPosted() {
        val ok = """{"status":"PASS","statusMessage":"Your comment has been posted.","id":"12dacb58-500b-4ecd-86f2-69a18219741f","parentId":"","comment":"yeee","deleteLink":"\/api\/v1\/comment\/12dacb58-500b-4ecd-86f2-69a18219741f\/delete?token=T","voteUp":"\/api\/v1\/comment\/12dacb58-500b-4ecd-86f2-69a18219741f\/rate?token=T"}"""
        val c = CommentResponseParser.parse(ok, "yeee", "23166902")
        assertEquals("12dacb58-500b-4ecd-86f2-69a18219741f", c.id)
        assertEquals("/api/v1/comment/12dacb58-500b-4ecd-86f2-69a18219741f/delete?token=T", c.deleteUrl)
        // A reply is echoed with id 0 and no links.
        val reply = CommentResponseParser.parse("""{"status":"PASS","id":0,"parentId":0,"comment":"sure","deleteLink":""}""", "sure", "1")
        assertNull(reply.id); assertNull(reply.deleteUrl)
        val err = runCatching { CommentResponseParser.parse("""{"status":"FAIL","statusMessage":"You are posting comments too quickly."}""", "x", "1") }
        assertEquals("You are posting comments too quickly.", err.exceptionOrNull()?.message)
    }

    @Test
    fun logoutLink() {
        val link = LogoutLinkParser.parse(Fixtures.doc("home.html"))
        assertNotNull(link)
        assertTrue(link!!.startsWith("/user/logout?"))
    }

    @Test
    fun mobileMarkupIsNotSupported() {
        // The mobile layout uses different item markup; the extractor forces desktop (platform=pc).
        val e = runCatching { VideoListParser.parse(Fixtures.doc("mobile_video_list.html"), "mobile", 1) }.exceptionOrNull()
        assertTrue(e is ExtractorException.ParseFailure)
    }
}
