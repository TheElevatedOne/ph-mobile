package red.elevated.phmobile.login

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import red.elevated.phmobile.extractor.parser.LoginResult
import kotlinx.coroutines.withTimeout
import red.elevated.phmobile.extractor.filter.FilterEngine
import red.elevated.phmobile.extractor.filter.RequestFilter
import java.io.ByteArrayInputStream
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.http.SessionCookieJar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import org.json.JSONObject
import kotlin.coroutines.resume

sealed interface LoginStatus {
    data object Idle : LoginStatus
    data class Working(val step: String) : LoginStatus
    /** Captcha / 2FA / unknown form: the user finishes in the visible WebView. */
    data class NeedsUser(val reason: String) : LoginStatus
    data class Failed(val message: String) : LoginStatus
    data class Success(val username: String) : LoginStatus
}

/**
 * Sign-in (docs/site-map.md §2).
 *
 * 1. Native: [red.elevated.phmobile.extractor.SiteApi.login] posts the homepage form's hidden fields plus the
 *    credentials to `/front/authenticate`, exactly like the site's login-form.js; cookies land in the jar.
 * 2. Fallback, only when the site wants a browser (2FA, captcha) or the form can't be read: a visible
 *    WebView on the mobile `/login` page, pre-filled; the `il` cookie is copied over once it appears.
 *
 * The password only ever lives in memory (and the JS call in the fallback); it is never logged.
 */
class WebLogin(private val container: AppContainer, private val scope: CoroutineScope) {
    private val _status = MutableStateFlow<LoginStatus>(LoginStatus.Idle)
    val status: StateFlow<LoginStatus> = _status.asStateFlow()

