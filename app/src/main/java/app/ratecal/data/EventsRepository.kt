package app.ratecal.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.CancellationSignal
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object EventsRepository {
    /** Broadcast receivers have about ten seconds for everything. */
    private const val READ_TIMEOUT = 5_000L
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
    private val months = arrayOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

    fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun calendars(context: Context, signal: CancellationSignal? = null): List<DeviceCalendar> {
        if (!granted(context)) return emptyList()
        val uri = CalendarContract.Calendars.CONTENT_URI
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.VISIBLE,
        )
        val list = ArrayList<DeviceCalendar>()
        // A list that could not be read is an error, not "no calendars": hidden ones must stay hidden.
        requireNotNull(context.contentResolver.query(uri, projection, null, null, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, signal)).use { cursor ->
            val id = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
            val name = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
            val color = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)
            val account = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
            val visible = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.VISIBLE)
            while (cursor.moveToNext()) {
                list += DeviceCalendar(
                    id = cursor.getLong(id),
                    name = cursor.getString(name).orEmpty().ifBlank { "Календарь" },
                    color = if (cursor.isNull(color)) 0xFFD9A27A.toInt() else cursor.getInt(color),
                    account = cursor.getString(account).orEmpty(),
                    visible = cursor.getInt(visible) == 1,
                )
            }
        }
        return list
    }

    suspend fun load(context: Context, prefs: EventsPrefs): List<CalEvent>? {
        if (!granted(context)) return null
        val today = LocalDate.now()
        val end = if (prefs.includeTomorrow) today.plusDays(1) else today
        return read(context, prefs, today, end)?.filterNot { ended(it) }
    }

    suspend fun loadBetween(context: Context, prefs: EventsPrefs, start: LocalDate, end: LocalDate): List<CalEvent>? {
        if (!granted(context)) return null
        return read(context, prefs, start, end)
    }

    /** What to store after a read; null keeps the last known events, which a failed read must not erase. */
    internal fun cacheAfter(loaded: List<CalEvent>?, granted: Boolean, keepOld: Boolean): List<CalEvent>? = when {
        loaded != null -> loaded
        granted && keepOld -> null
        else -> emptyList()
    }

    /** A calendar missing from the list is shown only if the user turned it on. */
    internal fun unlisted(id: Long, name: String, color: Int): DeviceCalendar =
        DeviceCalendar(id = id, name = name, color = color, account = "", visible = false)

    /** Off the main thread; a cancelled or too slow query is stopped in the calendar provider as well. */
    private suspend fun read(context: Context, prefs: EventsPrefs, start: LocalDate, end: LocalDate): List<CalEvent>? =
        withContext(Dispatchers.IO) {
            coroutineScope {
                val signal = CancellationSignal()
                val guard = launch {
                    try {
                        delay(READ_TIMEOUT)
                    } finally {
                        signal.cancel()
                    }
                }
                val result = runCatching { query(context, prefs, start, end, signal) }
                    .onFailure { android.util.Log.w("RateCal", "calendar read: " + it.javaClass.simpleName) }
                    .getOrNull()
                guard.cancel()
                result
            }
        }

    private fun query(
        context: Context,
        prefs: EventsPrefs,
        startDay: LocalDate,
        endDay: LocalDate,
        signal: CancellationSignal,
    ): List<CalEvent> {
        val zone = ZoneId.systemDefault()
        val start = minOf(startDay.atStartOfDay(zone).toInstant().toEpochMilli(), startDay.toEpochDay()*86400000L)
        val end = maxOf(endDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), endDay.plusDays(1).toEpochDay()*86400000L)
        val known = calendars(context, signal).associateBy { it.id }
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.CALENDAR_COLOR,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
        )
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        android.content.ContentUris.appendId(builder, start)
        android.content.ContentUris.appendId(builder, end)
        val found = ArrayList<CalEvent>()
        requireNotNull(context.contentResolver.query(builder.build(), projection, null, null, null, signal)).use { cursor ->
            val titleI = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
            val beginI = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
            val endI = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
            val allDayI = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
            val calI = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
            val colorI = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_COLOR)
            val nameI = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val calendarId = cursor.getLong(calI)
                val calendar = known[calendarId]
                    ?: unlisted(calendarId, cursor.getString(nameI).orEmpty(), cursor.getInt(colorI))
                if (!prefs.allows(calendar)) continue
                val title = cursor.getString(titleI).orEmpty().ifBlank { "Без названия" }
                val kind = prefs.kinds[calendar.id] ?: kindOf(calendar.name + " " + calendar.account.substringAfter("local.samsung", ""), title)
                if (!prefs.allowsKind(kind)) continue
                val allDay = cursor.getInt(allDayI) == 1
                val begin = cursor.getLong(beginI)
                val eventEnd = cursor.getLong(endI)
                val date = localDate(begin, allDay, zone)
                if (localDate(maxOf(begin,eventEnd-1), allDay, zone) < startDay || date > endDay) continue
                found += CalEvent(
                    title = title,
                    begin = begin,
                    end = eventEnd,
                    allDay = allDay,
                    color = calendar.color,
                    kind = kind,
                )
            }
        }
        return found.sortedWith(compareBy<CalEvent> { localDate(it.begin, it.allDay) }.thenByDescending { it.allDay }.thenBy { it.begin })
    }

    fun kindOf(calendarName: String, title: String): EventKind {
        val haystack = "${calendarName.lowercase()} ${title.lowercase()}"
        val birthday = listOf("день рождения", "дни рождения", "birthday", "birthdays")
        val reminder = listOf("напоминани", "reminder", "reminders")
        return when {
            birthday.any { it in haystack } -> EventKind.BIRTHDAY
            reminder.any { it in haystack } -> EventKind.REMINDER
            else -> EventKind.EVENT
        }
    }

    fun localDate(begin: Long, allDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
        val instant = Instant.ofEpochMilli(begin)
        return if (allDay) instant.atZone(ZoneOffset.UTC).toLocalDate() else instant.atZone(zone).toLocalDate()
    }

    fun ended(event: CalEvent, now: Long = System.currentTimeMillis(), today: LocalDate = LocalDate.now()): Boolean =
        if (event.allDay) lastDay(event) < today else maxOf(event.begin, event.end) <= now

    fun lastDay(event: CalEvent, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        localDate(maxOf(event.begin, event.end - 1), event.allDay, zone)

    /** Dot colour for every day in the range that has an event, including all days of long events. */
    fun dots(events: List<CalEvent>, from: LocalDate, to: LocalDate): Map<LocalDate, Int> {
        val result = HashMap<LocalDate, Int>()
        for (event in events) {
            var day = localDate(event.begin, event.allDay).let { if (it < from) from else it }
            val last = lastDay(event).let { if (it > to) to else it }
            while (day <= last) {
                result.putIfAbsent(day, event.color)
                day = day.plusDays(1)
            }
        }
        return result
    }

    fun dayOffset(event: CalEvent, today: LocalDate = LocalDate.now()): Int {
        val date = localDate(event.begin, event.allDay)
        if (date < today && localDate(maxOf(event.begin,event.end - 1),event.allDay) >= today) return 0
        return (date.toEpochDay() - today.toEpochDay()).toInt()
    }

    fun dayLabel(offset: Int): String = if (offset == 0) "Сегодня" else "Завтра"

    fun listLabel(event: CalEvent, today: LocalDate = LocalDate.now()): String {
        val first = localDate(event.begin, event.allDay)
        val last = lastDay(event)
        return when {
            first <= today && today <= last -> "Сегодня"
            first == today.plusDays(1) -> "Завтра"
            last > first && last.month == first.month -> "${first.dayOfMonth}–${last.dayOfMonth} ${months[first.monthValue - 1]}"
            else -> "${first.dayOfMonth} ${months[first.monthValue - 1]}"
        }
    }

    fun subtitle(event: CalEvent, showTime: Boolean): String {
        val kind = when (event.kind) {
            EventKind.BIRTHDAY -> "День рождения"
            EventKind.REMINDER -> "Напоминание"
            EventKind.EVENT -> "Встреча"
        }
        if (event.allDay) return if (event.kind == EventKind.EVENT) "Весь день" else "$kind, весь день"
        if (!showTime) return kind
        val clock = Instant.ofEpochMilli(event.begin).atZone(ZoneId.systemDefault()).format(timeFormat)
        return "$kind, $clock"
    }

    fun clock(event: CalEvent): String =
        Instant.ofEpochMilli(event.begin).atZone(ZoneId.systemDefault()).toLocalTime().format(timeFormat)

    fun encode(events: List<CalEvent>): String = events.joinToString("\n") { event ->
        listOf(
            event.begin.toString(),
            event.end.toString(),
            if (event.allDay) "1" else "0",
            event.color.toString(),
            event.kind.name,
            event.title.replace("|", "/").replace("\n", " "),
        ).joinToString("|")
    }

    fun decode(raw: String?): List<CalEvent> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val parts = line.split("|", limit = 6)
            if (parts.size < 6) return@mapNotNull null
            CalEvent(
                begin = parts[0].toLongOrNull() ?: return@mapNotNull null,
                end = parts[1].toLongOrNull() ?: return@mapNotNull null,
                allDay = parts[2] == "1",
                color = parts[3].toIntOrNull() ?: 0xFFD9A27A.toInt(),
                kind = runCatching { EventKind.valueOf(parts[4]) }.getOrDefault(EventKind.EVENT),
                title = parts[5],
            )
        }.toList()
    }

    fun ids(raw: String?): Set<Long> =
        raw.orEmpty().split(",").mapNotNull { it.toLongOrNull() }.toSet()

    fun joinIds(ids: Set<Long>): String = ids.joinToString(",")

    fun morningMillis(hour: Int, minute: Int): Long {
        val zone = ZoneId.systemDefault()
        var date = LocalDate.now(zone).atTime(LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59)))
        if (!date.atZone(zone).toInstant().isAfter(Instant.now())) date = date.plusDays(1)
        return date.atZone(zone).toInstant().toEpochMilli()
    }
}
