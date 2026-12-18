package red.elevated.phmobile.login

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import red.elevated.phmobile.LoginReason
import red.elevated.phmobile.container

/** Native login. The real site runs in a WebView *behind* this screen and only comes forward for captcha/2FA. */
@Composable
fun LoginScreen(reason: LoginReason) {
    val container = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val login = remember { WebLogin(container, scope) }
    DisposableEffect(Unit) { onDispose { login.destroy() } }
    val status by login.status.collectAsState()
    val accounts by container.accounts.accounts.collectAsState()

    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") } // not saveable: never written to the saved-state bundle
    var showPassword by remember { mutableStateOf(false) }
    var remember by rememberSaveable { mutableStateOf(false) }

    val busy = status is LoginStatus.Working
    val showWeb = status is LoginStatus.NeedsUser

    Box(Modifier.fillMaxSize()) {
        // Same composition slot in both states, so the WebView is never re-parented.
        AndroidView(
            factory = { ctx -> login.createWebView(ctx) },
            modifier = if (showWeb) Modifier.fillMaxSize().padding(top = 160.dp).zIndex(2f) else Modifier.fillMaxSize().zIndex(0f),
        )
        if (showWeb) {
            Surface(Modifier.fillMaxWidth().height(160.dp).zIndex(2f), tonalElevation = 3.dp) {
                Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Finish signing in", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        IconButton(onClick = { login.cancel() }) { Icon(Icons.Default.Close, "Cancel") }
                    }
                    Text((status as LoginStatus.NeedsUser).reason, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Surface(Modifier.fillMaxSize().zIndex(1f)) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                red.elevated.phmobile.ui.Wordmark()
                Text("Sign in", style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = Modifier.padding(top = 16.dp))
                Text(
                    when (reason) {
                        LoginReason.SESSION_EXPIRED -> "Your session expired. Sign in again to continue."
                        LoginReason.LOGGED_OUT -> "You are signed out."
                        LoginReason.ADD_ACCOUNT -> "Add another account."
                        LoginReason.FIRST_LOGIN -> "An account is required to use the app."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (accounts.isNotEmpty()) {
                    Text("Saved accounts", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    accounts.forEach { acc ->
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !busy) {
                                if (acc.hasSession && container.switchAccount(acc.username)) return@clickable
                                username = acc.username
                                password = container.accounts.rememberedPassword(acc.username).orEmpty()
                                remember = acc.hasPassword
                            }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.AccountCircle, null)
                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                Text(acc.username)
                                Text(
                                    if (acc.hasSession) "Signed in — tap to continue" else "Session ended — tap to sign in",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }

                OutlinedTextField(
                    value = username, onValueChange = { username = it },
                    label = { Text("Username or e-mail") }, singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text("Password") }, singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), enabled = !busy,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (showPassword) "Hide" else "Show")
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { remember = !remember }) {
                    Checkbox(checked = remember, onCheckedChange = { remember = it })
                    Text("Remember password (encrypted on this device)")
                }

                when (val s = status) {
                    is LoginStatus.Failed -> Text(s.message, color = MaterialTheme.colorScheme.error)
                    is LoginStatus.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 12.dp))
                        Text(s.step)
                    }
                    else -> Unit
                }

                Button(border = red.elevated.phmobile.ui.theme.accentBorder(), colors = red.elevated.phmobile.ui.theme.accentButtonColors(), 
                    onClick = { login.start(username.trim(), password, remember) },
                    enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Sign in") }

                if (reason == LoginReason.ADD_ACCOUNT && accounts.any { it.hasSession }) {
                    TextButton(onClick = {
                        accounts.firstOrNull { it.hasSession }?.let { container.switchAccount(it.username) }
                    }) { Text("Cancel") }
                }
                Spacer(Modifier.fillMaxHeight())
            }
        }
    }
}
