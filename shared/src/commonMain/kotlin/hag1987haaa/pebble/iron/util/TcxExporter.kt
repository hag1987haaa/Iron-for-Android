package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import kotlinx.datetime.Instant
import kotlin.math.roundToInt

object TcxExporter {
    /**
     * RunActivity のデータを TCX (Training Center XML) 形式の文字列に変換します。
     * - Lap の DistanceMeters に実際の走行距離を出力し、Fitbit や Runkeeper 等での平均ペース計算崩壊を防止。
     * - 一時停止（isSegmentStart または 10秒以上のタイムスタンプギャップ）で <Track> を分割出力し、
     *   Strava, Garmin Connect, TrainingPeaks 等でポーズ時間を正確に除外。
     * - 心拍数、ケイデンス（RPM/SPM）、パワー（Watts）などのセンサーデータをTrackpointに出力。
     */
    private fun computeStepCadencesSpm(route: List<LocationPoint>, windowSec: Int): List<Double?> {
        if (windowSec <= 0 || route.size < 2) return List(route.size) { null }
        val result = MutableList<Double?>(route.size) { null }
        var segStartIdx = 0
        for (i in route.indices) {
            val cur = route[i]
            if (i > 0 && cur.isSegmentStart) {
                segStartIdx = i
            }
            val curSteps = cur.steps ?: continue
            if (i == segStartIdx) continue
            val curSec = cur.timestamp.epochSeconds
            val targetSec = curSec - windowSec
            var prevIdx = i - 1
            while (prevIdx > segStartIdx && route[prevIdx].timestamp.epochSeconds > targetSec) {
                prevIdx--
            }
            val prev = route[prevIdx]
            val prevSteps = prev.steps ?: continue
            val dtSec = curSec - prev.timestamp.epochSeconds
            val stepDiff = curSteps - prevSteps
            if (dtSec >= 3L && stepDiff >= 0) {
                result[i] = (stepDiff.toDouble() / dtSec.toDouble() * 60.0).coerceIn(0.0, 250.0)
            }
        }
        return result
    }

