package red.elevated.phmobile.data

import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class HistoryEntry(
    val video: VideoSummary,
    val watchedAt: Long,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

@Serializable
private data class LibraryFile(val history: List<HistoryEntry> = emptyList())

/**
 * Local watch history + resume positions ("Continue watching"), one list per account: what one account watched
 * never shows under another. Signed out (and demo mode) has its own list. Plain JSON in app-private storage,
 * `library/<hash of the username>.json`; `library.json` is the signed-out list.
 *
 * [account] is read at start and on every account switch; [onSwitch] swaps the visible list.
 */
class LocalLibrary(private val dir: File, private val scope: CoroutineScope, private val initialAccount: String?) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    @Volatile private var file = fileFor(initialAccount).also { migrate(it) }
    private val _history = MutableStateFlow(load(file).history)
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private fun fileFor(account: String?): File {
        if (account == null) return File(dir, "library.json")
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(account.lowercase().toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
        return File(File(dir, "library").apply { mkdirs() }, "$hash.json")
    }

    /**
     * Older versions kept one list for everyone (`library.json`). It goes to the account that is signed in when
     * this version first starts (the one using the phone), so it doesn't stay visible to every other account.
     */
    private fun migrate(target: File) {
        val legacy = File(dir, "library.json")
        val marker = File(dir, "library.migrated")
        if (marker.exists()) return
        if (target != legacy && legacy.exists() && !target.exists()) legacy.renameTo(target)
        runCatching { marker.createNewFile() }
    }

    /** The signed-in account changed (switch, add, log out): show that account's list. */
    fun onAccount(account: String?) {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                val next = fileFor(account)
                if (next == file) return@withLock
                file = next
                _history.value = load(next).history
            }
        }
    }

    private fun load(f: File): LibraryFile =
        runCatching { json.decodeFromString<LibraryFile>(f.readText()) }.getOrNull() ?: LibraryFile()

    fun resumePosition(viewKey: String): Long =
        _history.value.firstOrNull { it.video.viewKey == viewKey }
            ?.takeIf { it.durationMs == 0L || it.positionMs < it.durationMs - 10_000 }
            ?.positionMs ?: 0

    fun recordWatch(video: VideoSummary) = update { list ->
        val old = list.firstOrNull { it.video.viewKey == video.viewKey }
        listOf(HistoryEntry(video, System.currentTimeMillis(), old?.positionMs ?: 0, old?.durationMs ?: 0)) +
            list.filter { it.video.viewKey != video.viewKey }
    }

    /** Played to its end, or nearly. */
    fun isWatched(viewKey: String): Boolean = history.value.any { it.video.viewKey == viewKey && it.durationMs > 0 && it.positionMs >= it.durationMs * 9 / 10 }

    fun savePosition(viewKey: String, positionMs: Long, durationMs: Long) = update { list ->
        list.map { if (it.video.viewKey == viewKey) it.copy(positionMs = positionMs, durationMs = durationMs) else it }
    }

    fun remove(viewKey: String) = update { list -> list.filter { it.video.viewKey != viewKey } }

    /** Puts a removed entry back in time order (Undo). */
    fun restore(entry: HistoryEntry) = update { list ->
        (list.filter { it.video.viewKey != entry.video.viewKey } + entry).sortedByDescending { it.watchedAt }
    }

    fun clear() = update { emptyList() }

    /** Reset app: every account's list. */
    fun wipeAll() {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                _history.value = emptyList()
                File(dir, "library.json").delete()
                File(dir, "library").deleteRecursively()
            }
        }
    }

    /** Backup: the watch history (with resume positions) as JSON. */
    fun exportJson(): String = json.encodeToString(LibraryFile.serializer(), LibraryFile(_history.value))

    /** Restore: merges a backup's history into the current one (newest entry per video wins). */
    fun importJson(text: String) {
        val incoming = json.decodeFromString(LibraryFile.serializer(), text).history
        update { list -> (incoming + list).sortedByDescending { it.watchedAt }.distinctBy { it.video.viewKey } }
    }

    private fun update(block: (List<HistoryEntry>) -> List<HistoryEntry>) {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                val next = block(_history.value).take(MAX)
                _history.value = next
                val f = file
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json.encodeToString(LibraryFile.serializer(), LibraryFile(next)))
                tmp.renameTo(f)
            }
        }
    }

    private companion object {
        const val MAX = 1000
    }
}
