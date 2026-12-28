package red.elevated.phmobile.ui.screens

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.ui.graphics.vector.ImageVector
import red.elevated.phmobile.R

/** The pages of the settings, in the order of the list. The name is the navigation argument: settings?cat=ACCOUNTS. */
enum class SettingsPage(val icon: ImageVector, @StringRes val title: Int, @StringRes val summary: Int) {
    ACCOUNTS(Icons.Default.AccountCircle, R.string.settings_accounts_title, R.string.settings_accounts_summary),
    SITE_ACCOUNT(Icons.Default.ManageAccounts, R.string.settings_site_title, R.string.settings_site_summary),
    APPEARANCE(Icons.Default.Palette, R.string.settings_appearance_title, R.string.settings_appearance_summary),
    LANGUAGE(Icons.Default.Language, R.string.settings_language_title, R.string.settings_language_summary),
    PRIVACY(Icons.Default.Lock, R.string.settings_privacy_title, R.string.settings_privacy_summary),
    VPN(Icons.Default.VpnKey, R.string.vpn_title, R.string.vpn_summary),
    HIDDEN(Icons.Default.VisibilityOff, R.string.settings_hidden_title, R.string.settings_hidden_summary),
    NOTIFICATIONS(Icons.Default.Notifications, R.string.settings_notices_title, R.string.settings_notices_summary),
    BOTTOM_BAR(Icons.Default.Dashboard, R.string.settings_bar_title, R.string.settings_bar_summary),
    VIDEO_QUALITY(Icons.Default.HighQuality, R.string.settings_quality_title, R.string.settings_quality_summary),
    PLAYBACK(Icons.Default.PlayCircle, R.string.settings_playback_title, R.string.settings_playback_summary),
    STREAMING(Icons.Default.Cast, R.string.settings_streaming_title, R.string.settings_streaming_summary),
    GESTURES(Icons.Default.TouchApp, R.string.settings_gestures_title, R.string.settings_gestures_summary),
    LAYOUT(Icons.Default.ViewAgenda, R.string.settings_layout_title, R.string.settings_layout_summary),
    PREVIEWS(Icons.Default.Movie, R.string.settings_previews_title, R.string.settings_previews_summary),
    AD_BLOCKING(Icons.Default.Block, R.string.settings_ads_title, R.string.settings_ads_summary),
    DOWNLOADS(Icons.Default.Download, R.string.settings_downloads_title, R.string.settings_downloads_summary),
    HISTORY(Icons.Default.History, R.string.settings_history_title, R.string.settings_history_summary),
    BACKUP(Icons.Default.SettingsBackupRestore, R.string.settings_backup_title, R.string.settings_backup_summary),
    ABOUT(Icons.Default.Info, R.string.settings_about_title, R.string.settings_about_summary),
    ;

    companion object {
        fun of(name: String?): SettingsPage? = entries.firstOrNull { it.name == name }
    }
}
