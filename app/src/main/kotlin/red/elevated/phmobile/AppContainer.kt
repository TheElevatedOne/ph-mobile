package red.elevated.phmobile

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.content.Context
import android.webkit.CookieManager
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import red.elevated.phmobile.data.AccountStore
import red.elevated.phmobile.data.accountPictures
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.data.AppLanguage
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.KeystoreCipher
import red.elevated.phmobile.data.LocalLibrary
import red.elevated.phmobile.data.SettingsRepository
import red.elevated.phmobile.data.siteLanguage
import red.elevated.phmobile.data.siteSegment
import red.elevated.phmobile.preview.PreviewCache
import red.elevated.phmobile.preview.PreviewPlayerManager
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.PornhubApi
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.SiteConfig
import red.elevated.phmobile.extractor.http.HttpConfig
import red.elevated.phmobile.extractor.http.HttpEngine
import red.elevated.phmobile.extractor.http.InMemoryCookieJar
import red.elevated.phmobile.extractor.model.SiteLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

/** Why the user is looking at the login screen. */
enum class LoginReason { FIRST_LOGIN, SESSION_EXPIRED, LOGGED_OUT, ADD_ACCOUNT }

/** Manual DI: one instance per process. */
class AppContainer(private val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Something the user did (a like, a comment, a new playlist). It is finished even when the screen or dialog it came
     * from is gone by then; in that screen's own scope it would be cancelled with it.
     */
    fun userAction(block: suspend CoroutineScope.() -> Unit) { appScope.launch(Dispatchers.Main, block = block) }

    val settings = SettingsRepository(context)
    private val vpnGate = red.elevated.phmobile.vpn.VpnGate { vpn }
    val torPages = red.elevated.phmobile.vpn.TorPages(vpnGate.guard(OkHttpClient.Builder()))
    /** Settings → VPN. Every client that asks the internet goes through its gate. */
    val vpn: red.elevated.phmobile.vpn.VpnManager = red.elevated.phmobile.vpn.VpnManager(context, appScope, vpnGate)
    /** PIN / password lock (Settings → Privacy). */
    val lock = red.elevated.phmobile.privacy.AppLock(context.filesDir)
    /** A link or notification waiting to be opened once the lock, age gate and login are out of the way. */
    val pendingOpen = MutableStateFlow<red.elevated.phmobile.ui.PendingOpen?>(null)
    /** The list the last photo or GIF was opened from. */
    val openedFrom = red.elevated.phmobile.ui.screens.OpenedFrom()
    /** A photo has the whole screen: the app's bars are away. */
    val pictureAlone = MutableStateFlow(false)
    /** Before the `init` below, which empties it for every account. */
    val previewAddresses = red.elevated.phmobile.preview.PreviewAddresses { by ->
        val path = by.path.orEmpty()
        when {
            path.startsWith("/channels/") -> api.channel(path).videos?.items.orEmpty()
            path.startsWith("/users/") -> api.profileUploads(path, 1).items
            else -> api.performerVideos(path, 1).items
        }
    }
    private val cipher = KeystoreCipher()
    val accounts = AccountStore(context.filesDir, cipher)
    /** The name of the account in use. Demo mode counts as one. */
    val user: String? get() = accounts.active.value ?: demoApi?.let { "demo" }
    /** Watch history / Continue watching, kept separately for each account. */
    val library = LocalLibrary(context.filesDir, appScope, accounts.active.value).also { lib ->
        appScope.launch { accounts.active.collect { lib.onAccount(it) } }
        context.hideRules.seen = lib::isWatched
    }
    val avatars = red.elevated.phmobile.data.AvatarCache(context.filesDir, appScope)
    /** Export / import of settings, history, local state and (password-encrypted) accounts. */
    val backup by lazy { red.elevated.phmobile.data.BackupManager(context, this) }
    /** Offline-first favourites / Watch later / likes / playlists / subscriptions with a background sync queue. */
    val sync by lazy {
        red.elevated.phmobile.data.SyncQueue(context.filesDir, appScope, { api }, { user }, { privateMode.on.value }).also { q ->
            appScope.launch { accounts.active.collect { q.load() } }
        }
    }

    val http = HttpEngine(
        accounts.cookieJar, DebugHooks.userAgent(context)?.let { HttpConfig(userAgent = it) } ?: HttpConfig(),
        // Request log (method, path, status, time; no query strings, headers or bodies) for diagnosing stalls.
        baseClient = vpnGate.guard(okhttp3.OkHttpClient.Builder()).addInterceptor(red.elevated.phmobile.data.AppLog.HttpLogger).build(),
    )
    private val realApi: SiteApi = PornhubApi(http)
    /** The site without the account: another engine with cookies of its own that never holds a login. */
    private val signedOutApi: SiteApi = PornhubApi(
        HttpEngine(InMemoryCookieJar(), http.config, baseClient = vpnGate.guard(okhttp3.OkHttpClient.Builder()).addInterceptor(red.elevated.phmobile.data.AppLog.PrivateHttpLogger).build()),
        SiteConfig(requireLogin = false),
    )
    /** Privacy mode (Settings → Privacy and "You"). */
    val privateMode = red.elevated.phmobile.privacy.PrivateMode(context)
    private val privateApi: SiteApi = red.elevated.phmobile.privacy.PrivacySiteApi(signedOutApi, realApi) { accounts.active.value }
    @Volatile private var demoApi: SiteApi? = null
    @Volatile private var demoPrivateApi: SiteApi? = null
    val api: SiteApi get() = if (privateMode.on.value) demoPrivateApi ?: privateApi else demoApi ?: realApi

    /** Every way to the site at once: which part of it and which language lists come in. */
    private fun allApis() = listOfNotNull(privateApi, demoApi)

    fun setSegment(segment: red.elevated.phmobile.extractor.model.Segment) = allApis().forEach { it.segment = segment }

    /** Titles, categories and dates come in this language; saved lists are kept apart by it. */
    fun setSiteLanguage(code: String) {
        val l = SiteLanguage.forTag(code)
        allApis().forEach { if (it.language != l) it.language = l }
        _siteLanguage.value = l
    }
    private val _siteLanguage = MutableStateFlow(SiteLanguage.ENGLISH)
    val siteLanguage: StateFlow<SiteLanguage> = _siteLanguage.asStateFlow()

    /** View keys of videos marked "Not interested" since the start: they leave every list at once. */
    val notInterested = MutableStateFlow(emptySet<String>())

    /** False while privacy mode keeps the account as it is; the user is told. */
    fun mayChange(): Boolean {
        if (!privateMode.on.value) return true
        playback.message(context.getString(red.elevated.phmobile.R.string.error_private_mode))
        return false
    }

    /** Turns privacy mode on or off. What is playing goes on, but is not written down any more. */
    fun setPrivateMode(on: Boolean) {
        if (privateMode.on.value == on) return
        privateMode.set(on)
        sync.onPrivateMode()
    }

    /**
     * Offline demo data (screenshots, UI testing). Debuggable builds only; the real site is never contacted
     * and login is skipped.
     */
    fun enableDemo() {
        if (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        demoApi = red.elevated.phmobile.demo.DemoSiteApi(context).also { d ->
            demoPrivateApi = red.elevated.phmobile.privacy.PrivacySiteApi(d, d) { accounts.active.value ?: "demo" }
        }
        _loginReason.value = null
        sync.load()
    }

    /** For media: no site cookies, CDN headers the browser sent. Shares the connection pool. */
    val mediaClient: OkHttpClient = http.client.newBuilder()
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .apply { interceptors().clear() }
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", http.config.userAgent)
                    .header("Referer", "https://www.pornhub.com/")
                    .header("Origin", "https://www.pornhub.com")
                    .build(),
            )
        }
        .build()

    /** Images: ask for formats Android decodes (the CDN serves JPEG XL to browsers that accept it). */
    private val imageClient: OkHttpClient = mediaClient.newBuilder()
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("Accept", "image/webp,image/jpeg,image/png;q=0.9,*/*;q=0.5").build())
        }
        .apply { DebugHooks.blankImages(context)?.let(::addInterceptor) }
        .build()

    val imageLoader: ImageLoader = ImageLoader.Builder(context)
        .components {
            add(red.elevated.phmobile.data.StableImageKeys())
            add(OkHttpNetworkFetcherFactory(callFactory = { imageClient }))
        }
        // Thumbnails, avatars and category images stay on the device once loaded: in app storage (not the cache
        // folder Android may empty), keyed without the CDN's expiring signature, up to 2 GB.
        .diskCache { coil3.disk.DiskCache.Builder().directory(File(context.filesDir, "images").absolutePath.let { okio.Path.Companion.run { it.toPath() } }).maxSizeBytes(2048L * 1024 * 1024).build() }
        .crossfade(true)
        .build()

    init {
        DebugHooks.importSession(context, accounts)
        // Page tokens belong to the session they came from: never reuse one after an account switch.
        appScope.launch { accounts.active.collect { privateApi.resetSession(); previewAddresses.clear() } }
        // Search history used to be shared by all accounts: it goes to the account signed in now, once.
        appScope.launch { settings.migrateSearches(red.elevated.phmobile.data.AccountKey.of(accounts.active.value)) }
        // Straight / Gay / Sapphic / Trans (Settings.segment) decides which part of the site lists come from.
        appScope.launch {
            kotlinx.coroutines.flow.combine(settings.settings, AppLanguages.shown) { s, l -> Triple(s.siteSegment, siteLanguage(s, l), s.homemade) }
                .collect { (segment, language, homemade) -> setSegment(segment); setSiteLanguage(language); allApis().forEach { it.homemade = homemade } }
        }
        // More waiting changes than before: they reach the site even if the app is closed now.
        appScope.launch {
            var before = 0
            sync.state.map { s -> s.pending.count { it.waits } }.distinctUntilChanged().collect { n ->
                if (n > before && demoApi == null) red.elevated.phmobile.data.SyncWorker.schedule(context)
                before = n
            }
        }
        // Avatars for uploaders seen on cards: from their channel / performer page.
        avatars.setFetcher { path ->
            if (path.startsWith("/channels/")) api.channel(path, red.elevated.phmobile.extractor.model.ChannelSort.NEWEST, 1).avatarUrl
            else api.performer(path, 1).avatarUrl
        }
    }

    /** Categories / pornstar / channel directories kept on the device (see DirectoryCache). */
    val directory = red.elevated.phmobile.data.DirectoryCache(context.filesDir) {
        (realApi.language.takeIf { it != SiteLanguage.ENGLISH }?.code?.plus("_") ?: "") +
            (realApi.segment.takeIf { it != red.elevated.phmobile.extractor.model.Segment.STRAIGHT }?.name?.lowercase()?.plus("_") ?: "")
    }

    /**
     * Once a day: categories and the first pornstar and channel pages, one request after another, and their
     * images into the image cache; the directory's avatars also fill the avatar cache used on video cards.
     */
    fun warmDirectory() = appScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        if (demoApi != null || directory.isFresh("categories")) return@launch
        runCatching {
            val cats = directory.get("categories", kotlinx.serialization.builtins.ListSerializer(red.elevated.phmobile.extractor.model.Category.serializer())) { api.categories() }
            val stars = directory.get("performers_1", red.elevated.phmobile.extractor.model.Page.serializer(red.elevated.phmobile.extractor.model.Performer.serializer())) { api.performers(1) }
            val chans = directory.get("channels_rk_1", red.elevated.phmobile.extractor.model.Page.serializer(red.elevated.phmobile.extractor.model.ChannelSummary.serializer())) { api.channels(1) }
            avatars.putAll(stars.items.map { it.path to it.imageUrl } + chans.items.map { it.path to it.imageUrl })
            (cats.map { it.imageUrl } + stars.items.map { it.imageUrl } + chans.items.map { it.imageUrl }).filterNotNull().forEach { url ->
                imageLoader.enqueue(coil3.request.ImageRequest.Builder(context).data(url).build())
            }
        }.onFailure { red.elevated.phmobile.data.AppLog.w("directory", "warm-up", it) }
    }

    val previewCache = PreviewCache(context)
    val previews by lazy { PreviewPlayerManager(context, this) }

    /** The single app-wide video player (mini player, PiP, background playback). */
    val playback by lazy { red.elevated.phmobile.playback.PlaybackController(context, this) }

    /** Downloads: the files are shared storage, but each account only lists its own. */
    val downloads by lazy { red.elevated.phmobile.data.DownloadRepository(context, appScope, accounts.active) }

    /** Every video page opened once (without its expiring stream links), so it can be shown again offline. */
    val savedPages = red.elevated.phmobile.data.DirectoryCache(File(context.filesDir, "saved")) { realApi.language.takeIf { it != SiteLanguage.ENGLISH }?.code?.plus("_") ?: "" }.also {
        // Older versions kept one offline copy of Recommended / Subscriptions / own playlists and of every video
        // page (with that account's like / favourite / subscribe state) for all accounts. Those are now kept per
        // account; drop the shared ones.
        File(context.filesDir, "saved/directory").listFiles { f ->
            f.name.matches(Regex("list_[a-z]+_(subscriptions|recommended|playlist_\\d+)_\\d+\\.json")) ||
                (f.name.startsWith("video_") && !f.name.matches(Regex("video_(a[0-9a-f]{24}|signedout)_.*")))
        }?.forEach { f -> f.delete() }
    }

    /** Likes / dislikes / favourites of other people's playlists, kept on the device. */
    val playlistMarks by lazy {
        red.elevated.phmobile.ui.screens.PlaylistMarks(context.filesDir, appScope, { accounts.active.value }, ::mayChange) { api }.also { m ->
            appScope.launch { accounts.active.collect { m.onAccount(it) } }
        }
    }

    /** Mid-video frames used as thumbnails for watched videos. */
    val frames by lazy {
        red.elevated.phmobile.data.WatchedFrames(context.filesDir, appScope) {
            mapOf("User-Agent" to http.config.userAgent, "Referer" to "https://www.pornhub.com/")
        }
    }

    /** uBO filter lists for the login WebView (plain client: no site cookies sent to list hosts). */
    val filters = red.elevated.phmobile.data.FilterListRepository(
        context.filesDir,
        vpnGate.guard(OkHttpClient.Builder()).cookieJar(okhttp3.CookieJar.NO_COOKIES).build(),
        appScope,
    ).also { it.start() }

    // ---- session state ----

    private val _loginReason = MutableStateFlow<LoginReason?>(if (accounts.cookieJar.hasLoginCookie()) null else LoginReason.FIRST_LOGIN)
    /** Null = logged in. */
    val loginReason: StateFlow<LoginReason?> = _loginReason.asStateFlow()

    fun onLoggedIn() {
        _loginReason.value = null
    }

    /** Every screen funnels errors through here so session expiry anywhere sends the user to login. */
    fun report(e: Throwable) {
        red.elevated.phmobile.data.AppLog.w("error", "reported", e)
        if (DebugHooks.withoutLogin(context)) return
        when (e) {
            is ExtractorException.SessionExpired -> _loginReason.value = LoginReason.SESSION_EXPIRED
            is ExtractorException.NotLoggedIn -> if (_loginReason.value == null) _loginReason.value = LoginReason.SESSION_EXPIRED
            else -> Unit
        }
    }

    /** Something hints that the session is over. The site's answer decides, see [report]. */
    fun checkSession() {
        appScope.launch { runCatching { api.currentUser() }.onFailure(::report) }
    }

    /** Ends the session on the site first (GET /user/logout?token=…, needs the cookies), then locally. */
    fun logout() {
        appScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(8_000) { runCatching { api.logout() } }
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                playback.close()
                accounts.logoutActive()
                clearWebViewCookies()
                _loginReason.value = LoginReason.LOGGED_OUT
            }
        }
    }

    fun addAccount() {
        playback.close()
        accounts.beginLogin()
        clearWebViewCookies()
        _loginReason.value = LoginReason.ADD_ACCOUNT
    }

    fun switchAccount(username: String): Boolean {
        // The video playing belongs to the old account: stop it so its position isn't saved into the new one's history.
        playback.close()
        val ok = accounts.switchTo(username)
        _loginReason.value = if (ok) null else LoginReason.SESSION_EXPIRED
        return ok
    }

    /** Takes an account out of the app, with everything that is only its own. */
    fun removeAccount(username: String) {
        accounts.remove(username)
        appScope.launch(Dispatchers.IO) {
            context.accountPictures.remove(username)
            red.elevated.phmobile.data.NewVideos.forget(context, username)
        }
    }

    fun clearWebViewCookies() {
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
    }

    /** "Reset app": accounts, history, settings (incl. 18+ confirmation), caches. */
    suspend fun resetApp() {
        withContext(Dispatchers.Main) { playback.close() }
        accounts.wipe()
        library.wipeAll()
        sync.wipeAll()
        settings.wipe()
        lock.disable()
        setPrivateMode(false)
        red.elevated.phmobile.privacy.CustomDisguise.clear(context)
        red.elevated.phmobile.privacy.Disguise.apply(context, red.elevated.phmobile.privacy.Disguise.NONE)
        red.elevated.phmobile.privacy.HelperApp.remove(context)
        clearWebViewCookies()
        cipher.deleteKey()
        previewCache.clear()
        context.cacheDir.listFiles()?.filter { it.name != PreviewCache.FOLDER }?.forEach { it.deleteRecursively() }
        imageLoader.diskCache?.clear()
        imageLoader.memoryCache?.clear()
        frames.clear()
        directory.clear()
        savedPages.clear()
        avatars.clear()
        red.elevated.phmobile.ui.screens.community.forgetSeenNotifications(context)
        context.accountPictures.wipe()
        context.hideRules.wipe()
        notInterested.value = emptySet()
        red.elevated.phmobile.data.NewVideos.set(context, red.elevated.phmobile.data.NewVideosConfig())
        File(context.filesDir, "new-videos").deleteRecursively()
        File(context.filesDir, "playlist-marks").deleteRecursively()
        File(context.filesDir, "playlist-marks.json").delete()
        _loginReason.value = LoginReason.FIRST_LOGIN
        // Last, because it can make the activity start again.
        AppLanguages.choose(context, AppLanguage.PHONE)
    }
}
