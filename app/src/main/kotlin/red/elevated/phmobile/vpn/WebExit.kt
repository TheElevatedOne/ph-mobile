package red.elevated.phmobile.vpn

import androidx.annotation.MainThread
import androidx.annotation.WorkerThread
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import red.elevated.phmobile.data.AppLog

/**
 * Sends what the app's web pages load through Tor. They have connections of their own, which [VpnGate] does not see.
 * [wanted]: the VPN is switched on, whether it is there or not.
 */
class WebExit internal constructor(private val exit: () -> Exit?, private val wanted: () -> Boolean) {
    /** The port the web pages use now; 0: none, they go out directly (or through Android's VPN). */
    private val applied = MutableStateFlow(0)

    /** The port asked for last. Android answers later, in the order of the questions. */
    private var asked = 0

    private var isUsed = false

    /** [NOWHERE] while the VPN is wanted but not there: what a page was allowed to load before must not go out directly now. */
    private fun port(): Int = when (val now = exit()) {
        is Exit.Tor -> now.port
        is Exit.WireGuard -> 0
        null -> if (wanted()) NOWHERE else 0
    }

    /** Call before a web page is opened. */
    @MainThread
    fun use() { isUsed = true; apply() }

    /** Call when the way out has changed. Without a page there is nothing to do, and asking would load Android's whole browser. */
    @MainThread
    internal fun apply() {
        val port = port()
        if (!isUsed || port == asked || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        asked = port
        val done = Runnable { applied.value = port }
        if (port == 0) ProxyController.getInstance().clearProxyOverride(Runnable::run, done)
        else ProxyController.getInstance().setProxyOverride(ProxyConfig.Builder().addProxyRule("socks://127.0.0.1:$port").build(), Runnable::run, done)
    }

    /** Whether the pages use the right way out. Waits a moment for a change that is on its way. */
    @WorkerThread
    fun isRight(): Boolean {
        val port = port()
        if (applied.value == port) return true
        // The first page of all starts Android's whole browser, which takes seconds on a slow phone.
        val isThere = runBlocking { withTimeoutOrNull(12_000) { applied.first { it == port } } } != null
        if (!isThere) AppLog.w("web", "the way out for pages is not set yet")
        return isThere
    }

    companion object {
        /** A page can ask the phone for its address with this, past every proxy. */
        const val NO_CALLS = "delete window.RTCPeerConnection; delete window.webkitRTCPeerConnection;"

        /** A port of the phone on which nobody listens, and no app may: what is sent there fails. */
        private const val NOWHERE = 9
    }
}
