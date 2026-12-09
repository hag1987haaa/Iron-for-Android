package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.CalorieProfile
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate

object DetailChartCalculator {
    const val PAUSE_GAP_MS = 10_000L

    data class SampledRoutePoint(
        val routeIndex: Int,
        val point: LocationPoint,
    )

    /**
     * 距離ベース表示用にルートを等距離サンプリングします。
     * 一時停止・オートポーズ境界（[LocationPoint.isSegmentStart] または通常記録間隔での10秒以上のギャップ）
     * をまたぐ直線ジャンプ距離は累積距離から除外します。
     */
    fun sampleRouteByDistance(
        route: List<LocationPoint>,
        bucketCount: Int = 100,
    ): List<SampledRoutePoint> {
        if (route.isEmpty()) return emptyList()
        if (route.size <= 2 || bucketCount <= 0) {
            return route.mapIndexed { idx, pt -> SampledRoutePoint(idx, pt) }
        }

        val medianDtMs = computeMedianPositiveIntervalMs(route)
        val cumulativeDist = DoubleArray(route.size)
        var accumulated = 0.0
        var prevValidPt = route.first().takeIf { it.hasValidGpsCoordinate() }

        for (j in 1 until route.size) {
            val prevPt = route[j - 1]
            val curPt = route[j]
            val isPauseBoundary = isPauseTransition(prevPt, curPt, medianDtMs)

            if (curPt.hasValidGpsCoordinate()) {
                if (!isPauseBoundary && prevValidPt != null) {
                    accumulated += LocationUtils.calculateDistance(
                        prevValidPt.latitude,
                        prevValidPt.longitude,
                        curPt.latitude,
                        curPt.longitude,
                    )
                }
                prevValidPt = curPt
            } else if (isPauseBoundary) {
                prevValidPt = null
            }
            cumulativeDist[j] = accumulated
        }

        val totalActiveDist = cumulativeDist.last()
        if (totalActiveDist <= 0.0) {
            return route.mapIndexed { idx, pt -> SampledRoutePoint(idx, pt) }
        }

        val step = totalActiveDist / bucketCount.toDouble()
        val result = ArrayList<SampledRoutePoint>(bucketCount + 1)
        var cursor = 0
        for (i in 0..bucketCount) {
            val targetDist = i * step
            while (cursor < route.lastIndex && cumulativeDist[cursor] < targetDist) {
                cursor++
            }
            result.add(SampledRoutePoint(cursor, route[cursor]))
        }
        return result
    }

    /**
     * 詳細画面のカロリー棒グラフ用の区間カロリーリストを算出します。
     * 一時停止・オートポーズ境界をまたぐ区間の停止時間・ジャンプ距離・高度差は除外されるため、
     * 再開地点に不自然なスパイクが発生しません。
     */
    fun calculateCalorieIntervals(
        route: List<LocationPoint>,
        isDistanceBased: Boolean,
        type: ActivityType,
        profile: CalorieProfile,
        maxPoints: Int = 100,
    ): List<Float> {
        if (route.isEmpty()) return emptyList()

        val medianDtMs = computeMedianPositiveIntervalMs(route)
        val sampled = if (isDistanceBased && route.size > 2) {
            sampleRouteByDistance(route, bucketCount = maxPoints)
        } else {
            route.mapIndexed { idx, pt -> SampledRoutePoint(idx, pt) }
        }

        val rawIntervals = sampled.mapIndexed { sampleIdx, current ->
            if (sampleIdx == 0) {
                0f
            } else {
                val prev = sampled[sampleIdx - 1]
                val startIdx = prev.routeIndex
                val endIdx = current.routeIndex
                if (endIdx <= startIdx) {
                    0f
                } else {
                    var activeDurationSec = 0L
                    var activeDistMeters = 0.0
                    var activeElevGainMeters = 0.0
                    var hrSum = 0.0
                    var hrCount = 0

                    for (k in (startIdx + 1)..endIdx) {
                        val p1 = route[k - 1]
                        val p2 = route[k]
                        if (isPauseTransition(p1, p2, medianDtMs)) {
                            continue
                        }
                        val dtSec = (p2.timestamp.epochSeconds - p1.timestamp.epochSeconds).coerceAtLeast(1L)
                        activeDurationSec += dtSec

                        if (p1.hasValidGpsCoordinate() && p2.hasValidGpsCoordinate()) {
                            activeDistMeters += LocationUtils.calculateDistance(
                                p1.latitude,
                                p1.longitude,
                                p2.latitude,
                                p2.longitude,
                            )
                        }

                        val alt1 = p1.altitude
                        val alt2 = p2.altitude
                        if (alt1 != null && alt2 != null && alt2 > alt1) {
                            activeElevGainMeters += (alt2 - alt1)
                        }

                        p2.heartRate?.let { hr ->
                            hrSum += hr
                            hrCount++
                        }
                    }

                    if (activeDurationSec <= 0L) {
                        0f
                    } else {
                        val avgHr = if (hrCount > 0) hrSum / hrCount else current.point.heartRate?.toDouble()
                        HealthUtils.calculateCalories(
                            type = type,
                            profile = profile,
                            durationSeconds = activeDurationSec,
                            distanceMeters = activeDistMeters,
                            elevationGainMeters = activeElevGainMeters,
                            avgHeartRate = avgHr,
                        ).toFloat()
                    }
                }
            }
        }

        return downsample(rawIntervals, maxPoints)
    }

    fun <T> downsample(list: List<T>, maxPoints: Int): List<T> {
        if (list.size <= maxPoints || maxPoints <= 1) return list
        val step = list.size.toFloat() / (maxPoints - 1)
        return (0 until maxPoints).map { i -> list[(i * step).toInt().coerceAtMost(list.size - 1)] }
    }

    private fun computeMedianPositiveIntervalMs(route: List<LocationPoint>): Long {
        if (route.size < 2) return 0L
        val positiveIntervals = (1 until route.size)
            .map { (route[it].timestamp.toEpochMilliseconds() - route[it - 1].timestamp.toEpochMilliseconds()).coerceAtLeast(0L) }
            .filter { it > 0L }
            .sorted()
        return if (positiveIntervals.isNotEmpty()) positiveIntervals[positiveIntervals.size / 2] else 0L
    }

    private fun isPauseTransition(
        prev: LocationPoint,
        curr: LocationPoint,
        medianDtMs: Long,
    ): Boolean {
        if (curr.isSegmentStart) return true
        val dtMs = (curr.timestamp.toEpochMilliseconds() - prev.timestamp.toEpochMilliseconds()).coerceAtLeast(0L)
        if (dtMs < PAUSE_GAP_MS) return false
        if (medianDtMs in 1L..5_000L) return true
        if (prev.hasValidGpsCoordinate() && curr.hasValidGpsCoordinate()) {
            val d = LocationUtils.calculateDistance(prev.latitude, prev.longitude, curr.latitude, curr.longitude)
            val impliedSpeedMps = d / (dtMs / 1000.0)
            if (impliedSpeedMps < 0.5) return true
        }
        return false
    }
}
