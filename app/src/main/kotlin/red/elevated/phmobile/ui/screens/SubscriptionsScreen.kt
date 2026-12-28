package red.elevated.phmobile.ui.screens

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.VideoGrid

class SubscriptionsViewModel(app: Application) : SiteViewModel(app) {
    /** New videos from subscriptions, kept on the device once loaded. */
    val feed by lazy {
        savedVideos("subscriptions", perAccount = true) { page ->
            c.api.subscriptionFeed(page).also { list ->
                val account = c.accounts.active.value
                // These are seen now: no notification about them.
                if (page == 1 && account != null) red.elevated.phmobile.data.NewVideos.markSeen(context, account, list.items)
            }
        }
    }
}

/** "Bella-Rose" from `/model/bella-rose` until a real name is known. */
private fun nameFromPath(path: String): String =
    path.trimEnd('/').substringAfterLast('/').split('-', '_').filter { it.isNotEmpty() }
        .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

/**
 * The You page's Subscriptions: who the user follows (subscriptions made in the app, plus uploaders seen in the
 * feed) as a row of avatars, then the new videos from them (`/subscriptions`).
 */
@Composable
fun SubscriptionsScreen(settings: Settings, onOpen: (VideoSummary) -> Unit, onUploader: (path: String, name: String) -> Unit) {
    val c = LocalContext.current.container
    val vm: SubscriptionsViewModel = viewModel()
    val items = vm.feed.collectAsLazyPagingItems()
    val local by c.sync.state.collectAsState()
    val avatars by c.avatars.map.collectAsState()
    // Names from the feed's uploaders; everything the user subscribed to here, minus what they unsubscribed from.
    val fromFeed = items.itemSnapshotList.items.mapNotNull { it.uploader }.filter { it.path != null }.associateBy { it.path!! }
    val unsubscribed = local.subscriptions.filterValues { !it }.keys
    val paths = (local.subscriptions.filterValues { it }.keys + fromFeed.keys).filter { it !in unsubscribed && !it.startsWith("/users/") }.distinct()
    VideoGrid(items, settings, onOpen, header = {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text(if (paths.isEmpty()) stringResource(R.string.subscriptions_empty) else stringResource(R.string.subscriptions_count, paths.size),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
            if (paths.isNotEmpty()) LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(top = 10.dp)) {
                items(paths, key = { it }) { path ->
                    val name = fromFeed[path]?.name ?: nameFromPath(path)
                    val avatar = c.avatars.get(path).takeIf { avatars.isNotEmpty() }
                    if (avatar == null) LaunchedEffect(path) { c.avatars.want(path) }
                    Column(Modifier.width(72.dp).clickable { onUploader(path, name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        InitialAvatar(name, 56.dp, avatar)
                        Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            Text(stringResource(R.string.subscriptions_new), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp))
        }
    })
}
