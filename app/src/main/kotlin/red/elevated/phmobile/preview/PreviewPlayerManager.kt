package red.elevated.phmobile.preview

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import red.elevated.phmobile.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * ONE muted, looping ExoPlayer shared by every thumbnail. Whichever card holds [activeKey]
 * attaches its surface to [player]; everyone else shows the static thumbnail.
 * Clips go through a disk cache, so replays and scroll-backs are free.
 */
@OptIn(UnstableApi::class)
class PreviewPlayerManager(private val context: Context, container: AppContainer) {
    private val sourceFactory = ProgressiveMediaSource.Factory(
        CacheDataSource.Factory()
            .setCache(container.previewCache.open())
            .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(container.mediaClient))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
    )

    val player: ExoPlayer by lazy {
        ExoPlayer.Builder(context)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(1_000, 8_000, 250, 500).build())
            .build().apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
            }
    }

    private val _activeKey = MutableStateFlow<String?>(null)
    val activeKey: StateFlow<String?> = _activeKey.asStateFlow()

    /** @return false when previews are blocked (Wi-Fi-only on a metered network). */
    fun play(key: String, url: String, wifiOnly: Boolean): Boolean {
        if (wifiOnly && !isUnmetered()) return false
        if (_activeKey.value == key) return true
        player.stop()
        player.setMediaSource(sourceFactory.createMediaSource(MediaItem.fromUri(url)))
        player.prepare()
        player.play()
        _activeKey.value = key
        return true
    }

    fun stop(key: String? = null) {
        if (key != null && _activeKey.value != key) return
        _activeKey.value = null
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        stop()
        player.release()
    }

    private fun isUnmetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
