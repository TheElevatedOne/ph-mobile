package red.elevated.phmobile.ui.screens.community

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.Conversation
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.UploaderBadges
import red.elevated.phmobile.ui.components.countForPlural
import red.elevated.phmobile.ui.components.formatCount
import java.time.ZoneId

@Composable
internal fun rememberInbox(): InboxStore {
    val c = LocalContext.current.container
    return remember { Inboxes.of(c) }
}

/** The inbox: people, and apart from them the notices about new videos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessagesPage() {
    val nav = LocalAppNav.current
    val inbox = rememberInbox()
    val state by inbox.state.collectAsState()
    var notices by rememberSaveable { mutableStateOf(false) }
    // Also when one comes back from a conversation or another app; right after that it is up to date.
    LifecycleStartEffect(inbox) {
        inbox.refreshAfter(15_000)
        onStopOrDispose { }
    }
    val shown = remember(state.conversations, notices) { state.conversations.filter { it.isVideoNotice == notices } }
    val scroll = rememberLazyListState()
    // A page may hold only the other kind. When one brought nothing for this list, the next is loaded when asked for.
    var askedWith by remember(notices) { mutableIntStateOf(-1) }
    val ready = state.more && !state.loading && state.error == null
    LoadMore(scroll, shown.size, enabled = ready && shown.size != askedWith) { askedWith = shown.size; inbox.more() }
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = inbox::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
            item(key = "parts") {
                TabChips(listOf(false, true), notices, Modifier.padding(vertical = 4.dp), label = { n ->
                    val name = stringResource(if (n) R.string.messages_notices else R.string.messages_people)
                    val count = state.unread(n)
                    if (count > 0) stringResource(R.string.messages_chip_count, name, formatCount(count.toLong())) else name
                }) { notices = it }
            }
            if (!notices && state.requests > 0) item(key = "requests") { RequestsRow(state.requests) { nav.page("community_requests") } }
            items(shown, key = { it.key }) { ConversationRow(it, inbox) { nav.page(chatRoute(it)) } }
            val error = state.error
            when {
                error != null -> item(key = "error") { ErrorBox(error, onRetry = inbox::retry) }
                state.loading && !state.refreshing && (shown.isEmpty() || state.more) -> item(key = "loading") { LoadingBox() }
                ready && shown.size == askedWith -> item(key = "more") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { OutlinedButton(onClick = inbox::more) { Text(stringResource(R.string.feed_load_more)) } }
                }
                shown.isEmpty() && !state.more && !state.loading -> item(key = "empty") { EmptyBox(stringResource(if (notices) R.string.messages_notices_empty else R.string.messages_empty)) }
            }
        }
    }
}

@Composable
private fun RequestsRow(count: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PersonAdd, null, tint = MaterialTheme.colorScheme.primary) }
    Text(pluralStringResource(R.plurals.messages_request_count, countForPlural(count.toLong()), formatCount(count.toLong())), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
        modifier = Modifier.weight(1f).padding(start = 12.dp))
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(of: Conversation, inbox: InboxStore, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val unread = of.unread > 0
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Box {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClickLabel = stringResource(R.string.common_more), onLongClick = { menu = true })
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InitialAvatar(of.name, 48.dp, of.imageUrl)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(of.name, style = MaterialTheme.typography.titleSmall, fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    UploaderBadges(of.profile().uploader())
                    if (of.muted) Icon(Icons.Outlined.NotificationsOff, stringResource(R.string.messages_muted), Modifier.padding(start = 4.dp).size(14.dp), tint = dim)
                }
                if (of.lastMessage.isNotBlank()) Text(of.lastMessage.replace('\n', ' '), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (unread) FontWeight.Bold else null, color = if (unread) MaterialTheme.colorScheme.onSurface else dim)
            }
            Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(listTime(of.lastAt, of.lastAtText), style = MaterialTheme.typography.labelSmall, color = if (unread) MaterialTheme.colorScheme.primary else dim, maxLines = 1)
                if (unread) {
                    val said = pluralStringResource(R.plurals.messages_unread, countForPlural(of.unread.toLong()), formatCount(of.unread.toLong()))
                    Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.semantics { contentDescription = said }) {
                        Text(formatCount(of.unread.toLong()))
                    }
                }
            }
        }
        ConversationMenu(of, menu, inbox) { menu = false }
    }
}

/** The time in a list of messages; the site's own words when it isn't readable. */
@Composable
private fun listTime(at: String?, words: String?): String {
    val context = LocalContext.current
    return remember(at, words, context) { siteTime(at)?.let { shortTime(context, it, ZoneId.systemDefault()) } ?: words.orEmpty() }
}

