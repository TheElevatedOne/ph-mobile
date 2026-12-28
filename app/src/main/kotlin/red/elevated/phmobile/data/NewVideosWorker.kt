package red.elevated.phmobile.data

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import red.elevated.phmobile.MainActivity
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.privacy.Disguise
import java.io.File
import java.util.concurrent.TimeUnit

/** [names]: whether the notification may say who uploaded. */
@Serializable
data class NewVideosConfig(val on: Boolean = false, val names: Boolean = false, val hours: Int = 6)

/** One account's view of the list of its subscriptions, the newest video first. */
@Serializable
data class SeenVideos(
    /** The videos on the first page when the user last looked at the list. */
    val seen: List<String> = emptyList(),
    /** The newest video of the last notification: without a newer one there is nothing to say again. */
    val told: String? = null,
) {
    /** What was added on top of what the user has seen. A video that turns up further down is not new, only moved. */
    fun newOn(page: List<VideoSummary>): List<VideoSummary> = seen.toHashSet().let { known -> page.takeWhile { it.viewKey !in known } }
}

/** Who uploaded [videos], each name once: the first [MAX], and how many are left out. */
internal fun uploaders(videos: List<VideoSummary>): Pair<List<String>, Int> {
    val names = videos.mapNotNull { it.uploader?.name?.trim()?.ifEmpty { null } }.distinct()
    return names.take(MAX) to (names.size - MAX).coerceAtLeast(0)
}

private const val MAX = 3

/**
 * An optional notification when channels and models the user follows have new videos. Off until the user wants it. It
 * makes no sound and only says "3 new videos"; names only if the user allows them, and never while an app lock is set.
 */
object NewVideos {
    const val CHANNEL = "new_videos"
    /** The notification opens the app with this: show the list of subscriptions. */
    const val ACTION_OPEN = "red.elevated.phmobile.OPEN_SUBSCRIPTIONS"
    val HOURS = listOf(3, 6, 12, 24)
    private const val WORK = "new-videos"
    private const val ID = 0x4E56
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile private var state: MutableStateFlow<NewVideosConfig>? = null
    private fun prefs(context: Context) = context.getSharedPreferences("new_videos", Context.MODE_PRIVATE)

    private fun flow(context: Context): MutableStateFlow<NewVideosConfig> = state ?: synchronized(this) {
        state ?: MutableStateFlow(prefs(context).run { NewVideosConfig(getBoolean("on", false), getBoolean("names", false), getInt("hours", 6)) }).also { state = it }
    }

    fun config(context: Context): StateFlow<NewVideosConfig> = flow(context).asStateFlow()

    fun set(context: Context, config: NewVideosConfig) {
        val old = flow(context).value
        prefs(context).edit { putBoolean("on", config.on); putBoolean("names", config.names); putInt("hours", config.hours) }
        flow(context).value = config
        if (config.on != old.on || config.hours != old.hours) schedule(context, config)
        // What stands on the screen may show more than is allowed now.
        if (!config.on || !config.names) NotificationManagerCompat.from(context).cancel(ID)
    }

