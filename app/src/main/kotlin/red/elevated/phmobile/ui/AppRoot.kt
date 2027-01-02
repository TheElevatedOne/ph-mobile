package red.elevated.phmobile.ui

import android.net.Uri
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.filled.Gif
import androidx.compose.material.icons.outlined.Gif
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TooltipBox
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import red.elevated.phmobile.LocalPip
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.siteSegment
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import red.elevated.phmobile.login.LoginScreen
import red.elevated.phmobile.playback.SheetState
import red.elevated.phmobile.ui.components.LeftToRight
import red.elevated.phmobile.ui.components.PrivateModeButton
import red.elevated.phmobile.ui.web.SiteForm
import red.elevated.phmobile.ui.screens.clips.clipPages
import red.elevated.phmobile.ui.screens.clips.clipTitle
import red.elevated.phmobile.ui.screens.community.communityPages
import red.elevated.phmobile.ui.screens.community.communityTitle
import red.elevated.phmobile.ui.screens.BrowseScreen
import red.elevated.phmobile.ui.screens.ChannelScreen
import red.elevated.phmobile.ui.screens.HomeScreen
import red.elevated.phmobile.ui.screens.PlaylistScreen
import red.elevated.phmobile.ui.screens.LibraryScreen
import red.elevated.phmobile.ui.screens.ListKind
import red.elevated.phmobile.ui.screens.SearchScreen
import red.elevated.phmobile.ui.screens.SettingsScreen
import red.elevated.phmobile.ui.screens.VideoListScreen
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.video.VideoNav
import red.elevated.phmobile.video.VideoPage
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.SiteLink
import red.elevated.phmobile.extractor.SitePlace
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.ui.screens.SettingsPage
import kotlinx.coroutines.launch

/** Gate order: 18+ confirmation (once) → login (whenever there is no session) → app. */
@Composable
fun AppRoot(settings: Settings, onLeave: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val loginReason by c.loginReason.collectAsState()
    when {
        !settings.ageConfirmed -> AgeGateScreen(onConfirm = { scope.launch { c.settings.confirmAge() } }, onLeave = onLeave)
        loginReason != null -> LoginScreen(loginReason!!)
        else -> MainNav(settings)
    }
}

/** A bottom-bar destination. [icon]: two-tone drawable (white + orange), 0 = the You avatar. */
data class NavDest(val id: String, val route: String, @StringRes val label: Int, @androidx.annotation.DrawableRes val icon: Int)

/** Everything that can be a bottom-bar button (Settings → Bottom bar). Ids are what Settings.bottomTabs stores. */
val NAV_DESTS = listOf(
    NavDest("home", "home", R.string.nav_home, R.drawable.nav_home),
    NavDest("shorts", "shorts", R.string.nav_shorts, R.drawable.nav_shorts),
    NavDest("browse", "browse", R.string.nav_explore, R.drawable.nav_explore),
    NavDest("categories", "t_categories", R.string.nav_categories, R.drawable.nav_categories),
    NavDest("pornstars", "t_pornstars", R.string.nav_pornstars, R.drawable.nav_pornstars),
    NavDest("channels", "t_channels", R.string.nav_channels, R.drawable.nav_channels),
    NavDest("gifs", "t_gifs", R.string.nav_gifs, R.drawable.nav_gifs),
    NavDest("photos", "t_photos", R.string.nav_photos, R.drawable.nav_photos),
    NavDest("clips", "clips", R.string.nav_clips, R.drawable.nav_clips),
    NavDest("community", "community", R.string.nav_community, R.drawable.nav_community),
    NavDest("downloads", "t_downloads", R.string.nav_downloads, R.drawable.nav_downloads),
    NavDest("history", "t_history", R.string.nav_history, R.drawable.nav_history),
    NavDest("playlists", "t_playlists", R.string.nav_playlists, R.drawable.nav_playlists),
    NavDest("settings", "t_settings", R.string.nav_settings, R.drawable.nav_settings),
    NavDest("library", "library", R.string.nav_you, 0),
)

/**
 * The two-tone icons only use white (blue = 1) and orange (blue = 0), so the blue channel says how "white" a pixel
 * is: out = accent + blue · (white − accent). The white parts become [white] (near-black on the light theme) and
 * the orange parts the current accent; edge pixels blend between the two as before.
 */
fun navIconFilter(white: Color, accent: Color): androidx.compose.ui.graphics.ColorFilter {
    fun row(w: Float, a: Float) = floatArrayOf(0f, 0f, w - a, 0f, a * 255f)
    return androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(
        row(white.red, accent.red) + row(white.green, accent.green) + row(white.blue, accent.blue) + floatArrayOf(0f, 0f, 0f, 1f, 0f),
    ))
}

