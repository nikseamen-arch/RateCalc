package app.ratecal

import app.ratecal.data.CalEvent
import app.ratecal.data.EventKind
import app.ratecal.data.EventsPrefs
import app.ratecal.data.LockFace
import app.ratecal.data.LockPlan
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class LockPlanTest {
    private val zone = ZoneId.of("Asia/Riyadh")
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun timed(title: String, begin: Long, end: Long) = CalEvent(title, begin, end, false, 0, EventKind.EVENT)
    private fun whole(title: String, day: Int, kind: EventKind = EventKind.EVENT, days: Int = 1): CalEvent {
        val begin = LocalDateTime.of(2026, 12, day, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        return CalEvent(title, begin, begin + days * 86_400_000L, true, 0, kind)
    }
    private fun face(now: Long, vararg events: CalEvent, prefs: EventsPrefs = EventsPrefs(), rate: Pair<String, String>? = null) =
        LockPlan.build(events.toList(), prefs, now, zone, rate)
    private fun LockFace.text() = listOf(number, top, bottom, extra)

    @Test fun dateWithoutEvents() {
        val face = face(at(29, 9))
        assertEquals(listOf("29", "декабря", "вторник", 0), face.text())
        assertEquals(at(29, 18), face.until)
        assertEquals(at(30, 0), face(at(29, 19)).until)
    }

    @Test fun nearestEventReplacesDate() {
        val meeting = timed("Планёрка", at(29, 15), at(29, 16))
        val late = timed("Ужин", at(29, 20), at(29, 21))
        assertEquals(listOf(null, "15:00", "Планёрка", 1), face(at(29, 9), late, meeting).text())
        assertEquals(at(29, 14, 30), face(at(29, 9), late, meeting).until)
        assertEquals(listOf(null, "до 16:00", "Планёрка", 1), face(at(29, 15), late, meeting).text())
        assertEquals(listOf(null, "20:00", "Ужин", 0), face(at(29, 16), late, meeting).text())
        assertEquals("декабря", face(at(29, 21), late, meeting).top)
    }

    @Test fun runningEventGivesWayToTheNext() {
        val long = timed("Смена", at(29, 9), at(29, 18))
        val call = timed("Звонок", at(29, 12), at(29, 13))
        assertEquals("Смена", face(at(29, 11, 29), long, call).bottom)
        assertEquals("Звонок", face(at(29, 11, 30), long, call).bottom)
        assertEquals("до 13:00", face(at(29, 12, 10), long, call).top)
        assertEquals("до 18:00", face(at(29, 13), long, call).top)
    }

    @Test fun allDayAndBirthday() {
        assertEquals(listOf(null, "Сегодня", "Отпуск", 0), face(at(29, 9), whole("Отпуск", 28, days = 5)).text())
        val anna = whole("Анна", 29, EventKind.BIRTHDAY)
        assertEquals(listOf(null, "Анна", "день рождения", 1), face(at(29, 9), whole("Отпуск", 29), anna).text())
        assertEquals("Сегодня", face(at(29, 9), whole("День рождения Анны", 29, EventKind.BIRTHDAY)).bottom)
        // A meeting has a time, so it comes before the birthday.
        assertEquals("15:00", face(at(29, 9), anna, timed("Планёрка", at(29, 15), at(29, 16))).top)
    }

    @Test fun severalDaysWithClock() {
        val trip = timed("Поездка", at(28, 10), at(30, 12))
        assertEquals("Сегодня", face(at(29, 9), trip).top)
        assertEquals("10:00", face(at(28, 9), trip).top)
        assertEquals("Сегодня", face(at(28, 11), trip).top)
        assertEquals("до 12:00", face(at(30, 9), trip).top)
    }

    @Test fun tomorrowOnlyInTheEvening() {
        val doctor = timed("Врач", at(30, 10), at(30, 11))
        assertEquals("29", face(at(29, 17, 59), doctor).number)
        val evening = face(at(29, 18), doctor, whole("Отпуск", 30))
        assertEquals(listOf(null, "Завтра 10:00", "Врач", 1), evening.text())
        assertEquals(30, evening.day.dayOfMonth)
        assertEquals("29", face(at(29, 18), doctor, prefs = EventsPrefs(includeTomorrow = false)).number)
        assertEquals("завтра день рождения", face(at(29, 18), whole("Анна", 30, EventKind.BIRTHDAY)).bottom)
        // Something is still ahead today.
        assertEquals("20:00", face(at(29, 18), doctor, timed("Ужин", at(29, 20), at(29, 21))).top)
    }

    @Test fun hiddenTitlesNeverLeak() {
        val hide = EventsPrefs(lockHideTitles = true)
        val secret = "Тайна"
        val cases = listOf(
            face(at(29, 9), timed(secret, at(29, 15), at(29, 16)), prefs = hide),
            face(at(29, 15), timed(secret, at(29, 15), at(29, 16)), prefs = hide),
            face(at(29, 9), whole(secret, 29), prefs = hide),
            face(at(29, 9), whole(secret, 29, EventKind.BIRTHDAY), prefs = hide),
            face(at(29, 19), timed(secret, at(30, 10), at(30, 11)), prefs = hide),
            face(at(29, 19), whole(secret, 30, EventKind.BIRTHDAY), prefs = hide),
        )
        cases.forEach { assertFalse(it.toString(), secret in it.toString()) }
    }

    @Test fun rateStandsInForTheDateOnly() {
        val rate = "92,45" to "USD/RUB ↑"
        val on = EventsPrefs(lockRate = true)
        assertEquals("декабря", face(at(29, 9), rate = rate).top)
        assertEquals("92,45", face(at(29, 9), prefs = on, rate = rate).top)
        assertTrue(face(at(29, 9), prefs = on, rate = rate).rate)
        assertEquals("декабря", face(at(29, 9), prefs = on).top)
        assertEquals("15:00", face(at(29, 9), timed("Планёрка", at(29, 15), at(29, 16)), prefs = on, rate = rate).top)
    }

    @Test fun pointEventAndUntilIsAlwaysAhead() {
        val point = timed("Таблетка", at(29, 12), at(29, 12))
        assertEquals("12:00", face(at(29, 11, 45), point).top)
        assertEquals("декабря", face(at(29, 12), point).top)
        for (hour in 0..23) assertTrue(face(at(29, hour), point).until > at(29, hour))
    }
}
