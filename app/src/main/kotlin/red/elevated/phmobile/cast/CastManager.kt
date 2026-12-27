package red.elevated.phmobile.cast

import android.content.Context
import android.os.Build
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import red.elevated.phmobile.R
import red.elevated.phmobile.data.AppLog
import java.io.IOException

/**
 * Streams the video that is open to a Chromecast or a TV (Settings → Playback, "Stream to a device"). It owns everything
 * that belongs to that: the search, the connection, the relay and the player that stands for the device. All its
 * functions are called on the main thread and return at once; the work is done in the background.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class CastManager(
    context: Context,
    private val scope: CoroutineScope,
    /** The client that loads videos from the site. It never talks to the device. */
    private val siteClient: OkHttpClient,
) {
    enum class Step { CONNECTING, CONNECTED, RECONNECTING }

    data class Connection(
        val device: CastDevice,
        val step: Step,
        /** Somebody has to allow the phone at the device. */
        val askingThere: Boolean = false,
    )

    private val app = context.applicationContext
    private val lan = LanNetwork(app)
    private val search = DeviceSearch(app, lan, ::log)
    private fun log(text: String) = AppLog.i("streaming", text)

    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()
    private val _connection = MutableStateFlow<Connection?>(null)
    /** Null = nothing is connected, the phone plays by itself. */
    val connection: StateFlow<Connection?> = _connection.asStateFlow()
    private val _notice = MutableStateFlow<CastNotice?>(null)
    /** Why the last connection failed or ended, until the next one or [clearNotice]. */
    val notice: StateFlow<CastNotice?> = _notice.asStateFlow()
    private val _remote = MutableStateFlow(RemoteState())
    /** What the connected device does. */
    val remote: StateFlow<RemoteState> = _remote.asStateFlow()

    /** Shows the video's real title on the device instead of a neutral word. */
    @Volatile var sendTitle: Boolean = false

    /** Whether the player is on a device right now. */
    val isStreaming: Boolean get() = player?.isRemote == true

    private var player: SwitchPlayer? = null
    private var remotePlayer: RemotePlayer? = null
    private var control: RemoteControl? = null
    private var searching: Job? = null
    private var session: Job? = null
    private var goOnHere = false

    // ---- player ----

    /**
     * The player for the whole app: [phone] while nothing is connected, else the device. [videoOf] tells what is known
     * about a media item of that player.
     */
    fun attach(phone: Player, videoOf: (MediaItem) -> CastVideo?): Player {
        val remote = RemotePlayer(Looper.getMainLooper(), videoOf)
        remotePlayer = remote
        return SwitchPlayer(phone, remote).also { player = it }
    }

    /** An error of the player in words, when it comes from the device. */
    fun words(error: PlaybackException): String? =
        problem(error)?.let { CastNotice(it, _connection.value?.device?.name ?: app.getString(R.string.cast_the_device)).text(app) }

    /** The site's address was too old for the device: the video has to be loaded again. */
    fun isExpired(error: PlaybackException): Boolean = problem(error) == CastProblem.EXPIRED

    private fun problem(error: PlaybackException): CastProblem? = (error.cause as? CastException)?.problem

    // ---- search ----

    /** False on Android 17 and later until the user allows access to the home network ([PERMISSION]). */
    val isNetworkAllowed: Boolean get() = lan.isAllowed

    /** Looks for devices until [stopSearch]; only while somebody looks at the list. */
    fun startSearch() {
        if (searching?.isActive == true || !lan.isAllowed) return
        _devices.value = emptyList()
        searching = scope.launch {
            try { search.found.collect { _devices.value = it } } catch (e: IOException) { log("the search ended: $e") }
        }
    }

    fun stopSearch() {
        searching?.cancel()
        searching = null
    }

    /** Android's own list of Chromecasts; it works without the permission. */
    val canPickWithAndroid: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN

    fun pickWithAndroid() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) scope.launch(Dispatchers.Main) { search.pick()?.let(::connect) }
    }

    // ---- connection ----

    fun connect(device: CastDevice) = begin(device) { device }

    /** Connects to whatever is at the address [text]. */
    fun connectTo(text: String) {
        val name = deviceName(text) ?: return
        val address = DeviceAddress.parse(text) ?: run { _notice.value = CastNotice(CastProblem.BAD_ADDRESS, name); return }
        begin(CastDevice("address", name, null, DeviceKind.CHROMECAST, CastDevice.Unknown)) {
            search.at(address) ?: throw CastException(CastProblem.NOBODY_THERE, "nothing answers at the address")
        }
    }

    /** Ends streaming; a video that is playing goes on on the phone. */
    fun disconnect() {
        goOnHere = true
        session?.cancel()
    }

    fun clearNotice() { _notice.value = null }

    fun setVolume(percent: Int) { control?.setVolume(percent) }
    fun setDeviceMuted(on: Boolean) { control?.setDeviceMuted(on) }

    private fun begin(shown: CastDevice, find: suspend () -> CastDevice) {
        val step = _connection.value?.step
        if (step != null && step != Step.CONNECTING) return
        val before = session
        _notice.value = null
        _connection.value = Connection(shown, Step.CONNECTING)
        session = scope.launch(Dispatchers.Main) {
            before?.cancelAndJoin() // also waits until the device before is left behind properly
            goOnHere = false
            var name = shown.name
            try {
                _connection.value = Connection(shown, Step.CONNECTING)
                val device = find()
                name = device.name
                _connection.value = Connection(device, Step.CONNECTING)
                _notice.value = CastNotice(stream(device), name)
            } catch (e: CastException) {
                log("not connected: ${e.problem}, ${e.message}")
                _notice.value = CastNotice(e.problem, name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { // nothing a device in the network does may end the app
                AppLog.e("streaming", "unexpected", e)
                _notice.value = CastNotice(CastProblem.UNREACHABLE, name)
            } finally {
                nothingConnected(coroutineContext[Job])
            }
        }
    }

    /** Unless the user has already chosen the next device. */
    private fun nothingConnected(job: Job?) { if (job === session) _connection.value = null }

    /** Connects and stays until it is over; returns why. */
    private suspend fun stream(device: CastDevice): CastProblem = coroutineScope {
        val mine = this@CastManager.session
        val over = CompletableDeferred<CastProblem>()
        // Everything of this connection lives in here. It outlives a cancelled [mine] for as long as leaving politely takes.
        val inner = CoroutineScope(
            SupervisorJob(scope.coroutineContext[Job]) + Dispatchers.Default +
                CoroutineExceptionHandler { _, e -> AppLog.e("streaming", "unexpected", e); over.complete(CastProblem.LOST) },
        )
        val session = when (val target = device.target) {
            is CastDevice.Cast -> ChromecastSession(target.hosts, target.port, lan.sockets(target.network), inner, ::log)
            is CastDevice.Dlna -> DlnaSession(target.tv, lan.sockets(), inner, ::log)
            CastDevice.Unknown -> throw CastException(CastProblem.NOBODY_THERE, "no device")
        }
        val gate = Gate(session, inner)
        var problem: CastProblem? = null
        try {
            launch { session.link.collect { onLink(device, it, over, gate) } }
            withContext(Dispatchers.Default) { session.open() }
            log("connected to a ${device.kind}")
            val control = RemoteControl(session, inner, ::log) { video -> ways(device.kind, video, gate) }
            this@CastManager.control = control
            remotePlayer?.use(control)
            player?.toRemote()
            _connection.value = Connection(device, Step.CONNECTED)
            launch {
                control.state.collect { s ->
                    _remote.value = s
                    if (s.phase == Phase.STOPPED) over.complete(CastProblem.STOPPED_THERE) else remotePlayer?.refresh()
                }
            }
            launch { control.state.map { it.playWhenReady && (it.phase == Phase.PLAYING || it.phase == Phase.BUFFERING) }.distinctUntilChanged().collect(lan::keepAwake) }
            over.await().also { problem = it }
        } finally {
            // The phone takes over first and the device is told after that: nobody waits for a slow TV.
            log("the connection ends: ${problem ?: "asked for"}")
            player?.toLocal(play = goOnHere && problem == null)
            remotePlayer?.use(null)
            control?.close()
            control = null
            nothingConnected(mine)
            _remote.value = RemoteState()
            coroutineContext.cancelChildren()
            withContext(NonCancellable + Dispatchers.Default) {
                lan.keepAwake(false)
                session.close()
                gate.end()
                inner.cancel()
            }
        }
    }

    private fun onLink(device: CastDevice, link: Link, over: CompletableDeferred<CastProblem>, gate: Gate) {
        val step = _connection.value?.step ?: return
        when (link) {
            Link.Up -> {
                _connection.value = Connection(device, if (step == Step.RECONNECTING) Step.CONNECTED else step)
                if (gate.hasMoved) control?.reload()
            }
            Link.Asking -> _connection.value = Connection(device, step, askingThere = true)
            Link.Retrying -> _connection.value = Connection(device, Step.RECONNECTING)
            is Link.Down -> over.complete(link.problem)
        }
    }

    /** The relay of one connection: made when a video needs it, on the address the device sees. */
    private inner class Gate(private val session: RemoteSession, private val scope: CoroutineScope) {
        private var relay: Relay? = null

        /** The phone got another address in the network, so the one the device was given leads nowhere. */
        val hasMoved: Boolean get() = synchronized(this) { relay?.let { it.isOpen && it.host != session.phoneAddress } == true }

        fun open(source: RelaySource): String = synchronized(this) {
            val address = session.phoneAddress ?: throw IOException("the phone has no address in the network")
            val current = relay?.takeIf { it.host == address } ?: Relay(address, scope, ::log).also { relay?.close(); relay = it }
            current.publish(source)
        }

        /** What was handed out so far is over. */
        fun close() { synchronized(this) { relay?.withdraw() } }
        fun end() { synchronized(this) { relay?.close(); relay = null } }
    }

    /** How [video] can get to the device, the best way first. The relay stops handing out the video before. */
    private fun ways(kind: DeviceKind, video: CastVideo, gate: Gate): List<RemoteControl.Way> = buildList {
        gate.close()
        val title = if (sendTitle) video.title else app.getString(R.string.cast_neutral_title)
        fun media(url: String, type: String) = RemoteMedia(url, type, title, durationMs = video.durationMs, width = video.width, height = video.height)
        /** The file is opened once here to learn its size, which TVs want to know, and that there is one at all. */
        suspend fun passedOn(source: RelaySource): RemoteMedia = withContext(Dispatchers.IO) {
            // Android 17 keeps the device from reaching the phone until the user allows it.
            if (!lan.isAllowed) throw CastException(CastProblem.NO_ACCESS, "no permission for the home network")
            val size = source.open(0).use { it.total }
            media(gate.open(source), source.type).copy(sizeBytes = size)
        }

        if (video.file != null) {
            add(RemoteControl.Way("the download, through the phone") { passedOn(FileSource(video.file)) })
            return@buildList
        }
        if (kind == DeviceKind.CHROMECAST && video.hls != null) {
            add(RemoteControl.Way("HLS, directly from the site", video.hlsExpiresAt) {
                media(video.hls, MimeTypes.APPLICATION_M3U8).copy(mp4Pieces = HlsInfo.mp4Pieces(siteClient, video.hls).also { log("HLS pieces: ${when (it) { true -> "MP4"; false -> "TS"; null -> "unknown" }}") })
            })
        }
        video.mp4?.let { mp4 ->
            /** Whatever goes wrong at the site counts as a failed connection here. */
            suspend fun address(fresh: Boolean): String? = try {
                mp4(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IOException("the site gives no address: $e", e)
            }
            add(RemoteControl.Way("MP4, through the phone") { address(false)?.let { passedOn(WebSource(siteClient, it) { address(true) }) } })
        }
    }

    companion object {
        /** What has to be asked for on Android 17 and later, see [isNetworkAllowed]. */
        const val PERMISSION = LanNetwork.PERMISSION
    }
}
