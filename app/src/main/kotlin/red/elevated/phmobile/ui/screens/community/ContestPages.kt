package red.elevated.phmobile.ui.screens.community

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.filter
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import red.elevated.phmobile.R
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.data.sitePager
import red.elevated.phmobile.extractor.model.Contest
import red.elevated.phmobile.extractor.model.ContestEntry
import red.elevated.phmobile.extractor.model.HallOfFame
import red.elevated.phmobile.extractor.model.HallOfFamer
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.VideoCard
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.screens.LoadState
import red.elevated.phmobile.ui.screens.SiteViewModel
import red.elevated.phmobile.ui.screens.pagingStates
import red.elevated.phmobile.ui.theme.ThumbShape

internal fun contestRoute(of: Contest) = "community_contest?contest=${Uri.encode(json.encodeToString(Contest.serializer(), of))}&title=${Uri.encode(of.title)}"

/** One thing that is loaded once, and again when that failed. */
internal abstract class OnceViewModel<T>(app: Application) : SiteViewModel(app) {
    private val _state = MutableStateFlow(LoadState<T>(loading = true))
    val state: StateFlow<LoadState<T>> = _state.asStateFlow()

    protected abstract suspend fun fetch(): T

    fun load() {
        _state.value = LoadState(loading = true)
        viewModelScope.launch {
            _state.value = try {
                LoadState(offMain { fetch() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                LoadState(error = e)
            }
        }
    }
}

internal class ContestsViewModel(app: Application) : OnceViewModel<List<Contest>>(app) {
    init { load() }
    override suspend fun fetch() = c.api.contests()
}

internal class HallOfFameViewModel(app: Application) : OnceViewModel<HallOfFame>(app) {
    init { load() }
    override suspend fun fetch() = c.api.hallOfFame()
}

internal class ContestViewModel(app: Application) : SiteViewModel(app) {
    private var flow: Flow<PagingData<ContestEntry>>? = null
    /** Behind `cachedIn`, so that a new rule of what to hide shows without loading again. */
    fun entries(of: Contest) = flow ?: combine(sitePager(c::report) { page ->
        c.api.contestEntries(of, page).also { p -> c.previewAddresses.learn(p.items.map { it.video }) { c.api.contestEntries(of, page).items.map { it.video } } }
    }.cachedIn(viewModelScope), context.hideRules.matcher, c.notInterested) { all, rules, notInterested ->
        val hidden = Hidden(rules, notInterested)
        if (hidden.nothing) all else all.filter { !hidden.hides(it.video) }
    }.cachedIn(viewModelScope).also { flow = it } // cached once more: coming back to the page keeps its place
}

private fun LazyGridScope.headline(key: String, text: @Composable () -> String) = item(key = key, span = { GridItemSpan(maxLineSpan) }) {
    Text(text(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
}

/** The running contest, the earlier ones and the way to the hall of fame. */
@Composable
internal fun ContestsPage() {
    val nav = LocalAppNav.current
    val vm: ContestsViewModel = viewModel()
    val state by vm.state.collectAsState()
    val contests = state.data
    val error = state.error
    LazyVerticalGrid(GridCells.Adaptive(300.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "fame", span = { GridItemSpan(maxLineSpan) }) {
            Card(onClick = { nav.page("community_fame") }) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.EmojiEvents, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                        Text(stringResource(R.string.contest_fame), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.contest_fame_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        when {
            contests == null && error != null -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(error) { vm.load() } }
            contests == null -> item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
            contests.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { EmptyBox(stringResource(R.string.contest_empty)) }
            else -> {
                val (running, earlier) = contests.partition { it.date == null }
                if (running.isNotEmpty()) headline("running") { stringResource(R.string.contest_running) }
                items(running, key = { "running/${it.title}" }) { ContestCard(it) { nav.page(contestRoute(it)) } }
                if (earlier.isNotEmpty()) headline("earlier") { stringResource(R.string.contest_earlier) }
                items(earlier, key = { "earlier/${it.date}" }) { ContestCard(it) { nav.page(contestRoute(it)) } }
            }
        }
    }
}

@Composable
private fun ContestCard(of: Contest, onClick: () -> Unit) = Card(onClick = onClick) {
    // The banners carry their text in the picture: never cut.
    if (of.imageUrl != null) AsyncImage(of.imageUrl, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest))
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(of.title, style = MaterialTheme.typography.titleMedium)
        of.period?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** The videos of one contest. Voting happens on the site's page of an entry. */
@Composable
internal fun ContestPage(contest: Contest) {
    val nav = LocalAppNav.current
    val vm: ContestViewModel = viewModel(key = contest.date.orEmpty())
    val entries = vm.entries(contest).collectAsLazyPagingItems()
    val settings = rememberSettings()
    LazyVerticalGrid(GridCells.Adaptive(320.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(entries.itemCount, key = { i -> "${entries.peek(i)?.video?.viewKey}#$i" }, contentType = { "entry" }) { i ->
            val e = entries[i] ?: return@items
            Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    InitialAvatar(e.name, 36.dp, e.imageUrl)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(e.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        e.place?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    }
                    // Only the running contest takes votes.
                    val page = e.path
                    if (contest.date == null && page != null) OutlinedButton(onClick = { nav.sitePage(page, contest.title) }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Text(stringResource(R.string.contest_vote))
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.padding(start = 6.dp).size(16.dp))
                    }
                }
                VideoCard(e.video, settings, nav.video)
            }
        }
        pagingStates(entries, R.string.contest_no_entries)
    }
}

/** Who has won so far, and the videos they won with. */
@Composable
internal fun HallOfFamePage() {
    val nav = LocalAppNav.current
    val vm: HallOfFameViewModel = viewModel()
    val state by vm.state.collectAsState()
    val settings = rememberSettings()
    val hidden = rememberHidden()
    val fame = remember(state.data, hidden) { state.data?.let { f -> f.copy(videos = f.videos.filterNot(hidden::hides)) } }
    val error = state.error
    LazyVerticalGrid(GridCells.Adaptive(320.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            fame == null && error != null -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(error) { vm.load() } }
            fame == null -> item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
            fame.people.isEmpty() && fame.videos.isEmpty() -> item(span = { GridItemSpan(maxLineSpan) }) { EmptyBox(stringResource(R.string.contest_fame_empty)) }
            else -> {
                if (fame.people.isNotEmpty()) headline("winners") { stringResource(R.string.contest_winners) }
                items(fame.people.size, key = { i -> "${fame.people[i].path}#$i" }, contentType = { "winner" }) { i -> Winner(fame.people[i]) { fame.people[i].let { nav.profile(it.path, it.name) } } }
                if (fame.videos.isNotEmpty()) headline("videos") { stringResource(R.string.contest_winning_videos) }
                items(fame.videos, key = { it.viewKey }, contentType = { "video" }) { VideoCard(it, settings, nav.video, Modifier.clip(ThumbShape)) }
            }
        }
    }
}

@Composable
private fun Winner(of: HallOfFamer, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(ThumbShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
) {
    InitialAvatar(of.name, 64.dp, of.imageUrl)
    Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(of.name, style = MaterialTheme.typography.titleMedium)
        listOfNotNull(of.title, of.prize).takeIf { it.isNotEmpty() }?.let { Text(it.inOneLine(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 6.dp)) {
            Number(of.views, R.string.contest_views)
            Number(of.videos, R.string.contest_videos)
            Number(of.subscribers, R.string.contest_subscribers)
        }
    }
}

/** A number as the site writes it ("209M"), and what it counts. */
@Composable
private fun Number(value: String?, @StringRes label: Int) {
    if (value == null) return
    Column {
        Text(value, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
