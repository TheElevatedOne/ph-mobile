package red.elevated.phmobile.ui.screens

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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Download
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Palette
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.container
import red.elevated.phmobile.data.PreviewMode
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.ThemeMode
import kotlinx.coroutines.launch

private val QUALITIES = listOf(-1 to "Highest", 1080 to "1080p", 720 to "720p", 480 to "480p", 240 to "240p", 0 to "Site default")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(settings: Settings, category: String? = null, onCategory: (String) -> Unit = {}) {
    val c = LocalContext.current.container
    val s = c.settings
    val scope = rememberCoroutineScope()
    val accounts by c.accounts.accounts.collectAsState()
    val active by c.accounts.active.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    fun set(block: suspend () -> Unit) { scope.launch { block() } }

    // YouTube-style: a list of categories, each its own navigation destination (settings?cat=…).
    val page = category
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (page == null) {
            CategoryRow(Icons.Default.AccountCircle, "Accounts", "Switch, add or sign out") { onCategory("Accounts") }
            CategoryRow(Icons.Default.Palette, "Appearance", "Theme, accent colour") { onCategory("Appearance") }
            CategoryRow(Icons.Default.Lock, "Privacy", "App lock, app name and icon, site links") { onCategory("Privacy") }
            CategoryRow(Icons.Default.Dashboard, "Bottom bar", "Choose and order up to 5 buttons") { onCategory("Bottom bar") }
            CategoryRow(Icons.Default.HighQuality, "Video quality", "Wi-Fi and mobile data") { onCategory("Video quality") }
            CategoryRow(Icons.Default.PlayCircle, "Playback", "Background, PiP, autoplay, speed") { onCategory("Playback") }
            CategoryRow(Icons.Default.TouchApp, "Gestures", "Double-tap, swipes, hold for speed") { onCategory("Gestures") }
            CategoryRow(Icons.Default.ViewAgenda, "Layout", "Comments, related videos, seek thumbnails") { onCategory("Layout") }
            CategoryRow(Icons.Default.Movie, "Thumbnail previews", "Hold-to-preview, autoplay on scroll") { onCategory("Thumbnail previews") }
            CategoryRow(Icons.Default.Block, "Ad blocking", "uBlock Origin filter lists") { onCategory("Ad blocking") }
            CategoryRow(Icons.Default.Download, "Downloads", "Folder, file names, metadata") { onCategory("Downloads") }
            CategoryRow(Icons.Default.History, "History & data", "Watch and search history, reset") { onCategory("History & data") }
            CategoryRow(Icons.Default.SettingsBackupRestore, "Backup & restore", "Export or import settings, history, accounts") { onCategory("Backup & restore") }
            CategoryRow(Icons.Default.Info, "About", "Version, filter lists and licences") { onCategory("About") }
        }
        if (page == "Accounts") {
            accounts.forEach { acc ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = acc.username != active) { c.switchAccount(acc.username) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.AccountCircle, null)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(acc.username)
                        Text(
                            when {
                                acc.username == active -> "Active"
                                acc.hasSession -> "Tap to switch"
                                else -> "Signed out — tap to sign in"
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (acc.username == active) Icon(Icons.Default.Check, "Active", tint = MaterialTheme.colorScheme.primary)
                    if (acc.hasPassword) TextButton(onClick = { c.accounts.forgetPassword(acc.username) }) { Text("Forget password") }
                    if (acc.username != active) TextButton(onClick = { c.accounts.remove(acc.username) }) { Text("Remove") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { c.addAccount() }) { Text("Add account") }
                OutlinedButton(onClick = { c.logout() }) { Text("Log out") }
            }
        }
        if (page == "Bottom bar") {
            val chosen = red.elevated.phmobile.ui.bottomTabs(settings.bottomTabs).map { it.id }
            fun save(list: List<String>) = set { s.setBottomTabs(list) }
            Text("Up to 5 buttons, in this order. \"You\" always stays (it holds your account and Settings).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Label("On the bar")
            chosen.forEachIndexed { i, id ->
                val d = red.elevated.phmobile.ui.NAV_DESTS.first { it.id == id }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}.", modifier = Modifier.width(24.dp))
                    if (d.icon != 0) red.elevated.phmobile.ui.NavIcon(d) else Icon(Icons.Default.AccountCircle, null, Modifier.size(28.dp))
                    Text(d.label, modifier = Modifier.weight(1f).padding(start = 12.dp))
                    IconButton(onClick = { save(chosen.toMutableList().apply { add(i - 1, removeAt(i)) }) }, enabled = i > 0) {
                        Icon(Icons.Default.KeyboardArrowUp, "Move ${d.label} left")
                    }
                    IconButton(onClick = { save(chosen.toMutableList().apply { add(i + 1, removeAt(i)) }) }, enabled = i < chosen.size - 1) {
                        Icon(Icons.Default.KeyboardArrowDown, "Move ${d.label} right")
                    }
                    IconButton(onClick = { save(chosen - id) }, enabled = id != "library") { Icon(Icons.Default.Close, "Remove ${d.label}") }
                }
            }
            Label("Add")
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
                    Text(d.label, modifier = Modifier.padding(start = 12.dp), color = if (chosen.size < 5) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (chosen.size >= 5) Text("The bar is full. Remove a button to add another.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { save(red.elevated.phmobile.data.DEFAULT_TABS) }) { Text("Reset to Home, Shorts, Explore, You") }
        }
        if (page == "Appearance") {
            val material = settings.uiStyle == red.elevated.phmobile.data.UiStyle.MATERIAL
            val wallpaper = material && settings.wallpaperColors && android.os.Build.VERSION.SDK_INT >= 31
            Label("Style")
            Chips(listOf(red.elevated.phmobile.data.UiStyle.DEFAULT to "Default", red.elevated.phmobile.data.UiStyle.MATERIAL to "Material You"), settings.uiStyle) { set { s.setUiStyle(it) } }
            Text(if (material) "Material 3: tinted surfaces, a labelled bottom bar, colours that follow your wallpaper or accent."
                else "The app's own look. Material You switches to Android's Material 3 design.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (material && android.os.Build.VERSION.SDK_INT >= 31) Toggle("Use wallpaper colours", "Off: the colours are built from the accent colour below.",
                settings.wallpaperColors) { set { s.setWallpaperColors(it) } }
            Label("Theme")
            Chips(listOf(ThemeMode.AMOLED to "AMOLED black", ThemeMode.DARK to (if (material) "Dark" else "Dark grey"), ThemeMode.LIGHT to "Light", ThemeMode.SYSTEM to "System"), settings.theme) { set { s.setTheme(it) } }
            Label(if (wallpaper) "Accent colour (used when wallpaper colours are off)" else "Accent colour")
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ACCENTS.forEach { (argb, name) ->
                    val selected = !settings.accentCustom && settings.accent == argb
                    Box(
                        Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(androidx.compose.ui.graphics.Color(argb))
                            .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, androidx.compose.foundation.shape.CircleShape) else Modifier)
                            .clickable { set { s.setAccent(argb) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Default.Check, "$name (selected)", tint = androidx.compose.ui.graphics.Color.Black)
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
                        if (settings.accentCustom) "Custom (selected)" else "Custom", tint = androidx.compose.ui.graphics.Color.White)
                }
                if (editor) red.elevated.phmobile.ui.components.ColorWheelDialog(settings.accent, onDismiss = { editor = false }) {
                    editor = false; set { s.addCustomAccent(it) }
                }
            }
            // For every accent (preset or custom): outline accent-filled controls.
            Toggle("Outline accent controls", "A thin outline around buttons, switches and the seek bar handle, so a very dark accent (black, dark grey) stays visible.",
                settings.accentOutline) { set { s.setAccentOutline(it) } }
            if (settings.accentCustom) {
                var editor by remember { mutableStateOf(false) }
                Label("Custom colours")
                // The last few colours set with the editor, newest first; tap one to switch back to it.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    settings.customAccents.forEachIndexed { i, argb ->
                        red.elevated.phmobile.ui.components.ColorSwatch(argb, argb == settings.accent, "Custom colour ${i + 1}",
                            Modifier.clickable { set { s.useCustomAccent(argb) } })
                    }
                }
                OutlinedButton(onClick = { editor = true }) {
                    Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Text("Edit colour", Modifier.padding(start = 8.dp))
                }
                Text("Each new colour is added next to the others; the last ${red.elevated.phmobile.data.MAX_CUSTOM_ACCENTS} are kept.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (editor) red.elevated.phmobile.ui.components.ColorWheelDialog(settings.accent, onDismiss = { editor = false }) {
                    editor = false; set { s.addCustomAccent(it) }
                }
            }
        }
        if (page == "Video quality") {
            Label("On Wi-Fi")
            Chips(QUALITIES, settings.qualityWifi) { set { s.setQualityWifi(it) } }
            Label("On mobile data")
            Chips(QUALITIES, settings.qualityMobile) { set { s.setQualityMobile(it) } }
        }
        if (page == "Playback") {
            Toggle("Background playback", "Keep playing with the screen off or the app in the background (media notification).", settings.backgroundPlayback) { set { s.setBackgroundPlayback(it) } }
            Toggle("Picture-in-picture on leave", "Shrink a playing video into a floating window when you leave the app.", settings.autoPip) { set { s.setAutoPip(it) } }
            Toggle("Autoplay next video", "Play the first related video when one ends.", settings.autoplayNext) { set { s.setAutoplayNext(it) } }
            Toggle("Mute videos by default", "Every video starts muted; tap the speaker in the player to unmute.", settings.muteByDefault) { set { s.setMuteByDefault(it) } }
            Toggle("Resume where you left off", null, settings.resumePlayback) { set { s.setResumePlayback(it) } }
            Toggle("Remember playback speed", "Use the last speed you picked for every video.", settings.rememberSpeed) { set { s.setRememberSpeed(it) } }
            Toggle("Fullscreen when rotated", "Turning the phone sideways opens horizontal videos fullscreen.", settings.autoFullscreenOnRotate) { set { s.setAutoFullscreenOnRotate(it) } }
        }
        if (page == "Gestures") {
            Toggle("Raise seek bar above gesture area", "For Shorts and fullscreen videos: lifts the seek bar out of the strip where the phone's home / back swipes run, if taps there don't reach it.",
                settings.raiseSeekBar) { set { s.setRaiseSeekBar(it) } }
            Label("Double-tap to seek")
            Chips(listOf(5 to "5 s", 10 to "10 s", 15 to "15 s", 30 to "30 s"), settings.doubleTapSeconds) { set { s.setDoubleTapSeconds(it) } }
            Toggle("Swipe for brightness", "In fullscreen: vertical swipe on the left third of the screen.", settings.swipeBrightness) { set { s.setSwipeBrightness(it) } }
            Toggle("Swipe for volume", "In fullscreen: vertical swipe on the right third of the screen.", settings.swipeVolume) { set { s.setSwipeVolume(it) } }
            Toggle("Hold for fast playback", "Press and hold the player to play faster until you let go.", settings.holdForSpeed) { set { s.setHoldForSpeed(it) } }
            if (settings.holdForSpeed) Chips(listOf(1.5f to "1.5×", 2f to "2×", 3f to "3×"), settings.holdSpeed) { set { s.setHoldSpeed(it) } }
        }
        if (page == "Layout") {
            Toggle("Intro animation", "Play the opening animation when the app starts. Tap it to skip.", settings.introAnimation) { set { s.setIntroAnimation(it) } }
            Toggle("Seek bar thumbnails", "Show a frame preview while dragging the seek bar.", settings.seekThumbnails) { set { s.setSeekThumbnails(it) } }
            Toggle("Hide comments", null, settings.hideComments) { set { s.setHideComments(it) } }
            Toggle("Hide related videos", null, settings.hideRelated) { set { s.setHideRelated(it) } }
        }
        if (page == "Thumbnail previews") {
            Chips(listOf(PreviewMode.HOLD to "Hold to preview", PreviewMode.AUTOPLAY_ON_SCROLL to "Autoplay on scroll", PreviewMode.OFF to "Off"), settings.previewMode) { set { s.setPreviewMode(it) } }
            Toggle("Previews on Wi-Fi only", null, settings.wifiOnlyPreviews) { set { s.setWifiOnlyPreviews(it) } }
        }
        if (page == "Ad blocking") {
            val fs by c.filters.status.collectAsState()
            Text(
                "Pages are parsed, not displayed, so the site's ads never load. Ad slots, Premium and external (cam, affiliate) " +
                    "links are dropped. The sign-in page, the only place the real site is shown, uses uBlock Origin's default filter lists.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                when {
                    fs.updating -> "Updating filter lists…"
                    fs.rules == 0 -> "Filter lists not downloaded yet"
                    else -> "${"%,d".format(fs.rules)} rules, updated ${java.text.DateFormat.getDateInstance().format(java.util.Date(fs.updatedAt))}"
                },
            )
            fs.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            OutlinedButton(onClick = { c.filters.update() }, enabled = !fs.updating) { Text("Update filter lists") }
        }
        if (page == "Downloads") {
            val context = androidx.compose.ui.platform.LocalContext.current
            var scanning by remember { mutableStateOf(false) }
            fun scan(tree: String) {
                scanning = true
                scope.launch {
                    val n = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { c.downloads.importFolder(tree) }.getOrDefault(0) }
                    scanning = false
                    c.playback.message(if (n == 0) "No new videos found in the folder" else "Added $n video${if (n == 1) "" else "s"} from the folder to Downloads")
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
            Label("Download folder")
            Text(red.elevated.phmobile.ui.components.folderLabel(context, settings.downloadDir), style = MaterialTheme.typography.bodyMedium)
            Text("Pick any folder (e.g. Download/Pornhub) so other apps and your file manager can see the videos. "
                + "The app only gets access to that folder.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pick.launch(null) }) { Text("Choose folder…") }
                if (settings.downloadDir != null) OutlinedButton(onClick = { set { s.setDownloadDir(null) } }) { Text("Use app storage") }
            }
            settings.downloadDir?.let { tree ->
                OutlinedButton(onClick = { scan(tree) }, enabled = !scanning) { Text(if (scanning) "Looking…" else "Find videos already in the folder") }
                Text("Videos downloaded there before (also by an earlier install of the app) are added back to Downloads.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (settings.downloadDir == null) Text("App storage is removed when the app is uninstalled. To keep downloads across reinstalls, pick a folder.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Label("Notifications")
            val notifOk = red.elevated.phmobile.data.DownloadNotifications.allowed(context)
            Text(if (notifOk) "Download progress shows in a notification with Pause and Cancel."
                else "Notifications are off, so download progress only shows on the Downloads page.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!notifOk) OutlinedButton(onClick = {
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            }) { Text("Notification settings…") }
            Label("File names")
            Chips(red.elevated.phmobile.data.NameStyle.entries.map { it to it.label }, settings.downloadNameStyle) { set { s.setDownloadNameStyle(it) } }
            Toggle("Write metadata", "Title, channel, tags, pornstars, upload date, URL and video ID inside the MP4 (no re-encoding).",
                settings.downloadMetadata) { set { s.setDownloadMetadata(it) } }
        }
        if (page == "Privacy") PrivacyPage(settings)
        if (page == "Backup & restore") BackupPage()
        if (page == "About") {
            val context = androidx.compose.ui.platform.LocalContext.current
            val version = remember {
                runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
            }
            Text("PH Mobile $version", style = MaterialTheme.typography.titleMedium)
            Text(
                "Unofficial client for personal use. Not affiliated with or endorsed by the site.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Label("Ad blocking filter lists (downloaded at runtime, not bundled)")
            listOf(
                "uBlock Origin filters, privacy, badware, quick fixes — GPL-3.0 (github.com/uBlockOrigin/uAssets)",
                "EasyList and EasyPrivacy — GPL-3.0 or CC BY-SA 3.0 (easylist.to)",
                "Peter Lowe's ad server list — see pgl.yoyo.org for its terms",
            ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
            Label("Diagnostics")
            Text("The app keeps a small log (no tokens, cookies, passwords or e-mail addresses) to find freezes and errors.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            var showLog by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showLog = true }) { Text("View log") }
                OutlinedButton(onClick = {
                    val f = red.elevated.phmobile.data.AppLog.file ?: return@OutlinedButton
                    if (!f.exists()) return@OutlinedButton
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(android.content.Intent.createChooser(send, "Share log"))
                }) { Text("Share log") }
                OutlinedButton(onClick = { red.elevated.phmobile.data.AppLog.clear() }) { Text("Clear") }
            }
            if (showLog) {
                val text = remember { red.elevated.phmobile.data.AppLog.tail() }
                AlertDialog(
                    onDismissRequest = { showLog = false },
                    title = { Text("App log") },
                    text = {
                        Text(text.ifEmpty { "Empty." }, style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()))
                    },
                    confirmButton = { TextButton(onClick = { showLog = false }) { Text("Close") } },
                )
            }
            Label("Libraries")
            listOf(
                "AndroidX, Jetpack Compose, Media3 — Apache-2.0",
                "OkHttp, Coil, kotlinx.serialization, kotlinx.coroutines — Apache-2.0",
                "jsoup — MIT",
            ).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
        }
        if (page == "History & data") {
            Toggle("Keep watch history", null, settings.saveHistory) { set { s.setSaveHistory(it) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { c.library.clear() }) { Text("Clear watch history") }
                OutlinedButton(onClick = { set { s.clearSearches(red.elevated.phmobile.data.AccountKey.of(c.accounts.active.value)) } }) { Text("Clear search history") }
            }
            OutlinedButton(onClick = { confirmReset = true }) { Text("Reset app") }
            Text(
                "Reset removes all accounts, history and settings, including the 18+ confirmation.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset app?") },
            text = { Text("All accounts, saved passwords, history and settings will be deleted.") },
            confirmButton = { TextButton(onClick = { confirmReset = false; scope.launch { c.resetApp() } }) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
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

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Label(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val outline = red.elevated.phmobile.ui.theme.accentBorder()
        options.forEach { (v, l) ->
            FilterChip(selected = selected == v, onClick = { onSelect(v) }, label = { Text(l) },
                border = if (outline != null && selected == v) outline else androidx.compose.material3.FilterChipDefaults.filterChipBorder(true, selected == v))
        }
    }
}

@Composable
private fun Toggle(label: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary, checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedBorderColor = red.elevated.phmobile.ui.theme.accentBorder()?.let { MaterialTheme.colorScheme.onBackground } ?: Color.Transparent),
        )
    }
}

