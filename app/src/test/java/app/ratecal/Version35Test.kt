package app.ratecal

import app.ratecal.data.BottomKind
import app.ratecal.data.BottomRule
import app.ratecal.data.YieldPrefs
import app.ratecal.widget.WidgetVeil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Version35Test {
    private fun kind(
        app: String,
        ongoing: Boolean = true,
        media: Boolean = false,
        promoted: Boolean = false,
        samsungLive: Boolean = false,
        call: Boolean = false,
    ) = BottomRule.kind(app, ongoing, media, promoted, samsungLive, call)

    @Test fun onlyWhatTakesTheBottomOfTheScreenCounts() {
        assertEquals(BottomKind.MEDIA, kind("ru.volna.radio.plus", media = true))
        assertEquals(BottomKind.MEDIA, kind("paused.player", ongoing = false, media = true))
        assertEquals(BottomKind.MODE, kind("com.samsung.android.app.routines"))
        assertEquals(BottomKind.LIVE, kind("com.sec.android.app.clockpackage"))
        assertEquals(BottomKind.LIVE, kind("some.maps", promoted = true))
        assertEquals(BottomKind.LIVE, kind("some.taxi", samsungLive = true))
        assertEquals(BottomKind.LIVE, kind("some.phone", call = true))
        assertNull(kind("some.vpn"))
        assertNull(kind("some.messenger", ongoing = false))
        assertNull(kind("missed.call", ongoing = false, call = true))
        assertNull(kind("com.samsung.android.app.routines", ongoing = false))
    }

    @Test fun widgetsGiveWayOnlyOnTheLockScreen() {
        val prefs = YieldPrefs(level = 15)
        val media = listOf(BottomKind.MEDIA)
        assertEquals(15, prefs.visible(locked = true, bottom = media))
        assertEquals(100, prefs.visible(locked = false, bottom = media))
        assertEquals(100, prefs.visible(locked = true, bottom = emptyList()))
        assertEquals(100, prefs.copy(media = false).visible(locked = true, bottom = media))
        assertEquals(15, prefs.copy(media = false).visible(locked = true, bottom = media + BottomKind.MODE))
        assertEquals(0, YieldPrefs().visible(locked = true, bottom = media))
    }

    @Test fun fadeEndsExactlyAtTheTarget() {
        assertEquals(listOf(90, 80, 70, 60, 50, 40, 30, 20, 10, 0), WidgetVeil.steps(100, 0, 10))
        assertEquals(100, WidgetVeil.steps(15, 100, 5).last())
        assertEquals(listOf(100), WidgetVeil.steps(99, 100, 10))
        assertEquals(emptyList<Int>(), WidgetVeil.steps(30, 30, 10))
    }

    @Test fun levelIsAlwaysOneOfTheOffered() {
        assertEquals(0, YieldPrefs(level = -5).normalized().level)
        assertEquals(30, YieldPrefs(level = 33).normalized().level)
        assertEquals(50, YieldPrefs(level = 900).normalized().level)
    }

    @Test fun doNotDisturbTakesTheBottom() {
        // NotificationManager: 0 unknown, 1 everything is let through, 2 priority, 3 silence, 4 alarms
        assertEquals(listOf(false, false, true, true, true), (0..4).map(app.ratecal.data.BottomRule::quiet))
    }
}
