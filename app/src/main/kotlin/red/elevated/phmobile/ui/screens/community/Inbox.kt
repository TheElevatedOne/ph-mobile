package red.elevated.phmobile.ui.screens.community

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.PhApp
import red.elevated.phmobile.R
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.RequestAnswer
import red.elevated.phmobile.extractor.model.Conversation
import java.time.Instant

/** The site has one row for a person's messages and another for the notices about the same person's new videos. */
internal val Conversation.key: String get() = if (isVideoNotice) "notices/$userId/$senderType" else "person/$userId"

internal data class InboxState(
    /** Newest first. */
    val conversations: List<Conversation> = emptyList(),
    /** How many people wait to be let in. */
    val requests: Int = 0,
    /** Those people, once their page was opened. */
    val asking: List<Conversation>? = null,
    val more: Boolean = false,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val error: Throwable? = null,
    val askingBusy: Boolean = false,
    val askingError: Throwable? = null,
    /** Conversations that were deleted or whose person was blocked: their pages close. */
    val gone: Set<String> = emptySet(),
    /** People who were let in since the app was started: their conversations can be answered. */
    val accepted: Set<String> = emptySet(),
) {
    /** What the button on the community page counts. Notices about new videos would drown the people. */
    val unread: Int get() = unread(notices = false) + requests

    fun unread(notices: Boolean): Int = conversations.filter { it.isVideoNotice == notices && !it.muted }.sumOf { it.unread }
}

/**
 * Newest first, each conversation once. The [first] page takes the place of everything that is as new as it; what was
 * loaded behind it stays.
 */
internal fun mergeInbox(old: List<Conversation>, page: List<Conversation>, first: Boolean): List<Conversation> {
    val end = page.lastOrNull()?.lastAt.orEmpty()
    val all = if (first) page + old.filter { it.lastAt.orEmpty() < end } else old + page
    return all.distinctBy { it.key }.sortedByDescending { it.lastAt.orEmpty() }
}

/**
 * The inbox of one account as far as it is loaded, the same for every page that shows something of it: the number on the
 * community page, the lists and the conversations. Changes go on when their page is left. Main thread only.
 */
internal class InboxStore(private val c: AppContainer, private val context: Context) {
    private val _state = MutableStateFlow(InboxState())
    val state: StateFlow<InboxState> = _state.asStateFlow()
    private var loadedAt: Long? = null
    private var failed = 0

    /** Loads the inbox unless that was done less than [ms] ago. */
    fun refreshAfter(ms: Long) {
        val at = loadedAt
        if (at == null || SystemClock.elapsedRealtime() - at > ms) load(0, quiet = true)
    }

    fun refresh() = load(0)
    fun more() { if (_state.value.more) load(_state.value.conversations.size) }
    fun retry() = load(failed)

