package red.elevated.phmobile.video

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import android.view.WindowManager
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.scale
import kotlinx.coroutines.launch
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.ui.compose.ContentFrame
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import red.elevated.phmobile.R
import red.elevated.phmobile.cast.CastButton
import red.elevated.phmobile.cast.CastOverlay
import red.elevated.phmobile.cast.placeText
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.extractor.model.SeekThumbnails
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.ui.components.AppDirection
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat


private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)

/**
 * Player surface + controls. Tap toggles controls; double-tap left/right seeks; vertical swipe on the
 * left/right half = brightness/volume; press-and-hold = temporary fast playback; seek bar with storyboard frames.
 * Each gesture can be turned off in Settings. While the video plays on a TV the same controls steer the TV.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    player: Player,
    settings: Settings,
    streams: List<StreamVariant>,
    quality: StreamVariant?,
    seekThumbs: SeekThumbnails?,
    fullscreen: Boolean,
    inPip: Boolean,
    onQuality: (StreamVariant) -> Unit,
    onSpeed: (Float) -> Unit,
    loopMode: red.elevated.phmobile.playback.LoopMode,
    onLoop: () -> Unit,
    onNext: (() -> Unit)?,
    onFullscreen: () -> Unit,
    onPip: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier,
    /** Fullscreen: the uploader under the title. */
    uploader: String? = null,
    /** Fullscreen: like / dislike / comments / save / share … along the bottom, under the seek bar. */
    actions: (@Composable () -> Unit)? = null,
    /** Fullscreen: "More videos" opens these over the picture. */
    moreVideos: List<red.elevated.phmobile.extractor.model.VideoSummary> = emptyList(),
    onOpenVideo: (red.elevated.phmobile.extractor.model.VideoSummary) -> Unit = {},
    /** The uploader + subscribe card at the top of the "More videos" panel. */
    uploaderCard: (@Composable () -> Unit)? = null,
    /** Shrinking into / shown as the mini player: just the picture, no controls or gestures. */
    compact: Boolean = false,
    /** What stands for the video while it plays on a TV. */
    thumbnail: Any? = null,
) {
    val context = LocalContext.current
    val pb = context.container.playback
    // "Playing on Living room" while the video plays on a TV and this is its remote control.
    val place = pb.cast.placeText()
    val remote = place != null
    var controls by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    // Also true while it loads and will go on by itself: the button shows what a tap does.
    var playing by remember { mutableStateOf(!Util.shouldShowPlayButton(player)) }
    var buffering by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var gestureLabel by remember { mutableStateOf<String?>(null) }
    var interaction by remember { mutableLongStateOf(0L) }
    var holding by remember { mutableStateOf(false) }
    // While the ⚙ sheet is open the controls stay up (hiding them used to close the sheet mid-choice).
    var menuOpen by remember { mutableStateOf(false) }
    // Fullscreen "More videos" panel; the volume / brightness pill while swiping.
    var moreOpen by remember { mutableStateOf(false) }
    if (!fullscreen && moreOpen) moreOpen = false
    var hud by remember { mutableStateOf<GestureHud?>(null) }
    var hudTick by remember { mutableIntStateOf(0) }
    val latestMinimize by androidx.compose.runtime.rememberUpdatedState(onMinimize)
    // Double-tap seek feedback: side (-1 left / 1 right) and seconds accumulated over quick repeated taps.
    var seekSide by remember { mutableIntStateOf(0) }
    var seekSeconds by remember { mutableIntStateOf(0) }
    var seekTick by remember { mutableIntStateOf(0) }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                playing = !Util.shouldShowPlayButton(player)
                buffering = player.playbackState == Player.STATE_BUFFERING
            }
        }
        player.addListener(l)
        playing = !Util.shouldShowPlayButton(player)
        buffering = player.playbackState == Player.STATE_BUFFERING
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.coerceAtLeast(0)
            delay(250)
        }
    }
    // With the picture on a TV there is nothing to hide the controls for.
    LaunchedEffect(remote) { if (remote) controls = true }
    LaunchedEffect(controls, interaction, playing, buffering, menuOpen, moreOpen, remote) {
        if (controls && playing && !buffering && !menuOpen && !moreOpen && !remote) { delay(3000); controls = false }
    }
    LaunchedEffect(hudTick) { if (hud != null) { delay(900); hud = null } }
    LaunchedEffect(seekTick) { if (seekSide != 0) { delay(800); seekSide = 0; seekSeconds = 0 } }
    LaunchedEffect(gestureLabel) { if (gestureLabel != null && !holding) { delay(700); gestureLabel = null } }

    // A paused player draws nothing into a freshly attached view (e.g. after entering fullscreen); a same-position
    // seek renders the current frame again.
    LaunchedEffect(Unit) {
        delay(100) // after the view has its surface
        if (!pb.cast.isStreaming && !player.isPlaying && player.playbackState != Player.STATE_IDLE) player.seekTo(player.currentPosition)
    }
    Box(modifier.background(Color.Black)) {
        // The picture resizes with the minimize / expand morph: a TextureView follows layout changes frame by frame
        // (a SurfaceView lags or flashes while resized). One view type throughout, so entering fullscreen or
        // minimizing never re-attaches the player (a paused video would go black).
        ContentFrame(player = player, modifier = Modifier.fillMaxSize(), surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit)
        // Behind the controls it is only the picture; they say where the video plays themselves.
        if (remote) CastOverlay(pb.cast, thumbnail, sign = compact || inPip || !controls, words = !compact && (inPip || !controls))
        if (inPip || compact) return@Box

        // Gestures
        Box(
            Modifier.fillMaxSize()
                .pointerInput(settings.doubleTapSeconds) {
                    detectTapGestures(
                        onTap = { controls = !controls; interaction = System.currentTimeMillis() },
                        onDoubleTap = { o ->
                            val right = o.x > size.width / 2
                            val step = settings.doubleTapSeconds * 1000L
                            player.seekTo((player.currentPosition + if (right) step else -step).coerceIn(0, duration.coerceAtLeast(0)))
                            val side = if (right) 1 else -1
                            seekSeconds = (if (seekSide == side) seekSeconds else 0) + settings.doubleTapSeconds
                            seekSide = side
                            seekTick++
                        },
                    )
                }
                .pointerInput(settings.holdForSpeed, settings.holdSpeed, remote) {
                    if (!settings.holdForSpeed || remote) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        // Distinguish "still held after the timeout" from "lifted or cancelled by a drag".
                        var ended = false
                        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(); ended = true }
                        if (ended || !player.isPlaying) return@awaitEachGesture
                        val before = player.playbackParameters.speed
                        holding = true
                        player.setPlaybackSpeed(settings.holdSpeed)
                        gestureLabel = "${fmtSpeed(settings.holdSpeed)} ▶▶"
                        waitForUpOrCancellation()
                        player.setPlaybackSpeed(before)
                        holding = false
                        gestureLabel = null
                    }
                }
                // Brightness/volume swipes only in fullscreen; otherwise vertical drags fall through to the
                // page's drag-down-to-minimize, as on YouTube.
                .pointerInput(settings.swipeBrightness, settings.swipeVolume, fullscreen, remote) {
                    if (!fullscreen) return@pointerInput
                    // Left third: brightness, right third: volume, middle: swipe down leaves fullscreen.
                    var zone = 0
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { zone = when { it.x < size.width / 3f -> -1; it.x > size.width * 2f / 3f -> 1; else -> 0 }; total = 0f },
                        onDragEnd = { if (zone == 0 && total > size.height * 0.2f) latestMinimize() },
                    ) { change, dy ->
                        val delta = -dy / size.height
                        when {
                            zone < 0 && settings.swipeBrightness && !remote -> {
                                change.consume()
                                val label = adjustBrightness(context, delta)
                                hud = GestureHud(true, VideoBrightness.level.coerceAtLeast(0f), label); hudTick++
                            }
                            zone > 0 && settings.swipeVolume -> {
                                change.consume()
                                val pct = if (remote) adjustDeviceVolume(player, delta) else adjustVolume(context, player, delta)
                                if (pct != null) { hud = GestureHud(false, pct / 100f, "$pct"); hudTick++ }
                            }
                            zone == 0 -> { change.consume(); total += dy }
                        }
                    }
                },
        )

        if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
        if (seekSide != 0) {
            // YouTube-style: a translucent half-ellipse on the tapped side with arrows and the seconds.
            val left = seekSide < 0
            Box(
                Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.4f)
                    .clip(if (left) RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50) else RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                    .background(Color(0x33FFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (left) Icons.Default.FastRewind else Icons.Default.FastForward, null, tint = Color.White)
                    Text(pluralStringResource(R.plurals.player_seconds, seekSeconds, seekSeconds), color = Color.White, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        // "Up next" countdown when the video ended with autoplay on.
        val upNext by context.container.playback.upNext.collectAsState()
        upNext?.let { u ->
            val pb = context.container.playback
            Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.player_up_next, u.secondsLeft), color = Color(0xFFCCCCCC), style = MaterialTheme.typography.labelLarge)
                    Text(u.video.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(vertical = 8.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                        androidx.compose.material3.OutlinedButton(onClick = pb::cancelUpNext) { Text(stringResource(R.string.common_cancel), color = Color.White) }
                        androidx.compose.material3.Button(onClick = pb::playNext,
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text(stringResource(R.string.player_play_now)) }
                    }
                }
            }
        }
        gestureLabel?.let {
            Text(it, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp).clip(CircleShape).background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        // Volume / brightness while swiping: a pill at the top with icon, level bar and value (YouTube style).
        hud?.let { h ->
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 20.dp).width(220.dp).clip(CircleShape).background(Color(0xCC1F1F1F))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    when {
                        h.brightness -> if (h.text == null) Icons.Default.BrightnessAuto else Icons.Default.BrightnessMedium
                        h.fraction <= 0f -> Icons.AutoMirrored.Filled.VolumeOff
                        else -> Icons.AutoMirrored.Filled.VolumeUp
                    }, null, tint = Color.White, modifier = Modifier.size(22.dp),
                )
                Box(Modifier.weight(1f).padding(horizontal = 12.dp).height(4.dp).clip(CircleShape).background(Color(0x55FFFFFF))) {
                    Box(Modifier.fillMaxWidth(h.fraction.coerceIn(0f, 1f)).fillMaxHeight().background(Color.White))
                }
                Text(h.text ?: stringResource(R.string.player_auto), color = Color.White, style = MaterialTheme.typography.titleSmall)
            }
        }

        // Storyboard frame while scrubbing.
        val s0 = scrubbing
        if (s0 != null && seekThumbs != null && settings.seekThumbnails && duration > 0) {
            BoxWithConstraints(Modifier.fillMaxWidth().align(Alignment.BottomStart).padding(bottom = 40.dp)) {
                val density = LocalDensity.current
                val px = with(density) { maxWidth.toPx() }
                val thumbW = 160.dp
                val x = with(density) { (s0 * px - thumbW.toPx() / 2).coerceIn(0f, px - thumbW.toPx()).toDp() }
                SeekThumbnail(seekThumbs, (s0 * duration / 1000).toLong(), Modifier.offset(x = x).size(thumbW, 90.dp).clip(RoundedCornerShape(8.dp)))
            }
        }

        AnimatedVisibility(controls || scrubbing != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
                val narrow = LocalConfiguration.current.screenWidthDp < 600
                val title: @Composable (Modifier) -> Unit = { mod ->
                    val nowPlaying by pb.now.collectAsState()
                    Column(mod) {
                        red.elevated.phmobile.ui.components.VideoTitle(nowPlaying.title, nowPlaying.isLocal,
                            color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        if (uploader != null) Text(uploader, color = Color(0xFFCCCCCC), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.fillMaxWidth().align(Alignment.TopStart).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onMinimize) { Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.player_minimize), tint = Color.White) }
                    // Fullscreen shows the title next to the ⌄ button, like YouTube.
                    if (fullscreen && !narrow) title(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) else Box(Modifier.weight(1f))
                    // Autoplay switch, like YouTube's top-row toggle: plays the next related video at the end.
                    val autoplayScope = androidx.compose.runtime.rememberCoroutineScope()
                    androidx.compose.material3.Switch(
                        checked = settings.autoplayNext,
                        onCheckedChange = { on -> autoplayScope.launch { context.container.settings.setAutoplayNext(on) } },
                        thumbContent = { Icon(if (settings.autoplayNext) Icons.Default.PlayArrow else Icons.Default.Pause, stringResource(R.string.player_autoplay), Modifier.size(14.dp)) },
                        colors = androidx.compose.material3.SwitchDefaults.colors(
                            checkedThumbColor = Color.White, checkedTrackColor = Color(0x99FFFFFF), checkedIconColor = Color.Black,
                            uncheckedThumbColor = Color(0xFFBBBBBB), uncheckedTrackColor = Color(0x55FFFFFF), uncheckedIconColor = Color.Black,
                            uncheckedBorderColor = Color.Transparent,
                        ),
                        modifier = Modifier.scale(0.8f),
                    )
                    // One loop button, cycled like a music player: off → playlist (in a playlist) → this video → off.
                    IconButton(onClick = { interaction = System.currentTimeMillis(); onLoop() }) {
                        val (icon, label) = when (loopMode) {
                            red.elevated.phmobile.playback.LoopMode.VIDEO -> Icons.Default.RepeatOne to R.string.player_loop_video
                            red.elevated.phmobile.playback.LoopMode.PLAYLIST -> Icons.Default.Repeat to R.string.player_loop_playlist
                            red.elevated.phmobile.playback.LoopMode.OFF -> Icons.Default.Repeat to R.string.player_loop_off
                        }
                        Icon(icon, stringResource(label), tint = if (loopMode == red.elevated.phmobile.playback.LoopMode.OFF) Color.White else Accent)
                    }
                    // Speaker: mute / unmute (videos can start muted, see Settings → Playback).
                    var muted by remember { mutableStateOf(player.volume == 0f) }
                    DisposableEffect(player) {
                        val l = object : Player.Listener { override fun onVolumeChanged(volume: Float) { muted = volume == 0f } }
                        player.addListener(l)
                        onDispose { player.removeListener(l) }
                    }
                    IconButton(onClick = { interaction = System.currentTimeMillis(); player.volume = if (muted) 1f else 0f }) {
                        Icon(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            stringResource(if (muted) R.string.common_unmute else R.string.common_mute), tint = Color.White)
                    }
                    // Small screens have no room for all of them; leaving the app opens the small window as well.
                    if (!remote && (!settings.streaming || LocalConfiguration.current.screenWidthDp >= 348)) IconButton(onClick = onPip) {
                        Icon(Icons.Default.PictureInPictureAlt, stringResource(R.string.player_pip), tint = Color.White)
                    }
                    if (settings.streaming) CastButton(pb.cast) { pb.showCastSheet(true) }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.Settings, stringResource(R.string.common_settings), tint = Color.White) }
                }
                // The buttons fill the row of an upright phone, so there the title goes below them.
                if (fullscreen && narrow) title(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 56.dp))
                // The card with the next video has buttons of its own in this place.
                if (upNext == null) Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    // In a playlist queue the left button is "previous" (like YouTube); otherwise back N seconds.
                    val pbq = context.container.playback
                    val q by pbq.queue.collectAsState()
                    val nowKey by pbq.now.collectAsState()
                    val inQueue = q?.videos?.indexOfFirst { it.viewKey == nowKey.viewKey }?.let { it > 0 } == true
                    if (inQueue) RoundButton(56.dp, { interaction = System.currentTimeMillis(); pbq.playPrevious() }) {
                        Icon(Icons.Default.SkipPrevious, stringResource(R.string.player_previous), tint = Color.White, modifier = Modifier.size(30.dp))
                    } else RoundButton(56.dp, { player.seekTo((player.currentPosition - settings.doubleTapSeconds * 1000L).coerceAtLeast(0)) }) {
                        Icon(Icons.Default.Replay10, stringResource(R.string.player_back, settings.doubleTapSeconds), tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    RoundButton(72.dp, {
                        interaction = System.currentTimeMillis()
                        pb.playOrPause()
                    }) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (playing) R.string.common_pause else R.string.common_play), tint = Color.White, modifier = Modifier.size(44.dp))
                    }
                    if (onNext != null) RoundButton(56.dp, onNext) { Icon(Icons.Default.SkipNext, stringResource(R.string.player_next), tint = Color.White, modifier = Modifier.size(30.dp)) }
                    else Box(Modifier.size(56.dp))
                }
                // Time pill + fullscreen button, above the seek line.
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) else Modifier)
                    .then(if (fullscreen && settings.raiseSeekBar) Modifier.windowInsetsPadding(WindowInsets.systemGestures.only(WindowInsetsSides.Bottom)) else Modifier)
                    .padding(start = 12.dp, end = 12.dp, bottom = if (fullscreen) (if (actions != null) 104.dp else 76.dp) else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${formatDuration((scrubbing?.let { (it * duration).toLong() } ?: position) / 1000)} / ${formatDuration(duration / 1000)}" +
                            if (player.playbackParameters.speed != 1f) "  ·  ${fmtSpeed(player.playbackParameters.speed)}" else "",
                        color = Color.White, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        if (place != null) Row(
                            Modifier.clip(CircleShape).background(Color(0x99000000)).clickable(role = Role.Button) { pb.showCastSheet(true) }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.CastConnected, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text(place, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                    if (fullscreen) IconButton(onClick = onFullscreen) { Icon(Icons.Default.FullscreenExit, stringResource(R.string.player_fullscreen_exit), tint = Color.White, modifier = Modifier.size(28.dp)) }
                    else RoundButton(44.dp, onFullscreen) { Icon(Icons.Default.Fullscreen, stringResource(R.string.player_fullscreen), tint = Color.White) }
                }
                // Fullscreen: the video's actions under the seek bar, "More videos" on the right (YouTube's layout).
                if (fullscreen && actions != null) Row(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .then(if (settings.raiseSeekBar) Modifier.windowInsetsPadding(WindowInsets.systemGestures.only(WindowInsetsSides.Bottom)) else Modifier)
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    // Narrow (portrait) screens: the actions scroll and "More videos" shrinks to its thumbnail.
                    Row(Modifier.weight(1f, fill = false).clip(CircleShape).background(Color(0x66000000))
                        .horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        actions()
                    }
                    Box(Modifier.width(8.dp))
                    if (moreVideos.isNotEmpty()) Row(
                        Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x66000000))
                            .clickable(onClickLabel = stringResource(R.string.player_more_videos)) { moreOpen = true; interaction = System.currentTimeMillis() }
                            .padding(start = if (narrow) 4.dp else 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!narrow) Text(stringResource(R.string.player_more_videos), color = Color.White, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(end = 10.dp))
                        coil3.compose.AsyncImage(
                            red.elevated.phmobile.ui.components.thumbModel(moreVideos[0].viewKey, moreVideos[0].thumbnailUrl), null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(width = 64.dp, height = 36.dp).clip(RoundedCornerShape(8.dp)).border(1.5.dp, Color.White, RoundedCornerShape(8.dp)),
                        )
                    }
                }
            }
        }
        if (menuOpen) AppDirection {
            // Not every TV can change the speed.
            val speed = player.playbackParameters.speed.takeIf { player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH) }
            PlayerMenu(streams, quality, speed, onQuality, onSpeed) { menuOpen = false }
        }
        if (moreOpen) AppDirection { MoreVideosPanel(moreVideos, uploaderCard, onOpen = { moreOpen = false; onOpenVideo(it) }, onClose = { moreOpen = false }) }
        // Thin seek line along the bottom edge: always visible in the normal view, only with the controls in fullscreen.
        if (!fullscreen || controls || scrubbing != null) ThinSeekBar(
            progress = scrubbing ?: if (duration > 0) position.toFloat() / duration else 0f,
            showThumb = controls || scrubbing != null,
            onScrub = { scrubbing = it; interaction = System.currentTimeMillis(); controls = true },
            onScrubEnd = { scrubbing?.let { player.seekTo((it * duration).toLong()) }; scrubbing = null },
            modifier = Modifier.align(Alignment.BottomStart).then(
                if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .then(if (settings.raiseSeekBar) Modifier.windowInsetsPadding(WindowInsets.systemGestures.only(WindowInsetsSides.Bottom)) else Modifier)
                    .padding(start = 16.dp, end = 16.dp, bottom = if (actions != null) 60.dp else 40.dp)
                else Modifier,
            ),
        )
    }
}

