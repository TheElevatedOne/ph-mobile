package red.elevated.phmobile.video

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.playback.SleepSetting
import red.elevated.phmobile.playback.SleepState
import red.elevated.phmobile.playback.SleepTimer
import red.elevated.phmobile.ui.components.formatDuration
import red.elevated.phmobile.ui.theme.Accent

/** What the timer is set to, for the row that opens [SleepTimerMenu]: "Off", "End of this video" or the time left. */
@Composable
fun SleepState.words(): String = when (setting) {
    SleepSetting.Off -> stringResource(R.string.sleep_off)
    SleepSetting.EndOfVideo -> stringResource(R.string.sleep_end)
    is SleepSetting.After -> stringResource(R.string.sleep_left, formatDuration(((leftMs ?: 0) + 999) / 1000))
}

/** The choices of the sleep timer, as a page of the player's menu. [onClose] after a choice. */
@Composable
fun SleepTimerMenu(timer: SleepTimer, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val state by timer.state.collectAsState()
    @Composable
    fun Choice(label: String, setting: SleepSetting) {
        val chosen = state.setting == setting
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = chosen, role = Role.RadioButton) { timer.set(setting); onClose() }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(24.dp)) { if (chosen) Icon(Icons.Default.Check, null, tint = Accent) }
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(start = 16.dp))
        }
    }
    Column(modifier.selectableGroup()) {
        if (state.setting is SleepSetting.After) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(state.words(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { timer.extend() }) { Text(pluralStringResource(R.plurals.sleep_extend, SleepTimer.EXTEND_MINUTES, SleepTimer.EXTEND_MINUTES)) }
        }
        Choice(stringResource(R.string.sleep_off), SleepSetting.Off)
        SleepTimer.MINUTES.forEach { Choice(pluralStringResource(R.plurals.sleep_minutes, it, it), SleepSetting.After(it)) }
        Choice(stringResource(R.string.sleep_end), SleepSetting.EndOfVideo)
    }
}
