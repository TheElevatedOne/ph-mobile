package red.elevated.phmobile.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import androidx.work.BackoffPolicy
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Everything known about one download; kept in the app's private folder whatever the destination is. */
@Serializable
data class DownloadMeta(
    /** The video's key; "photo123", "gif123" or "album123" for the others. */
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
    /** Final location: an absolute path, or a content:// URI inside the folder the user picked. For an album, its folder. */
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
    /** Before version 2 everything was a video. */
    val kind: Kind = Kind.VIDEO,
    /** The site's number of the photo, GIF or album. */
    val mediaId: Long? = null,
    /** An album's photos in order, read when its download starts; how many are finished; how many of those the site no longer had. */
    val photoIds: List<Long> = emptyList(),
    val photosDone: Int = 0,
    val photosMissing: Int = 0,
    /** Size of what was downloaded, for an album all its photos so far; 0 = unknown (older entries). */
    val bytes: Long = 0,
    /** An album's first photo, as its picture in the list. */
    val cover: String? = null,
    /** When the download was added (ms), which is the order of the list; 0 = unknown (older entries). */
    val addedAt: Long = 0,
) {
    @Serializable
    enum class Status { QUEUED, DOWNLOADING, PROCESSING, DONE, FAILED, PAUSED }

    @Serializable
    enum class Kind { VIDEO, PHOTO, GIF, ALBUM }
}

/** One entry of the Downloads page: a video, a photo, a GIF or an album. */
data class DownloadedVideo(
    /** Local file (app storage) or null when it lives in a user-picked folder ([uri]). An album's is a folder. */
    val file: File?,
    val uri: Uri?,
    val meta: DownloadMeta,
    val complete: Boolean,
    val failed: Boolean = false,
    /** 0..1 while downloading, null when unknown. */
    val progress: Float? = null,
    val sidecar: File? = null,
) {
    val sizeBytes: Long get() = if (meta.bytes > 0) meta.bytes else file?.takeIf { it.isFile }?.length() ?: 0L
    val paused: Boolean get() = meta.status == DownloadMeta.Status.PAUSED && !complete
    /** Queued, downloading or writing metadata. */
    val active: Boolean get() = !complete && !failed && !paused
    /** Failed, and enough is known about it to try again. */
    val canRetry: Boolean get() = failed && meta.id != null && if (meta.kind == DownloadMeta.Kind.VIDEO) meta.detail != null else meta.mediaId != null
}

