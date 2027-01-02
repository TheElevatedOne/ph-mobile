package red.elevated.phmobile.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.R
import red.elevated.phmobile.cast.CastManager
import red.elevated.phmobile.cast.CastProblem
import red.elevated.phmobile.cast.CastVideo
import red.elevated.phmobile.cast.PhoneVideo
import red.elevated.phmobile.data.HideMatcher
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.extractor.model.CaptionCue
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.Playlist
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.video.ClipMaker
import red.elevated.phmobile.video.ClipMakers
import red.elevated.phmobile.video.GifMaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Where the player is shown. */
enum class SheetState { HIDDEN, EXPANDED, MINIMIZED }

data class NowPlaying(
    /** What we know before the page loads (title/thumbnail from the list item). */
    val summary: VideoSummary? = null,
    val detail: VideoDetail? = null,
    val loading: Boolean = false,
    val error: Throwable? = null,
    val quality: StreamVariant? = null,
    /** Streams offered in the quality menu (HLS, or progressive MP4 after a fallback). */
    val streams: List<StreamVariant> = emptyList(),
    /** Unix seconds by the phone's clock after which their addresses no longer work. */
    val expiresAt: Long? = null,
    val voted: Boolean? = null,
    val subscribed: Boolean? = null,
    val popularComments: Boolean = true,
    /** The page only brings the first dozen comments; the rest is loaded when the comments are opened. */
    val commentsLoaded: Boolean = false,
    val commentsLoading: Boolean = false,
    /** Saved to Watch later from this page (drives the pill's "Saved" state). */
    val inWatchLater: Boolean = false,
    val playlists: List<Playlist>? = null,
    /** The closed captions of the video, once they are loaded; few videos have some ([VideoDetail.captions]). */
    val captions: List<CaptionCue>? = null,
    val captionsLoading: Boolean = false,
    /** Playing a downloaded file (app storage) … */
    val localFile: File? = null,
    /** … or any downloaded item, including ones in a user-picked folder (content:// URI). */
    val localUri: String? = null,
) {
    val title: String get() = detail?.title ?: summary?.title ?: localFile?.nameWithoutExtension.orEmpty()
    /** Playing a download (offline-capable), not a site stream. */
    val isLocal: Boolean get() = localFile != null || localUri != null
    val viewKey: String? get() = detail?.viewKey ?: summary?.viewKey
    val isVertical: Boolean get() = detail?.isVertical == true
    val thumbnailUrl: String? get() = detail?.thumbnailUrl ?: summary?.thumbnailUrl
    val isExpired: Boolean get() = expiresAt != null && System.currentTimeMillis() / 1000 > expiresAt - 60
}

/**
 * One player for the whole app (YouTube-style): it keeps playing while the user browses (mini player),
 * in picture-in-picture, in the background via [PlaybackService] (notification + lock-screen controls), and on a TV
 * while [cast] is connected to one.
 */
@OptIn(UnstableApi::class)
class PlaybackController(private val context: Context, private val c: AppContainer) {
    private val scope = c.appScope

    private val _sheet = MutableStateFlow(SheetState.HIDDEN)
    val sheet: StateFlow<SheetState> = _sheet.asStateFlow()
    private val _now = MutableStateFlow(NowPlaying())
    val now: StateFlow<NowPlaying> = _now.asStateFlow()
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    /** A message with an "Undo" action (removals from library lists). */
    class Undoable(val text: String, val undo: suspend () -> Unit)
    private val _undoables = MutableSharedFlow<Undoable>(extraBufferCapacity = 4)
    val undoables: SharedFlow<Undoable> = _undoables
    fun undoable(text: String, undo: suspend () -> Unit) { _undoables.tryEmit(Undoable(text, undo)) }

    @Volatile var settings: Settings = Settings()
        private set

