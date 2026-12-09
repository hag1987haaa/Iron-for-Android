package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class AutoPauseEvaluatorTest {

    private fun gpsPoint(
        epochSec: Long,
        lat: Double = 35.0,
        lon: Double = 139.0,
        speedMps: Double = 0.0,
        accuracy: Double = 5.0,
    ) = LocationPoint(
        latitude = lat,
        longitude = lon,
        speed = speedMps,
        accuracy = accuracy,
        timestamp = Instant.fromEpochSeconds(epochSec),
    )

    @Test
    fun walkingDuringMarathonDoesNotTriggerAutoPause() {
        val evaluator = AutoPauseEvaluator()
        val base = 1_700_000_000L
        evaluator.onSessionStarted(base * 1000L)

        // Walking at 4.0 km/h (1.11 m/s) for 20 seconds after grace period
        for (sec in 15..35) {
            val action = evaluator.evaluateGps(
                activityType = ActivityType.RUNNING,
                location = gpsPoint(base + sec, lat = 35.0 + sec * 0.00001, speedMps = 4.0 / 3.6),
                nowMs = (base + sec) * 1000L,
                totalDistanceMeters = 100.0,
                sensorSpeedKmh = null,
                currentStatus = RunStatus.ACTIVE,
            )
            assertEquals(AutoPauseAction.None, action)
        }
        assertEquals(PauseSource.NONE, evaluator.pauseSource)
    }

    @Test
    fun completeStopTriggersAutoPauseAndRetroactivelyResumesOnMovement() {
        val evaluator = AutoPauseEvaluator()
        val base = 1_700_000_000L
        evaluator.onSessionStarted(base * 1000L)

        // Complete stop (< 1.0 km/h) for 5 seconds after grace period
        var lastAction: AutoPauseAction = AutoPauseAction.None
        for (sec in 20..25) {
            lastAction = evaluator.evaluateGps(
                activityType = ActivityType.RUNNING,
                location = gpsPoint(base + sec, lat = 35.0, speedMps = 0.0),
                nowMs = (base + sec) * 1000L,
                totalDistanceMeters = 100.0,
                sensorSpeedKmh = null,
                currentStatus = RunStatus.ACTIVE,
            )
        }
        assertEquals(AutoPauseAction.TriggerAutoPause, lastAction)
        assertEquals(PauseSource.AUTO, evaluator.pauseSource)

        // Resume movement: 3.0 m/s (10.8 km/h) moving north (~3m per second -> >8m in 3 seconds)
        var resumeAction: AutoPauseAction = AutoPauseAction.None
        for (offset in 1..4) {
            val sec = 30 + offset
            resumeAction = evaluator.evaluateGps(
                activityType = ActivityType.RUNNING,
                location = gpsPoint(base + sec, lat = 35.0 + offset * 0.00003, speedMps = 3.0),
                nowMs = (base + sec) * 1000L,
                totalDistanceMeters = 100.0,
                sensorSpeedKmh = null,
                currentStatus = RunStatus.PAUSED,
            )
            if (resumeAction is AutoPauseAction.TriggerAutoResume) break
        }
        val resumed = assertIs<AutoPauseAction.TriggerAutoResume>(resumeAction)
        assertEquals(PauseSource.NONE, evaluator.pauseSource)
        assertEquals(4, resumed.retroactivePoints.size)
        assertEquals(3L, resumed.retroactiveSeconds)
    }

    @Test
    fun manualPauseNeverAutoResumes() {
        val evaluator = AutoPauseEvaluator()
        val base = 1_700_000_000L
        evaluator.onSessionStarted(base * 1000L)
        evaluator.onManualPause()
        assertEquals(PauseSource.MANUAL, evaluator.pauseSource)

        for (offset in 1..10) {
            val action = evaluator.evaluateGps(
                activityType = ActivityType.CYCLING,
                location = gpsPoint(base + 20 + offset, lat = 35.0 + offset * 0.0001, speedMps = 8.0),
                nowMs = (base + 20 + offset) * 1000L,
                totalDistanceMeters = 200.0,
                sensorSpeedKmh = null,
                currentStatus = RunStatus.PAUSED,
            )
            assertEquals(AutoPauseAction.None, action)
        }
        assertEquals(PauseSource.MANUAL, evaluator.pauseSource)
    }

    @Test
    fun poorGpsAccuracyDoesNotTriggerAutoPause() {
        val evaluator = AutoPauseEvaluator()
        val base = 1_700_000_000L
        evaluator.onSessionStarted(base * 1000L)

        for (sec in 20..30) {
            val action = evaluator.evaluateGps(
                activityType = ActivityType.CYCLING,
                location = gpsPoint(base + sec, speedMps = 0.0, accuracy = 50.0),
                nowMs = (base + sec) * 1000L,
                totalDistanceMeters = 300.0,
                sensorSpeedKmh = null,
                currentStatus = RunStatus.ACTIVE,
            )
            assertEquals(AutoPauseAction.None, action)
        }
    }

    @Test
    fun indoorCyclingUsesSensorForAutoPauseAndAutoResumeAndIgnoresDisconnect() {
        val evaluator = AutoPauseEvaluator()
        val base = 1_700_000_000L
        evaluator.onSessionStarted(base * 1000L)

        // Riding at 25 km/h during and after grace period
        for (sec in 0..12) {
            val action = evaluator.evaluateSensorOnlyTick(
                nowMs = (base + sec) * 1000L,
                sensorSpeedKmh = 25.0,
                currentStatus = RunStatus.ACTIVE,
                samplePoint = LocationPoint(0.0, 0.0, timestamp = Instant.fromEpochSeconds(base + sec)),
            )
            assertEquals(AutoPauseAction.None, action)
        }

        // Sensor disconnects (null) -> must NOT auto-pause
        for (sec in 13..20) {
            val action = evaluator.evaluateSensorOnlyTick(
                nowMs = (base + sec) * 1000L,
                sensorSpeedKmh = null,
                currentStatus = RunStatus.ACTIVE,
                samplePoint = LocationPoint(0.0, 0.0, timestamp = Instant.fromEpochSeconds(base + sec)),
            )
            assertEquals(AutoPauseAction.None, action)
        }

        // Wheel completely stops (0.0 km/h) for 3 seconds -> Auto-Pause
        var pauseAction: AutoPauseAction = AutoPauseAction.None
        for (sec in 21..24) {
            pauseAction = evaluator.evaluateSensorOnlyTick(
                nowMs = (base + sec) * 1000L,
                sensorSpeedKmh = 0.0,
                currentStatus = RunStatus.ACTIVE,
                samplePoint = LocationPoint(0.0, 0.0, timestamp = Instant.fromEpochSeconds(base + sec)),
            )
        }
        assertEquals(AutoPauseAction.TriggerAutoPause, pauseAction)
        assertEquals(PauseSource.AUTO, evaluator.pauseSource)

        // Wheel starts spinning again (18 km/h) for 2 seconds -> Auto-Resume with retroactive distance
        var resumeAction: AutoPauseAction = AutoPauseAction.None
        for (sec in 30..32) {
            resumeAction = evaluator.evaluateSensorOnlyTick(
                nowMs = (base + sec) * 1000L,
                sensorSpeedKmh = 18.0,
                currentStatus = RunStatus.PAUSED,
                samplePoint = LocationPoint(0.0, 0.0, sensorSpeed = 5.0, timestamp = Instant.fromEpochSeconds(base + sec)),
            )
        }
        val resumed = assertIs<AutoPauseAction.TriggerAutoResume>(resumeAction)
        assertEquals(3, resumed.retroactivePoints.size)
        assertEquals(15.0, resumed.retroactiveSensorDistanceMeters, 0.01)
    }

    @Test
    fun manualPauseMoveReminderFiresAfter30mAndRespectsCooldownAndCap() {
        val evaluator = AutoPauseEvaluator()
        val base = 1_700_000_000L
        evaluator.onSessionStarted(base * 1000L)
        val anchor = gpsPoint(base + 20, lat = 35.0, speedMps = 0.0)
        evaluator.onManualPause(anchor)

        // Move > 30m north (~0.00035 deg ~= 39m) at 2.0 m/s (7.2 km/h) for 4 seconds -> triggers once
        var triggeredCount = 0
        for (i in 0..4) {
            val sec = 30 + i
            val pt = gpsPoint(base + sec, lat = 35.00035 + i * 0.00002, speedMps = 2.0)
            if (evaluator.evaluateManualPauseReminder(pt, (base + sec) * 1000L, sensorSpeedKmh = null)) {
                triggeredCount++
            }
        }
        assertEquals(1, triggeredCount)

        // Immediately moving more within 60s cooldown -> must NOT trigger
        for (i in 0..5) {
            val sec = 40 + i
            val pt = gpsPoint(base + sec, lat = 35.001 + i * 0.00002, speedMps = 2.0)
            if (evaluator.evaluateManualPauseReminder(pt, (base + sec) * 1000L, sensorSpeedKmh = null)) {
                triggeredCount++
            }
        }
        assertEquals(1, triggeredCount)
    }
}
