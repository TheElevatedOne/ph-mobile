package red.elevated.phmobile.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Uploader avatars by profile path (`/channels/x`, `/model/y`, `/pornstar/z`).
 *
 * Video lists carry no avatars, so they are remembered wherever the site shows one (video pages, channel and
 * pornstar pages, the pornstar/channel directories) and reused on cards. Cards whose uploader has no avatar yet ask
 * for it ([want]): the uploader's page is fetched in the background, one at a time with a pause between, and the
 * avatar is kept for good (the image itself stays in the app's image store).
 */
class AvatarCache(dir: File, private val scope: CoroutineScope) {
    private val file = File(dir, "avatars.json")
    private val ser = MapSerializer(String.serializer(), String.serializer())
    private val _map = MutableStateFlow(load())
    val map: StateFlow<Map<String, String>> = _map.asStateFlow()

    private fun load(): Map<String, String> =
        runCatching { Json.decodeFromString(ser, file.readText()) }.getOrDefault(emptyMap())

    fun get(path: String?): String? = path?.let { _map.value[key(it)] }

    fun put(path: String?, url: String?) = putAll(listOf(path to url))

    fun putAll(entries: List<Pair<String?, String?>>) {
        val add = entries.mapNotNull { (p, u) -> if (p.isNullOrBlank() || u.isNullOrBlank()) null else key(p) to u }
            .filter { (k, u) -> _map.value[k] != u }
        if (add.isEmpty()) return
        // Keep the newest entries; the file stays small.
        val next = (_map.value + add).entries.toList().takeLast(MAX).associate { it.key to it.value }
        _map.value = next
        scope.launch(Dispatchers.IO) { runCatching { file.writeText(Json.encodeToString(ser, next)) } }
    }

    fun clear() {
        _map.value = emptyMap()
        file.delete()
    }

    @Volatile private var fetcher: (suspend (String) -> String?)? = null
    private val queue = kotlinx.coroutines.channels.Channel<String>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    private val asked = java.util.Collections.synchronizedSet(HashSet<String>())

    /** How to find an avatar for a profile path (set by the container: fetches the channel / performer page). */
    fun setFetcher(f: suspend (String) -> String?) {
        if (fetcher != null) { fetcher = f; return }
        fetcher = f
        scope.launch(Dispatchers.IO) {
            var done = 0
            for (path in queue) {
                if (get(path) != null) continue
                val url = try {
                    fetcher?.invoke(path)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: red.elevated.phmobile.extractor.ExtractorException.RateLimited) {
                    kotlinx.coroutines.delay(5 * 60_000L); null
                } catch (e: Exception) { null }
                put(path, url)
                // Gentle on the site: one page every 2 s, at most 300 per app run.
                if (++done >= 300) break
                kotlinx.coroutines.delay(2_000)
            }
        }
    }

    /** A card shows [path]'s uploader without an avatar: look it up in the background (once per run). */
    fun want(path: String?) {
        if (path.isNullOrBlank() || path.startsWith("/users/") || get(path) != null) return
        if (asked.add(key(path))) queue.trySend(path)
    }

    private fun key(path: String) = path.substringBefore('?').trimEnd('/').removeSuffix("/videos").lowercase()

    private companion object { const val MAX = 3000 }
}
