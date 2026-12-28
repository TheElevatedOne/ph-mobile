package red.elevated.phmobile.preview

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.extractor.DesktopLists
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary

class PreviewAddressesTest {
    private var now = 1_798_456_000_000L
    private var uploaderAsked = 0
    private val addresses = PreviewAddresses({ now }) { by ->
        assertEquals("/model/one", by.path)
        assertTrue("the desktop page", currentCoroutineContext()[DesktopLists] != null)
        uploaderAsked++
        listOf(video("gone", signed("gone2", now + 3_600_000)))
    }
    private fun video(key: String, preview: String?) = VideoSummary(1, key, "Sunset", null, preview, 60, null, null)
    private fun signed(name: String, end: Long) = "https://ew.example/$name.webm?validfrom=1&validto=${end / 1000}&rate=77k&hash=abc"

    @Test fun readsWhenAnAddressEnds() {
        assertEquals(1_798_459_278_000L, PreviewAddresses.endOf("https://ew.example/a.webm?validfrom=1798452078&validto=1798459278&rate=77k&ipa=1&hash=x%3D"))
        assertEquals(1_798_458_800_000L, PreviewAddresses.endOf("https://kw.example/a.webm?hdnea=st=1798452000~exp=1798458800~hdl=-1~hmac=ab12"))
        assertEquals(1_798_458_800_000L, PreviewAddresses.endOf("https://kw.example/a.webm?hdnea=st%3D1798452000~exp%3D1798458800~hmac%3Dab12"))
        assertNull(PreviewAddresses.endOf("https://kw.example/a.webm"))
        assertFalse("without a time it is taken as it is", addresses.hasEnded("https://kw.example/a.webm"))
        assertTrue(addresses.hasEnded(signed("a", now - 1000)))
        assertFalse(addresses.hasEnded(signed("a", now + 60_000)))
    }

    /** A list that was open too long: the page is asked for once, for all of its videos. */
    @Test fun anEndedAddressIsRenewedOncePerPage() = runBlocking {
        val old = listOf("a", "b", "c").map { video(it, signed(it, now + 1000)) }
        var asked = 0
        addresses.learn(old) { asked++; delay(20); old.map { video(it.viewKey, signed(it.viewKey + "2", now + 3_600_000)) } }
        assertEquals(old[0].previewUrl, addresses.of(old[0]))
        now += 2_000_000
        val new = old.map { v -> async { addresses.renew(v, v.previewUrl!!) } }.awaitAll()
        assertEquals(listOf("a2", "b2", "c2"), new.map { it!!.substringAfterLast('/').substringBefore('.') })
        assertEquals(1, asked)
        assertEquals("the card still has the old one", new[1], addresses.of(old[1]))
    }

    @Test fun aListWithoutTheVideoIsNotAskedOverAndOver() = runBlocking {
        val v = video("a", signed("a", now - 1000))
        var asked = 0
        addresses.learn(listOf(v)) { asked++; listOf(video("other", signed("other", now + 3_600_000))) }
        repeat(3) { assertNull(addresses.renew(v, v.previewUrl!!)) }
        assertEquals(1, asked)
        now += 61_000
        assertNull(addresses.renew(v, v.previewUrl!!))
        assertEquals(2, asked)
    }

    /** Home shows other videos every time, so a video of it is often not there any more. */
    @Test fun aVideoThatLeftTheListIsLookedUpAtItsUploader() = runBlocking {
        val v = video("gone", signed("gone", now - 1000)).copy(uploader = UploaderRef("One", "/model/one", UploaderType.MODEL))
        var asked = 0
        addresses.learn(listOf(v)) { asked++; assertTrue(currentCoroutineContext()[DesktopLists] != null); listOf(video("other", signed("other", now + 3_600_000))) }
        assertTrue(addresses.renew(v, v.previewUrl!!)!!.contains("/gone2."))
        assertTrue(addresses.renew(v, v.previewUrl!!)!!.contains("/gone2."))
        assertEquals(1, asked)
        assertEquals(1, uploaderAsked)
    }

    /** The phone page of a second list can bring an address that ended long ago. */
    @Test fun anOlderAddressDoesNotReplaceANewerOne() {
        val good = video("a", signed("good", now + 3_600_000))
        addresses.learn(listOf(good)) { emptyList() }
        addresses.learn(listOf(video("a", signed("old", now - 5_000)))) { emptyList() }
        assertEquals(good.previewUrl, addresses.of(good))
    }

    /** With a clock that is hours ahead even a new address seems to have ended. It is taken all the same, and the site isn't asked every time. */
    @Test fun aWrongClockDoesNotStopPreviews() = runBlocking {
        val v = video("a", signed("a", now - 9_000_000))
        var asked = 0
        addresses.learn(listOf(v)) { asked++; listOf(video("a", signed("a$asked", now - 5_000_000))) }
        assertTrue(addresses.renew(v, v.previewUrl!!)!!.contains("/a1."))
        assertTrue(addresses.renew(v, v.previewUrl!!)!!.contains("/a1."))
        assertEquals(1, asked)
    }

    @Test fun whatNoListBroughtStaysAsItIs() = runBlocking {
        val v = video("a", "https://kw.example/a.webm")
        assertEquals(v.previewUrl, addresses.of(v))
        assertNull(addresses.of(video("b", null)))
        assertNull(addresses.renew(v, v.previewUrl!!))
        addresses.learn(listOf(video("a", signed("a3", now + 3_600_000)))) { emptyList() }
        assertTrue("another list has a newer one", addresses.of(v)!!.contains("a3"))
        addresses.clear()
        assertEquals(v.previewUrl, addresses.of(v))
    }
}
