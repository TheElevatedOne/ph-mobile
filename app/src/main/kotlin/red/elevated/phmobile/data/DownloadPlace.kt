package red.elevated.phmobile.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException

/**
 * Where downloads are put: the app's own folder, one the user picked, or an album's folder in one of them. All of it is
 * slow enough to stay off the main thread.
 */
internal interface DownloadPlace {
    /** A file or folder in it; [address] is a path, or the content:// address the system gave it. */
    class Entry(val address: String, val name: String, val bytes: Long, val modified: Long, val isFolder: Boolean)

    val address: String
    fun entries(): List<Entry>
    /** The folder [name] in it, made if it is not there yet. */
    fun folder(name: String): DownloadPlace
    /** Moves [file] into it as [name], in the place of an older one, and returns its address. */
    fun put(file: File, name: String): String
    fun remove(entry: Entry)
    /** Removes the folder itself, which has to be empty. */
    fun remove()

    companion object {
        fun isPicked(address: String) = address.startsWith("content://")

        fun of(context: Context, address: String): DownloadPlace = if (isPicked(address)) PickedPlace(context, Uri.parse(address)) else AppPlace(File(address))
    }
}

/** A folder of the app, which other apps and the gallery don't see. */
internal class AppPlace(private val dir: File) : DownloadPlace {
    override val address: String get() = dir.absolutePath

    override fun entries() = dir.listFiles().orEmpty().map { DownloadPlace.Entry(it.absolutePath, it.name, if (it.isFile) it.length() else 0, it.lastModified(), it.isDirectory) }

    override fun folder(name: String): DownloadPlace {
        val folder = File(dir, name)
        if (!folder.isDirectory && !folder.mkdirs()) throw ProblemException(Problem.DOWNLOAD_CREATE)
        return AppPlace(folder)
    }

    override fun put(file: File, name: String): String {
        val target = File(dir, name)
        if (!file.renameTo(target)) { file.copyTo(target, overwrite = true); file.delete() }
        return target.absolutePath
    }

    override fun remove(entry: DownloadPlace.Entry) { File(dir, entry.name).delete() }
    override fun remove() { dir.delete() }
}

/**
 * A folder the user picked, or one inside it. A listing is read with one query and kept: DocumentFile asks the system again
 * for every single file, which takes seconds in a folder with hundreds of photos.
 */
internal class PickedPlace(private val context: Context, private val uri: Uri) : DownloadPlace {
    private val resolver = context.contentResolver
    private val here: String = if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.getDocumentId(uri) else DocumentsContract.getTreeDocumentId(uri)
    private val known: MutableMap<String, DownloadPlace.Entry> by lazy { read().associateByTo(LinkedHashMap()) { it.name } }

    override val address: String get() = document(here).toString()
    override fun entries(): List<DownloadPlace.Entry> = known.values.toList()

    private fun document(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(uri, id)

    private fun read(): List<DownloadPlace.Entry> = reach {
        val fields = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(uri, here), fields, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    add(DownloadPlace.Entry(document(id).toString(), c.getString(1).orEmpty(), c.getLong(3), c.getLong(4), c.getString(2) == Document.MIME_TYPE_DIR))
                }
            }
        } ?: throw ProblemException(Problem.DOWNLOAD_FOLDER)
    }

    override fun folder(name: String): DownloadPlace {
        val there = known[name]?.takeIf { it.isFolder }
        return PickedPlace(context, there?.let { Uri.parse(it.address) } ?: create(name, Document.MIME_TYPE_DIR))
    }

    override fun put(file: File, name: String): String {
        known[name]?.let(::remove)
        val target = create(name, DownloadNames.type(name))
        try {
            reach { resolver.openOutputStream(target) ?: throw ProblemException(Problem.DOWNLOAD_WRITE) }.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            known[name]?.let(::remove) // no half file in the user's folder
            throw e
        }
        file.delete()
        return target.toString()
    }

    private fun create(name: String, type: String): Uri {
        val made = reach { DocumentsContract.createDocument(resolver, document(here), type, name) } ?: throw ProblemException(Problem.DOWNLOAD_CREATE)
        known[name] = DownloadPlace.Entry(made.toString(), name, 0, System.currentTimeMillis(), type == Document.MIME_TYPE_DIR)
        return made
    }

    override fun remove(entry: DownloadPlace.Entry) {
        runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(entry.address)) }
        known.remove(entry.name)
    }

    override fun remove() { runCatching { DocumentsContract.deleteDocument(resolver, document(here)) } }

    /** The content of the file [name], or null if there is none. */
    fun text(name: String): String? = known[name]?.let { e -> reach { resolver.openInputStream(Uri.parse(e.address)) }?.use { it.readBytes().decodeToString() } }

    /** Writes [text] into the file [name], the old one if there is one: its address stays the same. */
    fun write(name: String, text: String) {
        val target = known[name]?.let { Uri.parse(it.address) } ?: create(name, "application/octet-stream")
        reach { resolver.openOutputStream(target, "wt") ?: throw ProblemException(Problem.DOWNLOAD_WRITE) }.use { it.write(text.toByteArray()) }
    }

    /** A folder that was deleted, or whose permission was taken away, fails in many ways; they all mean the same to the user. */
    private fun <T> reach(block: () -> T): T = try {
        block()
    } catch (e: RuntimeException) {
        throw ProblemException(Problem.DOWNLOAD_FOLDER, cause = e)
    } catch (e: FileNotFoundException) {
        throw ProblemException(Problem.DOWNLOAD_FOLDER, cause = e)
    }
}
