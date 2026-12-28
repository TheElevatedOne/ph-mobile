package red.elevated.phmobile.ui.screens

import red.elevated.phmobile.ui.components.TextAndActions
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.components.sharePage
import red.elevated.phmobile.extractor.model.CommentOn
import red.elevated.phmobile.ui.components.MediaComments
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tag
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ViewComfy
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.paging.LoadState as PagingLoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.labelRes
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.ui.theme.accentOutline
import red.elevated.phmobile.ui.theme.ThumbShape
import red.elevated.phmobile.extractor.model.AlbumSort
import red.elevated.phmobile.extractor.model.AlbumSummary
import red.elevated.phmobile.extractor.model.GIF_PERIODS
import red.elevated.phmobile.extractor.model.GifSearchSort
import red.elevated.phmobile.extractor.model.GifSort
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.PhotoSegment
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.Short
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.ui.components.LeftToRight
import red.elevated.phmobile.ui.components.viewsText
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

// ---------------------------------------------------------------- shared bits

/** One ExoPlayer for a looping clip (GIFs, Shorts). Released with the composable. */
@OptIn(UnstableApi::class)
@Composable
internal fun rememberLoopPlayer(muted: Boolean): ExoPlayer {
    val context = LocalContext.current
    val c = context.container
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(c.mediaClient))))
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                volume = if (muted) 0f else 1f
                playWhenReady = true
            }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    return player
}

/**
 * Search field, [filters] and sort chips above a grid. While the field is open, [suggestions] stand below it, narrowed
 * down by what is typed; [onOpen] is the moment to load them.
 */
@Composable
private fun SearchAndSort(
    hint: String,
    query: String,
    onQuery: (String) -> Unit,
    @StringRes sorts: List<Int>,
    selected: Int,
    onSort: (Int) -> Unit,
    suggestions: List<String> = emptyList(),
    onOpen: () -> Unit = {},
    filters: (@Composable () -> Unit)? = null,
    belowSorts: (@Composable () -> Unit)? = null,
) {
    var text by rememberSaveable(query) { mutableStateOf(query) }
    var typing by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val fitting = remember(text, query, suggestions) { if (text.trim() == query) suggestions else suggestions.filter { it.contains(text.trim(), ignoreCase = true) } }
    // The grid it stands in has a margin of its own.
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (text.isNotEmpty()) IconButton(onClick = { text = ""; onQuery("") }) { Icon(Icons.Default.Close, stringResource(R.string.common_clear)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onQuery(text.trim()); focus.clearFocus() }),
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().onFocusChanged { typing = it.isFocused; if (it.isFocused) onOpen() },
        )
        if (typing && fitting.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fitting.forEach { tag ->
                SuggestionChip(onClick = { onQuery(tag); focus.clearFocus() }, label = { Text(tag) }, border = null,
                    colors = SuggestionChipDefaults.suggestionChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh))
            }
        }
        filters?.invoke()
        if (sorts.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sorts.forEachIndexed { i, label ->
                FilterChip(
                    selected = selected == i, onClick = { onSort(i) }, label = { Text(stringResource(label)) }, border = null,
                    colors = red.elevated.phmobile.ui.theme.tabChipColors(),
                )
            }
        }
        belowSorts?.invoke()
    }
}

/**
 * Waits a moment for the page's surface. A decoder that starts without one has to be moved over to it afterwards, which
 * takes longer and stays black on some devices.
 */
@OptIn(UnstableApi::class)
private suspend fun Player.awaitSurface() {
    kotlinx.coroutines.withTimeoutOrNull(400) { while (surfaceSize.width <= 0) kotlinx.coroutines.delay(16) }
}

/** Fills the page when that cuts off only a little of the picture (a portrait Short on almost any phone), else shows all of it. */
private val FillIfClose = object : ContentScale {
    override fun computeScaleFactor(srcSize: androidx.compose.ui.geometry.Size, dstSize: androidx.compose.ui.geometry.Size): androidx.compose.ui.layout.ScaleFactor {
        val w = dstSize.width / srcSize.width
        val h = dstSize.height / srcSize.height
        val s = if (maxOf(w, h) <= minOf(w, h) * 1.15f) maxOf(w, h) else minOf(w, h)
        return androidx.compose.ui.layout.ScaleFactor(s, s)
    }
}

/** Error / loading / empty rows shared by the paged grids. */
internal fun <T : Any> LazyGridScope.pagingStates(items: LazyPagingItems<T>, @StringRes empty: Int) {
    (items.loadState.refresh as? PagingLoadState.Error)?.let { err ->
        item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(err.error) { items.retry() } }
    }
    if (items.loadState.refresh is PagingLoadState.NotLoading && items.loadState.append.endOfPaginationReached && items.itemCount == 0) {
        item(span = { GridItemSpan(maxLineSpan) }) { EmptyBox(stringResource(empty)) }
    }
    if (items.loadState.append is PagingLoadState.Loading || items.loadState.refresh is PagingLoadState.Loading) {
        item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
    }
}

