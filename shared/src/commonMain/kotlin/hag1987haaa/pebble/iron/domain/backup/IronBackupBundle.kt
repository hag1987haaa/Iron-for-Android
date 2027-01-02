package hag1987haaa.pebble.iron.domain.backup

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.BiologicalSex
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import hag1987haaa.pebble.iron.domain.settings.BodyUnit
import hag1987haaa.pebble.iron.domain.settings.LongPressMode
import hag1987haaa.pebble.iron.domain.settings.MapColorPreset
import hag1987haaa.pebble.iron.domain.settings.TemperatureUnit
import hag1987haaa.pebble.iron.domain.settings.ThemeMode
import hag1987haaa.pebble.iron.domain.settings.WindSpeedUnit
import hag1987haaa.pebble.iron.util.GpxCourse
import kotlinx.datetime.Clock
import kotlinx.datetime.LocalDate
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class IronBackupBundle(
    val backupVersion: Int = CURRENT_VERSION,
    val exportedAt: String = "",
    val runs: List<RunActivity> = emptyList(),
    val settings: SettingsBackup? = null,
) {
    companion object {
        const val CURRENT_VERSION = 2
    }
}

@Serializable
data class SettingsBackup(
    // User profile & units
    val isMetric: Boolean? = null,
    val bodyUnit: String? = null,
    val temperatureUnit: String? = null,
    val windSpeedUnit: String? = null,
    val userWeightKg: Float? = null,
    val userHeightCm: Float? = null,
    val userBodyFatPct: Float? = null,
    val userRestingHr: Int? = null,
    val userBmrKcalPerDay: Float? = null,
    val userSex: String? = null,
    val userBirthDate: String? = null,
    val paceRunningCalories: Boolean? = null,

    // Workout list & per-activity watch profiles
    val enabledActivityTypes: List<String>? = null,
    /** True in backups made once Downhill Skiing existed; older lists never had the chance to include it. */
    val hasDownhillSkiingType: Boolean? = null,
    val lastActivityType: String? = null,
    val activityMidTypes: Map<String, List<Int>>? = null,
    val activityLowerTypes: Map<String, List<Int>>? = null,
    val activityHrZoneEnabled: Map<String, Boolean>? = null,
    val activityAutoPauseEnabled: Map<String, Boolean>? = null,
    val activityHrZoneMins: Map<String, Int>? = null,
    val activityHrZoneMaxs: Map<String, Int>? = null,
    val activityMapZooms: Map<String, Int>? = null,

    // Watch common & notifications
    val enabledGraphTypes: List<Int>? = null,
    val notificationDistanceStep: Float? = null,
    val notificationTimeSeconds: Int? = null,
    val isDistNotificationVibrationEnabled: Boolean? = null,
    val autoShowMapAfterDistNotificationSeconds: Int? = null,
    val isTimeNotificationVibrationEnabled: Boolean? = null,
    val autoShowMapAfterTimeNotificationSeconds: Int? = null,
    val isAutoLaunchOnDistanceNotificationEnabled: Boolean? = null,
    val isAutoLaunchOnTimeNotificationEnabled: Boolean? = null,
    val hrZoneOutDurationSeconds: Int? = null,
    val hrZoneRepeatIntervalSeconds: Int? = null,
    val hrSamplingInterval: Int? = null,
    val isManualPauseMoveReminderEnabled: Boolean? = null,
    val cockpitSlots: List<Int>? = null,
    val activityCockpitSlots: Map<String, List<Int>>? = null,

    // Map, display & controls
    val isMapSwipePanEnabled: Boolean? = null,
    val isMapHeadingUp: Boolean? = null,
    val isAutoShowMapOnReadyEnabled: Boolean? = null,
    val mapAutoCloseTimeoutSeconds: Int? = null,
    val mapRouteColor: String? = null,
    val mapPlannedColor: String? = null,
    val mapLocationColor: String? = null,
    val themeMode: String? = null,
    val isPrivacyMapModeEnabled: Boolean? = null,
    val isDetailMapPinned: Boolean? = null,
    val isOsmPisteLookupEnabled: Boolean? = null,
    val isSkiRunNotificationEnabled: Boolean? = null,
    val isMusicControlEnabled: Boolean? = null,
    val isMusicSwipeInverted: Boolean? = null,
    val isTouchControlEnabled: Boolean? = null,
    val isLongPressEnabled: Boolean? = null,
    val upLongPressMode: String? = null,
    val selectLongPressMode: String? = null,
    val downLongPressMode: String? = null,
    val voiceMemoIncludeClockTime: Boolean? = null,
    val voiceMemoIncludeElapsedTime: Boolean? = null,
    val voiceMemoIncludeDistance: Boolean? = null,
    val isVoiceMemoNotificationEnabled: Boolean? = null,
    val isAutomationEnabled: Boolean? = null,
    val isCommand50Enabled: Boolean? = null,
    val isCommand51Enabled: Boolean? = null,
    val isCommand52Enabled: Boolean? = null,
    val isAssistantIntegrationEnabled: Boolean? = null,
    // Intervals.icu general preferences only (API key & enabled flag are NEVER backed up)
    val isIntervalsIcuAutoSyncEnabled: Boolean? = null,

    // Portable sensor preferences (no device MAC addresses) & GPX courses
    val preferBleHeartRate: Boolean? = null,
    val wheelCircumferenceMm: Int? = null,
    val savedGpxCourses: List<GpxCourse>? = null,
)

