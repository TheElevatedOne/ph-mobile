package red.elevated.phmobile.login

import android.content.Context
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.SiteLinks
import red.elevated.phmobile.ui.Links
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors
import red.elevated.phmobile.ui.web.Isolate
import red.elevated.phmobile.ui.web.SITE_CHROME
import red.elevated.phmobile.ui.web.SiteWebClient
import red.elevated.phmobile.ui.web.WebCookies
import red.elevated.phmobile.ui.web.WebGuard
import red.elevated.phmobile.ui.web.run
import red.elevated.phmobile.ui.web.siteWebView

/**
 * The site's "Lost password" form (`/front/lost_password`, docs/site-map.md §2). It has a captcha, so it runs in a WebView
 * that shows nothing but the form, with the address filled in. Main thread only.
 */
class ForgotPassword(private val container: AppContainer, private val context: Context, private val scope: CoroutineScope) {
    sealed interface Step {
        /** The app asks for the address. */
        data object Address : Step
        data object Loading : Step
        /** The site's form is on the screen. [error]: what the site did not accept last time. */
        data class Form(val error: String? = null) : Step
        data object Sending : Step
        /** Sent. [words]: what the site said about it. */
        data class Answer(val words: String?) : Step
        /** [noWebView]: the phone has none, so trying again doesn't help. */
        data class Failed(val noWebView: Boolean) : Step
    }

    private val _step = MutableStateFlow<Step>(Step.Address)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val _view = MutableStateFlow<WebView?>(null)
    val view: StateFlow<WebView?> = _view.asStateFlow()

    private var email = ""
    private var job: Job? = null

    private val rules = WebGuard({ container.filters.engine.value })
    private val client = object : SiteWebClient(container, rules, SITE_CHROME) {
        /** The form was on the screen, so this is its answer coming. */
        override fun onStarted(view: WebView, url: String) {
            if (_step.value !is Step.Form) return
            _step.value = Step.Sending
            job?.cancel()
            job = scope.launch { delay(ANSWER_MS); done(null) }
        }

        override fun onLoaded(view: WebView, url: String) {
            if (!SiteLinks.isSiteHost(android.net.Uri.parse(url).host)) return
            job?.cancel()
            job = scope.launch { if (_step.value == Step.Sending) readAnswer(view) else showForm(view, null) }
        }

        override fun onFailed(view: WebView, url: String, code: Int?) = fail()
    }

    fun open(address: String) {
        close()
        email = address
        _step.value = Step.Loading
        val v = siteWebView(context, rules, client)
        if (v == null) {
            _step.value = Step.Failed(noWebView = true)
            return
        }
        WebCookies.begin(context)
        _view.value = v
        v.loadUrl(ADDRESS)
    }

    fun retry() = open(email)

    private suspend fun showForm(v: WebView, error: String?) {
        // Everything but the form goes; its heading and introduction are the dialog's.
        repeat(FORM_TRIES) {
            if (v.run(Isolate.js(listOf("#passwordForm"), without = "h1, p")) == "true") {
                v.run(FILL_JS + "(${JSONObject.quote(email)})")
                _step.value = Step.Form(error)
                return
            }
            delay(300)
        }
        fail()
    }

    private suspend fun readAnswer(v: WebView) {
        delay(300) // the page's own script may still put its message in
        val o = runCatching { JSONObject(v.run(ANSWER_JS)) }.getOrNull()
        val error = o?.optString("error")?.ifBlank { null }
        val good = o?.optString("good")?.ifBlank { null }
        when {
            error != null && o.optBoolean("form") -> showForm(v, error)
            error != null -> done(error)
            good != null -> done(good)
            // Without a form and without a message in the usual place, the page's own words are the answer.
            o != null && !o.optBoolean("form") -> done(o.optString("text").ifBlank { null })
            else -> done(null)
        }
    }

    private fun done(words: String?) {
        close()
        _step.value = Step.Answer(words)
    }

    private fun fail() {
        close()
        _step.value = Step.Failed(noWebView = false)
    }

    fun close() {
        job?.cancel()
        val v = _view.value ?: return
        _view.value = null
        v.stopLoading()
        v.clearCache(true)
        // Not right away: most calls that end up here come from the WebView itself, or from the screen that still holds it.
        android.os.Handler(android.os.Looper.getMainLooper()).post { v.destroy() }
        WebCookies.end(context)
    }

