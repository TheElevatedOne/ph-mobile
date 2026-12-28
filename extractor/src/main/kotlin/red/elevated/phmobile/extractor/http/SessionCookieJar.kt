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

        /**
         * The answer to the site's "Are you 18 or older?", which the app asks by itself. The site sets "2" when one enters; with
         * "1", its answer until 2026-12, it blurs the whole page and doesn't ask.
         */
        const val AGE_COOKIE = "accessAgeDisclaimerPH"
        const val AGE_ANSWER = "2"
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
     * [CookieOverrideInterceptor]) must not switch every later page to it.
     */
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) =
        delegate.saveFromResponse(url, cookies.filter { it.name != "platform" })

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val base = delegate.loadForRequest(url).filter { it.name !in FIXED || !url.host.endsWith(SessionCookieJar.SITE_DOMAIN) }
        if (!url.host.endsWith(SessionCookieJar.SITE_DOMAIN)) return base
        val extra = DEFAULTS.filter { d -> base.none { it.name == d.first } }
            .map { (n, v) -> Cookie.Builder().name(n).value(v).domain(SessionCookieJar.SITE_DOMAIN).path("/").build() }
        return base + extra
    }

    companion object {
        val DEFAULTS = listOf("platform" to "pc", SessionCookieJar.AGE_COOKIE to SessionCookieJar.AGE_ANSWER, "cookieConsent" to "1")
        private val FIXED = setOf("platform", SessionCookieJar.AGE_COOKIE)
    }
}

/** Headers that only mark a request for [CookieOverrideInterceptor]; they are never sent. */
internal object RequestOverrides {
    /** `mobile` or `pc`: which of its two layouts the site answers with. */
    const val PLATFORM = "X-Phm-Platform"

    /** Two-letter code: the country the "hottest" lists are for, instead of the one the site sees the phone in. */
    const val COUNTRY = "X-Phm-Country"
}

/**
 * Most lists are read from the site's phone layout, and a hottest list can be another country's. The site keeps both in a
 * cookie. For a request carrying one of [RequestOverrides] that cookie gets the value here, for this request alone, after the
 * jar has filled the Cookie header. Must be a network interceptor (the Cookie header doesn't exist before that).
 */
internal class CookieOverrideInterceptor : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val req = chain.request()
        val platform = req.header(RequestOverrides.PLATFORM)
        val country = req.header(RequestOverrides.COUNTRY)
        if (platform == null && country == null) return chain.proceed(req)
        var cookie = req.header("Cookie").orEmpty()
        if (platform != null) cookie = cookie.with("platform", platform)
        if (country != null) cookie = cookie.with("overwriteCCVal", country)
        return chain.proceed(
            req.newBuilder().removeHeader(RequestOverrides.PLATFORM).removeHeader(RequestOverrides.COUNTRY).header("Cookie", cookie).build(),
        )
    }

    private fun String.with(name: String, value: String): String =
        (split(';').map { it.trim() }.filter { it.isNotEmpty() && it.substringBefore('=') != name } + "$name=$value").joinToString("; ")
}
