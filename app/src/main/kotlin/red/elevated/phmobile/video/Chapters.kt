package red.elevated.phmobile.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.delay
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.model.ActionMark
import red.elevated.phmobile.extractor.model.SeekThumbnails
import red.elevated.phmobile.ui.components.formatDuration

/**
 * The chapters of a video: the site's marks as a list, each with a still of that moment (where the video has some), its
 * name and its time. A tap goes there and the list stays open; the chapter that plays is marked.
 */
@Composable
internal fun ChapterList(
    marks: List<ActionMark>,
    thumbs: SeekThumbnails?,
    player: Player,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    var current by remember(marks) { mutableStateOf(marks.at(player.currentPosition / 1000)) }
    LaunchedEffect(player, marks) {
        while (true) {
            current = marks.at(player.currentPosition / 1000)
            delay(500)
        }
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.player_chapters), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.common_close)) }
        }
        HorizontalDivider()
        // It opens at the chapter that plays.
        LazyColumn(state = rememberLazyListState(marks.indexOf(current).coerceAtLeast(0)), contentPadding = contentPadding) {
            items(marks.size) { i ->
                val mark = marks[i]
                val on = mark == current
                Row(
                    Modifier.fillMaxWidth()
                        .selectable(selected = on, role = Role.Button) { player.seekTo(mark.atSeconds * 1000L); current = mark }
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // The room is there before the still arrives, so the rows do not jump.
                    if (thumbs != null) Box(Modifier.width(112.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                        SeekThumbnail(thumbs, mark.atSeconds.toLong(), Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            mark.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            formatDuration(mark.atSeconds.toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

/** The same list over the fullscreen player, where there is no page below the video to put it on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterSheet(marks: List<ActionMark>, thumbs: SeekThumbnails?, player: Player, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        ChapterList(marks, thumbs, player, onClose, contentPadding = PaddingValues(bottom = 16.dp))
    }
}
