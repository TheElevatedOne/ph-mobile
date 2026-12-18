package red.elevated.phmobile.privacy

import android.os.SystemClock
import red.elevated.phmobile.data.KeystoreCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN / password lock. Only a salted PBKDF2 hash is kept, and the file holding it is itself encrypted with a
 * Keystore key, so it can't be copied off the phone and brute-forced. The secret is never stored or logged.
 *
 * [locked] starts true when a lock is set (cold start) and turns true again when the app comes back after
 * [Config.timeoutMs] in the background. Wrong attempts are slowed down: after 5 misses each further miss
 * waits 30 s, doubling, up to 15 minutes.
 */
class AppLock(filesDir: File) {
    enum class Kind { PIN, PASSWORD }

    @Serializable
    data class Config(
        val kind: Kind,
        val salt: String,
        val hash: String,
        val iterations: Int,
        val biometrics: Boolean,
        /** How long the app may stay in the background before it locks again; -1 = only on app start. */
        val timeoutMs: Long,
        val failures: Int = 0,
        /** Wall-clock time until which attempts are refused. */
        val blockedUntil: Long = 0,
    )

    sealed interface Result {
        data object Ok : Result
        data class Wrong(val attemptsBeforeWait: Int) : Result
        data class Blocked(val untilMs: Long) : Result
    }

    private val file = File(filesDir, "app-lock.bin")
    private val cipher = KeystoreCipher("phmobile_lock_key")
    private val json = Json { ignoreUnknownKeys = true }

    private val _config = MutableStateFlow(load())
    val config: StateFlow<Config?> = _config.asStateFlow()
    private val _locked = MutableStateFlow(_config.value != null)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    val enabled: Boolean get() = _config.value != null
    private var backgroundAt = 0L
    private var inBackground = false
    private var extraGrace = 0L

    private fun load(): Config? = cipher.readFile(file)?.let { runCatching { json.decodeFromString(Config.serializer(), String(it)) }.getOrNull() }

    private fun save(c: Config?) {
        if (c == null) file.delete() else cipher.writeFile(file, json.encodeToString(Config.serializer(), c).toByteArray())
        _config.value = c
    }

    /** Sets (or replaces) the lock. The app stays unlocked for the current session. */
    fun set(kind: Kind, secret: CharArray, biometrics: Boolean, timeoutMs: Long) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        save(Config(kind, b64(salt), b64(derive(secret, salt, ITERATIONS)), ITERATIONS, biometrics, timeoutMs))
        secret.fill('\u0000')
        _locked.value = false
    }

    fun update(biometrics: Boolean? = null, timeoutMs: Long? = null) {
        val c = _config.value ?: return
        save(c.copy(biometrics = biometrics ?: c.biometrics, timeoutMs = timeoutMs ?: c.timeoutMs))
    }

    fun disable() { save(null); _locked.value = false }

    /** Checks [secret] (heavy: call off the main thread). */
    fun verify(secret: CharArray): Result {
        val c = _config.value ?: return Result.Ok
        val now = System.currentTimeMillis()
        if (c.blockedUntil > now) return Result.Blocked(c.blockedUntil)
        val ok = MessageDigest.isEqual(derive(secret, unb64(c.salt), c.iterations), unb64(c.hash))
        secret.fill('\u0000')
        if (ok) {
            if (c.failures != 0 || c.blockedUntil != 0L) save(c.copy(failures = 0, blockedUntil = 0))
            _locked.value = false
            return Result.Ok
        }
        val failures = c.failures + 1
        val wait = if (failures < FREE_ATTEMPTS) 0L else (30_000L shl (failures - FREE_ATTEMPTS).coerceAtMost(5)).coerceAtMost(15 * 60_000L)
        save(c.copy(failures = failures, blockedUntil = if (wait > 0) now + wait else 0))
        return if (wait > 0) Result.Blocked(now + wait) else Result.Wrong(FREE_ATTEMPTS - failures)
    }

    /** After a successful fingerprint / face check. */
    fun unlockWithBiometrics() {
        val c = _config.value ?: return
        if (c.failures != 0 || c.blockedUntil != 0L) save(c.copy(failures = 0, blockedUntil = 0))
        _locked.value = false
    }

    /**
     * [overOwnScreen]: the app was covered by a system screen it opened itself (folder / file picker, share sheet),
     * which runs in the app's own task. That gets up to [PICKER_GRACE_MS] so choosing a folder doesn't lock the app.
     */
    fun onBackground(overOwnScreen: Boolean = false) {
        inBackground = true
        backgroundAt = SystemClock.elapsedRealtime()
        extraGrace = if (overOwnScreen) PICKER_GRACE_MS else 0L
    }

    fun onForeground() {
        if (!inBackground) return
        inBackground = false
        val c = _config.value ?: return
        if (c.timeoutMs >= 0 && SystemClock.elapsedRealtime() - backgroundAt >= maxOf(c.timeoutMs, extraGrace)) _locked.value = true
    }

    private fun derive(secret: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(secret, salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)

    companion object {
        private const val ITERATIONS = 120_000
        private const val FREE_ATTEMPTS = 5
        /** Grace for "when leaving the app": covers the system file / folder pickers the app opens itself. */
        const val LEAVE_GRACE_MS = 5_000L
        private const val PICKER_GRACE_MS = 10 * 60_000L
        val TIMEOUTS = listOf(LEAVE_GRACE_MS to "When leaving the app", 60_000L to "After 1 minute", 5 * 60_000L to "After 5 minutes", -1L to "Only when the app starts")
    }
}
