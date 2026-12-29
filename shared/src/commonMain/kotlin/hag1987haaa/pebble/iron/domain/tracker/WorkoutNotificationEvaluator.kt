package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.util.SkiRunAnalyzer

/**
 * Pure domain notification events emitted during an active workout.
 * Decoupled from transport (Pebble AppMessage, future phone TTS/vibration, or watch-side offline alerts).
 */
sealed class WorkoutNotificationEvent {
    abstract val pebbleNotificationType: Int

    data class TimeIntervalReached(
        val elapsedSeconds: Long,
        val intervalCount: Int,
        val shouldAutoLaunchWatchApp: Boolean,
        val shouldVibrate: Boolean,
        val autoShowMapDelaySeconds: Int,
    ) : WorkoutNotificationEvent() {
        override val pebbleNotificationType: Int = TYPE_TIME_INTERVAL
    }

    data class DistanceIntervalReached(
        val totalDistanceMeters: Double,
        val lapIndex: Int,
        val shouldAutoLaunchWatchApp: Boolean,
        val shouldVibrate: Boolean,
        val autoShowMapDelaySeconds: Int,
    ) : WorkoutNotificationEvent() {
        override val pebbleNotificationType: Int = TYPE_DISTANCE_INTERVAL
    }

    data class HeartRateInZone(
        val currentBpm: Int,
        val minBpm: Int,
        val maxBpm: Int,
    ) : WorkoutNotificationEvent() {
        override val pebbleNotificationType: Int = TYPE_HR_IN_ZONE
    }

    data class HeartRateTooHigh(
        val currentBpm: Int,
        val maxBpm: Int,
        val isRepeat: Boolean,
    ) : WorkoutNotificationEvent() {
        override val pebbleNotificationType: Int = TYPE_HR_TOO_HIGH
    }

    data class HeartRateTooLow(
        val currentBpm: Int,
        val minBpm: Int,
        val isRepeat: Boolean,
    ) : WorkoutNotificationEvent() {
        override val pebbleNotificationType: Int = TYPE_HR_TOO_LOW
    }

    companion object {
        const val TYPE_DISTANCE_INTERVAL = 0
        const val TYPE_TIME_INTERVAL = 1
        const val TYPE_HR_IN_ZONE = 20
        const val TYPE_HR_TOO_HIGH = 21
        const val TYPE_HR_TOO_LOW = 22
    }
}

/**
 * Stateful evaluator for in-workout notifications:
 * - Time interval alerts
 * - Distance interval alerts (metric / imperial)
 * - Heart rate zone alerts (in-zone, too high, too low, hysteresis & repeat interval)
 */
class WorkoutNotificationEvaluator {
    private enum class HrZoneState { INITIAL, IN_ZONE, TOO_HIGH, TOO_LOW }

    private var lastNotifiedDistanceLap: Int = 0
    private var lastNotifiedTimeCount: Int = 0
    private var lastTimeStep: Int = -1
    private var lastDistStep: Float = -1.0f

    private var hrZoneState: HrZoneState = HrZoneState.INITIAL
    private var secondsInTargetZone: Int = 0
    private var secondsTooHigh: Int = 0
    private var secondsTooLow: Int = 0

    fun reset() {
        lastNotifiedDistanceLap = 0
        lastNotifiedTimeCount = 0
        lastTimeStep = -1
        lastDistStep = -1.0f
        resetHrZoneState()
    }

    fun resetHrZoneState() {
        hrZoneState = HrZoneState.INITIAL
        secondsInTargetZone = 0
        secondsTooHigh = 0
        secondsTooLow = 0
    }

    /**
     * Evaluates all in-workout notification conditions for a 1-second active tick.
     */
    fun evaluateTick(stats: RunStatistics, settings: AppSettings): List<WorkoutNotificationEvent> {
        val events = mutableListOf<WorkoutNotificationEvent>()
        evaluateTimeInterval(stats.totalSeconds, stats.activityType, settings)?.let { events.add(it) }
        evaluateDistanceInterval(stats.totalDistanceMeters, stats.activityType, settings)?.let { events.add(it) }
        evaluateHeartRateZone(stats.currentHeartRate, stats.activityType, settings)?.let { events.add(it) }
        return events
    }

    fun evaluateTimeInterval(
        totalSeconds: Long,
        activityType: ActivityType,
        settings: AppSettings,
    ): WorkoutNotificationEvent.TimeIntervalReached? {
        val timeStep = settings.notificationTimeSeconds
        if (timeStep <= 0) return null

        val currentIntervalCount = (totalSeconds / timeStep).toInt()
        if (lastTimeStep != -1 && lastTimeStep != timeStep) {
            lastNotifiedTimeCount = currentIntervalCount
        }
        lastTimeStep = timeStep

        if (currentIntervalCount > lastNotifiedTimeCount) {
            lastNotifiedTimeCount = currentIntervalCount
            val usesGps = WorkoutTypeRegistry.getDefinition(activityType).usesGps
            val mapDelay = if (usesGps) settings.autoShowMapAfterTimeNotificationSeconds.coerceAtLeast(0) else 0
            return WorkoutNotificationEvent.TimeIntervalReached(
                elapsedSeconds = totalSeconds,
                intervalCount = currentIntervalCount,
                shouldAutoLaunchWatchApp = settings.isAutoLaunchOnTimeNotificationEnabled,
                shouldVibrate = settings.isTimeNotificationVibrationEnabled,
                autoShowMapDelaySeconds = mapDelay,
            )
        } else if (currentIntervalCount < lastNotifiedTimeCount) {
            lastNotifiedTimeCount = currentIntervalCount
        }
        return null
    }

