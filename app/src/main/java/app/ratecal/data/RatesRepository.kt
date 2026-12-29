package app.ratecal.data

import android.content.Context
import app.ratecal.work.AutoRefresh
import app.ratecal.work.CalendarSync
import app.ratecal.work.MorningScheduler
import app.ratecal.work.RefreshScheduler
import app.ratecal.widget.WidgetRenderer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class RefreshResult { DONE, SKIPPED, RETRY, ERROR }

/** How long automatic updates leave a source alone. Updating by hand is never held back. */
object RetryPause {
    private const val MINUTE = 60_000L
    const val NO_TRADES = 10 * MINUTE
    const val LONGEST = 60 * MINUTE

    fun after(http: Int?, recoverable: Boolean): Long = when {
        !recoverable -> LONGEST
        http != null -> 10 * MINUTE
        // Usually a weak signal: worth another try soon.
        else -> 2 * MINUTE
    }
}

class RatesRepository(context: Context) {
    private val appContext = context.applicationContext
    private val store = SettingsStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Only one download at a time; saving settings never waits for it. */
    private val network = Mutex()
    private val agenda = Mutex()
    private val loading = MutableStateFlow(false)

    val state: StateFlow<ScreenState> = combine(store.snapshotFlow(), loading) { snapshot, isLoading ->
        ScreenState(snapshot, isLoading)
    }.stateIn(scope, SharingStarted.WhileSubscribed(5_000), ScreenState(Snapshot.Empty, false))

    suspend fun peek(): Snapshot = store.readSnapshot()

    suspend fun setSource(source: RateSource) {
        store.writeSource(source)
        WidgetRenderer.updateAll(appContext)
        refresh()
    }

    /** Hides a source from the choice. Turning off the current one moves on to the next enabled source. */
    suspend fun setSourceEnabled(source: RateSource, enabled: Boolean) {
        val before = store.readSnapshot()
        val off = if (enabled) before.sourcesOff - source else before.sourcesOff + source
        val next = SourceChoice.all.firstOrNull { it !in off } ?: return
        store.writeSourcesOff(off)
        if (before.source in off) setSource(next)
    }

    suspend fun setFormat(format: DisplayFormat) {
        store.writeFormat(format)
        WidgetRenderer.updateAll(appContext)
    }

    suspend fun setYield(prefs: YieldPrefs) {
        store.writeYield(prefs)
        app.ratecal.work.LockWatch.poke()
    }

    suspend fun setPolicy(policy: RefreshPolicy) {
        val clean = policy.normalized()
        store.writePolicy(clean)
        RefreshScheduler.apply(appContext, clean)
    }

    suspend fun setEvents(events: EventsPrefs) {
        store.writeEvents(events)
        MorningScheduler.apply(appContext, events)
        // Access may have just been granted; the background job could not be set before that.
        CalendarSync.start(appContext)
        // The old list was built with other filters, so it is not kept if the read fails.
        refreshEvents(keepOld = false)
    }

    suspend fun refreshEvents(keepOld: Boolean = true): Boolean {
        val ok = loadEvents(keepOld)
        WidgetRenderer.calendarChanged()
        WidgetRenderer.updateAll(appContext)
        return ok
    }

    suspend fun setAppearance(appearance: Appearance) {
        store.writeAppearance(appearance)
        WidgetRenderer.updateAll(appContext)
    }

    suspend fun setLook(kind: WidgetKind, look: WidgetLook) {
        store.writeLook(kind, look)
        WidgetRenderer.updateAll(appContext)
    }

    suspend fun setPairs(pairs: List<CurrencyPair>) {
        val before = store.readSnapshot().rows.map { it.pair }
        store.writePairs(pairs)
        WidgetRenderer.updateAll(appContext)
        // A new pair may need its own quote or chart.
        if (pairs.any { it !in before }) refresh()
    }

    suspend fun restore(raw: String) {
        // Leaving the screen must not stop halfway between the settings and their schedules.
        withContext(NonCancellable) {
            store.importSettings(raw)
            val restored = peek()
            RefreshScheduler.apply(appContext, restored.refresh)
            MorningScheduler.apply(appContext, restored.events)
            refreshEvents(keepOld = false)
        }
        refresh()
    }

