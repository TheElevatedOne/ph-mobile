package red.elevated.phmobile.login

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import red.elevated.phmobile.LoginReason
import red.elevated.phmobile.R
import red.elevated.phmobile.ui.screens.VpnSheet
import red.elevated.phmobile.container
import red.elevated.phmobile.ui.Links
import red.elevated.phmobile.ui.PendingOpen
import red.elevated.phmobile.ui.components.AccountPicture
import red.elevated.phmobile.ui.components.BackFirst
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors
import red.elevated.phmobile.ui.web.WebGuard

private const val SIGN_UP = "${WebGuard.ORIGIN}/signup"

/**
 * The app's own sign-in form. When something needs a real page (a captcha, a two-step code, or Google, X and Discord), it
 * loads behind the form and comes forward once there is something to do on it.
 */
@Composable
fun LoginScreen(reason: LoginReason) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    val login = remember(context) { WebLogin(container, context, scope) }
    DisposableEffect(login) { onDispose { login.destroy() } }
    val status by login.status.collectAsState()
    val browser by login.browser.collectAsState()
    val page = status as? LoginStatus.InBrowser
    val busy = status is LoginStatus.Working
    BackFirst(enabled = page != null || busy) { if (page != null) login.back() else login.cancel() }
    // The keyboard of the form would cover the page.
    val focus = LocalFocusManager.current
    LaunchedEffect(page != null) { if (page != null) focus.clearFocus() }

    var username by rememberSaveable { mutableStateOf("") }
    var forgot by rememberSaveable { mutableStateOf(false) }

    // The link in the site's "new password" mail may be opened with this app, which has no page for it. Everything else
    // that waits to be opened waits until the user is signed in.
    LaunchedEffect(Unit) {
        container.pendingOpen.collect { p ->
            if (p is PendingOpen.Unsupported && Links.browser(context, p.url)) container.pendingOpen.compareAndSet(p, null)
        }
    }

    Box(Modifier.fillMaxSize()) {
        // The page keeps its place in both states, so it is never taken out of the window and put back.
        Column(Modifier.fillMaxSize().zIndex(if (page != null) 2f else 0f).background(MaterialTheme.colorScheme.surface)) {
            if (page != null) PageHeader(page, onCancel = login::cancel)
            browser?.let { b ->
                key(b) {
                    AndroidView(
                        factory = { b.view },
                        update = { b.setInFront(page != null) },
                        modifier = Modifier.fillMaxWidth().weight(1f).navigationBarsPadding().imePadding(),
                    )
                }
            }
        }
        // Behind a page the form is not there for screen readers.
        Surface(Modifier.fillMaxSize().zIndex(1f).then(if (page != null) Modifier.clearAndSetSemantics { } else Modifier)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Form(reason, login, status, username, onUsername = { username = it }, onForgot = { forgot = true })
            }
        }
    }

    (status as? LoginStatus.Refused)?.let { refused ->
        RefusedDialog(refused, onDismiss = login::cancel, onForgot = { login.cancel(); forgot = true })
    }
    if (forgot) ForgotPasswordDialog(username, onDismiss = { forgot = false })
}

