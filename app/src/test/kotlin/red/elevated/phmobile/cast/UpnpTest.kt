package red.elevated.phmobile.cast

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.random.Random

class UpnpTest {
    // ---- reading XML ----

    @Test fun readsElementsTextAndEntities() {
        val x = Xml.parse("\uFEFF<?xml version='1.0'?>\n<!-- a <b> --><a:root x=\"1>2\" y='</a:root>'> <n>a &lt;&amp;&gt; b&#33;&#x21;&unknown; & c</n><n/><b><![CDATA[<n>&amp;]]> d</b></a:root>\u0000") ?: error("nothing read")
        assertEquals("root", x.name)
        assertEquals(listOf("n", "n", "b"), x.children.map { it.name })
        assertEquals("a <&> b!!&unknown; & c", x.child("n")?.text)
        assertEquals("<n>&amp; d", x.value("b"))
        assertNull(x.children[1].text.takeIf { it.isNotEmpty() })
    }

    @Test fun refusesDocumentTypesAndBrokenText() {
        // Would read a file of the phone, or fill the memory.
        assertNull(Xml.parse("""<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/hosts">]><r>&x;</r>"""))
        assertNull(Xml.parse("""<!DOCTYPE l [<!ENTITY a "aaaa"><!ENTITY b "&a;&a;">]><l>&b;</l>"""))
        for (broken in listOf("", "text", "<a>", "<a></b>", "</a>", "<a><b></a></b>", "<a", "<a b='>", "<>", "< />", "<!-- <a/>", "<a><![CDATA[</a>")) assertNull(broken, Xml.parse(broken))
        assertNull(Xml.parse("<a>".repeat(100_000)))
        assertNull(Xml.parse("<a>" + "<b/>".repeat(30_000) + "</a>"))
    }

    @Test fun survivesRubbish() {
        val random = Random(2)
        repeat(3_000) {
            val text = StringBuilder(FakeTv.DESCRIPTION)
            repeat(random.nextInt(1, 12)) { text.setCharAt(random.nextInt(text.length), "<>&'\"/! \u0000a"[random.nextInt(10)]) }
            Upnp.tv(text.toString(), "http://10.0.0.7:80/d.xml".toHttpUrl())
        }
    }

    // ---- the description of a TV ----

    private val at = "http://192.168.1.20:9197/dmr/desc.xml".toHttpUrl()

    @Test fun findsTheRendererInsideAnotherDevice() {
        val tv = Upnp.tv(FakeTv.DESCRIPTION, at) ?: error("no TV")
        assertEquals("Tom & Jerry’s TV", tv.name)
        assertEquals("Pretend 55\"", tv.model)
        assertEquals("uuid:1234", tv.id)
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1", tv.transport.type)
        assertEquals("http://192.168.1.20:9197/control/av".toHttpUrl(), tv.transport.control)
        assertEquals("http://192.168.1.20:9197/control/rc".toHttpUrl(), tv.rendering?.control)
        assertEquals("http://192.168.1.20:9197/dmr/rc.xml".toHttpUrl(), tv.rendering?.description)
    }

    @Test fun commandsNeverGoToAnotherMachine() {
        assertNull(Upnp.tv(FakeTv.DESCRIPTION.replace("../control/av", "http://192.168.1.1/reboot"), at))
        assertNull(Upnp.tv(FakeTv.DESCRIPTION.replace("../control/av", "https://192.168.1.20/control/av"), at))
        // A foreign base address is ignored, one on the same machine counts.
        val foreign = FakeTv.DESCRIPTION.replace("<device>\n    <deviceType>", "<URLBase>http://example.org/</URLBase><device>\n    <deviceType>")
        assertEquals("192.168.1.20", Upnp.tv(foreign, at)?.transport?.control?.host)
        val same = foreign.replace("http://example.org/", "http://192.168.1.20:5000/base/")
        assertEquals("http://192.168.1.20:5000/control/av".toHttpUrl(), Upnp.tv(same, at)?.transport?.control)
    }

    @Test fun otherDevicesAreNoTvs() {
        assertNull(Upnp.tv(FakeTv.DESCRIPTION.replace("MediaRenderer", "MediaServer"), at))
        assertNull(Upnp.tv(FakeTv.DESCRIPTION.replace(":service:AVTransport:", ":service:Other:"), at))
        assertNull(Upnp.tv("<html><body>Router</body></html>", at))
    }

    @Test fun namesAreMadeFitForTheList() {
        assertEquals("Living room", deviceName("  Living\n\u202E room\u0000 "))
        assertEquals(60, deviceName("x".repeat(5_000))?.length)
        assertNull(deviceName(" \u200B "))
        assertNull(deviceName(null))
    }

    // ---- commands ----

