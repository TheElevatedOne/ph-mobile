package red.elevated.phmobile.ui.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import red.elevated.phmobile.vpn.WebExit
import red.elevated.phmobile.container
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.extractor.SiteLinks
import red.elevated.phmobile.extractor.filter.FilterEngine
import red.elevated.phmobile.extractor.filter.RequestFilter
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/**
 * A WebView for the site's own pages: phone layout, no pop-ups, ads blocked by [guard]. Null when the phone has no usable
 * "Android System WebView" (switched off, or being updated right now).
 */
@SuppressLint("SetJavaScriptEnabled")
fun siteWebView(context: Context, guard: WebGuard, client: SiteWebClient): WebView? = try {
    val vpn = context.container.vpn
    WebView(context).apply {
        vpn.web.use()
        ServiceWorkerController.getInstance().setServiceWorkerClient(WorkerGate(context.container))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // Without the WebView mark the site sends its normal phone page, which fits the screen.
        settings.userAgentString = WebSettings.getDefaultUserAgent(context).replace("; wv", "")
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) // the captcha's own cookies
        webViewClient = client
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(this, client.script(), setOf("https://*.pornhub.com", "https://pornhub.com"))
            if (vpn.isTor) client.withoutCalls(this)
        }
        guard.pageHost = WebGuard.SITE_HOST
    }
} catch (e: RuntimeException) { // MissingWebViewPackageException is not public
    AppLog.w("web", "no WebView", e)
    null
}

/** A page's service worker loads by itself, past [SiteWebClient]: what it asks for gets the same rules of the VPN. */
private class WorkerGate(private val container: AppContainer) : ServiceWorkerClient() {
    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
        if (!container.vpn.mayAsk() || !container.vpn.web.isRight()) return WebResourceResponse("text/plain", "utf-8", 503, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        return if (container.vpn.isTor && WebGuard.isSite(request.url.host.orEmpty())) container.torPages.load(request) else null
    }
}

/** Destroys it once its present call is over: most of what ends a WebView comes from one of its own calls, or from the screen that still holds it. */
fun WebView.destroySoon() {
    stopLoading()
    Handler(Looper.getMainLooper()).post { destroy() }
}

/** The site's header, menus, banners and footer around what a phone page is about. The app has its own. */
const val SITE_CHROME = "#cookieBanner, #backgroundLayer, #jsMobileMenuBackground, #mobileHeader, #searchSection, .bottomNav, .eudsaLink, " +
    "#leftMenu, #rightMenu, #welcomeVideoMsg, .js-mainFooter, .pwa-banner, v-flag-modal, #popsByTrafficJunky, #header, .footerContentWrapper"

/** Runs [js] on the page and returns its result as text ("null" when it has none, or when the page doesn't answer any more). */
suspend fun WebView.run(js: String): String = withContext(Dispatchers.Main.immediate) {
    val raw = withTimeoutOrNull(5_000) {
        suspendCancellableCoroutine { cont -> evaluateJavascript(js) { if (cont.isActive) cont.resume(it ?: "null") } }
    } ?: "null"
    // WebView hands results over as JSON, so a text comes with quotes.
    if (raw.startsWith("\"")) runCatching { JSONTokener(raw).nextValue() as String }.getOrDefault(raw) else raw
}

