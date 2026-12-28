package red.elevated.phmobile.vpn

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
    /** [percent]: how far Tor is; null for a server, which answers at once or not at all. */
    data class Connecting(val percent: Int? = null) : VpnState
    /** It works. [since]: milliseconds since 1970. */
    data class On(val since: Long) : VpnState
    /** [country]: ISO code, with the two problems that are about it. */
    data class Failed(val problem: VpnProblem, val country: String? = null) : VpnState
}

enum class VpnProblem {
    /** Android's question was not answered with yes, or another VPN has taken over since. */
    NOT_ALLOWED,
    NO_ANSWER,
    TOR_NO_ANSWER,
    /** It was there and ended, or Android doesn't let it start now. */
    ENDED,
    /** The server is in a country where sites have to check their visitors, or are forbidden. It is not used unless the user says so. */
    COUNTRY_CHECK,
    COUNTRY_FORBIDDEN,
}

/**
 * The app's VPN, for this app alone: Tor, or a server of the user's own with a WireGuard file. While it is wanted but not
 * connected nothing is asked of the internet ([VpnGate] for the app, [web] for its web pages).
 */
class VpnManager(private val context: Context, private val scope: CoroutineScope, private val gate: VpnGate) {
    private val prefs = context.getSharedPreferences("vpn", Context.MODE_PRIVATE)
    private val store = VpnStore(context.filesDir)
    private val tor = Tor(context, ::ended)
    private val wireGuard = WireGuard(context, ::ended)
    private val turn = Mutex()
    /** For [job], [exit] and the state together: they are changed from several threads, also by an attempt that was cancelled. */
    private val lock = Any()
    private var job: Job? = null

    private val _wanted = MutableStateFlow(prefs.getBoolean(KEY, false))
    val wanted: StateFlow<Boolean> = _wanted.asStateFlow()
    private val _state = MutableStateFlow(if (_wanted.value) VpnState.Connecting() else VpnState.Off)
    val state: StateFlow<VpnState> = _state.asStateFlow()
    private val _servers = MutableStateFlow(VpnStore.Content())
    internal val servers: StateFlow<VpnStore.Content> = _servers.asStateFlow()
    private val loaded = scope.launch(Dispatchers.IO) { val found = store.read(); _servers.value = found }

    /** The way out while it is connected. */
    @Volatile internal var exit: Exit? = null
        private set
    val web = WebExit({ exit }, { _wanted.value })

    /** Nothing may be asked of the internet now. */
    val isBlocking: Boolean get() = _wanted.value && exit == null
    val isTor: Boolean get() = _wanted.value && _servers.value.server == null

    /** While it connects this waits a little, so that a page opened right after the start still loads. Then: whether something may be asked. */
    @WorkerThread
    fun mayAsk(): Boolean {
        if (_state.value is VpnState.Connecting) runBlocking { withTimeoutOrNull(WAIT_MS) { _state.first { it !is VpnState.Connecting } } }
        return !isBlocking
    }

    /** What to show the user before [turnOn]: Android's question, which only its own VPN service needs. */
    fun question(): Intent? = if (_servers.value.server == null) null else VpnService.prepare(context)

    fun turnOn() {
        prefs.edit(commit = true) { putBoolean(KEY, true) }
        _wanted.value = true
        connect()
    }

    fun turnOff() {
        prefs.edit(commit = true) { putBoolean(KEY, false) }
        // At once, not after an attempt that still runs: switched on again in the meantime, it would be switched off by that.
        synchronized(lock) {
            job?.cancel()
            job = null
            _wanted.value = false
            _state.value = VpnState.Off
            leave()
        }
        scope.launch(Dispatchers.IO) {
            turn.withLock { if (!_wanted.value) { tor.down(); wireGuard.down() } }
        }
    }

    /** When the app starts or comes back to the screen: Android doesn't always let a VPN start in the background. */
    fun resume() {
        if (synchronized(lock) { _wanted.value && _state.value !is VpnState.On && job?.isActive != true }) connect()
    }

    /** Through Tor: other computers carry the traffic from now on, and the site sees another address. */
    fun newRoute() {
        scope.launch(Dispatchers.IO) { tor.newRoute(); gate.closeAll() }
    }

    private fun connect() {
        synchronized(lock) {
            if (!_wanted.value) return
            job?.cancel()
            leave()
            _state.value = VpnState.Connecting()
            job = scope.launch(Dispatchers.IO) {
                val mine = coroutineContext.job
                loaded.join()
                for (pause in PAUSES) {
                    say(mine, VpnState.Connecting())
                    val failed = turn.withLock { attempt(mine) } ?: return@launch
                    say(mine, failed)
                    val problem = failed.problem
                    AppLog.w("vpn", "not connected: $problem ${failed.country.orEmpty()}")
                    if (problem != VpnProblem.NO_ANSWER && problem != VpnProblem.TOR_NO_ANSWER) return@launch
                    delay(pause)
                }
            }
        }
    }

