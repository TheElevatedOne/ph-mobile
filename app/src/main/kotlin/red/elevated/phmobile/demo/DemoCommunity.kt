package red.elevated.phmobile.demo

import red.elevated.phmobile.extractor.CommunityApi
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.Refusal
import red.elevated.phmobile.extractor.RequestAnswer
import red.elevated.phmobile.extractor.model.ChatMessage
import red.elevated.phmobile.extractor.model.ChatThread
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.CommunityContent
import red.elevated.phmobile.extractor.model.CommunityFilters
import red.elevated.phmobile.extractor.model.Contest
import red.elevated.phmobile.extractor.model.ContestEntry
import red.elevated.phmobile.extractor.model.Conversation
import red.elevated.phmobile.extractor.model.FeedAlbum
import red.elevated.phmobile.extractor.model.FeedItem
import red.elevated.phmobile.extractor.model.FeedItemKind
import red.elevated.phmobile.extractor.model.FeedSection
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.HallOfFame
import red.elevated.phmobile.extractor.model.HallOfFamer
import red.elevated.phmobile.extractor.model.Inbox
import red.elevated.phmobile.extractor.model.LinkRef
import red.elevated.phmobile.extractor.model.MemberFilters
import red.elevated.phmobile.extractor.model.MemberList
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.SiteNotification
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Demo data for the community. What one does is kept until the app is closed: posts, votes, comments, messages. */
internal class DemoCommunity(private val data: DemoData) : CommunityApi {
    private val me = ProfileCard("demo_user", "/users/demo_user", null)

    // ---- Feeds ----

    /** The user's own entries, newest first. One is there from the start, so that it can be deleted. */
    private val written = CopyOnWriteArrayList(listOf(
        FeedItem(FeedItemKind.POST, "stream_posts_users", "899999", me, "", "3 hours ago", "/users/demo_user/stream/899999", "First snow\n\nIt snowed all night, and the harbor is white this morning.", votes = 4, commentUrl = "/demo", removeUrl = "/demo"),
    ))
    private val changed = ConcurrentHashMap<String, FeedItem>()
    private val removed = ConcurrentHashMap.newKeySet<String>()

    private val long = "We spent the whole weekend at the harbor and it was worth every minute. The light in the evening is hard to describe: first everything turns orange, " +
        "then the lamps along the pier come on one after the other.\n\nThe new series starts on Friday. It has twelve parts, and each of them was filmed in another season. " +
        "Tell me which place you would like to see next, I read every comment.\n\nThe first part is here: https://www.pornhub.com/view_video.php?viewkey=demo21\nMore about the camera: https://example.org/camera"
    private val advertisement = "New pictures every day! Follow my page and don't miss anything: https://example.org/pictures"

