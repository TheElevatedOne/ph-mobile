package red.elevated.phmobile.ui.screens.community

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.R
import red.elevated.phmobile.data.HideMatcher
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.FeedItem
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.VideoSummary

/** An entry of a feed with what the user did to it since it was loaded. */
data class FeedEntry(
    val key: String,
    val item: FeedItem,
    /** The user's vote in this session: 1 up, 0 down, null none (the site doesn't tell about earlier ones). */
    val myVote: Int? = null,
    /** A comment is on its way. */
    val sending: Boolean = false,
    /** The comment that arrived last, as it was typed: its field can be emptied. */
    val sent: String? = null,
)

/** The name of the field for a comment on it, for [rememberDraft]. */
internal val FeedEntry.draft: String get() = "comment/$key"

/** Entries in a row in which one person says the same thing: the first of them, and the others. */
data class FeedRow(val first: FeedEntry, val same: List<FeedEntry> = emptyList())

data class FeedState(
    val rows: List<FeedRow> = emptyList(),
    val loading: Boolean = true,
    /** [loading] starts the list over; the old one stays on screen meanwhile. */
    val refreshing: Boolean = false,
    val error: Throwable? = null,
    val more: Boolean = false,
    /** The last page brought nothing new to look at, so the next one is only loaded when asked for. */
    val ask: Boolean = false,
)

