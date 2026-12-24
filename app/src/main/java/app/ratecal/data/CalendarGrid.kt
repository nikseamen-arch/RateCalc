package app.ratecal.data

import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

data class CalCell(
    val day: Int?,
    val isToday: Boolean,
    val isWeekend: Boolean,
)

data class MonthGrid(
    val year: Int,
    val month: Int,
    val weeks: List<List<CalCell>>,
    val weekStart: WeekStart = WeekStart.MONDAY,
) {
    val headers: List<String> = when (weekStart) {
        WeekStart.MONDAY -> listOf("П", "В", "С", "Ч", "П", "С", "В")
        WeekStart.SUNDAY -> listOf("В", "П", "В", "С", "Ч", "П", "С")
    }
}

object CalendarGrid {
    fun of(today: LocalDate = LocalDate.now(), weekStart: WeekStart = WeekStart.MONDAY): MonthGrid {
        val month = YearMonth.of(today.year, today.month)
        val first = month.atDay(1)
        val offset = when (weekStart) {
            WeekStart.MONDAY -> first.dayOfWeek.value - 1
            WeekStart.SUNDAY -> first.dayOfWeek.value % 7
        }
        val cells = ArrayList<CalCell>(42)
        repeat(offset) { cells += CalCell(day = null, isToday = false, isWeekend = false) }
        for (day in 1..month.lengthOfMonth()) {
            val date = month.atDay(day)
            val weekend = date.dayOfWeek.value >= 6
            cells += CalCell(day = day, isToday = date == today, isWeekend = weekend)
        }
        while (cells.size % 7 != 0) {
            cells += CalCell(day = null, isToday = false, isWeekend = false)
        }
        return MonthGrid(
            year = today.year,
            month = today.monthValue,
            weeks = cells.chunked(7),
            weekStart = weekStart,
        )
    }

    fun window(grid: MonthGrid, count: Int = 3): List<List<CalCell>> {
        val weeks = grid.weeks
        if (weeks.size <= count) return weeks
        val todayIndex = weeks.indexOfFirst { week -> week.any { it.isToday } }.coerceAtLeast(0)
        var start = todayIndex - count / 2
        if (start < 0) start = 0
        if (start + count > weeks.size) start = weeks.size - count
        return weeks.subList(start, start + count)
    }

    fun monthTitle(grid: MonthGrid): String {
        val name = Month.of(grid.month).getDisplayName(TextStyle.FULL_STANDALONE, Locale("ru"))
        return "$name ${grid.year}".lowercase(Locale("ru"))
    }
}
