package red.elevated.phmobile.video

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.icu.text.DateFormat
import android.net.Uri
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.CheckCircle
import red.elevated.phmobile.ui.components.VideoRow
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import red.elevated.phmobile.LocalPip
import red.elevated.phmobile.R
import red.elevated.phmobile.cast.CastSheet
import red.elevated.phmobile.cast.placeText
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.playback.NowPlaying
import red.elevated.phmobile.ui.AppNav
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.PlaylistDraft
import red.elevated.phmobile.ui.components.PlaylistFields
import red.elevated.phmobile.ui.components.VideoCard
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.components.shareVideo
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.Playlist
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.components.AppDirection
import red.elevated.phmobile.ui.components.BackFirst
import red.elevated.phmobile.ui.components.LeftToRight
import red.elevated.phmobile.ui.components.videoUrl
import red.elevated.phmobile.ui.components.viewsText
import red.elevated.phmobile.ui.screens.languageName
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import red.elevated.phmobile.ui.components.inOneLine

/** Navigation out of the video page; the player minimizes first. */
class VideoNav(
    val onOpen: (VideoSummary) -> Unit,
    val onChannel: (String, String) -> Unit,
    val onPerformer: (path: String, name: String) -> Unit,
    val onCategory: (path: String, name: String) -> Unit,
    val onSearch: (String) -> Unit,
)

