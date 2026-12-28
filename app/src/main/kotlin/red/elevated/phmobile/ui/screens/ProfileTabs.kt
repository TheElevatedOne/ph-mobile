package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState as PagingLoadState
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.sitePager
import red.elevated.phmobile.extractor.model.AlbumSummary
import red.elevated.phmobile.extractor.model.Channel
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.Performer
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.SubscriptionKind
import red.elevated.phmobile.extractor.model.SubscriptionSort
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.parser.VideoItemParser
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.UploaderBadges
import red.elevated.phmobile.ui.components.VideoGrid
import red.elevated.phmobile.ui.components.videosText
import red.elevated.phmobile.ui.labelRes
import red.elevated.phmobile.ui.screens.community.MemberFeedPane
import red.elevated.phmobile.ui.screens.community.rememberSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Result of a one-shot load for a profile tab. */
private sealed interface Loaded<out T> { data object Loading : Loaded<Nothing>; data class Ok<T>(val value: T) : Loaded<T>; data class Failed(val e: Throwable) : Loaded<Nothing> }

@Composable
private fun <T> rememberLoad(vararg keys: Any?, load: suspend () -> T): Pair<Loaded<T>, () -> Unit> {
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val c = androidx.compose.ui.platform.LocalContext.current.container
    val state = produceState<Loaded<T>>(Loaded.Loading, *keys, attempt) {
        value = Loaded.Loading
        value = runCatching { withContext(Dispatchers.IO) { load() } }.fold({ Loaded.Ok(it) }, { c.report(it); Loaded.Failed(it) })
    }.value
    return state to { attempt++ }
}

/** Where the things on a profile page lead (videos open in the player). */
class ProfileNav(
    val onGif: (GifSummary) -> Unit,
    val onPlaylist: (id: Long, title: String) -> Unit,
    val onProfile: (path: String, name: String) -> Unit,
    val onAlbum: (AlbumSummary) -> Unit,
    val onPhoto: (PhotoSummary) -> Unit,
    /** Keys of the uploader's Shorts, the tapped one first. */
    val onShorts: (keys: List<String>) -> Unit,
)

