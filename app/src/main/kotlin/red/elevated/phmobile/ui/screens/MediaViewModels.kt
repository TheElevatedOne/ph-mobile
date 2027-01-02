package red.elevated.phmobile.ui.screens

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import red.elevated.phmobile.R
import red.elevated.phmobile.data.HideRules
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.data.sitePager
import red.elevated.phmobile.data.uploader
import red.elevated.phmobile.extractor.model.Album
import red.elevated.phmobile.extractor.model.AlbumSort
import red.elevated.phmobile.extractor.model.AlbumSummary
import red.elevated.phmobile.extractor.model.GifDetail
import red.elevated.phmobile.extractor.model.GifSearchSort
import red.elevated.phmobile.extractor.model.GifSort
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.PhotoSegment
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.Short
import red.elevated.phmobile.extractor.model.ShortTag
import red.elevated.phmobile.extractor.model.shortSearchTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** GIF and album grids: one cached pager per (sort, period, query, kinds of albums, verified only). */
class MediaListViewModel(app: Application) : SiteViewModel(app) {
    private val gifFlows = HashMap<String, Flow<PagingData<GifSummary>>>()
    private val albumFlows = HashMap<String, Flow<PagingData<AlbumSummary>>>()
    private var favPhotos: Flow<PagingData<PhotoSummary>>? = null
    private var favGifs: Flow<PagingData<GifSummary>>? = null

    fun gifs(sort: GifSort, period: Period): Flow<PagingData<GifSummary>> = gifFlows.getOrPut("$sort|$period") {
        sitePager(c::report) { page -> c.api.gifs(sort, page, period) }.cachedIn(viewModelScope)
    }

    fun searchGifs(query: String, sort: GifSearchSort, period: Period): Flow<PagingData<GifSummary>> = gifFlows.getOrPut("search|$sort|$period|$query") {
        sitePager(c::report) { page -> c.api.searchGifs(query, page, sort, period) }.cachedIn(viewModelScope)
    }

    fun albums(sort: AlbumSort, query: String?, kinds: Set<PhotoSegment>, verified: Boolean): Flow<PagingData<AlbumSummary>> =
        albumFlows.getOrPut("$sort|${kinds.sorted()}|$verified|${query.orEmpty()}") {
            sitePager(c::report) { page -> c.api.albums(query, sort, page, kinds, verified) }.cachedIn(viewModelScope)
        }

    private val _albumTags = MutableStateFlow(emptyList<String>())
    /** The site's own tags for albums, suggested in the search field. */
    val albumTags: StateFlow<List<String>> = _albumTags.asStateFlow()
    private var tagsJob: Job? = null

    /** Called when the search field is opened: by then a list has brought the tags along, so the site is hardly ever asked for them. */
    fun loadAlbumTags() {
        if (_albumTags.value.isNotEmpty() || tagsJob?.isActive == true) return
        tagsJob = viewModelScope.launch { _albumTags.value = runCatching { withContext(Dispatchers.IO) { c.api.albumTags() } }.getOrDefault(emptyList()) }
    }

    fun favouritePhotos(username: String): Flow<PagingData<PhotoSummary>> = favPhotos
        ?: sitePager(c::report) { page -> c.api.favouritePhotos(username, page) }.cachedIn(viewModelScope).also { favPhotos = it }

    fun favouriteGifs(username: String): Flow<PagingData<GifSummary>> = favGifs
        ?: sitePager(c::report) { page -> c.api.favouriteGifs(username, page) }.cachedIn(viewModelScope).also { favGifs = it }
}

/** A page about one thing of the site: load once, then like / dislike / favourite against the site. */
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
            _state.value = runCatching { withContext(Dispatchers.IO) { fetch(id) } }.fold({ LoadState(it) }, {
                if (it is kotlinx.coroutines.CancellationException) throw it // the next one is loading already
                c.report(it); LoadState(error = it)
            })
        }
    }

    protected fun act(@StringRes okMessage: Int?, block: suspend (T) -> T?) {
        val current = _state.value.data ?: return
        if (!c.mayChange()) return
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { block(current) } }
                .onSuccess { updated ->
                    if (updated != null) _state.value = LoadState(updated)
                    okMessage?.let { c.playback.message(context.getString(it)) }
                }
                .onFailure { c.report(it); c.playback.message(context.errorText(it)) }
        }
    }

    protected fun voted(like: Boolean) { _vote.value = if (like) 1 else 0 }
}

