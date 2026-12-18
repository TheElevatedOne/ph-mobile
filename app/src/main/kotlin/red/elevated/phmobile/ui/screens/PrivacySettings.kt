package red.elevated.phmobile.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.privacy.AppLock
import red.elevated.phmobile.privacy.Disguise
import red.elevated.phmobile.privacy.biometricsAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings → Privacy: app lock, screenshots, launcher disguise, opening site links. */
@Composable
internal fun PrivacyPage(settings: Settings) {
    val context = LocalContext.current
    val c = context.container
    val scope = rememberCoroutineScope()
    val config by c.lock.config.collectAsState()
    val cfg = config
    // Setting / changing / removing the lock: what the dialog is for, after the current secret was checked.
    var setting by remember { mutableStateOf<AppLock.Kind?>(null) }
    var confirmCurrent by remember { mutableStateOf<(() -> Unit)?>(null) }

    PageLabel("App lock")
    Text(
        if (cfg == null) "Off. Lock the app with a PIN or password; fingerprint or face unlock can sit on top of it."
        else "On (${if (cfg.kind == AppLock.Kind.PIN) "PIN" else "password"}).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (cfg == null) {
            OutlinedButton(onClick = { setting = AppLock.Kind.PIN }) { Text("Set PIN") }
            OutlinedButton(onClick = { setting = AppLock.Kind.PASSWORD }) { Text("Set password") }
        } else {
            OutlinedButton(onClick = { confirmCurrent = { setting = cfg.kind } }) { Text("Change") }
            OutlinedButton(onClick = { confirmCurrent = { c.lock.disable() } }) { Text("Turn off") }
        }
    }
    if (cfg != null) {
        val bioOk = remember { biometricsAvailable(context) }
        PrivacyToggle("Fingerprint or face unlock",
            if (bioOk) "Asked first; \"Use ${if (cfg.kind == AppLock.Kind.PIN) "PIN" else "password"}\" goes back to the ${if (cfg.kind == AppLock.Kind.PIN) "PIN pad" else "password"}."
            else "Not set up on this phone (add a fingerprint or face in the phone's settings).",
            cfg.biometrics && bioOk, enabled = bioOk) { c.lock.update(biometrics = it) }
        PageLabel("Lock again")
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLock.TIMEOUTS.forEach { (ms, label) ->
                FilterChip(selected = cfg.timeoutMs == ms, onClick = { c.lock.update(timeoutMs = ms) }, label = { Text(label) })
            }
        }
        Text("While locked, the video pauses and the app's card in recent apps is blank. Download notifications don't show titles or thumbnails while a lock is set.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    PrivacyToggle("Block screenshots", "No screenshots or screen recording of the app, and a blank card in recent apps.", settings.blockScreenshots) {
        scope.launch { c.settings.setBlockScreenshots(it) }
    }

    PageLabel("App name and icon")
    AppNameAndIcon()

    PageLabel("Site links")
    Text("Links to the site from other apps can open here. Android asks which app to use, or turn it on for good: Open by default → Add links → select the site's addresses.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(onClick = {
        val pkg = Uri.parse("package:" + context.packageName)
        val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkg)
        else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        runCatching { context.startActivity(i) }.onFailure {
            runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }
    }) { Text("Open by default…") }

    setting?.let { kind -> SetSecretDialog(kind, cfg?.biometrics ?: biometricsAvailable(context), cfg?.timeoutMs ?: AppLock.LEAVE_GRACE_MS) { setting = null } }
    confirmCurrent?.let { then -> CheckSecretDialog(onDismiss = { confirmCurrent = null }) { confirmCurrent = null; then() } }
}

@Composable
private fun PageLabel(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun PrivacyToggle(label: String, description: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** New PIN (4–12 digits) or password (6+ characters), typed twice, with the forgotten-PIN warning. */
@Composable
private fun SetSecretDialog(kind: AppLock.Kind, biometrics: Boolean, timeoutMs: Long, onDone: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val pin = kind == AppLock.Kind.PIN
    val valid = if (pin) first.length in 4..12 && first.all(Char::isDigit) else first.length >= 6
    val word = if (pin) "PIN" else "password"
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Set a $word") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(first, { first = if (pin) it.filter(Char::isDigit).take(12) else it }, singleLine = true,
                    label = { Text(if (pin) "PIN (4–12 digits)" else "Password (6+ characters)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false))
                OutlinedTextField(second, { second = if (pin) it.filter(Char::isDigit).take(12) else it }, singleLine = true,
                    label = { Text("Type it again") }, isError = second.isNotEmpty() && second != first,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false))
                Text("If you forget it, the only way back in is clearing the app's data (phone Settings → Apps → this app → Storage). That removes accounts, history, settings and the downloads list. Export a backup first if you want to keep them.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = valid && first == second && !busy, onClick = {
                busy = true
                val secret = first.toCharArray(); first = ""; second = ""
                scope.launch {
                    withContext(Dispatchers.Default) { c.lock.set(kind, secret, biometrics, timeoutMs) }
                    c.playback.message("App lock on")
                    onDone()
                }
            }) { Text("Set $word") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** Asks for the current PIN / password before the lock is changed or removed. */
@Composable
private fun CheckSecretDialog(onDismiss: () -> Unit, onOk: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val cfg = c.lock.config.collectAsState().value ?: run { onOk(); return }
    val pin = cfg.kind == AppLock.Kind.PIN
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Current ${if (pin) "PIN" else "password"}") },
        text = {
            OutlinedTextField(text, { text = it; error = null }, singleLine = true, isError = error != null,
                supportingText = { error?.let { Text(it) } },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false))
        },
        confirmButton = {
            TextButton(enabled = text.isNotEmpty() && !busy, onClick = {
                busy = true
                val secret = text.toCharArray(); text = ""
                scope.launch {
                    val r = withContext(Dispatchers.Default) { c.lock.verify(secret) }
                    busy = false
                    when (r) {
                        AppLock.Result.Ok -> onOk()
                        is AppLock.Result.Wrong -> error = "Wrong ${if (pin) "PIN" else "password"}"
                        is AppLock.Result.Blocked -> error = "Too many wrong tries. Wait a little."
                    }
                }
            }) { Text("Continue") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
