package red.elevated.phmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class AccountPicturesTest {
    @get:Rule val folder = TemporaryFolder()

    private val webp = "RIFF".toByteArray() + byteArrayOf(20, 0, 0, 0) + "WEBPVP8 ".toByteArray() + ByteArray(40) { it.toByte() }
    private fun backup(name: String, color: String = "null", picture: ByteArray? = null) =
        """{"looks":{"$name":{"color":$color,"picture":${picture?.let { "\"" + Base64.getEncoder().encodeToString(it) + "\"" }}}}}"""

    @Test fun initialsComeFromTheWordsOfAName() {
        assertEquals("SF", AccountPictures.initials("sweet_fox"))
        assertEquals("SF", AccountPictures.initials("SweetFox"))
        assertEquals("SF", AccountPictures.initials("sweet-fox-official"))
        assertEquals("F", AccountPictures.initials("fox"))
        assertEquals("P", AccountPictures.initials("PH"))
        assertEquals("É", AccountPictures.initials("élodie"))
        assertEquals("日", AccountPictures.initials("日本"))
    }

    @Test fun aNumberTellsTwoNamesApart() {
        assertEquals("F1", AccountPictures.initials("fox1"))
        assertEquals("F2", AccountPictures.initials("fox2"))
        assertEquals("S9", AccountPictures.initials("sweet_fox99"))
        assertEquals("4K", AccountPictures.initials("4kfan"))
    }

    @Test fun initialsOfOddNames() {
        assertEquals("", AccountPictures.initials(""))
        assertEquals("_", AccountPictures.initials("__"))
        // One character that takes two places in the text stays whole.
        assertEquals("\uD835\uDC00", AccountPictures.initials("\uD835\uDC00bc"))
    }

    @Test fun theFirstColourStaysTheSame() {
        assertEquals(AccountPictures.defaultColor("Fox"), AccountPictures.defaultColor("fox"))
        val many = (1..200).map { AccountPictures.defaultColor("user$it") }.toSet()
        assertTrue("only ${many.size} colours used", many.size == AccountPictures.COLORS.size)
    }

    @Test fun whiteInitialsAreReadableOnEveryColour() {
        fun channel(v: Long) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        AccountPictures.COLORS.forEach { c ->
            val light = 0.2126 * channel(c shr 16 and 0xFF) + 0.7152 * channel(c shr 8 and 0xFF) + 0.0722 * channel(c and 0xFF)
            assertTrue("%x".format(c), 1.05 / (light + 0.05) >= 4.5)
        }
    }

    @Test fun aColourIsKeptAndForgotten() {
        AccountPictures(folder.root).setColor("Fox", 0xFF112233)
        val again = AccountPictures(folder.root)
        assertEquals(0xFF112233, again.look("fox").color)
        assertNull(again.look("other").color)
        again.remove("fox")
        assertEquals(emptyMap<String, AccountLook>(), AccountPictures(folder.root).looks.value)
    }

    @Test fun aPictureSurvivesABackup() {
        val key = AccountKey.of("fox")
        val from = AccountPictures(folder.newFolder("a"))
        from.importJson(backup(key, picture = webp))
        from.setColor("other", 0xFF445566)
        val to = AccountPictures(folder.newFolder("b"))
        to.setColor("third", 0xFF778899)
        to.importJson(from.exportJson())
        assertTrue(webp.contentEquals(to.look("fox").picture?.readBytes()))
        assertEquals(0xFF445566, to.look("other").color)
        assertEquals("an account that is not in the backup keeps its colour", 0xFF778899, to.look("third").color)
    }

    @Test fun anotherPictureHasAnotherVersion() {
        val pictures = AccountPictures(folder.root)
        pictures.importJson(backup(AccountKey.of("fox"), picture = webp))
        val first = pictures.look("fox").version
        pictures.importJson(backup(AccountKey.of("fox"), picture = webp))
        assertTrue(pictures.look("fox").version != first)
    }

    @Test fun aColourReplacesThePicture() {
        val pictures = AccountPictures(folder.root)
        pictures.importJson(backup(AccountKey.of("fox"), picture = webp))
        val file = pictures.look("fox").picture!!
        pictures.setColor("fox", 0xFF000000)
        assertNull(pictures.look("fox").picture)
        assertFalse(file.exists())
    }

    @Test fun aBackupCannotWriteElsewhere() {
        val pictures = AccountPictures(folder.newFolder("files"))
        pictures.importJson(backup("../../evil", picture = webp))
        pictures.importJson(backup(AccountKey.of("fox"), picture = "<html>".toByteArray()))
        assertEquals(emptyMap<String, AccountLook>(), pictures.looks.value)
        assertFalse(File(folder.root, "evil.webp").exists())
    }
}