/** [description]: what the icon says for screen readers, where the [label] is only a number. */
@Composable
internal fun ActionPill(icon: ImageVector, label: String, active: Boolean = false, description: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).semantics { if (active) selected = true }
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, description, Modifier.size(18.dp), tint = if (active) Accent else MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun SharePill(path: String, title: String) {
    val context = LocalContext.current
    ActionPill(Icons.Default.Share, stringResource(R.string.common_share)) { sharePage(context, path, title) }
}

@Composable
internal fun TagChips(tags: List<Pair<String, String>>, onTag: (String) -> Unit, inset: Dp = 12.dp) {
    if (tags.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { (label, term) ->
            AssistChip(onClick = { onTag(term) }, label = { Text("#$label") }, border = null,
                colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh))
        }
    }
}

@Composable
private fun UploaderLine(u: UploaderRef?, onUploader: (UploaderRef) -> Unit) {
    u ?: return
    Row(
        Modifier.fillMaxWidth().clickable(enabled = u.path != null) { onUploader(u) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        red.elevated.phmobile.ui.components.InitialAvatar(u.name, 32.dp)
        Text(u.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).padding(start = 10.dp))
        red.elevated.phmobile.ui.components.UploaderBadges(u)
    }
}

// ---------------------------------------------------------------- GIFs

private val GIF_SORTS = listOf(GifSort.NEWEST to R.string.sort_newest, GifSort.MOST_VIEWED to R.string.sort_most_viewed, GifSort.TOP_RATED to R.string.sort_top_rated)
private val GIF_SEARCH_SORTS = listOf(GifSearchSort.RELEVANCE to R.string.sort_relevance, GifSearchSort.NEWEST to R.string.sort_newest,
    GifSearchSort.MOST_VIEWED to R.string.sort_most_viewed, GifSearchSort.TOP_RATED to R.string.sort_top_rated)

/** Explore → GIFs: search box, sort and period chips, grid. With [initialQuery] it is a search result page (tags). */
@Composable
fun GifsScreen(initialQuery: String?, onGif: (GifSummary) -> Unit) {
    val vm: MediaListViewModel = viewModel(key = "gifs:${initialQuery.orEmpty()}")
    var query by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    val searching = query.isNotBlank()
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var searchSort by rememberSaveable { mutableIntStateOf(0) }
    var chosenPeriod by rememberSaveable { mutableStateOf<Period?>(null) }
    // The trans GIFs have no orders of their own; searched there, they have them.
    val sorts = when {
        searching -> GIF_SEARCH_SORTS.map { it.second }
        LocalContext.current.container.api.segment == Segment.TRANS -> emptyList()
        else -> GIF_SORTS.map { it.second }
    }
    val usualPeriod = (if (searching) GIF_SEARCH_SORTS[searchSort].first.usualPeriod else GIF_SORTS[sort].first.usualPeriod).takeIf { sorts.isNotEmpty() }
    val period = chosenPeriod ?: usualPeriod ?: Period.ALL
    val items = (if (searching) vm.searchGifs(query, GIF_SEARCH_SORTS[searchSort].first, period) else vm.gifs(GIF_SORTS[sort].first, period)).collectAsLazyPagingItems()
    LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SearchAndSort(stringResource(R.string.gifs_search), query, { query = it }, sorts, if (searching) searchSort else sort,
                { if (searching) searchSort = it else sort = it }, belowSorts = if (usualPeriod != null) ({ PeriodChips(GIF_PERIODS, period) { chosenPeriod = it } }) else null)
        }
        items(items.itemCount, key = { i -> "${items.peek(i)?.id}#$i" }) { i ->
            val g = items[i] ?: return@items
            GifTile(g) { onGif(g) }
        }
        pagingStates(items, R.string.gifs_empty)
    }
}

/** The GIFs the account keeps on the site. */
@Composable
fun FavouriteGifsScreen(username: String, onGif: (GifSummary) -> Unit) {
    val vm: MediaListViewModel = viewModel(key = "favgifs:$username")
    val items = vm.favouriteGifs(username).collectAsLazyPagingItems()
    LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(items.itemCount, key = { i -> "${items.peek(i)?.id}#$i" }) { i ->
            val g = items[i] ?: return@items
            GifTile(g) { onGif(g) }
        }
        pagingStates(items, R.string.gifs_favorites_empty)
    }
}

/** Below the orders that are about a period. */
@Composable
private fun PeriodChips(periods: List<Period>, period: Period, onPick: (Period) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        periods.forEach { p ->
            FilterChip(selected = p == period, onClick = { onPick(p) }, label = { Text(stringResource(p.labelRes)) }, border = null,
                colors = red.elevated.phmobile.ui.theme.tabChipColors())
        }
    }
}

@Composable
internal fun GifTile(g: GifSummary, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(ThumbShape).background(Color(0xFF111111))) {
            AsyncImage(g.posterUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Text(stringResource(R.string.title_gif), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), ThumbShape).padding(horizontal = 5.dp, vertical = 1.dp))
        }
        if (g.title.isNotBlank()) Text(g.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp))
    }
}

