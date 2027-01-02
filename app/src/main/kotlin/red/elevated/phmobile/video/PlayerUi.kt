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
import androidx.compose.material.icons.filled.Bedtime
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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.scale
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import red.elevated.phmobile.playback.SleepSetting
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.extractor.model.SeekThumbnails
import red.elevated.phmobile.ui.components.AppDirection
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import red.elevated.phmobile.extractor.model.ActionMark
import red.elevated.phmobile.extractor.model.CaptionCue
import red.elevated.phmobile.extractor.parser.at
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight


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
    seekThumbs: SeekThumbnails?,
    /** How often each part of the video is watched, for the line over the seek bar. */
    hotspots: List<Int>,
    /** The site's marks to jump to, in the order of the video. */
    marks: List<ActionMark>,
    /** Opens the list of them. */
    onChapters: () -> Unit,
    /** Whether the video has closed captions, and whether they are switched on: null without them. */
    captionsOn: Boolean?,
    /** The captions to show, once they are there and switched on. */
    captions: List<CaptionCue>?,
    onCaptions: (Boolean) -> Unit,
    /** Set for a VR video: where one looks in it. */
    look: VrLook?,
    fullscreen: Boolean,
    inPip: Boolean,
    /** The ⚙ menu is open: the controls stay as long as that. */
    menuOpen: Boolean,
    onMenu: (PlayerMenuPage) -> Unit,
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
    // A TV shows a VR video as it was filmed.
    val inside = look?.takeIf { pb.vr.on && !pb.vr.broken && !remote }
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
                // A video that waits for its play button shows that button.
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) && !playing) controls = true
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
        if (inside != null) VrPicture(player, inside, headset = pb.vr.headset && !compact && !inPip, onFailed = { pb.vr.broken = true }, modifier = Modifier.fillMaxSize())
        else ContentFrame(player = player, modifier = Modifier.fillMaxSize(), surfaceType = androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit)
        // Behind the controls it is only the picture; they say where the video plays themselves.
        if (remote) CastOverlay(pb.cast, thumbnail, sign = compact || inPip || !controls, words = !compact && (inPip || !controls))
        if (inPip || compact) return@Box

        // Closed captions: what is said now, above the place of the time and the seek bar. On a TV the picture is not here.
        if (captions != null && !remote) captions.at(scrubbing?.let { (it * duration).toLong() } ?: position)?.let { cue ->
            Text(
                cue.text, color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) else Modifier)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = if (controls) (if (fullscreen) 150.dp else 60.dp) else if (fullscreen) 24.dp else 10.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }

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
                .pointerInput(settings.swipeBrightness, settings.swipeVolume, fullscreen, remote, inside) {
                    if (!fullscreen || inside != null) return@pointerInput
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
                }
                // In a VR video one finger looks around, two bring it closer; nothing else is done by swiping there.
                .pointerInput(inside) {
                    if (inside != null) detectTransformGestures { _, pan, zoom, _ -> inside.drag(pan.x, pan.y, minOf(size.width, size.height).toFloat()); inside.zoom(zoom) }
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

        val seekLine = Modifier.align(Alignment.BottomStart).then(
            if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 16.dp, bottom = if (actions != null) 60.dp else 40.dp)
            else Modifier,
        )
        AnimatedVisibility(controls || scrubbing != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().background(Color(0x66000000))) {
                val narrow = maxWidth < 600.dp
                val tiny = maxWidth < 348.dp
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
                    // Only the few videos with closed captions have the button; the ⚙ menu has the same switch.
                    if (captionsOn != null && !tiny) androidx.compose.material3.IconToggleButton(checked = captionsOn, onCheckedChange = { interaction = System.currentTimeMillis(); onCaptions(it) }) {
                        Icon(if (captionsOn) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionOff, stringResource(R.string.player_captions), tint = Color.White)
                    }
                    // Small screens have no room for all of them; leaving the app opens the small window as well.
                    if (!remote && !(settings.streaming && tiny)) IconButton(onClick = onPip) {
                        Icon(Icons.Default.PictureInPictureAlt, stringResource(R.string.player_pip), tint = Color.White)
                    }
                    if (settings.streaming) CastButton(pb.cast) { pb.showCastSheet(true) }
                    IconButton(onClick = { onMenu(PlayerMenuPage.MAIN) }) { Icon(Icons.Default.Settings, stringResource(R.string.common_settings), tint = Color.White) }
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
                // Which parts are watched most, standing on the seek line.
                val hasHeat = remember(hotspots) { HeatCurve.of(hotspots).isNotEmpty() }
                if (hasHeat) HeatLine(hotspots, seekLine.padding(bottom = SEEK_LINE))
                // Time, sleep timer, TV and fullscreen button, above the seek line.
                Row(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) else Modifier)
                    .padding(start = 12.dp, end = 12.dp, bottom = if (fullscreen) (if (actions != null) 104.dp else 76.dp) else if (hasHeat) 30.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${formatDuration((scrubbing?.let { (it * duration).toLong() } ?: position) / 1000)} / ${formatDuration(duration / 1000)}" +
                            if (player.playbackParameters.speed != 1f) "  ·  ${fmtSpeed(player.playbackParameters.speed)}" else "",
                        color = Color.White, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    val sleep by pb.sleep.state.collectAsState()
                    if (sleep.setting != SleepSetting.Off) PlayerChip(
                        Icons.Default.Bedtime, sleep.leftMs?.takeIf { sleep.setting is SleepSetting.After }?.let { formatDuration((it + 999) / 1000) },
                        stringResource(R.string.sleep_title), Modifier.padding(start = 8.dp),
                    ) { onMenu(PlayerMenuPage.SLEEP) }
                    Row(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (marks.isNotEmpty()) {
                            val heading = stringResource(R.string.player_chapters)
                            val now = marks.at((scrubbing?.let { (it * duration).toLong() } ?: position) / 1000)?.name
                            PlayerChip(Icons.AutoMirrored.Default.FormatListBulleted, now ?: heading, heading.takeIf { now != null }, Modifier.weight(1f, fill = false), opens = true, onClick = onChapters)
                        }
                        if (place != null) PlayerChip(Icons.Default.CastConnected, place, null, Modifier.weight(1f, fill = false)) { pb.showCastSheet(true) }
                    }
                    if (fullscreen) IconButton(onClick = onFullscreen) { Icon(Icons.Default.FullscreenExit, stringResource(R.string.player_fullscreen_exit), tint = Color.White, modifier = Modifier.size(28.dp)) }
                    else RoundButton(44.dp, onFullscreen) { Icon(Icons.Default.Fullscreen, stringResource(R.string.player_fullscreen), tint = Color.White) }
                }
                // Fullscreen: the video's actions under the seek bar, "More videos" on the right (YouTube's layout).
                if (fullscreen && actions != null) Row(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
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
        if (moreOpen) AppDirection { MoreVideosPanel(moreVideos, uploaderCard, onOpen = { moreOpen = false; onOpenVideo(it) }, onClose = { moreOpen = false }) }
        // Thin seek line along the bottom edge: always visible in the normal view, only with the controls in fullscreen.
        if (!fullscreen || controls || scrubbing != null) ThinSeekBar(
            progress = scrubbing ?: if (duration > 0) position.toFloat() / duration else 0f,
            showThumb = controls || scrubbing != null,
            marks = remember(marks, duration) { if (duration > 0) marks.map { it.atSeconds * 1000f / duration } else emptyList() },
            onScrub = { scrubbing = it; interaction = System.currentTimeMillis(); controls = true },
            onScrubEnd = { scrubbing?.let { player.seekTo((it * duration).toLong()) }; scrubbing = null },
            modifier = seekLine,
        )
    }
}