object IronBackupCodec {
    @OptIn(ExperimentalSerializationApi::class)
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
        isLenient = true
    }

    /**
     * ワークアウトを 1 件ずつストリーミング書き出しし、巨大な 1 本の String 確保による OOM を防ぐ。
     * 出力形式は [IronBackupBundle] と 100% 互換。
     */
    suspend fun encodeStreaming(
        settings: AppSettings,
        forEachRun: suspend (suspend (RunActivity) -> Unit) -> Unit,
        appendChunk: suspend (String) -> Unit,
        exportedAt: String = Clock.System.now().toString(),
    ) {
        appendChunk("{\"backupVersion\":")
        appendChunk(IronBackupBundle.CURRENT_VERSION.toString())
        appendChunk(",\"exportedAt\":")
        appendChunk(json.encodeToString(exportedAt))
        appendChunk(",\"runs\":[")
        var isFirst = true
        forEachRun { run ->
            if (!isFirst) {
                appendChunk(",")
            }
            isFirst = false
            appendChunk(json.encodeToString(run))
        }
        appendChunk("],\"settings\":")
        appendChunk(json.encodeToString(settings.toSettingsBackup()))
        appendChunk("}")
    }

    fun encode(
        runs: List<RunActivity>,
        settings: AppSettings,
        exportedAt: String = Clock.System.now().toString(),
    ): String {
        val sb = StringBuilder()
        sb.append("{\"backupVersion\":")
        sb.append(IronBackupBundle.CURRENT_VERSION)
        sb.append(",\"exportedAt\":")
        sb.append(json.encodeToString(exportedAt))
        sb.append(",\"runs\":[")
        runs.forEachIndexed { index, run ->
            if (index > 0) sb.append(',')
            sb.append(json.encodeToString(run))
        }
        sb.append("],\"settings\":")
        sb.append(json.encodeToString(settings.toSettingsBackup()))
        sb.append('}')
        return sb.toString()
    }

    fun decode(rawJson: String): IronBackupBundle {
        val trimmed = rawJson.trimStart('\uFEFF').trim()
        return when {
            trimmed.startsWith("[") -> {
                val legacyRuns = json.decodeFromString<List<RunActivity>>(trimmed)
                IronBackupBundle(
                    backupVersion = 1,
                    runs = legacyRuns,
                    settings = null,
                )
            }
            trimmed.startsWith("{") -> {
                json.decodeFromString<IronBackupBundle>(trimmed)
            }
            else -> throw IllegalArgumentException("Unsupported backup JSON format")
        }
    }
}

