package red.elevated.phmobile.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import red.elevated.phmobile.AppContainer
import java.io.File

/**
 * The user has changed the account's name on the site. The login stays, and everything the phone keeps for the account goes
 * along: history, favourites and waiting changes, marks on playlists, searches, downloads, its picture. (Saved pages are
 * only copies of the site's and are read again.) False if the new name can't be taken over.
 */
suspend fun renameAccount(context: Context, c: AppContainer, from: String, to: String): Boolean = withContext(Dispatchers.IO) {
    val names = c.accounts.accounts.value.map { it.username }
    if (from == to || to.isBlank() || from !in names || to in names) return@withContext false
    val files = accountFiles(context, from).zip(accountFiles(context, to)).filter { (old, new) -> old != new && old.exists() }
    // Copied first: every list reads its file the moment the account in use has its new name.
    files.forEach { (old, new) -> runCatching { old.copyTo(new, overwrite = true) }.onFailure { AppLog.w("accounts", "${old.name} not copied", it) } }
    val old = AccountKey.of(from)
    val new = AccountKey.of(to)
    if (old != new) {
        c.settings.searchHistory(old).first().asReversed().forEach { c.settings.addSearch(new, it) }
        c.downloads.moveOwner(old, new)
    }
    runCatching { context.accountPictures.rename(from, to) }.onFailure { AppLog.w("accounts", "picture not moved", it) }
    if (!c.accounts.rename(from, to)) return@withContext false
    c.sync.load()
    files.forEach { (file, copy) -> if (copy.exists()) file.delete() }
    if (old != new) c.settings.clearSearches(old)
    true
}

/** The files with one account's data, always in this order. Each store has its own way to make a name of the account's. */
internal fun accountFiles(context: Context, account: String): List<File> = accountFiles(context.filesDir, account) + NewVideos.seenFile(context, account)

internal fun accountFiles(dir: File, account: String): List<File> {
    val hash = AccountKey.of(account).removePrefix("a")
    return listOf(
        File(dir, "library/$hash.json"), // LocalLibrary
        File(dir, "playlist-marks/$hash.json"), // PlaylistMarks
        File(dir, "local_${account.hashCode().toUInt()}.json"), // SyncQueue
    )
}
