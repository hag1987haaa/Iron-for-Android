package hag1987haaa.pebble.iron.util

import hag1987haaa.pebble.iron.domain.model.LocationPoint
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceNotePinResolverTest {
    private val base = Instant.parse("2026-12-12T14:00:00Z")

    private fun routePoints(): List<LocationPoint> = (0..60).map { i ->
        // 1 point every 5 seconds -> 0..300s (5 minutes)
        LocationPoint(
            latitude = 35.0 + i * 0.0001,
            longitude = 139.0,
            timestamp = Instant.fromEpochSeconds(base.epochSeconds + i * 5L),
        )
    }

    @Test
    fun resolvesNewAndLegacyVoiceMemoFormatsAndSkipsPostSection() {
        val notes = """
            [02:01 PM / 1m00s / 0.1km] Good coffee shop
            [14:02 / 02:30 / 0.3km] Nice park
            --- Post ---
            [02:10 PM] Great run overall
        """.trimIndent()

        val pins = VoiceNotePinResolver.resolve(notes, routePoints(), TimeZone.UTC)
        assertEquals(2, pins.size)
        assertEquals(1, pins[0].index)
        assertEquals("Good coffee shop", pins[0].text)
        assertEquals(35.0 + 12 * 0.0001, pins[0].latitude, 1e-6) // 60s / 5s = index 12

        assertEquals(2, pins[1].index)
        assertEquals("Nice park", pins[1].text)
        assertEquals(35.0 + 30 * 0.0001, pins[1].latitude, 1e-6) // 150s / 5s = index 30
    }

    @Test
    fun resolvesClockTimeOnlyNote() {
        val notes = "[02:03 PM] Clock only note"
        val pins = VoiceNotePinResolver.resolve(notes, routePoints(), TimeZone.UTC)
        assertEquals(1, pins.size)
        assertEquals("Clock only note", pins[0].text)
        // 14:03:00 is at 180s -> index 36
        assertEquals(35.0 + 36 * 0.0001, pins[0].latitude, 1e-6)
    }
}
