package app.ratecal

import app.ratecal.data.*
import java.io.IOException
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class Version332Test {
    private val today = LocalDate.of(2026, 12, 26)
    private val board = CbrBoard(today, mapOf("USD" to 80.0))
    private val event = CalEvent("Встреча", 1L, 2L, false, 7, EventKind.EVENT)

    @Test fun failedReadKeepsEvents() {
        assertNull(EventsRepository.cacheAfter(null, granted = true, keepOld = true))
        assertEquals(emptyList<CalEvent>(), EventsRepository.cacheAfter(null, granted = false, keepOld = true))
        assertEquals(emptyList<CalEvent>(), EventsRepository.cacheAfter(null, granted = true, keepOld = false))
        assertEquals(emptyList<CalEvent>(), EventsRepository.cacheAfter(emptyList(), granted = true, keepOld = true))
        assertEquals(listOf(event), EventsRepository.cacheAfter(listOf(event), granted = true, keepOld = true))
    }

    @Test fun unlistedCalendarIsHidden() {
        val calendar = EventsRepository.unlisted(5L, "Личный", 7)
        assertFalse(EventsPrefs().allows(calendar))
        assertTrue(EventsPrefs(enabledHiddenIds = setOf(5L)).allows(calendar))
    }

    @Test fun missingPreviousDayIsNotAFailure() {
        assertEquals(emptyMap<String, Double>(), CbrClient.previousRates(board, null) { throw IOException("HTTP 503") })
    }

    @Test fun repeatedDateIsSkipped() {
        val asked = ArrayList<LocalDate>()
        val rates = CbrClient.previousRates(board, null) { day ->
            asked += day
            if (asked.size < 3) board else CbrBoard(day, mapOf("USD" to 79.0))
        }
        assertEquals(mapOf("USD" to 79.0), rates)
        assertEquals(today.minusDays(3), asked.last())
        // Seven repeats in a row: no change is shown rather than a comparison with itself.
        var calls = 0
        assertTrue(CbrClient.previousRates(board, null) { calls++; board }.isEmpty())
        assertEquals(7, calls)
    }

    @Test fun storedPreviousDaySavesRequests() {
        val stored = CbrPrevious(today, mapOf("USD" to 79.0))
        assertEquals(stored.rubPerUnit, CbrClient.previousRates(board, stored) { error("no request expected") })
        val older = CbrPrevious(today.minusDays(1), mapOf("USD" to 78.0))
        assertEquals(mapOf("USD" to 79.5), CbrClient.previousRates(board, older) { CbrBoard(it, mapOf("USD" to 79.5)) })
    }
}