/** Adds a page to the entries. The site repeats some of them when new ones came in meanwhile. */
internal fun addPage(entries: List<FeedEntry>, page: List<FeedItem>): List<FeedEntry> {
    val known = entries.mapTo(HashSet()) { it.key }
    return entries + page.mapNotNull { item ->
        val id = item.id?.let { "${item.table}/$it" }
        if (id != null) return@mapNotNull if (known.add(id)) FeedEntry(id, item) else null
        // Not every kind of entry has a number.
        val base = "${item.table}/${item.author.path}/${listOf(item.action, item.text, item.album?.id, item.videos.firstOrNull()?.viewKey).hashCode()}"
        FeedEntry(generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base#$it" }.first(known::add), item)
    }
}

/**
 * Some people post the same advertisement ten times in a row. Of entries in a row by one person with the same words only
 * the first is shown, with the number of the others.
 */
internal fun foldRepeats(entries: List<FeedEntry>): List<FeedRow> {
    val rows = ArrayList<FeedRow>()
    for (e in entries) {
        val last = rows.lastOrNull()
        val words = e.item.words()
        if (last != null && words != null && last.first.item.author.path == e.item.author.path && last.first.item.words() == words) {
            rows[rows.lastIndex] = last.copy(same = last.same + e)
        } else rows += FeedRow(e)
    }
    return rows
}

/** What somebody says with an entry, to compare it with another; null if there are no words with it. */
private fun FeedItem.words(): String? = (text ?: remarks.values.distinct().singleOrNull())?.let(::plainWords)

private fun plainWords(text: String): String? = text.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { text.trim() }.ifEmpty { null }

/** The videos of an entry under the comment they got. The same comment on several videos counts as one. */
internal fun FeedItem.videosByRemark(): List<Pair<String?, List<VideoSummary>>> =
    videos.groupBy { v -> remarks[v.viewKey]?.let(::plainWords) }.values.map { l -> remarks[l.first().viewKey] to l }

/** What lists leave out: what the user hides by word, tag or uploader, and videos just marked "Not interested". */
internal class Hidden(private val rules: HideMatcher, private val notInterested: Set<String>) {
    val nothing: Boolean get() = rules.isEmpty && notInterested.isEmpty()
    fun hides(video: VideoSummary): Boolean = video.viewKey in notInterested || rules.hides(video)
    /** The rules know videos only: one without a title stands for the person. */
    fun hides(who: ProfileCard): Boolean = rules.hides(VideoSummary(null, "", "", null, null, null, null, who.uploader()))
}

/**
 * The entry without hidden videos and people; null if it is by somebody who is hidden, or if nothing of it is left. The
 * user's own entries stay whole, as the lists they made do: else they couldn't be deleted any more.
 */
internal fun FeedItem.without(hidden: Hidden): FeedItem? {
    if (removeUrl != null) return this
    if (hidden.hides(author)) return null
    val v = videos.filterNot(hidden::hides)
    val p = people.filterNot(hidden::hides)
    if (v.size == videos.size && p.size == people.size) return this
    val rest = v.isNotEmpty() || p.isNotEmpty() || gifs.isNotEmpty() || text != null || album != null || playlist != null
    return if (rest) copy(videos = v, people = p) else null
}

internal fun List<FeedRow>.without(hidden: Hidden): List<FeedRow> = if (hidden.nothing) this else mapNotNull { row ->
    val left = (listOf(row.first) + row.same).mapNotNull { e -> e.item.without(hidden)?.let { e.copy(item = it) } }
    left.firstOrNull()?.let { FeedRow(it, left.drop(1)) }
}

/**
 * A feed as far as it is loaded. Votes, comments and deletions change its entries where they are. [tell] says that the list
 * couldn't be loaded anew; the old one stays then. Main thread only.
 */
internal class FeedList(
    private val scope: CoroutineScope,
    private val report: (Throwable) -> Unit,
    private val tell: (Throwable) -> Unit,
    private val fetch: suspend (page: Int) -> Page<FeedItem>,
) {
    private var entries = emptyList<FeedEntry>()
    private var next: Int? = 1
    private var failed: Int? = null
    private var job: Job? = null
    private val _state = MutableStateFlow(FeedState())
    val state: StateFlow<FeedState> = _state.asStateFlow()

    init { load(1) }

    fun more() { if (job?.isActive != true) next?.let(::load) }
    fun retry() { if (job?.isActive != true) (failed ?: next)?.let(::load) }
    fun refresh() { job?.cancel(); load(1) }

    private fun load(page: Int) {
        failed = null
        _state.update { it.copy(loading = true, refreshing = page == 1 && entries.isNotEmpty(), error = null) }
        job = scope.launch {
            try {
                val p = fetch(page)
                val before = if (page == 1) 0 else _state.value.rows.size
                entries = addPage(if (page == 1) emptyList() else entries, p.items)
                next = p.nextPage
                val rows = foldRepeats(entries)
                _state.value = FeedState(rows, loading = false, more = next != null, ask = page > 1 && rows.size <= before)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report(e)
                val again = page == 1 && entries.isNotEmpty()
                if (again) tell(e) else failed = page
                _state.update { it.copy(loading = false, refreshing = false, error = e.takeIf { !again }) }
            }
        }
    }

    /** [change] gives the new entry, or null to take it out of the list. */
    fun change(key: String, change: (FeedEntry) -> FeedEntry?) {
        entries = entries.mapNotNull { if (it.key == key) change(it) else it }
        _state.update { it.copy(rows = foldRepeats(entries)) }
    }
}

private fun weight(vote: Int?) = when (vote) { 1 -> 1; 0 -> -1; else -> 0 }

/** The entry after the user's vote. The site shows up minus down. */
internal fun FeedEntry.voted(vote: Int?): FeedEntry =
    copy(item = item.copy(votes = (item.votes ?: 0) - weight(myVote) + weight(vote)), myVote = vote)

internal fun Comment.voted(vote: Int?): Comment = copy(votes = votes - weight(myVote) + weight(vote), myVote = vote)

private fun FeedItem.withComment(old: Comment, new: Comment?) =
    copy(comments = comments.flatMap { if (it === old || (old.id != null && it.id == old.id)) listOfNotNull(new) else listOf(it) })

/** What can be done to the entries of [list]. It goes on when the page is left meanwhile. */
internal class FeedActions(private val c: AppContainer, private val context: Context, private val list: FeedList) {
    /** [undo] puts the entry back when the site didn't take it. */
    private fun act(key: String, undo: (FeedEntry) -> FeedEntry = { it }, block: suspend () -> Unit) = c.userAction {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            list.change(key, undo)
            c.report(e)
            c.playback.message(context.errorText(e))
        }
    }

    fun vote(e: FeedEntry, up: Boolean) {
        val vote = if (up) 1 else 0
        if (e.myVote == vote || !c.mayChange()) return
        list.change(e.key) { it.voted(vote) }
        act(e.key, { it.voted(e.myVote) }) { c.api.rateFeedItem(e.item, up) }
    }

    fun comment(e: FeedEntry, text: String) {
        val t = text.trim()
        if (t.isEmpty() || e.sending || !c.mayChange()) return
        list.change(e.key) { it.copy(sending = true) }
        act(e.key, { it.copy(sending = false) }) {
            val posted = c.api.commentOnFeedItem(e.item, t)
            forgetDraft(c, e.draft, t)
            list.change(e.key) { it.copy(item = it.item.copy(comments = listOf(posted) + it.item.comments), sending = false, sent = t) }
            c.playback.message(context.getString(R.string.player_comment_posted))
        }
    }

    /** The same vote again takes it back, as under videos. */
    fun voteComment(e: FeedEntry, comment: Comment, up: Boolean) {
        if (!c.mayChange()) return
        val vote = (if (up) 1 else 0).takeIf { it != comment.myVote }
        val after = comment.voted(vote)
        list.change(e.key) { it.copy(item = it.item.withComment(comment, after)) }
        act(e.key, { it.copy(item = it.item.withComment(after, comment)) }) { c.api.rateComment(comment, up) }
    }

    fun deleteComment(e: FeedEntry, comment: Comment) {
        if (!c.mayChange()) return
        act(e.key) {
            c.api.deleteComment(comment)
            list.change(e.key) { it.copy(item = it.item.withComment(comment, null)) }
            c.playback.message(context.getString(R.string.player_comment_deleted))
        }
    }

    fun delete(e: FeedEntry) {
        if (!c.mayChange()) return
        act(e.key) {
            c.api.deleteFeedItem(e.item)
            list.change(e.key) { null }
            c.playback.message(context.getString(R.string.feed_deleted))
        }
    }
}
