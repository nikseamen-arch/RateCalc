package app.ratecal.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import app.ratecal.MainActivity
import app.ratecal.work.AutoRefresh
import app.ratecal.R
import app.ratecal.data.Appearance
import app.ratecal.data.CalEvent
import app.ratecal.data.EventsRepository
import app.ratecal.data.RateMath
import app.ratecal.data.RateSource
import app.ratecal.data.SettingsStore
import app.ratecal.data.Snapshot
import app.ratecal.data.Trend
import app.ratecal.data.WidgetLook
import app.ratecal.data.WeekStart
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

internal val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal", "widget", error) })

class RatesWidgetProvider : AppWidgetProvider() {
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        val token = goAsync()
        widgetScope.launch { try { WidgetRenderer.updateAll(context.applicationContext) } finally { token.finish() } }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                AutoRefresh.onWake(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}

class CalendarWidgetProvider : AppWidgetProvider() {
    override fun onAppWidgetOptionsChanged(context: Context, appWidgetManager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        val token = goAsync()
        widgetScope.launch { try { WidgetRenderer.updateAll(context.applicationContext) } finally { token.finish() } }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                AutoRefresh.onWake(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { MonthCursor.clear(context, it) }
    }
}

class MonthStepReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(MonthCursor.EXTRA_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val dir = intent.getIntExtra(MonthCursor.EXTRA_DIR, 0)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        MonthCursor.shift(context, id, dir)
        val pending = goAsync()
        widgetScope.launch {
            try {
                WidgetRenderer.updateMonth(context.applicationContext, id)
            } finally {
                pending.finish()
            }
        }
    }
}

object MonthCursor {
    const val EXTRA_ID = "id"
    const val EXTRA_DIR = "dir"
    private const val PREF = "ratecal_months"

    fun get(context: Context, widgetId: Int): YearMonth {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(key(widgetId), null)
        return parse(raw, LocalDate.now())
    }

    /** A month opened by hand is kept until the end of the day, then the widget returns to the current one. */
    internal fun parse(raw: String?, today: LocalDate): YearMonth {
        val parts = raw?.split("|").orEmpty()
        val kept = parts.getOrNull(1) == today.toString()
        return (if (kept) runCatching { YearMonth.parse(parts[0]) }.getOrNull() else null) ?: YearMonth.from(today)
    }

    fun shift(context: Context, widgetId: Int, delta: Int) {
        if (delta == 0) return clear(context, widgetId)
        val next = get(context, widgetId).plusMonths(delta.toLong())
        val now = YearMonth.now()
        val clamped = when {
            next.isBefore(now.minusMonths(24)) -> now.minusMonths(24)
            next.isAfter(now.plusMonths(24)) -> now.plusMonths(24)
            else -> next
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(key(widgetId), "$clamped|${LocalDate.now()}").apply()
    }

    fun clear(context: Context, widgetId: Int) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(key(widgetId)).apply()
    }

    private fun key(widgetId: Int) = "m$widgetId"
}

object RatesWidgetRenderer {
    private val rows = (0 until 6).map { index ->
        intArrayOf(
            res("ratew_row_$index"),
            res("ratew_pair_$index"),
            res("ratew_value_$index"),
            res("ratew_delta_$index"),
            res("ratew_spark_$index"),
        )
    }

    suspend fun drawAll(context: Context) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, RatesWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val snapshot = SettingsStore(context).readSnapshot()
            for (id in ids) {
                try {
                    manager.updateAppWidget(id, WidgetVeil.bind(build(context, snapshot, id), R.id.rates_card))
                } catch (error: Exception) {
                    logFailure("rates", error)
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logFailure("rates", error)
        }
    }

