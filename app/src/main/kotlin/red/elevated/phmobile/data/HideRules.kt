package red.elevated.phmobile.data

import android.content.Context
import androidx.paging.PagingData
import androidx.paging.filter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Short
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.parser.VideoItemParser
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Something whose videos the user does not want to see. */
@Serializable
data class HideRule(
    val kind: Kind,
    /** As the user typed it: a word or phrase, a tag, or a name. */
    val text: String,
    /** The uploader's page (`/channels/…`), when the rule came from one of their videos. Names can change or occur twice. */
    val path: String? = null,
) {
    @Serializable
    enum class Kind { WORD, TAG, UPLOADER }
}

/** The kinds of uploaders whose videos can be left out as a whole. */
@Serializable
enum class UploaderKind {
    /** Models and members with the site's tick. */
    VERIFIED_AMATEUR,
    /** Models and members without it. */
    AMATEUR, PORNSTAR, CHANNEL;

    companion object {
        /** All four would leave nothing. */
        const val MAX_HIDDEN = 3

        /** What a list says about the uploader: the address of the page, and the tick. Null when it says nothing. */
        fun of(uploader: UploaderRef?): UploaderKind? = when (uploader?.type) {
            UploaderType.CHANNEL -> CHANNEL
            UploaderType.PORNSTAR -> PORNSTAR
            UploaderType.MODEL, UploaderType.USER -> if (uploader.verified) VERIFIED_AMATEUR else AMATEUR
            UploaderType.UNKNOWN, null -> null
        }
    }
}

@Serializable
data class HideState(
    /** Whether [rules] count. */
    val on: Boolean = true,
    val rules: List<HideRule> = emptyList(),
    /** Leaves out videos that were watched already, whatever [on] says. */
    val watched: Boolean = false,
    /** Leaves out everything from these kinds of uploaders, whatever [on] says. At most [UploaderKind.MAX_HIDDEN]. */
    val kinds: Set<UploaderKind> = emptySet(),
) {
    val mayHideMoreKinds: Boolean get() = kinds.size < UploaderKind.MAX_HIDDEN

    /** A file can name more [kinds] than the app allows: the ones over the limit don't count. */
    internal fun limited(): HideState = if (kinds.size <= UploaderKind.MAX_HIDDEN) this else copy(kinds = kinds.take(UploaderKind.MAX_HIDDEN).toSet())
}

/**
 * [HideRule]s made ready for lists: every page of every list goes through [hides], so the rules are prepared once and a
 * video only costs a few text searches.
 */
class HideMatcher(
    state: HideState,
    private val seen: (viewKey: String) -> Boolean = { false },
    private val tagsOf: (viewKey: String) -> Collection<String>? = { null },
) {
    private val watched = state.watched
    private val kinds = state.limited().kinds
    private val words = needles(state, HideRule.Kind.WORD)
    private val tags = needles(state, HideRule.Kind.TAG)
    private val paths: Set<String>
    private val names: Set<String>

    init {
        val uploaders = if (state.on) state.rules.filter { it.kind == HideRule.Kind.UPLOADER } else emptyList()
        paths = uploaders.mapNotNullTo(HashSet()) { it.path }
        names = uploaders.filter { it.path == null }.mapNotNullTo(HashSet()) { plain(it.text).trim().ifEmpty { null } }
    }

    val isEmpty: Boolean = !watched && kinds.isEmpty() && words.isEmpty() && tags.isEmpty() && paths.isEmpty() && names.isEmpty()

    fun hides(video: VideoSummary): Boolean {
        if (isEmpty) return false
        if (watched && (video.watched || seen(video.viewKey))) return true
        if (hidesKind(video.uploader) || video.uploader?.let(::named) == true) return true
        if (words.isEmpty() && tags.isEmpty()) return false
        val title = plain(video.title)
        if (words.any { it in title }) return true
        if (tags.isEmpty()) return false
        val known = tagsOf(video.viewKey) ?: return tags.any { it in title }
        return known.any { tag -> plain(tag).let { t -> tags.any { it in t } } }
    }

    /** Whether some kind of uploader is hidden at all. */
    val hidesAnyKind: Boolean get() = kinds.isNotEmpty()

    /** Whether everything from this kind of uploader is hidden. Never when the kind is not known. */
    fun hidesKind(uploader: UploaderRef?): Boolean = kinds.isNotEmpty() && UploaderKind.of(uploader) in kinds

    /** Somebody in the community. Members who only write there are no amateurs because of it: for them just their own rule counts. */
    fun hidesPerson(who: UploaderRef): Boolean = named(who) || who.type != UploaderType.USER && hidesKind(who)

    /** Whether there is a rule for exactly this uploader. */
    private fun named(uploader: UploaderRef): Boolean {
        val path = uploader.path
        if (path != null && path in paths) return true
        if (names.isEmpty()) return false
        // The page's address has the name as well, without its spelling: "/model/sweet-fox".
        return plain(uploader.name).trim() in names || (path != null && plain(path.substringAfterLast('/')).trim() in names)
    }

    companion object {
        private val MARKS = Regex("\\p{M}+")
        private val GAPS = Regex("[^\\p{L}\\p{N}]+")
        /** Scripts that put no spaces between words, where a "whole word" can't be seen. */
        private val NO_SPACES = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}\\p{IsThai}\\p{IsLao}\\p{IsKhmer}\\p{IsMyanmar}]")

        /** Small letters without accents, one space between words and at both ends: " snow white 2 ". */
        fun plain(text: String): String {
            // Most titles are plain ASCII: nothing to take apart there.
            val base = if (text.all { it.code < 128 }) text else Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "")
            return " " + base.lowercase(Locale.ROOT).replace(GAPS, " ").trim() + " "
        }

        /** What to look for in [plain] text. The spaces make it whole words; "snow*" leaves the end open. */
        fun needle(rule: String): String? {
            val word = plain(rule).trim().ifEmpty { return null }
            return when {
                NO_SPACES.containsMatchIn(word) -> word
                rule.trimEnd().endsWith('*') -> " $word"
                else -> " $word "
            }
        }

        private fun needles(state: HideState, kind: HideRule.Kind): List<String> =
            if (state.on) state.rules.filter { it.kind == kind }.mapNotNull { needle(it.text) }.distinct() else emptyList()
    }
}

