package red.elevated.phmobile.ui.screens

import androidx.compose.material.icons.filled.Share
import red.elevated.phmobile.extractor.model.PerformerSearchSort
import red.elevated.phmobile.extractor.model.ChannelSearchSort
import red.elevated.phmobile.extractor.model.FavouriteSort
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Tune
import androidx.compose.foundation.layout.width
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.ChannelListSort
import red.elevated.phmobile.extractor.model.PerformerSort
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.LoadState as PagingLoadState
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.NameText
import red.elevated.phmobile.ui.components.VideoGrid
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.extractor.model.BrowseSort
import red.elevated.phmobile.extractor.model.ChannelSort
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.components.countForPlural
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.components.videosText
import red.elevated.phmobile.ui.components.viewsText
import red.elevated.phmobile.ui.labelRes

/** How long a partly watched video stays in "Continue watching" after it was last opened. */
private const val CONTINUE_WATCHING_MS = 24 * 60 * 60 * 1000L

/** null = recommendations. */
internal val HOME_TABS = listOf<Pair<BrowseSort?, Int>>(
    null to R.string.sort_all,
    BrowseSort.FEATURED to R.string.nav_home,
    BrowseSort.HOTTEST to R.string.sort_hottest,
    BrowseSort.MOST_VIEWED to R.string.sort_most_viewed,
    BrowseSort.TOP_RATED to R.string.sort_top_rated,
    BrowseSort.NEWEST to R.string.sort_newest,
    BrowseSort.LONGEST to R.string.sort_longest,
)

@Composable
fun HomeScreen(settings: Settings, onOpen: (VideoSummary) -> Unit, onExplore: () -> Unit = {}) {
    val vm: HomeViewModel = viewModel()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        // YouTube-style chip row
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Compass chip → Explore, like YouTube's chip row.
            FilterChip(
                selected = false, onClick = onExplore, border = null,
                label = { Icon(androidx.compose.material.icons.Icons.Outlined.Explore, stringResource(R.string.nav_explore)) },
                colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            RandomVideoChip()
            HOME_TABS.forEachIndexed { i, (_, label) ->
                FilterChip(
                    selected = tab == i,
                    onClick = { tab = i },
                    label = { Text(stringResource(label)) },
                    colors = red.elevated.phmobile.ui.theme.tabChipColors(),
                    border = null,
                )
            }
        }
        val c = androidx.compose.ui.platform.LocalContext.current.container
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val sort = HOME_TABS[tab].first
        val personal by vm.personal.collectAsState()
        var newest by rememberSaveable { mutableStateOf(false) }
        var chosenPeriod by rememberSaveable { mutableStateOf<Period?>(null) }
        val period = chosenPeriod ?: sort?.usualPeriod ?: Period.ALL
        val detected by vm.country.collectAsState()
        val items = when (sort) {
            null -> vm.recommended(newest)
            BrowseSort.HOTTEST -> vm.hottest(settings.hottestCountry)
            else -> vm.feed(sort, period)
        }.collectAsLazyPagingItems()
        // The tags above the videos of the site's front page. The videos come first; each new try of theirs is one for the tags.
        val tagsVm: HomeTagsViewModel = viewModel()
        val tags by tagsVm.tags.collectAsState()
        val wanted = (sort == null || sort == BrowseSort.FEATURED) && items.loadState.refresh is PagingLoadState.NotLoading
        LaunchedEffect(wanted) { if (wanted) tagsVm.load() }
        // "Continue watching": partly watched videos from local history, only on the default tab.
        val history by c.library.history.collectAsState()
        // A video leaves the row 24 hours after it was last opened; it stays in the watch history.
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                now = System.currentTimeMillis()
                kotlinx.coroutines.delay(60_000)
            }
        }
        val unfinished = remember(history, now) {
            history.filter {
                now - it.watchedAt < CONTINUE_WATCHING_MS &&
                    it.durationMs > 0 && it.positionMs > 10_000 && it.positionMs < it.durationMs * 0.95
            }.take(15)
        }
        VideoGrid(items, settings, onOpen, header = when (sort) {
            BrowseSort.HOTTEST -> ({
                Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp)) {
                    CountryChip(settings.hottestCountry.ifEmpty { detected ?: c.api.detectedCountry }, settings.hottestCountry) { picked -> scope.launch { c.settings.setHottestCountry(picked) } }
                }
            })
            null -> ({
                Column(Modifier.padding(bottom = if (unfinished.isEmpty()) 0.dp else 8.dp)) {
                    RecommendationChips(personal, newest, onPersonal = { on -> vm.setPersonal(on) { items.refresh() } }, onNewest = { newest = it })
                    HomeTags(tags)
                    if (unfinished.isNotEmpty()) {
                    Text(stringResource(R.string.home_continue), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(unfinished.size, key = { "cw" + unfinished[it].video.viewKey }) { i ->
                            val h = unfinished[i]
                            Column(Modifier.width(200.dp).clickable { onOpen(h.video) }) {
                                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(red.elevated.phmobile.ui.theme.ThumbShape).background(Color(0xFF111111))) {
                                    AsyncImage(red.elevated.phmobile.ui.components.thumbModel(h.video.viewKey, h.video.thumbnailUrl), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    red.elevated.phmobile.ui.components.WatchProgress(h.video.viewKey, Modifier.align(Alignment.BottomStart))
                                }
                                Text(h.video.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    }
                }
            })
            // A place for the tags until it is known that there are none: a header that comes later would be above what is seen.
            BrowseSort.FEATURED -> if (tags?.isEmpty() == true) null else ({ Column { HomeTags(tags) } })
            else -> if (sort.supportsPeriod) ({
                Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp)) {
                    ChoiceChip(Period.entries, period, sort.usualPeriod, { stringResource(it.labelRes) }) { chosenPeriod = it }
                }
            }) else null
        })
    }
}

