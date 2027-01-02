package hag1987haaa.pebble.iron.domain.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.BiologicalSex
import hag1987haaa.pebble.iron.domain.model.CalorieProfile
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlinx.datetime.yearsUntil

class AppSettings {
    var isMusicControlEnabled: Boolean = false
    var isMusicSwipeInverted: Boolean = false
    var isTouchControlEnabled: Boolean = false
    private val _isMapSwipePanEnabled = MutableStateFlow(value = true)
    val isMapSwipePanEnabledFlow: StateFlow<Boolean> = _isMapSwipePanEnabled.asStateFlow()
    var isMapSwipePanEnabled: Boolean
        get() = _isMapSwipePanEnabled.value
        set(value) { _isMapSwipePanEnabled.value = value }

    private val _isMapHeadingUp = MutableStateFlow(value = false)
    val isMapHeadingUpFlow: StateFlow<Boolean> = _isMapHeadingUp.asStateFlow()
    var isMapHeadingUp: Boolean
        get() = _isMapHeadingUp.value
        set(value) {
            _isMapHeadingUp.value = value
            save()
        }

    // 距離通知（オートラップ）用
    private val _isDistNotificationVibrationEnabled = MutableStateFlow(value = true)
    val isDistNotificationVibrationEnabledFlow: StateFlow<Boolean> = _isDistNotificationVibrationEnabled.asStateFlow()
    var isDistNotificationVibrationEnabled: Boolean
        get() = _isDistNotificationVibrationEnabled.value
        set(value) {
            _isDistNotificationVibrationEnabled.value = value
            save()
        }

    private val _autoShowMapAfterDistNotificationSeconds = MutableStateFlow(value = 0)
    val autoShowMapAfterDistNotificationSecondsFlow: StateFlow<Int> = _autoShowMapAfterDistNotificationSeconds.asStateFlow()
    var autoShowMapAfterDistNotificationSeconds: Int
        get() = _autoShowMapAfterDistNotificationSeconds.value
        set(value) {
            _autoShowMapAfterDistNotificationSeconds.value = value
            save()
        }

    // 時間通知（インターバル）用
    private val _isTimeNotificationVibrationEnabled = MutableStateFlow(value = true)
    val isTimeNotificationVibrationEnabledFlow: StateFlow<Boolean> = _isTimeNotificationVibrationEnabled.asStateFlow()
    var isTimeNotificationVibrationEnabled: Boolean
        get() = _isTimeNotificationVibrationEnabled.value
        set(value) {
            _isTimeNotificationVibrationEnabled.value = value
            save()
        }

    private val _autoShowMapAfterTimeNotificationSeconds = MutableStateFlow(value = 0)
    val autoShowMapAfterTimeNotificationSecondsFlow: StateFlow<Int> = _autoShowMapAfterTimeNotificationSeconds.asStateFlow()
    var autoShowMapAfterTimeNotificationSeconds: Int
        get() = _autoShowMapAfterTimeNotificationSeconds.value
        set(value) {
            _autoShowMapAfterTimeNotificationSeconds.value = value
            save()
        }

    // 心拍ゾーン通知用
    private val defaultHrZoneEnabled: Map<String, Boolean> = ActivityType.entries.associate {
        it.name to false
    }

    private val _activityHrZoneEnabled = MutableStateFlow<Map<String, Boolean>>(defaultHrZoneEnabled)
    val activityHrZoneEnabledFlow: StateFlow<Map<String, Boolean>> = _activityHrZoneEnabled.asStateFlow()
    var activityHrZoneEnabled: Map<String, Boolean>
        get() = _activityHrZoneEnabled.value
        set(value) {
            _activityHrZoneEnabled.value = value
            _isHrZoneNotificationEnabled.value = value.values.any { it }
            save()
        }

    fun isHrZoneNotificationEnabled(type: ActivityType): Boolean =
        activityHrZoneEnabled[type.name] ?: false

    fun setHrZoneNotificationEnabled(type: ActivityType, enabled: Boolean) {
        val newMap = activityHrZoneEnabled.toMutableMap()
        newMap[type.name] = enabled
        activityHrZoneEnabled = newMap
    }

    // オートポーズ設定（種別ごと、全種別デフォルト OFF）
    private val defaultAutoPauseEnabled: Map<String, Boolean> = ActivityType.entries.associate {
        it.name to false
    }

