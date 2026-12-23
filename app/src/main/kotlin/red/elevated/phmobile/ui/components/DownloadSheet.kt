package red.elevated.phmobile.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import red.elevated.phmobile.container
import red.elevated.phmobile.data.DownloadRepository
import red.elevated.phmobile.data.NameStyle
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Download options shown over whatever is open (including the video page): quality, file-name style,
 * metadata, destination folder. Defaults come from Settings → Downloads; changes here can be saved as defaults.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadSheet(video: VideoSummary, settings: Settings, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    var detail by remember { mutableStateOf<VideoDetail?>(null) }
    var streams by remember { mutableStateOf<List<StreamVariant>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf<StreamVariant?>(null) }
    var style by remember { mutableStateOf(settings.downloadNameStyle) }
    var metadata by remember { mutableStateOf(settings.downloadMetadata) }
    var tree by remember { mutableStateOf(settings.downloadDir) }

    LaunchedEffect(video.viewKey) {
        runCatching {
            withContext(Dispatchers.IO) {
                val d = c.playback.loadedDetail(video.viewKey) ?: c.api.video(video.viewKey)
                d to c.api.progressiveStreams(d).sortedByDescending { it.height }
            }
        }.onSuccess { (d, s) ->
            detail = d; streams = s
            chosen = s.firstOrNull { it.height == 720 } ?: s.firstOrNull { it.height < 1080 } ?: s.firstOrNull()
            if (s.isEmpty()) error = "This video has no downloadable file."
        }.onFailure { c.report(it); error = errorMessage(it) }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            tree = uri.toString()
        }
    }

    fun start() {
        val d = detail ?: return
        val s = chosen ?: return
        c.downloads.enqueue(d, s, DownloadRepository.Options(s.height, style, metadata, tree))
        c.userAction {
            // Remember the choices as the new defaults.
            c.settings.setDownloadNameStyle(style); c.settings.setDownloadMetadata(metadata); c.settings.setDownloadDir(tree)
        }
        c.playback.message("Downloading ${s.height}p…" + if (red.elevated.phmobile.data.DownloadNotifications.allowed(context)) "" else " Progress is on the Downloads page (notifications are off).")
        onDismiss()
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { start() }

    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Download", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(video.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            Text("Quality", style = MaterialTheme.typography.titleSmall)
            when {
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                streams == null -> LoadingBox()
                else -> streams!!.forEach { s ->
                    Row(Modifier.fillMaxWidth().height(44.dp).clickable { chosen = s }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = chosen == s, onClick = { chosen = s })
                        Text("${s.height}p · MP4")
                    }
                }
            }

            Text("File name", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NameStyle.entries.forEach { st -> FilterChip(selected = style == st, onClick = { style = st }, label = { Text(st.label) }) }
            }
            Text(DownloadRepository.fileName(video.title, video.viewKey, chosen?.height ?: 720, style),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)

            Row(Modifier.fillMaxWidth().clickable { metadata = !metadata }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Write metadata", style = MaterialTheme.typography.bodyLarge)
                    Text("Title, channel, tags, pornstars, upload date, the video's URL and ID, in the MP4.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(metadata, { metadata = it })
            }
            Text("Container: MP4 (the site's own file, copied without re-encoding).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Text("Save to", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(folderLabel(context, tree), modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { pickFolder.launch(null) }) { Text("Choose…") }
                if (tree != null) TextButton(onClick = { tree = null }) { Text("App storage") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(border = red.elevated.phmobile.ui.theme.accentBorder(), colors = red.elevated.phmobile.ui.theme.accentButtonColors(), 
                    enabled = detail != null && chosen != null,
                    onClick = {
                        // Android 13+: ask for notifications on the first download (the system only asks twice at most).
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) else start()
                    },
                ) { Text("Download") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}

/** "App storage" or the picked folder's display name. */
fun folderLabel(context: android.content.Context, tree: String?): String =
    if (tree == null) "App storage (removed with the app)"
    else runCatching { DocumentFile.fromTreeUri(context, Uri.parse(tree))?.name }.getOrNull()?.let { "Folder: $it" } ?: "Chosen folder"