    fun evaluateDistanceInterval(
        totalDistanceMeters: Double,
        activityType: ActivityType,
        settings: AppSettings,
    ): WorkoutNotificationEvent.DistanceIntervalReached? {
        val distStep = settings.notificationDistanceStep
        if (distStep <= 0.0f) return null
        // Downhill sessions are split by runs instead (see RunTrackerEngine.maybeUpdateSkiSummary).
        if (SkiRunAnalyzer.isDownhillActivity(activityType) && settings.isSkiRunNotificationEnabled) return null

        val unitMeters = if (settings.isMetric) 1000.0 else 1609.344
        val threshold = distStep * unitMeters
        val currentLapIdx = (totalDistanceMeters / threshold).toInt()

        if (lastDistStep != -1.0f && lastDistStep != distStep) {
            lastNotifiedDistanceLap = currentLapIdx
        }
        lastDistStep = distStep

        if (currentLapIdx > lastNotifiedDistanceLap) {
            lastNotifiedDistanceLap = currentLapIdx
            val usesGps = WorkoutTypeRegistry.getDefinition(activityType).usesGps
            val mapDelay = if (usesGps) settings.autoShowMapAfterDistNotificationSeconds.coerceAtLeast(0) else 0
            return WorkoutNotificationEvent.DistanceIntervalReached(
                totalDistanceMeters = totalDistanceMeters,
                lapIndex = currentLapIdx,
                shouldAutoLaunchWatchApp = settings.isAutoLaunchOnDistanceNotificationEnabled,
                shouldVibrate = settings.isDistNotificationVibrationEnabled,
                autoShowMapDelaySeconds = mapDelay,
            )
        } else if (currentLapIdx < lastNotifiedDistanceLap) {
            lastNotifiedDistanceLap = currentLapIdx
        }
        return null
    }

    fun evaluateHeartRateZone(
        currentHr: Int?,
        activityType: ActivityType,
        settings: AppSettings,
    ): WorkoutNotificationEvent? {
        if (!settings.isHrZoneNotificationEnabled(activityType)) {
            resetHrZoneState()
            return null
        }

        if (currentHr == null || currentHr <= 0) {
            secondsInTargetZone = 0
            secondsTooHigh = 0
            secondsTooLow = 0
            return null
        }

        val minBpm = settings.getHrZoneMin(activityType)
        val maxBpm = settings.getHrZoneMax(activityType)
        val outDuration = settings.hrZoneOutDurationSeconds.coerceAtLeast(3)
        val repeatInterval = settings.hrZoneRepeatIntervalSeconds

        return when {
            currentHr > maxBpm -> {
                secondsTooHigh++
                secondsTooLow = 0
                secondsInTargetZone = 0

                if (hrZoneState != HrZoneState.TOO_HIGH && secondsTooHigh >= outDuration) {
                    hrZoneState = HrZoneState.TOO_HIGH
                    secondsTooHigh = 0
                    WorkoutNotificationEvent.HeartRateTooHigh(currentHr, maxBpm, isRepeat = false)
                } else if (hrZoneState == HrZoneState.TOO_HIGH && repeatInterval > 0 && secondsTooHigh >= repeatInterval) {
                    secondsTooHigh = 0
                    WorkoutNotificationEvent.HeartRateTooHigh(currentHr, maxBpm, isRepeat = true)
                } else {
                    null
                }
            }
            currentHr < minBpm -> {
                secondsTooLow++
                secondsTooHigh = 0
                secondsInTargetZone = 0

                if (hrZoneState != HrZoneState.TOO_LOW && secondsTooLow >= outDuration) {
                    hrZoneState = HrZoneState.TOO_LOW
                    secondsTooLow = 0
                    WorkoutNotificationEvent.HeartRateTooLow(currentHr, minBpm, isRepeat = false)
                } else if (hrZoneState == HrZoneState.TOO_LOW && repeatInterval > 0 && secondsTooLow >= repeatInterval) {
                    secondsTooLow = 0
                    WorkoutNotificationEvent.HeartRateTooLow(currentHr, minBpm, isRepeat = true)
                } else {
                    null
                }
            }
            else -> {
                secondsInTargetZone++
                secondsTooHigh = 0
                secondsTooLow = 0

                if (hrZoneState != HrZoneState.IN_ZONE && secondsInTargetZone >= 3) {
                    hrZoneState = HrZoneState.IN_ZONE
                    secondsInTargetZone = 0
                    WorkoutNotificationEvent.HeartRateInZone(currentHr, minBpm, maxBpm)
                } else {
                    null
                }
            }
        }
    }
}
