package red.elevated.phmobile.cast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * One message between the phone and a Chromecast. On the wire it is a protocol buffer (`CastMessage` in Chromium's
 * cast_channel.proto) behind its length in four bytes. The payload is JSON; the binary kind is only used to check a
 * device's certificate with Google's key, which this app does not do.
 */
internal data class CastMessage(val source: String, val destination: String, val namespace: String, val payload: String) {

    fun encode(): ByteArray = ByteArrayOutputStream(payload.length + 160).apply {
        number(PROTOCOL_VERSION, 0) // CASTV2_1_0
        text(SOURCE, source)
        text(DESTINATION, destination)
        text(NAMESPACE, namespace)
        number(PAYLOAD_TYPE, 0) // STRING
        text(PAYLOAD_TEXT, payload)
    }.toByteArray()

    fun writeTo(out: DataOutputStream) {
        val bytes = encode()
        if (bytes.size > MAX_BYTES) throw IOException("message of ${bytes.size} bytes is too long")
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    companion object {
        /** The protocol's own limit; a device that sends more is not one. */
        const val MAX_BYTES = 64 * 1024

        private const val PROTOCOL_VERSION = 1
        private const val SOURCE = 2
        private const val DESTINATION = 3
        private const val NAMESPACE = 4
        private const val PAYLOAD_TYPE = 5
        private const val PAYLOAD_TEXT = 6

        /** Waits for the next message. */
        fun readFrom(input: DataInputStream): CastMessage {
            val size = input.readInt()
            if (size !in 0..MAX_BYTES) throw IOException("a message of $size bytes was announced")
            return decode(ByteArray(size).also(input::readFully))
        }

        fun decode(bytes: ByteArray): CastMessage {
            val r = Reader(bytes)
            val texts = arrayOfNulls<String>(PAYLOAD_TEXT + 1)
            while (r.hasMore) {
                val tag = r.number()
                val field = tag ushr 3
                when ((tag and 7).toInt()) {
                    0 -> r.number()
                    1 -> r.take(8)
                    2 -> {
                        val part = r.take(r.number())
                        if (field in SOURCE.toLong()..PAYLOAD_TEXT.toLong()) texts[field.toInt()] = String(part, Charsets.UTF_8)
                    }
                    5 -> r.take(4)
                    else -> throw IOException("not a Cast message")
                }
            }
            return CastMessage(texts[SOURCE].orEmpty(), texts[DESTINATION].orEmpty(), texts[NAMESPACE].orEmpty(), texts[PAYLOAD_TEXT].orEmpty())
        }

        private fun ByteArrayOutputStream.varint(value: Long) {
            var v = value
            while (v and 0x7FL.inv() != 0L) {
                write((v and 0x7F).toInt() or 0x80)
                v = v ushr 7
            }
            write(v.toInt())
        }

        private fun ByteArrayOutputStream.number(field: Int, value: Long) { varint(field.toLong() shl 3); varint(value) }

        private fun ByteArrayOutputStream.text(field: Int, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            varint((field.toLong() shl 3) or 2)
            varint(bytes.size.toLong())
            write(bytes)
        }
    }

    private class Reader(private val data: ByteArray) {
        private var at = 0
        val hasMore: Boolean get() = at < data.size

        fun number(): Long {
            var value = 0L
            for (shift in 0 until 64 step 7) {
                if (!hasMore) throw IOException("the message ends in the middle")
                val b = data[at++].toInt()
                value = value or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return value
            }
            throw IOException("not a Cast message")
        }

        fun take(count: Long): ByteArray {
            if (count < 0 || count > data.size - at) throw IOException("the message ends in the middle")
            return data.copyOfRange(at, at + count.toInt()).also { at += count.toInt() }
        }
    }
}
