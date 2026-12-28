package red.elevated.phmobile.data

/**
 * File names of downloads: "Title [viewkey] 720p.mp4" for a video, "Title [photo123].jpg" and "Title [gif123].gif" for a
 * photo and a GIF, and for an album a folder "Title [album123]" with "Title 01.jpg", "Title 02.jpg" and so on. The site's
 * number keeps things with the same title apart, and by it the app knows its own files again in a folder without an index.
 */
object DownloadNames {
    /** What a name in a download folder says about the file. */
    data class Known(val kind: DownloadMeta.Kind, val id: Long, val title: String)

    private val UNSAFE = Regex("""[\\/:*?"<>|\u0000-\u001f]""")
    private val PICTURE = Regex("""^(.*?)[ _-]?\[(photo|gif|album)(\d{1,18})](?:\.\w{2,5})?$""")
    private val PHOTO = Regex("""(\d{2,9})\.\w{2,5}""")
    private val TYPES = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "gif" to "image/gif",
        "mp4" to "video/mp4", "webm" to "video/webm",
    )

    /** A name may have 255 bytes, the app's own additions included; letters outside English need two to four each. */
    private const val MAX_BYTES = 180
    private const val MAX_LETTERS = 120

    fun video(title: String, viewKey: String, height: Int, style: NameStyle): String {
        val gap = gap(style)
        return "${safe(title, style, viewKey)}$gap[$viewKey]$gap${height}p.mp4"
    }

    /** The name of a photo, a GIF or an album's folder; [extension] is empty for a folder. */
    fun picture(title: String, kind: DownloadMeta.Kind, id: Long, extension: String, style: NameStyle): String {
        val what = kind.name.lowercase()
        return "${safe(title, style, what)}${gap(style)}[$what$id]" + if (extension.isEmpty()) "" else ".$extension"
    }

    /** Photo [number] of [count] in an album's [folder]: the folder's title and a number that sorts right. */
    fun inAlbum(folder: String, number: Int, count: Int, extension: String): String =
        albumPrefix(folder) + number.toString().padStart(maxOf(2, count.toString().length), '0') + ".$extension"

    /** Which photo of the album in [folder] the file [name] is; null for a file the app did not put there. */
    fun numberInAlbum(folder: String, name: String): Int? =
        name.takeIf { it.startsWith(albumPrefix(folder)) }?.removePrefix(albumPrefix(folder))?.let(PHOTO::matchEntire)?.groupValues?.get(1)?.toIntOrNull()

    private fun albumPrefix(folder: String) = folder.substringBeforeLast("[album")

    /** Reads a name made by [picture]. */
    fun read(name: String): Known? {
        val (title, kind, id) = PICTURE.matchEntire(name)?.destructured ?: return null
        return Known(DownloadMeta.Kind.valueOf(kind.uppercase()), id.toLongOrNull() ?: return null, title.replace('_', ' ').trim().ifEmpty { name })
    }

    /** The ending of the file at [url] ("jpg"), if it is a picture's or a clip's; else [otherwise]. */
    fun extension(url: String?, otherwise: String): String =
        url?.substringBefore('?')?.substringBefore('#')?.substringAfterLast('/')?.substringAfterLast('.', "")?.lowercase()?.takeIf { it in TYPES } ?: otherwise

    /** The type of a file for other apps. */
    fun type(name: String): String = TYPES[name.substringAfterLast('.').lowercase()] ?: "application/octet-stream"

    private fun gap(style: NameStyle) = when (style) { NameStyle.KEEP -> " "; NameStyle.UNDERSCORES -> "_"; NameStyle.DASHES -> "-" }

    /** [title] without what file systems refuse, not hidden by a dot in front, short enough and with the spaces as chosen. */
    private fun safe(title: String, style: NameStyle, otherwise: String): String =
        shorten(title.replace(UNSAFE, "").replace(Regex("\\s+"), " ").trimStart('.', ' ')).ifEmpty { otherwise }.replace(" ", gap(style))

    private fun shorten(text: String): String {
        var bytes = 0
        var end = 0
        while (end < text.length) {
            val letter = text.codePointAt(end)
            bytes += when { letter < 0x80 -> 1; letter < 0x800 -> 2; letter < 0x10000 -> 3; else -> 4 }
            val next = end + Character.charCount(letter)
            if (bytes > MAX_BYTES || next > MAX_LETTERS) break
            end = next
        }
        return text.substring(0, end).trim()
    }
}
