package red.elevated.phmobile.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import red.elevated.phmobile.MainActivity
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.privacy.Disguise

/**
 * The app's own download notifications: PH status icon, the video's title and thumbnail, a real progress bar with
 * size and speed, Pause / Resume / Cancel, then "Downloaded" (tap to play) or "Download failed" (Retry).
 * With the app lock on, titles and thumbnails are left out ("Video"), and the lock screen only shows that a
 * download is running.
 */
object DownloadNotifications {
    const val CHANNEL = "downloads"
    private const val CHANNEL_DONE = "downloads_done"
    const val ACTION_OPEN_DOWNLOADS = "red.elevated.phmobile.OPEN_DOWNLOADS"
    const val EXTRA_PLAY = "play"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads in progress", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        if (nm.getNotificationChannel(CHANNEL_DONE) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    /** Whether the app may post notifications (Android 13+ asks; older versions only have the system switch). */
    fun allowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Foreground (progress) notification id; finished / failed / paused use [statusId] so WorkManager can't remove them. */
    fun progressId(id: String) = id.hashCode()
    private fun statusId(id: String) = id.hashCode() xor 0x5A5A5A5

    private fun private(context: Context) = context.container.lock.enabled

    private fun title(context: Context, meta: DownloadMeta) = if (private(context)) "Video" else meta.title

    fun openDownloads(context: Context, playId: String? = null): PendingIntent {
        val i = Intent(context, MainActivity::class.java).setAction(ACTION_OPEN_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            .apply { playId?.let { putExtra(EXTRA_PLAY, it) } }
        return PendingIntent.getActivity(context, (playId ?: "list").hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun action(context: Context, action: String, id: String): PendingIntent {
        val i = Intent(context, DownloadActionReceiver::class.java).setAction(action).putExtra(DownloadActionReceiver.EXTRA_ID, id)
        return PendingIntent.getBroadcast(context, (action + id).hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The PH mark, or a plain download arrow while the app is disguised (Settings → Privacy). */
    private fun smallIcon(context: Context) =
        if (!Disguise.isDisguised(context)) R.drawable.ic_stat_ph else android.R.drawable.stat_sys_download_done

    private fun base(context: Context, channel: String, meta: DownloadMeta, thumb: Bitmap?): NotificationCompat.Builder {
        val hidden = private(context)
        val icon = smallIcon(context)
        val public = NotificationCompat.Builder(context, channel).setSmallIcon(icon)
            .setContentTitle(Disguise.label(context)).setContentText("Download").build()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(icon)
            .setColor(0xFFFF9000.toInt())
            .setContentTitle(title(context, meta))
            .setLargeIcon(if (hidden) null else thumb)
            .setVisibility(if (hidden) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setOnlyAlertOnce(true)
    }

    fun progress(context: Context, meta: DownloadMeta, progress: Float?, doneBytes: Long, totalBytes: Long?, bytesPerSecond: Long, thumb: Bitmap?): Notification {
        val id = meta.id.orEmpty()
        val text = when {
            meta.status == DownloadMeta.Status.PROCESSING -> "Writing metadata…"
            progress == null || totalBytes == null -> if (doneBytes > 0) "${size(doneBytes)} · ${speed(bytesPerSecond)}" else "Starting…"
            else -> "${(progress * 100).toInt()}% · ${size(doneBytes)} of ${size(totalBytes)} · ${speed(bytesPerSecond)}"
        }
        return base(context, CHANNEL, meta, thumb)
            .setContentText(text)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, ((progress ?: 0f) * 100).toInt(), progress == null || meta.status == DownloadMeta.Status.PROCESSING)
            .setContentIntent(openDownloads(context))
            .apply {
                if (meta.status != DownloadMeta.Status.PROCESSING) addAction(0, "Pause", action(context, DownloadActionReceiver.PAUSE, id))
            }
            .addAction(0, "Cancel", action(context, DownloadActionReceiver.CANCEL, id))
            .build()
    }

    fun paused(context: Context, meta: DownloadMeta) {
        val id = meta.id ?: return
        post(context, id, base(context, CHANNEL, meta, null).setContentText("Paused").setContentIntent(openDownloads(context))
            .addAction(0, "Resume", action(context, DownloadActionReceiver.RESUME, id))
            .addAction(0, "Cancel", action(context, DownloadActionReceiver.CANCEL, id)).build())
    }

    fun finished(context: Context, meta: DownloadMeta, thumb: Bitmap?) {
        val id = meta.id ?: return
        post(context, id, base(context, CHANNEL_DONE, meta, thumb).setContentText("Downloaded · tap to play").setAutoCancel(true)
            .setContentIntent(openDownloads(context, id)).build())
    }

    fun failed(context: Context, meta: DownloadMeta, error: String?) {
        val id = meta.id ?: return
        post(context, id, base(context, CHANNEL_DONE, meta, null).setContentText("Download failed" + (error?.let { ": $it" } ?: "")).setAutoCancel(true)
            .setContentIntent(openDownloads(context))
            .apply { if (meta.detail != null) addAction(0, "Retry", action(context, DownloadActionReceiver.RETRY, id)) }.build())
    }

    fun clear(context: Context, id: String) {
        val nm = NotificationManagerCompat.from(context)
        nm.cancel(statusId(id))
        nm.cancel(progressId(id))
    }

    private fun post(context: Context, id: String, n: Notification) {
        ensureChannels(context)
        if (!allowed(context)) return
        runCatching { NotificationManagerCompat.from(context).notify(statusId(id), n) }
    }

    private fun size(b: Long): String = when {
        b >= 1L shl 30 -> "%.2f GB".format(b / (1024.0 * 1024 * 1024))
        b >= 1L shl 20 -> "%.1f MB".format(b / (1024.0 * 1024))
        else -> "${b / 1024} KB"
    }

    private fun speed(bps: Long): String = if (bps <= 0) "–" else size(bps) + "/s"
}

/** Buttons in the download notifications. */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val repo = context.container.downloads
        when (intent.action) {
            PAUSE -> repo.pause(id)
            RESUME -> repo.resume(id)
            CANCEL -> repo.cancel(id)
            RETRY -> repo.retry(id)
        }
    }

    companion object {
        const val EXTRA_ID = "id"
        const val PAUSE = "red.elevated.phmobile.download.PAUSE"
        const val RESUME = "red.elevated.phmobile.download.RESUME"
        const val CANCEL = "red.elevated.phmobile.download.CANCEL"
        const val RETRY = "red.elevated.phmobile.download.RETRY"
    }
}