@OptIn(UnstableApi::class)
@Composable
fun GifScreen(
    id: Long,
    onGif: (GifSummary) -> Unit,
    onSearch: (String) -> Unit,
    onUploader: (UploaderRef) -> Unit,
) {
    val playback = LocalContext.current.container.playback
    val vm: GifViewModel = viewModel(key = "gif:$id")
    LaunchedEffect(id) { vm.load(id) }
    val state by vm.state.collectAsState()
    val vote by vm.vote.collectAsState()
    val g = state.data
    when {
        g == null && state.error != null -> ErrorBox(state.error!!) { vm.load(id, force = true) }
        g == null -> LoadingBox()
        else -> LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val player = rememberLoopPlayer(muted = true)
                    LaunchedEffect(g.mp4Url, g.webmUrl) {
                        (g.mp4Url ?: g.webmUrl)?.let { player.setMediaItem(MediaItem.fromUri(it)); player.prepare(); player.play() }
                    }
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                        AsyncImage(g.posterUrl, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        ContentFrame(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit, shutter = {})
                    }
                    Text(g.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp))
                    val stats = listOfNotNull(g.views?.let { viewsText(it) }, g.ratingPercent?.let { stringResource(R.string.common_liked, it) }, g.addedText).inOneLine()
                    if (stats.isNotEmpty()) Text(stats, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionPill(if (vote == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, formatCount((g.likes ?: 0).toLong()), vote == 1, stringResource(R.string.common_like)) { vm.rate(true) }
                        ActionPill(if (vote == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, formatCount((g.dislikes ?: 0).toLong()), vote == 0, stringResource(R.string.common_dislike)) { vm.rate(false) }
                        ActionPill(if (g.isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, stringResource(if (g.isFavourite) R.string.photos_favorite else R.string.photos_favorite_add), g.isFavourite) { vm.toggleFavourite() }
                        MediaComments(CommentOn.GIF, g.id) { open -> ActionPill(Icons.AutoMirrored.Outlined.Comment, stringResource(R.string.common_comments), onClick = open) }
                        GifDownload(g)
                        SharePill("/gif/${g.id}", g.title)
                    }
                    g.sourceVideo?.let { src ->
                        val vkey = red.elevated.phmobile.extractor.parser.viewKeyOf(src.path)
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = vkey != null) { vkey?.let { playback.open(it, red.elevated.phmobile.extractor.model.VideoSummary(null, it, src.name, null, null, null, null, null), g.sourceSeconds) } }.padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.SmartDisplay, null, tint = Accent)
                            Column(Modifier.padding(start = 10.dp)) {
                                Text(g.sourceTimestamp?.let { stringResource(R.string.gifs_from_video_at, it) } ?: stringResource(R.string.gifs_from_video), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(src.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    UploaderLine(g.creator, onUploader)
                    TagChips(g.tags.map { it.name to it.path }, onSearch)
                    if (g.related.isNotEmpty()) Text(stringResource(R.string.gifs_related), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                }
            }
            items(g.related, key = { "rel${it.id}" }) { r -> Box(Modifier.padding(horizontal = 4.dp)) { GifTile(r) { onGif(r) } } }
        }
    }
}

// ---------------------------------------------------------------- Photos

private val ALBUM_SORTS = listOf(AlbumSort.FEATURED to R.string.sort_featured, AlbumSort.MOST_RECENT to R.string.sort_newest,
    AlbumSort.MOST_VIEWED to R.string.sort_most_viewed, AlbumSort.TOP_RATED to R.string.sort_top_rated)

@Composable
fun AlbumsScreen(initialQuery: String?, onAlbum: (AlbumSummary) -> Unit) {
    val vm: MediaListViewModel = viewModel(key = "albums:${initialQuery.orEmpty()}")
    val c = LocalContext.current.container
    var query by rememberSaveable { mutableStateOf(initialQuery.orEmpty()) }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    // Empty until something is chosen here: until then a search looks through more kinds than the list shows.
    var chosen by rememberSaveable { mutableStateOf(emptySet<PhotoSegment>()) }
    var verified by rememberSaveable { mutableStateOf(false) }
    val part = c.api.segment
    val kinds = chosen.ifEmpty { PhotoKinds.shown(part, searching = query.isNotBlank()) }
    val tags by vm.albumTags.collectAsState()
    val items = vm.albums(ALBUM_SORTS[sort].first, query.ifBlank { null }, kinds, verified).collectAsLazyPagingItems()
    LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            val lastOne = stringResource(R.string.photo_kinds_one)
            SearchAndSort(stringResource(R.string.photos_search), query, { query = it }, ALBUM_SORTS.map { it.second }, sort, { sort = it }, tags, vm::loadAlbumTags) {
                PhotoKindChips(kinds, verified, { verified = !verified }) { kind ->
                    val now = PhotoKinds.toggle(kinds, kind)
                    if (now == null) c.playback.message(lastOne) else { chosen = now; PhotoKinds.choose(part, now) }
                }
            }
        }
        items(items.itemCount, key = { i -> "${items.peek(i)?.id}#$i" }) { i ->
            val a = items[i] ?: return@items
            AlbumTile(a) { onAlbum(a) }
        }
        pagingStates(items, R.string.photos_no_albums)
    }
}

