package red.elevated.phmobile.ui.screens

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.renameAccount
import red.elevated.phmobile.demo.DemoSiteApi
import red.elevated.phmobile.extractor.model.AccountSettings
import red.elevated.phmobile.extractor.model.BlockedMember
import red.elevated.phmobile.extractor.model.SiteSession
import red.elevated.phmobile.extractor.model.SiteSetting
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.web.SiteForm
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What the site keeps for the account. A change shows at once and goes to the site right away; if that fails it is put back. */
class SiteAccountViewModel(app: Application) : SiteViewModel(app) {
    private val _state = MutableStateFlow(LoadState<AccountSettings>(loading = true))
    val state: StateFlow<LoadState<AccountSettings>> = _state.asStateFlow()
    private var job: Job? = null
    /** Quick changes reach the site in the order they were made. */
    private val order = Mutex()

    /** [again]: also when there is something to show already, for coming back from one of the site's forms. */
    fun load(again: Boolean = false) {
        if (job?.isActive == true || (!again && _state.value.data != null)) return
        _state.value = _state.value.copy(loading = true, error = null)
        val account = c.accounts.active.value
        job = viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { c.api.accountSettings() } }
                .onSuccess { _state.value = LoadState(it); it.username?.let { name -> renamed(account, name) } }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    c.report(e)
                    _state.value = _state.value.copy(loading = false, error = e)
                }
        }
    }

    /** The name was changed on the site: the app takes it over, with everything it keeps for the account. */
    private fun renamed(account: String?, name: String) {
        // The answer has to belong to the account in use, and the demo's belongs to none.
        if (account == null || name == account || c.privateMode.on.value || c.api is DemoSiteApi || c.accounts.active.value != account) return
        c.userAction { if (renameAccount(context, c, account, name)) c.playback.message(context.getString(R.string.site_account_renamed, name)) }
    }

    fun set(setting: SiteSetting, value: String) {
        val settings = _state.value.data ?: return
        if (setting.value == value || !c.mayChange()) return
        put(setting.copy(value = value))
        change({ c.api.saveAccountSetting(settings, setting, value) }, failed = { e ->
            put(setting)
            context.getString(R.string.site_account_not_changed, setting.label, context.errorText(e))
        })
    }

    private fun put(changed: SiteSetting) = update { s ->
        fun List<SiteSetting>.with() = map { if (it.key == changed.key) changed else it }
        s.copy(emails = s.emails.with(), privacy = s.privacy.with())
    }

    /** Signs [sessions] out on the site; this device is never one of them. */
    fun end(sessions: List<SiteSession>) {
        val settings = _state.value.data ?: return
        if (sessions.isEmpty() || !c.mayChange()) return
        change({
            c.api.endSessions(settings, sessions)
            update { s -> s.copy(sessions = s.sessions - sessions.toSet()) }
            c.playback.message(context.resources.getQuantityString(R.plurals.site_account_sessions_ended, sessions.size, sessions.size))
        })
    }

    fun unblock(member: BlockedMember) {
        val settings = _state.value.data ?: return
        if (!c.mayChange()) return
        val at = settings.blocked.indexOf(member)
        change({
            c.api.unblock(settings, member)
            update { s -> s.copy(blocked = s.blocked - member) }
            c.playback.undoable(context.getString(R.string.site_account_unblocked, member.name)) {
                if (!c.mayChange()) return@undoable
                c.api.blockMember(member.id, true)
                update { s -> if (member in s.blocked) s else s.copy(blocked = s.blocked.toMutableList().apply { add(at.coerceIn(0, size), member) }) }
            }
        })
    }

    private fun change(send: suspend () -> Unit, failed: (Throwable) -> String = { context.errorText(it) }) {
        c.userAction {
            runCatching { order.withLock { withContext(Dispatchers.IO) { send() } } }.onFailure { e ->
                if (e is CancellationException) throw e
                c.report(e)
                c.playback.message(failed(e))
            }
        }
    }

    private fun update(change: (AccountSettings) -> AccountSettings) {
        synchronized(this) { _state.value.data?.let { _state.value = _state.value.copy(data = change(it)) } }
    }
}

