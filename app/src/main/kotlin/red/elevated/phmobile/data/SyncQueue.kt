package red.elevated.phmobile.data

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** One change made in the app that still has to reach the site. */
@Serializable
data class PendingAction(
    val id: Long,
    val type: Type,
    val video: VideoSummary,
    val playlistId: Long? = null,
    val attempts: Int = 0,
    val lastError: String? = null, // an errorCode(); words in versions before 2.0
    /** The user chose to keep this change in the app only: it stays listed (and applied locally) but is never sent. */
    val localOnly: Boolean = false,
    /** What the playlist is called, for the list of waiting changes. */
    val playlist: String? = null,
    /** Refused too often: it waits until the user tries again or removes it, and holds nothing else up. */
    val failed: Boolean = false,
) {
    /** Still to be sent. */
    val waits: Boolean get() = !localOnly && !failed

    @Serializable
    enum class Type { FAV_ADD, FAV_REMOVE, WATCH_LATER_ADD, WATCH_LATER_REMOVE, LIKE, DISLIKE, UNLIKE, PLAYLIST_ADD, PLAYLIST_REMOVE, SUBSCRIBE, UNSUBSCRIBE }
}

/** Everything the app knows locally, independent of the site's rate limits. Persisted per account. */
@Serializable
data class LocalState(
    /** Local mirror of the favourites list (site backup + local changes), newest first. */
    val favourites: List<VideoSummary> = emptyList(),
    val watchLater: List<VideoSummary> = emptyList(),
    /** Local copy of Liked videos (first pages), newest first: playlist cover and offline fallback. */
    val liked: List<VideoSummary> = emptyList(),
    /** viewKey → true like / false dislike. */
    val votes: Map<String, Boolean> = emptyMap(),
    /** Uploader path → subscribed. */
    val subscriptions: Map<String, Boolean> = emptyMap(),
    val pending: List<PendingAction> = emptyList(),
    /**
     * Sync stopped until the user resumes it: set by the user, or automatically when the site asks for a wait
     * longer than [SyncQueue.AUTO_PAUSE_SECONDS]. Changes keep applying locally and wait in the queue.
     */
    val paused: Boolean = false,
    val pausedReason: String? = null,
    /**
     * Until 2026-12-17 the app asked the site for the opposite favourite state, so favourites made in the app never
     * reached the site. False = this account's local favourites still have to be sent once (see [SyncQueue.mirrorFavourites]).
     */
    val favouritesResent: Boolean = false,
    /** Changes that can't be made any more because the playlist or the video is gone from the site, until the user was told. */
    val gone: List<PendingAction> = emptyList(),
)

/** What the queue's worker is doing. The words for it are in ui/screens/PendingChangesScreen.kt. [queued] = changes not sent yet. */
sealed interface SyncStatus {
    /** [byUser], or the site asked to wait [minutes], or unknown (neither). */
    data class Paused(val byUser: Boolean, val minutes: Int?) : SyncStatus
    data class Syncing(val queued: Int) : SyncStatus
    data class Waiting(val seconds: Long, val queued: Int) : SyncStatus
    data class Offline(val queued: Int) : SyncStatus
    data class SignedOut(val queued: Int) : SyncStatus
    data class SessionExpired(val queued: Int) : SyncStatus
    /** Privacy mode: what was waiting goes on waiting. */
    data class Private(val queued: Int) : SyncStatus
}

/**
 * Offline-first actions: favourites, Watch later, likes, playlist adds/removes and subscriptions change local
 * state at once (the UI reads it), and a background worker replays them on the site one by one.
 *
 * The site rate-limits quickly. A rate limit no longer reaches the user: the worker waits (Retry-After or an
 * increasing back-off) and continues. Network errors retry later; a logged-out session pauses the queue.
 * What the site refuses is tried a few times and then stays in the list with the reason, while the others go on. If the
 * playlist or video no longer exists, the change is dropped and the user is told. Every change can be removed by hand.
 * [SyncWorker] sends what is left when the app was closed too early.
 * When the site wants a wait longer than five minutes, syncing pauses until the user resumes it (Library →
 * pending changes), where single changes can also be kept in the app only.
 */
