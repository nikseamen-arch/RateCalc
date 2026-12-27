package app.ratecal.work

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import app.ratecal.MainActivity
import app.ratecal.R
import app.ratecal.RateCalApp
import app.ratecal.data.EventsPrefs
import app.ratecal.data.EventsRepository
import app.ratecal.widget.WidgetRenderer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDate

object MorningScheduler {
    private const val REQUEST = 41

    fun apply(context: Context, events: EventsPrefs) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pending(context)
        if (!events.morningEnabled) {
            runCatching { alarm.cancel(pending) }
            return
        }
        val trigger = EventsRepository.morningMillis(events.morningHour, events.morningMinute)
        val exact = Build.VERSION.SDK_INT < 31 || runCatching { alarm.canScheduleExactAlarms() }.getOrDefault(false)
        runCatching {
            if (exact) {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            } else {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            }
        }
    }

    private fun pending(context: Context): PendingIntent {
        val intent = Intent(context, MorningReceiver::class.java).setAction("app.ratecal.MORNING")
        return PendingIntent.getBroadcast(
            context,
            REQUEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

/** Wakes the app right after midnight: Android 8+ does not deliver DATE_CHANGED to manifest receivers. */
object MidnightScheduler {
    const val ACTION = "app.ratecal.MIDNIGHT"
    private const val REQUEST = 43

    fun apply(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = PendingIntent.getBroadcast(
            context,
            REQUEST,
            Intent(context, DayChangedReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val trigger = EventsRepository.morningMillis(0, 0) + 2_000
        val exact = Build.VERSION.SDK_INT < 31 || runCatching { alarm.canScheduleExactAlarms() }.getOrDefault(false)
        runCatching {
            if (exact) alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
            else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending)
        }
    }
}

class MorningReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                val app = context.applicationContext as RateCalApp
                if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
                    MidnightScheduler.apply(context)
                    CalendarSync.start(context)
                    MorningScheduler.apply(context, app.repository.peek().events)
                    return@launch
                }
                // Tomorrow first: nothing that fails below may cost the next notification.
                MorningScheduler.apply(context, app.repository.peek().events)
                val fresh = app.repository.refreshEvents()
                val snapshot = app.repository.peek()
                val today = snapshot.agenda.filter { EventsRepository.dayOffset(it, LocalDate.now()) == 0 }
                val lines = today.map { event ->
                    val time = if (event.allDay) "весь день" else EventsRepository.clock(event)
                    "${event.title} · $time"
                }
                if (fresh && snapshot.events.morningEnabled && EventsRepository.granted(context)) DayNotifier.show(context, lines)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal", "alarm", error) })
    }
}

class DayChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                val app = context.applicationContext as RateCalApp
                MidnightScheduler.apply(context)
                MorningScheduler.apply(context, app.repository.peek().events)
                AutoRefresh.onWake(app, newDay = true)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal", "alarm", error) })
    }
}

object DayNotifier {
    private const val CHANNEL = "ratecal-morning"

    fun show(context: Context, lines: List<String>) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Утренние события", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val text = if (lines.isEmpty()) "На сегодня событий нет" else lines.joinToString("\n")
        val open = PendingIntent.getActivity(
            context,
            7,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Дела на день")
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(42, notification)
    }
}
