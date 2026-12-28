package red.elevated.phmobile.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.Transformer
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.ExtractorException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One download: fetch the MP4 with the app's media client (the CDN's headers), optionally remux it with
 * metadata (title, channel, tags, URL, video ID — no re-encoding), then place it in the app's folder or the
 * folder the user picked. Photos, GIFs and albums go the same way, without the metadata. Runs as a foreground
 * job so it survives leaving the app.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val c get() = applicationContext.container
    private val repo get() = c.downloads

    /** The entry as it is stored; changed only by [save]. */
    private lateinit var meta: DownloadMeta
    private var thumb: android.graphics.Bitmap? = null
    private var lastReport = 0L
    private var hidden = false

    /** Paused or cancelled while the last piece arrived: what is stored stays as it is. */
    private class Stopped : Exception()

    private fun save(changed: DownloadMeta) { meta = repo.advance(changed) ?: throw Stopped() }

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        meta = repo.readMeta(id) ?: return Result.failure()
        if (meta.status == DownloadMeta.Status.PAUSED || meta.status == DownloadMeta.Status.DONE) return Result.success()
        DownloadNotifications.ensureChannels(applicationContext)
        val part = repo.partFile(id)
        val temp = File(File(applicationContext.cacheDir, "dl").apply { mkdirs() }, "$id-${this.id}.tmp")
        val photosBefore = meta.photosDone
        return try {
            if (meta.kind == DownloadMeta.Kind.VIDEO) video(part, temp)
            else {
                show()
                // Pictures come one after another, those of several albums too: the site is asked for each of them.
                turn.withLock { if (meta.kind == DownloadMeta.Kind.ALBUM) album(temp) else picture(part) }
            }
            meta.destinationTree?.let(repo::writeIndex)
            DownloadNotifications.finished(applicationContext, meta, thumb)
            AppLog.i("download", "done: ${meta.fileName}")
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Stopped) {
            Result.success()
        } catch (e: Exception) {
            // Paused, cancelled or started again while a request was in flight, which then breaks off: not a failure.
            currentCoroutineContext().ensureActive()
            AppLog.w("download", "failed (attempt ${runAttemptCount + 1})", e)
            // With a link that has expired, trying again can't help: a new one was refused as well.
            val expired = (e as? ProblemException)?.problem == Problem.DOWNLOAD_LINK_EXPIRED
            val mayPass = (e is IOException && !expired) || e is ExtractorException.Network || e is ExtractorException.RateLimited ||
                (e is ExtractorException.Http && e.code >= 500)
            // An album that got on since the last attempt keeps going, however often it is interrupted.
            val again = mayPass && (runAttemptCount < 2 || meta.photosDone > photosBefore)
            val stored = repo.advance(meta.copy(status = if (again) DownloadMeta.Status.QUEUED else DownloadMeta.Status.FAILED, error = errorCode(e).take(200)))
            when {
                stored == null -> Result.success() // paused or cancelled just now
                again -> Result.retry()
                else -> { DownloadNotifications.failed(applicationContext, stored, stored.error); Result.failure() }
            }
        } finally {
            // The partial file stays while the download is paused, waiting to retry or was stopped by the system.
            val now = repo.readMeta(id)
            if (now == null || now.status == DownloadMeta.Status.DONE || now.status == DownloadMeta.Status.FAILED) part.delete()
            // Cancelled while a photo was being put away: the album's folder has been emptied before that.
            if (now == null && meta.kind == DownloadMeta.Kind.ALBUM) repo.removeAlbum(meta)
            temp.delete()
            repo.refresh()
        }
    }

    private suspend fun video(part: File, tagged: File) {
        save(meta.copy(status = DownloadMeta.Status.DOWNLOADING, error = null))
        show(done = part.length())
        thumb = loadThumb()
        load(part) {
            val detail = c.api.video(meta.viewKey)
            c.api.progressiveStreams(detail).firstOrNull { it.height == meta.height }?.url
        }
        var result = part
        if (meta.embedMetadata && meta.detail != null) {
            save(meta.copy(status = DownloadMeta.Status.PROCESSING))
            show(done = part.length())
            result = runCatching { remuxWithMetadata(part, tagged, meta); tagged }.getOrElse { e ->
                currentCoroutineContext().ensureActive()
                // The video is fine without tags; keep it rather than failing the download.
                AppLog.w("download", "metadata step failed, keeping the plain file", e)
                part
            }
        }
        finish(result, meta.fileName ?: "${meta.viewKey}_${meta.height}p.mp4")
        c.frames.capture(applicationContext, meta.viewKey, meta.location.orEmpty(), meta.durationSeconds)
    }

    private suspend fun picture(part: File) {
        val name = meta.fileName ?: throw ProblemException(Problem.DOWNLOAD_CREATE)
        val id = meta.mediaId ?: throw ProblemException(Problem.DOWNLOAD_NO_LINK)
        save(meta.copy(status = DownloadMeta.Status.DOWNLOADING, error = null))
        thumb = loadThumb()
        load(part) {
            if (meta.kind == DownloadMeta.Kind.PHOTO) c.api.photo(id).imageUrl
            else c.api.gif(id).let { if (name.endsWith(".gif")) it.gifUrl else it.mp4Url ?: it.webmUrl }
        }
        finish(part, name)
        // A clip has no picture of its own that could be shown without the site.
        if (DownloadNames.type(name).startsWith("video/")) c.frames.capture(applicationContext, meta.viewKey, meta.location.orEmpty(), null)
    }

    private suspend fun album(photo: File) {
        val name = meta.fileName ?: throw ProblemException(Problem.DOWNLOAD_CREATE)
        val folder = withContext(Dispatchers.IO) { destination().folder(name) }
        meta = meta.copy(location = folder.address) // so that the folder goes as well when this is cancelled right now
        save(meta.copy(status = DownloadMeta.Status.DOWNLOADING, error = null))
        show()
        thumb = loadThumb()
        AlbumDownload(c.api, ::save) { url, number, album ->
            photo.delete()
            download(url, photo)
            val bytes = photo.length()
            val address = withContext(Dispatchers.IO) { folder.put(photo, DownloadNames.inAlbum(name, number, album.photoIds.size, DownloadNames.extension(url, "jpg"))) }
            AlbumDownload.Stored(address, bytes)
        }.run(meta)
        save(meta.copy(status = DownloadMeta.Status.DONE, downloadedAt = System.currentTimeMillis()))
    }

    private fun destination(): DownloadPlace = meta.destinationTree?.let { DownloadPlace.of(applicationContext, it) } ?: AppPlace(repo.appDir)

    /** Moves the finished file to its destination and closes the entry. */
    private suspend fun finish(file: File, name: String) {
        // Paused or cancelled just as the last bytes arrived: don't overwrite that state.
        currentCoroutineContext().ensureActive()
        val bytes = file.length()
        val address = withContext(Dispatchers.IO) { destination().put(file, name) }
        save(meta.copy(status = DownloadMeta.Status.DONE, location = address, streamUrl = null, bytes = bytes, downloadedAt = System.currentTimeMillis()))
    }

    private suspend fun loadThumb(): android.graphics.Bitmap? {
        if (c.lock.enabled) return null
        val url = meta.thumbnailUrl ?: return null
        return runCatching {
            val r = c.imageLoader.execute(coil3.request.ImageRequest.Builder(applicationContext).data(url).size(256, 144).build())
            (r as? coil3.request.SuccessResult)?.image?.let { img -> (img as? coil3.BitmapImage)?.bitmap }
        }.getOrNull()
    }

    /** Loads the file at the entry's address; with [newLink] from the site when there is none or it has expired. */
    private suspend fun load(target: File, newLink: suspend () -> String?) {
        val old = meta.streamUrl
        if (old != null) try {
            return download(old, target)
        } catch (e: ProblemException) {
            if (e.problem != Problem.DOWNLOAD_LINK_EXPIRED) throw e
        }
        val url = newLink() ?: throw ProblemException(Problem.DOWNLOAD_NO_LINK)
        save(meta.copy(streamUrl = url))
        download(url, target)
    }

    private suspend fun download(url: String, target: File) = withContext(Dispatchers.IO) {
        if (url.startsWith(ASSET) || url.startsWith("android.resource://")) { sample(url, target); return@withContext }
        val have = if (target.exists()) target.length() else 0L
        val call = c.mediaClient.newCall(Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build())
        // Pausing breaks the connection at once, also while nothing arrives: a next worker never meets this one.
        val stop = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { r ->
                if (r.code == 416 && have > 0) { target.delete(); throw ProblemException(Problem.DOWNLOAD_RESUME) }
                if (r.code == 403 || r.code == 410) throw ProblemException(Problem.DOWNLOAD_LINK_EXPIRED, r.code.toString())
                if (!r.isSuccessful) throw ProblemException(Problem.HTTP, r.code.toString())
                val resumed = r.code == 206 && have > 0
                val start = if (resumed) have else 0L
                val total = r.body.contentLength().takeIf { it > 0 }?.let { it + start }
                var done = start
                var lastTime = 0L
                var lastBytes = start
                r.body.byteStream().use { input ->
                    java.io.FileOutputStream(target, resumed).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport > REPORT_MS) {
                                report(done, total, if (lastTime == 0L) 0L else (done - lastBytes) * 1000 / (now - lastTime).coerceAtLeast(1))
                                lastTime = now; lastBytes = done
                            }
                        }
                    }
                }
                if (total != null && done < total) throw ProblemException(Problem.DOWNLOAD_CUT_OFF)
            }
        } finally {
            stop.cancel()
        }
    }

    /** Demo mode (debug builds only): bundled samples, copied slowly so progress / pause can be tried. */
    private suspend fun sample(url: String, target: File) {
        val input = if (url.startsWith(ASSET)) applicationContext.assets.open(url.removePrefix(ASSET))
        else applicationContext.contentResolver.openInputStream(Uri.parse(url)) ?: throw ProblemException(Problem.DOWNLOAD_NO_LINK)
        input.use { i ->
            val total = i.available().toLong().takeIf { it > 0 }
            target.outputStream().use { out ->
                val buf = ByteArray(8 * 1024)
                var done = 0L
                while (true) {
                    val n = i.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n); done += n
                    kotlinx.coroutines.delay(40)
                    if (System.currentTimeMillis() - lastReport > REPORT_MS) report(done, total, n * 1000L / 40)
                }
            }
        }
    }

    private suspend fun report(done: Long, total: Long?, speed: Long) {
        lastReport = System.currentTimeMillis()
        val file = total?.let { done.toFloat() / it }
        val p = if (meta.kind == DownloadMeta.Kind.ALBUM) (meta.photosDone + (file ?: 0f)) / meta.photoIds.size.coerceAtLeast(1) else file
        setProgress(workDataOf(KEY_ID to meta.id, KEY_PROGRESS to (p ?: 0f)))
        show(p, done, total, speed)
    }

    /** The progress notification, which keeps the download alive while the app is closed. */
    private suspend fun show(progress: Float? = null, done: Long = 0, total: Long? = null, speed: Long = 0) {
        if (hidden) return
        val n = DownloadNotifications.progress(applicationContext, meta, progress, done, total, speed, thumb)
        val nid = DownloadNotifications.progressId(meta.id.orEmpty())
        try {
            setForeground(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ForegroundInfo(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(nid, n))
        } catch (e: IllegalStateException) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Android 12 and later refuse it to a retry that starts in the background; the download goes on without.
            hidden = true
            AppLog.w("download", "no progress notification", e)
        }
    }

    /** Container-level copy (no re-encode) into a new MP4 with QuickTime metadata keys most players read. */
    @OptIn(UnstableApi::class)
    private suspend fun remuxWithMetadata(input: File, output: File, meta: DownloadMeta) {
        val d = meta.detail ?: return
        val url = "https://www.pornhub.com/view_video.php?viewkey=${d.viewKey}"
        val tags = (d.categories.map { it.name } + d.tags.map { it.name }).distinct()
        val entries = buildList {
            add("com.apple.quicktime.title" to d.title)
            d.uploader?.name?.let { add("com.apple.quicktime.artist" to it) }
            add("com.apple.quicktime.comment" to "$url (viewkey ${d.viewKey})")
            if (tags.isNotEmpty()) add("com.apple.quicktime.keywords" to tags.joinToString(", "))
            if (d.pornstars.isNotEmpty()) add("com.apple.quicktime.description" to "Pornstars: " + d.pornstars.joinToString(", ") { it.name })
            d.uploadDate?.let { add("com.apple.quicktime.creationdate" to it) }
        }
        val provider = InAppMp4Muxer.MetadataProvider { set ->
            entries.forEach { (k, v) -> set.add(MdtaMetadataEntry(k, v.toByteArray(Charsets.UTF_8), MdtaMetadataEntry.TYPE_INDICATOR_STRING)) }
        }
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val transformer = Transformer.Builder(applicationContext)
                    .setMuxerFactory(InAppMp4Muxer.Factory(provider))
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                            if (cont.isActive) cont.resumeWithException(exportException)
                        }
                    })
                    .build()
                transformer.start(MediaItem.fromUri(Uri.fromFile(input)), output.absolutePath)
                cont.invokeOnCancellation { transformer.cancel() }
            }
        }
    }

    companion object {
        const val TAG = "download"
        const val KEY_ID = "id"
        const val KEY_PROGRESS = "progress"
        private const val ASSET = "asset:///"
        private const val REPORT_MS = 700L
        private val turn = Mutex()
    }
}