    private val _activityAutoPauseEnabled = MutableStateFlow<Map<String, Boolean>>(defaultAutoPauseEnabled)
    val activityAutoPauseEnabledFlow: StateFlow<Map<String, Boolean>> = _activityAutoPauseEnabled.asStateFlow()
    var activityAutoPauseEnabled: Map<String, Boolean>
        get() = _activityAutoPauseEnabled.value
        set(value) {
            _activityAutoPauseEnabled.value = value
            save()
        }

    fun isAutoPauseEnabled(type: ActivityType): Boolean {
        if (!WorkoutTypeRegistry.getDefinition(type).supportsAutoPause) return false
        return activityAutoPauseEnabled[type.name] ?: false
    }

    fun setAutoPauseEnabled(type: ActivityType, enabled: Boolean) {
        val newMap = activityAutoPauseEnabled.toMutableMap()
        newMap[type.name] = enabled
        activityAutoPauseEnabled = newMap
    }

    // マニュアルポーズ中に動き出した際のリマインド通知 ("Are you ready? ;-)")
    private val _isManualPauseMoveReminderEnabled = MutableStateFlow(true)
    val isManualPauseMoveReminderEnabledFlow: StateFlow<Boolean> = _isManualPauseMoveReminderEnabled.asStateFlow()
    var isManualPauseMoveReminderEnabled: Boolean
        get() = _isManualPauseMoveReminderEnabled.value
        set(value) {
            _isManualPauseMoveReminderEnabled.value = value
            save()
        }

    // 下位互換用（1つでも有効なら true、代入時は全種別を一括更新）
    private val _isHrZoneNotificationEnabled = MutableStateFlow(value = false)
    val isHrZoneNotificationEnabledFlow: StateFlow<Boolean> = _isHrZoneNotificationEnabled.asStateFlow()
    var isHrZoneNotificationEnabled: Boolean
        get() = _activityHrZoneEnabled.value.values.any { it }
        set(value) {
            _activityHrZoneEnabled.value = ActivityType.entries.associate { it.name to value }
            _isHrZoneNotificationEnabled.value = value
            save()
        }

    private val defaultHrZoneMins: Map<String, Int> = ActivityType.entries.associate {
        it.name to WorkoutTypeRegistry.getDefinition(it).watchDefaults.hrZoneMin
    }

    private val defaultHrZoneMaxs: Map<String, Int> = ActivityType.entries.associate {
        it.name to WorkoutTypeRegistry.getDefinition(it).watchDefaults.hrZoneMax
    }

    private val _activityHrZoneMins = MutableStateFlow<Map<String, Int>>(defaultHrZoneMins)
    val activityHrZoneMinsFlow: StateFlow<Map<String, Int>> = _activityHrZoneMins.asStateFlow()
    var activityHrZoneMins: Map<String, Int>
        get() = _activityHrZoneMins.value
        set(value) {
            _activityHrZoneMins.value = value
            save()
        }

    private val _activityHrZoneMaxs = MutableStateFlow<Map<String, Int>>(defaultHrZoneMaxs)
    val activityHrZoneMaxsFlow: StateFlow<Map<String, Int>> = _activityHrZoneMaxs.asStateFlow()
    var activityHrZoneMaxs: Map<String, Int>
        get() = _activityHrZoneMaxs.value
        set(value) {
            _activityHrZoneMaxs.value = value
            save()
        }

    fun getHrZoneMin(type: ActivityType): Int = activityHrZoneMins[type.name] ?: defaultHrZoneMins[type.name] ?: 120
    fun getHrZoneMax(type: ActivityType): Int = activityHrZoneMaxs[type.name] ?: defaultHrZoneMaxs[type.name] ?: 160

    fun setHrZoneMin(type: ActivityType, min: Int) {
        val clampedMin = min.coerceIn(50, 190)
        val currentMax = getHrZoneMax(type)
        val newMax = if (currentMax < clampedMin + 30) (clampedMin + 30).coerceAtMost(220) else currentMax
        
        val newMins = activityHrZoneMins.toMutableMap()
        newMins[type.name] = clampedMin
        _activityHrZoneMins.value = newMins

        if (newMax != currentMax) {
            val newMaxs = activityHrZoneMaxs.toMutableMap()
            newMaxs[type.name] = newMax
            _activityHrZoneMaxs.value = newMaxs
        }
        save()
    }

