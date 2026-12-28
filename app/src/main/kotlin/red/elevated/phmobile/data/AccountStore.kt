package red.elevated.phmobile.data

import red.elevated.phmobile.extractor.http.InMemoryCookieJar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import java.io.File

@Serializable
data class StoredCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val expiresAt: Long,
    val secure: Boolean,
    val httpOnly: Boolean,
    val hostOnly: Boolean,
) {
    fun toCookie(): Cookie = Cookie.Builder().name(name).value(value).path(path).expiresAt(expiresAt).apply {
        if (hostOnly) hostOnlyDomain(domain) else domain(domain)
        if (secure) secure()
        if (httpOnly) httpOnly()
    }.build()

    companion object {
        fun of(c: Cookie) = StoredCookie(c.name, c.value, c.domain, c.path, c.expiresAt, c.secure, c.httpOnly, c.hostOnly)
    }
}

@Serializable
data class Account(
    val username: String,
    val cookies: List<StoredCookie> = emptyList(),
    /** Only set when the user enabled "remember password". */
    val password: String? = null,
    val lastUsed: Long = 0,
)

@Serializable
private data class AccountsFile(val active: String? = null, val accounts: List<Account> = emptyList())

data class AccountSummary(val username: String, val hasSession: Boolean, val hasPassword: Boolean)

/**
 * All accounts in one Keystore-encrypted file. The active account's cookies live in [cookieJar];
 * every cookie change is written back encrypted.
 */
class AccountStore(dir: File, private val cipher: KeystoreCipher) {
    private val file = File(dir, "accounts.bin")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private var data: AccountsFile = load()

    private val _accounts = MutableStateFlow(summaries())
    val accounts: StateFlow<List<AccountSummary>> = _accounts.asStateFlow()

    private val _active = MutableStateFlow(data.active)
    val active: StateFlow<String?> = _active.asStateFlow()

    /** The jar the extractor uses. Before the username is known (mid-login) cookies are kept as "pending". */
    val cookieJar = object : InMemoryCookieJar() {
        override fun onChanged() = persistActiveCookies()
    }

    init {
        data.accounts.firstOrNull { it.username == data.active }?.let { acc ->
            cookieJar.replaceAll(acc.cookies.map { it.toCookie() })
        }
    }

    private fun load(): AccountsFile =
        cipher.readFile(file)?.let { runCatching { json.decodeFromString<AccountsFile>(it.decodeToString()) }.getOrNull() }
            ?: AccountsFile()

    private fun save() {
        cipher.writeFile(file, json.encodeToString(AccountsFile.serializer(), data).encodeToByteArray())
        _accounts.value = summaries()
        _active.value = data.active
    }

    /** Plain JSON of all accounts (cookies included) for an encrypted backup. Never written to disk as is. */
    fun exportJson(): String = synchronized(lock) { json.encodeToString(AccountsFile.serializer(), data) }

    /** Restores accounts from a backup (merged by username, the backup wins), then loads the active one's cookies. */
    fun importJson(text: String): Unit = synchronized(lock) {
        val incoming = json.decodeFromString(AccountsFile.serializer(), text)
        val merged = (data.accounts.filter { a -> incoming.accounts.none { it.username == a.username } } + incoming.accounts)
        data = AccountsFile(active = incoming.active ?: data.active, accounts = merged)
        save()
        data.accounts.firstOrNull { it.username == data.active }?.let { acc -> cookieJar.replaceAll(acc.cookies.map { it.toCookie() }) }
    }

    private fun summaries() = data.accounts.sortedByDescending { it.lastUsed }
        .map { AccountSummary(it.username, it.cookies.any { c -> c.name == "il" && c.expiresAt > System.currentTimeMillis() }, it.password != null) }

    private fun persistActiveCookies(): Unit = synchronized(lock) {
        val user = data.active ?: return
        val cookies = cookieJar.all().map(StoredCookie::of)
        data = data.copy(accounts = data.accounts.map { if (it.username == user) it.copy(cookies = cookies) else it })
        save()
    }

    /** Called after a successful login once the username is known. */
    fun completeLogin(username: String, rememberedPassword: String?): Unit = synchronized(lock) {
        val cookies = cookieJar.all().map(StoredCookie::of)
        val existing = data.accounts.firstOrNull { it.username == username }
        val updated = (existing ?: Account(username)).copy(
            cookies = cookies,
            // "Remember password" unchecked on this login → forget any previously stored one.
            password = rememberedPassword,
            lastUsed = System.currentTimeMillis(),
        )
        data = data.copy(active = username, accounts = data.accounts.filter { it.username != username } + updated)
        save()
    }

    fun rememberedPassword(username: String): String? = synchronized(lock) { data.accounts.firstOrNull { it.username == username }?.password }

    fun forgetPassword(username: String): Unit = synchronized(lock) {
        data = data.copy(accounts = data.accounts.map { if (it.username == username) it.copy(password = null) else it })
        save()
    }

    /** Switches to an account that still has a session. Returns false if it needs a fresh login. */
    fun switchTo(username: String): Boolean = synchronized(lock) {
        val acc = data.accounts.firstOrNull { it.username == username } ?: return false
        data = data.copy(active = username, accounts = data.accounts.map { if (it.username == username) it.copy(lastUsed = System.currentTimeMillis()) else it })
        save()
        cookieJar.replaceAll(acc.cookies.map { it.toCookie() })
        cookieJar.hasLoginCookie()
    }

    /** Clears the active account's cookies (keeps the account in the list) and deactivates it. */
    fun logoutActive(): Unit = synchronized(lock) {
        val user = data.active
        data = data.copy(active = null, accounts = data.accounts.map { if (it.username == user) it.copy(cookies = emptyList()) else it })
        save()
        // Deactivate first so the jar's change hook doesn't write anything back.
        cookieJar.clear()
    }

    /** Prepares a clean jar for a new login (keeps stored accounts). */
    fun beginLogin(): Unit = synchronized(lock) {
        data = data.copy(active = null)
        save()
        cookieJar.clear()
    }

    fun remove(username: String): Unit = synchronized(lock) {
        data = data.copy(active = data.active.takeIf { it != username }, accounts = data.accounts.filter { it.username != username })
        save()
    }

    /** The account has another name on the site; its login and password stay. False if it is not here or the new name is taken. */
    fun rename(from: String, to: String): Boolean = synchronized(lock) {
        if (to.isBlank() || data.accounts.none { it.username == from } || data.accounts.any { it.username == to }) return false
        data = data.copy(active = if (data.active == from) to else data.active, accounts = data.accounts.map { if (it.username == from) it.copy(username = to) else it })
        save()
        true
    }

    fun wipe(): Unit = synchronized(lock) {
        data = AccountsFile()
        file.delete()
        cookieJar.clear()
        _accounts.value = emptyList()
        _active.value = null
    }
}
