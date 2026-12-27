package red.elevated.phmobile.extractor

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import red.elevated.phmobile.extractor.model.AgeRange
import red.elevated.phmobile.extractor.model.ChatMessage
import red.elevated.phmobile.extractor.model.ChatThread
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.CommunityFilters
import red.elevated.phmobile.extractor.model.Contest
import red.elevated.phmobile.extractor.model.ContestEntry
import red.elevated.phmobile.extractor.model.Conversation
import red.elevated.phmobile.extractor.model.FeedItem
import red.elevated.phmobile.extractor.model.FeedSection
import red.elevated.phmobile.extractor.model.HallOfFame
import red.elevated.phmobile.extractor.model.Inbox
import red.elevated.phmobile.extractor.model.MemberFilters
import red.elevated.phmobile.extractor.model.MemberList
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.SiteNotification
import red.elevated.phmobile.extractor.parser.ChatParser
import red.elevated.phmobile.extractor.parser.CommentResponseParser
import red.elevated.phmobile.extractor.parser.ContestParser
import red.elevated.phmobile.extractor.parser.FeedParser
import red.elevated.phmobile.extractor.parser.InlineJson
import red.elevated.phmobile.extractor.parser.MembersParser
import red.elevated.phmobile.extractor.parser.NotificationsParser
import red.elevated.phmobile.extractor.parser.PlaylistEditResponseParser
import red.elevated.phmobile.extractor.parser.Text
import red.elevated.phmobile.extractor.parser.obj
import red.elevated.phmobile.extractor.parser.str

/** The site's community: feeds, posts, members, messages, notifications and contests. */
interface CommunityApi {
    /** What the people and channels the account follows did. */
    suspend fun feed(section: FeedSection = FeedSection.ALL, page: Int = 1): Page<FeedItem> = unsupported("Community")

    /** What everybody did. */
    suspend fun community(filters: CommunityFilters = CommunityFilters(), page: Int = 1): Page<FeedItem> = unsupported("Community")

    /** One member's stream; empty when it is private. */
    suspend fun memberFeed(profilePath: String, page: Int = 1): Page<FeedItem> = unsupported("Community")

    suspend fun rateFeedItem(item: FeedItem, up: Boolean): Unit = unsupported("Community")
    suspend fun commentOnFeedItem(item: FeedItem, text: String): Comment = unsupported("Community")

    /** Writes [text] on the account's own stream. */
    suspend fun writePost(username: String, title: String, text: String): Unit = unsupported("Community")

    /** Puts a video on the account's own stream. */
    suspend fun shareToStream(username: String, videoId: Long, caption: String): Unit = unsupported("Community")

    /** Takes an own entry off the stream. */
    suspend fun deleteFeedItem(item: FeedItem): Unit = unsupported("Community")

    suspend fun searchMembers(filters: MemberFilters, page: Int = 1): Page<ProfileCard> = unsupported("Community")
    suspend fun memberList(list: MemberList, page: Int = 1): Page<ProfileCard> = unsupported("Community")

    suspend fun inbox(offset: Int = 0): Inbox = unsupported("Messages")
    suspend fun messageRequests(): List<Conversation> = unsupported("Messages")
    suspend fun chat(with: Conversation): ChatThread = unsupported("Messages")
    suspend fun olderMessages(thread: ChatThread): ChatThread = unsupported("Messages")

    /** Sends [text] and gives the messages that came with the answer. */
    suspend fun sendMessage(thread: ChatThread, text: String): List<ChatMessage> = unsupported("Messages")
    suspend fun deleteConversation(conversation: Conversation): Unit = unsupported("Messages")
    suspend fun muteNotices(conversation: Conversation, muted: Boolean): Unit = unsupported("Messages")
    suspend fun answerRequest(request: Conversation, answer: RequestAnswer): Unit = unsupported("Messages")

    /** Nobody hears of it; undone in the account settings. */
    suspend fun blockMember(userId: Long, blocked: Boolean = true): Unit = unsupported("Community")

    suspend fun notifications(offset: Int = 0): List<SiteNotification> = unsupported("Notifications")
    suspend fun markNotificationsRead(): Unit = unsupported("Notifications")

    suspend fun contests(): List<Contest> = unsupported("Contests")
    suspend fun contestEntries(contest: Contest, page: Int = 1): Page<ContestEntry> = unsupported("Contests")
    suspend fun hallOfFame(): HallOfFame = unsupported("Contests")
}

enum class RequestAnswer(internal val status: Int) { ACCEPT(1), DELETE(2), BLOCK(3) }

internal class SiteCommunity(private val core: SiteCore) : CommunityApi {
    private val http get() = core.http
    private val base get() = core.base

    override suspend fun feed(section: FeedSection, page: Int): Page<FeedItem> =
        FeedParser.parse(core.fetchDoc("/feeds" + Query().add("section", section.param).page(page), "feed").first, page, cumulative = true)