/** Explore's sections. Each is also available as its own bottom-bar button (see NavDest). */
enum class ExploreSection(@StringRes val label: Int) {
    CATEGORIES(R.string.nav_categories), PERFORMERS(R.string.explore_performers), CHANNELS(R.string.nav_channels),
    PLAYLISTS(R.string.nav_playlists), GIFS(R.string.nav_gifs), PHOTOS(R.string.nav_photos), MORE(R.string.explore_more),
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BrowseScreen(
    onCategory: (path: String, title: String) -> Unit,
    onPerformer: (path: String, title: String) -> Unit,
    onChannel: (path: String, title: String) -> Unit,
    onFilter: () -> Unit = {},
    onGif: (red.elevated.phmobile.extractor.model.GifSummary) -> Unit = {},
    onAlbum: (red.elevated.phmobile.extractor.model.AlbumSummary) -> Unit = {},
    onPlaylist: (red.elevated.phmobile.extractor.model.PlaylistCard) -> Unit = {},
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val sections = ExploreSection.entries
    if (tab >= sections.size) tab = 0
    Column(Modifier.fillMaxSize()) {
        // Every section visible at once (wrapping chips), instead of a tab row that hides some off-screen.
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sections.forEachIndexed { i, sec ->
                FilterChip(
                    selected = tab == i, onClick = { tab = i }, label = { Text(stringResource(sec.label)) }, border = null,
                    colors = red.elevated.phmobile.ui.theme.tabChipColors(),
                )
            }
        }
        ExplorePane(sections[tab], onCategory, onPerformer, onChannel, onFilter, onGif, onAlbum, onPlaylist)
    }
}

