package red.elevated.phmobile.ui.components

import androidx.annotation.StringRes
import android.content.Context
import android.content.Intent
import android.icu.text.CompactDecimalFormat
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import red.elevated.phmobile.PhApp
import red.elevated.phmobile.R
import red.elevated.phmobile.ui.theme.ThumbShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import red.elevated.phmobile.ui.theme.Accent
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Verified
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import coil3.compose.AsyncImage
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.PreviewMode
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/**
 * YouTube-style feed: full-width cards on phones (adaptive grid on wide screens), paging, error/retry,
 * hold-to-preview and autoplay-on-scroll previews.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun VideoGrid(
    items: LazyPagingItems<VideoSummary>,
    settings: Settings,
    onOpen: (VideoSummary) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    /** Library-style rows (thumbnail left) instead of full-width feed cards. */
    compact: Boolean = false,
    header: (@Composable () -> Unit)? = null,
    /** Extra trailing control on compact rows (e.g. a playlist's "remove" menu). */
    rowTrailing: (@Composable (VideoSummary) -> Unit)? = null,
    /** View keys removed locally (not yet reflected by the site's list). */
    hidden: Set<String> = emptySet(),
) {
    val previews = LocalContext.current.container.previews

    if (settings.previewMode == PreviewMode.AUTOPLAY_ON_SCROLL) {
        LaunchedEffect(state, items.itemCount) {
            snapshotFlow { state.isScrollInProgress }.distinctUntilChanged().filter { !it }.collect {
                delay(250)
                val info = state.layoutInfo
                val target = info.visibleItemsInfo.firstOrNull { it.offset.y >= info.viewportStartOffset && (it.key as? String)?.contains('#') == true }
                val video = (target?.key as? String)?.substringBefore('#')?.let { k -> items.itemSnapshotList.items.firstOrNull { it.viewKey == k } }
                if (video == null || !previews.play(video, settings.wifiOnlyPreviews)) previews.stop()
            }
        }
    }

    // Pull down to reload, like YouTube's feeds.
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = items.loadState.refresh is LoadState.Loading && items.itemCount > 0,
        onRefresh = { items.refresh() },
        modifier = modifier.fillMaxSize(),
    ) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (compact) 480.dp else 340.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 16.dp),
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") { header() }
        val refresh = items.loadState.refresh
        if (refresh is LoadState.Error && items.itemCount == 0) {
            item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(refresh.error) { items.retry() } }
        }
        // Only `append` knows that there is nothing more (a page can be empty because everything on it was filtered out).
        if (refresh is LoadState.NotLoading && items.loadState.append.endOfPaginationReached &&
            (items.itemCount == 0 || hidden.isNotEmpty() && items.itemSnapshotList.items.all { it.viewKey in hidden })) {
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyBox(stringResource(R.string.common_nothing_here)) }
        }
        // The site can repeat a video on the next page, so keys include the index (duplicate keys crash the grid).
        items(count = items.itemCount, key = { i -> "${items.peek(i)?.viewKey}#$i" }, contentType = { "video" }) { i ->
            items[i]?.takeIf { it.viewKey !in hidden }?.let { if (compact) VideoRow(it, onOpen, trailing = rowTrailing?.let { t -> { t(it) } }) else VideoCard(it, settings, onOpen) }
        }
        when (val append = items.loadState.append) {
            is LoadState.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { LoadingBox() }
            is LoadState.Error -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBox(append.error) { items.retry() } }
            else -> Unit
        }
        if (refresh is LoadState.Loading && items.itemCount == 0) {
            // Grey placeholder cards while the first page loads, like YouTube.
            items(if (compact) 8 else 3, key = { "skeleton$it" }) { SkeletonCard(compact) }
        }
    }
    }
}

/** Opens an uploader's page; provided by AppRoot so every video card's avatar and name lead there. */
val LocalOpenUploader = androidx.compose.runtime.staticCompositionLocalOf<((red.elevated.phmobile.extractor.model.UploaderRef) -> Unit)?> { null }

/**
 * Takes the taps that land on this element itself. The uploader's name below a title is a tap target of at least 48 dp,
 * so its touch area reaches up into the title; without this, tapping the title opened the uploader.
 */
