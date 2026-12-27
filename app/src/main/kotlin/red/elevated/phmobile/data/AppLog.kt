package red.elevated.phmobile.data

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import okhttp3.Interceptor
import okhttp3.Response
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Small app log for diagnosing freezes and failures on the user's phone.
 *
 * - Written to `filesDir/logs/app.log`, rotated at [MAX_BYTES] (one previous file kept).
 * - Everything is redacted before it is written: URL query strings (tokens live there), cookie/token-like
 *   values and e-mail addresses never reach the file. Passwords are never passed to the log at all.
 * - A main-thread watchdog records the UI thread's stack whenever it is blocked for [BLOCK_MS] or more.
 */
object AppLog {
    private const val MAX_BYTES = 512 * 1024L
    private const val BLOCK_MS = 2000L
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "app-log").apply { isDaemon = true } }
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    @Volatile private var dir: File? = null

    val file: File? get() = dir?.let { File(it, "app.log") }

    fun init(filesDir: File) {
        dir = File(filesDir, "logs").apply { mkdirs() }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            writeNow("E", "crash", "Uncaught on ${t.name}: ${e.stackTraceToString()}")
            previous?.uncaughtException(t, e)
        }
        startWatchdog()
        i("app", "started")
    }

    fun i(tag: String, msg: String) = write("I", tag, msg)
    fun w(tag: String, msg: String, e: Throwable? = null) = write("W", tag, msg + (e?.let { ": " + it.summary() } ?: ""))
    fun e(tag: String, msg: String, e: Throwable? = null) = write("E", tag, msg + (e?.let { "\n" + it.stackTraceToString() } ?: ""))

    /** Last [lines] lines (both files), for the in-app viewer. */
    fun tail(lines: Int = 300): String {
        val d = dir ?: return ""
        val all = listOf(File(d, "app.log.1"), File(d, "app.log")).filter { it.exists() }.flatMap { it.readLines() }
        return all.takeLast(lines).joinToString("\n")
    }

    fun clear() { io.execute { dir?.listFiles()?.forEach { it.delete() } } }

    private fun Throwable.summary() = "${javaClass.simpleName}: ${message?.take(300)}"

    private fun write(level: String, tag: String, msg: String) = io.execute { writeNow(level, tag, msg) }

    @Synchronized
    private fun writeNow(level: String, tag: String, msg: String) {
        val clean = redact(msg)
        Log.println(if (level == "E") Log.ERROR else if (level == "W") Log.WARN else Log.INFO, "PHM/$tag", clean)
        val f = file ?: return
        runCatching {
            if (f.length() > MAX_BYTES) f.renameTo(File(f.parentFile, "app.log.1"))
            f.appendText("${time.format(Date())} $level/$tag: $clean\n")
        }
    }

    private val QUERY = Regex("""(https?://[^\s?#"']+)\?[^\s"']*""")
    private val SECRET = Regex("""(?i)\b(token|il|bs|ss|cookie|password|hash|hdnea|validto|session)\b(["']?\s*[:=]\s*["']?)[^\s&;,"']+""")
    private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val BLOB = Regex("""[A-Za-z0-9_\-+/]{48,}={0,2}""")

    fun redact(s: String): String = s
        .replace(QUERY, "$1?…")
        .replace(SECRET, "$1$2…")
        .replace(EMAIL, "<email>")
        .replace(BLOB, "<blob>")

    private fun startWatchdog() {
        val main = Handler(Looper.getMainLooper())
        Thread({
            while (true) {
                val posted = SystemClock.uptimeMillis()
                val ran = java.util.concurrent.atomic.AtomicBoolean(false)
                main.post { ran.set(true) }
                Thread.sleep(BLOCK_MS)
                if (!ran.get()) {
                    val stack = Looper.getMainLooper().thread.stackTrace.take(25).joinToString("\n  at ")
                    writeNow("W", "watchdog", "Main thread blocked ≥ ${SystemClock.uptimeMillis() - posted} ms:\n  at $stack")
                    while (!ran.get()) Thread.sleep(100) // log each stall once
                }
            }
        }, "ui-watchdog").apply { isDaemon = true }.start()
    }

    /** Logs every site request: method, host + path (no query), status, duration. Never headers or bodies. */
    object HttpLogger : HttpLog(whole = true)
    /** For privacy mode: what kind of page was asked for, but not which one. */
    object PrivateHttpLogger : HttpLog(whole = false)

    abstract class HttpLog(private val whole: Boolean) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val started = SystemClock.elapsedRealtime()
            val where = "${req.method} ${req.url.host}" + if (whole) req.url.encodedPath else "/${req.url.encodedPathSegments.first()} (privacy mode)"
            return try {
                chain.proceed(req).also { r ->
                    val ms = SystemClock.elapsedRealtime() - started
                    if (!r.isSuccessful || ms > 3000) w("http", "$where → ${r.code} in $ms ms") else i("http", "$where → ${r.code} in $ms ms")
                }
            } catch (e: Exception) {
                w("http", "$where failed after ${SystemClock.elapsedRealtime() - started} ms", e)
                throw e
            }
        }
    }
}
