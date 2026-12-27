package red.elevated.phmobile.ui.screens.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import red.elevated.phmobile.extractor.model.ChatMessage
import red.elevated.phmobile.extractor.model.Conversation
import red.elevated.phmobile.extractor.model.MemberFilters
import red.elevated.phmobile.extractor.model.MemberGender
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class MessagesTest {
    private fun message(id: Long, at: String?, mine: Boolean = false, text: String = "$id") = ChatMessage(id, mine, text, at, null)
    private fun with(id: Long, at: String, notice: Boolean = false, unread: Int = 0) = Conversation(id, "Ann \"A\" & Co", null, "/users/ann", false, "hi", at, null, unread, isVideoNotice = notice, senderType = if (notice) 1 else 0)

    // ---- Addresses in a text ----

    private fun links(text: String) = findLinks(text).map { it.url }

    @Test fun addressesAreFound() {
        assertEquals(listOf("https://www.pornhub.com/view_video.php?viewkey=6abc&t=5"), links("Look: https://www.pornhub.com/view_video.php?viewkey=6abc&t=5."))
        assertEquals(listOf("https://www.example.org/a", "https://de.pornhub.com/users/ann"), links("www.example.org/a, de.pornhub.com/users/ann!"))
        assertEquals(listOf("https://example.org/a_(b)"), links("(https://example.org/a_(b))"))
        assertEquals(listOf("http://a.b/c"), links("\"http://a.b/c\""))
        assertEquals(emptyList<String>(), links("No address here. Just 3.14 and pornhub.com, https:// and www."))
        val text = "Two: https://a.bc/1 and https://a.bc/2…"
        assertEquals(listOf("https://a.bc/1", "https://a.bc/2"), findLinks(text).map { text.substring(it.start, it.end) })
    }

    @Test fun pagesOfTheCommunity() {
        assertEquals("community_messages", communityRoute("/chat/index"))
        assertEquals("community_fame", communityRoute("/contest_hub/hall-of-fame"))
        assertEquals("community_contests", communityRoute("/contest_hub/viewers_choice?date=2026-10"))
        assertEquals("community", communityRoute("/community?content=posts"))
        assertNull(communityRoute("/users/ann/stream/12"))
        assertNull(communityRoute("/view_video.php?viewkey=6abc"))
    }

    // ---- Conversations ----

    @Test fun theSitesClock() {
        assertEquals(Instant.parse("2026-12-25T06:26:21Z"), siteTime("2026-12-25 06:26:21"))
        assertNull(siteTime("2 days ago"))
        assertNull(siteTime(null))
        assertEquals("2026-12-25 06:26:21", siteStamp(Instant.parse("2026-12-25T06:26:21Z")))
    }

    @Test fun eachDayStandsAboveItsMessages() {
        val l = chatLines(listOf(message(1, "2026-12-24 22:30:00"), message(2, "2026-12-24 23:30:00", mine = true), message(3, "2026-12-25 08:00:00", mine = true), message(4, null, mine = true)), ZoneOffset.UTC)
        // Built from the bottom up.
        assertEquals(listOf("message/4", "message/3", "day/3", "message/2", "message/1", "day/1"), l.map { it.key })
        assertEquals(listOf(false, true, true, true), l.filterIsInstance<ChatLine.Message>().map { it.opens })
        // Half past eleven in the evening is the next day further east.
        val east = chatLines(listOf(message(1, "2026-12-24 22:30:00"), message(2, "2026-12-24 23:30:00")), ZoneId.of("Europe/Bratislava"))
        assertEquals(listOf("message/2", "day/2", "message/1", "day/1"), east.map { it.key })
    }

    @Test fun messagesComeOnceAndTheNewerWordingCounts() {
        val l = mergeMessages(listOf(message(5, null), message(6, null, text = "old")), listOf(message(6, null, text = "new"), message(7, null), message(4, null)))
        assertEquals(listOf("4", "5", "new", "7"), l.map { it.text })
    }

    @Test fun theInbox() {
        val old = listOf(with(1, "2026-12-25 10:00:00"), with(2, "2026-12-24 10:00:00"), with(3, "2026-12-20 10:00:00"), with(2, "2026-12-19 10:00:00", notice = true))
        // Person 4 wrote, and the conversation with 2 was deleted elsewhere. What came with a later page stays.
        val now = mergeInbox(old, listOf(with(4, "2026-12-26 10:00:00"), with(1, "2026-12-25 10:00:00", unread = 2), with(5, "2026-12-23 10:00:00")), first = true)
        assertEquals(listOf("person/4", "person/1", "person/5", "person/3", "notices/2/1"), now.map { it.key })
        assertEquals(2, now[1].unread)
        assertEquals(5, mergeInbox(old, listOf(with(1, "2026-12-25 10:00:00"), with(6, "2026-12-01 10:00:00")), first = false).size)
        val s = InboxState(listOf(with(1, "", unread = 2), with(2, "", notice = true, unread = 9), with(3, "", unread = 5).copy(muted = true)), requests = 3)
        assertEquals(5, s.unread)
        assertEquals(9, s.unread(notices = true))
    }

    @Test fun whatTravelsInARouteComesBack() {
        val c = with(7, "2026-12-25 10:00:00")
        assertEquals(c, decoded(Conversation.serializer(), json.encodeToString(Conversation.serializer(), c)))
        assertNull(decoded(Conversation.serializer(), ""))
        val q = MemberQuery(null, MemberFilters(name = "a/b?c", gender = MemberGender.COUPLE, online = true))
        assertEquals(q, decoded(MemberQuery.serializer(), json.encodeToString(MemberQuery.serializer(), q)))
        assertEquals(2, q.filters.inUse())
    }
}
