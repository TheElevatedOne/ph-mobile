package red.elevated.phmobile.ui.screens.community

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.ChatMessage
import red.elevated.phmobile.extractor.model.ChatThread
import red.elevated.phmobile.extractor.model.Conversation
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.playback.SheetState
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.UploaderBadges
import red.elevated.phmobile.ui.components.VideoCard
import red.elevated.phmobile.ui.screens.SiteViewModel
import red.elevated.phmobile.ui.theme.ThumbShape
import red.elevated.phmobile.ui.theme.isMaterialStyle
import java.time.LocalDate
import java.time.ZoneId

/** What was said last isn't needed to open the conversation, and has no business in the app's saved state. */
internal fun chatRoute(of: Conversation) = "community_chat?with=" + Uri.encode(json.encodeToString(Conversation.serializer(), of.copy(lastMessage = "")))

internal fun Conversation.profile() = ProfileCard(name, profilePath.orEmpty(), imageUrl, verified)

/** The name of the conversation's text field, for [rememberDraft]. */
internal val Conversation.draft: String get() = "chat/$key"

/** All messages once, oldest first; what the site sends now is newer than what is there. */
internal fun mergeMessages(old: List<ChatMessage>, new: List<ChatMessage>): List<ChatMessage> = (old + new).associateBy { it.id }.values.sortedBy { it.id }

internal sealed interface ChatLine {
    val key: String

    data class Day(val day: LocalDate, val before: Long) : ChatLine { override val key get() = "day/$before" }

    /** [opens]: the first of several messages of the same side. */
    data class Message(val message: ChatMessage, val opens: Boolean) : ChatLine { override val key get() = "message/${message.id}" }
}

/** Newest first, because the list is built from the bottom up; each day stands above its messages. */
internal fun chatLines(messages: List<ChatMessage>, zone: ZoneId): List<ChatLine> {
    val lines = ArrayList<ChatLine>()
    var day: LocalDate? = null
    var before: ChatMessage? = null
    for (m in messages) {
        val d = siteTime(m.at)?.atZone(zone)?.toLocalDate()
        val newDay = d != null && d != day
        if (d != null && newDay) { lines += ChatLine.Day(d, m.id); day = d }
        lines += ChatLine.Message(m, opens = newDay || before?.mine != m.mine)
        before = m
    }
    return lines.asReversed()
}

internal data class ChatState(
    val messages: List<ChatMessage> = emptyList(),
    val hasOlder: Boolean = false,
    val canReply: Boolean = false,
    val loaded: Boolean = false,
    val loadingOlder: Boolean = false,
    val olderError: Throwable? = null,
    val sending: Boolean = false,
    /** The text that just arrived at the site, until the page has emptied its field. */
    val sent: String? = null,
    val error: Throwable? = null,
)

internal class ChatViewModel(app: Application) : SiteViewModel(app) {
    private val inbox = Inboxes.of(c)
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()
    private var busy = false

    /** The newest messages. What is on screen stays when the site can't be reached just then. */
    fun refresh(with: Conversation) {
        if (busy) return
        busy = true
        if (!_state.value.loaded) _state.update { it.copy(error = null) }
        viewModelScope.launch {
            try {
                val t = offMain { c.api.chat(with) }
                _state.update {
                    it.copy(messages = mergeMessages(it.messages, t.messages), hasOlder = if (it.loaded) it.hasOlder else t.hasOlder, canReply = t.canReply, loaded = true, error = null)
                }
                inbox.read(with)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                if (!_state.value.loaded) _state.update { it.copy(error = e) }
            } finally {
                busy = false
            }
        }
    }

    private fun thread(with: Conversation) = _state.value.let { ChatThread(with, it.messages, it.hasOlder, it.canReply) }

    fun older(with: Conversation) {
        if (_state.value.loadingOlder) return
        _state.update { it.copy(loadingOlder = true, olderError = null) }
        viewModelScope.launch {
            try {
                val now = thread(with)
                val t = offMain { c.api.olderMessages(now) }
                // Nothing older came: that was all, whatever the answer says.
                val came = t.messages.firstOrNull()?.id != now.messages.firstOrNull()?.id
                _state.update { it.copy(messages = mergeMessages(t.messages, it.messages), hasOlder = t.hasOlder && came, loadingOlder = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                _state.update { it.copy(loadingOlder = false, olderError = e) }
            }
        }
    }

    /** Goes on when the page is left meanwhile. If it fails, the text is still in the field. */
    fun send(with: Conversation, text: String) {
        val t = text.trim()
        if (t.isEmpty() || _state.value.sending || !c.mayChange()) return
        _state.update { it.copy(sending = true) }
        c.userAction {
            try {
                val answer = c.api.sendMessage(thread(with), t)
                _state.update { it.copy(messages = mergeMessages(it.messages, answer), sending = false, sent = t) }
                forgetDraft(c, with.draft, t)
                inbox.wrote(with, t)
                if (answer.none { it.mine }) refresh(with)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(sending = false) }
                c.report(e)
                c.playback.message(context.errorText(e))
            }
        }
    }

    fun emptied() = _state.update { it.copy(sent = null) }
}

/** The messages with one person, or the notices about somebody's new videos. */
@Composable
internal fun ChatPage(with: Conversation, draft: Draft) {
    val nav = LocalAppNav.current
    val c = LocalContext.current.container
    val vm: ChatViewModel = viewModel(key = with.key)
    val state by vm.state.collectAsState()
    val inbox = rememberInbox()
    val box by inbox.state.collectAsState()
    val request = with.isRequest && with.key !in box.accepted
    // As the inbox knows it by now: muted or not, let in or not.
    val now = (box.conversations.firstOrNull { it.key == with.key } ?: with).copy(isRequest = request, requestId = with.requestId.takeIf { request })

    WhileOnScreen(20_000) { vm.refresh(with) }
    // Let in just now: from here on one can answer.
    LaunchedEffect(request) { if (with.isRequest && !request) vm.refresh(with) }
    val gone = with.key in box.gone
    LaunchedEffect(gone) { if (gone) nav.back() }
    LaunchedEffect(state.sent) {
        val sent = state.sent ?: return@LaunchedEffect
        if (draft.text.trim() == sent) draft.text = ""
        vm.emptied()
    }

    Column(Modifier.fillMaxSize().keyboardPadding()) {
        ChatHead(now, inbox)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val error = state.error
            when {
                state.messages.isNotEmpty() -> Messages(state) { vm.older(with) }
                error != null -> ErrorBox(error) { vm.refresh(with) }
                !state.loaded -> LoadingBox()
                else -> EmptyBox(stringResource(R.string.chat_empty))
            }
        }
        val private by c.privateMode.on.collectAsState()
        when {
            request -> Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(stringResource(R.string.chat_request, with.name), style = MaterialTheme.typography.bodyMedium)
                RequestAnswers(with, inbox)
            }
            !state.loaded || with.isVideoNotice -> Unit
            private -> ChatNotice(stringResource(R.string.chat_private))
            state.canReply -> Composer(draft, state.sending) { vm.send(with, draft.text) }
            else -> ChatNotice(stringResource(R.string.chat_read_only))
        }
    }
}

