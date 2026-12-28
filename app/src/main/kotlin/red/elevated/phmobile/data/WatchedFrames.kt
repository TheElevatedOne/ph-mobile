package red.elevated.phmobile.data

import android.graphics.Bitmap
import android.media.MediaDataSource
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
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * For videos the user watched: a frame from the middle of the video, used as that video's thumbnail instead of the
 * site's (bigger, and it shows what the video really is). Kept in `filesDir/frames/<viewKey>.jpg` for good.
 * Frames are taken one at a time: from the downloaded file, or from the video's MP4 over the network (the
 * retriever only reads the parts it needs).
 */
class WatchedFrames(filesDir: File, private val scope: CoroutineScope, private val client: OkHttpClient) {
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
        val web = if (source.startsWith("http")) WebVideo(client, source) else null
        try {
            when {
                web != null -> r.setDataSource(web)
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
            web?.close()
        }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() }; _have.value = emptySet() }

    private fun safe(k: String) = k.replace(Regex("[^A-Za-z0-9_-]"), "_")
}

/**
 * A video on the internet for Android's frame reader, loaded in pieces by the app's own client. Given the address, Android
 * loads it with connections of its own, which lead around the VPN. Called on threads of Android's, never the main one.
 */
private class WebVideo(private val client: OkHttpClient, private val url: String) : MediaDataSource() {
    private val pieces = HashMap<Long, ByteArray>()
    /** Bytes of the whole video; -1 until the server has said so. */
    private var total = -1L

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size <= 0) return 0
        if (position < 0) return -1
        val number = position / PIECE
        val piece = piece(number)
        val from = (position - number * PIECE).toInt()
        if (from >= piece.size) return -1
        val n = minOf(size, piece.size - from)
        piece.copyInto(buffer, offset, from, from + n)
        return n
    }

    @Synchronized
    override fun getSize(): Long {
        if (total < 0) piece(0)
        return total
    }

    @Synchronized
    override fun close() = pieces.clear()

    private fun piece(number: Long): ByteArray {
        pieces[number]?.let { return it }
        val start = number * PIECE
        if (total in 0..start) return ByteArray(0)
        // A frame needs the video's index and one picture. A file that is not built for that is given up.
        if (pieces.size >= MOST_PIECES) throw IOException()
        val request = Request.Builder().url(url).header("Range", "bytes=$start-${start + PIECE - 1}").build()
        val bytes = client.newCall(request).execute().use { answer ->
            if (answer.code == 416) return@use ByteArray(0)
            // The whole file instead of the piece: only its beginning is where it was asked for.
            if (!answer.isSuccessful || (answer.code != 206 && number > 0)) throw IOException(answer.code.toString())
            val whole = if (answer.code == 206) answer.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() else answer.body.contentLength()
            if (whole != null && whole >= 0) total = whole
            val source = answer.body.source()
            source.request(PIECE.toLong())
            source.buffer.readByteArray(minOf(source.buffer.size, PIECE.toLong()))
        }
        // The server did not say how long the video is, and this is its end.
        if (total < 0 && bytes.size < PIECE) total = start + bytes.size
        pieces[number] = bytes
        return bytes
    }

    private companion object {
        const val PIECE = 256 * 1024
        /** 16 MB: the index of a video of three hours fits. */
        const val MOST_PIECES = 64
    }
}
