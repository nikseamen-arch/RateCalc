package app.ratecal.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.os.Build
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import app.ratecal.MainActivity
import app.ratecal.R
import app.ratecal.data.Appearance
import app.ratecal.data.CalEvent
import app.ratecal.data.EventsRepository
import app.ratecal.data.CalendarGrid
import app.ratecal.data.RateMath
import app.ratecal.data.SettingsStore
import app.ratecal.data.Snapshot
import app.ratecal.data.Trend
import app.ratecal.data.WeekStart
import app.ratecal.data.WidgetFont
import app.ratecal.work.Latest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Without event titles or account names. */
internal fun logFailure(widget: String, error: Exception) {
    android.util.Log.w("RateCal", "widget $widget", error)
}

object WidgetRenderer {
    private val pairIds = intArrayOf(R.id.rate_pair_0, R.id.rate_pair_1, R.id.rate_pair_2, R.id.rate_pair_3, R.id.rate_pair_4, R.id.rate_pair_5)
    private val valueIds = intArrayOf(R.id.rate_value_0, R.id.rate_value_1, R.id.rate_value_2, R.id.rate_value_3, R.id.rate_value_4, R.id.rate_value_5)
    private val deltaIds = intArrayOf(R.id.rate_delta_0, R.id.rate_delta_1, R.id.rate_delta_2, R.id.rate_delta_3, R.id.rate_delta_4, R.id.rate_delta_5)
    private val rowIds = intArrayOf(R.id.rate_row_0, R.id.rate_row_1, R.id.rate_row_2, R.id.rate_row_3, R.id.rate_row_4, R.id.rate_row_5)
    private val headIds = intArrayOf(R.id.head_0, R.id.head_1, R.id.head_2, R.id.head_3, R.id.head_4, R.id.head_5, R.id.head_6)
    private val weekIds = intArrayOf(R.id.week_0, R.id.week_1, R.id.week_2, R.id.week_3, R.id.week_4, R.id.week_5)
    private val cellIds = intArrayOf(
        R.id.cal_0, R.id.cal_1, R.id.cal_2, R.id.cal_3, R.id.cal_4, R.id.cal_5, R.id.cal_6,
        R.id.cal_7, R.id.cal_8, R.id.cal_9, R.id.cal_10, R.id.cal_11, R.id.cal_12, R.id.cal_13,
        R.id.cal_14, R.id.cal_15, R.id.cal_16, R.id.cal_17, R.id.cal_18, R.id.cal_19, R.id.cal_20,
        R.id.cal_21, R.id.cal_22, R.id.cal_23, R.id.cal_24, R.id.cal_25, R.id.cal_26, R.id.cal_27,
        R.id.cal_28, R.id.cal_29, R.id.cal_30, R.id.cal_31, R.id.cal_32, R.id.cal_33, R.id.cal_34,
        R.id.cal_35, R.id.cal_36, R.id.cal_37, R.id.cal_38, R.id.cal_39, R.id.cal_40, R.id.cal_41,
    )
    private val dotIds = intArrayOf(
        R.id.cal_dot_0, R.id.cal_dot_1, R.id.cal_dot_2, R.id.cal_dot_3, R.id.cal_dot_4, R.id.cal_dot_5, R.id.cal_dot_6,
        R.id.cal_dot_7, R.id.cal_dot_8, R.id.cal_dot_9, R.id.cal_dot_10, R.id.cal_dot_11, R.id.cal_dot_12, R.id.cal_dot_13,
        R.id.cal_dot_14, R.id.cal_dot_15, R.id.cal_dot_16, R.id.cal_dot_17, R.id.cal_dot_18, R.id.cal_dot_19, R.id.cal_dot_20,
        R.id.cal_dot_21, R.id.cal_dot_22, R.id.cal_dot_23, R.id.cal_dot_24, R.id.cal_dot_25, R.id.cal_dot_26, R.id.cal_dot_27,
        R.id.cal_dot_28, R.id.cal_dot_29, R.id.cal_dot_30, R.id.cal_dot_31, R.id.cal_dot_32, R.id.cal_dot_33, R.id.cal_dot_34,
        R.id.cal_dot_35, R.id.cal_dot_36, R.id.cal_dot_37, R.id.cal_dot_38, R.id.cal_dot_39, R.id.cal_dot_40, R.id.cal_dot_41,
    )
    private val eventRows = intArrayOf(R.id.events_row_0, R.id.events_row_1, R.id.events_row_2)
    private val eventDays = intArrayOf(R.id.events_day_0, R.id.events_day_1, R.id.events_day_2)
    private val eventBars = intArrayOf(R.id.events_bar_0, R.id.events_bar_1, R.id.events_bar_2)
    private val eventTitles = intArrayOf(R.id.events_title_0, R.id.events_title_1, R.id.events_title_2)
    private val eventSubs = intArrayOf(R.id.events_sub_0, R.id.events_sub_1, R.id.events_sub_2)
    private val eventTimes = intArrayOf(R.id.events_time_0, R.id.events_time_1, R.id.events_time_2)



