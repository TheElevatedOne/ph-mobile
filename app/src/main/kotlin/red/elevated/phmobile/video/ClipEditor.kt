package red.elevated.phmobile.video

import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.ClipShape
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.parser.viewKeyOf
import red.elevated.phmobile.playback.NowPlaying
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.BackFirst
import red.elevated.phmobile.ui.components.LeftToRight
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.screens.rememberLoopPlayer
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors
import red.elevated.phmobile.ui.theme.tabChipColors
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import kotlin.math.roundToInt

/** The upright strip of a wide picture: the site's editor shows a video 1137 wide and cuts 354 of it. */
private const val STRIP = 354f / 1137f
/** A step of the buttons beside the timeline, in tenths of a second. */
private const val STEP = 5
/** After the end was moved, the preview starts this much before it. */
private const val BEFORE_END = 20

/** A time with tenths of a second: "1:20.5", in German "1:20,5". */
internal fun timeText(tenths: Int): String = formatDuration(tenths / 10L) + DecimalFormatSymbols.getInstance(AppLanguages.locale).decimalSeparator + "%d".format(tenths % 10)

/** Makes a clip or a GIF of the open video. It covers the player page while [red.elevated.phmobile.playback.PlaybackController.clip] is there. */
@Composable
fun ClipEditor(makers: ClipMakers, now: NowPlaying) {
    val pb = LocalContext.current.container.playback
    val s by makers.clip.state.collectAsState()
    val preview = rememberPreview(now.streams, s.part)
    var gif by rememberSaveable { mutableStateOf(false) }
    val choice: @Composable () -> Unit = {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            listOf(false to R.string.clip_make, true to R.string.title_gif).forEach { (which, label) ->
                FilterChip(gif == which, { gif = which }, { Text(stringResource(label)) }, shape = CircleShape, border = null, colors = tabChipColors(), enabled = s.work == null)
            }
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (gif) GifEditor(makers.gif, makers.clip.source, now, preview, pb::closeClip, choice) else ClipPages(makers.clip, s, now, preview, choice)
        }
    }
}

@Composable
private fun ColumnScope.ClipPages(maker: ClipMaker, s: ClipMaker.State, now: NowPlaying, preview: Preview, choice: @Composable () -> Unit) {
    val pb = LocalContext.current.container.playback
    val nav = LocalAppNav.current
    val free = s.work == null
    val done = s.page == ClipMaker.Page.DONE
    val choosing = s.page == ClipMaker.Page.PART
    var asking by rememberSaveable { mutableStateOf(false) }
    val close = { if (s.hasDraft && free) asking = true else pb.closeClip() }
    val back = { if (s.page == ClipMaker.Page.DETAILS && free) maker.back() else close() }
    BackFirst { back() }
    SideEffect { preview.part = s.part }
    LaunchedEffect(s.page) { if (done) preview.player.pause() else preview.playFrom(s.part.start) }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.clip_discard_title)) },
        text = { Text(stringResource(R.string.clip_discard_text)) },
        confirmButton = { TextButton(onClick = { asking = false; pb.closeClip() }) { Text(stringResource(R.string.clip_discard)) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.clip_keep)) } },
    )

    when (s.page) {
        ClipMaker.Page.PART -> EditorBar(R.string.clip_new, Icons.Default.Close, R.string.common_close, close) { MainButton(R.string.clip_next, free, maker::next) }
        ClipMaker.Page.DETAILS -> EditorBar(R.string.clip_details, Icons.AutoMirrored.Filled.ArrowBack, R.string.common_back, back) { MainButton(R.string.clip_publish, free && s.titleFits, maker::publish) }
        ClipMaker.Page.DONE -> EditorBar(R.string.clip_new, Icons.Default.Close, R.string.common_close, close) { }
    }
    s.work?.let { Working(if (it == ClipMaker.Work.CUTTING) R.string.clip_cutting else R.string.clip_publishing) }
    s.error?.let { e -> Problem(e, onOpenClip = { key, title -> pb.closeClip(); nav.videoKey(key, title) }) }
    if (done) return Done(onMine = { pb.minimize(); nav.page("clips?mine=true") }, onClose = close)
    // An upright clip of a wide video is a strip of its picture: first to be chosen, then all there is to see.
    val strip = s.left.takeIf { s.shape == ClipShape.PORTRAIT && !maker.source.isVertical }
    Halves(
        picture = { modifier -> PreviewPicture(preview, now, modifier, strip, cropped = !choosing, onStrip = maker::setLeft.takeIf { free }) },
        controls = {
            if (choosing) {
                // With a draft on the site the way to a GIF is to discard it first.
                if (!s.hasDraft) choice()
                PartControls(s.part, maker.source, STEP, free, now, preview, maker::setPart)
                ShapeControls(maker, s)
            } else DetailControls(maker, s, preview)
        },
    )
}

