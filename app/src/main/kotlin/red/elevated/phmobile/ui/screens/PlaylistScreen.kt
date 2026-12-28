package red.elevated.phmobile.ui.screens

import androidx.compose.material.icons.filled.Share
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.components.sharePage
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.paging.LoadState
import kotlinx.coroutines.CancellationException
import red.elevated.phmobile.extractor.model.CommentOn
import red.elevated.phmobile.extractor.model.PlaylistDetail
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.MediaComments
import red.elevated.phmobile.ui.components.PlaylistDraft
import red.elevated.phmobile.ui.components.PlaylistFields
import red.elevated.phmobile.ui.components.viewsText
import red.elevated.phmobile.ui.theme.Accent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.MaterialTheme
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
    var editing by remember { mutableStateOf(false) }
    var emptying by remember { mutableStateOf<Boolean?>(null) } // true: only the watched videos
    var detail by remember(id) { mutableStateOf<PlaylistDetail?>(null) }
    val nav = LocalAppNav.current
    // The playlist's page brings its first videos and its details, so this waits for them instead of loading the page twice.
    val listed = items.loadState.refresh !is LoadState.Loading
    LaunchedEffect(id, listed) {
        if (!listed) return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { c.api.playlistDetail(id) } }.onSuccess { d -> detail = d; d.title?.let { title = it } }
            .onFailure { if (it is CancellationException) throw it; c.report(it) }
    }
    val own = detail?.isOwn ?: !publicPlaylist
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
                    detail?.let { d -> About(d, onOwner = { d.owner?.let(nav::uploader) }, onTag = nav.search) }
                    // Someone else's playlist: like / dislike / favorite it.
                    if (!own) PlaylistActions(id, title)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { playFrom(null) },
                            enabled = items.itemCount > 0,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.PlayArrow, null)
                            Text(stringResource(R.string.playlist_play_all), fontWeight = FontWeight.SemiBold)
                        }
                        FilledTonalIconButton(onClick = { play(null, shuffle = true) }, enabled = items.itemCount > 0, shape = CircleShape) {
                            Icon(Icons.Default.Shuffle, stringResource(R.string.playlist_shuffle))
                        }
                    }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // The site has neither comments nor visitors on private playlists.
                        if (detail?.isPrivate == false) {
                            MediaComments(CommentOn.PLAYLIST, id) { open ->
                                FilledTonalIconButton(onClick = open, shape = CircleShape) { Icon(Icons.AutoMirrored.Outlined.Comment, stringResource(R.string.common_comments)) }
                            }
                            FilledTonalIconButton(onClick = { sharePage(context, "/playlist/$id", title) }, shape = CircleShape) { Icon(Icons.Default.Share, stringResource(R.string.common_share)) }
                        }
                        if (own) {
                            FilledTonalIconButton(onClick = { editing = true }, enabled = detail != null, shape = CircleShape) { Icon(Icons.Default.Edit, stringResource(R.string.playlist_edit)) }
                            Box {
                                var menu by remember { mutableStateOf(false) }
                                FilledTonalIconButton(onClick = { menu = true }, shape = CircleShape) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    if (items.itemCount > 0) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.playlist_remove_watched)) }, onClick = { menu = false; emptying = true })
                                        DropdownMenuItem(text = { Text(stringResource(R.string.playlist_remove_all)) }, onClick = { menu = false; emptying = false })
                                    }
                                    DropdownMenuItem(text = { Text(stringResource(R.string.playlist_delete)) }, onClick = { menu = false; deleting = true })
                                }
                            }
                        }
                    }
                }
            }
        },
        rowTrailing = { v ->
            if (!own || v.id == null) RowMenu(v, null, null)
            else RowMenu(v, stringResource(R.string.playlist_remove)) {
                if (!c.mayChange()) return@RowMenu
                // Local-first: hidden at once, removal queued for the site; Undo queues the re-add.
                c.sync.removeFromPlaylist(v, id, title)
                hidden = hidden + v.viewKey
                c.playback.undoable(resources.getString(R.string.playlist_removed)) {
                    withContext(Dispatchers.Main) { c.sync.addToPlaylist(v, id, title); hidden = hidden - v.viewKey }
                }
            }
        },
    )

    detail?.takeIf { editing }?.let { d ->
        val draft = rememberSaveable(saver = PlaylistDraft.Saver) { PlaylistDraft(title, d.tags.joinToString(", "), d.description.orEmpty(), d.isPrivate) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.playlist_edit)) },
            text = { PlaylistFields(draft) },
            confirmButton = {
                TextButton(enabled = draft.valid, onClick = {
                    if (!c.mayChange()) return@TextButton
                    editing = false
                    val t = draft.title.trim()
                    run(resources.getString(R.string.playlist_edited), { c.api.editPlaylist(id, t, draft.tagList, draft.description, draft.private) }) {
                        title = t
                        detail = d.copy(title = t, tags = draft.tagList, description = draft.description.trim().ifEmpty { null }, isPrivate = draft.private)
                    }
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    emptying?.let { watched ->
        AlertDialog(
            onDismissRequest = { emptying = null },
            title = { Text(stringResource(if (watched) R.string.playlist_remove_watched_title else R.string.playlist_remove_all_title)) },
            text = { Text(stringResource(if (watched) R.string.playlist_remove_watched_text else R.string.playlist_remove_all_text, title)) },
            confirmButton = {
                TextButton(onClick = {
                    emptying = null
                    if (!c.mayChange()) return@TextButton
                    run(resources.getString(R.string.playlist_emptied), { c.api.emptyPlaylist(id, watched) }) { items.refresh() }
                }) { Text(stringResource(R.string.common_remove)) }
            },
            dismissButton = { TextButton(onClick = { emptying = null }) { Text(stringResource(R.string.common_cancel)) } },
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

/** Who made the playlist, how it is liked, what it is about, and its tags. */
@Composable
private fun About(d: PlaylistDetail, onOwner: () -> Unit, onTag: (String) -> Unit) {
    val stats = listOfNotNull(d.views?.let { viewsText(it) }, d.ratingPercent?.let { stringResource(R.string.common_liked, it) }).inOneLine()
    if (stats.isNotEmpty()) Text(stats, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    d.owner?.takeUnless { d.isOwn }?.let { o ->
        Text(stringResource(R.string.playlist_by, o.name), style = MaterialTheme.typography.bodyMedium, color = Accent,
            modifier = Modifier.clickable(role = Role.Button, onClick = onOwner).padding(vertical = 6.dp))
    }
    d.description?.let {
        var whole by rememberSaveable { mutableStateOf(false) }
        Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = if (whole) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { whole = !whole }.padding(vertical = 4.dp))
    }
    TagChips(d.tags.map { it to it }, onTag, inset = 0.dp)
}
