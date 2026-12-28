package red.elevated.phmobile.playback

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.Subscription
import red.elevated.phmobile.extractor.model.VideoDetail

class OpenVideoTest {
    @Test fun aWrongClockDoesNotMakeAFreshAddressOld() {
        val now = 1_800_000_000L
        assertEquals(now + 3_500, PlaybackController.expiry(now + 3_500, now))
        assertEquals("the phone is a day ahead", now + 3_600, PlaybackController.expiry(now - 86_400, now))
        assertEquals("or a day behind", now + 3_600, PlaybackController.expiry(now + 86_400, now))
        assertNull(PlaybackController.expiry(null, now))
    }

    @Test fun aSavedPageHoldsNoSecrets() {
        val comment = Comment("somebody", null, null, "hello", 1, rateUrl = "/rate?token=SECRET", replyUrl = "/reply?token=SECRET", deleteUrl = "/delete?token=SECRET")
        val page = VideoDetail(
            id = 1, viewKey = "ph1", title = "Title", durationSeconds = 60, views = null, likes = null, dislikes = null, addedText = null, uploadDate = null,
            thumbnailUrl = null, uploader = null, categories = emptyList(), tags = emptyList(), pornstars = emptyList(),
            streams = listOf(StreamVariant(StreamFormat.HLS, 720, 1280, "https://cdn.example/master.m3u8?h=SECRET", true)), streamsExpireAt = 5, isVertical = false, width = 1280, height = 720,
            seekThumbnails = null, isFavourite = true, commentCount = 1, comments = listOf(comment), related = emptyList(), recommended = emptyList(), actionToken = "SECRET",
            subscription = Subscription(7, true, "/subscribe?token=SECRET", "/unsubscribe?token=SECRET"), commentAddUrl = "/add?token=SECRET", clipSource = ClipSource(1, "Title", 60, false, 0.0, "SECRET"),
        )
        val saved = Json.encodeToString(VideoDetail.serializer(), page.withoutSecrets())
        assertFalse(saved, "SECRET" in saved)
        val again = Json.decodeFromString(VideoDetail.serializer(), saved)
        assertEquals("hello", again.comments.single().message)
        assertTrue(again.isFavourite && again.subscription?.subscribed == true)
    }
}
