package red.elevated.phmobile.login

import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.R
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.parser.LoginResult
import red.elevated.phmobile.ui.web.CookieText
import red.elevated.phmobile.ui.web.WebCookies
import red.elevated.phmobile.ui.web.WebGuard

/** Words of the sign-in, put together when they are shown, so that they are in the app's language. */
sealed interface LoginText {
    data class Own(@param:StringRes val id: Int, val args: List<String> = emptyList()) : LoginText
    /** What the site itself said. */
    data class Site(val words: String) : LoginText
    data class Error(val cause: Throwable) : LoginText

    companion object {
        fun of(@StringRes id: Int, vararg args: String) = Own(id, args.toList())
    }
}

@Composable
fun LoginText.words(): String = when (this) {
    is LoginText.Own -> stringResource(id, *args.toTypedArray())
    is LoginText.Site -> words
    is LoginText.Error -> LocalContext.current.errorText(cause)
}

sealed interface LoginStatus {
    data object Idle : LoginStatus
    data class Working(val step: LoginText) : LoginStatus
    /** A page is in front and the user goes on there: a captcha, a two-step code, or Google's, X's or Discord's own page. */
    data class InBrowser(val hint: LoginText, val host: String) : LoginStatus
    data class Failed(val message: LoginText) : LoginStatus
    /** Google, X or Discord gave no session. [notInApps]: because it doesn't allow signing in inside an app. */
    data class Refused(val provider: SignInProvider, val notInApps: Boolean, val words: String?) : LoginStatus
    data class Success(val username: String) : LoginStatus
}

/**
 * Sign-in (docs/site-map.md §2).
 *
 * With a password:
 * 1. Native: [red.elevated.phmobile.extractor.SiteApi.login] posts the homepage form's hidden fields plus the
 *    credentials to `/front/authenticate`, exactly like the site's login-form.js; cookies land in the jar.
 * 2. Fallback, only when the site wants a browser (two-step code, captcha) or the form can't be read: the site's phone
 *    page `/login` in a WebView, filled in.
 *
 * With Google, X or Discord: the same page in the WebView, where the app presses the site's own button and shows the page
 * that opens ([SignInFlow]).
 *
 * In a WebView the site's login cookie says when it is done: then its cookies go to the app and the WebView forgets
 * everything. The password only ever lives in memory (and in the page it is filled into); it is never logged.
 */
class WebLogin(private val container: AppContainer, private val context: Context, private val scope: CoroutineScope) {
    private val _status = MutableStateFlow<LoginStatus>(LoginStatus.Idle)
    val status: StateFlow<LoginStatus> = _status.asStateFlow()

    /** There while a page is needed. The screen keeps it behind the form until the status is [LoginStatus.InBrowser]. */
    private val _browser = MutableStateFlow<SignInBrowser?>(null)
    private var turn = 0
    val browser: StateFlow<SignInBrowser?> = _browser.asStateFlow()

    private var job: Job? = null
    private var flow: SignInFlow? = null
    private val now: Long get() = SystemClock.elapsedRealtime()

    fun start(username: String, password: String, remember: Boolean) = begin {
        val keep = if (remember) password else null
        _status.value = LoginStatus.Working(LoginText.of(R.string.login_step_signing_in))
        container.accounts.beginLogin()
        val result = try {
            withContext(Dispatchers.IO) { withTimeout(NATIVE_TIMEOUT_MS) { container.api.login(username, password) } }
        } catch (e: ExtractorException.ParseFailure) {
            AppLog.w("sign-in", "form not read", e)
            null
        } catch (e: TimeoutCancellationException) {
            return@begin failed(R.string.login_error_load)
        }
        when (result) {
            is LoginResult.Success -> finish(keep, result.username)
            is LoginResult.Rejected -> _status.value = LoginStatus.Failed(words(result.message))
            is LoginResult.NeedsBrowser -> inBrowser(username, password, keep, hint(result.reason))
            null -> inBrowser(username, password, keep, LoginText.of(R.string.login_web_form_changed))
        }
    }

    fun start(provider: SignInProvider) = begin {
        AppLog.i("sign-in", "with ${provider.label}")
        container.accounts.beginLogin()
        val steps = SignInFlow(provider, now)
        _status.value = shown(steps)
        flow = steps
        val b = open(provider, SignInProvider.CONSENT) ?: return@begin
        var seen = steps.step
        while (true) {
            if (WebCookies.hasLogin()) return@begin finishFromBrowser { name -> container.accounts.rememberedPassword(name) }
            if (steps.wantsPress && b.press()) steps.pressed(now)
            if (steps.step is SignInFlow.Step.AtProvider && b.runInFront(NOT_IN_APPS_JS) == "true") steps.providerRefused(now)
            if (steps.siteTurn) pageState(b)?.let { steps.site(it, now) }
            steps.tick(now)
            val step = steps.step
            if (step != seen) {
                seen = step
                if (step is SignInFlow.Step.Refused) return@begin refused(provider, step)
                if (step == SignInFlow.Step.NotLoaded) return@begin failed(R.string.login_error_load)
                if (step == SignInFlow.Step.PressYourself) b.closeWindow() // it opened, but stayed empty
                _status.value = shown(steps)
            }
            delay(POLL_MS)
        }
    }

