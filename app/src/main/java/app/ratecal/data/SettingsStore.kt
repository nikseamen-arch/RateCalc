package app.ratecal.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.delay

private val Context.rateCalStore by preferencesDataStore(name = "ratecal")

/** The file cannot be imported; [message] is shown to the user. */
class ImportException(override val message: String) : IllegalArgumentException(message)

class SettingsStore(private val context: Context) {
    private val dateKey = stringPreferencesKey("publication")
    private val fromKey = intPreferencesKey("night_from")
    private val untilKey = intPreferencesKey("night_to")
    private val kindsKey = stringPreferencesKey("calendar_kinds")
    private val pairsKey = stringPreferencesKey("pairs")
    private val rubKey = stringPreferencesKey("rub")
    private val valuesKey = stringPreferencesKey("values")
    private val trendsKey = stringPreferencesKey("trends")
    private val updatedKey = longPreferencesKey("updated")
    private val errorKey = stringPreferencesKey("error")
    private val gapKey = intPreferencesKey("row_gap_dp")
    private val previousRubKey = stringPreferencesKey("previous_rub")
    private val plateKey = stringPreferencesKey("plate")
    private val alphaKey = intPreferencesKey("plate_alpha")
    private val upKey = intPreferencesKey("color_up")
    private val downKey = intPreferencesKey("color_down")
    private val weekendKey = intPreferencesKey("color_weekend")
    private val dividerKey = intPreferencesKey("color_divider")
    private val todayKey = intPreferencesKey("color_today")
    private val textKey = intPreferencesKey("color_text")
    private val fontKey = stringPreferencesKey("font")
    private val scaleKey = intPreferencesKey("text_scale")
    private val weeksKey = intPreferencesKey("week_count")
    private val weekStartKey = stringPreferencesKey("week_start")
    private val weekendsKey = booleanPreferencesKey("highlight_weekends")
    private val sourceKey = stringPreferencesKey("source")
    private val decimalsKey = intPreferencesKey("decimals")
    private val changeKey = stringPreferencesKey("change_style")
    private val intervalKey = intPreferencesKey("refresh_minutes")
    private val wifiKey = booleanPreferencesKey("wifi_only")
    private val nightKey = booleanPreferencesKey("skip_night")
    private val unlockKey = booleanPreferencesKey("refresh_unlock")
    private val eventsPanelKey = booleanPreferencesKey("events_panel")
    private val eventsMorningKey = booleanPreferencesKey("events_morning")
    private val eventsHourKey = intPreferencesKey("events_hour")
    private val eventsMinuteKey = intPreferencesKey("events_minute")
    private val eventsTomorrowKey = booleanPreferencesKey("events_tomorrow")
    private val eventsRowsKey = intPreferencesKey("events_rows")
    private val eventsShowKey = booleanPreferencesKey("events_show")
    private val eventsBirthdayKey = booleanPreferencesKey("events_birthday")
    private val eventsReminderKey = booleanPreferencesKey("events_reminder")
    private val eventsTimeKey = booleanPreferencesKey("events_time")
    private val eventsDotsKey = booleanPreferencesKey("events_dots")
    private val lockHideKey = booleanPreferencesKey("lock_hide_titles")
    private val lockRateKey = booleanPreferencesKey("lock_rate")
    private val eventsDisabledKey = stringPreferencesKey("events_disabled")
    private val eventsHiddenOnKey = stringPreferencesKey("events_hidden_on")
    private val eventsCacheKey = stringPreferencesKey("events_cache")
    private val historyKey = stringPreferencesKey("rate_history")
    private val lookCombinedKey = stringPreferencesKey("look_combined")
    private val lookCalendarKey = stringPreferencesKey("look_calendar")
    private val lookRatesKey = stringPreferencesKey("look_rates")
    private val contrastKey = booleanPreferencesKey("auto_contrast")
    private fun statusKey(source: RateSource) = stringPreferencesKey("health_" + source.name)
    private fun retryKey(source: RateSource) = longPreferencesKey("retry_" + source.name)
    private val sourcesOffKey = stringPreferencesKey("sources_off")
    private val yieldMediaKey = booleanPreferencesKey("yield_media")
    private val yieldModeKey = booleanPreferencesKey("yield_mode")
    private val yieldLiveKey = booleanPreferencesKey("yield_live")
    private val yieldLevelKey = intPreferencesKey("yield_level")

