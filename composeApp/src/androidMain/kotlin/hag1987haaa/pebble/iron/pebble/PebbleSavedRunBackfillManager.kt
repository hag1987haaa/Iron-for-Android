package hag1987haaa.pebble.iron.pebble

import hag1987haaa.pebble.iron.R
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import hag1987haaa.pebble.iron.AndroidDependencies
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.tracker.PebbleOfflineSessionMeta
import hag1987haaa.pebble.iron.domain.tracker.PebbleTelemetryBatch
import hag1987haaa.pebble.iron.domain.tracker.SavedRunTelemetryMerger
import hag1987haaa.pebble.iron.util.AutoExporter
import hag1987haaa.pebble.iron.util.HealthUtils
import hag1987haaa.pebble.iron.util.WorkoutNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Instant
import kotlin.math.abs

/**
 * Automatically merges offline Pebble telemetry batches received while Android is IDLE/RESULT
 * into the corresponding already-saved workout in SQLite, OR creates a brand-new standalone
 * offline workout when Pebble sends a finished [PebbleOfflineSessionMeta], then syncs
 * Health Connect, refreshes Auto-Export files (.fit/.tcx/.gpx), and posts a summary notification.
 */
object PebbleSavedRunBackfillManager {
    private const val TAG = "PebbleSavedBackfill"
    private const val PARTIAL_FLUSH_DEBOUNCE_MS = 2_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val pendingBatches = mutableListOf<PebbleTelemetryBatch>()
    private var pendingOfflineMeta: PebbleOfflineSessionMeta? = null
    private var debounceJob: Job? = null

    fun enqueue(
        context: Context,
        batch: PebbleTelemetryBatch,
        sessionMeta: PebbleOfflineSessionMeta? = null,
    ) {
        if (batch.samples.isEmpty() && sessionMeta == null) return
        val appContext = context.applicationContext

        scope.launch {
            var shouldFlushNow = false
            mutex.withLock {
                if (batch.samples.isNotEmpty()) {
                    pendingBatches.add(batch)
                }
                if (sessionMeta != null) {
                    pendingOfflineMeta = sessionMeta
                }
                debounceJob?.cancel()
                debounceJob = null
                if (!batch.hasMore) {
                    shouldFlushNow = true
                } else {
                    // Safety debounce in case BT drops mid-transfer: persist partial chunks after 2s idle
                    debounceJob = scope.launch {
                        delay(PARTIAL_FLUSH_DEBOUNCE_MS)
                        flushPending(appContext)
                    }
                }
            }
            if (shouldFlushNow) {
                flushPending(appContext)
            }
        }
    }

    fun enqueueOfflineSession(context: Context, sessionMeta: PebbleOfflineSessionMeta) {
        val appContext = context.applicationContext
        scope.launch {
            mutex.withLock {
                pendingOfflineMeta = sessionMeta
                debounceJob?.cancel()
                debounceJob = null
            }
            flushPending(appContext)
        }
    }