/** The profile tabs that aren't video lists, under the same header as Videos. */
@Composable
internal fun ProfileExtraTab(
    path: String,
    profile: Channel?,
    tab: ProfileTab,
    header: @Composable () -> Unit,
    onOpen: (VideoSummary) -> Unit,
    nav: ProfileNav,
) {
    val api = androidx.compose.ui.platform.LocalContext.current.container.api
    when (tab) {
        ProfileTab.GIFS -> {
            val vm: ChannelViewModel = viewModel(key = "channel:$path")
            val gifs = vm.gifs.collectAsLazyPagingItems()
            val opened = androidx.compose.ui.platform.LocalContext.current.container.openedFrom
            val grid = rememberLazyGridState()
            ReturnToSeen(grid, vm.gifs, gifs, before = 1)
            LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), state = grid, contentPadding = PaddingValues(bottom = 8.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { header() }
                items(gifs.itemCount, key = { i -> "${gifs.peek(i)?.id}#$i" }) { i ->
                    gifs[i]?.let { g -> Box(Modifier.padding(4.dp)) { GifTile(g) { opened.gifs = OpenList(vm.gifs, i, g.id); nav.onGif(g) } } }
                }
                pagingStates(gifs, R.string.profile_no_gifs)
            }
        }
        ProfileTab.SHORTS -> {
            val channel = path.startsWith("/channels/")
            val id = if (channel) profile?.id else profile?.userId ?: profile?.id
            val (state, retry) = rememberLoad(path, tab, id) { if (id == null) emptyList() else api.uploaderShorts(id, channel) }
            LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) { header() }
                when (state) {
                    Loaded.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
                    is Loaded.Failed -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(state.e) { retry() } }
                    is Loaded.Ok -> if (state.value.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyBox(stringResource(R.string.profile_no_shorts)) }
                    else items(state.value.size, key = { i -> state.value[i].viewKey }) { i ->
                        val keys = state.value.map { it.viewKey }
                        ShortTile(state.value[i]) { nav.onShorts(keys.drop(i) + keys.take(i)) }
                    }
                }
            }
        }
        ProfileTab.PHOTOS -> {
            val vm: ChannelViewModel = viewModel(key = "channel:$path")
            // A plain user's photos are their favourites; models and pornstars have albums.
            if (path.startsWith("/users/")) PhotoGrid(vm.photos, R.string.profile_no_photos, nav.onPhoto, PhotoBulk.ADD_FAVOURITES, header = header)
            else {
                val albums = vm.albums.collectAsLazyPagingItems()
                LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
                    item(span = { GridItemSpan(maxLineSpan) }) { header() }
                    items(albums.itemCount, key = { i -> "${albums.peek(i)?.id}#$i" }) { i ->
                        albums[i]?.let { a -> Box(Modifier.padding(4.dp)) { AlbumTile(a) { nav.onAlbum(a) } } }
                    }
                    pagingStates(albums, R.string.profile_no_photos)
                }
            }
        }
        ProfileTab.PLAYLISTS -> {
            val (state, retry) = rememberLoad(path, tab) { api.userPlaylists(path) }
            TabList(header, state, retry, R.string.profile_no_playlists) { list ->
                items(list, key = { it.id }) { p ->
                    Row(Modifier.fillMaxWidth().clickable { nav.onPlaylist(p.id, p.title) }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        coil3.compose.AsyncImage(p.thumbnailUrl, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.width(140.dp).aspectRatio(16f / 9f).clip(red.elevated.phmobile.ui.theme.ThumbShape))
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            p.videoCount?.let { Text(videosText(it.toLong()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
        ProfileTab.SUBSCRIPTIONS -> SubscriptionList(path, nav.onProfile, header)
        ProfileTab.ACTIVITY -> MemberFeedPane(path, header = header)
        ProfileTab.CLIPS -> ClipsTab(path, profile?.name, header, onOpen)
        ProfileTab.ACHIEVEMENTS -> {
            val (state, retry) = rememberLoad(path, tab) { api.profileAchievements(path) }
            TabList(header, state, retry, R.string.profile_no_achievements) { list ->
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

/** Whom somebody follows: users and models, pornstars or channels, in the orders the site has for each. */
@Composable
internal fun SubscriptionList(path: String, onProfile: (path: String, name: String) -> Unit, header: @Composable () -> Unit = {}) {
    val api = androidx.compose.ui.platform.LocalContext.current.container.api
    var kind by rememberSaveable { mutableStateOf(SubscriptionKind.USERS) }
    var sort by rememberSaveable { mutableStateOf<SubscriptionSort?>(null) }
    val sorts = SubscriptionSort.of(kind)
    val (state, retry) = rememberLoad(path, kind, sort) { api.userSubscriptions(path, kind, sort) }
    TabList(header = {
        Column {
            header()
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip(sorts, sort ?: sorts.first(), sorts.first(), { stringResource(it.labelRes) }) { sort = it }
                SubscriptionKind.entries.forEach { k ->
                    FilterChip(selected = kind == k, onClick = { kind = k; sort = null }, label = { Text(stringResource(k.labelRes)) }, shape = CircleShape, border = null,
                        colors = red.elevated.phmobile.ui.theme.tabChipColors())
                }
            }
        }
    }, state, retry, R.string.common_nothing_here) { list ->
        items(list, key = { it.path }) { p -> PersonRow(p) { onProfile(p.path, p.name) } }
    }
}

/** The lists of a profile that only one of its tabs shows; each is loaded when that tab is opened. */
internal class ProfileListsViewModel(app: Application) : SiteViewModel(app) {
    private var coStars: Flow<PagingData<Performer>>? = null
    private var clipsOfOthers: Flow<PagingData<VideoSummary>>? = null

    fun coStars(path: String) = coStars ?: sitePager(c::report) { page -> c.api.coStars(path, page) }.cachedIn(viewModelScope).also { coStars = it }

    /** Clips other members made of a pornstar's videos. */
    fun clipsOfOthers(path: String) = clipsOfOthers ?: videos { page -> c.api.communityClips(path, page) }.also { clipsOfOthers = it }
}

/** Who a pornstar has made videos with. */
@Composable
internal fun CoStarsTab(path: String, header: @Composable () -> Unit, nav: ProfileNav) {
    val vm: ProfileListsViewModel = viewModel(key = "lists:$path")
    PerformerGrid(vm.coStars(path).collectAsLazyPagingItems(), nav.onProfile, stringResource(R.string.profile_no_co_stars), header)
}

/**
 * The clips a profile has uploaded. A pornstar's page has a second list: what other members cut out of the videos. Many
 * pornstars upload none themselves, so that list is the first to be seen when the other one is empty.
 */
@Composable
private fun ClipsTab(path: String, name: String?, header: @Composable () -> Unit, onOpen: (VideoSummary) -> Unit) {
    val channel: ChannelViewModel = viewModel(key = "channel:$path")
    val lists: ProfileListsViewModel = viewModel(key = "lists:$path")
    val settings = rememberSettings()
    val uploaded = channel.clips.collectAsLazyPagingItems()
    val both = path.startsWith("/pornstar/")
    /** What the user chose; null until then. */
    var chosen by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val none = uploaded.loadState.refresh is PagingLoadState.NotLoading && uploaded.loadState.append.endOfPaginationReached && uploaded.itemCount == 0
    val others = both && (chosen ?: none)
    val items = if (others) lists.clipsOfOthers(path).collectAsLazyPagingItems() else uploaded
    VideoGrid(items, settings, onOpen, header = {
        Column {
            header()
            if (both) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to (name?.let { stringResource(R.string.profile_clips_by, it) } ?: stringResource(R.string.profile_uploads)), true to stringResource(R.string.profile_clips_others)).forEach { (which, label) ->
                    FilterChip(selected = others == which, onClick = { chosen = which }, label = { Text(label) }, shape = CircleShape, border = null,
                        colors = red.elevated.phmobile.ui.theme.tabChipColors())
                }
            }
        }
    })
}

@Composable
private fun <T> TabList(
    header: @Composable () -> Unit,
    state: Loaded<List<T>>,
    retry: () -> Unit,
    @StringRes empty: Int,
    content: androidx.compose.foundation.lazy.LazyListScope.(List<T>) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        item { header() }
        when (state) {
            Loaded.Loading -> item { LoadingBox() }
            is Loaded.Failed -> item { ErrorBox(state.e) { retry() } }
            is Loaded.Ok -> if (state.value.isEmpty()) item { EmptyBox(stringResource(empty)) } else content(state.value)
        }
    }
}

@Composable
private fun PersonRow(p: ProfileCard, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        InitialAvatar(p.name, 44.dp, p.imageUrl)
        Text(p.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false).padding(start = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        UploaderBadges(UploaderRef(p.name, p.path, VideoItemParser.uploaderType(p.path), p.verified))
    }
}

/** A Short in an uploader's list: portrait picture with its length, title below. */
@Composable
private fun ShortTile(v: VideoSummary, onClick: () -> Unit) {
    Column(Modifier.padding(4.dp).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(red.elevated.phmobile.ui.theme.ThumbShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            coil3.compose.AsyncImage(v.thumbnailUrl, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            v.durationSeconds?.let {
                Text(red.elevated.phmobile.ui.components.formatDuration(it.toLong()), color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp))
            }
        }
        Text(v.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
    }
}