@Composable
private fun RoundButton(size: androidx.compose.ui.unit.Dp, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(Color(0x66000000)).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

@Composable
internal fun ThinSeekBar(progress: Float, showThumb: Boolean, onScrub: (Float) -> Unit, onScrubEnd: () -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf(false) }
    // pointerInput(Unit) never restarts, so read the latest callbacks (they close over the current duration).
    val scrub by androidx.compose.runtime.rememberUpdatedState(onScrub)
    val scrubEnd by androidx.compose.runtime.rememberUpdatedState(onScrubEnd)
    Box(
        modifier.fillMaxWidth().height(32.dp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { o -> scrub((o.x / size.width).coerceIn(0f, 1f)); scrubEnd() })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> dragging = true; scrub((o.x / size.width).coerceIn(0f, 1f)) },
                    onDragEnd = { dragging = false; scrubEnd() },
                    onDragCancel = { dragging = false; scrubEnd() },
                ) { change, _ -> change.consume(); scrub((change.position.x / size.width).coerceIn(0f, 1f)) }
            },
        contentAlignment = Alignment.BottomStart,
    ) {
        val h = if (dragging) 5.dp else 3.dp
        Box(Modifier.fillMaxWidth().height(h).background(Color(0x55FFFFFF)))
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(h).background(Accent))
        if (showThumb || dragging) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val x = maxWidth * progress.coerceIn(0f, 1f) - 7.dp
                Box(Modifier.offset(x = x, y = 5.dp).size(14.dp).clip(CircleShape).background(Accent).then(red.elevated.phmobile.ui.theme.accentBorder()?.let { Modifier.border(it, CircleShape) } ?: Modifier))
            }
        }
    }
}

