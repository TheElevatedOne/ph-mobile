package red.elevated.phmobile.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.VpnService
import android.provider.OpenableColumns
import androidx.core.content.edit
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Statistics
import com.wireguard.android.backend.Tunnel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import red.elevated.phmobile.data.AppLog
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

sealed interface VpnState {
    data object Off : VpnState
    data object Connecting : VpnState
    /** The server has answered. [since]: milliseconds since 1970. */
    data class On(val since: Long) : VpnState
    data class Failed(val problem: VpnProblem) : VpnState
}

enum class VpnProblem {
    /** Android's question was not answered with yes, or another VPN has taken over since. */
    NOT_ALLOWED,
    NO_ANSWER,
    /** Android ended it, or doesn't let it start now. */
    ENDED,
    NO_FILE,
}

/**
 * The app's VPN: Android's own VPN service with WireGuard, for this app alone. While it is wanted but not connected nothing
 * is asked of the internet ([VpnGate]).
 */
class VpnManager(private val context: Context, private val scope: CoroutineScope, private val gate: VpnGate) {
    private val prefs = context.getSharedPreferences("vpn", Context.MODE_PRIVATE)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val store = VpnStore(context.filesDir)
    private val backend by lazy { GoBackend(context) }
    private val turn = Mutex()
    private var job: Job? = null
    @Volatile private var isUp = false

    private val _wanted = MutableStateFlow(prefs.getBoolean(KEY, false))
    val wanted: StateFlow<Boolean> = _wanted.asStateFlow()
    private val _state = MutableStateFlow(if (_wanted.value) VpnState.Connecting else VpnState.Off)
    val state: StateFlow<VpnState> = _state.asStateFlow()
    private val _servers = MutableStateFlow(VpnStore.Content())
    internal val servers: StateFlow<VpnStore.Content> = _servers.asStateFlow()
    private val loaded = scope.launch(Dispatchers.IO) { val found = store.read(); _servers.value = found }

    /** The VPN's way out while it is connected. */
    @Volatile var network: Network? = null
        private set

    /** Nothing may be asked of the internet now. */
    val isBlocking: Boolean get() = _wanted.value && _state.value !is VpnState.On

    private val tunnel = object : Tunnel {
        override fun getName() = "VPN" // Android shows it
        override fun onStateChange(newState: Tunnel.State) {
            AppLog.i("vpn", "tunnel $newState")
            isUp = newState == Tunnel.State.UP
            // Only what Android did itself: another VPN was started, or this one was ended in Android's settings.
            if (newState == Tunnel.State.DOWN && _state.value is VpnState.On) {
                network = null
                _state.value = VpnState.Failed(VpnProblem.ENDED)
                gate.closeAll()
            }
        }
    }

    /** What to show the user before [turnOn], the first time and after another VPN was used: Android's question. */
    fun question() = VpnService.prepare(context)

    fun turnOn() {
        prefs.edit(commit = true) { putBoolean(KEY, true) }
        _state.value = VpnState.Connecting
        _wanted.value = true
        gate.closeAll()
        connect()
    }

    fun turnOff() {
        job?.cancel()
        prefs.edit(commit = true) { putBoolean(KEY, false) }
        scope.launch(Dispatchers.IO) {
            turn.withLock {
                if (_wanted.value) {
                    _wanted.value = false
                    _state.value = VpnState.Off
                    network = null
                    down()
                    gate.closeAll()
                }
            }
        }
    }

    /** When the app starts or comes back to the screen: Android doesn't always let a VPN start in the background. */
    fun resume() {
        if (_wanted.value && _state.value !is VpnState.On && job?.isActive != true) connect()
    }