    suspend fun mergeWidgetStyles() {
        val manager = android.appwidget.AppWidgetManager.getInstance(context)
        val providers = listOf(
            app.ratecal.widget.RateCalWidgetProvider::class.java to lookCombinedKey,
            app.ratecal.widget.CalendarWidgetProvider::class.java to lookCalendarKey,
            app.ratecal.widget.RatesWidgetProvider::class.java to lookRatesKey
        )
        context.rateCalStore.edit { prefs ->
            if (prefs.asMap().keys.none { it.name.startsWith("instance_") }) return@edit
            for ((provider,key) in providers) {
                val ids = manager.getAppWidgetIds(android.content.ComponentName(context, provider)).sorted()
                val saved = ids.mapNotNull { prefs[stringPreferencesKey("instance_$it")] }.distinct()
                if (saved.size == 1 && (ids.size == 1 || ids.all { prefs[stringPreferencesKey("instance_$it")] != null })) {
                    prefs[key] = saved.first()
                }
                ids.forEach { prefs.remove(stringPreferencesKey("instance_$it")) }
            }
        }
    }

    /** A failed read is repeated; until it works the screen keeps what it already shows. */
    fun snapshotFlow(): Flow<Snapshot> = context.rateCalStore.data.retryWhen { error, attempt ->
        if (error !is java.io.IOException) return@retryWhen false
        android.util.Log.w("RateCal", "settings read", error)
        delay(((attempt + 1) * 500L).coerceAtMost(30_000L))
        true
    }.map(::decode)

    /** Falls back to the last good snapshot, never to defaults: those could be saved over the real settings. */
    suspend fun readSnapshot(): Snapshot = try {
        decode(readPrefs()).also { lastGood = it }
    } catch (error: java.io.IOException) {
        android.util.Log.w("RateCal", "settings read", error)
        lastGood ?: throw error
    }

    private suspend fun readPrefs(): Preferences {
        repeat(2) { attempt ->
            try {
                return context.rateCalStore.data.first()
            } catch (_: java.io.IOException) {
                delay((attempt + 1) * 200L)
            }
        }
        return context.rateCalStore.data.first()
    }

    /** The stored CBR board to compare with, and the publication it belongs to. */
    suspend fun readCbrPrevious(): CbrPrevious? {
        val prefs = readPrefs()
        if ((prefs[sourceKey] ?: RateSource.CBR.name) != RateSource.CBR.name) return null
        val published = runCatching { java.time.LocalDate.parse(prefs[dateKey].orEmpty()) }.getOrNull() ?: return null
        return CbrPrevious(published, decodeDoubles(prefs[previousRubKey]))
    }

    suspend fun writePairs(pairs: List<CurrencyPair>) {
        context.rateCalStore.edit { prefs ->
            prefs[pairsKey] = encodePairs(sanitize(pairs))
        }
    }

    suspend fun writeAppearance(appearance: Appearance) {
        context.rateCalStore.edit { prefs ->
            prefs[plateKey] = appearance.plate.name
            prefs[alphaKey] = Appearance.clampAlpha(appearance.alphaPercent)
            prefs[upKey] = appearance.upColor
            prefs[downKey] = appearance.downColor
            prefs[weekendKey] = appearance.weekendColor
            prefs[dividerKey] = appearance.dividerColor
            prefs[todayKey] = appearance.todayColor
            prefs[textKey] = appearance.textColor
            prefs[fontKey] = appearance.font.name
            prefs[scaleKey] = Appearance.clampScale(appearance.textScalePercent)
            prefs[weeksKey] = Appearance.clampWeeks(appearance.weekCount)
            prefs[weekStartKey] = appearance.weekStart.name
            prefs[weekendsKey] = appearance.highlightWeekends
            prefs[contrastKey] = appearance.autoContrast
        }
    }

    suspend fun writeSource(source: RateSource) {
        context.rateCalStore.edit { prefs -> switchSource(prefs, source) }
    }

