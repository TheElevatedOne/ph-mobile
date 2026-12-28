package red.elevated.phmobile.ui.web

import android.content.Context
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.demo.DemoSiteApi
import red.elevated.phmobile.demo.DemoSitePage
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.http.SessionCookieJar
import red.elevated.phmobile.ui.LinkRules
import red.elevated.phmobile.ui.LinkTarget
import red.elevated.phmobile.ui.Links
import red.elevated.phmobile.ui.components.BackFirst

/** The site's own forms that the app shows as they are, because the site guards them with a captcha. */
enum class SiteForm(@param:StringRes val title: Int, val path: String) {
    PASSWORD(R.string.site_form_password, "/settings/password"),
    EMAIL(R.string.site_form_email, "/settings/email_address"),
    USERNAME(R.string.site_form_username, "/settings/username"),
    /** The site's warning and its button; the deletion itself is a page of its own that this one leads to. */
    DEACTIVATE(R.string.site_form_deactivate, "/settings/deactivate_account"),
}

/**
 * The address of the page of the site that [path] means, a path or a whole address; null when it is anything but one of
 * the site's own pages. [origin]: the site's address, for its other languages.
 */
internal fun siteAddress(path: String, origin: String = WebGuard.ORIGIN): String? =
    origin.toHttpUrlOrNull()?.resolve(path.trim())?.takeIf { WebGuard.isSite(it.host) }?.newBuilder()?.scheme("https")?.build()?.toString()

