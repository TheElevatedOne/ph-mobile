package red.elevated.phmobile.preview

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.R
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.extractor.model.VideoSummary

/**
 * ONE muted, looping ExoPlayer shared by every thumbnail. Whichever card holds [activeKey] attaches its surface to
 * [player]; everyone else shows the static thumbnail. Clips go through a disk cache, so replays and scroll-backs are free,
 * also after their address has ended. Main thread only.
 */
@OptIn(UnstableApi::class)
class PreviewPlayerManager(private val context: Context, container: AppContainer) {
    /** Why there is nothing to see. */
    enum class Problem(@param:StringRes val text: Int) {
        NONE(R.string.preview_none), WIFI_ONLY(R.string.preview_wifi_only), NOT_LOADED(R.string.preview_failed)
    }

    private val addresses = container.previewAddresses
    private val cache = container.previewCache
    private val sourceFactory = ProgressiveMediaSource.Factory(
        CacheDataSource.Factory()
            .setCache(cache.open())
            // The file, not its address: that is another one every time a list is loaded.
            .setCacheKeyFactory { it.key ?: PreviewCache.key(it.uri) }
            .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(container.mediaClient))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    /** Null once the first picture is there, else what went wrong. */
    private var started: CompletableDeferred<PlaybackException?>? = null

    private val made = lazy {
        ExoPlayer.Builder(context)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(1_000, 8_000, 250, 500).build())
            .build().apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() { started?.complete(null) }
                    override fun onPlayerError(error: PlaybackException) { started?.complete(error) }
                })
            }
    }
    val player: ExoPlayer by made

    private val _activeKey = MutableStateFlow<String?>(null)
    val activeKey: StateFlow<String?> = _activeKey.asStateFlow()
    private val _loading = MutableStateFlow(false)
    /** The active card's preview was asked for, and its first picture isn't there yet. */
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** Shows the preview of [video] until [stop]. False when there is nothing to show; [onProblem] then gets the reason, at once or later. */
    fun play(video: VideoSummary, wifiOnly: Boolean, onProblem: (Problem) -> Unit = {}): Boolean {
        if (_activeKey.value == video.viewKey) return true
        stop()
        val url = addresses.of(video)
        if (url == null) { onProblem(Problem.NONE); return false }
        if (wifiOnly && !isUnmetered()) { onProblem(Problem.WIFI_ONLY); return false }
        _activeKey.value = video.viewKey
        _loading.value = true
        job = scope.launch {
            if (show(video, url)) _loading.value = false
            else {
                stop(video.viewKey)
                onProblem(Problem.NOT_LOADED)
            }
        }
        return true
    }

    private suspend fun show(video: VideoSummary, url: String): Boolean {
        val ended = addresses.hasEnded(url) && !cache.has(url)
        if (!ended) when (start(url)) {
            Start.PLAYS -> return true
            Start.FAILED -> return false
            Start.REFUSED -> Unit
        }
        // It has ended, or the network has changed since: the site only gives the file to who asked for the list.
        val again = try {
            withContext(Dispatchers.IO) { addresses.renew(video, url) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("preview", "the list could not be loaded again", e)
            null
        }
        AppLog.i("preview", "address ${if (ended) "had ended" else "did not work"}, " + if (again == null) "no newer one" else "got a newer one")
        // The clock of the phone can be wrong, so an old address is still worth a try.
        return (again ?: url.takeIf { ended })?.let { start(it) } == Start.PLAYS
    }

    private enum class Start { PLAYS, /** The site doesn't give the file out under this address. */ REFUSED, FAILED }

    private suspend fun start(url: String): Start {
        val result = CompletableDeferred<PlaybackException?>().also { started = it }
        player.stop()
        player.setMediaSource(sourceFactory.createMediaSource(MediaItem.fromUri(url)))
        player.prepare()
        player.play()
        val error = result.await() ?: return Start.PLAYS
        val code = generateSequence<Throwable>(error) { it.cause }.firstNotNullOfOrNull { (it as? HttpDataSource.InvalidResponseCodeException)?.responseCode }
        AppLog.w("preview", "${Uri.parse(url).host}: ${code ?: error.errorCodeName}")
        return if (code in 400..499) Start.REFUSED else Start.FAILED
    }

    fun stop(key: String? = null) {
        if (key != null && _activeKey.value != key) return
        job?.cancel()
        job = null
        started = null
        _activeKey.value = null
        _loading.value = false
        if (!made.isInitialized()) return
        player.stop()
        player.clearMediaItems()
    }

    private fun isUnmetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}
