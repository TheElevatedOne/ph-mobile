package red.elevated.phmobile.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.data.DownloadNotifications
import red.elevated.phmobile.data.NewVideos
import red.elevated.phmobile.ui.theme.accentBorder

/** The settings of the notification about new videos ([NewVideos]), as a group of a settings page. */
@Composable
internal fun NewVideosSettings() {
    val context = LocalContext.current
    val config by remember { NewVideos.config(context) }.collectAsState()
    val lock by context.container.lock.config.collectAsState()
    var allowed by remember { mutableStateOf(DownloadNotifications.allowed(context)) }
    var refused by remember { mutableStateOf(false) }
    // The user may come back from the phone's settings with another answer.
    LifecycleResumeEffect(Unit) { allowed = DownloadNotifications.allowed(context); onPauseOrDispose { } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = DownloadNotifications.allowed(context)
        refused = !allowed
        if (allowed) NewVideos.set(context, config.copy(on = true))
    }

    Label(stringResource(R.string.new_videos_title))
    SwitchRow(stringResource(R.string.new_videos_switch), stringResource(R.string.new_videos_switch_hint), config.on) { on ->
        when {
            !on || allowed -> NewVideos.set(context, config.copy(on = on))
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> refused = true
        }
    }
    if (!allowed && (refused || config.on)) {
        Text(stringResource(R.string.new_videos_off), color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { openNotificationSettings(context) }) { Text(stringResource(R.string.new_videos_settings)) }
    }
    if (!config.on) return
    SwitchRow(
        stringResource(R.string.new_videos_names), stringResource(if (lock == null) R.string.new_videos_names_hint else R.string.new_videos_names_locked),
        config.names && lock == null, enabled = lock == null,
    ) { NewVideos.set(context, config.copy(names = it)) }
    Label(stringResource(R.string.new_videos_every))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val outline = accentBorder()
        NewVideos.HOURS.forEach { h ->
            FilterChip(
                selected = config.hours == h, onClick = { NewVideos.set(context, config.copy(hours = h)) }, label = { Text(pluralStringResource(R.plurals.new_videos_hours, h, h)) },
                border = if (outline != null && config.hours == h) outline else FilterChipDefaults.filterChipBorder(true, config.hours == h),
            )
        }
    }
}

private fun openNotificationSettings(context: Context) {
    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(i) }.onFailure { AppLog.w("new-videos", "no notification settings", it) }
}