/** What a [SitePage] shows. [form]: one of the site's settings, else any other page. Main thread only. */
private class SitePageState(
    private val container: AppContainer,
    private val context: Context,
    private val scope: CoroutineScope,
    private val address: String,
    private val form: SiteForm?,
) {
    sealed interface Step {
        data object Loading : Step
        data object Shown : Step
        /** [code]: the error the site answered with, null without an answer. */
        data class Failed(val code: Int?) : Step
        data object NoWebView : Step
        /** Back on the site's home page, or signed out there: nothing is left to do here. */
        data object Done : Step
    }

    private val _step = MutableStateFlow<Step>(Step.Loading)
    val step: StateFlow<Step> = _step.asStateFlow()
    private val _view = MutableStateFlow<WebView?>(null)
    val view: StateFlow<WebView?> = _view.asStateFlow()
    private val _at = MutableStateFlow(address)
    /** The address of the page on the screen. */
    val at: StateFlow<String> = _at.asStateFlow()
    private val _progress = MutableStateFlow(0)
    /** Percent of the page that have arrived. */
    val progress: StateFlow<Int> = _progress.asStateFlow()
    /** The address of a link that leaves the site, until the user decides about it. */
    val elsewhere = MutableStateFlow<Uri?>(null)

    private val account = container.accounts.active.value
    private var cookies: Map<String, String> = emptyMap()
    private var failed = false
    /** The site sent us to its sign-in page: the session it was given is over. */
    private var signedOut = false
    /** The WebView's cookie store holds this account's session, put there for this page. */
    private var open = false
    private var turn = 0
    private var job: Job? = null

    /** Demo mode never asks the site: a page of its own stands in for it. */
    private val demo = container.api is DemoSiteApi

    private val rules = WebGuard({ container.filters.engine.value })
    // The app has the title and the way back. On wide screens the site puts its whole settings list beside the form, and beside
    // a list of comments or posts whom one could follow, partners among them.
    private val client = object : SiteWebClient(container, rules, if (form != null) "$SITE_CHROME, .subpage-header, .desktop-column-1, .desktop-column-2" else "$SITE_CHROME, .feedSideBar") {
        /** A video, a profile and so on: the app has a screen for it. */
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (form == null && request.isForMainFrame && request.hasGesture() && LinkRules.target(url, container.filters.engine.value) is LinkTarget.Screen) return Links.open(context, url)
            return super.shouldOverrideUrlLoading(view, request)
        }

        /** The demo's page has no address, and the guard lets nothing through that isn't the site's. */
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) = if (demo) null else super.shouldInterceptRequest(view, request)

        override fun onStarted(view: WebView, url: String) {
            failed = false
            job?.cancel()
            _at.value = if (demo) address else url
            _step.value = Step.Loading
        }

        /** A page with many pictures can be read long before the last one is there. */
        override fun onVisible(view: WebView, url: String) {
            if (form == null && !failed && !over(url)) _step.value = Step.Shown
        }

        override fun onLoaded(view: WebView, url: String) {
            if (failed) return
            keepCookies()
            if (over(url)) { _step.value = Step.Done; return }
            job?.cancel()
            job = scope.launch {
                // The form is put together by a script after the page has loaded.
                for (i in 1..FORM_TRIES) { if (view.run(FORM_THERE_JS) == "true") break; delay(250) }
                _step.value = Step.Shown
            }
        }

        private fun over(url: String): Boolean {
            val path = Uri.parse(url).path.orEmpty()
            signedOut = path.startsWith("/login")
            return signedOut || path.isEmpty() || path == "/"
        }

        override fun onFailed(view: WebView, url: String, code: Int?) {
            failed = true
            job?.cancel()
            _step.value = Step.Failed(code)
        }

        override fun onGone(view: WebView) {
            _view.value = null
            view.destroySoon()
            onFailed(view, "", null)
        }

        override fun onRefused(view: WebView, url: Uri) {
            // Advertising and partners are not offered (LinkRules); such a link just does nothing.
            if (LinkRules.target(url.toString(), container.filters.engine.value) != null) elsewhere.value = url
        }
    }

    fun open() {
        val v = siteWebView(context, rules, client)
        if (v == null) {
            _step.value = Step.NoWebView
            return
        }
        turn = WebCookies.begin(context, { if (demo) emptyList() else container.accounts.cookieJar.all() }, onTaken = ::leave)
        open = true
        cookies = WebCookies.read()
        // It also shows the site's "are you sure?" boxes.
        v.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) { _progress.value = newProgress }
        }
        _view.value = v
        load(v, address)
    }

    private fun load(v: WebView, url: String) {
        if (demo) v.loadDataWithBaseURL("https://demo.invalid" + Uri.parse(url).path, DemoSitePage.html(context, form), "text/html", "utf-8", null) else v.loadUrl(url)
    }

    fun retry() {
        val v = _view.value ?: return open()
        _step.value = Step.Loading
        load(v, v.url?.takeIf(rules::allowsPage) ?: address)
    }

    fun back(): Boolean {
        val v = _view.value?.takeIf { it.canGoBack() } ?: return false
        v.goBack()
        return true
    }

    /** What the site changed (a new password gives a new session) goes to the account this was opened for. */
    private fun keepCookies() {
        val now = WebCookies.read()
        if (now.isEmpty() || container.accounts.active.value != account) return
        val changes = CookieText.changes(cookies, now)
        cookies = now
        if (changes.isEmpty) return
        val jar = container.accounts.cookieJar
        jar.saveFromResponse(WebCookies.storeUrl, CookieText.forStore(changes, jar.all(), System.currentTimeMillis()))
        AppLog.i("web", "session cookies changed: ${changes.set.size} new, ${changes.removed.size} gone")
    }

    fun close() {
        job?.cancel()
        leave()
        _view.value?.let { it.clearCache(true); it.destroySoon() }
        _view.value = null
        WebCookies.end(context, turn)
    }

    /** The cookie store is needed no more, or needed by another page: what the site did to the session counts from now on. */
    private fun leave() {
        if (!open) return
        open = false
        val signedIn = SessionCookieJar.LOGIN_COOKIE in cookies
        keepCookies()
        if (container.accounts.active.value != account) return
        // It took the login away: a deactivated account, or one that was signed out there.
        if (signedIn && !container.accounts.cookieJar.hasLoginCookie()) container.report(ExtractorException.SessionExpired())
        // It only asked for the password: whether the session is over, it says itself.
        else if (signedOut) container.checkSession()
    }

    private companion object {
        const val FORM_TRIES = 24
        /** The settings are drawn by a script; every other page is complete when it has loaded. */
        const val FORM_THERE_JS = "!document.querySelector('v-settings-page, .settings-index-page') || !!document.querySelector('.settings-form, .settings-subpage')"
    }
}

/**
 * One of the site's own forms, signed in with the active account. It looks like the browser tab that opens for links to other
 * sites, but it is a page of the app, because the browser doesn't know the account; its menu leads to the real browser. Only
 * the site and its captcha load, without ads, menus and footer. Changed
 * cookies go back to the account, and the WebView forgets everything when this leaves the screen. Privacy mode keeps the
 * account out of everything, so there it only says so.
 *
 * [onDone]: the site is finished with the form; go back. [origin]: the site's address, for its other languages.
 */
