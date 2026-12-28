package red.elevated.phmobile.vpn

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.data.KeystoreCipher
import java.io.File

/** The imported files, encrypted: whoever has the key in one of them can use the VPN account. They are not part of a backup. */
internal class VpnStore(filesDir: File) {
    @Serializable
    data class Content(val servers: List<VpnServer> = emptyList(), val chosen: String? = null) {
        /** Null: Tor. */
        val server: VpnServer? get() = servers.firstOrNull { it.id == chosen }
    }

    private val file = File(filesDir, "vpn.bin")
    private val cipher by lazy { KeystoreCipher("phmobile_vpn_key") }
    private val json = Json { ignoreUnknownKeys = true }

    fun read(): Content = cipher.readFile(file)?.let { bytes ->
        try {
            json.decodeFromString(Content.serializer(), bytes.decodeToString())
        } catch (_: IllegalArgumentException) {
            AppLog.w("vpn", "the stored files cannot be read") // without the cause: it quotes the text
            null
        }
    } ?: Content()

    fun write(content: Content) = cipher.writeFile(file, json.encodeToString(Content.serializer(), content).encodeToByteArray())
}
