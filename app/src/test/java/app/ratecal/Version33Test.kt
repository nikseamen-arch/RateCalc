package app.ratecal

import app.ratecal.data.*
import app.ratecal.widget.MonthCursor
import app.ratecal.widget.WidgetPlate
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class Version33Test {
    private val day = LocalDate.of(2026, 12, 24)
    private fun millis(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun trip(from: LocalDate, until: LocalDate) =
        CalEvent("Поездка", millis(from), millis(until.plusDays(1)), true, 7, EventKind.EVENT)

    @Test fun yahooChart() {
        val start = 1798070400L
        val raw = """{"chart":{"result":[{"meta":{"regularMarketPrice":83.4},"timestamp":[$start,${start + 86400},${start + 172800}],
            "indicators":{"quote":[{"close":[82.0,null,83.1]}]}}]}}"""
        val quote = YahooClient.parse(raw)!!
        assertEquals(83.4, quote.price, 1e-9)
        assertEquals(82.0, quote.previous!!, 1e-9)
        assertEquals(listOf(82.0, 83.4), quote.closes.map { it.second })
        assertNull(YahooClient.parse("""{"chart":{"result":null}}"""))
    }

    @Test fun moexEuroAndMissingPairs() {
        val raw = """{"securities":{"columns":["SECID","FACEVALUE","FACEUNIT","CURRENCYID","PREVPRICE"],"data":[
            ["EUR_RUB__TOM",1,"EUR","RUB",96.0],["CNYRUB_TOD",1,"CNY","RUB",11.0],["CNYRUB_TOM",1,"CNY","RUB",12.0],["GBPRUB_TOM",1,"GBP","RUB",null]]},
            "marketdata":{"columns":["SECID","LAST"],"data":[["EUR_RUB__TOM",97.0],["CNYRUB_TOM",12.3],["CNYRUB_TOD",11.1],["GBPRUB_TOM",null]]}}"""
        val book = MoexClient.parse(raw)
        assertEquals(97.0, book.rubPerUnit.getValue("EUR"), 1e-9)
        assertEquals(12.3, book.rubPerUnit.getValue("CNY"), 1e-9)
        assertEquals(12.0, book.previous.getValue("CNY"), 1e-9)
        assertFalse("GBP" in book.rubPerUnit)
        assertEquals("USD", MoexClient.baseCode("USDRUB_TOM", "USD", "RUB", 1.0))
    }

    @Test fun whitePlateKeepsHue() {
        val look = WidgetLook.defaults(WidgetKind.COMBINED).copy(plate = PlateStyle.WHITE, alphaPercent = 100)
        val tone = look.toned(Appearance())
        for (color in listOf(tone.upColor, tone.downColor, tone.weekendColor, tone.dividerColor, tone.todayColor)) {
            assertTrue(ColorTone.contrastOnWhite(color) >= 4.5)
        }
        assertTrue((tone.weekendColor shr 16 and 255) > (tone.weekendColor and 255))
        assertEquals(Appearance.DEFAULT_WEEKEND, look.toned(Appearance(autoContrast = false)).weekendColor)
        assertEquals(Appearance.DEFAULT_UP, look.copy(plate = PlateStyle.BLACK).toned(Appearance()).upColor)
    }

    @Test fun presetTodayColourHasRing() {
        assertEquals(0xFFFACC15.toInt(), ColorTone.nearest(0xFFFFD464.toInt(), ColorPalette.swatches))
    }

    @Test fun longEventsCoverEveryDay() {
        val event = trip(LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 28))
        val dots = EventsRepository.dots(listOf(event), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 27))
        assertEquals(setOf(26, 27), dots.keys.map { it.dayOfMonth }.toSet())
        assertEquals("26–28 дек", EventsRepository.listLabel(event, day))
        assertEquals("Сегодня", EventsRepository.listLabel(event, LocalDate.of(2026, 12, 27)))
        assertTrue(EventsRepository.ended(event, today = LocalDate.of(2026, 12, 29)))
        assertFalse(EventsRepository.ended(event, today = LocalDate.of(2026, 12, 28)))
    }

    @Test fun openedMonthLastsOneDay() {
        assertEquals(YearMonth.of(2027, 3), MonthCursor.parse("2027-03|$day", day))
        assertEquals(YearMonth.of(2026, 12), MonthCursor.parse("2027-03|2026-12-23", day))
        assertEquals(YearMonth.of(2026, 12), MonthCursor.parse("2027-03", day))
    }

    @Test fun plateBitmapStaysSmall() {
        for ((w, h) in listOf(340 to 120, 340 to 420, 700 to 420)) {
            val scale = WidgetPlate.plateScale(w, h)
            assertTrue(w * scale * h * scale * 4 <= 361_000f)
        }
    }

    @Test fun firstLoadIgnoresNightPause() {
        val allDay = RefreshPolicy(nightFrom = 0, nightUntil = 1439)
        val empty = Snapshot.Empty.copy(refresh = allDay)
        assertTrue(app.ratecal.work.AutoRefresh.shouldFetchRates(empty))
        assertFalse(app.ratecal.work.AutoRefresh.shouldFetchRates(empty.copy(updatedAtMillis = 1L, refresh = allDay.copy(nightUntil = 1440 - 1))) &&
            java.time.LocalTime.now().toSecondOfDay() / 60 < 1439)
    }

    @Test fun moexWithoutTradesIsNotAFailure() {
        val raw = """{"securities":{"columns":["SECID","FACEVALUE","FACEUNIT","CURRENCYID","PREVPRICE"],"data":[["USD000UTSTOM",1,"USD","RUB",83.2]]},
            "marketdata":{"columns":["SECID","LAST"],"data":[["USD000UTSTOM",null]]}}"""
        assertThrows(NoTradesException::class.java) { MoexClient.parse(raw) }
        assertEquals("USD", MoexClient.baseCode("USD000UTSTOM", "USD", "RUB", 1.0))
        assertNull(MoexClient.baseCode("USDRUB_TOM1D", "USD", "RUB", 1.0))
        assertNull(MoexClient.baseCode("CNYRUBTODTOM", "CNY", "RUB", 1.0))
    }

    @Test fun sourcesCannotAllBeOff() {
        assertEquals(setOf(RateSource.MOEX), SourceChoice.decode("MOEX,OLD"))
        assertEquals(emptySet<RateSource>(), SourceChoice.decode("CBR,MOEX,YAHOO"))
        assertEquals(emptySet<RateSource>(), SourceChoice.decode(null))
        val off = setOf(RateSource.MOEX, RateSource.YAHOO)
        assertEquals(off, SourceChoice.decode(SourceChoice.encode(off)))
    }

    @Test fun statusRoundTrip() {
        val status = SourceStatus(SourceHealth.PARTIAL, "Нет данных: GBP/RUB")
        assertEquals(status, SourceStatus.decode(status.encode()))
        assertEquals(SourceHealth.UNKNOWN, SourceStatus.decode(null).health)
    }
}
