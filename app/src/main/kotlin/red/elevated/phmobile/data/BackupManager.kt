package red.elevated.phmobile.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import red.elevated.phmobile.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backup file (`*.phbackup`, JSON):
 * ```
 * { "format": "phmobile-backup", "version": 1, "createdAt": <ms>,
 *   "settings": { name: { "t": type, "v": value } },      // DataStore preferences
 *   "language": "de",                                    // the app's language, "" = the phone's (since 2.0.0)
 *   "history": "<LocalLibrary JSON>",                    // watch history + resume positions
 *   "local": { "<file>": "<SyncQueue JSON>" },           // per-account local favourites/Watch later/likes + queued changes
 *   "avatars": "<AvatarCache JSON>",
 *   "pictures": "<AccountPictures JSON>",                 // looks of the accounts, by a hash of the name (since 2.0.0)
 *   "hidden": "<HideRules JSON>",                         // what is hidden from lists (since 2.0.0)
 *   "newVideos": "<NewVideos JSON>",                      // the notification about new videos (since 2.0.0)
 *   "accounts": { "kdf": "PBKDF2WithHmacSHA256", "iter": n, "salt": b64, "iv": b64, "data": b64 }   // optional
 * }
 * ```
 * Accounts hold login cookies (and remembered passwords), so they are only ever written encrypted with a
 * password the user chooses (AES-256-GCM, key from PBKDF2). Everything else is plain JSON.
 */
class BackupManager(private val context: Context, private val c: AppContainer) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    suspend fun export(target: Uri, accountsPassword: CharArray?) = withContext(Dispatchers.IO) {
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", 1)
            put("createdAt", System.currentTimeMillis())
            put("settings", c.settings.exportJson())
            put("language", AppLanguages.chosen(context).tag)
            put("history", c.library.exportJson())
            put("local", buildJsonObject {
                context.filesDir.listFiles { f -> f.name.startsWith("local_") && f.name.endsWith(".json") }.orEmpty()
                    .forEach { put(it.name, it.readText()) }
            })
            File(context.filesDir, "avatars.json").takeIf { it.exists() }?.let { put("avatars", it.readText()) }
            // Extras: one that can't be read is left out, the rest is still worth a file.
            fun extra(name: String, text: () -> String) { runCatching(text).onSuccess { put(name, it) }.onFailure { AppLog.w("backup", "$name left out", it) } }
            extra("pictures") { context.accountPictures.exportJson() }
            extra("hidden") { context.hideRules.exportJson() }
            extra("newVideos") { NewVideos.exportJson(context) }
            if (accountsPassword != null && accountsPassword.isNotEmpty()) {
                put("accounts", encrypt(c.accounts.exportJson().toByteArray(), accountsPassword))
            }
        }
        context.contentResolver.openOutputStream(target, "wt")?.use { it.write(root.toString().toByteArray()) }
            ?: throw ProblemException(Problem.BACKUP_WRITE)
    }

    /** What a backup contains, read before restoring (to ask for the password only when needed). */
    data class Peek(val createdAt: Long, val hasAccounts: Boolean)

    suspend fun peek(source: Uri): Peek = withContext(Dispatchers.IO) {
        val root = read(source)
        Peek(root["createdAt"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L, root["accounts"] != null)
    }

    /** Restores everything in the file; accounts only when [accountsPassword] is given (wrong password throws). */
    suspend fun import(source: Uri, accountsPassword: CharArray?) = withContext(Dispatchers.IO) {
        val root = read(source)
        // Decrypt first, so a wrong password fails before anything is changed.
        val accounts = root["accounts"]?.takeIf { accountsPassword != null }?.let { decrypt(it.jsonObject, accountsPassword!!) }
        root["settings"]?.let { c.settings.importJson(it.jsonObject) }
        root["history"]?.jsonPrimitive?.content?.let(c.library::importJson)
        root["local"]?.jsonObject?.forEach { (name, v) ->
            if (name.matches(Regex("local_[0-9]+\\.json"))) File(context.filesDir, name).writeText(v.jsonPrimitive.content)
        }
        root["avatars"]?.jsonPrimitive?.content?.let { File(context.filesDir, "avatars.json").writeText(it) }
        fun extra(name: String, restore: (String) -> Unit) {
            runCatching { root[name]?.jsonPrimitive?.content?.let(restore) }.onFailure { AppLog.w("backup", "$name not restored", it) }
        }
        extra("pictures") { context.accountPictures.importJson(it) }
        extra("hidden") { context.hideRules.importJson(it) }
        extra("newVideos") { NewVideos.importJson(context, it) }
        accounts?.let { c.accounts.importJson(String(it)) }
        c.sync.load()
        // Last, because it makes the activity start again.
        root["language"]?.jsonPrimitive?.content?.let { AppLanguages.choose(context, AppLanguage.entries.firstOrNull { l -> l.tag == it } ?: AppLanguage.PHONE) }
    }

    private fun read(source: Uri): JsonObject {
        val text = context.contentResolver.openInputStream(source)?.use { it.readBytes().decodeToString() } ?: throw ProblemException(Problem.BACKUP_READ)
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: throw ProblemException(Problem.BACKUP_NOT_OURS)
        if (root["format"]?.jsonPrimitive?.content != FORMAT) throw ProblemException(Problem.BACKUP_NOT_OURS)
        return root
    }

    private fun key(password: CharArray, salt: ByteArray, iter: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iter, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded, "AES")
    }

    private fun encrypt(plain: ByteArray, password: CharArray): JsonObject {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password, salt, ITER), GCMParameterSpec(128, iv)) }
        return buildJsonObject {
            put("kdf", KDF); put("iter", ITER)
            put("salt", b64(salt)); put("iv", b64(iv)); put("data", b64(cipher.doFinal(plain)))
        }
    }

    private fun decrypt(o: JsonObject, password: CharArray): ByteArray {
        fun s(k: String) = (o[k] as JsonPrimitive).content
        val iter = s("iter").toInt()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(password, unb64(s("salt")), iter), GCMParameterSpec(128, unb64(s("iv"))))
        }
        return runCatching { cipher.doFinal(unb64(s("data"))) }.getOrElse { throw ProblemException(Problem.BACKUP_PASSWORD) }
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    private companion object {
        const val FORMAT = "phmobile-backup"
        const val KDF = "PBKDF2WithHmacSHA256"
        const val ITER = 210_000
    }
}
