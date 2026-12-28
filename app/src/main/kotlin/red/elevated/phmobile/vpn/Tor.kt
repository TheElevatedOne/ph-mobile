package red.elevated.phmobile.vpn

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import net.freehaven.tor.control.TorControlConnection
import org.torproject.jni.TorService
import red.elevated.phmobile.data.AppLog
import java.io.File
import java.io.IOException

/**
 * Tor, as its library for Android brings it: a service inside the app with a SOCKS proxy on the phone. Once started it runs
 * for as long as the app does and only sleeps while it is not used, because ending it sometimes takes the whole app down
 * (its threads still use what it has thrown away). [onEnded]: it stopped by itself after it was up.
 */
internal class Tor(private val context: Context, private val onEnded: () -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    @Volatile private var bound: Bound? = null
    private val control: TorControlConnection? get() = bound?.service?.torControlConnection

    /** Whether what [up] returned still holds. */
    val isUp: Boolean get() = bound?.let { it.isAwake && !it.hasStopped } == true

    /** Returns once Tor has a path through its network. [onProgress]: 0 to 100. */
    suspend fun up(onProgress: (Int) -> Unit): Exit.Tor {
        val tor = bound?.takeIf { !it.hasStopped } ?: start()
        var last = -1
        var since = SystemClock.elapsedRealtime()
        while (true) {
            if (!tor.isAwake && control != null) wake(tor)
            val percent = ask("status/bootstrap-phase")?.let { PROGRESS.find(it) }?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (percent != last) { last = percent; since = SystemClock.elapsedRealtime(); onProgress(percent) }
            if (tor.isAwake && percent == 100 && ask("circuit-status")?.contains(" BUILT ") == true) {
                ask("net/listeners/socks")?.let { PORT.find(it) }?.groupValues?.get(1)?.toIntOrNull()?.let { return Exit.Tor(it) }
            }
            if (tor.hasStopped || SystemClock.elapsedRealtime() - since > STALL_MS) {
                AppLog.w("vpn", "Tor stopped at $percent %")
                down()
                throw ExitException(VpnProblem.TOR_NO_ANSWER)
            }
            delay(250)
        }
    }

    private fun wake(tor: Bound) {
        AppLog.i("vpn", "Tor ${TorService.VERSION_NAME} wakes up")
        tor.before = total() ?: (0L to 0L)
        tor.isAwake = true
        tell { setConf("DisableNetwork", "0") }
        // After a day without use Tor waits for somebody to ask, and after an hour it keeps no path ready.
        tell { signal("ACTIVE") }
        if (ask("status/bootstrap-phase")?.contains("PROGRESS=100") == true) tell { extendCircuit("0", "") }
    }

    /** No connection is left open, and none is made. */
    fun down() {
        val tor = bound ?: return
        if (tor.hasStopped) {
            bound = null
            tor.release()
        } else if (tor.isAwake) {
            tor.isAwake = false
            tell { setConf("DisableNetwork", "1") }
        } else {
            return
        }
        AppLog.i("vpn", "Tor off")
    }

    /** Other computers carry what is asked from now on. Tor itself takes this at most every 10 seconds. */
    fun newRoute() { tell { signal("NEWNYM") } }

    /** Bytes received and sent since [up]. */
    fun traffic(): Pair<Long, Long>? {
        val (read, written) = bound?.before ?: return null
        return total()?.let { it.first - read to it.second - written }
    }

    private fun total(): Pair<Long, Long>? = ask("traffic/read")?.toLongOrNull()?.let { read -> ask("traffic/written")?.toLongOrNull()?.let { read to it } }

    private fun ask(what: String): String? = try { control?.getInfo(what)?.trim() } catch (_: IOException) { null }

    private fun tell(what: TorControlConnection.() -> Unit) {
        try { control?.what() } catch (e: IOException) { AppLog.w("vpn", "Tor: $e") }
    }

    private fun start(): Bound {
        bound?.release()
        val torrc = TorService.getTorrc(context)
        val options = mapOf(
            "ClientOnly" to "1",
            // Until [wake].
            "DisableNetwork" to "1",
            "AvoidDiskWrites" to "1",
            "DormantCanceledByStartup" to "1",
            "HTTPTunnelPort" to "0",
            "GeoIPFile" to countries(torrc.resolveSibling("geoip-${TorService.VERSION_NAME}-${Countries.FOR_TOR.joinToString("")}")).absolutePath,
            "ExitNodes" to Countries.FOR_TOR.joinToString(",") { "{${it.lowercase()}}" },
            // A video's address may only work for who asked for it, so the way out has to stay for as long as one plays.
            "MaxCircuitDirtiness" to "7200",
            // The site ties a file to the address that asked for its link. With several paths at once the two can differ.
            "ConfluxEnabled" to "0",
        )
        torrc.writeText(options.entries.joinToString("\n", postfix = "\n") { (name, value) -> "$name $value" })
        return Bound().also { bound = it }
    }

    /** Which addresses are in [Countries.FOR_TOR]. The library's list has all countries in 10 MB, which Tor would read at every start. */
    private fun countries(file: File): File {
        if (file.exists()) return file
        file.parentFile?.listFiles { f -> f.name.startsWith("geoip-") }?.forEach { it.delete() }
        val ends = Countries.FOR_TOR.map { ",$it" }
        val part = file.resolveSibling(file.name + ".tmp")
        context.resources.openRawResource(org.torproject.jni.R.raw.geoip).bufferedReader().useLines { lines ->
            part.bufferedWriter().use { out -> lines.filter { l -> ends.any(l::endsWith) }.forEach { out.append(it).append('\n') } }
        }
        part.renameTo(file)
        return file
    }

    /** The running service, with what the app listens to while it does. */
    private inner class Bound {
        @Volatile var service: TorService? = null
        @Volatile var hasStopped = false
        @Volatile var isAwake = false
        /** What it had received and sent when it woke up. */
        @Volatile var before = 0L to 0L
        private var network: Network? = null

        private val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) { service = (binder as? TorService.LocalBinder)?.service }
            override fun onServiceDisconnected(name: ComponentName?) = stopped()
        }

        private val status = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // The one from the service before this one comes before this one has a connection.
                if (service?.torControlConnection != null && intent.getStringExtra(TorService.EXTRA_STATUS) == TorService.STATUS_STOPPING) stopped()
            }
        }

        /** From Wi-Fi to mobile data: Tor would wait for its old connections to time out. */
        private val networks = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val last = this@Bound.network
                this@Bound.network = network
                if (isAwake && last != null && last != network) tell { setConf("DisableNetwork", "1"); setConf("DisableNetwork", "0") }
            }
        }

        init {
            ContextCompat.registerReceiver(context, status, IntentFilter(TorService.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
            connectivity.registerDefaultNetworkCallback(networks)
            context.bindService(Intent(context, TorService::class.java), connection, Context.BIND_AUTO_CREATE)
        }

        private fun stopped() {
            hasStopped = true
            if (bound === this && isAwake) onEnded()
        }

        fun release() {
            context.unregisterReceiver(status)
            connectivity.unregisterNetworkCallback(networks)
            context.unbindService(connection)
        }
    }

    private companion object {
        const val STALL_MS = 45_000L
        val PROGRESS = Regex("""PROGRESS=(\d+)""")
        val PORT = Regex(""":(\d+)""")
    }
}