/** Albums by verified members only, and the kinds of albums, several at a time; the check mark tells them from the sort chips below, of which one is on. */
@Composable
private fun PhotoKindChips(shown: Set<PhotoSegment>, verified: Boolean, onVerified: () -> Unit, onToggle: (PhotoSegment) -> Unit) {
    // The colour of the label: a chip's own icon colour does not go with the light chips of the app's own look.
    val mark = if (red.elevated.phmobile.ui.theme.LocalMaterialStyle.current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.surface
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun Toggle(on: Boolean, @StringRes label: Int, onClick: () -> Unit) = FilterChip(selected = on, onClick = onClick, label = { Text(stringResource(label)) }, border = null,
            leadingIcon = if (on) ({ Icon(Icons.Default.Check, null, Modifier.size(FilterChipDefaults.IconSize), tint = mark) }) else null,
            colors = red.elevated.phmobile.ui.theme.tabChipColors())
        Toggle(verified, R.string.community_filters_members_verified, onVerified)
        PhotoSegment.entries.forEach { kind -> Toggle(kind in shown, PhotoKinds.label(kind)) { onToggle(kind) } }
    }
}

@Composable
internal fun AlbumTile(a: AlbumSummary, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 5f).clip(ThumbShape).background(Color(0xFF111111))) {
            AsyncImage(a.coverUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            a.photoCount?.let {
                Row(Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0xCC000000), ThumbShape).padding(horizontal = 5.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.PhotoLibrary, null, Modifier.size(12.dp), tint = Color.White)
                    Text(" $it", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        Text(a.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        a.ratingPercent?.let { Text(stringResource(R.string.common_liked, it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** What a multi-selection in a photo grid can do. */
enum class PhotoBulk(@StringRes val label: Int) { ADD_FAVOURITES(R.string.photos_favorite_add), REMOVE_FAVOURITES(R.string.photos_favorite_remove) }

/**
 * Photo grid like a phone's gallery: [Settings.photoColumns] per row (1 = a list where each photo keeps its own
 * aspect ratio, loaded at full size), long-press to start selecting, tap to add / remove, then [bulk] on all of them.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun PhotoGrid(
    items: LazyPagingItems<PhotoSummary>,
    @StringRes empty: Int,
    onPhoto: (PhotoSummary) -> Unit,
    bulk: PhotoBulk,
    header: (@Composable () -> Unit)? = null,
) {
    val c = LocalContext.current.container
    val settings by c.settings.settings.collectAsState(initial = red.elevated.phmobile.data.Settings())
    val columns = settings.photoColumns
    val vm: PhotoBulkViewModel = viewModel()
    val removed by vm.removed.collectAsState()
    val busy by vm.busy.collectAsState()
    val full by vm.fullUrls.collectAsState()
    var selected by remember { mutableStateOf(setOf<Long>()) }
    val selecting = selected.isNotEmpty()
    LazyVerticalGrid(GridCells.Fixed(columns), contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                header?.invoke()
                if (selecting) Row(
                    Modifier.fillMaxWidth().padding(4.dp).clip(ThumbShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Default.Close, stringResource(R.string.photos_select_clear)) }
                    TextAndActions(Modifier.weight(1f), actions = {
                        androidx.compose.material3.TextButton(enabled = !busy, onClick = {
                            vm.apply(bulk, selected.toList())
                            selected = emptySet()
                        }) { Text(stringResource(bulk.label)) }
                    }) { Text(pluralStringResource(R.plurals.photos_selected, selected.size, selected.size)) }
                } else PhotoColumnsPicker(columns) { n -> vm.setColumns(n) }
                if (busy) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        items(items.itemCount, key = { i -> "${items.peek(i)?.id}#$i" }) { i ->
            val p = items[i] ?: return@items
            if (p.id in removed) return@items
            val isSel = p.id in selected
            val click = Modifier.combinedClickable(
                onClick = { if (selecting) selected = if (isSel) selected - p.id else selected + p.id else onPhoto(p) },
                onLongClick = { selected = if (isSel) selected - p.id else selected + p.id },
            ).semantics { if (selecting) this.selected = isSel }
            val number = stringResource(R.string.media_photo_number, i + 1, items.itemCount)
            Box {
                if (columns == 1) {
                    // A list: the photo at its own aspect ratio, full size once fetched (one page at a time).
                    LaunchedEffect(p.id) { vm.wantFull(p.id) }
                    AsyncImage(full[p.id] ?: p.imageUrl, number, contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth().clip(ThumbShape).background(Color(0xFF111111)).then(click))
                } else {
                    AsyncImage(p.imageUrl, number, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(ThumbShape).background(Color(0xFF111111)).then(click))
                }
                if (selecting) Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape)
                        .background(if (isSel) Accent else Color(0x88000000)),
                    contentAlignment = Alignment.Center,
                ) { if (isSel) Icon(Icons.Default.Check, stringResource(R.string.photos_selected_mark), Modifier.size(16.dp), tint = Color.Black) }
            }
        }
        pagingStates(items, empty)
    }
}

/** 1 / 2 / 3 / 4 photos per row. */
@Composable
internal fun PhotoColumnsPicker(columns: Int, hint: String = stringResource(R.string.photos_select_hint), onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        listOf(1 to Icons.Default.ViewAgenda, 2 to Icons.Default.GridView, 3 to Icons.Default.Apps, 4 to Icons.Default.ViewComfy).forEach { (n, icon) ->
            IconButton(onClick = { onPick(n) }) {
                Icon(icon, if (n == 1) stringResource(R.string.photos_columns_list) else pluralStringResource(R.plurals.photos_columns, n, n), tint = if (n == columns) Accent else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun AlbumScreen(id: Long, onPhoto: (PhotoSummary) -> Unit, onSearch: (String) -> Unit, onUploader: (UploaderRef) -> Unit) {
    val vm: AlbumViewModel = viewModel(key = "album:$id")
    val items = vm.photos(id).collectAsLazyPagingItems()
    val header by vm.header.collectAsState()
    PhotoGrid(items, R.string.photos_album_empty, onPhoto, PhotoBulk.ADD_FAVOURITES, header = header.data?.let { a ->
        {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(a.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp))
                val stats = listOfNotNull(a.views?.let { viewsText(it) }, a.ratingPercent?.let { stringResource(R.string.common_liked, it) }).inOneLine()
                if (stats.isNotEmpty()) Text(stats, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp))
                UploaderLine(a.owner, onUploader)
                FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AlbumDownloadPill(a)
                    SharePill("/album/${a.id}", a.title)
                }
                TagChips(a.tags.map { it.name to it.path }, onSearch)
            }
        }
    })
}

@Composable
fun FavouritePhotosScreen(username: String, onPhoto: (PhotoSummary) -> Unit) {
    val vm: MediaListViewModel = viewModel(key = "favphotos:$username")
    PhotoGrid(vm.favouritePhotos(username).collectAsLazyPagingItems(), R.string.photos_favorites_empty, onPhoto, PhotoBulk.REMOVE_FAVOURITES)
}

/** One photo: pinch or double-tap to zoom; the arrows step to the album's previous / next photo. */
@Composable
fun PhotoScreen(id: Long, onAlbum: (Long, String) -> Unit, onUploader: (UploaderRef) -> Unit) {
    val vm: PhotoViewModel = viewModel(key = "photo:$id")
    var current by rememberSaveable { mutableLongStateOf(id) }
    LaunchedEffect(current) { vm.load(current) }
    val state by vm.state.collectAsState()
    val vote by vm.vote.collectAsState()
    val p = state.data?.takeIf { it.id == current }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black), contentAlignment = Alignment.Center) {
            var zoomed by remember(current) { mutableStateOf(false) }
            when {
                p != null -> androidx.compose.runtime.key(current) {
                    ZoomBox(Modifier.fillMaxSize(), onZoomed = { zoomed = it }) { AsyncImage(p.imageUrl, p.albumTitle, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                }
                state.error != null -> ErrorBox(state.error!!) { vm.load(current, force = true) }
                else -> LoadingBox()
            }
            if (p != null && !zoomed) {
                p.previousId?.let { prev ->
                    IconButton(onClick = { current = prev }, modifier = Modifier.align(Alignment.CenterStart).padding(4.dp).background(Color(0x88000000), CircleShape)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.photos_previous), tint = Color.White)
                    }
                }
                p.nextId?.let { next ->
                    IconButton(onClick = { current = next }, modifier = Modifier.align(Alignment.CenterEnd).padding(4.dp).background(Color(0x88000000), CircleShape)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, stringResource(R.string.photos_next), tint = Color.White)
                    }
                }
            }
        }
        p?.let {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                it.albumTitle?.let { t ->
                    Text(stringResource(R.string.photos_album, t), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(enabled = it.albumId != null) { it.albumId?.let { a -> onAlbum(a, t) } }.padding(horizontal = 16.dp))
                }
                val stats = listOfNotNull(it.views?.let { v -> viewsText(v) }, it.ratingPercent?.let { r -> stringResource(R.string.common_liked, r) }, it.addedText).inOneLine()
                if (stats.isNotEmpty()) Text(stats, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionPill(if (vote == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, formatCount((it.likes ?: 0).toLong()), vote == 1, stringResource(R.string.common_like)) { vm.rate(true) }
                    ActionPill(if (vote == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, formatCount((it.dislikes ?: 0).toLong()), vote == 0, stringResource(R.string.common_dislike)) { vm.rate(false) }
                    ActionPill(if (it.isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, stringResource(if (it.isFavourite) R.string.photos_favorite else R.string.photos_favorite_add), it.isFavourite) { vm.toggleFavourite() }
                    MediaComments(CommentOn.PHOTO, it.id) { open -> ActionPill(Icons.AutoMirrored.Outlined.Comment, stringResource(R.string.common_comments), onClick = open) }
                    PhotoDownload(it)
                    SharePill("/photo/${it.id}", it.albumTitle.orEmpty())
                }
                UploaderLine(it.owner, onUploader)
            }
        }
    }
}

// ---------------------------------------------------------------- Shorts

/**
 * Full-height vertical feed. One player follows the page that has settled; other pages show their poster.
 * Tap pauses / resumes. Tag pills switch to that tag's feed; the chip at the top returns to the main feed.
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortsScreen(
    onVideo: (viewKey: String, title: String) -> Unit,
    onUploader: (path: String, name: String) -> Unit,
    /** Shorts to start with (a link, an uploader's Shorts); [thenFeed]: the feed follows them. */
    keys: List<String> = emptyList(),
    thenFeed: Boolean = true,
) {
    val vm: ShortsViewModel = viewModel(key = "shorts:" + keys.joinToString(","))
    LaunchedEffect(vm) { vm.start(keys, thenFeed) }
    val state by vm.state.collectAsState()
    val comments by vm.comments.collectAsState()
    val context = LocalContext.current
    val c = context.container
    // The main video keeps its place but stops talking over the Shorts.
    LaunchedEffect(Unit) { c.playback.pauseHere() }
    val player = rememberLoopPlayer(muted = false)
    var paused by remember { mutableStateOf(false) }
    // Follows Settings → "Mute videos by default" when the feed opens; the speaker button then holds across swipes.
    var muted by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val prefs = c.settings.settings.collectAsState(initial = red.elevated.phmobile.data.Settings()).value
    val raiseSeek = prefs.raiseSeekBar
    val hideComments = prefs.hideComments
    LaunchedEffect(Unit) { if (muted == null) muted = c.settings.settings.first().muteByDefault }
    LaunchedEffect(muted) { player.volume = if (muted == true) 0f else 1f }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            state.items.isEmpty() && state.error != null -> ErrorBox(state.error!!, Modifier.align(Alignment.Center)) { vm.loadMore() }
            state.items.isEmpty() && (state.loading || !state.end) -> LoadingBox(Modifier.align(Alignment.Center))
            state.items.isEmpty() -> EmptyBox(state.tag?.let { stringResource(R.string.shorts_empty_tag, it.name) } ?: stringResource(R.string.shorts_empty), Modifier.align(Alignment.Center))
            else -> {
                val pager = rememberPagerState { state.items.size }
                LaunchedEffect(state.tag) { pager.scrollToPage(0) }
                // Restarted when a batch is appended: only switch the clip when the Short on screen really changed,
                // otherwise loading more would replay the one being watched from the start.
                var playingKey by remember { mutableStateOf<String?>(null) }
                // When a Short loops it comes back after the site's branded intro, not into it.
                var introMs by remember { mutableLongStateOf(0L) }
                DisposableEffect(player) {
                    val l = object : Player.Listener {
                        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && introMs > 0 && new.positionMs < introMs) player.seekTo(introMs)
                        }
                    }
                    player.addListener(l)
                    onDispose { player.removeListener(l) }
                }
                LaunchedEffect(pager, state.items) {
                    snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
                        val s = state.items.getOrNull(page) ?: return@collect
                        if (s.viewKey != playingKey) {
                            playingKey = s.viewKey
                            paused = false
                            introMs = s.introMs
                            // Like the site: straight into the action, not the opening of the scene.
                            player.setMediaItem(shortMediaItem(s), s.startMs)
                            player.awaitSurface()
                            player.prepare()
                            player.play()
                        }
                        if (page >= state.items.size - 3) vm.loadMore()
                    }
                }
                VerticalPager(pager, Modifier.fillMaxSize(), key = { state.items.getOrNull(it)?.viewKey ?: it }) { page ->
                    val s = state.items.getOrNull(page) ?: return@VerticalPager
                    // The video and its overlay end above a strip of their own for the seek bar, so the bar never
                    // runs through the title, tags or buttons, whatever the screen or text size.
                    var scrubLabel by remember { mutableStateOf<String?>(null) }
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(page) {
                            detectTapGestures(onTap = { paused = !paused; if (paused) player.pause() else player.play() })
                        }) {
                            AsyncImage(s.posterUrl, null, contentScale = FillIfClose, modifier = Modifier.fillMaxSize())
                            if (pager.settledPage == page) {
                                ContentFrame(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = FillIfClose,
                                    shutter = {}) // the poster stays until the first frame, instead of a black page
                                if (paused) Icon(Icons.Default.PlayArrow, stringResource(R.string.shorts_paused), Modifier.align(Alignment.Center).size(72.dp), tint = Color(0xCCFFFFFF))
                            }
                            ShortOverlay(s,
                                onLike = { vm.rate(s, true) }, onDislike = { vm.rate(s, false) }, onFavourite = { vm.toggleFavourite(s) },
                                onComments = if (hideComments) null else ({ vm.openComments(s) }),
                                onFull = { player.pause(); paused = true; onVideo(s.viewKey, s.title) },
                                onUploader = { s.uploaderPath?.let { p -> player.pause(); paused = true; onUploader(p, s.uploaderName ?: "") } },
                                onTag = { vm.showTag(it) },
                                onShare = { red.elevated.phmobile.ui.components.shareVideo(context, s.viewKey, s.title) },
                                onSubscribe = { vm.toggleSubscribe(s) })
                            // Time while dragging: over the video, centred, clear of the right-hand buttons.
                            scrubLabel?.let {
                                Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.align(Alignment.Center).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                                        .background(Color(0xCC000000)).padding(horizontal = 12.dp, vertical = 6.dp))
                            }
                        }
                        Box(Modifier.fillMaxWidth().background(Color.Black)) {
                            if (pager.settledPage == page) ShortsSeekBar(player, raiseSeek) { scrubLabel = it }
                            else Box(Modifier.fillMaxWidth().height(32.dp))
                        }
                    }
                }
            }
        }
        comments?.let { cs ->
            red.elevated.phmobile.video.CommentsSheet(
                count = state.items.firstOrNull { it.viewKey == cs.short.viewKey }?.commentCount ?: cs.list.size, comments = cs.list, loading = cs.loading,
                popular = cs.popular, canPost = true, onSort = vm::sortComments, onPost = vm::postComment, onVote = vm::rateComment,
                onDelete = vm::deleteComment, onDismiss = vm::closeComments,
            )
        }
        // Tag search (the site has no text search for Shorts): a field over the top of the feed.
        var searching by remember { mutableStateOf(false) }
        if (searching) {
            var text by remember { mutableStateOf("") }
            val focus = LocalFocusManager.current
            val requester = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { requester.requestFocus() }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text(stringResource(R.string.shorts_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { IconButton(onClick = { searching = false }) { Icon(Icons.Default.Close, stringResource(R.string.shorts_search_close)) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(text); searching = false; focus.clearFocus() }),
                shape = CircleShape,
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color(0xEE000000), unfocusedContainerColor = Color(0xEE000000),
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp).focusRequester(requester),
            )
        } else {
            // Top row like YouTube Shorts: the tag being shown left, sound and tag search right (the app bar above
            // already carries the title and the site search).
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val t = state.tag
                if (t != null) AssistChip(onClick = { vm.showTag(null) }, label = { Text(t.name) },
                    trailingIcon = { Icon(Icons.Default.Close, stringResource(R.string.shorts_all), Modifier.size(16.dp)) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = Color(0x99303030), labelColor = Color.White, trailingIconContentColor = Color.White),
                    border = null)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { muted = muted != true }) {
                    Icon(if (muted == true) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, stringResource(if (muted == true) R.string.common_unmute else R.string.common_mute), tint = Color.White)
                }
                IconButton(onClick = { searching = true }) { Icon(Icons.Default.Tag, stringResource(R.string.shorts_find_tag), tint = Color.White) }
            }
        }
    }
}

