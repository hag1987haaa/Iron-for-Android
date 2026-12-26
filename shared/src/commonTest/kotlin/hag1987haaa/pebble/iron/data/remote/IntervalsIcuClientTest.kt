package hag1987haaa.pebble.iron.data.remote

import hag1987haaa.pebble.iron.domain.backup.toSettingsBackup
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import kotlinx.datetime.Instant
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class IntervalsIcuClientTest {

    @Test
    fun buildsValidBasicAuthHeaderWithApiKeyUsername() {
        // "API_KEY:test123" in Base64 is "QVBJX0tFWTp0ZXN0MTIz"
        assertEquals("Basic QVBJX0tFWTp0ZXN0MTIz", IntervalsIcuClient.buildBasicAuthHeader("test123"))
    }

    @Test
    fun resolvesDeterministicExternalIdIndependentOfDbRowId() {
        val start = Instant.parse("2026-12-25T17:58:49Z")
        val run1 = RunActivity(id = 1L, type = ActivityType.RUNNING, startTime = start)
        val run2 = RunActivity(id = 999L, type = ActivityType.RUNNING, startTime = start)

        assertEquals("iron_${start.epochSeconds}", IntervalsIcuClient.resolveExternalId(run1))
        assertEquals(IntervalsIcuClient.resolveExternalId(run1), IntervalsIcuClient.resolveExternalId(run2))

        val preserved = run1.copy(intervalsExternalId = "custom_ext_id")
        assertEquals("custom_ext_id", IntervalsIcuClient.resolveExternalId(preserved))
    }

    @Test
    fun settingsDefaultOffAndBackupExcludesApiKeyAndEnabledFlag() {
        val settings = AppSettings()
        assertFalse(settings.isIntervalsIcuEnabled)
        assertFalse(settings.isIntervalsIcuAutoSyncEnabled)
        assertFalse(settings.isIntervalsIcuWifiOnly)

        settings.isIntervalsIcuEnabled = true
        settings.isIntervalsIcuAutoSyncEnabled = true
        settings.isIntervalsIcuWifiOnly = true

        val json = Json.encodeToString(settings.toSettingsBackup())
        assertFalse(json.contains("isIntervalsIcuEnabled"), "Backup must never serialize enabled flag")
        assertFalse(json.contains("apiKey", ignoreCase = true), "Backup must never contain API keys")
    }
}
