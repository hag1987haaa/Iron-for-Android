package hag1987haaa.pebble.iron.domain.settings

/**
 * 2x2 コックピット表示（中断中 / 終了画面 / 計測中 DETAIL 共通）の4スロットに配置できる指標。
 * ID は Pebble Watch 側の CockpitSlotType (app_state.h) と 1:1 対応する。
 */
enum class CockpitSlotType(val id: Int) {
    NONE(0),
    DISTANCE(1),
    STEPS(2),
    HEART_RATE(3),
    CLOCK(4),
    AVG_HR(5),
    MAX_HR(6),
    CALORIES(7),
    ELEVATION_GAIN(8),
    ALTITUDE(9),
    AVG_PACE(10),
    AVG_SPEED(11),
    AVG_POWER(12),
    AVG_CADENCE(13),
    // Skiing / snowboarding (runs found by SkiRunAnalyzer; lift rides excluded)
    SKI_DESCENT(14),
    SKI_RUNS(15),
    SKI_MAX_SPEED(16);

    companion object {
        const val SLOT_COUNT = 4
        val DEFAULT_SLOTS: List<Int> = listOf(DISTANCE.id, STEPS.id, HEART_RATE.id, CLOCK.id)

        fun fromId(id: Int): CockpitSlotType = entries.find { it.id == id } ?: NONE

        fun normalizeSlots(raw: List<Int>): List<Int> {
            return List(SLOT_COUNT) { idx ->
                val candidate = raw.getOrNull(idx) ?: DEFAULT_SLOTS[idx]
                if (entries.any { it.id == candidate }) candidate else DEFAULT_SLOTS[idx]
            }
        }
    }
}