    fun setHrZoneMax(type: ActivityType, max: Int) {
        val clampedMax = max.coerceIn(80, 220)
        val currentMin = getHrZoneMin(type)
        val newMin = if (currentMin > clampedMax - 30) (clampedMax - 30).coerceAtLeast(50) else currentMin
        
        val newMaxs = activityHrZoneMaxs.toMutableMap()
        newMaxs[type.name] = clampedMax
        _activityHrZoneMaxs.value = newMaxs

        if (newMin != currentMin) {
            val newMins = activityHrZoneMins.toMutableMap()
            newMins[type.name] = newMin
            _activityHrZoneMins.value = newMins
        }
        save()
    }

    fun setHrZoneRange(type: ActivityType, min: Int, max: Int) {
        val clampedMin = min.coerceIn(50, 190)
        val clampedMax = max.coerceIn((clampedMin + 30).coerceAtMost(220), 220)
        val newMins = activityHrZoneMins.toMutableMap()
        val newMaxs = activityHrZoneMaxs.toMutableMap()
        newMins[type.name] = clampedMin
        newMaxs[type.name] = clampedMax
        _activityHrZoneMins.value = newMins
        _activityHrZoneMaxs.value = newMaxs
        save()
    }

    // 下位互換用（RUNNINGを基準とする）
    var hrZoneMinBpm: Int
        get() = getHrZoneMin(ActivityType.RUNNING)
        set(value) { setHrZoneMin(ActivityType.RUNNING, value) }

    var hrZoneMaxBpm: Int
        get() = getHrZoneMax(ActivityType.RUNNING)
        set(value) { setHrZoneMax(ActivityType.RUNNING, value) }

    private val _hrZoneOutDurationSeconds = MutableStateFlow(value = 10)
    val hrZoneOutDurationSecondsFlow: StateFlow<Int> = _hrZoneOutDurationSeconds.asStateFlow()
    var hrZoneOutDurationSeconds: Int
        get() = _hrZoneOutDurationSeconds.value
        set(value) {
            _hrZoneOutDurationSeconds.value = value
            save()
        }

    private val _hrZoneRepeatIntervalSeconds = MutableStateFlow(value = 20)
    val hrZoneRepeatIntervalSecondsFlow: StateFlow<Int> = _hrZoneRepeatIntervalSeconds.asStateFlow()
    var hrZoneRepeatIntervalSeconds: Int
        get() = _hrZoneRepeatIntervalSeconds.value
        set(value) {
            _hrZoneRepeatIntervalSeconds.value = value
            save()
        }

    // 下位互換用
    var isNotificationVibrationEnabled: Boolean
        get() = _isDistNotificationVibrationEnabled.value
        set(value) {
            _isDistNotificationVibrationEnabled.value = value
            _isTimeNotificationVibrationEnabled.value = value
            save()
        }

    var autoShowMapAfterNotificationSeconds: Int
        get() = _autoShowMapAfterDistNotificationSeconds.value
        set(value) {
            _autoShowMapAfterDistNotificationSeconds.value = value
            _autoShowMapAfterTimeNotificationSeconds.value = value
            save()
        }
    
    // ボタン長押しアクション設定
    var isLongPressEnabled: Boolean = false
    var upLongPressMode: LongPressMode = LongPressMode.MUSIC
    var selectLongPressMode: LongPressMode = LongPressMode.MUSIC
    var downLongPressMode: LongPressMode = LongPressMode.MUSIC

    // 音声メモ（ディクテーション）のスタンプ項目・通知設定
    var voiceMemoIncludeClockTime: Boolean = true
    var voiceMemoIncludeElapsedTime: Boolean = true
    var voiceMemoIncludeDistance: Boolean = true
    var isVoiceMemoNotificationEnabled: Boolean = true

    // 自動化・外部アプリ連携設定 (INTENTモード時に使用)
    var isAutomationEnabled: Boolean = false
    var isCommand50Enabled: Boolean = true
    var isCommand51Enabled: Boolean = true
    var isCommand52Enabled: Boolean = true

    // 音声アシスタント連携 (Google Assistant / Siri 等)
    // プライバシー保護のため初期値は無効 (false)
    private val _isAssistantIntegrationEnabled = MutableStateFlow(value = false)
    val isAssistantIntegrationEnabledFlow: StateFlow<Boolean> = _isAssistantIntegrationEnabled.asStateFlow()
    var isAssistantIntegrationEnabled: Boolean
        get() = _isAssistantIntegrationEnabled.value
        set(value) {
            _isAssistantIntegrationEnabled.value = value
            save()
        }