    private fun build(context: Context, snapshot: Snapshot, widgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_rates)
        val look = snapshot.looks.rates
        val appearance = look.toned(snapshot.appearance)
        val fontScale = look.textScalePercent / 100f * look.contentScalePercent / 100f
        val density = context.resources.displayMetrics.density
        views.setInt(R.id.rates_rule, "setColorFilter", WidgetPlate.withAlpha(appearance.dividerColor, 0.55f))
        views.setOnClickPendingIntent(R.id.rates_root, openRates(context))
        views.setOnClickPendingIntent(R.id.rates_card, openRates(context))
        val gap = (look.gapPx * look.contentScalePercent / 100f).roundToInt()
        val capacity = ((sizeDp(context,widgetId).second - 20f) / (28f * fontScale + gap / density)).toInt().coerceIn(1,6)
        val visible = snapshot.rows.take(capacity)
        val font = context.resources.configuration.fontScale
        val rowHeight = maxOf(if (look.showSparks) 22f else 0f, 24f * fontScale * font) + gap / density
        WidgetPlate.bind(views, R.id.rates_plate, sizeDp(context, widgetId).first,
            (visible.size * rowHeight + 29f + 16f * font).roundToInt(), appearance, look.cornerDp)
        visible.forEachIndexed { index, row ->
            val ids = rows[index]
            views.setViewVisibility(ids[0], View.VISIBLE)
            views.setViewPadding(ids[0], 0, gap / 2, 0, gap / 2)
            views.setTextViewText(ids[1], widgetText(row.pair.label, look.font, false))
            views.setTextColor(ids[1], dim(appearance.textColor))
            views.setTextViewTextSize(ids[1], android.util.TypedValue.COMPLEX_UNIT_SP, 14f * fontScale)
            val value = row.value?.let { RateMath.format(it, snapshot.format.decimals) } ?: "—"
            views.setTextViewText(ids[2], widgetText(value, look.font, true))
            views.setTextColor(ids[2], appearance.textColor)
            views.setTextViewTextSize(ids[2], android.util.TypedValue.COMPLEX_UNIT_SP, 20f * fontScale)
            val delta = RateMath.changeLabel(row.previous, row.value, row.trend, snapshot.format)
            views.setTextViewText(ids[3], widgetText(delta, look.font, false))
            val color = when (row.trend) {
                Trend.DOWN -> appearance.downColor
                Trend.UP -> appearance.upColor
                else -> dim(appearance.textColor)
            }
            views.setTextColor(ids[3], color)
            views.setTextViewTextSize(ids[3], android.util.TypedValue.COMPLEX_UNIT_SP, 13f * fontScale)
            val series = snapshot.history[row.pair.label].orEmpty().ifEmpty { listOfNotNull(row.previous, row.value) }
            if (look.showSparks && series.size > 1) {
                views.setViewVisibility(ids[4], View.VISIBLE)
                views.setImageViewBitmap(ids[4], spark(series, color))
            } else {
                views.setViewVisibility(ids[4], View.GONE)
            }
        }
        for (index in visible.size until 6) views.setViewVisibility(rows[index][0], View.GONE)
        val stamp = snapshot.updatedAtMillis?.let { millis ->
            val at = java.time.Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
            val pattern = if (at.toLocalDate() == LocalDate.now()) "HH:mm" else "d MMM, HH:mm"
            "Обновлено " + at.format(java.time.format.DateTimeFormatter.ofPattern(pattern, Locale("ru")))
        } ?: "Ещё не обновлялось"
        views.setTextViewText(R.id.rates_updated, widgetText(stamp, look.font, false))
        views.setTextColor(R.id.rates_updated, dim(appearance.textColor))
        val source = when (snapshot.source) {
            RateSource.CBR -> snapshot.published?.let { "ЦБ РФ на ${RateMath.date(it)}" } ?: "ЦБ РФ"
            RateSource.YAHOO -> "Yahoo"
            RateSource.MOEX -> "Мосбиржа"
        }
        views.setTextViewText(R.id.rates_source, widgetText(source, look.font, false))
        views.setTextColor(R.id.rates_source, dim(appearance.textColor))
        return views
    }
}

object CalendarWidgetRenderer {
    private val days = (0 until 42).map { res("mday_$it") }
    private val dots = (0 until 42).map { res("mdot_$it") }
    private val heads = (0 until 7).map { res("mh_$it") }
    private val weeks = (0 until 6).map { res("mweek_$it") }
    private val eventRows = (0 until 4).map { res("cevent_$it") }
    private val eventDays = (0 until 4).map { res("cday_$it") }
    private val eventBars = (0 until 4).map { res("cbar_$it") }
    private val eventTitles = (0 until 4).map { res("ctitle_$it") }
    private val eventSubs = (0 until 4).map { res("csub_$it") }

