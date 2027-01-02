package red.elevated.phmobile.ui.screens

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import red.elevated.phmobile.container
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.data.hiding
import red.elevated.phmobile.data.sitePager
import red.elevated.phmobile.data.videoPager
import red.elevated.phmobile.extractor.model.BrowseFilters
import red.elevated.phmobile.extractor.model.BrowseSort
import red.elevated.phmobile.extractor.model.Category
import red.elevated.phmobile.extractor.model.Channel
import red.elevated.phmobile.extractor.model.PerformerFilters
import red.elevated.phmobile.extractor.model.PerformerSort
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.ChannelSummary
import red.elevated.phmobile.extractor.model.ChannelListSort
import red.elevated.phmobile.extractor.model.ChannelSearchSort
import red.elevated.phmobile.extractor.model.ChannelSort
import red.elevated.phmobile.extractor.model.FavouriteSort
import red.elevated.phmobile.extractor.model.Performer
import red.elevated.phmobile.extractor.model.PerformerSearchSort
import red.elevated.phmobile.extractor.model.SearchFilters
import red.elevated.phmobile.extractor.model.Suggestions
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Base: pagers report errors to the container so session expiry anywhere triggers re-login. */
abstract class SiteViewModel(app: Application) : AndroidViewModel(app) {
    protected val c = app.container
    /** For messages, in the language the app has at that moment. */
    protected val context: Context get() = getApplication<Application>()
    /** [own]: a list the user made (favourites, a playlist, …). It is shown whole; others leave out what the user hides. */
    protected fun videos(own: Boolean = false, fetch: suspend (Int) -> red.elevated.phmobile.extractor.model.Page<VideoSummary>): Flow<PagingData<VideoSummary>> {
        val all = videoPager(c.previewAddresses, c::report, if (own) fetch else context.hideRules.patient(fetch)).cachedIn(viewModelScope)
        return if (own) all else all.withoutHidden()
    }

    /**
     * Without the videos the user hides by word, tag, uploader or kind of uploader, and those just marked "Not interested". Behind `cachedIn`,
     * and cached once more: a page that is shown again (Back) gets its list at once and keeps its place only then.
     */
    protected fun Flow<PagingData<VideoSummary>>.withoutHidden() = hiding(context.hideRules)
        .combine(c.notInterested) { data, hidden -> if (hidden.isEmpty()) data else data.filter { it.viewKey !in hidden } }
        .cachedIn(viewModelScope)

    /**
     * A list that is kept on the device once loaded (first pages): shown again when the site can't be reached.
     * [key] names the list; the current site part (Straight / Gay / …) is part of it. [perAccount]: the list
     * depends on who is signed in (recommended, subscriptions), so each account keeps its own copy.
     */
    protected fun savedVideos(key: String, perAccount: Boolean = false, own: Boolean = false, fetch: suspend (Int) -> red.elevated.phmobile.extractor.model.Page<VideoSummary>): Flow<PagingData<VideoSummary>> {
        val ser = red.elevated.phmobile.extractor.model.Page.serializer(VideoSummary.serializer())
        val owner = if (perAccount) "_u" + (c.accounts.active.value ?: "").hashCode().toUInt().toString(16) else ""
        val full = "list_${c.api.segment.name.lowercase()}${owner}_$key"
        return videos(own) { page ->
            try {
                fetch(page).also { if (page <= 5 && !c.privateMode.on.value) withContext(Dispatchers.IO) { c.savedPages.put("${full}_$page", ser, it) } }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is red.elevated.phmobile.extractor.ExtractorException.NotLoggedIn || e is red.elevated.phmobile.extractor.ExtractorException.SessionExpired) throw e
                withContext(Dispatchers.IO) { c.savedPages.peek("${full}_$page", ser) } ?: throw e
            }
        }
    }
}

class HomeViewModel(app: Application) : SiteViewModel(app) {
    private val feeds = HashMap<Any?, Flow<PagingData<VideoSummary>>>()
    /** [period] counts for the orders that have one. */
    fun feed(sort: BrowseSort, period: Period): Flow<PagingData<VideoSummary>> {
        val filters = BrowseFilters(sort = sort, period = if (sort.supportsPeriod) period else Period.ALL)
        return feeds.getOrPut(filters) {
            if (sort == BrowseSort.FEATURED) savedVideos("home") { c.api.home(it) }
            else savedVideos(if (sort.supportsPeriod) "browse_${sort}_$period" else "browse_$sort") { c.api.browse(filters, it) }
        }
    }

