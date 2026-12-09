package hag1987haaa.pebble.iron.pebble

import android.util.Log
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import hag1987haaa.pebble.iron.domain.tracker.RunStatistics
import hag1987haaa.pebble.iron.util.HealthUtils
import hag1987haaa.pebble.iron.util.LocationUtils
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.min

object GraphDataGenerator {

    private const val MAX_SAFE_CHAR_LENGTH = 200 // Pebble's AppMessage buffer safety limit
    private const val VALUE_CLIP_MAX = 9999 

    fun getMaxPointsForPlatform(platform: String?): Int {
        return when {
            platform?.contains("Classic", ignoreCase = true) == true || 
            platform?.contains("aplite", ignoreCase = true) == true -> 12
            platform?.contains("Time 2", ignoreCase = true) == true || 
            platform?.contains("Round 2", ignoreCase = true) == true ||
            platform?.contains("emery", ignoreCase = true) == true || 
            platform?.contains("gabbro", ignoreCase = true) == true -> 40
            else -> 25 // Diorite (Pebble 2), Basalt (Pebble Time), Chalk (Pebble Time Round), Flint etc.
        }
    }

    fun generateUnifiedGraph(stats: RunStatistics, typeId: Int, settings: AppSettings): String {
        return try {
            val maxPoints = getMaxPointsForPlatform(settings.pebblePlatform)
            val isWorkoutRunning = stats.status == hag1987haaa.pebble.iron.domain.tracker.RunStatus.ACTIVE || 
                                   stats.status == hag1987haaa.pebble.iron.domain.tracker.RunStatus.PAUSED

            // 1. データとスケールの生成
            val (dataPart, xScaleLabel) = if (typeId == 0) {
                // 距離ベース（ペース/速度）
                if (!isWorkoutRunning || stats.route.isEmpty() || stats.totalDistanceMeters < 10.0) {
                    "0" to "X:0${if(settings.isMetric)"m" else "ft"}"
                } else {
                    val result = generateDistanceBasedGraphDataWithScale(stats, maxPoints)
                    val scale = result.first
                    val unit = if (settings.isMetric) "m" else "ft"
                    val label = if (scale >= 1000) "X:${scale/1000}${if(settings.isMetric)"km" else "mi"}" else "X:${scale}${unit}"
                    result.second to label
                }
            } else {
                // 時間ベース
                val totalSeconds = stats.totalSeconds
                if (!isWorkoutRunning || stats.route.isEmpty() || totalSeconds <= 0) {
                    "0" to "X:0min"
                } else {
                    val scaleMinutes = ceil(totalSeconds.toDouble() / 60.0 / maxPoints.toDouble()).toInt().coerceAtLeast(1)
                    val data = generateTimeBasedGraphDataOnly(stats, typeId, scaleMinutes, settings, maxPoints)
                    data to "X:${scaleMinutes}min"
                }
            }

            // 2. ラベル部分の組み立て (短縮形)
            val labelInfo = when (typeId) {
                0 -> { // Pace / Speed
                    val unit = if (settings.isMetric) "/km" else "/mi"
                    "PACE($unit),$xScaleLabel,MAX,MIN"
                }
                1 -> { // Distance
                    val unit = if (settings.isMetric) "km" else "mi"
                    val distStr = if (isWorkoutRunning) stats.formattedDistance else "0.00"
                    "DIST($unit),$xScaleLabel,$distStr,0"
                }
                2 -> { // Steps
                    val stepsStr = if (isWorkoutRunning) stats.steps.toString() else "0"
                    "STEPS,$xScaleLabel,$stepsStr,0"
                }
                3 -> { // Altitude
                    val max = if (isWorkoutRunning) (stats.route.mapNotNull { it.altitude }.maxOrNull()?.roundToInt() ?: 0) else 0
                    val min = if (isWorkoutRunning) (stats.route.mapNotNull { it.altitude }.minOrNull()?.roundToInt() ?: 0) else 0
                    "ALT,$xScaleLabel,${max}m,${min}m"
                }
                4 -> { // Heart Rate
                    val max = if (isWorkoutRunning) (stats.heartRates.maxOrNull() ?: 0) else 0
                    val min = if (isWorkoutRunning) (stats.heartRates.minOrNull() ?: 0) else 0
                    "HR,$xScaleLabel,${max}bpm,${min}bpm"
                }
                5 -> { // Calories
                    val calStr = if (isWorkoutRunning) stats.calories.toInt().toString() else "0"
                    "CAL,$xScaleLabel,${calStr}kcal,0"
                }
                6 -> { // Cadence
                    val cadList = if (isWorkoutRunning) stats.route.mapNotNull { it.cadence } else emptyList()
                    val max = cadList.maxOrNull() ?: 0
                    val min = cadList.minOrNull() ?: 0
                    "CAD(rpm),$xScaleLabel,${max}rpm,${min}rpm"
                }
                7 -> { // Power
                    val pwrList = if (isWorkoutRunning) stats.route.mapNotNull { it.power } else emptyList()
                    val max = pwrList.maxOrNull() ?: 0
                    val min = pwrList.minOrNull() ?: 0
                    "PWR(W),$xScaleLabel,${max}W,${min}W"
                }
                else -> "DATA,$xScaleLabel,MAX,MIN"
            }

            val fullCsv = "$typeId,$labelInfo,$dataPart"
            enforceLengthLimit(fullCsv, maxPoints)
        } catch (e: Exception) {
            Log.e("GraphGenerator", "Fatal error in generation", e)
            "$typeId,ERROR,X,0,0,0"
        }
    }