    /** One entry of every kind, and again from the start with other people. [by]: all of them are from one member. */
    private fun entry(n: Int, by: ProfileCard?, seed: Int): FeedItem {
        val kind = n % KINDS
        val round = n / KINDS + seed
        val author = by ?: data.member(if (kind in 2..6) 40 + round else round * 3 + kind)
        val at = if (n == 0) "1 hour ago" else if (n < 20) "${n + 1} hours ago" else "${n / 12} days ago"
        fun item(kind: FeedItemKind, table: String, action: String) = FeedItem(kind, table, "${seed * 1000 + n}", author, action, at, path = "${author.path}/stream/${seed * 1000 + n}")
        fun video(i: Int) = data.video(n * 5 + i, 40 + seed)
        val item = when (kind) {
            0 -> item(FeedItemKind.VIDEOS, "stream_videos", "uploaded 1 new video!").copy(videos = listOf(video(0)), votes = 128 - n, commentUrl = "/demo", comments = talk(n))
            1 -> item(FeedItemKind.POST, "stream_posts_users", "").copy(text = long, votes = 41, commentUrl = "/demo", comments = talk(n + 1))
            in 2..6 -> item(FeedItemKind.POST, "stream_posts_users", "").copy(text = advertisement, votes = 0, commentUrl = "/demo")
            7 -> (7000L + round).let { album ->
                val photos = (0 until 8).map { PhotoSummary(album * 100 + it, data.thumb(it + album.toInt()), 90, 400L + it) }
                item(FeedItemKind.PHOTOS, "stream_albums", "uploaded 14 new photos").copy(album = FeedAlbum(album, "${data.words[round % data.words.size]} album", photos, 14), votes = 17, commentUrl = "/demo")
            }
            8 -> item(FeedItemKind.VIDEOS, "stream_videos", "uploaded 6 new videos!").copy(videos = (0 until 6).map(::video), votes = 56, commentUrl = "/demo")
            9 -> item(FeedItemKind.ACHIEVEMENT, "stream_achievements", "gained a new achievement: \"5 year old account\"").copy(votes = 145, commentUrl = "/demo", comments = talk(n + 2))
            10 -> item(FeedItemKind.SUBSCRIPTIONS, "stream_subscriptions", "subscribed to 5 members").copy(people = (0 until 5).map { data.member(n + 60 + it) })
            11 -> (0 until 4).map(::video).let { l ->
                val same = "What a view! I would like to see more of this place."
                item(FeedItemKind.COMMENTS, "stream_comments", "commented on 4 videos").copy(videos = l, remarks = mapOf(l[0].viewKey to same, l[1].viewKey to same, l[2].viewKey to same, l[3].viewKey to "The music fits well."))
            }
            12 -> item(FeedItemKind.PLAYLIST, "stream_playlists", "created a new playlist").copy(playlist = LinkRef("${data.words[(round + 2) % data.words.size]} evenings", "/playlist/${2 + round % 2}"), votes = 3)
            else -> item(FeedItemKind.GIFS, "stream_gifs", "uploaded 5 new GIFs").copy(gifs = (0 until 5).map { GifSummary(5000L + n + it, "${data.words[(n + it) % data.words.size]} loop #${n + it + 1}", data.thumb(n + it), "asset:///demo.mp4", null) }, votes = 9)
        }
        return if (by == me) item.copy(removeUrl = "/demo") else item
    }

    private fun talk(n: Int) = (0 until 1 + n % 3).map { i ->
        val m = data.member(n + i + 20)
        Comment(m.name, m.path, if (i == 0) "1 hour ago" else "${i + 1} hours ago", listOf("Congratulations!", "I like the second one most. Where was it?", "Thank you for sharing this.")[(n + i) % 3], i * 2, "comment-$n-$i", "/demo", type = "streamComments")
    }

    private fun id(i: FeedItem) = "${i.table}/${i.id}"
    private fun shown(l: List<FeedItem>) = l.filter { id(it) !in removed }.map { changed[id(it)] ?: it }

    private fun entries(page: Int, seed: Int, by: ProfileCard? = null, wanted: (FeedItem) -> Boolean = { true }): Page<FeedItem> {
        val all = ((page - 1) * KINDS until page * KINDS).map { entry(it, by, seed) }.filter(wanted)
        return Page(shown(if (page == 1 && (seed == 0 || by == me)) written + all else all), page, if (page < 4) page + 1 else null)
    }

    override suspend fun feed(section: FeedSection, page: Int): Page<FeedItem> = data.slow().let {
        val kind = when (section) {
            FeedSection.ALL -> null
            FeedSection.VIDEOS, FeedSection.PEOPLE_VIDEOS, FeedSection.CHANNEL_VIDEOS -> FeedItemKind.VIDEOS
            FeedSection.PHOTOS -> FeedItemKind.PHOTOS
            FeedSection.PLAYLISTS -> FeedItemKind.PLAYLIST
            FeedSection.POSTS -> FeedItemKind.POST
            FeedSection.COMMENTS -> FeedItemKind.COMMENTS
            // Shows what an empty list looks like.
            FeedSection.FAVOURITES -> return Page(emptyList(), 1, null)
        }
        entries(page, 0) { kind == null || it.kind == kind }
    }

