package red.elevated.phmobile.data

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Base64

/** How an account looks in the app: its [picture], or the initials on [color] (null = the first colour, from the name). */
data class AccountLook(
    val color: Long? = null,
    val picture: File? = null,
    /** Another number for every new picture, since they all have the same file. */
    val version: Long = 0,
)

/**
 * Pictures and colours that tell a person's own accounts apart. The site only gives a profile picture to accounts that
 * upload, so these exist in the app alone: they are never sent anywhere.
 *
 * One file per account in the app's private storage, `account-pictures/<AccountKey>.webp`, and the colours in
 * `colors.json`; the account's name stands in neither. Everything that writes is slow: call it off the main thread.
 */
class AccountPictures(filesDir: File) {
    private val dir = File(filesDir, "account-pictures")
    private val colorsFile = File(dir, "colors.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private val _looks = MutableStateFlow(load())
    /** Looks by [AccountKey]. An account that isn't in here has its first colour. */
    val looks: StateFlow<Map<String, AccountLook>> = _looks.asStateFlow()

    private fun load(): Map<String, AccountLook> {
        val colors = if (colorsFile.exists()) runCatching { json.decodeFromString<Map<String, Long>>(colorsFile.readText()) }.getOrDefault(emptyMap()) else emptyMap()
        val pictures = dir.listFiles { f -> f.name.endsWith(PICTURE) }.orEmpty().associateBy { it.name.removeSuffix(PICTURE) }
        return (colors.keys + pictures.keys).associateWith { key -> AccountLook(colors[key], pictures[key], pictures[key]?.lastModified() ?: 0) }
    }

    fun look(username: String): AccountLook = looks.value[AccountKey.of(username)] ?: AccountLook()

    /** [picture] is square; the app shows the circle inside it. */
    fun setPicture(username: String, picture: Bitmap) {
        @Suppress("DEPRECATION") // the replacement came with Android 11
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        val bytes = ByteArrayOutputStream().also { picture.compress(format, 90, it) }.toByteArray()
        synchronized(lock) { change(AccountKey.of(username), color = null, bytes) }
    }

    /** Initials on [color] (opaque ARGB); a picture goes. */
    fun setColor(username: String, color: Long) = synchronized(lock) { change(AccountKey.of(username), color, null) }

    /** Back to the first colour. Also for an account that is removed from the app. */
    fun remove(username: String) = synchronized(lock) { change(AccountKey.of(username), null, null) }

    /** The account has another name now. It keeps its look, also the colour it had without choosing one. */
    fun rename(from: String, to: String) = synchronized(lock) {
        val (old, new) = AccountKey.of(from) to AccountKey.of(to)
        if (old == new) return@synchronized
        val look = look(from)
        val picture = look.picture?.let { runCatching { it.readBytes() }.getOrNull() }
        change(new, look.color ?: defaultColor(from).takeIf { picture == null }, picture)
        change(old, null, null)
    }

    fun wipe() = synchronized(lock) {
        dir.deleteRecursively()
        _looks.value = emptyMap()
    }

    /** For a backup: every look, with its picture inside. The names of the accounts are not in there. */
    fun exportJson(): String = synchronized(lock) {
        val all = looks.value.mapNotNull { (key, look) ->
            val picture = look.picture?.let { f -> runCatching { Base64.getEncoder().encodeToString(f.readBytes()) }.getOrNull() }
            if (look.color == null && picture == null) null else key to SavedLook(look.color, picture)
        }
        json.encodeToString(SavedLooks.serializer(), SavedLooks(all.toMap()))
    }

    /** Restores a backup; accounts that are not in it keep what they have. */
    fun importJson(text: String) = synchronized(lock) {
        json.decodeFromString(SavedLooks.serializer(), text).looks.forEach { (key, saved) ->
            // The key becomes a file name and the picture is shown: take neither unseen.
            if (!KEY.matches(key)) return@forEach
            val picture = saved.picture?.takeIf { it.length < MAX_BASE64 }?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }?.takeIf(::isWebp)
            if (saved.color != null || picture != null) change(key, saved.color, picture)
        }
    }

    private fun change(key: String, color: Long?, picture: ByteArray?) {
        dir.mkdirs()
        val file = File(dir, key + PICTURE)
        val old = _looks.value[key]
        if (picture == null) file.delete() else write(file, picture)
        val next = if (color == null && picture == null) _looks.value - key
        else _looks.value + (key to AccountLook(color, file.takeIf { picture != null }, (old?.version ?: 0) + 1))
        if (color != old?.color) write(colorsFile, json.encodeToString(next.mapNotNull { (k, v) -> v.color?.let { k to it } }.toMap()).toByteArray())
        _looks.value = next
    }

    /** Under another name first: if the app ends in the middle, the old file is still whole. */
    private fun write(file: File, bytes: ByteArray) {
        val tmp = File(dir, file.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) throw IOException("${file.name} not replaced")
    }

    @Serializable
    private data class SavedLook(val color: Long? = null, val picture: String? = null)

    @Serializable
    private data class SavedLooks(val looks: Map<String, SavedLook> = emptyMap())

    companion object {
        /** Side of a stored picture in pixels: sharp at the largest size the app shows. */
        const val PICTURE_PX = 512
        private const val PICTURE = ".webp"
        private const val MAX_BASE64 = 2_000_000
        private val KEY = Regex("a[0-9a-f]{24}")

        /** Dark enough for white initials, far enough apart to tell two accounts from each other. */
        val COLORS: List<Long> = listOf(
            0xFFC62828, 0xFFAD1457, 0xFF6A1B9A, 0xFF4527A0, 0xFF283593, 0xFF1565C0,
            0xFF00707C, 0xFF00695C, 0xFF2E7D32, 0xFF6B6312, 0xFFBF360C, 0xFF4E342E,
        )

        /** The colour an account has until the user picks one: always the same for the same name, whatever its case. */
        fun defaultColor(username: String): Long = COLORS[(AccountKey.of(username).takeLast(6).toInt(16)) % COLORS.size]

        /**
         * One or two characters for a name: "sweet_fox" and "SweetFox" are SF, "fox" is F. A number at the end counts,
         * because it is often all that tells two names apart: "fox1" is F1.
         */
        fun initials(username: String): String {
            val parts = PART.findAll(username).map { it.value }.toList()
            val first = parts.firstOrNull() ?: return username.trim().firstCharacter()
            val second = parts.drop(1).lastOrNull { it[0].isDigit() }?.takeLast(1) ?: parts.getOrNull(1)?.firstCharacter().orEmpty()
            return first.firstCharacter() + second
        }

        /** Runs of digits, and words, which also begin at a capital after a small letter. */
        private val PART = Regex("""\p{N}+|\p{Lu}+(?!\p{Ll})|\p{L}[\p{L}\p{M}]*?(?=\p{Lu}|[^\p{L}\p{M}]|$)""")

        /** A whole character, also one that takes two places in the text. */
        private fun String.firstCharacter(): String = if (isEmpty()) "" else String(Character.toChars(codePointAt(0))).uppercase()

        internal fun isWebp(bytes: ByteArray): Boolean =
            bytes.size > 16 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"

        @Volatile private var shared: AccountPictures? = null
        internal fun shared(context: Context): AccountPictures =
            shared ?: synchronized(this) { shared ?: AccountPictures(context.applicationContext.filesDir).also { shared = it } }
    }
}

/** The one instance of the app. */
val Context.accountPictures: AccountPictures get() = AccountPictures.shared(this)
