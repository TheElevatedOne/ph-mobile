package red.elevated.phmobile.ui.screens

import androidx.compose.runtime.Composable
import red.elevated.phmobile.data.Settings

/** Settings → Notifications. Those of downloads belong to the download and need no setting. */
@Composable
internal fun NotificationsPage(@Suppress("UNUSED_PARAMETER") settings: Settings) = NewVideosSettings()