/** A bottom-bar icon in the current theme and accent (also used by Settings → Bottom bar). */
@Composable
fun NavIcon(d: NavDest, modifier: Modifier = Modifier, dimmed: Boolean = false) {
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val material = red.elevated.phmobile.ui.theme.isMaterialStyle
    // Material: the scheme's own icon colours (and no dimming: the pill behind the icon marks the selected tab).
    val white = when {
        material -> if (dimmed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSecondaryContainer
        light -> Color(0xFF1A1A1A)
        else -> Color.White
    }
    val accent = Accent
    val filter = remember(white, accent) { navIconFilter(white, accent) }
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(d.icon), stringResource(d.label),
        modifier.size(if (material) 24.dp else 28.dp).graphicsLayer(alpha = if (dimmed && !material) 0.55f else 1f), colorFilter = filter)
}

/** The user's bottom bar: known ids, at most 5, always ending up with "You" (it holds Settings and the account). */
fun bottomTabs(ids: List<String>, segment: red.elevated.phmobile.extractor.model.Segment = red.elevated.phmobile.extractor.model.Segment.STRAIGHT): List<NavDest> {
    // Every destination stays: a section the current part doesn't have loads the straight one, with a notice.
    val available = NAV_DESTS
    val picked = ids.mapNotNull { id -> available.firstOrNull { it.id == id } }.distinctBy { it.id }.take(5)
    return if (picked.any { it.id == "library" }) picked else picked.take(4) + NAV_DESTS.last()
}

private fun enc(s: String) = Uri.encode(s)

/** The title of the app's own pages; null for pages whose name comes from the site. */
@StringRes
private fun pageTitle(route: String?, arguments: Bundle?): Int? = when (route) {
    "short" -> R.string.nav_shorts
    "gifs" -> R.string.nav_gifs
    "gif" -> R.string.title_gif
    "albums" -> R.string.nav_photos
    "album" -> R.string.title_album
    "photo" -> R.string.title_photo
    "favphotos" -> R.string.title_favorite_photos
    "favgifs" -> R.string.title_favorite_gifs
    "filtered" -> R.string.title_filter_videos
    "settings" -> SettingsPage.of(arguments?.getString("cat"))?.title ?: R.string.nav_settings
    "playlist" -> R.string.title_playlist
    "playlists", "pubplaylists" -> R.string.nav_playlists
    "favplaylists" -> R.string.title_favorite_playlists
    "downloads" -> R.string.nav_downloads
    "pending" -> R.string.title_pending
    "history" -> R.string.nav_history
    "subscriptions", "following" -> R.string.title_subscriptions
    "notinterested" -> R.string.card_not_interested
    "sitepage" -> SiteForm.entries.firstOrNull { it.name == arguments?.getString("form") }?.title
    "list" -> arguments?.getString("kind")?.let { ListKind.valueOf(it).title }
    null -> null
    else -> communityTitle(route) ?: clipTitle(route)
}

/**
 * Straight / Gay / Sapphic / Trans: switching keeps the user where they are; pages that depend on it reload
 * (SegmentScoped). The API's segment is set during composition, before any page asks for data.
 */
@Composable
private fun MainNav(settings: Settings) {
    val c = LocalContext.current.container
    val segment = settings.siteSegment
    remember(segment) { c.setSegment(segment); segment }
    val shownLanguage by red.elevated.phmobile.data.AppLanguages.shown.collectAsState()
    val siteLanguage = red.elevated.phmobile.data.siteLanguage(settings, shownLanguage)
    remember(siteLanguage) { c.setSiteLanguage(siteLanguage); siteLanguage }
    LaunchedEffect(Unit) { c.playlistMarks.retryPending() }
    // Another account: a fresh app (lists, history and view models of the old account don't carry over).
    val account by c.accounts.active.collectAsState()
    androidx.compose.runtime.key(account) { MainNavContent(settings) }
}

internal fun segmentIcon(s: red.elevated.phmobile.extractor.model.Segment) = when (s) {
    red.elevated.phmobile.extractor.model.Segment.STRAIGHT -> red.elevated.phmobile.R.drawable.seg_straight
    red.elevated.phmobile.extractor.model.Segment.GAY -> red.elevated.phmobile.R.drawable.seg_gay
    red.elevated.phmobile.extractor.model.Segment.SAPPHIC -> red.elevated.phmobile.R.drawable.seg_sapphic
    red.elevated.phmobile.extractor.model.Segment.TRANS -> red.elevated.phmobile.R.drawable.seg_trans
}

