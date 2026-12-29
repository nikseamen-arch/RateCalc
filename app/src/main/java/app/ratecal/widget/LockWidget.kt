package app.ratecal.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import app.ratecal.R
import app.ratecal.data.LockFace
import app.ratecal.data.LockPlan
import app.ratecal.data.RateMath
import app.ratecal.data.SettingsStore
import app.ratecal.data.Snapshot
import app.ratecal.work.AutoRefresh
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** The 2×1 widget for the row under the lock screen clock of One UI. Its declaration is in res/xml/lock_info*.xml. */
class LockWidgetProvider : AppWidgetProvider() {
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

    override fun onDisabled(context: Context) = LockTicker.cancel(context)
}

/** An event has begun or ended. */
class LockTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                WidgetRenderer.updateLock(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}

internal object LockTicker {
    private const val REQUEST = 44
    private const val WINDOW = 10 * 60_000L

    /** Does not wake the phone: a sleeping screen shows nothing, and the alarm fires as soon as it wakes. */
    fun apply(context: Context, at: Long) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val exact = Build.VERSION.SDK_INT < 31 || runCatching { alarm.canScheduleExactAlarms() }.getOrDefault(false)
        runCatching {
            if (exact) alarm.setExact(AlarmManager.RTC, at, pending(context))
            else alarm.setWindow(AlarmManager.RTC, at, WINDOW, pending(context))
        }.onFailure { android.util.Log.w("RateCal", "lock alarm", it) }
    }

    fun cancel(context: Context) {
        runCatching { context.getSystemService(AlarmManager::class.java)?.cancel(pending(context)) }
    }

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST, Intent(context, LockTickReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Used only from the drawing queue of [WidgetRenderer]. */
internal object LockWidgetRenderer {
    suspend fun drawAll(context: Context) {
        try {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LockWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val snapshot = SettingsStore(context).readSnapshot()
            val today = LocalDate.now()
            val events = CalendarReads.between(context, snapshot.events, today, today.plusDays(1))
            val face = LockPlan.build(events, snapshot.events, System.currentTimeMillis(), ZoneId.systemDefault(), rate(snapshot))
            manager.updateAppWidget(ids, views(context, face))
            LockTicker.apply(context, face.until)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logFailure("lock", error)
        }
    }

    /** The first pair of the list. */
    private fun rate(snapshot: Snapshot): Pair<String, String>? {
        val row = snapshot.rows.firstOrNull() ?: return null
        val value = row.value ?: return null
        return RateMath.format(value, snapshot.format.decimals) to (row.pair.label + " " + RateMath.arrow(row.trend)).trim()
    }

    private fun views(context: Context, face: LockFace): RemoteViews = RemoteViews(context.packageName, R.layout.widget_lock).apply {
        setViewVisibility(R.id.lock_number, if (face.number == null) View.GONE else View.VISIBLE)
        setTextViewText(R.id.lock_number, face.number.orEmpty())
        // The cell is about 119×53 dp on a Fold; beside the number there is room only for small text.
        val small = face.number != null
        setTextViewTextSize(R.id.lock_top, TypedValue.COMPLEX_UNIT_DIP, if (small) 13f else 14f)
        setTextViewTextSize(R.id.lock_bottom, TypedValue.COMPLEX_UNIT_DIP, if (small) 11f else 12.5f)
        setTextViewText(R.id.lock_top, face.top)
        setTextViewText(R.id.lock_bottom, face.bottom)
        setViewVisibility(R.id.lock_extra, if (face.extra > 0) View.VISIBLE else View.GONE)
        setTextViewText(R.id.lock_extra, "+" + face.extra)
        val spoken = listOfNotNull(face.number, face.top, face.bottom, if (face.extra > 0) "ещё ${face.extra}" else null)
        setContentDescription(R.id.lock_root, spoken.joinToString(" "))
        setOnClickPendingIntent(R.id.lock_root, if (face.rate) openRates(context) else openLockDay(context, face.day))
    }

    /** A request code of its own: the day differs from the one other widgets open. */
    private fun openLockDay(context: Context, day: LocalDate): PendingIntent = openCalendar(context, day, 23)
}