    private val _personal = MutableStateFlow<Boolean?>(null)
    /** Whether the site picks this account's recommendations by what it watched; null until it said so. */
    val personal: StateFlow<Boolean?> = _personal.asStateFlow()

    /** Recommendations (`/recommended`). For an account that has them switched off: the site's videos for everybody. */
    fun recommended(newest: Boolean): Flow<PagingData<VideoSummary>> = feeds.getOrPut("recommended_$newest") {
        savedVideos(if (newest) "recommended_new" else "recommended", perAccount = true) { page ->
            if (page > 1 && _personal.value == false) return@savedVideos c.api.browse(BrowseFilters(), page)
            val list = c.api.recommended(page, newest)
            _personal.value = c.api.personalized ?: true
            if (_personal.value == false) c.api.browse(BrowseFilters(), page) else list
        }
    }

    /** Changes the account's setting on the site; [done] runs when the list can be loaded again. */
    fun setPersonal(on: Boolean, done: () -> Unit) {
        if (!c.mayChange()) return
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { c.api.setPersonalizedRecommendations(on) } }
                .onSuccess { _personal.value = on; done() }
                .onFailure { c.report(it); c.playback.message(context.errorText(it)) }
        }
    }

    private val _country = MutableStateFlow<String?>(null)
    /** The country of the list [hottest] shows when none was picked. */
    val country: StateFlow<String?> = _country.asStateFlow()

    /** The hottest videos of a country; empty = where the site sees the phone. */
    fun hottest(country: String): Flow<PagingData<VideoSummary>> = feeds.getOrPut("hottest_$country") {
        savedVideos("hottest_$country") { page -> c.api.hottest(country.ifEmpty { null }, page).also { if (country.isEmpty()) _country.value = it.country }.videos }
    }
}

/** Category / performer / user-list screens: one flow per route. */
class VideoListViewModel(app: Application) : SiteViewModel(app) {
    private var flow: Flow<PagingData<VideoSummary>>? = null
    fun categoryVideos(path: String) = flow ?: savedVideos("cat_$path") { c.api.categoryVideos(path, it) }.also { flow = it }
    fun performerVideos(path: String) = flow ?: savedVideos("perf_$path") { c.api.performerVideos(path, it) }.also { flow = it }
    // Favourites and Watch later keep a local mirror: it backs the list up and is shown when the site
    // can't be reached (rate limit, offline), instead of an error.
    val favouriteSort = MutableStateFlow(FavouriteSort.NEWEST)
    @OptIn(ExperimentalCoroutinesApi::class)
    fun favorites(username: String) = flow ?: favouriteSort.flatMapLatest { sort -> sitePager(c::report) { page -> favorites(username, sort, page) } }
        .cachedIn(viewModelScope).also { flow = it }

    private suspend fun favorites(username: String, sort: FavouriteSort, page: Int): red.elevated.phmobile.extractor.model.Page<VideoSummary> =
        try {
            // Only the site's own order says which ones are the newest, which the copy on the phone goes by.
            c.api.favorites(username, page, sort).also { if (sort == FavouriteSort.NEWEST) c.sync.mirrorFavourites(page, it.items) }
        } catch (e: red.elevated.phmobile.extractor.ExtractorException) {
            val local = c.sync.state.value.favourites
            if (page != 1 || local.isEmpty() || e is red.elevated.phmobile.extractor.ExtractorException.NotLoggedIn) throw e
            red.elevated.phmobile.data.AppLog.w("favorites", "site unavailable, showing local copy", e)
            red.elevated.phmobile.extractor.model.Page(local, 1, null)
        }
    fun liked() = flow ?: videos(own = true) { page ->
        try {
            c.api.likedVideos(page).also { c.sync.mirrorLiked(page, it.items) }
        } catch (e: red.elevated.phmobile.extractor.ExtractorException) {
            val local = c.sync.state.value.liked
            if (page != 1 || local.isEmpty() || e is red.elevated.phmobile.extractor.ExtractorException.NotLoggedIn) throw e
            red.elevated.phmobile.data.AppLog.w("liked", "site unavailable, showing local copy", e)
            red.elevated.phmobile.extractor.model.Page(local, 1, null)
        }
    }.also { flow = it }
    /** The account's watch history on the site, or what of it has [search] in it. */
    fun watched(username: String, search: String) = flow ?: videos(own = true) { c.api.recentlyWatched(username, it, search) }.also { flow = it }
    fun playlist(id: Long) = flow ?: savedVideos("playlist_$id", perAccount = true, own = true) { c.api.playlistVideos(id, it) }.also { flow = it }
    fun watchLater() = flow ?: videos(own = true) {
        try {
            c.api.watchLaterVideos().also { c.sync.mirrorWatchLater(it.items) }
        } catch (e: red.elevated.phmobile.extractor.ExtractorException) {
            val local = c.sync.state.value.watchLater
            if (local.isEmpty() || e is red.elevated.phmobile.extractor.ExtractorException.NotLoggedIn) throw e
            red.elevated.phmobile.data.AppLog.w("watchlater", "site unavailable, showing local copy", e)
            red.elevated.phmobile.extractor.model.Page(local, 1, null)
        }
    }.also { flow = it }
}