fun AppSettings.toSettingsBackup(): SettingsBackup = SettingsBackup(
    isMetric = isMetric,
    bodyUnit = bodyUnit.name,
    temperatureUnit = temperatureUnit.name,
    windSpeedUnit = windSpeedUnit.name,
    userWeightKg = userWeightKg,
    userHeightCm = userHeightCm,
    userBodyFatPct = userBodyFatPct,
    userRestingHr = userRestingHr,
    userBmrKcalPerDay = userBmrKcalPerDay,
    userSex = userSex.name,
    userBirthDate = userBirthDate?.toString(),
    paceRunningCalories = paceRunningCalories,
    enabledActivityTypes = enabledActivityTypes,
    hasDownhillSkiingType = true,
    lastActivityType = lastActivityType,
    activityMidTypes = activityMidTypes,
    activityLowerTypes = activityLowerTypes,
    activityHrZoneEnabled = activityHrZoneEnabled,
    activityAutoPauseEnabled = activityAutoPauseEnabled,
    activityHrZoneMins = activityHrZoneMins,
    activityHrZoneMaxs = activityHrZoneMaxs,
    activityMapZooms = activityMapZooms,
    enabledGraphTypes = enabledGraphTypes,
    notificationDistanceStep = notificationDistanceStep,
    notificationTimeSeconds = notificationTimeSeconds,
    isDistNotificationVibrationEnabled = isDistNotificationVibrationEnabled,
    autoShowMapAfterDistNotificationSeconds = autoShowMapAfterDistNotificationSeconds,
    isTimeNotificationVibrationEnabled = isTimeNotificationVibrationEnabled,
    autoShowMapAfterTimeNotificationSeconds = autoShowMapAfterTimeNotificationSeconds,
    isAutoLaunchOnDistanceNotificationEnabled = isAutoLaunchOnDistanceNotificationEnabled,
    isAutoLaunchOnTimeNotificationEnabled = isAutoLaunchOnTimeNotificationEnabled,
    hrZoneOutDurationSeconds = hrZoneOutDurationSeconds,
    hrZoneRepeatIntervalSeconds = hrZoneRepeatIntervalSeconds,
    hrSamplingInterval = hrSamplingInterval,
    isManualPauseMoveReminderEnabled = isManualPauseMoveReminderEnabled,
    cockpitSlots = cockpitSlots,
    activityCockpitSlots = activityCockpitSlots,
    isMapSwipePanEnabled = isMapSwipePanEnabled,
    isMapHeadingUp = isMapHeadingUp,
    isAutoShowMapOnReadyEnabled = isAutoShowMapOnReadyEnabled,
    mapAutoCloseTimeoutSeconds = mapAutoCloseTimeoutSeconds,
    mapRouteColor = mapRouteColor.name,
    mapPlannedColor = mapPlannedColor.name,
    mapLocationColor = mapLocationColor.name,
    themeMode = themeMode.name,
    isPrivacyMapModeEnabled = isPrivacyMapModeEnabled,
    isDetailMapPinned = isDetailMapPinned,
    isOsmPisteLookupEnabled = isOsmPisteLookupEnabled,
    isSkiRunNotificationEnabled = isSkiRunNotificationEnabled,
    isMusicControlEnabled = isMusicControlEnabled,
    isMusicSwipeInverted = isMusicSwipeInverted,
    isTouchControlEnabled = isTouchControlEnabled,
    isLongPressEnabled = isLongPressEnabled,
    upLongPressMode = upLongPressMode.name,
    selectLongPressMode = selectLongPressMode.name,
    downLongPressMode = downLongPressMode.name,
    voiceMemoIncludeClockTime = voiceMemoIncludeClockTime,
    voiceMemoIncludeElapsedTime = voiceMemoIncludeElapsedTime,
    voiceMemoIncludeDistance = voiceMemoIncludeDistance,
    isVoiceMemoNotificationEnabled = isVoiceMemoNotificationEnabled,
    isAutomationEnabled = isAutomationEnabled,
    isCommand50Enabled = isCommand50Enabled,
    isCommand51Enabled = isCommand51Enabled,
    isCommand52Enabled = isCommand52Enabled,
    isAssistantIntegrationEnabled = isAssistantIntegrationEnabled,
    isIntervalsIcuAutoSyncEnabled = isIntervalsIcuAutoSyncEnabled,
    preferBleHeartRate = preferBleHeartRate,
    wheelCircumferenceMm = wheelCircumferenceMm,
    savedGpxCourses = savedGpxCourses,
)