    companion object {
        const val ADDRESS = "${WebGuard.ORIGIN}/front/lost_password"
        private const val FORM_TRIES = 10
        /** The site has this long to answer. The e-mail may be on its way all the same. */
        private const val ANSWER_MS = 30_000L

        /** Fills in the address, and wakes the captcha: the site only loads it when the form gets the focus. */
        private const val FILL_JS = """
            (function(address){
              var f = document.getElementById('passwordForm');
              var i = f && f.querySelector('input[name=email]');
              if (!i) return;
              i.value = address;
              i.dispatchEvent(new Event('input', {bubbles:true}));
              i.dispatchEvent(new FocusEvent('focusin', {bubbles:true}));
            })
        """

        private const val ANSWER_JS = """
            (function(){
              function said(q){
                var all = document.querySelectorAll(q);
                for (var i = 0; i < all.length; i++) {
                  var e = all[i], t = (e.innerText || '').replace(/\s+/g, ' ').trim();
                  if (e.offsetHeight > 0 && t.length > 2 && t.length < 400 && !e.querySelector('input')) return t;
                }
                return '';
              }
              var box = document.querySelector('#lostPasswordWrapper, .box-form-lostusername') || document.querySelector('#mobileContainer') || document.body;
              var words = (box.innerText || '').replace(/\s+/g, ' ').trim();
              return JSON.stringify({
                form: !!document.querySelector('#passwordForm input[name=email]'),
                error: said('#passwordForm .error, #lostPasswordWrapper .error, .sectionWrapper .error, .errorMessage'),
                good: said('#passwordForm .success, #lostPasswordWrapper .success, .sectionWrapper .success, .successMessage'),
                text: words.length < 400 ? words : ''
              });
            })()
        """
    }
}

/**
 * Asks for the address of the account, shows the site's form for its captcha, then says in words what the site answered.
 * [email]: what to start with.
 */
@Composable
fun ForgotPasswordDialog(email: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val forgot = remember(context) { ForgotPassword(context.container, context, scope) }
    DisposableEffect(forgot) { onDispose { forgot.close() } }
    val step by forgot.step.collectAsState()
    val view by forgot.view.collectAsState()
    var address by rememberSaveable { mutableStateOf(email.trim().takeIf { '@' in it }.orEmpty()) }
    val usable = address.trim().let { a -> a.indexOf('@') in 1 until a.lastIndex && ' ' !in a }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(dismissOnClickOutside = step == ForgotPassword.Step.Address, usePlatformDefaultWidth = false)) {
        Surface(shape = AlertDialogDefaults.shape, color = AlertDialogDefaults.containerColor, modifier = Modifier.padding(16.dp).widthIn(max = 480.dp).fillMaxWidth()) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(if (step is ForgotPassword.Step.Answer) R.string.forgot_answer else R.string.forgot_title), style = MaterialTheme.typography.headlineSmall)
                when (val s = step) {
                    ForgotPassword.Step.Address -> {
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(stringResource(R.string.forgot_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedTextField(
                                value = address, onValueChange = { address = it }, label = { Text(stringResource(R.string.forgot_email)) }, singleLine = true,
                                shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { if (usable) forgot.open(address.trim()) }),
                            )
                        }
                        Buttons {
                            TextButton(onClick = onDismiss) { Text(stringResource(R.string.login_cancel)) }
                            Button(onClick = { forgot.open(address.trim()) }, enabled = usable, border = accentBorder(), colors = accentButtonColors()) { Text(stringResource(R.string.forgot_continue)) }
                        }
                    }
                    ForgotPassword.Step.Loading, ForgotPassword.Step.Sending, is ForgotPassword.Step.Form -> {
                        val form = s as? ForgotPassword.Step.Form
                        if (form == null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.padding(end = 16.dp).size(24.dp))
                                Text(stringResource(if (s == ForgotPassword.Step.Sending) R.string.forgot_sending else R.string.forgot_loading))
                            }
                        } else {
                            Text(stringResource(R.string.forgot_form), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            form.error?.let { Text(stringResource(R.string.login_refused_answer, it), color = MaterialTheme.colorScheme.error) }
                        }
                        // Tall enough for the captcha's picture puzzle, or as tall as a small screen allows. It loads unseen.
                        Box(Modifier.weight(1f, fill = false)) {
                            view?.let { v -> AndroidView(factory = { v }, modifier = Modifier.fillMaxWidth().height(if (form != null) 560.dp else 1.dp).alpha(if (form != null) 1f else 0f)) }
                        }
                        Buttons { TextButton(onClick = onDismiss) { Text(stringResource(R.string.login_cancel)) } }
                    }
                    is ForgotPassword.Step.Answer -> {
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(s.words ?: stringResource(R.string.forgot_answer_none))
                            Text(stringResource(R.string.forgot_next), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Buttons { Button(onClick = onDismiss, border = accentBorder(), colors = accentButtonColors()) { Text(stringResource(R.string.forgot_done)) } }
                    }
                    is ForgotPassword.Step.Failed -> {
                        Text(stringResource(if (s.noWebView) R.string.login_error_no_webview else R.string.forgot_error_load), color = MaterialTheme.colorScheme.error)
                        Buttons {
                            TextButton(onClick = { if (Links.browser(context, ForgotPassword.ADDRESS)) onDismiss() }) { Text(stringResource(R.string.forgot_browser)) }
                            if (!s.noWebView) TextButton(onClick = { forgot.retry() }) { Text(stringResource(R.string.forgot_retry)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Buttons(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) { content() }
}