/** The site's orientation switch: the current one's symbol in the top bar, a menu with all four. */
@Composable
private fun SegmentSwitch(current: red.elevated.phmobile.extractor.model.Segment) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val filter = navIconFilter(if (light) Color(0xFF1A1A1A) else Color.White, Accent)
    Box {
        IconButton(onClick = { open = true }) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(segmentIcon(current)), stringResource(R.string.main_segment, stringResource(current.labelRes)), Modifier.size(24.dp), colorFilter = filter)
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            red.elevated.phmobile.extractor.model.Segment.entries.forEach { s ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(s.labelRes), fontWeight = if (s == current) FontWeight.Bold else null) },
                    leadingIcon = { androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(segmentIcon(s)), null, Modifier.size(24.dp), colorFilter = filter) },
                    trailingIcon = { if (s == current) Icon(Icons.Default.Check, null) },
                    onClick = {
                        open = false
                        if (s != current) { c.setSegment(s); scope.launch { c.settings.setSegment(s.name) } }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun MainNavContent(settings: Settings) {
    val c = LocalContext.current.container
    val pb = c.playback
    val sheet by pb.sheet.collectAsState()
    val inPip by LocalPip.current.inPip.collectAsState()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route?.substringBefore('?')
    val segment = settings.siteSegment
    val tabs = bottomTabs(settings.bottomTabs, segment)
    // Clips and Community are opened from Explore too: a page with its title and a way back, unless the bottom bar has them.
    val isTop = NAV_DESTS.any { it.route == route } && (tabs.any { it.route == route } || (route != "clips" && route != "community"))
    val title = entry?.arguments?.getString("title")?.ifBlank { null } ?: pageTitle(route, entry?.arguments)?.let { stringResource(it) }
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(Unit) { pb.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { c.warmDirectory() }
    LaunchedEffect(Unit) {
        pb.undoables.collect { u ->
            val r = snackbar.showSnackbar(u.text, actionLabel = resources.getString(R.string.common_undo), duration = androidx.compose.material3.SnackbarDuration.Short)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { u.undo() } }
                    .onFailure { pb.message(context.errorText(it)) }
            }
        }
    }

    // In picture-in-picture only the video is drawn.
    if (inPip) {
        VideoPage(settings, VideoNav({}, { _, _ -> }, { _, _ -> }, { _, _ -> }, {}))
        return
    }

    val open: (VideoSummary) -> Unit = { pb.open(it) }
    val openCategory: (String, String) -> Unit = { p, t -> nav.navigate("category?path=${enc(p)}&title=${enc(t)}") }
    val openPerformer: (String, String) -> Unit = { p, t -> nav.navigate("performer?path=${enc(p)}&title=${enc(t)}") }
    val openChannel: (String, String) -> Unit = { p, t -> nav.navigate("channel?path=${enc(p)}&title=${enc(t)}") }
    val openSearch: (String) -> Unit = { q -> nav.navigate("search?q=${enc(q)}") { launchSingleTop = true } }
    // Without its title in the bar: a swipe leads to the next one. The title stands below the GIF.
    val openGif: (Long, String) -> Unit = { id, _ -> nav.navigate("gif?id=$id") }
    val openAlbum: (Long, String) -> Unit = { id, t -> nav.navigate("album?id=$id&title=${enc(t)}") }
    val openPhoto: (Long) -> Unit = { id -> nav.navigate("photo?id=$id") }
    val openPublicPlaylist: (red.elevated.phmobile.extractor.model.PlaylistCard) -> Unit = { p -> nav.navigate("playlist?id=${p.id}&title=${enc(p.title)}&pub=true") }
    // GIF sources and Shorts are ordinary videos: they open in the normal video page.
    val openVideoKey: (String, String) -> Unit = { key, t -> pb.open(key, VideoSummary(null, key, t, null, null, null, null, null)) }
    val openUploaderPath: (String, String) -> Unit = { path, name ->
        // Plain users open on the performer page too (header + their public favourites).
        if (path.startsWith("/channels/")) openChannel(path, name) else openPerformer(path, name)
    }
    val openUploader: (red.elevated.phmobile.extractor.model.UploaderRef) -> Unit = { u -> u.path?.let { openUploaderPath(it, u.name) } }
    /** Shorts outside the feed: a link (the feed follows it) or an uploader's Shorts. */
    val openShorts: (List<String>, Boolean) -> Unit = { keys, feed -> nav.navigate("short?keys=${enc(keys.joinToString(","))}&feed=$feed") }
    val profileNav = red.elevated.phmobile.ui.screens.ProfileNav(
        onGif = { openGif(it.id, it.title) }, onPlaylist = { id, t -> nav.navigate("playlist?id=$id&title=${enc(t)}&pub=true") }, onProfile = openUploaderPath,
        onAlbum = { openAlbum(it.id, it.title) }, onPhoto = { openPhoto(it.id) }, onShorts = { openShorts(it, false) },
    )

    val appNav = AppNav(
        video = open, videoKey = openVideoKey, profile = openUploaderPath, category = openCategory, search = openSearch, gif = openGif, album = openAlbum, photo = openPhoto,
        playlist = { id, t -> nav.navigate("playlist?id=$id&title=${enc(t)}&pub=true") }, shorts = openShorts,
        page = { r -> nav.navigate(r) { launchSingleTop = true } }, back = { nav.popBackStack() },
    )

    // Links from other apps and download notifications, once the app is past the gates (this composable only runs then).
    LaunchedEffect(Unit) {
        c.pendingOpen.collect { p ->
            p ?: return@collect
            c.pendingOpen.value = null
            // An open video covers every page; only another video takes its place.
            val page = p !is PendingOpen.Unsupported && (p as? PendingOpen.Link)?.link !is SiteLink.Video
            if (page && pb.sheet.value == red.elevated.phmobile.playback.SheetState.EXPANDED) pb.minimize()
            when (p) {
                is PendingOpen.Downloads -> {
                    nav.navigate("downloads") { launchSingleTop = true }
                    p.playId?.let { id -> c.downloads.refreshNow().firstOrNull { it.meta.id == id && it.complete }?.let(pb::openDownload) }
                }
                PendingOpen.Subscriptions -> nav.navigate("subscriptions") { launchSingleTop = true }
                is PendingOpen.Page -> nav.navigate(p.route)
                is PendingOpen.Unsupported -> {
                    val r = snackbar.showSnackbar(resources.getString(R.string.main_link_unsupported), actionLabel = resources.getString(R.string.main_link_browser), duration = androidx.compose.material3.SnackbarDuration.Long)
                    if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) Links.browser(context, p.url)
                }
                is PendingOpen.Link -> {
                    // A link into another part of the site changes to that part, as it does on the site.
                    p.link.segment?.let { s -> if (s != c.api.segment) { c.setSegment(s); c.settings.setSegment(s.name) } }
                    when (val l = p.link) {
                        is SiteLink.Video -> pb.open(l.viewKey, VideoSummary(null, l.viewKey, "", null, null, null, null, null), l.startSeconds)
                        is SiteLink.Short -> openShorts(listOf(l.viewKey), true)
                        is SiteLink.Gif -> openGif(l.id, "")
                        is SiteLink.Album -> openAlbum(l.id, "")
                        is SiteLink.Photo -> openPhoto(l.id)
                        is SiteLink.Uploader -> openUploaderPath(l.path, l.name)
                        is SiteLink.Playlist -> nav.navigate("playlist?id=${l.id}&pub=true")
                        is SiteLink.Category -> openCategory(l.path, l.name)
                        is SiteLink.Search -> openSearch(l.query)
                        is SiteLink.GifSearch -> nav.navigate("gifs?q=${enc(l.query)}&title=${enc(l.query)}")
                        is SiteLink.PhotoSearch -> nav.navigate("albums?q=${enc(l.query)}&title=${enc(l.query)}")
                        is SiteLink.Videos -> openCategory(l.path, red.elevated.phmobile.ui.screens.listTitle(l.path, resources))
                        is SiteLink.Section -> if (l.section == SiteSection.HOME) nav.navigateTop("home") else nav.navigate(l.section.route) { launchSingleTop = true }
                        is SiteLink.Place -> when (l.place) {
                            SitePlace.RANDOM_VIDEO -> red.elevated.phmobile.ui.screens.RandomVideo.open(context)
                            SitePlace.CLIPS -> nav.navigate("clips") { launchSingleTop = true }
                            SitePlace.COMMUNITY -> nav.navigate("community") { launchSingleTop = true }
                            SitePlace.CONTESTS -> nav.navigate("community_contests") { launchSingleTop = true }
                            SitePlace.HALL_OF_FAME -> nav.navigate("community_fame") { launchSingleTop = true }
                        }
                        SiteLink.Home -> nav.navigateTop("home")
                    }
                }
            }
        }
    }

    val alone by c.pictureAlone.collectAsState()
    // A photo can have the whole screen, and a page of the site looks like a browser tab. The mini player needs the bar below it.
    val noBottomBar = (alone || route == "sitepage") && sheet != SheetState.MINIMIZED
    // Top-level pages hide the top bar while scrolling down and bring it back on the way up (YouTube).
    val topScroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    // A page that comes back (Back) gets the bar as it was left there, so its list stands where it stood; a new page shows it.
    val barLeft = remember { HashMap<String, Float>() }
    val entryId = entry?.id
    DisposableEffect(entryId) { onDispose { if (entryId != null) barLeft[entryId] = topScroll.state.heightOffset } }
    LaunchedEffect(entryId) { topScroll.state.heightOffset = entryId?.let { barLeft[it] } ?: 0f }
    // Tapping the avatar or name under any video card opens the uploader (minimizing the video page first).
    val cardUploader: (red.elevated.phmobile.extractor.model.UploaderRef) -> Unit = remember(nav) { { u -> pb.minimize(); openUploader(u) } }
    androidx.compose.runtime.CompositionLocalProvider(red.elevated.phmobile.ui.components.LocalOpenUploader provides cardUploader, LocalAppNav provides appNav,
        red.elevated.phmobile.ui.components.LocalUploaderMarks provides settings.uploaderMarks) {
        red.elevated.phmobile.ui.screens.GoneChanges()
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            // Behind the video page nothing of the app is there for screen readers.
            modifier = (if (isTop) Modifier.nestedScroll(topScroll.nestedScrollConnection) else Modifier)
                .then(if (sheet == SheetState.EXPANDED) Modifier.clearAndSetSemantics { } else Modifier),
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                when {
                    route == "search" || route == "sitepage" -> Unit // these have their own bar
                    isTop -> TopAppBar(
                        title = { Wordmark() },
                        actions = {
                            PrivateModeButton()
                            SegmentSwitch(settings.siteSegment)
                            IconButton(onClick = { nav.navigate("search?q=") }) { Icon(Icons.Default.Search, stringResource(R.string.common_search)) }
                            if (route == "library") IconButton(onClick = { nav.navigate("settings") }) { Icon(Icons.Default.Settings, stringResource(R.string.common_settings)) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                            scrolledContainerColor = MaterialTheme.colorScheme.background,
                        ),
                        scrollBehavior = topScroll,
                    )
                    else -> AnimatedVisibility(!alone, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { TopAppBar(
                        // A long one gets smaller, down to the size of small text, before it is cut.
                        title = {
                            Text(title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = LocalTextStyle.current.fontSize))
                        },
                        navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back)) } },
                        actions = {
                            PrivateModeButton()
                            // Category pages: filter with this category included (plus up to one more, and excludes).
                            if (route == "category") {
                                val cid = entry?.arguments?.getString("path")?.let { Uri.parse("https://x" + it).getQueryParameter("c") }
                                IconButton(onClick = { nav.navigate("filtered?inc=${cid.orEmpty()}") }) {
                                    Icon(Icons.Default.Tune, stringResource(R.string.main_filter_by_category))
                                }
                            }
                            if (route != "settings") IconButton(onClick = { nav.navigate("search?q=") }) { Icon(Icons.Default.Search, stringResource(R.string.common_search)) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background,
                            scrolledContainerColor = if (red.elevated.phmobile.ui.theme.isMaterialStyle) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background),
                    ) }
                }
            },
            bottomBar = {
                AnimatedVisibility(!noBottomBar, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Column {
                    // Room for the mini player, which the video sheet itself draws here (see VideoPage).
                    if (sheet == SheetState.MINIMIZED) androidx.compose.foundation.layout.Spacer(Modifier.height(red.elevated.phmobile.video.MINI_SLOT_HEIGHT))
                    val material = red.elevated.phmobile.ui.theme.isMaterialStyle
                    // The app's own bottom bar is YouTube's: 56dp tall, icons only. Material's is 80dp with labels and
                    // a pill behind the selected icon. Names that don't all fit are only shown for the selected one.
                    val names = tabs.map { stringResource(it.label) }
                    val allNames = material && red.elevated.phmobile.ui.components.namesFit(names)
                    NavigationBar(containerColor = if (material) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background, tonalElevation = 0.dp,
                        modifier = Modifier.background(if (material) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background)
                            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.Companion.navigationBars).height(red.elevated.phmobile.ui.theme.bottomBarHeight),
                        windowInsets = androidx.compose.foundation.layout.WindowInsets(0)) {
                        tabs.forEachIndexed { i, d ->
                            val selected = route == d.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { nav.navigateTop(d.route) },
                                // The button itself has the name for TalkBack. Its icon would be a second stop beside it, because of the tooltip.
                                modifier = Modifier.semantics { contentDescription = names[i] },
                                // Icons only, the "You" tab is the account avatar (current YouTube).
                                icon = {
                                    // Long-press shows the button's name, like YouTube's bottom bar.
                                    TooltipBox(
                                        modifier = Modifier.clearAndSetSemantics { },
                                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
                                        tooltip = { PlainTooltip { Text(stringResource(d.label)) } },
                                        state = rememberTooltipState(),
                                    ) {
                                    if (d.route == "library") {
                                        val user by c.accounts.active.collectAsState()
                                        Box(Modifier.then(if (selected && !material) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier).padding(if (material) 0.dp else 2.dp)) {
                                            red.elevated.phmobile.ui.components.AccountPicture(user ?: stringResource(R.string.nav_you), if (material) 24.dp else 28.dp)
                                        }
                                    } else {
                                        // Two-tone icons: white + the accent colour; unselected ones are dimmed.
                                        NavIcon(d, dimmed = !selected)
                                    }
                                    }
                                },
                                label = if (material) ({ red.elevated.phmobile.ui.components.BarName(names[i], i, tabs.size) }) else null,
                                alwaysShowLabel = allNames,
                                colors = if (material) NavigationBarItemDefaults.colors() else NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSurface,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                } }
            },
            // While the video page covers the app, its own host (below) shows the messages instead.
            snackbarHost = { if (sheet != SheetState.EXPANDED) SnackbarHost(snackbar) },
        ) { pad ->
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad),
                enterTransition = { red.elevated.phmobile.ui.theme.Motion.pageEnter(rtl) },
                exitTransition = { red.elevated.phmobile.ui.theme.Motion.pageExit(rtl) },
                popEnterTransition = { red.elevated.phmobile.ui.theme.Motion.pagePopEnter(rtl) },
                popExitTransition = { red.elevated.phmobile.ui.theme.Motion.pagePopExit(rtl) },
            ) {
                composable("home") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.HOME) { HomeScreen(settings, open, onExplore = { nav.navigateTop("browse") }) } }
                composable("browse") { SegmentScoped(segment) {
                    BrowseScreen(openCategory, openPerformer, openChannel, onFilter = { nav.navigate("filtered?inc=") },
                        onGif = { openGif(it.id, it.title) }, onAlbum = { openAlbum(it.id, it.title) }, onPlaylist = openPublicPlaylist)
                } }
                // Explore's sections and other pages as bottom-bar destinations of their own.
                composable("t_categories") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.CATEGORIES) { red.elevated.phmobile.ui.screens.CategoriesPane(openCategory) { nav.navigate("filtered?inc=") } } }
                composable("t_pornstars") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.PORNSTARS) { red.elevated.phmobile.ui.screens.PerformersPane(openPerformer) } }
                composable("t_channels") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.CHANNELS) { red.elevated.phmobile.ui.screens.ChannelsPane(openChannel) } }
                composable("t_gifs") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.GIFS) { red.elevated.phmobile.ui.screens.GifsScreen(null, onGif = { openGif(it.id, it.title) }) } }
                composable("t_photos") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.PHOTOS) {
                    red.elevated.phmobile.ui.screens.AlbumsScreen(null, onAlbum = { openAlbum(it.id, it.title) })
                } }
                composable("t_downloads") { red.elevated.phmobile.ui.screens.DownloadsScreen() }
                composable("t_history") { red.elevated.phmobile.ui.screens.HistoryScreen(settings, open) }
                composable("t_settings") { SettingsScreen(settings, null) { page -> nav.navigate("settings?cat=${page.name}") } }
                composable("shorts") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.SHORTS) {
                    red.elevated.phmobile.ui.screens.ShortsScreen(onVideo = openVideoKey, onUploader = openUploaderPath)
                } }
                composable(
                    "short?keys={keys}&feed={feed}",
                    arguments = listOf(navArgument("keys") { type = NavType.StringType }, navArgument("feed") { type = NavType.BoolType; defaultValue = false }),
                ) { e ->
                    red.elevated.phmobile.ui.screens.ShortsScreen(onVideo = openVideoKey, onUploader = openUploaderPath,
                        keys = e.arguments!!.getString("keys").orEmpty().split(',').filter { it.isNotEmpty() }, thenFeed = e.arguments!!.getBoolean("feed"))
                }
                composable(
                    "gifs?q={q}&title={title}",
                    arguments = listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" }, navArgument("title") { type = NavType.StringType; defaultValue = "" }),
                ) { e -> SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.GIFS) { red.elevated.phmobile.ui.screens.GifsScreen(e.arguments?.getString("q"), onGif = { openGif(it.id, it.title) }) } }
                composable(
                    "gif?id={id}",
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { e ->
                    red.elevated.phmobile.ui.screens.GifScreen(e.arguments!!.getLong("id"), onGif = { openGif(it.id, it.title) },
                        onSearch = { q -> nav.navigate("gifs?q=${enc(q)}&title=${enc(q)}") }, onUploader = openUploader)
                }
                composable(
                    "albums?q={q}&title={title}",
                    arguments = listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" }, navArgument("title") { type = NavType.StringType; defaultValue = "" }),
                ) { e -> SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.PHOTOS) { red.elevated.phmobile.ui.screens.AlbumsScreen(e.arguments?.getString("q"), onAlbum = { openAlbum(it.id, it.title) }) } }
                composable(
                    "album?id={id}&title={title}",
                    arguments = listOf(navArgument("id") { type = NavType.LongType }, navArgument("title") { type = NavType.StringType; defaultValue = "" }),
                ) { e ->
                    red.elevated.phmobile.ui.screens.AlbumScreen(e.arguments!!.getLong("id"), onPhoto = { openPhoto(it.id) },
                        onSearch = { q -> nav.navigate("albums?q=${enc(q)}&title=${enc(q)}") }, onUploader = openUploader)
                }
                composable(
                    "photo?id={id}",
                    arguments = listOf(navArgument("id") { type = NavType.LongType }),
                ) { e -> red.elevated.phmobile.ui.screens.PhotoScreen(e.arguments!!.getLong("id"), onBack = { nav.popBackStack() }, onAlbum = { id, t -> openAlbum(id, t) }, onUploader = openUploader) }
                composable("favphotos") {
                    red.elevated.phmobile.ui.screens.FavouritePhotosScreen(c.accounts.active.collectAsState().value.orEmpty(), onPhoto = { openPhoto(it.id) })
                }
                composable("favgifs") {
                    red.elevated.phmobile.ui.screens.FavouriteGifsScreen(c.accounts.active.collectAsState().value.orEmpty(), onGif = { openGif(it.id, it.title) })
                }
                composable(
                    "filtered?inc={inc}",
                    arguments = listOf(navArgument("inc") { type = NavType.StringType; defaultValue = "" }),
                ) { e -> SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.VIDEOS) {
                    val inc = e.arguments?.getString("inc").orEmpty().split(',').mapNotNull { it.toIntOrNull() }
                    red.elevated.phmobile.ui.screens.FilteredVideosScreen(settings, inc, open)
                } }
                composable(
                    "search?q={q}",
                    arguments = listOf(navArgument("q") { type = NavType.StringType; nullable = true; defaultValue = null }),
                ) { e -> SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.VIDEOS) { SearchScreen(settings, e.arguments?.getString("q"), open, openPerformer, onBack = { nav.popBackStack() }) } }
                composable("library") {
                    LibraryScreen(settings, open,
                        onPlaylist = { id, t -> nav.navigate("playlist?id=$id&title=${enc(t)}") },
                        onList = { kind -> nav.navigate("list?kind=${kind.name}") },
                        onHistory = { nav.navigate("history") },
                        onPlaylists = { nav.navigate("playlists") },
                        onSettings = { nav.navigate("settings") },
                        onDownloads = { nav.navigate("downloads") },
                        onPending = { nav.navigate("pending") },
                        onFavouritePhotos = { nav.navigate("favphotos") },
                        onFavouritePlaylists = { nav.navigate("favplaylists") },
                        onSubscriptions = { nav.navigate("subscriptions") })
                }
                composable(
                    "settings?cat={cat}",
                    arguments = listOf(navArgument("cat") { type = NavType.StringType; nullable = true; defaultValue = null }),
                ) { e ->
                    // Each settings category is its own destination, so Back / ← return to the Settings list.
                    SettingsScreen(settings, SettingsPage.of(e.arguments?.getString("cat"))) { page -> nav.navigate("settings?cat=${page.name}") }
                }
                composable("playlists") {
                    red.elevated.phmobile.ui.screens.PlaylistsScreen(
                        onPlaylist = { id, t -> nav.navigate("playlist?id=$id&title=${enc(t)}") },
                        onList = { kind -> nav.navigate("list?kind=${kind.name}") },
                    )
                }
                composable("downloads") {
                    red.elevated.phmobile.ui.screens.DownloadsScreen()
                }
                composable("pending") {
                    red.elevated.phmobile.ui.screens.PendingChangesScreen(open)
                }
                composable("history") {
                    red.elevated.phmobile.ui.screens.HistoryScreen(settings, open)
                }
                composable(
                    "category?path={path}&title={title}",
                    arguments = listOf(navArgument("path") { type = NavType.StringType }, navArgument("title") { type = NavType.StringType; defaultValue = "" }),
                ) { e -> SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.VIDEOS) { VideoListScreen(ListKind.CATEGORY, e.arguments!!.getString("path")!!, settings, open) } }
                composable(
                    "performer?path={path}&title={title}",
                    arguments = listOf(navArgument("path") { type = NavType.StringType }, navArgument("title") { type = NavType.StringType; defaultValue = "" }),
                ) { e -> SegmentScoped(segment) { ChannelScreen(e.arguments!!.getString("path")!!, settings, open, profileNav, performer = true) } }
                composable(
                    "channel?path={path}&title={title}",
                    arguments = listOf(navArgument("path") { type = NavType.StringType }, navArgument("title") { type = NavType.StringType; defaultValue = "" }),
                ) { e -> SegmentScoped(segment) { ChannelScreen(e.arguments!!.getString("path")!!, settings, open, profileNav) } }
                composable(
                    "playlist?id={id}&title={title}&pub={pub}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("title") { type = NavType.StringType; defaultValue = "" },
                        navArgument("pub") { type = NavType.BoolType; defaultValue = false }),
                ) { e ->
                    PlaylistScreen(e.arguments!!.getString("id")!!.toLong(), e.arguments!!.getString("title").orEmpty().ifBlank { stringResource(R.string.title_playlist) }, settings, open,
                        publicPlaylist = e.arguments!!.getBoolean("pub")) { nav.popBackStack() }
                }
                composable("subscriptions") {
                    red.elevated.phmobile.ui.screens.SubscriptionsScreen(settings, open, openUploaderPath, onAll = { nav.navigate("following") })
                }
                composable("t_playlists") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.PLAYLISTS) { red.elevated.phmobile.ui.screens.PublicPlaylistsScreen(openPublicPlaylist) } }
                composable("pubplaylists") { SegmentScoped(segment, red.elevated.phmobile.extractor.model.SiteSection.PLAYLISTS) {
                    red.elevated.phmobile.ui.screens.PublicPlaylistsScreen(openPublicPlaylist)
                } }
                composable("favplaylists") {
                    red.elevated.phmobile.ui.screens.FavouritePlaylistsScreen(c.accounts.active.collectAsState().value.orEmpty(), openPublicPlaylist)
                }
                composable("following") { red.elevated.phmobile.ui.screens.FollowingScreen(openUploaderPath) }
                composable("notinterested") { red.elevated.phmobile.ui.screens.NotInterestedScreen(open) }
                communityPages(settings)
                clipPages(settings)
                // The site's own forms (password, e-mail, …) and pages the app has no screen for, signed in with the active account.
                composable("sitepage?form={form}&url={url}&title={title}", arguments = listOf("form", "url", "title").map { navArgument(it) { type = NavType.StringType; defaultValue = "" } }) { e ->
                    val form = SiteForm.entries.firstOrNull { it.name == e.arguments?.getString("form") }
                    if (form != null) red.elevated.phmobile.ui.web.SitePage(form, onDone = { nav.popBackStack() }, origin = c.api.language.origin)
                    else red.elevated.phmobile.ui.web.SitePage(e.arguments?.getString("url").orEmpty(), e.arguments?.getString("title").orEmpty(), onDone = { nav.popBackStack() }, origin = c.api.language.origin)
                }
                composable(
                    "list?kind={kind}",
                    arguments = listOf(navArgument("kind") { type = NavType.StringType }),
                ) { e ->
                    val kind = ListKind.valueOf(e.arguments!!.getString("kind")!!)
                    val arg = if (kind == ListKind.FAVORITES) c.accounts.active.collectAsState().value.orEmpty() else ""
                    VideoListScreen(kind, arg, settings, open)
                }
            }
        }

        // The video page and the mini player are one sheet: sheetMotion goes 0 (page) ↔ 1 (mini player).
        // A new video grows out of the mini player's place; closing it removes the sheet.
        val sheetScope = rememberCoroutineScope()
        val sheetMotion = remember { red.elevated.phmobile.video.SheetMotion(androidx.compose.animation.core.Animatable(1f), sheetScope) }
        LaunchedEffect(sheet) {
            when (sheet) {
                SheetState.EXPANDED -> sheetMotion.animateTo(0f)
                SheetState.MINIMIZED -> sheetMotion.animateTo(1f)
                SheetState.HIDDEN -> sheetMotion.snapTo(1f)
            }
        }
        if (sheet != SheetState.HIDDEN) {
            VideoPage(
                motion = sheetMotion,
                settings = settings,
                nav =
                VideoNav(
                    onOpen = open,
                    onChannel = openChannel,
                    onPerformer = openPerformer,
                    onCategory = openCategory,
                    onSearch = openSearch,
                ),
            )
        }
        // Download options open above whatever is showing, the video page included.
        val dlRequest by pb.downloadRequest.collectAsState()
        dlRequest?.let { v -> red.elevated.phmobile.ui.components.DownloadSheet(v, settings) { pb.dismissDownload() } }
        // Messages from the video page (saved, liked, errors) must show above it, not under it.
        if (sheet == SheetState.EXPANDED) SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.Companion.navigationBars),
        )
    }
    }
}

