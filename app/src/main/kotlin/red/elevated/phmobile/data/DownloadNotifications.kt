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
        // For channels that exist this only changes the name (the app's language may be another one now).
        nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.downloads_channel_running), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, context.getString(R.string.downloads_channel_done), NotificationManager.IMPORTANCE_DEFAULT))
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

    private fun title(context: Context, meta: DownloadMeta) = if (private(context)) context.getString(R.string.downloads_notification_video) else meta.title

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
            .setContentTitle(Disguise.label(context)).setContentText(context.getString(R.string.downloads_notification_public)).build()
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
            meta.status == DownloadMeta.Status.PROCESSING -> context.getString(R.string.downloads_metadata)
            progress == null || totalBytes == null -> if (doneBytes > 0) "${size(context, doneBytes)} · ${speed(context, bytesPerSecond)}" else context.getString(R.string.downloads_notification_starting)
            else -> context.getString(R.string.downloads_notification_progress, (progress * 100).toInt(),
                size(context, doneBytes), size(context, totalBytes), speed(context, bytesPerSecond))
        }
        return base(context, CHANNEL, meta, thumb)
            .setContentText(text)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(100, ((progress ?: 0f) * 100).toInt(), progress == null || meta.status == DownloadMeta.Status.PROCESSING)
            .setContentIntent(openDownloads(context))
            .apply {
                if (meta.status != DownloadMeta.Status.PROCESSING) addAction(0, context.getString(R.string.common_pause), action(context, DownloadActionReceiver.PAUSE, id))
            }
            .addAction(0, context.getString(R.string.common_cancel), action(context, DownloadActionReceiver.CANCEL, id))
            .build()
    }

    fun paused(context: Context, meta: DownloadMeta) {
        val id = meta.id ?: return
        post(context, id, base(context, CHANNEL, meta, null).setContentText(context.getString(R.string.downloads_paused)).setContentIntent(openDownloads(context))
            .addAction(0, context.getString(R.string.common_resume), action(context, DownloadActionReceiver.RESUME, id))
            .addAction(0, context.getString(R.string.common_cancel), action(context, DownloadActionReceiver.CANCEL, id)).build())
    }

    fun finished(context: Context, meta: DownloadMeta, thumb: Bitmap?) {
        val id = meta.id ?: return
        post(context, id, base(context, CHANNEL_DONE, meta, thumb).setContentText(context.getString(R.string.downloads_notification_done)).setAutoCancel(true)
            .setContentIntent(openDownloads(context, id)).build())
    }

    fun failed(context: Context, meta: DownloadMeta, error: String?) {
        val id = meta.id ?: return
        val text = if (error == null) context.getString(R.string.downloads_failed) else context.getString(R.string.downloads_failed_reason, context.errorText(error))
        post(context, id, base(context, CHANNEL_DONE, meta, null).setContentText(text).setAutoCancel(true)
            .setContentIntent(openDownloads(context))
            .apply { if (meta.detail != null) addAction(0, context.getString(R.string.common_retry), action(context, DownloadActionReceiver.RETRY, id)) }.build())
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

    private fun size(context: Context, b: Long): String = when {
        b >= 1L shl 30 -> context.getString(R.string.size_gb, "%.2f".format(AppLanguages.locale, b / (1024.0 * 1024 * 1024)))
        b >= 1L shl 20 -> context.getString(R.string.size_mb, "%.1f".format(AppLanguages.locale, b / (1024.0 * 1024)))
        else -> context.getString(R.string.size_kb, (b / 1024).toString())
    }

    private fun speed(context: Context, bps: Long): String = if (bps <= 0) "–" else context.getString(R.string.size_per_second, size(context, bps))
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