    // Intervals.icu 連携（BYOK / 実験的機能・プライバシー保護のため初期値は完全無効 false）
    // API キー自体は SecretStorage (AndroidKeyStore) のみに保存し、AppSettings には保持しない
    private val _isIntervalsIcuEnabled = MutableStateFlow(value = false)
    val isIntervalsIcuEnabledFlow: StateFlow<Boolean> = _isIntervalsIcuEnabled.asStateFlow()
    var isIntervalsIcuEnabled: Boolean
        get() = _isIntervalsIcuEnabled.value
        set(value) {
            _isIntervalsIcuEnabled.value = value
            save()
        }

    private val _isIntervalsIcuAutoSyncEnabled = MutableStateFlow(value = false)
    val isIntervalsIcuAutoSyncEnabledFlow: StateFlow<Boolean> = _isIntervalsIcuAutoSyncEnabled.asStateFlow()
    var isIntervalsIcuAutoSyncEnabled: Boolean
        get() = _isIntervalsIcuAutoSyncEnabled.value
        set(value) {
            _isIntervalsIcuAutoSyncEnabled.value = value
            save()
        }
    
    // アプリ配色テーマ（システム / ライト / ダーク / AMOLED）
    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeModeFlow: StateFlow<ThemeMode> = _themeMode.asStateFlow()
    var themeMode: ThemeMode
        get() = _themeMode.value
        set(value) {
            _themeMode.value = value
            save()
        }

    private val _isPrivacyMapModeEnabled = MutableStateFlow(value = false)
    val isPrivacyMapModeEnabledFlow: StateFlow<Boolean> = _isPrivacyMapModeEnabled.asStateFlow()
    var isPrivacyMapModeEnabled: Boolean
        get() = _isPrivacyMapModeEnabled.value
        set(value) { _isPrivacyMapModeEnabled.value = value }

    // 詳細画面でのマップ固定表示設定
    private val _isDetailMapPinned = MutableStateFlow(value = false)
    val isDetailMapPinnedFlow: StateFlow<Boolean> = _isDetailMapPinned.asStateFlow()
    var isDetailMapPinned: Boolean
        get() = _isDetailMapPinned.value
        set(value) {
            _isDetailMapPinned.value = value
            save()
        }

    // スキー / スノーボード: OpenStreetMap からゲレンデ名・難易度・リフトを取得する
    private val _isOsmPisteLookupEnabled = MutableStateFlow(value = true)
    val isOsmPisteLookupEnabledFlow: StateFlow<Boolean> = _isOsmPisteLookupEnabled.asStateFlow()
    var isOsmPisteLookupEnabled: Boolean
        get() = _isOsmPisteLookupEnabled.value
        set(value) {
            _isOsmPisteLookupEnabled.value = value
            save()
        }

    // スキー / スノーボード: 滑走（ラン）終了ごとに Pebble へ通知（距離ラップ通知の代わり）
    private val _isSkiRunNotificationEnabled = MutableStateFlow(value = true)
    val isSkiRunNotificationEnabledFlow: StateFlow<Boolean> = _isSkiRunNotificationEnabled.asStateFlow()
    var isSkiRunNotificationEnabled: Boolean
        get() = _isSkiRunNotificationEnabled.value
        set(value) {
            _isSkiRunNotificationEnabled.value = value
            save()
        }

    private val _isAutoShowMapOnReadyEnabled = MutableStateFlow(value = false)
    val isAutoShowMapOnReadyEnabledFlow: StateFlow<Boolean> = _isAutoShowMapOnReadyEnabled.asStateFlow()
    var isAutoShowMapOnReadyEnabled: Boolean
        get() = _isAutoShowMapOnReadyEnabled.value
        set(value) { _isAutoShowMapOnReadyEnabled.value = value }

    /**
     * アクティビティ種別ごとのマップ拡大率（ズームレベル 11..18）
     * デフォルト値は WorkoutTypeRegistry の watchDefaults.mapZoom で定義。
     */
    private val _activityMapZooms = MutableStateFlow<Map<String, Int>>(
        ActivityType.entries.associate {
            it.name to WorkoutTypeRegistry.getDefinition(it).watchDefaults.mapZoom
        }
    )
    val activityMapZoomsFlow: StateFlow<Map<String, Int>> = _activityMapZooms.asStateFlow()
    var activityMapZooms: Map<String, Int>
        get() = _activityMapZooms.value
        set(value) {
            _activityMapZooms.value = value
            save()
        }

