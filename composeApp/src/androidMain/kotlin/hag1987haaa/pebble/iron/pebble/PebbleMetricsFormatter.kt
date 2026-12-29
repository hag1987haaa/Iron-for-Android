package hag1987haaa.pebble.iron.pebble

import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.settings.CockpitSlotType
import hag1987haaa.pebble.iron.domain.tracker.RunStatistics
import hag1987haaa.pebble.iron.domain.tracker.RunStatus
import hag1987haaa.pebble.iron.util.LocationUtils
import hag1987haaa.pebble.iron.util.SkiRunAnalyzer
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

internal object PebbleMetricsFormatter {

    fun mapToPebbleState(status: RunStatus): Int = when (status) {
        RunStatus.PREPARING -> 1
        RunStatus.READY -> 2
        RunStatus.ACTIVE -> 3
        RunStatus.PAUSED -> 4
        RunStatus.FINISHED -> 5
        RunStatus.RESULT -> 6
        else -> 0
    }

    fun generateLowerPageString(typeId: Int, stats: RunStatistics, settings: AppSettings): String? {
        if (typeId >= 100) {
            val graphName = when (typeId) {
                100 -> "PACE"
                101 -> "DIST"
                102 -> "STEPS"
                103 -> "ALT"
                104 -> "HR"
                105 -> "CAL"
                106 -> "CAD"
                107 -> "PWR"
                else -> "GRAPH"
            }
            return "$typeId,GRAPH,$graphName,"
        }
        return generateMidPageString(typeId, stats, settings)
    }

    fun generateMidPageString(typeId: Int, stats: RunStatistics, settings: AppSettings): String? {
        val unitStr = if (settings.isMetric) "/km" else "/mi"
        val (name, value, unit) = when (typeId) {
            0 -> Triple("30s PACE", calculateWindowedPace(stats, 30, settings.isMetric), unitStr)
            1 -> Triple("DIST", formatDistance(stats.totalDistanceMeters, settings.isMetric), if (settings.isMetric) "km" else "mi")
            2 -> Triple("STEPS", stats.steps.toString(), "steps")
            3 -> {
                val alt = if (settings.isMetric) (stats.route.lastOrNull()?.altitude ?: 0.0).toInt()
                          else ((stats.route.lastOrNull()?.altitude ?: 0.0) * 3.28084).toInt()
                Triple("ALT", alt.toString(), if (settings.isMetric) "m" else "ft")
            }
            4 -> {
                val hr = stats.currentHeartRate?.toString() ?: "--"
                Triple("HEART", hr, "bpm")
            }
            5 -> Triple("CAL", stats.calories.toInt().toString(), "kcal")
            7 -> Triple("AVG PACE", formatPace(stats.totalDistanceMeters, stats.totalSeconds, settings.isMetric), unitStr)
            8 -> Triple("SPEED", calculateCurrentSpeed(stats, settings.isMetric), if (settings.isMetric) "km/h" else "mph")
            25 -> Triple("AVG SPD", formatSpeed(stats.totalDistanceMeters, stats.totalSeconds, settings.isMetric), if (settings.isMetric) "km/h" else "mph")
            9 -> {
                val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
                Triple("CLOCK", "${now.hour.toString().padStart(2, '0')}:${now.minute.toString().padStart(2, '0')}", "")
            }
            10 -> {
                val gain = if (settings.isMetric) stats.totalElevationGain.toInt() else (stats.totalElevationGain * 3.28084).toInt()
                Triple("GAIN", gain.toString(), if (settings.isMetric) "m" else "ft")
            }
            11 -> {
                val cad = calculateCurrentCadence(stats)
                val unit = WorkoutTypeRegistry.getDefinition(stats.activityType).cadenceUnit
                Triple("CADENCE", cad.toString(), unit)
            }
            18 -> Triple("POWER", stats.currentPower?.toString() ?: "--", "W")
            19 -> Triple("3s PWR", stats.power3s?.toString() ?: "--", "W")
            20 -> Triple("10s PWR", stats.power10s?.toString() ?: "--", "W")
            21 -> Triple("30s PWR", stats.power30s?.toString() ?: "--", "W")
            22 -> Triple("5m PWR", stats.power5m?.toString() ?: "--", "W")
            23 -> Triple("AVG PWR", stats.avgPower?.toInt()?.toString() ?: "--", "W")
            24 -> Triple("NZ CAD", stats.nonZeroAvgCadence?.toInt()?.toString() ?: "--", "rpm")
            12 -> Triple("BLE HR", stats.latestBleHeartRate?.toString() ?: "--", "bpm")
            13 -> Triple("WATCH HR", stats.latestPebbleHeartRate?.toString() ?: "--", "bpm")
            14 -> Triple("1m PACE", calculateWindowedPace(stats, 60, settings.isMetric), unitStr)
            15 -> Triple("2m PACE", calculateWindowedPace(stats, 120, settings.isMetric), unitStr)
            16 -> Triple("5m PACE", calculateWindowedPace(stats, 300, settings.isMetric), unitStr)
            17 -> Triple("10m PACE", calculateWindowedPace(stats, 600, settings.isMetric), unitStr)
            // Skiing / snowboarding: vertical and distance count downhill runs only, never lift rides.
            26 -> Triple("DESCENT", formatSkiVertical(stats.skiSummary?.totalVerticalDropMeters, settings.isMetric), if (settings.isMetric) "m" else "ft")
            27 -> Triple("RUNS", (stats.skiSummary?.runCount ?: 0).toString(), "runs")
            28 -> Triple("SKI DIST", formatDistance(stats.skiSummary?.totalRunDistanceMeters ?: 0.0, settings.isMetric), if (settings.isMetric) "km" else "mi")
            29 -> Triple("MAX SPD", formatSkiSpeed(stats.skiSummary?.maxSpeedMps, settings.isMetric), if (settings.isMetric) "km/h" else "mph")
            30 -> Triple("SLOPE", SkiRunAnalyzer.currentSlopeDegrees(stats.route)?.roundToInt()?.toString() ?: "--", "deg")
            31 -> Triple("THIS RUN", formatSkiVertical(currentRunDropMeters(stats), settings.isMetric), if (settings.isMetric) "m" else "ft")
            99 -> Triple("", "DETAIL", "")
            else -> return null
        }
        return "$typeId,$name,$value,$unit"
    }