    suspend fun drawAll(context: Context) {
        val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, CalendarWidgetProvider::class.java))
        draw(context, ids)
    }

    suspend fun draw(context: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        try {
            val snapshot = SettingsStore(context).readSnapshot()
            val manager = AppWidgetManager.getInstance(context)
            for (id in ids) {
                try {
                    manager.updateAppWidget(id, WidgetVeil.bind(build(context, snapshot, id), R.id.cal_card))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    logFailure("calendar", error)
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logFailure("calendar", error)
        }
    }

    private suspend fun build(context: Context, snapshot: Snapshot, widgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_calendar)
        val look = snapshot.looks.calendar
        val appearance = look.toned(snapshot.appearance)
        val fontScale = look.textScalePercent / 100f * look.contentScalePercent / 100f
        val density = context.resources.displayMetrics.density
        val (widthDp, heightDp) = sizeDp(context, widgetId)
        views.setTextViewTextSize(R.id.cal_title, android.util.TypedValue.COMPLEX_UNIT_SP, 20f * fontScale)
        val month = MonthCursor.get(context, widgetId)
        val title = month.month.getDisplayName(TextStyle.FULL_STANDALONE, Locale("ru"))
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale("ru")) else it.toString() } + " " + month.year
        views.setTextViewText(R.id.cal_title, widgetText(title, look.font, true))
        views.setTextColor(R.id.cal_title, appearance.textColor)
        val open = openCalendar(context, month.atDay(1))
        views.setOnClickPendingIntent(R.id.cal_root, open)
        views.setOnClickPendingIntent(R.id.cal_card, open)
        views.setOnClickPendingIntent(R.id.cal_title, open)
        views.setOnClickPendingIntent(R.id.cal_prev, step(context, widgetId, -1))
        views.setOnClickPendingIntent(R.id.cal_next, step(context, widgetId, 1))
        views.setOnClickPendingIntent(R.id.cal_today, step(context, widgetId, 0))
        for (id in listOf(R.id.cal_prev, R.id.cal_next, R.id.cal_today)) views.setTextColor(id, dim(appearance.textColor))
        views.setViewVisibility(R.id.cal_today, if (widthDp >= 300 || month != YearMonth.now()) View.VISIBLE else View.GONE)
        val headers = if (appearance.weekStart == WeekStart.SUNDAY) {
            listOf("В", "П", "В", "С", "Ч", "П", "С")
        } else {
            listOf("П", "В", "С", "Ч", "П", "С", "В")
        }
        val weekendColumns = if (appearance.weekStart == WeekStart.SUNDAY) setOf(0, 6) else setOf(5, 6)
        heads.forEachIndexed { index, id ->
            views.setTextViewText(id, widgetText(headers[index], look.font, false))
            views.setTextViewTextSize(id, android.util.TypedValue.COMPLEX_UNIT_SP, 12f * fontScale)
            val weekend = appearance.highlightWeekends && index in weekendColumns
            views.setTextColor(id, if (weekend) appearance.weekendColor else dim(appearance.textColor))
        }
        val today = LocalDate.now()
        val grid = monthCells(month, appearance.weekStart)
        val count = if (look.weekCount == 0) 6 else look.weekCount.coerceIn(1, 5)
        val todayIndex = grid.indexOfFirst { it.day == today }.let { if (it < 0) 14 else it }
        val firstWeek = if (count >= 6) 0 else ((todayIndex / 7) - count / 2).coerceIn(0, 6 - count)
        val gap = (look.gapPx * look.contentScalePercent / 100f / 2f).roundToInt()
        weeks.forEachIndexed { index, id ->
            views.setViewVisibility(id, if (index in firstWeek until firstWeek + count) View.VISIBLE else View.GONE)
            views.setViewPadding(id, 0, gap, 0, gap)
        }
        // The whole visible grid is loaded, so on the 31st the events of the 1st are there too.
        val events = CalendarReads.between(context, snapshot.events, grid.first().day, grid.last().day)
        val dotsByDay = if (snapshot.events.showDots) EventsRepository.dots(events, month.atDay(1), month.atEndOfMonth()) else emptyMap()
        grid.forEachIndexed { index, cell ->
            views.setTextViewText(days[index], widgetText(cell.day.dayOfMonth.toString(), look.font, cell.day == today))
            views.setTextViewTextSize(days[index], android.util.TypedValue.COMPLEX_UNIT_SP, 13f * fontScale)
            val outside = cell.day.month != month.month
            val weekend = cell.day.dayOfWeek.value >= 6 && appearance.highlightWeekends
            val color = when {
                cell.day == today -> appearance.textColor
                outside && weekend -> WidgetPlate.withAlpha(appearance.weekendColor, 0.45f)
                outside -> WidgetPlate.withAlpha(appearance.textColor, 0.35f)
                weekend -> appearance.weekendColor
                else -> appearance.textColor
            }
            views.setTextColor(days[index], color)
            WidgetPlate.markToday(views, days[index], cell.day == today, appearance.todayColor)
            val dot = dotsByDay[cell.day]
            if (dot == null) {
                views.setViewVisibility(dots[index], View.GONE)
            } else {
                views.setViewVisibility(dots[index], View.VISIBLE)
                views.setInt(dots[index], "setColorFilter", dot)
            }
        }
        val inMonth = events.filter {
            EventsRepository.localDate(it.begin, it.allDay) <= month.atEndOfMonth() && EventsRepository.lastDay(it) >= month.atDay(1)
        }
        val listed = if (month == YearMonth.now()) events.filterNot { EventsRepository.ended(it) } else inMonth
        val textScale = fontScale * context.resources.configuration.fontScale
        val monthHeight = 18f + maxOf(32f, 24f * textScale) + 8f + 16f * textScale + count * (29f + 2 * gap / density) + 11f
        val eventHeight = 8f + 36f * textScale + 2 * gap / density
        val eventCapacity = ((heightDp - monthHeight) / eventHeight).toInt().coerceIn(0, 4)
        val shown = listed.take(eventCapacity)
        WidgetPlate.bind(views, R.id.cal_plate, widthDp,
            (monthHeight + shown.size * eventHeight).roundToInt(), appearance, look.cornerDp)
        if (shown.isEmpty()) {
            views.setViewVisibility(R.id.cal_rule, View.GONE)
        } else {
            views.setViewVisibility(R.id.cal_rule, View.VISIBLE)
            views.setInt(R.id.cal_rule, "setColorFilter", WidgetPlate.withAlpha(appearance.dividerColor, 0.55f))
        }
        repeat(4) { index ->
            val event = shown.getOrNull(index)
            if (event == null) {
                views.setViewVisibility(eventRows[index], View.GONE)
            } else {
                views.setViewVisibility(eventRows[index], View.VISIBLE)
                views.setViewPadding(eventRows[index], 0, gap, 0, gap)
                fill(views, index, event, appearance, fontScale, snapshot.events.showTime)
                views.setOnClickPendingIntent(eventRows[index], open)
            }
        }
        return views
    }

    private fun fill(views: RemoteViews, index: Int, event: CalEvent, appearance: Appearance, fontScale: Float, showTime: Boolean) {
        views.setTextViewText(eventDays[index], widgetText(EventsRepository.listLabel(event), appearance.font, false))
        views.setTextColor(eventDays[index], dim(appearance.textColor))
        views.setTextViewTextSize(eventDays[index], android.util.TypedValue.COMPLEX_UNIT_SP, 12f * fontScale)
        views.setInt(eventBars[index], "setColorFilter", event.color)
        views.setTextViewText(eventTitles[index], widgetText(event.title, appearance.font, false))
        views.setTextColor(eventTitles[index], appearance.textColor)
        views.setTextViewTextSize(eventTitles[index], android.util.TypedValue.COMPLEX_UNIT_SP, 15f * fontScale)
        views.setTextViewText(eventSubs[index], widgetText(EventsRepository.subtitle(event, showTime), appearance.font, false))
        views.setTextColor(eventSubs[index], dim(appearance.textColor))
        views.setTextViewTextSize(eventSubs[index], android.util.TypedValue.COMPLEX_UNIT_SP, 12f * fontScale)
    }
}