@Composable
fun SitePage(form: SiteForm, onDone: () -> Unit, modifier: Modifier = Modifier, origin: String = WebGuard.ORIGIN) =
    SiteFrame(origin + form.path, form, stringResource(form.title), onDone, modifier)

/**
 * The same for any other page of the site that the app has no screen for, such as voting in a contest. [title]: what the bar
 * calls it. [path]: a path or a
 * whole address. One that isn't the site's own is opened as a link ([Links.open]) instead.
 */
@Composable
fun SitePage(path: String, title: String, onDone: () -> Unit, modifier: Modifier = Modifier, origin: String = WebGuard.ORIGIN) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val address = remember(path, origin) { siteAddress(path, origin) }
    if (address != null) SiteFrame(address, null, title, onDone, modifier) else LaunchedEffect(path) { Links.open(context, path); done() }
}

@Composable
private fun SiteFrame(address: String, form: SiteForm?, title: String, onDone: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val c = context.container
    val done by rememberUpdatedState(onDone)
    val private by c.privateMode.on.collectAsState()
    if (private) {
        LaunchedEffect(Unit) { c.mayChange(); done() }
        return
    }
    val scope = rememberCoroutineScope()
    val page = remember(context, address) { SitePageState(c, context, scope, address, form) }
    DisposableEffect(page) { page.open(); onDispose { page.close() } }
    val step by page.step.collectAsState()
    val view by page.view.collectAsState()
    val elsewhere by page.elsewhere.collectAsState()
    val noBrowser = stringResource(R.string.links_no_browser)
    LaunchedEffect(step) { if (step == SitePageState.Step.Done) done() }
    BackFirst(enabled = view?.canGoBack() == true && step != SitePageState.Step.Loading) { if (!page.back()) done() }

    val at by page.at.collectAsState()
    val progress by page.progress.collectAsState()
    Column(modifier.fillMaxSize()) {
    PageBar(title, at, onClose = done, onReload = page::retry) { if (!Links.browser(context, at)) c.playback.message(noBrowser) }
    // Its place stays, so that the page doesn't jump.
    Box(Modifier.fillMaxWidth().height(2.dp)) { if (progress < 100 && step !is SitePageState.Step.Failed) LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxSize(), drawStopIndicator = {}) }
    Box(Modifier.fillMaxWidth().weight(1f)) {
        view?.let { v -> key(v) { AndroidView(factory = { v }, modifier = Modifier.fillMaxSize().imePadding()) } }
        // Over the page, not instead of it: it loads underneath, and nobody can tap on what isn't ready.
        if (step != SitePageState.Step.Shown) Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            ) {
                when (val s = step) {
                    is SitePageState.Step.Failed -> {
                        Text(if (s.code == null) stringResource(R.string.site_page_error) else stringResource(R.string.site_page_error_code, s.code), textAlign = TextAlign.Center)
                        OutlinedButton(onClick = page::retry) { Text(stringResource(R.string.site_page_retry)) }
                    }
                    SitePageState.Step.NoWebView -> Text(stringResource(R.string.site_page_no_webview), textAlign = TextAlign.Center)
                    else -> {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.site_page_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    }
    elsewhere?.let { link ->
        AlertDialog(
            onDismissRequest = { page.elsewhere.value = null },
            text = { Text(stringResource(R.string.site_page_elsewhere, link.host.orEmpty())) },
            confirmButton = { TextButton(onClick = { page.elsewhere.value = null; Links.browser(context, link.toString()) }) { Text(stringResource(R.string.site_page_browser)) } },
            dismissButton = { TextButton(onClick = { page.elsewhere.value = null }) { Text(stringResource(R.string.site_page_stay)) } },
        )
    }
}

/** The bar of a browser tab: close, what the page is and where, and what can be done with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageBar(title: String, address: String, onClose: () -> Unit, onReload: () -> Unit, onBrowser: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val host = Uri.parse(address).host.orEmpty().removePrefix("www.")
    TopAppBar(
        title = {
            Column {
                Text(title.ifBlank { host }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (title.isNotBlank()) Text(host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        },
        navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Default.Close, stringResource(R.string.common_close)) } },
        actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.site_page_reload)) }, onClick = { menu = false; onReload() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.site_page_browser)) }, onClick = { menu = false; onBrowser() })
                }
            }
        },
        expandedHeight = TopAppBarDefaults.TopAppBarExpandedHeight * LocalDensity.current.fontScale.coerceIn(1f, 2f),
        // The page around it has kept clear of the status bar already.
        windowInsets = WindowInsets(0),
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    )
}
