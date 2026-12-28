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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import coil3.compose.AsyncImage
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.ui.components.VideoGrid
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
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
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
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { block() } }
                .onSuccess { c.playback.message(done); after() }
                .onFailure { c.playback.message(context.errorText(it)) }
        }
    }

    // Rows and "Play all" play through the playlist in order (autoplay / Next follow it): start with what is loaded,
    // then add the rest of the playlist, which the site gives in one answer.
    fun play(v: VideoSummary?, shuffle: Boolean) {
        val loaded = items.itemSnapshotList.items.let { if (shuffle) it.shuffled() else it }
        c.playback.playQueue(loaded, v, title)
        if (items.loadState.append.endOfPaginationReached) return
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { c.api.playlistQueue(id) } }.onSuccess { all ->
                // The loaded cards also know the uploader and the views.
                val cards = loaded.associateBy { it.viewKey }
                c.playback.extendQueue(title, if (shuffle) loaded + all.filter { it.viewKey !in cards }.shuffled() else all.map { cards[it.viewKey] ?: it })
            }.onFailure { c.report(it) }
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
                    Text(pluralStringResource(R.plurals.playlist_count, items.itemCount, "${items.itemCount}${if (items.loadState.append.endOfPaginationReached) "" else "+"}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                            Text(stringResource(R.string.playlist_play_all), fontWeight = FontWeight.SemiBold)
                        }
                        FilledTonalIconButton(onClick = { play(null, shuffle = true) }, enabled = items.itemCount > 0, shape = CircleShape) {
                            Icon(Icons.Default.Shuffle, stringResource(R.string.playlist_shuffle))
                        }
                        if (!publicPlaylist) FilledTonalIconButton(onClick = { renaming = true }, shape = CircleShape) { Icon(Icons.Default.Edit, stringResource(R.string.playlist_rename)) }
                        if (!publicPlaylist) FilledTonalIconButton(onClick = { deleting = true }, shape = CircleShape) { Icon(Icons.Default.Delete, stringResource(R.string.playlist_delete)) }
                    }
                }
            }
        },
        rowTrailing = { v ->
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.playlist_remove)) },
                        enabled = v.id != null,
                        onClick = {
                            menu = false
                            if (!c.mayChange()) return@DropdownMenuItem
                            // Local-first: hidden at once, removal queued for the site; Undo queues the re-add.
                            c.sync.removeFromPlaylist(v, id, title)
                            hidden = hidden + v.viewKey
                            c.playback.undoable(resources.getString(R.string.playlist_removed)) {
                                withContext(Dispatchers.Main) { c.sync.addToPlaylist(v, id, title); hidden = hidden - v.viewKey }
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
            title = { Text(stringResource(R.string.playlist_rename_title)) },
            text = { OutlinedTextField(text, { text = it.take(35) }, singleLine = true, label = { Text(stringResource(R.string.playlist_title)) }) },
            confirmButton = {
                TextButton(enabled = text.trim().length >= 3 && text.none { it == '<' || it == '>' }, onClick = {
                    renaming = false
                    val t = text.trim()
                    run(resources.getString(R.string.playlist_renamed), { c.api.renamePlaylist(id, t) }) { title = t }
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.playlist_delete_title)) },
            text = { Text(stringResource(R.string.playlist_delete_text, title)) },
            confirmButton = { TextButton(onClick = { deleting = false; run(resources.getString(R.string.playlist_deleted), { c.api.deletePlaylist(id); c.sync.forgetPlaylist(id) }, onDeleted) }) { Text(stringResource(R.string.common_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}
