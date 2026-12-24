package app.ratecal

import app.ratecal.data.CalendarGrid
import app.ratecal.data.CbrParser
import app.ratecal.data.RateMath
import app.ratecal.data.Trend
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RateLogicTest {
    @Test
    fun parsesCbrValuePerNominal() {
        val xml = """
            <ValCurs Date="19.12.2026">
              <Valute ID="R01235">
                <CharCode>USD</CharCode>
                <Nominal>1</Nominal>
                <Value>83,1600</Value>
              </Valute>
              <Valute ID="R01239">
                <CharCode>JPY</CharCode>
                <Nominal>100</Nominal>
                <Value>55,0000</Value>
              </Valute>
              <Valute ID="R01239b">
                <CharCode>EUR</CharCode>
                <Nominal>1</Nominal>
                <Value>88,7100</Value>
              </Valute>
            </ValCurs>
        """.trimIndent()
        val rub = CbrParser.parse(xml)
        assertEquals(83.16, rub.getValue("USD"), 0.0001)
        assertEquals(0.55, rub.getValue("JPY"), 0.0001)
        assertEquals(88.71, RateMath.cross(rub, "EUR", "RUB")!!, 0.0001)
        assertEquals(88.71 / 83.16, RateMath.cross(rub, "EUR", "USD")!!, 0.0001)
        assertEquals(null, RateMath.cross(rub, "GBP", "RUB"))
    }

    @Test
    fun trendAgainstPreviousUpdate() {
        assertEquals(Trend.NONE, RateMath.trend(null, 88.71))
        assertEquals(Trend.NONE, RateMath.trend(88.71, null))
        assertEquals(Trend.UP, RateMath.trend(88.0, 88.71))
        assertEquals(Trend.DOWN, RateMath.trend(90.0, 88.71))
        assertEquals(Trend.FLAT, RateMath.trend(88.71, 88.71))
        assertEquals("▲", RateMath.arrow(Trend.UP))
        assertEquals("▼", RateMath.arrow(Trend.DOWN))
        assertEquals("", RateMath.arrow(Trend.NONE))
    }

    @Test
    fun december2026WeekStartsMondayAndMarksSaturday() {
        val grid = CalendarGrid.of(LocalDate.of(2026, 12, 19))
        assertEquals(listOf("П", "В", "С", "Ч", "П", "С", "В"), grid.headers)
        assertEquals(5, grid.weeks.size)
        assertNull(grid.weeks[0][0].day)
        assertEquals(1, grid.weeks[0][1].day)
        assertEquals(7, grid.weeks[1][0].day)
        val today = grid.weeks.flatten().first { it.day == 19 }
        assertTrue(today.isToday)
        assertTrue(today.isWeekend)
        val monday = grid.weeks.flatten().first { it.day == 14 }
        assertFalse(monday.isWeekend)
        assertFalse(monday.isToday)
        assertEquals(31, grid.weeks[4][3].day)
        assertNull(grid.weeks[4][4].day)
    }
}
