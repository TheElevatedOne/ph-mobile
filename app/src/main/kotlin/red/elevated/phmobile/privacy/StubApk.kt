package red.elevated.phmobile.privacy

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Fills in a helper-app template (built by the `:stub` module): replaces strings in its binary manifest and swaps its
 * one picture. The result is an unsigned APK with every file stored uncompressed; the signer aligns it.
 */
internal object StubApk {
    private const val XML = 0x0003
    private const val STRING_POOL = 0x0001
    private const val UTF8 = 0x100
    private const val SORTED = 0x1

    fun fill(template: InputStream, out: OutputStream, strings: Map<String, String>, png: ByteArray) {
        ZipInputStream(template).use { zin ->
            ZipOutputStream(out).use { zout ->
                while (true) {
                    val entry = zin.nextEntry ?: break
                    val name = entry.name
                    // The template's own files only: manifest, code, resources.
                    val wanted = name == "AndroidManifest.xml" || name == "resources.arsc" || name.startsWith("res/") ||
                        (name.startsWith("classes") && name.endsWith(".dex"))
                    if (entry.isDirectory || !wanted) continue
                    val data = when {
                        name == "AndroidManifest.xml" -> patchStrings(zin.readBytes(), strings)
                        name.endsWith(".png") -> png
                        else -> zin.readBytes()
                    }
                    zout.putNextEntry(ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = data.size.toLong()
                        compressedSize = data.size.toLong()
                        crc = CRC32().apply { update(data) }.value
                        time = 315532800000L // 1980-01-01: nothing about when it was made
                    })
                    zout.write(data)
                    zout.closeEntry()
                }
            }
        }
    }

    /** Replaces whole strings in the string pool of a compiled XML file; everything else refers to them by index. */
    fun patchStrings(axml: ByteArray, replace: Map<String, String>): ByteArray {
        val b = ByteBuffer.wrap(axml).order(ByteOrder.LITTLE_ENDIAN)
        require(b.getShort(0).toInt() == XML) { "not a compiled XML file" }
        val pool = b.getShort(2).toInt() // the string pool follows the file header
        require(b.getShort(pool).toInt() == STRING_POOL) { "no string pool" }
        val header = b.getShort(pool + 2).toInt()
        val poolSize = b.getInt(pool + 4)
        val count = b.getInt(pool + 8)
        require(b.getInt(pool + 12) == 0) { "styled strings are not supported" }
        val flags = b.getInt(pool + 16)
        val utf8 = flags and UTF8 != 0
        val stringsStart = b.getInt(pool + 20)

        val data = ByteArrayOutputStream()
        val offsets = IntArray(count)
        var replaced = 0
        for (i in 0 until count) {
            val old = read(b, pool + stringsStart + b.getInt(pool + header + 4 * i), utf8)
            val new = replace[old]?.also { replaced++ } ?: old
            offsets[i] = data.size()
            write(data, new, utf8)
        }
        require(replaced >= replace.size) { "the template has changed: a placeholder is missing" }
        while (data.size() % 4 != 0) data.write(0)

        val newPoolSize = header + 4 * count + data.size()
        val out = ByteBuffer.allocate(axml.size - poolSize + newPoolSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put(axml, 0, pool + header)
        offsets.forEach(out::putInt)
        out.put(data.toByteArray())
        out.put(axml, pool + poolSize, axml.size - pool - poolSize)
        out.putInt(4, out.capacity())
        out.putInt(pool + 4, newPoolSize)
        out.putInt(pool + 16, flags and SORTED.inv())
        out.putInt(pool + 20, header + 4 * count)
        return out.array()
    }

    private fun read(b: ByteBuffer, at: Int, utf8: Boolean): String {
        var p = at
        if (utf8) {
            // Length in UTF-16 units, then in bytes; each is one byte, or two when the high bit is set.
            if (b.get(p).toInt() and 0x80 != 0) p += 2 else p += 1
            var len = b.get(p++).toInt() and 0xFF
            if (len and 0x80 != 0) len = ((len and 0x7F) shl 8) or (b.get(p++).toInt() and 0xFF)
            return String(b.array(), p, len, Charsets.UTF_8)
        }
        var len = b.getShort(p).toInt() and 0xFFFF
        p += 2
        if (len and 0x8000 != 0) { len = ((len and 0x7FFF) shl 16) or (b.getShort(p).toInt() and 0xFFFF); p += 2 }
        return String(b.array(), p, len * 2, Charsets.UTF_16LE)
    }

    private fun write(out: ByteArrayOutputStream, s: String, utf8: Boolean) {
        if (utf8) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            for (len in intArrayOf(s.length, bytes.size)) {
                if (len > 0x7F) out.write((len shr 8) or 0x80)
                out.write(len and 0xFF)
            }
            out.write(bytes)
            out.write(0)
        } else {
            val len = s.length
            // One 16-bit unit, or two (high half first, top bit set) for very long strings.
            if (len > 0x7FFF) { val high = (len shr 16) or 0x8000; out.write(high and 0xFF); out.write((high shr 8) and 0xFF) }
            out.write(len and 0xFF); out.write((len shr 8) and 0xFF)
            out.write(s.toByteArray(Charsets.UTF_16LE))
            out.write(0); out.write(0)
        }
    }
}
