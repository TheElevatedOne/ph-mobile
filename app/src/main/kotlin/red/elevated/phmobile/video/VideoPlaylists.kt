package red.elevated.phmobile.video

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.model.PlaylistCard
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.viewsText
import red.elevated.phmobile.ui.theme.ThumbShape
import red.elevated.phmobile.ui.theme.tabChipColors

/** What the list below a video shows. */
internal enum class MoreTab(@StringRes val label: Int) { RELATED(R.string.player_related), RECOMMENDED(R.string.player_recommended), PLAYLISTS(R.string.nav_playlists) }

/** The choice between them, where the video's page has more than one: [tabs] are the ones it has. */
@Composable
internal fun MoreTabs(tabs: List<MoreTab>, tab: MoreTab, onTab: (MoreTab) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tabs.forEach { t ->
            FilterChip(selected = tab == t, onClick = { onTab(t) }, label = { Text(stringResource(t.label)) }, border = null, shape = CircleShape, colors = tabChipColors())
        }
    }
}

/** Somebody's playlist with this video in it; [leave] makes room for its page. */
@Composable
internal fun PlaylistRow(p: PlaylistCard, leave: (() -> Unit) -> Unit) {
    val nav = LocalAppNav.current
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable { leave { nav.playlist(p.id, p.title) } }.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Box(Modifier.size(width = 168.dp, height = 94.dp).clip(ThumbShape).background(Color(0xFF111111))) {
            AsyncImage(p.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            p.videoCount?.let { count ->
                val spoken = pluralStringResource(R.plurals.common_videos, count, "$count")
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xCC000000), ThumbShape).padding(horizontal = 5.dp, vertical = 1.dp)
                        .clearAndSetSemantics { contentDescription = spoken },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Filled.PlaylistPlay, null, Modifier.size(14.dp), tint = Color.White)
                    Text(" $count", style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            p.owner?.let { Text(it, Modifier.padding(top = 2.dp), color = grey, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            p.views?.let { Text(viewsText(it), color = grey, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