    private fun shown(flow: SignInFlow): LoginStatus {
        val name = flow.provider.label
        return when (val s = flow.step) {
            is SignInFlow.Step.AtProvider -> LoginStatus.InBrowser(LoginText.of(R.string.login_provider_page, name), s.host)
            SignInFlow.Step.PressYourself -> LoginStatus.InBrowser(LoginText.of(R.string.login_provider_press, name), WebGuard.SITE_HOST)
            is SignInFlow.Step.Asks -> LoginStatus.InBrowser(hint(s.state) ?: LoginText.of(R.string.login_provider_more), WebGuard.SITE_HOST)
            SignInFlow.Step.Waiting -> LoginStatus.Working(LoginText.of(R.string.login_provider_waiting))
            else -> LoginStatus.Working(LoginText.of(R.string.login_provider_opening, name))
        }
    }

    private fun begin(block: suspend () -> Unit) {
        job?.cancel()
        closeBrowser()
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w("sign-in", "failed", e)
                closeBrowser()
                _status.value = LoginStatus.Failed(if (e is ExtractorException) LoginText.Error(e) else LoginText.of(R.string.login_error_other))
            }
        }
    }

    /** The site's own page for what only a browser can do; filled in, and the user presses the button there. */
    private suspend fun inBrowser(username: String, password: String, keep: String?, reason: LoginText) {
        container.accounts.beginLogin()
        val b = open(null, WebCookies.ESSENTIAL) ?: return
        _status.value = LoginStatus.InBrowser(reason, WebGuard.SITE_HOST)
        var filled = false
        while (true) {
            if (WebCookies.hasLogin()) return finishFromBrowser { keep }
            if (!filled) filled = b.run(fillScript(username, password)) == "yes"
            pageState(b)?.let { state -> hint(state)?.let { _status.value = LoginStatus.InBrowser(it, WebGuard.SITE_HOST) } }
            delay(POLL_MS)
        }
    }

    private fun open(provider: SignInProvider?, consent: Int): SignInBrowser? {
        val b = SignInBrowser.create(context, container, provider, events)
        if (b == null) {
            _status.value = LoginStatus.Failed(LoginText.of(R.string.login_error_no_webview))
            return null
        }
        turn = WebCookies.begin(context, consent = consent)
        b.setInFront(false)
        _browser.value = b
        b.load(LOGIN_URL)
        return b
    }

    private val events = object : SignInBrowser.Events {
        override fun onPage(url: String, inWindow: Boolean) { flow?.page(url, inWindow, now) }
        override fun onLoaded(url: String, inWindow: Boolean) { if (!inWindow) flow?.siteLoaded() }
        override fun onWindow(open: Boolean) { if (open) flow?.windowOpened() else flow?.windowClosed(now) }
        override fun onMessage(text: String) { flow?.site(PageState(error = text), now) }
        override fun onFailed() {
            val f = flow
            if (f != null) f.failed(now) else if (_browser.value != null) { job?.cancel(); failed(R.string.login_error_load) }
        }
    }

    /** Ends what is going on and goes back to the form. */
    fun cancel() {
        job?.cancel()
        closeBrowser()
        _status.value = LoginStatus.Idle
    }

    /** Back in the page that is in front; from its first page back to the form. */
    fun back() {
        if (_browser.value?.back() == true) return
        // Who leaves Google's page has often read there that this browser or app is not wanted: say what works instead.
        val leftGoogle = flow?.let { it.provider == SignInProvider.GOOGLE && it.step is SignInFlow.Step.AtProvider } == true
        cancel()
        if (leftGoogle) _status.value = LoginStatus.Refused(SignInProvider.GOOGLE, notInApps = false, words = null)
    }

    fun destroy() {
        job?.cancel()
        closeBrowser()
    }

    private fun closeBrowser() {
        flow = null
        val b = _browser.value ?: return
        _browser.value = null
        b.close()
        WebCookies.end(context, turn)
    }

    private fun failed(@StringRes id: Int) {
        closeBrowser()
        _status.value = LoginStatus.Failed(LoginText.of(id))
    }

    private fun refused(provider: SignInProvider, step: SignInFlow.Step.Refused) {
        AppLog.i("sign-in", "${provider.label}: no session, notInApps=${step.notInApps}")
        closeBrowser()
        _status.value = LoginStatus.Refused(provider, step.notInApps, step.words)
    }

    /** The WebView has a session: its cookies go to the app, then the account's name is read with them. */
    private suspend fun finishFromBrowser(password: (username: String) -> String?) {
        val time = System.currentTimeMillis()
        container.accounts.cookieJar.replaceAll(WebCookies.read().map { (name, value) -> CookieText.cookie(name, value, time) })
        closeBrowser()
        _status.value = LoginStatus.Working(LoginText.of(R.string.login_step_account))
        val name = try {
            withContext(Dispatchers.IO) { container.api.currentUser().username }
        } catch (e: ExtractorException) {
            AppLog.w("sign-in", "account page", e)
            _status.value = LoginStatus.Failed(LoginText.of(R.string.login_error_account))
            return
        }
        finish(password(name), name)
    }

    private fun finish(password: String?, username: String) {
        container.accounts.completeLogin(username, password)
        _status.value = LoginStatus.Success(username)
        container.onLoggedIn()
    }

    private suspend fun pageState(b: SignInBrowser): PageState? = runCatching {
        val o = JSONObject(b.run(STATE_JS))
        PageState(o.optString("error").ifBlank { null }, o.optBoolean("captcha"), o.optBoolean("code"), o.optBoolean("question"))
    }.getOrNull()

    /** The site answers in English on this address, whatever language its pages are in. */
    private fun words(message: String): LoginText = when {
        listOf("password", "incorrect", "invalid").any { message.contains(it, true) } -> LoginText.of(R.string.login_error_wrong)
        listOf("too many", "try again later").any { message.contains(it, true) } -> LoginText.of(R.string.login_error_too_many)
        message.isBlank() -> LoginText.of(R.string.login_error_other)
        else -> LoginText.Site(message)
    }

    /** What to do on the page, from the extractor's reason for wanting one. */
    private fun hint(reason: String): LoginText = LoginText.of(
        when {
            reason.contains("verification", true) -> R.string.login_web_code
            reason.contains("captcha", true) -> R.string.login_web_captcha
            else -> R.string.login_web_unfinished
        },
    )

    private fun hint(state: PageState): LoginText? = when {
        state.captcha -> LoginText.of(R.string.login_web_captcha)
        state.code -> LoginText.of(R.string.login_web_code)
        else -> null
    }

    private fun fillScript(username: String, password: String) = """
        (function(u, p){
          var pw = document.querySelector('form.js-loginForm input[name=password], form input[type=password]');
          if (!pw || !pw.form) return 'no';
          var user = pw.form.querySelector('input[name=email], input[name=username], input[type=email], input[type=text]');
          if (!user) return 'no';
          function set(el, v){
            Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, v);
            el.dispatchEvent(new Event('input', {bubbles:true}));
            el.dispatchEvent(new Event('change', {bubbles:true}));
          }
          set(user, u); set(pw, p);
          var rem = pw.form.querySelector('input[type=checkbox][name*=remember]');
          if (rem && !rem.checked) rem.click();
          return 'yes';
        })(${JSONObject.quote(username)}, ${JSONObject.quote(password)})
    """

    private companion object {
        /** The site's phone page for signing in, with the password form and the three buttons. */
        const val LOGIN_URL = "${WebGuard.ORIGIN}/login"
        const val NATIVE_TIMEOUT_MS = 30_000L
        const val POLL_MS = 600L

        /** Google's error page says it in its text; the page's address does not always. */
        const val NOT_IN_APPS_JS = "(document.body ? document.body.innerText : '').indexOf('${SignInProvider.NOT_IN_APPS}') >= 0"

        /** Reads what the site's sign-in page shows into a [PageState]. */
        const val STATE_JS = """
            (function(){
              function all(q){ return Array.prototype.slice.call(document.querySelectorAll(q)); }
              function vis(e){ if (!e) return false; var s = getComputedStyle(e); return s.display !== 'none' && s.visibility !== 'hidden' && (e.offsetWidth > 0 && e.offsetHeight > 0); }
              var captcha = all('iframe[src*="recaptcha"][src*="bframe"], iframe[src*="hcaptcha"], iframe[src*="challenges.cloudflare"]').some(function(f){ return vis(f) && f.offsetHeight > 100; });
              var code = all('#enterVerificationCode, input[name="verification_code"], input[autocomplete="one-time-code"], input[name*="2fa"], input[name="code"]').some(vis);
              var question = all('input[type=email], input[type=text], input[type=tel], input:not([type])').some(function(e){
                if (!vis(e) || e.closest('header, #searchSection, #searchForm, [role=search]')) return false;
                var box = e.closest('form') || e.parentElement;
                return !box.querySelector('input[type=password], input[name=password]');
              });
              var error = '';
              all('.ssoErrors, .signinError, .twoStepVerificationMessage, form .error, form .errorMessage, .loginError, .js-loginError').some(function(e){
                var t = (e.textContent || '').replace(/\s+/g, ' ').trim();
                if (vis(e) && t.length > 2 && t.length < 300) { error = t; return true; }
                return false;
              });
              return JSON.stringify({ captcha: captcha, code: code, question: question, error: error });
            })()
        """
    }
}