    override suspend fun community(filters: CommunityFilters, page: Int): Page<FeedItem> {
        val q = Query().add("order", "recent".takeIf { filters.newest }).add("member", filters.members.param)
            .add("section", filters.section.param).add("content", filters.content.param).page(page)
        return FeedParser.parse(core.fetchDoc("/community$q", "community").first, page, cumulative = false)
    }

    override suspend fun memberFeed(profilePath: String, page: Int): Page<FeedItem> =
        FeedParser.parse(core.fetchDoc(profileRoot(profilePath) + "/stream" + Query().page(page), "stream").first, page, cumulative = true)

    override suspend fun rateFeedItem(item: FeedItem, up: Boolean) {
        val id = item.id ?: throw ExtractorException.ParseFailure("feed", "streamRate")
        val form = mapOf("current" to "0", "table" to item.table, "value" to if (up) "1" else "0", "token" to core.token())
        core.checked(http.postForm("$base/api/v1/stream/$id/rate", form, "$base/feeds"))
    }

    override suspend fun commentOnFeedItem(item: FeedItem, text: String): Comment {
        val url = item.commentUrl ?: throw ExtractorException.ParseFailure("feed", "streamCommentFrom")
        val r = core.checked(http.postForm(core.absolute(url), mapOf("comment" to text), "$base/feeds"))
        return CommentResponseParser.parse(r.body, text, item.id.orEmpty()).copy(type = Text.queryParam(url, "type"))
    }

    override suspend fun writePost(username: String, title: String, text: String) =
        submit(username, mapOf("table" to "stream_posts_users", "title" to title, "content" to text))

    override suspend fun shareToStream(username: String, videoId: Long, caption: String) =
        submit(username, mapOf("table" to "stream_posts_videos", "attachment" to "$videoId", "caption" to caption))

    private suspend fun submit(username: String, fields: Map<String, String>) {
        val page = "/users/${core.enc(username)}/stream"
        val (doc, _) = core.fetchDoc(page, "own stream")
        val form = doc.selectFirst("form#streamSubmit") ?: throw ExtractorException.ParseFailure("own stream", "form#streamSubmit")
        val own = form.select("input[type=hidden][name]").associate { it.attr("name") to it.attr("value") }
        val r = core.checked(http.postForm("$base/api/v1/user/${core.enc(username)}/stream_submit", own + fields, "$base$page"))
        // PASS, or BLOCKED / BANNED_WORDS.
        val status = runCatching { InlineJson.json.parseToJsonElement(r.body) }.getOrNull().obj()?.get("status").str()
        if (status != "PASS") throw ExtractorException.Refused(refusal(status))
    }

    override suspend fun deleteFeedItem(item: FeedItem) {
        val url = item.removeUrl ?: throw ExtractorException.ParseFailure("feed", "data-remove-item")
        core.checked(http.send("DELETE", core.absolute(url), null, "$base/feeds"))
    }

    override suspend fun searchMembers(filters: MemberFilters, page: Int): Page<ProfileCard> {
        val ages = filters.ages ?: AgeRange(0, 0)
        val q = Query().add("username", filters.name.trim()).add("gender", "${filters.gender.param}").add("orientation", "${filters.orientation.param}")
            .add("relation", "${filters.relation.param}").add("o", if (filters.newest) "newest" else "popular").add("age1", "${ages.from}").add("age2", "${ages.to}")
            .flag("online", filters.online).flag("verified", filters.verified).flag("avatar", filters.withPicture).flag("videos", filters.withVideos)
            .flag("photos", filters.withPhotos).flag("playlists", filters.withPlaylists).page(page)
        return MembersParser.parse(core.fetchDoc("/user/search$q", "member search").first, page)
    }

    override suspend fun memberList(list: MemberList, page: Int): Page<ProfileCard> =
        MembersParser.parse(core.fetchDoc(list.path + Query().page(page), "members").first, page)

    override suspend fun inbox(offset: Int): Inbox {
        if (offset > 0) {
            val r = http.postForm("$base/api/v1/chat/threads?offset=$offset&limit=${ChatParser.THREADS_PER_PAGE}", mapOf("token" to core.token(), "segment" to ""), "$base/chat/index")
            return ChatParser.more(core.checked(r).body)
        }
        val inbox = ChatParser.inbox(core.fetchDoc("/chat/index", "messages").second)
        return inbox.copy(requests = runCatching { ChatParser.requestCount(requestsBody()) }.getOrDefault(0))
    }

    private suspend fun requestsBody() = core.checked(http.get("$base/chat/getRequests", "$base/chat/index", xhr = true)).body

    override suspend fun messageRequests(): List<Conversation> = ChatParser.requests(requestsBody())

    override suspend fun chat(with: Conversation): ChatThread {
        val q = Query().add("is_video_notification", if (with.isVideoNotice) "1" else null).add("sender_type", with.senderType.takeIf { it > 0 }?.toString())
        val r = http.postForm("$base/api/v1/chat/${with.userId}/listings_for_user$q", mapOf("token" to core.token()), "$base/chat/index")
        return ChatParser.thread(core.checked(r).body, with, me = null)
    }

