package app.ratecal.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * What the lock screen widget shows. [number] is the day of the month and is null for events and rates.
 * [until] is the moment when the picture may change by itself.
 */
data class LockFace(
    val number: String?,
    val top: String,
    val bottom: String,
    val extra: Int,
    val day: LocalDate,
    val rate: Boolean,
    val until: Long,
)

/** The nearest event, otherwise the date (or a rate, if chosen). Pure: the clock and the zone come from outside. */
object LockPlan {
    /** The next event replaces a running one this long before it begins. */
    const val AHEAD = 30 * 60_000L
    /** From this hour an evening without events shows the ones of tomorrow. */
    val EVENING: LocalTime = LocalTime.of(18, 0)
    private const val DAY = 24 * 60 * 60_000L
    private const val NO_TITLE = "Событие"
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private val months = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
    private val days = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")

    /** [rate] is a value and its caption, already formatted; it stands in for the date only. */
    fun build(events: List<CalEvent>, prefs: EventsPrefs, now: Long, zone: ZoneId, rate: Pair<String, String>? = null): LockFace {
        val moment = Instant.ofEpochMilli(now).atZone(zone)
        val today = moment.toLocalDate()
        val alive = events.filterNot { EventsRepository.ended(it, now, today) }
        val current = alive.filter { today in first(it, zone)..last(it, zone) }
        val until = nextChange(alive, moment, prefs)
        nearest(current, now, today, zone)?.let { return face(it, current.size - 1, prefs, now, today, zone, until) }
        if (prefs.includeTomorrow && moment.toLocalTime() >= EVENING) {
            val tomorrow = today.plusDays(1)
            val next = alive.filter { first(it, zone) == tomorrow }
            val event = next.filterNot { it.allDay }.minByOrNull { it.begin } ?: next.firstOrNull()
            if (event != null) return tomorrowFace(event, next.size - 1, prefs, tomorrow, zone, until)
        }
        if (prefs.lockRate && rate != null) return LockFace(null, rate.first, rate.second, 0, today, true, until)
        return LockFace(today.dayOfMonth.toString(), months[today.monthValue - 1], days[today.dayOfWeek.value - 1], 0, today, false, until)
    }

    private fun first(event: CalEvent, zone: ZoneId) = EventsRepository.localDate(event.begin, event.allDay, zone)
    private fun last(event: CalEvent, zone: ZoneId) = EventsRepository.lastDay(event, zone)

    /** Has no useful clock time today: an all-day event or the middle of a long one. */
    private fun wholeDay(event: CalEvent, today: LocalDate, zone: ZoneId) =
        event.allDay || first(event, zone) < today && last(event, zone) > today

    private fun nearest(current: List<CalEvent>, now: Long, today: LocalDate, zone: ZoneId): CalEvent? {
        val (whole, timed) = current.partition { wholeDay(it, today, zone) }
        val next = timed.filter { it.begin > now }.minByOrNull { it.begin }
        val running = timed.filter { it.begin <= now }.maxByOrNull { it.begin }
        return when {
            running == null -> next
            next != null && next.begin - now <= AHEAD -> next
            else -> running
        } ?: whole.firstOrNull { it.kind == EventKind.BIRTHDAY } ?: whole.firstOrNull()
    }

    private fun face(event: CalEvent, extra: Int, prefs: EventsPrefs, now: Long, today: LocalDate, zone: ZoneId, until: Long): LockFace {
        val whole = wholeDay(event, today, zone)
        if (whole && event.kind == EventKind.BIRTHDAY) return birthday(event, "Сегодня", extra, prefs, today, until)
        val top = when {
            whole -> "Сегодня"
            event.begin > now -> clock(event.begin, zone)
            event.end - now > DAY -> "Сегодня"
            else -> "до " + clock(event.end, zone)
        }
        return LockFace(null, top, title(event, prefs), extra, today, false, until)
    }

    private fun tomorrowFace(event: CalEvent, extra: Int, prefs: EventsPrefs, day: LocalDate, zone: ZoneId, until: Long): LockFace {
        if (event.allDay && event.kind == EventKind.BIRTHDAY) return birthday(event, "Завтра", extra, prefs, day, until)
        val top = if (event.allDay) "Завтра" else "Завтра " + clock(event.begin, zone)
        return LockFace(null, top, title(event, prefs), extra, day, false, until)
    }

    /** The name is the point here, so it goes first. */
    private fun birthday(event: CalEvent, day: String, extra: Int, prefs: EventsPrefs, date: LocalDate, until: Long): LockFace {
        if (prefs.lockHideTitles) return LockFace(null, day, "День рождения", extra, date, false, until)
        val named = listOf("рождения", "birthday").any { it in event.title.lowercase() }
        val bottom = if (named) day else if (day == "Сегодня") "день рождения" else "завтра день рождения"
        return LockFace(null, event.title, bottom, extra, date, false, until)
    }

    private fun title(event: CalEvent, prefs: EventsPrefs) = if (prefs.lockHideTitles) NO_TITLE else event.title
    private fun clock(millis: Long, zone: ZoneId): String = Instant.ofEpochMilli(millis).atZone(zone).format(time)

    private fun nextChange(events: List<CalEvent>, moment: ZonedDateTime, prefs: EventsPrefs): Long {
        val now = moment.toInstant().toEpochMilli()
        val day = moment.toLocalDate()
        val points = ArrayList<Long>()
        points += day.plusDays(1).atStartOfDay(moment.zone).toInstant().toEpochMilli()
        if (prefs.includeTomorrow) points += day.atTime(EVENING).atZone(moment.zone).toInstant().toEpochMilli()
        for (event in events) if (!event.allDay) {
            points += event.begin - AHEAD
            points += event.begin
            points += event.end
        }
        return points.filter { it > now }.min()
    }
}