data class LoadState<T>(val data: T? = null, val error: Throwable? = null, val loading: Boolean = false)

class BrowseViewModel(app: Application) : SiteViewModel(app) {
    private val _categories = MutableStateFlow(LoadState<List<Category>>(loading = true))
    val categories: StateFlow<LoadState<List<Category>>> = _categories.asStateFlow()
    // Directories change rarely: served from the on-device copy (DirectoryCache) while it is less than a day old.
    val performerFilters = MutableStateFlow(PerformerFilters())
    /** A name to look for in the pornstar directory; blank = the whole directory. */
    val performerSearch = MutableStateFlow("" to PerformerSearchSort.RELEVANCE)
    @OptIn(ExperimentalCoroutinesApi::class)
    val foundPerformers: Flow<PagingData<Performer>> = performerSearch.flatMapLatest { (q, sort) ->
        if (q.isBlank()) flowOf(PagingData.empty())
        else sitePager(c::report) { p -> c.api.searchPerformers(q, sort, p).also { r -> c.avatars.putAll(r.items.map { it.path to it.imageUrl }) } }
    }.cachedIn(viewModelScope)
    val channelSearch = MutableStateFlow("" to ChannelSearchSort.RELEVANCE)
    @OptIn(ExperimentalCoroutinesApi::class)
    val foundChannels: Flow<PagingData<ChannelSummary>> = channelSearch.flatMapLatest { (q, sort) ->
        if (q.isBlank()) flowOf(PagingData.empty())
        else sitePager(c::report) { p -> c.api.searchChannels(q, sort, p).also { r -> c.avatars.putAll(r.items.map { it.path to it.imageUrl }) } }
    }.cachedIn(viewModelScope)
    @OptIn(ExperimentalCoroutinesApi::class)
    val performers: Flow<PagingData<Performer>> = performerFilters.flatMapLatest { f ->
        // Kept for a day: the whole list in one of its orders. Filtered ones and "random" are asked for every time.
        val key = "performers_${f.type}_${f.gender}_${f.sort}_${f.shownPeriod}".lowercase()
            .takeIf { f == PerformerFilters(type = f.type, sort = f.sort, gender = f.gender, period = f.period) && f.sort != PerformerSort.RANDOM }
        sitePager(c::report) { p ->
            val load = suspend { c.api.performers(p, f) }
            (if (key == null) load() else c.directory.get(if (f == PerformerFilters()) "performers_$p" else "${key}_$p", red.elevated.phmobile.extractor.model.Page.serializer(Performer.serializer())) { load() })
                .also { r -> c.avatars.putAll(r.items.map { it.path to it.imageUrl }) }
        }
    }.cachedIn(viewModelScope)
    /** The channel directory's order, and the letter for A–Z. */
    val channelSort = MutableStateFlow(ChannelListSort.POPULAR to 'a')
    @OptIn(ExperimentalCoroutinesApi::class)
    val channels: Flow<PagingData<ChannelSummary>> = channelSort.flatMapLatest { (s, letter) ->
        val key = "channels_${s.param}" + if (s == ChannelListSort.NAME) "_$letter" else ""
        sitePager(c::report) { p ->
            c.directory.get("${key}_$p", red.elevated.phmobile.extractor.model.Page.serializer(ChannelSummary.serializer())) { c.api.channels(p, s, letter) }
                .also { r -> c.avatars.putAll(r.items.map { it.path to it.imageUrl }) }
        }
    }.cachedIn(viewModelScope)