@Composable
fun ExplorePane(
    section: ExploreSection,
    onCategory: (path: String, title: String) -> Unit,
    onPerformer: (path: String, title: String) -> Unit,
    onChannel: (path: String, title: String) -> Unit,
    onFilter: () -> Unit,
    onGif: (red.elevated.phmobile.extractor.model.GifSummary) -> Unit,
    onAlbum: (red.elevated.phmobile.extractor.model.AlbumSummary) -> Unit,
    onPlaylist: (red.elevated.phmobile.extractor.model.PlaylistCard) -> Unit = {},
) {
    val segment = androidx.compose.ui.platform.LocalContext.current.container.api.segment
    val site = when (section) {
        ExploreSection.PLAYLISTS -> red.elevated.phmobile.extractor.model.SiteSection.PLAYLISTS
        ExploreSection.CATEGORIES -> red.elevated.phmobile.extractor.model.SiteSection.CATEGORIES
        ExploreSection.PERFORMERS -> red.elevated.phmobile.extractor.model.SiteSection.PORNSTARS
        ExploreSection.CHANNELS -> red.elevated.phmobile.extractor.model.SiteSection.CHANNELS
        ExploreSection.GIFS -> red.elevated.phmobile.extractor.model.SiteSection.GIFS
        ExploreSection.PHOTOS -> red.elevated.phmobile.extractor.model.SiteSection.PHOTOS
        // These lists are the same in every part of the site, or know the part themselves.
        ExploreSection.MORE -> null
    }
    Column(Modifier.fillMaxSize()) {
        if (site != null) red.elevated.phmobile.ui.SegmentNotice(segment, site)
        Box(Modifier.weight(1f)) { ExplorePaneContent(section, onCategory, onPerformer, onChannel, onFilter, onGif, onAlbum, onPlaylist) }
    }
}

@Composable
private fun ExplorePaneContent(
    section: ExploreSection,
    onCategory: (path: String, title: String) -> Unit,
    onPerformer: (path: String, title: String) -> Unit,
    onChannel: (path: String, title: String) -> Unit,
    onFilter: () -> Unit,
    onGif: (red.elevated.phmobile.extractor.model.GifSummary) -> Unit,
    onAlbum: (red.elevated.phmobile.extractor.model.AlbumSummary) -> Unit,
    onPlaylist: (red.elevated.phmobile.extractor.model.PlaylistCard) -> Unit,
) {
    when (section) {
        ExploreSection.PLAYLISTS -> PublicPlaylistsScreen(onPlaylist)
        ExploreSection.CATEGORIES -> CategoriesPane(onCategory, onFilter)
        ExploreSection.PERFORMERS -> PerformersPane(onPerformer)
        ExploreSection.CHANNELS -> ChannelsPane(onChannel)
        ExploreSection.GIFS -> GifsScreen(null, onGif)
        ExploreSection.PHOTOS -> AlbumsScreen(null, onAlbum)
        ExploreSection.MORE -> MoreListsPane(onCategory)
    }
}

