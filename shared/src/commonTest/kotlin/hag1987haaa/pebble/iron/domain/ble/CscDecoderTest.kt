package hag1987haaa.pebble.iron.domain.ble

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CscDecoderTest {

    private fun wheelPacket(revs: Long, time1024: Int) = byteArrayOf(
        0x01,
        (revs and 0xFF).toByte(), ((revs shr 8) and 0xFF).toByte(),
        ((revs shr 16) and 0xFF).toByte(), ((revs shr 24) and 0xFF).toByte(),
        (time1024 and 0xFF).toByte(), ((time1024 shr 8) and 0xFF).toByte(),
    )

    private fun crankPacket(revs: Int, time1024: Int) = byteArrayOf(
        0x02,
        (revs and 0xFF).toByte(), ((revs shr 8) and 0xFF).toByte(),
        (time1024 and 0xFF).toByte(), ((time1024 shr 8) and 0xFF).toByte(),
    )

    @Test
    fun speedOnlySensorGivesSpeedAndNoCadence() {
        val d = CscDecoder(2105)
        d.decode(wheelPacket(100, 0), 0)
        // 4 revs of 2.105 m in 1 s = 8.42 m/s = 30.3 km/h
        val u = assertNotNull(d.decode(wheelPacket(104, 1024), 1000))
        assertTrue(u.hasWheel)
        assertEquals(false, u.hasCrank)
        assertEquals(30.31, u.speedKmh!!, 0.01)
        assertEquals(8.42, u.distanceMeters!!, 0.001)
        assertNull(u.cadenceRpm)
    }

    @Test
    fun cadenceOnlySensorGivesCadenceAndNoSpeed() {
        val d = CscDecoder()
        d.decode(crankPacket(10, 0), 0)
        // 3 revs in 2 s = 90 rpm
        val u = assertNotNull(d.decode(crankPacket(13, 2048), 2000))
        assertEquals(90, u.cadenceRpm)
        assertNull(u.speedKmh)
    }

    @Test
    fun countersWrapAround() {
        val d = CscDecoder()
        d.decode(crankPacket(65535, 65000), 0)
        val u = assertNotNull(d.decode(crankPacket(1, 65000 + 1024 - 65536), 1000))
        assertEquals(120, u.cadenceRpm) // 2 revs in 1 s
    }

    @Test
    fun separateSpeedAndCadenceSensorsMerge() {
        val speedPod = CscDeviceReading(
            address = "AA", isConnected = true, isDataActive = true,
            providesSpeed = true, speedKmh = 28.0, distanceMeters = 1200.0, lastWheelMs = 5000,
        )
        val cadencePod = CscDeviceReading(
            address = "BB", isConnected = true, isDataActive = true,
            providesCadence = true, cadenceRpm = 85, lastCrankMs = 5100,
        )
        val m = CscReadingMerger.merge(listOf(speedPod, cadencePod))
        assertEquals(85, m.cadenceRpm)
        assertEquals(28.0, m.speedKmh)
        assertEquals(1200.0, m.distanceMeters)
        assertTrue(m.isConnected)
        assertTrue(m.isDataActive)
    }

    @Test
    fun disconnectedSensorIsIgnoredWhenMerging() {
        val stale = CscDeviceReading("AA", isConnected = false, providesSpeed = true, speedKmh = 40.0, lastWheelMs = 9000)
        val live = CscDeviceReading("BB", isConnected = true, isDataActive = true, providesCadence = true, cadenceRpm = 70)
        val m = CscReadingMerger.merge(listOf(stale, live))
        assertNull(m.speedKmh)
        assertEquals(70, m.cadenceRpm)
    }

    @Test
    fun autoConnectsPinnedThenLastThenOthers() {
        val list = CscReadingMerger.autoConnectAddresses(
            preferred = "B",
            lastUsed = "C",
            registeredEntries = listOf("A|Speed", "B|Cadence", "C|Combo", "D|Old"),
        )
        assertEquals(listOf("B", "C", "A"), list)
    }

    @Test
    fun autoConnectsBothWhenNothingIsPinned() {
        val list = CscReadingMerger.autoConnectAddresses(null, "B", listOf("A|Speed", "B|Cadence"))
        assertEquals(listOf("B", "A"), list)
    }
}