/** A small dark label with an [icon] in the player's row of times; [about] says what it is when [text] doesn't. */
@Composable
private fun PlayerChip(icon: ImageVector, text: String?, about: String?, modifier: Modifier = Modifier, opens: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.clip(CircleShape).background(Color(0x99000000)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, about, tint = Color.White, modifier = Modifier.size(16.dp))
        if (text != null) Text(text, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp).weight(1f, fill = false))
        // It opens a list.
        if (opens) Icon(Icons.AutoMirrored.Default.KeyboardArrowRight, null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

/** What is going on at [seconds]: the last mark before it, or null before the first one. */
internal fun List<ActionMark>.at(seconds: Long): ActionMark? = lastOrNull { it.atSeconds <= seconds }

/** The seek line in pieces, cut where a part of the video begins. */
internal fun parts(marks: List<Float>): List<Pair<Float, Float>> = (listOf(0f) + marks.filter { it > 0f && it < 1f }.distinct().sorted() + 1f).zipWithNext()

/** The height of the seek line while nobody drags it. */
private val SEEK_LINE = 3.dp

@Composable
private fun RoundButton(size: androidx.compose.ui.unit.Dp, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(Color(0x66000000)).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }
}

@Composable
internal fun ThinSeekBar(
    progress: Float,
    showThumb: Boolean,
    onScrub: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
    /** Where a new part of the video begins, 0..1: small gaps in the line. */
    marks: List<Float> = emptyList(),
) {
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
        val h = if (dragging) 5.dp else SEEK_LINE
        val accent = Accent
        Canvas(Modifier.fillMaxWidth().height(h)) {
            val gap = if (marks.isEmpty()) 0f else 2.dp.toPx()
            val at = progress.coerceIn(0f, 1f) * size.width
            for ((from, to) in parts(marks)) {
                val left = from * size.width + if (from > 0f) gap / 2 else 0f
                val right = to * size.width - if (to < 1f) gap / 2 else 0f
                if (right <= left) continue
                drawRect(Color(0x55FFFFFF), Offset(left, 0f), Size(right - left, size.height))
                if (at > left) drawRect(accent, Offset(left, 0f), Size(minOf(at, right) - left, size.height))
            }
        }
        if (showThumb || dragging) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val x = maxWidth * progress.coerceIn(0f, 1f) - 7.dp
                Box(Modifier.offset(x = x, y = 5.dp).size(14.dp).clip(CircleShape).background(Accent).then(red.elevated.phmobile.ui.theme.accentBorder()?.let { Modifier.border(it, CircleShape) } ?: Modifier))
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

/** Crops the right frame out of the storyboard sprite for [seconds]; what doesn't fit into the room of [modifier] is cut off. */
@Composable
internal fun SeekThumbnail(t: SeekThumbnails, seconds: Long, modifier: Modifier) {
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
        val scale = maxOf(size.width / tileW, size.height / tileH)
        val w = (size.width / scale).toInt().coerceIn(1, tileW)
        val h = (size.height / scale).toInt().coerceIn(1, tileH)
        drawImage(img, srcOffset = IntOffset(col * tileW + (tileW - w) / 2, row * tileH + (tileH - h) / 2), srcSize = IntSize(w, h), dstSize = IntSize(size.width.toInt(), size.height.toInt()))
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
    red.elevated.phmobile.ui.components.BackFirst(onBack = onClose)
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
                        red.elevated.phmobile.ui.components.WatchProgress(v.viewKey, Modifier.align(Alignment.BottomStart), v.watched)
                        v.durationSeconds?.let {
                            Text(formatDuration(it.toLong()), color = Color.White, style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp, vertical = 1.dp))
                        }
                    }
                    Text(v.title, color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                    v.uploader?.let { Text(it.name, color = Color(0xFFAAAAAA), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                }
            }
        }
    }
}