/** The picture above the controls, or beside them when the phone lies on its side. */
@Composable
internal fun ColumnScope.Halves(picture: @Composable (Modifier) -> Unit, controls: @Composable ColumnScope.() -> Unit) {
    // Not by the room there is: the keyboard would change that.
    val window = LocalWindowInfo.current.containerSize
    if (window.width > window.height) Row(Modifier.weight(1f)) {
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp, bottom = 16.dp), contentAlignment = Alignment.TopCenter) { picture(Modifier) }
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp), Arrangement.spacedBy(12.dp), content = controls)
    } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { picture(Modifier.heightIn(max = with(LocalDensity.current) { (window.height * 0.42f).toDp() })) }
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), content = controls)
    }
}

@Composable
internal fun EditorBar(@StringRes title: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, @StringRes iconText: Int, onIcon: () -> Unit, action: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        IconButton(onClick = onIcon) { Icon(icon, stringResource(iconText)) }
        // Smaller letters before words are cut off: in some languages the button beside it is long.
        Text(stringResource(title), Modifier.weight(1f).semantics { heading() }, autoSize = TextAutoSize.StepBased(14.sp, MaterialTheme.typography.titleLarge.fontSize, 1.sp),
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

@Composable
internal fun MainButton(@StringRes label: Int, enabled: Boolean, onClick: () -> Unit) =
    Button(onClick = onClick, enabled = enabled, colors = accentButtonColors(), border = accentBorder().takeIf { enabled }) { Text(stringResource(label)) }

@Composable
internal fun Working(@StringRes text: Int) = Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

/** Why the site didn't take it. Of a part that was cut before it says where that clip is. */
@Composable
internal fun Problem(e: Throwable, onOpenClip: ((viewKey: String, title: String) -> Unit)? = null) {
    val context = LocalContext.current
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp), RoundedCornerShape(12.dp),
        MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Column(Modifier.padding(16.dp, 12.dp)) {
            Text(context.errorText(e), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            val other = (e as? ExtractorException.DuplicateClip)?.path?.let(::viewKeyOf)
            if (other != null && onOpenClip != null) TextButton(onClick = { onOpenClip(other, e.title.orEmpty()) }, Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.clip_open_other), color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---- the preview ----

/** Plays the [part] again and again, on the phone itself and apart from the app's player. */
@Stable
internal class Preview(val player: ExoPlayer, var part: ClipPart) {
    /** Where it is, in tenths of a second. */
    var time by mutableIntStateOf(0)
        private set
    var paused by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
    /** A finger holds it at a moment. */
    private var held = false

    /** Shows the picture at [time] while a finger looks for the right one. */
    @OptIn(UnstableApi::class)
    fun hold(time: Int) {
        held = true
        player.isScrubbingModeEnabled = true
        player.seekTo(time * 100L)
    }

    @OptIn(UnstableApi::class)
    private fun letGo(time: Int) {
        held = false
        player.isScrubbingModeEnabled = false
        player.seekTo(time * 100L)
    }

    fun playFrom(time: Int) { letGo(time); player.play() }
    /** After an end of [part] was moved: from its start, or up to its new end. */
    fun playPart(part: ClipPart, end: Boolean) { this.part = part; playFrom(if (end) maxOf(part.start, part.end - BEFORE_END) else part.start) }
    fun stopAt(time: Int) { letGo(time); player.pause() }
    fun toggle() { if (player.playWhenReady) player.pause() else player.play() }

    fun tick() {
        val at = player.currentPosition
        time = (at / 100).toInt()
        paused = !player.playWhenReady
        // Its own loop, because every change of the part would otherwise load the video again.
        if (!held && player.playWhenReady && player.playbackState != Player.STATE_IDLE && (at >= part.end * 100L || at < part.start * 100L - 300)) player.seekTo(part.start * 100L)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun rememberPreview(streams: List<StreamVariant>, part: ClipPart): Preview {
    val pb = LocalContext.current.container.playback
    val player = rememberLoopPlayer(muted = remember { pb.player.volume == 0f })
    val preview = remember(player) { Preview(player, part) }
    // More than this can't be seen in the small picture.
    val stream = remember(streams) { streams.filter { it.height <= 720 }.maxByOrNull { it.height } ?: streams.minByOrNull { it.height } }
    LaunchedEffect(stream?.url) {
        val s = stream ?: return@LaunchedEffect
        val item = MediaItem.Builder().setUri(s.url).setMimeType(if (s.format == StreamFormat.HLS) MimeTypes.APPLICATION_M3U8 else null).build()
        player.setMediaItem(item, preview.part.start * 100L)
        player.prepare()
        preview.failed = false
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { AppLog.w("clip", "preview", error); preview.failed = true }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(preview) { while (true) { preview.tick(); delay(40) } }
    return preview
}

/**
 * The preview. [strip]: where an upright strip is cut out of the wide picture, 0 its left edge, 1 its right edge; null: all
 * of the picture stays. The strip can be dragged ([onStrip]), or it is all there is to see ([cropped]).
 */
@OptIn(UnstableApi::class)
@Composable
internal fun PreviewPicture(preview: Preview, now: NowPlaying, modifier: Modifier, strip: Float? = null, cropped: Boolean = false, onStrip: ((Float) -> Unit)? = null) = LeftToRight {
    val pb = LocalContext.current.container.playback
    val ratio = now.detail?.let { d -> d.width?.let { w -> d.height?.let { h -> w.toFloat() / h } } }?.takeIf { it > 0 } ?: if (now.isVertical) 9f / 16 else 16f / 9
    val only = strip.takeIf { cropped }
    Box(modifier.aspectRatio(if (only != null) ratio * STRIP else ratio).clipToBounds().background(Color.Black)) {
        ContentFrame(
            preview.player,
            Modifier.layout { content, room ->
                val width = if (only != null) (room.maxHeight * ratio).roundToInt() else room.maxWidth
                val placed = content.measure(Constraints.fixed(width, room.maxHeight))
                layout(room.maxWidth, room.maxHeight) { placed.place((-(only ?: 0f) * (width - room.maxWidth)).roundToInt(), 0) }
            },
            SURFACE_TYPE_TEXTURE_VIEW, ContentScale.Fit,
        )
        Box(Modifier.matchParentSize().clickable(onClickLabel = stringResource(if (preview.paused) R.string.common_play else R.string.common_pause)) { preview.toggle() }, Alignment.Center) {
            // Inside of what can be tapped, so that it leaves the taps to it.
            if (strip != null && only == null) StripChoice(strip, onStrip, Modifier.fillMaxSize())
            if (preview.paused && !preview.failed) Icon(Icons.Default.PlayArrow, null, Modifier.size(56.dp).background(Color(0x99000000), CircleShape).padding(8.dp), Color.White)
        }
        if (preview.failed) Column(Modifier.matchParentSize().background(Color(0xCC000000)).padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(stringResource(R.string.clip_preview_failed), color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            // Its address may have expired; a new one starts the preview by itself.
            TextButton(onClick = { preview.failed = false; pb.ensureFreshStreams(); preview.player.prepare() }) { Text(stringResource(R.string.common_retry), color = Accent) }
        }
    }
}

/** The upright strip over the wide picture, to be dragged to the left and right. */
@Composable
private fun StripChoice(left: Float, onChange: ((Float) -> Unit)?, modifier: Modifier) {
    val now by rememberUpdatedState(left)
    val change by rememberUpdatedState(onChange)
    val about = stringResource(R.string.clip_strip)
    Canvas(
        modifier.systemGestureExclusion()
            .semantics {
                contentDescription = about
                progressBarRangeInfo = ProgressBarRangeInfo(left, 0f..1f)
                setProgress { change?.invoke(it); true }
            }
            .pointerInput(Unit) {
                var at = now
                detectHorizontalDragGestures(onDragStart = { at = now }) { finger, dx ->
                    finger.consume()
                    at = (at + dx / (size.width * (1 - STRIP))).coerceIn(0f, 1f)
                    change?.invoke(at)
                }
            },
    ) {
        val width = size.width * STRIP
        val x = left * (size.width - width)
        val shade = Color(0xA6000000)
        drawRect(shade, Offset.Zero, Size(x, size.height))
        drawRect(shade, Offset(x + width, 0f), Size(size.width - x - width, size.height))
        drawRect(Color.White, Offset(x, 0f), Size(width, size.height), style = Stroke(2.dp.toPx()))
    }
}

// ---- the pages ----

/** How long the part is, its timeline, and buttons that move its ends by [step] tenths of a second. */
@Composable
internal fun ColumnScope.PartControls(part: ClipPart, source: ClipSource, step: Int, enabled: Boolean, now: NowPlaying, preview: Preview, onPart: (ClipPart) -> Unit) {
    val board = now.detail?.seekThumbnails
    val pictures = rememberTimelinePictures(source, part)
    Text(
        stringResource(R.string.clip_length, NumberFormat.getInstance(AppLanguages.locale).format(part.length / 10.0)),
        style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterHorizontally),
    )
    PartPicker(
        part, position = { preview.time }, hotspots = now.detail?.hotspots.orEmpty(), enabled = enabled,
        onChange = { new, grip -> onPart(new); preview.hold(if (grip == PartGrip.END) new.end else new.start) },
        onRelease = { new, grip -> preview.playPart(new, end = grip == PartGrip.END) },
    ) { i ->
        val seconds = (part.window + part.rules.span * (2 * i + 1) / (2 * TIMELINE_PICTURES)) / 10
        if (board != null) SeekThumbnail(board, seconds.toLong(), Modifier.fillMaxSize())
        pictures.takeIf { it.first == part.window || board == null }?.second?.getOrNull(i)?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
    // Like the timeline: the start is on the left in every language.
    LeftToRight { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        fun move(ofStart: Boolean, steps: Int) = part.stepped(ofStart, steps, step).let { onPart(it); preview.playPart(it, end = !ofStart) }
        Stepper(R.string.clip_start, part.start, R.string.clip_start_earlier, R.string.clip_start_later, enabled, Modifier.weight(1f)) { move(true, it) }
        Stepper(R.string.clip_end, part.end, R.string.clip_end_earlier, R.string.clip_end_later, enabled, Modifier.weight(1f)) { move(false, it) }
    } }
}

@Composable
private fun ShapeControls(maker: ClipMaker, s: ClipMaker.State) {
    if (maker.source.isVertical) return
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        listOf(ClipShape.LANDSCAPE to R.string.clip_landscape, ClipShape.PORTRAIT to R.string.clip_portrait).forEach { (shape, label) ->
            FilterChip(s.shape == shape, { maker.setShape(shape) }, { Text(stringResource(label)) }, shape = CircleShape, border = null, colors = tabChipColors(), enabled = s.work == null)
        }
    }
    if (s.shape == ClipShape.PORTRAIT) Hint(R.string.clip_portrait_about)
}

/** The site's pictures for the timeline of [part], and for which window they are. They come in three minutes at a time. */
@Composable
private fun rememberTimelinePictures(source: ClipSource, part: ClipPart): Pair<Int, List<String>> {
    val c = LocalContext.current.container
    val window = part.window
    var pictures by remember(source, part.rules) { mutableStateOf(-1 to emptyList<String>()) }
    LaunchedEffect(source, part.rules, window) {
        if (pictures.first == window) return@LaunchedEffect
        delay(400) // not for every place a finger passes
        val count = TIMELINE_PICTURES * minOf(ClipSource.MAX_SECONDS * 10, part.rules.to - window) / part.rules.span
        try {
            pictures = window to withContext(Dispatchers.IO) { c.api.clipFrames(source, window / 10.0, count) }.take(TIMELINE_PICTURES)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("clip", "timeline pictures", e) // the timeline works without them
        }
    }
    return pictures
}

@Composable
private fun Stepper(@StringRes label: Int, time: Int, @StringRes less: Int, @StringRes more: Int, enabled: Boolean, modifier: Modifier, onStep: (Int) -> Unit) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onStep(-1) }, enabled = enabled) { Icon(Icons.Default.Remove, stringResource(less)) }
        Text(timeText(time), style = MaterialTheme.typography.titleMedium, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite })
        IconButton(onClick = { onStep(1) }, enabled = enabled) { Icon(Icons.Default.Add, stringResource(more)) }
    }
}

@Composable
internal fun Hint(@StringRes text: Int) = Hint(stringResource(text))

@Composable
internal fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ColumnScope.DetailControls(maker: ClipMaker, s: ClipMaker.State, preview: Preview) {
    val free = s.work == null
    Text(stringResource(R.string.clip_cover), style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        if (s.cover != null) Box(Modifier.width(72.dp).aspectRatio(if (s.shape == ClipShape.PORTRAIT) 9f / 16 else 16f / 9).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) {
            if (s.coverUrl != null) AsyncImage(s.coverUrl, stringResource(R.string.clip_cover), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else CircularProgressIndicator(Modifier.size(24.dp), color = Accent)
        }
        val about = stringResource(R.string.clip_cover)
        var chosen by remember(s.part) { mutableFloatStateOf((s.cover ?: s.part.start).toFloat()) }
        LeftToRight {
            Slider(
                chosen, { chosen = it; preview.hold(it.roundToInt()) }, Modifier.weight(1f).semantics { contentDescription = about }, enabled = free,
                valueRange = s.part.start.toFloat()..s.part.end.toFloat(),
                onValueChangeFinished = { chosen.roundToInt().let { preview.stopAt(it); maker.setCover(it) } },
            )
        }
    }
    Hint(R.string.clip_cover_about)
    TitleField(s.title, s.titleFits, ClipSource.TITLE_LENGTH, free, maker, maker::setTitle)
    Hint(R.string.clip_public)
}

/** The title with how long it may be. [owner]: whose title it is; the field starts anew with another one. */
@Composable
internal fun TitleField(title: String, fits: Boolean, length: IntRange, enabled: Boolean, owner: Any, onTitle: (String) -> Unit) {
    // Its own copy, so that no letter gets lost while the other one is on its way.
    var text by rememberSaveable(owner) { mutableStateOf(title) }
    OutlinedTextField(
        text, { text = it.replace('\n', ' ').take(length.last); onTitle(text) }, Modifier.fillMaxWidth(), enabled = enabled,
        label = { Text(stringResource(R.string.clip_title)) }, isError = !fits, maxLines = 4,
        supportingText = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.clip_title_length, length.first, length.last), Modifier.weight(1f))
                Text(NumberFormat.getInstance(AppLanguages.locale).format(text.trim().length))
            }
        },
    )
}

@Composable
private fun ColumnScope.Done(onMine: () -> Unit, onClose: () -> Unit) = Column(
    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Icon(Icons.Default.CheckCircle, null, Modifier.size(56.dp), Accent)
    Text(stringResource(R.string.clip_done), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Text(stringResource(R.string.clip_done_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    MainButton(R.string.clips_mine, true, onMine)
    TextButton(onClick = onClose) { Text(stringResource(R.string.common_close)) }
}