    /** An attempt that was cancelled may still run for a moment. What it finds is about the way before, so it says nothing. */
    private fun say(mine: Job, state: VpnState) {
        synchronized(lock) { if (mine.isActive) _state.value = state }
    }

    private suspend fun attempt(mine: Job): VpnState.Failed? {
        val started = System.currentTimeMillis()
        val server = _servers.value.server
        val found = try {
            if (server == null) {
                wireGuard.down()
                tor.up { say(mine, VpnState.Connecting(it)) }
            } else {
                tor.down()
                wireGuard.up(server)
            }
        } catch (e: ExitException) {
            return VpnState.Failed(e.problem)
        }
        // Tor only leaves in countries that are fine.
        if (found is Exit.WireGuard && server?.anyway == false) {
            val country = Countries.of(found, VpnFile.address(server).orEmpty(), context.resources)
            AppLog.i("vpn", "server in ${country ?: "?"}")
            Countries.problem(country)?.let { wireGuard.down(); return VpnState.Failed(it, country) }
        }
        synchronized(lock) {
            mine.ensureActive()
            // It can have ended since it was up, while the country was asked for: nobody listened to that yet.
            if (!(if (found is Exit.Tor) tor.isUp else wireGuard.isUp)) return VpnState.Failed(VpnProblem.ENDED)
            exit = found
            _state.value = VpnState.On(System.currentTimeMillis())
        }
        scope.launch(Dispatchers.Main) { web.apply() }
        AppLog.i("vpn", "connected${if (server == null) " through Tor" else ""} in ${System.currentTimeMillis() - started} ms")
        return null
    }

    private fun ended() {
        synchronized(lock) {
            if (_state.value !is VpnState.On) return
            leave()
            _state.value = VpnState.Failed(VpnProblem.ENDED)
        }
        if (_servers.value.server == null) scope.launch(Dispatchers.IO) { turn.withLock { tor.down() } }
    }

    /** From here on the way out is another one, or none. */
    private fun leave() {
        exit = null
        gate.closeAll()
        scope.launch(Dispatchers.Main) { web.apply() }
    }

    /** Bytes received and sent since it was connected. */
    suspend fun traffic(): Pair<Long, Long>? = withContext(Dispatchers.IO) {
        when (exit) {
            null -> null
            is Exit.Tor -> tor.traffic()
            is Exit.WireGuard -> wireGuard.traffic()
        }
    }

    // ---- files ----

    /** Adds the file at [uri] and uses it from now on. Fails with [VpnFileException] or an [IOException]. */
    suspend fun add(uri: Uri): VpnServer = withContext(Dispatchers.IO) {
        loaded.join()
        val text = context.contentResolver.openInputStream(uri)?.use { input ->
            // Not readNBytes: Android has that from 13 on.
            val bytes = ByteArray(MOST_BYTES)
            var size = 0
            while (size < bytes.size) {
                val n = input.read(bytes, size, bytes.size - size)
                if (n < 0) break
                size += n
            }
            bytes.decodeToString(0, size)
        } ?: throw FileNotFoundException()
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        val server = VpnFile.read(UUID.randomUUID().toString(), name, text)
        change { c -> VpnStore.Content(c.servers.filter { it.text != text } + server, server.id) }
        server
    }

    /** [id]: null for Tor. */
    suspend fun choose(id: String?) { if (_servers.value.server?.id != id) change { it.copy(chosen = id) } }

    /** The warning about the country of the server was read. */
    fun useAnyway() {
        val id = _servers.value.server?.id ?: return
        scope.launch {
            change { c -> c.copy(servers = c.servers.map { if (it.id == id) it.copy(anyway = true) else it }) }
            if (_wanted.value) connect()
        }
    }

    suspend fun remove(id: String) = change { c -> VpnStore.Content(c.servers.filter { it.id != id }, c.chosen.takeIf { it != id }) }

    private suspend fun change(edit: (VpnStore.Content) -> VpnStore.Content) = withContext(NonCancellable) {
        val before = _servers.value.server
        try {
            withContext(Dispatchers.IO) {
                loaded.join()
                _servers.update(edit)
                store.write(_servers.value)
            }
        } finally {
            // Also when the page that asked is closed by now or the file was not written: else the way before would stay in use.
            if (_servers.value.server?.id != before?.id) connect()
        }
    }

    init {
        if (_wanted.value) connect()
    }

    private companion object {
        const val KEY = "on"
        const val WAIT_MS = 45_000L
        const val MOST_BYTES = 64 * 1024
        /** Between the attempts, as long as nobody answers. */
        val PAUSES = listOf(3_000L, 10_000L, 30_000L, 60_000L)
    }
}
