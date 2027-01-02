package red.elevated.phmobile.ui.screens

import red.elevated.phmobile.extractor.model.HomemadeRule
import red.elevated.phmobile.ui.components.NameText
import red.elevated.phmobile.ui.components.TextAndActions
import red.elevated.phmobile.ui.labelRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.ui.components.AccountPicture
import red.elevated.phmobile.ui.components.AccountPictureSheet
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.FilterListRepository
import red.elevated.phmobile.data.PreviewMode
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.ThemeMode
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.video.fmtSpeed
import kotlinx.coroutines.launch
import android.content.Context
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
private fun qualities() = listOf(-1 to stringResource(R.string.settings_quality_highest), 1080 to "1080p", 720 to "720p", 480 to "480p", 240 to "240p", 0 to stringResource(R.string.settings_quality_site))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(settings: Settings, page: SettingsPage? = null, onPage: (SettingsPage) -> Unit = {}) {
    val c = LocalContext.current.container
    val s = c.settings
    val scope = rememberCoroutineScope()
    val accounts by c.accounts.accounts.collectAsState()
    val active by c.accounts.active.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    fun set(block: suspend () -> Unit) { scope.launch { block() } }

    // YouTube-style: a list of categories, each its own navigation destination (settings?cat=…).
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (page == null) SettingsPage.entries.forEach { p -> CategoryRow(p.icon, stringResource(p.title), stringResource(p.summary)) { onPage(p) } }
        if (page == SettingsPage.LANGUAGE) LanguagePage(settings)
        if (page == SettingsPage.SITE_ACCOUNT) SiteAccountPage(settings)
        if (page == SettingsPage.HIDDEN) HiddenVideosPage(settings)
        if (page == SettingsPage.NOTIFICATIONS) NotificationsPage(settings)
        if (page == SettingsPage.STREAMING) StreamingPage(settings)
        if (page == SettingsPage.VPN) VpnPage()
        if (page == SettingsPage.ACCOUNTS) {
            var picture by rememberSaveable { mutableStateOf<String?>(null) }
            picture?.let { AccountPictureSheet(it, onDismiss = { picture = null }) }
            accounts.forEach { acc ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = acc.username != active) { c.switchAccount(acc.username) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountPicture(acc.username, 40.dp, Modifier.clickable(onClickLabel = stringResource(R.string.account_picture_title, acc.username)) { picture = acc.username })
                    TextAndActions(Modifier.weight(1f).padding(start = 12.dp), actions = {
                        if (acc.hasPassword) TextButton(onClick = { c.accounts.forgetPassword(acc.username) }) { Text(stringResource(R.string.settings_accounts_forget_password)) }
                        if (acc.username != active) TextButton(onClick = { c.removeAccount(acc.username) }) { Text(stringResource(R.string.common_remove)) }
                    }) {
                        Column {
                            Text(acc.username)
                            Text(
                                when {
                                    acc.username == active -> stringResource(R.string.settings_accounts_active)
                                    acc.hasSession -> stringResource(R.string.settings_accounts_switch)
                                    else -> stringResource(R.string.settings_accounts_signed_out)
                                },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (acc.username == active) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { c.addAccount() }) { Text(stringResource(R.string.library_add_account)) }
                OutlinedButton(onClick = { c.logout() }) { Text(stringResource(R.string.settings_accounts_log_out)) }
            }
        }
        if (page == SettingsPage.BOTTOM_BAR) {
            val chosen = red.elevated.phmobile.ui.bottomTabs(settings.bottomTabs).map { it.id }
            fun save(list: List<String>) = set { s.setBottomTabs(list) }
            Text(stringResource(R.string.settings_bar_about),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Label(stringResource(R.string.settings_bar_chosen))
            // The arrows are up and down here; on the bar that is left and right, the other way round in Arabic.
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val (moveUp, moveDown) = listOf(R.string.settings_bar_move_left, R.string.settings_bar_move_right).let { if (rtl) it.reversed() else it }
            chosen.forEachIndexed { i, id ->
                val d = red.elevated.phmobile.ui.NAV_DESTS.first { it.id == id }
                val name = stringResource(d.label)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}.", modifier = Modifier.width(24.dp))
                    if (d.icon != 0) red.elevated.phmobile.ui.NavIcon(d) else Icon(Icons.Default.AccountCircle, null, Modifier.size(28.dp))
                    NameText(name, MaterialTheme.typography.bodyLarge, Modifier.weight(1f).padding(start = 12.dp))
                    IconButton(onClick = { save(chosen.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, stringResource(moveUp, name))
                    }
                    IconButton(onClick = { save(chosen.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < chosen.size - 1) {
                        Icon(Icons.Default.KeyboardArrowDown, stringResource(moveDown, name))
                    }
                    IconButton(onClick = { save(chosen - id) }, enabled = id != "library") { Icon(Icons.Default.Close, stringResource(R.string.settings_bar_remove, name)) }
                }
            }
            Label(stringResource(R.string.settings_bar_add))
            red.elevated.phmobile.ui.NAV_DESTS.filter { it.id !in chosen }.forEach { d ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = chosen.size < 5) {
                        // New buttons go before "You", which stays last unless moved.
                        val at = chosen.indexOf("library").takeIf { it >= 0 } ?: chosen.size
                        save(chosen.toMutableList().apply { add(at, d.id) })
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Add, null, tint = if (chosen.size < 5) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (d.icon != 0) red.elevated.phmobile.ui.NavIcon(d, Modifier.padding(start = 12.dp), dimmed = chosen.size >= 5)
                    Text(stringResource(d.label), modifier = Modifier.padding(start = 12.dp), color = if (chosen.size < 5) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (chosen.size >= 5) Text(stringResource(R.string.settings_bar_full), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { save(red.elevated.phmobile.data.DEFAULT_TABS) }) { Text(stringResource(R.string.settings_bar_reset)) }
        }
        if (page == SettingsPage.APPEARANCE) {
            val material = settings.uiStyle == red.elevated.phmobile.data.UiStyle.MATERIAL
            val wallpaper = material && settings.wallpaperColors && android.os.Build.VERSION.SDK_INT >= 31
            Label(stringResource(R.string.settings_style))
            Chips(listOf(red.elevated.phmobile.data.UiStyle.DEFAULT to stringResource(R.string.settings_style_default), red.elevated.phmobile.data.UiStyle.MATERIAL to stringResource(R.string.settings_style_material)), settings.uiStyle) { set { s.setUiStyle(it) } }
            Text(stringResource(if (material) R.string.settings_style_material_about else R.string.settings_style_default_about),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (material && android.os.Build.VERSION.SDK_INT >= 31) Toggle(stringResource(R.string.settings_wallpaper), stringResource(R.string.settings_wallpaper_about),
                settings.wallpaperColors) { set { s.setWallpaperColors(it) } }
            Label(stringResource(R.string.settings_theme))
            Chips(listOf(ThemeMode.AMOLED to stringResource(R.string.settings_theme_amoled), ThemeMode.DARK to stringResource(if (material) R.string.settings_theme_dark else R.string.settings_theme_dark_grey), ThemeMode.LIGHT to stringResource(R.string.settings_theme_light), ThemeMode.SYSTEM to stringResource(R.string.settings_theme_system)), settings.theme) { set { s.setTheme(it) } }
            Label(stringResource(if (wallpaper) R.string.settings_accent_wallpaper else R.string.settings_accent))
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ACCENTS.forEach { (argb, nameRes) ->
                    val name = stringResource(nameRes)
                    val selected = !settings.accentCustom && settings.accent == argb
                    Box(
                        Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(androidx.compose.ui.graphics.Color(argb))
                            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.CircleShape) else Modifier)
                            .clickable { set { s.setAccent(argb) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Default.Check, stringResource(R.string.color_selected, name), tint = androidx.compose.ui.graphics.Color.Black)
                        else androidx.compose.foundation.layout.Spacer(Modifier.semantics { contentDescription = name })
                    }
                }
                // "Custom": a rainbow circle; picks the newest saved custom colour (or opens the editor when there is none).
                var editor by remember { mutableStateOf(false) }
                Box(
                    Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(androidx.compose.ui.graphics.Brush.sweepGradient((0..6).map { androidx.compose.ui.graphics.Color.hsl(it * 60f % 360f, 1f, 0.5f) }))
                        .then(if (settings.accentCustom) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.CircleShape) else Modifier)
                        .clickable { if (settings.customAccents.isEmpty()) editor = true else set { s.useCustomAccent(null) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (settings.accentCustom) Icons.Default.Check else Icons.Default.Edit,
                        if (settings.accentCustom) stringResource(R.string.color_selected, stringResource(R.string.color_custom)) else stringResource(R.string.color_custom), tint = androidx.compose.ui.graphics.Color.White)
                }
                if (editor) red.elevated.phmobile.ui.components.ColorWheelDialog(settings.accent, onDismiss = { editor = false }) {
                    editor = false; set { s.addCustomAccent(it) }
                }
            }
            // For every accent (preset or custom): outline accent-filled controls.
            Toggle(stringResource(R.string.settings_outline), stringResource(R.string.settings_outline_about),
                settings.accentOutline) { set { s.setAccentOutline(it) } }
            if (settings.accentCustom) {
                var editor by remember { mutableStateOf(false) }
                Label(stringResource(R.string.settings_colors))
                // The last few colours set with the editor, newest first; tap one to switch back to it.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    settings.customAccents.forEachIndexed { i, argb ->
                        red.elevated.phmobile.ui.components.ColorSwatch(argb, argb == settings.accent, stringResource(R.string.settings_colors_number, i + 1),
                            Modifier.clickable { set { s.useCustomAccent(argb) } })
                    }
                }
                OutlinedButton(onClick = { editor = true }) {
                    Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Text(stringResource(R.string.settings_colors_edit), Modifier.padding(start = 8.dp))
                }
                Text(pluralStringResource(R.plurals.settings_colors_about, red.elevated.phmobile.data.MAX_CUSTOM_ACCENTS, red.elevated.phmobile.data.MAX_CUSTOM_ACCENTS),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (editor) red.elevated.phmobile.ui.components.ColorWheelDialog(settings.accent, onDismiss = { editor = false }) {
                    editor = false; set { s.addCustomAccent(it) }
                }
            }
        }
        if (page == SettingsPage.VIDEO_QUALITY) {
            Label(stringResource(R.string.settings_quality_wifi))
            Chips(qualities(), settings.qualityWifi) { set { s.setQualityWifi(it) } }
            Label(stringResource(R.string.settings_quality_mobile))
            Chips(qualities(), settings.qualityMobile) { set { s.setQualityMobile(it) } }
        }
        if (page == SettingsPage.PLAYBACK) {
            Toggle(stringResource(R.string.settings_background), stringResource(R.string.settings_background_about), settings.backgroundPlayback) { set { s.setBackgroundPlayback(it) } }
            Toggle(stringResource(R.string.settings_pip), stringResource(R.string.settings_pip_about), settings.autoPip) { set { s.setAutoPip(it) } }
            Toggle(stringResource(R.string.settings_autoplay), stringResource(R.string.settings_autoplay_about), settings.autoplayNext) { set { s.setAutoplayNext(it) } }
            Toggle(stringResource(R.string.settings_mute), stringResource(R.string.settings_mute_about), settings.muteByDefault) { set { s.setMuteByDefault(it) } }
            Toggle(stringResource(R.string.settings_resume), null, settings.resumePlayback) { set { s.setResumePlayback(it) } }
            Toggle(stringResource(R.string.settings_speed), stringResource(R.string.settings_speed_about), settings.rememberSpeed) { set { s.setRememberSpeed(it) } }
            Toggle(stringResource(R.string.settings_rotate), stringResource(R.string.settings_rotate_about), settings.autoFullscreenOnRotate) { set { s.setAutoFullscreenOnRotate(it) } }
        }
        if (page == SettingsPage.GESTURES) {
            Toggle(stringResource(R.string.settings_raise_seek), stringResource(R.string.settings_raise_seek_about),
                settings.raiseSeekBar) { set { s.setRaiseSeekBar(it) } }
            Label(stringResource(R.string.settings_double_tap))
            Chips(listOf(5, 10, 15, 30).map { it to stringResource(R.string.settings_seconds, it) }, settings.doubleTapSeconds) { set { s.setDoubleTapSeconds(it) } }
            Toggle(stringResource(R.string.settings_swipe_brightness), stringResource(R.string.settings_swipe_brightness_about), settings.swipeBrightness) { set { s.setSwipeBrightness(it) } }
            Toggle(stringResource(R.string.settings_swipe_volume), stringResource(R.string.settings_swipe_volume_about), settings.swipeVolume) { set { s.setSwipeVolume(it) } }
            Toggle(stringResource(R.string.settings_hold_speed), stringResource(R.string.settings_hold_speed_about), settings.holdForSpeed) { set { s.setHoldForSpeed(it) } }
            if (settings.holdForSpeed) Chips(listOf(1.5f, 2f, 3f).map { it to fmtSpeed(it) }, settings.holdSpeed) { set { s.setHoldSpeed(it) } }
        }
        if (page == SettingsPage.LAYOUT) {
            Toggle(stringResource(R.string.settings_intro), stringResource(R.string.settings_intro_about), settings.introAnimation) { set { s.setIntroAnimation(it) } }
            Toggle(stringResource(R.string.settings_seek_thumbnails), stringResource(R.string.settings_seek_thumbnails_about), settings.seekThumbnails) { set { s.setSeekThumbnails(it) } }
            Toggle(stringResource(R.string.settings_hide_comments), null, settings.hideComments) { set { s.setHideComments(it) } }
            Toggle(stringResource(R.string.settings_hide_related), null, settings.hideRelated) { set { s.setHideRelated(it) } }
            Toggle(stringResource(R.string.settings_marks), stringResource(R.string.settings_marks_about), settings.uploaderMarks) { set { s.setUploaderMarks(it) } }
            Label(stringResource(R.string.settings_homemade))
            Chips(HomemadeRule.entries.map { it to stringResource(it.labelRes) }, settings.homemade) { set { s.setHomemade(it) } }
            Text(stringResource(R.string.settings_homemade_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (page == SettingsPage.PREVIEWS) {
            Chips(listOf(PreviewMode.HOLD to stringResource(R.string.settings_previews_hold), PreviewMode.AUTOPLAY_ON_SCROLL to stringResource(R.string.settings_previews_scroll), PreviewMode.OFF to stringResource(R.string.settings_previews_off)), settings.previewMode) { set { s.setPreviewMode(it) } }
            Toggle(stringResource(R.string.settings_previews_wifi), null, settings.wifiOnlyPreviews) { set { s.setWifiOnlyPreviews(it) } }
        }
        if (page == SettingsPage.AD_BLOCKING) {
            val fs by c.filters.status.collectAsState()
            Text(
                stringResource(R.string.settings_ads_about),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                when {
                    fs.updating -> stringResource(R.string.settings_ads_updating)
                    fs.rules == 0 -> stringResource(R.string.settings_ads_missing)
                    else -> pluralStringResource(R.plurals.settings_ads_rules, fs.rules, NumberFormat.getIntegerInstance(AppLanguages.locale).format(fs.rules),
                        DateFormat.getDateInstance(DateFormat.DEFAULT, AppLanguages.locale).format(Date(fs.updatedAt)))
                },
            )
            if (fs.failed > 0) Text(pluralStringResource(R.plurals.settings_ads_failed, fs.failed, fs.failed, FilterListRepository.LISTS.size), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { c.filters.update() }, enabled = !fs.updating) { Text(stringResource(R.string.settings_ads_update)) }
        }
        if (page == SettingsPage.DOWNLOADS) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val resources = LocalResources.current
            var scanning by remember { mutableStateOf(false) }
            fun scan(tree: String) {
                scanning = true
                scope.launch {
                    val n = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { c.downloads.importFolder(tree) }.getOrDefault(0) }
                    scanning = false
                    c.playback.message(if (n == 0) resources.getString(R.string.settings_folder_none_found) else resources.getQuantityString(R.plurals.settings_folder_found, n, n))
                }
            }
            val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null) {
                    context.contentResolver.takePersistableUriPermission(uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    set { s.setDownloadDir(uri.toString()) }
                    // A folder used before (e.g. before reinstalling): bring its videos back into Downloads.
                    scan(uri.toString())
                }
            }
            Label(stringResource(R.string.settings_folder))
            Text(red.elevated.phmobile.ui.components.folderLabel(context, settings.downloadDir), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.settings_folder_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { pick.launch(null) }) { Text(stringResource(R.string.settings_folder_choose)) }
                if (settings.downloadDir != null) OutlinedButton(onClick = { set { s.setDownloadDir(null) } }) { Text(stringResource(R.string.settings_folder_app)) }
            }
            settings.downloadDir?.let { tree ->
                OutlinedButton(onClick = { scan(tree) }, enabled = !scanning) { Text(stringResource(if (scanning) R.string.settings_folder_finding else R.string.settings_folder_find)) }
                Text(stringResource(R.string.settings_folder_find_about),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (settings.downloadDir == null) Text(stringResource(R.string.settings_folder_app_about),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Label(stringResource(R.string.settings_notifications))
            val notifOk = red.elevated.phmobile.data.DownloadNotifications.allowed(context)
            Text(stringResource(if (notifOk) R.string.settings_notifications_on else R.string.settings_notifications_off),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!notifOk) OutlinedButton(onClick = {
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            }) { Text(stringResource(R.string.settings_notifications_open)) }
            Label(stringResource(R.string.settings_names))
            Chips(red.elevated.phmobile.data.NameStyle.entries.map { it to stringResource(it.label) }, settings.downloadNameStyle) { set { s.setDownloadNameStyle(it) } }
            Toggle(stringResource(R.string.settings_metadata), stringResource(R.string.settings_metadata_about),
                settings.downloadMetadata) { set { s.setDownloadMetadata(it) } }
        }
        if (page == SettingsPage.PRIVACY) PrivacyPage(settings)
        if (page == SettingsPage.BACKUP) BackupPage()
        if (page == SettingsPage.ABOUT) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val resources = LocalResources.current
            val version = remember {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
            }
            Text("${stringResource(R.string.app_client_name)} $version", style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.about_unofficial),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Where the app comes from: its source and the repository that updates it.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    R.string.about_app_github to "https://github.com/TheElevatedOne/ph-mobile",
                    R.string.about_app_fdroid to "https://droid.elevated.red",
                ).forEach { (title, url) ->
                    OutlinedButton(onClick = { red.elevated.phmobile.ui.Links.browser(context, url) }) { Text(stringResource(title)) }
                }
            }
            Label(stringResource(R.string.about_site))
            val nav = red.elevated.phmobile.ui.LocalAppNav.current
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    R.string.about_site_support to "/support",
                    R.string.about_site_report to "/content-removal",
                    R.string.about_site_terms to "/information",
                ).forEach { (title, path) ->
                    val name = stringResource(title)
                    OutlinedButton(onClick = { nav.page("sitepage?url=${android.net.Uri.encode(path)}&title=${android.net.Uri.encode(name)}") }) { Text(name) }
                }
            }
            Label(stringResource(R.string.about_filters))
            listOf(
                R.string.about_filters_ublock,
                R.string.about_filters_easylist,
                R.string.about_filters_lowe,
            ).forEach { Bullet(stringResource(it)) }
            Label(stringResource(R.string.about_diagnostics))
            Text(stringResource(R.string.about_log_about),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            var showLog by remember { mutableStateOf(false) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { showLog = true }) { Text(stringResource(R.string.about_log_view)) }
                OutlinedButton(onClick = {
                    val f = red.elevated.phmobile.data.AppLog.file ?: return@OutlinedButton
                    if (!f.exists()) return@OutlinedButton
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(android.content.Intent.createChooser(send, resources.getString(R.string.about_log_share)))
                }) { Text(stringResource(R.string.about_log_share)) }
                OutlinedButton(onClick = { red.elevated.phmobile.data.AppLog.clear() }) { Text(stringResource(R.string.common_clear)) }
            }
            if (showLog) {
                val text = remember { red.elevated.phmobile.data.AppLog.tail() }
                AlertDialog(
                    onDismissRequest = { showLog = false },
                    title = { Text(stringResource(R.string.about_log_title)) },
                    text = {
                        Text(text.ifEmpty { stringResource(R.string.about_log_empty) }, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()))
                    },
                    confirmButton = { TextButton(onClick = { showLog = false }) { Text(stringResource(R.string.common_close)) } },
                )
            }
            Label(stringResource(R.string.about_libraries))
            listOf(
                R.string.about_libraries_google,
                R.string.about_libraries_square,
                R.string.about_libraries_jsoup,
                R.string.about_libraries_vpn,
            ).forEach { Bullet(stringResource(it)) }
        }
        if (page == SettingsPage.HISTORY) {
            Toggle(stringResource(R.string.settings_history_keep), null, settings.saveHistory) { set { s.setSaveHistory(it) } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(onClick = { c.library.clear() }) { Text(stringResource(R.string.settings_history_clear)) }
                OutlinedButton(onClick = { set { s.clearSearches(red.elevated.phmobile.data.AccountKey.of(c.accounts.active.value)) } }) { Text(stringResource(R.string.settings_searches_clear)) }
            }
            OutlinedButton(onClick = { confirmReset = true }) { Text(stringResource(R.string.settings_reset)) }
            Text(
                stringResource(R.string.settings_reset_about),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.settings_reset_title)) },
            text = { Text(stringResource(R.string.settings_reset_text)) },
            confirmButton = { TextButton(onClick = { confirmReset = false; scope.launch { c.resetApp() } }) { Text(stringResource(R.string.settings_reset_confirm)) } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun CategoryRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, modifier = Modifier.size(24.dp))
        Column(Modifier.padding(start = 20.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Heading of a group on a settings page, set apart from the group above it. */
@Composable
internal fun Label(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Chips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val outline = red.elevated.phmobile.ui.theme.accentBorder()
        options.forEach { (v, l) ->
            FilterChip(selected = selected == v, onClick = { onSelect(v) }, label = { Text(l) },
                border = if (outline != null && selected == v) outline else androidx.compose.material3.FilterChipDefaults.filterChipBorder(true, selected == v))
        }
    }
}

@Composable
private fun Toggle(label: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) = SwitchRow(label, description, checked, onChange = onChange)

/** Accent presets (ARGB, name). Orange is the default. */
private val ACCENTS = listOf(
    0xFFFF9000 to R.string.color_orange, 0xFFFF3B30 to R.string.color_red, 0xFFFF2D7A to R.string.color_pink, 0xFFAF52DE to R.string.color_purple,
    0xFF0A84FF to R.string.color_blue, 0xFF30B0C7 to R.string.color_teal, 0xFF34C759 to R.string.color_green, 0xFFFFD60A to R.string.color_yellow,
)

/**
 * Export / import (BackupManager). Accounts are optional and always encrypted with a password chosen here;
 * importing them signs those accounts in on this device without a login.
 */
@Composable
private fun BackupPage() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val scope = rememberCoroutineScope()
    var includeAccounts by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var pendingImport by remember { mutableStateOf<android.net.Uri?>(null) }
    var importPassword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    val create = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            runCatching { c.backup.export(uri, if (includeAccounts) password.toCharArray() else null) }
                .onSuccess { c.playback.message(resources.getString(R.string.backup_saved)) }
                .onFailure { c.playback.message(resources.getString(R.string.backup_failed, context.errorText(it))) }
            busy = false
            password = ""
        }
    }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { c.backup.peek(uri) }
                .onSuccess { p -> if (p.hasAccounts) pendingImport = uri else restore(context, uri, null) { busy = it } }
                .onFailure { c.playback.message(resources.getString(R.string.backup_unreadable, context.errorText(it))) }
        }
    }

    Label(stringResource(R.string.backup_export))
    Text(stringResource(R.string.backup_export_about),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Toggle(stringResource(R.string.backup_accounts), stringResource(R.string.backup_accounts_about), includeAccounts) { includeAccounts = it }
    if (includeAccounts) OutlinedTextField(password, { password = it }, label = { Text(stringResource(R.string.backup_password_new)) }, singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    OutlinedButton(
        enabled = !busy && (!includeAccounts || password.length >= 8),
        onClick = { create.launch("pornhub-mobile-${java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())}.phbackup") },
    ) { Text(stringResource(R.string.backup_export_button)) }

    Label(stringResource(R.string.backup_import))
    Text(stringResource(R.string.backup_import_about),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(enabled = !busy, onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "*/*")) }) { Text(stringResource(R.string.backup_import_button)) }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text(stringResource(R.string.backup_restore_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.backup_restore_text))
                    OutlinedTextField(importPassword, { importPassword = it }, label = { Text(stringResource(R.string.backup_password)) }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(enabled = importPassword.isNotEmpty(), onClick = {
                    val pw = importPassword.toCharArray(); pendingImport = null; importPassword = ""
                    scope.launch { restore(context, uri, pw) { busy = it } }
                }) { Text(stringResource(R.string.backup_restore_all)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null; importPassword = ""; scope.launch { restore(context, uri, null) { busy = it } } }) { Text(stringResource(R.string.backup_restore_skip)) }
            },
        )
    }
}

private suspend fun restore(context: Context, uri: android.net.Uri, password: CharArray?, busy: (Boolean) -> Unit) {
    val c = context.container
    busy(true)
    runCatching { c.backup.import(uri, password) }
        .onSuccess { c.playback.message(context.getString(R.string.backup_restored)) }
        .onFailure { c.playback.message(context.getString(R.string.backup_restore_failed, context.errorText(it))) }
    busy(false)
}

/** A line of a list. The dot has its own place, so that it is on the right in Arabic, also before names in Latin letters. */
@Composable
private fun Bullet(text: String) = Row {
    Text("•", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 6.dp).clearAndSetSemantics { })
    Text(text, style = MaterialTheme.typography.bodySmall)
}