/** The groups of [AccountSettings.privacy]. What the site adds one day stands in the last one. */
private enum class PrivacyGroup(@StringRes val title: Int, val keys: Set<String>) {
    PROFILE(R.string.site_account_group_profile, setOf("watched_videos", "favorites", "subscribers", "subscriptions", "online_status")),
    STREAM(R.string.site_account_group_stream, setOf("default_stream_filter", "stream_visibility", "everyone_can_write_posts", "everyone_can_reply", "everyone_can_post", "approve_all_posts")),
    OTHER(R.string.site_account_group_other, emptySet()),
}

/** Settings → Account on the site. The names of the settings come from the site, in the language chosen for it. */
@Composable
internal fun SiteAccountPage(@Suppress("UNUSED_PARAMETER") settings: Settings) {
    val c = LocalContext.current.container
    val nav = LocalAppNav.current
    val vm: SiteAccountViewModel = viewModel()
    val state by vm.state.collectAsState()
    val private by c.privateMode.on.collectAsState()
    /** One of the site's own forms was opened: what it changed is read when the user comes back. */
    var formOpened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.load(again = formOpened); formOpened = false }
    fun open(route: String) { if (c.mayChange()) { formOpened = true; nav.page(route) } }

    val s = state.data
    if (s == null) {
        state.error?.let { ErrorBox(it) { vm.load() } } ?: LoadingBox()
        return
    }
    Text(stringResource(if (private) R.string.site_account_private else R.string.site_account_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    // Read again after one of the site's forms, and that failed: what stands below may be out of date.
    state.error?.let { ErrorBox(it) { vm.load(again = true) } }

    Label(stringResource(R.string.site_account_group_account))
    SiteValue(stringResource(R.string.site_account_username), s.username) { open("sitepage?form=${SiteForm.USERNAME.name}") }
    SiteValue(stringResource(R.string.site_account_email), s.email) { open("sitepage?form=${SiteForm.EMAIL.name}") }
    SiteValue(stringResource(R.string.site_account_password), null) { open("sitepage?form=${SiteForm.PASSWORD.name}") }
    val preference = stringResource(R.string.site_account_preference)
    SiteValue(preference, s.contentPreference) { open("sitepage?url=${Uri.encode("/settings/content_preference")}&title=${Uri.encode(preference)}") }

    SettingsGroup(stringResource(R.string.site_account_group_emails), s.emails, vm::set)
    PrivacyGroup.entries.forEach { group ->
        val known = PrivacyGroup.entries.flatMap { it.keys }
        SettingsGroup(stringResource(group.title), s.privacy.filter { if (group == PrivacyGroup.OTHER) it.key !in known else it.key in group.keys }, vm::set)
    }
    Sessions(s.sessions, vm::end)
    Blocked(s.blocked, vm::unblock)

    Label(stringResource(R.string.site_account_deactivate))
    Text(stringResource(R.string.site_account_deactivate_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    var sure by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { if (c.mayChange()) sure = true }, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
        Text(stringResource(R.string.site_account_deactivate_button))
    }
    if (sure) Question(stringResource(R.string.site_account_deactivate_question), stringResource(R.string.site_account_deactivate_next), stringResource(R.string.site_account_continue), { sure = false }) {
        open("sitepage?form=${SiteForm.DEACTIVATE.name}")
    }
}

/** Something only the site's own page can change, because it asks for the password or a captcha. */
@Composable
private fun SiteValue(label: String, value: String?, onChange: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label)
            value?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        TextButton(onClick = onChange) { Text(stringResource(R.string.site_account_change)) }
    }
}

