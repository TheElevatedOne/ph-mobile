package red.elevated.phmobile.privacy

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class StubApkTest {
    /** A compiled XML file as aapt2 writes it: file header, string pool, then other chunks ([tail]). */
    private fun axml(strings: List<String>, utf8: Boolean, tail: ByteArray = byteArrayOf(2, 1, 8, 0, 8, 0, 0, 0)): ByteArray {
        val data = ByteArrayOutputStream()
        val offsets = strings.map { s ->
            data.size().also {
                if (utf8) {
                    val bytes = s.toByteArray(Charsets.UTF_8)
                    data.write(s.length); data.write(bytes.size); data.write(bytes); data.write(0)
                } else {
                    data.write(s.length); data.write(0); data.write(s.toByteArray(Charsets.UTF_16LE)); data.write(0); data.write(0)
                }
            }
        }
        while (data.size() % 4 != 0) data.write(0)
        val pool = 28 + 4 * strings.size + data.size()
        return ByteBuffer.allocate(8 + pool + tail.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(3); putShort(8); putInt(8 + pool + tail.size)
            putShort(1); putShort(28); putInt(pool); putInt(strings.size); putInt(0)
            putInt(if (utf8) 0x100 else 0); putInt(28 + 4 * strings.size); putInt(0)
            offsets.forEach(::putInt)
            put(data.toByteArray()); put(tail)
        }.array()
    }

    @Test fun replacesWholeStringsInBothEncodings() {
        for (utf8 in listOf(false, true)) {
            val before = listOf("label", "app.entry.placeholder", "__LABEL__", "package", "__TARGET__")
            val after = listOf("label", "app.entry.abcdefgh", "Sums ž 📷", "package", "a.b/c.D")
            val patched = StubApk.patchStrings(
                axml(before, utf8),
                mapOf("app.entry.placeholder" to after[1], "__LABEL__" to after[2], "__TARGET__" to after[4]),
            )
            // Same bytes as a file written with the new strings from the start: sizes, offsets and the tail all agree.
            assertArrayEquals("utf8=$utf8", axml(after, utf8), patched)
        }
    }

    @Test fun aMissingPlaceholderIsAnError() {
        assertThrows(IllegalArgumentException::class.java) {
            StubApk.patchStrings(axml(listOf("a", "b"), utf8 = false), mapOf("__LABEL__" to "x"))
        }
    }

    @Test fun fillKeepsTheAppFilesAndSwapsThePicture() {
        val template = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                mapOf(
                    "AndroidManifest.xml" to axml(listOf("__LABEL__"), utf8 = false),
                    "classes.dex" to byteArrayOf(1, 2, 3),
                    "res/aB.png" to byteArrayOf(9),
                    "resources.arsc" to byteArrayOf(4),
                    "META-INF/x.properties" to byteArrayOf(5),
                    "kotlin/kotlin.kotlin_builtins" to byteArrayOf(6),
                ).forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
            }
        }.toByteArray()
        val out = ByteArrayOutputStream()
        StubApk.fill(ByteArrayInputStream(template), out, mapOf("__LABEL__" to "Memo"), byteArrayOf(7, 7))

        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                assertEquals(ZipEntry.STORED, e.method)
                entries[e.name] = zip.readBytes()
            }
        }
        assertEquals(setOf("AndroidManifest.xml", "classes.dex", "res/aB.png", "resources.arsc"), entries.keys)
        assertArrayEquals(byteArrayOf(7, 7), entries["res/aB.png"])
        assertArrayEquals(axml(listOf("Memo"), utf8 = false), entries["AndroidManifest.xml"])
    }
}