/**
 * The Short's progress along the bottom (like the site): tap or drag to jump; the time shows while dragging.
 * [raise]: Settings → Gestures → lift it above the system's gesture strip.
 */
@Composable
private fun ShortsSeekBar(player: ExoPlayer, raise: Boolean, onScrubLabel: (String?) -> Unit) {
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(player) {
        while (true) {
            pos = player.currentPosition.coerceAtLeast(0)
            dur = player.duration.takeIf { it > 0 } ?: 0
            kotlinx.coroutines.delay(200)
        }
    }
    Box(Modifier.fillMaxWidth().then(
        if (raise) Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.systemGestures.only(androidx.compose.foundation.layout.WindowInsetsSides.Bottom)) else Modifier,
    ).padding(horizontal = 8.dp)) {
        LeftToRight { red.elevated.phmobile.video.ThinSeekBar(
            progress = scrub ?: if (dur > 0) pos.toFloat() / dur else 0f,
            // A small dot always marks the position, like YouTube Shorts.
            showThumb = true,
            onScrub = { f ->
                scrub = f
                onScrubLabel("${red.elevated.phmobile.ui.components.formatDuration((f * dur).toLong() / 1000)} / ${red.elevated.phmobile.ui.components.formatDuration(dur / 1000)}")
            },
            onScrubEnd = { scrub?.let { f -> if (dur > 0) player.seekTo((f * dur).toLong()) }; scrub = null; onScrubLabel(null) },
            modifier = Modifier.padding(bottom = 10.dp),
        ) }
    }
}

