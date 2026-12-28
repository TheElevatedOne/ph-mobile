package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.theme.ThumbShape

/** Full "Playlists" page (YouTube's "View all"): system lists first, then the user's playlists as rows. */
@Composable
fun PlaylistsScreen(onPlaylist: (id: Long, title: String) -> Unit, onList: (ListKind) -> Unit) {
    val vm: PlaylistsViewModel = viewModel()
    val state by vm.state.collectAsState()
    val local by LocalContext.current.container.sync.state.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        // Covers come from the local mirrors, as on the You page.
        item {
            PlaylistRow(stringResource(R.string.title_watch_later), stringResource(R.string.playlist_private), local.watchLater.firstOrNull()?.thumbnailUrl, Icons.Default.WatchLater,
                local.watchLater.size.takeIf { it > 0 }) { onList(ListKind.WATCH_LATER) }
        }
        item { PlaylistRow(stringResource(R.string.title_favorites), stringResource(R.string.playlist_private), local.favourites.firstOrNull()?.thumbnailUrl, Icons.Default.Favorite, null) { onList(ListKind.FAVORITES) } }
        item { PlaylistRow(stringResource(R.string.title_liked), stringResource(R.string.playlist_private), local.liked.firstOrNull()?.thumbnailUrl, Icons.Default.ThumbUp, null) { onList(ListKind.LIKED) } }
        when {
            state.loading -> item { LoadingBox() }
            state.error != null -> item { ErrorBox(state.error!!) { vm.load() } }
            else -> items(state.data.orEmpty(), key = { it.id }) { p ->
                PlaylistRow(p.title, stringResource(if (p.isPrivate) R.string.playlist_private_playlist else R.string.playlist_public_playlist), p.thumbnailUrl, null, p.videoCount) { onPlaylist(p.id, p.title) }
            }
        }
    }
}

@Composable
private fun PlaylistRow(title: String, subtitle: String, cover: String?, icon: ImageVector?, count: Int?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(160.dp)) {
            // stacked-edge hint like YouTube's playlist thumbnails
            Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(4.dp)
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
            Box(Modifier.fillMaxWidth().height(90.dp).clip(ThumbShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(32.dp))
                if (count != null) Row(
                    Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistPlay, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(" $count", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.playlist_view_full), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }
}