private data class MonthCell(val day: LocalDate)

private fun monthCells(month: YearMonth, weekStart: WeekStart): List<MonthCell> {
    val first = month.atDay(1)
    val offset = if (weekStart == WeekStart.SUNDAY) first.dayOfWeek.value % 7 else first.dayOfWeek.value - 1
    val start = first.minusDays(offset.toLong())
    return (0 until 42).map { MonthCell(start.plusDays(it.toLong())) }
}

private fun step(context: Context, widgetId: Int, dir: Int): PendingIntent {
    val intent = Intent(context, MonthStepReceiver::class.java).apply {
        putExtra(MonthCursor.EXTRA_ID, widgetId)
        putExtra(MonthCursor.EXTRA_DIR, dir)
    }
    return PendingIntent.getBroadcast(
        context,
        widgetId * 3 + dir + 1,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

internal fun openRates(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        putExtra(MainActivity.EXTRA_PAGE, MainActivity.PAGE_RATES)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(context, 21, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

internal fun openCalendar(context: Context, day: LocalDate, request: Int = 22): PendingIntent {
    val millis = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val intent = Intent(Intent.ACTION_VIEW).apply {
        data = Uri.parse("content://com.android.calendar/time/$millis")
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    return PendingIntent.getActivity(context, request, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

private fun spark(values: List<Double>, color: Int): Bitmap {
    val width = 128
    val height = 44
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    if (values.size < 2) return bitmap
    val canvas = Canvas(bitmap)
    val min = values.min()
    val max = values.max()
    val span = (max - min).takeIf { it > 0.0000001 } ?: 1.0
    val path = Path()
    values.forEachIndexed { index, value ->
        val x = if (values.size == 1) width / 2f else index * (width - 8f) / (values.size - 1) + 4f
        val y = height - 6f - ((value - min) / span).toFloat() * (height - 12f)
        if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    canvas.drawPath(path, paint)
    return bitmap
}

private fun dim(color: Int): Int = (0xB3 shl 24) or (color and 0x00FFFFFF)

private fun res(name: String): Int {
    val id = R.id::class.java.getField(name).getInt(null)
    return id
}
