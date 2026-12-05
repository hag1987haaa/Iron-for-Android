package hag1987haaa.pebble.iron.domain.tracker

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// ランニングの進行状態を定義
enum class RunStatus {
    IDLE,       // 未開始
    PREPARING,  // GPS探索中
    READY,      // GPS捕捉・開始待ち
    ACTIVE,     // 計測中
    PAUSED,     // 一時停止
    FINISHED,   // 終了・保存待ち
    RESULT      // リザルト表示
}

/**
 * Battery report from the Iron watch app (PebbleKit2 doesn't expose the watch battery).
 * The watch sends the charge percent in the low byte and sets bit 8 while charging or plugged in.
 */
data class WatchBattery(val percent: Int, val charging: Boolean, val receivedAtMs: Long) {
    companion object {
        fun decode(value: Int, nowMs: Long) =
            WatchBattery(percent = (value and 0xFF).coerceIn(0, 100), charging = (value and 0x100) != 0, receivedAtMs = nowMs)
    }
}

object RunState {
    private val _currentStats = MutableStateFlow(RunStatistics())
    val currentStats: StateFlow<RunStatistics> = _currentStats.asStateFlow()

    private val _status = MutableStateFlow(RunStatus.IDLE)
    val status: StateFlow<RunStatus> = _status.asStateFlow()

    fun updateStats(stats: RunStatistics) {
        _currentStats.value = stats
    }

    fun setStatus(newStatus: RunStatus) {
        _status.value = newStatus
    }

    private val _watchBattery = MutableStateFlow<WatchBattery?>(null)
    /** Last battery report from the watch, or null if none has arrived yet. */
    val watchBattery: StateFlow<WatchBattery?> = _watchBattery.asStateFlow()

    private val _lowWatchBatteryPercent = MutableStateFlow<Int?>(null)
    /** Set while preparing a workout with a low watch battery: the percent to warn about. */
    val lowWatchBatteryPercent: StateFlow<Int?> = _lowWatchBatteryPercent.asStateFlow()

    fun setWatchBattery(battery: WatchBattery?) {
        _watchBattery.value = battery
    }

    fun setLowWatchBatteryPercent(percent: Int?) {
        _lowWatchBatteryPercent.value = percent
    }
}