    /**
     * The only queue for drawing. Settings, events and the opened month are read inside it,
     * so an older picture can never replace a newer one.
     */
    private val queue = Latest()

    fun calendarChanged() = CalendarReads.invalidate()

    suspend fun updateAll(context: Context) = withContext(Dispatchers.IO) {
        queue.run {
            drawAll(context)
            RatesWidgetRenderer.drawAll(context)
            CalendarWidgetRenderer.drawAll(context)
            LockWidgetRenderer.drawAll(context)
        }
    }

    /** Redraws only the lock screen widget when an event begins or ends. */
    suspend fun updateLock(context: Context) = withContext(Dispatchers.IO) {
        queue.alone { LockWidgetRenderer.drawAll(context) }
    }

    /** Redraws one month calendar after its month was changed. */
    suspend fun updateMonth(context: Context, widgetId: Int) = withContext(Dispatchers.IO) {
        queue.alone { CalendarWidgetRenderer.draw(context, intArrayOf(widgetId)) }
    }

    /** Changes how visible all widgets are, in turn with the drawing: an older picture cannot undo it. */
    suspend fun veil(context: Context, percent: Int) = withContext(Dispatchers.IO) {
        queue.alone { if (WidgetVeil.percent != percent) WidgetVeil.apply(context, percent) }
    }

    /** The same over [millis]. A widget cannot run an animation of its own, so it gets a row of small changes. */
    suspend fun fade(context: Context, percent: Int, millis: Long) {
        if (Build.VERSION.SDK_INT < 31) return veil(context, percent)
        val steps = WidgetVeil.steps(WidgetVeil.percent, percent, (millis / FADE_STEP).toInt().coerceAtLeast(1))
        for (step in steps) {
            val started = android.os.SystemClock.elapsedRealtime()
            veil(context, step)
            if (step != percent) kotlinx.coroutines.delay((FADE_STEP - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(0))
        }
    }

    private const val FADE_STEP = 35L

    private suspend fun drawAll(context: Context) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, RateCalWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                val snapshot = SettingsStore(context).readSnapshot()
                for (id in ids) {
                    try {
                        manager.updateAppWidget(id, WidgetVeil.bind(build(context, snapshot, id), R.id.widget_card))
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        logFailure("combined", error)
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logFailure("combined", error)
        }
    }

    private suspend fun build(context: Context, snapshot: Snapshot, widgetId: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_ratecal)
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_root, openApp)
        views.setOnClickPendingIntent(R.id.widget_card, openApp)
        views.setOnClickPendingIntent(R.id.rates_column, openRates(context))
        views.setOnClickPendingIntent(R.id.calendar_column, openCalendar(context))

        val look = snapshot.looks.combined
        val appearance = look.toned(snapshot.appearance)
        val textScale = look.textScalePercent / 100f
        val (w,h) = sizeDp(context,widgetId)
        val layout = Fit.plan(w,h,snapshot.rows.size,appearance.weekCount,
            if(EventsRepository.granted(context) && snapshot.events.panelEnabled)
                minOf(snapshot.events.maxRows,snapshot.agenda.size) else 0,
            look,context.resources.displayMetrics.density,context.resources.configuration.fontScale)
        val contentScale = layout.scale
        val fontScale = textScale * contentScale
        val density = context.resources.displayMetrics.density
        WidgetPlate.bind(views, R.id.widget_plate, w, layout.height, appearance, look.cornerDp)

        val divider = WidgetPlate.withAlpha(appearance.dividerColor, 0.70f)
        views.setInt(R.id.divider_line, "setColorFilter", divider)
        views.setInt(R.id.divider_dot, "setColorFilter", divider)

        views.setViewPadding(
            R.id.widget_content,
            (10f * density).roundToInt(),
            (3f * density).roundToInt(),
            (8f * density).roundToInt(),
            (3f * density).roundToInt(),
        )
        val cellDp = 16f * contentScale

