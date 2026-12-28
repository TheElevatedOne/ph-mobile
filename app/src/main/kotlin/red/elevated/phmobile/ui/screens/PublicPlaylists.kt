package red.elevated.phmobile.ui.screens

import red.elevated.phmobile.extractor.model.FavouritePlaylistSort
import androidx.compose.runtime.mutableStateOf
import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.sitePager
import red.elevated.phmobile.extractor.model.PlaylistCard
import red.elevated.phmobile.extractor.model.PlaylistPeriod
import red.elevated.phmobile.extractor.model.PlaylistSort
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.countForPlural
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.components.viewsText
import red.elevated.phmobile.ui.labelRes
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.ui.theme.ThumbShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * What the user did to other people's playlists: liked / disliked / favourite. Kept on the device (the playlist
 * page doesn't say), applied at once, and sent to the site; changes that couldn't be sent are retried later.
 */
/**
 * Likes / dislikes / favourites of other people's playlists, kept on the device: one list per account (signed out
 * has its own). [account] is the signed-in account; [onAccount] switches the list on an account change. A change is
 * only sent to the site while the account that made it is signed in.
 */
class PlaylistMarks(
    private val filesDir: File,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val account: () -> String?,
    /** False (and says why) while privacy mode is on. */
    private val mayChange: () -> Boolean,
    private val api: () -> red.elevated.phmobile.extractor.SiteApi,
) {
    @Serializable
    data class Mark(val vote: Int? = null, val favourite: Boolean = false, val card: PlaylistCard? = null, val pending: Boolean = false)

    private val json = Json { ignoreUnknownKeys = true }
    private val ser = kotlinx.serialization.builtins.MapSerializer(Long.serializer(), Mark.serializer())

    private fun fileFor(acc: String?): File {
        if (acc == null) return File(filesDir, "playlist-marks.json")
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(acc.lowercase().toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        return File(File(filesDir, "playlist-marks").apply { mkdirs() }, "$hash.json")
    }

    @Volatile private var owner: String? = account()
    @Volatile private var file: File = fileFor(owner).also { target ->
        // Older versions kept one list for every account: it goes to the account signed in now (once).
        val legacy = File(filesDir, "playlist-marks.json")
        val marker = File(filesDir, "playlist-marks.migrated")
        if (!marker.exists()) {
            if (target != legacy && legacy.exists() && !target.exists()) legacy.renameTo(target)
            runCatching { marker.createNewFile() }
        }
    }
    private val _marks = MutableStateFlow(read(file))
    val marks: StateFlow<Map<Long, Mark>> = _marks.asStateFlow()

    private fun read(f: File): Map<Long, Mark> = runCatching { json.decodeFromString(ser, f.readText()) }.getOrDefault(emptyMap())

    /** The signed-in account changed: show that account's list. */
    @Synchronized fun onAccount(acc: String?) {
        if (acc == owner) return
        owner = acc
        file = fileFor(acc)
        _marks.value = read(file)
    }

    private fun save() {
        val f = file
        val m = _marks.value
        scope.launch(Dispatchers.IO) { runCatching { f.writeText(json.encodeToString(ser, m)) } }
    }

    @Synchronized private fun update(id: Long, f: (Mark) -> Mark) {
        _marks.value = _marks.value + (id to f(_marks.value[id] ?: Mark()))
        save()
    }

    /** Remembers [cards] the user favourited on the site (their favourites page), for offline use. */
    fun mirrorFavourites(cards: List<PlaylistCard>) {
        var m = _marks.value
        cards.forEach { c -> m = m + (c.id to (m[c.id] ?: Mark()).copy(favourite = true, card = c)) }
        _marks.value = m; save()
    }

    fun setFavourite(card: PlaylistCard?, id: Long, favourite: Boolean, onError: (Throwable) -> Unit = {}) {
        if (!mayChange()) return
        update(id) { it.copy(favourite = favourite, card = card ?: it.card, pending = true) }
        send(id, onError) { api().setPlaylistFavourite(id, favourite) }
    }

    /** Same vote again = take it back locally (the site has no "unrate"). */
    fun vote(id: Long, like: Boolean, onError: (Throwable) -> Unit = {}) {
        if (!mayChange()) return
        val v = if (like) 1 else 0
        if (_marks.value[id]?.vote == v) { update(id) { it.copy(vote = null) }; return }
        update(id) { it.copy(vote = v, pending = true) }
        send(id, onError) { api().ratePlaylist(id, like) }
    }

    private fun send(id: Long, onError: (Throwable) -> Unit, call: suspend () -> Unit) {
        val by = owner
        scope.launch(Dispatchers.IO) {
            // Never with another account's session (the user switched in between): it stays pending for its own.
            if (account() != by) return@launch
            runCatching { call() }
                .onSuccess { if (owner == by) update(id) { it.copy(pending = false) } }
                .onFailure { e -> kotlinx.coroutines.withContext(Dispatchers.Main) { onError(e) } }
        }
    }

    /** Re-sends changes that didn't reach the site (offline, rate limit), one after another. */
    fun retryPending() = scope.launch(Dispatchers.IO) {
        val by = owner
        if (by == null || account() != by) return@launch
        _marks.value.filter { it.value.pending }.forEach { (id, m) ->
            if (account() != by || owner != by) return@launch
            runCatching {
                api().setPlaylistFavourite(id, m.favourite)
                m.vote?.let { api().ratePlaylist(id, it == 1) }
            }.onSuccess { update(id) { it.copy(pending = false) } }.onFailure { if (it is red.elevated.phmobile.data.ProblemException) return@launch }
            kotlinx.coroutines.delay(1_500)
        }
    }
}

class PublicPlaylistsViewModel(app: Application) : SiteViewModel(app) {
    private val flows = HashMap<String, Flow<PagingData<PlaylistCard>>>()

    fun playlists(segment: Segment, sort: PlaylistSort, period: PlaylistPeriod): Flow<PagingData<PlaylistCard>> =
        flows.getOrPut("$segment|$sort|$period") { sitePager(c::report) { page -> c.api.publicPlaylists(sort, period, page) }.cachedIn(viewModelScope) }

    fun favourites(username: String, sort: FavouritePlaylistSort): Flow<PagingData<PlaylistCard>> = flows.getOrPut("fav|$username|$sort") {
        sitePager(c::report) { page -> c.api.favouritePlaylists(username, page, sort).also { c.playlistMarks.mirrorFavourites(it.items) } }.cachedIn(viewModelScope)
    }
}

/** Other people's playlists (`/playlists`): sort, period (straight only, default sort), in the current site part. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PublicPlaylistsScreen(onPlaylist: (PlaylistCard) -> Unit) {
    val c = LocalContext.current.container
    val vm: PublicPlaylistsViewModel = viewModel()
    val segment = c.api.segment
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var period by rememberSaveable { mutableIntStateOf(0) }
    val s = PlaylistSort.entries[sort]
    val showPeriod = s != PlaylistSort.MOST_RECENT
    val p = if (showPeriod) PlaylistPeriod.entries[period] else PlaylistPeriod.ALL
    val items = vm.playlists(segment, s, p).collectAsLazyPagingItems()
    PlaylistCardGrid(items.itemCount, { items[it] }, { items.peek(it)?.id }, onPlaylist, footer = { pagingStates(items, R.string.playlists_empty) }) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaylistSort.entries.forEachIndexed { i, o -> FilterChip(selected = sort == i, onClick = { sort = i }, label = { Text(stringResource(o.labelRes)) }) }
            }
            if (showPeriod) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaylistPeriod.entries.forEachIndexed { i, o -> FilterChip(selected = period == i, onClick = { period = i }, label = { Text(stringResource(o.labelRes)) }) }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
/** Playlists the user favourited: from the site when online, the saved copies otherwise. */
@Composable
fun FavouritePlaylistsScreen(username: String, onPlaylist: (PlaylistCard) -> Unit) {
    val c = LocalContext.current.container
    val vm: PublicPlaylistsViewModel = viewModel()
    var order by rememberSaveable { mutableStateOf(FavouritePlaylistSort.NEWEST) }
    val items = vm.favourites(username, order).collectAsLazyPagingItems()
    val marks by c.playlistMarks.marks.collectAsState()
    // Offline, or the site's list came back empty: what was saved on the device.
    val loaded = items.loadState.refresh is androidx.paging.LoadState.NotLoading && items.loadState.append.endOfPaginationReached
    if (items.itemCount == 0 && (items.loadState.refresh is androidx.paging.LoadState.Error || loaded)) {
        // Offline: what was saved.
        val saved = marks.values.filter { it.favourite }.mapNotNull { it.card }
        if (saved.isEmpty()) { EmptyBox(stringResource(R.string.playlists_favorites_none_saved)); return }
        PlaylistCardGrid(saved.size, { saved[it] }, { saved[it].id }, onPlaylist) {}
        return
    }
    PlaylistCardGrid(items.itemCount, { items[it] }, { items.peek(it)?.id }, onPlaylist, footer = { pagingStates(items, R.string.playlists_favorites_empty) }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FavouritePlaylistSort.entries.forEach { o -> FilterChip(selected = order == o, onClick = { order = o }, label = { Text(stringResource(o.labelRes)) }) }
        }
    }
}