    /**
     * 2x2 コックピット表示（中断中 / 終了画面 / 計測中 DETAIL 共通）用のペイロードを生成する。
     * 形式: "id0,val0|id1,val1|id2,val2|id3,val3"
     * CLOCK は Watch 側のローカル時計を使うため値を空文字で送り、無駄な通信を抑える。
     */
    fun generateCockpitDataString(stats: RunStatistics, settings: AppSettings): String {
        val slots = CockpitSlotType.normalizeSlots(settings.getCockpitSlots(stats.activityType))
        val downhill = SkiRunAnalyzer.isDownhillActivity(stats.activityType)
        return slots.joinToString("|") { slotId ->
            val slot = CockpitSlotType.fromId(slotId).let { if (downhill) downhillEquivalent(it) else it }
            val value = formatCockpitSlotValue(slot, stats, settings)
            "${slot.id},$value"
        }
    }

    /**
     * On ski / snowboard days, distance-and-pace slots show their downhill counterparts:
     * vertical descent instead of distance, run count instead of steps, top speed instead of pace.
     */
    internal fun downhillEquivalent(slot: CockpitSlotType): CockpitSlotType = when (slot) {
        CockpitSlotType.DISTANCE -> CockpitSlotType.SKI_DESCENT
        CockpitSlotType.STEPS -> CockpitSlotType.SKI_RUNS
        CockpitSlotType.AVG_PACE -> CockpitSlotType.SKI_MAX_SPEED
        else -> slot
    }

