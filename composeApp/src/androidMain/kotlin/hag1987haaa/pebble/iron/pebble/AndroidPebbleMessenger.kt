package hag1987haaa.pebble.iron.pebble

import android.content.Context
import android.util.Log
import hag1987haaa.pebble.iron.KmpDependencies
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.tracker.MapPreviewResult
import hag1987haaa.pebble.iron.domain.tracker.PebbleMessenger
import hag1987haaa.pebble.iron.domain.tracker.RunStatistics
import hag1987haaa.pebble.iron.domain.tracker.RunStatus
import io.rebble.pebblekit2.client.DefaultPebbleSender
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.TransmissionResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Clock

class AndroidPebbleMessenger(
    private val context: Context,
    private val settings: AppSettings
) : PebbleMessenger {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val commandQueue = Channel<PebbleMessageRequest>(Channel.UNLIMITED)

    private val tileCache = PebbleMapTileCache(context)
    private val mapRenderer = PebbleMapRenderer(tileCache, settings)
    private val watchInfoResolver = PebbleWatchInfoResolver(context, settings)

    @Volatile private var nextStatsRequest: PebbleMessageRequest? = null
    @Volatile private var nextMidDataRequest: PebbleMessageRequest? = null
    @Volatile private var nextLowerDataRequest: PebbleMessageRequest? = null
    @Volatile private var nextGraphRequest: PebbleMessageRequest? = null

    private var cachedSender: DefaultPebbleSender? = null

    // ワークアウト中に使う固定リスト順序（計測中は変えない）
    private var sessionMidList: List<Int> = emptyList()
    private var sessionLowerList: List<Int> = emptyList()
    private var lastSessionActivityType: ActivityType? = null
    private var currentMidDataId: Int = -1
    private var currentLowerDataId: Int = -1
    private var currentGraphTypeId: Int = settings.lastGraphTypeId

    // マップ表示・操作状態
    override var isMapActive: Boolean = false
    private var isMapTransferring: Boolean = false
    private var isTransmittingChunks: Boolean = false
    private var currentMapZoom: Int = 16
    private var panOffsetPixelsX: Double = 0.0
    private var panOffsetPixelsY: Double = 0.0
    @Volatile private var isOverviewMode: Boolean = false
    private var mapAutoCloseJob: Job? = null
    private var mapSendJob: Job? = null
    private var mapDebounceJob: Job? = null
    private var hasPendingMapRefresh: Boolean = false
    private var lastMapPoints: List<LocationPoint>? = null
    private var lastMapWidth: Int = 144
    private var lastMapHeight: Int = 128
    @Volatile private var plannedCoursePoints: List<LocationPoint>? = null

    companion object {
        private const val SEND_TIMEOUT_MS = 2500L
    }

    init {
        if (settings.pebblePlatform.isNullOrEmpty() ||
            settings.pebblePlatform?.startsWith("Pebble Watch") == true ||
            settings.pebblePlatform == "Unknown Pebble"
        ) {
            requestWatchInfo()
        }
        scope.launch {
            while (isActive) {
                try {
                    if (isTransmittingChunks) {
                        delay(100)
                        continue
                    }
                    var handledAnything = false
                    commandQueue.tryReceive().getOrNull()?.let { cmd ->
                        processRequest(cmd)
                        delay(150)
                        handledAnything = true
                    }
                    nextStatsRequest?.let { stats ->
                        nextStatsRequest = null
                        processRequest(stats)
                        delay(100)
                        handledAnything = true
                    }
                    nextMidDataRequest?.let { mid ->
                        nextMidDataRequest = null
                        processRequest(mid)
                        delay(100)
                        handledAnything = true
                    }
                    nextLowerDataRequest?.let { lower ->
                        nextLowerDataRequest = null
                        processRequest(lower)
                        delay(100)
                        handledAnything = true
                    }
                    nextGraphRequest?.let { graph ->
                        nextGraphRequest = null
                        processRequest(graph)
                        delay(150)
                        handledAnything = true
                    }
                    if (!handledAnything) delay(50)
                } catch (e: Exception) {
                    delay(500)
                }
            }
        }
    }

    private fun getSender(): DefaultPebbleSender =
        cachedSender ?: DefaultPebbleSender(context).also { cachedSender = it }

    private suspend fun processRequest(request: PebbleMessageRequest) {
        val targets = PebbleCommandService.lastConnectedWatch?.let { listOf(it) }
        if (request.retryCount > 0) {
            for (i in 0 until request.retryCount) {
                if (sendAttempt(request.tag, request.dictionary, targets)) return
                delay((i + 1) * 800L)
            }
        } else {
            sendAttempt(request.tag, request.dictionary, targets)
        }
    }

    private suspend fun sendAttempt(
        tag: String,
        dict: Map<UInt, PebbleDictionaryItem>,
        targets: List<WatchIdentifier>?
    ): Boolean {
        return try {
            withTimeout(SEND_TIMEOUT_MS) {
                val results = getSender().sendDataToPebble(PebbleProtocolKeys.WATCHAPP_UUID, dict, targets)
                val success = results?.all { it.value == TransmissionResult.Success } ?: false
                if (success && results != null && results.isNotEmpty()) {
                    PebbleCommandService.lastConnectedWatch = results.keys.first()
                }
                if (success) {
                    Log.d("PebbleMessenger", "Send Success: [$tag]")
                } else {
                    Log.e("PebbleMessenger", "Send Failed: [$tag] Targets=$targets, Results=$results")
                }
                success
            }
        } catch (e: Exception) {
            Log.e("PebbleMessenger", "Send Error: [$tag] ${e.message}")
            cachedSender = null
            false
        }
    }

    @Volatile private var lastSentCockpitData: String? = null

    override fun sendStatistics(stats: RunStatistics) {
        if (isMapTransferring) return
        ensureSessionInitialized(stats.status, settings, stats.activityType)

        val dict = mutableMapOf<UInt, PebbleDictionaryItem>(
            PebbleProtocolKeys.KEY_CMD to PebbleDictionaryItem.Int32(1),
            PebbleProtocolKeys.KEY_TIME to PebbleDictionaryItem.Text(stats.formattedTime),
            PebbleProtocolKeys.KEY_DISTANCE to PebbleDictionaryItem.Text(
                PebbleMetricsFormatter.formatDistance(stats.totalDistanceMeters, settings.isMetric)
            ),
            PebbleProtocolKeys.KEY_PACE to PebbleDictionaryItem.Text(
                PebbleMetricsFormatter.formatPace(stats.totalDistanceMeters, stats.totalSeconds, settings.isMetric)
            ),
            PebbleProtocolKeys.KEY_STATE to PebbleDictionaryItem.Int32(
                PebbleMetricsFormatter.mapToPebbleState(stats.status)
            ),
            PebbleProtocolKeys.KEY_HR to PebbleDictionaryItem.Text(stats.currentHeartRate?.toString() ?: "--"),
            PebbleProtocolKeys.KEY_STEPS to PebbleDictionaryItem.Int32(stats.steps),
            PebbleProtocolKeys.KEY_ACTIVITY_TYPE to PebbleDictionaryItem.Int32(
                WorkoutTypeRegistry.getDefinition(stats.activityType).id
            ),
            PebbleProtocolKeys.KEY_MID_ID to PebbleDictionaryItem.Int32(currentMidDataId),
            PebbleProtocolKeys.KEY_LOWER_ID to PebbleDictionaryItem.Int32(currentLowerDataId)
        )
        val cockpitData = PebbleMetricsFormatter.generateCockpitDataString(stats, settings)
        if (cockpitData != lastSentCockpitData) {
            dict[PebbleProtocolKeys.KEY_COCKPIT_DATA] = PebbleDictionaryItem.Text(cockpitData)
            lastSentCockpitData = cockpitData
        }
        nextStatsRequest = PebbleMessageRequest("STATS", dict)
        sendMidData(stats)
        sendLowerData(stats)
    }

    private fun ensureSessionInitialized(status: RunStatus, settings: AppSettings, activityType: ActivityType) {
        val enabledMid = settings.getMidTypes(activityType)
        val enabledLower = settings.getLowerTypes(activityType)
        val activityChanged = (lastSessionActivityType != activityType)
        if (activityChanged) {
            lastSessionActivityType = activityType
        }

        if (enabledMid.isNotEmpty()) {
            if (activityChanged || sessionMidList.isEmpty() || sessionMidList != enabledMid) {
                sessionMidList = enabledMid
                currentMidDataId = if (settings.lastMidId in enabledMid) settings.lastMidId else enabledMid.first()
                Log.d("PebbleMessenger", "Session Mid initialized for $activityType. List=$sessionMidList, currentId=$currentMidDataId")
            }
        }

        if (enabledLower.isNotEmpty()) {
            if (activityChanged || sessionLowerList.isEmpty() || sessionLowerList != enabledLower) {
                sessionLowerList = enabledLower
                currentLowerDataId = if (settings.lastLowerId in enabledLower) settings.lastLowerId else enabledLower.first()
                Log.d("PebbleMessenger", "Session Lower initialized for $activityType. List=$sessionLowerList, currentId=$currentLowerDataId")
            }
        }

        if (status == RunStatus.ACTIVE && currentMidDataId == 99) {
            currentMidDataId = if (settings.lastMidId in sessionMidList) settings.lastMidId else sessionMidList.firstOrNull() ?: 0
        }

        if (currentLowerDataId >= 100) {
            currentGraphTypeId = currentLowerDataId - 100
            settings.lastGraphTypeId = currentGraphTypeId
        } else if (currentGraphTypeId == -1) {
            currentGraphTypeId = settings.lastGraphTypeId
            if (currentGraphTypeId !in settings.enabledGraphTypes) {
                currentGraphTypeId = settings.enabledGraphTypes.firstOrNull() ?: -1
            }
        }
    }

    private fun sendMidData(stats: RunStatistics) {
        if (isMapTransferring || sessionMidList.isEmpty()) return
        val pages = sessionMidList.mapNotNull { PebbleMetricsFormatter.generateMidPageString(it, stats, settings) }
        if (pages.isEmpty()) return

        val finalPages = if (stats.status == RunStatus.PAUSED) {
            val cockpitPage = PebbleMetricsFormatter.generateMidPageString(99, stats, settings)
            if (cockpitPage != null) listOf(cockpitPage) + pages.filter { !it.contains(",DETAIL,") } else pages
        } else {
            pages
        }

        val midDataString = finalPages.joinToString("|")
        Log.d("PebbleMessenger", "Sending Mid Data: currentID=$currentMidDataId, count=${finalPages.size}")
        nextMidDataRequest = PebbleMessageRequest(
            "MID_DATA",
            mapOf(PebbleProtocolKeys.KEY_MID_DATA to PebbleDictionaryItem.Text(midDataString))
        )
    }

    private fun sendLowerData(stats: RunStatistics) {
        if (isMapTransferring || sessionLowerList.isEmpty()) return
        val pages = sessionLowerList.mapNotNull { PebbleMetricsFormatter.generateLowerPageString(it, stats, settings) }
        if (pages.isEmpty()) return

        val lowerDataString = pages.joinToString("|")
        Log.d("PebbleMessenger", "Sending Lower Data: currentID=$currentLowerDataId, count=${pages.size}")
        nextLowerDataRequest = PebbleMessageRequest(
            "LOWER_DATA",
            mapOf(PebbleProtocolKeys.KEY_LOWER_DATA to PebbleDictionaryItem.Text(lowerDataString))
        )
    }

    override fun rotateMidData(stats: RunStatistics) {
        if (sessionMidList.isEmpty()) return
        val currentIdx = sessionMidList.indexOf(currentMidDataId).coerceAtLeast(0)
        currentMidDataId = sessionMidList[(currentIdx + 1) % sessionMidList.size]
        sendMidData(stats)
    }

    override fun rotateGraphType(stats: RunStatistics) {
        val enabled = settings.enabledGraphTypes
        if (enabled.isEmpty()) return
        val currentIdx = enabled.indexOf(currentGraphTypeId).coerceAtLeast(0)
        val nextId = enabled[(currentIdx + 1) % enabled.size]
        currentGraphTypeId = nextId
        settings.lastGraphTypeId = nextId
        settings.save()
        sendGraphData(stats)
    }

    override fun sendGraphData(stats: RunStatistics) {
        scope.launch {
            ensureSessionInitialized(stats.status, settings, stats.activityType)
            if (currentLowerDataId < 100 && currentLowerDataId != -1) return@launch

            val targetId = if (currentLowerDataId >= 100) {
                val gId = currentLowerDataId - 100
                currentGraphTypeId = gId
                settings.lastGraphTypeId = gId
                gId
            } else {
                val enabled = settings.enabledGraphTypes
                if (enabled.isEmpty()) return@launch
                when {
                    currentGraphTypeId in enabled -> currentGraphTypeId
                    settings.lastGraphTypeId in enabled -> settings.lastGraphTypeId.also { currentGraphTypeId = it }
                    else -> enabled[0].also { currentGraphTypeId = it }
                }
            }

            val unifiedGraph = GraphDataGenerator.generateUnifiedGraph(stats, targetId, settings)
            nextGraphRequest = PebbleMessageRequest(
                "GRAPH",
                mapOf(PebbleProtocolKeys.KEY_GRAPH_DATA to PebbleDictionaryItem.Text(unifiedGraph))
            )
        }
    }

    override fun sendState(status: RunStatus, stats: RunStatistics) {
        if (mapSendJob?.isActive == true) {
            Log.d("PebbleMessenger", "sendState: Cancelling in-flight map transmission in favor of state transition ($status)")
            mapSendJob?.cancel()
            isTransmittingChunks = false
            isMapTransferring = false
        }

        nextStatsRequest = null
        nextMidDataRequest = null
        nextLowerDataRequest = null
        nextGraphRequest = null

        if (status == RunStatus.ACTIVE || status == RunStatus.READY || status == RunStatus.PREPARING || status == RunStatus.IDLE) {
            sessionMidList = emptyList()
            sessionLowerList = emptyList()
            if (status != RunStatus.IDLE) {
                ensureSessionInitialized(status, settings, stats.activityType)
            }
        }

        val dict = mutableMapOf<UInt, PebbleDictionaryItem>(
            PebbleProtocolKeys.KEY_CMD to PebbleDictionaryItem.Int32(1),
            PebbleProtocolKeys.KEY_STATE to PebbleDictionaryItem.Int32(PebbleMetricsFormatter.mapToPebbleState(status)),
            PebbleProtocolKeys.KEY_ACTIVITY_TYPE to PebbleDictionaryItem.Int32(
                WorkoutTypeRegistry.getDefinition(stats.activityType).id
            ),
            PebbleProtocolKeys.KEY_COMPANION_TYPE to PebbleDictionaryItem.Int32(1)
        )

        if (status == RunStatus.IDLE || status == RunStatus.PREPARING) {
            val emptyGraph = GraphDataGenerator.generateUnifiedGraph(stats, currentGraphTypeId.coerceAtLeast(0), settings)
            dict[PebbleProtocolKeys.KEY_GRAPH_DATA] = PebbleDictionaryItem.Text(emptyGraph)
        }

        if (sessionMidList.isNotEmpty()) {
            val pages = sessionMidList.mapNotNull { PebbleMetricsFormatter.generateMidPageString(it, stats, settings) }
            if (pages.isNotEmpty()) {
                val finalPages = if (status == RunStatus.PAUSED) {
                    val cockpitPage = PebbleMetricsFormatter.generateMidPageString(99, stats, settings)
                    if (cockpitPage != null) listOf(cockpitPage) + pages.filter { !it.contains(",DETAIL,") } else pages
                } else {
                    pages
                }
                dict[PebbleProtocolKeys.KEY_MID_DATA] = PebbleDictionaryItem.Text(finalPages.joinToString("|"))
                dict[PebbleProtocolKeys.KEY_MID_ID] = PebbleDictionaryItem.Int32(currentMidDataId)
            }
        }

        if (sessionLowerList.isNotEmpty()) {
            val lowerPages = sessionLowerList.mapNotNull { PebbleMetricsFormatter.generateLowerPageString(it, stats, settings) }
            if (lowerPages.isNotEmpty()) {
                dict[PebbleProtocolKeys.KEY_LOWER_DATA] = PebbleDictionaryItem.Text(lowerPages.joinToString("|"))
                dict[PebbleProtocolKeys.KEY_LOWER_ID] = PebbleDictionaryItem.Int32(currentLowerDataId)
            }
        }

        val cockpitData = PebbleMetricsFormatter.generateCockpitDataString(stats, settings)
        dict[PebbleProtocolKeys.KEY_COCKPIT_DATA] = PebbleDictionaryItem.Text(cockpitData)
        lastSentCockpitData = cockpitData

        commandQueue.trySend(PebbleMessageRequest("STATE_CHANGE_WITH_DATA", dict, retryCount = 5))
    }

    override fun sendFullSync(stats: RunStatistics) {
        ensureSessionInitialized(stats.status, settings, stats.activityType)
        val dict = mapOf(
            PebbleProtocolKeys.KEY_CMD to PebbleDictionaryItem.Int32(5),
            PebbleProtocolKeys.KEY_TIME to PebbleDictionaryItem.Text(stats.formattedTime),
            PebbleProtocolKeys.KEY_DISTANCE to PebbleDictionaryItem.Text(
                PebbleMetricsFormatter.formatDistance(stats.totalDistanceMeters, settings.isMetric)
            ),
            PebbleProtocolKeys.KEY_PACE to PebbleDictionaryItem.Text(
                PebbleMetricsFormatter.formatPace(stats.totalDistanceMeters, stats.totalSeconds, settings.isMetric)
            ),
            PebbleProtocolKeys.KEY_STATE to PebbleDictionaryItem.Int32(
                PebbleMetricsFormatter.mapToPebbleState(stats.status)
            ),
            PebbleProtocolKeys.KEY_HR to PebbleDictionaryItem.Text(stats.currentHeartRate?.toString() ?: "--"),
            PebbleProtocolKeys.KEY_STEPS to PebbleDictionaryItem.Int32(stats.steps),
            PebbleProtocolKeys.KEY_ACTIVITY_TYPE to PebbleDictionaryItem.Int32(
                WorkoutTypeRegistry.findByActivityType(stats.activityType)?.id ?: stats.activityType.ordinal
            ),
            PebbleProtocolKeys.KEY_HR_INTERVAL to PebbleDictionaryItem.UInt32(settings.hrSamplingInterval.toUInt()),
            PebbleProtocolKeys.KEY_COMPANION_TYPE to PebbleDictionaryItem.Int32(1),
            PebbleProtocolKeys.KEY_COCKPIT_DATA to PebbleDictionaryItem.Text(
                PebbleMetricsFormatter.generateCockpitDataString(stats, settings).also { lastSentCockpitData = it }
            )
        )
        commandQueue.trySend(PebbleMessageRequest("SYNC", dict, retryCount = 3))
        sendGraphData(stats)

        val orderedDefs = settings.getOrderedEnabledActivityTypes().map { WorkoutTypeRegistry.getDefinition(it) }
        sendActivitiesData(WorkoutTypeRegistry.toPebbleProtocolString(orderedDefs))

        val courses = settings.savedGpxCourses
        if (courses.isNotEmpty()) {
            sendCoursesData(courses.joinToString("|") { "${if (it.isEnabled) 1 else 0},${it.name}" })
        }
    }

    override fun sendTouchConfig(enabled: Boolean) {
        commandQueue.trySend(
            PebbleMessageRequest(
                "TOUCH_CONFIG",
                mapOf(PebbleProtocolKeys.KEY_TOUCH_ENABLE to PebbleDictionaryItem.Int32(if (enabled) 1 else 0)),
                retryCount = 5
            )
        )
    }

    override fun sendNotification(type: Int) {
        sendNotification(type, null)
    }

    override fun sendNotification(type: Int, message: String?) {
        val cmdId = when (type) {
            0 -> 10
            1 -> 11
            else -> type
        }
        val payload = buildMap<UInt, PebbleDictionaryItem> {
            put(PebbleProtocolKeys.KEY_CMD, PebbleDictionaryItem.Int32(cmdId))
            if (!message.isNullOrEmpty()) {
                put(PebbleProtocolKeys.KEY_ALERT_MSG, PebbleDictionaryItem.Text(message))
            }
        }
        commandQueue.trySend(PebbleMessageRequest("NOTIFICATION", payload))
    }

    override fun sendAlert(message: String) {
        // CMD 10 = long vibration; the watch shows KEY_ALERT_MSG as a banner.
        commandQueue.trySend(
            PebbleMessageRequest(
                "ALERT",
                mapOf(
                    PebbleProtocolKeys.KEY_CMD to PebbleDictionaryItem.Int32(10),
                    PebbleProtocolKeys.KEY_ALERT_MSG to PebbleDictionaryItem.Text(message),
                ),
                retryCount = 3,
            )
        )
    }

    override fun sendBanner(message: String) {
        commandQueue.trySend(
            PebbleMessageRequest(
                "BANNER",
                mapOf(
                    PebbleProtocolKeys.KEY_ALERT_MSG to PebbleDictionaryItem.Text(message),
                ),
                retryCount = 1,
            )
        )
    }

    override fun sendLowerData(lowerDataString: String) {
        commandQueue.trySend(
            PebbleMessageRequest("LOWER_DATA", mapOf(PebbleProtocolKeys.KEY_LOWER_DATA to PebbleDictionaryItem.Text(lowerDataString)))
        )
    }

    override fun sendMidId(id: Int) {
        commandQueue.trySend(
            PebbleMessageRequest("MID_ID", mapOf(PebbleProtocolKeys.KEY_MID_ID to PebbleDictionaryItem.Int32(id)))
        )
    }

    override fun sendLowerId(id: Int) {
        commandQueue.trySend(
            PebbleMessageRequest("LOWER_ID", mapOf(PebbleProtocolKeys.KEY_LOWER_ID to PebbleDictionaryItem.Int32(id)))
        )
    }

    override fun sendMapState(isActive: Boolean) {
        isMapActive = isActive
        if (!isActive) {
            cancelMapJobsAndResetPan()
        } else {
            resetAutoCloseTimer()
        }
        commandQueue.trySend(
            PebbleMessageRequest("MAP_STATE", mapOf(PebbleProtocolKeys.KEY_MAP_STATE to PebbleDictionaryItem.Int32(if (isActive) 1 else 0)))
        )
    }

    override fun sendMapChunk(data: ByteArray, chunkIdx: Int, totalChunks: Int) {
        val dict = mapOf(
            PebbleProtocolKeys.KEY_MAP_DATA to PebbleDictionaryItem.Bytes(data),
            PebbleProtocolKeys.KEY_MAP_CHUNK_IDX to PebbleDictionaryItem.Int32(chunkIdx),
            PebbleProtocolKeys.KEY_MAP_TOTAL_CHUNKS to PebbleDictionaryItem.Int32(totalChunks)
        )
        commandQueue.trySend(PebbleMessageRequest("MAP_CHUNK", dict))
    }

    override fun sendCoursesData(coursesDataString: String) {
        commandQueue.trySend(
            PebbleMessageRequest("COURSES_DATA", mapOf(PebbleProtocolKeys.KEY_COURSES_DATA to PebbleDictionaryItem.Text(coursesDataString)))
        )
    }

    override fun sendActivitiesData(activitiesDataString: String) {
        commandQueue.trySend(
            PebbleMessageRequest("ACTIVITIES_DATA", mapOf(PebbleProtocolKeys.KEY_ACTIVITIES_DATA to PebbleDictionaryItem.Text(activitiesDataString)))
        )
    }

    override fun setPlannedCourse(points: List<LocationPoint>?) {
        plannedCoursePoints = points
        Log.d("PebbleMessenger", "setPlannedCourse updated: ${points?.size ?: 0} points")
    }

    override suspend fun getMapPreviewRgba(
        points: List<LocationPoint>,
        width: Int,
        height: Int,
        isMonochrome: Boolean,
        zoom: Int?
    ): IntArray? = getMapPreviewInfo(points, width, height, isMonochrome, zoom)?.rgba

    override suspend fun getMapPreviewInfo(
        points: List<LocationPoint>,
        width: Int,
        height: Int,
        isMonochrome: Boolean,
        zoom: Int?
    ): MapPreviewResult? = mapRenderer.getMapPreviewInfo(
        points = points,
        plannedCoursePoints = plannedCoursePoints,
        width = width,
        height = height,
        isMonochrome = isMonochrome,
        zoom = zoom ?: currentMapZoom,
        isOverviewMode = isOverviewMode,
        panOffsetPixelsX = panOffsetPixelsX,
        panOffsetPixelsY = panOffsetPixelsY
    )

    override fun sendMap(points: List<LocationPoint>, width: Int, height: Int, zoom: Int?) {
        if (zoom != null) {
            currentMapZoom = zoom.coerceIn(11, 18)
        }
        val (nativeW, nativeH) = mapRenderer.getNativeMapDimensions()
        val targetW = if (width in 100..300) width else nativeW
        val targetH = if (height in 100..250 && height != 168) height else nativeH
        lastMapPoints = points
        lastMapWidth = targetW
        lastMapHeight = targetH

        if (isTransmittingChunks) {
            hasPendingMapRefresh = true
            return
        }

        mapSendJob?.cancel()
        mapSendJob = scope.launch {
            isMapTransferring = true
            try {
                val activePoints = resolveMapActivePoints(points)
                val rleData = mapRenderer.generateMapRleBytes(
                    activePoints = activePoints,
                    plannedCoursePoints = plannedCoursePoints,
                    width = targetW,
                    height = targetH,
                    zoom = currentMapZoom,
                    isOverviewMode = isOverviewMode,
                    panOffsetPixelsX = panOffsetPixelsX,
                    panOffsetPixelsY = panOffsetPixelsY
                )
                val totalSize = rleData.size
                if (mapSendJob?.isActive != true) return@launch

                var waitCount = 0
                while ((!commandQueue.isEmpty || nextStatsRequest != null || nextMidDataRequest != null) && waitCount < 20) {
                    delay(100)
                    waitCount++
                }
                if (mapSendJob?.isActive != true) return@launch

                isTransmittingChunks = true
                val chunkSize = 500
                val totalChunks = (totalSize + chunkSize - 1) / chunkSize
                val targets = PebbleCommandService.lastConnectedWatch?.let { listOf(it) }

                var allChunksSucceeded = true
                for (i in 0 until totalChunks) {
                    if (mapSendJob?.isActive != true) return@launch
                    val start = i * chunkSize
                    val end = minOf(start + chunkSize, totalSize)
                    val chunk = rleData.sliceArray(start until end)
                    val dict = mapOf(
                        PebbleProtocolKeys.KEY_MAP_DATA to PebbleDictionaryItem.Bytes(chunk),
                        PebbleProtocolKeys.KEY_MAP_CHUNK_IDX to PebbleDictionaryItem.Int32(i),
                        PebbleProtocolKeys.KEY_MAP_TOTAL_CHUNKS to PebbleDictionaryItem.Int32(totalChunks)
                    )
                    var chunkSuccess = false
                    for (retry in 0..2) {
                        if (mapSendJob?.isActive != true) return@launch
                        chunkSuccess = sendAttempt("MAP_CHUNK", dict, targets)
                        if (chunkSuccess) break
                        delay(150)
                    }
                    if (!chunkSuccess) {
                        allChunksSucceeded = false
                        break
                    }
                    delay(30)
                }

                if (allChunksSucceeded && mapSendJob?.isActive == true) {
                    sendAttempt("MAP_STATE", mapOf(PebbleProtocolKeys.KEY_MAP_STATE to PebbleDictionaryItem.Int32(1)), targets)
                    isMapActive = true
                    delay(50)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("PebbleMessenger", "sendMap: Error during transmission: ${e.message}")
            } finally {
                isTransmittingChunks = false
                isMapTransferring = false
                nextStatsRequest?.let { commandQueue.trySend(it) }
                nextMidDataRequest?.let { commandQueue.trySend(it) }
                nextLowerDataRequest?.let { commandQueue.trySend(it) }

                if (hasPendingMapRefresh && isMapActive) {
                    hasPendingMapRefresh = false
                    executeMapRefresh()
                } else if (isMapActive) {
                    resetAutoCloseTimer()
                }
            }
        }
    }

    private fun resolveMapActivePoints(points: List<LocationPoint>): List<LocationPoint> {
        if (points.isNotEmpty()) return points
        val planned = plannedCoursePoints
        if (!planned.isNullOrEmpty()) return planned
        val currentLoc = KmpDependencies.trackerEngine.statistics.value.currentLocation
        if (currentLoc != null) return listOf(currentLoc)
        val now = Clock.System.now()
        return listOf(
            LocationPoint(35.6812, 139.7671, timestamp = now),
            LocationPoint(35.6812, 139.7701, timestamp = now),
            LocationPoint(35.6782, 139.7701, timestamp = now),
            LocationPoint(35.6782, 139.7671, timestamp = now),
            LocationPoint(35.6812, 139.7671, timestamp = now)
        )
    }

    override fun setCurrentMidId(id: Int) {
        currentMidDataId = id
        settings.lastMidId = id
        settings.save()
    }

    override fun setCurrentLowerId(id: Int) {
        currentLowerDataId = id
        settings.lastLowerId = id
        settings.save()
        if (id >= 100) {
            val graphType = id - 100
            currentGraphTypeId = graphType
            settings.lastGraphTypeId = graphType
            sendGraphData(KmpDependencies.trackerEngine.statistics.value)
        }
    }

    override fun openMap() {
        isMapActive = true
        isOverviewMode = false
        panOffsetPixelsX = 0.0
        panOffsetPixelsY = 0.0
        val currentActivity = KmpDependencies.trackerEngine.statistics.value.activityType
        currentMapZoom = settings.getMapZoomForActivity(currentActivity)
        resetAutoCloseTimer()
        scheduleMapRefresh(0L)
    }

    override fun setMapState(isActive: Boolean) {
        isMapActive = isActive
        if (!isActive) {
            isOverviewMode = false
            cancelMapJobsAndResetPan()
        } else {
            resetAutoCloseTimer()
        }
    }

    private fun cancelMapJobsAndResetPan() {
        mapAutoCloseJob?.cancel()
        mapAutoCloseJob = null
        mapDebounceJob?.cancel()
        mapDebounceJob = null
        mapSendJob?.cancel()
        mapSendJob = null
        isTransmittingChunks = false
        hasPendingMapRefresh = false
        panOffsetPixelsX = 0.0
        panOffsetPixelsY = 0.0
    }

    override fun zoomInMap() {
        isOverviewMode = false
        if (currentMapZoom < 18) {
            currentMapZoom++
            resetAutoCloseTimer()
            scheduleMapRefresh(0L)
        }
    }

    override fun zoomOutMap() {
        isOverviewMode = false
        if (currentMapZoom > 11) {
            currentMapZoom--
            resetAutoCloseTimer()
            scheduleMapRefresh(0L)
        }
    }

    override fun setMapZoom(zoom: Int) {
        currentMapZoom = zoom.coerceIn(11, 18)
    }

    override fun panMap(dx: Int, dy: Int) {
        panOffsetPixelsX -= dx.toDouble()
        panOffsetPixelsY -= dy.toDouble()
        resetAutoCloseTimer()
        scheduleMapRefresh(0L)
    }

    override fun recenterMap() {
        panOffsetPixelsX = 0.0
        panOffsetPixelsY = 0.0
        resetAutoCloseTimer()
        scheduleMapRefresh(0L)
    }

    override fun resetAndToggleMapOrientation() {
        panOffsetPixelsX = 0.0
        panOffsetPixelsY = 0.0
        isOverviewMode = !isOverviewMode
        val currentActivity = KmpDependencies.trackerEngine.statistics.value.activityType
        if (!isOverviewMode) {
            currentMapZoom = settings.getMapZoomForActivity(currentActivity)
        }
        resetAutoCloseTimer()
        scheduleMapRefresh(0L)
    }

    override fun resetMapAutoCloseTimer() {
        resetAutoCloseTimer()
    }

    private fun resetAutoCloseTimer() {
        mapAutoCloseJob?.cancel()
        val timeoutSec = settings.mapAutoCloseTimeoutSeconds
        if (timeoutSec > 0 && isMapActive && !isMapTransferring) {
            mapAutoCloseJob = scope.launch {
                delay(timeoutSec * 1000L)
                if (isMapActive && !isMapTransferring) {
                    sendMapState(false)
                }
            }
        }
    }

    private fun scheduleMapRefresh(delayMs: Long = 0L) {
        if (!isMapActive) return
        if (isTransmittingChunks) {
            hasPendingMapRefresh = true
            return
        }
        mapDebounceJob?.cancel()
        if (delayMs <= 0L) {
            executeMapRefresh()
        } else {
            mapDebounceJob = scope.launch {
                delay(delayMs)
                executeMapRefresh()
            }
        }
    }

    override fun clearMapCache() {
        lastMapPoints = null
        panOffsetPixelsX = 0.0
        panOffsetPixelsY = 0.0
        tileCache.clearRamCache()
    }

    override fun isCourseCached(points: List<LocationPoint>): Boolean = tileCache.isCourseCached(points)

    override suspend fun prefetchTilesForCourse(
        points: List<LocationPoint>,
        onProgress: ((downloaded: Int, total: Int) -> Unit)?
    ): Int = tileCache.prefetchTilesForCourse(points, onProgress)

    override fun getMapTileCacheSizeBytes(): Long = tileCache.getCacheSizeBytes()

    override fun clearDiskTileCache() = tileCache.clearDiskCache()

    private fun executeMapRefresh() {
        val stats = KmpDependencies.trackerEngine.statistics.value
        val curLoc = stats.currentLocation
        val points = when {
            stats.route.isNotEmpty() -> stats.route
            curLoc != null -> listOf(curLoc)
            !lastMapPoints.isNullOrEmpty() -> lastMapPoints!!
            !plannedCoursePoints.isNullOrEmpty() -> plannedCoursePoints!!
            else -> emptyList()
        }
        sendMap(points, lastMapWidth, lastMapHeight)
    }

    override fun launchWatchApp() {
        scope.launch {
            val targets = PebbleCommandService.lastConnectedWatch?.let { listOf(it) } ?: emptyList()
            try { getSender().startAppOnTheWatch(PebbleProtocolKeys.WATCHAPP_UUID, targets) } catch (_: Exception) {}
        }
    }

    override fun requestWatchInfo() {
        scope.launch {
            watchInfoResolver.resolveAndSaveWatchInfo()
        }
    }

    private data class PebbleMessageRequest(
        val tag: String,
        val dictionary: Map<UInt, PebbleDictionaryItem>,
        val retryCount: Int = 0
    )
}
