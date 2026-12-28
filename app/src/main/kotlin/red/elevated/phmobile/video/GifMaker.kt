package red.elevated.phmobile.video

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.extractor.ClipsApi
import red.elevated.phmobile.extractor.model.GifSource
import red.elevated.phmobile.extractor.model.MadeGif
import kotlin.coroutines.CoroutineContext

/** What the clip maker makes of one video: a clip or a GIF, each with a part of its own. */
class ClipMakers(val clip: ClipMaker, val gif: GifMaker) {
    fun leave() { clip.leave(); gif.leave() }
}

/**
 * Makes a GIF of a video with the site's own maker: a part of whole seconds, a title and tags. Other than a clip a GIF has
 * no draft. It is public the moment it is made, so the editor asks before [make]. Like [ClipMaker] it outlives the editor.
 */
class GifMaker(
    private val api: () -> ClipsApi,
    private val viewKey: String,
    private val positionSeconds: Double,
    title: String,
    /** What the video is tagged with, for the user to choose from. */
    val suggestedTags: List<String>,
    private val scope: CoroutineScope,
    private val io: CoroutineContext = Dispatchers.IO,
    private val onError: (Throwable, unseen: Boolean) -> Unit = { _, _ -> },
    private val onMade: (unseen: Boolean) -> Unit = {},
) {
    enum class Page { PART, DETAILS, DONE }
    enum class Work { LOADING, MAKING, DELETING }

    data class State(
        val title: String,
        val tags: List<String> = emptyList(),
        /** What stands in the field for a tag of the user's own. It counts although it was not added yet. */
        val typed: String = "",
        /** Null until the site has said how long the video is for its maker. */
        val part: ClipPart? = null,
        val page: Page = Page.PART,
        val work: Work? = null,
        val error: Throwable? = null,
        val made: MadeGif? = null,
    ) {
        val titleFits: Boolean get() = title.trim().trimStart('#').trim().length in GifSource.TITLE_LENGTH
        /** What the site gets. */
        val allTags: List<String> get() = clean(typed).let { t -> if (t.isEmpty() || tags.any { it.equals(t, true) }) tags else tags + t }
        val tagsFit: Boolean get() = allTags.size >= GifSource.MIN_TAGS
    }

    private val _state = MutableStateFlow(State(title.trim().take(GifSource.TITLE_LENGTH.last).trim()))
    val state: StateFlow<State> = _state.asStateFlow()

    private var source: GifSource? = null
    private var gone = false

    private fun change(new: (State) -> State) = _state.update { if (it.work == null) new(it) else it }

    /** Opens the site's maker for the video, once. */
    fun load() {
        if (source != null || _state.value.work != null) return
        work(Work.LOADING) {
            val s = withContext(io) { api().gifSource(viewKey) }
            source = s
            val rules = ClipPart.Rules.of(0.0, s.durationSeconds.toDouble(), GifSource.SECONDS, VIEW, 10)
            _state.update { it.copy(part = ClipPart.before(positionSeconds, LENGTH, rules)) }
        }
    }

    fun setPart(part: ClipPart) = change { it.copy(part = part, error = null) }
    fun next() = change { if (it.part != null) it.copy(page = Page.DETAILS, error = null) else it }
    fun back() = change { if (it.page == Page.DETAILS) it.copy(page = Page.PART, error = null) else it }
    fun setTitle(title: String) = change { it.copy(title = title.replace('\n', ' ').take(GifSource.TITLE_LENGTH.last), error = null) }

    /** Adds a tag or takes it away. */
    fun toggleTag(tag: String) {
        val t = clean(tag)
        if (t.isNotEmpty()) change { s -> s.copy(tags = if (s.tags.any { it.equals(t, true) }) s.tags.filterNot { it.equals(t, true) } else s.tags + t, error = null) }
    }
    fun setTyped(tag: String) = change { it.copy(typed = tag, error = null) }
    /** Makes a tag of what stands in the field, and empties it. */
    fun addTyped() = change { it.copy(tags = it.allTags, typed = "") }

    fun make() {
        val s = _state.value
        val from = source ?: return
        val part = s.part ?: return
        if (s.work != null || s.page != Page.DETAILS || !s.titleFits || !s.tagsFit) return
        work(Work.MAKING) {
            val gif = withContext(io) { api().makeGif(from, part.start / 10, part.length / 10, s.title.trim(), s.allTags) }
            _state.update { it.copy(page = Page.DONE, made = gif) }
            onMade(gone)
        }
    }

    /** Takes the GIF off the site again; [done] when it is. */
    fun delete(done: () -> Unit) {
        val gif = _state.value.made ?: return
        if (_state.value.work == null) work(Work.DELETING) {
            withContext(io) { api().deleteGif(gif) }
            _state.update { it.copy(made = null) }
            done()
        }
    }

    /** The editor is closed. What is being made is finished all the same: the site can't be told to stop. */
    fun leave() { gone = true }

    private fun work(what: Work, block: suspend () -> Unit) {
        _state.update { it.copy(work = what, error = null) }
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e) }
                onError(e, gone)
            } finally {
                _state.update { it.copy(work = null) }
            }
        }
    }

    companion object {
        /** How much of the video the timeline shows: a few seconds would be too narrow to take on three minutes. */
        private const val VIEW = 30
        /** How long a GIF is to begin with. */
        private const val LENGTH = 5

        /** The site puts tags together with "|", so that can't be in one. */
        private fun clean(tag: String) = tag.replace(Regex("[|\\s]+"), " ").trim().trimStart('#').trim()
    }
}
