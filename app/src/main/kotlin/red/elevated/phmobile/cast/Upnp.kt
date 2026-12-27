package red.elevated.phmobile.cast

import okhttp3.HttpUrl
import java.util.Locale

/** One of a TV's services: what it is called and where its commands go. */
internal data class UpnpService(val type: String, val control: HttpUrl, val description: HttpUrl?)

/** A TV that plays what it is sent ("MediaRenderer"), as its own description tells it. */
internal data class DlnaTv(
    val id: String,
    val name: String,
    val model: String?,
    val transport: UpnpService,
    val rendering: UpnpService?,
    val connection: UpnpService?,
)

/**
 * The texts of UPnP, the older of the two ways to reach a TV (DLNA is built on it): the description of a device, commands
 * and their answers, and the note about the video that goes with its address.
 */
internal object Upnp {

    /** Reads the description at [from]. Null when it is no TV, or when it sends the phone to another machine. */
    fun tv(xml: String, from: HttpUrl): DlnaTv? {
        val root = Xml.parse(xml) ?: return null
        val base = root.value("URLBase")?.let(from::resolve)?.takeIf { it.isAt(from) } ?: from
        val device = root.all("device").firstOrNull { it.value("deviceType")?.contains(":device:MediaRenderer:") == true } ?: return null
        val services = device.child("serviceList")?.children.orEmpty().mapNotNull { s ->
            val control = s.value("controlURL")?.let(base::resolve)?.takeIf { it.isAt(from) } ?: return@mapNotNull null
            UpnpService(s.value("serviceType") ?: return@mapNotNull null, control, s.value("SCPDURL")?.let(base::resolve)?.takeIf { it.isAt(from) })
        }
        fun service(name: String) = services.firstOrNull { ":service:$name:" in it.type }
        return DlnaTv(
            id = device.value("UDN")?.take(100) ?: from.toString(),
            name = deviceName(device.value("friendlyName")) ?: from.host,
            model = deviceName(device.value("modelName")),
            transport = service("AVTransport") ?: return null,
            rendering = service("RenderingControl"),
            connection = service("ConnectionManager"),
        )
    }

    /** Unencrypted and on the same machine as the description; anything else is not followed. */
    private fun HttpUrl.isAt(other: HttpUrl) = !isHttps && host == other.host

    /** A command with its arguments, ready to be posted. */
    fun command(service: String, action: String, arguments: List<Pair<String, String>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
        append("<u:").append(action).append(" xmlns:u=\"").append(Xml.escape(service)).append("\">")
        arguments.forEach { (name, value) -> append('<').append(name).append('>').append(Xml.escape(value)).append("</").append(name).append('>') }
        append("</u:").append(action).append("></s:Body></s:Envelope>\r\n")
    }

    /** What a command gave back, by name; null when the text is no answer to [action]. */
    fun answer(xml: String, action: String): Map<String, String>? =
        Xml.parse(xml)?.all("${action}Response")?.firstOrNull()?.children?.associate { it.name to it.text.trim() }

    /** The TV's reason for a no: its number and words. */
    fun refusal(xml: String): Pair<Int?, String?> {
        val error = Xml.parse(xml)?.all("UPnPError")?.firstOrNull()
        return error?.value("errorCode")?.toIntOrNull() to error?.value("errorDescription")
    }

    /** What the TV may do with the file: jump to any byte (OP=01), and take it as a stream, at its own speed (FLAGS). */
    const val FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

    /** The note about the video ("DIDL-Lite"): TVs take the name, the length and the type from it, some refuse to play without. */
    fun note(media: RemoteMedia): String = buildString {
        append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
        append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\">")
        append("<item id=\"0\" parentID=\"-1\" restricted=\"1\"><dc:title>").append(Xml.escape(media.title)).append("</dc:title>")
        append("<upnp:class>object.item.videoItem.movie</upnp:class>")
        append("<res protocolInfo=\"http-get:*:").append(Xml.escape(media.type)).append(':').append(FEATURES).append('"')
        media.sizeBytes?.let { append(" size=\"").append(it).append('"') }
        media.durationMs?.let { append(" duration=\"").append(time(it)).append(".000\"") }
        if (media.width != null && media.height != null) append(" resolution=\"").append(media.width).append('x').append(media.height).append('"')
        append('>').append(Xml.escape(media.url)).append("</res></item></DIDL-Lite>")
    }

    /** `01:02:03`. The digits are plain ones in every language. */
    fun time(ms: Long): String = (ms / 1000).coerceAtLeast(0).let { String.format(Locale.ROOT, "%02d:%02d:%02d", it / 3600, it / 60 % 60, it % 60) }

    /** Reads `1:02:03`, `01:02:03.500` …; null for `NOT_IMPLEMENTED` and the like. */
    fun millis(time: String?): Long? {
        val parts = time?.trim()?.split(':') ?: return null
        if (parts.size != 3) return null
        val hours = parts[0].toLongOrNull() ?: return null
        val minutes = parts[1].toLongOrNull() ?: return null
        val seconds = parts[2].substringBefore('/').toDoubleOrNull() ?: return null
        if (hours !in 0..999 || minutes !in 0..59 || seconds !in 0.0..60.0) return null
        return (hours * 60 + minutes) * 60_000 + (seconds * 1000).toLong()
    }
}

/** A device's name as it may be shown: one line, no invisible characters that turn the text around, not endless. */
internal fun deviceName(raw: String?): String? = raw
    ?.filterNot { it.isISOControl() || it in '\u200B'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2060'..'\u206F' || it == '\uFEFF' }
    ?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