internal fun fmtSpeed(s: Float) = NumberFormat.getInstance(AppLanguages.locale).format(s) + "×"

/** The ⚙ sheet: Quality ›, Playback speed ›. Sub-pages replace the list. Loop lives only on the overlay button. */
@kotlin.OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PlayerMenu(
    streams: List<StreamVariant>,
    current: StreamVariant?,
    /** Null when it can't be changed. */
    speed: Float?,
    onQuality: (StreamVariant) -> Unit,
    onSpeed: (Float) -> Unit,
    onClose: () -> Unit,
) {
    var page by remember { mutableIntStateOf(0) } // 0 main, 1 quality, 2 speed
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        @Composable
        fun Item(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, value: String? = null, checked: Boolean = false, onClick: () -> Unit) {
            Row(Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Icon(icon, null, modifier = Modifier.size(24.dp)) else Box(Modifier.size(24.dp)) {
                    if (checked) Icon(Icons.Default.Check, null, tint = Accent)
                }
                Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 16.dp))
                if (value != null) {
                    Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // A text of its own, so that it points the other way in languages written from right to left.
                    Text("›", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        Column(Modifier.padding(bottom = 16.dp)) {
            if (page != 0) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { page = 0 }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back)) }
                Text(stringResource(if (page == 1) R.string.common_quality else R.string.player_speed), style = MaterialTheme.typography.titleMedium)
            }
            when (page) {
                1 -> streams.forEach { s ->
                    Item(null, "${s.height}p" + if (s.format.name == "MP4") " (MP4)" else "", checked = s == current) { onClose(); onQuality(s) }
                }
                2 -> SPEEDS.forEach { sp -> Item(null, if (sp == 1f) stringResource(R.string.player_speed_normal) else fmtSpeed(sp), checked = sp == speed) { onClose(); onSpeed(sp) } }
                else -> {
                    Item(Icons.Default.Tune, stringResource(R.string.common_quality), current?.let { "${it.height}p" } ?: stringResource(R.string.player_auto)) { page = 1 }
                    if (speed != null) Item(Icons.Default.Speed, stringResource(R.string.player_speed), if (speed == 1f) stringResource(R.string.player_speed_normal) else fmtSpeed(speed)) { page = 2 }
                }
            }
        }
    }
}

