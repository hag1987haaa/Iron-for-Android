package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import kotlin.math.roundToLong

data class SplitItem(
    val splitNumber: Int,
    val distanceMeters: Double,
    val durationSeconds: Long,
    val paceSeconds: Double,
    val isLastPartial: Boolean = false,
    val avgHeartRate: Double? = null,
    val elevationGain: Double? = null,
    val pausedDurationSeconds: Long = 0L
)

object SplitCalculator {
    const val METERS_PER_KM = 1000.0
    const val METERS_PER_MILE = 1609.344
    const val PAUSE_GAP_MS = 10_000L

    /**
     * GPSルートから指定単位（1kmまたは1マイル）ごとのスプリット（ラップタイム一覧）を計算します。
     * 一時停止（isSegmentStart、または1秒〜数秒間隔の記録における10秒以上のギャップ）の期間は
     * アクティブなラップタイムから除外され、各ラップの一時停止時間（pausedDurationSeconds）として集計されます。
     *
     * @param route 位置情報のリスト
     * @param isMetric trueなら1km単位、falseなら1マイル単位
     * @param minPartialDistanceMeters 端数区間を表示する最小距離（メートル）。ノイズ除外用。
     * @return スプリットリスト
     */
    fun calculateSplits(
        route: List<LocationPoint>,
        isMetric: Boolean = true,
        minPartialDistanceMeters: Double = 30.0
    ): List<SplitItem> {
        val gpsRoute = route.filter { it.hasValidGpsCoordinate() }
        if (gpsRoute.size < 2) return emptyList()

        val unitMeters = if (isMetric) METERS_PER_KM else METERS_PER_MILE
        val splits = mutableListOf<SplitItem>()

        // 過去データ（isSegmentStart 未保存のDBレコード）でも一時停止ギャップを正確に検出できるよう、
        // ルート全体のサンプリング間隔（中央値）を算出する
        val positiveIntervals = (1 until gpsRoute.size)
            .map { (gpsRoute[it].timestamp.toEpochMilliseconds() - gpsRoute[it - 1].timestamp.toEpochMilliseconds()).coerceAtLeast(0L) }
            .filter { it > 0L }
            .sorted()
        val medianDtMs = if (positiveIntervals.isNotEmpty()) positiveIntervals[positiveIntervals.size / 2] else 0L

        var splitNumber = 1
        var currentSplitDist = 0.0
        var currentSplitDuration = 0.0
        var currentSplitPausedDuration = 0.0
        var currentSplitElevationGain = 0.0
        val currentSplitHeartRates = mutableListOf<Int>()
        var allRouteIdx = 0

        for (i in 1 until gpsRoute.size) {
            val p1 = gpsRoute[i - 1]
            val p2 = gpsRoute[i]

            val d = LocationUtils.calculateDistance(p1.latitude, p1.longitude, p2.latitude, p2.longitude)
            val dtMs = (p2.timestamp.toEpochMilliseconds() - p1.timestamp.toEpochMilliseconds()).coerceAtLeast(0L)
            val dt = dtMs / 1000.0

            val impliedSpeedMps = if (dt > 0.0) d / dt else 0.0
            val isGapPause = dtMs >= PAUSE_GAP_MS && (impliedSpeedMps < 0.5 || medianDtMs in 1L..5_000L)
            val isPaused = p2.isSegmentStart || isGapPause
            val activeDt = if (isPaused) 0.0 else dt
            val pausedDt = if (isPaused) dt else 0.0

            val alt1 = p1.altitude
            val alt2 = p2.altitude
            val stepElev = if (alt1 != null && alt2 != null && alt2 > alt1) alt2 - alt1 else 0.0

            // GPS欠損区間（オフライン補完点など）の心拍もタイムスタンプ範囲でスプリット平均に含める
            val p2TsMs = p2.timestamp.toEpochMilliseconds()
            while (allRouteIdx < route.size && route[allRouteIdx].timestamp.toEpochMilliseconds() <= p2TsMs) {
                route[allRouteIdx].heartRate?.let { currentSplitHeartRates.add(it) }
                allRouteIdx++
            }

            // 今回の区間を進める
            var remainingD = d
            var remainingActiveDt = activeDt
            var remainingPausedDt = pausedDt
            var remainingElev = stepElev

            while (currentSplitDist + remainingD >= unitMeters) {
                val neededD = unitMeters - currentSplitDist
                val ratio = if (remainingD > 0.0) (neededD / remainingD).coerceIn(0.0, 1.0) else 1.0
                val consumedActiveDt = remainingActiveDt * ratio
                val consumedPausedDt = remainingPausedDt * ratio
                val consumedElev = remainingElev * ratio

                val totalDuration = currentSplitDuration + consumedActiveDt
                val totalPaused = currentSplitPausedDuration + consumedPausedDt
                val totalElev = currentSplitElevationGain + consumedElev
                val avgHr = if (currentSplitHeartRates.isNotEmpty()) currentSplitHeartRates.average() else null

                val durationSec = totalDuration.roundToLong()
                val paceSec = totalDuration // unitMeters あたりの所要時間なのでそのまま paceSec となる

                splits.add(
                    SplitItem(
                        splitNumber = splitNumber++,
                        distanceMeters = unitMeters,
                        durationSeconds = durationSec,
                        paceSeconds = paceSec,
                        isLastPartial = false,
                        avgHeartRate = avgHr,
                        elevationGain = if (totalElev > 0.0) totalElev else null,
                        pausedDurationSeconds = totalPaused.roundToLong()
                    )
                )

                // 次のスプリット用に残りを更新
                remainingD -= neededD
                remainingActiveDt -= consumedActiveDt
                remainingPausedDt -= consumedPausedDt
                remainingElev -= consumedElev

                currentSplitDist = 0.0
                currentSplitDuration = 0.0
                currentSplitPausedDuration = 0.0
                currentSplitElevationGain = 0.0
                currentSplitHeartRates.clear()
                p2.heartRate?.let { currentSplitHeartRates.add(it) }
            }

            currentSplitDist += remainingD
            currentSplitDuration += remainingActiveDt
            currentSplitPausedDuration += remainingPausedDt
            currentSplitElevationGain += remainingElev
        }

        // 最後の端数区間がある場合
        if (currentSplitDist >= minPartialDistanceMeters && (currentSplitDuration > 0.0 || currentSplitPausedDuration > 0.0)) {
            val durationSec = currentSplitDuration.roundToLong()
            val ratioToUnit = currentSplitDist / unitMeters
            val paceSec = if (ratioToUnit > 0.0) currentSplitDuration / ratioToUnit else 0.0
            val avgHr = if (currentSplitHeartRates.isNotEmpty()) currentSplitHeartRates.average() else null

            splits.add(
                SplitItem(
                    splitNumber = splitNumber,
                    distanceMeters = currentSplitDist,
                    durationSeconds = durationSec,
                    paceSeconds = paceSec,
                    isLastPartial = true,
                    avgHeartRate = avgHr,
                    elevationGain = if (currentSplitElevationGain > 0.0) currentSplitElevationGain else null,
                    pausedDurationSeconds = currentSplitPausedDuration.roundToLong()
                )
            )
        }

        return splits
    }
}
