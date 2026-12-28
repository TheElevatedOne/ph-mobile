package red.elevated.phmobile.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.DownloadMeta
import red.elevated.phmobile.data.DownloadNames
import red.elevated.phmobile.data.DownloadNotifications
import red.elevated.phmobile.data.DownloadRepository
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.extractor.model.Album
import red.elevated.phmobile.extractor.model.GifDetail
import red.elevated.phmobile.extractor.model.PhotoDetail

/** "Download" of a photo: the photo, or the album it is in. */
@Composable
internal fun PhotoDownload(p: PhotoDetail) {
    val start = rememberPictureDownload()
    val title = p.albumTitle?.ifBlank { null } ?: stringResource(R.string.title_photo)
    val photo = p.imageUrl?.let { url ->
        stringResource(R.string.media_download_photo) to {
            start(title) { s -> enqueue(DownloadMeta.Kind.PHOTO, p.id, title, url, url, DownloadNames.extension(url, "jpg"), s.downloadNameStyle, s.downloadDir); true }
        }
    }
    val album = p.albumId?.let { id -> stringResource(R.string.media_download_album) to { start(title) { s -> enqueueAlbum(id, title, p.imageUrl, s.downloadNameStyle, s.downloadDir) } } }
    DownloadPill(stringResource(R.string.common_download), listOfNotNull(photo, album))
}

/** "Download" of a GIF: the GIF itself, which every program shows but is many times as large, or the clip the site plays. */
@Composable
internal fun GifDownload(g: GifDetail) {
    val start = rememberPictureDownload()
    val title = g.title.ifBlank { stringResource(R.string.title_gif) }
    fun file(url: String, extension: String): () -> Unit =
        { start(title) { s -> enqueue(DownloadMeta.Kind.GIF, g.id, title, g.posterUrl, url, extension, s.downloadNameStyle, s.downloadDir); true } }
    val clip = (g.mp4Url ?: g.webmUrl)?.let { url ->
        val extension = DownloadNames.extension(url, "mp4")
        stringResource(R.string.media_download_clip, extension.uppercase()) to file(url, extension)
    }
    val gif = g.gifUrl?.let { url -> stringResource(R.string.media_download_gif) to file(url, "gif") }
    DownloadPill(stringResource(R.string.common_download), listOfNotNull(clip, gif))
}

/** All photos of an album. */
@Composable
internal fun AlbumDownloadPill(a: Album) {
    val start = rememberPictureDownload()
    val title = a.title.ifBlank { stringResource(R.string.title_album) }
    val cover = a.photos.items.firstOrNull()?.imageUrl
    val label = stringResource(R.string.media_download_album_button)
    DownloadPill(label, listOf(label to { start(title) { s -> enqueueAlbum(a.id, title, cover, s.downloadNameStyle, s.downloadDir) } }))
}

/** With one choice a tap starts it, with more it opens a menu, without any there is no button. */
@Composable
private fun DownloadPill(label: String, choices: List<Pair<String, () -> Unit>>) {
    if (choices.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        ActionPill(Icons.Default.Download, label) { if (choices.size == 1) choices.single().second() else open = true }
        DropdownMenu(open, { open = false }) {
            choices.forEach { (name, start) -> DropdownMenuItem(text = { Text(name) }, onClick = { open = false; start() }) }
        }
    }
}

/**
 * Starts a download with the folder and the file names chosen in the settings, and says so. The first one also asks for
 * notifications, which show the progress outside the app; it runs with and without them.
 */
@Composable
private fun rememberPictureDownload(): (title: String, enqueue: DownloadRepository.(Settings) -> Boolean) -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    var started by rememberSaveable { mutableStateOf("") }
    fun tell(title: String) = c.playback.message(resources.getString(if (DownloadNotifications.allowed(context)) R.string.download_started else R.string.download_started_quiet, title))
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tell(started) }
    return { title, enqueue ->
        c.userAction {
            val settings = c.settings.settings.first()
            val new = withContext(Dispatchers.IO) { c.downloads.enqueue(settings) }
            withContext(Dispatchers.Main) {
                when {
                    !new -> c.playback.message(resources.getString(R.string.media_download_there))
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED -> {
                        started = title
                        // The page may have been left in the meantime: then the next download asks.
                        runCatching { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }.onFailure { tell(title) }
                    }
                    else -> tell(title)
                }
            }
        }
    }
}
