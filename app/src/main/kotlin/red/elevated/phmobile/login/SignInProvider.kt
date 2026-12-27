package red.elevated.phmobile.login

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import red.elevated.phmobile.ui.web.WebService
import red.elevated.phmobile.ui.web.isHostOf
import java.util.Base64

/**
 * The other ways to sign in that the site offers. The app only presses the site's own button ([button], on its phone
 * sign-in page) and shows the page that opens; the session it takes over is the site's (docs/site-map.md §2).
 *
 * Google and Discord open in a window of their own that reports back to the site's page, X replaces the page.
 *
 * [pages] are the hosts whose pages may be shown for this, [parts] what those pages load on top of that. Everything else
 * stays blocked.
 */
enum class SignInProvider(
    /** The name as the company writes it, the same in every language. */
    val label: String,
    val button: String,
    private val pages: List<String>,
    private val parts: List<String>,
) : WebService {
    GOOGLE(
        "Google", "#ssoGoogleSigninButton",
        // accounts.youtube.com: Google passes through it to sign the browser in there as well.
        pages = listOf("accounts.google.com", "myaccount.google.com", "consent.google.com", "accounts.youtube.com"),
        parts = listOf("google.com", "gstatic.com", "googleapis.com", "googleusercontent.com"),
    ),
    X(
        "X", "#ssoXSigninButton",
        pages = listOf("x.com", "twitter.com"),
        parts = listOf("twimg.com", "arkoselabs.com"), // the second: its "are you a person" question
    ),
    DISCORD(
        "Discord", "#ssoDiscordSigninButton",
        pages = listOf("discord.com"),
        parts = listOf("discordapp.com", "hcaptcha.com", "challenges.cloudflare.com"),
    );

    override fun showsPagesOf(host: String): Boolean = pages.any { host.isHostOf(it) } || (this == GOOGLE && GOOGLE_COUNTRY.matches(host))
    override fun loadsFrom(host: String): Boolean = parts.any { host.isHostOf(it) }

    /** Whether [url] is the provider's page that says no. Only Google's is known: it does not support signing in inside apps. */
    fun refusal(url: String): Refusal? {
        if (this != GOOGLE) return null
        val page = url.substringBefore('?')
        return when {
            url.contains(NOT_IN_APPS) || GOOGLE_NO.any { page.contains(it) } -> Refusal.NOT_IN_APPS
            // One page for every mistake; which one it is stands encoded in its address.
            page.contains("/signin/oauth/error") -> if (decoded(url).contains(NOT_IN_APPS)) Refusal.NOT_IN_APPS else Refusal.OTHER
            else -> null
        }
    }

    private fun decoded(url: String): String {
        val error = url.toHttpUrlOrNull()?.queryParameter("authError") ?: return ""
        return runCatching { String(Base64.getUrlDecoder().decode(error.trimEnd('=')), Charsets.ISO_8859_1) }.getOrDefault("")
    }

    enum class Refusal { NOT_IN_APPS, OTHER }

    companion object {
        /** Google's name for "you are inside an app"; it stands on its error page. */
        const val NOT_IN_APPS = "disallowed_useragent"

        /** Google goes through the address of the visitor's country: accounts.google.sk, accounts.google.co.uk. */
        private val GOOGLE_COUNTRY = Regex("accounts\\.google\\.(?:[a-z]{2}|com?\\.[a-z]{2})")
        private val GOOGLE_NO = listOf("/signin/rejected", "/deniedsigninrejected")

        /**
         * The site's number for "only what is needed, plus functional cookies". Its Google button does nothing with less,
         * and this is the least it accepts (3, 10, 26 or 42).
         */
        const val CONSENT = 10
    }
}