/** What is asked about before it is done. */
private enum class Ask { DELETE, BLOCK }

/** What can be done with a conversation, from the list and from its own page. */
@Composable
internal fun ConversationMenu(of: Conversation, open: Boolean, inbox: InboxStore, onClose: () -> Unit) {
    val nav = LocalAppNav.current
    val c = LocalContext.current.container
    var ask by rememberSaveable { mutableStateOf<Ask?>(null) }
    DropdownMenu(expanded = open, onDismissRequest = onClose) {
        of.profilePath?.let { p -> DropdownMenuItem(text = { Text(stringResource(R.string.chat_profile)) }, onClick = { onClose(); nav.profile(p, of.name) }) }
        if (of.isVideoNotice) DropdownMenuItem(text = { Text(stringResource(if (of.muted) R.string.chat_unmute else R.string.chat_mute)) }, onClick = { onClose(); inbox.mute(of, !of.muted) })
        DropdownMenuItem(text = { Text(stringResource(R.string.chat_delete)) }, onClick = { onClose(); if (c.mayChange()) ask = Ask.DELETE })
        if (!of.isVideoNotice) DropdownMenuItem(text = { Text(stringResource(R.string.chat_block)) }, onClick = { onClose(); if (c.mayChange()) ask = Ask.BLOCK })
    }
    when (ask) {
        Ask.DELETE -> AskFirst(stringResource(R.string.chat_delete_title), stringResource(R.string.chat_delete_text, of.name), stringResource(R.string.common_delete), { ask = null }) { inbox.delete(of) }
        Ask.BLOCK -> AskBlock(of, { ask = null }) { inbox.block(of) }
        null -> Unit
    }
}

@Composable
internal fun AskBlock(of: Conversation, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    AskFirst(stringResource(R.string.chat_block_title, of.name), stringResource(R.string.chat_block_text, of.name), stringResource(R.string.chat_block), onDismiss, onConfirm)

/** People who want to write: each is let in, turned down or blocked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RequestsPage() {
    val inbox = rememberInbox()
    val state by inbox.state.collectAsState()
    LaunchedEffect(inbox) { inbox.loadRequests() }
    val asking = state.asking
    val error = state.askingError
    PullToRefreshBox(isRefreshing = state.askingBusy && asking != null, onRefresh = inbox::loadRequests, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                asking == null && error != null -> item { ErrorBox(error) { inbox.loadRequests() } }
                asking == null -> item { LoadingBox() }
                asking.isEmpty() -> item { EmptyBox(stringResource(R.string.messages_requests_empty)) }
                else -> items(asking, key = { it.key }) { RequestCard(it, inbox, Modifier.widthIn(max = 720.dp)) }
            }
        }
    }
}

@Composable
private fun RequestCard(of: Conversation, inbox: InboxStore, modifier: Modifier) {
    val nav = LocalAppNav.current
    Card(onClick = { nav.page(chatRoute(of)) }, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            InitialAvatar(of.name, 40.dp, of.imageUrl)
            Text(of.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            Text(listTime(of.lastAt, of.lastAtText), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (of.lastMessage.isNotBlank()) FoldedText(of.lastMessage, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), lines = 4)
        RequestAnswers(of, inbox, Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

/** Accept, delete, block. */
@Composable
internal fun RequestAnswers(of: Conversation, inbox: InboxStore, modifier: Modifier = Modifier) {
    val c = LocalContext.current.container
    var ask by rememberSaveable(of.key) { mutableStateOf<Ask?>(null) }
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), itemVerticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { if (c.mayChange()) ask = Ask.BLOCK }) { Text(stringResource(R.string.chat_block)) }
        TextButton(onClick = { if (c.mayChange()) ask = Ask.DELETE }) { Text(stringResource(R.string.common_delete)) }
        Button(onClick = { inbox.accept(of) }) { Text(stringResource(R.string.chat_request_accept)) }
    }
    when (ask) {
        Ask.DELETE -> AskFirst(stringResource(R.string.chat_request_delete_title), stringResource(R.string.community_no_undo), stringResource(R.string.common_delete), { ask = null }) { inbox.decline(of) }
        Ask.BLOCK -> AskBlock(of, { ask = null }) { inbox.block(of) }
        null -> Unit
    }
}