    init { loadCategories() }

    fun loadCategories() {
        _categories.value = LoadState(loading = true)
        viewModelScope.launch {
            _categories.value = runCatching {
                withContext(Dispatchers.IO) {
                    c.directory.get("categories", kotlinx.serialization.builtins.ListSerializer(Category.serializer())) { c.api.categories() }
                }
            }
                .fold({ LoadState(it) }, { c.report(it); LoadState(error = it) })
        }
    }
}

class ChannelViewModel(app: Application) : SiteViewModel(app) {
    private val _header = MutableStateFlow(LoadState<Channel>(loading = true))
    val header: StateFlow<LoadState<Channel>> = _header.asStateFlow()
    private val _sort = MutableStateFlow(ChannelSort.NEWEST)
    val sort: StateFlow<ChannelSort> = _sort.asStateFlow()
    private var path = ""
    /** Pornstar/model page: same header, no sort options. */
    var isPerformer = false
        private set

    @OptIn(ExperimentalCoroutinesApi::class)
    val videos: Flow<PagingData<VideoSummary>> by lazy {
        _sort.flatMapLatest { s ->
            videoPager(c.previewAddresses, c::report) { page ->
                val ch = if (isPerformer) c.api.performer(path, page, s) else c.api.channel(path, s, page)
                if (page == 1) { _header.value = LoadState(ch); c.avatars.put(ch.path, ch.avatarUrl) }
                ch.videos ?: red.elevated.phmobile.extractor.model.Page(emptyList(), page, null)
            }
        }.cachedIn(viewModelScope)
    }

    /** A pornstar's own uploads (`/videos/upload`), for the Uploads tab. */
    val uploads: Flow<PagingData<VideoSummary>> by lazy {
        videoPager(c.previewAddresses, c::report) { page -> c.api.profileUploads(path, page) }.cachedIn(viewModelScope)
    }

    /** Clips cut from a pornstar's videos, for the Clips tab. */
    val clips: Flow<PagingData<VideoSummary>> by lazy {
        videoPager(c.previewAddresses, c::report) { page -> c.api.profileClips(path, page) }.cachedIn(viewModelScope)
    }

    /** What a user watched lately. */
    val watched: Flow<PagingData<VideoSummary>> by lazy {
        videoPager(c.previewAddresses, c::report) { page -> c.api.recentlyWatched(userName(), page) }.cachedIn(viewModelScope)
    }

    /** Public albums of a model or pornstar. */
    val albums: Flow<PagingData<red.elevated.phmobile.extractor.model.AlbumSummary>> by lazy {
        sitePager(c::report) { page -> c.api.profileAlbums(path, page) }.cachedIn(viewModelScope)
    }

    /** A plain user's photos are their favourite photos. */
    val photos: Flow<PagingData<red.elevated.phmobile.extractor.model.PhotoSummary>> by lazy {
        sitePager(c::report) { page -> c.api.favouritePhotos(userName(), page) }.cachedIn(viewModelScope)
    }

    private fun userName() = path.trimEnd('/').substringAfterLast('/').let { java.net.URLDecoder.decode(it, "UTF-8") }

    /** The GIFs tab of a model or pornstar. */
    val gifs: Flow<PagingData<red.elevated.phmobile.extractor.model.GifSummary>> by lazy {
        sitePager(c::report) { page -> c.api.profileGifs(path, page) }.cachedIn(viewModelScope)
    }

    fun init(path: String, performer: Boolean = false) { this.path = path; isPerformer = performer }
    fun setSort(s: ChannelSort) { _sort.value = s }