    /** Swaps the cached rates too, so that rates of one source are never shown under the name of another. */
    private fun switchSource(prefs: MutablePreferences, source: RateSource) {
        val old = prefs[sourceKey] ?: RateSource.CBR.name
        if (old != source.name) {
            for (key in listOf(rubKey,previousRubKey,valuesKey,trendsKey,historyKey,dateKey)) {
                val backup = stringPreferencesKey("cache_"+old+"_"+key.name)
                prefs[key]?.let { prefs[backup] = it }
                val saved = prefs[stringPreferencesKey("cache_"+source.name+"_"+key.name)]
                if (saved == null) prefs.remove(key) else prefs[key] = saved
            }
            prefs[updatedKey]?.let { prefs[longPreferencesKey("time_$old")] = it }
            prefs[updatedKey] = prefs[longPreferencesKey("time_"+source.name)] ?: 0L
            prefs.remove(errorKey)
        }
        prefs[sourceKey] = source.name
        // The source in use is never a disabled one.
        prefs[sourcesOffKey] = SourceChoice.encode(SourceChoice.decode(prefs[sourcesOffKey]) - source)
    }

    suspend fun writeSourcesOff(off: Set<RateSource>) {
        context.rateCalStore.edit { prefs -> prefs[sourcesOffKey] = SourceChoice.encode(off) }
    }

    suspend fun writeFormat(format: DisplayFormat) {
        val clean = format.normalized()
        context.rateCalStore.edit { prefs ->
            prefs[decimalsKey] = clean.decimals
            prefs[changeKey] = clean.change.name
        }
    }

    suspend fun writePolicy(policy: RefreshPolicy) {
        val clean = policy.normalized()
        context.rateCalStore.edit { prefs ->
            prefs[intervalKey] = clean.intervalMinutes
            prefs[fromKey] = clean.nightFrom
            prefs[untilKey] = clean.nightUntil
            prefs[wifiKey] = clean.wifiOnly
            prefs[nightKey] = clean.skipNight
            prefs[unlockKey] = clean.onUnlock
        }
    }

    suspend fun writeYield(prefs: YieldPrefs) {
        val clean = prefs.normalized()
        context.rateCalStore.edit { stored ->
            stored[yieldMediaKey] = clean.media
            stored[yieldModeKey] = clean.mode
            stored[yieldLiveKey] = clean.live
            stored[yieldLevelKey] = clean.level
        }
    }

    suspend fun writeEvents(events: EventsPrefs) {
        context.rateCalStore.edit { prefs ->
            prefs[kindsKey] = events.kinds.entries.joinToString(",") { it.key.toString()+"="+it.value.name }
            prefs[eventsPanelKey] = events.panelEnabled
            prefs[eventsMorningKey] = events.morningEnabled
            prefs[eventsHourKey] = events.morningHour.coerceIn(0, 23)
            prefs[eventsMinuteKey] = events.morningMinute.coerceIn(0, 59)
            prefs[eventsTomorrowKey] = events.includeTomorrow
            prefs[eventsRowsKey] = events.maxRows.coerceIn(1, 3)
            prefs[eventsShowKey] = events.showEvents
            prefs[eventsBirthdayKey] = events.showBirthdays
            prefs[eventsReminderKey] = events.showReminders
            prefs[eventsTimeKey] = events.showTime
            prefs[eventsDotsKey] = events.showDots
            prefs[lockHideKey] = events.lockHideTitles
            prefs[lockRateKey] = events.lockRate
            prefs[eventsDisabledKey] = EventsRepository.joinIds(events.disabledIds)
            prefs[eventsHiddenOnKey] = EventsRepository.joinIds(events.enabledHiddenIds)
        }
    }

    suspend fun writeEventCache(agenda: List<CalEvent>) {
        context.rateCalStore.edit { prefs ->
            prefs[eventsCacheKey] = EventsRepository.encode(agenda)
        }
    }

    private val portable by lazy { listOf(pairsKey,gapKey,plateKey,alphaKey,upKey,downKey,weekendKey,dividerKey,
        todayKey,textKey,fontKey,scaleKey,weeksKey,weekStartKey,weekendsKey,decimalsKey,changeKey,intervalKey,
        wifiKey,nightKey,unlockKey,fromKey,untilKey,eventsPanelKey,eventsHourKey,eventsMinuteKey,eventsTomorrowKey,
        eventsRowsKey,eventsShowKey,eventsBirthdayKey,eventsReminderKey,eventsTimeKey,eventsDotsKey,
        lookCombinedKey,lookCalendarKey,lookRatesKey,contrastKey,sourcesOffKey,
        yieldMediaKey,yieldModeKey,yieldLiveKey,yieldLevelKey,lockHideKey,lockRateKey) }

