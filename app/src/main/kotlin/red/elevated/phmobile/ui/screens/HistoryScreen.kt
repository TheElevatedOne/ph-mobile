package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.container
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.VideoRow
import red.elevated.phmobile.extractor.model.VideoSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Full watch history (local only), grouped by day like YouTube's history page, with remove and clear. */
@Composable
fun HistoryScreen(onOpen: (VideoSummary) -> Unit) {
    val c = LocalContext.current.container
    val history by c.library.history.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val groups = history.sortedByDescending { it.watchedAt }
        .groupBy { Instant.ofEpochMilli(it.watchedAt).atZone(zone).toLocalDate() }

    if (history.isEmpty()) { EmptyBox("Videos you watch show up here."); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${history.size} videos · stored on this device", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { confirmClear = true }) { Text("Clear all") }
            }
        }
        groups.forEach { (day, entries) ->
            item(key = "d$day") {
                val label = when (day) {
                    today -> "Today"
                    today.minusDays(1) -> "Yesterday"
                    else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEE, d MMM" else "d MMM yyyy"))
                }
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
            }
            items(entries, key = { "h" + it.video.viewKey }) { h ->
                VideoRow(h.video, onOpen, trailing = {
                    IconButton(onClick = {
                        c.library.remove(h.video.viewKey)
                        c.playback.undoable("Removed from history") { c.library.restore(h) }
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Close, "Remove from history")
                    }
                })
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("Clear watch history?") },
        text = { Text("This removes the history and resume positions stored in the app.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; c.library.clear() }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
    )
}
