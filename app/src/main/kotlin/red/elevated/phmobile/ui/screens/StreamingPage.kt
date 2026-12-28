package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import red.elevated.phmobile.R
import red.elevated.phmobile.cast.CastConfirmDialog
import red.elevated.phmobile.cast.CastHelp
import red.elevated.phmobile.cast.CastManager
import red.elevated.phmobile.cast.Connected
import red.elevated.phmobile.cast.DeviceFinder
import red.elevated.phmobile.cast.DeviceRow
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings

/** Settings → Stream to a device: off until the user confirmed what it means. The devices are chosen in the player. */
@Composable
internal fun StreamingPage(settings: Settings) {
    val c = LocalContext.current.container
    val cast = c.playback.cast
    val scope = rememberCoroutineScope()
    var asking by rememberSaveable { mutableStateOf(false) }
    fun set(on: Boolean) { scope.launch { c.settings.setStreaming(on) } }

    SwitchRow(stringResource(R.string.cast_title), stringResource(R.string.cast_setting_text), settings.streaming) { on -> if (on) asking = true else set(false) }
    if (asking) CastConfirmDialog(onConfirm = { asking = false; set(true) }, onDismiss = { asking = false })
    if (!settings.streaming) return

    val memory by cast.memory.state.collectAsState()
    SwitchRow(
        stringResource(R.string.cast_send_title), stringResource(R.string.cast_send_title_text, stringResource(R.string.cast_neutral_title)),
        memory.sendTitle, onChange = cast.memory::setSendTitle,
    )

    val connection by cast.connection.collectAsState()
    val inUse = connection?.takeIf { it.step != CastManager.Step.CONNECTING }
    if (inUse != null) {
        // There is nothing to look for while a device is in use.
        Label(stringResource(R.string.cast_playing_on, inUse.device.name))
        Connected(cast, inUse, edge = 0.dp)
    } else {
        memory.device?.let { d ->
            Label(stringResource(R.string.cast_last))
            DeviceRow(d.kind, d.name, stringResource(d.kind.label), edge = 0.dp, trailing = {
                TextButton(onClick = { cast.memory.setDevice(null) }) { Text(stringResource(R.string.cast_forget)) }
            })
        }
        Label(stringResource(R.string.cast_devices))
        Text(stringResource(R.string.cast_devices_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // The search tells the network that somebody is looking, so it does not start by itself here.
        var searching by rememberSaveable { mutableStateOf(false) }
        if (searching) DeviceFinder(cast, edge = 0.dp, help = false, onPick = null)
        Row { OutlinedButton(onClick = { searching = !searching }) { Text(stringResource(if (searching) R.string.cast_search_stop else R.string.cast_search)) } }
        CastHelp(Modifier.padding(top = 8.dp))
    }
}