    suspend fun exportSettings():String {
        val data = context.rateCalStore.data.first().asMap()
        val json = org.json.JSONObject().put("RateCal",3)
        portable.forEach { key -> data[key]?.let { json.put(key.name,it) } }
        json.put(sourceKey.name, data[sourceKey] ?: RateSource.CBR.name)
        return json.toString(2)
    }

    suspend fun importSettings(raw:String) {
        val data = org.json.JSONObject(raw)
        require(data.getInt("RateCal")==3)
        val source = if (data.has(sourceKey.name)) RateSource.valueOf(data.getString(sourceKey.name)) else null
        if (data.has(pairsKey.name)) checkPairs(data.getString(pairsKey.name))
        // One transaction: either the whole file is applied or nothing.
        context.rateCalStore.edit { prefs ->
            portable.forEach { key ->
                prefs.remove(key)
                val name = key.name
                if(data.has(name)) when(key) {
                    pairsKey,plateKey,fontKey,weekStartKey,changeKey,lookCombinedKey,lookCalendarKey,lookRatesKey,sourcesOffKey ->
                        prefs[stringPreferencesKey(name)] = data.getString(name).also { require(it.length <= 1024) }
                    weekendsKey,wifiKey,nightKey,unlockKey,eventsPanelKey,eventsTomorrowKey,eventsShowKey,
                    eventsBirthdayKey,eventsReminderKey,eventsTimeKey,eventsDotsKey,contrastKey,
                    yieldMediaKey,yieldModeKey,yieldLiveKey,lockHideKey,lockRateKey ->
                        prefs[booleanPreferencesKey(name)] = data.getBoolean(name)
                    else -> prefs[intPreferencesKey(name)] = data.getInt(name)
                }
            }
            switchSource(prefs, source ?: decode(prefs).source)
        }
    }

    internal companion object {
        @Volatile private var lastGood: Snapshot? = null

        fun checkPairs(raw: String) {
            val labels = raw.split(",")
            val pairs = labels.map { CurrencyPair.parseLabel(it) ?: throw ImportException("В файле неизвестная валютная пара") }
            if (pairs.distinct().size != pairs.size) throw ImportException("В файле повторяются валютные пары")
            if (pairs.size > CurrencyPair.MAX_PAIRS) throw ImportException("В файле больше ${CurrencyPair.MAX_PAIRS} валютных пар")
        }
    }

    suspend fun writeLook(kind: WidgetKind, look: WidgetLook) {
        val key = when (kind) {
            WidgetKind.COMBINED -> lookCombinedKey
            WidgetKind.CALENDAR -> lookCalendarKey
            WidgetKind.RATES -> lookRatesKey
        }
        context.rateCalStore.edit { prefs ->
            prefs[key] = WidgetLook.encode(look)
        }
    }

    /** Stores fresh rates unless the user switched the source while they were loading. */
    suspend fun writeRefresh(
        source: RateSource,
        rubPerUnit: Map<String, Double>,
        previousRubPerUnit: Map<String, Double>,
        values: Map<String, Double>,
        trends: Map<String, Trend>,
        updatedAtMillis: Long,
        published: String?,
        history: Map<String, List<Double>>,
        status: SourceStatus,
    ) {
        context.rateCalStore.edit { prefs ->
            prefs[statusKey(source)] = status.encode()
            prefs.remove(retryKey(source))
            if ((prefs[sourceKey] ?: RateSource.CBR.name) != source.name) return@edit
            prefs[rubKey] = encodeDoubles(rubPerUnit)
            prefs[previousRubKey] = encodeDoubles(previousRubPerUnit)
            prefs[valuesKey] = encodeDoubles(values)
            prefs[trendsKey] = trends.entries.joinToString(";") { "${it.key}=${it.value.name}" }
            prefs[updatedKey] = updatedAtMillis
            prefs[dateKey] = published.orEmpty()
            val merged = decodeHistory(prefs[historyKey]) + history
            prefs[historyKey] = merged.entries.joinToString("\n") { (label, list) -> label + "=" + list.takeLast(8).joinToString(",") }
            prefs[errorKey] = if (status.health == SourceHealth.PARTIAL) status.note else ""
        }
    }

