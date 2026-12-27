package red.elevated.phmobile.ui.web

import android.content.Context
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.http.SessionCookieJar
import red.elevated.phmobile.ui.LinkRules
import red.elevated.phmobile.ui.Links

/** The site's own forms that the app shows as they are, because the site guards them with a captcha. */
enum class SiteForm(@param:StringRes val title: Int, val path: String) {
    PASSWORD(R.string.site_form_password, "/settings/password"),
    EMAIL(R.string.site_form_email, "/settings/email_address"),
    USERNAME(R.string.site_form_username, "/settings/username"),
    /** The site's warning and its button; the deletion itself is a page of its own that this one leads to. */
    DEACTIVATE(R.string.site_form_deactivate, "/settings/deactivate_account"),
}

/** What a [SitePage] shows. Main thread only. */
private class SitePageState(private val container: AppContainer, private val context: Context, private val scope: CoroutineScope, private val address: String) {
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
    /** The address of a link that leaves the site, until the user decides about it. */
    val elsewhere = MutableStateFlow<Uri?>(null)

    private val account = container.accounts.active.value
    private var cookies: Map<String, String> = emptyMap()
    private var failed = false
    private var job: Job? = null

    private val rules = WebGuard({ container.filters.engine.value })
    // The app has the title and the way back. On wide screens the site puts its whole settings list beside the form.
    private val client = object : SiteWebClient(container, rules, "$SITE_CHROME, .subpage-header, .desktop-column-1, .desktop-column-2") {
        override fun onStarted(view: WebView, url: String) {
            failed = false
            job?.cancel()
            _step.value = Step.Loading
        }

        override fun onLoaded(view: WebView, url: String) {
            if (failed) return
            keepCookies()
            val path = Uri.parse(url).path.orEmpty()
            if (path.isEmpty() || path == "/" || path.startsWith("/login")) { _step.value = Step.Done; return }
            job?.cancel()
            job = scope.launch {
                // The form is put together by a script after the page has loaded.
                for (i in 1..FORM_TRIES) { if (view.run(FORM_THERE_JS) == "true") break; delay(250) }
                _step.value = Step.Shown
            }
        }

        override fun onFailed(view: WebView, url: String, code: Int?) {
            failed = true
            job?.cancel()
            _step.value = Step.Failed(code)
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
        WebCookies.begin(context, container.accounts.cookieJar.all())
        cookies = WebCookies.read()
        v.webChromeClient = WebChromeClient() // the site's "are you sure?" boxes
        _view.value = v
        v.loadUrl(address)
    }

    fun retry() {
        val v = _view.value ?: return open()
        _step.value = Step.Loading
        v.loadUrl(v.url?.takeIf(rules::allowsPage) ?: address)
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
        val v = _view.value ?: return
        _view.value = null
        val signedIn = SessionCookieJar.LOGIN_COOKIE in cookies
        keepCookies()
        v.stopLoading()
        v.clearCache(true)
        android.os.Handler(android.os.Looper.getMainLooper()).post { v.destroy() }
        WebCookies.end(context)
        // The site ended the session: a deactivated account, or one that was signed out there.
        if (signedIn && container.accounts.active.value == account && !container.accounts.cookieJar.hasLoginCookie()) container.report(ExtractorException.SessionExpired())
    }

    private companion object {
        const val FORM_TRIES = 24
        /** The settings are drawn by a script; every other page is complete when it has loaded. */
        const val FORM_THERE_JS = "!document.querySelector('v-settings-page, .settings-index-page') || !!document.querySelector('.settings-form, .settings-subpage')"
    }
}

/**
 * One of the site's own forms inside the app, signed in with the active account: the content of a page whose title and
 * back arrow are the app's ([SiteForm.title]). Only the site and its captcha load, without ads, menus and footer. Changed
 * cookies go back to the account, and the WebView forgets everything when this leaves the screen.
 *
 * [onDone]: the site is finished with the form; go back. [origin]: the site's address, for its other languages.
 */
@Composable
fun SitePage(form: SiteForm, onDone: () -> Unit, modifier: Modifier = Modifier, origin: String = WebGuard.ORIGIN) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val page = remember(context, form) { SitePageState(context.container, context, scope, origin + form.path) }
    DisposableEffect(page) { page.open(); onDispose { page.close() } }
    val step by page.step.collectAsState()
    val view by page.view.collectAsState()
    val elsewhere by page.elsewhere.collectAsState()
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(step) { if (step == SitePageState.Step.Done) done() }
    BackHandler(enabled = view?.canGoBack() == true && step != SitePageState.Step.Loading) { if (!page.back()) done() }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        view?.let { v ->
            AndroidView(factory = { v }, modifier = Modifier.fillMaxSize().alpha(if (step == SitePageState.Step.Shown) 1f else 0f))
        }
        when (val s = step) {
            SitePageState.Step.Loading, SitePageState.Step.Done -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text(stringResource(R.string.site_page_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SitePageState.Step.NoWebView -> Problem(stringResource(R.string.site_page_no_webview), null)
            is SitePageState.Step.Failed -> Problem(if (s.code == null) stringResource(R.string.site_page_error) else stringResource(R.string.site_page_error_code, s.code), page::retry)
            SitePageState.Step.Shown -> Unit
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

@Composable
private fun Problem(text: String, onRetry: (() -> Unit)?) {
    Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(text, textAlign = TextAlign.Center)
        if (onRetry != null) OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.site_page_retry)) }
    }
}
