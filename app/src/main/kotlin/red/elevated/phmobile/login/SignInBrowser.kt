package red.elevated.phmobile.login

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Message
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import org.json.JSONObject
import red.elevated.phmobile.AppContainer
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.extractor.SiteLinks
import red.elevated.phmobile.ui.web.SITE_CHROME
import red.elevated.phmobile.ui.web.SiteWebClient
import red.elevated.phmobile.ui.web.WebGuard
import red.elevated.phmobile.ui.web.destroySoon
import red.elevated.phmobile.ui.web.logAddress
import red.elevated.phmobile.ui.web.run
import red.elevated.phmobile.ui.web.siteWebView

/**
 * The site's sign-in page in a WebView and, when Google or Discord open one, their window on top of it. Without a
 * [provider] there are no windows at all. Main thread only.
 */
class SignInBrowser private constructor(context: Context, private val container: AppContainer, private val provider: SignInProvider?, private val events: Events) {
    interface Events {
        fun onPage(url: String, inWindow: Boolean)
        fun onLoaded(url: String, inWindow: Boolean)
        fun onWindow(open: Boolean)
        /** The site's page did not load, or the provider's page got no answer at all. */
        fun onFailed()
        /** The site opened a message box with [text]. */
        fun onMessage(text: String)
    }

    /** What the screen shows: the site's page, with the window over it. */
    val view = FrameLayout(context)
    private lateinit var site: WebView
    private var window: WebView? = null
    private var closed = false

    private inner class Client(private val inWindow: Boolean, rules: WebGuard) : SiteWebClient(container, rules, SITE_CHROME, noPopups = provider == null) {
        private var used = false

        override fun onStarted(view: WebView, url: String) {
            if (url == "about:blank") return
            used = true
            AppLog.i("sign-in", "${if (inWindow) "window" else "page"} ${logAddress(url)}")
            events.onPage(url, inWindow)
        }

        override fun onLoaded(view: WebView, url: String) = events.onLoaded(url, inWindow)

        /** An error page of the provider says what is wrong by itself; only the site's page and a lost connection end it here. */
        override fun onFailed(view: WebView, url: String, code: Int?) {
            if (code == null || SiteLinks.isSiteHost(Uri.parse(url).host)) events.onFailed()
        }

        /** A window that starts somewhere else is an ad. Later it is a link on the provider's page, which just does nothing. */
        override fun onRefused(view: WebView, url: Uri) { if (inWindow && !used) closeWindow() }
    }

    private fun rules(inWindow: Boolean) = WebGuard({ container.filters.engine.value }, provider, sitePath = if (inWindow) "/sso/" else "/")

    private inner class Chrome : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (provider == null || window != null || view !== site || closed) return false
            val rules = rules(inWindow = true)
            val w = siteWebView(view.context, rules, Client(inWindow = true, rules)) ?: return false
            w.webChromeClient = this
            window = w
            this@SignInBrowser.view.addView(w, fill())
            (resultMsg.obj as? WebView.WebViewTransport)?.webView = w
            resultMsg.sendToTarget()
            events.onWindow(open = true)
            return true
        }

        override fun onCloseWindow(w: WebView) { if (w === window) closeWindow() }

        /** With the page in front WebView shows the box itself. Behind the form nobody would see it, and the page would wait for an answer. */
        override fun onJsAlert(view: WebView, url: String?, message: String?, result: JsResult): Boolean {
            if (provider == null) return false
            result.confirm()
            message?.takeIf { it.isNotBlank() }?.let(events::onMessage)
            return true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun build(context: Context): Boolean {
        val rules = rules(inWindow = false)
        site = siteWebView(context, rules, Client(inWindow = false, rules)) ?: return false
        site.webChromeClient = Chrome()
        if (provider != null) {
            // The site opens the window from its own script, after asking its server for the address.
            site.settings.setSupportMultipleWindows(true)
            site.settings.javaScriptCanOpenWindowsAutomatically = true
        }
        view.addView(site, fill())
        return true
    }

    fun load(url: String) = site.loadUrl(url)

    /** Runs [js] on the site's page. */
    suspend fun run(js: String): String = if (closed) "null" else site.run(js)

    /** Runs [js] on the provider's page, wherever it is. */
    suspend fun runInFront(js: String): String = if (closed) "null" else (window ?: site).run(js)

    /** Presses the site's button for the provider. False when it isn't on the page (yet). */
    suspend fun press(): Boolean {
        val button = provider?.button ?: return false
        return run("(function(q){ var b = document.querySelector(q); if (!b || b.disabled) return 'no'; b.click(); return 'yes'; })(${JSONObject.quote(button)})") == "yes"
    }

    /** One page back. False on the first page, also on the first one of the provider: behind it is only the site's, where nothing is left to do. */
    fun back(): Boolean {
        val front = window ?: site
        val history = front.copyBackForwardList()
        val before = history.currentIndex.takeIf { it > 0 }?.let { history.getItemAtIndex(it - 1) } ?: return false
        if (provider != null && isProviders(front.url) && !isProviders(before.url)) return false
        // Discord's first page only sends on to the next one: a step back there ends where it began.
        val here = front.url?.substringBefore('?')
        if (here != null && here == left?.first && SystemClock.elapsedRealtime() - (left?.second ?: 0) < 15_000) return false
        left = here?.let { it to SystemClock.elapsedRealtime() }
        front.goBack()
        return true
    }

    /** The page the last step back was made on, and when. */
    private var left: Pair<String, Long>? = null

    private fun isProviders(url: String?): Boolean = url?.let { Uri.parse(it).host }?.let { provider?.showsPagesOf(it) } == true

    fun closeWindow() {
        val w = window ?: return
        window = null
        view.removeView(w)
        w.destroySoon()
        events.onWindow(open = false)
    }

    /** Hidden behind the sign-in form, the page is not there for screen readers either. */
    fun setInFront(front: Boolean) {
        view.importantForAccessibility = if (front) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun close() {
        if (closed) return
        closed = true
        val all = listOfNotNull(window, site)
        window = null
        view.removeAllViews()
        site.clearCache(true) // one cache for all WebViews
        all.forEach { it.destroySoon() }
    }

    private fun fill() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    companion object {
        /** Null when the phone has no usable WebView. */
        fun create(context: Context, container: AppContainer, provider: SignInProvider?, events: Events): SignInBrowser? =
            SignInBrowser(context, container, provider, events).takeIf { it.build(context) }
    }
}
