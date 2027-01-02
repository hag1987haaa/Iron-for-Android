package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.CalorieProfile
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DetailChartCalculatorTest {

    private val defaultProfile = CalorieProfile(weightKg = 70.0f)

    @Test
    fun calorieIntervalsTimeBased_excludesPauseSpikeOnSegmentStart() {
        // 1秒間隔で10秒間ランニング後、600秒（10分）一時停止して再開し、さらに10秒間ランニング
        val base = 1_700_000_000L
        val latStep = 0.00003 // 約3.3m/s (約12km/h)
        val points = mutableListOf<LocationPoint>()
        var lat = 35.0
        for (i in 0..10) {
            points.add(
                LocationPoint(
                    latitude = lat,
                    longitude = 139.0,
                    speed = 3.3,
                    heartRate = 150,
                    timestamp = Instant.fromEpochSeconds(base + i),
                )
            )
            lat += latStep
        }
        // 600秒の一時停止後に再開（isSegmentStart = true）
        val resumeBase = base + 610L
        for (i in 0..10) {
            points.add(
                LocationPoint(
                    latitude = lat,
                    longitude = 139.0,
                    speed = 3.3,
                    heartRate = 150,
                    timestamp = Instant.fromEpochSeconds(resumeBase + i),
                    isSegmentStart = (i == 0),
                )
            )
            lat += latStep
        }

        val calories = DetailChartCalculator.calculateCalorieIntervals(
            route = points,
            isDistanceBased = false,
            type = ActivityType.RUNNING,
            profile = defaultProfile,
            maxPoints = 100,
        )

        assertEquals(points.size, calories.size)
        // 再開境界ポイント（index = 11）は一時停止区間なので 0 kcal（600秒分のスパイクにならない）
        assertEquals(0f, calories[11], 0.0001f)
        // 全区間の最大値が1秒分の妥当な範囲（< 1.0 kcal）に収まること
        val maxBar = calories.maxOrNull() ?: 0f
        assertTrue(maxBar > 0f && maxBar < 1.0f, "Expected per-second bar < 1.0 kcal, got $maxBar")
    }

    @Test
    fun calorieIntervalsDistanceBased_excludesPauseBetweenSampledPoints() {
        // 1秒間隔で100秒走行 -> 600秒一時停止 -> 100秒走行（距離ベース100バケット）
        // バケット境界をまたいで一時停止が挟まるケースでも、600秒分のスパイクが出ないことを検証
        val base = 1_700_000_000L
        val latStep = 0.00003 // 約3.3m/s
        val points = mutableListOf<LocationPoint>()
        var lat = 35.0

        for (i in 0..100) {
            points.add(
                LocationPoint(
                    latitude = lat,
                    longitude = 139.0,
                    speed = 3.3,
                    heartRate = 150,
                    timestamp = Instant.fromEpochSeconds(base + i),
                )
            )
            lat += latStep
        }

        val resumeBase = base + 700L // 600秒停止
        for (i in 0..100) {
            points.add(
                LocationPoint(
                    latitude = lat,
                    longitude = 139.0,
                    speed = 3.3,
                    heartRate = 150,
                    timestamp = Instant.fromEpochSeconds(resumeBase + i),
                    isSegmentStart = (i == 0),
                )
            )
            lat += latStep
        }

        val calories = DetailChartCalculator.calculateCalorieIntervals(
            route = points,
            isDistanceBased = true,
            type = ActivityType.RUNNING,
            profile = defaultProfile,
            maxPoints = 100,
        )

        assertEquals(100, calories.size)
        val nonZero = calories.filter { it > 0f }
        assertTrue(nonZero.isNotEmpty())
        val avgBar = nonZero.average().toFloat()
        val maxBar = nonZero.maxOrNull() ?: 0f
        // 一時停止（600秒）が混入していれば maxBar は avgBar の何十倍にもなる。
        // 除外されていれば通常バケットの2〜3倍以内に収まる。
        assertTrue(
            maxBar < avgBar * 3.0f,
            "Expected no pause spike in distance-based calorie chart: max=$maxBar, avg=$avgBar",
        )
    }

    @Test
    fun sampleRouteByDistance_ignoresPauseJumpDistance() {
        // 前半: 0m -> 500m (5点)
        // 一時停止中に 5km ワープ（isSegmentStart = true）
        // 後半: 5500m -> 6000m (5点)
        // 実走行距離は前半500m + 後半500m = 1000m なので、
        // 距離ベースサンプリングの中間（50%地点）は前半終端〜後半開始付近になり、
        // ワープ区間にサンプルが偏らないことを検証
        val base = 1_700_000_000L
        val points = listOf(
            LocationPoint(latitude = 35.0000, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base)),
            LocationPoint(latitude = 35.0011, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 30)),
            LocationPoint(latitude = 35.0022, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 60)),
            LocationPoint(latitude = 35.0033, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 90)),
            LocationPoint(latitude = 35.0045, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 120)),
            // 5km ワープして再開
            LocationPoint(latitude = 35.0500, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 720), isSegmentStart = true),
            LocationPoint(latitude = 35.0511, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 750)),
            LocationPoint(latitude = 35.0522, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 780)),
            LocationPoint(latitude = 35.0533, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 810)),
            LocationPoint(latitude = 35.0545, longitude = 139.0, timestamp = Instant.fromEpochSeconds(base + 840)),
        )

        val sampled = DetailChartCalculator.sampleRouteByDistance(points, bucketCount = 10)
        assertEquals(11, sampled.size)
        // 前半（index 0..4）に約半分、後半（index 5..9）に約半分のサンプルが配分されること
        val firstHalfCount = sampled.count { it.routeIndex <= 4 }
        val secondHalfCount = sampled.count { it.routeIndex >= 5 }
        assertTrue(firstHalfCount in 4..7, "Expected balanced first half samples, got $firstHalfCount")
        assertTrue(secondHalfCount in 4..7, "Expected balanced second half samples, got $secondHalfCount")
    }

    @Test
    fun paceModeRunningBarsIgnoreUnfilteredAltitudeNoise() {
        // A flat run with ±1 m altitude jitter. Summing the raw differences would invent a lot of climb
        val profile = defaultProfile.copy(paceRunningCalories = true)
        fun bars(noiseMeters: Double) = DetailChartCalculator.calculateCalorieIntervals(
            route = (0..300).map { i ->
                LocationPoint(
                    latitude = 35.0 + 0.00003 * i,
                    longitude = 139.0,
                    altitude = 100.0 + if (i % 2 == 0) 0.0 else noiseMeters,
                    timestamp = Instant.fromEpochSeconds(1_700_000_000L + i),
                )
            },
            isDistanceBased = true,
            type = ActivityType.RUNNING,
            profile = profile,
        )

        assertEquals(bars(0.0), bars(1.0))
    }
}