fun AppSettings.applySettingsBackup(backup: SettingsBackup) {
    val savedCallback = onSettingsChanged
    onSettingsChanged = null
    try {
        backup.isMetric?.let { applyUnitPreset(it) }
        BodyUnit.fromNameOrNull(backup.bodyUnit)?.let { bodyUnit = it }
        TemperatureUnit.fromNameOrNull(backup.temperatureUnit)?.let { temperatureUnit = it }
        WindSpeedUnit.fromNameOrNull(backup.windSpeedUnit)?.let { windSpeedUnit = it }
        backup.userWeightKg?.let { userWeightKg = it }
        userHeightCm = backup.userHeightCm
        userBodyFatPct = backup.userBodyFatPct
        userRestingHr = backup.userRestingHr
        userBmrKcalPerDay = backup.userBmrKcalPerDay
        backup.userSex?.let { name ->
            BiologicalSex.entries.find { it.name == name }?.let { userSex = it }
        }
        backup.paceRunningCalories?.let { paceRunningCalories = it }
        userBirthDate = backup.userBirthDate?.let {
            try { LocalDate.parse(it) } catch (_: Exception) { null }
        }

        backup.enabledActivityTypes?.let { list ->
            val downhill = ActivityType.DOWNHILL_SKIING.name
            enabledActivityTypes = if (backup.hasDownhillSkiingType != true && downhill !in list) {
                val at = list.indexOf(ActivityType.SKIING.name)
                if (at >= 0) list.toMutableList().apply { add(at, downhill) } else list + downhill
            } else list
        }
        backup.lastActivityType?.let { lastActivityType = it }
        backup.activityMidTypes?.let { activityMidTypes = activityMidTypes + it }
        backup.activityLowerTypes?.let { activityLowerTypes = activityLowerTypes + it }
        backup.activityHrZoneEnabled?.let { activityHrZoneEnabled = activityHrZoneEnabled + it }
        backup.activityAutoPauseEnabled?.let { activityAutoPauseEnabled = activityAutoPauseEnabled + it }
        backup.activityHrZoneMins?.let { activityHrZoneMins = activityHrZoneMins + it }
        backup.activityHrZoneMaxs?.let { activityHrZoneMaxs = activityHrZoneMaxs + it }
        backup.activityMapZooms?.let { activityMapZooms = activityMapZooms + it }

        backup.enabledGraphTypes?.let { enabledGraphTypes = it }
        backup.notificationDistanceStep?.let { notificationDistanceStep = it }
        backup.notificationTimeSeconds?.let { notificationTimeSeconds = it }
        backup.isDistNotificationVibrationEnabled?.let { isDistNotificationVibrationEnabled = it }
        backup.autoShowMapAfterDistNotificationSeconds?.let { autoShowMapAfterDistNotificationSeconds = it }
        backup.isTimeNotificationVibrationEnabled?.let { isTimeNotificationVibrationEnabled = it }
        backup.autoShowMapAfterTimeNotificationSeconds?.let { autoShowMapAfterTimeNotificationSeconds = it }
        backup.isAutoLaunchOnDistanceNotificationEnabled?.let { isAutoLaunchOnDistanceNotificationEnabled = it }
        backup.isAutoLaunchOnTimeNotificationEnabled?.let { isAutoLaunchOnTimeNotificationEnabled = it }
        backup.hrZoneOutDurationSeconds?.let { hrZoneOutDurationSeconds = it }
        backup.hrZoneRepeatIntervalSeconds?.let { hrZoneRepeatIntervalSeconds = it }
        backup.hrSamplingInterval?.let { hrSamplingInterval = it }
        backup.isManualPauseMoveReminderEnabled?.let { isManualPauseMoveReminderEnabled = it }
        backup.cockpitSlots?.let { cockpitSlots = it }
        backup.activityCockpitSlots?.let { activityCockpitSlots = it }

        backup.isMapSwipePanEnabled?.let { isMapSwipePanEnabled = it }
        backup.isMapHeadingUp?.let { isMapHeadingUp = it }
        backup.isAutoShowMapOnReadyEnabled?.let { isAutoShowMapOnReadyEnabled = it }
        backup.mapAutoCloseTimeoutSeconds?.let { mapAutoCloseTimeoutSeconds = it }
        backup.mapRouteColor?.let { name ->
            MapColorPreset.entries.find { it.name == name }?.let { mapRouteColor = it }
        }
        backup.mapPlannedColor?.let { name ->
            MapColorPreset.entries.find { it.name == name }?.let { mapPlannedColor = it }
        }
        backup.mapLocationColor?.let { name ->
            MapColorPreset.entries.find { it.name == name }?.let { mapLocationColor = it }
        }
        ThemeMode.fromNameOrNull(backup.themeMode)?.let { themeMode = it }
        backup.isPrivacyMapModeEnabled?.let { isPrivacyMapModeEnabled = it }
        backup.isDetailMapPinned?.let { isDetailMapPinned = it }
        backup.isOsmPisteLookupEnabled?.let { isOsmPisteLookupEnabled = it }
        backup.isSkiRunNotificationEnabled?.let { isSkiRunNotificationEnabled = it }
        backup.isMusicControlEnabled?.let { isMusicControlEnabled = it }
        backup.isMusicSwipeInverted?.let { isMusicSwipeInverted = it }
        backup.isTouchControlEnabled?.let { isTouchControlEnabled = it }
        backup.isLongPressEnabled?.let { isLongPressEnabled = it }
        backup.upLongPressMode?.let { name ->
            LongPressMode.entries.find { it.name == name }?.let { upLongPressMode = it }
        }
        backup.selectLongPressMode?.let { name ->
            LongPressMode.entries.find { it.name == name }?.let { selectLongPressMode = it }
        }
        backup.downLongPressMode?.let { name ->
            LongPressMode.entries.find { it.name == name }?.let { downLongPressMode = it }
        }
        backup.voiceMemoIncludeClockTime?.let { voiceMemoIncludeClockTime = it }
        backup.voiceMemoIncludeElapsedTime?.let { voiceMemoIncludeElapsedTime = it }
        backup.voiceMemoIncludeDistance?.let { voiceMemoIncludeDistance = it }
        backup.isVoiceMemoNotificationEnabled?.let { isVoiceMemoNotificationEnabled = it }
        backup.isAutomationEnabled?.let { isAutomationEnabled = it }
        backup.isCommand50Enabled?.let { isCommand50Enabled = it }
        backup.isCommand51Enabled?.let { isCommand51Enabled = it }
        backup.isCommand52Enabled?.let { isCommand52Enabled = it }
        backup.isAssistantIntegrationEnabled?.let { isAssistantIntegrationEnabled = it }
        backup.isIntervalsIcuAutoSyncEnabled?.let { isIntervalsIcuAutoSyncEnabled = it }

        backup.preferBleHeartRate?.let { preferBleHeartRate = it }
        backup.wheelCircumferenceMm?.let { wheelCircumferenceMm = it }
        backup.savedGpxCourses?.let { savedGpxCourses = it }
    } finally {
        onSettingsChanged = savedCallback
    }
    save()
    notifyBulkSettingsRestored()
}