    fun getMapZoomForActivity(type: ActivityType): Int {
        return activityMapZooms[type.name] ?: WorkoutTypeRegistry.getDefinition(type).watchDefaults.mapZoom
    }

    fun setMapZoomForActivity(type: ActivityType, zoom: Int) {
        val clamped = zoom.coerceIn(11, 18)
        val current = getMapZoomForActivity(type)
        if (current != clamped) {
            val newMap = activityMapZooms.toMutableMap()
            newMap[type.name] = clamped
            activityMapZooms = newMap
        }
    }

    private val _mapRouteColor = MutableStateFlow(MapColorPreset.RED)
    val mapRouteColorFlow: StateFlow<MapColorPreset> = _mapRouteColor.asStateFlow()
    var mapRouteColor: MapColorPreset
        get() = _mapRouteColor.value
        set(value) {
            _mapRouteColor.value = value
            save()
        }

    private val _mapPlannedColor = MutableStateFlow(MapColorPreset.YELLOW)
    val mapPlannedColorFlow: StateFlow<MapColorPreset> = _mapPlannedColor.asStateFlow()
    var mapPlannedColor: MapColorPreset
        get() = _mapPlannedColor.value
        set(value) {
            _mapPlannedColor.value = value
            save()
        }

    private val _mapLocationColor = MutableStateFlow(MapColorPreset.GREEN)
    val mapLocationColorFlow: StateFlow<MapColorPreset> = _mapLocationColor.asStateFlow()
    var mapLocationColor: MapColorPreset
        get() = _mapLocationColor.value
        set(value) {
            _mapLocationColor.value = value
            save()
        }

    private val _mapAutoCloseTimeoutSeconds = MutableStateFlow(value = 10)
    val mapAutoCloseTimeoutSecondsFlow: StateFlow<Int> = _mapAutoCloseTimeoutSeconds.asStateFlow()
    var mapAutoCloseTimeoutSeconds: Int
        get() = _mapAutoCloseTimeoutSeconds.value
        set(value) { _mapAutoCloseTimeoutSeconds.value = value }

    /**
     * 中段表示（Mid Data）の設定
     * 0: Pace, 1: Distance, 2: Steps, 3: Altitude, 4: HR, 5: Calories, 7: Avg Pace, 8: Current Speed, 9: Clock, 10: Gain, 11: Cadence, 25: Avg Speed, 99: Cockpit
     */
    companion object {
        /** Every activity type that existed before Iron tracked which types an install had seen. */
        val LEGACY_ACTIVITY_TYPES: List<String> = listOf(
            "RUNNING", "WALKING", "CYCLING", "HIKING", "KAYAKING", "ROWING", "OTHER",
            "TRAIL_RUNNING", "MTB", "SKIING", "SNOWBOARDING", "SUP", "INLINE_SKATING",
            "TREADMILL", "INDOOR_CYCLING", "STRENGTH_TRAINING", "CLIMBING", "BOULDERING",
        )

        fun getDefaultMidTypes(activityType: ActivityType): List<Int> {
            return WorkoutTypeRegistry.getDefinition(activityType).watchDefaults.midTypes
        }

        fun getDefaultLowerTypes(activityType: ActivityType): List<Int> {
            return WorkoutTypeRegistry.getDefinition(activityType).watchDefaults.lowerTypes
        }
    }

    private val defaultActivityMidTypes: Map<String, List<Int>> = ActivityType.entries.associate {
        it.name to getDefaultMidTypes(it)
    }

    private val defaultActivityLowerTypes: Map<String, List<Int>> = ActivityType.entries.associate {
        it.name to getDefaultLowerTypes(it)
    }

    private val _activityMidTypes = MutableStateFlow<Map<String, List<Int>>>(defaultActivityMidTypes)
    val activityMidTypesFlow: StateFlow<Map<String, List<Int>>> = _activityMidTypes.asStateFlow()
    var activityMidTypes: Map<String, List<Int>>
        get() = _activityMidTypes.value
        set(value) {
            _activityMidTypes.value = value
            save()
        }

    private val _activityLowerTypes = MutableStateFlow<Map<String, List<Int>>>(defaultActivityLowerTypes)
    val activityLowerTypesFlow: StateFlow<Map<String, List<Int>>> = _activityLowerTypes.asStateFlow()
    var activityLowerTypes: Map<String, List<Int>>
        get() = _activityLowerTypes.value
        set(value) {
            _activityLowerTypes.value = value
            save()
        }

