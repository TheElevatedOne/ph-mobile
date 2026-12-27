package red.elevated.phmobile.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Looks into an HLS address: a Chromecast has to be told whether the pieces of the video are MP4 or MPEG-TS, and the site
 * uses both.
 */
internal object HlsInfo {
    private const val MAX_BYTES = 2L * 1024 * 1024

    /** True = MP4 pieces, false = MPEG-TS, null = it cannot be told. */
    suspend fun mp4Pieces(client: OkHttpClient, address: String): Boolean? = withContext(Dispatchers.IO) {
        try {
            var url = address.toHttpUrlOrNull() ?: return@withContext null
            repeat(3) { // the master playlist, then the list of pieces
                val text = client.newCall(Request.Builder().url(url).build()).await().use { r ->
                    if (!r.isSuccessful) return@withContext null
                    r.peekBody(MAX_BYTES).string()
                }
                pieces(text)?.let { return@withContext it }
                url = next(text, url) ?: return@withContext null
            }
            null
        } catch (_: IOException) {
            null
        }
    }

    /** Null for a master playlist, which has no pieces of its own. */
    fun pieces(playlist: String): Boolean? = when {
        !playlist.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U") -> null
        "#EXTINF" !in playlist -> null
        else -> "#EXT-X-MAP" in playlist
    }

    /** The first list a master playlist names. */
    fun next(playlist: String, base: HttpUrl): HttpUrl? =
        playlist.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith('#') }?.let(base::resolve)
}
