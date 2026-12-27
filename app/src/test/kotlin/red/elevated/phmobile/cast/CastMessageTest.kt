package red.elevated.phmobile.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import kotlin.random.Random

class CastMessageTest {
    private fun String.bytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val ping = CastMessage("sender-1", "receiver-0", CastNamespace.HEARTBEAT, """{"type":"PING","ž":"📺"}""")

    /** The same message as Google's protobuf library writes it (made with PyChromecast's generated classes). */
    private val pingBytes = ("0800120873656e6465722d311a0a72656365697665722d30222775726e3a782d636173743a636f6d2e676f6f676c652e636173742e74702e" +
        "6865617274626561742800321b7b2274797065223a2250494e47222c22c5be223a22f09f93ba227d").bytes()

    @Test fun writesWhatTheLibraryWrites() {
        assertEquals(pingBytes.toList(), ping.encode().toList())
        assertEquals(ping, CastMessage.decode(pingBytes))
    }

    @Test fun longTextsNeedMoreThanOneLengthByte() {
        for (size in listOf(127, 128, 16_383, 16_384, 60_000)) {
            val m = ping.copy(payload = "x".repeat(size))
            assertEquals(m, CastMessage.decode(m.encode()))
        }
    }

    @Test fun skipsWhatItDoesNotKnow() {
        // Field 7 (a binary payload), 8 (a flag), 9 (a number), then made-up ones with eight and four bytes.
        val extra = "3a03010203" + "4001" + "48ac02" + "510102030405060708" + "5d01020304"
        assertEquals(ping, CastMessage.decode(pingBytes + extra.bytes()))
    }

    @Test fun framesFollowEachOther() {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).let { ping.writeTo(it); ping.copy(payload = "2").writeTo(it) }
        val input = DataInputStream(ByteArrayInputStream(out.toByteArray()))
        assertEquals(ping, CastMessage.readFrom(input))
        assertEquals("2", CastMessage.readFrom(input).payload)
    }

    @Test fun refusesTooLongAndBrokenMessages() {
        assertThrows(IOException::class.java) { ping.copy(payload = "x".repeat(70_000)).writeTo(DataOutputStream(ByteArrayOutputStream())) }
        // 1 GB announced, a negative length, HTTP instead of Cast.
        for (start in listOf("40000000", "ffffffff", "48545450")) {
            assertThrows(IOException::class.java) { CastMessage.readFrom(DataInputStream(ByteArrayInputStream(start.bytes()))) }
        }
        for (end in 1 until pingBytes.size) runCatching { CastMessage.decode(pingBytes.copyOf(end)) }.onFailure { assertEquals(IOException::class.java, it.javaClass) }
        assertThrows(IOException::class.java) { CastMessage.decode("12ffffffffffffffffff01".bytes()) }
        assertThrows(IOException::class.java) { CastMessage.decode("ffffffffffffffffffffff".bytes()) }
    }

    @Test fun rubbishIsAnErrorAndNothingWorse() {
        val random = Random(1)
        repeat(20_000) {
            val bytes = if (it % 2 == 0) random.nextBytes(random.nextInt(80)) else pingBytes.copyOf().also { b -> b[random.nextInt(b.size)] = random.nextInt().toByte() }
            runCatching { CastMessage.decode(bytes) }.onFailure { e -> assertEquals(IOException::class.java, e.javaClass) }
        }
    }
}
