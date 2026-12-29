package hag1987haaa.pebble.iron.util

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** Calendar week helpers that honour the "week starts on Sunday" setting. */
object WeekUtils {
    /** Column of [day] in a week row: 0 = first day of the week. */
    fun columnOf(day: DayOfWeek, sundayFirst: Boolean): Int =
        if (sundayFirst) (day.ordinal + 1) % 7 else day.ordinal

    /** First day of the week that contains [date]. */
    fun weekStart(date: LocalDate, sundayFirst: Boolean): LocalDate =
        date.minus(columnOf(date.dayOfWeek, sundayFirst), DateTimeUnit.DAY)

    /** Days of the week in display order. */
    fun orderedDays(sundayFirst: Boolean): List<DayOfWeek> =
        if (sundayFirst) listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.take(6) else DayOfWeek.entries
}