@Composable
fun CategoriesPane(onCategory: (path: String, title: String) -> Unit, onFilter: () -> Unit) {
    val vm: BrowseViewModel = viewModel()
    val state by vm.categories.collectAsState()
    when {
        state.data == null && state.loading -> LoadingBox()
        state.data == null && state.error != null -> ErrorBox(state.error!!) { vm.loadCategories() }
        else -> LazyVerticalGrid(GridCells.Adaptive(160.dp), contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton(onClick = onFilter, modifier = Modifier.fillMaxWidth()) {
                    Icon(androidx.compose.material.icons.Icons.Default.Tune, null)
                    Text(stringResource(R.string.explore_filter), Modifier.padding(start = 8.dp))
                }
            }
            items(state.data.orEmpty(), key = { it.path }) { cat ->
                Column(Modifier.clickable { onCategory(cat.path, cat.name) }) {
                    AsyncImage(cat.imageUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(red.elevated.phmobile.ui.theme.ThumbShape).background(Color.Black))
                    Text(cat.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    cat.videoCount?.let { Text(videosText(it), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
fun PerformersPane(onPerformer: (path: String, title: String) -> Unit) {
    val vm: BrowseViewModel = viewModel()
    val filters by vm.performerFilters.collectAsState()
    val search by vm.performerSearch.collectAsState()
    val (query, order) = search
    val items = (if (query.isBlank()) vm.performers else vm.foundPerformers).collectAsLazyPagingItems()
    PerformerGrid(items, onPerformer, none = if (query.isBlank()) null else stringResource(R.string.search_directory_none, query)) {
        DirectorySearch(query, R.string.search_pornstars) { vm.performerSearch.value = it to order }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isBlank()) {
                ChoiceChip(PerformerSort.entries, filters.sort, PerformerSort.POPULAR, { stringResource(it.labelRes) }) { vm.performerFilters.value = filters.copy(sort = it) }
                PerformerFilterChip(filters) { vm.performerFilters.value = it }
            } else ChoiceChip(PerformerSearchSort.entries, order, PerformerSearchSort.RELEVANCE, { stringResource(it.labelRes) }) { vm.performerSearch.value = query to it }
        }
    }
}

/** Pornstars and models with round pictures and centred names. [none]: what to say when there are none. */
@Composable
fun PerformerGrid(items: androidx.paging.compose.LazyPagingItems<red.elevated.phmobile.extractor.model.Performer>, onPerformer: (path: String, title: String) -> Unit, none: String? = null, header: @Composable () -> Unit = {}) {
    LazyVerticalGrid(GridCells.Adaptive(120.dp), contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { Column { header() } }
        (items.loadState.refresh as? PagingLoadState.Error)?.let { err ->
            item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(err.error) { items.retry() } }
        }
        if (none != null && items.itemCount == 0 && items.loadState.refresh is PagingLoadState.NotLoading) {
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyBox(none) }
        }
        items(items.itemCount, key = { i -> "${items.peek(i)?.path}#$i" }) { i ->
            val p = items[i] ?: return@items
            Column(Modifier.clickable { onPerformer(p.path, p.name) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(p.imageUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(Color.Black))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
                    red.elevated.phmobile.ui.components.UploaderBadges(
                        red.elevated.phmobile.extractor.model.UploaderRef(p.name, p.path, red.elevated.phmobile.extractor.parser.VideoItemParser.uploaderType(p.path), p.verified))
                }
                p.videoCountText?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (items.loadState.append is PagingLoadState.Loading || items.loadState.refresh is PagingLoadState.Loading) {
            item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
        }
    }
}

/** Looks something up in a list. [query] is what is shown now; clearing the field brings the whole list back. */
@Composable
internal fun DirectorySearch(query: String, @StringRes hint: Int, onSearch: (String) -> Unit) {
    var text by androidx.compose.runtime.saveable.rememberSaveable(query) { mutableStateOf(query) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    androidx.compose.material3.OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(bottom = 8.dp), singleLine = true, shape = CircleShape,
        placeholder = { Text(stringResource(hint), maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Search, null) },
        trailingIcon = if (text.isEmpty()) null else { { androidx.compose.material3.IconButton(onClick = { text = ""; onSearch("") }) { Icon(androidx.compose.material.icons.Icons.Default.Close, stringResource(R.string.common_clear)) } } },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { keyboard?.hide(); onSearch(text.trim()) }),
    )
}

/** A chip that opens a menu to pick one of [options]; it looks selected when the choice isn't the [default] one. */
@Composable
internal fun <T> ChoiceChip(options: List<T>, value: T, default: T?, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    var open by androidx.compose.runtime.remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = value != default, onClick = { open = true }, label = { Text(label(value)) }, shape = CircleShape,
            trailingIcon = { Icon(androidx.compose.material.icons.Icons.Default.ArrowDropDown, null) },
            colors = red.elevated.phmobile.ui.theme.tabChipColors(), border = null)
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> androidx.compose.material3.DropdownMenuItem(text = { Text(label(o)) }, onClick = { open = false; onPick(o) }) }
        }
    }
}

