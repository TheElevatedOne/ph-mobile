package red.elevated.phmobile.data

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.documentfile.provider.DocumentFile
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import okhttp3.Request
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * One download: fetch the MP4 with the app's media client (the CDN's headers), optionally remux it with
 * metadata (title, channel, tags, URL, video ID — no re-encoding), then place it in the app's folder or the
 * folder the user picked. Runs as a foreground job so it survives leaving the app.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val repo get() = applicationContext.container.downloads

    private var thumb: android.graphics.Bitmap? = null

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        var meta = repo.readMeta(id) ?: return Result.failure()
        if (meta.status == DownloadMeta.Status.PAUSED || meta.status == DownloadMeta.Status.DONE) return Result.success()
        DownloadNotifications.ensureChannels(applicationContext)
        val work = File(applicationContext.cacheDir, "dl").apply { mkdirs() }
        val part = repo.partFile(id)
        val tagged = File(work, "$id.tagged.mp4")
        return try {
            meta = meta.copy(status = DownloadMeta.Status.DOWNLOADING, error = null).also(repo::writeMeta)
            setForeground(foreground(meta, null, part.length(), null, 0))
            thumb = loadThumb(meta)
            download(meta, part)
            // Paused or cancelled just as the last bytes arrived: don't overwrite that state below.
            kotlinx.coroutines.currentCoroutineContext().ensureActive()

            var result = part
            if (meta.embedMetadata && meta.detail != null) {
                meta = meta.copy(status = DownloadMeta.Status.PROCESSING).also(repo::writeMeta)
                setForeground(foreground(meta, null, part.length(), null, 0))
                result = runCatching { remuxWithMetadata(part, tagged, meta); tagged }.getOrElse { e ->
                    // The video is fine without tags; keep it rather than failing the download.
                    AppLog.w("download", "metadata step failed, keeping the plain file", e)
                    part
                }
            }

            val location = place(result, meta)
            meta = meta.copy(status = DownloadMeta.Status.DONE, location = location, streamUrl = null, downloadedAt = System.currentTimeMillis()).also(repo::writeMeta)
            meta.destinationTree?.let(repo::writeIndex)
            applicationContext.container.frames.capture(applicationContext, meta.viewKey, location, meta.durationSeconds)
            DownloadNotifications.finished(applicationContext, meta, thumb)
            AppLog.i("download", "done: ${meta.fileName}")
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("download", "failed (attempt ${runAttemptCount + 1})", e)
            // Paused or cancelled from the notification while a request was in flight: not a failure.
            val now = repo.readMeta(id)
            if (now == null || now.status == DownloadMeta.Status.PAUSED) return Result.success()
            if (e is IOException && e !is ExpiredLink && runAttemptCount < 2) {
                repo.writeMeta(meta.copy(status = DownloadMeta.Status.QUEUED, error = e.message))
                Result.retry()
            } else {
                val failed = meta.copy(status = DownloadMeta.Status.FAILED, error = e.message?.take(200)).also(repo::writeMeta)
                DownloadNotifications.failed(applicationContext, failed, failed.error)
                Result.failure()
            }
        } finally {
            // The partial file stays while the download is paused, waiting to retry or was stopped by the system.
            val now = repo.readMeta(id)
            if (now == null || now.status == DownloadMeta.Status.DONE || now.status == DownloadMeta.Status.FAILED) part.delete()
            tagged.delete()
            repo.refresh()
        }
    }

    /** The signed link stopped working: retrying the same URL can't help; "Retry" in the app fetches a new one. */
    private class ExpiredLink(code: Int) : IOException("The download link expired (HTTP $code). Open the video and download it again.")

    private suspend fun loadThumb(meta: DownloadMeta): android.graphics.Bitmap? {
        if (applicationContext.container.lock.enabled) return null
        val url = meta.thumbnailUrl ?: return null
        return runCatching {
            val c = applicationContext.container
            val r = c.imageLoader.execute(coil3.request.ImageRequest.Builder(applicationContext).data(url).size(256, 144).build())
            (r as? coil3.request.SuccessResult)?.image?.let { img -> (img as? coil3.BitmapImage)?.bitmap }
        }.getOrNull()
    }

    private suspend fun download(meta: DownloadMeta, target: File) = withContext(Dispatchers.IO) {
        val url = meta.streamUrl ?: throw IOException("No stream URL (the signed link may have expired)")
        if (url.startsWith("asset:///")) {
            // Demo mode (debug builds only): bundled sample videos, copied slowly so progress / pause can be tried.
            applicationContext.assets.open(url.removePrefix("asset:///")).use { i ->
                val total = i.available().toLong()
                target.outputStream().use { out ->
                    val buf = ByteArray(8 * 1024); var done = 0L; var lastReport = 0L
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        kotlinx.coroutines.delay(40)
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 700) { lastReport = now; report(meta, done, total, n * 1000L / 40) }
                    }
                }
            }
            return@withContext
        }
        val client = applicationContext.container.mediaClient
        val have = if (target.exists()) target.length() else 0L
        val req = Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        client.newCall(req).execute().use { r ->
            if (r.code == 416 && have > 0) { target.delete(); throw IOException("Could not resume; starting again") }
            if (r.code == 403 || r.code == 410) throw ExpiredLink(r.code)
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val resumed = r.code == 206 && have > 0
            val start = if (resumed) have else 0L
            val total = r.body.contentLength().takeIf { it > 0 }?.let { it + start }
            var done = start
            var lastReport = 0L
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
                        if (now - lastReport > 700) {
                            val speed = if (lastReport == 0L) 0L else (done - lastBytes) * 1000 / (now - lastReport)
                            lastReport = now; lastBytes = done
                            report(meta, done, total, speed)
                        }
                    }
                }
            }
            if (total != null && done < total) throw IOException("Connection closed early")
        }
    }

    private suspend fun report(meta: DownloadMeta, done: Long, total: Long?, speed: Long) {
        val p = total?.let { done.toFloat() / it }
        setProgress(workDataOf(KEY_ID to meta.id, KEY_PROGRESS to (p ?: 0f)))
        setForeground(foreground(meta, p, done, total, speed))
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

    /** Moves the finished file to its destination; returns the path or content URI. */
    private suspend fun place(file: File, meta: DownloadMeta): String = withContext(Dispatchers.IO) {
        val name = meta.fileName ?: "${meta.viewKey}_${meta.height}p.mp4"
        val tree = meta.destinationTree
        if (tree != null) {
            val dir = DocumentFile.fromTreeUri(applicationContext, Uri.parse(tree))
                ?: throw IOException("The download folder is no longer accessible")
            dir.findFile(name)?.delete()
            val doc = dir.createFile("video/mp4", name.removeSuffix(".mp4"))
                ?: throw IOException("Could not create the file in the download folder")
            applicationContext.contentResolver.openOutputStream(doc.uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("Could not write to the download folder")
            doc.uri.toString()
        } else {
            val target = File(repo.appDir, name)
            if (!file.renameTo(target)) file.copyTo(target, overwrite = true)
            target.absolutePath
        }
    }

    private fun foreground(meta: DownloadMeta, progress: Float?, done: Long, total: Long?, speed: Long): ForegroundInfo {
        val n = DownloadNotifications.progress(applicationContext, meta, progress, done, total, speed, thumb)
        val nid = DownloadNotifications.progressId(meta.id.orEmpty())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ForegroundInfo(nid, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(nid, n)
    }

    companion object {
        const val TAG = "download"
        const val KEY_ID = "id"
        const val KEY_PROGRESS = "progress"
    }
}