@Composable
private fun SettingsGroup(title: String, settings: List<SiteSetting>, onChange: (SiteSetting, String) -> Unit) {
    if (settings.isEmpty()) return
    Label(title)
    settings.forEach { s -> if (s.isSwitch) SwitchRow(s.label, null, s.on) { onChange(s, "$it") } else Choice(s) { onChange(s, it) } }
}

/** A setting with one of several values: the row names the one it has, a tap shows all of them. */
@Composable
private fun Choice(s: SiteSetting, onChoose: (String) -> Unit) {
    var open by rememberSaveable(s.key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 8.dp)) {
        Text(s.label)
        Text(s.options.firstOrNull { it.first == s.value }?.second ?: s.value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(s.label) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                s.options.forEach { (value, label) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(value == s.value, role = Role.RadioButton) { open = false; onChoose(value) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = value == s.value, onClick = null)
                        Text(label, modifier = Modifier.padding(start = 16.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun Sessions(sessions: List<SiteSession>, onEnd: (List<SiteSession>) -> Unit) {
    if (sessions.isEmpty()) return
    /** Asked about right now, by the site's number; [ALL] for every other device. */
    var asking by rememberSaveable { mutableStateOf<Long?>(null) }
    val others = sessions.filter { !it.isCurrent }
    Label(stringResource(R.string.site_account_group_sessions))
    sessions.forEach { session ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(session.country?.let { countryName(it) } ?: stringResource(R.string.site_account_session_unknown))
                val since = session.since?.let(::localTime)?.let { stringResource(R.string.site_account_session_since, it) }
                val here = if (session.isCurrent) stringResource(R.string.site_account_session_here) else null
                val about = listOfNotNull(here, since).joinToString(" · ")
                if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!session.isCurrent) TextButton(onClick = { asking = session.id }) { Text(stringResource(R.string.site_account_session_end)) }
        }
    }
    if (others.size > 1) OutlinedButton(onClick = { asking = ALL }) { Text(stringResource(R.string.site_account_sessions_end_all)) }
    val chosen = if (asking == ALL) others else others.filter { it.id == asking }
    if (chosen.isNotEmpty()) Question(
        stringResource(if (asking == ALL) R.string.site_account_sessions_question else R.string.site_account_session_question),
        stringResource(R.string.site_account_session_next), stringResource(R.string.site_account_session_end), { asking = null },
    ) { onEnd(chosen) }
}

@Composable
private fun Blocked(members: List<BlockedMember>, onUnblock: (BlockedMember) -> Unit) {
    val nav = LocalAppNav.current
    var shown by rememberSaveable { mutableIntStateOf(BLOCKED_STEP) }
    Label(stringResource(R.string.site_account_group_blocked))
    if (members.isEmpty()) Text(stringResource(R.string.site_account_blocked_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    members.take(shown).forEach { m ->
        val path = m.path
        Row(Modifier.fillMaxWidth().then(if (path != null) Modifier.clickable { nav.profile(path, m.name) } else Modifier).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            InitialAvatar(m.name, 40.dp, m.imageUrl)
            Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
            TextButton(onClick = { onUnblock(m) }) { Text(stringResource(R.string.site_account_unblock)) }
        }
    }
    val more = members.size - shown
    if (more > 0) TextButton(onClick = { shown += BLOCKED_STEP }) { Text(pluralStringResource(R.plurals.site_account_blocked_more, more, more)) }
}

@Composable
private fun Question(title: String, text: String, yes: String, onDismiss: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = { onDismiss(); onYes() }) { Text(yes) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
)

/** The site's "2026-12-27 21:20:19" (UTC) as a date and time here; as it is if it has another form one day. */
internal fun localTime(site: String): String = runCatching {
    LocalDateTime.parse(site.trim().replace(' ', 'T')).atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(AppLanguages.locale))
}.getOrDefault(site)

private const val ALL = -1L
private const val BLOCKED_STEP = 20
