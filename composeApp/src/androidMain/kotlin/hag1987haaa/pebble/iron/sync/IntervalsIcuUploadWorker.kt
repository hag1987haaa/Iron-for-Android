package hag1987haaa.pebble.iron.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import hag1987haaa.pebble.iron.AndroidDependencies

/**
 * WorkManager worker (100% AndroidX / JobScheduler, no GMS dependency)
 * that flushes pending Intervals.icu uploads when network constraints are met.
 */
class IntervalsIcuUploadWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            AndroidDependencies.initialize(applicationContext)
            val outcome = AndroidDependencies.intervalsIcuSyncManager.flushPendingUploads()
            Log.i(TAG, "Flush completed: synced=${outcome.syncedCount}, failed=${outcome.failedCount}, retryable=${outcome.hasRetryableFailure}")
            if (outcome.hasRetryableFailure) Result.retry() else Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error during Intervals.icu background sync", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "IntervalsUploadWorker"
    }
}