    /** Every few hours, only online and not on the last of the battery. Android picks the exact moment. */
    private fun schedule(context: Context, config: NewVideosConfig) {
        val work = WorkManager.getInstance(context)
        if (!config.on) { work.cancelUniqueWork(WORK); return }
        val request = PeriodicWorkRequestBuilder<NewVideosWorker>(config.hours.toLong(), TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun exportJson(context: Context): String = json.encodeToString(NewVideosConfig.serializer(), config(context).value)
    fun importJson(context: Context, text: String) = set(context, json.decodeFromString(NewVideosConfig.serializer(), text).let { c -> c.copy(hours = c.hours.takeIf { it in HOURS } ?: 6) })

    // ---- what each account has seen ----

    private fun file(context: Context, account: String) = File(File(context.filesDir, "new-videos"), AccountKey.of(account) + ".json")

    private fun read(context: Context, account: String): SeenVideos? =
        file(context, account).takeIf { it.exists() }?.let { f -> runCatching { json.decodeFromString(SeenVideos.serializer(), f.readText()) }.getOrNull() }

    private fun write(context: Context, account: String, state: SeenVideos) {
        val f = file(context, account)
        synchronized(this) {
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(json.encodeToString(SeenVideos.serializer(), state))
            }.onFailure { AppLog.w("new-videos", "not saved", it) }
        }
    }

    /** Call when the user looks at the list of subscriptions, with its first page. Off the main thread. */
    fun markSeen(context: Context, account: String, page: List<VideoSummary>) {
        if (!config(context).value.on || page.isEmpty()) return
        write(context, account, SeenVideos(page.map { it.viewKey }))
        NotificationManagerCompat.from(context).cancel(ID)
    }

    /** What [account] has seen, for an account that gets another name. */
    internal fun seenFile(context: Context, account: String): File = file(context, account)

    /** With an account that is removed from the app. */
    fun forget(context: Context, account: String) { file(context, account).delete() }

    /** Compares [page], the newest videos of the subscriptions, with what [account] has seen, and tells the user. */
    internal fun check(context: Context, account: String, page: List<VideoSummary>) {
        if (page.isEmpty()) return
        val state = read(context, account)
        // The first time everything would be new.
        if (state == null || state.seen.isEmpty()) return write(context, account, SeenVideos(page.map { it.viewKey }))
        val new = state.newOn(page)
        AppLog.i("new-videos", "${new.size} new")
        if (new.isEmpty() || new.first().viewKey == state.told) return
        if (notify(context, new, all = new.size == page.size)) write(context, account, state.copy(told = new.first().viewKey))
    }

    @SuppressLint("MissingPermission") // DownloadNotifications.allowed checks it
    private fun notify(context: Context, videos: List<VideoSummary>, all: Boolean): Boolean {
        if (!DownloadNotifications.allowed(context)) return false
        val res = context.resources
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            // Quiet: it shows up in the list, without a sound or a pop-up. The user can change that in the phone's settings.
            NotificationChannel(CHANNEL, res.getString(R.string.new_videos_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val title = res.getQuantityString(if (all) R.plurals.new_videos_count_more else R.plurals.new_videos_count, videos.size, videos.size)
        val names = if (config(context).value.names && !context.container.lock.enabled) uploaders(videos) else null
        val icon = if (Disguise.isDisguised(context)) android.R.drawable.ic_popup_sync else R.drawable.ic_stat_ph
        fun builder() = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(icon).setContentTitle(title)
        val open = PendingIntent.getActivity(
            context, ID, Intent(context, MainActivity::class.java).setAction(ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val note = builder().setContentIntent(open).setAutoCancel(true).setNumber(videos.size)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(builder().build()) // the lock screen never shows names
            .apply {
                names?.takeIf { it.first.isNotEmpty() }?.let { (some, more) ->
                    val list = some.joinToString(", ")
                    setContentText(if (more == 0) res.getString(R.string.new_videos_from, list) else res.getQuantityString(R.plurals.new_videos_from_more, more, list, more))
                }
            }.build()
        return runCatching { NotificationManagerCompat.from(context).notify(ID, note) }.onFailure { AppLog.w("new-videos", "not shown", it) }.isSuccess
    }
}

/** One look at the first page of the subscriptions. It asks the site once and never again before the next run, whatever happens. */
class NewVideosWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        if (!NewVideos.config(applicationContext).value.on || !DownloadNotifications.allowed(applicationContext)) return Result.success()
        val account = c.accounts.active.value ?: return Result.success()
        try {
            val page = withContext(Dispatchers.IO) { withTimeout(TIMEOUT_MS) { c.api.subscriptionFeed(1) } }
            // Another account may have been chosen meanwhile.
            if (c.accounts.active.value == account) withContext(Dispatchers.IO) { NewVideos.check(applicationContext, account, applicationContext.hideRules.filter(page.items)) }
        } catch (e: CancellationException) {
            if (isStopped) throw e
            AppLog.w("new-videos", "no answer in time")
        } catch (e: Exception) {
            // Offline, a limit of the site or an ended session: the next run is soon enough, and the app says it when it is opened.
            AppLog.w("new-videos", "not checked", e)
        }
        return Result.success()
    }

    private companion object {
        const val TIMEOUT_MS = 60_000L
    }
}