@Composable
private fun Modifier.ownTap(press: androidx.compose.foundation.interaction.MutableInteractionSource, onTap: () -> Unit): Modifier {
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    return pointerInput(press) {
        detectTapGestures(
            onPress = { at ->
                val p = androidx.compose.foundation.interaction.PressInteraction.Press(at)
                press.emit(p)
                press.emit(if (tryAwaitRelease()) androidx.compose.foundation.interaction.PressInteraction.Release(p) else androidx.compose.foundation.interaction.PressInteraction.Cancel(p))
            },
            onTap = { tap() },
        )
    }
}

/** Full-width card: thumbnail (with hold-to-preview), then avatar · title · meta · overflow menu. */
@OptIn(UnstableApi::class)
@Composable
fun VideoCard(video: VideoSummary, settings: Settings, onOpen: (VideoSummary) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val previews = c.previews
    val active by previews.activeKey.collectAsState()
    val haptics = LocalHapticFeedback.current
    // A deliberate hold (at least 600 ms), not a finger resting while the list flings.
    val holdMs = maxOf(LocalViewConfiguration.current.longPressTimeoutMillis, 600L)
    val scope = rememberCoroutineScope()
    val loading by previews.loading.collectAsState()
    val isActive = active == video.viewKey
    // The list can bring the same video again with another address for its preview.
    val shown by rememberUpdatedState(video)
    var menu by remember { mutableStateOf(false) }
    DisposableEffect(video.viewKey) { onDispose { previews.stop(video.viewKey) } }

    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color(0xFF111111))
                .pointerInput(video.viewKey, settings.previewMode, settings.wifiOnlyPreviews) {
                    // Tap = open. Hold = muted looping preview until release.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        // waitForUpOrCancellation() also returns null when the list starts scrolling (it takes the
                        // pointer). That is not a hold: only a real timeout with the finger still down starts the preview.
                        var scrolled = false
                        val up = withTimeoutOrNull(holdMs) { waitForUpOrCancellation().also { if (it == null) scrolled = true } }
                        if (scrolled) return@awaitEachGesture
                        if (up != null) {
                            up.consume()
                            onOpen(shown)
                            return@awaitEachGesture
                        }
                        if (settings.previewMode == PreviewMode.HOLD) {
                            if (previews.play(shown, settings.wifiOnlyPreviews) { why -> c.playback.message(resources.getString(why.text)) }) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            waitForUpOrCancellation()?.consume()
                            scope.launch { previews.stop(video.viewKey) }
                        } else {
                            waitForUpOrCancellation()
                        }
                    }
                },
        ) {
            AsyncImage(model = thumbModel(video.viewKey, video.thumbnailUrl), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (isActive) {
                ContentFrame(player = previews.player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Crop,
                    shutter = {}) // the thumbnail stays until the first frame, instead of a black flash
                if (loading) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(3.dp), trackColor = Color(0x66000000))
            }
            WatchProgress(video.viewKey, Modifier.align(Alignment.BottomStart), video.watched)
            video.durationSeconds?.let {
                Text(
                    formatDuration(it.toLong()),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Row(Modifier.fillMaxWidth().clickable(interactionSource = press, indication = androidx.compose.material3.ripple()) { onOpen(video) }
            .padding(start = 12.dp, top = 10.dp), verticalAlignment = Alignment.Top) {
            // Avatars remembered from video/channel pages (lists don't carry them).
            val avatars by c.avatars.map.collectAsState()
            val avatar = c.avatars.get(video.uploader?.path).takeIf { avatars.isNotEmpty() }
            if (avatar == null) LaunchedEffect(video.uploader?.path) { c.avatars.want(video.uploader?.path) }
            val openUploader = LocalOpenUploader.current
            val uploaderClick = video.uploader?.takeIf { it.path != null && openUploader != null }?.let { u -> { openUploader!!(u) } }
            // Not for TalkBack: the name beside it opens the same page.
            Box(if (uploaderClick != null) Modifier.clearAndSetSemantics { }.clip(CircleShape).clickable(onClick = uploaderClick) else Modifier) {
                InitialAvatar(video.uploader?.name ?: video.title, 36.dp, avatar)
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.ownTap(press) { onOpen(video) })
                UploaderAndViews(video, uploaderClick)
            }
            Box {
                var saving by remember { mutableStateOf(false) }
                var sharing by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    video.id?.let { id ->
                        val saved = c.sync.inWatchLater(video.viewKey)
                        DropdownMenuItem(text = { Text(stringResource(if (saved) R.string.card_watch_later_remove else R.string.card_watch_later_save)) }, onClick = {
                            menu = false
                            if (!c.mayChange()) return@DropdownMenuItem
                            // Local-first: saved at once, synced to the site in the background.
                            c.sync.setWatchLater(video, !saved)
                            c.playback.message(resources.getString(if (saved) R.string.card_watch_later_removed else R.string.card_watch_later_saved))
                        })
                    }
                    if (!video.isClip) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.card_save_to_playlist)) }, onClick = { menu = false; saving = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.common_download)) }, onClick = { menu = false; c.playback.download(video) })
                    }
                    video.id?.takeIf { !video.isClip }?.let { id ->
                        DropdownMenuItem(text = { Text(stringResource(R.string.card_not_interested)) }, onClick = { menu = false; notInterested(c, context, id, video.viewKey) })
                    }
                    video.uploader?.let { u ->
                        DropdownMenuItem(text = { Text(stringResource(R.string.hide_menu_uploader, u.name), maxLines = 2, overflow = TextOverflow.Ellipsis) }, onClick = {
                            menu = false
                            context.hideRules.add(u)?.let { rule -> c.playback.undoable(resources.getString(R.string.hide_added, u.name)) { context.hideRules.remove(rule) } }
                        })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.common_share)) }, onClick = { menu = false; shareVideo(context, video.viewKey, video.title) })
                    if (video.id != null && !video.isClip) DropdownMenuItem(text = { Text(stringResource(R.string.card_share_stream)) }, onClick = { menu = false; if (c.mayChange()) sharing = true })
                    DropdownMenuItem(text = { Text(stringResource(R.string.card_copy_link)) }, onClick = {
                        menu = false
                        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText(video.title, videoUrl(video.viewKey)))
                        c.playback.message(resources.getString(R.string.card_link_copied))
                    })
                }
                if (saving) red.elevated.phmobile.video.SaveToPlaylistFlow(video) { saving = false }
                if (sharing) ShareToStreamDialog(video) { sharing = false }
            }
        }
    }
}