    private suspend fun flushPending(appContext: Context) {
        val (batchesToProcess, sessionMeta) = mutex.withLock {
            if (pendingBatches.isEmpty() && pendingOfflineMeta == null) return
            val copy = pendingBatches.toList()
            val meta = pendingOfflineMeta
            pendingBatches.clear()
            pendingOfflineMeta = null
            debounceJob?.cancel()
            debounceJob = null
            copy to meta
        }

        try {
            val repo = KmpDependencies.runRepository
            val allRuns = repo.getAllRuns().first()
            val matchedSummary = if (batchesToProcess.isNotEmpty()) {
                SavedRunTelemetryMerger.findMatchingRun(allRuns, batchesToProcess)
            } else {
                null
            }

            if (matchedSummary == null) {
                if (sessionMeta != null && sessionMeta.isFinished) {
                    createStandaloneOfflineRun(appContext, allRuns, batchesToProcess, sessionMeta)
                } else {
                    Log.i(TAG, "No saved workout overlaps incoming offline telemetry (${batchesToProcess.size} batches)")
                }
                return
            }

            val fullRun = repo.getRunDetails(matchedSummary.id) ?: return
            val profile = KmpDependencies.appSettings.calorieProfile()
            val mergeResult = SavedRunTelemetryMerger.merge(fullRun, batchesToProcess, profile)

            if (!mergeResult.modified) {
                Log.i(TAG, "Saved workout id=${fullRun.id} already up to date; no new telemetry merged")
                return
            }

            val mergedRun = mergeResult.updatedRun
            Log.i(
                TAG,
                "Auto-merging Pebble telemetry into saved workout id=${mergedRun.id} ('${mergedRun.name}'): " +
                    "+${mergeResult.addedHeartRateSamples} HR samples, +${mergeResult.addedSteps} steps"
            )

            // 1. Update SQLite (route + summary stats)
            repo.updateRunTelemetry(mergedRun)

            // 2. Re-sync Health Connect (overwrites existing record via clientRecordId + newer clientRecordVersion)
            var hcSynced = false
            try {
                val hcId = AndroidDependencies.healthConnectManager.writeRunActivity(mergedRun)
                if (hcId != null) {
                    repo.updateHealthConnectId(mergedRun.id, hcId)
                    hcSynced = true
                    Log.i(TAG, "Health Connect updated for workout id=${mergedRun.id} (recordId=$hcId)")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Health Connect re-sync failed after Pebble backfill", e)
            }

            // 3. Re-run Auto-Export (replaces previous iron_<id>_*.{fit,tcx,gpx} files in SAF folder)
            val exportedFormats = try {
                val latestFromDb = repo.getRunDetails(mergedRun.id) ?: mergedRun
                AutoExporter.execute(appContext, latestFromDb).also {
                    Log.i(TAG, "AutoExporter refreshed files for workout id=${mergedRun.id}: $it")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Auto-export failed after Pebble backfill", e)
                emptyList()
            }

            // 4. Notify user via consolidated notification (forwards to Pebble) + Toast
            WorkoutNotificationHelper.notifyWorkoutSaved(
                context = appContext,
                run = mergedRun,
                mode = WorkoutNotificationHelper.SaveMode.OFFLINE_MERGED,
                healthConnectSynced = hcSynced,
                exportedFormats = exportedFormats,
            )
            val workoutLabel = mergedRun.name?.takeIf { it.isNotBlank() } ?: mergedRun.type.name
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    appContext,
                    appContext.getString(R.string.pebble_data_merged_toast, workoutLabel),
                    Toast.LENGTH_LONG
                ).show()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to auto-merge Pebble telemetry into saved workout", e)
        }
    }

    private suspend fun createStandaloneOfflineRun(
        appContext: Context,
        existingRuns: List<RunActivity>,
        batches: List<PebbleTelemetryBatch>,
        meta: PebbleOfflineSessionMeta,
    ) {
        val repo = KmpDependencies.runRepository
        val settings = KmpDependencies.appSettings

        // Deduplicate against retries: skip if a workout starting within +/- 5s already exists
        if (meta.startEpochSeconds > 0L) {
            val duplicate = existingRuns.any { abs(it.startTime.epochSeconds - meta.startEpochSeconds) <= 5L }
            if (duplicate) {
                Log.i(TAG, "Standalone offline workout starting at ${meta.startEpochSeconds} already saved; skipping duplicate")
                return
            }
        }

        val activityType = WorkoutTypeRegistry.findById(meta.activityTypeId)?.baseActivityType
            ?: ActivityType.entries.getOrNull(meta.activityTypeId)
            ?: ActivityType.RUNNING

        val allSamples = batches
            .flatMap { it.samples }
            .sortedBy { it.timestampSeconds }
            .distinctBy { it.timestampSeconds }

        val startSec = when {
            meta.startEpochSeconds > 0L -> meta.startEpochSeconds
            allSamples.isNotEmpty() -> allSamples.first().timestampSeconds
            else -> System.currentTimeMillis() / 1000L
        }
        val durationSec = meta.activeDurationSeconds.coerceAtLeast(
            if (meta.endEpochSeconds > startSec) meta.endEpochSeconds - startSec else 1L
        )
        val endSec = when {
            meta.endEpochSeconds > startSec -> meta.endEpochSeconds
            allSamples.isNotEmpty() && allSamples.last().timestampSeconds > startSec -> allSamples.last().timestampSeconds
            else -> startSec + durationSec
        }

        var cumulativeSteps = 0
        val hrValues = mutableListOf<Int>()
        val routePoints = allSamples.mapNotNull { sample ->
            cumulativeSteps += sample.stepDelta
            sample.heartRate?.let { hrValues.add(it) }
            if (sample.heartRate == null && sample.stepDelta == 0) {
                null
            } else {
                LocationPoint(
                    latitude = 0.0,
                    longitude = 0.0,
                    altitude = null,
                    speed = null,
                    heartRate = sample.heartRate,
                    steps = cumulativeSteps,
                    timestamp = Instant.fromEpochSeconds(sample.timestampSeconds),
                )
            }
        }

        val totalSteps = maxOf(meta.totalSteps, cumulativeSteps).takeIf { it > 0 }
        val avgHr = if (hrValues.isNotEmpty()) hrValues.average() else meta.avgHeartRate?.toDouble()
        val maxHr = if (hrValues.isNotEmpty()) hrValues.max().toDouble() else meta.maxHeartRate?.toDouble()

        val calories = HealthUtils.calculateCalories(
            type = activityType,
            profile = settings.calorieProfile(),
            durationSeconds = durationSec,
            distanceMeters = 0.0,
            elevationGainMeters = 0.0,
            avgHeartRate = avgHr,
        )

        val newRun = RunActivity(
            type = activityType,
            startTime = Instant.fromEpochSeconds(startSec),
            endTime = Instant.fromEpochSeconds(endSec),
            distanceMeters = 0.0,
            durationSeconds = durationSec,
            calories = calories,
            steps = totalSteps,
            avgHeartRate = avgHr,
            maxHeartRate = maxHr,
            route = routePoints,
        ).withSanitizedTimestamps()

        val savedId = repo.saveRun(newRun)
        val persistedRun = repo.getRunDetails(savedId) ?: newRun.copy(id = savedId)
        Log.i(
            TAG,
            "Saved standalone offline Pebble workout id=$savedId type=$activityType dur=${durationSec}s steps=$totalSteps hrSamples=${hrValues.size}"
        )

        var hcSynced = false
        try {
            val hcId = AndroidDependencies.healthConnectManager.writeRunActivity(persistedRun)
            if (hcId != null && savedId != 0L) {
                repo.updateHealthConnectId(savedId, hcId)
                hcSynced = true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Health Connect sync failed for standalone offline workout id=$savedId", e)
        }

        val exportedFormats = try {
            AutoExporter.execute(appContext, persistedRun)
        } catch (e: Exception) {
            Log.e(TAG, "Auto-export failed for standalone offline workout id=$savedId", e)
            emptyList()
        }

        WorkoutNotificationHelper.notifyWorkoutSaved(
            context = appContext,
            run = persistedRun,
            mode = WorkoutNotificationHelper.SaveMode.OFFLINE_NEW,
            healthConnectSynced = hcSynced,
            exportedFormats = exportedFormats,
        )
    }
}