@Composable
private fun PlaylistCardGrid(
    count: Int, item: (Int) -> PlaylistCard?, key: (Int) -> Long?, onPlaylist: (PlaylistCard) -> Unit,
    footer: androidx.compose.foundation.lazy.grid.LazyGridScope.() -> Unit = {}, header: @Composable () -> Unit,
) {
    LazyVerticalGrid(GridCells.Adaptive(170.dp), contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        item(span = { GridItemSpan(maxLineSpan) }) { header() }
        items(count, key = { i -> "${key(i)}#$i" }) { i ->
            val p = item(i) ?: return@items
            Column(Modifier.clickable { onPlaylist(p) }) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(ThumbShape).background(Color(0xFF111111))) {
                    AsyncImage(p.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    p.videoCount?.let {
                        Row(Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), ThumbShape).padding(horizontal = 5.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.PlaylistPlay, null, Modifier.size(14.dp), tint = Color.White)
                            Text(" $it", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }
                Text(p.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                val meta = listOfNotNull(p.views?.let { viewsText(it) }, p.favourites?.let { pluralStringResource(R.plurals.common_favorites, countForPlural(it), formatCount(it)) }).inOneLine()
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (p.performers.isNotEmpty()) Text(p.performers.joinToString(", "), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        footer()
    }
}

/** Like / dislike / favorite for someone else's playlist (shown on the playlist page). */
@Composable
fun PlaylistActions(playlistId: Long, title: String) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val marks by c.playlistMarks.marks.collectAsState()
    val m = marks[playlistId]
    val onError: (Throwable) -> Unit = { c.playback.message(resources.getString(R.string.playlist_sent_later, context.errorText(it))) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
        OutlinedButton(onClick = { c.playlistMarks.vote(playlistId, true, onError) }) {
            Icon(if (m?.vote == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, stringResource(R.string.playlist_like), tint = if (m?.vote == 1) Accent else MaterialTheme.colorScheme.onSurface)
        }
        OutlinedButton(onClick = { c.playlistMarks.vote(playlistId, false, onError) }) {
            Icon(if (m?.vote == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, stringResource(R.string.playlist_dislike), tint = if (m?.vote == 0) Accent else MaterialTheme.colorScheme.onSurface)
        }
        OutlinedButton(onClick = {
            val fav = m?.favourite != true
            c.playlistMarks.setFavourite(m?.card ?: PlaylistCard(playlistId, title, null, null, null, null), playlistId, fav, onError)
            c.playback.message(resources.getString(if (fav) R.string.playlist_favorite_added else R.string.playlist_favorite_removed))
        }) {
            Icon(if (m?.favourite == true) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, tint = if (m?.favourite == true) Accent else MaterialTheme.colorScheme.onSurface)
            Text(stringResource(if (m?.favourite == true) R.string.playlist_favorited else R.string.playlist_favorite), Modifier.padding(start = 8.dp))
        }
    }
}
