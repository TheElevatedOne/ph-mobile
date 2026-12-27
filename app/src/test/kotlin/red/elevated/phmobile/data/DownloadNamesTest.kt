package red.elevated.phmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import red.elevated.phmobile.data.DownloadMeta.Kind
import java.io.File

class DownloadNamesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun videosAreNamedAsBefore() {
        assertEquals("City lights_[abc123]_720p.mp4".replace(' ', '_'), DownloadNames.video("City lights", "abc123", 720, NameStyle.UNDERSCORES))
        assertEquals("City lights [abc123] 720p.mp4", DownloadNames.video("City: lights?", "abc123", 720, NameStyle.KEEP))
        assertEquals("City-lights-[abc123]-1080p.mp4", DownloadNames.video("  City  lights ", "abc123", 1080, NameStyle.DASHES))
        assertEquals("abc123 [abc123] 720p.mp4", DownloadNames.video("???", "abc123", 720, NameStyle.KEEP))
    }

    @Test fun everyFileSystemTakesTheName() {
        // 120 letters of Japanese are 360 bytes; a name may have 255.
        val long = DownloadNames.video("海".repeat(200), "a".repeat(40), 1080, NameStyle.KEEP)
        assertTrue("${long.toByteArray().size}", long.toByteArray().size <= 255)
        // Not cut through the middle of a letter that takes two chars.
        assertTrue(DownloadNames.video("\uD83C\uDF05".repeat(100), "x", 720, NameStyle.KEEP).none { it == '\uFFFD' || it.isSurrogate() && it == long.last() })
        assertEquals("hidden [photo5].jpg", DownloadNames.picture("..hidden", Kind.PHOTO, 5, "jpg", NameStyle.KEEP))
    }

    @Test fun namesCanBeReadAgain() {
        NameStyle.entries.forEach { style ->
            assertEquals(DownloadNames.Known(Kind.PHOTO, 123, "Sunset"), DownloadNames.read(DownloadNames.picture("Sunset", Kind.PHOTO, 123, "jpg", style)))
            assertEquals(Kind.ALBUM, DownloadNames.read(DownloadNames.picture("At the sea", Kind.ALBUM, 9, "", style))?.kind)
        }
        assertEquals(DownloadNames.Known(Kind.GIF, 77, "At the sea"), DownloadNames.read("At_the_sea_[gif77].mp4"))
        assertNull(DownloadNames.read("City lights [abc123] 720p.mp4"))
        assertNull(DownloadNames.read("holiday.jpg"))
    }

    @Test fun photosOfAnAlbumSortAndAreRecognised() {
        val folder = DownloadNames.picture("At the sea", Kind.ALBUM, 9, "", NameStyle.UNDERSCORES)
        assertEquals("At_the_sea_[album9]", folder)
        assertEquals("At_the_sea_07.jpg", DownloadNames.inAlbum(folder, 7, 40, "jpg"))
        assertEquals("At_the_sea_007.png", DownloadNames.inAlbum(folder, 7, 140, "png"))
        assertEquals(7, DownloadNames.numberInAlbum(folder, "At_the_sea_007.png"))
        assertNull(DownloadNames.numberInAlbum(folder, "notes.txt"))
        assertNull(DownloadNames.numberInAlbum(folder, "At_the_sea_7 copy.png"))
    }

    @Test fun endingsComeFromTheAddress() {
        assertEquals("png", DownloadNames.extension("https://x.example/a/(m=e)original_1.PNG?validto=1&hash=a.b", "jpg"))
        assertEquals("jpg", DownloadNames.extension("https://x.example/photo", "jpg"))
        assertEquals("mp4", DownloadNames.extension(null, "mp4"))
        assertEquals("image/gif", DownloadNames.type("At the sea [gif77].gif"))
        assertEquals("application/octet-stream", DownloadNames.type("At the sea [album9]"))
    }

    @Test fun theAppsFolderTakesFilesAndGivesThemBack() {
        val place = AppPlace(temp.root)
        val album = place.folder("Sea [album9]")
        val address = album.put(temp.newFile().apply { writeText("one") }, "Sea 01.jpg")
        assertEquals("one", File(address).readText())
        // The same photo again takes the place of the first.
        album.put(temp.newFile().apply { writeText("two") }, "Sea 01.jpg")
        assertEquals(listOf("two"), album.entries().map { File(it.address).readText() })
        assertTrue(place.entries().single { it.name == "Sea [album9]" }.isFolder)
        album.entries().forEach(album::remove)
        album.remove()
        assertTrue(place.entries().none { it.name == "Sea [album9]" })
    }
}
