package red.elevated.phmobile.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.net.toFile
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.data.DownloadMeta
import red.elevated.phmobile.data.DownloadNames
import red.elevated.phmobile.data.DownloadedVideo
import red.elevated.phmobile.ui.components.BackFirst
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.theme.ThumbShape

/**
 * A downloaded photo, GIF or album on the Downloads page. An album opens as a grid; a picture alone can be zoomed, and
 * swiping goes to the next one, like in a gallery. Nothing is asked of the site.
 */
@Composable
internal fun DownloadedPictures(d: DownloadedVideo, onClose: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val scope = rememberCoroutineScope()
    val files = produceState<List<Uri>?>(null, d.meta.id, d.meta.location) { value = c.downloads.pictures(d) }.value
    val album = d.meta.kind == DownloadMeta.Kind.ALBUM
    /** The picture shown alone; none is the album's grid. */
    var alone by rememberSaveable(d.meta.id) { mutableStateOf(if (album) null else 0) }
    val grid = rememberLazyGridState()
    fun back() {
        val seen = alone
        if (!album || seen == null) { onClose(); return }
        alone = null
        // Back to where the last picture is, not where the first one was tapped.
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == seen + 1 }) scope.launch { grid.scrollToItem(seen + 1) }
    }
    BackFirst { back() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // Not an arrow: the one in the bar above leads out of Downloads.
            IconButton(onClick = ::back) { Icon(Icons.Default.Close, stringResource(R.string.common_close)) }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(d.meta.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val at = alone
                if (album && at != null && !files.isNullOrEmpty()) Text(stringResource(R.string.media_position, at + 1, files.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // What is on screen: this picture, or all of the album.
            val shown = files?.let { all -> alone?.let { listOfNotNull(all.getOrNull(it)) } ?: all }.orEmpty()
            if (shown.isNotEmpty()) {
                IconButton(onClick = { handOff(context, shown, d.meta, Intent.ACTION_SEND) }) {
                    Icon(Icons.Default.Share, stringResource(if (alone == null) R.string.media_share_album else R.string.downloads_share_file))
                }
                if (alone != null) IconButton(onClick = { handOff(context, shown, d.meta, Intent.ACTION_VIEW) }) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.downloads_open_with))
                }
            }
        }
        val at = alone
        when {
            files == null -> LoadingBox()
            files.isEmpty() -> EmptyBox(stringResource(R.string.media_files_gone))
            at == null -> AlbumGrid(files, grid) { alone = it }
            else -> Pictures(files, at.coerceIn(files.indices), d.meta.fileName) { alone = it }
        }
    }
}

@Composable
private fun AlbumGrid(files: List<Uri>, state: LazyGridState, onOpen: (Int) -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val settings by c.settings.settings.collectAsState(initial = red.elevated.phmobile.data.Settings())
    val columns = settings.photoColumns
    LazyVerticalGrid(GridCells.Fixed(columns), state = state, contentPadding = PaddingValues(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { PhotoColumnsPicker(columns, hint = "") { n -> scope.launch { c.settings.setPhotoColumns(n) } } }
        itemsIndexed(files, key = { _, file -> file.toString() }) { i, file ->
            val tile = Modifier.fillMaxWidth().clip(ThumbShape).background(Color(0xFF111111)).clickable { onOpen(i) }
            val number = stringResource(R.string.media_photo_number, i + 1, files.size)
            // One per row: every photo as high as it is. Else squares, as in the album on the site.
            if (columns == 1) AsyncImage(file, number, contentScale = ContentScale.FillWidth, modifier = tile)
            else AsyncImage(file, number, contentScale = ContentScale.Crop, modifier = tile.aspectRatio(1f))
        }
    }
}

/** One picture at a time, from [start] on. */
@Composable
private fun Pictures(files: List<Uri>, start: Int, name: String?, onPage: (Int) -> Unit) {
    val pager = rememberPagerState(start) { files.size }
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(pager.settledPage) { onPage(pager.settledPage) }
    HorizontalPager(pager, Modifier.fillMaxSize().background(Color.Black), userScrollEnabled = !zoomed, key = { files[it].toString() }) { page ->
        val file = files[page]
        val type = DownloadNames.type(if (files.size == 1) name.orEmpty() else "")
        if (type.startsWith("video/")) Clip(file)
        else ZoomBox(Modifier.fillMaxSize(), onZoomed = { if (page == pager.settledPage) zoomed = it }) {
            if (type == "image/gif") MovingGif(file) else Photo(file, stringResource(R.string.media_photo_number, page + 1, files.size))
        }
    }
}

@Composable
private fun BoxScope.Photo(file: Uri, description: String) {
    var failed by remember(file) { mutableStateOf(false) }
    if (failed) EmptyBox(stringResource(R.string.media_cannot_show), Modifier.align(Alignment.Center))
    else AsyncImage(file, description, contentScale = ContentScale.Fit, onError = { failed = true }, modifier = Modifier.fillMaxSize())
}

/** The system's own decoder reads the GIF while it plays, so a large one needs no more memory than a small one. */
@Composable
private fun BoxScope.MovingGif(file: Uri) {
    val context = LocalContext.current
    val gif = produceState<Result<Drawable>?>(null, file) {
        value = withContext(Dispatchers.IO) { runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.contentResolver, file)) } }
    }.value
    val drawable = gif?.getOrNull()
    DisposableEffect(drawable) {
        (drawable as? AnimatedImageDrawable)?.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        (drawable as? Animatable)?.start()
        onDispose { (drawable as? Animatable)?.stop() }
    }
    when {
        gif == null -> LoadingBox(Modifier.align(Alignment.Center))
        drawable == null -> EmptyBox(stringResource(R.string.media_cannot_show), Modifier.align(Alignment.Center))
        else -> AndroidView({ ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }, Modifier.fillMaxSize()) { it.setImageDrawable(drawable) }
    }
}

