package red.elevated.phmobile.data

import red.elevated.phmobile.extractor.filter.FilterEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

data class FilterStatus(val rules: Int = 0, val updatedAt: Long = 0, val updating: Boolean = false, val error: String? = null)

/**
 * uBlock Origin's default filter lists, downloaded at runtime (not bundled) and refreshed weekly.
 * Used for the login WebView, the only place the real site is rendered.
 */
class FilterListRepository(dir: File, private val client: OkHttpClient, private val scope: CoroutineScope) {
    private val folder = File(dir, "filters").apply { mkdirs() }
    private val mutex = Mutex()

    private val _engine = MutableStateFlow<FilterEngine?>(null)
    val engine: StateFlow<FilterEngine?> = _engine.asStateFlow()
    private val _status = MutableStateFlow(FilterStatus())
    val status: StateFlow<FilterStatus> = _status.asStateFlow()

    /** Loads cached lists right away and refreshes them in the background if they are older than a week. */
    fun start() = scope.launch(Dispatchers.IO) {
        loadCached()
        if (System.currentTimeMillis() - lastUpdate() > MAX_AGE_MS) update()
    }

    fun update() = scope.launch(Dispatchers.IO) {
        mutex.withLock {
            _status.value = _status.value.copy(updating = true, error = null)
            var failed = 0
            for ((name, url) in LISTS) {
                runCatching {
                    client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                        check(r.isSuccessful) { "HTTP ${r.code}" }
                        val text = r.body.string()
                        check(text.length > 1000) { "list too small" }
                        val tmp = File(folder, "$name.tmp")
                        tmp.writeText(text)
                        tmp.renameTo(File(folder, "$name.txt"))
                    }
                }.onFailure { failed++ }
            }
            loadCached()
            _status.value = _status.value.copy(
                updating = false,
                error = if (failed > 0) "$failed of ${LISTS.size} lists could not be downloaded" else null,
            )
        }
    }

    private fun loadCached() {
        val texts = LISTS.keys.mapNotNull { File(folder, "$it.txt").takeIf(File::exists)?.readText() }
        if (texts.isEmpty()) return
        val e = FilterEngine.fromLists(*texts.toTypedArray())
        _engine.value = e
        _status.value = _status.value.copy(rules = e.ruleCount, updatedAt = lastUpdate())
    }

    private fun lastUpdate(): Long = LISTS.keys.map { File(folder, "$it.txt").lastModified() }.filter { it > 0 }.minOrNull() ?: 0

    companion object {
        private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000

        /** uBO's default set: uBO filters, privacy, badware, quick fixes, EasyList, EasyPrivacy, Peter Lowe. */
        val LISTS = linkedMapOf(
            "ubo-filters" to "https://ublockorigin.github.io/uAssets/filters/filters.txt",
            "ubo-privacy" to "https://ublockorigin.github.io/uAssets/filters/privacy.txt",
            "ubo-badware" to "https://ublockorigin.github.io/uAssets/filters/badware.txt",
            "ubo-quick-fixes" to "https://ublockorigin.github.io/uAssets/filters/quick-fixes.txt",
            "easylist" to "https://easylist.to/easylist/easylist.txt",
            "easyprivacy" to "https://easylist.to/easylist/easyprivacy.txt",
            "peter-lowe" to "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
        )
    }
}
