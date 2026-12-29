package app.ratecal.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import app.ratecal.R

/** Makes the widgets faint or hidden while something else takes their place on the lock screen. */
internal object WidgetVeil {
    /** How visible the widgets are, in percent. A new process starts with visible ones. */
    @Volatile var percent = 100
        private set

    private val cards = listOf(
        RateCalWidgetProvider::class.java to R.id.widget_card,
        CalendarWidgetProvider::class.java to R.id.cal_card,
        RatesWidgetProvider::class.java to R.id.rates_card,
    )

    /** Every full drawing repeats the state, so a refresh of the rates does not bring a hidden widget back. */
    fun bind(views: RemoteViews, card: Int): RemoteViews {
        val now = percent
        // Before Android 12 a widget cannot be faint, only hidden.
        val hidden = now == 0 || (now < 100 && Build.VERSION.SDK_INT < 31)
        views.setViewVisibility(card, if (hidden) View.INVISIBLE else View.VISIBLE)
        if (Build.VERSION.SDK_INT >= 31) views.setFloat(card, "setAlpha", now / 100f)
        return views
    }

    /** The way from one visibility to another in [count] even steps, without the start. */
    fun steps(from: Int, to: Int, count: Int): List<Int> =
        (1..count).map { from + (to - from) * it / count }.distinct().filter { it != from }

    /** Changes only the visibility: much faster than drawing the widgets again. */
    fun apply(context: Context, next: Int) {
        percent = next
        val manager = AppWidgetManager.getInstance(context)
        for ((provider, card) in cards) {
            val ids = manager.getAppWidgetIds(ComponentName(context, provider))
            if (ids.isEmpty()) continue
            val layout = when (card) {
                R.id.widget_card -> R.layout.widget_ratecal
                R.id.cal_card -> R.layout.widget_calendar
                else -> R.layout.widget_rates
            }
            try {
                manager.partiallyUpdateAppWidget(ids, bind(RemoteViews(context.packageName, layout), card))
            } catch (error: Exception) {
                logFailure("veil", error)
            }
        }
    }
}