/** A GIF that was downloaded as a clip: without sound, over and over. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun Clip(file: Uri) {
    val player = rememberLoopPlayer(muted = true)
    LaunchedEffect(file) { player.setMediaItem(MediaItem.fromUri(file)); player.prepare(); player.play() }
    ContentFrame(player = player, modifier = Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit, shutter = {})
}

/**
 * Pinch or double-tap to zoom, drag to look around while zoomed, up to the edges of the picture. [onZoomed] lets a pager
 * around it leave the dragging to the picture.
 */
@Composable
internal fun ZoomBox(modifier: Modifier = Modifier, onZoomed: (Boolean) -> Unit = {}, content: @Composable BoxScope.() -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val zoomed by rememberUpdatedState(onZoomed)
    fun move(to: Float, by: Offset) {
        scale = to.coerceIn(1f, 5f)
        val x = size.width * (scale - 1) / 2
        val y = size.height * (scale - 1) / 2
        offset = Offset((offset.x + by.x).coerceIn(-x, x), (offset.y + by.y).coerceIn(-y, y))
        zoomed(scale > 1f)
    }
    val zoom = rememberTransformableState { change, pan, _ -> move(scale * change, pan) }
    Box(
        modifier.clipToBounds().onSizeChanged { size = it }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { move(if (scale > 1f) 1f else 2.5f, Offset.Zero) }) }
            .transformable(zoom, canPan = { scale > 1f })
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        content = content,
    )
}

/** Gives another app read access to downloaded files via the FileProvider (no storage permission needed). */
internal fun handOff(context: Context, files: List<Uri>, meta: DownloadMeta, action: String) {
    val open = files.mapNotNull { file ->
        if (file.scheme != "file") file else runCatching { FileProvider.getUriForFile(context, context.packageName + ".files", file.toFile()) }.getOrNull()
    }
    if (open.isEmpty()) return
    val type = if (meta.kind == DownloadMeta.Kind.ALBUM) "image/*" else meta.fileName?.let(DownloadNames::type) ?: "video/mp4"
    val intent = when {
        action == Intent.ACTION_VIEW -> Intent(action).setDataAndType(open.first(), type)
        open.size == 1 -> Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, open.single())
        else -> Intent(Intent.ACTION_SEND_MULTIPLE).setType(type).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(open))
    }
    if (action == Intent.ACTION_SEND) intent.putExtra(Intent.EXTRA_SUBJECT, meta.title)
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { e ->
        // The addresses of several thousand photos are more than Android passes on at once.
        AppLog.w("download", "${open.size} files not handed over", e)
        context.container.playback.message(context.getString(R.string.media_hand_over_failed))
    }
}