    fun getMidTypes(activityType: ActivityType): List<Int> {
        return activityMidTypes[activityType.name] ?: getDefaultMidTypes(activityType)
    }

    fun setMidTypes(activityType: ActivityType, types: List<Int>) {
        val current = activityMidTypes.toMutableMap()
        current[activityType.name] = types
        activityMidTypes = current
    }

    fun resetMidTypes(activityType: ActivityType) {
        setMidTypes(activityType, getDefaultMidTypes(activityType))
    }

    fun getLowerTypes(activityType: ActivityType): List<Int> {
        return activityLowerTypes[activityType.name] ?: getDefaultLowerTypes(activityType)
    }

    fun setLowerTypes(activityType: ActivityType, types: List<Int>) {
        val current = activityLowerTypes.toMutableMap()
        current[activityType.name] = types
        activityLowerTypes = current
    }

    fun resetLowerTypes(activityType: ActivityType) {
        setLowerTypes(activityType, getDefaultLowerTypes(activityType))
    }

    var enabledMidTypes: List<Int>
        get() = getMidTypes(ActivityType.RUNNING)
        set(value) {
            setMidTypes(ActivityType.RUNNING, value)
        }

    var enabledLowerTypes: List<Int>
        get() = getLowerTypes(ActivityType.RUNNING)
        set(value) {
            setLowerTypes(ActivityType.RUNNING, value)
        }
    var lastMidId: Int = -1
    var lastLowerId: Int = -1
    var isMetric: Boolean = true
    var bodyUnit: BodyUnit = BodyUnit.METRIC
    var temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS
    var windSpeedUnit: WindSpeedUnit = WindSpeedUnit.MS

    fun applyUnitPreset(metric: Boolean) {
        isMetric = metric
        bodyUnit = if (metric) BodyUnit.METRIC else BodyUnit.IMPERIAL
        temperatureUnit = if (metric) TemperatureUnit.CELSIUS else TemperatureUnit.FAHRENHEIT
        windSpeedUnit = if (metric) WindSpeedUnit.MS else WindSpeedUnit.MPH
    }
    var userWeightKg: Float = 70.0f
    // Optional body data; null = not set. Out-of-range values are ignored by the calorie model.
    var userHeightCm: Float? = null
    var userBodyFatPct: Float? = null
    var userRestingHr: Int? = null
    var userBmrKcalPerDay: Float? = null
    var userSex: BiologicalSex = BiologicalSex.MALE
    var userBirthDate: LocalDate? = null
    var paceRunningCalories: Boolean = false