/** Applies [guard] to everything a WebView loads and puts the app's style on the site's pages. Pages of other sites are left as they are. */
open class SiteWebClient(
    private val container: AppContainer,
    protected val guard: WebGuard,
    /** Selectors of what else to hide on the site's pages. */
    private val hide: String = "",
    /** False while the site needs a pop-up window for signing in. */
    private val noPopups: Boolean = true,
) : WebViewClient() {
    /** A page that must not be opened was asked for, by a link or by the page itself. Main thread. */
    protected open fun onRefused(view: WebView, url: Uri) = Unit
    protected open fun onStarted(view: WebView, url: String) = Unit
    /** The first of the page is on the screen; pictures and scripts may still be loading. */
    protected open fun onVisible(view: WebView, url: String) = Unit
    protected open fun onLoaded(view: WebView, url: String) = Unit
    /** The page at [url] did not arrive. [code]: the error the server answered with, null when there was no answer. */
    protected open fun onFailed(view: WebView, url: String, code: Int?) = Unit
    /** The page's process ended. [view] is of no use any more; destroy it. */
    protected open fun onGone(view: WebView) = onFailed(view, "", null)

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.toString()
        // A page has its own way to the internet, which would lead around a VPN that is not there.
        if (!container.vpn.mayAsk() || !container.vpn.web.isRight()) return WebResourceResponse("text/plain", "utf-8", 503, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
        val allowed = if (request.isForMainFrame) guard.allowsPage(url) else guard.allowsPart(url, type(request))
        // A blocked request gets an empty answer; for a page "204" also means: stay where you are.
        if (allowed && container.vpn.isTor && WebGuard.isSite(request.url.host.orEmpty())) container.torPages.load(request)?.let { return it }
        return if (allowed) null else WebResourceResponse("text/plain", "utf-8", 204, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    private fun type(request: WebResourceRequest): FilterEngine.Type {
        val accept = request.requestHeaders["Accept"].orEmpty()
        return when {
            accept.startsWith("text/css") -> FilterEngine.Type.STYLESHEET
            accept.startsWith("image/") -> FilterEngine.Type.IMAGE
            else -> FilterEngine.guessType(request.url.toString())
        }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (!request.isForMainFrame) return url.scheme != "https" && url.scheme != "about" && url.scheme != "data" && url.scheme != "blob"
        if (url.toString() == "about:blank" || guard.allowsPage(url.toString())) return false
        AppLog.i("web", "page not opened: ${logAddress(url.toString())}")
        onRefused(view, url)
        return true
    }

    private var hasNoCalls = false

    /** Calls between browsers go out by themselves, past every proxy. */
    internal fun withoutCalls(view: WebView) {
        if (hasNoCalls || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        hasNoCalls = true
        WebViewCompat.addDocumentStartJavaScript(view, WebExit.NO_CALLS, setOf("*"))
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        // Made before Tor was switched on: from the next page on the script comes first, on this one as early as it can.
        if (container.vpn.isTor && !hasNoCalls) { withoutCalls(view); view.evaluateJavascript(WebExit.NO_CALLS, null) }
        val address = url ?: return
        guard.pageHost = Uri.parse(address).host ?: guard.pageHost
        dress(view, address)
        onStarted(view, address)
    }

    override fun onPageCommitVisible(view: WebView, url: String?) { onVisible(view, url ?: return) }

    override fun onPageFinished(view: WebView, url: String?) {
        val address = url ?: return
        dress(view, address)
        onLoaded(view, address)
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        AppLog.w("web", "${logAddress(request.url.toString())}: ${error.description}")
        onFailed(view, request.url.toString(), null)
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (!request.isForMainFrame) return
        AppLog.w("web", "${logAddress(request.url.toString())}: HTTP ${response.statusCode}")
        onFailed(view, request.url.toString(), response.statusCode)
    }

    /** The page's process ended (out of memory, a crash): without this Android would end the app as well. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        AppLog.w("web", "page process gone, crashed=${detail.didCrash()}")
        onGone(view)
        return true
    }

    private fun dress(view: WebView, url: String) {
        if (SiteLinks.isSiteHost(Uri.parse(url).host)) view.evaluateJavascript(script(), null)
    }

    /**
     * Hides ads and [hide], and shuts window.open. Not the site's own 18+ question: it is answered before the page loads
     * ([WebCookies.begin]), and if the site asks all the same, the page stays blurred until somebody answers it there.
     */
    fun script(): String {
        val css = RequestFilter.HIDE_CSS + "\n" + container.filters.engine.value?.cosmeticCss(WebGuard.SITE_HOST).orEmpty() + if (hide.isEmpty()) "" else "\n$hide { display: none !important; }"
        return """
            (function(){
              try {
                ${if (noPopups) "window.open = function(){ return null; };" else ""}
                function style(id, css){
                  var s = document.getElementById(id);
                  if (!s) { s = document.createElement('style'); s.id = id; (document.head || document.documentElement).appendChild(s); }
                  s.textContent = css;
                }
                style('phm-adblock', ${JSONObject.quote(css)});
              } catch (e) {}
            })();
        """
    }
}

/** Hides everything on the page but one part of it, and what the captcha puts over the page. */
object Isolate {
    /**
     * Shows only the first of [selectors] that is on the page; [without] are parts of it to leave out. Runs again whenever
     * the page adds something. Returns "true" when that part is there.
     */
    fun js(selectors: List<String>, without: String = ""): String = """
        (function(wanted, without){
          var keep = 'iframe[src*="recaptcha"], iframe[src*="hcaptcha"], iframe[src*="challenges.cloudflare"]';
          function off(e){ e.classList.add('phm-off'); }
          function apply(){
            var part = null;
            for (var i = 0; i < wanted.length && !part; i++) part = document.querySelector(wanted[i]);
            if (!part) return false;
            for (var n = part; n && n.parentElement && n !== document.body; n = n.parentElement) {
              n.classList.remove('phm-off');
              var all = n.parentElement.children;
              for (var j = 0; j < all.length; j++) {
                var e = all[j];
                if (e !== n && !/^(SCRIPT|STYLE|LINK)$/.test(e.tagName) && !e.matches(keep) && !e.querySelector(keep)) off(e);
              }
            }
            if (without) Array.prototype.forEach.call(part.querySelectorAll(without), off);
            return true;
          }
          if (!window.phmIsolate) {
            window.phmIsolate = apply;
            var s = document.createElement('style');
            s.textContent = '.phm-off { display: none !important; } body { padding-top: 0 !important; margin-top: 0 !important; }';
            (document.head || document.documentElement).appendChild(s);
            new MutationObserver(function(){ window.phmIsolate(); }).observe(document.documentElement, { childList: true, subtree: true });
          }
          window.phmIsolate = apply;
          return String(apply());
        })(${selectors.joinToString(",", "[", "]") { JSONObject.quote(it) }}, ${JSONObject.quote(without)})
    """
}
