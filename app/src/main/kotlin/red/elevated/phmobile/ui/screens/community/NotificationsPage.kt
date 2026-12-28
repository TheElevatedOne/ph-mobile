package red.elevated.phmobile.ui.screens.community

import android.app.Application
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import red.elevated.phmobile.R
import red.elevated.phmobile.data.AccountKey
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.SiteNotification
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.screens.SiteViewModel

/** Tells notifications apart. Their time isn't part of it: "2 hours ago" is "3 hours ago" next time. */
internal val SiteNotification.mark: String get() = "$text|$path".hashCode().toUInt().toString(36)

/**
 * The [marks] of the notifications that were there when an account last looked at them. The list of the site doesn't say
 * which ones are new. Only on this phone, separately for each account.
 */
private class SeenNotifications(context: Context, account: String?) {
    private val prefs = seenPrefs(context)
    private val key = "seen_" + AccountKey.of(account)

    /** Null: this account never looked. */
    fun marks(): Set<String>? = prefs.getString(key, null)?.split(' ')?.toSet()

    fun remember(marks: List<String>) = prefs.edit { putString(key, marks.take(MOST).joinToString(" ")) }

    private companion object { const val MOST = 120 }
}

private fun seenPrefs(context: Context) = context.getSharedPreferences("community", Context.MODE_PRIVATE)

/** For all accounts. */
internal fun forgetSeenNotifications(context: Context) = seenPrefs(context).edit { clear() }

internal data class NotificationsState(
    val items: List<SiteNotification> = emptyList(),
    /** The [mark]s of those that weren't there last time. */
    val fresh: Set<String> = emptySet(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val more: Boolean = false,
    val error: Throwable? = null,
)

internal class NotificationsViewModel(app: Application) : SiteViewModel(app) {
    private val seen = SeenNotifications(app, c.accounts.active.value)
    /** As it was when the page was opened: what is new then stays marked while one looks at it. */
    private val before = seen.marks()
    private val _state = MutableStateFlow(NotificationsState())
    val state: StateFlow<NotificationsState> = _state.asStateFlow()
    private var busy = false
    private var failed = 0

    init { load(0) }

    fun refresh() = load(0)
    fun more() { if (_state.value.more) load(_state.value.items.size) }
    fun retry() = load(failed)

    private fun load(offset: Int) {
        if (busy) return
        busy = true
        _state.update { it.copy(loading = true, refreshing = offset == 0 && it.items.isNotEmpty(), error = null) }
        viewModelScope.launch {
            try {
                val page = offMain { c.api.notifications(offset) }
                val old = if (offset == 0) emptyList() else _state.value.items
                val items = (old + page).distinct()
                _state.value = NotificationsState(items, if (before == null) emptySet() else items.mapTo(HashSet()) { it.mark } - before, loading = false, more = items.size > old.size && page.size >= PAGE)
                if (offset == 0) markRead(page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                failed = offset
                val again = offset == 0 && _state.value.items.isNotEmpty()
                if (again) c.playback.message(context.errorText(e))
                _state.update { it.copy(loading = false, refreshing = false, error = e.takeIf { !again }) }
            } finally {
                busy = false
            }
        }
    }

    /** Tells the site that they were read, but only when something new is among them, and never in privacy mode. */
    private fun markRead(items: List<SiteNotification>) {
        if (c.privateMode.on.value) return
        val marks = items.map { it.mark }
        val known = seen.marks()
        if (marks.isEmpty() || known != null && known.containsAll(marks)) return
        c.userAction {
            // Not worth a message when it fails: the next visit tries it again.
            runCatching { c.api.markNotificationsRead() }.onSuccess { seen.remember((marks + known.orEmpty()).distinct()) }.onFailure { if (it is CancellationException) throw it else c.report(it) }
        }
    }

    private companion object { const val PAGE = 30 }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationsPage() {
    val nav = LocalAppNav.current
    val context = LocalContext.current
    val vm: NotificationsViewModel = viewModel()
    val state by vm.state.collectAsState()
    val scroll = rememberLazyListState()
    LoadMore(scroll, state.items.size, enabled = state.more && !state.loading && state.error == null, more = vm::more)
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
            itemsIndexed(state.items, key = { i, n -> "${n.mark}#$i" }) { _, n ->
                NotificationRow(n, n.mark in state.fresh) { n.path?.let { nav.site(context, it) } }
            }
            val error = state.error
            when {
                error != null -> item(key = "error") { ErrorBox(error, onRetry = vm::retry) }
                state.loading && !state.refreshing -> item(key = "loading") { LoadingBox() }
                state.items.isEmpty() -> item(key = "empty") { EmptyBox(stringResource(R.string.notes_empty)) }
            }
        }
    }
}

@Composable
private fun NotificationRow(n: SiteNotification, fresh: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(enabled = n.path != null, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    InitialAvatar(n.text, 44.dp, n.imageUrl)
    Column(Modifier.weight(1f).padding(start = 12.dp)) {
        Text(n.text, style = MaterialTheme.typography.bodyMedium, fontWeight = if (fresh) FontWeight.Bold else null)
        Row {
            if (fresh) Text(stringResource(R.string.notes_new), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 8.dp))
            n.dateText?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
