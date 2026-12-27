package red.elevated.phmobile.data

import org.junit.Assert.assertEquals
import org.junit.Test
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary

class NewVideosTest {
    private fun page(vararg keys: String) = keys.map { video(it) }
    private fun video(key: String, by: String? = null) = VideoSummary(null, key, key, null, null, null, null, by?.let { UploaderRef(it, null, UploaderType.CHANNEL) })
    private fun SeenVideos.keys(page: List<VideoSummary>) = newOn(page).map { it.viewKey }

    @Test fun whatIsAboveTheLastSeenVideoIsNew() {
        val state = SeenVideos(listOf("c", "b", "a"))
        assertEquals(listOf("e", "d"), state.keys(page("e", "d", "c", "b")))
        assertEquals(emptyList<String>(), state.keys(page("c", "b", "a")))
    }

    @Test fun aDeletedVideoMakesNothingNew() {
        // "c" was the newest and is gone; what moved up is old.
        assertEquals(emptyList<String>(), SeenVideos(listOf("c", "b", "a")).keys(page("b", "a", "older")))
        assertEquals(listOf("d"), SeenVideos(listOf("c", "b", "a")).keys(page("d", "b", "a", "older")))
    }

    @Test fun afterALongTimeTheWholePageIsNew() {
        assertEquals(3, SeenVideos(listOf("a")).newOn(page("x", "y", "z")).size)
    }

    @Test fun namesOnceAndNotTooMany() {
        val videos = listOf(video("1", "Fox"), video("2", "Fox"), video("3"), video("4", " "), video("5", "Owl"))
        assertEquals(listOf("Fox", "Owl") to 0, uploaders(videos))
        assertEquals(listOf("Fox", "Owl", "Cat") to 2, uploaders(videos + video("6", "Cat") + video("7", "Dog") + video("8", "Elk")))
    }
}
