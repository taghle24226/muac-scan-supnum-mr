package mr.supnum.muacscan.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import mr.supnum.muacscan.BuildConfig
import mr.supnum.muacscan.MuacScanApp
import mr.supnum.muacscan.core.data.SyncPayload
import java.util.concurrent.TimeUnit

/**
 * Sends unsynchronised measurements in batches (T7.1). Runs only when the user enabled sync in
 * E9 (§0 rule 2: off by default) and a network is available. Marks each accepted batch.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as MuacScanApp).container
        val s = c.settings.state.value
        if (!s.syncEnabled) return Result.success()
        val cfg = c.config.sync
        val uploader = HttpsUploader(cfg.connectTimeoutMs, cfg.readTimeoutMs)
        val deviceId = c.settings.installId()
        var sent = 0
        while (true) {
            val batch = c.measurements.unsynced(cfg.batchSize)
            if (batch.isEmpty()) break
            val json = SyncPayload.toJson(batch.map { it.toRecord() }, deviceId, BuildConfig.VERSION_NAME)
            when (val r = uploader.post(s.syncUrl, json, s.syncToken)) {
                HttpsUploader.Outcome.Ok -> {
                    val acknowledgedAt = System.currentTimeMillis()
                    for (row in batch) c.measurements.markSynced(row, acknowledgedAt)
                    sent += batch.size
                }
                is HttpsUploader.Outcome.Retry -> {
                    Log.i(TAG, "sync: retry later (${r.reason}), $sent sent")
                    return Result.retry()
                }
                is HttpsUploader.Outcome.Rejected -> {
                    Log.w(TAG, "sync refused: ${r.reason}")
                    return Result.failure()
                }
            }
            if (batch.size < cfg.batchSize) break
        }
        Log.i(TAG, "sync: $sent measurements sent")
        return Result.success()
    }

    private companion object {
        const val TAG = "MuacScan"
    }
}

/** Sync flavor scheduling (T7.1, T7.2). */
object SyncScheduler {
    private const val PERIODIC = "muac-sync-periodic"
    private const val NOW = "muac-sync-now"

    private fun constraints() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun apply(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelUniqueWork(NOW)
            return
        }
        val cfg = (context.applicationContext as MuacScanApp).container.config.sync
        wm.enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<SyncWorker>(cfg.periodicMinutes, TimeUnit.MINUTES)
                .setConstraints(constraints())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, cfg.backoffSeconds, TimeUnit.SECONDS)
                .build(),
        )
        requestNow(context)
    }

    /** After a new measurement or tape value: send as soon as a network is available. */
    fun requestNow(context: Context) {
        val c = (context.applicationContext as MuacScanApp).container
        if (!c.settings.state.value.syncEnabled) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, c.config.sync.backoffSeconds, TimeUnit.SECONDS)
                .build(),
        )
    }
}