@Composable
fun ChannelsPane(onChannel: (path: String, title: String) -> Unit) {
    val vm: BrowseViewModel = viewModel()
    val order by vm.channelSort.collectAsState()
    val search by vm.channelSearch.collectAsState()
    val (query, found) = search
    val items = (if (query.isBlank()) vm.channels else vm.foundChannels).collectAsLazyPagingItems()
    LazyVerticalGrid(GridCells.Adaptive(120.dp), contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                DirectorySearch(query, R.string.search_channels) { vm.channelSearch.value = it to found }
                if (query.isNotBlank()) {
                    ChoiceChip(ChannelSearchSort.entries, found, ChannelSearchSort.RELEVANCE, { stringResource(it.labelRes) }) { vm.channelSearch.value = query to it }
                } else Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChannelListSort.entries.forEach { s ->
                        FilterChip(selected = order.first == s, onClick = { vm.channelSort.value = s to 'a' }, label = { Text(stringResource(s.labelRes)) }, shape = CircleShape,
                            colors = red.elevated.phmobile.ui.theme.tabChipColors(), border = null)
                    }
                }
                // The site lists A–Z one letter at a time.
                if (query.isBlank() && order.first == ChannelListSort.NAME) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (('a'..'z') + '#').forEach { l ->
                            FilterChip(selected = order.second == l, onClick = { vm.channelSort.value = ChannelListSort.NAME to l }, label = { Text(l.uppercase()) }, shape = CircleShape,
                                colors = red.elevated.phmobile.ui.theme.tabChipColors(), border = null)
                        }
                    }
                }
            }
        }
        (items.loadState.refresh as? PagingLoadState.Error)?.let { err ->
            item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(err.error) { items.retry() } }
        }
        if (query.isNotBlank() && items.itemCount == 0 && items.loadState.refresh is PagingLoadState.NotLoading) {
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyBox(stringResource(R.string.search_channels_none, query)) }
        }
        items(items.itemCount, key = { i -> "${items.peek(i)?.path}#$i" }) { i ->
            val ch = items[i] ?: return@items
            Column(Modifier.clickable { onChannel(ch.path, ch.name) }) {
                AsyncImage(ch.imageUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(red.elevated.phmobile.ui.theme.ThumbShape).background(Color.Black))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Text(ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    red.elevated.phmobile.ui.components.UploaderBadges(red.elevated.phmobile.extractor.model.UploaderRef(ch.name, ch.path, red.elevated.phmobile.extractor.model.UploaderType.CHANNEL))
                }
                ch.rank?.let { Text("#$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (items.loadState.append is PagingLoadState.Loading || items.loadState.refresh is PagingLoadState.Loading) {
            item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
        }
    }
}

/** Lists of videos. [title]: for the user's own lists; the others are named by the site. */
enum class ListKind(@StringRes val title: Int? = null) {
    CATEGORY, PERFORMER, FAVORITES(R.string.title_favorites), LIKED(R.string.title_liked), PLAYLIST, WATCH_LATER(R.string.title_watch_later)
}

@Composable
fun VideoListScreen(kind: ListKind, arg: String, settings: Settings, onOpen: (VideoSummary) -> Unit) {
    val vm: VideoListViewModel = viewModel(key = "$kind:$arg")
    val flow = when (kind) {
        ListKind.CATEGORY -> vm.categoryVideos(arg)
        ListKind.PERFORMER -> vm.performerVideos(arg)
        ListKind.FAVORITES -> vm.favorites(arg)
        ListKind.LIKED -> vm.liked()
        ListKind.PLAYLIST -> vm.playlist(arg.toLong())
        ListKind.WATCH_LATER -> vm.watchLater()
    }
    val compact = kind in setOf(ListKind.FAVORITES, ListKind.LIKED, ListKind.WATCH_LATER, ListKind.PLAYLIST)
    val items = flow.collectAsLazyPagingItems()
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Local-first (SyncQueue): rows disappear at once, the change is queued for the site, Undo puts it back.
    val local by c.sync.state.collectAsState()
    var hidden by remember { androidx.compose.runtime.mutableStateOf(setOf<String>()) }
    val removeType = when (kind) {
        ListKind.FAVORITES -> red.elevated.phmobile.data.PendingAction.Type.FAV_REMOVE
        ListKind.WATCH_LATER -> red.elevated.phmobile.data.PendingAction.Type.WATCH_LATER_REMOVE
        ListKind.LIKED -> red.elevated.phmobile.data.PendingAction.Type.UNLIKE
        else -> null
    }
    val addType = when (kind) {
        ListKind.FAVORITES -> red.elevated.phmobile.data.PendingAction.Type.FAV_ADD
        ListKind.WATCH_LATER -> red.elevated.phmobile.data.PendingAction.Type.WATCH_LATER_ADD
        else -> null
    }
    val pendingRemoved = local.pending.filter { it.type == removeType }.map { it.video.viewKey }.toSet()
    val loadedKeys = items.itemSnapshotList.items.map { it.viewKey }.toSet()
    val pendingAdded = local.pending.filter { it.type == addType && it.video.viewKey !in loadedKeys }.map { it.video }.reversed()

    fun removeLocally(v: VideoSummary, label: String, doIt: () -> Unit, undo: () -> Unit) {
        if (!c.mayChange()) return
        doIt()
        hidden = hidden + v.viewKey
        c.playback.undoable(label) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { undo(); hidden = hidden - v.viewKey }
        }
    }

    val order by vm.favouriteSort.collectAsState()
    // The own lists can be played like a playlist: from the first video, or mixed.
    val name = kind.title?.let { stringResource(it) }
    val playable = name != null && pendingAdded.size + items.itemCount > 0
    fun play(shuffle: Boolean) {
        val all = (pendingAdded + items.itemSnapshotList.items).filter { it.viewKey !in hidden + pendingRemoved }
        c.playback.playQueue(if (shuffle) all.shuffled() else all, null, name.orEmpty())
    }
    var clearing by remember { androidx.compose.runtime.mutableStateOf(false) }
    if (clearing) androidx.compose.material3.AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text(stringResource(R.string.playlist_remove_watched_title)) },
        text = { Text(stringResource(R.string.playlist_remove_watched_text, name.orEmpty())) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                clearing = false
                if (c.mayChange()) c.userAction {
                    runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.api.removeWatchedFromWatchLater() } }
                        .onSuccess { c.playback.message(resources.getString(R.string.playlist_emptied)); items.refresh() }
                        .onFailure { c.report(it); c.playback.message(context.errorText(it)) }
                }
            }) { Text(stringResource(R.string.common_remove)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { clearing = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
    VideoGrid(
        items, settings, onOpen, compact = compact,
        hidden = hidden + pendingRemoved,
        header = if (!playable && kind != ListKind.FAVORITES) null else {
            {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        if (playable) {
                            androidx.compose.material3.FilledTonalButton(onClick = { play(shuffle = false) }) { Text(stringResource(R.string.playlist_play_all)) }
                            androidx.compose.material3.FilledTonalButton(onClick = { play(shuffle = true) }) { Text(stringResource(R.string.playlist_shuffle)) }
                        }
                        if (kind == ListKind.FAVORITES) ChoiceChip(FavouriteSort.entries, order, FavouriteSort.NEWEST, { stringResource(it.labelRes) }) { vm.favouriteSort.value = it }
                        if (kind == ListKind.WATCH_LATER) androidx.compose.material3.TextButton(onClick = { clearing = true }) { Text(stringResource(R.string.playlist_remove_watched)) }
                    }
                    if (pendingAdded.isNotEmpty()) Text(stringResource(R.string.card_added_in_app), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                    pendingAdded.forEach { v -> red.elevated.phmobile.ui.components.VideoRow(v, onOpen) }
                }
            }
        },
        rowTrailing = { v ->
            when (kind) {
                ListKind.WATCH_LATER -> RowMenu(v, stringResource(R.string.card_watch_later_remove)) {
                    removeLocally(v, resources.getString(R.string.card_watch_later_removed), { c.sync.setWatchLater(v, false) }, { c.sync.setWatchLater(v, true) })
                }
                ListKind.FAVORITES -> RowMenu(v, stringResource(R.string.card_favorites_remove)) {
                    removeLocally(v, resources.getString(R.string.card_favorites_removed), { c.sync.setFavourite(v, false) }, { c.sync.setFavourite(v, true) })
                }
                // widgets-rating-like-fav.js: liking an already-liked video again is the site's "unlike".
                ListKind.LIKED -> RowMenu(v, stringResource(R.string.card_liked_remove)) {
                    removeLocally(v, resources.getString(R.string.card_liked_removed), { c.sync.setVote(v, null) }, { c.sync.setVote(v, true) })
                }
                else -> RowMenu(v, null, null)
            }
        },
    )
}

/** ⋮ menu for library rows: remove (where the list supports it), save to playlist, share. */
@Composable
internal fun RowMenu(v: VideoSummary, removeLabel: String?, onRemove: (() -> Unit)?) {
    var menu by remember { androidx.compose.runtime.mutableStateOf(false) }
    var saving by remember { androidx.compose.runtime.mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    Box {
        androidx.compose.material3.IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
            Icon(androidx.compose.material.icons.Icons.Default.MoreVert, stringResource(R.string.common_more))
        }
        androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (onRemove != null && removeLabel != null) androidx.compose.material3.DropdownMenuItem(text = { Text(removeLabel) }, onClick = { menu = false; onRemove() })
            androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.card_save_to_playlist)) }, onClick = { menu = false; saving = true })
            androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.common_share)) }, onClick = { menu = false; red.elevated.phmobile.ui.components.shareVideo(context, v.viewKey, v.title) })
        }
        if (saving) red.elevated.phmobile.video.SaveToPlaylistFlow(v) { saving = false }
    }
}

