package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.PendingAction
import red.elevated.phmobile.data.SyncQueue
import red.elevated.phmobile.data.SyncStatus
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.VideoRow
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.extractor.model.VideoSummary

/**
 * The changes made in the app that the site hasn't received yet (SyncQueue): what each one is, whether it is
 * waiting or kept in the app only, and controls to pause / resume syncing or keep single changes local.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PendingChangesScreen(onOpen: (VideoSummary) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val sync = context.container.sync
    val state by sync.state.collectAsState()
    val status by sync.status.collectAsState()
    val queued = state.pending.count { it.waits }
    var removingAll by remember { mutableStateOf(false) }
    if (removingAll) AlertDialog(
        onDismissRequest = { removingAll = false },
        title = { Text(stringResource(R.string.sync_remove_all_title)) },
        text = { Text(stringResource(R.string.sync_remove_all_text)) },
        confirmButton = { TextButton(onClick = { removingAll = false; sync.remove(state.pending) }) { Text(stringResource(R.string.sync_remove_all)) } },
        dismissButton = { TextButton(onClick = { removingAll = false }) { Text(stringResource(R.string.common_cancel)) } },
    )

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(
                Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    when {
                        state.paused -> stringResource(R.string.sync_paused)
                        state.pending.isEmpty() -> stringResource(R.string.sync_done)
                        queued == 0 -> stringResource(R.string.sync_nothing_to_send)
                        else -> pluralStringResource(R.plurals.library_pending_waiting, queued, queued)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    status?.text() ?: if (state.paused) stringResource(R.string.sync_status_stay)
                    else (SyncQueue.AUTO_PAUSE_SECONDS / 60).let { pluralStringResource(R.plurals.sync_about, it, it) },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(border = red.elevated.phmobile.ui.theme.accentBorder(), colors = red.elevated.phmobile.ui.theme.accentButtonColors(), onClick = { sync.syncNow() }, enabled = queued > 0 || state.paused) { Text(stringResource(R.string.sync_now)) }
                    if (!state.paused) OutlinedButton(onClick = { sync.pause() }) { Text(stringResource(R.string.common_pause)) }
                    if (queued > 0) TextButton(onClick = { sync.setAllLocalOnly() }) { Text(stringResource(R.string.sync_keep_all)) }
                    if (state.pending.isNotEmpty()) TextButton(onClick = { removingAll = true }) { Text(stringResource(R.string.sync_remove_all)) }
                }
            }
        }
        if (state.pending.isEmpty()) item { EmptyBox(stringResource(R.string.sync_empty)) }
        items(state.pending.asReversed(), key = { it.id }) { a ->
            Column(Modifier.padding(top = 6.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label(a), style = MaterialTheme.typography.labelLarge, color = if (a.localOnly) MaterialTheme.colorScheme.onSurfaceVariant else Accent)
                        Text(
                            when {
                                a.localOnly -> stringResource(R.string.sync_change_local)
                                a.failed -> stringResource(R.string.sync_change_refused, a.lastError?.let(context::errorText).orEmpty())
                                a.lastError != null -> stringResource(R.string.sync_change_failed, a.attempts, context.errorText(a.lastError))
                                state.paused -> stringResource(R.string.sync_change_paused)
                                else -> stringResource(R.string.sync_change_waiting)
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (a.failed) IconButton(onClick = { sync.retry(a.id) }) { Icon(Icons.Default.Refresh, stringResource(R.string.sync_change_again)) }
                    IconButton(onClick = { sync.setLocalOnly(a.id, !a.localOnly) }) {
                        if (a.localOnly) Icon(Icons.Default.CloudUpload, stringResource(R.string.sync_change_send))
                        else Icon(Icons.Default.CloudOff, stringResource(R.string.sync_change_keep))
                    }
                    IconButton(onClick = {
                        sync.remove(listOf(a))
                        context.container.playback.undoable(resources.getString(R.string.sync_change_removed)) { sync.putBack(a) }
                    }) { Icon(Icons.Default.Delete, stringResource(R.string.sync_change_remove)) }
                }
                VideoRow(a.video, onOpen)
            }
        }
    }
}

@Composable
private fun label(a: PendingAction): String = when (a.type) {
    PendingAction.Type.FAV_ADD -> stringResource(R.string.sync_action_favorite)
    PendingAction.Type.FAV_REMOVE -> stringResource(R.string.card_favorites_remove)
    PendingAction.Type.WATCH_LATER_ADD -> stringResource(R.string.card_watch_later_save)
    PendingAction.Type.WATCH_LATER_REMOVE -> stringResource(R.string.card_watch_later_remove)
    PendingAction.Type.LIKE -> stringResource(R.string.common_like)
    PendingAction.Type.DISLIKE -> stringResource(R.string.common_dislike)
    PendingAction.Type.UNLIKE -> stringResource(R.string.sync_action_unlike)
    PendingAction.Type.PLAYLIST_ADD -> a.playlist?.let { stringResource(R.string.sync_action_playlist_add_to, it) } ?: stringResource(R.string.sync_action_playlist)
    PendingAction.Type.PLAYLIST_REMOVE -> a.playlist?.let { stringResource(R.string.sync_action_playlist_remove_from, it) } ?: stringResource(R.string.playlist_remove)
    PendingAction.Type.SUBSCRIBE -> a.video.uploader?.let { stringResource(R.string.sync_action_subscribe, it.name) } ?: stringResource(R.string.sync_action_subscribe_channel)
    PendingAction.Type.UNSUBSCRIBE -> a.video.uploader?.let { stringResource(R.string.sync_action_unsubscribe, it.name) } ?: stringResource(R.string.sync_action_unsubscribe_channel)
}

/** The queue's state in words, here and on the You page. */
@Composable
internal fun SyncStatus.text(): String = when (this) {
    is SyncStatus.Paused -> when {
        byUser -> stringResource(R.string.sync_status_paused_by_you)
        minutes != null -> stringResource(R.string.sync_status_paused_by_site, minutes)
        else -> stringResource(R.string.sync_status_paused)
    }
    is SyncStatus.Syncing -> pluralStringResource(R.plurals.sync_status_syncing, queued, queued)
    is SyncStatus.Waiting -> pluralStringResource(R.plurals.sync_status_waiting, queued, seconds, queued)
    is SyncStatus.Private -> pluralStringResource(R.plurals.sync_status_private, queued, queued)
    is SyncStatus.Offline -> pluralStringResource(R.plurals.sync_status_offline, queued, queued)
    is SyncStatus.SignedOut -> pluralStringResource(R.plurals.sync_status_signed_out, queued, queued)
    is SyncStatus.SessionExpired -> pluralStringResource(R.plurals.sync_status_expired, queued, queued)
}

/** Says once which waiting changes had to be dropped because their playlist or video is no longer on the site. */
@Composable
internal fun GoneChanges() {
    val c = LocalContext.current.container
    val state by c.sync.state.collectAsState()
    val gone = state.gone
    val text = when {
        gone.isEmpty() -> return
        gone.size > 1 -> pluralStringResource(R.plurals.sync_gone_several, gone.size, gone.size)
        gone[0].playlistId != null -> gone[0].playlist?.let { stringResource(R.string.sync_gone_playlist_named, it, gone[0].video.title) }
            ?: stringResource(R.string.sync_gone_playlist, gone[0].video.title)
        else -> stringResource(R.string.sync_gone_video, gone[0].video.title)
    }
    LaunchedEffect(gone) { c.playback.message(text); c.sync.goneSeen() }
}
