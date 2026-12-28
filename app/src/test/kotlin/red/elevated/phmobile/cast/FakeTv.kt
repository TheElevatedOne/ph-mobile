package red.elevated.phmobile.cast

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** A web server on this computer that answers with whatever [answer] writes. */
internal open class TinyServer(private val answer: (head: HttpHead, body: String, out: java.io.OutputStream) -> Unit) : Closeable {
    private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
    val port: Int get() = server.localPort
    val url: HttpUrl get() = "http://127.0.0.1:$port/".toHttpUrl()
    val requests = CopyOnWriteArrayList<HttpHead>()
    private val open = CopyOnWriteArrayList<Socket>()

    init {
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: IOException) { break }
                open += socket
                thread(isDaemon = true) {
                    try {
                        val input = BufferedInputStream(socket.getInputStream())
                        val head = HttpHead.read(input)
                        val body = String(input.readNBytes(head["content-length"]?.toInt() ?: 0), Charsets.UTF_8)
                        requests += head
                        answer(head, body, socket.getOutputStream())
                    } catch (_: IOException) {
                    } finally {
                        socket.close()
                        open -= socket
                    }
                }
            }
        }
    }

    override fun close() { server.close(); open.forEach { it.close() } }
}

internal fun java.io.OutputStream.reply(status: String, body: ByteArray, vararg headers: String) {
    write((listOf("HTTP/1.1 $status", *headers, "Content-Length: ${body.size}").joinToString("\r\n") + "\r\n\r\n").toByteArray())
    write(body)
    flush()
}

/** Answers like a TV with DLNA, on this computer, with a clock instead of a picture. */
internal class FakeTv(private val types: String = "http-get:*:video/mp4:*,http-get:*:audio/mpeg:*") : Closeable {
    /** The commands in order, with what matters of their arguments; questions are left out. */
    val commands = CopyOnWriteArrayList<String>()
    /** How often it was asked what it plays, and where. */
    val questions = AtomicInteger()
    @Volatile var note: String? = null
    @Volatile var address: String? = null

    /** What happens after "Play": it plays, it never leaves "stopped", or it says so. */
    @Volatile var plays = true
    /** How many of the next jumps it refuses, as TVs do while they still load. */
    @Volatile var refusedSeeks = 0
    @Volatile var refusesAddress = false
    /** It keeps reporting the old state for so many questions after a command. */
    @Volatile var lag = 0
    /** The same for the place after a jump. */
    @Volatile var positionLag = 0
    /** So long after "Play" it says that it loads. */
    @Volatile var loadsMs = 0L
    @Volatile var isOffline = false

    private var state = "NO_MEDIA_PRESENT"
    private var shown = "NO_MEDIA_PRESENT"
    private var behind = 0
    private var position = 0.0
    private var since = 0L
    private var oldPlace = 0.0
    private var oldPlaces = 0
    private var volume = 12
    private var muted = false
    val duration = 600

    private val server = TinyServer(::answer)
    val description: HttpUrl get() = server.url.resolve("/dmr/desc.xml") ?: error("address")

    private val time: Double get() = (position + if (state == "PLAYING") (System.nanoTime() - since) / 1e9 else 0.0).coerceAtMost(duration.toDouble())

    @Synchronized private fun change(state: String, position: Double = time) {
        this.position = position
        since = System.nanoTime()
        this.state = state
        behind = lag
    }

    private fun answer(head: HttpHead, body: String, out: java.io.OutputStream) {
        if (isOffline) throw IOException("off")
        val path = head.first.split(' ')[1]
        when {
            path == "/dmr/desc.xml" -> out.reply("200 OK", DESCRIPTION.toByteArray(), "Content-Type: text/xml")
            path == "/dmr/rc.xml" -> out.reply("200 OK", VOLUME.toByteArray(), "Content-Type: text/xml")
            head["soapaction"] == null -> out.reply("404 Not Found", ByteArray(0))
            else -> {
                val (service, action) = head["soapaction"].orEmpty().trim('"').split('#')
                val args = Xml.parse(body)?.all(action)?.firstOrNull()?.children.orEmpty().associate { it.name to it.text }
                val (code, answer) = command(action, args)
                if (code == 0) {
                    val values = answer.entries.joinToString("") { "<${it.key}>${Xml.escape(it.value)}</${it.key}>" }
                    out.reply("200 OK", """<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><u:${action}Response xmlns:u="$service">$values</u:${action}Response></s:Body></s:Envelope>""".toByteArray())
                } else {
                    out.reply("500 Internal Server Error", """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>$code</errorCode><errorDescription>pretend refusal</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>""".toByteArray())
                }
            }
        }
    }