    fun export(rawRun: RunActivity): String {
        val run = rawRun.withSanitizedTimestamps()
        val def = WorkoutTypeRegistry.getDefinition(run.type)
        val isStepBased = def.stepCadenceWindowSec > 0
        val derivedStepCadencesSpm = if (isStepBased) {
            computeStepCadencesSpm(run.route, def.stepCadenceWindowSec)
        } else {
            emptyList()
        }

        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<TrainingCenterDatabase \n")
        sb.append("  xmlns=\"http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2\" \n")
        sb.append("  xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" \n")
        sb.append("  xmlns:ns3=\"http://www.garmin.com/xmlschemas/ActivityExtension/v2\" \n")
        sb.append("  xsi:schemaLocation=\"http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2 http://www.garmin.com/xmlschemas/TrainingCenterDatabasev2.xsd http://www.garmin.com/xmlschemas/ActivityExtension/v2 http://www.garmin.com/xmlschemas/ActivityExtensionv2.xsd\">\n")

        sb.append("  <Activities>\n")
        
        val sportType = def.tcxSportType
        
        sb.append("    <Activity Sport=\"$sportType\">\n")
        sb.append("      <Id>${run.startTime}</Id>\n")
        
        sb.append("      <Lap StartTime=\"${run.startTime}\">\n")
        sb.append("        <TotalTimeSeconds>${run.durationSeconds}</TotalTimeSeconds>\n")
        sb.append("        <DistanceMeters>${run.distanceMeters}</DistanceMeters>\n")
        
        val maxSpeed = run.route.maxOfOrNull { (it.sensorSpeed ?: it.speed) ?: 0.0 } ?: 0.0
        sb.append("        <MaximumSpeed>$maxSpeed</MaximumSpeed>\n")
        sb.append("        <Calories>${run.calories?.toInt() ?: 0}</Calories>\n")
        
        run.avgHeartRate?.let {
            sb.append("        <AverageHeartRateBpm><Value>${it.toInt()}</Value></AverageHeartRateBpm>\n")
        }
        run.maxHeartRate?.let {
            sb.append("        <MaximumHeartRateBpm><Value>${it.toInt()}</Value></MaximumHeartRateBpm>\n")
        }
        sb.append("        <Intensity>Active</Intensity>\n")
        if (!isStepBased) {
            run.avgCadence?.let {
                sb.append("        <Cadence>${it.toInt()}</Cadence>\n")
            }
        }
        sb.append("        <TriggerMethod>Manual</TriggerMethod>\n")
        
        sb.append("        <Track>\n")
        
        var prevTime: Instant? = null
        val PAUSE_GAP_MS = 10_000L

        run.route.forEachIndexed { index, pt ->
            if (index > 0 && prevTime != null) {
                val timeDiffMs = pt.timestamp.toEpochMilliseconds() - prevTime!!.toEpochMilliseconds()
                if (pt.isSegmentStart || timeDiffMs >= PAUSE_GAP_MS) {
                    sb.append("        </Track>\n")
                    sb.append("        <Track>\n")
                }
            }

            sb.append("          <Trackpoint>\n")
            sb.append("            <Time>${pt.timestamp}</Time>\n")
            if (pt.hasValidGpsCoordinate()) {
                sb.append("            <Position>\n")
                sb.append("              <LatitudeDegrees>${pt.latitude}</LatitudeDegrees>\n")
                sb.append("              <LongitudeDegrees>${pt.longitude}</LongitudeDegrees>\n")
                sb.append("            </Position>\n")
            }
            
            pt.altitude?.let { sb.append("            <AltitudeMeters>$it</AltitudeMeters>\n") }
            
            // 心拍数
            pt.heartRate?.let {
                if (it > 0) {
                    sb.append("            <HeartRateBpm><Value>$it</Value></HeartRateBpm>\n")
                }
            }

            // ケイデンス:
            // - バイク等の非歩数系は TCX 標準の <Cadence> (rpm)
            // - ラン/ウォーク等の歩数系は ActivityExtension v2 の <ns3:RunCadence> (片足 strides/min)
            var runCadencePerFoot: Int? = null
            if (isStepBased) {
                val twoFootSpm = pt.cadence?.toDouble() ?: derivedStepCadencesSpm.getOrNull(index)
                if (twoFootSpm != null && twoFootSpm > 0.0) {
                    runCadencePerFoot = (twoFootSpm / 2.0).roundToInt().coerceIn(1, 254)
                }
            } else {
                val bikeCadence = pt.cadence
                if (bikeCadence != null && bikeCadence > 0) {
                    sb.append("            <Cadence>$bikeCadence</Cadence>\n")
                }
            }

            // Extensions: Speed, RunCadence, Watts
            val effSpeed = pt.sensorSpeed ?: pt.speed
            val hasSpeed = effSpeed != null
            val hasRunCadence = runCadencePerFoot != null
            val hasWatts = pt.power != null && pt.power >= 0
            if (hasSpeed || hasRunCadence || hasWatts) {
                sb.append("            <Extensions>\n")
                sb.append("              <ns3:TPX>\n")
                if (hasSpeed) {
                    sb.append("                <ns3:Speed>$effSpeed</ns3:Speed>\n")
                }
                if (hasRunCadence) {
                    sb.append("                <ns3:RunCadence>$runCadencePerFoot</ns3:RunCadence>\n")
                }
                if (hasWatts) {
                    sb.append("                <ns3:Watts>${pt.power}</ns3:Watts>\n")
                }
                sb.append("              </ns3:TPX>\n")
                sb.append("            </Extensions>\n")
            }

            prevTime = pt.timestamp
            sb.append("          </Trackpoint>\n")
        }

        sb.append("        </Track>\n")
        sb.append("      </Lap>\n")
        sb.append("    </Activity>\n")
        sb.append("  </Activities>\n")
        sb.append("</TrainingCenterDatabase>")
        
        return sb.toString()
    }
}
