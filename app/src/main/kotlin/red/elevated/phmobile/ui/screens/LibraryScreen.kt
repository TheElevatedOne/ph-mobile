package red.elevated.phmobile.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import red.elevated.phmobile.R
import red.elevated.phmobile.ui.components.NameText
import red.elevated.phmobile.ui.components.TextAndActions
import red.elevated.phmobile.ui.theme.ThumbShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.GifBox
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.ui.components.AccountPicture
import red.elevated.phmobile.ui.components.AccountPictureSheet
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.PrivateModeSwitch
import red.elevated.phmobile.ui.components.LeftToRight
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.extractor.model.VideoSummary

/** YouTube's "You" page: account, history row, library lists, playlists, downloads. */
@Composable
fun LibraryScreen(
    settings: Settings,
    onOpen: (VideoSummary) -> Unit,
    onPlaylist: (id: Long, title: String) -> Unit,
    onList: (ListKind) -> Unit,
    onHistory: () -> Unit = {},
    onPlaylists: () -> Unit = {},
    onSettings: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onFavouritePhotos: () -> Unit = {},
    onFavouritePlaylists: () -> Unit = {},
    onSubscriptions: () -> Unit = {},
    onPending: () -> Unit = {},
) {
    val c = LocalContext.current.container
    val nav = LocalAppNav.current
    val active by c.accounts.active.collectAsState()
    val history by c.library.history.collectAsState()
    val downloads by c.downloads.items.collectAsState()
    val playlistsVm: PlaylistsViewModel = viewModel()
    val playlists by playlistsVm.state.collectAsState()
    LaunchedEffect(Unit) { c.downloads.refresh() }
    val local by c.sync.state.collectAsState()
    var switcher by remember { mutableStateOf(false) }
    /** The account whose picture is being changed. */
    var picture by rememberSaveable { mutableStateOf<String?>(null) }
    if (switcher) AccountSwitcher(active, onPicture = { switcher = false; picture = it }) { switcher = false }
    picture?.let { AccountPictureSheet(it, onDismiss = { picture = null }) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                active?.let { name ->
                    Box(Modifier.clip(CircleShape).clickable { picture = name }) {
                        AccountPicture(name, 72.dp)
                        Icon(Icons.Default.Edit, stringResource(R.string.account_picture_change), tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.align(Alignment.BottomEnd).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(5.dp).size(14.dp))
                    }
                } ?: InitialAvatar(stringResource(R.string.nav_you), 72.dp)
                val profile = active?.let { name -> Modifier.clickable { nav.profile("/users/${Uri.encode(name)}", name) } } ?: Modifier
                Column(Modifier.padding(start = 8.dp).clip(RoundedCornerShape(12.dp)).then(profile).padding(8.dp)) {
                    NameText(active ?: stringResource(R.string.nav_you), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("@${active ?: stringResource(R.string.library_account)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (active != null) Text(stringResource(R.string.account_profile) + "  ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        // Pill row under the header, like YouTube's "Switch account / … " buttons.
        item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeaderPill(Icons.Default.SwitchAccount, stringResource(R.string.library_switch_account)) { switcher = true }
                HeaderPill(Icons.Default.PersonAdd, stringResource(R.string.library_add_account)) { c.addAccount() }
                HeaderPill(Icons.Default.Settings, stringResource(R.string.common_settings), onSettings)
            }
        }

        item { PrivateModeSwitch(Modifier.padding(top = 8.dp), about = false, inset = 16.dp) }

        // Changes made in the app that the site hasn't confirmed yet (SyncQueue).
        item {
            val local by c.sync.state.collectAsState()
            val status by c.sync.status.collectAsState()
            if (local.pending.isNotEmpty()) Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onPending).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Sync, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    val queued = local.pending.count { it.waits }
                    // These wait for the user: to try again, or to remove them.
                    val refused = local.pending.count { it.failed && !it.localOnly }
                    Text(when {
                        local.paused && queued > 0 -> pluralStringResource(R.plurals.library_pending_paused, queued, queued)
                        queued > 0 -> pluralStringResource(R.plurals.library_pending_waiting, queued, queued)
                        refused > 0 -> pluralStringResource(R.plurals.library_pending_refused, refused, refused)
                        else -> pluralStringResource(R.plurals.library_pending_local, local.pending.size, local.pending.size)
                    }, style = MaterialTheme.typography.titleSmall)
                    Text(status?.text() ?: stringResource(R.string.library_pending_tap), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // The header is always there: the page behind it also has the site's own history.
        item { SectionHeader(stringResource(R.string.nav_history) + "  ›", onClick = onHistory) { TextButton(onClick = onHistory) { Text(stringResource(R.string.library_view_all)) } } }
        if (history.isEmpty()) item {
            Text(stringResource(R.string.library_history_empty), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
        } else {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(history.take(30), key = { it.video.viewKey }) { h ->
                        Column(Modifier.width(160.dp).clickable { onOpen(h.video) }) {
                            Box {
                                AsyncImage(red.elevated.phmobile.ui.components.thumbModel(h.video.viewKey, h.video.thumbnailUrl), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(ThumbShape).background(Color(0xFF111111)))
                                IconButton(onClick = { c.library.remove(h.video.viewKey) }, modifier = Modifier.align(Alignment.TopEnd).size(28.dp)) {
                                    Icon(Icons.Default.Close, stringResource(R.string.common_remove), tint = Color.White)
                                }
                            }
                            if (h.durationMs > 0) LeftToRight { LinearProgressIndicator(
                                progress = { (h.positionMs.toFloat() / h.durationMs).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(), color = Accent, trackColor = Color(0x33FFFFFF),
                            ) }
                            Text(h.video.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }

        item { SectionHeader(stringResource(R.string.nav_playlists) + "  ›", onClick = onPlaylists) { TextButton(onClick = onPlaylists) { Text(stringResource(R.string.library_view_all)) } } }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // YouTube's order: Watch later, then Favorites and Liked (lists of what you saved), then your playlists.
                // Covers come from the local mirrors (filled at start-up), the list's icon drawn over them.
                item {
                    PlaylistCard(stringResource(R.string.title_watch_later), stringResource(R.string.playlist_private), local.watchLater.firstOrNull()?.thumbnailUrl, Icons.Default.WatchLater,
                        local.watchLater.size.takeIf { it > 0 }) { onList(ListKind.WATCH_LATER) }
                }
                item {
                    PlaylistCard(stringResource(R.string.title_favorites), stringResource(R.string.playlist_private), local.favourites.firstOrNull()?.thumbnailUrl, Icons.Default.Favorite) {
                        onList(ListKind.FAVORITES)
                    }
                }
                item {
                    PlaylistCard(stringResource(R.string.title_liked), stringResource(R.string.playlist_private), local.liked.firstOrNull()?.thumbnailUrl, Icons.Default.ThumbUp) { onList(ListKind.LIKED) }
                }
                when {
                    playlists.loading -> item { Box(Modifier.width(160.dp)) { LoadingBox() } }
                    else -> items(playlists.data.orEmpty(), key = { "pl" + it.id }) { p ->
                        PlaylistCard(p.title, stringResource(if (p.isPrivate) R.string.playlist_private_playlist else R.string.playlist_public_playlist), p.thumbnailUrl, null, p.videoCount) { onPlaylist(p.id, p.title) }
                    }
                }
            }
        }
        playlists.error?.let { e -> item { ErrorBox(e) { playlistsVm.load() } } }
        item { Box(Modifier.padding(top = 12.dp)) }
        item { LibraryRow(Icons.Default.Subscriptions, stringResource(R.string.title_subscriptions), onSubscriptions) }
        item { LibraryRow(Icons.Default.PhotoLibrary, stringResource(R.string.title_favorite_photos), onFavouritePhotos) }
        if (active != null) item { LibraryRow(Icons.Default.GifBox, stringResource(R.string.title_favorite_gifs)) { nav.page("favgifs") } }
        item { LibraryRow(Icons.AutoMirrored.Filled.PlaylistPlay, stringResource(R.string.title_favorite_playlists), onFavouritePlaylists) }
        item { LibraryRow(Icons.Default.Forum, stringResource(R.string.nav_community)) { nav.page("community") } }
        item { LibraryRow(Icons.Default.ContentCut, stringResource(R.string.nav_clips)) { nav.page("clips") } }
        if (active != null) item {
            // Every comment one has written, with the site's own buttons to delete them.
            val title = stringResource(R.string.account_comments)
            LibraryRow(Icons.AutoMirrored.Filled.Comment, title) { if (c.mayChange()) nav.page("sitepage?url=${Uri.encode("/user/comments?order=mr&type=all")}&title=${Uri.encode(title)}") }
        }
        item { LibraryRow(Icons.Default.ThumbDownOffAlt, stringResource(R.string.card_not_interested)) { nav.page("notinterested") } }

        item {
            LibraryRow(Icons.Default.Download, if (downloads.isEmpty()) stringResource(R.string.nav_downloads) else stringResource(R.string.library_downloads_count, downloads.size), onDownloads)
            // Always reachable, so syncing can be paused or single changes kept local before the site pushes back.
            val pendingCount = c.sync.state.collectAsState().value.pending.size
            LibraryRow(Icons.Default.Sync, if (pendingCount == 0) stringResource(R.string.title_pending) else stringResource(R.string.library_pending_count, pendingCount), onPending)
        }
    }
}

/** YouTube-style playlist card: rounded cover with a "stack" edge, centred icon for system lists, count badge. */
@Composable
private fun PlaylistCard(title: String, subtitle: String, cover: String?, icon: ImageVector?, count: Int? = null, onClick: () -> Unit) {
    Column(Modifier.width(170.dp).clickable(onClick = onClick)) {
        Box(Modifier.padding(horizontal = 10.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(ThumbShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            if (cover != null) AsyncImage(cover, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (icon != null) {
                if (cover != null) Box(Modifier.fillMaxSize().background(Color(0x66000000)))
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(32.dp))
            }
            if (count != null) Row(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.PlaylistPlay, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text(" $count", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SectionHeader(title: String, onClick: (() -> Unit)? = null, action: @Composable () -> Unit) {
    TextAndActions((if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp), action) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LibraryRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 24.dp))
    }
}

/** Bottom sheet listing the saved accounts (48dp rows) plus "Add account"; the pencil changes an account's picture. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AccountSwitcher(active: String?, onPicture: (String) -> Unit, onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val accounts by c.accounts.accounts.collectAsState()
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Text(stringResource(R.string.library_accounts), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        accounts.forEach { acc ->
            Row(
                Modifier.fillMaxWidth().height(56.dp).clickable(enabled = acc.username != active) { onDismiss(); c.switchAccount(acc.username) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountPicture(acc.username, 36.dp)
                Text(acc.username, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 16.dp))
                if (acc.username == active) Icon(Icons.Default.Check, stringResource(R.string.library_account_active), tint = Accent)
                IconButton(onClick = { onPicture(acc.username) }) { Icon(Icons.Default.Edit, stringResource(R.string.account_picture_change), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Row(
            Modifier.fillMaxWidth().height(48.dp).clickable { onDismiss(); c.addAccount() }.padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.PersonAdd, null)
            Text(stringResource(R.string.library_add_account), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 22.dp))
        }
        Box(Modifier.height(24.dp))
    }
}

@Composable
private fun HeaderPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}
