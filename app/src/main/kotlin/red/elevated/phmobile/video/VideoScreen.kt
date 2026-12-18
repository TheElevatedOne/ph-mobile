package red.elevated.phmobile.video

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.MoreHoriz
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import red.elevated.phmobile.LocalPip
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.playback.NowPlaying
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.VideoCard
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.components.shareVideo
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.delay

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
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var fullscreenToggle by rememberSaveable { mutableStateOf(false) }
    val fullscreen = fullscreenToggle || (landscape && !vertical && settings.autoFullscreenOnRotate)
    var showPlaylists by remember { mutableStateOf(false) }
    var showComments by remember { mutableStateOf(false) }
    val sheet by pb.sheet.collectAsState()

    LaunchedEffect(fullscreenToggle, vertical) {
        activity.requestedOrientation = when {
            fullscreenToggle && !vertical -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            fullscreenToggle && vertical -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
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
    // Back minimizes the page; while minimized the app's own back handling applies.
    BackHandler(enabled = fullscreenToggle || sheet == red.elevated.phmobile.playback.SheetState.EXPANDED) {
        if (fullscreenToggle) fullscreenToggle = false else pb.minimize()
    }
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

    val leave: (() -> Unit) -> Unit = { action -> fullscreenToggle = false; pb.minimize(); action() }

    val loopMode by pb.loopMode.collectAsState()
    val scope0 = androidx.compose.runtime.rememberCoroutineScope()
    val m = motion ?: remember { SheetMotion(androidx.compose.animation.core.Animatable(0f), scope0) }
    // Anything but fully expanded: the player shows just the picture (no controls or gestures) while it shrinks.
    val compact by remember(m) { androidx.compose.runtime.derivedStateOf { m.p > 0.01f } }
    val miniVisible by remember(m) { androidx.compose.runtime.derivedStateOf { m.p > 0.55f } }
    val playerUi: @Composable (Modifier) -> Unit = { mod ->
        VideoPlayer(
            player = pb.player,
            settings = settings,
            streams = now.streams,
            quality = now.quality,
            seekThumbs = detail?.seekThumbnails,
            fullscreen = fullscreen,
            inPip = inPip,
            onQuality = pb::selectQuality,
            onSpeed = pb::setSpeed,
            loopMode = loopMode,
            onLoop = pb::cycleLoop,
            onNext = if (detail != null && (detail.related.isNotEmpty() || detail.recommended.isNotEmpty())) pb::playNext else null,
            onFullscreen = { fullscreenToggle = !fullscreen },
            onPip = { pip.enter() },
            onMinimize = { if (fullscreenToggle) fullscreenToggle = false else pb.minimize() },
            onBeforePlay = pb::ensureFreshStreams,
            modifier = mod,
            compact = compact,
            uploader = detail?.uploader?.name,
            actions = if (detail != null && fullscreen) ({
                FullscreenActions(now, settings, onComments = { showComments = true }, onSave = { showPlaylists = true; pb.loadPlaylists() })
            }) else null,
            moreVideos = if (detail != null && !settings.hideRelated) (detail.related + detail.recommended).distinctBy { it.viewKey } else emptyList(),
            onOpenVideo = { pb.open(it) },
            uploaderCard = if (detail?.uploader != null) ({ UploaderCard(now) }) else null,
        )
    }

    if (fullscreen || inPip) {
        playerUi(Modifier.fillMaxSize())
        // The comments and save sheets also open from the fullscreen action row.
        if (!inPip) VideoSheets(now, showPlaylists, { showPlaylists = it }, showComments, { showComments = it })
        return
    }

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
                .then(if (miniVisible) Modifier.clickable(onClickLabel = "Open the video") { pb.expand() } else Modifier),
        ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        // Wide screens (tablets, foldables, landscape without auto-fullscreen): player + details on the left,
        // related videos in their own column on the right, like YouTube's large-screen layout.
        val wide = with(density) { fullW.toDp() } >= 840.dp && !fullscreen
        val statusPx = with(density) { statusTop.toPx() }
        Row(Modifier.fillMaxSize().offset { androidx.compose.ui.unit.IntOffset(0, (statusPx * (1f - m.p)).toInt()) }) {
        Column(Modifier.weight(if (wide) 0.64f else 1f).fillMaxHeight()) {
            val ratio = detail?.let { d -> (d.width ?: 16).toFloat() / (d.height ?: 9) } ?: (16f / 9f)
            val screenH = LocalConfiguration.current.screenHeightDp.dp
            val miniW = with(density) { MINI_THUMB_WIDTH.toPx() }
            val miniH = with(density) { MINI_THUMB_HEIGHT.toPx() }
            val maxPlayerH = with(density) { (screenH * 0.6f).toPx() }
            // Vertical videos would fill the screen: cap the player at 60% of the screen height (letterboxed).
            playerUi(Modifier.layout { measurable, c ->
                val full = c.maxWidth.toFloat()
                val w = lerpF(full, miniW, m.p).toInt().coerceAtLeast(1)
                val h = lerpF(minOf(full / ratio, maxPlayerH), miniH, m.p).toInt().coerceAtLeast(1)
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
                layout(c.maxWidth, h) { placeable.place(0, 0) }
            })

            LazyColumn(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - m.p / 0.35f).coerceIn(0f, 1f) },
                userScrollEnabled = !compact, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                when {
                    // A download without a saved page (older versions): just the title.
                    now.isLocal && detail == null -> item { red.elevated.phmobile.ui.components.VideoTitle(now.title, true, Modifier.padding(12.dp), style = MaterialTheme.typography.titleMedium) }
                    now.loading && detail == null -> item { red.elevated.phmobile.ui.components.VideoPageSkeleton(now.title) }
                    now.error != null && detail == null -> item { ErrorBox(now.error!!) { pb.retry() } }
                    detail != null -> {
                        item { Details(now, settings, onShowPlaylists = { showPlaylists = true; pb.loadPlaylists() }, nav = nav, leave = leave) }
                        // Playlist panel while playing a playlist queue (YouTube shows it under the actions).
                        item { QueuePanel(now.viewKey) }
                        if (!settings.hideComments && ((detail.commentCount ?: 0) > 0 || detail.comments.isNotEmpty())) {
                            item { CommentsPreview(detail.commentCount ?: detail.comments.size, detail.comments.firstOrNull()) { showComments = true } }
                        }
                        if (!settings.hideRelated && !wide) {
                            val related = (detail.related + detail.recommended).distinctBy { it.viewKey }
                            items(related, key = { "rel:" + it.viewKey }) { v ->
                                VideoCard(v, settings, onOpen = { pb.open(it) }, modifier = Modifier.padding(bottom = 16.dp))
                            }
                        }
                    }
                }
            }
        }
        if (wide && detail != null && !settings.hideRelated) {
            val related = (detail.related + detail.recommended).distinctBy { it.viewKey }
            LazyColumn(Modifier.weight(0.36f).fillMaxHeight().graphicsLayer { alpha = (1f - m.p / 0.35f).coerceIn(0f, 1f) },
                userScrollEnabled = !compact, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                items(related, key = { "relw:" + it.viewKey }) { v -> VideoRow(v, onOpen = { pb.open(it) }) }
            }
        }
        }
        // The mini player's title, uploader and buttons, next to the shrunken video; fades in near the end.
        if (miniVisible) MiniBar(now, Modifier.fillMaxSize().graphicsLayer { alpha = ((m.p - 0.6f) / 0.4f).coerceIn(0f, 1f) })
        }
        }
    }

    VideoSheets(now, showPlaylists, { showPlaylists = it }, showComments, { showComments = it })
}

