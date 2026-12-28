package red.elevated.phmobile.vpn

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.annotation.WorkerThread
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CookieJar
import okhttp3.Headers.Companion.toHeaders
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
        val headers = request.requestHeaders.filterKeys { !it.equals("Accept-Encoding", true) && !it.equals("Cookie", true) }.toHeaders()
        val asked = Request.Builder().url(url).headers(headers).apply { cookies.getCookie(url)?.let { header("Cookie", it) } }.build()
        return try {
            client.newCall(asked).execute().use { answer ->
                answer.headers("Set-Cookie").forEach { cookies.setCookie(url, it) }
                val to = answer.header("Location")?.let(answer.request.url::resolve)
                if (answer.isRedirect && to != null) page(200, forward(to.toString()), emptyMap()) else page(answer)
            }
        } catch (e: IOException) {
            AppLog.w("web", "page over Tor: ${e.javaClass.simpleName}")
            page(503, "", emptyMap())
        }
    }

    private fun page(answer: Response): WebResourceResponse {
        // Every byte is one character here and stays the same, whatever the page is written in.
        val html = withoutHints(answer.body.bytes().toString(Charsets.ISO_8859_1))
        return page(answer.code, html, answer.headers.toMap().filterKeys { it.lowercase() !in OWN }, answer.body.contentType()?.charset()?.name())
    }

    private fun page(code: Int, html: String, headers: Map<String, String>, charset: String? = "utf-8") =
        WebResourceResponse("text/html", charset, code, "OK", headers, html.toByteArray(Charsets.ISO_8859_1).inputStream())

    internal companion object {
        /** About the bytes as they were sent, already done above, or hints like those on the page. */
        private val OWN = setOf("content-encoding", "content-length", "transfer-encoding", "set-cookie", "link", "content-type")
        private val HINT = Regex("""<link\b[^>]*\brel\s*=\s*["']?[^"'>]*\bdns-prefetch\b[^>]*>""", RegexOption.IGNORE_CASE)

        fun withoutHints(html: String): String = html.replace(HINT, "")

        /** A web view takes no redirect from the app, so the page goes on by itself. */
        fun forward(to: String): String = "<!DOCTYPE html><script>location.replace(${JsonPrimitive(to).toString().replace("<", "\\u003c")})</script>"
    }
}
