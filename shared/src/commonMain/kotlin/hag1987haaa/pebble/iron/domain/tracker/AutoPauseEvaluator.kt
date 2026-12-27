package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import hag1987haaa.pebble.iron.util.LocationUtils

enum class PauseSource {
    NONE,
    MANUAL,
    AUTO,
}

sealed class AutoPauseAction {
    data object None : AutoPauseAction()
    data object TriggerAutoPause : AutoPauseAction()
    data class TriggerAutoResume(
        val retroactivePoints: List<LocationPoint>,
        val retroactiveSeconds: Long,
        val retroactiveSensorDistanceMeters: Double = 0.0,
    ) : AutoPauseAction()
}

/**
 * 完全停止基準のオートポーズ／遡及オートリスタート判定器。
 *
 * - 手動ポーズ (MANUAL) 中は絶対に自動再開しない。
 * - オートポーズ (AUTO) 中に動き出しを検知したら保留バッファへ蓄積し、
 *   確認秒数（＋GPS時はアンカーからの移動距離）を満たした時点で先頭から遡及再開する。
 * - BLE CSC スピードセンサー接続時（sensorSpeedKmh != null）はセンサー速度を最優先し、
 *   切断（sensorSpeedKmh == null）時は GPS 判定へ自動フォールバックする。
 */
