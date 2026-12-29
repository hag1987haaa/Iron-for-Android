package hag1987haaa.pebble.iron.domain.tracker

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import hag1987haaa.pebble.iron.domain.location.LocationTracker
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.CalorieProfile
import hag1987haaa.pebble.iron.domain.model.LocationPoint
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.repository.RunRepository
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.ble.BleHeartRateManager
import hag1987haaa.pebble.iron.domain.ble.BleCscManager
import hag1987haaa.pebble.iron.domain.ble.BlePowerManager
import hag1987haaa.pebble.iron.domain.weather.WeatherFetcher
import hag1987haaa.pebble.iron.util.LocationUtils
import hag1987haaa.pebble.iron.util.HealthUtils
import hag1987haaa.pebble.iron.util.SkiRunAnalyzer
import hag1987haaa.pebble.iron.util.SkiSessionSummary
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

data class RunStatistics(
    val activityType: ActivityType = ActivityType.RUNNING,
    val name: String? = null,
    val startTime: Instant? = null,
    val totalDistanceMeters: Double = 0.0,
    val totalSeconds: Long = 0,
    val currentPaceSecondsPerKm: Double = 0.0,
    val calories: Double = 0.0,
    val steps: Int = 0,
    val currentHeartRate: Int? = null,
    val heartRates: List<Int> = emptyList(),
    val currentCadence: Int? = null,
    val cadences: List<Int> = emptyList(),
    val isBleCscActive: Boolean = false,
    val currentPower: Int? = null,
    val powers: List<Int> = emptyList(),
    val isBlePowerActive: Boolean = false,
    val currentSensorSpeedKmh: Double? = null,
    val totalElevationGain: Double = 0.0,
    val route: List<LocationPoint> = emptyList(),
    val currentLocation: LocationPoint? = null,
    val hasGpsFix: Boolean = false,
    val status: RunStatus = RunStatus.IDLE,
    val isAutoPaused: Boolean = false,
    val hrSource: String = "PEBBLE",
    val isBleHrActive: Boolean = false,
    val latestBleHeartRate: Int? = null,
    val latestPebbleHeartRate: Int? = null,
    val weatherCondition: String? = null,
    val temperatureC: Double? = null,
    val windSpeedMs: Double? = null,
    val windDirectionDeg: Int? = null,
    val notes: String? = null,
    /** Live run / lift breakdown for skiing and snowboarding; null for other activities. */
    val skiSummary: SkiSessionSummary? = null,
) {
    val avgCadence: Double? get() = if (cadences.isNotEmpty()) cadences.average() else null
    val maxCadence: Int? get() = cadences.maxOrNull()
    // 0回転（足止め・惰性走行）を除外したペダリング時平均ケイデンス
    val nonZeroAvgCadence: Double? get() {
        val nonZero = cadences.filter { it > 0 }
        return if (nonZero.isNotEmpty()) nonZero.average() else null
    }

    val avgPower: Double? get() = if (powers.isNotEmpty()) powers.average() else null
    val maxPower: Int? get() = powers.maxOrNull()

    // 直近N秒間の移動平均パワー（サイコンの 3s / 10s / 30s / 5m Power）
    fun getWindowedPower(windowSeconds: Int): Int? {
        if (powers.isEmpty()) return currentPower
        val takeCount = windowSeconds.coerceAtLeast(1)
        val window = powers.takeLast(takeCount)
        return if (window.isNotEmpty()) window.average().toInt() else null
    }

    val power3s: Int? get() = getWindowedPower(3)
    val power10s: Int? get() = getWindowedPower(10)
    val power30s: Int? get() = getWindowedPower(30)
    val power5m: Int? get() = getWindowedPower(300)

    val formattedTime: String get() {
        val h = (totalSeconds / 3600).toInt()
        val m = ((totalSeconds % 3600) / 60).toInt()
        val s = (totalSeconds % 60).toInt()
        val mm = if (m < 10) "0$m" else "$m"
        val ss = if (s < 10) "0$s" else "$s"
        return if (h > 0) "$h:$mm:$ss" else "$mm:$ss"
    }
    val formattedDistance: String get() {
        val km = totalDistanceMeters / 1000.0
        val integerPart = km.toInt()
        val fractionalPart = ((km - integerPart) * 100).toInt()
        val ff = if (fractionalPart < 10) "0$fractionalPart" else "$fractionalPart"
        return "$integerPart.$ff"
    }
    val formattedPace: String get() {
        if (totalDistanceMeters <= 0 || totalSeconds <= 0) return "--:--"
        val km = totalDistanceMeters / 1000.0
        val paceSecondsPerKm = (totalSeconds / km).toInt()
        if (paceSecondsPerKm > 3600) return "60:00"
        val m = paceSecondsPerKm / 60
        val s = paceSecondsPerKm % 60
        val ss = if (s < 10) "0$s" else "$s"
        return "$m:$ss"
    }
    val formattedAvgPace: String? get() = formattedPace 
    val formattedSpeed: String? get() {
        if (totalSeconds <= 0) return "0.0"
        val km = totalDistanceMeters / 1000.0
        val speed = km / (totalSeconds / 3600.0)
        return ( (speed * 10).toInt() / 10.0 ).toString()
    }
}