/** Puts a video on the account's own stream, where others see it, with a few words if one wants. */
@Composable
fun ShareToStreamDialog(video: VideoSummary, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    var text by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.card_share_stream)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.card_share_stream_about, video.title))
                androidx.compose.material3.OutlinedTextField(text, { text = it.take(300) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.card_share_stream_words)) }, maxLines = 4)
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                onClose()
                val id = video.id ?: return@TextButton
                c.userAction {
                    runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.api.shareToStream(c.accounts.active.value ?: c.api.currentUser().username, id, text.trim()) } }
                        .onSuccess { c.playback.message(resources.getString(R.string.card_share_stream_done)) }
                        .onFailure { c.report(it); c.playback.message(context.errorText(it)) }
                }
            }) { Text(stringResource(R.string.common_share)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Takes the video out of every list at once and tells the site not to recommend it; Undo takes both back. */
private fun notInterested(c: red.elevated.phmobile.AppContainer, context: android.content.Context, id: Long, viewKey: String) {
    if (!c.mayChange()) return
    fun failed(e: Throwable) { c.notInterested.value -= viewKey; c.report(e); c.playback.message(context.errorText(e)) }
    c.notInterested.value += viewKey
    c.userAction { runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { c.api.setNotInterested(id, true) } }.onFailure(::failed) }
    c.playback.undoable(context.getString(R.string.card_not_interested_done)) {
        c.api.setNotInterested(id, false)
        c.notInterested.value -= viewKey
    }
}

/** Uploader and views on one line, or the views below when the name would have to be cut for them: long names, large text. */
@Composable
private fun UploaderAndViews(video: VideoSummary, onUploader: (() -> Unit)?) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Layout(contents = listOf(
        {
            video.uploader?.let { u ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(u.name, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).then(if (onUploader != null) Modifier.clickable(onClick = onUploader) else Modifier))
                    UploaderBadges(u)
                }
            }
        },
        { if (video.uploader != null && video.views != null) Text(" · ", style = style, color = color) },
        { video.views?.let { Text(viewsText(it), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
    ), modifier = Modifier.padding(top = 2.dp)) { (names, dots, numbers), constraints ->
        val free = constraints.copy(minWidth = 0, minHeight = 0)
        val dot = dots.map { it.measure(free) }
        val views = numbers.map { it.measure(free) }
        val room = constraints.maxWidth - dot.sumOf { it.width } - views.sumOf { it.width }
        val oneLine = names.all { it.maxIntrinsicWidth(Constraints.Infinity) <= room }
        val name = names.map { it.measure(free) }
        val line = if (oneLine) name + dot + views else name
        val lineHeight = line.maxOfOrNull { it.height } ?: 0
        val width = if (oneLine) line.sumOf { it.width } else (name + views).maxOf { it.width }
        layout(width.coerceAtLeast(constraints.minWidth), if (oneLine) lineHeight else lineHeight + views.sumOf { it.height }) {
            var x = 0
            line.forEach { it.placeRelative(x, (lineHeight - it.height) / 2); x += it.width }
            if (!oneLine) views.forEach { it.placeRelative(0, lineHeight) }
        }
    }
}

/** Library/channel-list row: rounded 16:9 thumbnail on the left, title and meta on the right. */
@Composable
fun VideoRow(video: VideoSummary, onOpen: (VideoSummary) -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().clickable { onOpen(video) }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(width = 168.dp, height = 94.dp).clip(ThumbShape).background(Color(0xFF111111))) {
            AsyncImage(thumbModel(video.viewKey, video.thumbnailUrl), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            WatchProgress(video.viewKey, Modifier.align(Alignment.BottomStart), video.watched)
            video.durationSeconds?.let {
                Text(formatDuration(it.toLong()), color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            video.uploader?.let {
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    UploaderBadges(it)
                }
            }
            video.views?.let { Text(viewsText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing?.invoke()
    }
}

/** Whether the marks of [UploaderBadges] are wanted (Settings). */
val LocalUploaderMarks = androidx.compose.runtime.compositionLocalOf { true }

/** Who made a video: a badge for amateurs the site has verified, a TV for channels and pornstars, nothing for everybody else. */
@Composable
fun UploaderBadges(u: red.elevated.phmobile.extractor.model.UploaderRef, size: androidx.compose.ui.unit.Dp = 14.dp) {
    if (!LocalUploaderMarks.current) return
    val (icon, about) = when {
        u.type.isProfessional -> Icons.Default.LiveTv to R.string.card_professional
        u.isVerifiedAmateur -> Icons.Default.Verified to R.string.card_verified
        else -> return
    }
    Icon(icon, stringResource(about), Modifier.padding(start = 3.dp).size(size), tint = MaterialTheme.colorScheme.primary)
}

/** Round avatar with the first letter, for list items (the site gives no avatar there). */
@Composable
fun InitialAvatar(name: String, size: androidx.compose.ui.unit.Dp, imageUrl: String? = null) {
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        if (imageUrl != null) {
            AsyncImage(imageUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

fun videoUrl(viewKey: String) = "https://www.pornhub.com" + red.elevated.phmobile.extractor.model.pagePath(viewKey)

/** [atSeconds]: the link begins there, on the site too. */
fun shareVideo(context: Context, viewKey: String, title: String, atSeconds: Long? = null) =
    sharePage(context, red.elevated.phmobile.extractor.model.pagePath(viewKey) + atSeconds?.let { "&t=$it" }.orEmpty(), title, R.string.card_share_video)

/** Hands the link to a page of the site to another app. [path]: from the site's root, "/gif/123". */
fun sharePage(context: Context, path: String, title: String, @StringRes chooser: Int = R.string.common_share) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, "https://www.pornhub.com$path")
    context.startActivity(Intent.createChooser(send, context.getString(chooser)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun EmptyBox(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
fun ErrorBox(error: Throwable, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(LocalContext.current.errorText(error), color = MaterialTheme.colorScheme.error)
        if (onRetry != null && error !is ExtractorException.Unsupported) {
            Button(border = red.elevated.phmobile.ui.theme.accentBorder(), colors = red.elevated.phmobile.ui.theme.accentButtonColors(), onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.common_retry)) }
        }
    }
}

/** [errorText] for code that has no Context at hand (login/). */
fun errorMessage(e: Throwable): String = PhApp.instance.errorText(e)

fun formatDuration(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Shortened the way the app's language does it: "950", "1.2K", "3.4M", in German "3,4 Mio.". */
fun formatCount(n: Long): String = CountFormat.format(n)

private object CountFormat {
    private var locale: Locale? = null
    private lateinit var short: CompactDecimalFormat

    @Synchronized fun format(n: Long): String {
        val now = AppLanguages.locale
        if (locale != now) {
            short = CompactDecimalFormat.getInstance(now, CompactDecimalFormat.CompactStyle.SHORT).apply { maximumFractionDigits = 1 }
            locale = now
        }
        return short.format(n)
    }
}

/** The number that picks the plural form next to [formatCount]: "1.2K" goes with the form for thousands, not with the one for 1234. */
fun countForPlural(n: Long): Int = when {
    n >= 1_000_000 -> 1_000_000
    n >= 1_000 -> 1_000
    else -> n.toInt()
}

@Composable
fun viewsText(n: Long): String = pluralStringResource(R.plurals.common_views, countForPlural(n), formatCount(n))

@Composable
fun videosText(n: Long): String = pluralStringResource(R.plurals.common_videos, countForPlural(n), formatCount(n))

/** YouTube's progress line under thumbnails: as far as the phone knows, else full when the site says the video was [watched]. */
@Composable
fun WatchProgress(viewKey: String, modifier: Modifier = Modifier, watched: Boolean = false) {
    val history by LocalContext.current.container.library.history.collectAsState()
    val fraction = remember(history, viewKey) {
        history.firstOrNull { it.video.viewKey == viewKey }
            ?.takeIf { it.durationMs > 0 && it.positionMs > 0 }
            ?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
    } ?: if (watched) 1f else return
    Box(modifier.fillMaxWidth().height(3.dp).background(Color(0x66FFFFFF))) {
        Box(Modifier.align(AbsoluteAlignment.TopLeft).fillMaxWidth(fraction).fillMaxHeight().background(Accent)) // like the player: from the left in every language
    }
}

/** Loading placeholder shaped like a feed card (or a compact row). */
@Composable
fun SkeletonCard(compact: Boolean) {
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh
    if (compact) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Box(Modifier.size(width = 168.dp, height = 94.dp).clip(ThumbShape).background(fill))
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)).background(fill))
                Box(Modifier.fillMaxWidth(0.6f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(fill))
            }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(fill))
            Row(Modifier.padding(12.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(fill))
                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.9f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(fill))
                    Box(Modifier.fillMaxWidth(0.5f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(fill))
                }
            }
        }
    }
}

