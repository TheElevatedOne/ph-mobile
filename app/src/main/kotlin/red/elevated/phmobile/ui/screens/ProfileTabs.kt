package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.SubscriptionKind
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.VideoRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Result of a one-shot load for a profile tab. */
private sealed interface Loaded<out T> { data object Loading : Loaded<Nothing>; data class Ok<T>(val value: T) : Loaded<T>; data class Failed(val e: Throwable) : Loaded<Nothing> }

@Composable
private fun <T> rememberLoad(vararg keys: Any?, load: suspend () -> T): Pair<Loaded<T>, () -> Unit> {
    var attempt by rememberSaveable { mutableStateOf(0) }
    val c = androidx.compose.ui.platform.LocalContext.current.container
    val state = produceState<Loaded<T>>(Loaded.Loading, *keys, attempt) {
        value = Loaded.Loading
        value = runCatching { withContext(Dispatchers.IO) { load() } }.fold({ Loaded.Ok(it) }, { c.report(it); Loaded.Failed(it) })
    }.value
    return state to { attempt++ }
}

/** Playlists, GIFs, Subscriptions, Activity and Achievements on a profile page, under the same header as Videos. */
@Composable
internal fun ProfileExtraTab(
    path: String,
    tab: ProfileTab,
    header: @Composable () -> Unit,
    onOpen: (VideoSummary) -> Unit,
    onGif: (GifSummary) -> Unit,
    onPlaylist: (Long, String) -> Unit,
    onProfile: (String, String) -> Unit,
) {
    val api = androidx.compose.ui.platform.LocalContext.current.container.api
    when (tab) {
        ProfileTab.GIFS -> {
            val vm: ChannelViewModel = viewModel(key = "channel:$path")
            val gifs = vm.gifs.collectAsLazyPagingItems()
            LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { header() }
                items(gifs.itemCount, key = { i -> "${gifs.peek(i)?.id}#$i" }) { i ->
                    gifs[i]?.let { g -> Box(Modifier.padding(4.dp)) { GifTile(g) { onGif(g) } } }
                }
                pagingStates(gifs, "No GIFs.")
            }
        }
        ProfileTab.PLAYLISTS -> {
            val (state, retry) = rememberLoad(path, tab) { api.userPlaylists(path) }
            TabList(header, state, retry, "No public playlists.") { list ->
                items(list, key = { it.id }) { p ->
                    Row(Modifier.fillMaxWidth().clickable { onPlaylist(p.id, p.title) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        coil3.compose.AsyncImage(p.thumbnailUrl, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.width(140.dp).aspectRatio(16f / 9f).clip(red.elevated.phmobile.ui.theme.ThumbShape))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            p.videoCount?.let { Text("$it videos", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
        ProfileTab.SUBSCRIPTIONS -> {
            var kind by rememberSaveable { mutableStateOf(SubscriptionKind.USERS) }
            val (state, retry) = rememberLoad(path, kind) { api.userSubscriptions(path, kind) }
            TabList(header = {
                Column {
                    header()
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SubscriptionKind.entries.forEach { k ->
                            FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.label) }, shape = CircleShape, border = null,
                                colors = red.elevated.phmobile.ui.theme.tabChipColors())
                        }
                    }
                }
            }, state, retry, "Nothing here.") { list ->
                items(list, key = { it.path }) { p -> PersonRow(p) { onProfile(p.path, p.name) } }
            }
        }
        ProfileTab.ACTIVITY -> {
            val (state, retry) = rememberLoad(path, tab) { api.profileStream(path) }
            TabList(header, state, retry, "No activity.") { list ->
                list.forEachIndexed { i, s ->
                    item(key = "s$i") {
                        Text(s.text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
                    }
                    items(s.videos, key = { "s$i-${it.viewKey}" }) { v -> VideoRow(v, onOpen) }
                    items(s.people, key = { "s$i-${it.path}" }) { p -> PersonRow(p) { onProfile(p.path, p.name) } }
                }
            }
        }
        ProfileTab.ACHIEVEMENTS -> {
            val (state, retry) = rememberLoad(path, tab) { api.profileAchievements(path) }
            TabList(header, state, retry, "No achievements.") { list ->
                // No key: two badges can share a title, and equal keys crash the list.
                items(list) { a ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.title, style = MaterialTheme.typography.titleSmall)
                            a.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        a.progress?.let { Text(it, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 12.dp)) }
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun <T> TabList(
    header: @Composable () -> Unit,
    state: Loaded<List<T>>,
    retry: () -> Unit,
    empty: String,
    content: androidx.compose.foundation.lazy.LazyListScope.(List<T>) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        item { header() }
        when (state) {
            Loaded.Loading -> item { LoadingBox() }
            is Loaded.Failed -> item { ErrorBox(state.e) { retry() } }
            is Loaded.Ok -> if (state.value.isEmpty()) item { EmptyBox(empty) } else content(state.value)
        }
    }
}

@Composable
private fun PersonRow(p: ProfileCard, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        InitialAvatar(p.name, 44.dp, p.imageUrl)
        Text(p.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