class GifViewModel(app: Application) : MediaDetailViewModel<GifDetail>(app) {
    override suspend fun fetch(id: Long) = c.api.gif(id)

    fun rate(like: Boolean) = act(if (like) R.string.common_liked_done else R.string.common_disliked_done) { g ->
        val r = c.api.rateGif(g, like)
        voted(like)
        g.copy(likes = r.likes ?: g.likes, dislikes = r.dislikes ?: g.dislikes)
    }

    fun toggleFavourite() = act(null) { g ->
        val now = c.api.setGifFavourite(g, !g.isFavourite)
        c.playback.message(context.getString(if (now) R.string.gifs_favorite_added else R.string.gifs_favorite_removed))
        g.copy(isFavourite = now)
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
        /** How many Shorts the site counts for [tag]. */
        val total: Int? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var offset: Int? = null
    private var seed: Long? = null
    private var job: Job? = null

    /** Shorts to show first (a link, or an uploader's Shorts), by key; then the feed, if [thenFeed]. */
    private val queue = ArrayDeque<String>()
    private var thenFeed = true
    private var started = false
    /** Batches in a row that brought nothing new. */
    private var emptyBatches = 0
    /** Shorts of the feed from a kind of uploader the user hides, by key, and the batches in a row with nothing else. */
    private val hidden = HashSet<String>()
    private var hiddenBatches = 0

    fun start(keys: List<String> = emptyList(), feed: Boolean = true) {
        if (started) return
        started = true
        queue.addAll(keys)
        thenFeed = feed
        loadMore()
        // Shorts that were opened by a link, or on the page of their uploader, stay.
        if (keys.isEmpty() && feed) viewModelScope.launch {
            context.hideRules.state.map { it.kinds }.distinctUntilChanged().drop(1).collect { showTag(_state.value.tag) }
        }
    }

    /**
     * The Shorts API has no text search, only feeds by category and by tag: what the text can mean in this part of
     * the site ([shortSearchTags]) is tried in turn until the site knows one.
     */
    fun search(text: String) {
        val tags = shortSearchTags(c.api.segment, text)
        if (tags.isEmpty()) showTag(null) else showTag(tags.first(), tags.drop(1))
    }

    /** Other meanings of the searched text, for when the site does not know the one being loaded. */
    private var others: List<ShortTag> = emptyList()

    fun showTag(tag: ShortTag?, otherwise: List<ShortTag> = emptyList()) {
        job?.cancel()
        queue.clear()
        thenFeed = true
        emptyBatches = 0
        hidden.clear()
        hiddenBatches = 0
        others = otherwise
        // Every feed has a seed of its own.
        seed = null
        offset = if (tag == null) null else 0
        _state.value = State(tag = tag)
        loadMore()
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.end) return
        _state.value = s.copy(loading = true, error = null)
        if (queue.isNotEmpty()) { loadQueued(); return }
        job = viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (s.tag == null) c.api.shorts(offset, seed) else c.api.shortsByTag(s.tag, offset ?: 0, seed)
                }
            }.onSuccess { p ->
                // A tag the site does not know answers 404, or "totalCount": 0 with a batch of unrelated Shorts.
                if (s.tag != null && _state.value.items.isEmpty() && hidden.isEmpty() && (p.items.isEmpty() || p.total == 0)) {
                    val next = others.firstOrNull()
                    _state.value = _state.value.copy(loading = false, end = next == null)
                    if (next != null) showTag(next, others.drop(1))
                    return@onSuccess
                }
                val known = _state.value.items.mapTo(HashSet(hidden)) { it.viewKey }
                // A small feed is padded with other Shorts as well: never more than the site counts for it.
                val room = p.total?.let { (it - known.size).coerceAtLeast(0) }
                val fresh = p.items.filter { it.viewKey !in known && it.streams.isNotEmpty() }.let { if (room != null) it.take(room) else it }
                // The site moves the offset on only with every second batch, so a repeated offset is normal; the feed
                // ends when batches stop bringing anything new.
                emptyBatches = if (fresh.isEmpty()) emptyBatches + 1 else 0
                val rules = context.hideRules.matcher.value
                val shown = fresh.filterNot { rules.hidesKind(it.uploader()) }
                if (shown.size < fresh.size) fresh.mapTo(hidden) { it.viewKey }
                hiddenBatches = if (shown.isNotEmpty()) 0 else if (fresh.isEmpty()) hiddenBatches else hiddenBatches + 1
                val end = p.items.isEmpty() || p.offset == null || emptyBatches >= 3 || hiddenBatches >= HideRules.MAX_HIDDEN_PAGES || (room != null && fresh.size >= room)
                offset = p.offset
                seed = p.seed ?: seed
                _state.value = _state.value.copy(items = _state.value.items + shown, loading = false, end = end, total = p.total)
                if (shown.isEmpty() && !end) loadMore()
            }.onFailure {
                // Another tag was picked meanwhile: its own load is running already.
                if (it is kotlinx.coroutines.CancellationException) throw it
                c.report(it)
                _state.value = _state.value.copy(loading = false, error = it)
            }
        }
    }

    /** The next few Shorts of [queue]; ones that are gone are skipped. */
    private fun loadQueued() {
        job = viewModelScope.launch {
            val batch = List(minOf(3, queue.size)) { queue.removeFirst() }
            var failure: Throwable? = null
            for (key in batch) {
                runCatching { withContext(Dispatchers.IO) { c.api.short(key) } }
                    .onSuccess { sh ->
                        if (sh.streams.isNotEmpty() && _state.value.items.none { it.viewKey == sh.viewKey }) _state.value = _state.value.copy(items = _state.value.items + sh)
                    }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        c.report(it)
                        if (it !is red.elevated.phmobile.extractor.ExtractorException.NotFound) failure = it
                    }
            }
            val nothing = _state.value.items.isEmpty()
            // Nothing to show yet because of an error: say so, and let "Retry" ask for the same Shorts again.
            if (nothing && failure != null) queue.addAll(0, batch)
            _state.value = _state.value.copy(loading = false, error = failure.takeIf { nothing }, end = queue.isEmpty() && !thenFeed)
            if (nothing && failure == null && !_state.value.end) loadMore()
        }
    }

    // ---- Comments of the Short on screen ----
    data class CommentsState(val short: Short, val list: List<red.elevated.phmobile.extractor.model.Comment> = emptyList(), val loading: Boolean = true, val popular: Boolean = true)
    private val _comments = MutableStateFlow<CommentsState?>(null)
    val comments: StateFlow<CommentsState?> = _comments.asStateFlow()
    /** The Short as a video, loaded when something is written: its page has the link comments are posted to. */
    private var commentVideo: red.elevated.phmobile.extractor.model.VideoDetail? = null

    fun openComments(short: Short) { commentVideo = null; loadComments(short, true) }
    fun closeComments() { _comments.value = null }
    fun sortComments(popular: Boolean) { _comments.value?.let { loadComments(it.short, popular, it.list) } }

    private fun loadComments(short: Short, popular: Boolean, shown: List<red.elevated.phmobile.extractor.model.Comment> = emptyList()) {
        _comments.value = CommentsState(short, shown, true, popular)
        write(short) { it.copy(list = c.api.shortComments(short, popular), loading = false) }
    }

    /** Runs [block] off the main thread and applies its result if the same Short's comments are still open. */
    private fun write(short: Short, done: () -> Unit = {}, block: suspend (CommentsState) -> CommentsState) {
        c.userAction {
            val before = _comments.value ?: return@userAction
            runCatching { withContext(Dispatchers.IO) { block(before) } }
                .onSuccess { if (_comments.value?.short?.viewKey == short.viewKey) _comments.value = it; done() }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    if (_comments.value?.short?.viewKey == short.viewKey) _comments.value = _comments.value?.copy(loading = false)
                    c.report(e); c.playback.message(context.errorText(e))
                }
        }
    }

    fun postComment(text: String, replyTo: red.elevated.phmobile.extractor.model.Comment?, done: () -> Unit) {
        val short = _comments.value?.short ?: return
        if (!c.mayChange()) return
        write(short, done) { s ->
            val video = commentVideo ?: c.api.video(short.viewKey).also { commentVideo = it }
            val posted = c.api.postComment(video, text.trim(), replyTo)
            update(short.viewKey) { it.copy(commentCount = (it.commentCount ?: 0) + 1) }
            // A new comment goes on top, a reply right under the comment it answers.
            val now = _comments.value ?: s
            val at = if (replyTo == null) -1 else now.list.indexOfFirst { it === replyTo || (it.id != null && it.id == replyTo.id) }
            now.copy(list = now.list.take(at + 1) + posted + now.list.drop(at + 1))
        }
    }

    fun rateComment(comment: red.elevated.phmobile.extractor.model.Comment, like: Boolean) {
        val s = _comments.value ?: return
        if (!c.mayChange()) return
        val vote = if (like) 1 else 0
        val undo = comment.myVote == vote
        val delta = (if (comment.myVote == 1) -1 else 0) + (if (!undo && like) 1 else 0)
        val updated = comment.copy(myVote = if (undo) null else vote, votes = comment.votes + delta)
        _comments.value = s.copy(list = s.list.map { if (it === comment) updated else it })
        write(s.short) { now -> c.api.rateComment(comment, like); _comments.value ?: now }
    }

    fun deleteComment(comment: red.elevated.phmobile.extractor.model.Comment) {
        val s = _comments.value ?: return
        if (!c.mayChange()) return
        write(s.short) { now ->
            c.api.deleteComment(comment)
            update(s.short.viewKey) { it.copy(commentCount = (it.commentCount ?: 1) - 1) }
            (_comments.value ?: now).let { n -> n.copy(list = n.list.filterNot { it === comment }) }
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
        if (!c.mayChange()) return
        val value = if (like) 1 else 0
        val undo = short.userVote == value
        update(short.viewKey) {
            var likes = it.likes ?: 0
            var dislikes = it.dislikes ?: 0
            if (it.userVote == 1) likes-- else if (it.userVote == 0) dislikes--
            if (!undo) { if (like) likes++ else dislikes++ }
            it.copy(userVote = if (undo) -1 else value, likes = likes.coerceAtLeast(0), dislikes = dislikes.coerceAtLeast(0))
        }
        c.userAction {
            runCatching {
                withContext(Dispatchers.IO) {
                    c.api.rateShort(short, like)
                    // Taking a like back leaves the Short among the liked videos, so it is removed there too.
                    if (short.userVote == 1) c.api.removeLike(short.videoId)
                }
            }
                .onFailure { e -> update(short.viewKey) { short }; c.report(e); c.playback.message(context.errorText(e)) }
        }
    }

    fun toggleSubscribe(short: Short) {
        if (!c.mayChange()) return
        val now = !short.isSubscribed
        // Every Short by the same uploader shows the new state.
        updateAll({ it.uploaderId == short.uploaderId }) { it.copy(isSubscribed = now) }
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { c.api.setShortUploaderSubscribed(short, now) } }
                .onSuccess { c.playback.message(context.getString(if (now) R.string.common_subscribed else R.string.common_unsubscribed)) }
                .onFailure { e -> updateAll({ it.uploaderId == short.uploaderId }) { it.copy(isSubscribed = !now) }; c.report(e); c.playback.message(context.errorText(e)) }
        }
    }

    fun toggleFavourite(short: Short) {
        if (!c.mayChange()) return
        val now = !short.isFavourite
        update(short.viewKey) { it.copy(isFavourite = now) }
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { c.api.setShortFavourite(short, now) } }
                .onSuccess { c.playback.message(context.getString(if (now) R.string.card_favorites_added else R.string.card_favorites_removed)) }
                .onFailure { e -> update(short.viewKey) { it.copy(isFavourite = !now) }; c.report(e); c.playback.message(context.errorText(e)) }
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
        if (_busy.value || ids.isEmpty() || !c.mayChange()) return
        _busy.value = true
        c.appScope.launch(Dispatchers.IO) {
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
            val add = action == PhotoBulk.ADD_FAVOURITES
            val words = context.resources
            c.playback.message(failed?.let {
                words.getQuantityString(if (add) R.plurals.photos_bulk_added_failed else R.plurals.photos_bulk_removed_failed, done, done, ids.size - done, context.errorText(it))
            } ?: words.getQuantityString(if (add) R.plurals.photos_bulk_added else R.plurals.photos_bulk_removed, done, done))
            _busy.value = false
        }
    }
}