/** The Save-to-playlist dialog and the comments sheet (normal view and fullscreen). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoSheets(now: NowPlaying, showPlaylists: Boolean, setPlaylists: (Boolean) -> Unit, showComments: Boolean, setComments: (Boolean) -> Unit) {
    val pb = LocalContext.current.container.playback
    val detail = now.detail
    if (showPlaylists) {
        PlaylistDialog(
            playlists = now.playlists,
            onDismiss = { setPlaylists(false) },
            onAdd = { pb.addToPlaylist(it); setPlaylists(false) },
            onCreate = { t, tags, d, priv -> pb.createPlaylist(t, tags, d, priv); setPlaylists(false) },
            onWatchLater = { pb.watchLater(); setPlaylists(false) },
        )
    }
    if (showComments && detail != null) {
        ModalBottomSheet(onDismissRequest = { setComments(false) }, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            // YouTube-style comments panel: title + count, close, divider, Top/Newest chips.
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Comments", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("  ${detail.commentCount ?: detail.comments.size}", style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                IconButton(onClick = { setComments(false) }) { Icon(Icons.Filled.Close, "Close") }
            }
            HorizontalDivider()
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(true to "Top", false to "Newest").forEach { (popular, label) ->
                    FilterChip(
                        selected = now.popularComments == popular, onClick = { pb.sortComments(popular) }, label = { Text(label) }, border = null,
                        colors = red.elevated.phmobile.ui.theme.tabChipColors(MaterialTheme.colorScheme.surfaceContainerHighest),
                    )
                }
            }
            var replyTo by remember { mutableStateOf<Comment?>(null) }
            if (detail.commentAddUrl != null || detail.comments.any { it.replyUrl != null }) {
                CommentComposer(replyTo, onCancelReply = { replyTo = null }) { text, done -> pb.postComment(text, replyTo) { replyTo = null; done() } }
            }
            if (detail.comments.isEmpty()) Text("No comments yet.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp).imePadding()) {
                items(detail.comments) { cm ->
                    CommentRow(cm, onVote = { like -> pb.rateComment(cm, like) }, onReply = { replyTo = cm }, onDelete = { pb.deleteComment(cm) })
                }
            }
        }
    }
}

/** Fullscreen action row: like · dislike · comments · save · share · ⋯ (YouTube's landscape controls). */
@Composable
private fun FullscreenActions(now: NowPlaying, settings: Settings, onComments: () -> Unit, onSave: () -> Unit) {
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
    Action(if (now.voted == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "Like", now.voted == true, d.likes?.toLong()?.let(::formatCount)) { pb.rate(true) }
    Action(if (now.voted == false) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, "Dislike", now.voted == false, d.dislikes?.toLong()?.let(::formatCount)) { pb.rate(false) }
    if (!settings.hideComments) Action(Icons.AutoMirrored.Outlined.Comment, "Comments", count = d.commentCount?.toLong()?.let(::formatCount), onClick = onComments)
    Action(Icons.Outlined.BookmarkBorder, "Save", onClick = onSave)
    Action(Icons.Filled.Share, "Share") { shareVideo(context, d.viewKey, d.title) }
    Box {
        var menu by remember { mutableStateOf(false) }
        Action(Icons.Filled.MoreHoriz, "More") { menu = true }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(if (now.inWatchLater) "Saved to Watch later" else "Save to Watch later") }, enabled = !now.inWatchLater,
                onClick = { menu = false; pb.watchLater() })
            DropdownMenuItem(text = { Text(if (d.isFavourite) "Remove from favorites" else "Add to favorites") }, onClick = { menu = false; pb.toggleFavourite() })
            if (d.progressiveSource != null) DropdownMenuItem(text = { Text("Download") }, onClick = { menu = false; pb.download() })
        }
    }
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
            Text(if (subbed) "Subscribed" else "Subscribe", style = MaterialTheme.typography.labelLarge,
                color = if (subbed) Color.White else Color.Black,
                modifier = Modifier.clip(CircleShape).background(if (subbed) Color(0x33FFFFFF) else Color.White)
                    .clickable(onClick = pb::toggleSubscribe).padding(horizontal = 14.dp, vertical = 8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Details(now: NowPlaying, settings: Settings, onShowPlaylists: () -> Unit, nav: VideoNav, leave: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val pb = context.container.playback
    val d = now.detail ?: return
    var expanded by rememberSaveable(d.viewKey) { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.clickable { expanded = !expanded }) {
            red.elevated.phmobile.ui.components.VideoTitle(d.title, now.isLocal, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2)
            Text(
                listOfNotNull(d.uploader?.name, d.views?.let { "${formatCount(it)} views" }, d.addedText, d.ratingPercent?.let { "$it% liked" }).joinToString("  ") +
                    "  …more",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        // Channel row like current YouTube: avatar · name, Subscribe pill on the right.
        val openUploader: () -> Unit = {
            d.uploader?.let { u ->
                val path = u.path
                if (path != null) when (u.type) {
                    UploaderType.CHANNEL -> leave { nav.onChannel(path, u.name) }
                    UploaderType.MODEL, UploaderType.PORNSTAR -> leave { nav.onPerformer(path, u.name) }
                    else -> Unit
                }
            }
        }
        if (d.uploader != null || d.subscription != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            d.uploader?.let { u ->
                Row(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = openUploader), verticalAlignment = Alignment.CenterVertically) {
                    InitialAvatar(u.name, 36.dp, d.uploaderAvatar)
                    Text(u.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).weight(1f, fill = false))
                    red.elevated.phmobile.ui.components.UploaderBadges(u, 16.dp)
                }
            } ?: Box(Modifier.weight(1f))
            if (d.subscription != null) {
                val subbed = now.subscribed == true
                Text(
                    if (subbed) "Subscribed" else "Subscribe",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (subbed) MaterialTheme.colorScheme.onSurface else red.elevated.phmobile.ui.theme.onEmphasis,
                    modifier = Modifier.padding(start = 8.dp).clip(CircleShape)
                        .background(if (subbed) MaterialTheme.colorScheme.surfaceContainerHigh else red.elevated.phmobile.ui.theme.emphasis)
                        .clickable(onClick = pb::toggleSubscribe).padding(horizontal = 14.dp, vertical = 6.dp), // 32dp pill
                )
            }
        }

        // Action pills: like|dislike · save · … (scrolls horizontally)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // like | dislike in one pill
            Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.clickable { pb.rate(true) }.padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (now.voted == true) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "Like", Modifier.height(18.dp), tint = if (now.voted == true) Accent else MaterialTheme.colorScheme.onSurface)
                    Text(d.likes?.toLong()?.let(::formatCount).orEmpty(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
                }
                Box(Modifier.width(1.dp).height(20.dp).background(MaterialTheme.colorScheme.outline))
                Row(Modifier.clickable { pb.rate(false) }.padding(start = 10.dp, end = 14.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (now.voted == false) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, "Dislike", Modifier.height(18.dp), tint = if (now.voted == false) Accent else MaterialTheme.colorScheme.onSurface)
                    Text(d.dislikes?.toLong()?.let(::formatCount).orEmpty(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
                }
            }
            Pill(Icons.Outlined.BookmarkBorder, "Save", false, onShowPlaylists)
            // Reactive: turns into a highlighted "Saved" once added.
            if (now.inWatchLater) Pill(Icons.Filled.CheckCircle, "Saved", true) {}
            else Pill(Icons.Filled.WatchLater, "Watch later", false) { pb.watchLater() }
            Pill(if (d.isFavourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "", d.isFavourite) { pb.toggleFavourite() }
            Pill(Icons.Filled.Share, "", false) { shareVideo(context, d.viewKey, d.title) }
            if (d.progressiveSource != null) Pill(Icons.Filled.Download, "", false) { pb.download() }
        }

        if (expanded) DescriptionSheet(d, nav, onDismiss = { expanded = false }) { go -> expanded = false; leave(go) }
    }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (active) Accent else MaterialTheme.colorScheme.onSurface, modifier = Modifier.height(18.dp))
        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun CommentsPreview(count: Int, first: Comment?, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 16.dp)
            .clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(14.dp),
    ) {
        Text("Comments  $count", style = MaterialTheme.typography.titleSmall)
        first?.let {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                InitialAvatar(it.author, 24.dp)
                Text(it.message, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** "Add a comment…" box (or "Reply to @name"), with a send button. */
@Composable
private fun CommentComposer(replyTo: Comment?, onCancelReply: () -> Unit, onSend: (String, () -> Unit) -> Unit) {
    var text by rememberSaveable(replyTo?.id) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        replyTo?.let { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Replying to @${r.author}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = onCancelReply) { Text("Cancel") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedTextField(
                text, { text = it.take(1000) }, Modifier.weight(1f),
                placeholder = { Text(if (replyTo != null) "Add a reply…" else "Add a comment…") }, maxLines = 4,
            )
            IconButton(
                onClick = { sending = true; onSend(text) { text = ""; sending = false } },
                enabled = text.isNotBlank() && !sending,
            ) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
        }
    }
    // A failed post leaves the text in place; let the button work again after a moment.
    if (sending) LaunchedEffect(Unit) { kotlinx.coroutines.delay(4000); sending = false }
}

@Composable
private fun CommentRow(c: Comment, onVote: (Boolean) -> Unit = {}, onReply: () -> Unit = {}, onDelete: () -> Unit = {}) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        InitialAvatar(c.author, 32.dp)
        Column(Modifier.padding(start = 12.dp)) {
            Text(listOfNotNull("@" + c.author, c.dateText).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(c.message, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                val dim = MaterialTheme.colorScheme.onSurfaceVariant
                val canVote = c.rateUrl != null
                IconButton(onClick = { onVote(true) }, enabled = canVote, modifier = Modifier.size(32.dp)) {
                    Icon(if (c.myVote == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "Like comment", Modifier.size(16.dp),
                        tint = if (c.myVote == 1) MaterialTheme.colorScheme.onSurface else dim)
                }
                if (c.votes != 0) Text(formatCount(c.votes.toLong()), style = MaterialTheme.typography.labelSmall, color = dim)
                IconButton(onClick = { onVote(false) }, enabled = canVote, modifier = Modifier.padding(start = 8.dp).size(32.dp)) {
                    Icon(if (c.myVote == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, "Dislike comment", Modifier.size(16.dp),
                        tint = if (c.myVote == 0) MaterialTheme.colorScheme.onSurface else dim)
                }
                if (c.replyUrl != null) TextButton(onClick = onReply, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("Reply", style = MaterialTheme.typography.labelMedium)
                }
                if (c.deleteUrl != null) IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Delete, "Delete comment", Modifier.size(16.dp), tint = dim)
                }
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
            Text("Description", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            HorizontalDivider()
            Text(d.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Stat(d.likes?.toLong()?.let(::formatCount) ?: "–", "Likes")
                Stat(d.views?.let(::formatCount) ?: "–", "Views")
                val date = d.uploadDate?.substringBefore('T')
                Stat(date?.substring(5)?.replace('-', '/') ?: d.addedText ?: "–", date?.take(4) ?: "")
            }
            d.ratingPercent?.let { Text("$it% of ratings are likes", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (d.pornstars.isNotEmpty()) ChipRow("Pornstars", d.pornstars.map { it.name to { leave { nav.onPerformer(it.path, it.name) } } })
            if (d.categories.isNotEmpty()) ChipRow("Categories", d.categories.map { it.name to { leave { nav.onCategory(it.path, it.name) } } })
            if (d.tags.isNotEmpty()) ChipRow("Tags", d.tags.map { it.name to { leave { nav.onSearch(it.name) } } })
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
@Composable
private fun MiniBar(now: NowPlaying, modifier: Modifier) {
    val pb = LocalContext.current.container.playback
    var playing by remember { mutableStateOf(pb.player.isPlaying) }
    var progress by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
        val l = object : Player.Listener { override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying } }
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
                now.detail?.uploader?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
            }
            IconButton(onClick = { if (playing) pb.player.pause() else { pb.ensureFreshStreams(); pb.player.play() } }) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play")
            }
            IconButton(onClick = pb::close) { Icon(Icons.Default.Close, "Close") }
        }
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp), color = Accent, trackColor = Color.Transparent)
    }
}

/** Pick an existing playlist, or create one with this video (the site creates playlists with a first video). */
@Composable
private fun PlaylistDialog(
    playlists: List<red.elevated.phmobile.extractor.model.Playlist>?,
    onDismiss: () -> Unit,
    onAdd: (Long) -> Unit,
    onCreate: (title: String, tags: List<String>, description: String, private: Boolean) -> Unit,
    onWatchLater: (() -> Unit)? = null,
) {
    var creating by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var private by remember { mutableStateOf(true) }
    val tagList = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val valid = title.trim().length >= 3 && tagList.size >= 2 && tagList.all { it.length in 3..20 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (creating) "New playlist" else "Save to playlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!creating) {
                    // Watch later first, like YouTube's save sheet.
                    if (onWatchLater != null) Row(Modifier.fillMaxWidth().clickable(onClick = onWatchLater).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.WatchLater, null)
                        Text("Watch later", modifier = Modifier.padding(start = 12.dp))
                    }
                    when {
                        playlists == null -> LoadingBox()
                        playlists.isEmpty() -> Text("No playlists yet.")
                        else -> LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(playlists, key = { it.id }) { p ->
                                Row(Modifier.fillMaxWidth().clickable { onAdd(p.id) }.padding(vertical = 10.dp)) {
                                    Text(p.title, modifier = Modifier.weight(1f))
                                    p.videoCount?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(title, { title = it }, label = { Text("Title (3+ characters)") }, singleLine = true)
                    OutlinedTextField(tags, { tags = it }, label = { Text("Tags, comma separated (2+, 3–20 chars)") }, singleLine = true)
                    OutlinedTextField(description, { description = it }, label = { Text("Description") })
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { private = !private }) {
                        Checkbox(private, { private = it })
                        Text("Private")
                    }
                }
            }
        },
        confirmButton = {
            if (creating) TextButton(enabled = valid, onClick = { onCreate(title.trim(), tagList, description, private) }) { Text("Create") }
            else TextButton(onClick = { creating = true }) { Text("New playlist") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * "Save to playlist" from a list item's ⋮ menu: the site needs the video page's token, so the video is
 * loaded first, then the same dialog as on the video page is shown.
 */
@Composable
fun SaveToPlaylistFlow(video: red.elevated.phmobile.extractor.model.VideoSummary, onDone: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<red.elevated.phmobile.extractor.model.Playlist>?>(null) }
    LaunchedEffect(video.viewKey) {
        runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val user = c.accounts.active.value ?: c.api.currentUser().username
                c.api.playlists(user)
            }
        }.onSuccess { playlists = it }
            .onFailure { c.report(it); playlists = emptyList() }
    }
    PlaylistDialog(
        playlists = playlists,
        onDismiss = onDone,
        // Local-first: queued for the site (SyncQueue), confirmed at once.
        onAdd = { id -> onDone(); c.sync.addToPlaylist(video, id); c.playback.message("Saved to playlist") },
        // Creating a playlist needs the new playlist's id back, so it stays a direct request.
        onCreate = { t, tags, desc, priv ->
            onDone()
            scope.launch {
                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.api.createPlaylist(t, tags, desc, priv, c.api.video(video.viewKey)) } }
                    .onSuccess { c.playback.message("Created \"$t\"") }
                    .onFailure { c.report(it); c.playback.message(red.elevated.phmobile.ui.components.errorMessage(it)) }
            }
        },
        onWatchLater = { onDone(); c.sync.setWatchLater(video, true); c.playback.message("Saved to Watch later") },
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
    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(queue.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val next = queue.videos.getOrNull(index + 1)
                Text("Playlist · ${index + 1} / ${queue.videos.size}" + (next?.let { " · Next: ${it.title}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // No close button: the playlist ends only when a video outside it is opened (it was too easy to hit).
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, if (open) "Collapse" else "Expand",
                modifier = Modifier.padding(end = 12.dp))
        }
        if (open) Column(Modifier.heightIn(max = 360.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            queue.videos.forEachIndexed { i, v ->
                Box(Modifier.background(if (i == index) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)) {
                    VideoRow(v, onOpen = { pb.playQueue(queue.videos, it, queue.title) })
                }
            }
        }
    }
}
