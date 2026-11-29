package hag1987haaa.pebble.iron.pebble

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import hag1987haaa.pebble.iron.AndroidDependencies
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.domain.tracker.PebbleTelemetryBatch
import hag1987haaa.pebble.iron.domain.tracker.SavedRunTelemetryMerger
import hag1987haaa.pebble.iron.util.AutoExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Automatically merges offline Pebble telemetry batches received while Android is IDLE/RESULT
 * into the corresponding already-saved workout in SQLite, then re-syncs Health Connect
 * and overwrites Auto-Export files (.fit/.tcx/.gpx).
 */
object PebbleSavedRunBackfillManager {
    private const val TAG = "PebbleSavedBackfill"
    private const val PARTIAL_FLUSH_DEBOUNCE_MS = 2_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val pendingBatches = mutableListOf<PebbleTelemetryBatch>()
    private var debounceJob: Job? = null

    fun enqueue(context: Context, batch: PebbleTelemetryBatch) {
        if (batch.samples.isEmpty()) return
        val appContext = context.applicationContext

        scope.launch {
            var shouldFlushNow = false
            mutex.withLock {
                pendingBatches.add(batch)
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

    private suspend fun flushPending(appContext: Context) {
        val batchesToProcess = mutex.withLock {
            if (pendingBatches.isEmpty()) return
            val copy = pendingBatches.toList()
            pendingBatches.clear()
            debounceJob?.cancel()
            debounceJob = null
            copy
        }

        try {
            val repo = KmpDependencies.runRepository
            val allRuns = repo.getAllRuns().first()
            val matchedSummary = SavedRunTelemetryMerger.findMatchingRun(allRuns, batchesToProcess)
            if (matchedSummary == null) {
                Log.i(TAG, "No saved workout overlaps incoming offline telemetry (${batchesToProcess.size} batches)")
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
            try {
                val hcId = AndroidDependencies.healthConnectManager.writeRunActivity(mergedRun)
                if (hcId != null) {
                    repo.updateHealthConnectId(mergedRun.id, hcId)
                    Log.i(TAG, "Health Connect updated for workout id=${mergedRun.id} (recordId=$hcId)")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Health Connect re-sync failed after Pebble backfill", e)
            }

            // 3. Re-run Auto-Export (replaces previous iron_<id>_*.{fit,tcx,gpx} files in SAF folder)
            try {
                val latestFromDb = repo.getRunDetails(mergedRun.id) ?: mergedRun
                AutoExporter.execute(appContext, latestFromDb)
                Log.i(TAG, "AutoExporter refreshed files for workout id=${mergedRun.id}")
            } catch (e: Exception) {
                Log.e(TAG, "Auto-export failed after Pebble backfill", e)
            }

            // 4. Notify user lightly via Toast
            val workoutLabel = mergedRun.name?.takeIf { it.isNotBlank() } ?: mergedRun.type.name
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(
                    appContext,
                    "Pebbleのデータを「$workoutLabel」に統合しました",
                    Toast.LENGTH_LONG
                ).show()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to auto-merge Pebble telemetry into saved workout", e)
        }
    }
}
