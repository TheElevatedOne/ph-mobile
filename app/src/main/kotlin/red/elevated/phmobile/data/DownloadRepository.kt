package red.elevated.phmobile.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.VideoDetail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Everything known about one download; kept in the app's private folder whatever the destination is. */
@Serializable
data class DownloadMeta(
    val viewKey: String,
    val title: String,
    val thumbnailUrl: String?,
    val height: Int,
    val durationSeconds: Int?,
    /** Legacy (DownloadManager) downloads only. */
    val downloadId: Long? = null,
    /** Sidecar id (new downloads). */
    val id: String? = null,
    val fileName: String? = null,
    /** AccountKey of the account that downloaded it: the Downloads list shows each account only its own. */
    val owner: String? = null,
    /** Final location: an absolute path, or a content:// URI inside the folder the user picked. */
    val location: String? = null,
    val streamUrl: String? = null,
    val status: Status = Status.DONE,
    val error: String? = null,
    val embedMetadata: Boolean = true,
    /** The whole video page at download time, so offline viewing shows channel, tags, comments and related. */
    val detail: VideoDetail? = null,
    val destinationTree: String? = null,
    /** When the download finished (ms); 0 = unknown (older entries). */
    val downloadedAt: Long = 0,
) {
    @Serializable
    enum class Status { QUEUED, DOWNLOADING, PROCESSING, DONE, FAILED, PAUSED }
}

data class DownloadedVideo(
    /** Local file (app storage) or null when the video lives in a user-picked folder ([uri]). */
    val file: File?,
    val uri: Uri?,
    val meta: DownloadMeta,
    val complete: Boolean,
    val failed: Boolean = false,
    /** 0..1 while downloading, null when unknown. */
    val progress: Float? = null,
    val sidecar: File? = null,
) {
    val sizeBytes: Long get() = file?.length() ?: 0L
    val paused: Boolean get() = meta.status == DownloadMeta.Status.PAUSED && !complete
    /** Queued, downloading or writing metadata. */
    val active: Boolean get() = !complete && !failed && !paused
}

/**
 * Downloads run in [DownloadWorker] (WorkManager, the app's own notification, OkHttp with the app's media
 * headers): to the app's private Movies folder by default, or to a folder the user picked (Storage Access
 * Framework, access to that folder only), optionally with metadata written into the MP4. Android's
 * DownloadManager is not used; files it fetched for older versions are only listed.
 *
 * A picked folder also gets a hidden index ([INDEX_NAME]), so after reinstalling the app, picking the same folder
 * brings the old downloads back ([importFolder]).
 */
class DownloadRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val account: StateFlow<String?>,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    val appDir: File get() = (context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(context.filesDir, "downloads")).apply { mkdirs() }
    private val metaDir: File get() = File(context.filesDir, "download-meta").apply { mkdirs() }

    // Declared before _items: scan() reads it while _items is being initialised.
    private val progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    private val _items = MutableStateFlow(scan())

    private fun owner(): String = AccountKey.of(account.value)

    /**
     * Downloads made before they were kept per account belong to the account signed in when this version first
     * ran (stored once in [legacyOwnerFile]).
     */
    private val legacyOwnerFile get() = File(context.filesDir, "download-legacy-owner")
    private val legacyOwner: String by lazy {
        runCatching { legacyOwnerFile.readText().trim() }.getOrNull()?.ifEmpty { null }
            ?: owner().also { o -> runCatching { legacyOwnerFile.writeText(o) } }
    }

    private fun mine(list: List<DownloadedVideo>, acc: String?): List<DownloadedVideo> {
        val me = AccountKey.of(acc)
        return list.filter { (it.meta.owner ?: legacyOwner) == me }
    }

    /** The signed-in account's downloads. */
    val items: StateFlow<List<DownloadedVideo>> = kotlinx.coroutines.flow.combine(_items, account) { list, acc -> mine(list, acc) }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, mine(_items.value, account.value))

    init {
        scope.launch {
            WorkManager.getInstance(context).getWorkInfosByTagFlow(DownloadWorker.TAG).collect { infos ->
                progress.value = infos.filter { it.state == WorkInfo.State.RUNNING }.mapNotNull { i ->
                    val id = i.progress.getString(DownloadWorker.KEY_ID) ?: return@mapNotNull null
                    id to i.progress.getFloat(DownloadWorker.KEY_PROGRESS, 0f)
                }.toMap()
                refresh()
            }
        }
    }

    data class Options(val height: Int, val nameStyle: NameStyle, val embedMetadata: Boolean, val tree: String?)

    fun enqueue(d: VideoDetail, stream: StreamVariant, options: Options) {
        val id = "${d.viewKey}_${stream.height}p"
        val meta = DownloadMeta(
            viewKey = d.viewKey, title = d.title, thumbnailUrl = d.thumbnailUrl, height = stream.height,
            durationSeconds = d.durationSeconds, id = id, fileName = fileName(d.title, d.viewKey, stream.height, options.nameStyle),
            streamUrl = stream.url, status = DownloadMeta.Status.QUEUED, embedMetadata = options.embedMetadata,
            detail = d, destinationTree = options.tree, owner = owner(),
        )
        writeMeta(meta)
        partFile(id).delete()
        DownloadNotifications.clear(context, id)
        startWork(id)
        refresh()
    }

    private fun startWork(id: String) {
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(DownloadWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, req)
    }

    fun readMeta(id: String): DownloadMeta? =
        runCatching { json.decodeFromString(DownloadMeta.serializer(), File(metaDir, "$id.json").readText()) }.getOrNull()

    fun writeMeta(m: DownloadMeta) {
        File(metaDir, "${m.id}.json").writeText(json.encodeToString(DownloadMeta.serializer(), m))
    }

    /** Partly downloaded bytes, kept while a download is paused or waiting to retry (resumed with a Range request). */
    fun partFile(id: String): File = File(File(context.noBackupFilesDir, "dl").apply { mkdirs() }, "$id.part")

    fun delete(item: DownloadedVideo) {
        item.meta.id?.let { WorkManager.getInstance(context).cancelUniqueWork(it); partFile(it).delete(); DownloadNotifications.clear(context, it) }
        item.file?.delete()
        item.uri?.let { u -> runCatching { DocumentFile.fromSingleUri(context, u)?.delete() } }
        item.sidecar?.delete()
        item.meta.destinationTree?.let { t -> scope.launch(Dispatchers.IO) { writeIndex(t) } }
        refresh()
    }

    /** Stops a running download but keeps what has arrived; [resume] carries on from there. */
    fun pause(id: String) {
        val m = readMeta(id) ?: return
        if (m.status == DownloadMeta.Status.DONE || m.status == DownloadMeta.Status.FAILED || m.status == DownloadMeta.Status.PROCESSING) return
        val paused = m.copy(status = DownloadMeta.Status.PAUSED).also(::writeMeta)
        WorkManager.getInstance(context).cancelUniqueWork(id)
        DownloadNotifications.paused(context, paused)
        refresh()
    }

    fun resume(id: String) {
        val m = readMeta(id) ?: return
        if (m.status != DownloadMeta.Status.PAUSED) return
        writeMeta(m.copy(status = DownloadMeta.Status.QUEUED, error = null))
        DownloadNotifications.clear(context, id)
        startWork(id)
        refresh()
    }

    /** Drops an unfinished download completely (no entry left). */
    fun cancel(id: String) {
        if (readMeta(id)?.status == DownloadMeta.Status.DONE) return
        WorkManager.getInstance(context).cancelUniqueWork(id)
        File(metaDir, "$id.json").delete()
        partFile(id).delete()
        DownloadNotifications.clear(context, id)
        refresh()
    }

    /** Re-queues a failed download with the same options. */
    fun retry(item: DownloadedVideo) {
        val m = item.meta
        val d = m.detail ?: return
        val stream = StreamVariant(format = red.elevated.phmobile.extractor.model.StreamFormat.MP4, height = m.height, width = null, url = m.streamUrl ?: return, isDefault = false)
        enqueue(d, stream, Options(m.height, NameStyle.KEEP, m.embedMetadata, m.destinationTree))
    }

    fun retry(id: String) {
        scope.launch(Dispatchers.IO) { scan().also { _items.value = it }.firstOrNull { it.meta.id == id }?.let(::retry) }
    }

    /** Re-reads the list off the main thread (file and folder checks are slow enough to stutter animations). */
    fun refresh() { scope.launch(Dispatchers.IO) { _items.value = scan() } }

    /** Re-reads the list and waits for it. */
    suspend fun refreshNow(): List<DownloadedVideo> = kotlinx.coroutines.withContext(Dispatchers.IO) { mine(scan().also { _items.value = it }, account.value) }

    private fun allMeta(): List<DownloadMeta> = metaDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
        runCatching { json.decodeFromString(DownloadMeta.serializer(), f.readText()) }.getOrNull()
    }

    private fun scan(): List<DownloadedVideo> {
        val now = progress.value
        val current = metaDir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            val m = runCatching { json.decodeFromString(DownloadMeta.serializer(), f.readText()) }.getOrNull() ?: return@mapNotNull null
            val loc = m.location
            val uri = loc?.takeIf { it.startsWith("content://") }?.let(Uri::parse)
            val file = loc?.takeIf { !it.startsWith("content://") }?.let(::File)
            val exists = file?.exists() == true || (uri != null && runCatching { DocumentFile.fromSingleUri(context, uri)?.exists() == true }.getOrDefault(false))
            DownloadedVideo(
                file = file, uri = uri, meta = m,
                complete = m.status == DownloadMeta.Status.DONE && exists,
                failed = m.status == DownloadMeta.Status.FAILED || (m.status == DownloadMeta.Status.DONE && !exists),
                progress = now[m.id], sidecar = f,
            )
        }
        // Downloads made by older versions (DownloadManager, sidecar next to the file).
        val legacy = appDir.listFiles { f -> f.name.endsWith(".mp4.json") }.orEmpty().mapNotNull { metaFile ->
            val meta = runCatching { json.decodeFromString(DownloadMeta.serializer(), metaFile.readText()) }.getOrNull() ?: return@mapNotNull null
            val file = File(metaFile.path.removeSuffix(".json"))
            val complete = file.exists() && file.length() > 0
            DownloadedVideo(file, null, meta, complete = complete, failed = !complete, sidecar = metaFile)
        }
        return (current + legacy).sortedByDescending { it.sidecar?.lastModified() ?: 0L }
    }

    // ------------------------------------------------------------ folder index (survives reinstalling the app)

    @Serializable
    private data class FolderIndex(val format: String = INDEX_FORMAT, val version: Int = 1, val items: List<DownloadMeta>)

    /**
     * Rewrites the hidden index in a picked folder from the finished downloads that live there: file name, video
     * details and quality. No stream links, cookies or account names are written.
     */
    fun writeIndex(tree: String) {
        runCatching {
            val dir = DocumentFile.fromTreeUri(context, Uri.parse(tree)) ?: return
            val entries = allMeta().filter { it.destinationTree == tree && it.status == DownloadMeta.Status.DONE && it.fileName != null }
                .map { it.copy(streamUrl = null, location = null, destinationTree = null, error = null) }
            val text = json.encodeToString(FolderIndex.serializer(), FolderIndex(items = entries))
            val file = dir.findFile(INDEX_NAME) ?: dir.createFile("application/octet-stream", INDEX_NAME) ?: return
            context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(text.toByteArray()) }
        }.onFailure { AppLog.w("download", "could not write the folder index", it) }
    }

    /**
     * Adds the videos already in a picked folder to Downloads: entries from the folder's index first, then any other
     * MP4 (title from the metadata the app writes into the file, else from the file name). Returns how many were
     * added. Slow on big folders: call off the main thread.
     */
    fun importFolder(tree: String): Int {
        val dir = DocumentFile.fromTreeUri(context, Uri.parse(tree)) ?: return 0
        val byName = runCatching { dir.listFiles().filter { it.isFile }.associateBy { it.name.orEmpty() } }.getOrDefault(emptyMap())
        val known = allMeta()
        val knownIds = known.mapNotNull { it.id }.toMutableSet()
        val knownLocations = known.mapNotNull { it.location }.toMutableSet()
        var added = 0
        fun add(m: DownloadMeta, doc: DocumentFile) {
            val id = m.id ?: return
            val loc = doc.uri.toString()
            if (id in knownIds || loc in knownLocations) return
            // Re-imported files keep their owner from the folder index; loose files go to the account importing them.
            writeMeta(m.copy(location = loc, destinationTree = tree, status = DownloadMeta.Status.DONE, streamUrl = null, error = null, owner = m.owner ?: owner()))
            knownIds += id; knownLocations += loc; added++
        }
        byName[INDEX_NAME]?.let { f ->
            runCatching {
                context.contentResolver.openInputStream(f.uri)?.use { json.decodeFromString(FolderIndex.serializer(), it.readBytes().decodeToString()) }
            }.getOrNull()?.takeIf { it.format == INDEX_FORMAT }?.items?.forEach { m ->
                m.fileName?.let(byName::get)?.let { add(m, it) }
            }
        }
        byName.values.filter { it.name.orEmpty().endsWith(".mp4", ignoreCase = true) }.forEach { doc ->
            if (doc.uri.toString() !in knownLocations) fromFile(doc)?.let { add(it, doc) }
        }
        if (added > 0) { writeIndex(tree); refresh() }
        return added
    }

    /** Best effort for an MP4 without an index entry: "Title [viewkey] 720p.mp4" plus the file's own tags. */
    private fun fromFile(doc: DocumentFile): DownloadMeta? {
        val name = doc.name ?: return null
        val match = NAME_PATTERN.find(name)
        val viewKey = match?.groupValues?.get(1)
        val height = match?.groupValues?.get(2)?.toIntOrNull() ?: 0
        var title: String? = null
        var duration: Int? = null
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(context, doc.uri)
                title = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                duration = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { (it / 1000).toInt() }
            } finally { r.release() }
        }
        val fallback = (if (match != null) name.substring(0, match.range.first) else name.substringBeforeLast('.'))
            .trim(' ', '_', '-').replace('_', ' ').ifBlank { name }
        val key = viewKey ?: ("file_" + Integer.toHexString(name.hashCode()))
        return DownloadMeta(
            viewKey = key, title = title ?: fallback, thumbnailUrl = null, height = height, durationSeconds = duration,
            id = if (viewKey != null) "${viewKey}_${height}p" else key, fileName = name, embedMetadata = false,
            downloadedAt = doc.lastModified(),
        )
    }

    companion object {
        /** Hidden file in a picked download folder listing what the app put there. */
        const val INDEX_NAME = ".phmobile-downloads.json"
        private const val INDEX_FORMAT = "phmobile-downloads"
        /** The app's file names: "…[viewkey] 720p.mp4", with spaces, "_" or "-" between the parts. */
        private val NAME_PATTERN = Regex("[ _-]?\\[([A-Za-z0-9]{4,40})][ _-](\\d{3,4})p\\.mp4$", RegexOption.IGNORE_CASE)
        private val UNSAFE = Regex("""[\\/:*?"<>|\u0000-\u001f]""")

        /** "Title words_[viewkey]_720p.mp4" with the chosen space style; safe on every file system. */
        fun fileName(title: String, viewKey: String, height: Int, style: NameStyle): String {
            var t = title.replace(UNSAFE, "").replace(Regex("\\s+"), " ").trim().take(120).ifEmpty { viewKey }
            t = when (style) {
                NameStyle.KEEP -> t
                NameStyle.UNDERSCORES -> t.replace(' ', '_')
                NameStyle.DASHES -> t.replace(' ', '-')
            }
            val sep = if (style == NameStyle.DASHES) "-" else if (style == NameStyle.UNDERSCORES) "_" else " "
            return "$t$sep[$viewKey]$sep${height}p.mp4"
        }
    }
}
