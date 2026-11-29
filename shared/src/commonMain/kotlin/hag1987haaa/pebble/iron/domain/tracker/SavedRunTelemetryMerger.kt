package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.model.CalorieProfile
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.util.HealthUtils
import kotlinx.datetime.Instant
import kotlin.math.abs

data class SavedRunMergeResult(
    val updatedRun: RunActivity,
    val addedHeartRateSamples: Int,
    val addedSteps: Int,
    val modified: Boolean,
)

/**
 * Merges offline-buffered Pebble telemetry batches (HR & step deltas) into an already-saved
 * [RunActivity] in the database — even days or weeks after the workout ended on Android.
 */
object SavedRunTelemetryMerger {

    private const val MATCH_MARGIN_SEC = 10L
    private const val SAMPLE_WINDOW_MARGIN_SEC = 2L

    private data class TimestampedSample(
        val timestampSeconds: Long,
        val intervalSeconds: Long,
        val heartRate: Int?,
        val stepDelta: Int,
    )

    /**
     * Finds the saved [RunActivity] with the largest temporal overlap with [batches].
     * Works regardless of how old the saved workout is (e.g. 1 week later).
     */
    fun findMatchingRun(
        runs: List<RunActivity>,
        batches: List<PebbleTelemetryBatch>,
    ): RunActivity? {
        if (runs.isEmpty() || batches.isEmpty()) return null

        var minBatchTs = Long.MAX_VALUE
        var maxBatchTs = Long.MIN_VALUE
        for (batch in batches) {
            val interval = batch.intervalSeconds.toLong().coerceAtLeast(1L)
            for (s in batch.samples) {
                if (s.timestampSeconds < minBatchTs) minBatchTs = s.timestampSeconds
                val endTs = s.timestampSeconds + interval
                if (endTs > maxBatchTs) maxBatchTs = endTs
            }
        }
        if (minBatchTs == Long.MAX_VALUE) return null

        var bestRun: RunActivity? = null
        var bestOverlapSec = 0L

        for (run in runs) {
            val runStartSec = run.startTime.epochSeconds
            val runEndSec = resolveRunEndSec(run)
            val overlapStart = maxOf(minBatchTs, runStartSec - MATCH_MARGIN_SEC)
            val overlapEnd = minOf(maxBatchTs, runEndSec + MATCH_MARGIN_SEC)
            val overlap = overlapEnd - overlapStart
            if (overlap > bestOverlapSec) {
                bestOverlapSec = overlap
                bestRun = run
            }
        }
        return bestRun
    }

