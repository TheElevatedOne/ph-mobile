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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import red.elevated.phmobile.container
import red.elevated.phmobile.data.DownloadedVideo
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
    if (downloads.isEmpty()) { EmptyBox("Use \"Download\" on a video to keep it offline."); return }
    val totalMb = downloads.filter { it.complete }.sumOf { it.sizeBytes } / (1024 * 1024)
    val settings by c.settings.settings.collectAsState(initial = red.elevated.phmobile.data.Settings())
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text("${downloads.size} videos · $totalMb MB in app storage · new downloads go to: ${red.elevated.phmobile.ui.components.folderLabel(LocalContext.current, settings.downloadDir)}", style = MaterialTheme.typography.bodySmall,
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
                Text((if (d.meta.height > 0) "${d.meta.height}p" else "MP4") + (if (d.file != null) " · ${d.sizeBytes / (1024 * 1024)} MB" else " · in your folder"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (d.failed) {
                Text("Download failed" + (d.meta.error?.let { ": $it" } ?: ""), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
            } else {
                val phase = when (d.meta.status) {
                    red.elevated.phmobile.data.DownloadMeta.Status.PAUSED -> "Paused"
                    red.elevated.phmobile.data.DownloadMeta.Status.QUEUED -> "Waiting…"
                    red.elevated.phmobile.data.DownloadMeta.Status.PROCESSING -> "Writing metadata…"
                    else -> "Downloading" + (d.progress?.let { " ${(it * 100).toInt()}%" } ?: "…")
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
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (d.complete) {
                    DropdownMenuItem(text = { Text("Open with…") }, onClick = { menu = false; handOff(context, d, Intent.ACTION_VIEW) })
                    DropdownMenuItem(text = { Text("Share file") }, onClick = { menu = false; handOff(context, d, Intent.ACTION_SEND) })
                }
                if (d.failed && d.meta.detail != null) DropdownMenuItem(text = { Text("Retry") }, onClick = { menu = false; c.downloads.retry(d) })
                d.meta.id?.let { id ->
                    if (d.active && d.meta.status != red.elevated.phmobile.data.DownloadMeta.Status.PROCESSING) DropdownMenuItem(text = { Text("Pause") }, onClick = { menu = false; c.downloads.pause(id) })
                    if (d.paused) DropdownMenuItem(text = { Text("Resume") }, onClick = { menu = false; c.downloads.resume(id) })
                    if (d.active || d.paused) DropdownMenuItem(text = { Text("Cancel download") }, onClick = { menu = false; c.downloads.cancel(id) })
                }
                DropdownMenuItem(text = { Text("Delete from downloads") }, onClick = { menu = false; confirm = true })
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete download?") },
        text = { Text(d.meta.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        confirmButton = { TextButton(onClick = { confirm = false; c.downloads.delete(d) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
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
