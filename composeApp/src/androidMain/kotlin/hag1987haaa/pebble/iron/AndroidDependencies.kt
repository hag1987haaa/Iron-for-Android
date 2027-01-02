package hag1987haaa.pebble.iron

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import hag1987haaa.pebble.iron.data.repository.SqlRunRepository
import hag1987haaa.pebble.iron.db.DatabaseDriverFactory
import hag1987haaa.pebble.iron.db.PebbleTrackerDatabase
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.settings.MapColorPreset
import hag1987haaa.pebble.iron.util.toActivePlannedPoints
import kotlinx.serialization.encodeToString
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.WorkoutTypeRegistry
import hag1987haaa.pebble.iron.domain.tracker.RunTrackerEngine
import hag1987haaa.pebble.iron.health.HealthConnectManager
import hag1987haaa.pebble.iron.security.AndroidKeyStoreSecretStorage
import hag1987haaa.pebble.iron.sync.IntervalsIcuSyncManager
import hag1987haaa.pebble.iron.location.AndroidLocationTracker
import hag1987haaa.pebble.iron.pebble.AndroidPebbleMessenger
import hag1987haaa.pebble.iron.ble.AndroidBleScanner
import hag1987haaa.pebble.iron.ble.AndroidBleHeartRateManager
import hag1987haaa.pebble.iron.ble.AndroidBleCscManager
import hag1987haaa.pebble.iron.ble.AndroidBlePowerManager
import hag1987haaa.pebble.iron.assistant.AppFunctionManager
import kotlinx.coroutines.MainScope
import androidx.compose.ui.graphics.asImageBitmap

@SuppressLint("StaticFieldLeak")
object AndroidDependencies {
    private const val PREF_DOWNHILL_TYPE_OFFERED = "downhill_skiing_type_offered"

    private var isInitialized = false
    private var _healthConnectManager: HealthConnectManager? = null
    private var _intervalsIcuSyncManager: IntervalsIcuSyncManager? = null

    val healthConnectManager: HealthConnectManager
        get() = _healthConnectManager ?: throw IllegalStateException("AndroidDependencies not initialized")

    val intervalsIcuSyncManager: IntervalsIcuSyncManager
        get() = _intervalsIcuSyncManager ?: throw IllegalStateException("AndroidDependencies not initialized")

