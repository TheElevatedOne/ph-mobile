package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.ui.components.TextAndActions
import red.elevated.phmobile.ui.components.VideoGrid
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.VideoRow
import red.elevated.phmobile.extractor.model.VideoSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import android.icu.text.DateFormat
import kotlinx.coroutines.CancellationException
import red.elevated.phmobile.data.errorText


/** Watch history: what was played in the app (kept on this device), and the account's own history on the site. */
@Composable
fun HistoryScreen(settings: Settings, onOpen: (VideoSummary) -> Unit) {
    var site by rememberSaveable { mutableStateOf(false) }
    val account = LocalContext.current.container.accounts.active.collectAsState().value
    /** What was removed from the site's history here: the pages loaded before still have it. */
    val removed = rememberSaveable(account) { mutableStateOf(emptySet<String>()) }
    Column(Modifier.fillMaxSize()) {
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to stringResource(R.string.history_device), true to stringResource(R.string.history_site)).forEach { (s, label) ->
                FilterChip(selected = site == s, onClick = { site = s }, label = { Text(label) }, shape = CircleShape, border = null,
                    colors = red.elevated.phmobile.ui.theme.tabChipColors())
            }
        }
        Box(Modifier.weight(1f)) { if (site) SiteHistory(settings, removed, onOpen) else DeviceHistory(onOpen) }
    }
}

/** `/users/<me>/videos/recent`: everything watched with this account, in the browser too. */
@Composable
private fun SiteHistory(settings: Settings, removed: MutableState<Set<String>>, onOpen: (VideoSummary) -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val resources = LocalResources.current
    val user = c.accounts.active.collectAsState().value
    if (user == null) { EmptyBox(stringResource(R.string.history_signed_out)); return }
    var search by rememberSaveable(user) { mutableStateOf("") }
    val vm: VideoListViewModel = viewModel(key = "site_history:$user:$search")
    var gone by removed
    /** The site has no way back, so it is only said once it is done. */
    fun forget(v: VideoSummary) {
        if (!c.mayChange()) return
        gone += v.viewKey
        c.userAction {
            try {
                c.api.forgetWatched(v.viewKey)
                c.playback.message(resources.getString(R.string.history_removed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                gone -= v.viewKey
                c.report(e)
                c.playback.message(context.errorText(e))
            }
        }
    }
    VideoGrid(vm.watched(user, search).collectAsLazyPagingItems(), settings, onOpen, compact = true, hidden = gone,
        header = { DirectorySearch(search, R.string.search_hint) { search = it } },
        rowTrailing = { v -> RowMenu(v, stringResource(R.string.history_remove)) { forget(v) } })
}

/** Local history, grouped by day like YouTube's history page, with remove and clear. */
@Composable
private fun DeviceHistory(onOpen: (VideoSummary) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val history by c.library.history.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val groups = history.sortedByDescending { it.watchedAt }
        .groupBy { Instant.ofEpochMilli(it.watchedAt).atZone(zone).toLocalDate() }

    if (history.isEmpty()) { EmptyBox(stringResource(R.string.history_empty)); return }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TextAndActions(Modifier.padding(start = 16.dp, end = 8.dp), actions = {
                TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.history_clear_all)) }
            }) {
                Text(pluralStringResource(R.plurals.history_count, history.size, history.size), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        groups.forEach { (day, entries) ->
            item(key = "d$day") {
                val label = when (day) {
                    today -> stringResource(R.string.period_today)
                    today.minusDays(1) -> stringResource(R.string.history_yesterday)
                    // Weekday, day, month (and the year of older ones) in the order of the app's language.
                    else -> DateFormat.getInstanceForSkeleton(if (day.year == today.year) "EEEdMMM" else "dMMMyyyy", AppLanguages.locale)
                        .format(Date.from(day.atStartOfDay(zone).toInstant()))
                }
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
            }
            items(entries, key = { "h" + it.video.viewKey }) { h ->
                VideoRow(h.video, onOpen, trailing = {
                    IconButton(onClick = {
                        c.library.remove(h.video.viewKey)
                        c.playback.undoable(resources.getString(R.string.history_removed)) { c.library.restore(h) }
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.Close, stringResource(R.string.history_remove))
                    }
                })
            }
        }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.history_clear_title)) },
        text = { Text(stringResource(R.string.history_clear_text)) },
        confirmButton = { TextButton(onClick = { confirmClear = false; c.library.clear() }) { Text(stringResource(R.string.common_clear)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}