@Composable
fun ChannelScreen(
    path: String, settings: Settings, onOpen: (VideoSummary) -> Unit, nav: ProfileNav, performer: Boolean = false,
) {
    val vm: ChannelViewModel = viewModel(key = "channel:$path")
    vm.init(path, performer) // before the first page loads
    val header by vm.header.collectAsState()
    val sort by vm.sort.collectAsState()
    val items = vm.videos.collectAsLazyPagingItems()
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(ProfileTab.VIDEOS) }
    val tabs = profileTabs(path, header.data)
    val current = if (tab in tabs) tab else ProfileTab.VIDEOS
    val account by androidx.compose.ui.platform.LocalContext.current.container.accounts.active.collectAsState()
    /** The page of the account in use, which can't subscribe to itself. */
    val own = path.startsWith("/users/") && path.trimEnd('/').substringAfterLast('/').equals(account, ignoreCase = true)
    val headerContent: @Composable () -> Unit = {
        // Current YouTube channel layout: rounded banner, big avatar + name + stats, full-width
        // Subscribe pill, tabs, then sort chips.
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            header.data?.let { ch ->
                ch.coverUrl?.let {
                    AsyncImage(it, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().aspectRatio(6.2f).clip(red.elevated.phmobile.ui.theme.ThumbShape))
                }
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    red.elevated.phmobile.ui.components.InitialAvatar(ch.name, 72.dp, ch.avatarUrl)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        NameText(ch.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        val stats = listOfNotNull(
                            ch.subscriberCount?.let { pluralStringResource(R.plurals.common_subscribers, countForPlural(it), formatCount(it)) },
                            ch.videoViews?.let { viewsText(it) },
                        ).inOneLine()
                        if (stats.isNotEmpty()) Text(stats, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    red.elevated.phmobile.ui.LinksButton(ch.links)
                    ProfileMenu(ch, own)
                }
                if (!own) Text(
                    stringResource(if (ch.subscribed) R.string.common_subscribed else R.string.common_subscribe),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = if (ch.subscribed) MaterialTheme.colorScheme.onSurface else red.elevated.phmobile.ui.theme.onEmphasis,
                    modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(CircleShape)
                        .background(if (ch.subscribed) MaterialTheme.colorScheme.surfaceContainerHigh else red.elevated.phmobile.ui.theme.emphasis)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = vm::toggleSubscribe).padding(vertical = 9.dp),
                )
            }
            header.error?.let { Text(androidx.compose.ui.platform.LocalContext.current.errorText(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            PrimaryScrollableTabRow(selectedTabIndex = tabs.indexOf(current), edgePadding = 16.dp, containerColor = MaterialTheme.colorScheme.background,
                modifier = Modifier.padding(top = 8.dp)) {
                tabs.forEach { t -> Tab(selected = current == t, onClick = { tab = t }, text = { Text(stringResource(t.label)) }, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            // Plain users' lists are their favourites: the site has no order options there.
            val sorts = when {
                path.startsWith("/users/") -> emptyList()
                performer -> listOf(ChannelSort.NEWEST to R.string.sort_latest, ChannelSort.MOST_VIEWED to R.string.sort_popular, ChannelSort.TOP_RATED to R.string.sort_top_rated, ChannelSort.LONGEST to R.string.sort_longest)
                else -> listOf(ChannelSort.NEWEST to R.string.sort_latest, ChannelSort.MOST_VIEWED to R.string.sort_popular, ChannelSort.TOP_RATED to R.string.sort_top_rated)
            }
            if (current == ProfileTab.VIDEOS && sorts.isNotEmpty()) Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sorts.forEach { (s, l) ->
                    FilterChip(selected = sort == s, onClick = { vm.setSort(s) }, label = { Text(stringResource(l)) }, shape = CircleShape,
                        colors = red.elevated.phmobile.ui.theme.tabChipColors(),
                        border = null)
                }
            }
        }
    }
    val ch = header.data
    when (current) {
        ProfileTab.VIDEOS -> VideoGrid(items, settings, onOpen, header = headerContent)
        ProfileTab.UPLOADS -> VideoGrid(vm.uploads.collectAsLazyPagingItems(), settings, onOpen, header = headerContent)
        ProfileTab.CO_STARS -> CoStarsTab(path, headerContent, nav)
        ProfileTab.WATCHED -> VideoGrid(vm.watched.collectAsLazyPagingItems(), settings, onOpen, header = headerContent)
        ProfileTab.ABOUT -> if (ch != null) ProfileAbout(ch, headerContent)
        else -> ProfileExtraTab(path, ch, current, headerContent, onOpen, nav)
    }
}

/** The tabs a profile page can have. */
enum class ProfileTab(@StringRes val label: Int) {
    VIDEOS(R.string.profile_videos), UPLOADS(R.string.profile_uploads), SHORTS(R.string.nav_shorts), CLIPS(R.string.profile_clips),
    CO_STARS(R.string.profile_co_stars), WATCHED(R.string.profile_watched), PLAYLISTS(R.string.nav_playlists), GIFS(R.string.nav_gifs), PHOTOS(R.string.nav_photos),
    SUBSCRIPTIONS(R.string.title_subscriptions), ACTIVITY(R.string.profile_activity), ACHIEVEMENTS(R.string.profile_achievements), ABOUT(R.string.profile_about),
}

/** The tabs of this profile: what its own page links to ([Channel.sections]); just Videos until the page is here. */
private fun profileTabs(path: String, ch: red.elevated.phmobile.extractor.model.Channel?): List<ProfileTab> = buildList {
    add(ProfileTab.VIDEOS)
    ch ?: return@buildList
    fun has(vararg section: String) = section.any { it in ch.sections }
    val user = path.startsWith("/users/")
    if (has("/videos/upload")) add(ProfileTab.UPLOADS)
    // Not a page of its own on the site: the Shorts player lists them for every uploader.
    if (!user && (ch.userId ?: ch.id) != null) add(ProfileTab.SHORTS)
    if (has("/clips")) add(ProfileTab.CLIPS)
    if (path.startsWith("/pornstar/")) add(ProfileTab.CO_STARS)
    if (user && has("/videos/recent")) add(ProfileTab.WATCHED)
    if (has("/playlists")) add(ProfileTab.PLAYLISTS)
    if (has("/gifs")) add(ProfileTab.GIFS)
    if (has("/photos")) add(ProfileTab.PHOTOS)
    if (user && has("/subscriptions", "/pornstar_subscriptions", "/channel_subscriptions")) add(ProfileTab.SUBSCRIPTIONS)
    if (has("/stream")) add(ProfileTab.ACTIVITY)
    // The account's own page has them at another address.
    if (has("/achievements", "/myachievements")) add(ProfileTab.ACHIEVEMENTS)
    if (ch.about != null || ch.facts.isNotEmpty()) add(ProfileTab.ABOUT)
}

@Composable
private fun ProfileAbout(ch: red.elevated.phmobile.extractor.model.Channel, headerContent: @Composable () -> Unit) {
    run {
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize()) {
            item { headerContent() }
            ch.about?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) } }
            items(ch.facts.size) { i -> val f = ch.facts[i]
                val label = f.substringBefore(':').trim()
                val value = f.substringAfter(':').trim()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.45f))
                    Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.55f))
                }
            }
        }
    }
}

@Composable
fun CenteredMessage(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyBox(text) }
}