/**
 * Fullscreen-only brightness, separate from the system setting (like YouTube): the bottom of the scale is
 * "Auto" (the window follows the system brightness); swiping up overrides it for the video only. The level is
 * remembered for the session and re-applied whenever fullscreen is entered; leaving fullscreen restores Auto.
 */
internal object VideoBrightness {
    /** < 0 = Auto (system), otherwise 0.01..1. */
    var level = -1f

    fun apply(activity: Activity?, fullscreen: Boolean) {
        val w = activity?.window ?: return
        val lp = w.attributes
        lp.screenBrightness = if (fullscreen && level > 0f) level else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        w.attributes = lp
    }
}

/** Returns the new brightness as a percentage, null for Auto. */
private fun adjustBrightness(context: Context, delta: Float): String? {
    val activity = context as? Activity ?: return ""
    val start = if (VideoBrightness.level < 0f) {
        if (delta <= 0f) return null
        // Leaving Auto starts from the current system brightness so the picture doesn't jump.
        runCatching { android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    } else VideoBrightness.level
    val next = start + delta
    VideoBrightness.level = if (next <= 0.02f) -1f else next.coerceAtMost(1f)
    VideoBrightness.apply(activity, fullscreen = true)
    return if (VideoBrightness.level < 0f) null else NumberFormat.getPercentInstance(AppLanguages.locale).format(VideoBrightness.level)
}

/**
 * Volume with twice the system's steps: each system step is split in two by the player's own gain
 * (odd half-steps play at reduced gain on the next system level). Returns the new level in percent.
 */
private var volumeAccumulator = 0f

private fun adjustVolume(context: Context, player: Player, delta: Float): Int {
    val am = context.getSystemService(AudioManager::class.java) ?: return 0
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val sys = am.getStreamVolume(AudioManager.STREAM_MUSIC)
    // Current fine level in 0..2*max: (sys*2) at full gain, (sys*2 - 1) at reduced gain.
    var fine = if (sys > 0 && player.volume in 0.01f..0.99f) sys * 2 - 1 else sys * 2
    volumeAccumulator += delta * max * 2
    val steps = volumeAccumulator.toInt()
    if (steps != 0) {
        volumeAccumulator -= steps
        fine = (fine + steps).coerceIn(0, max * 2)
        val newSys = (fine + 1) / 2
        am.setStreamVolume(AudioManager.STREAM_MUSIC, newSys, 0)
        player.volume = when {
            fine == 0 -> 0f
            fine % 2 == 1 -> HALF_STEP_GAIN
            else -> 1f
        }
    }
    return fine * 100 / (max * 2)
}

private const val HALF_STEP_GAIN = 0.7f

/** The volume of the TV while the video plays there. Returns the new level in percent; null when it can't be set from here. */
private fun adjustDeviceVolume(player: Player, delta: Float): Int? {
    if (!player.isCommandAvailable(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)) return null
    volumeAccumulator += delta * 100
    val steps = volumeAccumulator.toInt()
    volumeAccumulator -= steps
    val now = (player.deviceVolume + steps).coerceIn(0, 100)
    if (steps != 0) player.setDeviceVolume(now, 0)
    return now
}

/** Crops the right frame out of the storyboard sprite for [seconds]. */
@Composable
private fun SeekThumbnail(t: SeekThumbnails, seconds: Long, modifier: Modifier) {
    val context = LocalContext.current
    val cache = remember(t) { mutableStateMapOf<Int, ImageBitmap>() }
    val perSprite = t.columns * t.rows
    val frame = (seconds / t.intervalSeconds).toInt()
    val spriteIndex = (frame / perSprite).coerceIn(0, t.sprites.lastIndex)
    val within = frame - spriteIndex * perSprite
    LaunchedEffect(spriteIndex) {
        if (cache[spriteIndex] == null) {
            val r = context.container.imageLoader.execute(ImageRequest.Builder(context).data(t.sprites[spriteIndex]).build())
            (r as? SuccessResult)?.image?.toBitmap()?.let { cache[spriteIndex] = it.asImageBitmap() }
        }
    }
    val img = cache[spriteIndex] ?: return
    val tileW = img.width / t.columns
    val tileH = img.height / t.rows
    val col = (within % t.columns).coerceIn(0, t.columns - 1)
    val row = (within / t.columns).coerceIn(0, t.rows - 1)
    Canvas(modifier.background(Color.Black)) {
        drawImage(img, srcOffset = IntOffset(col * tileW, row * tileH), srcSize = IntSize(tileW, tileH), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
    }
}

/** The volume / brightness pill: [fraction] fills the bar, [text] is the value on the right (null: automatic brightness). */
private data class GestureHud(val brightness: Boolean, val fraction: Float, val text: String?)

/**
 * Fullscreen "More videos": the picture dims, the title and a close button on top, the uploader card, then a
 * row of videos to play next (YouTube's landscape panel).
 */
@Composable
private fun MoreVideosPanel(
    videos: List<red.elevated.phmobile.extractor.model.VideoSummary>,
    uploaderCard: (@Composable () -> Unit)?,
    onOpen: (red.elevated.phmobile.extractor.model.VideoSummary) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val now by context.container.playback.now.collectAsState()
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(Color(0xD9000000))
            .pointerInput(Unit) { detectTapGestures { } }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(top = 12.dp, bottom = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(now.title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.common_close), tint = Color.White) }
        }
        if (uploaderCard != null) Box(
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) { uploaderCard() }
        }
        Box(Modifier.weight(1f))
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(videos.size, key = { "more:" + videos[it].viewKey }) { i ->
                val v = videos[i]
                Column(Modifier.width(260.dp).clip(RoundedCornerShape(12.dp)).clickable { onOpen(v) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color(0xFF111111))) {
                        coil3.compose.AsyncImage(red.elevated.phmobile.ui.components.thumbModel(v.viewKey, v.thumbnailUrl), null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        red.elevated.phmobile.ui.components.WatchProgress(v.viewKey, Modifier.align(Alignment.BottomStart))
                        v.durationSeconds?.let {
                            Text(formatDuration(it.toLong()), color = Color.White, style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp, vertical = 1.dp))
                        }
                    }
                    Text(v.title, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    v.uploader?.let { Text(it.name, color = Color(0xFFAAAAAA), style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                }
            }
        }
    }
}