    private fun generateTimeBasedGraphDataOnly(stats: RunStatistics, typeId: Int, scaleMinutes: Int, settings: AppSettings, maxPoints: Int): String {
        val totalSeconds = stats.totalSeconds
        if (stats.route.isEmpty()) return "0"
        
        val bucketSizeMs = scaleMinutes * 60 * 1000L
        val numBuckets = (totalSeconds * 1000 / bucketSizeMs).toInt() + 1
        val bucketValues = DoubleArray(numBuckets)
        val bucketCounts = IntArray(numBuckets)
        var activeElapsedMs = 0L

        for (i in 1 until stats.route.size) {
            val p1 = stats.route[i - 1]
            val p2 = stats.route[i]
            // 一時停止（オートポーズ／マニュアルポーズ）区間はグラフ時間から除外
            if (p2.isSegmentStart) continue
            val t1 = p1.timestamp.toEpochMilliseconds()
            val t2 = p2.timestamp.toEpochMilliseconds()
            val totalDuration = t2 - t1
            if (totalDuration <= 0L) continue

            val valDiff: Double
            val isSumType: Boolean

            when (typeId) {
                1 -> {
                    valDiff = if (p1.hasValidGpsCoordinate() && p2.hasValidGpsCoordinate()) {
                        LocationUtils.calculateDistance(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
                    } else 0.0
                    isSumType = true
                }
                2 -> { valDiff = ((p2.steps ?: 0) - (p1.steps ?: 0)).toDouble(); isSumType = true }
                3 -> { valDiff = (p2.altitude ?: p1.altitude ?: 0.0); isSumType = false }
                4 -> { valDiff = (p2.heartRate ?: p1.heartRate ?: 0).toDouble(); isSumType = false }
                5 -> { 
                    val duration = (p2.timestamp.epochSeconds - p1.timestamp.epochSeconds).coerceAtLeast(1)
                    val dist = if (p1.hasValidGpsCoordinate() && p2.hasValidGpsCoordinate()) {
                        LocationUtils.calculateDistance(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
                    } else 0.0
                    valDiff = HealthUtils.calculateCalories(
                        type = stats.activityType,
                        profile = settings.calorieProfile(),
                        durationSeconds = duration,
                        distanceMeters = dist,
                        avgHeartRate = p2.heartRate?.toDouble()
                    )
                    isSumType = true 
                }
                6 -> { valDiff = (p2.cadence ?: p1.cadence ?: 0).toDouble(); isSumType = false }
                7 -> { valDiff = (p2.power ?: p1.power ?: 0).toDouble(); isSumType = false }
                else -> return "0"
            }

            val segStartMs = activeElapsedMs
            val segEndMs = activeElapsedMs + totalDuration
            activeElapsedMs = segEndMs

            var t = segStartMs
            while (t < segEndMs) {
                val bucketIdx = (t / bucketSizeMs).toInt()
                if (bucketIdx < 0 || bucketIdx >= numBuckets) break
                val nextBucketStart = (bucketIdx + 1) * bucketSizeMs
                val overlapEnd = min(segEndMs, nextBucketStart)
                val duration = overlapEnd - t
                
                if (isSumType) { bucketValues[bucketIdx] += valDiff * (duration.toDouble() / totalDuration) }
                else { bucketValues[bucketIdx] += valDiff * duration; bucketCounts[bucketIdx] += duration.toInt() }
                t = overlapEnd
            }
        }

        val resultData = mutableListOf<Int>()
        for (i in 0 until numBuckets) {
            val v = if (typeId == 3 || typeId == 4 || typeId == 6 || typeId == 7) {
                if (bucketCounts[i] > 0) bucketValues[i] / bucketCounts[i] else 0.0
            } else if (typeId == 2) {
                bucketValues[i] / scaleMinutes.coerceAtLeast(1)
            } else {
                bucketValues[i]
            }
            
            // NaN や Infinity を 0.0 に安全にフォールバック
            val safeV = if (v.isFinite()) v else 0.0
            resultData.add(safeV.roundToInt().coerceIn(0, VALUE_CLIP_MAX))
        }

        return resultData.takeLast(maxPoints).joinToString(",")
    }

    private fun generateDistanceBasedGraphDataWithScale(stats: RunStatistics, maxPoints: Int): Pair<Int, String> {
        val totalDist = stats.totalDistanceMeters
        val scaleValue: Int
        val bucketStepMeters: Double
        
        val thresh1 = maxPoints * 200.0
        val thresh2 = maxPoints * 500.0

        if (totalDist <= thresh1) { scaleValue = 200; bucketStepMeters = 200.0 }
        else if (totalDist <= thresh2) { scaleValue = 500; bucketStepMeters = 500.0 }
        else {
            val scaleKm = ceil((totalDist / 1000.0) / maxPoints.toDouble()).toInt().coerceAtLeast(1)
            scaleValue = scaleKm * 1000
            bucketStepMeters = scaleKm * 1000.0
        }

        val gpsRoute = stats.route.filter { it.hasValidGpsCoordinate() }
        if (gpsRoute.isEmpty()) return scaleValue to "0"

        val buckets = mutableListOf<Int>()
        var currentBucketDist = 0.0
        var currentBucketActiveMs = 0L
        
        var prevLoc = gpsRoute.first()
        for (i in 1 until gpsRoute.size) {
            val currLoc = gpsRoute[i]
            // 一時停止（オートポーズ／マニュアルポーズ）を跨ぐ区間は距離・時間ともに除外
            if (currLoc.isSegmentStart) {
                prevLoc = currLoc
                continue
            }
            val dtMs = (currLoc.timestamp.toEpochMilliseconds() - prevLoc.timestamp.toEpochMilliseconds()).coerceAtLeast(0L)
            val d = LocationUtils.calculateDistance(prevLoc.latitude, prevLoc.longitude, currLoc.latitude, currLoc.longitude)
            // NaN/Infinity チェックを追加
            val validD = if (d.isFinite() && d > 0.0) d else 0.0
            
            if (currentBucketDist + validD < bucketStepMeters) { 
                currentBucketDist += validD
                currentBucketActiveMs += dtMs
            } else {
                val needed = (bucketStepMeters - currentBucketDist).coerceAtLeast(0.0)
                val fraction = if (validD > 0.0) (needed / validD).coerceIn(0.0, 1.0) else 1.0
                val bucketMs = currentBucketActiveMs + (dtMs * fraction).toLong()
                val safeDuration = (bucketMs / 1000L).coerceAtLeast(0L).toInt()
                buckets.add(safeDuration.coerceIn(0, VALUE_CLIP_MAX))
                
                // 次のバケットへの繰越距離・繰越時間
                currentBucketDist = ((currentBucketDist + validD) - bucketStepMeters).coerceAtLeast(0.0)
                currentBucketActiveMs = (dtMs * (1.0 - fraction)).toLong().coerceAtLeast(0L)
            }
            prevLoc = currLoc
        }
        if (currentBucketActiveMs > 0L || buckets.isEmpty()) {
            buckets.add((currentBucketActiveMs / 1000L).toInt().coerceIn(0, VALUE_CLIP_MAX))
        }

        return scaleValue to buckets.takeLast(maxPoints).joinToString(",")
    }

    private fun enforceLengthLimit(csv: String, maxPoints: Int): String {
        val limit = if (maxPoints <= 12) 120 else MAX_SAFE_CHAR_LENGTH
        if (csv.length <= limit) return csv
        
        val parts = csv.split(",").toMutableList()
        // ヘッダー(0:typeId, 1-4:ラベル関連)を維持し、古いデータ(index 5)から削除
        while (parts.size > 5 && (parts.joinToString(",").length > limit)) {
            parts.removeAt(5)
        }
        return parts.joinToString(",")
    }
}
