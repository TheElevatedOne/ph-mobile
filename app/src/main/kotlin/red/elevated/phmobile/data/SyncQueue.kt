package red.elevated.phmobile.data

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
) {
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
 * Actions the site rejects for good (e.g. "already in playlist") are dropped after a few attempts and logged.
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
    private var loadedFor: String? = null
    private var worker: Job? = null
    @Volatile private var wake = MutableStateFlow(0)

    private fun file(): File? = account()?.let { File(dir, "local_${it.hashCode().toUInt()}.json") }

    /** (Re)loads the state for the active account; called at start and on account switch. */
    fun load() {
        val f = file()
        loadedFor = account()
        // Video pages carry the signed-in account's tokens: never reuse them for another account.
        synchronized(details) { details.clear() }
        wake.value++
        _state.value = f?.takeIf { it.exists() }?.let { runCatching { json.decodeFromString(LocalState.serializer(), it.readText()) }.getOrNull() } ?: LocalState()
        start()
    }

    private suspend fun update(block: (LocalState) -> LocalState) = mutex.withLock {
        if (loadedFor != account()) load()
        val next = block(_state.value)
        _state.value = next
        file()?.let { f -> runCatching { f.writeText(json.encodeToString(LocalState.serializer(), next)) } }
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

    fun addToPlaylist(video: VideoSummary, playlistId: Long) = enqueue(PendingAction.Type.PLAYLIST_ADD, video, playlistId) { it }
    fun removeFromPlaylist(video: VideoSummary, playlistId: Long) = enqueue(PendingAction.Type.PLAYLIST_REMOVE, video, playlistId) { it }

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
        wake.value++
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

    fun clearPending() = scope.launch { update { it.copy(pending = emptyList()) } }

    // ---- queue management (pending-changes screen) ----

    /** Resumes a paused queue (or nudges a waiting one) right away. */
    fun syncNow() = scope.launch {
        update { s -> s.copy(paused = false, pausedReason = null, pending = s.pending.map { it.copy(attempts = 0, lastError = null) }) }
        restart()
    }

    fun pause() = scope.launch { update { it.copy(paused = true, pausedReason = PAUSED_BY_USER) }; restart() }

    /** Keeps one change in the app only (never sent), or puts it back in the queue. */
    fun setLocalOnly(id: Long, localOnly: Boolean) = scope.launch {
        update { s -> s.copy(pending = s.pending.map { if (it.id == id) it.copy(localOnly = localOnly) else it }) }
        wake.value++
    }

    fun setAllLocalOnly() = scope.launch { update { s -> s.copy(pending = s.pending.map { it.copy(localOnly = true) }) } }

    /** Interrupts a long wait (rate limit back-off) so a resume takes effect at once. */
    private fun restart() {
        worker?.cancel()
        worker = null
        start()
    }

    /** Replaces everything (import). */
    fun replace(state: LocalState) = scope.launch { update { state }; wake.value++ }

    private fun enqueue(type: PendingAction.Type, video: VideoSummary, playlistId: Long? = null, local: (LocalState) -> LocalState) {
        if (private()) return // the pages say so themselves (AppContainer.mayChange)
        scope.launch {
            update { s ->
                // A newer opposite action cancels the older one that hasn't been sent yet.
                val opposite = OPPOSITES[type]
                val pending = s.pending.filterNot { p ->
                    p.video.viewKey == video.viewKey && p.playlistId == playlistId && (p.type == type || p.type in opposite.orEmpty())
                }
                local(s).copy(pending = pending + PendingAction(System.nanoTime(), type, video, playlistId))
            }
            wake.value++
        }
    }

    // ---- worker ----

    private fun start() {
        if (worker?.isActive == true) return
        worker = scope.launch(Dispatchers.IO) {
            var backoff = 15_000L
            while (true) {
                val st = _state.value
                if (private()) {
                    val waiting = st.pending.count { !it.localOnly }
                    _status.value = if (waiting > 0) SyncStatus.Private(waiting) else null
                    val w = wake.value
                    while (wake.value == w) delay(500)
                    continue
                }
                // The account whose queue this is. A change is only ever sent while that account is signed in, so a
                // switch can't send one account's subscribe / like / favourite with another account's session.
                val owner = loadedFor
                val next = st.pending.firstOrNull { !it.localOnly }.takeUnless { st.paused }
                if (next != null && (owner == null || owner != account())) {
                    if (account() != owner) mutex.withLock { if (loadedFor != account()) load() }
                    delay(500)
                    continue
                }
                if (next == null || account() == null) {
                    _status.value = when {
                        st.paused && st.pending.any { !it.localOnly } -> pausedStatus(st.pausedReason)
                        else -> null
                    }
                    val w = wake.value
                    while (wake.value == w) delay(500)
                    continue
                }
                val queued = st.pending.count { !it.localOnly }
                _status.value = SyncStatus.Syncing(queued)
                try {
                    run(next, owner!!)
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
                    _status.value = SyncStatus.SessionExpired(queued)
                    delay(60_000)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.w("sync", "${next.type} ${next.video.viewKey} failed (attempt ${next.attempts + 1})", e)
                    update { s ->
                        s.copy(pending = s.pending.mapNotNull { p ->
                            if (p.id != next.id) p else if (p.attempts + 1 >= MAX_ATTEMPTS) null
                            else p.copy(attempts = p.attempts + 1, lastError = errorCode(e).take(200))
                        })
                    }
                    delay(5_000)
                }
            }
        }
    }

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
            PendingAction.Type.PLAYLIST_ADD -> api.addToPlaylist(a.playlistId!!, detail(v.viewKey))
            PendingAction.Type.PLAYLIST_REMOVE -> api.removeFromPlaylist(a.playlistId!!, v.id ?: detail(v.viewKey).id)
            PendingAction.Type.SUBSCRIBE, PendingAction.Type.UNSUBSCRIBE -> {
                val d = detail(v.viewKey)
                val sub = d.subscription ?: throw ProblemException(Problem.NO_SUBSCRIBE_BUTTON)
                api.setSubscribed(sub, a.type == PendingAction.Type.SUBSCRIBE, "/view_video.php?viewkey=${d.viewKey}")
            }
        }
    }

    /** Reads [LocalState.pausedReason]: [PAUSED_BY_USER] or "the site asked to wait 12 min". Stored, so both stay as they are. */
    private fun pausedStatus(reason: String?) = SyncStatus.Paused(
        byUser = reason == PAUSED_BY_USER,
        minutes = reason?.takeIf { it != PAUSED_BY_USER }?.filter { it.isDigit() }?.toIntOrNull(),
    )

    companion object {
        private const val PAUSED_BY_USER = "you paused it"

        /** A site wait longer than this pauses syncing until the user resumes it. */
        const val AUTO_PAUSE_SECONDS = 300
        private const val MAX_ATTEMPTS = 3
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
