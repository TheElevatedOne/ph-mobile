package red.elevated.phmobile.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import com.wireguard.android.backend.BackendException
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Statistics
import com.wireguard.android.backend.Tunnel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import red.elevated.phmobile.data.AppLog

/** Android's own VPN service with a WireGuard file, for this app alone. [onEnded]: Android ended it after it was up. */
internal class WireGuard(private val context: Context, private val onEnded: () -> Unit) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val backend by lazy { GoBackend(context) }
    @Volatile var isUp = false
        private set
    @Volatile private var isStopping = false

    private val tunnel = object : Tunnel {
        override fun getName() = "VPN" // Android shows it
        override fun onStateChange(newState: Tunnel.State) {
            AppLog.i("vpn", "tunnel $newState")
            isUp = newState == Tunnel.State.UP
            // Another VPN was started, or this one was ended in Android's settings.
            if (!isUp && !isStopping) onEnded()
        }
    }

    /** Returns once the server has answered. */
    suspend fun up(server: VpnServer): Exit.WireGuard {
        if (VpnService.prepare(context) != null) throw ExitException(VpnProblem.NOT_ALLOWED)
        try {
            val config = VpnFile.config(server.text, context.packageName)
            if (isUp) {
                // Until the tunnel before this one is gone Android still gives its network.
                down()
                withTimeoutOrNull(GONE_MS) { while (network() != null) delay(50) }
            }
            val found = withTimeoutOrNull(ANSWER_MS) {
                var own: Network? = null
                while (own == null || !hasAnswered()) {
                    // The library ends its service a moment after a tunnel, and a new one that is there by then with it.
                    if (!isUp) backend.setState(tunnel, Tunnel.State.UP, config)
                    delay(100)
                    own = network()
                }
                own
            }
            if (found != null) return Exit.WireGuard(found)
            down()
            throw ExitException(VpnProblem.NO_ANSWER)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExitException) {
            throw e
        } catch (e: BackendException) {
            AppLog.w("vpn", "WireGuard: ${e.reason}")
            throw ExitException(
                when (e.reason) {
                    BackendException.Reason.VPN_NOT_AUTHORIZED -> VpnProblem.NOT_ALLOWED
                    // The name of the server was not found, as without a network: tried again like a server that is silent.
                    BackendException.Reason.DNS_RESOLUTION_FAILURE -> VpnProblem.NO_ANSWER
                    else -> VpnProblem.ENDED
                },
            )
        } catch (e: Exception) {
            AppLog.w("vpn", "start: ${e.javaClass.simpleName}") // not its text, which could quote the file
            throw ExitException(VpnProblem.ENDED)
        }
    }

    fun down() {
        if (!isUp) return
        isStopping = true
        try {
            backend.setState(tunnel, Tunnel.State.DOWN, null)
        } catch (e: Exception) {
            AppLog.w("vpn", "stop: ${e.javaClass.simpleName}")
        } finally {
            isStopping = false
        }
    }

    /** Bytes received and sent. */
    fun traffic(): Pair<Long, Long>? = statistics()?.let { it.totalRx() to it.totalTx() }

    /** The app is the only one the VPN is for, so the network Android gives it is the VPN as soon as that is up. */
    private fun network(): Network? = connectivity.activeNetwork?.takeIf {
        connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    }

    private fun hasAnswered(): Boolean = statistics()?.let { s -> s.peers().any { (s.peer(it)?.latestHandshakeEpochMillis ?: 0) > 0 } } == true

    private fun statistics(): Statistics? = if (!isUp) null else try { backend.getStatistics(tunnel) } catch (_: Exception) { null }

    private companion object {
        const val ANSWER_MS = 12_000L
        const val GONE_MS = 2_000L
    }
}
