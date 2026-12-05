package hag1987haaa.pebble.iron.domain.tracker

import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.datetime.Clock
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Records watch alerts; everything else is the existing fake. */
class AlertRecordingMessenger(private val base: FakePebbleMessenger = FakePebbleMessenger()) : PebbleMessenger by base {
    val alerts = mutableListOf<String>()
    override fun sendAlert(message: String) {
        alerts += message
    }
}

class RunTrackerEngineWatchBatteryTest {
    private val now get() = Clock.System.now().toEpochMilliseconds()

    private fun battery(percent: Int, charging: Boolean = false, ageMs: Long = 0) =
        WatchBattery(percent, charging, now - ageMs)

    /** Indoor workout: prepare() goes straight to READY without GPS. */
    private fun engine(messenger: AlertRecordingMessenger) = RunTrackerEngine(
        locationTracker = FakeLocationTracker(),
        pebbleMessenger = messenger,
        appSettings = AppSettings(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    ).apply { setActivityType(ActivityType.TREADMILL) }

    @BeforeTest
    fun reset() {
        RunState.setWatchBattery(null)
        RunState.setLowWatchBatteryPercent(null)
    }

    @Test
    fun decodesPercentAndChargingFlag() {
        assertEquals(WatchBattery(20, true, 1L), WatchBattery.decode(0x100 or 20, 1L))
        assertEquals(WatchBattery(100, false, 1L), WatchBattery.decode(100, 1L))
    }

    @Test
    fun lowReportWhilePreparingWarnsOnce() {
        val m = AlertRecordingMessenger()
        val e = engine(m)
        e.prepare()
        e.updateWatchBattery(battery(20))
        e.updateWatchBattery(battery(20))   // the watch reports again: no second alert
        assertEquals(listOf("WATCH BATTERY 20%"), m.alerts)
        assertEquals(20, RunState.lowWatchBatteryPercent.value)
    }

    @Test
    fun chargingOrHigherBatteryDoesNotWarn() {
        val m = AlertRecordingMessenger()
        val e = engine(m)
        e.prepare()
        e.updateWatchBattery(battery(10, charging = true))
        e.updateWatchBattery(battery(30))
        assertTrue(m.alerts.isEmpty())
        assertNull(RunState.lowWatchBatteryPercent.value)
    }

    @Test
    fun knownLowBatteryShowsOnPhoneAtPrepareAndOnWatchWithNextReport() {
        val m = AlertRecordingMessenger()
        val e = engine(m)
        e.updateWatchBattery(battery(10))    // while idle: nothing yet
        assertTrue(m.alerts.isEmpty())
        assertNull(RunState.lowWatchBatteryPercent.value)

        e.prepare()                          // phone warning straight away
        assertEquals(10, RunState.lowWatchBatteryPercent.value)
        assertTrue(m.alerts.isEmpty())       // watch app may not be open yet

        e.updateWatchBattery(battery(10))    // the watch reports on entering the pre-workout state
        assertEquals(listOf("WATCH BATTERY 10%"), m.alerts)
    }

    @Test
    fun chargingClearsTheWarning() {
        val m = AlertRecordingMessenger()
        val e = engine(m)
        e.prepare()
        e.updateWatchBattery(battery(20))
        e.updateWatchBattery(battery(20, charging = true))
        assertNull(RunState.lowWatchBatteryPercent.value)
    }

    @Test
    fun oldReportsAreIgnored() {
        val m = AlertRecordingMessenger()
        val e = engine(m)
        RunState.setWatchBattery(battery(10, ageMs = RunTrackerEngine.WATCH_BATTERY_MAX_AGE_MS + 60_000))
        e.prepare()
        assertNull(RunState.lowWatchBatteryPercent.value)
    }

    @Test
    fun eachPrepareCanWarnAgain() {
        val m = AlertRecordingMessenger()
        val e = engine(m)
        e.prepare()
        e.updateWatchBattery(battery(20))
        e.discard()
        e.prepare()
        e.updateWatchBattery(battery(20))
        assertEquals(2, m.alerts.size)
    }
}