    private var webView: WebView? = null
    private var job: Job? = null
    private var pageLoaded: (() -> Unit)? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun createWebView(context: Context): WebView = WebView(context).also { wv ->
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        // Mobile UA so the fallback page fits the phone (the desktop page rendered cut off).
        wv.settings.userAgentString = WebSettings.getDefaultUserAgent(context).replace("; wv", "")
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
        // No pop-ups / pop-unders: window.open never creates a window.
        wv.settings.setSupportMultipleWindows(false)
        wv.settings.javaScriptCanOpenWindowsAutomatically = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(wv, HIDE_AGE_POPUP_JS + cosmeticJs(), setOf("https://*.pornhub.com", "https://pornhub.com"))
        }
        wv.webViewClient = object : WebViewClient() {
            /** Ad blocking: host allowlist + uBlock Origin's lists. Blocked requests get an empty 204. */
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                val type = when {
                    request.isForMainFrame -> FilterEngine.Type.DOCUMENT
                    request.requestHeaders["Accept"]?.startsWith("text/css") == true -> FilterEngine.Type.STYLESHEET
                    request.requestHeaders["Accept"]?.startsWith("image/") == true -> FilterEngine.Type.IMAGE
                    else -> FilterEngine.guessType(url)
                }
                val blocked = RequestFilter.shouldBlock(url) ||
                    container.filters.engine.value?.shouldBlock(url, PAGE_HOST, type) == true
                return if (blocked) WebResourceResponse("text/plain", "utf-8", 204, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))) else null
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Stay on the site; never follow ads, cam/affiliate links or interstitials out of the login page.
                return RequestFilter.shouldBlock(request.url.toString())
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                view.evaluateJavascript(HIDE_AGE_POPUP_JS + cosmeticJs(), null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(HIDE_AGE_POPUP_JS + cosmeticJs() + ESSENTIAL_COOKIES_JS, null)
                pageLoaded?.invoke()
                pageLoaded = null
            }
        }
        webView = wv
    }

    /** Injects uBO's cosmetic rules for the site plus our own selectors, and neuters window.open. */
    private fun cosmeticJs(): String {
        val css = RequestFilter.HIDE_CSS + "\n" + (container.filters.engine.value?.cosmeticCss(PAGE_HOST) ?: "")
        return """
            (function(){
              try {
                window.open = function(){ return null; };
                var s = document.getElementById('phm-adblock');
                if (!s) { s = document.createElement('style'); s.id = 'phm-adblock'; (document.head || document.documentElement).appendChild(s); }
                s.textContent = ${JSONObject.quote(css)};
              } catch (e) {}
            })();
        """
    }

    fun destroy() {
        job?.cancel()
        webView?.destroy()
        webView = null
    }

    fun start(username: String, password: String, remember: Boolean) {
        job?.cancel()
        job = scope.launch {
            val keep = if (remember) password else null
            try {
                _status.value = LoginStatus.Working("Signing in…")
                container.accounts.beginLogin()
                val result = try {
                    withContext(Dispatchers.IO) { withTimeout(NATIVE_TIMEOUT_MS) { container.api.login(username, password) } }
                } catch (e: ExtractorException.ParseFailure) {
                    LoginResult.NeedsBrowser("The sign-in form changed. Finish signing in below.")
                }
                when (result) {
                    is LoginResult.Success -> finish(keep, fromWebView = false, knownUsername = result.username)
                    is LoginResult.Rejected -> _status.value = LoginStatus.Failed(mapError(result.message))
                    is LoginResult.NeedsBrowser -> browserLogin(username, password, keep, result.reason)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ExtractorException) {
                _status.value = LoginStatus.Failed(red.elevated.phmobile.ui.components.errorMessage(e))
            } catch (e: Exception) {
                _status.value = LoginStatus.Failed(e.message ?: "Sign-in failed")
            }
        }
    }

    private suspend fun browserLogin(username: String, password: String, keep: String?, reason: String) {
        val wv = webView ?: run { _status.value = LoginStatus.Failed(reason); return }
        container.accounts.beginLogin()
        _status.value = LoginStatus.NeedsUser(reason)
        prepareCookies()
        loadAndWait(wv, LOGIN_URL)
        // Pre-fill only; the user submits after reading the page (2FA / captcha need them anyway).
        eval(wv, fillScript(username, password, submit = reason.isBlank()))
        awaitOutcome(wv, keep)
    }

    /** Continue after the user solved a captcha/2FA in the visible WebView. */
    fun cancel() {
        job?.cancel()
        _status.value = LoginStatus.Idle
    }

    private suspend fun awaitOutcome(wv: WebView, rememberedPassword: String?) {
        val deadline = System.currentTimeMillis() + AUTO_TIMEOUT_MS
        while (true) {
            if (hasLoginCookie()) {
                finish(rememberedPassword, fromWebView = true)
                return
            }
            // evaluateJavascript returns the JS string JSON-encoded, so unquote once before parsing.
            val probe = runCatching { JSONObject(unquote(eval(wv, PROBE_JS))) }.getOrNull()
            val needsUser = _status.value is LoginStatus.NeedsUser
            when {
                probe == null -> Unit
                probe.optBoolean("captcha") && !needsUser ->
                    _status.value = LoginStatus.NeedsUser("The site wants a captcha. Solve it below; sign-in continues automatically.")
                probe.optBoolean("twofa") && !needsUser ->
                    _status.value = LoginStatus.NeedsUser("Enter the verification code below; sign-in continues automatically.")
                probe.optString("error").isNotBlank() && !needsUser -> {
                    _status.value = LoginStatus.Failed(mapError(probe.optString("error")))
                    return
                }
            }
            if (!needsUser && System.currentTimeMillis() > deadline) {
                _status.value = LoginStatus.NeedsUser("Sign-in did not finish on its own. Complete it below.")
            }
            delay(700)
        }
    }

    private suspend fun finish(rememberedPassword: String?, fromWebView: Boolean, knownUsername: String = "") {
        _status.value = LoginStatus.Working("Loading your account…")
        if (fromWebView) copyCookiesToJar()
        val name = knownUsername.ifBlank {
            try {
                withContext(Dispatchers.IO) { container.api.currentUser().username }
            } catch (e: ExtractorException) {
                _status.value = LoginStatus.Failed("Signed in, but the account page could not be read: ${e.message}")
                return
            }
        }
        container.accounts.completeLogin(name, rememberedPassword)
        _status.value = LoginStatus.Success(name)
        container.onLoggedIn()
    }

    private fun mapError(text: String): String = when {
        text.contains("password", true) || text.contains("incorrect", true) || text.contains("invalid", true) ->
            "Wrong username or password."
        text.contains("too many", true) || text.contains("try again later", true) -> "Too many attempts. Try again later."
        else -> text
    }

    private fun prepareCookies() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        // Suppress the site's 18+ popup: the in-app confirmation was already given to get here.
        for (c in listOf("accessAgeDisclaimerPH=1", "cookieConsent=1")) {
            cm.setCookie("https://www.pornhub.com", "$c; Domain=.pornhub.com; Path=/; Secure")
        }
        cm.flush()
    }

    private fun hasLoginCookie(): Boolean =
        CookieManager.getInstance().getCookie(START_URL)?.split(';')?.any { it.trim().startsWith("${SessionCookieJar.LOGIN_COOKIE}=") } == true

    /** WebView only exposes name=value; give them sane lifetimes (login cookie ≈ 6 months, as observed). */
    private fun copyCookiesToJar() {
        val raw = CookieManager.getInstance().getCookie(START_URL).orEmpty()
        val now = System.currentTimeMillis()
        val cookies = raw.split(';').mapNotNull { part ->
            val name = part.substringBefore('=').trim().ifEmpty { return@mapNotNull null }
            // The WebView used the mobile site; the app's requests must keep forcing the desktop markup.
            if (name == "platform") return@mapNotNull null
            val value = part.substringAfter('=', "").trim()
            val life = if (name == SessionCookieJar.LOGIN_COOKIE) 180L else 365L
            Cookie.Builder().name(name).value(value).domain(SessionCookieJar.SITE_DOMAIN).path("/")
                .expiresAt(now + life * 24 * 3600 * 1000).secure().build()
        }
        container.accounts.cookieJar.replaceAll(cookies)
    }

    private suspend fun loadAndWait(wv: WebView, url: String) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            pageLoaded = { if (cont.isActive) cont.resume(Unit) }
            wv.loadUrl(url)
        }
        delay(800) // let the page's own scripts attach their handlers
    }

    private suspend fun eval(wv: WebView, js: String): String = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont -> wv.evaluateJavascript(js) { if (cont.isActive) cont.resume(it ?: "null") } }
    }

    private fun unquote(s: String): String =
        if (s.startsWith("\"")) runCatching { org.json.JSONTokener(s).nextValue() as String }.getOrDefault(s) else s

    private fun fillScript(username: String, password: String, submit: Boolean) = """
        (function(u, p, s){
          function vis(e){ return !!(e && (e.offsetWidth || e.offsetHeight || e.getClientRects().length)); }
          var pw = document.querySelector('form input[type=password]');
          if (!pw) {
            var opener = document.querySelector('[data-label="login"], .js-loginModal, #headerLoginLink, a[href*="/login"], .signIn, [data-entrycode*="Login"]');
            if (opener) opener.click();
            pw = document.querySelector('form input[type=password]');
          }
          if (!pw) return 'NO_FORM';
          var f = pw.form;
          var user = f.querySelector('input[name=email], input[name=username], input[type=email], input[type=text]');
          if (!user) return 'NO_USER_FIELD';
          function set(el, v){
            var d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
            d.set.call(el, v);
            el.dispatchEvent(new Event('input', {bubbles:true}));
            el.dispatchEvent(new Event('change', {bubbles:true}));
          }
          set(user, u); set(pw, p);
          var rem = f.querySelector('input[type=checkbox][name*=remember]');
          if (rem && !rem.checked) rem.click();
          var sb = f.querySelector('button[type=submit], input[type=submit], .js-loginSubmit, #submit');
          if (!s) return 'FILLED';
          if (sb) sb.click(); else if (f.requestSubmit) f.requestSubmit(); else f.submit();
          return 'SUBMITTED';
        })(${JSONObject.quote(username)}, ${JSONObject.quote(password)}, $submit)
    """.trimIndent()

    companion object {
        const val START_URL = "https://www.pornhub.com/"
        /** Mobile sign-in page (seen in www.pornhub.com-mobile2.har). */
        private const val LOGIN_URL = "https://www.pornhub.com/login"
        private const val NATIVE_TIMEOUT_MS = 30_000L
        private const val PAGE_HOST = "www.pornhub.com"
        private const val AUTO_TIMEOUT_MS = 20_000L

        /** Hides the site's 18+ modal(s) and unlocks scrolling. Injected only after the in-app confirmation. */
        const val HIDE_AGE_POPUP_JS = """
            (function(){
              try {
                document.cookie = 'accessAgeDisclaimerPH=1; path=/; domain=.pornhub.com; secure';
                var css = '#js-ageDisclaimerModal, #age-disclaimer-app, .ageDisclaimerModal, #modalWrapMTubes { display:none !important; } html, body { overflow:auto !important; }';
                var s = document.getElementById('phm-hide-age');
                if (!s) { s = document.createElement('style'); s.id = 'phm-hide-age'; s.textContent = css; (document.head || document.documentElement).appendChild(s); }
              } catch (e) {}
            })();
        """

        /**
         * The site's cookie banner covers the sign-in form. Press its own "Accept Only Essential Cookies"
         * button (the minimal choice), found by text since the banner markup was not captured.
         */
        private const val ESSENTIAL_COOKIES_JS = """
            (function(){
              try {
                var tries = 0;
                (function look(){
                  var b = Array.prototype.slice.call(document.querySelectorAll('button, a, [role=button]'))
                    .filter(function(e){ return /only essential/i.test(e.textContent || ''); })[0];
                  if (b) { b.click(); return; }
                  if (++tries < 10) setTimeout(look, 500);
                })();
              } catch (e) {}
            })();
        """

        private const val PROBE_JS = """
            (function(){
              function vis(e){ if (!e) return false; var st = getComputedStyle(e); return st.display !== 'none' && st.visibility !== 'hidden' && (e.offsetWidth > 0 || e.offsetHeight > 0); }
              var frames = Array.prototype.slice.call(document.querySelectorAll('iframe[src*="recaptcha"][src*="bframe"], iframe[src*="hcaptcha"], iframe[src*="challenges.cloudflare"]'));
              var captcha = frames.some(function(f){ return vis(f) && f.offsetHeight > 100; });
              var twofa = Array.prototype.slice.call(document.querySelectorAll('input[autocomplete="one-time-code"], input[name*="verification"], input[name*="2fa"], input[name="code"]')).some(vis);
              var err = null;
              var cands = document.querySelectorAll('form .error, form .errorMessage, form [class*="error"], .loginError, .js-loginError');
              for (var i = 0; i < cands.length; i++) { var t = (cands[i].textContent || '').trim(); if (vis(cands[i]) && t.length > 2 && t.length < 200) { err = t; break; } }
              return JSON.stringify({captcha: captcha, twofa: twofa, error: err});
            })()
        """
    }
}
