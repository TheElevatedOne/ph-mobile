package red.elevated.phmobile

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import okhttp3.Cookie
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import red.elevated.phmobile.data.AccountStore
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Debug builds only, for testing the UI against the real site on an emulator. Files put into the app's own storage
 * with `adb shell run-as`: `test_session.tsv` (lines `#user<TAB>name`, `#ua<TAB>user agent`, then cookies as name, value,
 * domain, path, expiry) signs in with an existing session; `blank_images` replaces every picture with a plain colour.
 */
object DebugHooks {
    /** `am start --es page community`: opens a page of the app. */
    fun page(intent: Intent): String? = intent.getStringExtra("page")

    private fun session(context: Context) = File(context.filesDir, "test_session.tsv").takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() }
    private fun List<String>.field(name: String) = firstOrNull { it.startsWith("#$name\t") }?.substringAfter('\t')

    /** The browser the cookies came from. */
    fun userAgent(context: Context): String? = session(context)?.field("ua")

    fun importSession(context: Context, accounts: AccountStore) {
        val lines = session(context) ?: return
        accounts.cookieJar.replaceAll(lines.filterNot { it.startsWith("#") }.map { l ->
            val f = l.split('\t')
            val expiry = f[4].toLong()
            Cookie.Builder().name(f[0]).value(f[1]).domain(f[2].removePrefix(".")).path(f[3])
                .expiresAt(if (expiry > 100_000_000_000) expiry else expiry * 1000).build()
        })
        accounts.completeLogin(lines.field("user") ?: "test", null)
    }

    fun blankImages(context: Context): Interceptor? {
        val flag = File(context.filesDir, "blank_images")
        if (!flag.exists()) return null
        return Interceptor { chain ->
            // A quiet colour that differs from picture to picture, so tiles can be told apart.
            val hue = (chain.request().url.encodedPath.hashCode() and 0xFFFF) % 360f
            val png = ByteArrayOutputStream().also { out ->
                Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.HSVToColor(floatArrayOf(hue, 0.35f, 0.55f))) }.compress(Bitmap.CompressFormat.PNG, 100, out)
            }.toByteArray()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(png.toResponseBody("image/png".toMediaType())).build()
        }
    }
}