private fun shortMediaItem(s: Short): MediaItem {
    // Prefer the site's default quality, else the tallest up to 1080p (the clips are portrait).
    val v = s.streams.firstOrNull { it.isDefault } ?: s.streams.filter { it.height <= 1920 }.maxByOrNull { it.height } ?: s.streams.first()
    return MediaItem.Builder().setUri(v.url).apply { if (v.format == StreamFormat.HLS) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
}

@Composable
private fun ShortOverlay(
    s: Short,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onFavourite: () -> Unit,
    onFull: () -> Unit,
    onUploader: () -> Unit,
    onTag: (red.elevated.phmobile.extractor.model.ShortTag) -> Unit,
    onShare: () -> Unit,
    onSubscribe: () -> Unit = {},
    onComments: (() -> Unit)? = null,
) {
    // YouTube Shorts layout: plain icons with their labels down the right, the uploader and title bottom-left.
    val shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), androidx.compose.ui.geometry.Offset(0f, 2f), 6f)
    val buttons: @Composable () -> Unit = {
        ShortButton(if (s.userVote == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, formatCount((s.likes ?: 0).toLong()), s.userVote == 1, stringResource(R.string.common_like), onLike)
        ShortButton(if (s.userVote == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, formatCount((s.dislikes ?: 0).toLong()), s.userVote == 0, stringResource(R.string.common_dislike), onDislike)
        if (onComments != null) ShortButton(Icons.AutoMirrored.Outlined.Comment, formatCount((s.commentCount ?: 0).toLong()), false, stringResource(R.string.common_comments), onComments)
        ShortButton(if (s.isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, stringResource(R.string.shorts_favorite), s.isFavourite, stringResource(R.string.shorts_favorite), onFavourite)
        ShortButton(Icons.Filled.Share, stringResource(R.string.common_share), false, stringResource(R.string.common_share), onShare)
        ShortButton(Icons.Default.SmartDisplay, stringResource(R.string.common_full_video), false, stringResource(R.string.shorts_open_video), onFull)
        // The uploader's picture as a small rounded square, like YouTube's sound / remix tile. TalkBack has the name at the bottom for that.
        s.uploaderName?.let { n ->
            Box(Modifier.clearAndSetSemantics { }.size(40.dp).clip(RoundedCornerShape(8.dp)).border(2.dp, Color.White, RoundedCornerShape(8.dp)).clickable(onClick = onUploader)) {
                if (s.uploaderAvatar != null) AsyncImage(s.uploaderAvatar, n, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else red.elevated.phmobile.ui.components.InitialAvatar(n, 40.dp, null)
            }
        }
    }
    val info: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.uploaderName?.let { n ->
                Row(Modifier.clip(CircleShape).clickable(onClick = onUploader), verticalAlignment = Alignment.CenterVertically) {
                    red.elevated.phmobile.ui.components.InitialAvatar(n, 34.dp, s.uploaderAvatar)
                    Text(n, color = Color.White, style = MaterialTheme.typography.titleSmall.copy(shadow = shadow), fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(start = 10.dp))
                    red.elevated.phmobile.ui.components.UploaderBadges(
                        UploaderRef(n, s.uploaderPath, red.elevated.phmobile.extractor.parser.VideoItemParser.uploaderType(s.uploaderPath), s.uploaderVerified), 16.dp)
                    // YouTube's Subscribe pill beside the name (white = not subscribed).
                    if (s.uploaderId != null) Text(
                        stringResource(if (s.isSubscribed) R.string.common_subscribed else R.string.common_subscribe),
                        color = if (s.isSubscribed) Color.White else Color.Black,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(start = 10.dp).clip(CircleShape)
                            .background(if (s.isSubscribed) Color(0x66303030) else Color.White)
                            .clickable(onClick = onSubscribe).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            Text(s.title, color = Color.White, style = MaterialTheme.typography.bodyMedium.copy(shadow = shadow), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (s.tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                s.tags.forEach { t ->
                    Text(t.name, color = Color.White, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.clip(CircleShape).background(Color(0x66303030)).clickable { onTag(t) }.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Shades so the white text and icons stay readable on bright clips.
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(120.dp)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0x66000000), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(260.dp)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
        when {
            maxHeight >= 470.dp -> {
                Column(Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (maxHeight >= 560.dp) 18.dp else 8.dp)) { buttons() }
                info(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 14.dp, end = 76.dp, bottom = 14.dp))
            }
            // Landscape: too low for the column of buttons, so they go in a row beside the title …
            maxWidth >= 600.dp -> Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 14.dp, end = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                info(Modifier.weight(1f).padding(end = 12.dp))
                buttons()
            }
            // … and in split screen, where that is too narrow as well, below it.
            else -> Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 8.dp)) {
                info(Modifier.fillMaxWidth())
                Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { buttons() }
            }
        }
    }
}

@Composable
private fun ShortButton(icon: ImageVector, label: String, active: Boolean, description: String, onClick: () -> Unit) {
    val shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), androidx.compose.ui.geometry.Offset(0f, 2f), 6f)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(56.dp, 96.dp).clip(RoundedCornerShape(12.dp)).semantics { if (active) selected = true }
        .clickable(role = Role.Button, onClick = onClick).padding(vertical = 2.dp)) {
        Icon(icon, description.takeIf { it != label }, tint = if (active) Accent else Color.White, modifier = Modifier.size(30.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium.copy(shadow = shadow), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp),
            // Large text: one long word gets smaller instead of breaking in the middle.
            maxLines = if (' ' in label) 2 else 1, autoSize = TextAutoSize.StepBased(8.sp, MaterialTheme.typography.labelMedium.fontSize))
    }
}
