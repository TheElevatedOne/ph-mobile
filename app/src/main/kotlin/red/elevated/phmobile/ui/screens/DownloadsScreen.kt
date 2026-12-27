package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.content.Intent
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
import red.elevated.phmobile.data.DownloadedVideo
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.ui.theme.ThumbShape
import kotlinx.coroutines.delay

/** Offline videos, YouTube's "Downloads" page: total size, rows with quality/size, ⋮ delete. */
@Composable
fun DownloadsScreen() {
    val c = LocalContext.current.container
    val downloads by c.downloads.items.collectAsState()
    // Refresh while something is still downloading so finished files flip to playable.
    LaunchedEffect(downloads.any { it.active }) {
        c.downloads.refresh()
        while (c.downloads.items.value.any { it.active }) { delay(2000); c.downloads.refresh() }
    }
    if (downloads.isEmpty()) { EmptyBox(stringResource(R.string.downloads_empty)); return }
    val totalMb = downloads.filter { it.complete }.sumOf { it.sizeBytes } / (1024 * 1024)
    val settings by c.settings.settings.collectAsState(initial = red.elevated.phmobile.data.Settings())
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(pluralStringResource(R.plurals.downloads_summary, downloads.size, downloads.size, stringResource(R.string.size_mb, totalMb.toString()),
                red.elevated.phmobile.ui.components.folderLabel(LocalContext.current, settings.downloadDir)), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        items(downloads, key = { "dl" + (it.sidecar?.name ?: it.meta.viewKey) }) { d -> DownloadRow(d) }
    }
}

@Composable
private fun DownloadRow(d: DownloadedVideo) {
    val context = LocalContext.current
    val c = context.container
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = d.complete) { c.playback.openDownload(d) }.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(168.dp).aspectRatio(16f / 9f).clip(ThumbShape).background(Color(0xFF111111))) {
            AsyncImage(red.elevated.phmobile.ui.components.thumbModel(d.meta.viewKey, d.meta.thumbnailUrl), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            d.meta.durationSeconds?.let {
                Text(formatDuration(it.toLong()), color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(d.meta.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (d.complete) {
                val place = if (d.file != null) stringResource(R.string.size_mb, (d.sizeBytes / (1024 * 1024)).toString()) else stringResource(R.string.downloads_in_your_folder)
                Text((if (d.meta.height > 0) "${d.meta.height}p" else "MP4") + " · " + place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (d.failed) {
                Text(d.meta.error?.let { stringResource(R.string.downloads_failed_reason, context.errorText(it)) } ?: stringResource(R.string.downloads_failed), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                val phase = when (d.meta.status) {
                    red.elevated.phmobile.data.DownloadMeta.Status.PAUSED -> stringResource(R.string.downloads_paused)
                    red.elevated.phmobile.data.DownloadMeta.Status.QUEUED -> stringResource(R.string.downloads_waiting)
                    red.elevated.phmobile.data.DownloadMeta.Status.PROCESSING -> stringResource(R.string.downloads_metadata)
                    else -> d.progress?.let { stringResource(R.string.downloads_running_percent, (it * 100).toInt()) } ?: stringResource(R.string.downloads_running)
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
                    DropdownMenuItem(text = { Text(stringResource(R.string.downloads_open_with)) }, onClick = { menu = false; handOff(context, d, Intent.ACTION_VIEW) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.downloads_share_file)) }, onClick = { menu = false; handOff(context, d, Intent.ACTION_SEND) })
                }
                if (d.failed && d.meta.detail != null) DropdownMenuItem(text = { Text(stringResource(R.string.common_retry)) }, onClick = { menu = false; c.downloads.retry(d) })
                d.meta.id?.let { id ->
                    if (d.active && d.meta.status != red.elevated.phmobile.data.DownloadMeta.Status.PROCESSING) DropdownMenuItem(text = { Text(stringResource(R.string.common_pause)) }, onClick = { menu = false; c.downloads.pause(id) })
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

/** Gives another app read access to one downloaded file via the FileProvider (no storage permission needed). */
private fun handOff(context: android.content.Context, d: DownloadedVideo, action: String) {
    val uri = d.uri ?: androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", d.file ?: return)
    val intent = Intent(action).apply {
        if (action == Intent.ACTION_SEND) { type = "video/mp4"; putExtra(Intent.EXTRA_STREAM, uri); putExtra(Intent.EXTRA_SUBJECT, d.meta.title) }
        else setDataAndType(uri, "video/mp4")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
