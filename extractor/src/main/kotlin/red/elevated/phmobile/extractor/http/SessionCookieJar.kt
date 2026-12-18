package red.elevated.phmobile.extractor.http

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * Cookie storage injected by the app (which persists it encrypted).
 * Implementations must be thread-safe.
 */
interface SessionCookieJar : CookieJar {
    /** True when the site's login cookie ([LOGIN_COOKIE]) is present and not expired. */
    fun hasLoginCookie(): Boolean

    /** Snapshot of all cookies (e.g. for copying into/out of a WebView). */
    fun all(): List<Cookie>

    fun replaceAll(cookies: List<Cookie>)

    fun clear()

    companion object {
        const val LOGIN_COOKIE = "il"
        const val SITE_DOMAIN = "pornhub.com"
    }
}

/** Simple thread-safe in-memory jar. The app wraps or replaces it with an encrypted persistent one. */
open class InMemoryCookieJar(private val clock: () -> Long = System::currentTimeMillis) : SessionCookieJar {
    private val lock = Any()
    private val cookies = mutableListOf<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        synchronized(lock) {
            for (c in cookies) {
                this.cookies.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                if (c.expiresAt > clock()) this.cookies += c
            }
        }
        onChanged()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        val now = clock()
        cookies.removeAll { it.expiresAt <= now }
        cookies.filter { it.matches(url) }
    }

    override fun hasLoginCookie(): Boolean = synchronized(lock) {
        val now = clock()
        cookies.any { it.name == SessionCookieJar.LOGIN_COOKIE && it.expiresAt > now && it.domain.endsWith(SessionCookieJar.SITE_DOMAIN) }
    }

    override fun all(): List<Cookie> = synchronized(lock) { cookies.toList() }

    override fun replaceAll(cookies: List<Cookie>) {
        synchronized(lock) {
            this.cookies.clear()
            this.cookies += cookies
        }
        onChanged()
    }

    override fun clear() {
        synchronized(lock) { cookies.clear() }
        onChanged()
    }

    /** Hook for persistence. Called outside the lock. */
    protected open fun onChanged() {}
}

/**
 * Wraps the injected jar and adds cookies the extractor always wants:
 * `platform=pc` (forces the desktop markup the parsers target) and the 18+ disclaimer flag
 * (irrelevant to parsing, but avoids the modal in any HTML we might show).
 */
internal class DefaultingCookieJar(private val delegate: SessionCookieJar) : CookieJar by delegate {
    /**
     * `platform` is never taken from the site: a page fetched with the mobile markup (see
     * [PlatformOverrideInterceptor]) must not switch every later page to it.
     */
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) =
        delegate.saveFromResponse(url, cookies.filter { it.name != "platform" })

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val base = delegate.loadForRequest(url).filter { it.name != "platform" || !url.host.endsWith(SessionCookieJar.SITE_DOMAIN) }
        if (!url.host.endsWith(SessionCookieJar.SITE_DOMAIN)) return base
        val extra = DEFAULTS.filter { d -> base.none { it.name == d.first } }
            .map { (n, v) -> Cookie.Builder().name(n).value(v).domain(SessionCookieJar.SITE_DOMAIN).path("/").build() }
        return base + extra
    }

    companion object {
        val DEFAULTS = listOf("platform" to "pc", "accessAgeDisclaimerPH" to "1", "cookieConsent" to "1")
    }
}

/**
 * GIF, photo and Shorts pages are parsed from the site's mobile markup (the captures that cover them were made
 * with `platform=mobile`; there is no desktop capture of the GIF pages). A request carrying [HEADER] gets its
 * `platform` cookie rewritten to that value here, after the cookie jar has filled the Cookie header; the marker
 * header itself is never sent. Must be a network interceptor (the Cookie header doesn't exist before that).
 */
internal class PlatformOverrideInterceptor : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val req = chain.request()
        val platform = req.header(HEADER) ?: return chain.proceed(req)
        val cookie = req.header("Cookie").orEmpty()
        val rewritten = if (Regex("""(^|;\s*)platform=""").containsMatchIn(cookie)) {
            cookie.replace(Regex("""(^|;\s*)platform=[^;]*"""), "$1platform=$platform")
        } else listOf(cookie, "platform=$platform").filter { it.isNotEmpty() }.joinToString("; ")
        return chain.proceed(req.newBuilder().removeHeader(HEADER).header("Cookie", rewritten).build())
    }

    companion object {
        const val HEADER = "X-Phm-Platform"
    }
}
