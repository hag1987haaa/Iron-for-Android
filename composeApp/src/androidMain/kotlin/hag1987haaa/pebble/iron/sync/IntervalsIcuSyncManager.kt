package hag1987haaa.pebble.iron.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.data.remote.IntervalsAthleteInfo
import hag1987haaa.pebble.iron.data.remote.IntervalsIcuClient
import hag1987haaa.pebble.iron.data.remote.IntervalsResult
import hag1987haaa.pebble.iron.data.remote.IntervalsSyncStatus
import hag1987haaa.pebble.iron.domain.security.SecretKeys
import hag1987haaa.pebble.iron.domain.security.SecretStorage
import hag1987haaa.pebble.iron.util.ExternalNotesFormatter
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

enum class IntervalsAutoSyncStatus {
    SKIPPED,
    SYNCED,
    QUEUED,
}

data class IntervalsFlushOutcome(
    val syncedCount: Int,
    val failedCount: Int,
    val hasRetryableFailure: Boolean,
)

class IntervalsIcuSyncManager(
    private val appContext: Context,
    private val secretStorage: SecretStorage,
) {
    private val httpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(30, TimeUnit.SECONDS)
                    readTimeout(30, TimeUnit.SECONDS)
                    writeTimeout(60, TimeUnit.SECONDS)
                }
            }
        }
    }

    private val client: IntervalsIcuClient by lazy {
        IntervalsIcuClient(httpClient)
    }

    fun hasApiKey(): Boolean = secretStorage.hasKey(SecretKeys.INTERVALS_ICU_API_KEY)

    fun saveApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        secretStorage.put(SecretKeys.INTERVALS_ICU_API_KEY, trimmed)
        if (trimmed.isEmpty()) {
            KmpDependencies.appSettings.isIntervalsIcuEnabled = false
        }
    }

    fun clearApiKey() {
        secretStorage.delete(SecretKeys.INTERVALS_ICU_API_KEY)
        KmpDependencies.appSettings.isIntervalsIcuEnabled = false
        cancelScheduledUploads()
    }

    suspend fun testConnection(overrideApiKey: String? = null): IntervalsResult<IntervalsAthleteInfo> =
        withContext(Dispatchers.IO) {
            val key = overrideApiKey?.trim()?.takeIf { it.isNotEmpty() }
                ?: secretStorage.get(SecretKeys.INTERVALS_ICU_API_KEY)
                ?: return@withContext IntervalsResult.Failure(message = "API key is not set")
            client.testConnection(key)
        }

    /**
     * Queues a newly saved workout for automatic upload if and only if
     * Intervals.icu integration + auto-sync are enabled and a personal API key is configured.
     */
    suspend fun enqueueAutoSync(runId: Long) {
        if (runId <= 0L) return
        val settings = KmpDependencies.appSettings
        if (!settings.isIntervalsIcuEnabled || !settings.isIntervalsIcuAutoSyncEnabled) return
        if (!hasApiKey()) return

        val run = KmpDependencies.runRepository.getRunDetails(runId) ?: return
        if (run.intervalsSyncStatus == IntervalsSyncStatus.SYNCED) return
        // Heart-rate-only recordings are merged into an imported ride rather than uploaded.
        if (run.type == hag1987haaa.pebble.iron.domain.model.ActivityType.HR_ONLY) return

        val externalId = IntervalsIcuClient.resolveExternalId(run)
        KmpDependencies.runRepository.updateIntervalsSyncStatus(
            runId = runId,
            activityId = run.intervalsActivityId,
            externalId = externalId,
            syncStatus = IntervalsSyncStatus.PENDING,
            lastError = null,
        )
        schedulePendingUploads()
    }

    /**
     * Attempts an immediate upload on workout completion so the consolidated notification
     * can report the real Intervals.icu sync status. Falls back to WorkManager queuing
     * when offline, slow (>15s), or temporarily failing.
     */
    suspend fun syncNowOrEnqueueAutoSync(runId: Long, timeoutMs: Long = 15_000L): IntervalsAutoSyncStatus {
        if (runId <= 0L) return IntervalsAutoSyncStatus.SKIPPED
        val settings = KmpDependencies.appSettings
        if (!settings.isIntervalsIcuEnabled || !settings.isIntervalsIcuAutoSyncEnabled) {
            return IntervalsAutoSyncStatus.SKIPPED
        }
        if (!hasApiKey()) return IntervalsAutoSyncStatus.SKIPPED

        val run = KmpDependencies.runRepository.getRunDetails(runId) ?: return IntervalsAutoSyncStatus.SKIPPED
        if (run.type == hag1987haaa.pebble.iron.domain.model.ActivityType.HR_ONLY) {
            return IntervalsAutoSyncStatus.SKIPPED
        }
        if (run.intervalsSyncStatus == IntervalsSyncStatus.SYNCED) {
            return IntervalsAutoSyncStatus.SYNCED
        }

        val immediateResult = withTimeoutOrNull(timeoutMs) {
            uploadRunNow(runId)
        }
        return when (immediateResult) {
            is IntervalsResult.Success -> IntervalsAutoSyncStatus.SYNCED
            is IntervalsResult.Failure -> {
                if (immediateResult.isRetryable) IntervalsAutoSyncStatus.QUEUED else IntervalsAutoSyncStatus.SKIPPED
            }
            null -> {
                // Timed out waiting for network; queue for background retry so notification isn't stalled.
                enqueueAutoSync(runId)
                IntervalsAutoSyncStatus.QUEUED
            }
        }
    }

    /**
     * Immediately uploads (or re-uploads) a specific workout on explicit user action,
     * bypassing the Wi-Fi-only background constraint.
     */
    suspend fun uploadRunNow(runId: Long): IntervalsResult<String?> = withContext(Dispatchers.IO) {
        val settings = KmpDependencies.appSettings
        if (!settings.isIntervalsIcuEnabled) {
            return@withContext IntervalsResult.Failure(message = "Intervals.icu integration is disabled")
        }
        val apiKey = secretStorage.get(SecretKeys.INTERVALS_ICU_API_KEY)
            ?: return@withContext IntervalsResult.Failure(message = "API key is not configured")
        val run = KmpDependencies.runRepository.getRunDetails(runId)
            ?: return@withContext IntervalsResult.Failure(message = "Workout not found")

        val externalId = IntervalsIcuClient.resolveExternalId(run)
        val description = ExternalNotesFormatter.format(run, settings)
        when (val result = client.uploadActivity(apiKey, run, descriptionOverride = description)) {
            is IntervalsResult.Success -> {
                val resolvedActivityId = result.data.activityId ?: run.intervalsActivityId
                KmpDependencies.runRepository.updateIntervalsSyncStatus(
                    runId = runId,
                    activityId = resolvedActivityId,
                    externalId = result.data.externalId,
                    syncStatus = IntervalsSyncStatus.SYNCED,
                    lastError = null,
                )
                IntervalsResult.Success(resolvedActivityId)
            }
            is IntervalsResult.Failure -> {
                val nextStatus = if (result.isRetryable) IntervalsSyncStatus.PENDING else IntervalsSyncStatus.FAILED
                KmpDependencies.runRepository.updateIntervalsSyncStatus(
                    runId = runId,
                    activityId = run.intervalsActivityId,
                    externalId = externalId,
                    syncStatus = nextStatus,
                    lastError = result.message,
                )
                if (result.isRetryable) {
                    schedulePendingUploads()
                }
                result
            }
        }
    }

    /**
     * Unified single-button sync for DetailScreen:
     * - If not yet uploaded (no intervalsActivityId), uploads FIT + title + notes (POST).
     * - If already uploaded, updates title & notes via PUT; if the remote activity was deleted (HTTP 404),
     *   automatically falls back to re-uploading the FIT file (POST).
     */
    suspend fun syncOrUpdateRunNow(runId: Long): IntervalsResult<String> = withContext(Dispatchers.IO) {
        val run = KmpDependencies.runRepository.getRunDetails(runId)
            ?: return@withContext IntervalsResult.Failure(message = "Workout not found")

        if (run.intervalsActivityId.isNullOrBlank()) {
            return@withContext when (val res = uploadRunNow(runId)) {
                is IntervalsResult.Success -> {
                    val idText = res.data?.let { " (ID: $it)" } ?: ""
                    IntervalsResult.Success("Uploaded to Intervals.icu$idText")
                }
                is IntervalsResult.Failure -> res
            }
        }

        when (val putRes = updateRunMetadataNow(runId)) {
            is IntervalsResult.Success -> {
                IntervalsResult.Success("Updated title & notes on Intervals.icu")
            }
            is IntervalsResult.Failure -> {
                if (putRes.statusCode == 404) {
                    Log.i(TAG, "Remote activity ${run.intervalsActivityId} returned 404; re-uploading FIT")
                    when (val reupload = uploadRunNow(runId)) {
                        is IntervalsResult.Success -> {
                            val idText = reupload.data?.let { " (ID: $it)" } ?: ""
                            IntervalsResult.Success("Re-uploaded to Intervals.icu$idText")
                        }
                        is IntervalsResult.Failure -> reupload
                    }
                } else {
                    putRes
                }
            }
        }
    }

    /**
     * Pushes updated workout name & notes to an already-synced Intervals.icu activity (PUT).
     */
    suspend fun updateRunMetadataNow(runId: Long): IntervalsResult<Unit> = withContext(Dispatchers.IO) {
        val settings = KmpDependencies.appSettings
        if (!settings.isIntervalsIcuEnabled) {
            return@withContext IntervalsResult.Failure(message = "Intervals.icu integration is disabled")
        }
        val apiKey = secretStorage.get(SecretKeys.INTERVALS_ICU_API_KEY)
            ?: return@withContext IntervalsResult.Failure(message = "API key is not configured")
        val run = KmpDependencies.runRepository.getRunDetails(runId)
            ?: return@withContext IntervalsResult.Failure(message = "Workout not found")
        val activityId = run.intervalsActivityId?.takeIf { it.isNotBlank() }
            ?: return@withContext IntervalsResult.Failure(message = "Workout has no Intervals.icu activity ID yet")

        val description = ExternalNotesFormatter.format(run, settings)
        val result = client.updateActivityMetadata(
            apiKey = apiKey,
            activityId = activityId,
            name = run.name,
            description = description,
        )
        if (result is IntervalsResult.Failure) {
            KmpDependencies.runRepository.updateIntervalsSyncStatus(
                runId = runId,
                activityId = activityId,
                externalId = run.intervalsExternalId,
                syncStatus = run.intervalsSyncStatus ?: IntervalsSyncStatus.SYNCED,
                lastError = result.message,
            )
        } else {
            KmpDependencies.runRepository.updateIntervalsSyncStatus(
                runId = runId,
                activityId = activityId,
                externalId = run.intervalsExternalId,
                syncStatus = IntervalsSyncStatus.SYNCED,
                lastError = null,
            )
        }
        result
    }

    suspend fun flushPendingUploads(): IntervalsFlushOutcome = withContext(Dispatchers.IO) {
        val settings = KmpDependencies.appSettings
        if (!settings.isIntervalsIcuEnabled) {
            return@withContext IntervalsFlushOutcome(0, 0, false)
        }
        val apiKey = secretStorage.get(SecretKeys.INTERVALS_ICU_API_KEY)
        if (apiKey.isNullOrBlank()) {
            return@withContext IntervalsFlushOutcome(0, 0, false)
        }

        val pendingIds = KmpDependencies.runRepository.getPendingIntervalsRunIds()
        var synced = 0
        var failed = 0
        var hasRetryable = false

        for (runId in pendingIds) {
            val run = KmpDependencies.runRepository.getRunDetails(runId) ?: continue
            val externalId = IntervalsIcuClient.resolveExternalId(run)
            val description = ExternalNotesFormatter.format(run, settings)
            when (val res = client.uploadActivity(apiKey, run, descriptionOverride = description)) {
                is IntervalsResult.Success -> {
                    val resolvedActivityId = res.data.activityId ?: run.intervalsActivityId
                    KmpDependencies.runRepository.updateIntervalsSyncStatus(
                        runId = runId,
                        activityId = resolvedActivityId,
                        externalId = res.data.externalId,
                        syncStatus = IntervalsSyncStatus.SYNCED,
                        lastError = null,
                    )
                    synced++
                }
                is IntervalsResult.Failure -> {
                    if (res.isRetryable) {
                        hasRetryable = true
                        KmpDependencies.runRepository.updateIntervalsSyncStatus(
                            runId = runId,
                            activityId = run.intervalsActivityId,
                            externalId = externalId,
                            syncStatus = IntervalsSyncStatus.PENDING,
                            lastError = res.message,
                        )
                    } else {
                        failed++
                        KmpDependencies.runRepository.updateIntervalsSyncStatus(
                            runId = runId,
                            activityId = run.intervalsActivityId,
                            externalId = externalId,
                            syncStatus = IntervalsSyncStatus.FAILED,
                            lastError = res.message,
                        )
                    }
                }
            }
        }
        IntervalsFlushOutcome(synced, failed, hasRetryable)
    }

    fun schedulePendingUploads() {
        try {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<IntervalsIcuUploadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
            Log.i(TAG, "Scheduled Intervals.icu upload work (NetworkType.CONNECTED)")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule Intervals.icu upload work", e)
        }
    }

    fun cancelScheduledUploads() {
        try {
            WorkManager.getInstance(appContext).cancelUniqueWork(UNIQUE_WORK_NAME)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cancel Intervals.icu upload work", e)
        }
    }

    companion object {
        private const val TAG = "IntervalsIcuSyncManager"
        private const val UNIQUE_WORK_NAME = "iron_intervals_icu_pending_upload"
    }
}
