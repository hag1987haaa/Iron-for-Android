package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkoutNotificationEvaluatorTest {

    @Test
    fun testTimeIntervalNotificationAndMidWorkoutStepChange() {
        val evaluator = WorkoutNotificationEvaluator()
        val settings = AppSettings().apply {
            notificationTimeSeconds = 300 // 5 min
            isTimeNotificationVibrationEnabled = true
            isAutoLaunchOnTimeNotificationEnabled = true
            autoShowMapAfterTimeNotificationSeconds = 5
        }

        // Before 5 min -> no alert
        assertNull(evaluator.evaluateTimeInterval(299L, ActivityType.RUNNING, settings))

        // At 5 min -> triggers TimeIntervalReached
        val event1 = evaluator.evaluateTimeInterval(300L, ActivityType.RUNNING, settings)
        assertIs<WorkoutNotificationEvent.TimeIntervalReached>(event1)
        assertEquals(1, event1.intervalCount)
        assertTrue(event1.shouldAutoLaunchWatchApp)
        assertTrue(event1.shouldVibrate)
        assertEquals(5, event1.autoShowMapDelaySeconds)

        // Same interval -> does not re-trigger
        assertNull(evaluator.evaluateTimeInterval(301L, ActivityType.RUNNING, settings))

        // Mid-workout step change from 5min -> 1min at 310s should NOT immediately burst-fire 5 alerts
        settings.notificationTimeSeconds = 60
        assertNull(evaluator.evaluateTimeInterval(310L, ActivityType.RUNNING, settings))

        // Next 1-min boundary (360s) -> triggers cleanly
        val event2 = evaluator.evaluateTimeInterval(360L, ActivityType.RUNNING, settings)
        assertIs<WorkoutNotificationEvent.TimeIntervalReached>(event2)
        assertEquals(6, event2.intervalCount)
    }

    @Test
    fun testDistanceIntervalMetricAndIndoorMapSuppression() {
        val evaluator = WorkoutNotificationEvaluator()
        val settings = AppSettings().apply {
            isMetric = true
            notificationDistanceStep = 1.0f // 1 km
            isDistNotificationVibrationEnabled = true
            autoShowMapAfterDistNotificationSeconds = 3
        }

        assertNull(evaluator.evaluateDistanceInterval(999.0, ActivityType.RUNNING, settings))

        val outdoorEvent = evaluator.evaluateDistanceInterval(1005.0, ActivityType.RUNNING, settings)
        assertIs<WorkoutNotificationEvent.DistanceIntervalReached>(outdoorEvent)
        assertEquals(1, outdoorEvent.lapIndex)
        assertEquals(3, outdoorEvent.autoShowMapDelaySeconds)

        // Indoor workout (TREADMILL) must suppress auto-show-map even if delay > 0
        val indoorEvent = evaluator.evaluateDistanceInterval(2010.0, ActivityType.TREADMILL, settings)
        assertIs<WorkoutNotificationEvent.DistanceIntervalReached>(indoorEvent)
        assertEquals(2, indoorEvent.lapIndex)
        assertEquals(0, indoorEvent.autoShowMapDelaySeconds)
    }

    @Test
    fun testEvaluateTickCombinesTimeDistanceAndHeartRate() {
        val evaluator = WorkoutNotificationEvaluator()
        val settings = AppSettings().apply {
            isMetric = true
            notificationTimeSeconds = 60
            notificationDistanceStep = 1.0f
            setHrZoneNotificationEnabled(ActivityType.RUNNING, true)
            setHrZoneMin(ActivityType.RUNNING, 130)
            setHrZoneMax(ActivityType.RUNNING, 160)
            hrZoneOutDurationSeconds = 3
            hrZoneRepeatIntervalSeconds = 0
        }

        // Prime HR high for 2 seconds
        repeat(2) { sec ->
            val stats = RunStatistics(
                activityType = ActivityType.RUNNING,
                totalSeconds = 58L + sec,
                totalDistanceMeters = 900.0,
                currentHeartRate = 175,
            )
            assertTrue(evaluator.evaluateTick(stats, settings).isEmpty())
        }

        // Tick at 60s, 1000m, 3rd consecutive second of high HR -> all 3 events fire together
        val triggerStats = RunStatistics(
            activityType = ActivityType.RUNNING,
            totalSeconds = 60L,
            totalDistanceMeters = 1000.0,
            currentHeartRate = 175,
        )
        val events = evaluator.evaluateTick(triggerStats, settings)
        assertEquals(3, events.size)
        assertIs<WorkoutNotificationEvent.TimeIntervalReached>(events[0])
        assertIs<WorkoutNotificationEvent.DistanceIntervalReached>(events[1])
        assertIs<WorkoutNotificationEvent.HeartRateTooHigh>(events[2])
    }
}
