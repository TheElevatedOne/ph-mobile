package red.elevated.phmobile.vpn

import com.wireguard.config.BadConfigException
import com.wireguard.config.Config
import com.wireguard.config.InetNetwork
import com.wireguard.config.Interface
import com.wireguard.config.Peer
import kotlinx.serialization.Serializable
import java.net.Inet4Address

/** One imported WireGuard file. [text] holds the secret key: it is only kept encrypted ([VpnStore]) and never logged. */
@Serializable
data class VpnServer(
    val id: String,
    val name: String,
    val text: String,
    /** The user wants to use it although its country is one of [Countries]. */
    val anyway: Boolean = false,
) {
    override fun toString() = "VpnServer($name)"
}

/** Why a file can't be used. */
enum class VpnFileProblem { NOT_WIREGUARD, NO_SERVER, NOT_EVERYTHING }

class VpnFileException(val problem: VpnFileProblem) : Exception(problem.name)

internal object VpnFile {
    /** For a file without a DNS server. The network's own one would tell the internet provider every address that is looked up. */
    private const val DNS = "9.9.9.9"

    /** Checks the file. The name comes from the comment that providers write above the server, else from [fileName]. */
    fun read(id: String, fileName: String?, text: String): VpnServer {
        config(text, "red.elevated.phmobile")
        return VpnServer(id, nameIn(text) ?: fileName?.removeSuffix(".conf")?.ifBlank { null } ?: "WireGuard", text)
    }

    /** "# US-FREE#6" under [Peer]. Comments that set something ("# Bouncing = 3") or explain are not a name. */
    internal fun nameIn(text: String): String? = text.lines().dropWhile { it.trim() != "[Peer]" }.drop(1)
        .takeWhile { it.isBlank() || it.trimStart().startsWith("#") }.map { it.trim().removePrefix("#").trim() }
        .firstOrNull { it.isNotEmpty() && it.length <= 40 && '=' !in it }

    /** The address of the server, as the file has it. */
    fun host(server: VpnServer): String = endpoint(server)?.host.orEmpty()

    /** The same as a number, looked up if the file has a name. */
    fun address(server: VpnServer): String? = endpoint(server)?.resolved?.orElse(null)?.host

    /** Of the peer that [config] uses, which need not be the first. */
    private fun endpoint(server: VpnServer) = parse(server.text).peers.firstNotNullOfOrNull { it.endpoint.orElse(null) }

    /**
     * What [text] means for this app: only [app] uses the tunnel, all of the internet goes through it, and the home network
     * stays outside, so that TVs can be found and reached.
     */
    fun config(text: String, app: String): Config {
        val file = parse(text)
        val own = file.`interface`
        val peer = file.peers.singleOrNull { it.endpoint.isPresent } ?: throw VpnFileException(VpnFileProblem.NO_SERVER)
        val allowed = peer.allowedIps.filter { it.address is Inet4Address }.map { it.toString() }
        if (!Routes.coverInternet(allowed)) throw VpnFileException(VpnFileProblem.NOT_EVERYTHING)
        val dns = own.dnsServers.map { it.hostAddress.orEmpty() }.ifEmpty { listOf(DNS) }
        val inside = own.addresses.map { it.address.hostAddress.orEmpty() } + dns
        val (v6, v4) = inside.partition { ':' in it }
        return Config.Builder()
            .setInterface(
                Interface.Builder().setKeyPair(own.keyPair).addAddresses(own.addresses).parseDnsServers(dns.joinToString())
                    .apply { own.mtu.ifPresent { setMtu(it) } }.includeApplication(app).build(),
            )
            .addPeer(
                Peer.Builder().setPublicKey(peer.publicKey).setEndpoint(peer.endpoint.get())
                    .apply { peer.preSharedKey.ifPresent { setPreSharedKey(it) } }
                    // The first thing WireGuard sends is the greeting, so the app sees at once whether the server answers.
                    .setPersistentKeepalive(peer.persistentKeepalive.orElse(25))
                    // IPv6 always goes in: if the server has none it ends there, instead of going around the VPN.
                    .addAllowedIps((Routes.withoutHome(allowed, v4) + Routes.INTERNET_V6 + v6.map { "$it/128" }).map(InetNetwork::parse))
                    .build(),
            )
            .build()
    }

    private fun parse(text: String): Config = try {
        Config.parse(text.byteInputStream())
    } catch (_: BadConfigException) {
        // Its message can contain the line with the key.
        throw VpnFileException(VpnFileProblem.NOT_WIREGUARD)
    }
}
