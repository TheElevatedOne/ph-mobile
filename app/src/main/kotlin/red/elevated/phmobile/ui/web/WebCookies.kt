package red.elevated.phmobile.ui.web

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.extractor.http.SessionCookieJar
import java.io.File

/** What a page changed: new or other values, and names that are gone and are missed ([CookieText.changes]). */
data class CookieChanges(val set: Map<String, String>, val removed: Set<String>) {
    val isEmpty: Boolean get() = set.isEmpty() && removed.isEmpty()
}

/** Cookies between the app's own store and WebView, which only shows them as "name=value; name=value". */
object CookieText {
    /** Stay out of the app's store: the choice of phone pages (the app reads the desktop ones) and of the cookie banner. */
    private val NOT_KEPT = setOf("platform", "cookieConsent", "cookieBannerState", SessionCookieJar.AGE_COOKIE)
    private const val DAY_MS = 24 * 3600 * 1000L

    fun parse(raw: String?): Map<String, String> = raw.orEmpty().split(';').mapNotNull { part ->
        val name = part.substringBefore('=').trim()
        if (name.isEmpty() || name in NOT_KEPT) null else name to part.substringAfter('=', "").trim()
    }.toMap()

    /**
     * Of what is gone only the login counts. The rest the site's pages clear away themselves, because the cookie banner is
     * answered with "only what it needs" ([WebCookies.begin]); the account keeps those, the app's own requests send them.
     */
    fun changes(before: Map<String, String>, after: Map<String, String>) =
        CookieChanges(after.filter { (name, value) -> before[name] != value }, setOf(SessionCookieJar.LOGIN_COOKIE).filterTo(mutableSetOf()) { it in before && it !in after })

    /** WebView keeps lifetimes to itself, so these get sensible ones: the login cookie about six months, as on the site. */
    fun cookie(name: String, value: String, now: Long): Cookie =
        Cookie.Builder().name(name).value(value).domain(SessionCookieJar.SITE_DOMAIN).path("/")
            .expiresAt(now + (if (name == SessionCookieJar.LOGIN_COOKIE) 180 else 365) * DAY_MS).secure().build()

    /**
     * [changes] as cookies for the app's store, which holds [known]. A changed cookie keeps its lifetime, domain and path;
     * a removed one comes as an expired cookie, which makes the store drop it.
     */
    fun forStore(changes: CookieChanges, known: List<Cookie>, now: Long): List<Cookie> {
        fun again(c: Cookie, value: String, expiresAt: Long) = Cookie.Builder().name(c.name).value(value).path(c.path).expiresAt(expiresAt).apply {
            if (c.hostOnly) hostOnlyDomain(c.domain) else domain(c.domain)
            if (c.secure) secure()
            if (c.httpOnly) httpOnly()
        }.build()
        return changes.set.flatMap { (name, value) ->
            known.filter { it.name == name && it.expiresAt > now }.map { again(it, value, it.expiresAt) }.ifEmpty { listOf(cookie(name, value, now)) }
        } + changes.removed.flatMap { name -> known.filter { it.name == name }.map { again(it, it.value, now - 1) } }
    }
}

/** Who has something that only one can have at a time. Main thread only. */
internal class Turns {
    private var onTaken: () -> Unit = {}
    /** The turn that is going on, or the last one; they count up from 1. */
    var now = 0; private set

    /** A new turn. Whoever has the present one is told first, while everything is still in its place. */
    fun next(onTaken: () -> Unit): Int {
        val before = this.onTaken
        this.onTaken = {}
        before()
        this.onTaken = onTaken
        return ++now
    }

    /** Ends [turn]; false when it is not the present one, so that nobody clears away what belongs to the next. */
    fun end(turn: Int): Boolean {
        if (turn == 0 || turn != now) return false
        onTaken = {}
        return true
    }
}

/**
 * The cookies of the app's WebViews. Android has one unencrypted store for all of them, so it only holds something while
 * a page is open, and it belongs to one page at a time. Main thread only, and only once there is a WebView: on a phone
 * without one, asking for the store throws.
 */
object WebCookies {
    private val site = "${WebGuard.ORIGIN}/"

    /** Address the app's cookie store files the site's cookies under. */
    val storeUrl = site.toHttpUrl()

    /** Exists while the store holds something: tells [cleanUp] that the app ended before it could clear the store. */
    private fun marker(context: Context) = File(context.filesDir, "web-cookies-in-use")
    private val turns = Turns()

    /** The site's own number for "only the cookies it needs"; the least one can agree to. */
    const val ESSENTIAL = 2

    /**
     * Starts with an empty store plus [session], the cookies of the signed-in account. [consent]: what the site's cookie
     * banner would ask, answered here. [onTaken]: another page needs the store before this one has ended (one page of
     * the app slides over the other); what is to be kept has to be read right then. Returns the number for [end].
     */
    fun begin(context: Context, session: () -> List<Cookie> = { emptyList() }, consent: Int = ESSENTIAL, onTaken: () -> Unit = {}): Int {
        val turn = turns.next(onTaken)
        runCatching { marker(context).createNewFile() }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.removeAllCookies(null)
        session().filter { it.name != "cookieConsent" && it.name != SessionCookieJar.AGE_COOKIE }.forEach { c -> cm.setCookie(if (c.hostOnly) "https://${c.domain}/" else site, c.toString()) }
        // No 18+ question: it was answered in the app to get here. The page has to know that before it loads.
        for (c in listOf("${SessionCookieJar.AGE_COOKIE}=${SessionCookieJar.AGE_ANSWER}", "cookieConsent=$consent")) cm.setCookie(site, "$c; Domain=.${SessionCookieJar.SITE_DOMAIN}; Path=/; Secure")
        return turn
    }

    fun read(): Map<String, String> = CookieText.parse(CookieManager.getInstance().getCookie(site))

    fun hasLogin(): Boolean = !read()[SessionCookieJar.LOGIN_COOKIE].isNullOrEmpty()

    /** Nothing of the page stays: no session of the site, of Google, X or Discord, and nothing their pages stored. [turn]: what [begin] returned. */
    fun end(context: Context, turn: Int) {
        if (turns.end(turn)) clear(context)
    }

    private fun clear(context: Context) {
        // It takes a moment, and the next page may be open by then.
        val turn = turns.now
        runCatching {
            CookieManager.getInstance().run { removeAllCookies { if (turn == turns.now) marker(context).delete() }; flush() }
            WebStorage.getInstance().deleteAllData()
        }.onFailure { AppLog.w("web", "cookies not cleared", it) }
    }

    /** Call when the app starts. Clears what a page left behind when the app was closed or ended by Android meanwhile. */
    fun cleanUp(context: Context) {
        if (marker(context).exists()) clear(context)
    }
}
