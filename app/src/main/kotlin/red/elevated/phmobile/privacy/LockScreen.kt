package red.elevated.phmobile.privacy

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.ui.components.BackFirst
import red.elevated.phmobile.ui.components.LeftToRight
import red.elevated.phmobile.ui.theme.Accent
import red.elevated.phmobile.ui.theme.onAccent
import red.elevated.phmobile.ui.theme.accentOutline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fingerprint / face unlock is possible on this phone (hardware present and something enrolled). */
fun biometricsAvailable(context: Context): Boolean {
    val bm = context.getSystemService(BiometricManager::class.java) ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    } else {
        @Suppress("DEPRECATION")
        bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
    }
}

/** The system fingerprint / face sheet. Its second button goes back to the PIN or password. */
fun showBiometricPrompt(activity: Activity, fallback: String, onSuccess: () -> Unit) {
    val prompt = BiometricPrompt.Builder(activity)
        .setTitle(activity.getString(R.string.lock_title, Disguise.label(activity)))
        .setNegativeButton(fallback, activity.mainExecutor) { _, _ -> }
        .apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
            }
        }
        .build()
    runCatching {
        prompt.authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        })
    }
}

/**
 * Full-screen lock: fingerprint / face first when turned on, the PIN pad or password field underneath. Covers
 * everything (touches don't reach the app below); Back sends the app to the background.
 */
@Composable
fun LockScreen() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val activity = context as? Activity
    val lock = context.container.lock
    val config by lock.config.collectAsState()
    val cfg = config ?: return
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var blockedUntil by remember { mutableLongStateOf(cfg.blockedUntil) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val isPin = cfg.kind == AppLock.Kind.PIN
    val fallback = stringResource(if (isPin) R.string.lock_use_pin else R.string.lock_use_password)
    val bio = cfg.biometrics && biometricsAvailable(context)

    BackFirst { activity?.moveTaskToBack(true) }
    LaunchedEffect(Unit) { if (bio && activity != null) showBiometricPrompt(activity, fallback) { lock.unlockWithBiometrics() } }
    LaunchedEffect(blockedUntil) {
        while (blockedUntil > System.currentTimeMillis()) { now = System.currentTimeMillis(); delay(500) }
        now = System.currentTimeMillis()
    }
    val waitSec = ((blockedUntil - now + 999) / 1000).coerceAtLeast(0)

    fun submit() {
        if (input.isEmpty() || checking || waitSec > 0) return
        val secret = input.toCharArray()
        input = ""
        checking = true
        scope.launch {
            val r = withContext(Dispatchers.Default) { lock.verify(secret) }
            checking = false
            message = when (r) {
                AppLock.Result.Ok -> null
                is AppLock.Result.Wrong -> if (r.attemptsBeforeWait > 2) resources.getString(if (isPin) R.string.lock_wrong_pin else R.string.lock_wrong_password)
                    else resources.getQuantityString(if (isPin) R.plurals.lock_wrong_pin_tries else R.plurals.lock_wrong_password_tries, r.attemptsBeforeWait, r.attemptsBeforeWait)
                is AppLock.Result.Blocked -> { blockedUntil = r.untilMs; resources.getString(R.string.lock_blocked) }
            }
        }
    }

    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            // Swallow every touch so nothing underneath can be used.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center,
    ) {
        // Outside the app's Scaffold: give text and icons the theme's colour (the default would be black).
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.widthIn(max = 360.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Default.Lock, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onBackground)
            Text(stringResource(if (isPin) R.string.lock_enter_pin else R.string.lock_enter_password), style = MaterialTheme.typography.titleMedium)
            val status = when {
                waitSec > 0 -> if (waitSec >= 60) stringResource(R.string.lock_wait_minutes, waitSec / 60, waitSec % 60) else stringResource(R.string.lock_wait_seconds, waitSec)
                checking -> stringResource(R.string.lock_checking)
                else -> message
            }
            Text(status ?: " ", color = if (message != null || waitSec > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            if (isPin) {
                // Dots, not digits.
                Text(if (input.isEmpty()) " " else "●".repeat(input.length), fontSize = 22.sp, letterSpacing = 6.sp)
                PinPad(
                    onDigit = { if (input.length < 12 && waitSec == 0L) input += it },
                    onBack = { input = input.dropLast(1) },
                    onOk = ::submit,
                    onBio = if (bio && activity != null) ({ showBiometricPrompt(activity, fallback) { lock.unlockWithBiometrics() } }) else null,
                )
            } else {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { if (!bio) runCatching { focus.requestFocus() } }
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, singleLine = true, enabled = waitSec == 0L,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                Button(border = red.elevated.phmobile.ui.theme.accentBorder(), colors = red.elevated.phmobile.ui.theme.accentButtonColors(), onClick = ::submit, enabled = input.isNotEmpty() && waitSec == 0L, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.lock_unlock)) }
                if (bio && activity != null) TextButton(onClick = { showBiometricPrompt(activity, fallback) { lock.unlockWithBiometrics() } }) {
                    Icon(Icons.Default.Fingerprint, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.lock_use_biometrics))
                }
            }
        }
        }
    }
}

@Composable
private fun PinPad(onDigit: (Char) -> Unit, onBack: () -> Unit, onOk: () -> Unit, onBio: (() -> Unit)?) {
    val rows = listOf("123", "456", "789")
    // 1 2 3 from left to right in every language, like the phone's own lock screen.
    LeftToRight {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { r.forEach { d -> PadKey({ onDigit(d) }) { Text(d.toString(), fontSize = 26.sp) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            PadKey(onBack, label = stringResource(R.string.common_delete)) { Icon(Icons.AutoMirrored.Filled.Backspace, null) }
            PadKey({ onDigit('0') }) { Text("0", fontSize = 26.sp) }
            PadKey(onOk, label = stringResource(R.string.lock_unlock), filled = true) { Icon(Icons.Default.Check, null, tint = onAccent()) }
        }
        if (onBio != null) TextButton(onClick = onBio) { Icon(Icons.Default.Fingerprint, null); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.lock_use_biometrics)) }
        Spacer(Modifier.height(4.dp))
    }
    }
}

@Composable
private fun PadKey(onClick: () -> Unit, label: String? = null, filled: Boolean = false, content: @Composable () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape)
            .background(if (filled) Accent else MaterialTheme.colorScheme.surfaceVariant)
            .then(if (filled) Modifier.accentOutline(CircleShape) else Modifier)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}
