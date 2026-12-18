package red.elevated.phmobile.ui.screens

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import red.elevated.phmobile.data.sitePager
import red.elevated.phmobile.ui.components.errorMessage
import red.elevated.phmobile.extractor.model.Album
import red.elevated.phmobile.extractor.model.AlbumSort
import red.elevated.phmobile.extractor.model.AlbumSummary
import red.elevated.phmobile.extractor.model.GifDetail
import red.elevated.phmobile.extractor.model.GifSort
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.PhotoDetail
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.Short
import red.elevated.phmobile.extractor.model.ShortTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** GIF and album grids: one cached pager per (sort, query). */
class MediaListViewModel(app: Application) : SiteViewModel(app) {
    private val gifFlows = HashMap<String, Flow<PagingData<GifSummary>>>()
    private val albumFlows = HashMap<String, Flow<PagingData<AlbumSummary>>>()
    private var favPhotos: Flow<PagingData<PhotoSummary>>? = null

    fun gifs(sort: GifSort, query: String?): Flow<PagingData<GifSummary>> = gifFlows.getOrPut("$sort|${query.orEmpty()}") {
        sitePager(c::report) { page -> if (query.isNullOrBlank()) c.api.gifs(sort, page) else c.api.searchGifs(query, page) }.cachedIn(viewModelScope)
    }

    fun albums(sort: AlbumSort, query: String?): Flow<PagingData<AlbumSummary>> = albumFlows.getOrPut("$sort|${query.orEmpty()}") {
        sitePager(c::report) { page -> c.api.albums(query, sort, page) }.cachedIn(viewModelScope)
    }

    fun favouritePhotos(username: String): Flow<PagingData<PhotoSummary>> = favPhotos
        ?: sitePager(c::report) { page -> c.api.favouritePhotos(username, page) }.cachedIn(viewModelScope).also { favPhotos = it }
}

/** Shared by the GIF and photo pages: load once, then like / dislike / favourite against the site. */
abstract class MediaDetailViewModel<T>(app: Application) : SiteViewModel(app) {
    protected val _state = MutableStateFlow(LoadState<T>(loading = true))
    val state: StateFlow<LoadState<T>> = _state.asStateFlow()
    /** 1 liked, 0 disliked, null not rated in this session (the pages don't say how the user voted). */
    private val _vote = MutableStateFlow<Int?>(null)
    val vote: StateFlow<Int?> = _vote.asStateFlow()
    private var loadedId: Long? = null
    private var job: Job? = null

    protected abstract suspend fun fetch(id: Long): T

    fun load(id: Long, force: Boolean = false) {
        if (!force && loadedId == id) return
        loadedId = id
        _vote.value = null
        job?.cancel()
        _state.value = LoadState(loading = true)
        job = viewModelScope.launch {
            _state.value = runCatching { withContext(Dispatchers.IO) { fetch(id) } }
                .fold({ LoadState(it) }, { c.report(it); LoadState(error = it) })
        }
    }

    protected fun act(okMessage: String?, block: suspend (T) -> T?) {
        val current = _state.value.data ?: return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { block(current) } }
                .onSuccess { updated ->
                    if (updated != null) _state.value = LoadState(updated)
                    okMessage?.let(c.playback::message)
                }
                .onFailure { c.report(it); c.playback.message(errorMessage(it)) }
        }
    }

    protected fun voted(like: Boolean) { _vote.value = if (like) 1 else 0 }
}

class GifViewModel(app: Application) : MediaDetailViewModel<GifDetail>(app) {
    override suspend fun fetch(id: Long) = c.api.gif(id)

    fun rate(like: Boolean) = act(if (like) "Liked" else "Disliked") { g ->
        val r = c.api.rateGif(g, like)
        voted(like)
        g.copy(likes = r.likes ?: g.likes, dislikes = r.dislikes ?: g.dislikes)
    }

    fun toggleFavourite() = act(null) { g ->
        val now = c.api.setGifFavourite(g, !g.isFavourite)
        c.playback.message(if (now) "Added to favorite GIFs" else "Removed from favorite GIFs")
        g.copy(isFavourite = now)
    }
}

