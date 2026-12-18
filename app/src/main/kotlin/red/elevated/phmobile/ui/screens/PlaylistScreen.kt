package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.ui.components.VideoGrid
import red.elevated.phmobile.ui.components.errorMessage
import red.elevated.phmobile.ui.theme.ThumbShape
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Playlist detail, laid out like the current YouTube app: blurred cover backdrop, big cover, title,
 * Play all + edit actions, then compact rows with a ⋮ menu. Rename / delete / remove use the desktop
 * playlist page's own endpoints (the site's mobile UI has no editing).
 */
@Composable
fun PlaylistScreen(id: Long, initialTitle: String, settings: Settings, onOpen: (VideoSummary) -> Unit, publicPlaylist: Boolean = false, onDeleted: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val vm: VideoListViewModel = viewModel(key = "PLAYLIST:$id")
    val items = vm.playlist(id).collectAsLazyPagingItems()
    var title by remember { mutableStateOf(initialTitle) }
    var renaming by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(setOf<String>()) }
    val local by c.sync.state.collectAsState()
    val pendingRemoved = local.pending.filter { it.type == red.elevated.phmobile.data.PendingAction.Type.PLAYLIST_REMOVE && it.playlistId == id }
        .map { it.video.viewKey }.toSet()
    var deleting by remember { mutableStateOf(false) }

    fun run(done: String, block: suspend () -> Unit, after: () -> Unit = {}) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { block() } }
                .onSuccess { c.playback.message(done); after() }
                .onFailure { c.playback.message(errorMessage(it)) }
        }
    }

    // Rows and "Play all" play through the loaded playlist in order (autoplay / Next follow it).
    // Start with what is loaded, then fetch the remaining pages (max 10) and extend the queue.
    fun play(v: VideoSummary?, shuffle: Boolean) {
        val loaded = items.itemSnapshotList.items.let { if (shuffle) it.shuffled() else it }
        c.playback.playQueue(loaded, v, title)
        if (shuffle) return // a shuffled queue keeps the loaded items only
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val all = mutableListOf<VideoSummary>()
                    var page: Int? = 1
                    while (page != null && page <= 10) {
                        val p = c.api.playlistVideos(id, page)
                        all += p.items
                        page = p.nextPage
                    }
                    all.distinctBy { it.viewKey }
                }
            }.onSuccess { c.playback.extendQueue(title, it) }
        }
    }
    val playFrom: (VideoSummary?) -> Unit = { v -> play(v, shuffle = false) }
    VideoGrid(
        items, settings, { v -> playFrom(v) }, compact = true,
        hidden = hidden + pendingRemoved,
        header = {
            val cover = items.itemSnapshotList.items.firstOrNull()?.thumbnailUrl
            Box(Modifier.fillMaxWidth()) {
                if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().blur(40.dp))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x99000000), MaterialTheme.colorScheme.background))))
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(ThumbShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
                    Text("Playlist · ${items.itemCount}${if (items.loadState.append.endOfPaginationReached) "" else "+"} videos", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // Someone else's playlist: like / dislike / favorite it.
                    if (publicPlaylist) PlaylistActions(id, title)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { playFrom(null) },
                            enabled = items.itemCount > 0,
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.PlayArrow, null)
                            Text("Play all", fontWeight = FontWeight.SemiBold)
                        }
                        FilledTonalIconButton(onClick = { play(null, shuffle = true) }, enabled = items.itemCount > 0, shape = CircleShape) {
                            Icon(Icons.Default.Shuffle, "Shuffle")
                        }
                        if (!publicPlaylist) FilledTonalIconButton(onClick = { renaming = true }, shape = CircleShape) { Icon(Icons.Default.Edit, "Rename") }
                        if (!publicPlaylist) FilledTonalIconButton(onClick = { deleting = true }, shape = CircleShape) { Icon(Icons.Default.Delete, "Delete playlist") }
                    }
                }
            }
        },
        rowTrailing = { v ->
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Remove from playlist") },
                        enabled = v.id != null,
                        onClick = {
                            menu = false
                            // Local-first: hidden at once, removal queued for the site; Undo queues the re-add.
                            c.sync.removeFromPlaylist(v, id)
                            hidden = hidden + v.viewKey
                            c.playback.undoable("Removed from playlist") {
                                withContext(Dispatchers.Main) { c.sync.addToPlaylist(v, id); hidden = hidden - v.viewKey }
                            }
                        },
                    )
                }
            }
        },
    )

    if (renaming) {
        var text by remember { mutableStateOf(title) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename playlist") },
            text = { OutlinedTextField(text, { text = it.take(35) }, singleLine = true, label = { Text("Title") }) },
            confirmButton = {
                TextButton(enabled = text.trim().length >= 3 && text.none { it == '<' || it == '>' }, onClick = {
                    renaming = false
                    val t = text.trim()
                    run("Playlist renamed", { c.api.renamePlaylist(id, t) }) { title = t }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete playlist?") },
            text = { Text("\"$title\" will be deleted from your account.") },
            confirmButton = { TextButton(onClick = { deleting = false; run("Playlist deleted", { c.api.deletePlaylist(id) }, onDeleted) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}