    internal fun formatCockpitSlotValue(
        slot: CockpitSlotType,
        stats: RunStatistics,
        settings: AppSettings
    ): String {
        val validHrs = stats.heartRates.filter { it > 0 }
        return when (slot) {
            CockpitSlotType.NONE -> ""
            CockpitSlotType.DISTANCE -> formatDistance(stats.totalDistanceMeters, settings.isMetric)
            CockpitSlotType.STEPS -> stats.steps.toString()
            CockpitSlotType.HEART_RATE -> stats.currentHeartRate?.takeIf { it > 0 }?.toString() ?: "--"
            CockpitSlotType.CLOCK -> ""
            CockpitSlotType.AVG_HR -> if (validHrs.isNotEmpty()) validHrs.average().roundToInt().toString() else "--"
            CockpitSlotType.MAX_HR -> validHrs.maxOrNull()?.toString() ?: "--"
            CockpitSlotType.CALORIES -> stats.calories.toInt().toString()
            CockpitSlotType.ELEVATION_GAIN -> {
                val gain = if (settings.isMetric) stats.totalElevationGain.toInt() else (stats.totalElevationGain * 3.28084).toInt()
                gain.toString()
            }
            CockpitSlotType.ALTITUDE -> {
                val rawAlt = stats.route.lastOrNull()?.altitude ?: stats.currentLocation?.altitude
                if (rawAlt != null) {
                    val alt = if (settings.isMetric) rawAlt.toInt() else (rawAlt * 3.28084).toInt()
                    alt.toString()
                } else {
                    "--"
                }
            }
            CockpitSlotType.AVG_PACE -> formatPace(stats.totalDistanceMeters, stats.totalSeconds, settings.isMetric)
            CockpitSlotType.AVG_SPEED -> formatSpeed(stats.totalDistanceMeters, stats.totalSeconds, settings.isMetric)
            CockpitSlotType.AVG_POWER -> stats.avgPower?.roundToInt()?.toString() ?: "--"
            CockpitSlotType.AVG_CADENCE -> (stats.nonZeroAvgCadence ?: stats.avgCadence)?.roundToInt()?.toString() ?: "--"
            CockpitSlotType.SKI_DESCENT -> formatSkiVertical(stats.skiSummary?.totalVerticalDropMeters, settings.isMetric)
            CockpitSlotType.SKI_RUNS -> (stats.skiSummary?.runCount ?: 0).toString()
            CockpitSlotType.SKI_MAX_SPEED -> formatSkiSpeed(stats.skiSummary?.maxSpeedMps, settings.isMetric)
        }
    }

    internal fun formatSkiVertical(meters: Double?, isMetric: Boolean): String {
        if (meters == null || !meters.isFinite()) return "0"
        val v = if (isMetric) meters else meters * 3.28084
        return v.roundToInt().coerceAtLeast(0).toString()
    }

    internal fun formatSkiSpeed(mps: Double?, isMetric: Boolean): String {
        if (mps == null || !mps.isFinite() || mps <= 0.0) return "0.0"
        return formatSpeedValue(if (isMetric) mps * 3.6 else mps * 2.23694)
    }

    /** Drop of the run under way, or null while riding a lift / before the first run. */
    private fun currentRunDropMeters(stats: RunStatistics): Double? {
        val summary = stats.skiSummary ?: return null
        if (SkiRunAnalyzer.completedRunCount(summary) >= summary.runCount) return null
        return summary.runs.lastOrNull()?.verticalDropMeters
    }

    fun formatDistance(meters: Double, isMetric: Boolean): String {
        val value = if (isMetric) meters / 1000.0 else meters / 1609.344
        return if (value >= 100.0) {
            val integerPart = value.toInt()
            val fractionalPart = ((value - integerPart.toDouble()) * 10).toInt().coerceIn(0, 9)
            "$integerPart.$fractionalPart"
        } else {
            val integerPart = value.toInt()
            val fractionalPart = ((value - integerPart.toDouble()) * 100).toInt().coerceIn(0, 99)
            val ff = if (fractionalPart < 10) "0$fractionalPart" else fractionalPart.toString()
            "$integerPart.$ff"
        }
    }

    fun formatPace(meters: Double, seconds: Long, isMetric: Boolean): String {
        if (meters <= 0 || seconds <= 0) return "--:--"
        val distance = if (isMetric) meters / 1000.0 else meters / 1609.344
        val paceSeconds = (seconds / distance).toInt()
        if (paceSeconds > 3600) return "60:00"
        val m = paceSeconds / 60
        val s = paceSeconds % 60
        return "$m:${s.toString().padStart(2, '0')}"
    }

    fun formatSpeed(meters: Double, seconds: Long, isMetric: Boolean): String {
        if (seconds <= 0) return "0.0"
        val distance = if (isMetric) meters / 1000.0 else meters / 1609.344
        val speed = distance / (seconds / 3600.0)
        return formatSpeedValue(speed)
    }

    internal fun formatSpeedValue(speed: Double): String {
        if (!speed.isFinite() || speed <= 0.0) return "0.0"
        val roundedTenths = (speed * 10.0).roundToInt()
        return "${roundedTenths / 10}.${roundedTenths % 10}"
    }