/** The expanded player page (YouTube-style). Swipe the player down, press back or tap ⌄ to minimize. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoPage(settings: Settings, nav: VideoNav, motion: SheetMotion? = null) {
    val context = LocalContext.current
    val pb = context.container.playback
    val now by pb.now.collectAsState()
    val activity = context as Activity
    val pip = LocalPip.current
    val inPip by pip.inPip.collectAsState()
    val detail = now.detail
    val vertical = now.isVertical
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val sheet by pb.sheet.collectAsState()
    var fullscreenToggle by rememberSaveable { mutableStateOf(false) }
    // Left while the phone lies on its side, which would bring it back at once: until the phone is held upright, the page is.
    var leftFullscreen by rememberSaveable { mutableStateOf(false) }
    // Only a phone lets an app turn the screen, and only while the app has all of it. Elsewhere the page stays as it lies.
    val turnable = configuration.smallestScreenWidthDp < 600 && !activity.isInMultiWindowMode
    if (leftFullscreen) {
        if (turnable) WhenHeldUpright { leftFullscreen = false }
        else if (!landscape) LaunchedEffect(Unit) { leftFullscreen = false }
    }
    val making by pb.clip.collectAsState()
    // The mini player stays small when the phone is turned: it must not cover the page the user went to.
    val fullscreen = making == null &&
        (fullscreenToggle || (landscape && !leftFullscreen && !vertical && settings.autoFullscreenOnRotate && sheet == red.elevated.phmobile.playback.SheetState.EXPANDED))
    val leaveFullscreen = { leftFullscreen = landscape && !vertical && settings.autoFullscreenOnRotate; fullscreenToggle = false }
    // The video whose playlists or comments are open, so that they don't stay open for the next one.
    var playlistsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var commentsFor by rememberSaveable { mutableStateOf<String?>(null) }
    // The list of chapters is open for this video. Unlike a playlist it leaves no bar behind when it closes.
    var chaptersFor by rememberSaveable { mutableStateOf<String?>(null) }
    val chapters = detail?.marks?.takeIf { it.isNotEmpty() && chaptersFor != null && chaptersFor == now.viewKey }
    val openChapters = { chaptersFor = now.viewKey }
    LaunchedEffect(sheet) { if (sheet != red.elevated.phmobile.playback.SheetState.EXPANDED) chaptersFor = null }
    var menu by rememberSaveable { mutableStateOf<PlayerMenuPage?>(null) }
    // Every VR video starts straight ahead.
    val look = remember(now.viewKey, detail?.vr) { detail?.vr?.let(::VrLook) }
    // As the mini player it leaves the screen to the page behind it.
    LaunchedEffect(sheet) { if (sheet != red.elevated.phmobile.playback.SheetState.EXPANDED) { playlistsFor = null; commentsFor = null; menu = null } }
    val allSuggestions by pb.suggestions.collectAsState()
    val related by pb.related.collectAsState()
    val recommended by pb.recommended.collectAsState()
    val inPlaylists = detail?.inPlaylists.orEmpty()
    // The site has two lists under a video, and the second one only for an account. With one of them it is just the list.
    val twoLists = related.isNotEmpty() && recommended.isNotEmpty()
    val moreTabs = listOfNotNull(MoreTab.RELATED, MoreTab.RECOMMENDED.takeIf { twoLists }, MoreTab.PLAYLISTS.takeIf { inPlaylists.isNotEmpty() })
    var chosenTab by rememberSaveable(now.viewKey) { mutableStateOf(MoreTab.RELATED) }
    val moreTab = chosenTab.takeIf { it in moreTabs } ?: MoreTab.RELATED
    val morePlaylists = moreTab == MoreTab.PLAYLISTS
    val suggestions = when {
        !twoLists -> allSuggestions
        moreTab == MoreTab.RECOMMENDED -> recommended
        else -> related
    }
    val next by pb.next.collectAsState()
    // Asking first: in privacy mode there is no account whose playlists could be shown.
    val showPlaylists = { if (context.container.mayChange()) { playlistsFor = now.viewKey; pb.loadPlaylists() } }
    // The editor may be turned as the user likes, whatever fullscreen has fixed.
    val makeClip = { pb.startClip(); if (pb.clip.value != null) fullscreenToggle = false }

    LaunchedEffect(fullscreenToggle, vertical, leftFullscreen, turnable) {
        activity.requestedOrientation = when {
            fullscreenToggle && !vertical -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            fullscreenToggle && vertical -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            leftFullscreen && turnable -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    LaunchedEffect(fullscreen) {
        val ctl = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (fullscreen) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else ctl.show(WindowInsetsCompat.Type.systemBars())
        // The video's own brightness applies in fullscreen only; outside it the system brightness returns.
        VideoBrightness.apply(activity, fullscreen)
    }
    DisposableEffect(Unit) {
        onDispose {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
            activity.window.attributes = activity.window.attributes.apply { screenBrightness = -1f }
        }
    }
    // Back leaves fullscreen, then minimizes the page; while minimized the app's own back handling applies.
    BackFirst(enabled = fullscreen || sheet == red.elevated.phmobile.playback.SheetState.EXPANDED) {
        if (fullscreen) leaveFullscreen() else pb.minimize()
    }
    // Over the fullscreen player the list is a sheet that closes by itself.
    BackFirst(enabled = chapters != null && !fullscreen) { chaptersFor = null }
    // Leave fullscreen when the video ends and nothing plays next (autoplay off), like Morphe's option.
    val currentSettings by androidx.compose.runtime.rememberUpdatedState(settings)
    DisposableEffect(pb.player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && !currentSettings.autoplayNext && pb.loopMode.value == red.elevated.phmobile.playback.LoopMode.OFF) fullscreenToggle = false
            }
        }
        pb.player.addListener(l)
        onDispose { pb.player.removeListener(l) }
    }

    // For the way into picture-in-picture; not while the picture moves, and in the small window it stays what it was.
    val place = remember { MutableStateFlow<Rect?>(null) }
    LaunchedEffect(inPip) { if (!inPip) place.collectLatest { delay(200); if (it != null) pip.place(it) } }

    val leave: (() -> Unit) -> Unit = { action -> fullscreenToggle = false; pb.minimize(); action() }

    val loopMode by pb.loopMode.collectAsState()
    val scope0 = androidx.compose.runtime.rememberCoroutineScope()
    val m = motion ?: remember { SheetMotion(androidx.compose.animation.core.Animatable(0f), scope0) }
    // Anything but fully expanded: the player shows just the picture (no controls or gestures) while it shrinks.
    val compact by remember(m) { androidx.compose.runtime.derivedStateOf { m.p > 0.01f } }
    val miniVisible by remember(m) { androidx.compose.runtime.derivedStateOf { m.p > 0.55f } }
    val playerUi: @Composable (Modifier) -> Unit = { mod ->
        // The player runs from left to right in every language; [mod] places it as the page's direction wants it.
        Box(mod.onGloballyPositioned { place.value = it.boundsInWindow().roundToIntRect().toAndroidRect() }) { LeftToRight { VideoPlayer(
            player = pb.player,
            settings = settings,
            seekThumbs = detail?.seekThumbnails,
            hotspots = detail?.hotspots.orEmpty(),
            marks = detail?.marks.orEmpty(),
            onChapters = openChapters,
            captionsOn = settings.captions.takeIf { detail?.captions != null && !now.isLocal },
            captions = now.captions.takeIf { settings.captions },
            onCaptions = pb::setCaptions,
            look = look,
            fullscreen = fullscreen,
            inPip = inPip,
            menuOpen = menu != null,
            onMenu = { menu = it },
            loopMode = loopMode,
            onLoop = pb::cycleLoop,
            onNext = if (next != null) pb::playNext else null,
            onFullscreen = { if (fullscreen) leaveFullscreen() else fullscreenToggle = true },
            onPip = { pip.enter() },
            onMinimize = { if (fullscreen) leaveFullscreen() else pb.minimize() },
            modifier = Modifier.fillMaxSize(),
            compact = compact,
            thumbnail = now.viewKey?.let { red.elevated.phmobile.ui.components.thumbModel(it, now.thumbnailUrl) } ?: now.thumbnailUrl,
            uploader = detail?.uploader?.name,
            actions = if (detail != null && fullscreen) ({
                FullscreenActions(now, settings, onComments = { commentsFor = now.viewKey }, onSave = showPlaylists, onClip = makeClip, leave = leave)
            }) else null,
            moreVideos = if (settings.hideRelated) emptyList() else allSuggestions,
            onOpenVideo = { pb.open(it) },
            uploaderCard = if (detail?.uploader != null) ({ UploaderCard(now) }) else null,
        ) } }
    }

    // They open from the page and from the fullscreen player, and stay open when turning the phone changes one into the other.
    if (!inPip) {
        VideoSheets(
            now, showPlaylists = playlistsFor != null && playlistsFor == now.viewKey, closePlaylists = { playlistsFor = null },
            showComments = commentsFor != null && commentsFor == now.viewKey, closeComments = { commentsFor = null }, leave = leave,
        )
        menu?.let { page -> PlayerMenu(now, page, look, captionsOn = settings.captions, onPage = { menu = it }, onChapters = openChapters, onClose = { menu = null }) }
        if (chapters != null && fullscreen) ChapterSheet(chapters, detail?.seekThumbnails, pb.player) { chaptersFor = null }
    }
    if (fullscreen || inPip) {
        playerUi(Modifier.fillMaxSize())
        return
    }
    making?.let { return ClipEditor(it, now) }

    // One sheet for the page and the mini player, driven by m.p (0 = page, 1 = mini player): the container shrinks
    // from the full screen into the mini player's card above the bottom bar, the video rectangle from its full-width
    // frame into the card's thumbnail slot (same player view throughout, so it never goes black), the page below
    // fades out early and the mini player's title and buttons fade in late. Layout and drawing read the progress
    // directly, so the animation doesn't recompose the page every frame.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bg = MaterialTheme.colorScheme.background
    val cardBg = MaterialTheme.colorScheme.surfaceContainerHigh
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullW = with(density) { maxWidth.toPx() }
        val fullH = with(density) { maxHeight.toPx() }
        val barHeight = red.elevated.phmobile.ui.theme.bottomBarHeight
        val cardTop = with(density) { (maxHeight - navInset - barHeight - MINI_SLOT_HEIGHT + MINI_CARD_MARGIN).toPx() }.coerceAtLeast(1f)
        val cardH = with(density) { MINI_CARD_HEIGHT.toPx() }
        val inset = with(density) { 8.dp.toPx() }
        val radius = with(density) { 8.dp.toPx() }
        var closeDrag by remember { mutableFloatStateOf(0f) }
        Box(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset(lerpF(0f, inset, m.p).toInt(), (lerpF(0f, cardTop, m.p) + closeDrag).toInt()) }
                .layout { measurable, _ ->
                    val w = lerpF(fullW, fullW - 2 * inset, m.p).toInt().coerceAtLeast(1)
                    val h = lerpF(fullH, cardH, m.p).toInt().coerceAtLeast(1)
                    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                    layout(w, h) { placeable.place(0, 0) }
                }
                .graphicsLayer {
                    shape = RoundedCornerShape(radius * m.p)
                    clip = true
                    alpha = 1f - (closeDrag / 400f).coerceIn(0f, 0.8f)
                }
                .drawBehind { drawRect(androidx.compose.ui.graphics.lerp(bg, cardBg, m.p)) }
                .pointerInput(m) {
                    // Drag the video down to minimize, the mini player up to expand (the last direction decides);
                    // pull the mini player down to close it; swipe the page's video up for fullscreen.
                    var startP = 0f
                    var up = 0f
                    var lastDy = 0f
                    detectVerticalDragGestures(
                        onDragStart = { startP = m.p; up = 0f; lastDy = 0f; closeDrag = 0f },
                        onDragEnd = {
                            when {
                                closeDrag > 120f -> { closeDrag = 0f; pb.close() }
                                up < -120f -> { up = 0f; fullscreenToggle = true }
                                else -> {
                                    val toMini = when {
                                        lastDy > 1f -> true
                                        lastDy < -1f -> false
                                        else -> m.p > 0.5f
                                    }
                                    if (toMini) { if (pb.sheet.value == red.elevated.phmobile.playback.SheetState.EXPANDED) pb.minimize() else m.animateTo(1f) }
                                    else { if (pb.sheet.value == red.elevated.phmobile.playback.SheetState.MINIMIZED) pb.expand() else m.animateTo(0f) }
                                }
                            }
                            closeDrag = 0f
                        },
                        onDragCancel = { closeDrag = 0f; if (m.p > 0.5f) m.animateTo(1f) else m.animateTo(0f) },
                    ) { change, dy ->
                        change.consume()
                        lastDy = dy
                        when {
                            startP >= 0.99f && m.p >= 0.999f && (dy > 0 || closeDrag > 0) -> closeDrag = (closeDrag + dy).coerceAtLeast(0f)
                            startP <= 0.01f && m.p <= 0.001f && (dy < 0 || up < 0) -> up = (up + dy).coerceAtMost(0f)
                            else -> m.dragBy(dy / cardTop)
                        }
                    }
                }
                .then(if (miniVisible) Modifier.clickable(onClickLabel = stringResource(R.string.video_open)) { pb.expand() } else Modifier),
        ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        // Wide screens (tablets, foldables, landscape without auto-fullscreen): player + details on the left,
        // related videos in their own column on the right, like YouTube's large-screen layout.
        val wide = with(density) { fullW.toDp() } >= 840.dp && !fullscreen
        val statusPx = with(density) { statusTop.toPx() }
        Row(Modifier.fillMaxSize().offset { androidx.compose.ui.unit.IntOffset(0, (statusPx * (1f - m.p)).toInt()) }) {
        Column(Modifier.weight(if (wide) 0.64f else 1f).fillMaxHeight()) {
            val ratio = detail?.let { d -> (d.width ?: 16).toFloat() / (d.height ?: 9) } ?: (16f / 9f)
            val miniW = with(density) { MINI_THUMB_WIDTH.toPx() }
            val miniH = with(density) { MINI_THUMB_HEIGHT.toPx() }
            val maxPlayerH = fullH * 0.6f
            // A tall video gives way to its page: scrolling down first shrinks the player to 16:9, and back at the top
            // of the page it grows again. `shrink` is what is taken off its height, `room` how much can be taken.
            var shrink by rememberSaveable(now.viewKey) { mutableFloatStateOf(0f) }
            val room = remember { floatArrayOf(0f) }
            val giveWay = remember(now.viewKey) {
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        val take = minOf(-available.y, room[0] - shrink)
                        if (take <= 0f) return Offset.Zero
                        shrink += take
                        return Offset(0f, -take)
                    }
                    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                        val give = minOf(available.y, shrink)
                        if (give <= 0f) return Offset.Zero
                        shrink -= give
                        return Offset(0f, give)
                    }
                }
            }
            // Vertical videos would fill the screen: cap the player at 60% of the screen height (letterboxed).
            playerUi(Modifier.layout { measurable, c ->
                val full = c.maxWidth.toFloat()
                val w = lerpF(full, miniW, m.p).toInt().coerceAtLeast(1)
                val tall = minOf(full / ratio, maxPlayerH)
                room[0] = (tall - full * 9f / 16f).coerceAtLeast(0f)
                val h = lerpF(tall - shrink.coerceIn(0f, room[0]), miniH, m.p).toInt().coerceAtLeast(1)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(c.maxWidth, h) { placeable.placeRelative(0, 0) }
            })

            // Every video begins at the top of its page, also one whose page is there at once.
            Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize().nestedScroll(giveWay).graphicsLayer { alpha = (1f - m.p / 0.35f).coerceIn(0f, 1f) },
                state = rememberSaveable(now.viewKey, saver = LazyListState.Saver) { LazyListState() }, userScrollEnabled = !compact, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                when {
                    // A download without a saved page (older versions): just the title.
                    now.isLocal && detail == null -> item { red.elevated.phmobile.ui.components.VideoTitle(now.title, true, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium) }
                    now.loading && detail == null -> item { red.elevated.phmobile.ui.components.VideoPageSkeleton(now.title) }
                    now.error != null && detail == null -> item { ErrorBox(now.error!!) { pb.retry() } }
                    detail != null -> {
                        item { Details(now, onShowPlaylists = showPlaylists, onClip = makeClip, nav = nav, leave = leave) }
                        // Playlist panel while playing a playlist queue (YouTube shows it under the actions).
                        item { QueuePanel(now.viewKey) }
                        if (!settings.hideComments && ((detail.commentCount ?: 0) > 0 || detail.comments.isNotEmpty())) {
                            item { CommentsPreview(detail.commentCount ?: detail.comments.size, detail.comments.firstOrNull()) { commentsFor = now.viewKey } }
                        }
                        if (!settings.hideRelated && !wide) {
                            if (moreTabs.size > 1) item { MoreTabs(moreTabs, moreTab) { chosenTab = it } }
                            if (morePlaylists) items(inPlaylists, key = { "list:" + it.id }) { PlaylistRow(it, leave) }
                            else items(suggestions, key = { "rel:" + it.viewKey }) { v ->
                                VideoCard(v, settings, onOpen = { pb.open(it) }, modifier = Modifier.padding(bottom = 16.dp))
                            }
                        }
                    }
                }
            }
            // The chapters come up over the page below the video, and Back or the X takes them away again.
            androidx.compose.animation.AnimatedVisibility(
                visible = chapters != null && !compact, modifier = Modifier.fillMaxSize(),
                enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
                exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
            ) {
                // While it slides out the video may already be another one: it keeps what it showed.
                val shown = remember { mutableStateOf(chapters) }.also { if (chapters != null) it.value = chapters }.value
                androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    if (shown != null) ChapterList(shown, detail?.seekThumbnails, pb.player, onClose = { chaptersFor = null }, contentPadding = WindowInsets.navigationBars.asPaddingValues())
                }
            }
            }
        }
        if (wide && detail != null && !settings.hideRelated) {
            LazyColumn(Modifier.weight(0.36f).fillMaxHeight().graphicsLayer { alpha = (1f - m.p / 0.35f).coerceIn(0f, 1f) },
                state = rememberSaveable(now.viewKey, saver = LazyListState.Saver) { LazyListState() }, userScrollEnabled = !compact, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                if (moreTabs.size > 1) item { MoreTabs(moreTabs, moreTab) { chosenTab = it } }
                if (morePlaylists) items(inPlaylists, key = { "listw:" + it.id }) { PlaylistRow(it, leave) }
                else items(suggestions, key = { "relw:" + it.viewKey }) { v -> VideoRow(v, onOpen = { pb.open(it) }) }
            }
        }
        }
        // The mini player's title, uploader and buttons, next to the shrunken video; fades in near the end.
        if (miniVisible) MiniBar(now, Modifier.fillMaxSize().graphicsLayer { alpha = ((m.p - 0.6f) / 0.4f).coerceIn(0f, 1f) })
        }
        }
    }
}

/** The Save-to-playlist dialog, the comments and the devices for streaming (normal view and fullscreen). */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoSheets(now: NowPlaying, showPlaylists: Boolean, closePlaylists: () -> Unit, showComments: Boolean, closeComments: () -> Unit, leave: (() -> Unit) -> Unit) {
    val pb = LocalContext.current.container.playback
    val detail = now.detail
    val castSheet by pb.castSheet.collectAsState()
    if (castSheet) CastSheet(pb.cast) { pb.showCastSheet(false) }
    if (showPlaylists) {
        PlaylistDialog(
            playlists = now.playlists,
            onDismiss = closePlaylists,
            onAdd = { pb.addToPlaylist(it); closePlaylists() },
            onCreate = { t, tags, d, priv -> pb.createPlaylist(t, tags, d, priv); closePlaylists() },
            onWatchLater = { pb.setWatchLater(true); closePlaylists() },
        )
    }
    if (showComments && detail != null) {
        LaunchedEffect(detail.viewKey) { pb.loadComments() }
        val nav = LocalAppNav.current
        // A name or an address in a comment leads to a page behind the player.
        CompositionLocalProvider(LocalAppNav provides remember(nav) { nav.after { leave { } } }) {
            CommentsSheet(
                count = detail.commentCount ?: detail.comments.size, comments = detail.comments, loading = now.commentsLoading,
                popular = now.popularComments, canPost = detail.commentAddUrl != null || detail.comments.any { it.replyUrl != null },
                onSort = pb::sortComments, onPost = pb::postComment, onVote = pb::rateComment, onDelete = pb::deleteComment,
                onDismiss = closeComments,
            )
        }
    }
}

