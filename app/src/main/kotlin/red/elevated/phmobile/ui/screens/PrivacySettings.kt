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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.privacy.AppLock
import red.elevated.phmobile.privacy.Disguise
import red.elevated.phmobile.privacy.biometricsAvailable
import red.elevated.phmobile.ui.components.PrivateModeSwitch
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

    PrivateModeSwitch()

    val pin = cfg?.kind == AppLock.Kind.PIN
    Label(stringResource(R.string.privacy_lock))
    Text(
        if (cfg == null) stringResource(R.string.privacy_lock_off)
        else stringResource(if (pin) R.string.privacy_lock_on_pin else R.string.privacy_lock_on_password),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (cfg == null) {
            OutlinedButton(onClick = { setting = AppLock.Kind.PIN }) { Text(stringResource(R.string.privacy_set_pin)) }
            OutlinedButton(onClick = { setting = AppLock.Kind.PASSWORD }) { Text(stringResource(R.string.privacy_set_password)) }
        } else {
            OutlinedButton(onClick = { confirmCurrent = { setting = cfg.kind } }) { Text(stringResource(R.string.privacy_change)) }
            OutlinedButton(onClick = { confirmCurrent = { c.lock.disable() } }) { Text(stringResource(R.string.privacy_turn_off)) }
        }
    }
    if (cfg != null) {
        val bioOk = remember { biometricsAvailable(context) }
        PrivacyToggle(stringResource(R.string.privacy_biometrics),
            if (bioOk) stringResource(if (pin) R.string.privacy_biometrics_pin else R.string.privacy_biometrics_password)
            else stringResource(R.string.privacy_biometrics_missing),
            cfg.biometrics && bioOk, enabled = bioOk) { c.lock.update(biometrics = it) }
        Label(stringResource(R.string.privacy_lock_again))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLock.TIMEOUTS.forEach { ms ->
                val minutes = (ms / 60_000).toInt()
                val label = when {
                    ms < 0 -> stringResource(R.string.privacy_lock_start)
                    minutes == 0 -> stringResource(R.string.privacy_lock_leaving)
                    else -> pluralStringResource(R.plurals.privacy_lock_minutes, minutes, minutes)
                }
                FilterChip(selected = cfg.timeoutMs == ms, onClick = { c.lock.update(timeoutMs = ms) }, label = { Text(label) })
            }
        }
        Text(stringResource(R.string.privacy_lock_about),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    PrivacyToggle(stringResource(R.string.privacy_screenshots), stringResource(R.string.privacy_screenshots_about), settings.blockScreenshots) {
        scope.launch { c.settings.setBlockScreenshots(it) }
    }

    Label(stringResource(R.string.disguise_title))
    AppNameAndIcon()

    Label(stringResource(R.string.privacy_links))
    Text(stringResource(R.string.privacy_links_about),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(onClick = {
        val pkg = Uri.parse("package:" + context.packageName)
        val i = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkg)
        else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        runCatching { context.startActivity(i) }.onFailure {
            runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }
    }) { Text(stringResource(R.string.privacy_links_open)) }

    setting?.let { kind -> SetSecretDialog(kind, cfg?.biometrics ?: biometricsAvailable(context), cfg?.timeoutMs ?: AppLock.LEAVE_GRACE_MS) { setting = null } }
    confirmCurrent?.let { then -> CheckSecretDialog(onDismiss = { confirmCurrent = null }) { confirmCurrent = null; then() } }
}

@Composable
private fun PrivacyToggle(label: String, description: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** The digits of a typed PIN as 0–9, the ones the lock screen's own pad gives: keyboards can write them in another script (٠–٩). */
private fun pinDigits(typed: String) = typed.mapNotNull { it.digitToIntOrNull() }.joinToString("").take(12)

/** New PIN (4–12 digits) or password (6+ characters), typed twice, with the forgotten-PIN warning. */
@Composable
private fun SetSecretDialog(kind: AppLock.Kind, biometrics: Boolean, timeoutMs: Long, onDone: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val pin = kind == AppLock.Kind.PIN
    val valid = if (pin) first.length in 4..12 && first.all(Char::isDigit) else first.length >= 6

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(if (pin) R.string.privacy_set_pin_title else R.string.privacy_set_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(first, { first = if (pin) pinDigits(it) else it }, singleLine = true,
                    label = { Text(stringResource(if (pin) R.string.privacy_pin_label else R.string.privacy_password_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false))
                OutlinedTextField(second, { second = if (pin) pinDigits(it) else it }, singleLine = true,
                    label = { Text(stringResource(R.string.privacy_type_again)) }, isError = second.isNotEmpty() && second != first,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password, autoCorrectEnabled = false))
                Text(stringResource(R.string.privacy_forget_warning),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = valid && first == second && !busy, onClick = {
                busy = true
                val secret = first.toCharArray(); first = ""; second = ""
                scope.launch {
                    withContext(Dispatchers.Default) { c.lock.set(kind, secret, biometrics, timeoutMs) }
                    c.playback.message(resources.getString(R.string.privacy_lock_on))
                    onDone()
                }
            }) { Text(stringResource(if (pin) R.string.privacy_set_pin else R.string.privacy_set_password)) }
        },
        dismissButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Asks for the current PIN / password before the lock is changed or removed. */
@Composable
private fun CheckSecretDialog(onDismiss: () -> Unit, onOk: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val scope = rememberCoroutineScope()
    val cfg = c.lock.config.collectAsState().value ?: run { onOk(); return }
    val pin = cfg.kind == AppLock.Kind.PIN
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (pin) R.string.privacy_current_pin else R.string.privacy_current_password)) },
        text = {
            OutlinedTextField(text, { text = if (pin) pinDigits(it) else it; error = null }, singleLine = true, isError = error != null,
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
                        is AppLock.Result.Wrong -> error = resources.getString(if (pin) R.string.lock_wrong_pin else R.string.lock_wrong_password)
                        is AppLock.Result.Blocked -> error = resources.getString(R.string.privacy_wait)
                    }
                }
            }) { Text(stringResource(R.string.privacy_continue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
