package red.elevated.phmobile.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.container

/** The mask in the top bar while privacy mode is on; tapping it says what that means and offers to turn it off. */
@Composable
fun PrivateModeButton() {
    val c = LocalContext.current.container
    val on by c.privateMode.on.collectAsState()
    var open by rememberSaveable { mutableStateOf(false) }
    if (on) IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_mask), stringResource(R.string.private_on)) }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        icon = { Icon(painterResource(R.drawable.ic_mask), null) },
        title = { Text(stringResource(R.string.private_on)) },
        text = { Text(stringResource(R.string.private_about)) },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.private_stay)) } },
        dismissButton = { TextButton(onClick = { open = false; c.setPrivateMode(false) }) { Text(stringResource(R.string.private_turn_off)) } },
    )
}

/** The switch for it, in "You" and in Settings → Privacy. */
@Composable
fun PrivateModeSwitch(modifier: Modifier = Modifier, about: Boolean = true, inset: Dp = 0.dp) {
    val c = LocalContext.current.container
    val on by c.privateMode.on.collectAsState()
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Switch) { c.setPrivateMode(!on) }.padding(horizontal = inset, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_mask), null, Modifier.padding(end = 16.dp).size(24.dp), tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(stringResource(R.string.private_title))
            Text(stringResource(if (about) R.string.private_about else if (on) R.string.private_short_on else R.string.private_short_off),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}
