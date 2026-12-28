package red.elevated.phmobile.vpn

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.net.UnknownHostException
import java.util.Collections
import java.util.WeakHashMap
import javax.net.SocketFactory

/** The VPN is switched on but not there, so the app asks nothing. */
class VpnDownException : UnknownHostException("vpn")

/**
 * Ties the app's connections to the VPN, so that they fail when it ends instead of going around it, and
 * lets the app's requests through only while the VPN is as the user wants it: either off, or on and connected. While it
 * connects they wait a little, so that a page opened right after the start still loads.
 */
class VpnGate(private val vpn: () -> VpnManager) {
    private val sockets: MutableSet<Socket> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    /** Every client of the app that asks the internet is built with this. */
    fun guard(builder: OkHttpClient.Builder): OkHttpClient.Builder = builder.dns(dns).socketFactory(factory)

    /** Ends all connections: those made before the VPN go around it, and those made with it lead nowhere afterwards. */
    fun closeAll() {
        val all = synchronized(sockets) { sockets.toList().also { sockets.clear() } }
        for (s in all) try { s.close() } catch (_: IOException) { }
    }

    private val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val vpn = vpn()
            if (vpn.state.value == VpnState.Connecting) runBlocking { withTimeoutOrNull(WAIT_MS) { vpn.state.first { it != VpnState.Connecting } } }
            if (!vpn.wanted.value) return Dns.SYSTEM.lookup(hostname)
            return (vpn.network ?: throw VpnDownException()).getAllByName(hostname).asList()
        }
    }

    private val factory = object : SocketFactory() {
        override fun createSocket(): Socket {
            val vpn = vpn()
            val socket = Socket()
            if (vpn.wanted.value) (vpn.network ?: throw VpnDownException()).bindSocket(socket)
            return socket.also { sockets += it }
        }
        // OkHttp only uses the one above.
        override fun createSocket(host: String, port: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
    }

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