/** The same places, each after [first], which makes room for them. */
private fun AppNav.after(first: () -> Unit) = AppNav(
    video = { first(); video(it) }, videoKey = { key, title -> first(); videoKey(key, title) }, profile = { path, name -> first(); profile(path, name) },
    category = { path, title -> first(); category(path, title) }, search = { first(); search(it) }, gif = { id, title -> first(); gif(id, title) },
    album = { id, title -> first(); album(id, title) }, photo = { first(); photo(it) }, playlist = { id, title -> first(); playlist(id, title) },
    shorts = { keys, feed -> first(); shorts(keys, feed) }, page = { first(); page(it) }, back = back,
)

/** Fullscreen action row: like · dislike · comments · save · share · clip · ⋯ (YouTube's landscape controls). */
@Composable
private fun FullscreenActions(now: NowPlaying, settings: Settings, onComments: () -> Unit, onSave: () -> Unit, onClip: () -> Unit, leave: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val pb = context.container.playback
    val d = now.detail ?: return
    @Composable
    fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, count: String? = null, onClick: () -> Unit) {
        Column(Modifier.clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, label, tint = if (active) Accent else Color.White, modifier = Modifier.size(24.dp))
            if (count != null) Text(count, color = Color.White, style = MaterialTheme.typography.labelSmall)
        }
    }
    // The site takes no votes, comments or playlists for clips.
    if (!d.isClip) {
        Action(if (now.voted == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, stringResource(R.string.common_like), now.voted == true, d.likes?.toLong()?.let(::formatCount)) { pb.rate(true) }
        Action(if (now.voted == false) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, stringResource(R.string.common_dislike), now.voted == false, d.dislikes?.toLong()?.let(::formatCount)) { pb.rate(false) }
        if (!settings.hideComments) Action(Icons.AutoMirrored.Outlined.Comment, stringResource(R.string.common_comments), count = d.commentCount?.toLong()?.let(::formatCount), onClick = onComments)
        Action(Icons.Outlined.BookmarkBorder, stringResource(R.string.common_save), onClick = onSave)
    }
    Action(Icons.Filled.Share, stringResource(R.string.common_share)) { shareVideo(context, d.viewKey, d.title) }
    // Upright one more would push the ⋯ out of sight, so there it is in the menu.
    val narrow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } < 600.dp
    if (d.clipSource != null && !narrow) Action(Icons.Filled.ContentCut, stringResource(R.string.clip_make), onClick = onClip)
    Box {
        var menu by remember { mutableStateOf(false) }
        Action(Icons.Filled.MoreHoriz, stringResource(R.string.common_more)) { menu = true }
        AppDirection { DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (!d.isClip) {
                DropdownMenuItem(text = { Text(stringResource(if (now.inWatchLater) R.string.card_watch_later_remove else R.string.card_watch_later_save)) },
                    onClick = { menu = false; pb.setWatchLater(!now.inWatchLater) })
                DropdownMenuItem(text = { Text(stringResource(if (d.isFavourite) R.string.card_favorites_remove else R.string.card_favorites_add)) }, onClick = { menu = false; pb.toggleFavourite() })
            }
            if (d.clipSource != null && narrow) DropdownMenuItem(text = { Text(stringResource(R.string.clip_make)) }, onClick = { menu = false; onClip() })
            if (d.progressiveSource != null) DropdownMenuItem(text = { Text(stringResource(R.string.common_download)) }, onClick = { menu = false; pb.download() })
            RareActions(d, close = { menu = false }, leave)
        } }
    }
}