    override suspend fun community(filters: CommunityFilters, page: Int): Page<FeedItem> = data.slow().let {
        entries(page, 5 + filters.section.ordinal + filters.members.ordinal * 4 + (if (filters.newest) 20 else 0)) { i ->
            when (filters.content) {
                CommunityContent.ALL -> true
                CommunityContent.VIDEOS -> i.kind == FeedItemKind.VIDEOS
                CommunityContent.PHOTOS -> i.kind == FeedItemKind.PHOTOS
                CommunityContent.PLAYLISTS -> i.kind == FeedItemKind.PLAYLIST
                CommunityContent.POSTS -> i.kind == FeedItemKind.POST
            }
        }
    }

    /** The stream of "Member 4" is private. */
    override suspend fun memberFeed(profilePath: String, page: Int): Page<FeedItem> = data.slow().let {
        val who = profilePath.trimEnd('/').substringAfterLast('/')
        if (who == "member3") return Page(emptyList(), 1, null)
        val by = if (profilePath == me.path) me else who.removePrefix("member").toIntOrNull()?.takeIf { who.startsWith("member") }?.let(data::member) ?: ProfileCard(who, profilePath, data.thumb(who.length))
        entries(page, 60, by)
    }

    override suspend fun rateFeedItem(item: FeedItem, up: Boolean) {
        data.slow()
        changed[id(item)] = (changed[id(item)] ?: item).let { it.copy(votes = (it.votes ?: 0) + if (up) 1 else -1) }
    }

    override suspend fun commentOnFeedItem(item: FeedItem, text: String): Comment {
        data.slow()
        refuse(text)
        val c = Comment("You", null, "now", text, 0, id = "demo-${System.nanoTime()}", rateUrl = "/demo", deleteUrl = "/demo", type = "streamComments")
        changed[id(item)] = (changed[id(item)] ?: item).let { it.copy(comments = listOf(c) + it.comments) }
        return c
    }

    /** A text with the word "refuse" in it is refused, as the site does it with words it doesn't allow. */
    private fun refuse(text: String) { if ("refuse" in text.lowercase()) throw ExtractorException.Refused(Refusal.BANNED_WORDS) }

    override suspend fun writePost(username: String, title: String, text: String) {
        data.slow()
        refuse("$title $text")
        val id = "${900_000 + written.size}"
        written.add(0, FeedItem(FeedItemKind.POST, "stream_posts_users", id, me, "", "just now", "/users/demo_user/stream/$id", "$title\n\n$text", votes = 0, commentUrl = "/demo", removeUrl = "/demo"))
    }

    override suspend fun shareToStream(username: String, videoId: Long, caption: String) {
        data.slow()
        val id = "${900_000 + written.size}"
        val video = data.video((videoId - 1000).toInt().coerceAtLeast(0))
        written.add(0, FeedItem(FeedItemKind.VIDEOS, "stream_posts_videos", id, me, "shared a video", "just now", "/users/demo_user/stream/$id", caption.ifBlank { null }, listOf(video), votes = 0, commentUrl = "/demo", removeUrl = "/demo"))
    }

    override suspend fun deleteFeedItem(item: FeedItem) { data.slow(); removed += id(item) }

    // ---- Members ----

    override suspend fun searchMembers(filters: MemberFilters, page: Int): Page<ProfileCard> = data.slow().let {
        val step = 1 + listOf(filters.online, filters.verified, filters.withPicture, filters.withVideos, filters.withPhotos, filters.withPlaylists).count { it } + filters.gender.ordinal
        val all = (0 until 150).map { data.member(if (filters.newest) 149 - it else it) }.filterIndexed { i, _ -> i % step == 0 }.filter { filters.name.lowercase() in it.name.lowercase() }
        Page(all.drop((page - 1) * 30).take(30), page, if (all.size > page * 30) page + 1 else null)
    }

    override suspend fun memberList(list: MemberList, page: Int): Page<ProfileCard> = data.slow().let {
        Page((0 until 30).map { data.member((page - 1) * 30 + it + 200 * (list.ordinal + 1)) }, page, if (page < 3) page + 1 else null)
    }

    // ---- Messages ----

    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private fun ago(minutes: Long): String = LocalDateTime.ofInstant(Instant.now().minusSeconds(minutes * 60), ZoneOffset.UTC).format(stamp)