    fun toggleSubscribe() {
        val ch = _header.value.data ?: return
        c.userAction {
            // Uses the button's own subscribe URLs when the page has them (channels, pornstars, models).
            runCatching { withContext(Dispatchers.IO) { c.api.setSubscribed(ch, !ch.subscribed) } }
                .onSuccess { _header.value = LoadState(ch.copy(subscribed = !ch.subscribed)) }
                .onFailure { c.report(it); _header.value = _header.value.copy(error = it) }
        }
    }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(app: Application) : SiteViewModel(app) {
    val query = MutableStateFlow("")
    private val _submitted = MutableStateFlow<Pair<String, SearchFilters>?>(null)
    val submitted: StateFlow<Pair<String, SearchFilters>?> = _submitted.asStateFlow()
    val filters = MutableStateFlow(SearchFilters())
    /** The signed-in account's searches (each account keeps its own). */
    private val owner get() = red.elevated.phmobile.data.AccountKey.of(c.accounts.active.value)
    val history = c.settings.searchHistory(owner).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val suggestions: StateFlow<Suggestions?> = query.debounce(350).distinctUntilChanged().mapLatest { q ->
        if (q.trim().length < 2) null else runCatching { c.api.suggestions(q.trim()) }.getOrNull()
    }.stateIn(viewModelScope, SharingStarted.Lazily, null)

    /** What the site suggests beside the search that is shown. */
    private val _related = MutableStateFlow(emptyList<String>())
    val related: StateFlow<List<String>> = _related.asStateFlow()

    val results: Flow<PagingData<VideoSummary>> = _submitted.flatMapLatest { s ->
        _related.value = emptyList()
        if (s == null) flowOf(PagingData.empty())
        else videoPager(c.previewAddresses, c::report, context.hideRules.patient { page ->
            c.api.search(s.first, s.second, page).also { r -> if (page == 1) _related.value = r.related.filterNot { it.equals(s.first, ignoreCase = true) } }
        })
    }.cachedIn(viewModelScope).withoutHidden()

    fun submit(q: String = query.value) {
        val text = q.trim().ifEmpty { return }
        query.value = text
        _submitted.value = text to filters.value
        if (!c.privateMode.on.value) viewModelScope.launch { c.settings.addSearch(owner, text) }
    }

    fun applyFilters(f: SearchFilters) {
        filters.value = f
        _submitted.value?.let { _submitted.value = it.first to f }
    }

    fun clearResults() { _submitted.value = null }
    fun removeHistory(q: String) = viewModelScope.launch { c.settings.removeSearch(owner, q) }
    fun clearHistory() = viewModelScope.launch { c.settings.clearSearches(owner) }
}

class PlaylistsViewModel(app: Application) : SiteViewModel(app) {
    private val _state = MutableStateFlow(LoadState<List<red.elevated.phmobile.extractor.model.Playlist>>(loading = true))
    val state: StateFlow<LoadState<List<red.elevated.phmobile.extractor.model.Playlist>>> = _state.asStateFlow()

    fun load() {
        _state.value = LoadState(loading = true)
        viewModelScope.launch {
            _state.value = runCatching {
                withContext(Dispatchers.IO) {
                    val user = c.accounts.active.value ?: c.api.currentUser().username
                    c.api.playlists(user)
                }
            }.fold({ LoadState(it) }, { c.report(it); LoadState(error = it) })
        }
    }

    init { load(); warm() }

    /**
     * Once per app start: fetch Watch later and the first page of Favorites and Liked into the local mirrors,
     * so the Library's playlist covers and those lists are there before they are opened (and offline).
     * One request after another, like everything else that talks to the site.
     */
    private fun warm() {
        if (warmed != null && warmed == c.accounts.active.value) return
        viewModelScope.launch(Dispatchers.IO) {
            // The active account may not be loaded yet on a cold start: ask the site then, and only count the
            // warm-up as done once it actually ran.
            val user = c.accounts.active.value ?: runCatching { c.api.currentUser().username }.getOrNull() ?: return@launch
            if (warmed == user) return@launch
            warmed = user
            runCatching { c.sync.mirrorWatchLater(c.api.watchLaterVideos().items) }.onFailure { red.elevated.phmobile.data.AppLog.w("warm", "watch later", it) }
            runCatching { c.sync.mirrorFavourites(1, c.api.favorites(user, 1).items) }.onFailure { red.elevated.phmobile.data.AppLog.w("warm", "favorites", it) }
            runCatching { c.sync.mirrorLiked(1, c.api.likedVideos(1).items) }.onFailure { red.elevated.phmobile.data.AppLog.w("warm", "liked", it) }
        }
    }

    /** The account whose lists were fetched this app start (each account gets its own warm-up). */
    private companion object { @Volatile var warmed: String? = null }
}
