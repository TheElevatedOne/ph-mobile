package red.elevated.phmobile.ui.screens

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
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.container
import red.elevated.phmobile.data.PendingAction
import red.elevated.phmobile.data.SyncQueue
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.VideoRow
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.extractor.model.VideoSummary

/**
 * The changes made in the app that the site hasn't received yet (SyncQueue): what each one is, whether it is
 * waiting or kept in the app only, and controls to pause / resume syncing or keep single changes local.
 */
@Composable
fun PendingChangesScreen(onOpen: (VideoSummary) -> Unit) {
    val sync = LocalContext.current.container.sync
    val state by sync.state.collectAsState()
    val status by sync.status.collectAsState()
    val queued = state.pending.count { !it.localOnly }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(
                Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    when {
                        state.paused -> "Sync paused"
                        state.pending.isEmpty() -> "Everything is in sync"
                        queued == 0 -> "Nothing to send"
                        else -> "$queued change(s) waiting to sync"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    status ?: if (state.paused) "Changes stay in the app until you tap Sync now."
                    else "Changes apply in the app at once and are sent to the site in the background. " +
                        "If the site asks to wait more than ${SyncQueue.AUTO_PAUSE_SECONDS / 60} minutes, syncing pauses until you resume it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(border = red.elevated.phmobile.ui.theme.accentBorder(), colors = red.elevated.phmobile.ui.theme.accentButtonColors(), onClick = { sync.syncNow() }, enabled = queued > 0 || state.paused) { Text("Sync now") }
                    if (!state.paused) OutlinedButton(onClick = { sync.pause() }) { Text("Pause") }
                    if (queued > 0) TextButton(onClick = { sync.setAllLocalOnly() }) { Text("Keep all in app") }
                }
            }
        }
        if (state.pending.isEmpty()) item { EmptyBox("No changes waiting. Likes, favorites, Watch later, playlist and subscription changes show up here until the site has them.") }
        items(state.pending.asReversed(), key = { it.id }) { a ->
            Column(Modifier.padding(top = 6.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(label(a), style = MaterialTheme.typography.labelLarge, color = if (a.localOnly) MaterialTheme.colorScheme.onSurfaceVariant else Accent)
                        Text(
                            when {
                                a.localOnly -> "Kept in the app only, not sent to the site"
                                a.lastError != null -> "Failed ${a.attempts}× (${a.lastError}), retrying"
                                state.paused -> "Waiting (sync paused)"
                                else -> "Waiting to sync"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { sync.setLocalOnly(a.id, !a.localOnly) }) {
                        if (a.localOnly) Icon(Icons.Default.CloudUpload, "Sync this change")
                        else Icon(Icons.Default.CloudOff, "Keep in the app only")
                    }
                }
                VideoRow(a.video, onOpen)
            }
        }
    }
}

private fun label(a: PendingAction): String = when (a.type) {
    PendingAction.Type.FAV_ADD -> "Add to Favorites"
    PendingAction.Type.FAV_REMOVE -> "Remove from Favorites"
    PendingAction.Type.WATCH_LATER_ADD -> "Save to Watch later"
    PendingAction.Type.WATCH_LATER_REMOVE -> "Remove from Watch later"
    PendingAction.Type.LIKE -> "Like"
    PendingAction.Type.DISLIKE -> "Dislike"
    PendingAction.Type.UNLIKE -> "Remove like"
    PendingAction.Type.PLAYLIST_ADD -> "Add to playlist"
    PendingAction.Type.PLAYLIST_REMOVE -> "Remove from playlist"
    PendingAction.Type.SUBSCRIBE -> "Subscribe to ${a.video.uploader?.name ?: "channel"}"
    PendingAction.Type.UNSUBSCRIBE -> "Unsubscribe from ${a.video.uploader?.name ?: "channel"}"
}
