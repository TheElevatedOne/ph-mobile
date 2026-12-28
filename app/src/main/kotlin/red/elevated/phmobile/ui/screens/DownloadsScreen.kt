package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.DownloadMeta
import red.elevated.phmobile.data.DownloadNames
import red.elevated.phmobile.data.DownloadNotifications
import red.elevated.phmobile.data.DownloadedVideo
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.components.thumbModel
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.ui.theme.ThumbShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Offline videos, photos, GIFs and albums, YouTube's "Downloads" page: total size, rows with quality/size, ⋮ delete. */
@Composable
fun DownloadsScreen() {
    val context = LocalContext.current
    val c = context.container
    val downloads by c.downloads.items.collectAsState()
    val list = rememberLazyListState()
    /** The photo, GIF or album that is open; videos open in the player. */
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val wanted by c.downloads.wanted.collectAsState()
    LaunchedEffect(wanted) {
        val id = wanted ?: return@LaunchedEffect
        if (c.downloads.refreshNow().any { it.meta.id == id && it.complete }) open = id
        c.downloads.show(null)
    }
    // Refresh while something is still downloading so finished files flip to playable.
    LaunchedEffect(downloads.any { it.active }) {
        c.downloads.refresh()
        while (c.downloads.items.value.any { it.active }) { delay(2000); c.downloads.refresh() }
    }
    downloads.firstOrNull { open != null && it.meta.id == open && it.complete }?.let { d ->
        // Single photos and GIFs are one gallery, in the order of this page; an album is one by itself.
        val pictures = downloads.filter { it.complete && (it.meta.kind == DownloadMeta.Kind.PHOTO || it.meta.kind == DownloadMeta.Kind.GIF) }
        DownloadedPictures(d, if (d in pictures) pictures else emptyList(), onShown = { open = it.meta.id }) { open = null }
        return
    }
    if (downloads.isEmpty()) { EmptyBox(stringResource(R.string.media_downloads_empty)); return }
    val inApp = downloads.filter { it.complete && it.file != null }.sumOf { it.sizeBytes }
    val settings by c.settings.settings.collectAsState(initial = red.elevated.phmobile.data.Settings())
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        item {
            Text(pluralStringResource(R.plurals.media_downloads_summary, downloads.size, downloads.size, DownloadNotifications.size(context, inApp),
                red.elevated.phmobile.ui.components.folderLabel(context, settings.downloadDir)), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        items(downloads, key = { "dl" + (it.sidecar?.name ?: it.meta.viewKey) }) { d ->
            DownloadRow(d) { if (d.meta.kind == DownloadMeta.Kind.VIDEO) c.playback.openDownload(d) else open = d.meta.id }
        }
    }
}

@Composable
private fun DownloadRow(d: DownloadedVideo, onOpen: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    /** Another app gets the file; for an album, all its photos. */
    fun handOff(action: String) { scope.launch { handOff(context, c.downloads.pictures(d).ifEmpty { listOfNotNull(d.uri ?: d.file?.let(Uri::fromFile)) }, d.meta, action) } }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = d.complete, onClick = onOpen).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(168.dp).aspectRatio(16f / 9f).clip(ThumbShape).background(Color(0xFF111111))) {
            // The files themselves where they are pictures, so the list is complete without the site.
            val picture = when (d.meta.kind) {
                DownloadMeta.Kind.VIDEO -> thumbModel(d.meta.viewKey, d.meta.thumbnailUrl)
                DownloadMeta.Kind.ALBUM -> d.meta.cover ?: d.meta.thumbnailUrl
                DownloadMeta.Kind.PHOTO, DownloadMeta.Kind.GIF ->
                    if (d.complete && DownloadNames.type(d.meta.fileName.orEmpty()).startsWith("image/")) d.file ?: d.uri else thumbModel(d.meta.viewKey, d.meta.thumbnailUrl)
            }
            AsyncImage(picture, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            val photos = d.meta.photoIds.size.takeIf { it > 0 } ?: d.meta.photosDone
            val badge = when (d.meta.kind) {
                DownloadMeta.Kind.VIDEO -> d.meta.durationSeconds?.let { formatDuration(it.toLong()) }
                DownloadMeta.Kind.ALBUM -> photos.takeIf { it > 0 }?.toString()
                DownloadMeta.Kind.GIF -> stringResource(R.string.title_gif)
                DownloadMeta.Kind.PHOTO -> null
            }
            if (badge != null) Row(Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (d.meta.kind == DownloadMeta.Kind.ALBUM) Icon(Icons.Default.PhotoLibrary, null, Modifier.size(12.dp), tint = Color.White)
                Text(badge, color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(d.meta.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (d.complete) {
                val what = when (d.meta.kind) {
                    DownloadMeta.Kind.VIDEO -> if (d.meta.height > 0) "${d.meta.height}p" else "MP4"
                    DownloadMeta.Kind.ALBUM -> (d.meta.photosDone - d.meta.photosMissing).let { pluralStringResource(R.plurals.media_photos, it, it) }
                    DownloadMeta.Kind.PHOTO, DownloadMeta.Kind.GIF -> d.meta.fileName.orEmpty().substringAfterLast('.').uppercase()
                }
                val size = d.sizeBytes.takeIf { it > 0 }?.let { DownloadNotifications.size(context, it) }
                val missing = d.meta.photosMissing.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.media_photos_missing, it, it) }
                Text(listOfNotNull(what, size, if (d.file == null) stringResource(R.string.downloads_in_your_folder) else null, missing).inOneLine(),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (d.failed) {
                Text(d.meta.error?.let { stringResource(R.string.downloads_failed_reason, context.errorText(it)) } ?: stringResource(R.string.downloads_failed), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                val photosText = if (d.meta.photoIds.isEmpty()) null else DownloadNotifications.photosText(context, d.meta)
                val phase = when (d.meta.status) {
                    DownloadMeta.Status.PAUSED -> listOfNotNull(stringResource(R.string.downloads_paused), photosText).inOneLine()
                    DownloadMeta.Status.QUEUED -> stringResource(R.string.downloads_waiting)
                    DownloadMeta.Status.PROCESSING -> stringResource(R.string.downloads_metadata)
                    else -> photosText ?: d.progress?.let { stringResource(R.string.downloads_running_percent, (it * 100).toInt()) } ?: stringResource(R.string.downloads_running)
                }
                Text(phase, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val p = d.progress
                if (!d.paused) {
                    if (p != null && p > 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp), color = Accent)
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp), color = Accent)
                }
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (d.complete) {
                    val album = d.meta.kind == DownloadMeta.Kind.ALBUM
                    if (!album) DropdownMenuItem(text = { Text(stringResource(R.string.downloads_open_with)) }, onClick = { menu = false; handOff(Intent.ACTION_VIEW) })
                    DropdownMenuItem(text = { Text(stringResource(if (album) R.string.media_share_album else R.string.downloads_share_file)) }, onClick = { menu = false; handOff(Intent.ACTION_SEND) })
                }
                if (d.canRetry) DropdownMenuItem(text = { Text(stringResource(R.string.common_retry)) }, onClick = { menu = false; c.downloads.retry(d) })
                d.meta.id?.let { id ->
                    if (d.active && d.meta.status != DownloadMeta.Status.PROCESSING) DropdownMenuItem(text = { Text(stringResource(R.string.common_pause)) }, onClick = { menu = false; c.downloads.pause(id) })
                    if (d.paused) DropdownMenuItem(text = { Text(stringResource(R.string.common_resume)) }, onClick = { menu = false; c.downloads.resume(id) })
                    if (d.active || d.paused) DropdownMenuItem(text = { Text(stringResource(R.string.downloads_cancel)) }, onClick = { menu = false; c.downloads.cancel(id) })
                }
                DropdownMenuItem(text = { Text(stringResource(R.string.downloads_delete)) }, onClick = { menu = false; confirm = true })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.downloads_delete_title)) },
        text = { Text(d.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        confirmButton = { TextButton(onClick = { confirm = false; c.downloads.delete(d) }) { Text(stringResource(R.string.common_delete)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}
