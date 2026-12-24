package app.ratecal

import app.ratecal.data.*
import app.ratecal.widget.Fit
import app.ratecal.work.AutoRefresh
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class WidgetTest {
    @Test fun transparentRoundTrip() {
        for(kind in WidgetKind.entries) {
            val look = WidgetLook.defaults(kind).copy(plate=PlateStyle.NONE, alphaPercent=83)
            val restored = WidgetLook.decode(WidgetLook.encode(look), kind)
            assertEquals(look, restored)
            assertTrue(restored.transparent)
            assertEquals(PlateStyle.NONE, restored.toned(Appearance()).plate)
            for(style in PlateStyle.entries) {
                assertTrue(look.copy(plate=style,alphaPercent=0).normalized().transparent)
                assertEquals(style == PlateStyle.NONE,look.copy(plate=style).transparent)
            }
        }
    }
    @Test fun quietBoundaries() {
        val policy = RefreshPolicy()
        assertTrue(policy.quietAt(23*60))
        assertTrue(policy.quietAt(0))
        assertFalse(policy.quietAt(420))
        assertFalse(policy.copy(nightUntil=1380).quietAt(0))
        assertTrue(policy.copy(nightFrom=0).quietAt(419))
    }
    @Test fun manualNeverSchedules() {
        val snapshot = Snapshot.Empty.copy(refresh=RefreshPolicy(intervalMinutes=0,skipNight=false))
        assertFalse(AutoRefresh.shouldFetchRates(snapshot,true))
        assertFalse(AutoRefresh.shouldFetchRates(snapshot,false))
    }
    @Test fun crossingMidnight() {
        val date = LocalDate.of(2026,12,20)
        val start = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val yesterday = CalEvent("A",start-86400000,start,true,0,EventKind.EVENT)
        assertEquals(-1,EventsRepository.dayOffset(yesterday,date))
        assertEquals(0,EventsRepository.dayOffset(yesterday.copy(end=start+86400000),date))
    }
    @Test fun moexPairs() {
        assertEquals("CNY",MoexClient.baseCode("CNYRUB_TOM","CNY","RUB",1.0))
        assertNull(MoexClient.baseCode("CNYRUB_TOM","CNY","USD",1.0))
        assertNull(MoexClient.baseCode("EURUSD_TOM","EUR","USD",1.0))
        assertNull(MoexClient.baseCode("CNYRUB_TOM","CNY","RUB",0.0))
        assertNull(MoexClient.baseCode("CNYRUB_TOM","JPY","RUB",1.0))
    }
    @Test fun resize() {
        fun fit(h:Int) = Fit.plan(340,h,6,3,3,WidgetLook.defaults(WidgetKind.COMBINED),3f,1f)
        assertEquals(0,fit(86).events)
        assertEquals(3,fit(330).events)
        assertEquals(6,fit(330).rows)
        assertTrue(fit(86).rows < fit(330).rows)
    }
}
