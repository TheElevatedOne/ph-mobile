package red.elevated.phmobile.data

import coil3.intercept.Interceptor
import coil3.request.ImageResult

/**
 * The CDN signs image URLs (`?hash=…&validto=…`, `hdnea=…`), so the same thumbnail or avatar comes back under a new
 * URL every time a page is loaded. Caching under the URL without its query makes every image that was loaded once
 * reusable: lists open without re-downloading, and offline the saved copy is shown.
 */
class StableImageKeys : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val req = chain.request
        val url = req.data as? String ?: return chain.proceed()
        if (!url.startsWith("http") || !url.contains("phncdn.com")) return chain.proceed()
        val key = stableKey(url)
        if (req.diskCacheKey == key) return chain.proceed()
        return chain.withRequest(req.newBuilder().diskCacheKey(key).memoryCacheKey(key).build()).proceed()
    }

    companion object {
        /** `https://pix-fl.phncdn.com/c6541/videos/…/x.jpg/plain/rs:fit:480:270?hash=…` → `phncdn:/videos/…/rs:fit:480:270`. */
        fun stableKey(url: String): String {
            val noQuery = url.substringBefore('?').substringBefore('#')
            // Drop the host and the CDN's cluster prefix (c6541): mirrors of the same file share one entry.
            val path = noQuery.substringAfter("phncdn.com", noQuery).replace(Regex("^/c\\d+/"), "/")
            return "phncdn:$path"
        }
    }
}
