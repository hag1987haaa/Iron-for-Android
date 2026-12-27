package hag1987haaa.pebble.iron.util

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class WeekUtilsTest {
    // 2026-12-27 is a Sunday.
    private val sunday = LocalDate(2026, 12, 27)
    private val wednesday = LocalDate(2026, 12, 23)

    @Test
    fun mondayFirstKeepsTheCurrentLayout() {
        assertEquals(0, WeekUtils.columnOf(DayOfWeek.MONDAY, sundayFirst = false))
        assertEquals(6, WeekUtils.columnOf(DayOfWeek.SUNDAY, sundayFirst = false))
        assertEquals(LocalDate(2026, 12, 21), WeekUtils.weekStart(sunday, sundayFirst = false))
        assertEquals(LocalDate(2026, 12, 21), WeekUtils.weekStart(wednesday, sundayFirst = false))
    }

    @Test
    fun sundayFirstStartsTheWeekOnSunday() {
        assertEquals(0, WeekUtils.columnOf(DayOfWeek.SUNDAY, sundayFirst = true))
        assertEquals(6, WeekUtils.columnOf(DayOfWeek.SATURDAY, sundayFirst = true))
        assertEquals(sunday, WeekUtils.weekStart(sunday, sundayFirst = true))
        assertEquals(LocalDate(2026, 12, 20), WeekUtils.weekStart(wednesday, sundayFirst = true))
        assertEquals(DayOfWeek.SUNDAY, WeekUtils.orderedDays(true).first())
        assertEquals(DayOfWeek.SATURDAY, WeekUtils.orderedDays(true).last())
    }
}
