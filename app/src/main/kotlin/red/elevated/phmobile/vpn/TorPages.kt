package red.elevated.phmobile.vpn

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.annotation.WorkerThread
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import red.elevated.phmobile.data.AppLog
import java.io.IOException

/**
 * While Tor is used the app loads the site's pages for Android's web view, to take out their hints which servers to look up
 * early (`rel="dns-prefetch"`). The web view follows those past every proxy, so the internet provider would see the
 * site's name. What a page then loads goes through Tor by itself ([WebExit]).
 */
class TorPages(builder: OkHttpClient.Builder) {
    private val client = builder.cookieJar(CookieJar.NO_COOKIES).followRedirects(false).build()

    /** Null: the web view has to load it itself, because it is no page or sends a form. */
    @WorkerThread
    fun load(request: WebResourceRequest): WebResourceResponse? {
        if (request.method != "GET" || request.requestHeaders["Accept"]?.contains("text/html") != true) return null
        val url = request.url.toString()
        val cookies = CookieManager.getInstance()
        val asked = try {
            // A script of the page may send letters that are no ASCII, and a cookie may hold them.
            val headers = Headers.Builder()
            request.requestHeaders.forEach { (name, value) ->
                if (!name.equals("Accept-Encoding", true) && !name.equals("Cookie", true)) headers.addUnsafeNonAscii(name, value)
            }
            cookies.getCookie(url)?.let { headers.addUnsafeNonAscii("Cookie", it) }
            Request.Builder().url(url).headers(headers.build()).build()
        } catch (_: IllegalArgumentException) {
            return null
        }
        return try {
            val answer = client.newCall(asked).execute()
            var isOpen = false
            try {
                answer.headers("Set-Cookie").forEach { cookies.setCookie(url, it) }
                val to = answer.header("Location")?.let(answer.request.url::resolve)
                when {
                    answer.isRedirect && to != null -> page(200, forward(to.toString()), emptyMap())
                    // A web view takes no such answer from the app at all (not changed, a redirect to no page).
                    answer.code in 300..399 || answer.code !in 100..599 -> null
                    else -> page(answer) { isOpen = true }
                }
            } finally {
                if (!isOpen) answer.close()
            }
        } catch (e: IOException) {
            AppLog.w("web", "page over Tor: ${e.javaClass.simpleName}")
            page(503, "", emptyMap())
        }
    }

    /** [onOpen]: the web view reads the answer by itself and closes it. */
    private fun page(answer: Response, onOpen: () -> Unit): WebResourceResponse {
        val type = answer.body.contentType()
        val headers = answer.headers.toMap().filterKeys { it.lowercase() !in OWN }
        val source = answer.body.source()
        // A picture, a file or a page that is too large for the memory goes on as it comes.
        if (!isPage(type?.subtype) || source.request(MOST_BYTES + 1)) {
            onOpen()
            return WebResourceResponse(type?.let { "${it.type}/${it.subtype}" } ?: "text/html", type?.charset()?.name(), answer.code, "OK", headers, source.inputStream())
        }
        // Every byte is one character here and stays the same, whatever the page is written in.
        return page(answer.code, withoutHints(source.readByteArray().toString(Charsets.ISO_8859_1)), headers, type?.charset()?.name())
    }

    private fun page(code: Int, html: String, headers: Map<String, String>, charset: String? = "utf-8") =
        WebResourceResponse("text/html", charset, code, "OK", headers, html.toByteArray(Charsets.ISO_8859_1).inputStream())

    internal companion object {
        /** About the bytes as they were sent, already done above, or hints like those on the page. */
        private val OWN = setOf("content-encoding", "content-length", "transfer-encoding", "set-cookie", "link", "content-type")
        private val HINT = Regex("""<link\b[^>]*\brel\s*=\s*["']?[^"'>]*\bdns-prefetch\b[^>]*>""", RegexOption.IGNORE_CASE)

        /** Pages above this are not searched for hints. The site's own have less than a tenth of it. */
        private const val MOST_BYTES = 4L * 1024 * 1024

        fun withoutHints(html: String): String = html.replace(HINT, "")

        /** Whether an answer of this kind ("html" of "text/html"; null: not said) is a page, which can have hints. */
        fun isPage(subtype: String?): Boolean = subtype == null || subtype.equals("html", true) || subtype.equals("xhtml+xml", true)

        /** A web view takes no redirect from the app, so the page goes on by itself. */
        fun forward(to: String): String = "<!DOCTYPE html><script>location.replace(${JsonPrimitive(to).toString().replace("<", "\\u003c")})</script>"
    }
}
