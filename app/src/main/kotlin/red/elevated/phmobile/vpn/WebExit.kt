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

/** Sends what the app's web pages load through Tor. They have connections of their own, which [VpnGate] does not see. */
class WebExit internal constructor(private val exit: () -> Exit?) {
    /** The port the web pages use now; 0: none, they go out directly (or through Android's VPN). */
    private val applied = MutableStateFlow(0)

    private var isUsed = false

    private fun port() = (exit() as? Exit.Tor)?.port ?: 0

    /** Call before a web page is opened. */
    @MainThread
    fun use() { isUsed = true; apply() }

    /** Call when the way out has changed. Without a page there is nothing to do, and asking would load Android's whole browser. */
    @MainThread
    internal fun apply() {
        val port = port()
        if (!isUsed || port == applied.value || !WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        val done = Runnable { applied.value = port }
        if (port == 0) ProxyController.getInstance().clearProxyOverride(Runnable::run, done)
        else ProxyController.getInstance().setProxyOverride(ProxyConfig.Builder().addProxyRule("socks://127.0.0.1:$port").build(), Runnable::run, done)
    }

    /** Whether the pages use the right way out. Waits a moment for a change that is on its way. */
    @WorkerThread
    fun isRight(): Boolean {
        val port = port()
        return applied.value == port || runBlocking { withTimeoutOrNull(3_000) { applied.first { it == port } } } != null
    }

    companion object {
        /** A page can ask the phone for its address with this, past every proxy. */
        const val NO_CALLS = "delete window.RTCPeerConnection; delete window.webkitRTCPeerConnection;"
    }
}