/**
 * App wordmark: the user's "PH" tile (a squircle) and "Mobile" drawn as outlines in the same letterforms
 * (res/drawable/wordmark_mobile.xml, tools/make_wordmark.py). "Mobile" is sized so its capitals are exactly as tall
 * as the P and H (50.45 % of the tile) and sits on their baseline (24.95 % above the tile's bottom).
 */
@Composable
internal fun Wordmark(tile: androidx.compose.ui.unit.Dp = 30.dp) {
    val cap = tile * (1009f / 2000f)
    val baseline = tile * (499f / 2000f)
    // wordmark_mobile.xml: viewport height = tallest letter (1484 units), capital height 1409 units, width 6278.
    val textHeight = cap * (1484f / 1409f)
    val textWidth = cap * (6278f / 1409f)
    val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
    val name = stringResource(R.string.app_client_name)
    // A name in Latin letters: "PH" stands before "Mobile" in every language.
    LeftToRight {
        Row(Modifier.semantics(mergeDescendants = true) { contentDescription = name }, verticalAlignment = Alignment.Bottom) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(red.elevated.phmobile.R.drawable.ph_logo), null, Modifier.size(tile))
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(red.elevated.phmobile.R.drawable.wordmark_mobile), null,
                Modifier.padding(start = tile * 0.2f, bottom = baseline).size(width = textWidth, height = textHeight),
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(if (light) Color(0xFF111111) else Color.White),
            )
        }
    }
}

/** The page of its own that a directory of the site has. */
private val SiteSection.route: String
    get() = when (this) {
        SiteSection.HOME, SiteSection.VIDEOS -> "home"
        SiteSection.CATEGORIES -> "t_categories"
        SiteSection.PORNSTARS -> "t_pornstars"
        SiteSection.CHANNELS -> "t_channels"
        SiteSection.PLAYLISTS -> "t_playlists"
        SiteSection.GIFS -> "t_gifs"
        SiteSection.PHOTOS -> "t_photos"
        SiteSection.SHORTS -> "shorts"
    }

/**
 * The bottom bar holds actions, not tabs: each button always lands on that section's root page,
 * dropping whatever was opened from it (no per-tab saved back stacks), from anywhere in the app.
 */
private fun NavHostController.navigateTop(route: String) {
    val start = graph.findStartDestination().id
    if (route == "home") { popBackStack(start, inclusive = false); return }
    navigate(route) {
        popUpTo(start) { inclusive = false }
        launchSingleTop = true
    }
}
