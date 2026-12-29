package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.settings.TemperatureUnit
import hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit
import kotlin.math.roundToInt

/**
 * Formats external platform notes/descriptions (Intervals.icu & Health Connect)
 * with only data that cannot be reconstructed from FIT/GPS streams:
 * 1. Weather (condition, temperature, wind)
 * 2. User notes
 * 3. Activity-specific summary (e.g. downhill ski/snowboard runs, vertical drop, max speed)
 */
object ExternalNotesFormatter {

    fun format(run: RunActivity, settings: AppSettings): String? = format(
        run = run,
        isMetric = settings.isMetric,
        temperatureUnit = settings.temperatureUnit,
        windSpeedUnit = settings.windSpeedUnit,
    )

    fun format(
        run: RunActivity,
        isMetric: Boolean = true,
        temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
        windSpeedUnit: WindSpeedUnit = WindSpeedUnit.MS,
    ): String? {
        val sections = mutableListOf<String>()

        formatWeather(run, temperatureUnit, windSpeedUnit)?.let { sections.add(it) }

        run.notes?.trim()?.takeIf { it.isNotEmpty() }?.let { sections.add(it) }

        formatActivitySpecific(run, isMetric)?.let { sections.add(it) }

        return if (sections.isEmpty()) null else sections.joinToString("\n\n")
    }

    internal fun formatWeather(
        run: RunActivity,
        temperatureUnit: TemperatureUnit,
        windSpeedUnit: WindSpeedUnit,
    ): String? {
        val parts = mutableListOf<String>()

        run.weatherCondition?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add(it) }

        run.temperatureC?.takeIf { it.isFinite() }?.let { tempC ->
            val (value, unit) = when (temperatureUnit) {
                TemperatureUnit.CELSIUS -> tempC to "°C"
                TemperatureUnit.FAHRENHEIT -> (tempC * 9.0 / 5.0 + 32.0) to "°F"
            }
            parts.add("${formatOneDecimal(value)}$unit")
        }

        run.windSpeedMs?.takeIf { it.isFinite() && it >= 0.0 }?.let { speedMs ->
            val (value, unit) = when (windSpeedUnit) {
                WindSpeedUnit.MS -> speedMs to "m/s"
                WindSpeedUnit.KMH -> (speedMs * 3.6) to "km/h"
                WindSpeedUnit.MPH -> (speedMs * 2.23693629) to "mph"
            }
            val dir = run.windDirectionDeg?.let { " ${compassDirection(it)}" } ?: ""
            parts.add("Wind ${formatOneDecimal(value)} $unit$dir")
        }

        return if (parts.isEmpty()) null else "Weather: ${parts.joinToString(", ")}"
    }

    internal fun formatActivitySpecific(run: RunActivity, isMetric: Boolean): String? {
        if (!SkiRunAnalyzer.isDownhillActivity(run.type)) return null
        val edits = SkiRunEditor.decode(run.skiRunEdits)
        val summary = SkiRunAnalyzer.analyzeWithEdits(run.route, edits)
        if (summary.runCount <= 0) return null

        val label = if (run.type == ActivityType.SNOWBOARDING) "Snowboard" else "Ski"
        val runsText = if (summary.runCount == 1) "1 run" else "${summary.runCount} runs"

        val dropMeters = summary.totalVerticalDropMeters.coerceAtLeast(0.0)
        val dropText = if (isMetric) {
            "${dropMeters.roundToInt()} m descent"
        } else {
            "${(dropMeters * 3.28084).roundToInt()} ft descent"
        }

        val maxSpeedMps = summary.maxSpeedMps.coerceAtLeast(0.0)
        val speedText = if (maxSpeedMps > 0.0) {
            if (isMetric) {
                " · Max ${formatOneDecimal(maxSpeedMps * 3.6)} km/h"
            } else {
                " · Max ${formatOneDecimal(maxSpeedMps * 2.23693629)} mph"
            }
        } else {
            ""
        }

        return "$label: $runsText · $dropText$speedText"
    }

    private fun compassDirection(degrees: Int): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val normalized = ((degrees % 360) + 360) % 360
        val idx = ((normalized + 22.5) / 45.0).toInt() % 8
        return dirs[idx]
    }

    private fun formatOneDecimal(value: Double): String {
        val roundedTenths = (value * 10.0).roundToInt()
        val sign = if (roundedTenths < 0) "-" else ""
        val absTenths = if (roundedTenths < 0) -roundedTenths else roundedTenths
        return "$sign${absTenths / 10}.${absTenths % 10}"
    }
}
