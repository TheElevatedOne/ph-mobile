package red.elevated.phmobile.ui.screens.community

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import red.elevated.phmobile.R
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.FeedItem
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.countForPlural
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.screens.SiteViewModel

/** A feed and what can be done to its entries. */
internal class LoadedFeed(val list: FeedList, val actions: FeedActions)

internal abstract class FeedViewModel(app: Application) : SiteViewModel(app) {
    private val feeds = HashMap<Any, LoadedFeed>()

    /** The feed [key], loaded when it is first asked for and kept from then on. */
    protected fun feed(key: Any, fetch: suspend (page: Int) -> Page<FeedItem>): LoadedFeed = feeds.getOrPut(key) {
        val list = FeedList(viewModelScope, c::report, { c.playback.message(context.errorText(it)) }) { page ->
            offMain { fetch(page) }.also { p -> c.avatars.putAll(p.items.map { it.author.path to it.author.imageUrl }) }
        }
        LoadedFeed(list, FeedActions(c, context, list))
    }
}

internal class MemberFeedViewModel(app: Application) : FeedViewModel(app) {
    fun stream(path: String) = feed(path) { c.api.memberFeed(path, it) }
}

/**
 * What a member, model or channel did on the site: the "Activity" tab of a profile. [profilePath] is the profile's path
 * ("/users/somebody"); [header] stands above the entries and scrolls away with them.
 */
@Composable
fun MemberFeedPane(profilePath: String, modifier: Modifier = Modifier, header: (@Composable () -> Unit)? = null) {
    val vm: MemberFeedViewModel = viewModel(key = "stream:$profilePath")
    FeedColumn(vm.stream(profilePath), R.string.feed_member_empty, modifier, header)
}

private sealed interface FeedLine {
    val key: String

    class Entry(val entry: FeedEntry, val last: Boolean) : FeedLine { override val key get() = entry.key }
    class Fold(val row: FeedRow, val open: Boolean) : FeedLine { override val key get() = "fold/${row.first.key}" }
}

/** A feed that loads on while one scrolls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeedColumn(feed: LoadedFeed, @StringRes empty: Int, modifier: Modifier = Modifier, header: (@Composable () -> Unit)? = null) {
    val list = feed.list
    val state by list.state.collectAsState()
    val settings = rememberSettings()
    val scroll = rememberLazyListState()
    var unfolded by rememberSaveable(stateSaver = listSaver<Set<String>, String>({ it.toList() }, { it.toSet() })) { mutableStateOf(emptySet()) }
    val hidden = rememberHidden()
    val rows = remember(state.rows, hidden) { state.rows.without(hidden) }
    val lines = remember(rows, unfolded) {
        rows.flatMap { row ->
            val open = row.first.key in unfolded
            if (row.same.isEmpty()) listOf(FeedLine.Entry(row.first, true))
            else listOf(FeedLine.Entry(row.first, false)) + (if (open) row.same.map { FeedLine.Entry(it, false) } else emptyList()) + FeedLine.Fold(row, open)
        }
    }
    // Everything on a page may be hidden. When one brought nothing to see, the next is loaded when asked for.
    var askedWith by remember { mutableIntStateOf(-1) }
    val ready = state.more && !state.loading && state.error == null
    val ask = state.ask || rows.size == askedWith
    LoadMore(scroll, rows.size, enabled = ready && !ask) { askedWith = rows.size; list.more() }
    PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = { askedWith = -1; list.refresh() }, modifier = modifier.fillMaxSize().keyboardPadding()) {
        LazyColumn(Modifier.fillMaxSize(), scroll, contentPadding = PaddingValues(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (header != null) item(key = "header", contentType = "header") { header() }
            items(lines, key = { it.key }, contentType = { (it as? FeedLine.Entry)?.entry?.item?.kind ?: "fold" }) { line ->
                when (line) {
                    is FeedLine.Entry -> {
                        FeedEntryView(line.entry, settings, feed.actions, Modifier.widthIn(max = 720.dp))
                        if (line.last) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    is FeedLine.Fold -> {
                        TextButton(onClick = { line.row.first.key.let { k -> unfolded = if (line.open) unfolded - k else unfolded + k } }) {
                            val n = line.row.same.size
                            Text(if (line.open) stringResource(R.string.feed_only_one) else pluralStringResource(R.plurals.feed_more_like_this, countForPlural(n.toLong()), formatCount(n.toLong())))
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
            val error = state.error
            val allHidden = rows.isEmpty() && state.rows.isNotEmpty()
            when {
                error != null -> item(key = "error") { ErrorBox(error) { list.retry() } }
                state.loading && !state.refreshing -> item(key = "loading") { LoadingBox() }
                rows.isEmpty() && (!state.more || allHidden && ask) -> item(key = "empty") { EmptyBox(stringResource(if (allHidden) R.string.feed_all_hidden else empty)) }
            }
            if (ready && ask) item(key = "ask") { OutlinedButton(onClick = list::more, modifier = Modifier.padding(16.dp)) { Text(stringResource(R.string.feed_load_more)) } }
        }
    }
}
