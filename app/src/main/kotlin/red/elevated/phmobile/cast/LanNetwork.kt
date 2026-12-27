package red.elevated.phmobile.cast

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import red.elevated.phmobile.cast.LanSockets.Companion.connected
import java.io.IOException
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketException

/** The phone's place in the home network: which way out leads there, and whether the app may use it. */
internal class LanNetwork(context: Context) {
    private val app = context.applicationContext
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val wifi = app.getSystemService(WifiManager::class.java)
    private val power = app.getSystemService(PowerManager::class.java)

    /**
     * Android 17 blocks the home network until the user allows it (group "Nearby devices"): connections in both
     * directions, the search and mDNS. Before that there is no such permission.
     */
    val isAllowed: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN || app.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Through the home network even when a VPN or mobile data is the usual way out. */
    fun sockets(preferred: Network? = null) = LanSockets { host, port, timeoutMs ->
        val network = preferred ?: networkTo(host)
        val socket = Socket()
        // Some VPNs allow no way around them; then the usual one has to do.
        if (network != null) try { network.bindSocket(socket) } catch (_: IOException) { }
        socket.connected(host, port, timeoutMs)
    }

    /** For the question to a single device, on the same way as [sockets]. */
    fun datagrams(host: InetAddress): DatagramSocket = DatagramSocket().also { s -> networkTo(host)?.let { bind(s, it) } }

    /**
     * One socket for every network that may have a TV in it: Wi-Fi, cable and the phone's own hotspot. What is sent to
     * everybody through it goes to that network. The caller closes them.
     */
    fun multicasts(): List<MulticastSocket> = cards().mapNotNull { (card, address) ->
        try {
            MulticastSocket(InetSocketAddress(address, 0)).apply {
                networkInterface = card
                timeToLive = 4
                homes().firstOrNull { (_, link) -> link.interfaceName == card.name }?.let { (n, _) -> bind(this, n) }
            }
        } catch (_: IOException) {
            null // the network went away this very moment
        }
    }

    private fun bind(socket: DatagramSocket, network: Network) { try { network.bindSocket(socket) } catch (_: IOException) { } }

    /** The Wi-Fi or cable network [host] is in. */
    private fun networkTo(host: InetAddress): Network? =
        homes().firstOrNull { (_, link) -> link.routes.any { !it.isDefaultRoute && it.matches(host) } }?.first

    @Suppress("DEPRECATION") // the replacement only reports changes, this wants to know what there is now
    private fun homes(): List<Pair<Network, LinkProperties>> = connectivity?.allNetworks.orEmpty().mapNotNull { n ->
        val what = connectivity?.getNetworkCapabilities(n) ?: return@mapNotNull null
        val isHome = what.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || what.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        if (!isHome || what.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null else connectivity.getLinkProperties(n)?.let { n to it }
    }

    private fun cards(): List<Pair<NetworkInterface, Inet4Address>> = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { card -> card.isUp && !card.isLoopback && !card.isPointToPoint && card.supportsMulticast() && NOT_HOME.none { card.name.startsWith(it) } }
            .mapNotNull { card -> card.inetAddresses.asSequence().filterIsInstance<Inet4Address>().firstOrNull()?.let { card to it } }
    } catch (_: SocketException) {
        emptyList()
    }

    /** Android before 13 lets no answers to a search through without it. */
    fun multicast(): AutoCloseable? = wifi?.createMulticastLock("streaming:search")?.run {
        setReferenceCounted(false)
        runCatching { acquire() }
        AutoCloseable { runCatching { if (isHeld) release() } }
    }

    @Suppress("DEPRECATION") // the newer kind only works while the screen is on
    private val radio = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "streaming:device")?.apply { setReferenceCounted(false) }
    private val processor = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "streaming:device")?.apply { setReferenceCounted(false) }

    /** Keeps the phone reachable for the TV while the screen is off; only as long as a video plays there. */
    @SuppressLint("WakelockTimeout")
    @Synchronized fun keepAwake(on: Boolean) {
        runCatching {
            if (on) {
                processor?.acquire()
                radio?.acquire()
            } else {
                if (radio?.isHeld == true) radio.release()
                if (processor?.isHeld == true) processor.release()
            }
        }
    }

    companion object {
        /** `android.Manifest.permission.ACCESS_LOCAL_NETWORK` */
        const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
        /** Mobile data, VPNs and the like. */
        private val NOT_HOME = listOf("rmnet", "ccmni", "pdp", "tun", "tap", "ppp", "wg", "ipsec", "clat", "v4-", "dummy", "lo")
    }
}