    suspend fun writeError(source: RateSource, message: String, sourceFailed: Boolean, retryAt: Long? = null) {
        context.rateCalStore.edit { prefs ->
            if (retryAt != null) prefs[retryKey(source)] = retryAt
            if (sourceFailed) prefs[statusKey(source)] = SourceStatus(SourceHealth.FAILED, message).encode()
            if ((prefs[sourceKey] ?: RateSource.CBR.name) == source.name) prefs[errorKey] = message
        }
    }

    private fun decode(prefs: Preferences): Snapshot {
        val pairs = decodePairs(prefs[pairsKey]).ifEmpty { CurrencyPair.defaults }
        val rub = decodeDoubles(prefs[rubKey])
        val previousRub = decodeDoubles(prefs[previousRubKey])
        val trends = decodeTrends(prefs[trendsKey])
        val updated = prefs[updatedKey]?.takeIf { it > 0L }
        val error = prefs[errorKey]?.takeIf { it.isNotBlank() }
        val rowGapDp = RowGap.clamp(prefs[gapKey] ?: RowGap.DEFAULT)
        val appearance = Appearance(
            plate = runCatching { PlateStyle.valueOf(prefs[plateKey] ?: PlateStyle.GLASS.name) }
                .getOrDefault(PlateStyle.GLASS),
            alphaPercent = Appearance.clampAlpha(prefs[alphaKey] ?: Appearance.DEFAULT_ALPHA),
            upColor = prefs[upKey] ?: Appearance.DEFAULT_UP,
            downColor = prefs[downKey] ?: Appearance.DEFAULT_DOWN,
            weekendColor = prefs[weekendKey] ?: Appearance.DEFAULT_WEEKEND,
            dividerColor = prefs[dividerKey] ?: Appearance.DEFAULT_DIVIDER,
            todayColor = prefs[todayKey] ?: Appearance.DEFAULT_TODAY,
            textColor = prefs[textKey] ?: Appearance.DEFAULT_TEXT,
            font = runCatching { WidgetFont.valueOf(prefs[fontKey] ?: WidgetFont.SYSTEM.name) }
                .getOrDefault(WidgetFont.SYSTEM),
            textScalePercent = Appearance.clampScale(prefs[scaleKey] ?: Appearance.DEFAULT_SCALE),
            weekCount = Appearance.clampWeeks(prefs[weeksKey] ?: Appearance.DEFAULT_WEEKS),
            weekStart = runCatching { WeekStart.valueOf(prefs[weekStartKey] ?: WeekStart.MONDAY.name) }
                .getOrDefault(WeekStart.MONDAY),
            highlightWeekends = prefs[weekendsKey] ?: true,
            autoContrast = prefs[contrastKey] ?: true,
        )
        val source = runCatching { RateSource.valueOf(prefs[sourceKey] ?: RateSource.CBR.name) }
            .getOrDefault(RateSource.CBR)
        val format = DisplayFormat(
            decimals = prefs[decimalsKey] ?: 2,
            change = runCatching { ChangeStyle.valueOf(prefs[changeKey] ?: ChangeStyle.NUMBER.name) }
                .getOrDefault(ChangeStyle.NUMBER),
        ).normalized()
        val refresh = RefreshPolicy(
            nightFrom = prefs[fromKey] ?: 1380,
            nightUntil = prefs[untilKey] ?: 420,
            intervalMinutes = prefs[intervalKey] ?: 60,
            wifiOnly = prefs[wifiKey] ?: false,
            skipNight = prefs[nightKey] ?: true,
            onUnlock = prefs[unlockKey] ?: true,
        ).normalized()
        val events = EventsPrefs(
            kinds = prefs[kindsKey].orEmpty().split(",").mapNotNull { raw ->
                runCatching { raw.substringBefore("=").toLong() to EventKind.valueOf(raw.substringAfter("=")) }.getOrNull()
            }.toMap(),
            panelEnabled = prefs[eventsPanelKey] ?: true,
            morningEnabled = prefs[eventsMorningKey] ?: false,
            morningHour = (prefs[eventsHourKey] ?: 8).coerceIn(0,23),
            morningMinute = (prefs[eventsMinuteKey] ?: 0).coerceIn(0,59),
            includeTomorrow = prefs[eventsTomorrowKey] ?: true,
            maxRows = (prefs[eventsRowsKey] ?: 2).coerceIn(1, 3),
            showEvents = prefs[eventsShowKey] ?: true,
            showBirthdays = prefs[eventsBirthdayKey] ?: true,
            showReminders = prefs[eventsReminderKey] ?: true,
            showTime = prefs[eventsTimeKey] ?: true,
            showDots = prefs[eventsDotsKey] ?: true,
            lockHideTitles = prefs[lockHideKey] ?: false,
            lockRate = prefs[lockRateKey] ?: false,
            disabledIds = EventsRepository.ids(prefs[eventsDisabledKey]),
            enabledHiddenIds = EventsRepository.ids(prefs[eventsHiddenOnKey]),
        )
        val agenda = if (EventsRepository.granted(context)) EventsRepository.decode(prefs[eventsCacheKey]).filterNot { EventsRepository.ended(it) } else emptyList()
        val history = decodeHistory(prefs[historyKey])
        val looks = WidgetLooks(
            combined = WidgetLook.decode(prefs[lookCombinedKey], WidgetKind.COMBINED),
            calendar = WidgetLook.decode(prefs[lookCalendarKey], WidgetKind.CALENDAR),
            rates = WidgetLook.decode(prefs[lookRatesKey], WidgetKind.RATES),
        )
        val rows = pairs.map { pair ->
            val value = if (rub.isEmpty()) null else RateMath.cross(rub, pair.base, pair.quote)
            val previous = if (previousRub.isEmpty()) null else RateMath.cross(previousRub, pair.base, pair.quote)
            val trend = if (previousRub.isNotEmpty()) {
                RateMath.trend(previous, value)
            } else if (value == null) {
                Trend.NONE
            } else {
                trends[pair.label] ?: Trend.NONE
            }
            RateRow(pair, value, previous, trend)
        }
        return Snapshot(rows, updated, error, rowGapDp, appearance, source, format, refresh, events, agenda, history, looks,
            prefs[dateKey]?.takeIf { it.isNotBlank() },
            RateSource.entries.associateWith { SourceStatus.decode(prefs[statusKey(it)]) },
            sourcesOff = SourceChoice.decode(prefs[sourcesOffKey]) - source,
            retryAtMillis = prefs[retryKey(source)],
            yielding = YieldPrefs(
                media = prefs[yieldMediaKey] ?: true,
                mode = prefs[yieldModeKey] ?: true,
                live = prefs[yieldLiveKey] ?: true,
                level = prefs[yieldLevelKey] ?: 0,
            ).normalized(),
            loaded = true)
    }

