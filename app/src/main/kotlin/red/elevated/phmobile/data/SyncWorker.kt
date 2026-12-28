package red.elevated.phmobile.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import red.elevated.phmobile.container
import java.util.concurrent.TimeUnit

/**
 * Sends what still waits in the [SyncQueue] after the app was closed. The queue starts by itself with the app's process;
 * this only has Android start the process once the phone is online, and keeps it until the queue is through.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        if (c.accounts.active.value == null) return Result.success()
        val rest = withTimeoutOrNull(LIMIT_MS) {
            combine(c.sync.state, c.sync.status) { state, status ->
                when {
                    c.sync.owner == null -> null // not read yet
                    state.paused || state.pending.none { it.waits } -> Rest.NOTHING
                    status is SyncStatus.SignedOut || status is SyncStatus.SessionExpired || status is SyncStatus.Private -> Rest.USER
                    status is SyncStatus.Offline || status is SyncStatus.Waiting -> Rest.LATER
                    else -> null
                }
            }.first { it != null }
        } ?: Rest.LATER
        return if (rest == Rest.LATER) Result.retry() else Result.success()
    }

    /** What is left when this ends: nothing, something only the user can solve, or something for later. */
    private enum class Rest { NOTHING, USER, LATER }

    companion object {
        private const val WORK = "sync"
        /** Android stops a job after ten minutes. */
        private const val LIMIT_MS = 9 * 60_000L
        /** While the app is open it sends the change itself, within seconds. */
        private const val DELAY_S = 30L

        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(DELAY_S, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
