package red.elevated.phmobile.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class TorSocketTest {
    /** The name has to go to Tor: looking it up on the phone would tell the internet provider. */
    @Test fun torGetsTheNameNotAnAddress() {
        ServerSocket(0, 1, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))).use { proxy ->
            var asked = ""
            val server = thread {
                proxy.accept().use { s ->
                    val from = DataInputStream(s.getInputStream())
                    from.readByte(); from.skipBytes(from.readUnsignedByte()) // version 5, the ways to sign in
                    s.getOutputStream().write(byteArrayOf(5, 0))
                    from.skipBytes(3)
                    val kind = from.readByte().toInt()
                    asked = "$kind " + String(ByteArray(from.readUnsignedByte()).also(from::readFully)) + ":" + from.readUnsignedShort()
                    s.getOutputStream().write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
                }
            }
            TorSocket(proxy.localPort).use { it.connect(InetSocketAddress(TorSocket.placeholder("example.org"), 443), 5_000) }
            server.join(5_000)
            assertEquals("3 example.org:443", asked) // 3: a name
        }
    }

    @Test fun placeholdersLeadNowhere() = listOf("www.example.org", "a", "", "ev-h.example.net").forEach { host ->
        val first = TorSocket.placeholder(host).address[0].toInt() and 0xff
        assertTrue(host, first in 240..247)
        assertEquals(host, TorSocket.placeholder(host).hostName)
    }

    @Test fun differentServersAreNotTakenForOne() = assertFalse(TorSocket.placeholder("a.example").address.contentEquals(TorSocket.placeholder("b.example").address))
}