        val gapPx = (look.gapPx * contentScale / 2f).roundToInt()
        val family = typefaceFamily(appearance.font)
        repeat(rowIds.size) { index ->
            val row = snapshot.rows.getOrNull(index)?.takeIf { index < layout.rows }
            views.setViewPadding(rowIds[index], 0, gapPx, 0, gapPx)
            if (row == null) {
                views.setViewVisibility(rowIds[index], View.GONE)
            } else {
                views.setViewVisibility(rowIds[index], View.VISIBLE)
                val formatted = row.value?.let { RateMath.format(it, snapshot.format.decimals) } ?: "—"
                val delta = RateMath.changeLabel(row.previous, row.value, row.trend, snapshot.format)
                views.setTextViewText(pairIds[index], faced(row.pair.label, family, bold = false))
                views.setTextViewText(valueIds[index], faced(formatted, family, bold = true))
                views.setTextViewText(deltaIds[index], faced(delta, family, bold = false))
                styleText(views, pairIds[index], sized(12f, fontScale), dim(appearance.textColor))
                styleText(views, valueIds[index], sized(13f, fontScale), appearance.textColor)
                styleText(views, deltaIds[index], sized(12f, fontScale), deltaColor(appearance, row.trend))
                views.setContentDescription(rowIds[index], "${row.pair.label} $formatted $delta")
            }
        }