class PhotoViewModel(app: Application) : MediaDetailViewModel<PhotoDetail>(app) {
    override suspend fun fetch(id: Long) = c.api.photo(id)

    fun rate(like: Boolean) = act(if (like) "Liked" else "Disliked") { p ->
        val r = c.api.ratePhoto(p, like)
        voted(like)
        p.copy(likes = r.likes ?: p.likes, dislikes = r.dislikes ?: p.dislikes)
    }

    fun toggleFavourite() = act(null) { p ->
        val now = c.api.setPhotoFavourite(p, !p.isFavourite)
        c.playback.message(if (now) "Added to favorite photos" else "Removed from favorite photos")
        p.copy(isFavourite = now)
    }
}

class AlbumViewModel(app: Application) : SiteViewModel(app) {
    private val _header = MutableStateFlow(LoadState<Album>(loading = true))
    val header: StateFlow<LoadState<Album>> = _header.asStateFlow()
    private var flow: Flow<PagingData<PhotoSummary>>? = null

    fun photos(id: Long): Flow<PagingData<PhotoSummary>> = flow ?: sitePager({ c.report(it); _header.value = LoadState(error = it) }) { page ->
        c.api.album(id, page).also { if (page == 1) _header.value = LoadState(it) }.photos
    }.cachedIn(viewModelScope).also { flow = it }
}

/**
 * The Shorts feed: the main feed, or one tag's feed after a tag pill is tapped. Batches are appended as
 * the user nears the end; likes and favourites are applied in the list at once and sent to the site.
 */
class ShortsViewModel(app: Application) : SiteViewModel(app) {
    data class State(
        val items: List<Short> = emptyList(),
        val tag: ShortTag? = null,
        val loading: Boolean = false,
        val error: Throwable? = null,
        val end: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var offset: Int? = null
    private var seed: Long? = null
    private var job: Job? = null

    init { loadMore() }

    /**
     * The Shorts API has no text search, only tag feeds: the text becomes a slug ("Big Dick" → big-dick), tried as a
     * tag first and, when that feed is empty, as a category.
     */
    fun search(text: String) {
        val slug = text.trim().lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (slug.isEmpty()) { showTag(null); return }
        triedCategory = false
        showTag(ShortTag(text.trim(), slug, "tag"))
    }

    private var triedCategory = true

    fun showTag(tag: ShortTag?) {
        job?.cancel()
        offset = if (tag == null) null else 0
        _state.value = State(tag = tag)
        loadMore()
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.end) return
        _state.value = s.copy(loading = true, error = null)
        job = viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (s.tag == null) c.api.shorts(offset, seed) else c.api.shortsByTag(s.tag, offset ?: 0, seed)
                }
            }.onSuccess { p ->
                if (p.items.isEmpty() && _state.value.items.isEmpty() && s.tag?.type == "tag" && !triedCategory) {
                    triedCategory = true
                    _state.value = _state.value.copy(loading = false)
                    showTag(s.tag.copy(type = "category"))
                    return@onSuccess
                }
                val known = _state.value.items.map { it.viewKey }.toHashSet()
                val fresh = p.items.filter { it.viewKey !in known && it.streams.isNotEmpty() }
                // A batch that adds nothing, or an offset that doesn't move, is the end of the feed.
                val end = fresh.isEmpty() || p.offset == null || p.offset == offset
                offset = p.offset
                seed = p.seed ?: seed
                _state.value = _state.value.copy(items = _state.value.items + fresh, loading = false, end = end)
            }.onFailure {
                c.report(it)
                _state.value = _state.value.copy(loading = false, error = it)
            }
        }
    }

    private fun update(viewKey: String, f: (Short) -> Short) {
        _state.value = _state.value.copy(items = _state.value.items.map { if (it.viewKey == viewKey) f(it) else it })
    }

    private fun updateAll(match: (Short) -> Boolean, f: (Short) -> Short) {
        _state.value = _state.value.copy(items = _state.value.items.map { if (match(it)) f(it) else it })
    }

    /** Like / dislike; tapping the active one again sends the same value, which the site treats as undo. */
    fun rate(short: Short, like: Boolean) {
        val value = if (like) 1 else 0
        val undo = short.userVote == value
        update(short.viewKey) {
            var likes = it.likes ?: 0
            var dislikes = it.dislikes ?: 0
            if (it.userVote == 1) likes-- else if (it.userVote == 0) dislikes--
            if (!undo) { if (like) likes++ else dislikes++ }
            it.copy(userVote = if (undo) -1 else value, likes = likes.coerceAtLeast(0), dislikes = dislikes.coerceAtLeast(0))
        }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { c.api.rateShort(short, like) } }
                .onFailure { e -> update(short.viewKey) { short }; c.report(e); c.playback.message(errorMessage(e)) }
        }
    }

    fun toggleSubscribe(short: Short) {
        val now = !short.isSubscribed
        // Every Short by the same uploader shows the new state.
        updateAll({ it.uploaderId == short.uploaderId }) { it.copy(isSubscribed = now) }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { c.api.setShortUploaderSubscribed(short, now) } }
                .onSuccess { c.playback.message(if (now) "Subscribed" else "Unsubscribed") }
                .onFailure { e -> updateAll({ it.uploaderId == short.uploaderId }) { it.copy(isSubscribed = !now) }; c.report(e); c.playback.message(errorMessage(e)) }
        }
    }

    fun toggleFavourite(short: Short) {
        val now = !short.isFavourite
        update(short.viewKey) { it.copy(isFavourite = now) }
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { c.api.setShortFavourite(short, now) } }
                .onSuccess { c.playback.message(if (now) "Added to Favorites" else "Removed from Favorites") }
                .onFailure { e -> update(short.viewKey) { it.copy(isFavourite = !now) }; c.report(e); c.playback.message(errorMessage(e)) }
        }
    }
}