    @Synchronized private fun command(action: String, args: Map<String, String>): Pair<Int, Map<String, String>> {
        val ok = emptyMap<String, String>()
        when (action) {
            "GetProtocolInfo" -> return 0 to mapOf("Source" to "", "Sink" to types)
            "GetTransportInfo" -> {
                if (time >= duration && state == "PLAYING") change("STOPPED", 0.0)
                if (state == "TRANSITIONING" && System.nanoTime() - since > loadsMs * 1_000_000) change("PLAYING", 0.0)
                if (behind > 0) behind-- else shown = state
                return 0 to mapOf("CurrentTransportState" to shown, "CurrentTransportStatus" to "OK", "CurrentSpeed" to "1")
            }
            "GetPositionInfo" -> { questions.incrementAndGet(); return 0 to mapOf("Track" to "1", "TrackDuration" to "0:10:00", "TrackURI" to address.orEmpty(), "RelTime" to Upnp.time(((if (oldPlaces-- > 0) oldPlace else time) * 1000).toLong()), "AbsTime" to "NOT_IMPLEMENTED") }
            "GetVolume" -> return 0 to mapOf("CurrentVolume" to volume.toString())
            "GetMute" -> return 0 to mapOf("CurrentMute" to if (muted) "1" else "0")
        }
        commands += action + (args["Target"] ?: args["DesiredVolume"] ?: args["DesiredMute"])?.let { " $it" }.orEmpty()
        when (action) {
            "SetAVTransportURI" -> {
                if (refusesAddress) return 714 to ok
                address = args["CurrentURI"]
                note = args["CurrentURIMetaData"]
                change("STOPPED", 0.0)
            }
            "Play" -> { if (address == null) return 701 to ok; if (plays) change(if (loadsMs > 0 && state == "STOPPED") "TRANSITIONING" else "PLAYING") }
            "Pause" -> { if (state != "PLAYING") return 701 to ok; change("PAUSED_PLAYBACK") }
            "Seek" -> {
                if (refusedSeeks > 0) { refusedSeeks--; return 701 to ok }
                oldPlace = time
                oldPlaces = positionLag
                change(state, (Upnp.millis(args["Target"]) ?: return 711 to ok) / 1000.0)
            }
            "Stop" -> change("STOPPED", 0.0)
            "SetVolume" -> volume = args["DesiredVolume"]?.toInt() ?: return 402 to ok
            "SetMute" -> muted = args["DesiredMute"] == "1"
            else -> return 401 to ok
        }
        return 0 to ok
    }

    // ---- what can happen at the TV ----

    @Synchronized fun jumpToEnd() = change(state, duration - 0.3)
    @Synchronized fun pauseThere() = change("PAUSED_PLAYBACK")
    @Synchronized fun stopThere() = change("STOPPED", 0.0)
    /** Another phone sends its own video. */
    @Synchronized fun takeOver() { address = "http://192.168.1.77:4000/holiday.mp4"; change("PLAYING", 0.0) }
    @Synchronized fun state(): String = state
    @Synchronized fun position(): Double = time
    @Synchronized fun isMuted(): Boolean = muted
    @Synchronized fun volume(): Int = volume

    override fun close() = server.close()

    companion object {
        /** Like that of a real TV: another device around the renderer, relative addresses, characters that need care. */
        const val DESCRIPTION = """<?xml version="1.0" encoding="utf-8"?>
<root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:dlna="urn:schemas-dlna-org:device-1-0">
  <specVersion><major>1</major><minor>0</minor></specVersion>
  <device>
    <deviceType>urn:schemas-upnp-org:device:Basic:1</deviceType>
    <friendlyName>Box</friendlyName>
    <UDN>uuid:0</UDN>
    <deviceList><device>
      <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
      <friendlyName>Tom &amp; Jerry&#8217;s TV</friendlyName>
      <manufacturer>Nobody</manufacturer><modelName>Pretend 55"</modelName>
      <UDN>uuid:1234</UDN>
      <serviceList>
        <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId><SCPDURL>/dmr/rc.xml</SCPDURL><controlURL>/control/rc</controlURL><eventSubURL>/event/rc</eventSubURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType><serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId><SCPDURL>/dmr/cm.xml</SCPDURL><controlURL>/control/cm</controlURL><eventSubURL>/event/cm</eventSubURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><serviceId>urn:upnp-org:serviceId:AVTransport</serviceId><SCPDURL>/dmr/av.xml</SCPDURL><controlURL>../control/av</controlURL><eventSubURL>/event/av</eventSubURL></service>
      </serviceList>
    </device></deviceList>
  </device>
</root>"""
        const val VOLUME = """<scpd xmlns="urn:schemas-upnp-org:service-1-0"><serviceStateTable>
<stateVariable sendEvents="no"><name>Mute</name><dataType>boolean</dataType></stateVariable>
<stateVariable sendEvents="no"><name>Volume</name><dataType>ui2</dataType><allowedValueRange><minimum>0</minimum><maximum>40</maximum><step>1</step></allowedValueRange></stateVariable>
</serviceStateTable></scpd>"""
    }
}