    fun userAgeYears(today: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())): Int? =
        userBirthDate?.yearsUntil(today)?.takeIf { it in 5..120 }

    fun calorieProfile(): CalorieProfile = CalorieProfile(
        weightKg = userWeightKg,
        sex = userSex,
        ageYears = userAgeYears() ?: CalorieProfile.DEFAULT_AGE_YEARS,
        heightCm = userHeightCm?.toDouble(),
        bodyFatPct = userBodyFatPct?.toDouble(),
        restingHr = userRestingHr,
        bmrKcalPerDay = userBmrKcalPerDay?.toDouble(),
        paceRunningCalories = paceRunningCalories,
    )
    var hasAskedHealthConnectOnboarding: Boolean = false
    var appVersion: String = "2.1.3"
    
    private val _pebblePlatform = MutableStateFlow<String?>(value = null)
    val pebblePlatformFlow: StateFlow<String?> = _pebblePlatform.asStateFlow()
    var pebblePlatform: String?
        get() = _pebblePlatform.value
        set(value) { _pebblePlatform.value = value }

    /**
     * ウォッチ側に表示するグラフの順序と有効無効の設定
     * 0: Pace/Speed (Dist based)
     * 1: Distance
     * 2: Steps
     * 3: Altitude
     * 4: Heart Rate
     * 5: Calories
     */
    var enabledGraphTypes: List<Int> = listOf(0, 1, 2, 3, 4, 5)

    /**
     * 自動通知設定 (0.0 は無効, 1.0 は 1km または 1mi)
     */
    var notificationDistanceStep: Float = 1.0f 
    var notificationTimeSeconds: Int = 0
    var isAutoLaunchOnDistanceNotificationEnabled: Boolean = false // 距離通知時にIronを強制起動
    var isAutoLaunchOnTimeNotificationEnabled: Boolean = false // 時間通知時にIronを強制起動

    // 自動エクスポート設定
    var isAutoExportTcxEnabled: Boolean = false
    var isAutoExportGpxEnabled: Boolean = false
    var isAutoExportFitEnabled: Boolean = false
    var autoExportTcxUri: String? = null
    var autoExportGpxUri: String? = null
    var autoExportFitUri: String? = null

    // 心拍サンプリング間隔 (0: システムデフォルト, 1, 10, 30, etc.)
    var hrSamplingInterval: Int = 0

    // 表示するワークアウト種別と並び順（Pebbleピッカー & ホーム画面のドロップダウンに反映）
    // Enum order, except Downhill Skiing (appended to the enum) sits next to XC Skiing.
    private val defaultEnabledActivityTypes: List<String> = ActivityType.entries
        .filter { it != ActivityType.DOWNHILL_SKIING }
        .flatMap { if (it == ActivityType.SKIING) listOf(ActivityType.DOWNHILL_SKIING, it) else listOf(it) }
        .map { it.name }
    private val _enabledActivityTypes = MutableStateFlow<List<String>>(defaultEnabledActivityTypes)
    val enabledActivityTypesFlow: StateFlow<List<String>> = _enabledActivityTypes.asStateFlow()
    var enabledActivityTypes: List<String>
        get() = _enabledActivityTypes.value
        set(value) {
            val validNames = ActivityType.entries.map { it.name }.toSet()
            val sanitized = value.filter { it in validNames }.distinct()
            if (sanitized.isNotEmpty()) {
                _enabledActivityTypes.value = sanitized
                save()
            }
        }

    fun getOrderedEnabledActivityTypes(): List<ActivityType> {
        val list = enabledActivityTypes.mapNotNull { name ->
            ActivityType.entries.find { it.name == name }
        }
        return list.ifEmpty { ActivityType.entries }
    }

    fun setOrderedEnabledActivityTypes(types: List<ActivityType>) {
        if (types.isEmpty()) return
        enabledActivityTypes = types.map { it.name }
    }

    fun resetEnabledActivityTypes() {
        enabledActivityTypes = defaultEnabledActivityTypes
    }

    /** Activity types this install has already offered (persisted), so newly added types can be enabled once. */
    var knownActivityTypes: List<String> = emptyList()

    /**
     * Adds activity types introduced by an app update to the end of a saved activity list, so
     * they show up without the user hunting for them; types the user later disables stay off.
     * Returns true when the settings changed and should be saved.
     */
    fun enableNewlyAddedActivityTypes(): Boolean {
        val all = ActivityType.entries.map { it.name }
        val known = knownActivityTypes.ifEmpty { LEGACY_ACTIVITY_TYPES }.toSet()
        val added = all.filter { it !in known && it !in _enabledActivityTypes.value }
        val knownChanged = knownActivityTypes != all
        knownActivityTypes = all
        if (added.isNotEmpty()) _enabledActivityTypes.value = _enabledActivityTypes.value + added
        return knownChanged || added.isNotEmpty()
    }

    // 最後に使用したアクティビティ種別
    var lastActivityType: String = ActivityType.RUNNING.name

    // 最後に使用した表示インデックス
    var lastGraphTypeId: Int = -1

    // 最後に開いていたタブの状態
    var lastMainTab: Int = 0
    var lastSettingsTabName: String = "PHONE"
    var lastHistoryViewModeName: String = "SCROLL"

    // 履歴カレンダーの週の始まり（false = 月曜, true = 日曜）
    private val _weekStartsOnSunday = MutableStateFlow(false)
    val weekStartsOnSundayFlow: StateFlow<Boolean> = _weekStartsOnSunday.asStateFlow()
    var weekStartsOnSunday: Boolean
        get() = _weekStartsOnSunday.value
        set(value) { _weekStartsOnSunday.value = value }

    // BLE センサー設定
    var bleHeartRateDeviceAddress: String? = null // 下位互換用（現在選択中または最後に繋がったもの）
    var bleHeartRateDeviceName: String? = null
    var registeredBleHrDevices: List<String> = emptyList() // "address|name" のリスト
    var preferredBleHrAddress: String? = null // 明示的に固定されたデバイスのアドレス
    var isBleHeartRateEnabled: Boolean = false
    var preferBleHeartRate: Boolean = true // BLEセンサーがある場合はPebbleより優先する

    // BLE CSC (Cycling Speed & Cadence)
    var isBleCscEnabled: Boolean = false
    var bleCscDeviceAddress: String? = null
    var bleCscDeviceName: String? = null
    var registeredBleCscDevices: List<String> = emptyList()
    var preferredBleCscAddress: String? = null
    var wheelCircumferenceMm: Int = 2105 // デフォルト 700x25C (2105mm)

    // BLE Cycling Power
    var isBlePowerEnabled: Boolean = false
    var blePowerDeviceAddress: String? = null
    var blePowerDeviceName: String? = null
    var registeredBlePowerDevices: List<String> = emptyList()
    var preferredBlePowerAddress: String? = null

    // 保存済みGPXコース一覧（最大20個）
    private val _savedGpxCourses = MutableStateFlow<List<hag1987haaa.pebble.iron.util.GpxCourse>>(emptyList())
    val savedGpxCoursesFlow: StateFlow<List<hag1987haaa.pebble.iron.util.GpxCourse>> = _savedGpxCourses.asStateFlow()
    var savedGpxCourses: List<hag1987haaa.pebble.iron.util.GpxCourse>
        get() = _savedGpxCourses.value
        set(value) {
            _savedGpxCourses.value = value
            save()
        }

    // コックピット2x2表示（中断中・終了画面・計測中DETAIL 共通）の4スロット設定（左上, 右上, 左下, 右下）
    private val _cockpitSlots = MutableStateFlow(CockpitSlotType.DEFAULT_SLOTS)
    val cockpitSlotsFlow: StateFlow<List<Int>> = _cockpitSlots.asStateFlow()
    var cockpitSlots: List<Int>
        get() = _cockpitSlots.value
        set(value) {
            _cockpitSlots.value = CockpitSlotType.normalizeSlots(value)
            save()
        }

    fun setCockpitSlot(index: Int, slotId: Int) {
        if (index !in 0 until CockpitSlotType.SLOT_COUNT) return
        val updated = _cockpitSlots.value.toMutableList()
        updated[index] = CockpitSlotType.fromId(slotId).id
        cockpitSlots = updated
    }

    fun resetCockpitSlots() {
        cockpitSlots = CockpitSlotType.DEFAULT_SLOTS
    }

    // アクティビティ別のコックピット設定（未設定の種目は上の共通設定を使う）
    private val _activityCockpitSlots = MutableStateFlow<Map<String, List<Int>>>(emptyMap())
    val activityCockpitSlotsFlow: StateFlow<Map<String, List<Int>>> = _activityCockpitSlots.asStateFlow()
    var activityCockpitSlots: Map<String, List<Int>>
        get() = _activityCockpitSlots.value
        set(value) {
            val validNames = ActivityType.entries.map { it.name }.toSet()
            _activityCockpitSlots.value = value
                .filterKeys { it in validNames }
                .mapValues { (_, slots) -> CockpitSlotType.normalizeSlots(slots) }
            save()
        }

    /** Cockpit slots for [activityType]: its own layout if it has one, otherwise the shared one. */
    fun getCockpitSlots(activityType: ActivityType): List<Int> =
        _activityCockpitSlots.value[activityType.name] ?: cockpitSlots

    fun hasCustomCockpitSlots(activityType: ActivityType): Boolean =
        _activityCockpitSlots.value.containsKey(activityType.name)

    /** Changes one slot of [activityType]'s layout, starting it from the shared layout if needed. */
    fun setCockpitSlot(activityType: ActivityType, index: Int, slotId: Int) {
        if (index !in 0 until CockpitSlotType.SLOT_COUNT) return
        val updated = getCockpitSlots(activityType).toMutableList()
        updated[index] = CockpitSlotType.fromId(slotId).id
        activityCockpitSlots = activityCockpitSlots + (activityType.name to updated)
    }

    /** Drops [activityType]'s own layout so it follows the shared one again. */
    fun clearCockpitSlots(activityType: ActivityType) {
        if (!hasCustomCockpitSlots(activityType)) return
        activityCockpitSlots = activityCockpitSlots - activityType.name
    }

    // バックアップ復元などの一括更新を ViewModel へ通知するリビジョンカウンタ
    private val _settingsRevision = MutableStateFlow(0)
    val settingsRevisionFlow: StateFlow<Int> = _settingsRevision.asStateFlow()

    fun notifyBulkSettingsRestored() {
        _settingsRevision.value += 1
    }

    // プラットフォーム固有の保存処理用コールバック
    var onSettingsChanged: (() -> Unit)? = null

    fun save() {
        onSettingsChanged?.invoke()
    }
}