class SyncQueue(
    private val dir: File,
    private val scope: CoroutineScope,
    private val api: () -> SiteApi,
    private val account: () -> String?,
    /** Privacy mode is on: nothing is taken in and nothing is sent. */
    private val private: () -> Boolean = { false },
    /** Where files are written and the site is asked. */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val mutex = Mutex()
    private val _state = MutableStateFlow(LocalState())
    val state: StateFlow<LocalState> = _state.asStateFlow()

    /** What the worker is doing, null when idle. */
    private val _status = MutableStateFlow<SyncStatus?>(null)
    val status: StateFlow<SyncStatus?> = _status.asStateFlow()

    /** Fresh video pages seen by the app, so the worker can reuse their tokens instead of refetching. */
    private val details = LinkedHashMap<String, Pair<VideoDetail, Long>>()
    @Volatile private var loadedFor: String? = null
    private var worker: Job? = null
    private val wake = MutableStateFlow(0)
    private fun wake() = wake.update { it + 1 }

    /** Whose changes these are; null before the first account was loaded. */
    val owner: String? get() = loadedFor

    private fun file(): File? = account()?.let { File(dir, "local_${it.hashCode().toUInt()}.json") }

    /** (Re)loads the state for the active account; called at start and on account switch. */
    fun load() {
        val f = file()
        loadedFor = account()
        // Video pages carry the signed-in account's tokens: never reuse them for another account.
        synchronized(details) { details.clear() }
        _state.value = f?.takeIf { it.exists() }?.let(::read) ?: LocalState()
        wake()
        start()
    }

    private fun read(f: File): LocalState? = runCatching { json.decodeFromString(LocalState.serializer(), f.readText()) }.getOrElse { e ->
        AppLog.w("sync", "saved changes can't be read", e)
        f.renameTo(File(f.path + ".broken"))
        null
    }

    private suspend fun update(block: (LocalState) -> LocalState) = mutex.withLock {
        if (loadedFor != account()) load()
        val next = block(_state.value)
        _state.value = next
        file()?.let { f ->
            withContext(io) {
                // Written beside the old one first: the app may be closed at any moment.
                val fresh = File(f.path + ".new")
                runCatching { fresh.writeText(json.encodeToString(LocalState.serializer(), next)); check(fresh.renameTo(f)) { "rename" } }
                    .onFailure { AppLog.w("sync", "waiting changes not saved", it) }
            }
        }
    }

    /** Forgets the lists and waiting changes of all accounts. */
    suspend fun wipeAll() = mutex.withLock {
        worker?.cancel()
        _state.value = LocalState()
        withContext(io) { dir.listFiles { f -> f.name.startsWith("local_") }?.forEach { it.delete() } }
    }

    fun remember(detail: VideoDetail) = synchronized(details) {
        details[detail.viewKey] = detail to System.currentTimeMillis()
        while (details.size > 30) details.remove(details.keys.first())
    }

    // ---- local reads ----

    fun isFavourite(viewKey: String, site: Boolean): Boolean {
        val s = _state.value
        s.pending.lastOrNull { it.video.viewKey == viewKey && (it.type == PendingAction.Type.FAV_ADD || it.type == PendingAction.Type.FAV_REMOVE) }
            ?.let { return it.type == PendingAction.Type.FAV_ADD }
        return site || s.favourites.any { it.viewKey == viewKey }
    }

    fun inWatchLater(viewKey: String) = _state.value.watchLater.any { it.viewKey == viewKey }
    fun vote(viewKey: String): Boolean? = _state.value.votes[viewKey]
    fun subscribed(path: String?): Boolean? = path?.let { _state.value.subscriptions[it] }

    // ---- local changes (instant) + queue ----

    fun setFavourite(video: VideoSummary, fav: Boolean) = enqueue(if (fav) PendingAction.Type.FAV_ADD else PendingAction.Type.FAV_REMOVE, video) { s ->
        s.copy(favourites = if (fav) listOf(video) + s.favourites.filter { it.viewKey != video.viewKey } else s.favourites.filter { it.viewKey != video.viewKey })
    }

    fun setWatchLater(video: VideoSummary, add: Boolean) = enqueue(if (add) PendingAction.Type.WATCH_LATER_ADD else PendingAction.Type.WATCH_LATER_REMOVE, video) { s ->
        s.copy(watchLater = if (add) listOf(video) + s.watchLater.filter { it.viewKey != video.viewKey } else s.watchLater.filter { it.viewKey != video.viewKey })
    }

    /** like = true / false, null = remove the like. */
    fun setVote(video: VideoSummary, like: Boolean?) = enqueue(
        when (like) { true -> PendingAction.Type.LIKE; false -> PendingAction.Type.DISLIKE; null -> PendingAction.Type.UNLIKE }, video,
    ) { s -> s.copy(votes = if (like == null) s.votes - video.viewKey else s.votes + (video.viewKey to like)) }

    fun addToPlaylist(video: VideoSummary, playlistId: Long, name: String? = null) = enqueue(PendingAction.Type.PLAYLIST_ADD, video, playlistId, name) { it }
    fun removeFromPlaylist(video: VideoSummary, playlistId: Long, name: String? = null) = enqueue(PendingAction.Type.PLAYLIST_REMOVE, video, playlistId, name) { it }

    /** The playlist was deleted: nothing can be added to it or taken out of it any more. */
    fun forgetPlaylist(playlistId: Long) = scope.launch { update { s -> s.copy(pending = s.pending.filter { it.playlistId != playlistId }) } }

    fun setSubscribed(video: VideoSummary, path: String, sub: Boolean) = enqueue(if (sub) PendingAction.Type.SUBSCRIBE else PendingAction.Type.UNSUBSCRIBE, video) { s ->
        s.copy(subscriptions = s.subscriptions + (path to sub))
    }

    /** Keeps the local favourites / Watch later mirror in step with what the site returned (local backup). */
    fun mirrorFavourites(page: Int, items: List<VideoSummary>) = scope.launch {
        update { s ->
            val pendingRemove = s.pending.filter { it.type == PendingAction.Type.FAV_REMOVE }.map { it.video.viewKey }.toSet()
            val site = items.filter { it.viewKey !in pendingRemove }
            val merged = if (page == 1) {
                val localOnly = s.favourites.filter { f -> s.pending.any { it.type == PendingAction.Type.FAV_ADD && it.video.viewKey == f.viewKey } }
                (localOnly + site + s.favourites).distinctBy { it.viewKey }
            } else (s.favourites + site).distinctBy { it.viewKey }
            val next = s.copy(favourites = merged.take(MIRROR_MAX))
            if (page != 1 || s.favouritesResent) return@update next
            // One-time repair: favourites the site's list doesn't show are sent again (adding twice is harmless).
            val onSite = items.mapTo(HashSet()) { it.viewKey }
            val busy = s.pending.filter { it.type == PendingAction.Type.FAV_ADD || it.type == PendingAction.Type.FAV_REMOVE }.mapTo(HashSet()) { it.video.viewKey }
            val missing = next.favourites.filter { it.viewKey !in onSite && it.viewKey !in busy }.take(RESEND_MAX)
            if (missing.isNotEmpty()) AppLog.w("sync", "sending ${missing.size} favourite(s) the site never received")
            val t = System.nanoTime()
            // Oldest first, so the site's list ends up in the same order as the app's.
            next.copy(favouritesResent = true, pending = next.pending + missing.reversed().mapIndexed { i, v -> PendingAction(t + i, PendingAction.Type.FAV_ADD, v) })
        }
        wake()
    }

    fun mirrorWatchLater(items: List<VideoSummary>) = scope.launch {
        update { s ->
            val pendingRemove = s.pending.filter { it.type == PendingAction.Type.WATCH_LATER_REMOVE }.map { it.video.viewKey }.toSet()
            val localAdds = s.watchLater.filter { w -> s.pending.any { it.type == PendingAction.Type.WATCH_LATER_ADD && it.video.viewKey == w.viewKey } }
            s.copy(watchLater = (localAdds + items.filter { it.viewKey !in pendingRemove }).distinctBy { it.viewKey }.take(MIRROR_MAX))
        }
    }

    fun mirrorLiked(page: Int, items: List<VideoSummary>) = scope.launch {
        update { s ->
            val unliked = s.pending.filter { it.type == PendingAction.Type.UNLIKE || it.type == PendingAction.Type.DISLIKE }.map { it.video.viewKey }.toSet()
            val site = items.filter { it.viewKey !in unliked }
            s.copy(liked = (if (page == 1) site + s.liked else s.liked + site).distinctBy { it.viewKey }.take(MIRROR_MAX))
        }
    }

    /** Privacy mode was switched: stops what is being sent, or goes on with what waited. */
    fun onPrivateMode() = restart()

    /** The user was told about [LocalState.gone]. */
    fun goneSeen() = scope.launch { update { it.copy(gone = emptyList()) } }

    // ---- queue management (pending-changes screen) ----

    /** Resumes a paused queue (or nudges a waiting one) right away. */
    fun syncNow() = scope.launch {
        update { s -> s.copy(paused = false, pausedReason = null, pending = s.pending.map(::fresh)) }
        restart()
    }

    private fun fresh(a: PendingAction) = a.copy(attempts = 0, lastError = null, failed = false)

    /** Sends one change again that the site refused. */
    fun retry(id: Long) = scope.launch {
        update { s -> s.copy(pending = s.pending.map { if (it.id == id) fresh(it) else it }) }
        wake()
    }

    /** Takes changes out of the queue for good, and back what they changed on the phone. */
    fun remove(actions: List<PendingAction>) = scope.launch {
        update { s -> actions.fold(s, ::undone) }
        restart() // one of them may be on its way right now
    }

    /** Puts a change back that was just removed. */
    fun putBack(a: PendingAction) {
        val v = a.video
        when (a.type) {
            PendingAction.Type.FAV_ADD, PendingAction.Type.FAV_REMOVE -> setFavourite(v, a.type == PendingAction.Type.FAV_ADD)
            PendingAction.Type.WATCH_LATER_ADD, PendingAction.Type.WATCH_LATER_REMOVE -> setWatchLater(v, a.type == PendingAction.Type.WATCH_LATER_ADD)
            PendingAction.Type.LIKE -> setVote(v, true)
            PendingAction.Type.DISLIKE -> setVote(v, false)
            PendingAction.Type.UNLIKE -> setVote(v, null)
            PendingAction.Type.PLAYLIST_ADD -> a.playlistId?.let { addToPlaylist(v, it, a.playlist) }
            PendingAction.Type.PLAYLIST_REMOVE -> a.playlistId?.let { removeFromPlaylist(v, it, a.playlist) }
            PendingAction.Type.SUBSCRIBE, PendingAction.Type.UNSUBSCRIBE -> v.uploader?.path?.let { setSubscribed(v, it, a.type == PendingAction.Type.SUBSCRIBE) }
        }
    }

    /** [s] as if the change [a] had never been made on the phone. */
    private fun undone(s: LocalState, a: PendingAction): LocalState {
        if (s.pending.none { it.id == a.id }) return s // sent in the meantime
        val key = a.video.viewKey
        val rest = s.copy(pending = s.pending.filter { it.id != a.id })
        fun without(l: List<VideoSummary>) = l.filter { it.viewKey != key }
        fun with(l: List<VideoSummary>) = if (l.any { it.viewKey == key }) l else listOf(a.video) + l
        return when (a.type) {
            PendingAction.Type.FAV_ADD -> rest.copy(favourites = without(s.favourites))
            PendingAction.Type.FAV_REMOVE -> rest.copy(favourites = with(s.favourites))
            PendingAction.Type.WATCH_LATER_ADD -> rest.copy(watchLater = without(s.watchLater))
            PendingAction.Type.WATCH_LATER_REMOVE -> rest.copy(watchLater = with(s.watchLater))
            PendingAction.Type.LIKE, PendingAction.Type.DISLIKE -> rest.copy(votes = s.votes - key)
            PendingAction.Type.UNLIKE -> rest.copy(votes = s.votes + (key to true))
            PendingAction.Type.SUBSCRIBE, PendingAction.Type.UNSUBSCRIBE -> rest.copy(subscriptions = s.subscriptions - a.video.uploader?.path.orEmpty())
            PendingAction.Type.PLAYLIST_ADD, PendingAction.Type.PLAYLIST_REMOVE -> rest
        }
    }

    fun pause() = scope.launch { update { it.copy(paused = true, pausedReason = PAUSED_BY_USER) }; restart() }

    /** Keeps one change in the app only (never sent), or puts it back in the queue. */
    fun setLocalOnly(id: Long, localOnly: Boolean) = scope.launch {
        update { s -> s.copy(pending = s.pending.map { if (it.id == id) fresh(it).copy(localOnly = localOnly) else it }) }
        wake()
    }

    fun setAllLocalOnly() = scope.launch { update { s -> s.copy(pending = s.pending.map { it.copy(localOnly = true) }) } }

    /** Interrupts a long wait (rate limit back-off) so a resume takes effect at once. */
    private fun restart() {
        worker?.cancel()
        worker = null
        start()
    }

    /** Replaces everything (import). */
    fun replace(state: LocalState) = scope.launch { update { state }; wake() }

    private fun enqueue(type: PendingAction.Type, video: VideoSummary, playlistId: Long? = null, playlist: String? = null, local: (LocalState) -> LocalState) {
        if (private()) return // the pages say so themselves (AppContainer.mayChange)
        scope.launch {
            update { s ->
                // A newer opposite action cancels the older one that hasn't been sent yet.
                val opposite = OPPOSITES[type]
                val pending = s.pending.filterNot { p ->
                    p.video.viewKey == video.viewKey && p.playlistId == playlistId && (p.type == type || p.type in opposite.orEmpty())
                }
                local(s).copy(pending = pending + PendingAction(System.nanoTime(), type, video, playlistId, playlist = playlist))
            }
            wake()
        }
    }

    // ---- worker ----

    private fun start() {
        if (worker?.isActive == true) return
        worker = scope.launch(io) {
            var backoff = 15_000L
            while (true) {
                val w = wake.value
                val st = _state.value
                if (private()) {
                    val waiting = st.pending.count { it.waits }
                    _status.value = if (waiting > 0) SyncStatus.Private(waiting) else null
                    wake.first { it != w }
                    continue
                }
                // The account whose queue this is. A change is only ever sent while that account is signed in, so a
                // switch can't send one account's subscribe / like / favourite with another account's session.
                val owner = loadedFor
                // The one that failed least comes first: one the site refuses doesn't hold up the others.
                val next = st.pending.filter { it.waits }.minByOrNull { it.attempts }.takeUnless { st.paused }
                if (next != null && owner != account()) {
                    mutex.withLock { if (loadedFor != account()) load() }
                    delay(500)
                    continue
                }
                if (next == null || owner == null) {
                    _status.value = when {
                        st.paused && st.pending.any { it.waits } -> pausedStatus(st.pausedReason)
                        else -> null
                    }
                    wake.first { it != w }
                    continue
                }
                val queued = st.pending.count { it.waits }
                _status.value = SyncStatus.Syncing(queued)
                try {
                    run(next, owner)
                    if (account() == owner) update { s -> s.copy(pending = s.pending.filter { it.id != next.id }) }
                    backoff = 15_000L
                    delay(1500) // be gentle with the site between actions
                } catch (e: ExtractorException.RateLimited) {
                    val wait = e.retryAfterSeconds?.times(1000)?.coerceAtLeast(5_000) ?: backoff
                    if (wait > AUTO_PAUSE_SECONDS * 1000) {
                        // Too long to keep retrying in the background: keep everything in the app until the user resumes.
                        AppLog.w("sync", "rate limited for ${wait / 1000} s, pausing the queue")
                        update { it.copy(paused = true, pausedReason = "the site asked to wait ${wait / 60_000} min") }
                        backoff = 15_000L
                        continue
                    }
                    AppLog.w("sync", "rate limited, waiting ${wait / 1000} s")
                    _status.value = SyncStatus.Waiting(wait / 1000, queued)
                    delay(wait)
                    backoff = (backoff * 2).coerceAtMost(600_000)
                } catch (e: ExtractorException.Network) {
                    _status.value = SyncStatus.Offline(queued)
                    delay(backoff)
                    backoff = (backoff * 2).coerceAtMost(600_000)
                } catch (e: ExtractorException.NotLoggedIn) {
                    _status.value = SyncStatus.SignedOut(queued)
                    delay(60_000)
                } catch (e: ExtractorException.SessionExpired) {
                    // One page that came without the login doesn't mean that the login is gone.
                    if (tried { api().currentUser() } != null) refused(next, owner, e)
                    else {
                        _status.value = SyncStatus.SessionExpired(queued)
                        delay(60_000)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    refused(next, owner, e)
                }
            }
        }
    }

    private suspend fun <T> tried(ask: suspend () -> T): T? = try { ask() } catch (e: CancellationException) { throw e } catch (e: Exception) { null }

    /** The site didn't take the change: it is dropped if it can never be made, else tried again a few times. */
    private suspend fun refused(a: PendingAction, owner: String, e: Exception) {
        val gone = isGone(a, e)
        AppLog.w("sync", "${a.type} ${a.video.viewKey} failed (attempt ${a.attempts + 1})" + if (gone) ", no longer on the site" else "", e)
        if (account() != owner) return
        update { s ->
            if (s.pending.none { it.id == a.id }) return@update s // removed by the user meanwhile
            if (gone) s.copy(
                pending = s.pending.filter { it.id != a.id }, gone = (s.gone + a).takeLast(GONE_MAX),
                favourites = if (a.playlistId != null) s.favourites else s.favourites.filter { it.viewKey != a.video.viewKey },
                watchLater = if (a.playlistId != null) s.watchLater else s.watchLater.filter { it.viewKey != a.video.viewKey },
            ) else s.copy(pending = s.pending.map { p ->
                if (p.id != a.id) p else p.copy(attempts = p.attempts + 1, lastError = errorCode(e).take(200), failed = p.attempts + 1 >= MAX_ATTEMPTS)
            })
        }
        delay(5_000)
    }

    /** Whether the playlist or the video of [a] was deleted. For a deleted playlist the site answers 400 to an addition and 404 on its page. */
    private suspend fun isGone(a: PendingAction, e: Exception): Boolean {
        if (e !is ExtractorException.NotFound && e !is ExtractorException.Http && e !is ExtractorException.ActionFailed) return false
        if (a.playlistId != null && isMissing { api().playlistVideos(a.playlistId) }) return true
        return e is ExtractorException.NotFound && isMissing { api().video(a.video.viewKey) }
    }

    private suspend fun isMissing(ask: suspend () -> Unit): Boolean =
        try { ask(); false } catch (e: CancellationException) { throw e } catch (e: ExtractorException.NotFound) { true } catch (e: Exception) { false }

    private suspend fun detail(viewKey: String): VideoDetail {
        synchronized(details) {
            details[viewKey]?.let { (d, at) -> if (System.currentTimeMillis() - at < 20 * 60_000) return d }
        }
        return api().video(viewKey).also(::remember)
    }

    private suspend fun run(a: PendingAction, owner: String) {
        if (account() != owner) throw ExtractorException.NotLoggedIn()
        val api = api()
        val v = a.video
        when (a.type) {
            PendingAction.Type.FAV_ADD -> api.setFavourite(detail(v.viewKey), true)
            PendingAction.Type.FAV_REMOVE -> api.setFavourite(detail(v.viewKey), false)
            PendingAction.Type.WATCH_LATER_ADD ->
                if (v.id != null) api.addToWatchLater(v.id!!, v.viewKey) else api.addToWatchLater(detail(v.viewKey))
            PendingAction.Type.WATCH_LATER_REMOVE -> api.removeFromWatchLater(v.id ?: detail(v.viewKey).id)
            PendingAction.Type.LIKE -> api.rate(detail(v.viewKey), true)
            PendingAction.Type.DISLIKE -> {
                val d = detail(v.viewKey)
                api.rate(d, false)
                // On the site a video stays among the liked ones when it is disliked later.
                if (api.likedVideos().items.any { it.viewKey == v.viewKey }) api.removeLike(d.id)
            }
            // Rating again is refused by the site; removing it from the liked list is what the site's own page does.
            PendingAction.Type.UNLIKE -> api.removeLike(v.id ?: detail(v.viewKey).id)
            PendingAction.Type.PLAYLIST_ADD -> api.addToPlaylist(playlist(a), detail(v.viewKey))
            PendingAction.Type.PLAYLIST_REMOVE -> api.removeFromPlaylist(playlist(a), v.id ?: detail(v.viewKey).id)
            PendingAction.Type.SUBSCRIBE, PendingAction.Type.UNSUBSCRIBE -> {
                val d = detail(v.viewKey)
                val sub = d.subscription ?: throw ProblemException(Problem.NO_SUBSCRIBE_BUTTON)
                api.setSubscribed(sub, a.type == PendingAction.Type.SUBSCRIBE, "/view_video.php?viewkey=${d.viewKey}")
            }
        }
    }

    private fun playlist(a: PendingAction) = a.playlistId ?: throw ProblemException(Problem.NOT_FOUND)

    /** Reads [LocalState.pausedReason]: [PAUSED_BY_USER] or "the site asked to wait 12 min". Stored, so both stay as they are. */
    private fun pausedStatus(reason: String?) = SyncStatus.Paused(
        byUser = reason == PAUSED_BY_USER,
        minutes = reason?.takeIf { it != PAUSED_BY_USER }?.filter { it.isDigit() }?.toIntOrNull(),
    )

    companion object {
        private const val PAUSED_BY_USER = "you paused it"

        /** A site wait longer than this pauses syncing until the user resumes it. */
        const val AUTO_PAUSE_SECONDS = 300
        const val MAX_ATTEMPTS = 3
        private const val GONE_MAX = 20
        private const val MIRROR_MAX = 5000
        /** Most favourites the one-time repair sends (each is a page load and a request, 1.5 s apart). */
        private const val RESEND_MAX = 300
        private val OPPOSITES = mapOf(
            PendingAction.Type.FAV_ADD to setOf(PendingAction.Type.FAV_REMOVE),
            PendingAction.Type.FAV_REMOVE to setOf(PendingAction.Type.FAV_ADD),
            PendingAction.Type.WATCH_LATER_ADD to setOf(PendingAction.Type.WATCH_LATER_REMOVE),
            PendingAction.Type.WATCH_LATER_REMOVE to setOf(PendingAction.Type.WATCH_LATER_ADD),
            PendingAction.Type.LIKE to setOf(PendingAction.Type.DISLIKE, PendingAction.Type.UNLIKE),
            PendingAction.Type.DISLIKE to setOf(PendingAction.Type.LIKE, PendingAction.Type.UNLIKE),
            PendingAction.Type.UNLIKE to setOf(PendingAction.Type.LIKE, PendingAction.Type.DISLIKE),
            PendingAction.Type.PLAYLIST_ADD to setOf(PendingAction.Type.PLAYLIST_REMOVE),
            PendingAction.Type.PLAYLIST_REMOVE to setOf(PendingAction.Type.PLAYLIST_ADD),
            PendingAction.Type.SUBSCRIBE to setOf(PendingAction.Type.UNSUBSCRIBE),
            PendingAction.Type.UNSUBSCRIBE to setOf(PendingAction.Type.SUBSCRIBE),
        )
    }
}