/**
 * Photo grids: selection actions and full-size images for the one-per-row list. Everything goes to the site one
 * request after another (photo page for its token, then the action), never in parallel.
 */
class PhotoBulkViewModel(app: Application) : SiteViewModel(app) {
    private val _removed = MutableStateFlow(setOf<Long>())
    /** Photos taken off this list (removed from favourites). */
    val removed: StateFlow<Set<Long>> = _removed.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _fullUrls = MutableStateFlow(mapOf<Long, String>())
    val fullUrls: StateFlow<Map<Long, String>> = _fullUrls.asStateFlow()
    private val fullQueue = kotlinx.coroutines.channels.Channel<Long>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    private val asked = HashSet<Long>()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            for (id in fullQueue) {
                runCatching { c.api.photo(id) }.onSuccess { p -> p.imageUrl?.let { _fullUrls.value = _fullUrls.value + (id to it) } }
                    .onFailure { if (it is red.elevated.phmobile.extractor.ExtractorException.RateLimited) kotlinx.coroutines.delay(30_000) }
            }
        }
    }

    fun wantFull(id: Long) { if (asked.add(id)) fullQueue.trySend(id) }

    fun setColumns(n: Int) { viewModelScope.launch { c.settings.setPhotoColumns(n) } }

    fun apply(action: PhotoBulk, ids: List<Long>) {
        if (_busy.value || ids.isEmpty()) return
        _busy.value = true
        viewModelScope.launch(Dispatchers.IO) {
            var done = 0
            var failed: Throwable? = null
            for (id in ids) {
                runCatching {
                    val p = c.api.photo(id)
                    c.api.setPhotoFavourite(p, action == PhotoBulk.ADD_FAVOURITES)
                }.onSuccess {
                    done++
                    if (action == PhotoBulk.REMOVE_FAVOURITES) _removed.value = _removed.value + id
                }.onFailure { failed = it; c.report(it) }
                if (failed is red.elevated.phmobile.extractor.ExtractorException.RateLimited) break
            }
            val verb = if (action == PhotoBulk.ADD_FAVOURITES) "Added $done to favorites" else "Removed $done from favorites"
            c.playback.message(failed?.let { "$verb; ${ids.size - done} failed: ${errorMessage(it)}" } ?: verb)
            _busy.value = false
        }
    }
}
