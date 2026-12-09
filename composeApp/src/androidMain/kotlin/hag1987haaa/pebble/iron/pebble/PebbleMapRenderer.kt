package hag1987haaa.pebble.iron.pebble

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.hasValidGpsCoordinate
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.tracker.MapPreviewResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext

internal class PebbleMapRenderer(
    private val tileCache: PebbleMapTileCache,
    private val settings: AppSettings
) {
    fun getNativeMapDimensions(): Pair<Int, Int> {
        val platform = settings.pebblePlatform
        return when {
            platform?.contains("Round 2", ignoreCase = true) == true || platform?.contains("gabbro", ignoreCase = true) == true -> Pair(260, 198)
            platform?.contains("Time 2", ignoreCase = true) == true || platform?.contains("emery", ignoreCase = true) == true -> Pair(200, 176)
            platform?.contains("Round", ignoreCase = true) == true || platform?.contains("chalk", ignoreCase = true) == true -> Pair(180, 136)
            platform?.contains("Classic", ignoreCase = true) == true ||
                platform?.contains("Pebble 2", ignoreCase = true) == true ||
                platform?.contains("Core 2", ignoreCase = true) == true ||
                platform?.contains("flint", ignoreCase = true) == true ||
                platform?.contains("diorite", ignoreCase = true) == true ||
                platform?.contains("basalt", ignoreCase = true) == true ||
                platform?.contains("aplite", ignoreCase = true) == true ||
                (platform?.contains("Time", ignoreCase = true) == true && !platform.contains("Round", ignoreCase = true) && !platform.contains("2")) -> Pair(144, 128)
            else -> Pair(144, 128)
        }
    }

    fun isMonochromePlatform(): Boolean {
        return settings.pebblePlatform?.let {
            it.contains("Classic", ignoreCase = true) ||
                it.contains("Pebble 2", ignoreCase = true) ||
                it.contains("Core 2", ignoreCase = true) ||
                it.contains("diorite", ignoreCase = true) ||
                it.contains("flint", ignoreCase = true) ||
                it.contains("aplite", ignoreCase = true)
        } ?: false
    }

    fun getMaxMapRleSizeForTarget(targetW: Int): Int {
        // Emery (200x176) / Gabbro (260x198) はウォッチ側で 16,384 バイト (32チャンク×500=16,000バイト) 対応。
        // Basalt / Chalk / Diorite / Flint 等は 8,192 バイト (16チャンク×500=8,000バイト) 対応。
        return if (targetW >= 200) 15800 else 7900
    }

    suspend fun generateMapRleBytes(
        activePoints: List<LocationPoint>,
        plannedCoursePoints: List<LocationPoint>?,
        width: Int,
        height: Int,
        zoom: Int,
        isOverviewMode: Boolean,
        panOffsetPixelsX: Double,
        panOffsetPixelsY: Double
    ): ByteArray = withContext(Dispatchers.IO) {
        val bitmap = renderMapBitmapWithTiles(
            points = activePoints,
            plannedCoursePoints = plannedCoursePoints,
            width = width,
            height = height,
            currentMapZoom = zoom,
            isOverviewMode = isOverviewMode,
            panOffsetPixelsX = panOffsetPixelsX,
            panOffsetPixelsY = panOffsetPixelsY
        )
        val isMonochrome = isMonochromePlatform()
        val maxRleBytes = getMaxMapRleSizeForTarget(width)
        var pebblePixels = convertToPebblePixels(bitmap, isMonochrome, zoom, simplifyLevel = 0)
        var rleData = encodeRLE(pebblePixels, width, height)

        if (rleData.size > maxRleBytes) {
            Log.w("PebbleMapRenderer", "Dense urban RLE size (${rleData.size}B) exceeds limit (${maxRleBytes}B). Applying smart road simplification (Level 1)...")
            pebblePixels = convertToPebblePixels(bitmap, isMonochrome, zoom, simplifyLevel = 1)
            rleData = encodeRLE(pebblePixels, width, height)
        }
        if (rleData.size > maxRleBytes) {
            Log.w("PebbleMapRenderer", "RLE size (${rleData.size}B) still exceeds limit (${maxRleBytes}B). Filtering local roads to major arteries + route (Level 2)...")
            pebblePixels = convertToPebblePixels(bitmap, isMonochrome, zoom, simplifyLevel = 2)
            rleData = encodeRLE(pebblePixels, width, height)
        }
        bitmap.recycle()
        rleData
    }

    suspend fun getMapPreviewInfo(
        points: List<LocationPoint>,
        plannedCoursePoints: List<LocationPoint>?,
        width: Int,
        height: Int,
        isMonochrome: Boolean,
        zoom: Int,
        isOverviewMode: Boolean,
        panOffsetPixelsX: Double,
        panOffsetPixelsY: Double
    ): MapPreviewResult? = withContext(Dispatchers.IO) {
        if (points.isEmpty() && plannedCoursePoints.isNullOrEmpty()) return@withContext null
        return@withContext try {
            val targetZoom = zoom.coerceIn(11, 18)
            val rawBitmap = renderMapBitmapWithTiles(
                points = points,
                plannedCoursePoints = plannedCoursePoints,
                width = width,
                height = height,
                currentMapZoom = targetZoom,
                isOverviewMode = isOverviewMode,
                panOffsetPixelsX = panOffsetPixelsX,
                panOffsetPixelsY = panOffsetPixelsY,
                zoomOverride = targetZoom
            )
            val pebblePixels = convertToPebblePixels(rawBitmap, isMonochrome, targetZoom)
            rawBitmap.recycle()

            val rleData = encodeRLE(pebblePixels)
            var roadPixelCount = 0
            val outPixels = IntArray(width * height)
            for (i in pebblePixels.indices) {
                val b = pebblePixels[i].toInt() and 0xFF
                if (isMonochrome) {
                    if (b != 0xFF) roadPixelCount++
                    outPixels[i] = if (b == 0xFF) -1 else -16777216
                } else {
                    if (b == 0b11000000.toByte().toInt() and 0xFF || b == 0b11010101.toByte().toInt() and 0xFF) {
                        roadPixelCount++
                    }
                    val a = 0xFF
                    val r = ((b shr 4) and 0x03) * 85
                    val g = ((b shr 2) and 0x03) * 85
                    val blue = (b and 0x03) * 85
                    outPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or blue
                }
            }
            val roadPct = (roadPixelCount.toFloat() / (width * height).toFloat()) * 100f
            MapPreviewResult(
                rgba = outPixels,
                rleBytesCount = rleData.size,
                roadPixelPercent = roadPct
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("PebbleMapRenderer", "getMapPreviewInfo failed", e)
            null
        }
    }

    suspend fun renderMapBitmapWithTiles(
        points: List<LocationPoint>,
        plannedCoursePoints: List<LocationPoint>?,
        width: Int,
        height: Int,
        currentMapZoom: Int,
        isOverviewMode: Boolean,
        panOffsetPixelsX: Double,
        panOffsetPixelsY: Double,
        zoomOverride: Int? = null
    ): Bitmap = withContext(Dispatchers.IO) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.LTGRAY)

        val isShowingPlannedOnly = points === plannedCoursePoints
        val validPlannedPoints = plannedCoursePoints?.filter { it.hasValidGpsCoordinate() }?.takeIf { it.isNotEmpty() }
        val validPoints = if (isShowingPlannedOnly) {
            validPlannedPoints ?: emptyList()
        } else {
            points.filter { it.hasValidGpsCoordinate() }
        }
        val currentLoc = KmpDependencies.trackerEngine.statistics.value.currentLocation?.takeIf { it.hasValidGpsCoordinate() }
        val currentPoint = currentLoc
            ?: (if (validPoints.isNotEmpty() && !isShowingPlannedOnly) validPoints.last() else null)
            ?: validPlannedPoints?.firstOrNull()
            ?: validPoints.lastOrNull()
            ?: return@withContext bitmap

        val STOPPED_SPEED_THRESHOLD_MPS = 0.5
        val latestActivePoint = if (validPoints.isNotEmpty() && !isShowingPlannedOnly) validPoints.last() else currentPoint
        val isStopped = when {
            validPoints.size >= 2 && !isShowingPlannedOnly -> {
                val speed = latestActivePoint.speed
                if (speed != null && speed.isFinite()) {
                    speed < STOPPED_SPEED_THRESHOLD_MPS
                } else {
                    val prev = validPoints[validPoints.size - 2]
                    val timeDiffSec = (latestActivePoint.timestamp - prev.timestamp).inWholeMilliseconds / 1000.0
                    if (timeDiffSec in 0.2..10.0) {
                        val lat1 = Math.toRadians(prev.latitude)
                        val lat2 = Math.toRadians(latestActivePoint.latitude)
                        val dLat = Math.toRadians(latestActivePoint.latitude - prev.latitude)
                        val dLon = Math.toRadians(latestActivePoint.longitude - prev.longitude)
                        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2)
                        val dist = 6371000.0 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
                        (dist / timeDiffSec) < STOPPED_SPEED_THRESHOLD_MPS
                    } else {
                        true
                    }
                }
            }
            validPoints.size == 1 && !isShowingPlannedOnly -> {
                val speed = latestActivePoint.speed
                if (speed != null && speed.isFinite()) speed < STOPPED_SPEED_THRESHOLD_MPS else true
            }
            else -> true
        }

        val bearing = if (validPoints.isNotEmpty() && !isShowingPlannedOnly) {
            if (validPoints.size >= 2) {
                val last = validPoints.last()
                val prev = validPoints[validPoints.size - 2]
                last.bearing?.toFloat() ?: run {
                    val lat1 = Math.toRadians(prev.latitude)
                    val lat2 = Math.toRadians(last.latitude)
                    val dLon = Math.toRadians(last.longitude - prev.longitude)
                    val y = Math.sin(dLon) * Math.cos(lat2)
                    val x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon)
                    ((Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0).toFloat()
                }
            } else {
                validPoints.firstOrNull()?.bearing?.toFloat() ?: 0f
            }
        } else if (!validPlannedPoints.isNullOrEmpty() && validPlannedPoints.size >= 2) {
            val p0 = validPlannedPoints[0]
            val p1 = validPlannedPoints[1]
            p0.bearing?.toFloat() ?: run {
                val lat1 = Math.toRadians(p0.latitude)
                val lat2 = Math.toRadians(p1.latitude)
                val dLon = Math.toRadians(p1.longitude - p0.longitude)
                val y = Math.sin(dLon) * Math.cos(lat2)
                val x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLon)
                ((Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0).toFloat()
            }
        } else {
            0f
        }

        val rotateHeadingUp = settings.isMapHeadingUp
        if (rotateHeadingUp) {
            canvas.save()
            canvas.rotate(-bearing, (width / 2.0).toFloat(), (height / 2.0).toFloat())
        }

        val viewport = computeMapViewport(
            activePoints = if (isShowingPlannedOnly) emptyList() else validPoints,
            plannedCoursePoints = validPlannedPoints,
            currentPoint = currentPoint,
            currentLoc = currentLoc,
            width = width,
            height = height,
            currentMapZoom = currentMapZoom,
            isOverviewMode = isOverviewMode,
            zoomOverride = zoomOverride,
            rotateHeadingUp = rotateHeadingUp,
            bearing = bearing,
            panOffsetPixelsX = panOffsetPixelsX,
            panOffsetPixelsY = panOffsetPixelsY,
        )
        val canOverview = viewport.isOverviewActive
        val zoom = viewport.zoom
        val n = Math.pow(2.0, zoom.toDouble())
        val xCenterWorld = viewport.xCenterWorld
        val yCenterWorld = viewport.yCenterWorld
        if (canOverview) {
            Log.d("PebbleMapRenderer", "Overview mode active (zoom=$zoom)")
        }

        val radius = if (rotateHeadingUp) Math.hypot(width / 2.0, height / 2.0) else Math.max(width / 2.0, height / 2.0)
        val startTileX = Math.floor((xCenterWorld - radius) / 256.0).toInt()
        val endTileX = Math.floor((xCenterWorld + radius) / 256.0).toInt()
        val startTileY = Math.floor((yCenterWorld - radius) / 256.0).toInt()
        val endTileY = Math.floor((yCenterWorld + radius) / 256.0).toInt()

        val tileJobs = (startTileY..endTileY).flatMap { curY ->
            (startTileX..endTileX).map { curX ->
                async(Dispatchers.IO) {
                    try {
                        val tileBitmap = tileCache.getTileBitmap(zoom, curX, curY)
                        if (tileBitmap != null) {
                            val tileLeftWorld = curX * 256.0
                            val tileTopWorld = curY * 256.0
                            val dx = (tileLeftWorld - xCenterWorld + (width / 2.0)).toFloat()
                            val dy = (tileTopWorld - yCenterWorld + (height / 2.0)).toFloat()
                            Triple(tileBitmap, dx, dy)
                        } else null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("PebbleMapRenderer", "Tile fetch failed: $zoom/$curX/$curY, error: ${e.message}")
                        null
                    }
                }
            }
        }

        val downloadedTiles = tileJobs.awaitAll().filterNotNull()
        for ((tileBitmap, dx, dy) in downloadedTiles) {
            canvas.drawBitmap(tileBitmap, dx, dy, null)
        }

        val PAUSE_GAP_MS = 10_000L

        if (!validPlannedPoints.isNullOrEmpty()) {
            val routeStrokeWidth = if (width >= 200) 6f else 5f
            val plannedPaint = Paint().apply {
                color = Color.MAGENTA
                strokeWidth = routeStrokeWidth
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                isAntiAlias = false
            }
            val plannedPath = android.graphics.Path()
            validPlannedPoints.forEachIndexed { index, point ->
                val px = (point.longitude + 180.0) / 360.0 * n * 256.0
                val py = (1.0 - Math.log(Math.tan(Math.toRadians(point.latitude)) + (1.0 / Math.cos(Math.toRadians(point.latitude)))) / Math.PI) / 2.0 * n * 256.0
                val dx = (px - xCenterWorld + (width / 2.0)).toFloat()
                val dy = (py - yCenterWorld + (height / 2.0)).toFloat()
                if (index == 0 || point.isSegmentStart) {
                    plannedPath.moveTo(dx, dy)
                } else {
                    plannedPath.lineTo(dx, dy)
                }
            }
            canvas.drawPath(plannedPath, plannedPaint)
        }

        if (validPoints.isNotEmpty() && !isShowingPlannedOnly) {
            val routeStrokeWidth = if (width >= 200) 6f else 5f
            val routePaint = Paint().apply {
                color = Color.RED
                strokeWidth = routeStrokeWidth
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                isAntiAlias = false
            }

            var currentPath = android.graphics.Path()
            var isPathEmpty = true

            for (i in validPoints.indices) {
                val point = validPoints[i]
                val px = (point.longitude + 180.0) / 360.0 * n * 256.0
                val py = (1.0 - Math.log(Math.tan(Math.toRadians(point.latitude)) + (1.0 / Math.cos(Math.toRadians(point.latitude)))) / Math.PI) / 2.0 * n * 256.0
                val dx = (px - xCenterWorld + (width / 2.0)).toFloat()
                val dy = (py - yCenterWorld + (height / 2.0)).toFloat()

                val isNewSegment = if (i == 0) {
                    true
                } else {
                    val prev = validPoints[i - 1]
                    val timeDiff = (point.timestamp - prev.timestamp).inWholeMilliseconds
                    point.isSegmentStart || timeDiff > PAUSE_GAP_MS
                }

                if (isNewSegment) {
                    if (!isPathEmpty) {
                        canvas.drawPath(currentPath, routePaint)
                    }
                    currentPath = android.graphics.Path()
                    currentPath.moveTo(dx, dy)
                    isPathEmpty = false
                } else {
                    currentPath.lineTo(dx, dy)
                }
            }
            if (!isPathEmpty) {
                canvas.drawPath(currentPath, routePaint)
            }
        }

        val firstTrackPoint = if (validPoints.isNotEmpty() && !isShowingPlannedOnly) validPoints.first() else validPlannedPoints?.firstOrNull()
        if (firstTrackPoint != null && (canOverview || validPoints.size >= 2)) {
            val spx = (firstTrackPoint.longitude + 180.0) / 360.0 * n * 256.0
            val spy = (1.0 - Math.log(Math.tan(Math.toRadians(firstTrackPoint.latitude)) + (1.0 / Math.cos(Math.toRadians(firstTrackPoint.latitude)))) / Math.PI) / 2.0 * n * 256.0
            val sx = (spx - xCenterWorld + (width / 2.0)).toFloat()
            val sy = (spy - yCenterWorld + (height / 2.0)).toFloat()
            val startOuterPaint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.FILL
                isAntiAlias = false
            }
            val startInnerPaint = Paint().apply {
                color = Color.rgb(0, 180, 0)
                style = Paint.Style.FILL
                isAntiAlias = false
            }
            canvas.drawCircle(sx, sy, 5f, startOuterPaint)
            canvas.drawCircle(sx, sy, 3f, startInnerPaint)
        }

        val currentPointWorldX = (currentPoint.longitude + 180.0) / 360.0 * n * 256.0
        val currentPointWorldY = (1.0 - Math.log(Math.tan(Math.toRadians(currentPoint.latitude)) + (1.0 / Math.cos(Math.toRadians(currentPoint.latitude)))) / Math.PI) / 2.0 * n * 256.0
        val cx = (currentPointWorldX - xCenterWorld + (width / 2.0)).toFloat()
        val cy = (currentPointWorldY - yCenterWorld + (height / 2.0)).toFloat()

        val locationPaint = Paint().apply {
            style = Paint.Style.FILL
            color = Color.GREEN
            isAntiAlias = false
        }

        if (isStopped) {
            canvas.drawCircle(cx, cy, 8f, locationPaint)
        } else {
            canvas.save()
            canvas.rotate(bearing, cx, cy)
            val trianglePath = android.graphics.Path().apply {
                moveTo(cx, cy - 13f)
                lineTo(cx + 8f, cy + 9f)
                lineTo(cx - 8f, cy + 9f)
                close()
            }
            canvas.drawPath(trianglePath, locationPaint)
            canvas.restore()
        }
        if (rotateHeadingUp) {
            canvas.restore()
        }
        bitmap
    }

    fun convertToPebblePixels(
        bitmap: Bitmap,
        isMonochrome: Boolean,
        zoom: Int,
        simplifyLevel: Int = 0
    ): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val totalPixels = width * height
        val pixels = IntArray(totalPixels)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val TYPE_BG = 0
        val TYPE_WATER = 1
        val TYPE_LOCAL_ROAD = 2
        val TYPE_HIGHWAY = 3
        val TYPE_ROUTE = 4
        val TYPE_ARROW = 5
        val TYPE_PLANNED = 6

        val types = ByteArray(totalPixels)

        for (i in 0 until totalPixels) {
            val color = pixels[i]
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)

            if (r > 170 && g < 90 && b < 90) {
                types[i] = TYPE_ROUTE.toByte()
                continue
            }
            if (g > 180 && r < 100 && b < 100) {
                types[i] = TYPE_ARROW.toByte()
                continue
            }
            if (r > 150 && g < 80 && b > 150 && Math.abs(r - b) < 60) {
                types[i] = TYPE_PLANNED.toByte()
                continue
            }
            val isHighway = (r > 240 && g in 180..235 && b < 160) ||
                            (r > 230 && g in 120..180 && b < 120) ||
                            (r > 240 && g in 190..230 && b < 170 && (r - b) > 60)
            if (isHighway) {
                types[i] = TYPE_HIGHWAY.toByte()
                continue
            }
            val isWater = (b >= 210 && g >= 200 && (b > r + 8 || (b >= r + 4 && g >= r + 2))) ||
                          (r in 170..225 && g in 210..245 && b in 220..252 && b > r + 6) ||
                          (b > 210 && g > 180 && r < 160 && b > r + 40)
            if (isWater) {
                types[i] = TYPE_WATER.toByte()
                continue
            }
            if (simplifyLevel < 2) {
                val isWhiteRoad = (r >= 251 && g >= 251 && b >= 246)
                val isTertiary = (r > 245 && g > 230 && b in 140..210 && (r - b) > 30)
                if (isWhiteRoad || isTertiary) {
                    types[i] = TYPE_LOCAL_ROAD.toByte()
                    continue
                }
            }
            types[i] = TYPE_BG.toByte()
        }

        val solidTypes = types.clone()
        fun isRoadType(t: Byte): Boolean {
            val v = t.toInt()
            return v == TYPE_LOCAL_ROAD || v == TYPE_HIGHWAY
        }

        if (simplifyLevel == 0) {
            for (y in 1 until height - 1) {
                val yOffset = y * width
                for (x in 1 until width - 1) {
                    val idx = yOffset + x
                    if (types[idx].toInt() == TYPE_BG) {
                        val isHorizGap = isRoadType(types[idx - 1]) && isRoadType(types[idx + 1])
                        val isVertGap = isRoadType(types[idx - width]) && isRoadType(types[idx + width])
                        if (isHorizGap || isVertGap) {
                            solidTypes[idx] = TYPE_LOCAL_ROAD.toByte()
                        }
                    }
                }
            }
        }

        val cleanedTypes = solidTypes.clone()
        val minRoadNeighbors = if (simplifyLevel >= 1) 2 else 1
        for (y in 1 until height - 1) {
            val yOffset = y * width
            for (x in 1 until width - 1) {
                val idx = yOffset + x
                val t = solidTypes[idx].toInt()

                if (t == TYPE_WATER) {
                    var waterNeighbors = 0
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            if (solidTypes[(y + dy) * width + (x + dx)].toInt() == TYPE_WATER) {
                                waterNeighbors++
                            }
                        }
                    }
                    if (waterNeighbors < 3) {
                        cleanedTypes[idx] = TYPE_BG.toByte()
                    }
                    continue
                }

                if (t == TYPE_LOCAL_ROAD || t == TYPE_HIGHWAY) {
                    var roadNeighbors = 0
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val neighborType = solidTypes[(y + dy) * width + (x + dx)].toInt()
                            if (neighborType == TYPE_LOCAL_ROAD || neighborType == TYPE_HIGHWAY || neighborType == TYPE_ROUTE || neighborType == TYPE_PLANNED) {
                                roadNeighbors++
                            }
                        }
                    }
                    val required = if (t == TYPE_LOCAL_ROAD) minRoadNeighbors else 1
                    if (roadNeighbors < required) {
                        cleanedTypes[idx] = TYPE_BG.toByte()
                    }
                }
            }
        }

        val dilatedTypes = cleanedTypes.clone()
        for (y in 1 until height - 1) {
            val yOffset = y * width
            for (x in 1 until width - 1) {
                val idx = yOffset + x
                val t = cleanedTypes[idx].toInt()
                if (t == TYPE_HIGHWAY) {
                    if (zoom in 13..16) {
                        for (dy in -1..1) {
                            val ny = y + dy
                            for (dx in -1..1) {
                                if (Math.abs(dy) + Math.abs(dx) == 1) {
                                    val nIdx = ny * width + (x + dx)
                                    if (dilatedTypes[nIdx].toInt() == TYPE_BG) {
                                        dilatedTypes[nIdx] = TYPE_HIGHWAY.toByte()
                                    }
                                }
                            }
                        }
                    }
                } else if (t == TYPE_LOCAL_ROAD && simplifyLevel == 0) {
                    if (zoom >= 17) {
                        for (dy in -1..1) {
                            val ny = y + dy
                            for (dx in -1..1) {
                                if (Math.abs(dy) + Math.abs(dx) == 1) {
                                    val nIdx = ny * width + (x + dx)
                                    if (dilatedTypes[nIdx].toInt() == TYPE_BG) {
                                        dilatedTypes[nIdx] = TYPE_LOCAL_ROAD.toByte()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val result = ByteArray(totalPixels)
        for (i in 0 until totalPixels) {
            val t = dilatedTypes[i].toInt()
            if (isMonochrome) {
                result[i] = when (t) {
                    TYPE_ROUTE, TYPE_PLANNED, TYPE_ARROW, TYPE_HIGHWAY, TYPE_LOCAL_ROAD -> 0b11000000.toByte()
                    else -> 0b11111111.toByte()
                }
            } else {
                result[i] = when (t) {
                    TYPE_ROUTE -> settings.mapRouteColor.pebbleColorByte
                    TYPE_PLANNED -> settings.mapPlannedColor.pebbleColorByte
                    TYPE_ARROW -> settings.mapLocationColor.pebbleColorByte
                    TYPE_HIGHWAY -> 0b11000000.toByte()
                    TYPE_LOCAL_ROAD -> 0b11010101.toByte()
                    TYPE_WATER -> 0b11011111.toByte()
                    else -> 0b11111111.toByte()
                }
            }
        }
        return result
    }

    fun encodeRLE(pixels: ByteArray, width: Int = 0, height: Int = 0): ByteArray {
        val result = mutableListOf<Byte>()
        if (pixels.isEmpty()) return byteArrayOf()

        if (width > 0 && height > 0) {
            result.add(0xFE.toByte())
            result.add(0xFD.toByte())
            result.add((width and 0xFF).toByte())
            result.add((height and 0xFF).toByte())

            for (y in 0 until height) {
                val rowOffset = y * width
                if (rowOffset >= pixels.size) break
                val rowEnd = minOf(rowOffset + width, pixels.size)

                var currentColor = pixels[rowOffset]
                var count = 0
                for (i in rowOffset until rowEnd) {
                    val pixel = pixels[i]
                    if (pixel == currentColor && count < 255) {
                        count++
                    } else {
                        result.add(count.toByte())
                        result.add(currentColor)
                        currentColor = pixel
                        count = 1
                    }
                }
                if (count > 0) {
                    result.add(count.toByte())
                    result.add(currentColor)
                }
            }
            return result.toByteArray()
        }

        var currentColor = pixels[0]
        var count = 0
        for (pixel in pixels) {
            if (pixel == currentColor && count < 255) {
                count++
            } else {
                result.add(count.toByte())
                result.add(currentColor)
                currentColor = pixel
                count = 1
            }
        }
        result.add(count.toByte())
        result.add(currentColor)

        return result.toByteArray()
    }

    internal data class MapViewport(
        val zoom: Int,
        val xCenterWorld: Double,
        val yCenterWorld: Double,
        val isOverviewActive: Boolean,
    )

    companion object {
        /**
         * 通常表示または全体表示（Overview）のズームレベルと中心ワールド座標を算出します。
         * 心拍バックフィル等による無効座標（0.0, 0.0）を除外し、海（インド洋等）へ飛ばないようにします。
         */
        internal fun computeMapViewport(
            activePoints: List<LocationPoint>,
            plannedCoursePoints: List<LocationPoint>?,
            currentPoint: LocationPoint,
            currentLoc: LocationPoint?,
            width: Int,
            height: Int,
            currentMapZoom: Int,
            isOverviewMode: Boolean,
            zoomOverride: Int? = null,
            rotateHeadingUp: Boolean = false,
            bearing: Float = 0f,
            panOffsetPixelsX: Double = 0.0,
            panOffsetPixelsY: Double = 0.0,
        ): MapViewport {
            val isOverview = isOverviewMode && zoomOverride == null
            val validActivePoints = activePoints.filter { it.hasValidGpsCoordinate() }
            val validPlannedPoints = plannedCoursePoints?.filter { it.hasValidGpsCoordinate() }?.takeIf { it.isNotEmpty() }
            val validCurrentLoc = currentLoc?.takeIf { it.hasValidGpsCoordinate() }

            val allOverviewPoints = if (isOverview) {
                val list = mutableListOf<LocationPoint>()
                if (validActivePoints.isNotEmpty()) list.addAll(validActivePoints)
                validCurrentLoc?.let { list.add(it) }

                if (!validPlannedPoints.isNullOrEmpty()) {
                    val normalZoom = currentMapZoom.coerceIn(11, 18)
                    val normalN = Math.pow(2.0, normalZoom.toDouble())
                    val centerX = (currentPoint.longitude + 180.0) / 360.0 * normalN * 256.0
                    val centerY = (1.0 - Math.log(Math.tan(Math.toRadians(currentPoint.latitude)) + (1.0 / Math.cos(Math.toRadians(currentPoint.latitude)))) / Math.PI) / 2.0 * normalN * 256.0
                    val halfW = width / 2.0
                    val halfH = height / 2.0
                    val rotRad = Math.toRadians(-bearing.toDouble())
                    val cosR = Math.cos(rotRad)
                    val sinR = Math.sin(rotRad)

                    val segments = mutableListOf<MutableList<LocationPoint>>()
                    for (pt in validPlannedPoints) {
                        if (segments.isEmpty() || pt.isSegmentStart) {
                            segments.add(mutableListOf(pt))
                        } else {
                            segments.last().add(pt)
                        }
                    }

                    for (seg in segments) {
                        val isVisibleInNormalMap = seg.any { pt ->
                            val px = (pt.longitude + 180.0) / 360.0 * normalN * 256.0
                            val py = (1.0 - Math.log(Math.tan(Math.toRadians(pt.latitude)) + (1.0 / Math.cos(Math.toRadians(pt.latitude)))) / Math.PI) / 2.0 * normalN * 256.0
                            val dx = px - centerX
                            val dy = py - centerY
                            val rx = if (rotateHeadingUp) dx * cosR - dy * sinR else dx
                            val ry = if (rotateHeadingUp) dx * sinR + dy * cosR else dy
                            Math.abs(rx) <= halfW && Math.abs(ry) <= halfH
                        }
                        if (isVisibleInNormalMap) {
                            list.addAll(seg)
                        }
                    }
                }
                list
            } else {
                emptyList()
            }

            var minLat = Double.MAX_VALUE
            var maxLat = -Double.MAX_VALUE
            var minLon = Double.MAX_VALUE
            var maxLon = -Double.MAX_VALUE
            for (p in allOverviewPoints) {
                if (p.latitude < minLat) minLat = p.latitude
                if (p.latitude > maxLat) maxLat = p.latitude
                if (p.longitude < minLon) minLon = p.longitude
                if (p.longitude > maxLon) maxLon = p.longitude
            }

            val canOverview = isOverview && allOverviewPoints.size >= 2 && (maxLat - minLat >= 0.0004 || maxLon - minLon >= 0.0004)

            return if (canOverview) {
                val minX0 = (minLon + 180.0) / 360.0 * 256.0
                val maxX0 = (maxLon + 180.0) / 360.0 * 256.0
                val minY0 = (1.0 - Math.log(Math.tan(Math.toRadians(maxLat)) + (1.0 / Math.cos(Math.toRadians(maxLat)))) / Math.PI) / 2.0 * 256.0
                val maxY0 = (1.0 - Math.log(Math.tan(Math.toRadians(minLat)) + (1.0 / Math.cos(Math.toRadians(minLat)))) / Math.PI) / 2.0 * 256.0

                val spanX0 = Math.max(0.00001, maxX0 - minX0)
                val spanY0 = Math.max(0.00001, maxY0 - minY0)

                val usableW = width * 0.80
                val usableH = height * 0.80

                val bearingRad = Math.toRadians(bearing.toDouble())
                val cosTheta = Math.abs(Math.cos(bearingRad))
                val sinTheta = Math.abs(Math.sin(bearingRad))

                var selectedZoom = 11
                for (z in 18 downTo 11) {
                    val scale = Math.pow(2.0, z.toDouble())
                    val wRot = if (rotateHeadingUp) scale * (spanX0 * cosTheta + spanY0 * sinTheta) else scale * spanX0
                    val hRot = if (rotateHeadingUp) scale * (spanX0 * sinTheta + spanY0 * cosTheta) else scale * spanY0
                    if (wRot <= usableW && hRot <= usableH) {
                        selectedZoom = z
                        break
                    }
                }

                val n = Math.pow(2.0, selectedZoom.toDouble())
                MapViewport(
                    zoom = selectedZoom,
                    xCenterWorld = ((minX0 + maxX0) / 2.0 * n) + panOffsetPixelsX,
                    yCenterWorld = ((minY0 + maxY0) / 2.0 * n) + panOffsetPixelsY,
                    isOverviewActive = true,
                )
            } else {
                val zoom = (zoomOverride ?: currentMapZoom).coerceIn(11, 18)
                val n = Math.pow(2.0, zoom.toDouble())
                val centerLat = currentPoint.latitude
                val centerLon = currentPoint.longitude
                val currentPointWorldX = (centerLon + 180.0) / 360.0 * n * 256.0
                val currentPointWorldY = (1.0 - Math.log(Math.tan(Math.toRadians(centerLat)) + (1.0 / Math.cos(Math.toRadians(centerLat)))) / Math.PI) / 2.0 * n * 256.0
                MapViewport(
                    zoom = zoom,
                    xCenterWorld = currentPointWorldX + panOffsetPixelsX,
                    yCenterWorld = currentPointWorldY + panOffsetPixelsY,
                    isOverviewActive = false,
                )
            }
        }
    }
}