    override suspend fun olderMessages(thread: ChatThread): ChatThread {
        val first = thread.messages.firstOrNull()?.id ?: return thread.copy(hasOlder = false)
        val r = http.postForm("$base/api/v1/chat/${thread.conversation.userId}/listings_for_user_more/$first", mapOf("token" to core.token()), "$base/chat/index")
        val older = ChatParser.thread(core.checked(r).body, thread.conversation, me = null)
        return thread.copy(messages = (older.messages + thread.messages).distinctBy { it.id }, hasOlder = older.hasOlder)
    }

    override suspend fun sendMessage(thread: ChatThread, text: String): List<ChatMessage> {
        val last = thread.messages.lastOrNull()?.id ?: 0
        val form = mapOf("message" to text, "last_message_received" to "$last", "last_thread_message_sent" to "0", "last_thread_message_received" to "0", "threads_limit" to "1", "token" to core.token())
        val r = core.checked(http.postForm("$base/api/v1/chat/${thread.conversation.userId}/send", form, "$base/chat/index"))
        val status = InlineJson.json.parseToJsonElement(r.body).obj()?.get("status").str()
        if (status != "PASS") throw ExtractorException.Refused(refusal(status))
        return ChatParser.thread(r.body, thread.conversation, me = null).messages
    }

    override suspend fun deleteConversation(conversation: Conversation) {
        val token = core.token()
        val body = if (conversation.isVideoNotice) {
            buildJsonObject { put("user_id", conversation.userId); put("sender_type", conversation.senderType); put("token", token) }
        } else {
            buildJsonObject {
                put("users", JsonArray(listOf(buildJsonObject { put("id", conversation.userId); put("senderType", 0) }))); put("token", token)
            }
        }
        core.checked(http.postJson("$base/api/v1/chat/" + (if (conversation.isVideoNotice) "delete_notification" else "delete"), body.toString(), "$base/chat/index"))
    }

    override suspend fun muteNotices(conversation: Conversation, muted: Boolean) {
        // `is_muted` is the state it has now; the call turns it over.
        val body = buildJsonObject {
            put("is_muted", if (muted) 0 else 1); put("to_user", conversation.userId); put("sender_type", conversation.senderType); put("token", core.token())
        }
        val r = core.checked(http.postJson("$base/api/v1/chat/video_notification/toggle", body.toString(), "$base/chat/index"))
        PlaylistEditResponseParser.check(r.body, "Mute")
    }

    override suspend fun answerRequest(request: Conversation, answer: RequestAnswer) {
        val id = request.requestId ?: throw ExtractorException.ParseFailure("message requests", "id")
        val body = buildJsonObject { put("status", answer.status); put("requests", JsonArray(listOf(JsonPrimitive(id)))) }
        PlaylistEditResponseParser.check(core.checked(http.postJson("$base/chat/updateRequests", body.toString(), "$base/chat/index")).body, "Request")
    }

    override suspend fun blockMember(userId: Long, blocked: Boolean) {
        val q = Query().add("id", "$userId").add("block", if (blocked) "1" else "0").add("token", core.token())
        core.checked(http.get("$base/user/block$q", "$base/", xhr = true))
    }

    override suspend fun notifications(offset: Int): List<SiteNotification> {
        val q = Query().add("offset", "$offset").add("limit", "30").add("token", core.token())
        return NotificationsParser.parse(core.checked(http.get("$base/api/v1/stream/notifications_mini$q", "$base/", xhr = true)).body)
    }

    override suspend fun markNotificationsRead() {
        core.checked(http.postEmpty("$base/api/v1/stream/notifications_reset" + Query().add("token", core.token()), "$base/"))
    }

    override suspend fun contests(): List<Contest> = ContestParser.contests(core.fetchDoc("/contest_hub", "contests").first)

    override suspend fun contestEntries(contest: Contest, page: Int): Page<ContestEntry> =
        ContestParser.entries(core.fetchDoc("/contest_hub/viewers_choice" + Query().add("date", contest.date).page(page), "contest").first, page)

    override suspend fun hallOfFame(): HallOfFame = ContestParser.hallOfFame(core.fetchDoc("/contest_hub/hall-of-fame", "hall of fame").first)

    private fun Query.flag(name: String, on: Boolean) = add(name, if (on) "1" else null)

    private fun refusal(status: String?) = when (status) {
        "BLOCKED" -> Refusal.CANNOT_WRITE_TO_MEMBER
        "BANNED", "BANNED_WORDS" -> Refusal.BANNED_WORDS
        "INVALID" -> Refusal.BAD_CHARACTERS
        "LARGE" -> Refusal.TOO_LONG
        else -> Refusal.OTHER
    }
}

internal fun profileRoot(path: String): String =
    Regex("""^(?:https?://[^/]+)?(/(?:users|model|pornstar|channels)/[^/?#]+)""").find(path)?.groupValues?.get(1) ?: path.trimEnd('/')
