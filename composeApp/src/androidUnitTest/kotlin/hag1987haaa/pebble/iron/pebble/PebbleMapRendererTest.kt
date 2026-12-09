package hag1987haaa.pebble.iron.pebble

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PebbleMapRendererTest {

    private fun worldXToLon(xWorld: Double, zoom: Int): Double {
        val n = Math.pow(2.0, zoom.toDouble())
        return (xWorld / (n * 256.0)) * 360.0 - 180.0
    }

    private fun worldYToLat(yWorld: Double, zoom: Int): Double {
        val n = Math.pow(2.0, zoom.toDouble())
        val mercN = Math.PI - 2.0 * Math.PI * (yWorld / (n * 256.0))
        return Math.toDegrees(Math.atan(Math.sinh(mercN)))
    }

    @Test
    fun overviewViewport_ignoresZeroCoordinateHrBackfillPoints() {
        // 東京周辺で約1km走行したルートに、心拍バックフィル由来の (0.0, 0.0) 点が混在するケース
        val base = 1_700_000_000L
        val activePoints = listOf(
            LocationPoint(latitude = 0.0, longitude = 0.0, heartRate = 130, timestamp = Instant.fromEpochSeconds(base)),
            LocationPoint(latitude = 35.6800, longitude = 139.7600, timestamp = Instant.fromEpochSeconds(base + 10)),
            LocationPoint(latitude = 35.6845, longitude = 139.7600, timestamp = Instant.fromEpochSeconds(base + 160)),
            LocationPoint(latitude = 0.0, longitude = 0.0, heartRate = 148, timestamp = Instant.fromEpochSeconds(base + 200)),
            LocationPoint(latitude = 35.6890, longitude = 139.7600, timestamp = Instant.fromEpochSeconds(base + 310)),
        )
        val currentPoint = activePoints.last()

        val viewport = PebbleMapRenderer.computeMapViewport(
            activePoints = activePoints,
            plannedCoursePoints = null,
            currentPoint = currentPoint,
            currentLoc = currentPoint,
            width = 260,
            height = 198,
            currentMapZoom = 16,
            isOverviewMode = true,
        )

        assertTrue("Expected overview mode to be active", viewport.isOverviewActive)
        // 1kmルートなので zoom は 13〜16 程度（(0,0)混入時のように 11 に張り付かないこと）
        assertTrue("Expected zoom >= 13 for ~1km route, got ${viewport.zoom}", viewport.zoom >= 13)

        val centerLat = worldYToLat(viewport.yCenterWorld, viewport.zoom)
        val centerLon = worldXToLon(viewport.xCenterWorld, viewport.zoom)
        // 中心が東京の1kmルート中央付近（35.6845, 139.7600）に収まること（インド洋へ飛ばない）
        assertEquals(35.6845, centerLat, 0.002)
        assertEquals(139.7600, centerLon, 0.002)
    }

    @Test
    fun overviewViewport_excludesDistantPlannedCourseAndFocusesOnActiveRun() {
        // 自宅コース（大阪付近）を選択中だが、遠く離れた東京で1km走って全体表示を押したケース
        val base = 1_700_000_000L
        val activePoints = listOf(
            LocationPoint(latitude = 35.6800, longitude = 139.7600, timestamp = Instant.fromEpochSeconds(base)),
            LocationPoint(latitude = 35.6890, longitude = 139.7600, timestamp = Instant.fromEpochSeconds(base + 300)),
        )
        val distantCourse = listOf(
            LocationPoint(latitude = 34.6937, longitude = 135.5023, timestamp = Instant.fromEpochSeconds(base), isSegmentStart = true),
            LocationPoint(latitude = 34.7037, longitude = 135.5123, timestamp = Instant.fromEpochSeconds(base + 60)),
        )

        val viewport = PebbleMapRenderer.computeMapViewport(
            activePoints = activePoints,
            plannedCoursePoints = distantCourse,
            currentPoint = activePoints.last(),
            currentLoc = activePoints.last(),
            width = 260,
            height = 198,
            currentMapZoom = 16,
            isOverviewMode = true,
        )

        assertTrue(viewport.isOverviewActive)
        assertTrue("Expected zoom >= 13, got ${viewport.zoom}", viewport.zoom >= 13)
        val centerLat = worldYToLat(viewport.yCenterWorld, viewport.zoom)
        val centerLon = worldXToLon(viewport.xCenterWorld, viewport.zoom)
        assertEquals(35.6845, centerLat, 0.002)
        assertEquals(139.7600, centerLon, 0.002)
    }

    @Test
    fun overviewViewport_ignoresZeroCoordinatesInsideNearbyPlannedCourse() {
        val base = 1_700_000_000L
        val activePoints = listOf(
            LocationPoint(latitude = 35.6800, longitude = 139.7600, timestamp = Instant.fromEpochSeconds(base)),
            LocationPoint(latitude = 35.6820, longitude = 139.7600, timestamp = Instant.fromEpochSeconds(base + 60)),
        )
        val nearbyCourseWithZero = listOf(
            LocationPoint(latitude = 35.6810, longitude = 139.7605, timestamp = Instant.fromEpochSeconds(base), isSegmentStart = true),
            LocationPoint(latitude = 0.0, longitude = 0.0, timestamp = Instant.fromEpochSeconds(base + 30)),
            LocationPoint(latitude = 35.6850, longitude = 139.7620, timestamp = Instant.fromEpochSeconds(base + 60)),
        )

        val viewport = PebbleMapRenderer.computeMapViewport(
            activePoints = activePoints,
            plannedCoursePoints = nearbyCourseWithZero,
            currentPoint = activePoints.last(),
            currentLoc = activePoints.last(),
            width = 260,
            height = 198,
            currentMapZoom = 16,
            isOverviewMode = true,
        )

        assertTrue(viewport.isOverviewActive)
        assertTrue("Expected zoom >= 13, got ${viewport.zoom}", viewport.zoom >= 13)
        val centerLat = worldYToLat(viewport.yCenterWorld, viewport.zoom)
        val centerLon = worldXToLon(viewport.xCenterWorld, viewport.zoom)
        assertTrue("Center lat should stay near Tokyo, got $centerLat", centerLat in 35.67..35.69)
        assertTrue("Center lon should stay near Tokyo, got $centerLon", centerLon in 139.75..139.77)
    }
}