    /** [quiet]: nobody asked for it, so the list doesn't show it and a failure isn't worth a message. */
    private fun load(offset: Int, quiet: Boolean = false) {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, refreshing = !quiet && offset == 0 && it.conversations.isNotEmpty(), error = null) }
        c.userAction {
            try {
                val i = offMain { c.api.inbox(offset) }
                if (offset == 0) loadedAt = SystemClock.elapsedRealtime()
                val first = offset == 0
                _state.update { s ->
                    val list = mergeInbox(if (first && !i.hasMore) emptyList() else s.conversations, i.conversations, first)
                    // Behind the first page the end stays where it was; another page with nothing new is the last one.
                    val more = if (first) (if (list.size > i.conversations.size) s.more else i.hasMore) else i.hasMore && list.size > s.conversations.size
                    s.copy(conversations = list, requests = if (first) i.requests else s.requests, more = more, loading = false, refreshing = false, gone = s.gone - list.map { it.key }.toSet())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                failed = offset
                // The old list stays when it can't be loaded again.
                val again = offset == 0 && _state.value.conversations.isNotEmpty()
                if (again && !quiet) c.playback.message(context.errorText(e))
                _state.update { it.copy(loading = false, refreshing = false, error = e.takeIf { !again }) }
            }
        }
    }

    fun loadRequests() {
        if (_state.value.askingBusy) return
        _state.update { it.copy(askingBusy = true, askingError = null) }
        c.userAction {
            try {
                val list = offMain { c.api.messageRequests() }.distinctBy { it.key }
                _state.update { it.copy(asking = list, requests = list.size, askingBusy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                _state.update { it.copy(askingBusy = false, askingError = e) }
            }
        }
    }

    /** The conversation was opened: the site counts its messages as read. */
    fun read(of: Conversation) = change(of) { it.copy(unread = 0) }

    /** [text] was sent: the conversation stands on top now. */
    fun wrote(to: Conversation, text: String) = _state.update { s ->
        val now = (s.conversations.firstOrNull { it.key == to.key } ?: to).copy(lastMessage = text, lastAt = siteStamp(Instant.now()), lastAtText = null, unread = 0)
        s.copy(conversations = listOf(now) + s.conversations.filter { it.key != to.key })
    }

    private fun change(of: Conversation, change: (Conversation) -> Conversation?) =
        _state.update { s -> s.copy(conversations = s.conversations.mapNotNull { if (it.key == of.key) change(it) else it }) }

    private fun act(block: suspend () -> Unit) {
        if (!c.mayChange()) return
        c.userAction {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                c.playback.message(context.errorText(e))
            }
        }
    }

    private fun forget(of: Conversation) {
        change(of) { null }
        answered(of)
        _state.update { it.copy(gone = it.gone + of.key) }
    }

    /** One request less, if [of] was one. */
    private fun answered(of: Conversation) = _state.update { s ->
        val was = s.asking?.any { it.key == of.key } ?: of.isRequest
        s.copy(asking = s.asking?.filter { it.key != of.key }, requests = if (was) (s.requests - 1).coerceAtLeast(0) else s.requests)
    }

    fun delete(of: Conversation) = act {
        c.api.deleteConversation(of)
        forget(of)
        c.playback.message(context.getString(R.string.chat_deleted))
    }

    fun mute(of: Conversation, muted: Boolean) = act {
        c.api.muteNotices(of, muted)
        change(of) { it.copy(muted = muted) }
        c.playback.message(context.getString(if (muted) R.string.chat_mute_done else R.string.chat_unmute_done, of.name))
    }

    /** The number a request is answered with stands only in the list of requests. */
    private suspend fun answer(request: Conversation, answer: RequestAnswer) =
        c.api.answerRequest(if (request.requestId != null) request else c.api.messageRequests().firstOrNull { it.key == request.key } ?: request, answer)

    fun block(of: Conversation) = act {
        if (of.isRequest) answer(of, RequestAnswer.BLOCK) else c.api.blockMember(of.userId)
        forget(of)
        c.playback.message(context.getString(R.string.chat_block_done, of.name))
    }

    fun accept(of: Conversation) = act {
        answer(of, RequestAnswer.ACCEPT)
        answered(of)
        val now = of.copy(isRequest = false, requestId = null)
        _state.update { s -> s.copy(conversations = mergeInbox(s.conversations, listOf(now), first = false), accepted = s.accepted + of.key) }
        c.playback.message(context.getString(R.string.chat_request_accepted, of.name))
    }

    fun decline(of: Conversation) = act {
        answer(of, RequestAnswer.DELETE)
        forget(of)
        c.playback.message(context.getString(R.string.chat_request_deleted))
    }
}

internal object Inboxes {
    private var of: Any? = null
    private var store: InboxStore? = null

    /** The inbox of the account that is signed in. */
    fun of(c: AppContainer): InboxStore {
        val now = Triple(c.accounts.active.value, c.siteLanguage.value, c.privateMode.on.value)
        return store?.takeIf { of == now } ?: InboxStore(c, PhApp.instance).also { store = it; of = now }
    }
}
