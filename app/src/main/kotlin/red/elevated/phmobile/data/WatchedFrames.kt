package red.elevated.phmobile.data

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * For videos the user watched: a frame from the middle of the video, used as that video's thumbnail instead of the
 * site's (bigger, and it shows what the video really is). Kept in `filesDir/frames/<viewKey>.jpg` for good.
 * Frames are taken one at a time: from the downloaded file, or from the video's MP4 over the network (the
 * retriever only reads the parts it needs).
 */
class WatchedFrames(filesDir: File, private val scope: CoroutineScope, private val headers: () -> Map<String, String>) {
    private val dir = File(filesDir, "frames").apply { mkdirs() }
    private val lock = Mutex()
    private val _have = MutableStateFlow(dir.list().orEmpty().filter { it.endsWith(".jpg") }.map { it.removeSuffix(".jpg") }.toSet())
    /** View keys that have a frame. */
    val have: StateFlow<Set<String>> = _have.asStateFlow()

    fun file(viewKey: String): File? = File(dir, "${safe(viewKey)}.jpg").takeIf { viewKey in _have.value }

    /** [source]: an http(s) MP4 URL, a content:// URI or a file path. Does nothing if the frame exists already. */
    fun capture(context: android.content.Context, viewKey: String, source: String, durationSeconds: Int?) {
        if (viewKey in _have.value) return
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                if (viewKey in _have.value) return@withLock
                val bmp = runCatching { grab(context, source, durationSeconds) }
                    .onFailure { AppLog.w("frames", "no frame for a watched video", it) }.getOrNull() ?: return@withLock
                val out = File(dir, "${safe(viewKey)}.jpg")
                val tmp = File(dir, "${safe(viewKey)}.tmp")
                runCatching {
                    tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    tmp.renameTo(out)
                    _have.value = _have.value + viewKey
                }
                bmp.recycle()
            }
        }
    }

    private fun grab(context: android.content.Context, source: String, durationSeconds: Int?): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            when {
                source.startsWith("http") -> r.setDataSource(source, headers())
                source.startsWith("content://") || source.startsWith("file://") -> r.setDataSource(context, Uri.parse(source))
                else -> r.setDataSource(source)
            }
            val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: durationSeconds?.let { it * 1000L } ?: return null
            val at = durMs / 2 * 1000 // µs
            return r.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 960, 540)
                ?: r.getFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            runCatching { r.release() }
        }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() }; _have.value = emptySet() }

    private fun safe(k: String) = k.replace(Regex("[^A-Za-z0-9_-]"), "_")
}