/** What the ⋮ of the page and the ⋯ of the fullscreen player both offer: hiding the uploader's videos and reporting this one. */
@Composable
private fun RareActions(d: VideoDetail, close: () -> Unit, leave: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val nav = LocalAppNav.current
    d.uploader?.let { u ->
        DropdownMenuItem(text = { Text(stringResource(R.string.hide_menu_uploader, u.name), maxLines = 2, overflow = TextOverflow.Ellipsis) }, onClick = {
            close()
            context.hideRules.add(u)?.let { rule -> c.playback.undoable(resources.getString(R.string.hide_added, u.name)) { context.hideRules.remove(rule) } }
        })
    }
    val report = stringResource(R.string.player_report)
    DropdownMenuItem(text = { Text(report) }, onClick = {
        close()
        // The form is a page of the site itself, opened with the account.
        if (c.mayChange()) {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, videoUrl(d.viewKey)))
            c.playback.message(resources.getString(R.string.player_report_copied))
            leave { nav.page("sitepage?url=${Uri.encode("/content-removal")}&title=${Uri.encode(report)}") }
        }
    })
}

/** "More videos" panel: the uploader with the Subscribe button. */
@Composable
private fun UploaderCard(now: NowPlaying) {
    val pb = LocalContext.current.container.playback
    val d = now.detail ?: return
    val u = d.uploader ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        InitialAvatar(u.name, 36.dp, d.uploaderAvatar)
        Text(u.name, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp).weight(1f))
        if (d.subscription != null) {
            val subbed = now.subscribed == true
            Text(stringResource(if (subbed) R.string.common_subscribed else R.string.common_subscribe), style = MaterialTheme.typography.labelLarge,
                color = if (subbed) Color.White else Color.Black,
                modifier = Modifier.clip(CircleShape).background(if (subbed) Color(0x33FFFFFF) else Color.White)
                    .clickable(role = Role.Button, onClick = pb::toggleSubscribe).padding(horizontal = 14.dp, vertical = 8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Details(now: NowPlaying, onShowPlaylists: () -> Unit, onClip: () -> Unit, nav: VideoNav, leave: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val app = LocalAppNav.current
    val pb = context.container.playback
    val d = now.detail ?: return
    var expanded by rememberSaveable(d.viewKey) { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.clickable { expanded = !expanded }) {
            red.elevated.phmobile.ui.components.VideoTitle(d.title, now.isLocal, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(
                listOfNotNull(d.uploader?.name, d.views?.let { viewsText(it) }, d.addedText, d.ratingPercent?.let { stringResource(R.string.common_liked, it) }, stringResource(R.string.video_more)).inOneLine("  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // Channel row like current YouTube: avatar · name, Subscribe pill and ⋮ on the right.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            d.uploader?.let { u ->
                Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(enabled = u.path != null) { leave { app.uploader(u) } }, verticalAlignment = Alignment.CenterVertically) {
                    InitialAvatar(u.name, 36.dp, d.uploaderAvatar)
                    Text(u.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = if (' ' in u.name) 2 else 1, overflow = TextOverflow.Ellipsis,
                        autoSize = TextAutoSize.StepBased(11.sp, MaterialTheme.typography.titleSmall.fontSize), modifier = Modifier.padding(start = 12.dp).weight(1f, fill = false))
                    red.elevated.phmobile.ui.components.UploaderBadges(u, 16.dp)
                }
            } ?: Box(Modifier.weight(1f))
            if (d.subscription != null) {
                val subbed = now.subscribed == true
                Text(
                    stringResource(if (subbed) R.string.common_subscribed else R.string.common_subscribe),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (subbed) MaterialTheme.colorScheme.onSurface else red.elevated.phmobile.ui.theme.onEmphasis,
                    modifier = Modifier.padding(start = 8.dp).clip(CircleShape)
                        .background(if (subbed) MaterialTheme.colorScheme.surfaceContainerHigh else red.elevated.phmobile.ui.theme.emphasis)
                        .clickable(role = Role.Button, onClick = pb::toggleSubscribe).padding(horizontal = 14.dp, vertical = 6.dp), // 32dp pill
                )
            }
            Box(Modifier.offset(x = 12.dp)) { // its dots line up with the edge of everything else
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { RareActions(d, close = { menu = false }, leave) }
            }
        }

        // Who else is in the video: the page's pornstars and models, without the one whose video it is (named above).
        val others = d.pornstars.filter { it.path != d.uploader?.path && !it.name.equals(d.uploader?.name, ignoreCase = true) }
        if (others.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.video_with), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            others.forEach { p ->
                AssistChip(
                    onClick = { leave { nav.onPerformer(p.path, p.name) } },
                    label = { Text(p.name, maxLines = 1) },
                    leadingIcon = { Icon(androidx.compose.material.icons.Icons.Filled.Person, null, Modifier.size(androidx.compose.material3.AssistChipDefaults.IconSize)) },
                )
            }
        }

        // Action pills: like|dislike · save · … (scrolls horizontally). A clip only has its full video and a share link.
        if (d.isClip) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            d.fullVideo?.path?.substringAfter("viewkey=")?.let { key -> Pill(Icons.Filled.PlayArrow, stringResource(R.string.common_full_video), false) { pb.open(key) } }
            Pill(Icons.Filled.Share, stringResource(R.string.common_share), false) { shareVideo(context, d.viewKey, d.title) }
        } else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // like | dislike in one pill
            Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clickable { pb.rate(true) }.padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (now.voted == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, stringResource(R.string.common_like), Modifier.height(18.dp), tint = if (now.voted == true) Accent else MaterialTheme.colorScheme.onSurface)
                    Text(d.likes?.toLong()?.let(::formatCount).orEmpty(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
                }
                Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outline))
                Row(Modifier.clickable { pb.rate(false) }.padding(start = 10.dp, end = 14.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (now.voted == false) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, stringResource(R.string.common_dislike), Modifier.height(18.dp), tint = if (now.voted == false) Accent else MaterialTheme.colorScheme.onSurface)
                    Text(d.dislikes?.toLong()?.let(::formatCount).orEmpty(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
                }
            }
            Pill(Icons.Outlined.BookmarkBorder, stringResource(R.string.common_save), false, onClick = onShowPlaylists)
            // Reactive: turns into a highlighted "Saved" once added; tapping that takes it off again.
            if (now.inWatchLater) Pill(Icons.Filled.CheckCircle, stringResource(R.string.video_saved), true, stringResource(R.string.card_watch_later_remove)) { pb.setWatchLater(false) }
            else Pill(Icons.Filled.WatchLater, stringResource(R.string.title_watch_later), false) { pb.setWatchLater(true) }
            Pill(if (d.isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "", d.isFavourite,
                stringResource(if (d.isFavourite) R.string.card_favorites_remove else R.string.card_favorites_add)) { pb.toggleFavourite() }
            Pill(Icons.Filled.Share, "", false, stringResource(R.string.common_share)) { shareVideo(context, d.viewKey, d.title) }
            if (d.progressiveSource != null) Pill(Icons.Filled.Download, "", false, stringResource(R.string.common_download)) { pb.download() }
            if (d.clipSource != null) Pill(Icons.Filled.ContentCut, stringResource(R.string.clip_make), false, onClick = onClip)
        }

        if (expanded) DescriptionSheet(d, nav, onDismiss = { expanded = false }) { go -> expanded = false; leave(go) }
    }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, description: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, description, tint = if (active) Accent else MaterialTheme.colorScheme.onSurface, modifier = Modifier.height(18.dp))
        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun CommentsPreview(count: Int, first: Comment?, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 16.dp)
            .clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(14.dp),
    ) {
        Text(stringResource(R.string.common_comments) + "  $count", style = MaterialTheme.typography.titleSmall)
        first?.let {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                InitialAvatar(it.author, 24.dp)
                Text(it.message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** YouTube-style description panel: title, a likes / views / date stats row, then people, categories and tags. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DescriptionSheet(d: red.elevated.phmobile.extractor.model.VideoDetail, nav: VideoNav, onDismiss: () -> Unit, leave: (() -> Unit) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.video_description), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            HorizontalDivider()
            Text(d.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stat(d.likes?.toLong()?.let(::formatCount) ?: "–", stringResource(R.string.video_likes))
                Stat(d.views?.let(::formatCount) ?: "–", stringResource(R.string.video_views))
                // Day and month in the order of the app's language, the year below.
                val date = d.uploadDate?.let { runCatching { LocalDate.parse(it.substringBefore('T')) }.getOrNull() }
                    ?.let { Date.from(it.atStartOfDay(ZoneId.systemDefault()).toInstant()) }
                fun part(skeleton: String) = date?.let { DateFormat.getInstanceForSkeleton(skeleton, AppLanguages.locale).format(it) }
                Stat(part("MMdd") ?: d.addedText ?: "–", part("y") ?: "")
            }
            d.ratingPercent?.let { Text(stringResource(R.string.video_rating, it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (d.pornstars.isNotEmpty()) ChipRow(stringResource(R.string.nav_pornstars), d.pornstars.map { it.name to { leave { nav.onPerformer(it.path, it.name) } } })
            if (d.categories.isNotEmpty()) ChipRow(stringResource(R.string.nav_categories), d.categories.map { it.name to { leave { nav.onCategory(it.path, it.name) } } })
            if (d.tags.isNotEmpty()) ChipRow(stringResource(R.string.video_tags), d.tags.map { it.name to { leave { nav.onSearch(it.name) } } })
            // Spoken in the video; the site seldom knows.
            if (d.languages.isNotEmpty()) ChipRow(stringResource(R.string.settings_language_title), d.languages.map { l ->
                val name = languageName(l)
                val title = stringResource(R.string.list_spoken_in, name)
                name to { leave { nav.onCategory(l.path, title) } }
            })
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(label: String, items: List<Pair<String, () -> Unit>>) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.forEach { (name, onClick) -> AssistChip(onClick = onClick, label = { Text(name) }) }
        }
    }
}

/** Space the mini player takes above the bottom bar (the app's lists end above it). */
val MINI_SLOT_HEIGHT = 74.dp
private val MINI_CARD_HEIGHT = 66.dp
private val MINI_CARD_MARGIN = 4.dp
private val MINI_THUMB_WIDTH = 114.dp
private val MINI_THUMB_HEIGHT = 64.dp

private fun lerpF(a: Float, b: Float, t: Float) = a + (b - a) * t

/**
 * Progress of the video sheet: 0 = the full video page, 1 = the mini player. The page and the mini player are one
 * layout driven by this value; dragging moves it directly and [animateTo] settles it (Motion easing).
 */
class SheetMotion(val progress: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, private val scope: kotlinx.coroutines.CoroutineScope) {
    val p: Float get() = progress.value
    fun dragBy(delta: Float) { scope.launch { progress.snapTo((progress.value + delta).coerceIn(0f, 1f)) } }
    fun animateTo(target: Float) {
        scope.launch {
            progress.animateTo(target, androidx.compose.animation.core.tween(red.elevated.phmobile.ui.theme.Motion.MEDIUM, easing = red.elevated.phmobile.ui.theme.Motion.Emphasized))
        }
    }
    suspend fun snapTo(v: Float) = progress.snapTo(v)
}

/** The mini player's text and buttons, to the right of the video thumbnail slot, with the progress line below. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun MiniBar(now: NowPlaying, modifier: Modifier) {
    val pb = LocalContext.current.container.playback
    val place = pb.cast.placeText()
    var playing by remember { mutableStateOf(!Util.shouldShowPlayButton(pb.player)) }
    var progress by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
        val l = object : Player.Listener { override fun onEvents(player: Player, events: Player.Events) { playing = !Util.shouldShowPlayButton(player) } }
        pb.player.addListener(l)
        onDispose { pb.player.removeListener(l) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            val d = pb.player.duration
            progress = if (d > 0) pb.player.currentPosition.toFloat() / d else 0f
            delay(500)
        }
    }
    Box(modifier) {
        Row(Modifier.padding(start = MINI_THUMB_WIDTH).fillMaxWidth().height(MINI_THUMB_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                red.elevated.phmobile.ui.components.VideoTitle(now.title, now.isLocal, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                (place ?: now.detail?.uploader?.name)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = if (place != null) Accent else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = pb::playOrPause) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (playing) R.string.common_pause else R.string.common_play))
            }
            IconButton(onClick = pb::close) { Icon(Icons.Default.Close, stringResource(R.string.common_close)) }
        }
        val line = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp)
        LeftToRight { LinearProgressIndicator(progress = { progress }, modifier = line, color = Accent, trackColor = Color.Transparent) }
    }
}

/** Pick an existing playlist, or create one with this video (the site creates playlists with a first video). */
@Composable
private fun PlaylistDialog(
    playlists: List<Playlist>?,
    onDismiss: () -> Unit,
    onAdd: (Playlist) -> Unit,
    onCreate: (title: String, tags: List<String>, description: String, private: Boolean) -> Unit,
    onWatchLater: (() -> Unit)? = null,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    val draft = rememberSaveable(saver = PlaylistDraft.Saver) { PlaylistDraft() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (creating) R.string.playlist_new else R.string.card_save_to_playlist)) },
        text = {
            if (creating) PlaylistFields(draft) else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Watch later first, like YouTube's save sheet.
                if (onWatchLater != null) Row(Modifier.fillMaxWidth().clickable(onClick = onWatchLater).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.WatchLater, null)
                    Text(stringResource(R.string.title_watch_later), modifier = Modifier.padding(start = 12.dp))
                }
                when {
                    playlists == null -> LoadingBox()
                    playlists.isEmpty() -> Text(stringResource(R.string.playlist_none))
                    else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(playlists, key = { it.id }) { p ->
                            Row(Modifier.fillMaxWidth().clickable { onAdd(p) }.padding(vertical = 10.dp)) {
                                Text(p.title, modifier = Modifier.weight(1f))
                                p.videoCount?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creating) TextButton(enabled = draft.valid, onClick = { onCreate(draft.title.trim(), draft.tagList, draft.description, draft.private) }) { Text(stringResource(R.string.playlist_create)) }
            else TextButton(onClick = { creating = true }) { Text(stringResource(R.string.playlist_new)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/**
 * "Save to playlist" from a list item's ⋮ menu: the site needs the video page's token, so the video is
 * loaded first, then the same dialog as on the video page is shown.
 */
@Composable
fun SaveToPlaylistFlow(video: red.elevated.phmobile.extractor.model.VideoSummary, onDone: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    var playlists by remember { mutableStateOf<List<Playlist>?>(null) }
    // In privacy mode there is no account whose playlists could be shown; the user is told so.
    val private = remember { c.privateMode.on.value }
    if (private) {
        LaunchedEffect(Unit) { c.mayChange(); onDone() }
        return
    }
    LaunchedEffect(video.viewKey) {
        runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val user = c.user ?: c.api.currentUser().username
                c.api.playlists(user)
            }
        }.onSuccess { playlists = it }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                c.report(it)
                c.playback.message(context.errorText(it))
                playlists = emptyList()
            }
    }
    PlaylistDialog(
        playlists = playlists,
        onDismiss = onDone,
        // Local-first: queued for the site (SyncQueue), confirmed at once.
        onAdd = { p -> onDone(); if (c.mayChange()) { c.sync.addToPlaylist(video, p.id, p.title); c.playback.message(resources.getString(R.string.player_playlist_saved)) } },
        // Creating a playlist needs the new playlist's id back, so it stays a direct request.
        onCreate = { t, tags, desc, priv ->
            onDone()
            if (c.mayChange()) c.userAction {
                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.api.createPlaylist(t, tags, desc, priv, c.api.video(video.viewKey)) } }
                    .onSuccess { c.playback.message(resources.getString(R.string.playlist_created, t)) }
                    .onFailure { c.report(it); c.playback.message(context.errorText(it)) }
            }
        },
        onWatchLater = { onDone(); if (c.mayChange()) { c.sync.setWatchLater(video, true); c.playback.message(resources.getString(R.string.card_watch_later_saved)) } },
    )
}

/** Collapsible "playlist · i / n" card; expanded it lists the queue, current video highlighted. */
@Composable
private fun QueuePanel(currentKey: String?) {
    val pb = LocalContext.current.container.playback
    val q by pb.queue.collectAsState()
    val queue = q ?: return
    val index = queue.videos.indexOfFirst { it.viewKey == currentKey }
    if (index < 0) return
    var open by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(queue.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val next = queue.videos.getOrNull(index + 1)
                Text(if (next == null) stringResource(R.string.video_queue, index + 1, queue.videos.size) else stringResource(R.string.video_queue_next, index + 1, queue.videos.size, next.title),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // No close button: the playlist ends only when a video outside it is opened (it was too easy to hit).
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, stringResource(if (open) R.string.video_collapse else R.string.video_expand),
                modifier = Modifier.padding(end = 12.dp))
        }
        // Lazy: a playlist can hold thousands of videos. It opens at the one playing.
        if (open) LazyColumn(Modifier.heightIn(max = 360.dp), androidx.compose.foundation.lazy.rememberLazyListState(index)) {
            itemsIndexed(queue.videos) { i, v ->
                Box(Modifier.background(if (i == index) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)) {
                    VideoRow(v, onOpen = { pb.playQueue(queue.videos, it, queue.title) })
                }
            }
        }
    }
}