/**
 * Videos the user does not want to see, by a word in the title, a tag, the uploader or the kind of uploader. Lists leave them out on the phone;
 * the site is not told. One set of rules for the whole app, in `hide-rules/` of its private storage.
 *
 * The site's lists don't carry tags. As long as there is a rule for a tag, the app remembers the tags of the videos that
 * are opened ([learnTags]) and otherwise looks for the tag in the title.
 */
class HideRules(filesDir: File) {
    private val dir = File(filesDir, "hide-rules")
    private val rulesFile = File(dir, "rules.json")
    private val tagsFile = File(dir, "tags.json")
    private val json = Json { ignoreUnknownKeys = true }
    /** Files are written one after another, off the main thread. */
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "hide-rules").apply { isDaemon = true } }

    private val _state = MutableStateFlow(read(rulesFile, HideState.serializer())?.limited() ?: HideState())
    val state: StateFlow<HideState> = _state.asStateFlow()

    /** Tags of opened videos, the oldest first. Only filled while there is a rule for a tag. */
    private val tags: LinkedHashMap<String, List<String>> = LinkedHashMap(if (hasTagRule()) read(tagsFile, Tags.serializer())?.videos.orEmpty() else emptyMap())

    private val _matcher = MutableStateFlow(matcher())
    val matcher: StateFlow<HideMatcher> = _matcher.asStateFlow()

    fun hides(video: VideoSummary): Boolean = matcher.value.hides(video)

    /**
     * Ends a list after [MAX_HIDDEN_PAGES] pages in a row of which nothing is left. Such a page fills no screen, so the
     * list would else ask the site for one page after another, without end.
     */
    fun patient(fetch: suspend (page: Int) -> Page<VideoSummary>): suspend (page: Int) -> Page<VideoSummary> {
        val hidden = ConcurrentHashMap.newKeySet<Int>()
        return { page ->
            val p = fetch(page)
            val m = matcher.value
            if (p.items.isNotEmpty() && p.items.all(m::hides)) hidden.add(page) else hidden.remove(page)
            if ((page downTo 1).takeWhile { it in hidden }.size >= MAX_HIDDEN_PAGES) p.copy(nextPage = null) else p
        }
    }

    fun filter(videos: List<VideoSummary>): List<VideoSummary> = matcher.value.let { m -> if (m.isEmpty) videos else videos.filterNot(m::hides) }

    fun filter(page: Page<VideoSummary>): Page<VideoSummary> = filter(page.items).let { left ->
        if (left.size == page.items.size) page else page.copy(items = left, filtered = page.filtered + page.items.size - left.size)
    }

    /** The new rule, or null when there is nothing in [text] to look for or the rule exists already. */
    fun add(kind: HideRule.Kind, text: String, path: String? = null): HideRule? {
        val rule = HideRule(kind, text.trim().take(MAX_LENGTH), path)
        if (HideMatcher.needle(rule.text) == null && path == null) return null
        if (state.value.rules.any { same(it, rule) }) return null
        change(state.value.copy(on = true, rules = listOf(rule) + state.value.rules))
        return rule
    }

    /** Hides everything from the uploader of a video. */
    fun add(uploader: UploaderRef): HideRule? = add(HideRule.Kind.UPLOADER, uploader.name, uploader.path)

    fun remove(rule: HideRule) = change(state.value.copy(rules = state.value.rules - rule))

    /** Undo of [remove]: back to its place in the list. */
    fun restore(rule: HideRule, index: Int) {
        val rules = state.value.rules
        if (rule !in rules) change(state.value.copy(rules = rules.toMutableList().apply { add(index.coerceIn(0, size), rule) }))
    }

    fun setOn(on: Boolean) = change(state.value.copy(on = on))

    fun setWatched(hide: Boolean) = change(state.value.copy(watched = hide))

    /** Hides or shows everything from a [kind] of uploader. One more than [UploaderKind.MAX_HIDDEN] changes nothing. */
    fun setKind(kind: UploaderKind, hide: Boolean) {
        val now = state.value
        if (hide == (kind in now.kinds) || hide && !now.mayHideMoreKinds) return
        change(now.copy(kinds = if (hide) now.kinds + kind else now.kinds - kind))
    }

    /** Whether the phone's own history says a video was watched to its end. Set once at the start. */
    @Volatile var seen: (viewKey: String) -> Boolean = { false }

    /** Call when a video page is opened; does nothing while no rule asks for tags. */
    fun learnTags(viewKey: String, all: List<String>) {
        if (!hasTagRule() || all.isEmpty()) return
        val now = synchronized(tags) {
            if (tags[viewKey] == all) return
            tags.remove(viewKey)
            tags[viewKey] = all
            while (tags.size > MAX_VIDEOS) tags.remove(tags.keys.first())
            LinkedHashMap(tags)
        }
        _matcher.value = matcher()
        write(tagsFile, Tags.serializer(), Tags(now))
    }

    fun exportJson(): String = json.encodeToString(HideState.serializer(), state.value)

    /** Adds the rules of a backup to the ones there are. Its kinds of uploaders replace the ones there are, if it has any. */
    fun importJson(text: String) {
        val saved = json.decodeFromString(HideState.serializer(), text).limited()
        val rules = state.value.rules
        change(HideState(saved.on, rules + saved.rules.filter { new -> rules.none { same(it, new) } }, saved.watched, saved.kinds.ifEmpty { state.value.kinds }))
    }

    fun wipe() = change(HideState())

    private fun same(a: HideRule, b: HideRule) = a.kind == b.kind &&
        if (a.path != null || b.path != null) a.path == b.path else HideMatcher.needle(a.text) == HideMatcher.needle(b.text)

    private fun hasTagRule() = state.value.rules.any { it.kind == HideRule.Kind.TAG }

    private fun change(next: HideState) {
        _state.value = next
        if (!hasTagRule()) {
            synchronized(tags) { tags.clear() }
            writer.execute { tagsFile.delete() }
        }
        _matcher.value = matcher()
        write(rulesFile, HideState.serializer(), next)
    }

    private fun matcher() = HideMatcher(state.value, { key -> seen(key) }) { key -> synchronized(tags) { tags[key] } }

    private fun <T> read(file: File, type: kotlinx.serialization.KSerializer<T>): T? =
        if (file.exists()) runCatching { json.decodeFromString(type, file.readText()) }.getOrNull() else null

    private fun <T> write(file: File, type: kotlinx.serialization.KSerializer<T>, value: T) = writer.execute {
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, file.name + ".tmp")
            tmp.writeText(json.encodeToString(type, value))
            tmp.renameTo(file)
        }.onFailure { AppLog.w("hide", "not saved", it) }
    }

    /** For tests: waits until everything is written. */
    internal fun flush() { writer.submit {}.get() }

    @Serializable
    private data class Tags(val videos: Map<String, List<String>> = emptyMap())

    companion object {
        private const val MAX_LENGTH = 60
        private const val MAX_VIDEOS = 1000
        /** Pages (and batches of Shorts) in a row that may be hidden as a whole before a list ends. */
        const val MAX_HIDDEN_PAGES = 10

        @Volatile private var shared: HideRules? = null
        internal fun shared(context: Context): HideRules =
            shared ?: synchronized(this) { shared ?: HideRules(context.applicationContext.filesDir).also { shared = it } }
    }
}

/** Who made a Short, as the lists of videos say it. */
fun Short.uploader(): UploaderRef? = uploaderName?.let { UploaderRef(it, uploaderPath, VideoItemParser.uploaderType(uploaderPath), uploaderVerified) }

/** The one instance of the app. */
val Context.hideRules: HideRules get() = HideRules.shared(this)

/** Leaves hidden videos out of a running list. Put it behind `cachedIn`: then a new rule, and its Undo, show at once without loading again. */
fun Flow<PagingData<VideoSummary>>.hiding(rules: HideRules): Flow<PagingData<VideoSummary>> =
    combine(rules.matcher) { data, m -> if (m.isEmpty) data else data.filter { !m.hides(it) } }
