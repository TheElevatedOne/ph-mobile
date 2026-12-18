package red.elevated.phmobile.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * On-device copies of lists that rarely change (categories, the pornstar / model and channel directories).
 * A copy younger than [FRESH_MS] is used without asking the site; an older one is refreshed, and kept as the
 * answer when the site can't be reached (rate limit, offline). Files live in `filesDir/directory/`.
 */
class DirectoryCache(filesDir: File, private val keyPrefix: () -> String = { "" }) {
    private val dir = File(filesDir, "directory").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Entry(val savedAt: Long, val data: String)

    /** One copy per site part: Straight keeps the plain key, the others are prefixed ("gay_categories"). */
    private fun file(key: String) = File(dir, (keyPrefix() + key).replace(Regex("[^a-z0-9_]"), "_") + ".json")

    private fun read(key: String): Entry? = runCatching { json.decodeFromString(Entry.serializer(), file(key).readText()) }.getOrNull()

    fun isFresh(key: String): Boolean = read(key)?.let { System.currentTimeMillis() - it.savedAt < FRESH_MS } ?: false

    /**
     * Fresh copy → it; otherwise [fetch] and store; if that fails, the stale copy (or the error when there is none).
     */
    suspend fun <T> get(key: String, ser: KSerializer<T>, fetch: suspend () -> T): T {
        val cached = read(key)
        if (cached != null && System.currentTimeMillis() - cached.savedAt < FRESH_MS) {
            runCatching { return json.decodeFromString(ser, cached.data) }
        }
        return try {
            fetch().also { put(key, ser, it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is red.elevated.phmobile.extractor.ExtractorException.NotLoggedIn || e is red.elevated.phmobile.extractor.ExtractorException.SessionExpired) throw e
            cached?.let { c -> runCatching { json.decodeFromString(ser, c.data) }.getOrNull() }?.also {
                AppLog.w("directory", "$key: site unavailable, using the saved copy", e)
            } ?: throw e
        }
    }

    /** The saved copy, however old (null if there is none). */
    fun <T> peek(key: String, ser: KSerializer<T>): T? = read(key)?.let { runCatching { json.decodeFromString(ser, it.data) }.getOrNull() }

    fun <T> put(key: String, ser: KSerializer<T>, value: T) {
        runCatching { file(key).writeText(json.encodeToString(Entry.serializer(), Entry(System.currentTimeMillis(), json.encodeToString(ser, value)))) }
    }

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    companion object {
        const val FRESH_MS = 24 * 60 * 60 * 1000L
    }
}