class RunTrackerEngine(
    private val locationTracker: LocationTracker,
    private val runRepository: RunRepository? = null,
    val pebbleMessenger: PebbleMessenger? = null,
    private val appSettings: AppSettings? = null,
    private val bleHrManager: BleHeartRateManager? = null,
    private val bleCscManager: BleCscManager? = null,
    private val blePowerManager: BlePowerManager? = null,
    private val weatherFetcher: WeatherFetcher? = null,
    private val scope: CoroutineScope
) {
    private val _statistics = MutableStateFlow(RunStatistics(
        activityType = appSettings?.lastActivityType?.let { 
            try { ActivityType.valueOf(it) } catch(e: Exception) { ActivityType.RUNNING }
        } ?: ActivityType.RUNNING
    ))
    val statistics: StateFlow<RunStatistics> = _statistics.asStateFlow()
    var onTimeout: (() -> Unit)? = null

    private var lastAcceptedRawLocation: LocationPoint? = null
    private var lastDistanceLocation: LocationPoint? = null
    private val locationFilter = WorkoutLocationFilter()
    private val elevationFilter = WorkoutElevationFilter()
    private val locationSmoother = AccuracyAwareLocationSmoother()
    private val rawLocationWindow = mutableListOf<LocationPoint>()
    private val windowSize = 3

    private var trackingJob: Job? = null
    private var timerJob: Job? = null
    private var timeoutJob: Job? = null
    private var isStartPending = false
    private var isResumePending = false

    private var lastIncomingSteps: Int = -1
    private var totalAccumulatedSteps: Int = 0
    private var lastAppliedPebbleStepTs: Long = -1L
    private var workoutEndTime: Instant? = null

    private var autoConnectJob: Job? = null

    // 心拍データ管理用
    private var lastHrTimestamp: Long = 0L // 最後に何らかの心拍データが届いた時刻
    private var lastBleValueChangeTimestamp: Long = 0L // BLEの数値が最後に「変化」した時刻
    private var lastBleBpm: Int? = null // 最後に届いたBLEの数値
    private var lastPebbleHrTimestamp: Long = 0L // Pebbleの心拍データが最後に届いた時刻
    private var lastBpmValue: Int? = null // 表示に使用している直近の有効な心拍数

    // ワークアウト中通知判定（時間・距離・心拍ゾーン）
    private val notificationEvaluator = WorkoutNotificationEvaluator()
    private val autoPauseEvaluator = AutoPauseEvaluator()
    private var autoPauseSensorMonitorJob: Job? = null

    // スキー / スノーボード: ラン分割のライブ解析（数秒おきにバックグラウンドで実行）
    private var skiAnalysisJob: Job? = null
    private var lastSkiAnalysisMs: Long = 0L
    private var lastAnnouncedSkiRuns: Int = 0

    // 実時計ベースのアクティブ計測時間管理（delay(1000) の累積ドリフトを防止）
    private var accumulatedActiveMs: Long = 0L
    private var activeSegmentStartMs: Long? = null
    private var lastGraphSentBucket: Long = 0L

    private fun currentActiveSeconds(nowMs: Long = Clock.System.now().toEpochMilliseconds()): Long {
        val runningMs = activeSegmentStartMs?.let { (nowMs - it).coerceAtLeast(0L) } ?: 0L
        return (accumulatedActiveMs + runningMs) / 1000L
    }

    private fun startActiveClock(nowMs: Long = Clock.System.now().toEpochMilliseconds()) {
        activeSegmentStartMs = nowMs
    }

    private fun freezeActiveClock(nowMs: Long = Clock.System.now().toEpochMilliseconds()): Long {
        activeSegmentStartMs?.let { segStart ->
            accumulatedActiveMs += (nowMs - segStart).coerceAtLeast(0L)
            activeSegmentStartMs = null
        }
        return accumulatedActiveMs / 1000L
    }

    init {
        // 心拍センサー連携
        scope.launch {
            bleHrManager?.heartRateBpm?.collect { bpm ->
                if (appSettings?.isBleHeartRateEnabled == true) {
                    addHeartRate(bpm, source = "BLE")
                }
            }
        }
        scope.launch {
            bleHrManager?.isDataActive?.collect { active ->
                _statistics.update { it.copy(isBleHrActive = active) }
                reEvaluateHeartRateSource()
            }
        }

        // CSC (ケイデンス & スピード) センサー連携
        scope.launch {
            bleCscManager?.cadenceRpm?.collect { rpm ->
                if (appSettings?.isBleCscEnabled == true) {
                    addCadence(rpm)
                }
            }
        }
        scope.launch {
            bleCscManager?.wheelSpeedKmh?.collect { speed ->
                if (appSettings?.isBleCscEnabled == true) {
                    _statistics.update { it.copy(currentSensorSpeedKmh = speed) }
                }
            }
        }
        scope.launch {
            bleCscManager?.isDataActive?.collect { active ->
                _statistics.update { it.copy(isBleCscActive = active) }
            }
        }

        // Cycling Power (パワー & ケイデンス) センサー連携
        scope.launch {
            blePowerManager?.powerWatts?.collect { watts ->
                if (appSettings?.isBlePowerEnabled == true) {
                    addPower(watts)
                }
            }
        }
        scope.launch {
            blePowerManager?.cadenceRpm?.collect { rpm ->
                // パワーメーターからケイデンスが得られる場合、CSCが動いていなければフォールバックとして採用
                if (appSettings?.isBlePowerEnabled == true && (_statistics.value.currentCadence == null || !_statistics.value.isBleCscActive)) {
                    addCadence(rpm)
                }
            }
        }
        scope.launch {
            blePowerManager?.isDataActive?.collect { active ->
                _statistics.update { it.copy(isBlePowerActive = active) }
            }
        }

        startSmartAutoConnect()
    }

    private fun reEvaluateHeartRateSource() {
        val now = Clock.System.now().toEpochMilliseconds()
        val stats = _statistics.value

        // 1. BLEソースの信頼性チェック
        val isBleActive = bleHrManager?.isDataActive?.value ?: false
        val isBlePreferred = appSettings?.preferBleHeartRate ?: true

        // 通信が10秒以上途絶えているか、数値が15秒以上変化していない（ホールド状態）場合は「信頼不可」
        val isBleStale = lastHrTimestamp > 0 && (now - lastHrTimestamp) > 10000L
        val isBleFrozen = lastBleValueChangeTimestamp > 0 && (now - lastBleValueChangeTimestamp) > 15000L
        val isBleValidValue = (stats.latestBleHeartRate ?: 0) in 30..220

        val isBleReliable = isBleActive && !isBleStale && !isBleFrozen && isBleValidValue
        val isPebbleStale = lastPebbleHrTimestamp > 0 && (now - lastPebbleHrTimestamp) > 20000L
        val isPebbleReliable = (stats.latestPebbleHeartRate ?: 0) in 30..220 && (lastPebbleHrTimestamp > 0 && !isPebbleStale)

        // 2. メインソースの決定
        val (newSource, newBpm) = when {
            isBleReliable && isPebbleReliable -> {
                if (isBlePreferred) "BLE" to stats.latestBleHeartRate
                else "PEBBLE" to stats.latestPebbleHeartRate
            }
            isBleReliable -> "BLE" to stats.latestBleHeartRate
            isPebbleReliable -> "PEBBLE" to stats.latestPebbleHeartRate
            else -> {
                val fallbackSource = if (isBlePreferred) "BLE" else "PEBBLE"
                fallbackSource to null
            }
        }

        if (stats.currentHeartRate != newBpm || stats.hrSource != newSource) {
            _statistics.update { it.copy(currentHeartRate = newBpm, hrSource = newSource) }
            RunState.updateStats(_statistics.value)
            pebbleMessenger?.sendStatistics(_statistics.value)
        }
    }

    private fun startSmartAutoConnect() {
        autoConnectJob?.cancel()
        autoConnectJob = scope.launch {
            val settings = appSettings ?: return@launch
            val hrManager = bleHrManager ?: return@launch

            // --- 1. CSC センサー接続試行 ---
            // A bike can have a separate speed sensor and cadence sensor, so connect every
            // registered one (pinned first) rather than only one of them.
            if (settings.isBleCscEnabled) {
                hag1987haaa.pebble.iron.domain.ble.CscReadingMerger.autoConnectAddresses(
                    preferred = settings.preferredBleCscAddress,
                    lastUsed = settings.bleCscDeviceAddress,
                    registeredEntries = settings.registeredBleCscDevices,
                ).forEach {
                    println("RunTrackerEngine AutoConnect: Attempting CSC $it")
                    bleCscManager?.connect(it)
                }
            }

            // --- 2. Cycling Power センサー接続試行 ---
            if (settings.isBlePowerEnabled && blePowerManager?.isConnected?.value != true) {
                settings.preferredBlePowerAddress?.let {
                    println("RunTrackerEngine AutoConnect: Attempting preferred Power $it")
                    blePowerManager?.connect(it)
                } ?: settings.blePowerDeviceAddress?.let {
                    println("RunTrackerEngine AutoConnect: Attempting last Power $it")
                    blePowerManager?.connect(it)
                }
            }

            // --- 3. 心拍センサー接続試行 ---
            if (!settings.isBleHeartRateEnabled) {
                if (hrManager.isConnected.value) hrManager.close()
                return@launch
            }

            if (hrManager.isConnected.value) return@launch

            delay(1000)

            settings.preferredBleHrAddress?.let { 
                println("RunTrackerEngine AutoConnect: Attempting preferred $it")
                hrManager.connect(it)
                delay(5000)
                if (hrManager.isConnected.value) return@launch
            }

            settings.bleHeartRateDeviceAddress?.let {
                if (it != settings.preferredBleHrAddress) {
                    println("RunTrackerEngine AutoConnect: Attempting last used $it")
                    hrManager.connect(it)
                    delay(5000)
                    if (hrManager.isConnected.value) return@launch
                }
            }

            val registeredAddresses = settings.registeredBleHrDevices.map { it.substringBefore("|") }
            if (registeredAddresses.isEmpty()) return@launch

            var scanAttempts = 0
            while (isActive && settings.isBleHeartRateEnabled && scanAttempts < 3) {
                if (hrManager.isConnected.value) break
                scanAttempts++

                println("RunTrackerEngine AutoConnect: Scanning for registered devices...")
                hag1987haaa.pebble.iron.KmpDependencies.bleScanner.startScan("0000180d-0000-1000-8000-00805f9b34fb")
                try {
                    withTimeout(15000) {
                        hag1987haaa.pebble.iron.KmpDependencies.bleScanner.foundDevices.collect { devices ->
                            val match = devices.find { it.address in registeredAddresses }
                            if (match != null) {
                                println("RunTrackerEngine AutoConnect: Found registered device ${match.name}")
                                hag1987haaa.pebble.iron.KmpDependencies.bleScanner.stopScan()
                                delay(500)
                                hrManager.connect(match.address)
                                throw CancellationException("Match found")
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) break
                } finally {
                    hag1987haaa.pebble.iron.KmpDependencies.bleScanner.stopScan()
                }

                delay(10000)
            }
        }
    }

    fun warmupGps() {
        if (_statistics.value.status != RunStatus.IDLE) return
        scope.launch {
            try {
                val lastLoc = locationTracker.getLastKnownLocation()
                if (lastLoc != null && _statistics.value.currentLocation == null) {
                    _statistics.update { it.copy(currentLocation = lastLoc) }
                    RunState.updateStats(_statistics.value)
                }
            } catch (_: Exception) {}
        }
    }

    fun setActivityType(type: ActivityType) {
        val currentStatus = _statistics.value.status
        val usesGps = WorkoutTypeRegistry.getDefinition(type).usesGps

        if (currentStatus == RunStatus.PREPARING || currentStatus == RunStatus.READY) {
            if (!usesGps) {
                trackingJob?.cancel(); trackingJob = null
                locationTracker.stopTracking()
                _statistics.update { it.copy(activityType = type, status = RunStatus.READY, hasGpsFix = false) }
                RunState.setStatus(RunStatus.READY)
            } else {
                val nextStatus = if (_statistics.value.hasGpsFix) RunStatus.READY else RunStatus.PREPARING
                _statistics.update { it.copy(activityType = type, status = nextStatus) }
                RunState.setStatus(nextStatus)
                if (trackingJob == null) {
                    trackingJob = locationTracker.startTracking().onEach { handleNewLocation(it) }.launchIn(scope)
                }
            }
        } else {
            _statistics.update { it.copy(activityType = type) }
        }

        appSettings?.let { it.lastActivityType = type.name; it.save() }
        val newStats = _statistics.value
        RunState.updateStats(newStats)

        pebbleMessenger?.sendState(newStats.status, newStats)
    }

    fun launchWatchApp() { pebbleMessenger?.launchWatchApp() }

    fun syncActivitiesToWatch() {
        val orderedDefs = (appSettings?.getOrderedEnabledActivityTypes() ?: ActivityType.entries).map {
            WorkoutTypeRegistry.getDefinition(it)
        }
        pebbleMessenger?.sendActivitiesData(WorkoutTypeRegistry.toPebbleProtocolString(orderedDefs))
    }

    /** ID of the run most recently saved to DB, used for appending post-workout voice notes in RESULT. */
    var lastSavedRunId: Long? = null

    /**
     * Appends a Pebble-dictated voice memo to the workout's [RunStatistics.notes].
     * - During ACTIVE / PAUSED / FINISHED: stamps configured fields (e.g. `[03:02 PM / 25m10s / 4.2km] Water stop`).
     * - During RESULT (after save): inserts a `--- Post ---` divider once and stamps clock time only (`[03:15 PM] Great run`).
     */
    fun appendVoiceNote(
        rawText: String,
        now: Instant = Clock.System.now(),
        timeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): Boolean {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return false

        val stats = _statistics.value
        val isPostWorkout = stats.status == RunStatus.RESULT
        val allowed = stats.status == RunStatus.ACTIVE ||
            stats.status == RunStatus.PAUSED ||
            stats.status == RunStatus.FINISHED ||
            isPostWorkout
        if (!allowed) return false

        val includeClock = appSettings?.voiceMemoIncludeClockTime ?: true
        val includeElapsed = !isPostWorkout && (appSettings?.voiceMemoIncludeElapsedTime ?: true)
        val includeDistance = !isPostWorkout && (appSettings?.voiceMemoIncludeDistance ?: true)

        val parts = mutableListOf<String>()
        if (includeClock) {
            val local = now.toLocalDateTime(timeZone)
            val hour24 = local.hour
            val amPm = if (hour24 < 12) "AM" else "PM"
            val hour12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            val hh = hour12.toString().padStart(2, '0')
            val mm = local.minute.toString().padStart(2, '0')
            parts.add("$hh:$mm $amPm")
        }
        if (includeElapsed) {
            val totalSec = stats.totalSeconds.coerceAtLeast(0L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            val elapsedStr = when {
                h > 0L -> "${h}h${m.toString().padStart(2, '0')}m${s.toString().padStart(2, '0')}s"
                m > 0L -> "${m}m${s.toString().padStart(2, '0')}s"
                else -> "${s}s"
            }
            parts.add(elapsedStr)
        }
        if (includeDistance) {
            val isMetric = appSettings?.isMetric ?: true
            val usesGps = WorkoutTypeRegistry.getDefinition(stats.activityType).usesGps
            if (usesGps || stats.totalDistanceMeters > 0.0) {
                val distVal = if (isMetric) stats.totalDistanceMeters / 1000.0 else stats.totalDistanceMeters / 1609.344
                val tenths = kotlin.math.round(distVal * 10.0).toLong().coerceAtLeast(0L)
                val distStr = "${tenths / 10}.${tenths % 10}${if (isMetric) "km" else "mi"}"
                parts.add(distStr)
            }
        }

        val entry = if (parts.isNotEmpty()) {
            "[${parts.joinToString(" / ")}] $trimmed"
        } else {
            trimmed
        }
        val existing = stats.notes?.trimEnd()
        val postDivider = "--- Post ---"
        val updatedNotes = if (isPostWorkout) {
            when {
                existing.isNullOrBlank() -> "$postDivider\n$entry"
                existing.lines().any { it.trim() == postDivider } -> "$existing\n$entry"
                else -> "$existing\n$postDivider\n$entry"
            }
        } else {
            if (existing.isNullOrBlank()) entry else "$existing\n$entry"
        }

        _statistics.update { it.copy(notes = updatedNotes) }
        RunState.updateStats(_statistics.value)
        return true
    }

    // ---- Low watch battery warning -----------------------------------------------------
    // A flat watch battery stops heart-rate tracking mid-workout, so warn while preparing.
    companion object {
        /** Warn at or below this watch charge (Pebble reports it in 10% steps). */
        const val LOW_WATCH_BATTERY_PERCENT = 20
        /** Ignore reports older than this (e.g. the watch app hasn't been open for a while). */
        const val WATCH_BATTERY_MAX_AGE_MS = 30 * 60 * 1000L
        /** How often a ski / snowboard track is re-split into runs while recording. */
        private const val SKI_ANALYSIS_INTERVAL_MS = 3_000L

        internal val MANUAL_PAUSE_REMINDER_MESSAGES = listOf(
            "Still paused? :)",
            "PAUSED! Ready? :)",
            "Are you ready? :)",
            "Ready to roll? :)",
            "Resume? Let's go!",
            "Hey, paused! :)",
        )
    }

    private var lowWatchBatteryAlertSent = false

    /** Battery report from the watch app (it reports at startup, on change, and when preparing). */
    fun updateWatchBattery(battery: WatchBattery) {
        RunState.setWatchBattery(battery)
        checkWatchBattery(alertWatch = true)
    }

    /**
     * Shows the phone warning while preparing if the latest report is low and not charging. The watch
     * alert is only sent when a report arrives (so the watch app is open to show it), once per prepare.
     */
    private fun checkWatchBattery(alertWatch: Boolean) {
        val status = _statistics.value.status
        val battery = RunState.watchBattery.value
        val nowMs = Clock.System.now().toEpochMilliseconds()
        val low = battery != null && !battery.charging &&
            battery.percent <= LOW_WATCH_BATTERY_PERCENT &&
            nowMs - battery.receivedAtMs <= WATCH_BATTERY_MAX_AGE_MS
        val preWorkout = status == RunStatus.PREPARING || status == RunStatus.READY
        if (!preWorkout || !low) {
            RunState.setLowWatchBatteryPercent(null)
            return
        }
        RunState.setLowWatchBatteryPercent(battery!!.percent)
        if (alertWatch && !lowWatchBatteryAlertSent) {
            lowWatchBatteryAlertSent = true
            pebbleMessenger?.sendAlert("WATCH BATTERY ${battery.percent}%")
        }
    }

    fun prepare() {
        clearWorkoutData()

        if (trackingJob != null) return
        lowWatchBatteryAlertSent = false
        startSmartAutoConnect()

        val usesGps = WorkoutTypeRegistry.getDefinition(_statistics.value.activityType).usesGps
        val initialStatus = if (usesGps) RunStatus.PREPARING else RunStatus.READY

        _statistics.update { it.copy(status = initialStatus) }
        RunState.updateStats(_statistics.value)
        RunState.setStatus(initialStatus)
        resetTimeoutTimer()

        pebbleMessenger?.launchWatchApp()
        pebbleMessenger?.requestWatchInfo()
        pebbleMessenger?.sendState(initialStatus, _statistics.value)
        pebbleMessenger?.sendGraphData(_statistics.value)
        // Phone warning straight away from the last report; the watch reports again on entering
        // the pre-workout state, which also triggers the alert on the watch.
        checkWatchBattery(alertWatch = false)

        if (usesGps) {
            scope.launch {
                try {
                    val lastLoc = locationTracker.getLastKnownLocation()
                    if (lastLoc != null && !_statistics.value.hasGpsFix) {
                        _statistics.update { it.copy(currentLocation = lastLoc) }
                        RunState.updateStats(_statistics.value)
                    }
                } catch (_: Exception) {}
            }

            trackingJob = locationTracker.startTracking().onEach { handleNewLocation(it) }.launchIn(scope)
        }
    }

    private fun clearWorkoutData() {
        lastSavedRunId = null
        timeoutJob?.cancel(); timeoutJob = null
        trackingJob?.cancel(); trackingJob = null
        timerJob?.cancel(); timerJob = null
        autoPauseSensorMonitorJob?.cancel(); autoPauseSensorMonitorJob = null
        weatherFetchJob?.cancel(); weatherFetchJob = null
        hasAttemptedWeatherFetch = false
        skiAnalysisJob?.cancel(); skiAnalysisJob = null
        lastSkiAnalysisMs = 0L
        lastAnnouncedSkiRuns = 0
        locationTracker.stopTracking()

        _statistics.update { current ->
            RunStatistics(activityType = current.activityType)
        }
        RunState.updateStats(_statistics.value)

        lastAcceptedRawLocation = null; lastDistanceLocation = null
        elevationFilter.reset()
        rawLocationWindow.clear()
        pebbleMessenger?.clearMapCache()

        isStartPending = false
        isResumePending = false
        accumulatedActiveMs = 0L
        activeSegmentStartMs = null
        lastGraphSentBucket = 0L
        lastIncomingSteps = -1; totalAccumulatedSteps = 0; lastAppliedPebbleStepTs = -1L; workoutEndTime = null
        lastHrTimestamp = 0L; lastBpmValue = null
        lastBleValueChangeTimestamp = 0L; lastBleBpm = null; lastPebbleHrTimestamp = 0L
        notificationEvaluator.reset()
        autoPauseEvaluator.reset()

        bleHrManager?.close()
        bleCscManager?.close()
        blePowerManager?.close()
    }

    fun start() {
        val usesGps = WorkoutTypeRegistry.getDefinition(_statistics.value.activityType).usesGps
        if (usesGps && !_statistics.value.hasGpsFix) { isStartPending = true; pebbleMessenger?.sendState(RunStatus.PREPARING, _statistics.value); return }
        isStartPending = false
        isResumePending = false; timeoutJob?.cancel()
        lastAppliedPebbleStepTs = -1L
        totalAccumulatedSteps = 0
        workoutEndTime = null

        val now = Clock.System.now()
        accumulatedActiveMs = 0L
        lastGraphSentBucket = 0L
        startActiveClock(now.toEpochMilliseconds())
        autoPauseEvaluator.onSessionStarted(now.toEpochMilliseconds())
        _statistics.update { it.copy(startTime = now, status = RunStatus.ACTIVE, isAutoPaused = false) }
        RunState.updateStats(_statistics.value)

        RunState.setStatus(RunStatus.ACTIVE)
        pebbleMessenger?.sendState(RunStatus.ACTIVE, _statistics.value)
        pebbleMessenger?.sendGraphData(_statistics.value)
        _statistics.value.currentLocation?.let { maybeFetchWeather(it) }
        startTimer()
    }

    /**
     * Attaches Android to an already-running offline Pebble workout mid-session when Bluetooth
     * reconnects. Preserves the watch's startTime, elapsed active seconds, and activityType,
     * starts GPS tracking immediately if the workout uses GPS, and notifies Pebble so it can
     * hand over control and flush its first-half telemetry buffer into this active session.
     */
    fun attachFromOfflineWatch(
        activityType: ActivityType,
        startEpochSeconds: Long,
        activeDurationSeconds: Long,
        isPaused: Boolean,
        initialSteps: Int,
    ) {
        val currentStatus = _statistics.value.status
        if (currentStatus != RunStatus.IDLE && currentStatus != RunStatus.RESULT) {
            return
        }

        clearWorkoutData()
        startSmartAutoConnect()

        val startInstant = if (startEpochSeconds > 0L) {
            Instant.fromEpochSeconds(startEpochSeconds)
        } else {
            Clock.System.now()
        }
        val targetStatus = if (isPaused) RunStatus.PAUSED else RunStatus.ACTIVE
        val usesGps = WorkoutTypeRegistry.getDefinition(activityType).usesGps

        val initialActiveSeconds = activeDurationSeconds.coerceAtLeast(0L)
        accumulatedActiveMs = initialActiveSeconds * 1000L
        lastGraphSentBucket = initialActiveSeconds / 10L
        activeSegmentStartMs = if (isPaused) null else Clock.System.now().toEpochMilliseconds()

        _statistics.update {
            RunStatistics(
                activityType = activityType,
                startTime = startInstant,
                totalSeconds = initialActiveSeconds,
                steps = initialSteps.coerceAtLeast(0),
                status = targetStatus,
            )
        }
        RunState.updateStats(_statistics.value)
        RunState.setStatus(targetStatus)

        if (isPaused) {
            autoPauseEvaluator.onManualPause()
        } else {
            autoPauseEvaluator.onSessionStarted(Clock.System.now().toEpochMilliseconds())
        }
        if (usesGps) {
            trackingJob = locationTracker.startTracking().onEach { handleNewLocation(it) }.launchIn(scope)
        }
        if (!isPaused) {
            startTimer()
        }

        pebbleMessenger?.sendState(targetStatus, _statistics.value)
        pebbleMessenger?.sendGraphData(_statistics.value)
    }

    fun pause() {
        timerJob?.cancel(); timerJob = null
        autoPauseSensorMonitorJob?.cancel(); autoPauseSensorMonitorJob = null
        val frozenSeconds = freezeActiveClock()
        val anchor = _statistics.value.currentLocation ?: _statistics.value.route.lastOrNull()
        autoPauseEvaluator.onManualPause(anchor)

        _statistics.update { it.copy(status = RunStatus.PAUSED, isAutoPaused = false, totalSeconds = maxOf(it.totalSeconds, frozenSeconds)) }
        val updated = _statistics.value
        RunState.updateStats(updated)
        RunState.setStatus(RunStatus.PAUSED)

        pebbleMessenger?.sendState(RunStatus.PAUSED, updated)

        val def = WorkoutTypeRegistry.getDefinition(updated.activityType)
        if (!def.usesGps && def.supportsAutoPause && appSettings?.isManualPauseMoveReminderEnabled == true) {
            startManualPauseSensorReminderMonitor()
        }
    }

    fun resume() {
        autoPauseSensorMonitorJob?.cancel(); autoPauseSensorMonitorJob = null
        val nowMs = Clock.System.now().toEpochMilliseconds()
        autoPauseEvaluator.onManualResume(nowMs)
        startActiveClock(nowMs)
        isResumePending = true
        rawLocationWindow.clear()
        lastAcceptedRawLocation = null
        lastDistanceLocation = null
        elevationFilter.reset()
        _statistics.update { it.copy(status = RunStatus.ACTIVE, isAutoPaused = false) }
        RunState.updateStats(_statistics.value)

        RunState.setStatus(RunStatus.ACTIVE)
        pebbleMessenger?.sendState(RunStatus.ACTIVE, _statistics.value)
        pebbleMessenger?.sendGraphData(_statistics.value)

        startTimer()
    }

    private fun triggerAutoPause() {
        timerJob?.cancel(); timerJob = null
        val frozenSeconds = freezeActiveClock()

        _statistics.update { it.copy(status = RunStatus.PAUSED, isAutoPaused = true, totalSeconds = maxOf(it.totalSeconds, frozenSeconds)) }
        val updated = _statistics.value
        RunState.updateStats(updated)
        RunState.setStatus(RunStatus.PAUSED)
        pebbleMessenger?.sendState(RunStatus.PAUSED, updated)
        pebbleMessenger?.sendNotification(23)

        val usesGps = WorkoutTypeRegistry.getDefinition(updated.activityType).usesGps
        if (!usesGps) {
            startAutoPauseSensorMonitor()
        }
    }

    private fun startManualPauseSensorReminderMonitor() {
        autoPauseSensorMonitorJob?.cancel()
        autoPauseSensorMonitorJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(1000)
                val stats = _statistics.value
                if (stats.status != RunStatus.PAUSED || stats.isAutoPaused) break
                if (appSettings?.isManualPauseMoveReminderEnabled != true) break

                val shouldRemind = autoPauseEvaluator.evaluateManualPauseReminder(
                    location = null,
                    nowMs = Clock.System.now().toEpochMilliseconds(),
                    sensorSpeedKmh = stats.currentSensorSpeedKmh,
                )
                if (shouldRemind) {
                    pebbleMessenger?.sendNotification(25, pickManualPauseReminderMessage())
                }
            }
        }
    }

    private fun pickManualPauseReminderMessage(): String =
        MANUAL_PAUSE_REMINDER_MESSAGES.random()

    private fun startAutoPauseSensorMonitor() {
        autoPauseSensorMonitorJob?.cancel()
        autoPauseSensorMonitorJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(1000)
                val stats = _statistics.value
                if (stats.status != RunStatus.PAUSED || !stats.isAutoPaused) break
                if (appSettings?.isAutoPauseEnabled(stats.activityType) != true) break

                val now = Clock.System.now()
                val speedMps = stats.currentSensorSpeedKmh?.let { it / 3.6 }
                val sample = LocationPoint(
                    latitude = 0.0,
                    longitude = 0.0,
                    speed = speedMps,
                    heartRate = stats.currentHeartRate,
                    steps = stats.steps,
                    cadence = stats.currentCadence,
                    power = stats.currentPower,
                    sensorSpeed = speedMps,
                    timestamp = now,
                )
                val action = autoPauseEvaluator.evaluateSensorOnlyTick(
                    nowMs = now.toEpochMilliseconds(),
                    sensorSpeedKmh = stats.currentSensorSpeedKmh,
                    currentStatus = stats.status,
                    samplePoint = sample,
                )
                if (action is AutoPauseAction.TriggerAutoResume) {
                    triggerAutoResume(action)
                    break
                }
            }
        }
    }

    private fun triggerAutoResume(action: AutoPauseAction.TriggerAutoResume) {
        autoPauseSensorMonitorJob?.cancel(); autoPauseSensorMonitorJob = null
        rawLocationWindow.clear()
        lastAcceptedRawLocation = null
        lastDistanceLocation = null
        elevationFilter.reset()

        val currentStats = _statistics.value
        val usesGps = WorkoutTypeRegistry.getDefinition(currentStats.activityType).usesGps
        val retroPoints = action.retroactivePoints

        if (retroPoints.isEmpty()) {
            isResumePending = true
        } else {
            isResumePending = false
        }

        var addedDistance = if (usesGps) 0.0 else action.retroactiveSensorDistanceMeters
        var addedElevation = 0.0
        val processedPoints = mutableListOf<LocationPoint>()
        var prevTimestampMs = currentStats.route.lastOrNull()?.timestamp?.toEpochMilliseconds() ?: Long.MIN_VALUE

        retroPoints.forEachIndexed { index, rawPoint ->
            val isSegStart = index == 0
            val safeMs = maxOf(rawPoint.timestamp.toEpochMilliseconds(), prevTimestampMs)
            prevTimestampMs = safeMs
            val safeTimestamp = if (safeMs == rawPoint.timestamp.toEpochMilliseconds()) {
                rawPoint.timestamp
            } else {
                Instant.fromEpochMilliseconds(safeMs)
            }

            var pointForRoute = rawPoint
            if (usesGps) {
                val anchor = lastDistanceLocation
                if (isSegStart || anchor == null) {
                    lastDistanceLocation = rawPoint
                } else {
                    val d = LocationUtils.calculateDistance(
                        anchor.latitude,
                        anchor.longitude,
                        rawPoint.latitude,
                        rawPoint.longitude,
                    )
                    if (locationFilter.shouldAccumulateDistance(anchor, rawPoint, d)) {
                        addedDistance += d
                        lastDistanceLocation = rawPoint
                    } else {
                        // Keep route coordinates aligned with the distance anchor so route-derived
                        // distances (exports, map markers, splits, windowed pace) match totalDistanceMeters.
                        pointForRoute = rawPoint.copy(
                            latitude = anchor.latitude,
                            longitude = anchor.longitude,
                        )
                    }
                }
                addedElevation += elevationFilter.process(candidate = rawPoint, isSegmentStart = isSegStart)
            }

            processedPoints.add(
                pointForRoute.copy(
                    timestamp = safeTimestamp,
                    heartRate = rawPoint.heartRate ?: currentStats.currentHeartRate,
                    cadence = rawPoint.cadence ?: currentStats.currentCadence,
                    power = rawPoint.power ?: currentStats.currentPower,
                    sensorSpeed = rawPoint.sensorSpeed ?: currentStats.currentSensorSpeedKmh?.let { it / 3.6 },
                    steps = rawPoint.steps ?: currentStats.steps,
                    isSegmentStart = isSegStart,
                )
            )
        }

        accumulatedActiveMs += action.retroactiveSeconds.coerceAtLeast(0L) * 1000L
        startActiveClock(Clock.System.now().toEpochMilliseconds())

        _statistics.update { statsNow ->
            val nextSeconds = maxOf(statsNow.totalSeconds + action.retroactiveSeconds, currentActiveSeconds())
            val nextDistance = statsNow.totalDistanceMeters + addedDistance
            val nextElevation = statsNow.totalElevationGain + addedElevation
            val profile = appSettings?.calorieProfile() ?: CalorieProfile(weightKg = 70.0f)
            val nextCalories = HealthUtils.calculateCalories(
                statsNow.activityType,
                profile,
                nextSeconds,
                nextDistance,
                nextElevation,
                if (statsNow.heartRates.isNotEmpty()) statsNow.heartRates.average() else null,
            )
            statsNow.copy(
                status = RunStatus.ACTIVE,
                isAutoPaused = false,
                totalSeconds = nextSeconds,
                totalDistanceMeters = nextDistance,
                totalElevationGain = nextElevation,
                calories = nextCalories,
                route = statsNow.route + processedPoints,
            )
        }

        val updated = _statistics.value
        RunState.updateStats(updated)
        RunState.setStatus(RunStatus.ACTIVE)
        pebbleMessenger?.sendState(RunStatus.ACTIVE, updated)
        pebbleMessenger?.sendNotification(24)
        pebbleMessenger?.sendGraphData(updated)

        startTimer()
    }

    fun finish() {
        timerJob?.cancel(); timerJob = null
        autoPauseSensorMonitorJob?.cancel(); autoPauseSensorMonitorJob = null
        trackingJob?.cancel(); trackingJob = null
        locationTracker.stopTracking()
        autoPauseEvaluator.reset()

        val now = Clock.System.now(); val localTime = now.toLocalDateTime(TimeZone.currentSystemDefault())
        val frozenSeconds = freezeActiveClock(now.toEpochMilliseconds())
        workoutEndTime = now
        val defaultName = "${localTime.year}${localTime.monthNumber.toString().padStart(2, '0')}${localTime.dayOfMonth.toString().padStart(2, '0')}-${localTime.hour.toString().padStart(2, '0')}${localTime.minute.toString().padStart(2, '0')}"

        _statistics.update { it.copy(status = RunStatus.FINISHED, name = defaultName, totalSeconds = maxOf(it.totalSeconds, frozenSeconds)) }
        RunState.updateStats(_statistics.value)
        RunState.setStatus(RunStatus.FINISHED)

        // If weather wasn't fetched yet (e.g. offline at start), retry once on finish for GPS workouts
        val currentStats = _statistics.value
        if (currentStats.weatherCondition == null && currentStats.temperatureC == null) {
            val fallbackLoc = currentStats.route.lastOrNull { it.latitude != 0.0 || it.longitude != 0.0 }
                ?: currentStats.currentLocation
            if (fallbackLoc != null) {
                hasAttemptedWeatherFetch = false
                maybeFetchWeather(fallbackLoc)
            }
        }

        pebbleMessenger?.sendState(RunStatus.FINISHED, _statistics.value)
    }

    fun discard() { reset() }
    fun saveToResult() {
        timerJob?.cancel(); trackingJob?.cancel(); locationTracker.stopTracking()
        _statistics.update { it.copy(status = RunStatus.RESULT) }
        RunState.setStatus(RunStatus.RESULT); pebbleMessenger?.sendState(RunStatus.RESULT, _statistics.value)
    }

    fun resetToIdle() { reset() }

    fun addHeartRate(bpm: Int, source: String = "PEBBLE") {
        val currentStatus = RunState.status.value
        if (currentStatus == RunStatus.IDLE || currentStatus == RunStatus.RESULT || currentStatus == RunStatus.FINISHED) return

        val now = Clock.System.now().toEpochMilliseconds()
        val validBpm = if (bpm in 30..220) bpm else null

        if (source == "BLE") {
            if (validBpm != null && validBpm != lastBleBpm) {
                lastBleValueChangeTimestamp = now
                lastBleBpm = validBpm
            }
            lastHrTimestamp = now
        } else {
            if (validBpm != null && validBpm != lastBpmValue) {
                lastBpmValue = validBpm
            }
            if (validBpm != null) {
                lastPebbleHrTimestamp = now
            }
        }

        _statistics.update { stats ->
            if (source == "BLE") stats.copy(latestBleHeartRate = validBpm)
            else stats.copy(latestPebbleHeartRate = validBpm)
        }

        reEvaluateHeartRateSource()

        val mainBpm = _statistics.value.currentHeartRate ?: return
        _statistics.update { stats ->
            val updatedRoute = if (stats.status == RunStatus.ACTIVE && stats.route.isNotEmpty()) {
                val lastPoint = stats.route.last()
                stats.route.dropLast(1) + lastPoint.copy(heartRate = mainBpm)
            } else stats.route
            stats.copy(heartRates = stats.heartRates + mainBpm, route = updatedRoute).also { s -> 
                RunState.updateStats(s)
                if (s.status == RunStatus.ACTIVE || s.status == RunStatus.PAUSED) {
                    pebbleMessenger?.sendStatistics(s)
                }
            }
        }
    }

    fun addCadence(rpm: Int?) {
        val currentStatus = RunState.status.value
        if (currentStatus == RunStatus.IDLE || currentStatus == RunStatus.RESULT || currentStatus == RunStatus.FINISHED) return
        val validRpm = rpm?.takeIf { it in 0..250 }

        _statistics.update { stats ->
            val updatedCadences = if (stats.status == RunStatus.ACTIVE && validRpm != null && validRpm > 0) {
                stats.cadences + validRpm
            } else stats.cadences

            val updatedRoute = if (stats.status == RunStatus.ACTIVE && stats.route.isNotEmpty()) {
                val lastPoint = stats.route.last()
                stats.route.dropLast(1) + lastPoint.copy(cadence = validRpm)
            } else stats.route

            stats.copy(
                currentCadence = validRpm,
                cadences = updatedCadences,
                route = updatedRoute
            ).also { s ->
                RunState.updateStats(s)
                if (s.status == RunStatus.ACTIVE || s.status == RunStatus.PAUSED) {
                    pebbleMessenger?.sendStatistics(s)
                }
            }
        }
    }

    fun addPower(watts: Int?) {
        val currentStatus = RunState.status.value
        if (currentStatus == RunStatus.IDLE || currentStatus == RunStatus.RESULT || currentStatus == RunStatus.FINISHED) return
        val validWatts = watts?.takeIf { it >= 0 }

        _statistics.update { stats ->
            val updatedPowers = if (stats.status == RunStatus.ACTIVE && validWatts != null) {
                stats.powers + validWatts
            } else stats.powers

            val updatedRoute = if (stats.status == RunStatus.ACTIVE && stats.route.isNotEmpty()) {
                val lastPoint = stats.route.last()
                stats.route.dropLast(1) + lastPoint.copy(power = validWatts)
            } else stats.route

            stats.copy(
                currentPower = validWatts,
                powers = updatedPowers,
                route = updatedRoute
            ).also { s ->
                RunState.updateStats(s)
                if (s.status == RunStatus.ACTIVE || s.status == RunStatus.PAUSED) {
                    pebbleMessenger?.sendStatistics(s)
                }
            }
        }
    }

    fun updateSteps(totalSteps: Int) {
        if (totalSteps <= 0) return 
        if (lastIncomingSteps != -1 && totalSteps >= lastIncomingSteps) {
            val delta = totalSteps - lastIncomingSteps
            if (_statistics.value.status == RunStatus.ACTIVE) {
                totalAccumulatedSteps += delta
                _statistics.update { it.copy(steps = totalAccumulatedSteps) }
                RunState.updateStats(_statistics.value)
            }
        }
        lastIncomingSteps = totalSteps
    }

    fun ingestPebbleTelemetryBatch(batch: PebbleTelemetryBatch) {
        val status = _statistics.value.status
        if (status == RunStatus.IDLE || status == RunStatus.RESULT) return
        if (batch.samples.isEmpty()) return

        // If workout is FINISHED on phone, ignore any extra samples recorded on watch after finish()
        val endCutoffSec = if (status == RunStatus.FINISHED) workoutEndTime?.epochSeconds?.plus(2L) else null
        val eligibleSamples = if (endCutoffSec != null) {
            batch.samples.filter { it.timestampSeconds <= endCutoffSec }
        } else {
            batch.samples
        }
        if (eligibleSamples.isEmpty()) return

        // 1. Live HR fast-path: immediately restore real-time HR on reconnect even while backfilling old chunks
        val liveHr = batch.latestLiveHeartRate ?: eligibleSamples.lastOrNull { it.heartRate != null }?.heartRate
        if (liveHr != null && (status == RunStatus.ACTIVE || status == RunStatus.PAUSED || status == RunStatus.PREPARING || status == RunStatus.READY)) {
            val nowMs = Clock.System.now().toEpochMilliseconds()
            lastBpmValue = liveHr
            lastPebbleHrTimestamp = nowMs
            _statistics.update { it.copy(latestPebbleHeartRate = liveHr) }
            reEvaluateHeartRateSource()
        }

        // 2. Idempotent step accumulation (only apply deltas for timestamps strictly newer than last applied)
        var addedSteps = 0
        for (sample in eligibleSamples) {
            if (sample.timestampSeconds > lastAppliedPebbleStepTs) {
                if (sample.stepDelta > 0 && (status == RunStatus.ACTIVE || status == RunStatus.PAUSED || status == RunStatus.FINISHED)) {
                    addedSteps += sample.stepDelta
                }
                lastAppliedPebbleStepTs = sample.timestampSeconds
            }
        }
        if (addedSteps > 0) {
            totalAccumulatedSteps += addedSteps
        }

        // 3. Atomically backfill heartRate & steps into stats.route (and insert GPS-less points for GPS-lost gaps)
        var anyRouteModified = false
        var anyHrAdded = false

        _statistics.update { stats ->
            val mutableRoute = stats.route.toMutableList()
            var routeModified = false
            val backfilledHeartRates = mutableListOf<Int>()
            val insertedGapPoints = mutableListOf<LocationPoint>()
            val intervalSec = batch.intervalSeconds.toLong().coerceAtLeast(1L)
            val toleranceSec = maxOf(intervalSec, 2L)
            val workoutStartSec = stats.startTime?.epochSeconds
            var routeSearchStart = 0

            for (sample in eligibleSamples) {
                val sampleStartSec = sample.timestampSeconds
                val sampleEndSec = sampleStartSec + intervalSec
                var matchedExistingPoint = false

                while (routeSearchStart < mutableRoute.size &&
                    mutableRoute[routeSearchStart].timestamp.epochSeconds < sampleStartSec - toleranceSec
                ) {
                    routeSearchStart++
                }

                var idx = routeSearchStart
                while (idx < mutableRoute.size) {
                    val pt = mutableRoute[idx]
                    val ptSec = pt.timestamp.epochSeconds
                    if (ptSec >= sampleEndSec + toleranceSec) break

                    val inWindow = if (intervalSec == 1L) {
                        kotlin.math.abs(ptSec - sampleStartSec) <= 1L
                    } else {
                        ptSec in sampleStartSec until sampleEndSec
                    }

                    if (inWindow) {
                        matchedExistingPoint = true
                        val newHr = if (pt.heartRate == null && sample.heartRate != null) sample.heartRate else pt.heartRate
                        val newSteps = if (addedSteps > 0 && (pt.steps == null || pt.steps < totalAccumulatedSteps) && ptSec >= sampleStartSec) {
                            totalAccumulatedSteps
                        } else {
                            pt.steps
                        }
                        if (newHr != pt.heartRate || newSteps != pt.steps) {
                            mutableRoute[idx] = pt.copy(heartRate = newHr, steps = newSteps)
                            routeModified = true
                        }
                    }
                    idx++
                }

                // GPS-lost gap backfill: if no route point existed for this timestamp, insert a GPS-less HR point
                if (!matchedExistingPoint &&
                    sample.heartRate != null &&
                    !batch.isLive &&
                    (workoutStartSec == null || sampleStartSec >= workoutStartSec - 2L)
                ) {
                    insertedGapPoints.add(
                        LocationPoint(
                            latitude = 0.0,
                            longitude = 0.0,
                            heartRate = sample.heartRate,
                            steps = totalAccumulatedSteps,
                            timestamp = Instant.fromEpochSeconds(sampleStartSec),
                        )
                    )
                    routeModified = true
                }

                if (sample.heartRate != null && !batch.isLive) {
                    backfilledHeartRates.add(sample.heartRate)
                }
            }

            if (insertedGapPoints.isNotEmpty()) {
                mutableRoute.addAll(insertedGapPoints)
                mutableRoute.sortBy { it.timestamp.toEpochMilliseconds() }
            }

            val activeHr = stats.currentHeartRate
            val appendLiveHr = if (batch.isLive && activeHr != null && stats.hrSource == "PEBBLE") {
                listOf(activeHr)
            } else {
                emptyList()
            }

            anyRouteModified = routeModified
            anyHrAdded = backfilledHeartRates.isNotEmpty() || appendLiveHr.isNotEmpty()

            if (addedSteps <= 0 && !routeModified && !anyHrAdded) {
                return@update stats
            }

            val updatedHeartRates = when {
                routeModified -> {
                    val routeHrs = mutableRoute.mapNotNull { it.heartRate }
                    if (routeHrs.isNotEmpty()) routeHrs else stats.heartRates + backfilledHeartRates + appendLiveHr
                }
                anyHrAdded -> stats.heartRates + backfilledHeartRates + appendLiveHr
                else -> stats.heartRates
            }
            val profile = appSettings?.calorieProfile() ?: CalorieProfile(weightKg = 70.0f)
            val updatedCalories = if (stats.totalSeconds > 0) {
                HealthUtils.calculateCalories(
                    stats.activityType,
                    profile,
                    stats.totalSeconds,
                    stats.totalDistanceMeters,
                    stats.totalElevationGain,
                    if (updatedHeartRates.isNotEmpty()) updatedHeartRates.average() else null
                )
            } else {
                stats.calories
            }
            stats.copy(
                steps = totalAccumulatedSteps,
                heartRates = updatedHeartRates,
                calories = updatedCalories,
                route = if (routeModified) mutableRoute.toList() else stats.route
            )
        }

        if (addedSteps > 0 || anyRouteModified || anyHrAdded) {
            val updated = _statistics.value
            RunState.updateStats(updated)
            if (!batch.hasMore && (status == RunStatus.ACTIVE || status == RunStatus.PAUSED)) {
                pebbleMessenger?.sendStatistics(updated)
                if (!batch.isLive) {
                    pebbleMessenger?.sendGraphData(updated)
                }
            }
        }
    }

    fun triggerStatisticsUpdate() { 
        startSmartAutoConnect()
        pebbleMessenger?.sendFullSync(_statistics.value) 
    }
    fun rotateGraphType() { pebbleMessenger?.rotateGraphType(_statistics.value) }
    fun rotateMidData() { pebbleMessenger?.rotateMidData(_statistics.value) }
    fun sendTouchConfig(enabled: Boolean) { pebbleMessenger?.sendTouchConfig(enabled) }

    fun setCurrentMidId(id: Int) { pebbleMessenger?.setCurrentMidId(id) }
    fun setCurrentLowerId(id: Int) { pebbleMessenger?.setCurrentLowerId(id) }
    fun openMap() { pebbleMessenger?.openMap() }
    fun setMapState(isActive: Boolean) { pebbleMessenger?.setMapState(isActive) }

    val isMapActive: Boolean get() = pebbleMessenger?.isMapActive ?: false
    fun zoomInMap() { pebbleMessenger?.zoomInMap() }
    fun zoomOutMap() { pebbleMessenger?.zoomOutMap() }
    fun recenterMap() { pebbleMessenger?.recenterMap() }
    fun panMap(dx: Int, dy: Int) { pebbleMessenger?.panMap(dx, dy) }
    fun resetAndToggleMapOrientation() { pebbleMessenger?.resetAndToggleMapOrientation() }
    fun resetMapAutoCloseTimer() { pebbleMessenger?.resetMapAutoCloseTimer() }

    private fun reset() {
        clearWorkoutData()
        RunState.setStatus(RunStatus.IDLE)
        pebbleMessenger?.sendState(RunStatus.IDLE, _statistics.value)
    }

    private fun startTimer() {
        if (timerJob != null) return
        timerJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(1000)

                if (_statistics.value.status != RunStatus.ACTIVE) continue

                reEvaluateHeartRateSource()

                _statistics.update { stats ->
                    if (stats.status != RunStatus.ACTIVE) return@update stats

                    val nowMs = Clock.System.now().toEpochMilliseconds()
                    val nextSeconds = maxOf(stats.totalSeconds, currentActiveSeconds(nowMs))
                    val deltaSec = (nextSeconds - stats.totalSeconds).coerceIn(0L, 10L)
                    val usesGps = WorkoutTypeRegistry.getDefinition(stats.activityType).usesGps
                    val indoorSensorSpeedMps = if (!usesGps) stats.currentSensorSpeedKmh?.let { it / 3.6 } else null
                    val nextDistanceMeters = if (!usesGps && indoorSensorSpeedMps != null && indoorSensorSpeedMps > 0.0 && deltaSec > 0L) {
                        stats.totalDistanceMeters + indoorSensorSpeedMps * deltaSec
                    } else {
                        stats.totalDistanceMeters
                    }

                    val profile = appSettings?.calorieProfile() ?: CalorieProfile(weightKg = 70.0f)
                    val currentCalories = HealthUtils.calculateCalories(stats.activityType, profile, nextSeconds, nextDistanceMeters, stats.totalElevationGain, if (stats.heartRates.isNotEmpty()) stats.heartRates.average() else null)

                    // パワー & ケイデンスの毎秒サンプリング（移動平均計算用）
                    val pwrSample = stats.currentPower ?: if (stats.isBlePowerActive) 0 else null
                    val updatedPowers = if (pwrSample != null) stats.powers + pwrSample else stats.powers

                    val cadSample = stats.currentCadence ?: if (stats.isBleCscActive) 0 else null
                    val updatedCadences = if (cadSample != null) stats.cadences + cadSample else stats.cadences

                    // GPSオフ（屋内）ワークアウトでも、心拍・歩数・ケイデンス・パワーの時系列グラフや
                    // Health Connect / TCX 同期が機能するよう、毎秒タイムスタンプ付きデータ点を記録する
                    val updatedRoute = if (!usesGps) {
                        val isSegStart = isResumePending
                        isResumePending = false
                        val nowInstant = Clock.System.now()
                        val prevMs = stats.route.lastOrNull()?.timestamp?.toEpochMilliseconds() ?: Long.MIN_VALUE
                        val safeTimestamp = if (nowInstant.toEpochMilliseconds() >= prevMs) {
                            nowInstant
                        } else {
                            Instant.fromEpochMilliseconds(prevMs)
                        }
                        stats.route + LocationPoint(
                            latitude = 0.0,
                            longitude = 0.0,
                            speed = indoorSensorSpeedMps,
                            heartRate = stats.currentHeartRate,
                            steps = stats.steps,
                            cadence = stats.currentCadence,
                            power = stats.currentPower,
                            sensorSpeed = indoorSensorSpeedMps,
                            timestamp = safeTimestamp,
                            isSegmentStart = isSegStart,
                        )
                    } else {
                        stats.route
                    }

                    stats.copy(
                        totalSeconds = nextSeconds,
                        totalDistanceMeters = nextDistanceMeters,
                        calories = currentCalories,
                        powers = updatedPowers,
                        cadences = updatedCadences,
                        route = updatedRoute,
                    )
                }

                val s = _statistics.value
                if (s.status != RunStatus.ACTIVE) continue

                val def = WorkoutTypeRegistry.getDefinition(s.activityType)
                if (!def.usesGps && def.supportsAutoPause && appSettings?.isAutoPauseEnabled(s.activityType) == true) {
                    val lastPoint = s.route.lastOrNull() ?: LocationPoint(
                        latitude = 0.0,
                        longitude = 0.0,
                        timestamp = Clock.System.now(),
                    )
                    val action = autoPauseEvaluator.evaluateSensorOnlyTick(
                        nowMs = Clock.System.now().toEpochMilliseconds(),
                        sensorSpeedKmh = s.currentSensorSpeedKmh,
                        currentStatus = s.status,
                        samplePoint = lastPoint,
                    )
                    if (action is AutoPauseAction.TriggerAutoPause) {
                        triggerAutoPause()
                        continue
                    }
                }

                appSettings?.let { settings ->
                    notificationEvaluator.evaluateTick(s, settings).forEach { event ->
                        dispatchWorkoutNotification(event)
                    }
                }

                val graphBucket = s.totalSeconds / 10L
                if (graphBucket > lastGraphSentBucket) {
                    lastGraphSentBucket = graphBucket
                    pebbleMessenger?.sendGraphData(s)
                }

                pebbleMessenger?.sendStatistics(s)
                RunState.updateStats(s)
            }
        }
    }

    private fun dispatchWorkoutNotification(event: WorkoutNotificationEvent) {
        when (event) {
            is WorkoutNotificationEvent.TimeIntervalReached -> {
                println("RunTrackerEngine: Triggering Time Notification at ${event.elapsedSeconds}s")
                if (event.shouldAutoLaunchWatchApp) pebbleMessenger?.launchWatchApp()
                if (event.shouldVibrate) pebbleMessenger?.sendNotification(event.pebbleNotificationType)
                scheduleDelayedAutoShowMap(event.autoShowMapDelaySeconds, "time")
            }
            is WorkoutNotificationEvent.DistanceIntervalReached -> {
                println("RunTrackerEngine: Triggering Distance Notification at ${event.totalDistanceMeters}m")
                if (event.shouldAutoLaunchWatchApp) pebbleMessenger?.launchWatchApp()
                if (event.shouldVibrate) pebbleMessenger?.sendNotification(event.pebbleNotificationType)
                scheduleDelayedAutoShowMap(event.autoShowMapDelaySeconds, "dist")
            }
            is WorkoutNotificationEvent.HeartRateInZone -> {
                println("RunTrackerEngine: HR in zone (${event.currentBpm} bpm in ${event.minBpm}..${event.maxBpm} for 3s)")
                pebbleMessenger?.sendNotification(event.pebbleNotificationType)
            }
            is WorkoutNotificationEvent.HeartRateTooHigh -> {
                println("RunTrackerEngine: HR too high (${event.currentBpm} bpm > ${event.maxBpm} bpm, repeat=${event.isRepeat})")
                pebbleMessenger?.sendNotification(event.pebbleNotificationType)
            }
            is WorkoutNotificationEvent.HeartRateTooLow -> {
                println("RunTrackerEngine: HR too low (${event.currentBpm} bpm < ${event.minBpm} bpm, repeat=${event.isRepeat})")
                pebbleMessenger?.sendNotification(event.pebbleNotificationType)
            }
        }
    }

    private fun scheduleDelayedAutoShowMap(delaySeconds: Int, reason: String) {
        if (delaySeconds <= 0) return
        scope.launch {
            delay(delaySeconds * 1000L)
            if (_statistics.value.status == RunStatus.ACTIVE &&
                WorkoutTypeRegistry.getDefinition(_statistics.value.activityType).usesGps
            ) {
                println("RunTrackerEngine: Auto-opening map ${delaySeconds}s after $reason notification")
                openMap()
            }
        }
    }

    internal fun checkHeartRateZoneNotification(currentHr: Int?) {
        val settings = appSettings ?: return
        val event = notificationEvaluator.evaluateHeartRateZone(currentHr, _statistics.value.activityType, settings)
        if (event != null) {
            dispatchWorkoutNotification(event)
        }
    }

    internal fun resetHrZoneState() {
        notificationEvaluator.resetHrZoneState()
    }

    private fun handleNewLocation(location: LocationPoint) {
        if (RunState.status.value == RunStatus.IDLE) return

        val activityType = _statistics.value.activityType
        if (!locationFilter.isAcceptable(
                lastAcceptedRawLocation,
                location,
                activityType,
            )
        ) {
            return
        }
        lastAcceptedRawLocation = location

        if (!_statistics.value.hasGpsFix) {
            _statistics.update {
                it.copy(hasGpsFix = true, currentLocation = location)
            }
            if (isStartPending) {
                start()
            } else if (RunState.status.value == RunStatus.PREPARING) {
                _statistics.update {
                    it.copy(
                        status = RunStatus.READY,
                        currentLocation = location,
                    )
                }
                RunState.setStatus(RunStatus.READY)
                RunState.updateStats(_statistics.value)
                pebbleMessenger?.sendState(
                    RunStatus.READY,
                    _statistics.value,
                )
                resetTimeoutTimer()

                if (appSettings?.isAutoShowMapOnReadyEnabled == true) {
                    val defaultZoom = appSettings.getMapZoomForActivity(activityType)
                    pebbleMessenger?.setMapZoom(defaultZoom)
                    scope.launch {
                        kotlinx.coroutines.delay(600)
                        if (RunState.status.value == RunStatus.READY) {
                            pebbleMessenger?.sendMap(listOf(location), 0, 0)
                        }
                    }
                } else if (pebbleMessenger?.isMapActive == true) {
                    scope.launch {
                        kotlinx.coroutines.delay(600)
                        if (pebbleMessenger?.isMapActive == true) {
                            pebbleMessenger?.sendMap(listOf(location), 0, 0)
                        }
                    }
                }
            }
        } else {
            _statistics.update { it.copy(currentLocation = location) }
            RunState.updateStats(_statistics.value)
        }

        val currentStatus = RunState.status.value
        val statsSnapshot = _statistics.value
        if ((currentStatus == RunStatus.ACTIVE || (currentStatus == RunStatus.PAUSED && statsSnapshot.isAutoPaused)) &&
            appSettings?.isAutoPauseEnabled(statsSnapshot.activityType) == true
        ) {
            val action = autoPauseEvaluator.evaluateGps(
                activityType = statsSnapshot.activityType,
                location = location,
                nowMs = location.timestamp.toEpochMilliseconds(),
                totalDistanceMeters = statsSnapshot.totalDistanceMeters,
                sensorSpeedKmh = statsSnapshot.currentSensorSpeedKmh,
                currentStatus = currentStatus,
            )
            when (action) {
                is AutoPauseAction.TriggerAutoPause -> {
                    triggerAutoPause()
                    return
                }
                is AutoPauseAction.TriggerAutoResume -> {
                    triggerAutoResume(action)
                    return
                }
                AutoPauseAction.None -> {}
            }
        }

        if (currentStatus == RunStatus.PAUSED &&
            !statsSnapshot.isAutoPaused &&
            appSettings?.isManualPauseMoveReminderEnabled == true
        ) {
            val shouldRemind = autoPauseEvaluator.evaluateManualPauseReminder(
                location = location,
                nowMs = location.timestamp.toEpochMilliseconds(),
                sensorSpeedKmh = statsSnapshot.currentSensorSpeedKmh,
            )
            if (shouldRemind) {
                pebbleMessenger?.sendNotification(25, pickManualPauseReminderMessage())
            }
        }

        if (RunState.status.value != RunStatus.ACTIVE) return

        val startTime = _statistics.value.startTime
        if (startTime != null &&
            location.timestamp.toEpochMilliseconds() < startTime.toEpochMilliseconds() - 15_000L
        ) {
            return
        }

        rawLocationWindow.add(location)
        if (rawLocationWindow.size > windowSize) {
            rawLocationWindow.removeAt(0)
        }
        val filteredLocation = locationSmoother.smooth(rawLocationWindow)

        val isSegStart = isResumePending || _statistics.value.route.isEmpty()
        isResumePending = false

        var distanceDelta = 0.0
        var routeLocation = filteredLocation

        val distanceAnchor = lastDistanceLocation
        if (isSegStart || distanceAnchor == null) {
            lastDistanceLocation = filteredLocation
        } else {
            val distanceFromAnchor = LocationUtils.calculateDistance(
                distanceAnchor.latitude,
                distanceAnchor.longitude,
                filteredLocation.latitude,
                filteredLocation.longitude,
            )

            if (locationFilter.shouldAccumulateDistance(
                    distanceAnchor,
                    filteredLocation,
                    distanceFromAnchor,
                )
            ) {
                distanceDelta = distanceFromAnchor
                lastDistanceLocation = filteredLocation
            } else {
                // Keep route coordinates anchored when movement is below the noise floor / stationary,
                // so route-based distances (GPX/FIT, map km markers, splits, 30s pace) stay consistent
                // with totalDistanceMeters while preserving 1Hz sensor/timestamp samples.
                routeLocation = filteredLocation.copy(
                    latitude = distanceAnchor.latitude,
                    longitude = distanceAnchor.longitude,
                )
            }
        }

        val elevationDelta = elevationFilter.process(
            candidate = location,
            isSegmentStart = isSegStart,
        )

        var addedPoint: LocationPoint? = null
        _statistics.update { statsNow ->
            val prevTimestampMs = statsNow.route.lastOrNull()?.timestamp?.toEpochMilliseconds() ?: Long.MIN_VALUE
            val safeTimestampMs = maxOf(routeLocation.timestamp.toEpochMilliseconds(), prevTimestampMs)
            val safeTimestamp = if (safeTimestampMs == routeLocation.timestamp.toEpochMilliseconds()) {
                routeLocation.timestamp
            } else {
                Instant.fromEpochMilliseconds(safeTimestampMs)
            }

            val finalLocation = routeLocation.copy(
                timestamp = safeTimestamp,
                heartRate = location.heartRate ?: statsNow.currentHeartRate,
                cadence = statsNow.currentCadence,
                power = statsNow.currentPower,
                sensorSpeed = statsNow.currentSensorSpeedKmh?.let { it / 3.6 },
                steps = statsNow.steps,
                isSegmentStart = isSegStart,
            )
            addedPoint = finalLocation

            statsNow.copy(
                totalDistanceMeters = statsNow.totalDistanceMeters + distanceDelta,
                totalElevationGain = statsNow.totalElevationGain + elevationDelta,
                route = statsNow.route + finalLocation,
            )
        }
        val latestStats = _statistics.value
        if (!hasAttemptedWeatherFetch) {
            addedPoint?.let { maybeFetchWeather(it) }
        }
        maybeUpdateSkiSummary()
        pebbleMessenger?.sendStatistics(latestStats)
        RunState.updateStats(latestStats)
    }

    /**
     * Re-splits a ski / snowboard track into runs and lift rides, at most every
     * [SKI_ANALYSIS_INTERVAL_MS], off the main thread. When a run has just ended (the next lift
     * is under way), the watch gets a short summary of it in place of a distance lap.
     */
    private fun maybeUpdateSkiSummary() {
        val stats = _statistics.value
        if (!SkiRunAnalyzer.isDownhillActivity(stats.activityType)) return
        val nowMs = Clock.System.now().toEpochMilliseconds()
        if (nowMs - lastSkiAnalysisMs < SKI_ANALYSIS_INTERVAL_MS) return
        if (skiAnalysisJob?.isActive == true) return
        lastSkiAnalysisMs = nowMs

        val route = stats.route
        val sessionStart = stats.startTime
        skiAnalysisJob = scope.launch {
            val summary = withContext(Dispatchers.Default) { SkiRunAnalyzer.analyze(route) }
            // Discard a result that finished after the workout was reset or replaced.
            if (_statistics.value.startTime != sessionStart || RunState.status.value == RunStatus.IDLE) return@launch
            _statistics.update { it.copy(skiSummary = summary) }
            RunState.updateStats(_statistics.value)

            val completed = SkiRunAnalyzer.completedRunCount(summary)
            if (completed > lastAnnouncedSkiRuns) {
                lastAnnouncedSkiRuns = completed
                if (appSettings?.isSkiRunNotificationEnabled == true) {
                    val run = summary.runs[completed - 1]
                    val isMetric = appSettings.isMetric
                    val drop = if (isMetric) run.verticalDropMeters else run.verticalDropMeters * 3.28084
                    val unit = if (isMetric) "m" else "ft"
                    // CMD 11 = double pulse + banner on every watch app version.
                    pebbleMessenger?.sendNotification(11, "RUN ${run.number}  -${drop.toInt()}$unit")
                }
            }
        }
    }

    private var weatherFetchJob: Job? = null
    private var hasAttemptedWeatherFetch: Boolean = false

    private fun maybeFetchWeather(location: LocationPoint) {
        val fetcher = weatherFetcher ?: return
        if (hasAttemptedWeatherFetch) return
        val usesGps = WorkoutTypeRegistry.getDefinition(_statistics.value.activityType).usesGps
        if (!usesGps) return
        if (location.latitude == 0.0 && location.longitude == 0.0) return

        hasAttemptedWeatherFetch = true
        weatherFetchJob?.cancel()
        weatherFetchJob = scope.launch {
            val snapshot = try {
                fetcher.fetchCurrentWeather(location.latitude, location.longitude)
            } catch (_: Exception) {
                null
            } ?: return@launch

            val currentStatus = RunState.status.value
            if (currentStatus == RunStatus.IDLE || currentStatus == RunStatus.RESULT) return@launch

            _statistics.update { stats ->
                stats.copy(
                    weatherCondition = stats.weatherCondition ?: snapshot.condition.name,
                    temperatureC = stats.temperatureC ?: snapshot.temperatureC,
                    windSpeedMs = stats.windSpeedMs ?: snapshot.windSpeedMs,
                    windDirectionDeg = stats.windDirectionDeg ?: snapshot.windDirectionDeg,
                )
            }
            RunState.updateStats(_statistics.value)
        }
    }

    private fun resetTimeoutTimer() {
        val currentStatus = RunState.status.value
        if (currentStatus != RunStatus.PREPARING && currentStatus != RunStatus.READY) return
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(5 * 60 * 1000L)
            println("RunTrackerEngine: Timeout reached in PREPARING/READY (5 min). Resetting to IDLE.")
            reset()
            onTimeout?.invoke()
        }
    }
}