    private val mediaSourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, OkHttpDataSource.Factory(c.mediaClient)))

    private val phone: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(mediaSourceFactory)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    /** Streaming to a Chromecast or TV (Settings → Stream to a device). */
    val cast = CastManager(context, scope, c.mediaClient, isThroughVpn = { c.vpn.wanted.value })

    /** What plays the video: the phone, or the TV it is streamed to. The same object in both cases. */
    val player: Player = cast.attach(phone, ::castVideo)

    /** What the notification, the lock screen and headsets see and control. */
    internal val publicPlayer = PublicPlayer(player, { context.getString(R.string.cast_neutral_title) }, ::playNext, ::playPrevious)

    private val isPlaying = MutableStateFlow(false)
    /** The video runs on the phone's own screen, not on a TV: what picture-in-picture is for. */
    val playingHere: StateFlow<Boolean> = combine(isPlaying, cast.connection) { playing, _ -> playing && !cast.isStreaming }
        .stateIn(scope, SharingStarted.Eagerly, false)

    private val _castSheet = MutableStateFlow(false)
    /** The list of devices is open. */
    val castSheet: StateFlow<Boolean> = _castSheet.asStateFlow()
    fun showCastSheet(on: Boolean) { _castSheet.value = on }

    val vr = red.elevated.phmobile.video.VrMode()

    /** Pauses the video after a while or at its end, on the phone or the TV. It lasts longer than a video or its page. */
    val sleep: SleepTimer = SleepTimer(
        CoroutineScope(scope.coroutineContext + Dispatchers.Main),
        object : SleepTarget {
            // Only the phone gets quieter towards the end: a TV's volume is not the app's to change.
            override var volume: Float
                get() = phone.volume
                set(value) { if (!cast.isStreaming) phone.volume = value }
            override val playing: Boolean get() = player.playWhenReady && when (player.playbackState) {
                Player.STATE_IDLE -> _now.value.loading
                // Something would have gone on by itself.
                Player.STATE_ENDED -> _upNext.value != null || sleep.state.value.setting == SleepSetting.EndOfVideo
                else -> true
            }
            override val untilEndMs: Long? get() = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                ?.let { ((it - player.currentPosition) / player.playbackParameters.speed).toLong().coerceAtLeast(0) }
            override fun pause() { cancelUpNext(); player.pause() }
        },
        onSlept = { message(context.getString(R.string.sleep_stopped)) },
    )

    private var loadJob: Job? = null
    private var triedMp4 = false

    init {
        scope.launch {
            c.settings.settings.collect { s ->
                val first = settings == Settings()
                settings = s
                if (first && s.rememberSpeed) withContext(Dispatchers.Main) { player.setPlaybackSpeed(s.speed) }
            }
        }
        scope.launch(Dispatchers.Main) {
            // A video that is repeated has no end, but the sleep timer may wait for it.
            combine(c.settings.settings, sleep.state) { s, timer -> s.loop && timer.setting != SleepSetting.EndOfVideo }.distinctUntilChanged()
                .collect { player.repeatMode = if (it) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF }
        }
        scope.launch(Dispatchers.Main) {
            c.settings.settings.map { it.streaming }.distinctUntilChanged().collect { on ->
                if (!on) { showCastSheet(false); cast.disconnect(); cast.memory.forget() }
            }
        }
        scope.launch(Dispatchers.Main) { combine(c.lock.config, c.privateMode.on) { lock, private -> lock != null || private }.collect { publicPlayer.secret = it } }
        // Why streaming failed or ended. While the list of devices is open it says so itself.
        scope.launch(Dispatchers.Main) { cast.notice.collect { n -> if (n != null && !castSheet.value) message(n.text(context)) } }
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = handleError(error)
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                this@PlaybackController.isPlaying.value = isPlaying
                if (!isPlaying) savePosition()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_ENDED || sleep.videoEnded()) return
                // Playlist loop keeps going through the queue even with autoplay off.
                if (!settings.loop && (settings.autoplayNext || loopMode.value == LoopMode.PLAYLIST)) startUpNext()
            }
        })
        // "Background playback" off: pause when the whole app goes to the background (PiP keeps the app started).
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                savePosition()
                if (!settings.backgroundPlayback) pauseHere()
            }
            // A TV needs no new address as long as it plays; when it does, its error says so.
            override fun onStart(owner: LifecycleOwner) { if (!cast.isStreaming) ensureFreshStreams() }
        })
    }

    /** Pauses what the phone plays itself, for example because the app is locked or something else makes sound. A TV goes on. */
    fun pauseHere() { if (!cast.isStreaming) player.pause() }

    /** The play button. After the end it starts the video again, after an error it tries again. */
    fun playOrPause() {
        if (!Util.shouldShowPlayButton(player)) return player.pause()
        val n = _now.value
        // Until the page is there the player still holds the video before, and that one must not start again.
        if (n.viewKey?.let(::holds) == false) { if (!n.loading) retry(); return }
        ensureFreshStreams()
        Util.handlePlayButtonAction(player)
    }

    // ---- making a clip ----

    private val _clip = MutableStateFlow<ClipMakers?>(null)
    /** The clip or GIF that is being made of the open video. Its editor covers the player page. */
    val clip: StateFlow<ClipMakers?> = _clip.asStateFlow()
    private val _clipsPublished = MutableStateFlow(0)
    /** Goes up with every clip published here, so that the list of one's own clips is loaded again. */
    val clipsPublished: StateFlow<Int> = _clipsPublished.asStateFlow()

    /** Opens the clip maker, with the last half minute as the part to begin with. Only where the site allows clips. */
    fun startClip() {
        val d = _now.value.detail ?: return
        val source = d.clipSource ?: return
        if (_clip.value != null || !c.mayChange()) return
        cancelUpNext()
        player.pause()
        val position = player.currentPosition / 1000.0
        val main = CoroutineScope(scope.coroutineContext + Dispatchers.Main)
        val failed = { e: Throwable, unseen: Boolean -> c.report(e); if (unseen) message(context.errorText(e)) }
        _clip.value = ClipMakers(
            ClipMaker({ c.api }, source, position, main, onError = failed,
                onPublished = { unseen -> _clipsPublished.value++; if (unseen) message(context.getString(R.string.clip_published)) }),
            GifMaker({ c.api }, d.viewKey, position, d.title, (d.tags + d.categories).map { it.name }.distinctBy { it.lowercase() }.take(12), main, onError = failed,
                onMade = { unseen -> if (unseen) message(context.getString(R.string.gif_done)) }),
        )
    }

    fun closeClip() {
        _clip.value?.leave()
        _clip.value = null
    }

    // ---- sheet ----

    fun expand() { if (_sheet.value != SheetState.HIDDEN) _sheet.value = SheetState.EXPANDED }
    fun minimize() {
        showCastSheet(false)
        closeClip()
        if (_sheet.value != SheetState.HIDDEN) _sheet.value = SheetState.MINIMIZED
    }

    /** Closes the video. It also ends streaming: nothing the user forgot about may play on a TV later. */
    fun close() {
        savePosition()
        cancelUpNext()
        if (sleep.state.value.setting == SleepSetting.EndOfVideo) sleep.set(SleepSetting.Off)
        closeClip()
        loadJob?.cancel()
        showCastSheet(false)
        cast.disconnect()
        player.stop()
        player.clearMediaItems()
        _now.value = NowPlaying()
        _sheet.value = SheetState.HIDDEN
    }

    // ---- loading ----

    fun open(video: VideoSummary) = open(video.viewKey, video)

    /**
     * [startSeconds]: begin there instead of where it was left, as a link can ask for it. [play]: start by itself; a video the
     * user opens follows the setting, the next one of a playlist or of autoplay always plays.
     */
    fun open(viewKey: String, summary: VideoSummary? = null, startSeconds: Int? = null, play: Boolean = settings.playOnOpen) {
        cancelUpNext()
        // Opening a video that is not part of the playlist queue leaves the playlist.
        if (_queue.value?.videos?.none { it.viewKey == viewKey } == true) clearQueue()
        _sheet.value = SheetState.EXPANDED
        if (_now.value.viewKey == viewKey && _now.value.error == null && !_now.value.isLocal) {
            if (startSeconds != null) player.seekTo(startSeconds * 1000L)
            return
        }
        closeClip()
        savePosition()
        triedMp4 = false
        player.stop()
        // "Mute videos by default": every newly opened video starts muted.
        player.volume = if (settings.muteByDefault) 0f else 1f
        _now.value = NowPlaying(summary = summary, loading = true, popularComments = true)
        if (play) player.play() else player.pause() // as soon as there is something to play, unless it is paused until then
        fetch(viewKey, startSeconds?.let { it * 1000L } ?: resumePosition(viewKey))
    }

    private fun resumePosition(viewKey: String): Long = if (settings.resumePlayback) c.library.resumePosition(viewKey) else 0
    /** While a page loads, the player still holds the video before. */
    private fun holds(viewKey: String): Boolean = player.currentMediaItem?.mediaId == viewKey

    /**
     * Plays a download. Its saved page (channel, tags, comments, related) is shown as the video page, so
     * nothing has to be loaded from the site, and nothing is requested at all when the phone is offline.
     */
    fun openDownload(d: red.elevated.phmobile.data.DownloadedVideo) {
        val uri = d.uri ?: d.file?.let(Uri::fromFile) ?: return
        player.volume = if (settings.muteByDefault) 0f else 1f
        savePosition()
        loadJob?.cancel()
        cancelUpNext()
        clearQueue()
        _sheet.value = SheetState.EXPANDED
        val detail = d.meta.detail
        if (detail != null && !c.privateMode.on.value) learnTags(detail)
        _now.value = NowPlaying(
            localFile = d.file, localUri = uri.toString(), detail = detail,
            summary = detail?.toSummary() ?: VideoSummary(null, d.meta.viewKey, d.meta.title, d.meta.thumbnailUrl, null, d.meta.durationSeconds, null, null),
            voted = detail?.let { c.sync.vote(it.viewKey) }, inWatchLater = detail?.let { c.sync.inWatchLater(it.viewKey) } ?: false,
        )
        player.setMediaItem(MediaItem.Builder().setUri(uri).setMediaId(d.meta.viewKey)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(d.meta.title).setArtist(detail?.uploader?.name).build()).build())
        player.prepare()
        if (settings.playOnOpen) player.play() else player.pause()
    }

    fun openLocal(file: File, title: String?) {
        player.volume = if (settings.muteByDefault) 0f else 1f
        savePosition()
        loadJob?.cancel()
        cancelUpNext()
        clearQueue()
        _sheet.value = SheetState.EXPANDED
        _now.value = NowPlaying(localFile = file, summary = title?.let { VideoSummary(null, file.nameWithoutExtension, it, null, null, null, null, null) })
        player.setMediaItem(MediaItem.Builder().setUri(Uri.fromFile(file)).setMediaId(_now.value.viewKey ?: file.name).setMediaMetadata(MediaMetadata.Builder().setTitle(title).build()).build())
        player.prepare()
        if (settings.playOnOpen) player.play() else player.pause()
    }

    /** Watched video → a frame from its middle becomes its thumbnail (one small MP4, read only in part). */
    private fun captureFrame(d: red.elevated.phmobile.extractor.model.VideoDetail) {
        if (c.frames.file(d.viewKey) != null || d.progressiveSource == null) return
        scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(5_000) // after playback has started, so it never competes with the video itself
            val mp4 = runCatching { c.api.progressiveStreams(d) }.getOrNull()?.minByOrNull { it.height } ?: return@launch
            c.frames.capture(context, d.viewKey, mp4.url, d.durationSeconds)
        }
    }

    fun retry() {
        val key = _now.value.viewKey ?: return
        player.play()
        fetch(key, if (holds(key)) null else resumePosition(key))
    }

    /**
     * Loads the page and gives its video to the player, at [startPosition] or where the player is by then (null). It plays if
     * the player is to play by then: a pause while the page loads, by the user, the app lock or the sleep timer, counts.
     */
    private fun fetch(viewKey: String, startPosition: Long?) {
        loadJob?.cancel()
        _now.value = _now.value.copy(loading = true, error = null)
        loadJob = scope.launch {
            val private = c.privateMode.on.value
            runCatching { c.api.video(viewKey) }
                .onSuccess { d ->
                    c.avatars.put(d.uploader?.path, d.uploaderAvatar)
                    // A page loaded without the account can't change anything on it.
                    if (!private) c.sync.remember(d)
                    if (!private) learnTags(d)
                    // Local state wins over the page: changes may still be queued for the site.
                    val local = d.copy(isFavourite = c.sync.isFavourite(d.viewKey, d.isFavourite))
                    withContext(Dispatchers.Main) {
                        val keep = _now.value
                        val q = pickQuality(d.streams, keep.quality?.height ?: preferredQuality())
                        _now.value = keep.copy(
                            loading = false, detail = local, quality = q, streams = d.streams, expiresAt = expiry(d.streamsExpireAt),
                            subscribed = c.sync.subscribed(d.uploader?.path) ?: d.subscription?.subscribed,
                            voted = c.sync.vote(d.viewKey), inWatchLater = c.sync.inWatchLater(d.viewKey),
                        )
                        if (q != null) prepare(q, startPosition ?: player.currentPosition) else _messages.tryEmit(context.getString(R.string.player_no_stream))
                        if (settings.captions) loadCaptions()
                    }
                    if (settings.saveHistory && !private) {
                        c.library.recordWatch(d.toSummary())
                        captureFrame(d)
                    }
                    // Kept for offline use; stream links expire and tokens are secret, so they are not stored.
                    if (!private) withContext(Dispatchers.IO) {
                        c.savedPages.put("video_${red.elevated.phmobile.data.AccountKey.of(c.accounts.active.value)}_${d.viewKey}", red.elevated.phmobile.extractor.model.VideoDetail.serializer(), d.withoutSecrets())
                    }
                }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    c.report(e)
                    // Offline (or the site refuses): show the page as it was last seen; actions still work locally and sync later.
                    val saved = withContext(Dispatchers.IO) { c.savedPages.peek("video_${red.elevated.phmobile.data.AccountKey.of(c.accounts.active.value)}_$viewKey", red.elevated.phmobile.extractor.model.VideoDetail.serializer()) }
                    if (saved != null && e !is red.elevated.phmobile.extractor.ExtractorException.NotLoggedIn) {
                        _now.value = _now.value.copy(
                            loading = false, error = e,
                            detail = saved.copy(isFavourite = c.sync.isFavourite(saved.viewKey, saved.isFavourite)),
                            subscribed = c.sync.subscribed(saved.uploader?.path) ?: saved.subscription?.subscribed,
                            voted = c.sync.vote(saved.viewKey), inWatchLater = c.sync.inWatchLater(saved.viewKey),
                        )
                        _messages.tryEmit(context.getString(R.string.player_offline))
                    } else {
                        _now.value = _now.value.copy(loading = false, error = e)
                    }
                }
        }
    }

    /** Captions on or off, for this video and the ones after it. */
    fun setCaptions(on: Boolean) {
        scope.launch { c.settings.setCaptions(on) }
        if (on) loadCaptions()
    }

    /** Fetches the captions of the open video once; a video without some needs nothing. */
    private fun loadCaptions() {
        val n = _now.value
        val d = n.detail ?: return
        if (d.captions == null || n.captions != null || n.captionsLoading || n.isLocal) return
        _now.value = n.copy(captionsLoading = true)
        scope.launch {
            val cues = runCatching { c.api.captions(d) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; c.report(it) }.getOrNull()
            // Another video may have been opened meanwhile.
            val cur = _now.value.takeIf { it.viewKey == d.viewKey } ?: return@launch
            _now.value = cur.copy(captionsLoading = false, captions = cues?.takeIf { it.isNotEmpty() })
            if (cues.isNullOrEmpty()) _messages.tryEmit(context.getString(R.string.player_captions_failed))
        }
    }

    private fun preferredQuality(): Int = if (isUnmetered()) settings.qualityWifi else settings.qualityMobile

    /** The site's lists don't say what a video is tagged with, so the rules for hiding videos learn it here. */
    private fun learnTags(d: VideoDetail) = context.hideRules.learnTags(d.viewKey, (d.tags + d.categories).map { it.name })

    private fun prepare(v: StreamVariant, position: Long) {
        val n = _now.value
        val meta = MediaMetadata.Builder()
            .setTitle(n.title)
            .setArtist(n.detail?.uploader?.name)
            .setArtworkUri(n.detail?.thumbnailUrl?.let(Uri::parse))
            .build()
        val item = MediaItem.Builder().setUri(v.url).setMediaId(n.viewKey ?: v.url)
            .setMimeType(if (v.format == StreamFormat.HLS) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4)
            .setMediaMetadata(meta)
            .build()
        player.setMediaItem(item, position.coerceAtLeast(0))
        player.prepare()
    }

    fun selectQuality(v: StreamVariant) {
        if (v == _now.value.quality) return
        val pos = player.currentPosition
        _now.value = _now.value.copy(quality = v)
        prepare(v, pos)
    }

    /** Called before resuming: the signed stream URLs expire 1 h after the page was loaded. */
    fun ensureFreshStreams() {
        val n = _now.value
        val key = n.viewKey ?: return
        if (!n.isLocal && !n.loading && n.isExpired) fetch(key, null)
    }

    private fun handleError(error: PlaybackException) {
        val n = _now.value
        if (n.loading) return // a new address is on its way already
        val there = cast.problem(error)
        when {
            // Not again and again, in case the site's new address does not work either.
            (there == CastProblem.EXPIRED || there == null && n.isExpired) && now() - reloadedAt > RELOAD_PAUSE_MS -> n.viewKey?.let { reloadedAt = now(); fetch(it, null) }
            there != null -> refusedThere(error, there)
            n.quality?.format == StreamFormat.HLS && !triedMp4 -> fallbackToMp4()
            else -> _messages.tryEmit(context.getString(R.string.player_error, error.errorCodeName))
        }
    }

    private var reloadedAt = -RELOAD_PAUSE_MS
    private fun now() = android.os.SystemClock.elapsedRealtime()

    /** The TV doesn't play the video. Many can't show more than 1080p, so that is tried before giving up. */
    private fun refusedThere(error: PlaybackException, problem: CastProblem) {
        val n = _now.value
        val lower = n.quality?.takeIf { problem == CastProblem.CANNOT_PLAY && it.height > TV_HEIGHT }
            ?.let { q -> n.streams.filter { it.format == q.format && it.height <= TV_HEIGHT }.maxByOrNull { it.height } }
        if (lower != null) selectQuality(lower) else cast.words(error)?.let(::message)
    }

    // ---- for a TV ----

    /** What a TV needs to know to play [item]; null if that is not the open video. */
    private fun castVideo(item: MediaItem): CastVideo? {
        val n = _now.value
        if (item.mediaId.isEmpty() || item.mediaId != n.viewKey) return null
        val d = n.detail
        val q = n.quality
        val uri = item.localConfiguration?.uri
        val duration = (d?.durationSeconds ?: n.summary?.durationSeconds)?.let { it * 1000L }
        // A download, or the demo's file.
        if (uri != null && PhoneVideo.reads(uri)) return CastVideo(n.title, duration, d?.width, d?.height, file = PhoneVideo(context, uri))
        if (d == null || q == null) return null
        return CastVideo(
            n.title, duration, q.width, q.width?.let { q.height },
            hls = q.url.takeIf { q.format == StreamFormat.HLS }, hlsExpiresAt = n.expiresAt,
            // The site ties these addresses to the phone, so the TV gets the file through it.
            mp4 = { fresh -> if (!fresh && q.format == StreamFormat.MP4) q.url else mp4Address(if (fresh) c.api.video(d.viewKey) else d, q.height) },
        )
    }

    private suspend fun mp4Address(d: VideoDetail, height: Int): String? = pickQuality(c.api.progressiveStreams(d), height)?.url

    /** HLS failed → try the progressive MP4s (`get_media`) once. */
    private fun fallbackToMp4() {
        val d = _now.value.detail ?: return
        triedMp4 = true
        val pos = player.currentPosition
        scope.launch {
            runCatching { c.api.progressiveStreams(d) }
                .onSuccess { mp4 ->
                    withContext(Dispatchers.Main) {
                        val q = pickQuality(mp4, _now.value.quality?.height ?: preferredQuality())
                        if (q == null) { _messages.tryEmit(context.getString(R.string.player_unplayable)); return@withContext }
                        _now.value = _now.value.copy(streams = mp4, quality = q)
                        prepare(q, pos)
                    }
                }
                .onFailure { c.report(it); _messages.tryEmit(context.errorText(it)) }
        }
    }

    fun playNext() {
        cancelUpNext()
        val next = nextCandidate() ?: return
        open(next.viewKey, next, play = true)
    }

    /** Playlist queue ("Play all"): while the current video is in it, "next" follows the queue. */
    data class Queue(val title: String, val videos: List<VideoSummary>)
    private val _queue = MutableStateFlow<Queue?>(null)
    val queue: StateFlow<Queue?> = _queue.asStateFlow()

    fun playQueue(videos: List<VideoSummary>, start: VideoSummary? = null, title: String) {
        if (videos.isEmpty()) return
        _queue.value = Queue(title, videos)
        open(start ?: videos.first())
    }

    fun clearQueue() { _queue.value = null; _loopPlaylist.value = false }

    /**
     * One loop button, cycled like a music player. In a playlist: off → whole playlist → this video → off.
     * Outside one: off ↔ this video. "This video" is remembered across videos (Settings.loop); playlist loop
     * lasts as long as the playlist does.
     */
    private val _loopPlaylist = MutableStateFlow(false)
    val loopMode: StateFlow<LoopMode> = combine(c.settings.settings, _loopPlaylist, _queue, _now) { s, lp, q, n ->
        when {
            s.loop -> LoopMode.VIDEO
            lp && q?.videos?.any { it.viewKey == n.viewKey } == true -> LoopMode.PLAYLIST
            else -> LoopMode.OFF
        }
    }.stateIn(scope, SharingStarted.Eagerly, LoopMode.OFF)

    fun cycleLoop() {
        val inQueue = _queue.value?.videos?.any { it.viewKey == _now.value.viewKey } == true
        when {
            settings.loop -> { _loopPlaylist.value = false; scope.launch { c.settings.setLoop(false) } }
            inQueue && !_loopPlaylist.value -> _loopPlaylist.value = true
            else -> { _loopPlaylist.value = false; scope.launch { c.settings.setLoop(true) } }
        }
    }

    /** Replaces the queue's list (e.g. after the remaining playlist pages loaded) if it is still the active one. */
    fun extendQueue(title: String, videos: List<VideoSummary>) {
        val q = _queue.value ?: return
        if (q.title == title && videos.size > q.videos.size) _queue.value = q.copy(videos = videos)
    }

    /** In a playlist queue: back to the previous video (after 3 s into the current one, restart it instead). */
    fun playPrevious() {
        val q = _queue.value?.videos.orEmpty()
        val i = q.indexOfFirst { it.viewKey == _now.value.viewKey }
        if (i > 0 && player.currentPosition < 3000) open(q[i - 1].viewKey, q[i - 1], play = true) else player.seekTo(0)
    }

    /** The videos under the open one, without those the user doesn't want to see. */
    val suggestions: StateFlow<List<VideoSummary>> = combine(_now, context.hideRules.matcher, c.notInterested) { n, rules, not -> suggestions(n.detail, rules, not) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    /** The two lists of the site under a video on their own: videos like this one, and videos picked for the account. */
    val related: StateFlow<List<VideoSummary>> = combine(_now, context.hideRules.matcher, c.notInterested) { n, rules, not -> suggestions(n.detail, rules, not) { it.related } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    val recommended: StateFlow<List<VideoSummary>> = combine(_now, context.hideRules.matcher, c.notInterested) { n, rules, not -> suggestions(n.detail, rules, not) { it.recommended } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** What plays after the open video; null when there is nothing. */
    val next: StateFlow<VideoSummary?> = combine(_now, _queue, _loopPlaylist, suggestions) { n, q, loop, s -> nextVideo(n.viewKey, q?.videos.orEmpty(), loop, s) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private fun nextCandidate(): VideoSummary? =
        nextVideo(_now.value.viewKey, _queue.value?.videos.orEmpty(), _loopPlaylist.value, suggestions(_now.value.detail, context.hideRules.matcher.value, c.notInterested.value))

    /** YouTube-style "Up next" card shown when a video ends with autoplay on; counts down, then plays. */
    data class UpNext(val video: VideoSummary, val secondsLeft: Int)
    private val _upNext = MutableStateFlow<UpNext?>(null)
    val upNext: StateFlow<UpNext?> = _upNext.asStateFlow()
    private var upNextJob: kotlinx.coroutines.Job? = null

    /** From the end of one video until the next one plays, nothing else keeps the phone awake, and the screen may be off. */
    private val awake = context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "playback:next")?.apply { setReferenceCounted(false) }

    private fun startUpNext() {
        val next = nextCandidate() ?: return
        awake?.acquire(AWAKE_MS)
        upNextJob?.cancel()
        // Main thread: open() touches the player, which must only be used from the main thread.
        upNextJob = scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            for (left in UP_NEXT_SECONDS downTo 1) {
                _upNext.value = UpNext(next, left)
                kotlinx.coroutines.delay(1000)
            }
            _upNext.value = null
            open(next.viewKey, next, play = true)
        }
    }

    fun cancelUpNext() {
        upNextJob?.cancel()
        upNextJob = null
        _upNext.value = null
    }

    // ---- player options ----

    fun setSpeed(speed: Float) {
        player.setPlaybackSpeed(speed)
        if (settings.rememberSpeed) scope.launch { c.settings.setSpeed(speed) }
    }


    fun savePosition() {
        val key = _now.value.viewKey ?: return
        if (_now.value.isLocal || c.privateMode.on.value || !holds(key)) return
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: return
        c.library.savePosition(key, player.currentPosition, dur)
    }

    // ---- site actions ----

    private fun act(block: suspend (VideoDetail) -> Unit) {
        val d = _now.value.detail ?: return
        scope.launch {
            runCatching { block(d) }.onFailure {
                c.report(it)
                _messages.tryEmit(context.errorText(it))
            }
        }
    }

    // Local-first: these update the page at once and queue the change for the site (SyncQueue), so rate
    // limits never block or interrupt the user.

    fun toggleFavourite() {
        if (!c.mayChange()) return
        val d = _now.value.detail ?: return
        val fav = !d.isFavourite
        c.sync.setFavourite(d.toSummary(), fav)
        _now.value = _now.value.copy(detail = d.copy(isFavourite = fav))
        _messages.tryEmit(context.getString(if (fav) R.string.card_favorites_added else R.string.card_favorites_removed))
    }

    fun setWatchLater(add: Boolean) {
        if (!c.mayChange()) return
        val d = _now.value.detail ?: return
        c.sync.setWatchLater(d.toSummary(), add)
        _now.value = _now.value.copy(inWatchLater = add)
        _messages.tryEmit(context.getString(if (add) R.string.card_watch_later_saved else R.string.card_watch_later_removed))
    }

    /** Tapping the active vote again removes it, like on the site. Counts update locally. */
    fun rate(like: Boolean) {
        if (!c.mayChange()) return
        val n = _now.value
        val d = n.detail ?: return
        val before = n.voted
        val after: Boolean? = if (before == like) null else like
        c.sync.setVote(d.toSummary(), after)
        fun Int?.plus(x: Int) = this?.let { (it + x).coerceAtLeast(0) }
        val likes = d.likes.plus((if (after == true) 1 else 0) - (if (before == true) 1 else 0))
        val dislikes = d.dislikes.plus((if (after == false) 1 else 0) - (if (before == false) 1 else 0))
        _now.value = n.copy(voted = after, detail = d.copy(likes = likes, dislikes = dislikes))
    }

    fun toggleSubscribe() {
        if (!c.mayChange()) return
        val n = _now.value
        val d = n.detail ?: return
        val sub = d.subscription ?: return
        val path = d.uploader?.path ?: return
        val target = !(n.subscribed ?: sub.subscribed)
        c.sync.setSubscribed(d.toSummary(), path, target)
        _now.value = n.copy(subscribed = target)
        _messages.tryEmit(context.getString(if (target) R.string.common_subscribed else R.string.common_unsubscribed))
    }

    fun sortComments(popular: Boolean) {
        val key = _now.value.detail?.viewKey ?: return
        _now.value = _now.value.copy(popularComments = popular, commentsLoading = true)
        act { d ->
            try {
                val list: List<Comment> = c.api.comments(d, popular)
                // Another video may have been opened meanwhile.
                if (_now.value.viewKey == key) _now.value = _now.value.copy(detail = _now.value.detail?.copy(comments = list), commentsLoaded = true)
            } finally {
                if (_now.value.viewKey == key) _now.value = _now.value.copy(commentsLoading = false)
            }
        }
    }

    /** All comments, once, when the panel is opened (a download shows the ones saved with it). */
    fun loadComments() {
        val n = _now.value
        val d = n.detail ?: return
        if (!n.commentsLoaded && !n.commentsLoading && !n.isLocal && (d.commentCount ?: 0) > d.comments.size) sortComments(n.popularComments)
    }

    /** Replaces one comment in the open video's list (matched by id, else by identity). */
    private fun updateComment(old: Comment, new: Comment?) {
        val n = _now.value
        val d = n.detail ?: return
        val list = d.comments.flatMap { if (it === old || (old.id != null && it.id == old.id)) listOfNotNull(new) else listOf(it) }
        _now.value = n.copy(detail = d.copy(comments = list))
    }

    fun postComment(text: String, replyTo: Comment?, done: () -> Unit) {
        if (!c.mayChange()) return
        act { d ->
            val posted = c.api.postComment(d, text.trim(), replyTo)
            _messages.tryEmit(context.getString(if (replyTo == null) R.string.player_comment_posted else R.string.player_reply_posted))
            done()
            // Another video may have been opened meanwhile.
            val cur = _now.value.detail?.takeIf { it.viewKey == d.viewKey } ?: return@act
            // New comments go on top; a reply goes right under the comment it answers.
            // (Comments without an id must not all match each other, and a reply whose parent is gone still shows.)
            fun isParent(it: Comment) = replyTo != null && (it === replyTo || (replyTo.id != null && it.id == replyTo.id))
            val list = if (replyTo == null || cur.comments.none(::isParent)) listOf(posted) + cur.comments
            else cur.comments.flatMap { if (isParent(it)) listOf(it, posted) else listOf(it) }
            _now.value = _now.value.copy(detail = cur.copy(comments = list, commentCount = (cur.commentCount ?: cur.comments.size) + 1))
        }
    }

    /** Up/down vote; the same vote again takes it back. Updated on screen right away. */
    fun rateComment(comment: Comment, like: Boolean) {
        if (!c.mayChange()) return
        val vote = if (like) 1 else 0
        val undo = comment.myVote == vote
        val delta = (if (comment.myVote == 1) -1 else 0) + (if (!undo && like) 1 else 0)
        val updated = comment.copy(myVote = if (undo) null else vote, votes = comment.votes + delta)
        updateComment(comment, updated)
        act { c.api.rateComment(comment, like) }
    }

    fun deleteComment(comment: Comment) {
        if (!c.mayChange()) return
        act {
            c.api.deleteComment(comment)
            updateComment(comment, null)
            _messages.tryEmit(context.getString(R.string.player_comment_deleted))
        }
    }

    fun loadPlaylists() = act {
        var lists = _now.value.playlists.orEmpty() // after an error the dialog must not look as if it still loads
        try {
            lists = c.api.playlists(c.user ?: c.api.currentUser().username)
        } finally {
            _now.value = _now.value.copy(playlists = lists)
        }
    }

    fun addToPlaylist(playlist: Playlist) {
        if (!c.mayChange()) return
        val d = _now.value.detail ?: return
        c.sync.addToPlaylist(d.toSummary(), playlist.id, playlist.title)
        _messages.tryEmit(context.getString(R.string.player_playlist_saved))
    }

    fun createPlaylist(title: String, tags: List<String>, description: String, private: Boolean) {
        if (!c.mayChange()) return
        act { d ->
            val p = c.api.createPlaylist(title, tags, description, private, d)
            _now.value = _now.value.copy(playlists = _now.value.playlists.orEmpty() + p)
            _messages.tryEmit(context.getString(R.string.player_playlist_created, p.title))
        }
    }

    /** Asks the UI to show the download dialog for [video] (it loads the qualities and options). */
    private val _downloadRequest = MutableStateFlow<VideoSummary?>(null)
    val downloadRequest: StateFlow<VideoSummary?> = _downloadRequest.asStateFlow()
    fun download(video: VideoSummary) { _downloadRequest.value = video }
    fun download() { _now.value.detail?.let { _downloadRequest.value = it.toSummary() } }
    fun dismissDownload() { _downloadRequest.value = null }

    /** The page already open for [viewKey], if any (saves a request when downloading from the video page). */
    fun loadedDetail(viewKey: String): VideoDetail? = _now.value.detail?.takeIf { it.viewKey == viewKey }

    /** True when the device has a working internet connection. */
    fun isOnline(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun message(text: String) { _messages.tryEmit(text) }

    private fun isUnmetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    companion object {
        private const val UP_NEXT_SECONDS = 5
        private const val AWAKE_MS = 30_000L
        private const val RELOAD_PAUSE_MS = 20_000L
        /** What practically every TV can show. */
        private const val TV_HEIGHT = 1080

        /**
         * When addresses that were loaded just now stop working, by the phone's clock. The site says it by its own clock
         * ([until], unix seconds). If that isn't within two hours from now, the phone's clock is wrong, and its usual hour counts.
         */
        internal fun expiry(until: Long?, now: Long = System.currentTimeMillis() / 1000): Long? = until?.let { if (it - now in 0..7200) it else now + 3600 }

        /** 0 = site default, -1 = highest, otherwise the best stream not above the wanted height. */
        fun pickQuality(streams: List<StreamVariant>, wanted: Int): StreamVariant? = when {
            streams.isEmpty() -> null
            wanted == 0 -> streams.firstOrNull { it.isDefault } ?: streams.first()
            wanted < 0 -> streams.maxBy { it.height }
            else -> streams.filter { it.height <= wanted }.maxByOrNull { it.height } ?: streams.minBy { it.height }
        }
    }
}

fun VideoDetail.toSummary() = VideoSummary(id, viewKey, title, thumbnailUrl, null, durationSeconds, views, uploader)

/** The page without anything that only works, or is only allowed, while it is open. */
internal fun VideoDetail.withoutSecrets() = copy(
    streams = emptyList(), streamsExpireAt = null, actionToken = null, commentAddUrl = null, clipSource = null,
    subscription = subscription?.copy(subscribeUrl = "", unsubscribeUrl = ""), comments = comments.map { it.withoutLinks() },
)

enum class LoopMode { OFF, PLAYLIST, VIDEO }

/** The site's related and recommended videos of a page, each once, without hidden ones. */
internal fun suggestions(
    d: VideoDetail?, rules: HideMatcher, notInterested: Set<String>, of: (VideoDetail) -> List<VideoSummary> = { it.related + it.recommended },
): List<VideoSummary> =
    if (d == null) emptyList() else of(d).distinctBy { it.viewKey }.filter { it.viewKey != d.viewKey && it.viewKey !in notInterested && !rules.hides(it) }

/** In a playlist the next one there, or with [loop] the first one after the last; otherwise the first suggestion. */
internal fun nextVideo(viewKey: String?, queue: List<VideoSummary>, loop: Boolean, suggestions: List<VideoSummary>): VideoSummary? {
    val i = queue.indexOfFirst { it.viewKey == viewKey }
    return if (i >= 0) queue.getOrNull(i + 1) ?: queue.first().takeIf { loop } else suggestions.firstOrNull { it.viewKey != viewKey }
}