    /** Downloads rates. With [automatic] the schedule and the night pause are respected. */
    suspend fun refresh(automatic: Boolean = false, newDay: Boolean = false): RefreshResult = withContext(Dispatchers.IO) {
        network.withLock {
            val before = store.readSnapshot()
            val source = before.source
            val route = Route.choose(appContext, before.refresh)
            if (route == null || (automatic && !AutoRefresh.shouldFetchRates(before, newDay))) {
                if (!automatic && route == null) store.writeError(source, "Для обновления нужен Wi-Fi", sourceFailed = false)
                return@withLock RefreshResult.SKIPPED
            }
            loading.value = true
            try {
                val pairs = before.rows.map { it.pair }
                val book = QuoteClient.fetch(route, source, pairs.flatMap { listOf(it.base, it.quote) }.toSet(),
                    if (source == RateSource.CBR) store.readCbrPrevious() else null)
                val values = LinkedHashMap<String, Double>()
                val trends = LinkedHashMap<String, Trend>()
                for (pair in pairs) {
                    val value = RateMath.cross(book.rubPerUnit, pair.base, pair.quote)
                    val previous = RateMath.cross(book.previous, pair.base, pair.quote)
                    if (value != null) values[pair.label] = value
                    trends[pair.label] = RateMath.trend(previous, value)
                }
                val missing = pairs.filter { it.label !in values }.joinToString { it.label }
                val reuse = source == RateSource.CBR && book.published != null &&
                    before.published == book.published && pairs.all { before.history[it.label].orEmpty().size >= 2 }
                val history = if (reuse) emptyMap() else
                    RateHistory.load(route, source, pairs, values, before.history, book.series)
                val status = when {
                    missing.isNotEmpty() -> SourceStatus(
                        SourceHealth.PARTIAL,
                        if (source == RateSource.MOEX) "На бирже нет сделок: $missing" else "Нет данных: $missing",
                    )
                    else -> SourceStatus(SourceHealth.OK)
                }
                store.writeRefresh(source, book.rubPerUnit, book.previous, values, trends,
                    System.currentTimeMillis(), book.published, history, status)
                RefreshResult.DONE
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: NoTradesException) {
                // The last known rates stay on the screen.
                store.writeError(source, "Сегодня на бирже ещё не было сделок", sourceFailed = false,
                    retryAt = pause(automatic, RetryPause.NO_TRADES))
                RefreshResult.DONE
            } catch (_: WifiLostException) {
                store.writeError(source, "Для обновления нужен Wi-Fi", sourceFailed = false)
                RefreshResult.SKIPPED
            } catch (error: Exception) {
                android.util.Log.w("RateCal", source.name, error)
                val http = Regex("HTTP (\\d+)").matchEntire(error.message.orEmpty())?.groupValues?.get(1)?.toInt()
                val recoverable = error is java.io.IOException && (http == null || http == 429 || http >= 500)
                val message = when {
                    http != null -> "Источник ответил ошибкой $http"
                    error is javax.net.ssl.SSLException -> "Телефон не доверяет сертификату источника"
                    recoverable -> "Нет связи с источником"
                    else -> "Источник не вернул подходящие котировки"
                }
                store.writeError(source, message, sourceFailed = true,
                    retryAt = pause(automatic, RetryPause.after(http, recoverable)))
                if (recoverable) RefreshResult.RETRY else RefreshResult.ERROR
            } finally {
                loading.value = false
                WidgetRenderer.updateAll(appContext)
            }
        }
    }

    /** A failure of a manual update says nothing about the next automatic one, for example without a network. */
    private fun pause(automatic: Boolean, millis: Long): Long? =
        if (automatic) System.currentTimeMillis() + millis else null

    private suspend fun loadEvents(keepOld: Boolean): Boolean = agenda.withLock {
        val prefs = store.readSnapshot().events
        val loaded = EventsRepository.load(appContext, prefs)
        EventsRepository.cacheAfter(loaded, EventsRepository.granted(appContext), keepOld)?.let { store.writeEventCache(it) }
        loaded != null
    }
}