    /**
     * 現在速度を算出する。
     * 1. BLE CSC スピードセンサーが有効な場合はその実測速度を最優先する。
     * 2. それ以外はブレを抑えるため直近 [windowSeconds] 秒間のGPSルート移動距離から算出する。
     */
    internal fun calculateCurrentSpeed(
        stats: RunStatistics,
        isMetric: Boolean,
        windowSeconds: Long = 10L,
        nowEpochSeconds: Long = Clock.System.now().epochSeconds
    ): String {
        val sensorKmh = stats.currentSensorSpeedKmh
        if (stats.isBleCscActive && sensorKmh != null && sensorKmh.isFinite()) {
            val speed = if (isMetric) sensorKmh else sensorKmh / 1.609344
            return formatSpeedValue(speed.coerceAtLeast(0.0))
        }

        if (stats.route.size < 2) return "0.0"
        val last = stats.route.last()
        // 最新の位置更新から一定時間経過している場合は停止中またはロストとみなす
        if (nowEpochSeconds - last.timestamp.epochSeconds > windowSeconds + 5L) {
            return "0.0"
        }

        val targetTime = last.timestamp.epochSeconds - windowSeconds
        var distSum = 0.0
        var timeSum = 0L
        for (i in stats.route.size - 1 downTo 1) {
            val p1 = stats.route[i]
            val p2 = stats.route[i - 1]
            // 一時停止再開の境界を跨がないようにする
            if (p1.isSegmentStart) break
            if (p2.timestamp.epochSeconds < targetTime) break
            if (!p1.hasValidGpsCoordinate() || !p2.hasValidGpsCoordinate()) continue
            val dt = p1.timestamp.epochSeconds - p2.timestamp.epochSeconds
            if (dt <= 0L) continue
            distSum += LocationUtils.calculateDistance(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
            timeSum += dt
        }
        if (timeSum <= 0L) return "0.0"

        val speedKmh = (distSum / timeSum.toDouble()) * 3.6
        // 静止時の微小なGPSドリフトは 0.0 に丸める
        if (speedKmh < 0.5) return "0.0"
        val speed = if (isMetric) speedKmh else speedKmh / 1.609344
        return formatSpeedValue(speed)
    }

    private fun calculateCurrentCadence(stats: RunStatistics): Int {
        val sensorCadence = stats.currentCadence
        if (sensorCadence != null) return sensorCadence
        if (stats.route.size < 5) return 0
        val last = stats.route.last()
        val maxWindowSec = WorkoutTypeRegistry
            .getDefinition(stats.activityType).stepCadenceWindowSec
        if (maxWindowSec == 0) return 0
        val firstTs = stats.route.first().timestamp.epochSeconds
        val elapsedFromStart = last.timestamp.epochSeconds - firstTs
        val currentWindowSec = elapsedFromStart.coerceIn(5, maxWindowSec.toLong()).toInt()
        var prevIndex = stats.route.size - 2
        val targetTs = last.timestamp.epochSeconds - currentWindowSec
        if (stats.route[prevIndex].timestamp.epochSeconds < (last.timestamp.epochSeconds - 30)) return 0
        while (prevIndex > 0 && stats.route[prevIndex].timestamp.epochSeconds > targetTs) prevIndex--
        val prev = stats.route[prevIndex]
        val stepDiff = (last.steps ?: 0) - (prev.steps ?: 0)
        val timeDiffSec = (last.timestamp.epochSeconds - prev.timestamp.epochSeconds).coerceAtLeast(1)
        if (timeDiffSec < 5 && elapsedFromStart < maxWindowSec) return 0
        return (stepDiff.toDouble() / timeDiffSec.toDouble() * 60.0).toInt().coerceIn(0, 250)
    }

    internal fun calculateWindowedPace(stats: RunStatistics, windowSeconds: Long, isMetric: Boolean): String {
        if (stats.route.size < 2) return "--:--"
        val last = stats.route.last()
        val targetTime = last.timestamp.epochSeconds - windowSeconds
        var distSum = 0.0
        var timeSum = 0L
        for (i in stats.route.size - 1 downTo 1) {
            val p1 = stats.route[i]
            val p2 = stats.route[i - 1]
            // 一時停止再開の境界を跨がないようにする
            if (p1.isSegmentStart) break
            if (p2.timestamp.epochSeconds < targetTime) break
            if (!p1.hasValidGpsCoordinate() || !p2.hasValidGpsCoordinate()) continue
            distSum += LocationUtils.calculateDistance(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
            timeSum += (p1.timestamp.epochSeconds - p2.timestamp.epochSeconds)
        }
        if (distSum <= 1.0 || timeSum <= 0) return "--:--"
        return formatPace(distSum, timeSum, isMetric)
    }
}