/** Accent presets (ARGB, label). Orange is the default. */
private val ACCENTS = listOf(
    0xFFFF9000 to "Orange", 0xFFFF3B30 to "Red", 0xFFFF2D7A to "Pink", 0xFFAF52DE to "Purple",
    0xFF0A84FF to "Blue", 0xFF30B0C7 to "Teal", 0xFF34C759 to "Green", 0xFFFFD60A to "Yellow",
)

/**
 * Export / import (BackupManager). Accounts are optional and always encrypted with a password chosen here;
 * importing them signs those accounts in on this device without a login.
 */
@Composable
private fun BackupPage() {
    val context = androidx.compose.ui.platform.LocalContext.current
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
                .onSuccess { c.playback.message("Backup saved") }
                .onFailure { c.playback.message("Backup failed: ${it.message}") }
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
                .onSuccess { p -> if (p.hasAccounts) pendingImport = uri else restore(c, uri, null) { busy = it } }
                .onFailure { c.playback.message("Can't read that file: ${it.message}") }
        }
    }

    Label("Export")
    Text("Saves settings, watch and search history, local favourites / Watch later / likes, changes still waiting to sync and remembered avatars to a file you choose.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Toggle("Include accounts", "Login sessions (and remembered passwords), encrypted with the password below. Anyone with the file and the password can use the accounts.", includeAccounts) { includeAccounts = it }
    if (includeAccounts) OutlinedTextField(password, { password = it }, label = { Text("Backup password (8+ characters)") }, singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
    OutlinedButton(
        enabled = !busy && (!includeAccounts || password.length >= 8),
        onClick = { create.launch("pornhub-mobile-${java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())}.phbackup") },
    ) { Text("Export…") }

    Label("Import")
    Text("Merges a backup into this app: settings are replaced, history and accounts are merged.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(enabled = !busy, onClick = { open.launch(arrayOf("application/json", "application/octet-stream", "*/*")) }) { Text("Import…") }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            title = { Text("Restore accounts?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This backup contains accounts. Enter its password to restore them too, or skip them.")
                    OutlinedTextField(importPassword, { importPassword = it }, label = { Text("Backup password") }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                }
            },
            confirmButton = {
                TextButton(enabled = importPassword.isNotEmpty(), onClick = {
                    val pw = importPassword.toCharArray(); pendingImport = null; importPassword = ""
                    scope.launch { restore(c, uri, pw) { busy = it } }
                }) { Text("Restore all") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null; importPassword = ""; scope.launch { restore(c, uri, null) { busy = it } } }) { Text("Skip accounts") }
            },
        )
    }
}

private suspend fun restore(c: red.elevated.phmobile.AppContainer, uri: android.net.Uri, password: CharArray?, busy: (Boolean) -> Unit) {
    busy(true)
    runCatching { c.backup.import(uri, password) }
        .onSuccess { c.playback.message("Backup restored") }
        .onFailure { c.playback.message("Restore failed: ${it.message}") }
    busy(false)
}