    @Test fun commandsAndNotesSurviveAnyTitle() {
        val title = "Tom & Jerry <3 \"quotes\" 'n' ]]> ž 📺 \u0001"
        val media = RemoteMedia("http://10.0.0.2:4711/ab12/video.mp4?a=1&b=2", "video/mp4", title, durationMs = 3_723_000, sizeBytes = 5_000_000_000, width = 1280, height = 720)
        val command = Upnp.command("urn:schemas-upnp-org:service:AVTransport:1", "SetAVTransportURI", listOf("InstanceID" to "0", "CurrentURI" to media.url, "CurrentURIMetaData" to Upnp.note(media)))
        // Read by the parser of the JDK, not by the one under test.
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val body = factory.newDocumentBuilder().parse(command.byteInputStream()).documentElement
        fun Element.one(name: String) = getElementsByTagNameNS("*", name).item(0) as Element
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1", body.one("SetAVTransportURI").namespaceURI)
        assertEquals(media.url, body.one("CurrentURI").textContent)
        val note = factory.newDocumentBuilder().parse(body.one("CurrentURIMetaData").textContent.byteInputStream()).documentElement
        assertEquals("urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/", note.namespaceURI)
        assertEquals(title.dropLast(1), note.one("title").textContent)
        val res = note.one("res")
        assertEquals(media.url, res.textContent)
        assertEquals("01:02:03.000", res.getAttribute("duration"))
        assertEquals("5000000000", res.getAttribute("size"))
        assertEquals("1280x720", res.getAttribute("resolution"))
        assertTrue(res.getAttribute("protocolInfo").startsWith("http-get:*:video/mp4:DLNA.ORG_OP=01;"))
    }

    @Test fun answersAndRefusals() {
        val answer = """<s:Envelope xmlns:s="x"><s:Body><u:GetPositionInfoResponse xmlns:u="y"><Track>1</Track><RelTime> 0:01:02 </RelTime><TrackMetaData>&lt;DIDL-Lite/&gt;</TrackMetaData></u:GetPositionInfoResponse></s:Body></s:Envelope>"""
        assertEquals(mapOf("Track" to "1", "RelTime" to "0:01:02", "TrackMetaData" to "<DIDL-Lite/>"), Upnp.answer(answer, "GetPositionInfo"))
        assertNull(Upnp.answer(answer, "GetTransportInfo"))
        val refusal = """<s:Envelope xmlns:s="x"><s:Body><s:Fault><detail><UPnPError xmlns="z"><errorCode>714</errorCode><errorDescription>Illegal MIME-type</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>"""
        assertEquals(714 to "Illegal MIME-type", Upnp.refusal(refusal))
        assertEquals(null to null, Upnp.refusal("<html/>"))
    }

    @Test fun times() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG")) // has digits of its own
            assertEquals("00:00:00", Upnp.time(-5))
            assertEquals("01:02:03", Upnp.time(3_723_999))
            assertEquals("100:00:00", Upnp.time(360_000_000))
        } finally {
            Locale.setDefault(before)
        }
        assertEquals(3_723_000L, Upnp.millis("1:02:03"))
        assertEquals(3_723_500L, Upnp.millis("01:02:03.500"))
        assertEquals(0L, Upnp.millis("0:00:00"))
        for (none in listOf(null, "", "NOT_IMPLEMENTED", "1:02", "a:b:c", "0:99:00", "-1:00:00", "0:00:-5")) assertNull(none, Upnp.millis(none))
    }

    // ---- the search ----

    private val from: InetAddress = InetAddress.getByName("192.168.1.20")
    private fun answer(location: String, st: String = "urn:schemas-upnp-org:device:MediaRenderer:1", first: String = "HTTP/1.1 200 OK") =
        "$first\r\nCACHE-CONTROL: max-age=1800\r\nlocation:  $location\r\nSERVER: Linux UPnP/1.0\r\nST: $st\r\nUSN: uuid:1::$st\r\n\r\n"

    @Test fun findsTheDescription() {
        assertEquals("http://192.168.1.20:9197/dmr".toHttpUrl(), Ssdp.location(answer("http://192.168.1.20:9197/dmr"), from))
        assertNotNull(Ssdp.location(answer("http://192.168.1.20:9197/dmr", first = "http/1.0 200 ok"), from))
    }

    @Test fun ignoresOtherAnswers() {
        assertNull("another machine", Ssdp.location(answer("http://192.168.1.1/setup.cgi?reset=1"), from))
        assertNull("a name could lead anywhere", Ssdp.location(answer("http://tv.example.org/d.xml"), from))
        assertNull("not plain http", Ssdp.location(answer("https://192.168.1.20/d.xml"), from))
        assertNull("a file", Ssdp.location(answer("file:///etc/hosts"), from))
        assertNull("another kind", Ssdp.location(answer("http://192.168.1.20/d.xml", st = "upnp:rootdevice"), from))
        assertNull("an announcement", Ssdp.location(answer("http://192.168.1.20/d.xml", first = "NOTIFY * HTTP/1.1"), from))
        assertNull(Ssdp.location("", from))
        assertNull(Ssdp.location("HTTP/1.1 200 OK", from))
    }

    @Test fun theQuestionIsComplete() {
        val lines = String(Ssdp.question(Ssdp.everybody)).split("\r\n")
        assertEquals("M-SEARCH * HTTP/1.1", lines.first())
        assertTrue("HOST: 239.255.255.250:1900" in lines)
        assertTrue("MAN: \"ssdp:discover\"" in lines)
        assertTrue("ST: urn:schemas-upnp-org:device:MediaRenderer:1" in lines)
        assertEquals(listOf("", ""), lines.takeLast(2))
        assertTrue(String(Ssdp.question(InetSocketAddress(from, 1900))).contains("HOST: 192.168.1.20:1900\r\n"))
    }
}
