package red.elevated.phmobile.vpn

import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.Collections
import java.util.WeakHashMap
import javax.net.SocketFactory

/** The VPN is switched on but not there, so the app asks nothing. */
class VpnDownException : UnknownHostException("vpn")

/**
 * Ties the app's connections to the VPN, so that they fail when it ends instead of going around it, and
 * lets the app's requests through only while the VPN is as the user wants it: either off, or on and connected.
 */
class VpnGate(private val vpn: () -> VpnManager) {
    private val sockets: MutableSet<Socket> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    /** Every client of the app that asks the internet is built with this. */
    fun guard(builder: OkHttpClient.Builder): OkHttpClient.Builder = builder.dns(dns).socketFactory(factory).proxySelector(proxies)

    /** Ends all connections: those made before the VPN go around it, and those made with it lead nowhere afterwards. */
    fun closeAll() {
        val all = synchronized(sockets) { sockets.toList().also { sockets.clear() } }
        for (s in all) try { s.close() } catch (_: IOException) { }
    }

    /** A proxy of the phone's own settings would be asked instead of the VPN. */
    private val proxies = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> =
            (if (uri == null || vpn().wanted.value) null else getDefault()?.select(uri)) ?: listOf(Proxy.NO_PROXY)
        override fun connectFailed(uri: URI?, address: SocketAddress?, e: IOException?) { getDefault()?.connectFailed(uri, address, e) }
    }

    private val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val vpn = vpn()
            if (!vpn.mayAsk()) throw VpnDownException()
            return when (val exit = vpn.exit) {
                null -> if (vpn.wanted.value) throw VpnDownException() else Dns.SYSTEM.lookup(hostname)
                is Exit.WireGuard -> exit.network.getAllByName(hostname).asList()
                is Exit.Tor -> listOf(TorSocket.placeholder(hostname))
            }
        }
    }

    private val factory = object : SocketFactory() {
        override fun createSocket(): Socket {
            val vpn = vpn()
            val exit = vpn.exit
            val socket = when (exit) {
                null -> if (vpn.wanted.value) throw VpnDownException() else Socket()
                is Exit.WireGuard -> Socket().also(exit.network::bindSocket)
                is Exit.Tor -> TorSocket(exit.port)
            }
            sockets += socket
            // The VPN was switched or changed in between, and closeAll() came before this one was known: it would go around.
            if (vpn.exit !== exit || (exit == null && vpn.wanted.value)) {
                try { socket.close() } catch (_: IOException) { }
                throw VpnDownException()
            }
            return socket
        }
        // OkHttp only uses the one above.
        override fun createSocket(host: String, port: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int): Socket = throw UnsupportedOperationException()
        override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress, localPort: Int): Socket = throw UnsupportedOperationException()
    }
}

/** A connection through Tor's proxy. Tor gets the name of the server, not its address, so nobody else is asked for that. */
internal class TorSocket(port: Int) : Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port))) {
    override fun connect(endpoint: SocketAddress, timeout: Int) {
        val to = endpoint as InetSocketAddress
        super.connect(InetSocketAddress.createUnresolved(to.hostString, to.port), timeout)
    }

    companion object {
        /** OkHttp wants an address before it connects. This one belongs to nobody (240.0.0.0/4) and carries the name to [connect]. */
        fun placeholder(host: String): InetAddress {
            val n = host.hashCode()
            return InetAddress.getByAddress(host, byteArrayOf((240 or (n ushr 24 and 7)).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
        }
    }
}