class AutoPauseEvaluator(
    private val graceMillis: Long = 10_000L,
    private val graceDistanceMeters: Double = 10.0,
    private val manualResumeCooldownMillis: Long = 10_000L,
    private val maxAcceptableAccuracyMeters: Double = 30.0,
    private val gpsStopSpeedKmh: Double = 1.0,
    private val gpsStopDurationMillis: Long = 5_000L,
    private val gpsResumeDurationMillis: Long = 3_000L,
    private val sensorStopSpeedKmh: Double = 0.5,
    private val sensorStopDurationMillis: Long = 3_000L,
    private val sensorResumeSpeedKmh: Double = 1.5,
    private val sensorResumeDurationMillis: Long = 2_000L,
    private val manualReminderSpeedKmh: Double = 3.0,
    private val manualReminderGpsDistanceMeters: Double = 30.0,
    private val manualReminderGpsDurationMillis: Long = 3_000L,
    private val manualReminderSensorDurationMillis: Long = 5_000L,
    private val manualReminderCooldownMillis: Long = 60_000L,
    private val manualReminderMaxCount: Int = 2,
) {
    var pauseSource: PauseSource = PauseSource.NONE
        private set

    private var sessionStartedAtMs: Long = 0L
    private var manualResumeCooldownUntilMs: Long = 0L
    private var hasSeenSensorMotion: Boolean = false

    private var stopSinceMs: Long? = null
    private var resumeSinceMs: Long? = null
    private var anchorLocation: LocationPoint? = null
    private var lastValidGpsPoint: LocationPoint? = null

    private val pendingResumePoints = mutableListOf<LocationPoint>()
    private var pendingSensorDistanceMeters: Double = 0.0

    // マニュアルポーズ中の移動リマインド状態
    private var manualPauseAnchor: LocationPoint? = null
    private var manualMoveSinceMs: Long? = null
    private var manualReminderSentCount: Int = 0
    private var manualReminderNextAllowedMs: Long = 0L

    fun reset() {
        pauseSource = PauseSource.NONE
        sessionStartedAtMs = 0L
        manualResumeCooldownUntilMs = 0L
        hasSeenSensorMotion = false
        stopSinceMs = null
        resumeSinceMs = null
        anchorLocation = null
        lastValidGpsPoint = null
        pendingResumePoints.clear()
        pendingSensorDistanceMeters = 0.0
        resetManualReminderState()
    }

    fun onSessionStarted(nowMs: Long) {
        reset()
        sessionStartedAtMs = nowMs
    }

    fun onManualPause(anchor: LocationPoint? = null) {
        pauseSource = PauseSource.MANUAL
        clearDetectionBuffers()
        resetManualReminderState()
        manualPauseAnchor = anchor?.takeIf { it.hasValidGpsCoordinate() }
    }

    fun onManualResume(nowMs: Long) {
        if (pauseSource == PauseSource.AUTO) {
            manualResumeCooldownUntilMs = nowMs + manualResumeCooldownMillis
        }
        pauseSource = PauseSource.NONE
        clearDetectionBuffers()
        resetManualReminderState()
    }

    /**
     * マニュアルポーズ中に明確な移動を検知した場合に true を返す（自動再開はしない）。
     * 1 回の手動ポーズにつき最大 [manualReminderMaxCount] 回、[manualReminderCooldownMillis] 間隔で通知する。
     */
    fun evaluateManualPauseReminder(
        location: LocationPoint?,
        nowMs: Long,
        sensorSpeedKmh: Double?,
    ): Boolean {
        if (pauseSource != PauseSource.MANUAL) return false
        if (manualReminderSentCount >= manualReminderMaxCount) return false
        if (nowMs < manualReminderNextAllowedMs) return false

        val useSensor = sensorSpeedKmh != null && sensorSpeedKmh.isFinite()
        if (useSensor) {
            if (sensorSpeedKmh >= manualReminderSpeedKmh) {
                val started = manualMoveSinceMs ?: nowMs.also { manualMoveSinceMs = it }
                if (nowMs - started >= manualReminderSensorDurationMillis) {
                    manualReminderSentCount++
                    manualReminderNextAllowedMs = nowMs + manualReminderCooldownMillis
                    manualMoveSinceMs = null
                    return true
                }
            } else {
                manualMoveSinceMs = null
            }
            return false
        }

        val gps = location ?: return false
        if (!gps.hasValidGpsCoordinate()) return false
        if (gps.accuracy != null && gps.accuracy > maxAcceptableAccuracyMeters) return false

        val anchor = manualPauseAnchor ?: gps.also { manualPauseAnchor = it }
        val speedKmh = resolveGpsSpeedKmh(gps)
        lastValidGpsPoint = gps

        val distFromAnchor = LocationUtils.calculateDistance(
            anchor.latitude,
            anchor.longitude,
            gps.latitude,
            gps.longitude,
        )

        if (speedKmh >= manualReminderSpeedKmh && distFromAnchor >= manualReminderGpsDistanceMeters) {
            val started = manualMoveSinceMs ?: nowMs.also { manualMoveSinceMs = it }
            if (nowMs - started >= manualReminderGpsDurationMillis) {
                manualReminderSentCount++
                manualReminderNextAllowedMs = nowMs + manualReminderCooldownMillis
                manualPauseAnchor = gps
                manualMoveSinceMs = null
                return true
            }
        } else {
            manualMoveSinceMs = null
        }
        return false
    }

    fun evaluateGps(
        activityType: ActivityType,
        location: LocationPoint,
        nowMs: Long,
        totalDistanceMeters: Double,
        sensorSpeedKmh: Double?,
        currentStatus: RunStatus,
    ): AutoPauseAction {
        if (currentStatus != RunStatus.ACTIVE && currentStatus != RunStatus.PAUSED) {
            return AutoPauseAction.None
        }
        if (currentStatus == RunStatus.PAUSED && pauseSource != PauseSource.AUTO) {
            return AutoPauseAction.None
        }

        val useSensor = sensorSpeedKmh != null && sensorSpeedKmh.isFinite()
        if (useSensor) {
            if (sensorSpeedKmh >= sensorResumeSpeedKmh) {
                hasSeenSensorMotion = true
            }
            return evaluateWithSensorInGpsSession(
                location = location,
                nowMs = nowMs,
                totalDistanceMeters = totalDistanceMeters,
                sensorSpeedKmh = sensorSpeedKmh,
                currentStatus = currentStatus,
            )
        }

        // GPS ロストまたは精度不良時は誤ポーズを防ぐため判定を進めない
        if (!location.hasValidGpsCoordinate()) return AutoPauseAction.None
        if (location.accuracy != null && location.accuracy > maxAcceptableAccuracyMeters) {
            return AutoPauseAction.None
        }

        val speedKmh = resolveGpsSpeedKmh(location)
        lastValidGpsPoint = location

        return if (currentStatus == RunStatus.ACTIVE) {
            evaluateGpsStop(
                location = location,
                speedKmh = speedKmh,
                nowMs = nowMs,
                totalDistanceMeters = totalDistanceMeters,
            )
        } else {
            evaluateGpsResume(
                activityType = activityType,
                location = location,
                speedKmh = speedKmh,
                nowMs = nowMs,
            )
        }
    }

    /**
     * インドアサイクリングなど GPS 非使用ワークアウト向けの 1 秒ティック判定。
     * BLE スピードセンサー（CSC）接続中かつ一度動き出しを検知した後のみ動作する。
     */
    fun evaluateSensorOnlyTick(
        nowMs: Long,
        sensorSpeedKmh: Double?,
        currentStatus: RunStatus,
        samplePoint: LocationPoint,
    ): AutoPauseAction {
        if (currentStatus != RunStatus.ACTIVE && currentStatus != RunStatus.PAUSED) {
            return AutoPauseAction.None
        }
        if (currentStatus == RunStatus.PAUSED && pauseSource != PauseSource.AUTO) {
            return AutoPauseAction.None
        }

        // センサー未接続または切断時は何もしない（勝手にポーズしない）
        if (sensorSpeedKmh == null || !sensorSpeedKmh.isFinite()) {
            stopSinceMs = null
            return AutoPauseAction.None
        }

        if (sensorSpeedKmh >= sensorResumeSpeedKmh) {
            hasSeenSensorMotion = true
        }

        if (currentStatus == RunStatus.ACTIVE) {
            if (isInGraceOrCooldown(nowMs, hasMovedEnough = hasSeenSensorMotion)) {
                stopSinceMs = null
                return AutoPauseAction.None
            }
            if (sensorSpeedKmh <= sensorStopSpeedKmh) {
                val started = stopSinceMs ?: nowMs.also { stopSinceMs = it }
                if (nowMs - started >= sensorStopDurationMillis) {
                    pauseSource = PauseSource.AUTO
                    clearDetectionBuffers()
                    return AutoPauseAction.TriggerAutoPause
                }
            } else {
                stopSinceMs = null
            }
            return AutoPauseAction.None
        } else {
            // PAUSED (AUTO)
            if (sensorSpeedKmh >= sensorResumeSpeedKmh) {
                val started = resumeSinceMs ?: nowMs.also { resumeSinceMs = it }
                pendingResumePoints.add(samplePoint)
                pendingSensorDistanceMeters += (sensorSpeedKmh / 3.6)
                if (nowMs - started >= sensorResumeDurationMillis) {
                    val retroPoints = pendingResumePoints.toList()
                    val retroSeconds = ((nowMs - started) / 1000L).coerceAtLeast(retroPoints.size.toLong())
                    val retroDist = pendingSensorDistanceMeters
                    pauseSource = PauseSource.NONE
                    clearDetectionBuffers()
                    return AutoPauseAction.TriggerAutoResume(
                        retroactivePoints = retroPoints,
                        retroactiveSeconds = retroSeconds,
                        retroactiveSensorDistanceMeters = retroDist,
                    )
                }
            } else {
                resumeSinceMs = null
                pendingResumePoints.clear()
                pendingSensorDistanceMeters = 0.0
            }
            return AutoPauseAction.None
        }
    }

    private fun evaluateWithSensorInGpsSession(
        location: LocationPoint,
        nowMs: Long,
        totalDistanceMeters: Double,
        sensorSpeedKmh: Double,
        currentStatus: RunStatus,
    ): AutoPauseAction {
        if (currentStatus == RunStatus.ACTIVE) {
            val movedEnough = totalDistanceMeters >= graceDistanceMeters || hasSeenSensorMotion
            if (isInGraceOrCooldown(nowMs, hasMovedEnough = movedEnough)) {
                stopSinceMs = null
                return AutoPauseAction.None
            }
            if (sensorSpeedKmh <= sensorStopSpeedKmh) {
                val started = stopSinceMs ?: nowMs.also { stopSinceMs = it }
                if (nowMs - started >= sensorStopDurationMillis) {
                    pauseSource = PauseSource.AUTO
                    anchorLocation = location.takeIf { it.hasValidGpsCoordinate() }
                    clearDetectionBuffers()
                    return AutoPauseAction.TriggerAutoPause
                }
            } else {
                stopSinceMs = null
            }
            return AutoPauseAction.None
        } else {
            if (sensorSpeedKmh >= sensorResumeSpeedKmh) {
                val started = resumeSinceMs ?: nowMs.also { resumeSinceMs = it }
                if (location.hasValidGpsCoordinate()) {
                    pendingResumePoints.add(location)
                }
                if (nowMs - started >= sensorResumeDurationMillis) {
                    val retroPoints = pendingResumePoints.toList()
                    val retroSeconds = ((nowMs - started) / 1000L).coerceAtLeast(1L)
                    pauseSource = PauseSource.NONE
                    clearDetectionBuffers()
                    return AutoPauseAction.TriggerAutoResume(
                        retroactivePoints = retroPoints,
                        retroactiveSeconds = retroSeconds,
                    )
                }
            } else {
                resumeSinceMs = null
                pendingResumePoints.clear()
            }
            return AutoPauseAction.None
        }
    }

    private fun evaluateGpsStop(
        location: LocationPoint,
        speedKmh: Double,
        nowMs: Long,
        totalDistanceMeters: Double,
    ): AutoPauseAction {
        if (isInGraceOrCooldown(nowMs, hasMovedEnough = totalDistanceMeters >= graceDistanceMeters)) {
            stopSinceMs = null
            return AutoPauseAction.None
        }

        if (speedKmh < gpsStopSpeedKmh) {
            val started = stopSinceMs ?: nowMs.also { stopSinceMs = it }
            if (nowMs - started >= gpsStopDurationMillis) {
                pauseSource = PauseSource.AUTO
                anchorLocation = location
                clearDetectionBuffers()
                return AutoPauseAction.TriggerAutoPause
            }
        } else {
            stopSinceMs = null
        }
        return AutoPauseAction.None
    }

    private fun evaluateGpsResume(
        activityType: ActivityType,
        location: LocationPoint,
        speedKmh: Double,
        nowMs: Long,
    ): AutoPauseAction {
        val resumeSpeedThreshold = resumeSpeedThresholdKmh(activityType)
        val minAnchorDistance = resumeAnchorDistanceMeters(activityType)

        if (speedKmh >= resumeSpeedThreshold) {
            val started = resumeSinceMs ?: nowMs.also { resumeSinceMs = it }
            pendingResumePoints.add(location)

            val anchor = anchorLocation
            val distFromAnchor = if (anchor != null && anchor.hasValidGpsCoordinate()) {
                LocationUtils.calculateDistance(
                    anchor.latitude,
                    anchor.longitude,
                    location.latitude,
                    location.longitude,
                )
            } else {
                minAnchorDistance
            }

            if (nowMs - started >= gpsResumeDurationMillis && distFromAnchor >= minAnchorDistance) {
                val retroPoints = pendingResumePoints.toList()
                val retroSeconds = ((nowMs - started) / 1000L).coerceAtLeast(1L)
                pauseSource = PauseSource.NONE
                clearDetectionBuffers()
                return AutoPauseAction.TriggerAutoResume(
                    retroactivePoints = retroPoints,
                    retroactiveSeconds = retroSeconds,
                )
            }
        } else {
            resumeSinceMs = null
            pendingResumePoints.clear()
        }
        return AutoPauseAction.None
    }

    private fun resolveGpsSpeedKmh(location: LocationPoint): Double {
        val reportedSpeedMps = location.speed
        if (reportedSpeedMps != null && reportedSpeedMps.isFinite() && reportedSpeedMps >= 0.0) {
            return reportedSpeedMps * 3.6
        }
        val prev = lastValidGpsPoint ?: return 0.0
        val dtSec = (location.timestamp.toEpochMilliseconds() - prev.timestamp.toEpochMilliseconds()) / 1000.0
        if (dtSec <= 0.1) return 0.0
        val distM = LocationUtils.calculateDistance(prev.latitude, prev.longitude, location.latitude, location.longitude)
        return (distM / dtSec) * 3.6
    }

    private fun isInGraceOrCooldown(nowMs: Long, hasMovedEnough: Boolean): Boolean {
        if (sessionStartedAtMs > 0L && (nowMs - sessionStartedAtMs < graceMillis || !hasMovedEnough)) {
            return true
        }
        if (nowMs < manualResumeCooldownUntilMs) {
            return true
        }
        return false
    }

    private fun resumeSpeedThresholdKmh(activityType: ActivityType): Double = when (activityType) {
        ActivityType.CYCLING,
        ActivityType.MTB,
        ActivityType.DOWNHILL_SKIING,
        ActivityType.SKIING,
        ActivityType.SNOWBOARDING,
        ActivityType.INLINE_SKATING -> 3.0
        else -> 2.0
    }

    private fun resumeAnchorDistanceMeters(activityType: ActivityType): Double = when (activityType) {
        ActivityType.CYCLING,
        ActivityType.MTB,
        ActivityType.DOWNHILL_SKIING,
        ActivityType.SKIING,
        ActivityType.SNOWBOARDING,
        ActivityType.INLINE_SKATING -> 10.0
        else -> 8.0
    }

    private fun clearDetectionBuffers() {
        stopSinceMs = null
        resumeSinceMs = null
        pendingResumePoints.clear()
        pendingSensorDistanceMeters = 0.0
    }

    private fun resetManualReminderState() {
        manualPauseAnchor = null
        manualMoveSinceMs = null
        manualReminderSentCount = 0
        manualReminderNextAllowedMs = 0L
    }
}
