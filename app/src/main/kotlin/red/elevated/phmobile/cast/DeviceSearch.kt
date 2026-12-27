package red.elevated.phmobile.cast

import android.content.Context
import android.net.nsd.DiscoveryRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Looks for Chromecasts (with Android's own mDNS search) and DLNA TVs (SSDP) in the home network. It costs power and
 * tells the network that somebody is looking, so it only runs while [found] is collected: when that ends, everything that
 * was opened for it is closed.
 */
internal class DeviceSearch(context: Context, private val lan: LanNetwork, private val log: (String) -> Unit) {
    private val nsd = context.applicationContext.getSystemService(NsdManager::class.java)
    private val direct = Executor(Runnable::run)

    /** The devices known so far, newly after every change. */
    val found: Flow<List<CastDevice>> = channelFlow {
        val devices = HashMap<String, CastDevice>()
        fun change(block: () -> Unit) = synchronized(devices) {
            block()
            trySend(devices.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }))
            Unit
        }
        fun add(d: CastDevice) = change {
            if (d.id !in devices && devices.size < MAX_DEVICES) log("found a ${d.kind} (${d.model})")
            if (d.id in devices || devices.size < MAX_DEVICES) devices[d.id] = d
        }
        val lock = lan.multicast()
        val chromecasts = searchChromecasts(::add) { id -> change { devices.remove(id) } }
        searchTvs(::add)
        awaitClose {
            chromecasts.close()
            lock?.close()
        }
    }.conflate().flowOn(Dispatchers.IO)

    // ---- Chromecast ----

    private fun ProducerScope<*>.searchChromecasts(add: (CastDevice) -> Unit, remove: (String) -> Unit): AutoCloseable {
        val nsd = nsd ?: return AutoCloseable { }
        val over = AtomicBoolean(false)
        /** By service name: the id of the device, and what has to be ended with the search. */
        val ids = ConcurrentHashMap<String, String>()
        val watchers = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()
        fun resolved(info: NsdServiceInfo) {
            val device = chromecast(info) ?: return
            ids[info.serviceName] = device.id
            if (!over.get()) add(device)
        }

        // Before Android 14 only one service can be looked up at a time.
        val queue = Channel<NsdServiceInfo>(MAX_DEVICES)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) launch { for (service in queue) lookUp(service)?.let(::resolved) }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(service: NsdServiceInfo) {
                if (over.get()) return
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { queue.trySend(service); return }
                if (watchers.size >= MAX_DEVICES || watchers.containsKey(service.serviceName)) return
                val watcher = watcher(::resolved)
                watchers[service.serviceName] = watcher
                runCatching { nsd.registerServiceInfoCallback(service, direct, watcher) }.onFailure { log("mDNS: $it"); watchers.remove(service.serviceName) }
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) watchers.remove(service.serviceName)?.let { stop(it) }
                ids.remove(service.serviceName)?.let(remove)
            }
            override fun onStartDiscoveryFailed(type: String, error: Int) { log("mDNS search failed: $error") }
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
        }
        val started = runCatching { nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { log("mDNS search failed: $it") }.isSuccess
        return AutoCloseable {
            over.set(true)
            if (started) runCatching { nsd.stopServiceDiscovery(listener) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) watchers.values.forEach { stop(it) }
            queue.close()
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun watcher(updated: (NsdServiceInfo) -> Unit) = object : NsdManager.ServiceInfoCallback {
        override fun onServiceUpdated(info: NsdServiceInfo) = updated(info)
        override fun onServiceInfoCallbackRegistrationFailed(error: Int) { log("mDNS lookup failed: $error") }
        override fun onServiceLost() = Unit
        override fun onServiceInfoCallbackUnregistered() = Unit
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun stop(watcher: NsdManager.ServiceInfoCallback) { runCatching { nsd?.unregisterServiceInfoCallback(watcher) } }

    @Suppress("DEPRECATION") // the replacement came with Android 14
    private suspend fun lookUp(service: NsdServiceInfo): NsdServiceInfo? = withTimeoutOrNull(5_000) {
        suspendCancellableCoroutine { waiting ->
            val listener = object : NsdManager.ResolveListener {
                override fun onServiceResolved(info: NsdServiceInfo) { if (waiting.isActive) waiting.resume(info) }
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) { log("mDNS lookup failed: $error"); if (waiting.isActive) waiting.resume(null) }
            }
            runCatching { nsd?.resolveService(service, listener) }.onFailure { if (waiting.isActive) waiting.resume(null) }
        }
    }

    @Suppress("DEPRECATION") // NsdServiceInfo.host: before Android 14 there is nothing else
    private fun chromecast(info: NsdServiceInfo): CastDevice? {
        val text = info.attributes.orEmpty().mapValues { (_, v) -> v?.let { String(it, Charsets.UTF_8) }.orEmpty() }
        val hosts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) info.hostAddresses else listOfNotNull(info.host)
        return chromecast(info.serviceName, text, hosts, info.port, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) info.network else null)
    }

    /**
     * Android's own list of Chromecasts: the user picks one there, and the app may use that one without the permission for
     * the whole network. Null when nothing was picked.
     */
    @RequiresApi(Build.VERSION_CODES.CINNAMON_BUN)
    suspend fun pick(): CastDevice? = suspendCancellableCoroutine { waiting ->
        val nsd = nsd ?: return@suspendCancellableCoroutine waiting.resume(null)
        fun result(device: CastDevice?) { if (waiting.isActive) waiting.resume(device) }
        val listener = object : NsdManager.ServiceInfoCallback {
            override fun onServiceUpdated(info: NsdServiceInfo) { chromecast(info)?.let(::result) }
            override fun onServiceInfoCallbackRegistrationFailed(error: Int) { log("Android's device list failed: $error"); result(null) }
            override fun onServiceInfoCallbackUnregistered() = result(null) // closed without a choice
            override fun onServiceLost() = Unit
        }
        val request = DiscoveryRequest.Builder(SERVICE).setFlags(DiscoveryRequest.FLAG_SHOW_PICKER).setDisplayNameAttribute("fn").build()
        runCatching { nsd.registerServiceInfoCallback(request, direct, listener) }.onFailure { log("Android's device list failed: $it"); result(null) }
        waiting.invokeOnCancellation { runCatching { nsd.unregisterServiceInfoCallback(listener) } }
    }

    // ---- DLNA ----

    private fun CoroutineScope.searchTvs(add: (CastDevice) -> Unit) {
        val seen = ConcurrentHashMap.newKeySet<HttpUrl>()
        for (socket in lan.multicasts()) launch {
            try {
                Ssdp.ask(socket, Ssdp.everybody) { url ->
                    // One that does not tell about itself now gets another chance with its next answer.
                    if (seen.size < MAX_DEVICES && seen.add(url)) launch { describe(url)?.let(add) ?: seen.remove(url) }
                }
            } catch (e: IOException) {
                log("DLNA search failed: $e")
            }
        }
    }

    // ---- an address typed in ----

    /** The device at [input], or null when nothing there answers like one. */
    suspend fun at(input: DeviceAddress): CastDevice? = withContext(Dispatchers.IO) {
        input.description?.let { return@withContext describe(it) }
        val hosts = try { InetAddress.getAllByName(input.host).sortedBy { it !is Inet4Address } } catch (e: IOException) { log("address: $e"); return@withContext null }
        val port = input.port ?: ChromecastSession.PORT
        for (host in hosts) try {
            CastChannel.dial(lan.sockets(), host, port, 3_000).closeQuietly()
            return@withContext CastDevice("cast:${host.hostAddress}:$port", input.host, null, DeviceKind.CHROMECAST, CastDevice.Cast(listOf(host), port))
        } catch (e: IOException) {
            log("no Chromecast there: $e")
        }
        for (host in hosts) {
            val answer = try { Ssdp.first(lan.datagrams(host), InetSocketAddress(host, Ssdp.PORT), 4_000) } catch (e: IOException) { log("no DLNA TV there: $e"); null }
            answer?.let { describe(it) }?.let { return@withContext it }
        }
        null
    }

    private suspend fun describe(url: HttpUrl): CastDevice? = try {
        Upnp.tv(LanHttp(lan.sockets()).get(url).body, url)?.let { tv -> CastDevice("dlna:${tv.id}", tv.name, tv.model, DeviceKind.DLNA, CastDevice.Dlna(url, tv)) }
    } catch (e: IOException) {
        log("no description: $e")
        null
    }

    companion object {
        private const val SERVICE = "_googlecast._tcp"
        /** More is not a home, or somebody floods the network. */
        private const val MAX_DEVICES = 50
        /** In `ca`, the list of what a device can do: it has a screen. */
        private const val HAS_SCREEN = 1

        /** Null for loudspeakers and groups of them. */
        fun chromecast(service: String, text: Map<String, String>, hosts: List<InetAddress>, port: Int, network: android.net.Network?): CastDevice? {
            if (hosts.isEmpty() || port !in 1..65535) return null
            if (text["ca"]?.toIntOrNull()?.let { it and HAS_SCREEN == 0 } == true) return null
            return CastDevice(
                id = "cast:" + (text["id"]?.takeIf { it.isNotBlank() } ?: service).take(80),
                name = deviceName(text["fn"]) ?: deviceName(service) ?: return null,
                model = deviceName(text["md"]),
                kind = DeviceKind.CHROMECAST,
                target = CastDevice.Cast(hosts.sortedBy { it !is Inet4Address }, port, network),
            )
        }
    }
}

/** What somebody may type in when the search finds nothing. */
internal class DeviceAddress private constructor(val host: String, val port: Int?, val description: HttpUrl?) {
    companion object {
        private val PLAIN = Regex("""(\[[0-9a-fA-F:.]+(?:%\w+)?]|[^\s:/\[\]]+)(?::(\d{1,5}))?""")

        /** `192.168.1.20`, `tv.home:8009`, `[fe80::1]:8009` or the full address of a DLNA description; null for anything else. */
        fun parse(input: String): DeviceAddress? {
            val text = input.trim()
            if ("://" in text) {
                val url = text.toHttpUrlOrNull()?.takeIf { !it.isHttps } ?: return null
                return DeviceAddress(url.host, url.port, url)
            }
            val (host, port) = PLAIN.matchEntire(text)?.destructured ?: return null
            val number = port.toIntOrNull()
            if (port.isNotEmpty() && number !in 1..65535) return null
            return DeviceAddress(host.removeSurrounding("[", "]"), number, null)
        }
    }
}