    fun initialize(context: Context) {
        if (isInitialized) return
        Log.d("AndroidDependencies", "Initializing dependencies...")
        
        // Ensure we use application context to avoid leaks
        val appContext = context.applicationContext

        hag1987haaa.pebble.iron.presentation.platformImageBitmapConverter = { width, height, rgba ->
            try {
                val bitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                bitmap.setPixels(rgba, 0, width, 0, 0, width, height)
                bitmap.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
        
        val settings = AppSettings()
        
        // --- 設定の読み込み (SharedPreferences) ---
        val prefs = appContext.getSharedPreferences("iron_settings", Context.MODE_PRIVATE)
        settings.isMusicControlEnabled = prefs.getBoolean("music_enabled", false)
        settings.isMusicSwipeInverted = prefs.getBoolean("music_swipe_inverted", false)
        settings.isTouchControlEnabled = prefs.getBoolean("touch_enabled", false)
        settings.isMapSwipePanEnabled = prefs.getBoolean("map_swipe_pan_enabled", true)
        settings.isMapHeadingUp = prefs.getBoolean("map_heading_up_enabled", false)
        settings.isLongPressEnabled = prefs.getBoolean("longpress_enabled", false)
        settings.upLongPressMode = hag1987haaa.pebble.iron.domain.settings.LongPressMode.valueOf(
            prefs.getString("longpress_up_mode", hag1987haaa.pebble.iron.domain.settings.LongPressMode.MUSIC.name) ?: hag1987haaa.pebble.iron.domain.settings.LongPressMode.MUSIC.name
        )
        settings.selectLongPressMode = hag1987haaa.pebble.iron.domain.settings.LongPressMode.valueOf(
            prefs.getString("longpress_select_mode", hag1987haaa.pebble.iron.domain.settings.LongPressMode.MUSIC.name) ?: hag1987haaa.pebble.iron.domain.settings.LongPressMode.MUSIC.name
        )
        settings.downLongPressMode = hag1987haaa.pebble.iron.domain.settings.LongPressMode.valueOf(
            prefs.getString("longpress_down_mode", hag1987haaa.pebble.iron.domain.settings.LongPressMode.MUSIC.name) ?: hag1987haaa.pebble.iron.domain.settings.LongPressMode.MUSIC.name
        )
        settings.voiceMemoIncludeClockTime = prefs.getBoolean("voice_memo_include_clock_time", true)
        settings.voiceMemoIncludeElapsedTime = prefs.getBoolean("voice_memo_include_elapsed_time", true)
        settings.voiceMemoIncludeDistance = prefs.getBoolean("voice_memo_include_distance", true)
        settings.isVoiceMemoNotificationEnabled = prefs.getBoolean("voice_memo_notification_enabled", true)
        settings.isAutomationEnabled = prefs.getBoolean("auto_enabled", false)
        settings.isAssistantIntegrationEnabled = prefs.getBoolean("assistant_integration_enabled", false)
        settings.isIntervalsIcuEnabled = prefs.getBoolean("intervals_icu_enabled", false)
        settings.isIntervalsIcuAutoSyncEnabled = prefs.getBoolean("intervals_icu_auto_sync", false)
        settings.isCommand50Enabled = prefs.getBoolean("cmd50_enabled", true)
        settings.isCommand51Enabled = prefs.getBoolean("cmd51_enabled", true)
        settings.themeMode = hag1987haaa.pebble.iron.domain.settings.ThemeMode.fromNameOrNull(prefs.getString("theme_mode", null))
            ?: hag1987haaa.pebble.iron.domain.settings.ThemeMode.SYSTEM
        settings.isCommand52Enabled = prefs.getBoolean("cmd52_enabled", true)
        settings.isPrivacyMapModeEnabled = prefs.getBoolean("privacy_map_enabled", false)
        settings.isDetailMapPinned = prefs.getBoolean("detail_map_pinned", false)
        settings.isOsmPisteLookupEnabled = prefs.getBoolean("osm_piste_lookup_enabled", true)
        settings.isSkiRunNotificationEnabled = prefs.getBoolean("ski_run_notification_enabled", true)
        settings.isAutoShowMapOnReadyEnabled = prefs.getBoolean("auto_show_map_on_ready", false)
        val savedTimeout = prefs.getInt("map_auto_close_timeout", 10)
        settings.mapAutoCloseTimeoutSeconds = if (savedTimeout <= 0 || savedTimeout > 30) 10 else savedTimeout
        settings.mapRouteColor = MapColorPreset.fromId(prefs.getString("map_route_color", null), MapColorPreset.RED)
        settings.mapPlannedColor = MapColorPreset.fromId(prefs.getString("map_planned_color", null), MapColorPreset.YELLOW)
        settings.mapLocationColor = MapColorPreset.fromId(prefs.getString("map_location_color", null), MapColorPreset.GREEN)

        val zoomsStr = prefs.getString("activity_map_zooms", null)
        if (!zoomsStr.isNullOrEmpty()) {
            val map = zoomsStr.split(",").mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size == 2) {
                    val actName = parts[0].trim()
                    val z = parts[1].trim().toIntOrNull()
                    if (z != null) actName to z else null
                } else null
            }.toMap()
            if (map.isNotEmpty()) {
                val current = settings.activityMapZooms.toMutableMap()
                current.putAll(map)
                settings.activityMapZooms = current
            }
        }
        settings.userWeightKg = prefs.getFloat("user_weight", 70.0f)
        settings.userHeightCm = prefs.getFloat("user_height_cm", -1f).takeIf { it > 0f }
        settings.userBodyFatPct = prefs.getFloat("user_body_fat_pct", -1f).takeIf { it > 0f }
        settings.userRestingHr = prefs.getInt("user_resting_hr", -1).takeIf { it > 0 }
        settings.userBmrKcalPerDay = prefs.getFloat("user_bmr_kcal", -1f).takeIf { it > 0f }
        settings.userSex = runCatching {
            hag1987haaa.pebble.iron.domain.model.BiologicalSex.valueOf(prefs.getString("user_sex", null) ?: "MALE")
        }.getOrDefault(hag1987haaa.pebble.iron.domain.model.BiologicalSex.MALE)
        settings.userBirthDate = prefs.getString("user_birth_date", null)
            ?.let { runCatching { kotlinx.datetime.LocalDate.parse(it) }.getOrNull() }
        settings.paceRunningCalories = prefs.getBoolean("pace_running_calories", false)
        settings.hasAskedHealthConnectOnboarding = prefs.getBoolean("hc_onboarding_asked", false)
        
        // グラフ・通知設定の読み込み
        val graphTypesStr = prefs.getString("graph_types", "0,1,2,3,4,5") ?: "0,1,2,3,4,5"
        settings.enabledGraphTypes = graphTypesStr.split(",").filter { it.isNotEmpty() }.map { it.toInt() }
        settings.activityCockpitSlots = parseActivityCockpitSlots(prefs.getString("cockpit_slots_by_activity", null))
        val cockpitSlotsStr = prefs.getString("cockpit_slots", null)
        if (!cockpitSlotsStr.isNullOrBlank()) {
            val parsed = cockpitSlotsStr.split(",").mapNotNull { it.trim().toIntOrNull() }
            if (parsed.size == hag1987haaa.pebble.iron.domain.settings.CockpitSlotType.SLOT_COUNT) {
                settings.cockpitSlots = parsed
            }
        }
        settings.notificationDistanceStep = prefs.getFloat("notif_dist_step", 1.0f)
        settings.notificationTimeSeconds = prefs.getInt("notif_time", 0)
        settings.isAutoLaunchOnDistanceNotificationEnabled = prefs.getBoolean("auto_launch_dist", false)
        settings.isAutoLaunchOnTimeNotificationEnabled = prefs.getBoolean("auto_launch_time", false)
        val oldVib = prefs.getBoolean("notif_vibration", true)
        settings.isDistNotificationVibrationEnabled = prefs.getBoolean("dist_notif_vibration", oldVib)
        settings.isTimeNotificationVibrationEnabled = prefs.getBoolean("time_notif_vibration", oldVib)

        val oldAutoShowMap = prefs.getInt("auto_show_map_after_notif_sec", 0)
        settings.autoShowMapAfterDistNotificationSeconds = prefs.getInt("dist_auto_show_map_sec", oldAutoShowMap)
        settings.autoShowMapAfterTimeNotificationSeconds = prefs.getInt("time_auto_show_map_sec", oldAutoShowMap)
        
        // 心拍ゾーン通知設定の読み込み
        val legacyHrZoneEnabled = prefs.getBoolean("hr_zone_notif_enabled", false)
        val actHrEnabledStr = prefs.getString("activity_hr_enabled", null)
        if (!actHrEnabledStr.isNullOrEmpty()) {
            val map = actHrEnabledStr.split(",").filter { it.contains(":") }.associate {
                val (k, v) = it.split(":")
                k to v.toBoolean()
            }
            settings.activityHrZoneEnabled = settings.activityHrZoneEnabled + map
        } else if (legacyHrZoneEnabled) {
            // 既存ユーザー互換: 旧グローバルON設定を全種別の初期値へ引き継ぐ
            settings.isHrZoneNotificationEnabled = true
        }
        prefs.getString("activity_auto_pause_enabled", null)?.let { str ->
            val map = str.split(",").filter { it.contains(":") }.associate {
                val (k, v) = it.split(":")
                k to v.toBoolean()
            }
            settings.activityAutoPauseEnabled = settings.activityAutoPauseEnabled + map
        }
        settings.isManualPauseMoveReminderEnabled = prefs.getBoolean("manual_pause_move_reminder", true)
        settings.hrZoneOutDurationSeconds = prefs.getInt("hr_zone_out_duration_sec", 10)
        settings.hrZoneRepeatIntervalSeconds = prefs.getInt("hr_zone_repeat_interval_sec", 20)
        prefs.getString("activity_hr_mins", null)?.let { str ->
            val map = str.split(",").filter { it.contains(":") }.associate {
                val (k, v) = it.split(":")
                k to v.toInt()
            }
            settings.activityHrZoneMins = settings.activityHrZoneMins + map
        }
        prefs.getString("activity_hr_maxs", null)?.let { str ->
            val map = str.split(",").filter { it.contains(":") }.associate {
                val (k, v) = it.split(":")
                k to v.toInt()
            }
            settings.activityHrZoneMaxs = settings.activityHrZoneMaxs + map
        }
        
        // Mid Data 設定の読み込みとマイグレーション
        val actMidStr = prefs.getString("activity_mid_types", null)
        if (!actMidStr.isNullOrEmpty()) {
            val map = actMidStr.split(";").mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size == 2) {
                    val key = parts[0]
                    val list = parts[1].split(",").filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
                    key to list
                } else null
            }.toMap()
            settings.activityMidTypes = settings.activityMidTypes + map
        } else {
            // 既存ユーザーのマイグレーション
            val oldMidStr = prefs.getString("mid_types", null)
            if (oldMidStr != null) {
                val oldList = oldMidStr.split(",").filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
                if (oldList.isNotEmpty()) {
                    val map = ActivityType.entries.associate { it.name to oldList }
                    settings.activityMidTypes = map
                }
            }
        }

        // Lower Data 設定の読み込みとマイグレーション
        val actLowerStr = prefs.getString("activity_lower_types", null)
        if (!actLowerStr.isNullOrEmpty()) {
            val map = actLowerStr.split(";").mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size == 2) {
                    val key = parts[0]
                    val list = parts[1].split(",").filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
                    key to list
                } else null
            }.toMap()
            settings.activityLowerTypes = settings.activityLowerTypes + map
        } else {
            // 既存ユーザーのマイグレーション
            val oldLowerStr = prefs.getString("lower_types", null)
            if (oldLowerStr != null) {
                val oldList = oldLowerStr.split(",").filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
                if (oldList.isNotEmpty()) {
                    val map = ActivityType.entries.associate { it.name to oldList }
                    settings.activityLowerTypes = map
                }
            }
        }
        // Snowboarding pages moved from distance to vertical & runs: upgrade untouched defaults.
        val board = ActivityType.SNOWBOARDING
        if (settings.activityMidTypes[board.name] == WorkoutTypeRegistry.LEGACY_SKI_MID_TYPES) {
            settings.setMidTypes(board, WorkoutTypeRegistry.SKI_DEFAULT_MID_TYPES)
        }
        if (settings.activityLowerTypes[board.name] == WorkoutTypeRegistry.LEGACY_SKI_LOWER_TYPES) {
            settings.setLowerTypes(board, WorkoutTypeRegistry.SKI_DEFAULT_LOWER_TYPES)
        }
        // "Skiing" is now cross-country, a distance sport (downhill has its own type). Undo the
        // downhill pages that test builds of this change put on it, if still untouched.
        val xc = ActivityType.SKIING
        if (settings.activityMidTypes[xc.name] == WorkoutTypeRegistry.SKI_DEFAULT_MID_TYPES) {
            settings.setMidTypes(xc, WorkoutTypeRegistry.LEGACY_SKI_MID_TYPES)
        }
        if (settings.activityLowerTypes[xc.name] == WorkoutTypeRegistry.SKI_DEFAULT_LOWER_TYPES) {
            settings.setLowerTypes(xc, WorkoutTypeRegistry.LEGACY_SKI_LOWER_TYPES)
        }
        settings.isMetric = prefs.getBoolean("is_metric", true)
        settings.bodyUnit = hag1987haaa.pebble.iron.domain.settings.BodyUnit.fromNameOrNull(
            prefs.getString("body_unit", null)
        ) ?: if (settings.isMetric) {
            hag1987haaa.pebble.iron.domain.settings.BodyUnit.METRIC
        } else {
            hag1987haaa.pebble.iron.domain.settings.BodyUnit.IMPERIAL
        }
        settings.temperatureUnit = hag1987haaa.pebble.iron.domain.settings.TemperatureUnit.fromNameOrNull(
            prefs.getString("temperature_unit", null)
        ) ?: if (settings.isMetric) {
            hag1987haaa.pebble.iron.domain.settings.TemperatureUnit.CELSIUS
        } else {
            hag1987haaa.pebble.iron.domain.settings.TemperatureUnit.FAHRENHEIT
        }
        settings.windSpeedUnit = hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit.fromNameOrNull(
            prefs.getString("wind_speed_unit", null)
        ) ?: if (settings.isMetric) {
            hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit.MS
        } else {
            hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit.MPH
        }
        
        // 自動エクスポート設定
        settings.isAutoExportTcxEnabled = prefs.getBoolean("auto_export_tcx", false)
        settings.isAutoExportGpxEnabled = prefs.getBoolean("auto_export_gpx", false)
        settings.isAutoExportFitEnabled = prefs.getBoolean("auto_export_fit", false)
        settings.autoExportTcxUri = prefs.getString("auto_export_tcx_uri", null)
        settings.autoExportGpxUri = prefs.getString("auto_export_gpx_uri", null)
        settings.autoExportFitUri = prefs.getString("auto_export_fit_uri", null)
        
        settings.hrSamplingInterval = prefs.getInt("hr_interval", 0)
        prefs.getString("enabled_activity_types", null)?.let { str ->
            val list = str.split(",").filter { it.isNotEmpty() }
            if (list.isNotEmpty()) {
                // Downhill Skiing was added after this list was saved: offer it once, next to XC
                // Skiing. Only once, so a user who later hides it keeps it hidden.
                val downhill = ActivityType.DOWNHILL_SKIING.name
                val withDownhill = if (downhill !in list && !prefs.getBoolean(PREF_DOWNHILL_TYPE_OFFERED, false)) {
                    val at = list.indexOf(ActivityType.SKIING.name)
                    if (at >= 0) list.toMutableList().apply { add(at, downhill) } else list + downhill
                } else list
                settings.enabledActivityTypes = withDownhill
            }
        }
        if (!prefs.getBoolean(PREF_DOWNHILL_TYPE_OFFERED, false)) {
            prefs.edit().putBoolean(PREF_DOWNHILL_TYPE_OFFERED, true).apply()
        }
        settings.lastActivityType = prefs.getString("last_activity_type", ActivityType.RUNNING.name) ?: ActivityType.RUNNING.name
        settings.knownActivityTypes = prefs.getString("known_activity_types", null)
            ?.split(",")?.filter { it.isNotEmpty() }.orEmpty()
        val activityTypesUpdated = settings.enableNewlyAddedActivityTypes()
        
        val lastMidId = prefs.getInt("last_mid_id", -1)
        val validatedMidId = if (lastMidId != -1 && lastMidId in settings.enabledMidTypes) {
            lastMidId
        } else {
            settings.enabledMidTypes.firstOrNull() ?: -1
        }
        settings.lastMidId = validatedMidId

        val lastLowerId = prefs.getInt("last_lower_id", -1)
        val validatedLowerId = if (lastLowerId != -1 && lastLowerId in settings.enabledLowerTypes) {
            lastLowerId
        } else {
            settings.enabledLowerTypes.firstOrNull() ?: -1
        }
        settings.lastLowerId = validatedLowerId

        val lastGraphId = prefs.getInt("last_graph_id", -1)
        val validatedGraphId = if (lastGraphId != -1 && lastGraphId in settings.enabledGraphTypes) {
            lastGraphId
        } else {
            settings.enabledGraphTypes.firstOrNull() ?: -1
        }
        settings.lastGraphTypeId = validatedGraphId

        prefs.edit().apply {
            putInt("last_mid_id", settings.lastMidId)
            putInt("last_lower_id", settings.lastLowerId)
            putInt("last_graph_id", settings.lastGraphTypeId)
            apply()
        }

        settings.lastMainTab = prefs.getInt("last_main_tab", 0)
        settings.lastSettingsTabName = prefs.getString("last_settings_tab", "PHONE") ?: "PHONE"
        settings.lastHistoryViewModeName = prefs.getString("last_history_view", "SCROLL") ?: "SCROLL"
        settings.weekStartsOnSunday = prefs.getBoolean("week_starts_on_sunday", false)
        settings.pebblePlatform = prefs.getString("pebble_platform", null)

        // BLE センサー設定
        settings.bleHeartRateDeviceAddress = prefs.getString("ble_hr_address", null)
        settings.bleHeartRateDeviceName = prefs.getString("ble_hr_name", null)
        settings.registeredBleHrDevices = prefs.getString("ble_hr_registered", "")?.split(",")?.filter { it.isNotEmpty() } ?: emptyList()
        settings.preferredBleHrAddress = prefs.getString("ble_hr_preferred", null)
        settings.isBleHeartRateEnabled = prefs.getBoolean("ble_hr_enabled", false)
        settings.preferBleHeartRate = prefs.getBoolean("ble_hr_prefer", true)

        // BLE CSC (ケイデンス & スピード)
        settings.isBleCscEnabled = prefs.getBoolean("ble_csc_enabled", false)
        settings.bleCscDeviceAddress = prefs.getString("ble_csc_address", null)
        settings.bleCscDeviceName = prefs.getString("ble_csc_name", null)
        settings.registeredBleCscDevices = prefs.getString("ble_csc_registered", "")?.split(",")?.filter { it.isNotEmpty() } ?: emptyList()
        settings.preferredBleCscAddress = prefs.getString("ble_csc_preferred", null)
        settings.wheelCircumferenceMm = prefs.getInt("ble_csc_wheel_circ", 2105)

        // BLE Cycling Power
        settings.isBlePowerEnabled = prefs.getBoolean("ble_power_enabled", false)
        settings.blePowerDeviceAddress = prefs.getString("ble_power_address", null)
        settings.blePowerDeviceName = prefs.getString("ble_power_name", null)
        settings.registeredBlePowerDevices = prefs.getString("ble_power_registered", "")?.split(",")?.filter { it.isNotEmpty() } ?: emptyList()
        settings.preferredBlePowerAddress = prefs.getString("ble_power_preferred", null)

        // GPXコース設定の読み込み (JSONファイル)
        val coursesFile = java.io.File(appContext.filesDir, "saved_gpx_courses.json")
        if (coursesFile.exists()) {
            try {
                val coursesJson = coursesFile.readText()
                settings.savedGpxCourses = hag1987haaa.pebble.iron.util.parseGpxCoursesJson(coursesJson)
                Log.d("AndroidDependencies", "Loaded ${settings.savedGpxCourses.size} saved GPX courses from disk")
            } catch (e: Exception) {
                Log.e("AndroidDependencies", "Failed to load saved GPX courses", e)
            }
        }

        // アプリバージョンの取得
        try {
            val packageInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            settings.appVersion = packageInfo.versionName ?: "1.0.0"
        } catch (e: Exception) {
            Log.e("AndroidDependencies", "Failed to get version name", e)
        }

        // App Functions サービスの状態同期 (Android 16+)
        if (Build.VERSION.SDK_INT >= 36) {
            AppFunctionManager.updateServiceEnabledState(appContext, settings.isAssistantIntegrationEnabled)
        }

        // 保存用コールバックの登録
        settings.onSettingsChanged = {
            try {
                val coursesJson = hag1987haaa.pebble.iron.util.gpxJson.encodeToString(settings.savedGpxCourses)
                java.io.File(appContext.filesDir, "saved_gpx_courses.json").writeText(coursesJson)
            } catch (e: Exception) {
                Log.e("AndroidDependencies", "Failed to save GPX courses to disk", e)
            }
            prefs.edit().apply {
                putBoolean("music_enabled", settings.isMusicControlEnabled)
                putBoolean("music_swipe_inverted", settings.isMusicSwipeInverted)
                putBoolean("touch_enabled", settings.isTouchControlEnabled)
                putBoolean("map_swipe_pan_enabled", settings.isMapSwipePanEnabled)
                putBoolean("map_heading_up_enabled", settings.isMapHeadingUp)
                putBoolean("longpress_enabled", settings.isLongPressEnabled)
                putString("longpress_up_mode", settings.upLongPressMode.name)
                putString("longpress_select_mode", settings.selectLongPressMode.name)
                putString("longpress_down_mode", settings.downLongPressMode.name)
                putBoolean("voice_memo_include_clock_time", settings.voiceMemoIncludeClockTime)
                putBoolean("voice_memo_include_elapsed_time", settings.voiceMemoIncludeElapsedTime)
                putBoolean("voice_memo_include_distance", settings.voiceMemoIncludeDistance)
                putBoolean("voice_memo_notification_enabled", settings.isVoiceMemoNotificationEnabled)
                putBoolean("auto_enabled", settings.isAutomationEnabled)
                putBoolean("assistant_integration_enabled", settings.isAssistantIntegrationEnabled)
                putBoolean("intervals_icu_enabled", settings.isIntervalsIcuEnabled)
                putBoolean("intervals_icu_auto_sync", settings.isIntervalsIcuAutoSyncEnabled)
                putBoolean("cmd50_enabled", settings.isCommand50Enabled)
                putBoolean("cmd51_enabled", settings.isCommand51Enabled)
                putString("theme_mode", settings.themeMode.name)
                putBoolean("cmd52_enabled", settings.isCommand52Enabled)
                putBoolean("privacy_map_enabled", settings.isPrivacyMapModeEnabled)
                putBoolean("detail_map_pinned", settings.isDetailMapPinned)
                putBoolean("osm_piste_lookup_enabled", settings.isOsmPisteLookupEnabled)
                putBoolean("ski_run_notification_enabled", settings.isSkiRunNotificationEnabled)
                putBoolean("auto_show_map_on_ready", settings.isAutoShowMapOnReadyEnabled)
                putInt("map_auto_close_timeout", settings.mapAutoCloseTimeoutSeconds)
                putString("map_route_color", settings.mapRouteColor.id)
                putString("map_planned_color", settings.mapPlannedColor.id)
                putString("map_location_color", settings.mapLocationColor.id)
                putString("activity_map_zooms", settings.activityMapZooms.entries.joinToString(",") { "${it.key}:${it.value}" })
                putFloat("user_weight", settings.userWeightKg)
                putFloat("user_height_cm", settings.userHeightCm ?: -1f)
                putFloat("user_body_fat_pct", settings.userBodyFatPct ?: -1f)
                putInt("user_resting_hr", settings.userRestingHr ?: -1)
                putFloat("user_bmr_kcal", settings.userBmrKcalPerDay ?: -1f)
                putString("user_sex", settings.userSex.name)
                putString("user_birth_date", settings.userBirthDate?.toString())
                putBoolean("pace_running_calories", settings.paceRunningCalories)
                putBoolean("hc_onboarding_asked", settings.hasAskedHealthConnectOnboarding)
                
                putString("graph_types", settings.enabledGraphTypes.joinToString(","))
                putFloat("notif_dist_step", settings.notificationDistanceStep)
                putInt("notif_time", settings.notificationTimeSeconds)
                putBoolean("auto_launch_dist", settings.isAutoLaunchOnDistanceNotificationEnabled)
                putBoolean("auto_launch_time", settings.isAutoLaunchOnTimeNotificationEnabled)
                putBoolean("notif_vibration", settings.isDistNotificationVibrationEnabled)
                putInt("auto_show_map_after_notif_sec", settings.autoShowMapAfterDistNotificationSeconds)
                putBoolean("dist_notif_vibration", settings.isDistNotificationVibrationEnabled)
                putBoolean("time_notif_vibration", settings.isTimeNotificationVibrationEnabled)
                putInt("dist_auto_show_map_sec", settings.autoShowMapAfterDistNotificationSeconds)
                putInt("time_auto_show_map_sec", settings.autoShowMapAfterTimeNotificationSeconds)
                putBoolean("hr_zone_notif_enabled", settings.isHrZoneNotificationEnabled)
                putString("activity_hr_enabled", settings.activityHrZoneEnabled.entries.joinToString(",") { "${it.key}:${it.value}" })
                putString("activity_auto_pause_enabled", settings.activityAutoPauseEnabled.entries.joinToString(",") { "${it.key}:${it.value}" })
                putBoolean("manual_pause_move_reminder", settings.isManualPauseMoveReminderEnabled)
                putInt("hr_zone_out_duration_sec", settings.hrZoneOutDurationSeconds)
                putInt("hr_zone_repeat_interval_sec", settings.hrZoneRepeatIntervalSeconds)
                putString("activity_hr_mins", settings.activityHrZoneMins.entries.joinToString(",") { "${it.key}:${it.value}" })
                putString("activity_hr_maxs", settings.activityHrZoneMaxs.entries.joinToString(",") { "${it.key}:${it.value}" })
                
                putString("activity_mid_types", settings.activityMidTypes.entries.joinToString(";") { "${it.key}:${it.value.joinToString(",")}" })
                putString("activity_lower_types", settings.activityLowerTypes.entries.joinToString(";") { "${it.key}:${it.value.joinToString(",")}" })
                putString("mid_types", settings.enabledMidTypes.joinToString(","))
                putString("lower_types", settings.enabledLowerTypes.joinToString(","))
                putString("cockpit_slots", settings.cockpitSlots.joinToString(","))
                putString(
                    "cockpit_slots_by_activity",
                    settings.activityCockpitSlots.entries.joinToString(";") { (type, slots) -> "$type=${slots.joinToString(",")}" }
                )
                putBoolean("is_metric", settings.isMetric)
                putString("body_unit", settings.bodyUnit.name)
                putString("temperature_unit", settings.temperatureUnit.name)
                putString("wind_speed_unit", settings.windSpeedUnit.name)
                
                putBoolean("auto_export_tcx", settings.isAutoExportTcxEnabled)
                putBoolean("auto_export_gpx", settings.isAutoExportGpxEnabled)
                putBoolean("auto_export_fit", settings.isAutoExportFitEnabled)
                putString("auto_export_tcx_uri", settings.autoExportTcxUri)
                putString("auto_export_gpx_uri", settings.autoExportGpxUri)
                putString("auto_export_fit_uri", settings.autoExportFitUri)
                
                putInt("hr_interval", settings.hrSamplingInterval)
                putString("enabled_activity_types", settings.enabledActivityTypes.joinToString(","))
                putString("known_activity_types", settings.knownActivityTypes.joinToString(","))
                putString("last_activity_type", settings.lastActivityType)
                putInt("last_mid_id", settings.lastMidId)
                putInt("last_lower_id", settings.lastLowerId)
                putInt("last_graph_id", settings.lastGraphTypeId)
                
                putInt("last_main_tab", settings.lastMainTab)
                putString("last_settings_tab", settings.lastSettingsTabName)
                putString("last_history_view", settings.lastHistoryViewModeName)
                putBoolean("week_starts_on_sunday", settings.weekStartsOnSunday)
                if (!settings.pebblePlatform.isNullOrEmpty()) {
                    putString("pebble_platform", settings.pebblePlatform)
                }

                // BLE センサー設定
                putString("ble_hr_address", settings.bleHeartRateDeviceAddress)
                putString("ble_hr_name", settings.bleHeartRateDeviceName)
                putString("ble_hr_registered", settings.registeredBleHrDevices.joinToString(","))
                putString("ble_hr_preferred", settings.preferredBleHrAddress)
                putBoolean("ble_hr_enabled", settings.isBleHeartRateEnabled)
                putBoolean("ble_hr_prefer", settings.preferBleHeartRate)

                // BLE CSC
                putBoolean("ble_csc_enabled", settings.isBleCscEnabled)
                putString("ble_csc_address", settings.bleCscDeviceAddress)
                putString("ble_csc_name", settings.bleCscDeviceName)
                putString("ble_csc_registered", settings.registeredBleCscDevices.joinToString(","))
                putString("ble_csc_preferred", settings.preferredBleCscAddress)
                putInt("ble_csc_wheel_circ", settings.wheelCircumferenceMm)

                // BLE Cycling Power
                putBoolean("ble_power_enabled", settings.isBlePowerEnabled)
                putString("ble_power_address", settings.blePowerDeviceAddress)
                putString("ble_power_name", settings.blePowerDeviceName)
                putString("ble_power_registered", settings.registeredBlePowerDevices.joinToString(","))
                putString("ble_power_preferred", settings.preferredBlePowerAddress)

                apply()
            }
            // App Functions サービスの状態同期 (Android 16+)
            if (Build.VERSION.SDK_INT >= 36) {
                AppFunctionManager.updateServiceEnabledState(appContext, settings.isAssistantIntegrationEnabled)
            }
            Log.d("AndroidDependencies", "Settings saved to SharedPreferences")
        }
        // Persist activity types newly enabled by this update (and the updated known list).
        if (activityTypesUpdated) settings.save()

        _healthConnectManager = HealthConnectManager(appContext)
        val secretStorage = AndroidKeyStoreSecretStorage(appContext)
        _intervalsIcuSyncManager = IntervalsIcuSyncManager(appContext, secretStorage)
        // Safety guard: never allow Intervals.icu integration to stay enabled without an API key
        // (e.g., after restoring a backup on a new device where keys are intentionally excluded).
        if (settings.isIntervalsIcuEnabled && !secretStorage.hasKey(hag1987haaa.pebble.iron.domain.security.SecretKeys.INTERVALS_ICU_API_KEY)) {
            settings.isIntervalsIcuEnabled = false
        }
        
        val driver = DatabaseDriverFactory(appContext).createDriver()
        val database = PebbleTrackerDatabase(driver)
        val repository = SqlRunRepository(database)

        val bleScanner = AndroidBleScanner(appContext)
        val bleHeartRateManager = AndroidBleHeartRateManager(appContext)
        val bleCscManager = AndroidBleCscManager(appContext).apply {
            setWheelCircumferenceMm(settings.wheelCircumferenceMm)
        }
        val blePowerManager = AndroidBlePowerManager(appContext)

        val engine = RunTrackerEngine(
            locationTracker = AndroidLocationTracker(appContext),
            runRepository = repository,
            pebbleMessenger = AndroidPebbleMessenger(appContext, settings),
            appSettings = settings,
            bleHrManager = bleHeartRateManager,
            bleCscManager = bleCscManager,
            blePowerManager = blePowerManager,
            weatherFetcher = hag1987haaa.pebble.iron.weather.OpenMeteoWeatherFetcher(),
            scope = MainScope()
        )
        
        engine.onTimeout = {
            try {
                Log.i("AndroidDependencies", "Engine timeout reached: stopping TrackingService")
                val intent = Intent(appContext, hag1987haaa.pebble.iron.service.TrackingService::class.java).apply {
                    action = "STOP"
                }
                appContext.startService(intent)
            } catch (e: Exception) {
                Log.e("AndroidDependencies", "Failed to stop TrackingService on timeout", e)
            }
        }

        KmpDependencies.setup(
            repository,
            engine,
            settings,
            bleScanner,
            bleHeartRateManager,
            bleCscManager,
            blePowerManager,
            secretStorage,
            pisteFetcher = hag1987haaa.pebble.iron.ski.OverpassPisteFetcher(),
        )
        
        // 起動時に保存済みコースの有効ルートを復元
        val activePlanned = settings.savedGpxCourses.toActivePlannedPoints()
        if (activePlanned.isNotEmpty()) {
            engine.pebbleMessenger?.setPlannedCourse(activePlanned)
        }

        isInitialized = true
    }
}

/** Parses "RUNNING=1,2,3,4;CYCLING=5,6,7,8" (per-activity cockpit slots) from preferences. */
private fun parseActivityCockpitSlots(raw: String?): Map<String, List<Int>> {
    if (raw.isNullOrBlank()) return emptyMap()
    return raw.split(";").mapNotNull { entry ->
        val type = entry.substringBefore("=", "").trim()
        val slots = entry.substringAfter("=", "").split(",").mapNotNull { it.trim().toIntOrNull() }
        if (type.isEmpty() || slots.size != hag1987haaa.pebble.iron.domain.settings.CockpitSlotType.SLOT_COUNT) null else type to slots
    }.toMap()
}
