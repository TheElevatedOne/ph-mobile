package red.elevated.phmobile.extractor.http

import red.elevated.phmobile.extractor.ExtractorException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

data class HttpConfig(
    /** Desktop UA: the parsers target desktop markup. */
    val userAgent: String = DEFAULT_USER_AGENT,
    /** Minimum gap between two requests to the site (not the CDN). */
    val minRequestIntervalMs: Long = 600,
    val maxRetries: Int = 3,
    val baseBackoffMs: Long = 800,
) {
    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/157.0.0.0 Safari/537.36"
    }
}

class FetchResult(val code: Int, val url: String, val body: String, val retryAfter: Long?)

/**
 * One shared OkHttp client with polite defaults: realistic UA, throttling for the site host,
 * retry with exponential backoff for idempotent requests on IO errors, 429 and 5xx.
 */
class HttpEngine(
    val cookieJar: SessionCookieJar,
    val config: HttpConfig = HttpConfig(),
    baseClient: OkHttpClient? = null,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
) {
    val client: OkHttpClient = (baseClient?.newBuilder() ?: OkHttpClient.Builder())
        .cookieJar(DefaultingCookieJar(cookieJar))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(HeadersInterceptor(config.userAgent))
        .addInterceptor(RetryInterceptor(config.maxRetries, config.baseBackoffMs, sleeper))
        .addInterceptor(ThrottleInterceptor(config.minRequestIntervalMs, sleeper))
        .addNetworkInterceptor(CookieOverrideInterceptor())
        .build()

    suspend fun get(url: String, referer: String? = null, xhr: Boolean = false, extra: Map<String, String> = emptyMap()): FetchResult =
        execute(Request.Builder().url(url).get().apply { headers(referer, xhr); extra.forEach { (k, v) -> header(k, v) } }.build())

    /** `multipart/form-data` POST, like the site's `fetch(url, {body: new FormData()})` calls. */
    suspend fun postMultipart(url: String, fields: Map<String, String>, referer: String?, extra: Map<String, String> = emptyMap()): FetchResult {
        val body = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM)
            .apply { fields.forEach { (k, v) -> addFormDataPart(k, v) } }.build()
        return execute(Request.Builder().url(url).post(body).apply { headers(referer, true); extra.forEach { (k, v) -> header(k, v) } }.build())
    }

    suspend fun postJson(url: String, json: String, referer: String?, extra: Map<String, String> = emptyMap()): FetchResult =
        execute(Request.Builder().url(url).post(json.toRequestBody(JSON)).apply { headers(referer, true); extra.forEach { (k, v) -> header(k, v) } }.build())

    suspend fun postForm(url: String, form: Map<String, String>, referer: String?): FetchResult {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        return execute(Request.Builder().url(url).post(body).apply { headers(referer, true) }.build())
    }

    /** PUT / PATCH / DELETE with an optional JSON body (playlist and clip edits). */
    suspend fun send(method: String, url: String, json: String?, referer: String?, extra: Map<String, String> = emptyMap()): FetchResult {
        val body = json?.toRequestBody(JSON) ?: if (method == "DELETE") null else ByteArray(0).toRequestBody(null)
        return execute(Request.Builder().url(url).method(method, body).apply { headers(referer, true); extra.forEach { (k, v) -> header(k, v) } }.build())
    }

    suspend fun postEmpty(url: String, referer: String?, extra: Map<String, String> = emptyMap()): FetchResult =
        execute(Request.Builder().url(url).post(ByteArray(0).toRequestBody(null)).apply { headers(referer, true); extra.forEach { (k, v) -> header(k, v) } }.build())

    private fun Request.Builder.headers(referer: String?, xhr: Boolean) {
        if (referer != null) header("Referer", referer)
        if (xhr) {
            header("X-Requested-With", "XMLHttpRequest")
            // The page's own address: each language of the site has one.
            header("Origin", referer?.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}" }?.takeIf { it.startsWith("https") } ?: SITE_ORIGIN)
            header("Accept", "*/*")
        }
    }

    /**
     * The body is read on OkHttp's callback thread, never on the caller's: callers may be on the UI thread
     * (paging, view models), and reading a slow response there froze the app.
     */
    private suspend fun execute(request: Request): FetchResult =
        try {
            client.newCall(request).awaitResult()
        } catch (e: IOException) {
            throw ExtractorException.Network(e)
        }

    companion object {
        const val SITE_ORIGIN = "https://www.pornhub.com"
        val JSON = "application/json; charset=UTF-8".toMediaType()
    }
}

private suspend fun Call.awaitResult(): FetchResult = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            val result = try {
                response.use {
                    FetchResult(
                        code = it.code,
                        url = it.request.url.toString(),
                        body = it.body.string(),
                        retryAfter = it.header("Retry-After")?.toLongOrNull(),
                    )
                }
            } catch (e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
                return
            }
            cont.resume(result) { _, _, _ -> }
        }
    })
    cont.invokeOnCancellation { cancel() }
}

private class HeadersInterceptor(private val ua: String) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val b = req.newBuilder().header("User-Agent", ua)
        if (req.header("Accept") == null) {
            b.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        }
        if (req.header("Accept-Language") == null) b.header("Accept-Language", "en-US,en;q=0.9")
        return chain.proceed(b.build())
    }
}

/** Serialises requests to the site host so they are at least [intervalMs] apart. CDN hosts are not throttled. */
internal class ThrottleInterceptor(private val intervalMs: Long, private val sleeper: (Long) -> Unit) : Interceptor {
    private val lock = Any()
    private var last = 0L

    override fun intercept(chain: Interceptor.Chain): Response {
        if (chain.request().url.host.endsWith(SessionCookieJar.SITE_DOMAIN)) {
            synchronized(lock) {
                val wait = last + intervalMs - System.currentTimeMillis()
                if (wait > 0) sleeper(wait)
                last = System.currentTimeMillis()
            }
        }
        return chain.proceed(chain.request())
    }
}

/** Retries GETs (and only GETs) on IO errors, 429 and 5xx with exponential backoff. */
internal class RetryInterceptor(
    private val maxRetries: Int,
    private val baseMs: Long,
    private val sleeper: (Long) -> Unit,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (req.method != "GET") return chain.proceed(req)
        var attempt = 0
        while (true) {
            val response = try {
                chain.proceed(req)
            } catch (e: IOException) {
                if (attempt >= maxRetries || chain.call().isCanceled()) throw e
                sleeper(backoff(attempt++, null))
                continue
            }
            val retryable = response.code == 429 || response.code in 500..599
            if (!retryable || attempt >= maxRetries) return response
            val retryAfter = response.header("Retry-After")?.toLongOrNull()
            response.close()
            sleeper(backoff(attempt++, retryAfter))
        }
    }

    private fun backoff(attempt: Int, retryAfterSec: Long?): Long =
        retryAfterSec?.let { (it * 1000).coerceAtMost(30_000) } ?: (baseMs shl attempt).coerceAtMost(15_000)
}