/**
 * Downloads run in [DownloadWorker] (WorkManager, the app's own notification, OkHttp with the app's media
 * headers): to the app's private Movies folder by default, or to a folder the user picked (Storage Access
 * Framework, access to that folder only), optionally with metadata written into the MP4. Android's
 * DownloadManager is not used; files it fetched for older versions are only listed. Photos, GIFs and albums go the
 * same way to the same places, an album into a folder of its own.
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

    // Declared before _items: scan() reads them while _items is being initialised.
    private val metaLock = Any()
    private val progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    private val _items = MutableStateFlow(scan())

    private fun owner(): String = AccountKey.of(account.value)

    /**
     * Downloads made before they were kept per account belong to the account signed in when this version first
     * ran (stored once in [legacyOwnerFile]).
     */
    private val legacyOwnerFile get() = File(context.filesDir, "download-legacy-owner")
    @Volatile private var legacyOwnerKnown: String? = null
    private var legacyOwner: String
        get() = legacyOwnerKnown ?: (runCatching { legacyOwnerFile.readText().trim() }.getOrNull()?.ifEmpty { null } ?: owner()).also { legacyOwner = it }
        set(value) { legacyOwnerKnown = value; runCatching { legacyOwnerFile.writeText(value) } }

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
        add(DownloadMeta(
            viewKey = d.viewKey, title = d.title, thumbnailUrl = d.thumbnailUrl, height = stream.height,
            durationSeconds = d.durationSeconds, id = id, fileName = fileName(d.title, d.viewKey, stream.height, options.nameStyle),
            streamUrl = stream.url, embedMetadata = options.embedMetadata, detail = d, destinationTree = options.tree,
        ))
    }

    /** Queues a photo or a GIF: the file at [url], which ends in [extension]. A GIF can be there twice, as GIF and as MP4. */
    fun enqueue(kind: DownloadMeta.Kind, mediaId: Long, title: String, thumbnailUrl: String?, url: String, extension: String, style: NameStyle, tree: String?) {
        val key = kind.name.lowercase() + mediaId
        add(DownloadMeta(
            viewKey = key, title = title, thumbnailUrl = thumbnailUrl, height = 0, durationSeconds = null, id = "${key}_$extension",
            fileName = DownloadNames.picture(title, kind, mediaId, extension, style), streamUrl = url, embedMetadata = false,
            destinationTree = tree, kind = kind, mediaId = mediaId,
        ))
    }

    /** Queues a whole album. False if it is in Downloads already; one that was not finished goes on where it stopped. */
    fun enqueueAlbum(mediaId: Long, title: String, thumbnailUrl: String?, style: NameStyle, tree: String?): Boolean {
        val id = "album$mediaId"
        val old = readMeta(id)
        if (old != null && _items.value.any { it.meta.id == id && it.complete }) return false
        if (old != null && old.status != DownloadMeta.Status.DONE) restart(old.copy(owner = owner()))
        else add(DownloadMeta(
            viewKey = id, title = title, thumbnailUrl = thumbnailUrl, height = 0, durationSeconds = null, id = id,
            fileName = DownloadNames.picture(title, DownloadMeta.Kind.ALBUM, mediaId, "", style), embedMetadata = false,
            destinationTree = tree, kind = DownloadMeta.Kind.ALBUM, mediaId = mediaId,
        ))
        return true
    }

    private fun add(meta: DownloadMeta) {
        meta.id?.let { partFile(it).delete() }
        restart(meta.copy(owner = owner(), addedAt = System.currentTimeMillis()))
    }

    private fun restart(meta: DownloadMeta) {
        val id = meta.id ?: return
        writeMeta(meta.copy(status = DownloadMeta.Status.QUEUED, error = null))
        DownloadNotifications.clear(context, id)
        startWork(meta)
        refresh()
    }

    private fun startWork(meta: DownloadMeta) {
        val id = meta.id ?: return
        val req = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag(DownloadWorker.TAG)
            // A long album may be interrupted several times: the waits should not double each time.
            .apply { if (meta.kind == DownloadMeta.Kind.ALBUM) setBackoffCriteria(BackoffPolicy.LINEAR, 30, java.util.concurrent.TimeUnit.SECONDS) }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, req)
    }

    fun readMeta(id: String): DownloadMeta? = synchronized(metaLock) {
        runCatching { json.decodeFromString(DownloadMeta.serializer(), File(metaDir, "$id.json").readText()) }.getOrNull()
    }

    fun writeMeta(m: DownloadMeta) = synchronized(metaLock) {
        // Written beside it first: an album's entry changes with every photo, and the list reads it at any moment.
        val new = File(metaDir, "${m.id}.json.new")
        new.writeText(json.encodeToString(DownloadMeta.serializer(), m))
        val file = File(metaDir, "${m.id}.json")
        if (!new.renameTo(file)) { new.copyTo(file, overwrite = true); new.delete() }
    }

    /** For the worker: stores [m], unless the download was paused or cancelled meanwhile. Then that stays, and null says so. */
    internal fun advance(m: DownloadMeta): DownloadMeta? = synchronized(metaLock) {
        val now = m.id?.let(::readMeta)
        if (now == null || now.status == DownloadMeta.Status.PAUSED) null else m.copy(owner = now.owner).also(::writeMeta)
    }

    /** Partly downloaded bytes, kept while a download is paused or waiting to retry (resumed with a Range request). */
    fun partFile(id: String): File = File(File(context.noBackupFilesDir, "dl").apply { mkdirs() }, "$id.part")

    fun delete(item: DownloadedVideo) {
        item.meta.id?.let { WorkManager.getInstance(context).cancelUniqueWork(it); partFile(it).delete(); DownloadNotifications.clear(context, it) }
        if (item.meta.kind != DownloadMeta.Kind.ALBUM) {
            item.file?.delete()
            item.uri?.let { u -> runCatching { DocumentFile.fromSingleUri(context, u)?.delete() } }
        }
        item.sidecar?.delete()
        scope.launch(Dispatchers.IO) {
            if (item.meta.kind == DownloadMeta.Kind.ALBUM) removeAlbum(item.meta)
            item.meta.destinationTree?.let(::writeIndex)
        }
        refresh()
    }

    /** Removes an album's photos and then its folder, unless something else was put into it. */
    internal fun removeAlbum(m: DownloadMeta) {
        val address = m.location ?: return
        val name = m.fileName ?: return
        runCatching {
            val folder = DownloadPlace.of(context, address)
            val (photos, others) = folder.entries().partition { DownloadNames.numberInAlbum(name, it.name) != null }
            photos.forEach(folder::remove)
            if (others.isEmpty()) folder.remove()
        }.onFailure { AppLog.w("download", "could not remove an album", it) }
    }

    /** The files of a finished photo, GIF or album, in order. Empty when they are gone. */
    suspend fun pictures(item: DownloadedVideo): List<Uri> = withContext(Dispatchers.IO) {
        val address = item.meta.location ?: return@withContext emptyList()
        val name = item.meta.fileName
        if (item.meta.kind != DownloadMeta.Kind.ALBUM || name == null) return@withContext listOf(uriOf(address))
        runCatching {
            DownloadPlace.of(context, address).entries().mapNotNull { e -> DownloadNames.numberInAlbum(name, e.name)?.let { it to uriOf(e.address) } }.sortedBy { it.first }.map { it.second }
        }.getOrDefault(emptyList())
    }

    private fun uriOf(address: String): Uri = if (DownloadPlace.isPicked(address)) Uri.parse(address) else Uri.fromFile(File(address))

    /** Stops a running download but keeps what has arrived; [resume] carries on from there. */
    fun pause(id: String) {
        val paused = synchronized(metaLock) {
            val m = readMeta(id) ?: return
            if (m.status == DownloadMeta.Status.DONE || m.status == DownloadMeta.Status.FAILED || m.status == DownloadMeta.Status.PROCESSING) return
            m.copy(status = DownloadMeta.Status.PAUSED).also(::writeMeta)
        }
        WorkManager.getInstance(context).cancelUniqueWork(id)
        DownloadNotifications.paused(context, paused)
        refresh()
    }

    fun resume(id: String) {
        readMeta(id)?.takeIf { it.status == DownloadMeta.Status.PAUSED }?.let(::restart)
    }

    /** Drops an unfinished download completely (no entry left). */
    fun cancel(id: String) {
        val m = synchronized(metaLock) {
            readMeta(id).also { if (it?.status == DownloadMeta.Status.DONE) return; File(metaDir, "$id.json").delete() }
        }
        WorkManager.getInstance(context).cancelUniqueWork(id)
        partFile(id).delete()
        if (m?.kind == DownloadMeta.Kind.ALBUM) scope.launch(Dispatchers.IO) { removeAlbum(m) }
        DownloadNotifications.clear(context, id)
        refresh()
    }

    /**
     * Queues a failed download again, with the same name and place. The worker asks the site for the address of the file:
     * the old one may have expired. An album goes on with the photo it failed at.
     */
    fun retry(item: DownloadedVideo) {
        if (!item.canRetry) return
        // Finished once, and its files are gone since then: from the beginning.
        val m = if (item.meta.status != DownloadMeta.Status.DONE) item.meta
        else item.meta.copy(location = null, photoIds = emptyList(), photosDone = 0, photosMissing = 0, bytes = 0, cover = null)
        restart(m.copy(streamUrl = null, addedAt = System.currentTimeMillis()))
    }

    fun retry(id: String) {
        scope.launch(Dispatchers.IO) { scan().also { _items.value = it }.firstOrNull { it.meta.id == id }?.let(::retry) }
    }

    // ------------------------------------------------------------ opening one from its notification

    private val _wanted = MutableStateFlow<String?>(null)
    /** The finished photo, GIF or album the Downloads page is to open, by the id of its entry. */
    val wanted: StateFlow<String?> = _wanted.asStateFlow()

    fun show(id: String?) { _wanted.value = id }

    /** An account got another name: its downloads stay its own. Both are [AccountKey]s. */
    fun moveOwner(from: String, to: String) {
        synchronized(metaLock) {
            allMeta().filter { (it.owner ?: legacyOwner) == from && it.id != null }.forEach { writeMeta(it.copy(owner = to)) }
        }
        if (legacyOwner == from) legacyOwner = to
        refresh()
    }

    /** Re-reads the list off the main thread (file and folder checks are slow enough to stutter animations). */
    fun refresh() { scope.launch(Dispatchers.IO) { _items.value = scan() } }

    /** Re-reads the list and waits for it. */
    suspend fun refreshNow(): List<DownloadedVideo> = withContext(Dispatchers.IO) { mine(scan().also { _items.value = it }, account.value) }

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
                progress = now[m.id] ?: m.photoIds.size.takeIf { it > 0 }?.let { m.photosDone.toFloat() / it }, sidecar = f,
            )
        }
        // Downloads made by older versions (DownloadManager, sidecar next to the file).
        val legacy = appDir.listFiles { f -> f.name.endsWith(".mp4.json") }.orEmpty().mapNotNull { metaFile ->
            val meta = runCatching { json.decodeFromString(DownloadMeta.serializer(), metaFile.readText()) }.getOrNull() ?: return@mapNotNull null
            val file = File(metaFile.path.removeSuffix(".json"))
            val complete = file.exists() && file.length() > 0
            DownloadedVideo(file, null, meta, complete = complete, failed = !complete, sidecar = metaFile)
        }
        return (current + legacy).sortedByDescending { it.meta.addedAt.takeIf { t -> t > 0 } ?: it.sidecar?.lastModified() ?: 0L }
    }

    // ------------------------------------------------------------ folder index (survives reinstalling the app)

    @Serializable
    private data class FolderIndex(val format: String = INDEX_FORMAT, val version: Int = 1, val items: List<DownloadMeta>)

    /**
     * Rewrites the hidden index in a picked folder from the finished downloads that live there: file name, details and
     * quality. No links to files, cookies or account names are written.
     */
    fun writeIndex(tree: String) {
        runCatching {
            val entries = allMeta().filter { it.destinationTree == tree && it.status == DownloadMeta.Status.DONE && it.fileName != null }
                .map { it.copy(streamUrl = null, location = null, destinationTree = null, error = null, cover = null, photoIds = emptyList()) }
            PickedPlace(context, Uri.parse(tree)).write(INDEX_NAME, json.encodeToString(FolderIndex.serializer(), FolderIndex(items = entries)))
        }.onFailure { AppLog.w("download", "could not write the folder index", it) }
    }

    /**
     * Adds what is already in a picked folder to Downloads: entries from the folder's index first, then any other MP4
     * (title from the metadata the app writes into the file, else from the file name) and the photos, GIFs and albums the
     * app named. Returns how many were added. Slow on big folders: call off the main thread.
     */
    fun importFolder(tree: String): Int {
        val folder = PickedPlace(context, Uri.parse(tree))
        val byName = runCatching { folder.entries().associateBy { it.name } }.getOrElse { return 0 }
        val known = allMeta()
        val knownIds = known.mapNotNull { it.id }.toMutableSet()
        val knownLocations = known.mapNotNull { it.location }.toMutableSet()
        var added = 0
        fun add(m: DownloadMeta, file: DownloadPlace.Entry) {
            val id = m.id ?: return
            if (id in knownIds || file.address in knownLocations || file.isFolder != (m.kind == DownloadMeta.Kind.ALBUM)) return
            // Re-imported files keep their owner from the folder index; loose files go to the account importing them.
            writeMeta(m.copy(location = file.address, destinationTree = tree, status = DownloadMeta.Status.DONE, streamUrl = null, error = null, owner = m.owner ?: owner()))
            knownIds += id; knownLocations += file.address; added++
        }
        runCatching { folder.text(INDEX_NAME)?.let { json.decodeFromString(FolderIndex.serializer(), it) } }
            .getOrNull()?.takeIf { it.format == INDEX_FORMAT }?.items?.forEach { m -> m.fileName?.let(byName::get)?.let { add(m, it) } }
        byName.values.filter { it.address !in knownLocations }.forEach { file ->
            val m = pictureFromFile(file) ?: if (!file.isFolder && file.name.endsWith(".mp4", ignoreCase = true)) fromFile(file) else null
            m?.let { add(it, file) }
        }
        if (added > 0) { writeIndex(tree); refresh() }
        return added
    }

    /** A photo, GIF or album without an index entry, by the name the app gave it. */
    private fun pictureFromFile(file: DownloadPlace.Entry): DownloadMeta? {
        val (kind, id, title) = DownloadNames.read(file.name) ?: return null
        val photos = if (kind != DownloadMeta.Kind.ALBUM) emptyList()
        else runCatching { PickedPlace(context, Uri.parse(file.address)).entries().filter { DownloadNames.numberInAlbum(file.name, it.name) != null } }.getOrDefault(emptyList()).ifEmpty { return null }
        val key = kind.name.lowercase() + id
        return DownloadMeta(
            viewKey = key, title = title, thumbnailUrl = null, height = 0, durationSeconds = null,
            id = if (kind == DownloadMeta.Kind.ALBUM) key else key + "_" + file.name.substringAfterLast('.').lowercase(), fileName = file.name, embedMetadata = false,
            downloadedAt = file.modified, kind = kind, mediaId = id, photosDone = photos.size, cover = photos.minByOrNull { it.name }?.address,
            bytes = if (kind == DownloadMeta.Kind.ALBUM) photos.sumOf { it.bytes } else file.bytes,
        )
    }

    /** Best effort for an MP4 without an index entry: "Title [viewkey] 720p.mp4" plus the file's own tags. */
    private fun fromFile(file: DownloadPlace.Entry): DownloadMeta? {
        val name = file.name.ifEmpty { return null }
        val match = NAME_PATTERN.find(name)
        val viewKey = match?.groupValues?.get(1)
        val height = match?.groupValues?.get(2)?.toIntOrNull() ?: 0
        var title: String? = null
        var duration: Int? = null
        runCatching {
            val r = android.media.MediaMetadataRetriever()
            try {
                r.setDataSource(context, Uri.parse(file.address))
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
            downloadedAt = file.modified,
        )
    }

    companion object {
        /** Hidden file in a picked download folder listing what the app put there. */
        const val INDEX_NAME = ".phmobile-downloads.json"
        private const val INDEX_FORMAT = "phmobile-downloads"
        /** The app's file names: "…[viewkey] 720p.mp4", with spaces, "_" or "-" between the parts. */
        private val NAME_PATTERN = Regex("[ _-]?\\[([A-Za-z0-9]{4,40})][ _-](\\d{3,4})p\\.mp4$", RegexOption.IGNORE_CASE)

        /** "Title words_[viewkey]_720p.mp4" with the chosen space style; safe on every file system. */
        fun fileName(title: String, viewKey: String, height: Int, style: NameStyle): String = DownloadNames.video(title, viewKey, height, style)
    }
}