    private fun person(i: Int, minutes: Long, text: String, unread: Int = 0) =
        data.member(i).let { Conversation(500L + i, it.name, it.imageUrl, it.path, it.verified, text, ago(minutes), null, unread) }

    private val inbox = CopyOnWriteArrayList(
        listOf(
            person(1, 4, "Did you see the new series already?", unread = 2),
            person(6, 95, "Look at this one: https://www.pornhub.com/view_video.php?viewkey=demo12"),
            person(9, 60 * 26, "Thank you!", unread = 1),
            person(12, 60 * 24 * 4, "See you there."),
            person(15, 60 * 24 * 40, "That was a long time ago. Everything has changed here since then, and I am glad that you wrote."),
        ) + (0 until 60).map { i ->
            val name = data.channels[i % data.channels.size] + if (i < data.channels.size) "" else " ${i / data.channels.size + 1}"
            Conversation(700L + i, name, data.thumb(i), "/channels/demo$i", i % 2 == 0, "${data.words[i % data.words.size]}: a new video", ago(30L + i * 300), null, if (i < 3) 1 else 0, isVideoNotice = true, senderType = 2, muted = i == 4)
        },
    )

    private val requests = CopyOnWriteArrayList(
        listOf(
            person(31, 50, "Hello! I saw your comment about the harbor. Is it far from the city?").copy(isRequest = true, requestId = 1),
            person(32, 60 * 30, "Hi, may I ask you something?").copy(isRequest = true, requestId = 2),
        ),
    )

    private val messages = ConcurrentHashMap<Long, List<ChatMessage>>()

    /** 90 messages from half a year, of which 30 come at a time. The last one is the one in the inbox. */
    private fun history(with: Conversation): List<ChatMessage> = messages.getOrPut(with.userId) {
        val last = (inbox + requests).firstOrNull { it.userId == with.userId }
        if (last?.isRequest == true) return@getOrPut listOf(ChatMessage(1, false, last.lastMessage, last.lastAt, null))
        val lines = listOf("Good morning!", "I was at the harbor yesterday.", "How was it?", "Beautiful. Everything was orange, and then the lamps came on along the whole pier.", "I have to go there one day.",
            "There is a page about it: https://example.org/harbor", "Thanks, I will read it tonight.")
        (0 until 90).map { i ->
            val minutes = if (i > 84) (89 - i) * 7L + 3 else 60L + (89 - i) * (89 - i) * 30L
            if (with.isVideoNotice) ChatMessage(i + 1L, false, null, ago(minutes), null, data.video(i, (with.userId % 50).toInt()))
            else ChatMessage(i + 1L, i % 5 in 1..2 && i != 89, if (i == 89) last?.lastMessage ?: "Hello" else lines[i % lines.size], ago(minutes), null)
        }
    }

    override suspend fun inbox(offset: Int): Inbox = data.slow().let {
        val all = inbox.sortedByDescending { it.lastAt }
        Inbox(all.drop(offset).take(40), all.size > offset + 40, requests.size)
    }

    override suspend fun messageRequests(): List<Conversation> = data.slow().let { requests.toList() }

    override suspend fun chat(with: Conversation): ChatThread {
        data.slow()
        inbox.replaceAll { if (it.userId == with.userId) it.copy(unread = 0) else it }
        var all = history(with)
        // A few seconds after a message the other side answers, so that one sees new ones come in.
        val last = all.lastOrNull()
        if (last != null && last.mine && last.id > 90 && (last.at ?: "") < ago(0)) {
            all = all + ChatMessage(last.id + 1, false, "Good to hear from you!", ago(0), null)
            messages[with.userId] = all
        }
        return ChatThread(with, all.takeLast(30), all.size > 30, canReply = !with.isVideoNotice && requests.none { it.userId == with.userId })
    }

    override suspend fun olderMessages(thread: ChatThread): ChatThread {
        data.slow()
        val first = thread.messages.firstOrNull()?.id ?: return thread.copy(hasOlder = false)
        val older = history(thread.conversation).filter { it.id < first }
        return thread.copy(messages = older.takeLast(30) + thread.messages, hasOlder = older.size > 30)
    }

