package app.ratecal

import app.ratecal.data.*
import app.ratecal.work.AutoRefresh
import app.ratecal.work.Latest
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class Version34Test {
    private fun day(number: Int) = LocalDate.of(2026, 12, number)

    @Test fun roubleHistoryUsesDaysOfThePair() {
        val usd = "USD" to listOf(day(1) to 80.0, day(2) to 81.0)
        val eur = "EUR" to listOf(day(1) to 90.0, day(2) to 91.0, day(3) to 92.0)
        val direct = CurrencyPair("EUR", "RUB")
        val inverse = CurrencyPair("RUB", "EUR")
        val cross = CurrencyPair("EUR", "USD")
        for (series in listOf(mapOf(usd, eur), mapOf(eur, usd))) {
            val history = RateHistory.crossAll(series, listOf(direct, inverse, cross))
            assertEquals(listOf(90.0, 91.0, 92.0), history[direct.label])
            assertEquals(3, history.getValue(inverse.label).size)
            assertEquals(2, history.getValue(cross.label).size)
        }
    }

    @Test fun importRejectsBadPairs() {
        SettingsStore.checkPairs("USD/RUB,EUR/RUB")
        val seven = "USD/RUB,EUR/RUB,GBP/RUB,CNY/RUB,CHF/RUB,JPY/RUB,EUR/USD"
        for (raw in listOf("", "USD/RUB,USD/RUB", "USD/XXX", "USD/USD", seven)) {
            assertThrows(raw, ImportException::class.java) { SettingsStore.checkPairs(raw) }
        }
    }

    @Test fun failedSourceIsLeftAlone() {
        val now = System.currentTimeMillis()
        val due = Snapshot.Empty.copy(refresh = RefreshPolicy(skipNight = false), updatedAtMillis = 1L)
        assertTrue(AutoRefresh.shouldFetchRates(due))
        assertFalse(AutoRefresh.shouldFetchRates(due.copy(retryAtMillis = now + 60_000)))
        assertFalse(AutoRefresh.shouldFetchRates(due.copy(updatedAtMillis = null, retryAtMillis = now + 60_000)))
        assertTrue(AutoRefresh.shouldFetchRates(due.copy(retryAtMillis = now - 1)))
        // The clock was moved back by a day.
        assertTrue(AutoRefresh.shouldFetchRates(due.copy(retryAtMillis = now + 86_400_000)))
        assertTrue(RetryPause.after(null, true) < RetryPause.after(503, true))
        assertEquals(RetryPause.LONGEST, RetryPause.after(404, false))
    }

    @Test fun lostWifiStopsTheSeries() {
        var asked = 0
        val route = Route { asked++; throw WifiLostException() }
        assertThrows(WifiLostException::class.java) { YahooClient.fetch(route, setOf("USD", "EUR", "GBP")) }
        assertEquals(1, asked)
    }

    @Test fun burstOfSignalsIsOneMoreRun() = runBlocking {
        val latest = Latest()
        val gate = CompletableDeferred<Unit>()
        var runs = 0
        var state = 0
        var seen = -1
        val first = launch { latest.run { runs++; gate.await(); seen = state } }
        yield()
        val rest = List(5) { launch { state++; latest.run { runs++; seen = state } } }
        yield()
        gate.complete(Unit)
        (rest + first).forEach { it.join() }
        assertEquals(2, runs)
        assertEquals(5, seen)
    }

    @Test fun failedRunDoesNotCoverOthers() = runBlocking {
        val latest = Latest()
        runCatching { latest.run { error("broken") } }
        var runs = 0
        latest.run { runs++ }
        assertEquals(1, runs)
    }
}