    private fun decodeHistory(raw: String?): Map<String, List<Double>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val map = LinkedHashMap<String, List<Double>>()
        for (line in raw.lineSequence()) {
            val parts = line.split("=", limit = 2)
            if (parts.size != 2) continue
            val values = parts[1].split(",").mapNotNull { it.toDoubleOrNull() }
            if (values.isNotEmpty()) map[parts[0]] = values
        }
        return map
    }

    private fun sanitize(pairs: List<CurrencyPair>): List<CurrencyPair> {
        val unique = LinkedHashSet<CurrencyPair>()
        for (pair in pairs) {
            if (pair.base == pair.quote) continue
            if (pair.base !in Currencies.codes || pair.quote !in Currencies.codes) continue
            unique += pair
            if (unique.size == CurrencyPair.MAX_PAIRS) break
        }
        return if (unique.isEmpty()) CurrencyPair.defaults else unique.toList()
    }

    private fun encodePairs(pairs: List<CurrencyPair>): String = pairs.joinToString(",") { it.label }

    private fun decodePairs(raw: String?): List<CurrencyPair> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(",").mapNotNull(CurrencyPair::parseLabel)
    }

    private fun encodeDoubles(values: Map<String, Double>): String =
        values.entries.joinToString(";") { "${it.key}=${it.value}" }

    private fun decodeDoubles(raw: String?): Map<String, Double> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Double>()
        for (part in raw.split(";")) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val key = part.substring(0, eq)
            val value = part.substring(eq + 1).toDoubleOrNull() ?: continue
            out[key] = value
        }
        return out
    }

    private fun decodeTrends(raw: String?): Map<String, Trend> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, Trend>()
        for (part in raw.split(";")) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val key = part.substring(0, eq)
            val trend = runCatching { Trend.valueOf(part.substring(eq + 1)) }.getOrNull() ?: continue
            out[key] = trend
        }
        return out
    }
}
