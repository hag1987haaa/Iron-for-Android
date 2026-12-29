package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.settings.TemperatureUnit
import hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExternalNotesFormatterTest {

    private fun sampleSkiRoute(): List<LocationPoint> {
        val baseEpoch = 1_700_000_000L
        // 60 points skiing steadily downhill: ~180m drop over ~600m horizontal at ~10 m/s
        return (0..60).map { i ->
            LocationPoint(
                latitude = 36.7000 + i * 0.00009,
                longitude = 137.8300,
                altitude = 1500.0 - i * 3.0,
                speed = 10.0,
                timestamp = Instant.fromEpochSeconds(baseEpoch + i),
            )
        }
    }

    @Test
    fun ordersWeatherThenNotesThenActivitySpecific() {
        val run = RunActivity(
            type = ActivityType.DOWNHILL_SKIING,
            startTime = Instant.fromEpochSeconds(1_700_000_000L),
            weatherCondition = "Snow",
            temperatureC = -4.0,
            windSpeedMs = 2.0,
            windDirectionDeg = 0,
            notes = "Great powder day!",
            route = sampleSkiRoute(),
        )

        val formatted = ExternalNotesFormatter.format(
            run = run,
            isMetric = true,
            temperatureUnit = TemperatureUnit.CELSIUS,
            windSpeedUnit = WindSpeedUnit.MS,
        )

        val sections = formatted!!.split("\n\n")
        assertEquals(3, sections.size)
        assertEquals("Weather: Snow, -4.0°C, Wind 2.0 m/s N", sections[0])
        assertEquals("Great powder day!", sections[1])
        assertTrue(sections[2].startsWith("Ski: 1 run · "), "Unexpected ski section: ${sections[2]}")
        assertTrue(sections[2].contains("m descent"))
        assertTrue(sections[2].contains("km/h"))
    }

    @Test
    fun respectsImperialUnitsForWeatherAndSki() {
        val run = RunActivity(
            type = ActivityType.SNOWBOARDING,
            startTime = Instant.fromEpochSeconds(1_700_000_000L),
            weatherCondition = "Clear",
            temperatureC = 0.0,
            windSpeedMs = 4.4704,
            windDirectionDeg = 225,
            route = sampleSkiRoute(),
        )

        val formatted = ExternalNotesFormatter.format(
            run = run,
            isMetric = false,
            temperatureUnit = TemperatureUnit.FAHRENHEIT,
            windSpeedUnit = WindSpeedUnit.MPH,
        )

        val sections = formatted!!.split("\n\n")
        assertEquals(2, sections.size)
        assertEquals("Weather: Clear, 32.0°F, Wind 10.0 mph SW", sections[0])
        assertTrue(sections[1].startsWith("Snowboard: 1 run · "), "Unexpected snowboard section: ${sections[1]}")
        assertTrue(sections[1].contains("ft descent"))
        assertTrue(sections[1].contains("mph"))
    }

    @Test
    fun returnsNullWhenNoWeatherNotesOrActivitySummary() {
        val run = RunActivity(
            type = ActivityType.TREADMILL,
            startTime = Instant.fromEpochSeconds(1_700_000_000L),
            notes = "   ",
        )

        assertNull(ExternalNotesFormatter.format(run))
    }

    @Test
    fun runningIncludesWeatherAndNotesWithoutSkiLine() {
        val run = RunActivity(
            type = ActivityType.RUNNING,
            startTime = Instant.fromEpochSeconds(1_700_000_000L),
            weatherCondition = "Clear",
            temperatureC = 12.5,
            windSpeedMs = 3.1,
            windDirectionDeg = 315,
            notes = "Felt strong today",
        )

        assertEquals(
            "Weather: Clear, 12.5°C, Wind 3.1 m/s NW\n\nFelt strong today",
            ExternalNotesFormatter.format(run),
        )
    }
}