    /**
     * Merges [batches] into [run] idempotently:
     * - Strictly ignores samples outside `[run.startTime - 2s, run.endTime + 2s]`.
     * - Fills missing `heartRate` on existing route points, or inserts GPS-less `(0.0, 0.0)` HR points
     *   for timestamps with no existing route point.
     * - Adds `stepDelta` only for timestamps after the last route point that already has non-zero steps
     *   (so partial pre-finish steps or re-delivered batches are never double-counted).
     * - Recomputes `avgHeartRate`, `maxHeartRate`, `steps`, and `calories`.
     */
    fun merge(
        run: RunActivity,
        batches: List<PebbleTelemetryBatch>,
        calorieProfile: CalorieProfile = CalorieProfile(weightKg = 70.0f),
    ): SavedRunMergeResult {
        if (batches.isEmpty()) {
            return SavedRunMergeResult(run, 0, 0, modified = false)
        }

        val runStartSec = run.startTime.epochSeconds
        val runEndSec = resolveRunEndSec(run)
        val minAllowedSec = runStartSec - SAMPLE_WINDOW_MARGIN_SEC
        val maxAllowedSec = runEndSec + SAMPLE_WINDOW_MARGIN_SEC

        // Flatten & deduplicate by timestampSeconds, keeping chronological order
        val sampleMap = LinkedHashMap<Long, TimestampedSample>()
        for (batch in batches) {
            val interval = batch.intervalSeconds.toLong().coerceAtLeast(1L)
            for (s in batch.samples) {
                if (s.timestampSeconds !in minAllowedSec..maxAllowedSec) continue
                val existing = sampleMap[s.timestampSeconds]
                if (existing == null) {
                    sampleMap[s.timestampSeconds] = TimestampedSample(
                        timestampSeconds = s.timestampSeconds,
                        intervalSeconds = interval,
                        heartRate = s.heartRate,
                        stepDelta = s.stepDelta,
                    )
                } else {
                    sampleMap[s.timestampSeconds] = existing.copy(
                        heartRate = existing.heartRate ?: s.heartRate,
                        stepDelta = maxOf(existing.stepDelta, s.stepDelta),
                    )
                }
            }
        }

        val samples = sampleMap.values.sortedBy { it.timestampSeconds }
        if (samples.isEmpty()) {
            return SavedRunMergeResult(run, 0, 0, modified = false)
        }

        val mutableRoute = run.route.sortedBy { it.timestamp.toEpochMilliseconds() }.toMutableList()
        val insertedGapPoints = mutableListOf<LocationPoint>()
        var routeModified = false
        var addedHrCount = 0

        // Determine the last timestamp that already has Pebble steps recorded on this run
        val lastRecordedStepTs: Long = if ((run.steps ?: 0) > 0) {
            val routeLastStepTs = mutableRoute.lastOrNull { (it.steps ?: 0) > 0 }?.timestamp?.epochSeconds
            routeLastStepTs ?: Long.MIN_VALUE
        } else {
            Long.MIN_VALUE
        }

        var addedSteps = 0
        for (s in samples) {
            if (s.stepDelta > 0 && s.timestampSeconds > lastRecordedStepTs) {
                addedSteps += s.stepDelta
            }
        }

        val baseSteps = run.steps ?: 0
        var runningSteps = baseSteps
        var routeSearchStart = 0

        for (sample in samples) {
            if (sample.stepDelta > 0 && sample.timestampSeconds > lastRecordedStepTs) {
                runningSteps += sample.stepDelta
            }

            val sampleStartSec = sample.timestampSeconds
            val intervalSec = sample.intervalSeconds
            val sampleEndSec = sampleStartSec + intervalSec
            val toleranceSec = maxOf(intervalSec, 2L)
            var matchedExistingPoint = false

            while (routeSearchStart < mutableRoute.size &&
                mutableRoute[routeSearchStart].timestamp.epochSeconds < sampleStartSec - toleranceSec
            ) {
                routeSearchStart++
            }

            var idx = routeSearchStart
            while (idx < mutableRoute.size) {
                val pt = mutableRoute[idx]
                val ptSec = pt.timestamp.epochSeconds
                if (ptSec >= sampleEndSec + toleranceSec) break

                val inWindow = if (intervalSec == 1L) {
                    abs(ptSec - sampleStartSec) <= 1L
                } else {
                    ptSec in sampleStartSec until sampleEndSec
                }

                if (inWindow) {
                    matchedExistingPoint = true
                    val newHr = if (pt.heartRate == null && sample.heartRate != null) {
                        addedHrCount++
                        sample.heartRate
                    } else {
                        pt.heartRate
                    }
                    val newSteps = if (addedSteps > 0 &&
                        sample.timestampSeconds > lastRecordedStepTs &&
                        (pt.steps == null || pt.steps < runningSteps)
                    ) {
                        runningSteps
                    } else {
                        pt.steps
                    }
                    if (newHr != pt.heartRate || newSteps != pt.steps) {
                        mutableRoute[idx] = pt.copy(heartRate = newHr, steps = newSteps)
                        routeModified = true
                    }
                }
                idx++
            }

            if (!matchedExistingPoint && sample.heartRate != null) {
                insertedGapPoints.add(
                    LocationPoint(
                        latitude = 0.0,
                        longitude = 0.0,
                        heartRate = sample.heartRate,
                        steps = if (runningSteps > 0) runningSteps else null,
                        timestamp = Instant.fromEpochSeconds(sampleStartSec),
                    )
                )
                addedHrCount++
                routeModified = true
            }
        }

        if (insertedGapPoints.isNotEmpty()) {
            mutableRoute.addAll(insertedGapPoints)
            mutableRoute.sortBy { it.timestamp.toEpochMilliseconds() }
        }

        if (!routeModified && addedSteps == 0) {
            return SavedRunMergeResult(run, 0, 0, modified = false)
        }

        val finalRoute = mutableRoute.toList()
        val routeHrs = finalRoute.mapNotNull { it.heartRate }.filter { it > 0 }
        val newAvgHr = if (routeHrs.isNotEmpty()) routeHrs.average() else run.avgHeartRate
        val newMaxHr = if (routeHrs.isNotEmpty()) routeHrs.max().toDouble() else run.maxHeartRate
        val newSteps = if (addedSteps > 0) baseSteps + addedSteps else run.steps
        val newCalories = if (run.durationSeconds > 0) {
            HealthUtils.calculateCalories(
                type = run.type,
                profile = calorieProfile,
                durationSeconds = run.durationSeconds,
                distanceMeters = run.distanceMeters,
                elevationGainMeters = run.elevationGain ?: 0.0,
                avgHeartRate = newAvgHr,
            )
        } else {
            run.calories
        }

        val updatedRun = run.copy(
            route = finalRoute,
            steps = newSteps,
            avgHeartRate = newAvgHr,
            maxHeartRate = newMaxHr,
            calories = newCalories,
        )

        return SavedRunMergeResult(
            updatedRun = updatedRun,
            addedHeartRateSamples = addedHrCount,
            addedSteps = addedSteps,
            modified = true,
        )
    }

    private fun resolveRunEndSec(run: RunActivity): Long {
        val fromEnd = run.endTime?.epochSeconds
        val fromDur = run.startTime.epochSeconds + run.durationSeconds.coerceAtLeast(1L)
        return maxOf(fromEnd ?: fromDur, fromDur)
    }
}