/** Does [what] now and every [ms] milliseconds, but only while the page can be seen: not under another page, app or the video. */
@Composable
private fun WhileOnScreen(ms: Long, what: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val sheet by LocalContext.current.container.playback.sheet.collectAsState()
    val covered = sheet == SheetState.EXPANDED
    val current by rememberUpdatedState(what)
    LaunchedEffect(owner, covered) {
        if (!covered) owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { current(); delay(ms) }
        }
    }
}

@Composable
private fun ChatHead(of: Conversation, inbox: InboxStore) {
    val nav = LocalAppNav.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(ThumbShape).clickable(enabled = of.profilePath != null) { of.profilePath?.let { nav.profile(it, of.name) } }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            InitialAvatar(of.name, 36.dp, of.imageUrl)
            Text(of.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(start = 12.dp))
            UploaderBadges(of.profile().uploader())
        }
        if (!of.isRequest) Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
            ConversationMenu(of, menu, inbox) { menu = false }
        }
    }
}

@Composable
private fun Messages(state: ChatState, onOlder: () -> Unit) {
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    val lines = remember(state.messages) { chatLines(state.messages, zone) }
    val settings = rememberSettings()
    val list = rememberLazyListState()
    val newest = state.messages.lastOrNull()
    // A new message moves the list along when one is at its end, and always when it is an own one.
    var last by remember { mutableStateOf(newest?.id) }
    LaunchedEffect(newest?.id) {
        if (newest != null && newest.id != last) {
            last = newest.id
            if (newest.mine || list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0)
        }
    }
    LoadMore(list, state.messages.size, enabled = state.hasOlder && !state.loadingOlder && state.olderError == null, more = onOlder)
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), reverseLayout = true) {
        items(lines, key = { it.key }, contentType = { it is ChatLine.Day }) { line ->
            when (line) {
                is ChatLine.Day -> Text(remember(line, context) { dayName(context, line.day, zone) }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp))
                is ChatLine.Message -> Bubble(line.message, line.opens, settings)
            }
        }
        if (state.loadingOlder) item(key = "older") { LoadingBox() }
        state.olderError?.let { e -> item(key = "error") { ErrorBox(e, onRetry = onOlder) } }
    }
}

@Composable
private fun Bubble(m: ChatMessage, opens: Boolean, settings: Settings) {
    val context = LocalContext.current
    val nav = LocalAppNav.current
    val colors = MaterialTheme.colorScheme
    val time = remember(m.at, m.atText, context) { siteTime(m.at)?.let { clock(context, it) } ?: m.atText.orEmpty() }
    // The other side keeps free of the bubble, so that one sees at a glance who wrote it.
    Row(Modifier.fillMaxWidth().padding(top = if (opens) 10.dp else 2.dp, start = if (m.mine) 48.dp else 0.dp, end = if (m.mine) 0.dp else 48.dp),
        horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
            val video = m.video
            if (video != null) VideoCard(video, settings, nav.video, Modifier.widthIn(max = 320.dp).clip(ThumbShape))
            val text = m.text
            if (!text.isNullOrBlank()) Surface(
                color = if (m.mine) colors.primaryContainer else colors.surfaceContainerHigh, contentColor = if (m.mine && isMaterialStyle) colors.onPrimaryContainer else colors.onSurface,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (m.mine) 18.dp else 4.dp, bottomEnd = if (m.mine) 4.dp else 18.dp),
            ) {
                SelectionContainer { LinkedText(text, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyLarge) }
            }
            if (time.isNotEmpty()) Text(time, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun ChatNotice(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(16.dp))

@Composable
private fun Composer(draft: Draft, sending: Boolean, onSend: () -> Unit) = Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
    OutlinedTextField(
        draft.text, { draft.text = it }, Modifier.weight(1f), readOnly = sending, maxLines = 5, shape = RoundedCornerShape(24.dp),
        placeholder = { Text(stringResource(R.string.chat_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
        if (sending) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        else IconButton(onClick = onSend, enabled = draft.text.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.comments_send)) }
    }
}