/** What a card shows: the mid-video frame for watched videos, else the site's thumbnail. */
@Composable
fun thumbModel(viewKey: String, url: String?): Any? {
    val frames = LocalContext.current.container.frames
    val have by frames.have.collectAsState()
    return if (viewKey in have) frames.file(viewKey) ?: url else url
}

/** Video page placeholder while its details load: title, channel row, action pills, comments box, next videos. */
@Composable
fun VideoPageSkeleton(title: String?, wide: Boolean = false) {
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh
    val bar = RoundedCornerShape(4.dp)
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!title.isNullOrBlank()) {
                androidx.compose.material3.Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            } else {
                Box(Modifier.fillMaxWidth(0.9f).height(18.dp).clip(bar).background(fill))
            }
            Box(Modifier.fillMaxWidth(0.55f).height(12.dp).clip(bar).background(fill))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(fill))
            Box(Modifier.padding(start = 12.dp).width(110.dp).height(14.dp).clip(bar).background(fill))
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(width = 96.dp, height = 36.dp).clip(CircleShape).background(fill))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(110, 80, 110, 90).forEach { w -> Box(Modifier.size(width = w.dp, height = 36.dp).clip(CircleShape).background(fill)) }
        }
        Box(Modifier.padding(12.dp).fillMaxWidth().height(72.dp).clip(RoundedCornerShape(12.dp)).background(fill))
        repeat(if (wide) 4 else 2) { SkeletonCard(compact = wide) }
    }
}