        val grid = CalendarGrid.of(weekStart = appearance.weekStart)
        val visible = CalendarGrid.window(grid, appearance.weekCount)
        val month = java.time.YearMonth.now()
        val dots = if (!snapshot.events.showDots) emptyMap() else EventsRepository.dots(
            CalendarReads.between(context, snapshot.events, month.atDay(1), month.atEndOfMonth()),
            month.atDay(1), month.atEndOfMonth(),
        )
        val weekendColumns = if (appearance.weekStart == WeekStart.SUNDAY) setOf(0, 6) else setOf(5, 6)
        headIds.forEachIndexed { index, id ->
            views.setTextViewText(id, faced(grid.headers.getOrElse(index) { "" }, family, bold = false))
            val weekend = appearance.highlightWeekends && index in weekendColumns
            styleText(
                views,
                id,
                sized(11f, fontScale),
                if (weekend) appearance.weekendColor else dim(appearance.textColor),
            )
        }
        repeat(weekIds.size) { weekIndex ->
            val week = visible.getOrNull(weekIndex)
            if (week == null) {
                views.setViewVisibility(weekIds[weekIndex], View.GONE)
            } else {
                views.setViewVisibility(weekIds[weekIndex], View.VISIBLE)
                week.forEachIndexed { dayIndex, cell ->
                    val id = cellIds[weekIndex * 7 + dayIndex]
                    val label = cell.day?.toString().orEmpty()
                    if (cell.isToday && label.isNotEmpty()) {
                        views.setTextViewText(id, faced(label, family, bold = true))
                        styleText(views, id, sized(12f, fontScale), appearance.textColor)
                    } else {
                        views.setTextViewText(id, faced(label, family, bold = false))
                        val weekend = cell.isWeekend && appearance.highlightWeekends
                        styleText(
                            views,
                            id,
                            sized(12f, fontScale),
                            if (weekend) appearance.weekendColor else appearance.textColor,
                        )
                    }
                    WidgetPlate.markToday(views, id, cell.isToday && label.isNotEmpty(), appearance.todayColor)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        views.setViewLayoutWidth(id, cellDp, TypedValue.COMPLEX_UNIT_DIP)
                        views.setViewLayoutHeight(id, cellDp, TypedValue.COMPLEX_UNIT_DIP)
                    }
                    val dot = dotIds[weekIndex * 7 + dayIndex]
                    val dotColor = cell.day?.let { dots[month.atDay(it)] }
                    if (dotColor == null) {
                        views.setViewVisibility(dot, View.GONE)
                    } else {
                        views.setViewVisibility(dot, View.VISIBLE)
                        views.setInt(dot, "setColorFilter", dotColor)
                    }
                }
            }
        }
        bindEvents(context, views, snapshot.copy(agenda = if (layout.events == 0) emptyList() else snapshot.agenda, events = snapshot.events.copy(maxRows = layout.events)), appearance)
        return views
    }

    private fun styleText(views: RemoteViews, id: Int, sizeSp: Float, color: Int) {
        views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, sizeSp)
        views.setTextColor(id, color)
    }

    private fun faced(text: String, family: String, bold: Boolean): CharSequence =
        widgetText(text, family, bold)

    private fun typefaceFamily(font: WidgetFont): String = when (font) {
        WidgetFont.SYSTEM -> "sans-serif"
        WidgetFont.STRICT -> "serif"
        WidgetFont.MONO -> "monospace"
    }

    private fun openRates(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_PAGE, MainActivity.PAGE_RATES)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            3,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openCalendar(context: Context): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            data = Uri.parse("content://com.android.calendar/time/${System.currentTimeMillis()}")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        return PendingIntent.getActivity(
            context,
            9,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun sized(base: Float, scale: Float): Float = base * scale

    private fun bindEvents(context: Context, views: RemoteViews, snapshot: Snapshot, appearance: Appearance) {
        val prefs = snapshot.events
        val allowed = EventsRepository.granted(context) && prefs.panelEnabled
        val agenda = if (allowed) snapshot.agenda else emptyList()
        if (agenda.isEmpty()) {
            views.setViewVisibility(R.id.events_panel, View.GONE)
            return
        }
        views.setViewVisibility(R.id.events_panel, View.VISIBLE)
        views.setInt(R.id.events_rule, "setColorFilter", WidgetPlate.withAlpha(appearance.dividerColor, 0.7f))
        views.setOnClickPendingIntent(R.id.events_panel, openCalendar(context))
        val limit = prefs.maxRows.coerceIn(1, 3)
        val overflow = if (limit == 1) 0 else (agenda.size - limit).coerceAtLeast(0)
        val shown = if (overflow > 0 && limit > 1) agenda.take(limit - 1) else agenda.take(limit)
        val compact = shown.size == 1 && overflow == 0
        val muted = dim(appearance.textColor)
        repeat(eventRows.size) { index ->
            val event = shown.getOrNull(index)
            if (event == null) {
                views.setViewVisibility(eventRows[index], View.GONE)
            } else {
                views.setViewVisibility(eventRows[index], View.VISIBLE)
                fillEvent(views, index, event, compact, prefs.showTime, appearance.textColor, muted)
            }
        }
        if (overflow > 0) {
            views.setViewVisibility(R.id.events_more, View.VISIBLE)
            views.setTextViewText(R.id.events_more, "+$overflow ещё")
            views.setTextColor(R.id.events_more, muted)
        } else {
            views.setViewVisibility(R.id.events_more, View.GONE)
        }
    }

    private fun fillEvent(
        views: RemoteViews,
        index: Int,
        event: CalEvent,
        compact: Boolean,
        showTime: Boolean,
        text: Int,
        muted: Int,
    ) {
        views.setTextViewText(eventDays[index], EventsRepository.dayLabel(EventsRepository.dayOffset(event)))
        views.setTextColor(eventDays[index], muted)
        views.setTextViewTextSize(eventDays[index], TypedValue.COMPLEX_UNIT_SP, 11f)
        views.setInt(eventBars[index], "setColorFilter", event.color)
        views.setTextViewText(eventTitles[index], event.title)
        views.setTextColor(eventTitles[index], text)
        views.setTextViewTextSize(eventTitles[index], TypedValue.COMPLEX_UNIT_SP, 13f)
        if (compact) {
            views.setViewVisibility(eventSubs[index], View.GONE)
            val time = when {
                !showTime -> ""
                event.allDay -> "весь день"
                else -> EventsRepository.clock(event)
            }
            if (time.isEmpty()) {
                views.setViewVisibility(eventTimes[index], View.GONE)
            } else {
                views.setViewVisibility(eventTimes[index], View.VISIBLE)
                views.setTextViewText(eventTimes[index], time)
                views.setTextColor(eventTimes[index], muted)
            }
        } else {
            views.setViewVisibility(eventTimes[index], View.GONE)
            views.setViewVisibility(eventSubs[index], View.VISIBLE)
            views.setTextViewText(eventSubs[index], EventsRepository.subtitle(event, showTime))
            views.setTextColor(eventSubs[index], muted)
            views.setTextViewTextSize(eventSubs[index], TypedValue.COMPLEX_UNIT_SP, 11f)
        }
    }

    private fun dim(color: Int): Int = (0xB3 shl 24) or (color and 0x00FFFFFF)

    internal fun todayRing(color: Int): Int = when (color) {
        0xFF4ADE80.toInt() -> R.drawable.today_4ade80
        0xFF34D399.toInt() -> R.drawable.today_34d399
        0xFFA3E635.toInt() -> R.drawable.today_a3e635
        0xFFFACC15.toInt() -> R.drawable.today_facc15
        0xFFC98A5B.toInt() -> R.drawable.today_c98a5b
        0xFFFB923C.toInt() -> R.drawable.today_fb923c
        0xFFF87171.toInt() -> R.drawable.today_f87171
        0xFFFB7185.toInt() -> R.drawable.today_fb7185
        0xFFF472B6.toInt() -> R.drawable.today_f472b6
        0xFFA78BFA.toInt() -> R.drawable.today_a78bfa
        0xFF818CF8.toInt() -> R.drawable.today_818cf8
        0xFF60A5FA.toInt() -> R.drawable.today_60a5fa
        0xFF38BDF8.toInt() -> R.drawable.today_38bdf8
        0xFF2DD4BF.toInt() -> R.drawable.today_2dd4bf
        0xFFE5E7EB.toInt() -> R.drawable.today_e5e7eb
        0xFFF9FAFB.toInt() -> R.drawable.today_f9fafb
        else -> R.drawable.today_c98a5b
    }

    private fun deltaColor(appearance: Appearance, trend: Trend): Int = when (trend) {
        Trend.UP -> appearance.upColor
        Trend.DOWN -> appearance.downColor
        Trend.FLAT, Trend.NONE -> dim(appearance.textColor)
    }
}