    override suspend fun sendMessage(thread: ChatThread, text: String): List<ChatMessage> {
        data.slow()
        refuse(text)
        val all = history(thread.conversation)
        val m = ChatMessage((all.lastOrNull()?.id ?: 90).coerceAtLeast(90) + 1, true, text, ago(0), null)
        messages[thread.conversation.userId] = all + m
        inbox.replaceAll { if (it.userId == thread.conversation.userId) it.copy(lastMessage = text, lastAt = m.at) else it }
        return listOf(m)
    }

    override suspend fun deleteConversation(conversation: Conversation) { data.slow(); forget(conversation.userId) }
    override suspend fun muteNotices(conversation: Conversation, muted: Boolean) {
        data.slow()
        inbox.replaceAll { if (it.userId == conversation.userId) it.copy(muted = muted) else it }
    }
    override suspend fun blockMember(userId: Long, blocked: Boolean) { data.slow(); if (blocked) forget(userId) }

    override suspend fun answerRequest(request: Conversation, answer: RequestAnswer) {
        data.slow()
        requests.removeIf { it.userId == request.userId }
        if (answer == RequestAnswer.ACCEPT) inbox.add(0, request.copy(isRequest = false, requestId = null, lastMessage = history(request).last().text.orEmpty(), lastAt = ago(0)))
        else forget(request.userId)
    }

    private fun forget(userId: Long) { inbox.removeIf { it.userId == userId }; requests.removeIf { it.userId == userId }; messages.remove(userId) }

    // ---- Notifications ----

    override suspend fun notifications(offset: Int): List<SiteNotification> = data.slow().let {
        listOf(
            "Member 2 subscribed to you" to "/users/member1",
            "Member 7 sent you a message" to "/chat/index",
            "Member 5 commented on your entry" to "/users/demo_user/stream/1",
            "Demo Studio uploaded a new video" to "/view_video.php?viewkey=demo5",
            "Model Two uploaded a new album" to "/album/7003",
            "Member 9 likes your playlist" to "/playlist/2",
            "A new contest has begun" to "/contest_hub",
            "You gained an achievement: 5 year old account" to null,
        ).let { l -> (0 until 45).map { i -> l[i % l.size].let { (t, p) -> SiteNotification(if (i < l.size) t else "$t (${i / l.size + 1})", p, data.thumb(i), if (i == 0) "1 hour ago" else if (i < 5) "${i + 1} hours ago" else "${i - 3} days ago") } } }
            .drop(offset).take(30)
    }

    override suspend fun markNotificationsRead() = data.slow()

    // ---- Contests ----

    override suspend fun contests(): List<Contest> = data.slow().let {
        listOf(Contest("Winter evenings", "December 1st to 31st", data.thumb(3), null)) +
            listOf("Autumn colors" to "2026-11", "City at night" to "2026-10", "Back from the sea" to "2026-09", "Long days" to "2026-08", "First sun" to "2026-07")
                .mapIndexed { i, (title, date) -> Contest(title, "Is over", data.thumb(i + 5), date) }
    }

    override suspend fun contestEntries(contest: Contest, page: Int): Page<ContestEntry> = data.slow().let {
        val places = listOf("1st Place", "2nd Place", "3rd Place")
        Page((0 until 12).map { i ->
            val n = (page - 1) * 12 + i
            val v = data.video(n, 70 + contest.title.length)
            ContestEntry(v, v.uploader?.name.orEmpty(), data.thumb(n + 2), places.getOrNull(n)?.takeIf { contest.date != null }, "/contest_hub/viewers_choice/entry-$n")
        }, page, if (page < 2) 2 else null)
    }

    override suspend fun hallOfFame(): HallOfFame = data.slow().let {
        HallOfFame(
            (0 until 6).map { i -> HallOfFamer(data.models[i % data.models.size] + if (i < 4) "" else " B", "/model/demo$i", data.thumb(i + 1), listOf("Best Newcomer", "Viewers' Choice")[i % 2], "$${1000 - i * 100}", "${209 - i * 17}M", "${249 - i * 20}", "${124 - i * 9}K") },
            (0 until 6).map { data.video(it, 90) },
        )
    }

    private companion object { const val KINDS = 14 }
}
