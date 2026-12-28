package red.elevated.phmobile.ui.screens

import android.app.Activity
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.vpn.VpnFile
import red.elevated.phmobile.vpn.VpnFileException
import red.elevated.phmobile.vpn.VpnFileProblem
import red.elevated.phmobile.vpn.VpnProblem
import red.elevated.phmobile.vpn.VpnState
import java.io.IOException

@StringRes
private fun text(problem: VpnProblem): Int = when (problem) {
    VpnProblem.NOT_ALLOWED -> R.string.vpn_not_allowed
    VpnProblem.NO_ANSWER -> R.string.vpn_no_answer
    VpnProblem.ENDED -> R.string.vpn_ended
    VpnProblem.NO_FILE -> R.string.vpn_servers_text
}

@StringRes
private fun text(problem: VpnFileProblem): Int = when (problem) {
    VpnFileProblem.NOT_WIREGUARD -> R.string.vpn_file_not_wireguard
    VpnFileProblem.NO_SERVER -> R.string.vpn_file_no_server
    VpnFileProblem.NOT_EVERYTHING -> R.string.vpn_file_not_everything
}

/** Settings → VPN: import a WireGuard file, choose one, switch it on. */
@Composable
internal fun VpnPage() {
    val context = LocalContext.current
    val vpn = context.container.vpn
    val scope = rememberCoroutineScope()
    val wanted by vpn.wanted.collectAsState()
    val state by vpn.state.collectAsState()
    val servers by vpn.servers.collectAsState()
    val used = servers.server

    val question = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) vpn.turnOn() }
    fun connect() { vpn.question()?.let(question::launch) ?: vpn.turnOn() }

    var fileProblem by rememberSaveable { mutableStateOf<Int?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            fileProblem = try {
                vpn.add(uri)
                null
            } catch (e: VpnFileException) {
                text(e.problem)
            } catch (_: IOException) {
                R.string.vpn_file_unreadable
            } catch (_: SecurityException) {
                R.string.vpn_file_unreadable
            }
        }
    }

    SwitchRow(stringResource(R.string.vpn_use), stringResource(R.string.vpn_use_text), wanted, enabled = wanted || used != null) { on -> if (on) connect() else vpn.turnOff() }
    when (val now = state) {
        VpnState.Off -> Unit
        VpnState.Connecting -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.vpn_connecting))
        }
        is VpnState.On -> Column {
            Text(stringResource(R.string.vpn_connected, used?.name.orEmpty()), color = MaterialTheme.colorScheme.primary)
            var traffic by remember { mutableStateOf<Pair<Long, Long>?>(null) }
            LaunchedEffect(now) { while (true) { traffic = vpn.traffic(); delay(2_000) } }
            traffic?.let { (received, sent) ->
                Small(stringResource(R.string.vpn_traffic, Formatter.formatShortFileSize(context, received), Formatter.formatShortFileSize(context, sent)))
            }
        }
        is VpnState.Failed -> Column {
            Text(stringResource(text(now.problem)), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = ::connect) { Text(stringResource(R.string.vpn_retry)) }
        }
    }

    Label(stringResource(R.string.vpn_servers))
    servers.servers.forEach { server ->
        val chosen = server.id == used?.id
        Row(
            Modifier.fillMaxWidth().selectable(selected = chosen, role = Role.RadioButton) { scope.launch { vpn.choose(server.id) } }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = chosen, onClick = null, Modifier.padding(12.dp))
            Column(Modifier.weight(1f)) {
                Text(server.name)
                Small(remember(server.id) { VpnFile.host(server) })
            }
            TextButton(onClick = { scope.launch { vpn.remove(server.id) } }) { Text(stringResource(R.string.common_remove)) }
        }
    }
    Small(stringResource(R.string.vpn_servers_text))
    Row { OutlinedButton(onClick = { fileProblem = null; picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.vpn_import)) } }
    fileProblem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
}

/** The same page over the sign-in, where there are no settings yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VpnSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { VpnPage() }
    }
}

@Composable
private fun Small(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
