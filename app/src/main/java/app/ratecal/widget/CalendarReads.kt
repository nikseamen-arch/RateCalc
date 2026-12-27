package app.ratecal.widget

import android.content.Context
import app.ratecal.data.CalEvent
import app.ratecal.data.EventsPrefs
import app.ratecal.data.EventsRepository
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/**
 * Events already read for the widgets, so that a new colour or rate does not query the calendar again.
 * Used only from the drawing queue; [invalidate] may be called from anywhere.
 */
internal object CalendarReads {
    private data class Key(val prefs: EventsPrefs, val from: LocalDate, val to: LocalDate)
    private class Entry(val events: List<CalEvent>, val version: Int)

    private const val LIMIT = 6
    private val version = AtomicInteger()
    private val entries = LinkedHashMap<Key, Entry>()

    fun invalidate() {
        version.incrementAndGet()
    }

    suspend fun between(context: Context, prefs: EventsPrefs, from: LocalDate, to: LocalDate): List<CalEvent> {
        if (!EventsRepository.granted(context)) {
            entries.clear()
            return emptyList()
        }
        val key = Key(prefs, from, to)
        val now = version.get()
        val old = entries[key]
        if (old != null && old.version == now) return old.events
        // If the calendar does not answer, the last known events of the same days stay.
        val fresh = EventsRepository.loadBetween(context, prefs, from, to) ?: return old?.events.orEmpty()
        entries.remove(key)
        entries[key] = Entry(fresh, now)
        while (entries.size > LIMIT) entries.remove(entries.keys.first())
        return fresh
    }
}
