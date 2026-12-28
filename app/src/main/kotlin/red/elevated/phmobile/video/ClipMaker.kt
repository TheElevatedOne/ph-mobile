package red.elevated.phmobile.video

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.extractor.ClipsApi
import red.elevated.phmobile.extractor.model.ClipDraft
import red.elevated.phmobile.extractor.model.ClipShape
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.MyClip
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlin.coroutines.CoroutineContext

/**
 * Makes a clip of a video: the user chooses a part, the site cuts it, then it gets a cover and a title and is published.
 * It lives in [scope], whose thread is the user interface's, and not in the editor: a clip that is being published is
 * finished even when the editor is closed meanwhile.
 *
 * [onError]: something the user has not seen in the editor yet or that the app wants to log. [onPublished]: the clip is public.
 */
class ClipMaker(
    private val api: () -> ClipsApi,
    val source: ClipSource,
    positionSeconds: Double,
    private val scope: CoroutineScope,
    private val io: CoroutineContext = Dispatchers.IO,
    private val onError: (Throwable, unseen: Boolean) -> Unit = { _, _ -> },
    private val onPublished: (unseen: Boolean) -> Unit = {},
) {
    enum class Page { PART, DETAILS, DONE }
    enum class Work { CUTTING, PUBLISHING }

    data class State(
        val part: ClipPart,
        val shape: ClipShape,
        /** Where the upright strip of a wide video is cut out: 0 its left edge, 1 its right edge. */
        val left: Float = 0.5f,
        val page: Page = Page.PART,
        val title: String = "",
        /** The moment whose picture is the cover, in tenths of a second. Null: the site chooses. */
        val cover: Int? = null,
        /** That picture, as the site has made it; null until it has. */
        val coverUrl: String? = null,
        /** What the site is doing. Meanwhile nothing can be changed. */
        val work: Work? = null,
        val error: Throwable? = null,
        /** There is something on the site that goes away again when the user leaves now. */
        val hasDraft: Boolean = false,
    ) {
        val titleFits: Boolean get() = title.trim().length in ClipSource.TITLE_LENGTH
    }

    private val _state = MutableStateFlow(
        State(
            ClipPart.before(positionSeconds, 30, ClipPart.Rules.of(source.earliestStart, source.durationSeconds.toDouble(), SHORTEST..ClipSource.MAX_SECONDS, ClipSource.MAX_SECONDS, 1)),
            if (source.isVertical) ClipShape.PORTRAIT else ClipShape.LANDSCAPE,
        ),
    )
    val state: StateFlow<State> = _state.asStateFlow()

    /** What the site has cut for us, and out of what. */
    private var draft: ClipDraft? = null
    private var cut: Any? = null
    private var coverJob: Job? = null
    /** The editor is closed. */
    private var gone = false

    private fun State.cut(): Any = listOf(part.start, part.end, shape, if (shape == ClipShape.PORTRAIT) this.left else 0f)
    private fun change(new: (State) -> State) = _state.update { if (it.work == null) new(it) else it }

    // ---- the part ----

    fun setPart(part: ClipPart) = change { it.copy(part = part, error = null) }
    fun setShape(shape: ClipShape) = change { it.copy(shape = shape, error = null) }
    fun setLeft(left: Float) = change { it.copy(left = left.coerceIn(0f, 1f)) }

    /** Has the site cut the part, unless it has already, and goes on to cover and title. */
    fun next() {
        val s = _state.value
        if (s.work != null || s.page != Page.PART) return
        if (draft != null && cut == s.cut()) return _state.update { it.copy(page = Page.DETAILS, error = null) }
        work(Work.CUTTING) {
            val d = withContext(io) { api().cutClip(source, s.shape, s.left, s.part.startSeconds, s.part.endSeconds, draft) }
            draft = d
            cut = s.cut()
            if (gone) return@work deleteDraft()
            _state.update {
                it.copy(page = Page.DETAILS, title = it.title.ifBlank { d.suggestedTitle ?: source.title }.take(ClipSource.TITLE_LENGTH.last), cover = null, coverUrl = null, hasDraft = true)
            }
        }
    }

    // ---- cover and title ----

    fun back() = change { if (it.page == Page.DETAILS) it.copy(page = Page.PART, error = null) else it }
    fun setTitle(title: String) = change { it.copy(title = title.replace('\n', ' ').take(ClipSource.TITLE_LENGTH.last), error = null) }

    /** Takes the picture at [time] as the cover. Of several quick choices only the last one matters. */
    fun setCover(time: Int) {
        val d = draft ?: return
        if (_state.value.work != null) return
        change { it.copy(cover = time.coerceIn(it.part.start, it.part.end), coverUrl = null, error = null) }
        if (coverJob?.isActive == true) return // it goes on with the new one
        coverJob = scope.launch {
            try {
                while (true) {
                    val at = _state.value.cover ?: break
                    val url = withContext(io) { api().setClipCover(source, d, at / 10.0) }
                    if (_state.value.cover == at) { _state.update { it.copy(coverUrl = url) }; break }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(cover = null, error = e) }
                onError(e, gone)
            }
        }
    }

    fun publish() {
        val s = _state.value
        val d = draft ?: return
        if (s.work != null || s.page != Page.DETAILS || !s.titleFits) return
        work(Work.PUBLISHING) {
            coverJob?.join()
            withContext(io) { api().publishClip(source, d, s.title.trim()) }
            draft = null
            _state.update { it.copy(page = Page.DONE, hasDraft = false) }
            onPublished(gone)
        }
    }

    /** The user is done. A clip that isn't published goes away again; one that is just being published is finished. */
    fun leave() {
        gone = true
        if (_state.value.work == null) deleteDraft()
    }

    private fun deleteDraft() {
        val d = draft ?: return
        draft = null
        _state.update { it.copy(hasDraft = false) }
        val clip = MyClip(VideoSummary(null, "", _state.value.title, null, null, null, null, null), d.id, source.token)
        scope.launch {
            coverJob?.join()
            // Nothing is public of it, so it does no harm if this fails.
            try { withContext(io) { api().deleteClip(clip) } } catch (e: CancellationException) { throw e } catch (e: Exception) { onError(e, false) }
        }
    }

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
                if (gone) deleteDraft()
            } finally {
                _state.update { it.copy(work = null) }
            }
        }
    }

    companion object {
        /** The site names no lower limit. Shorter ones are hardly ever wanted and easily made by accident. */
        const val SHORTEST = 3
    }
}
