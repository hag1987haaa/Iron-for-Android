package hag1987haaa.pebble.iron.domain.settings

import hag1987haaa.pebble.iron.domain.model.ActivityType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewActivityTypesTest {

    @Test
    fun savedListFromBeforeAnUpdateGetsTheNewTypesAppended() {
        val settings = AppSettings()
        settings.enabledActivityTypes = listOf("CYCLING", "RUNNING", "INDOOR_CYCLING") // user's custom order
        settings.knownActivityTypes = emptyList() // never tracked before

        assertTrue(settings.enableNewlyAddedActivityTypes())
        val added = ActivityType.entries.map { it.name } - AppSettings.LEGACY_ACTIVITY_TYPES.toSet()
        assertEquals(listOf("CYCLING", "RUNNING", "INDOOR_CYCLING") + added, settings.enabledActivityTypes)
        assertTrue("HR_ONLY" in settings.enabledActivityTypes)
        assertEquals(ActivityType.entries.map { it.name }, settings.knownActivityTypes)
    }

    @Test
    fun typesTheUserTurnedOffStayOff() {
        val settings = AppSettings()
        settings.knownActivityTypes = ActivityType.entries.map { it.name }
        settings.enabledActivityTypes = listOf("CYCLING") // HR_ONLY known but disabled

        assertFalse(settings.enableNewlyAddedActivityTypes())
        assertEquals(listOf("CYCLING"), settings.enabledActivityTypes)
    }
}
