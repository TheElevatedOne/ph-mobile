package red.elevated.phmobile.video

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.playback.NowPlaying
import red.elevated.phmobile.ui.theme.Accent
import java.text.NumberFormat

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f)

internal fun fmtSpeed(s: Float) = NumberFormat.getInstance(AppLanguages.locale).format(s) + "×"

/** The pages of the ⚙ menu; the first one leads to the others. */
enum class PlayerMenuPage(@StringRes val title: Int) {
    MAIN(R.string.common_settings), QUALITY(R.string.common_quality), SPEED(R.string.player_speed), SLEEP(R.string.sleep_title),
}

/** The player's ⚙ menu: quality, speed and sleep timer. Loop lives only on the button over the picture. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerMenu(now: NowPlaying, page: PlayerMenuPage, onPage: (PlayerMenuPage) -> Unit, onClose: () -> Unit) {
    val pb = LocalContext.current.container.playback
    val sleep by pb.sleep.state.collectAsState()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            if (page != PlayerMenuPage.MAIN) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onPage(PlayerMenuPage.MAIN) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back)) }
                Text(stringResource(page.title), style = MaterialTheme.typography.titleMedium)
            }
            when (page) {
                PlayerMenuPage.QUALITY -> now.streams.forEach { s ->
                    Item(null, "${s.height}p" + if (s.format == StreamFormat.MP4) " (MP4)" else "", checked = s == now.quality) { onClose(); pb.selectQuality(s) }
                }
                PlayerMenuPage.SPEED -> SPEEDS.forEach { s -> Item(null, speedText(s), checked = s == pb.player.playbackParameters.speed) { onClose(); pb.setSpeed(s) } }
                PlayerMenuPage.SLEEP -> SleepTimerMenu(pb.sleep, onClose)
                PlayerMenuPage.MAIN -> {
                    if (now.streams.isNotEmpty()) Item(Icons.Default.Tune, stringResource(PlayerMenuPage.QUALITY.title), now.quality?.let { "${it.height}p" } ?: stringResource(R.string.player_auto)) { onPage(PlayerMenuPage.QUALITY) }
                    // Not every TV can change the speed.
                    if (pb.player.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
                        Item(Icons.Default.Speed, stringResource(PlayerMenuPage.SPEED.title), speedText(pb.player.playbackParameters.speed)) { onPage(PlayerMenuPage.SPEED) }
                    }
                    Item(Icons.Default.Bedtime, stringResource(PlayerMenuPage.SLEEP.title), sleep.words()) { onPage(PlayerMenuPage.SLEEP) }
                }
            }
        }
    }
}

@Composable
private fun speedText(speed: Float) = if (speed == 1f) stringResource(R.string.player_speed_normal) else fmtSpeed(speed)

@Composable
private fun Item(icon: ImageVector?, label: String, value: String? = null, checked: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, modifier = Modifier.size(24.dp)) else Box(Modifier.size(24.dp)) {
            if (checked) Icon(Icons.Default.Check, null, tint = Accent)
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 16.dp))
        if (value != null) {
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // A text of its own, so that it points the other way in languages written from right to left.
            Text("›", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        }
    }
}