    private fun connect() {
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            loaded.join()
            for (pause in PAUSES) {
                _state.value = VpnState.Connecting
                val problem = turn.withLock { attempt() } ?: return@launch
                _state.value = VpnState.Failed(problem)
                AppLog.w("vpn", "not connected: $problem")
                if (problem != VpnProblem.NO_ANSWER) return@launch
                delay(pause)
            }
        }
    }

    private suspend fun attempt(): VpnProblem? {
        val server = _servers.value.server ?: return VpnProblem.NO_FILE
        if (VpnService.prepare(context) != null) return VpnProblem.NOT_ALLOWED
        val started = System.currentTimeMillis()
        try {
            val config = VpnFile.config(server.text, context.packageName)
            if (isUp) {
                // Until the tunnel before this one is gone Android still gives its network.
                down()
                withTimeoutOrNull(GONE_MS) { while (vpnNetwork() != null) delay(50) }
            }
            val found = withTimeoutOrNull(ANSWER_MS) {
                var own: Network? = null
                while (own == null || !hasAnswered()) {
                    // The library ends its service a moment after a tunnel, and a new one that is there by then with it.
                    if (!isUp) backend.setState(tunnel, Tunnel.State.UP, config)
                    delay(100)
                    own = vpnNetwork()
                }
                own
            }
            if (found == null) { down(); return VpnProblem.NO_ANSWER }
            network = found
            _state.value = VpnState.On(System.currentTimeMillis())
            AppLog.i("vpn", "connected in ${System.currentTimeMillis() - started} ms")
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: BackendException) {
            AppLog.w("vpn", "WireGuard: ${e.reason}")
            return if (e.reason == BackendException.Reason.VPN_NOT_AUTHORIZED) VpnProblem.NOT_ALLOWED else VpnProblem.ENDED
        } catch (e: Exception) {
            AppLog.w("vpn", "start: ${e.javaClass.simpleName}") // not its text, which could quote the file
            return VpnProblem.ENDED
        }
    }

    private fun down() {
        try { backend.setState(tunnel, Tunnel.State.DOWN, null) } catch (e: Exception) { AppLog.w("vpn", "stop: ${e.javaClass.simpleName}") }
    }

    /** The app is the only one the VPN is for, so the network Android gives it is the VPN as soon as that is up. */
    private fun vpnNetwork(): Network? = connectivity.activeNetwork?.takeIf {
        connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    private fun hasAnswered(): Boolean = statistics()?.let { s -> s.peers().any { (s.peer(it)?.latestHandshakeEpochMillis ?: 0) > 0 } } == true

    private fun statistics(): Statistics? = try { backend.getStatistics(tunnel) } catch (_: Exception) { null }

    /** Bytes received and sent since it was connected. */
    suspend fun traffic(): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        if (_state.value is VpnState.On) statistics()?.let { it.totalRx() to it.totalTx() } else null
    }

    // ---- files ----

    /** Adds the file at [uri]. Fails with [VpnFileException] or an [IOException]. */
    suspend fun add(uri: Uri): VpnServer = withContext(Dispatchers.IO) {
        loaded.join()
        val text = context.contentResolver.openInputStream(uri)?.use { it.readNBytes(MOST_BYTES).decodeToString() } ?: throw FileNotFoundException()
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        val server = VpnFile.read(UUID.randomUUID().toString(), name, text)
        change { c -> VpnStore.Content(c.servers.filter { it.text != text } + server, server.id) }
        if (_wanted.value) reconnect()
        server
    }

    suspend fun choose(id: String) {
        if (_servers.value.server?.id == id) return
        change { it.copy(chosen = id) }
        if (_wanted.value) reconnect()
    }

    suspend fun remove(id: String) {
        val used = _servers.value.server?.id == id
        change { c -> c.copy(servers = c.servers.filter { it.id != id }) }
        if (used && _wanted.value) if (_servers.value.server == null) turnOff() else reconnect()
    }

    private fun reconnect() {
        network = null
        _state.value = VpnState.Connecting
        gate.closeAll()
        connect()
    }

    private suspend fun change(edit: (VpnStore.Content) -> VpnStore.Content) = withContext(Dispatchers.IO) {
        loaded.join()
        _servers.update(edit)
        store.write(_servers.value)
    }

    init {
        if (_wanted.value) connect()
    }

    private companion object {
        const val KEY = "on"
        const val ANSWER_MS = 12_000L
        const val GONE_MS = 2_000L
        const val MOST_BYTES = 64 * 1024
        /** Between the attempts, as long as the server doesn't answer. */
        val PAUSES = listOf(3_000L, 10_000L, 30_000L, 60_000L)
    }
}