@Composable
private fun Form(reason: LoginReason, login: WebLogin, status: LoginStatus, username: String, onUsername: (String) -> Unit, onForgot: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val accounts by container.accounts.accounts.collectAsState()
    var password by remember { mutableStateOf("") } // not saveable: never written to the saved-state bundle
    var showPassword by remember { mutableStateOf(false) }
    var keepPassword by rememberSaveable { mutableStateOf(false) }
    var noBrowser by remember { mutableStateOf(false) }
    // Nothing else starts while one way of signing in is going on.
    val free = status !is LoginStatus.Working && status !is LoginStatus.InBrowser
    val ready = free && username.isNotBlank() && password.isNotEmpty()
    fun signIn() = login.start(username.trim(), password, keepPassword)

    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        red.elevated.phmobile.ui.Wordmark()
        Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
        Text(
            stringResource(
                when (reason) {
                    LoginReason.SESSION_EXPIRED -> R.string.login_reason_expired
                    LoginReason.LOGGED_OUT -> R.string.login_reason_signed_out
                    LoginReason.ADD_ACCOUNT -> R.string.login_reason_add
                    LoginReason.FIRST_LOGIN -> R.string.login_reason_first
                },
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (accounts.isNotEmpty()) {
            Text(stringResource(R.string.login_saved_accounts), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            accounts.forEach { acc ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = free, role = Role.Button) {
                        if (acc.hasSession && container.switchAccount(acc.username)) return@clickable
                        onUsername(acc.username)
                        password = container.accounts.rememberedPassword(acc.username).orEmpty()
                        keepPassword = acc.hasPassword
                    }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountPicture(acc.username, 40.dp)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(acc.username)
                        Text(
                            stringResource(if (acc.hasSession) R.string.login_account_ready else R.string.login_account_ended),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            HorizontalDivider()
        }

        OutlinedTextField(
            value = username, onValueChange = onUsername, label = { Text(stringResource(R.string.login_user)) }, singleLine = true,
            shape = RoundedCornerShape(12.dp), enabled = free, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it }, label = { Text(stringResource(R.string.login_password)) }, singleLine = true,
            shape = RoundedCornerShape(12.dp), enabled = free, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        stringResource(if (showPassword) R.string.login_password_hide else R.string.login_password_show),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (ready) signIn() else defaultKeyboardAction(ImeAction.Done) }),
        )
        Row(
            Modifier.fillMaxWidth().toggleable(value = keepPassword, enabled = free, role = Role.Checkbox) { keepPassword = it }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Checkbox(checked = keepPassword, onCheckedChange = null, enabled = free)
            Text(stringResource(R.string.login_remember))
        }

        when (status) {
            is LoginStatus.Failed -> Text(status.message.words(), color = MaterialTheme.colorScheme.error)
            is LoginStatus.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp).size(24.dp))
                Text(status.step.words(), Modifier.weight(1f))
                TextButton(onClick = login::cancel) { Text(stringResource(R.string.login_cancel)) }
            }
            else -> Unit
        }

        Button(onClick = { signIn() }, enabled = ready, border = accentBorder(), colors = accentButtonColors(), modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.login_submit))
        }
        TextButton(onClick = onForgot, enabled = free, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.login_forgot)) }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HorizontalDivider(Modifier.weight(1f))
            Text(stringResource(R.string.login_or), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(Modifier.weight(1f))
        }
        ProviderButton(SignInProvider.GOOGLE, R.drawable.ic_sign_in_google, free) { login.start(SignInProvider.GOOGLE) }
        ProviderButton(SignInProvider.X, R.drawable.ic_sign_in_x, free, tint = true) { login.start(SignInProvider.X) }
        ProviderButton(SignInProvider.DISCORD, R.drawable.ic_sign_in_discord, free) { login.start(SignInProvider.DISCORD) }

        TextButton(onClick = { noBrowser = !Links.browser(context, SIGN_UP) }, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp)) {
            Text(stringResource(R.string.login_create))
        }
        Text(
            stringResource(if (noBrowser) R.string.links_no_browser else R.string.login_create_hint),
            style = MaterialTheme.typography.bodySmall,
            color = if (noBrowser) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Where the site is blocked, the VPN has to be there before the first sign-in.
        var vpn by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { vpn = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.vpn_title)) }
        if (vpn) VpnSheet(onDismiss = { vpn = false })

        if (reason == LoginReason.ADD_ACCOUNT && accounts.any { it.hasSession }) {
            TextButton(onClick = { login.cancel(); accounts.firstOrNull { it.hasSession }?.let { container.switchAccount(it.username) } }) { Text(stringResource(R.string.login_cancel)) }
        }
    }
}

@Composable
private fun ProviderButton(provider: SignInProvider, @DrawableRes mark: Int, enabled: Boolean, tint: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Icon(painterResource(mark), null, Modifier.size(20.dp), tint = if (tint || !enabled) LocalContentColor.current else Color.Unspecified)
        Text(stringResource(R.string.login_with, provider.label), Modifier.padding(start = 12.dp))
    }
}

/** Over a page: what to do on it, and whose page it is, so that nobody types a password into the wrong one. */
@Composable
private fun PageHeader(page: LoginStatus.InBrowser, onCancel: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), tonalElevation = 3.dp) {
        Column(Modifier.statusBarsPadding().padding(start = 16.dp, end = 4.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.login_web_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onCancel) { Icon(Icons.Default.Close, stringResource(R.string.login_cancel)) }
            }
            Text(page.hint.words(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 12.dp))
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(page.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** Says that Google, X or Discord gave no session, and what works instead. */
@Composable
private fun RefusedDialog(refused: LoginStatus.Refused, onDismiss: () -> Unit, onForgot: () -> Unit) {
    val name = refused.provider.label
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (refused.notInApps) stringResource(R.string.login_refused_google) else stringResource(R.string.login_refused, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                refused.words?.let { Text(stringResource(R.string.login_refused_answer, it)) }
                Text(stringResource(R.string.login_refused_help, name))
            }
        },
        confirmButton = { TextButton(onClick = onForgot) { Text(stringResource(R.string.login_forgot)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.login_cancel)) } },
    )
}
