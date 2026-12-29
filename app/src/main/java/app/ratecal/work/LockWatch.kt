package app.ratecal.work

import android.app.KeyguardManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import app.ratecal.data.BottomKind
import app.ratecal.data.BottomRule
import app.ratecal.data.SettingsStore
import app.ratecal.data.YieldPrefs
import app.ratecal.widget.WidgetRenderer
import app.ratecal.widget.WidgetVeil
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** One app at the bottom of the lock screen. [kind] is null for an ongoing notification of no known kind. */
data class BottomItem(val kind: BottomKind?, val app: String)

/** For the settings page: what is seen now and when the widgets last changed. Never any text of a notification. */
data class LockStatus(
    val connected: Boolean = false,
    val items: List<BottomItem> = emptyList(),
    val changedAt: Long? = null,
    val percent: Int = 100,
)

/**
 * Learns that a player, a Samsung mode or a live notification is on the lock screen and makes the widgets give way.
 * Only the marks of a notification are read; its text is not read, stored or sent anywhere.
 */
class LockWatch : NotificationListenerService() {
    private val seen = LinkedHashMap<String, BottomItem>()
    /** "Do not disturb" is on. */
    private var quiet = false
    private var registered = false
    /** Unlocked since the screen was last turned off. */
    private var present = false
    private var loop: Job? = null

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> present = true
                Intent.ACTION_SCREEN_OFF -> present = false
            }
            poke()
        }
    }

    override fun onListenerConnected() {
        seen.clear()
        try {
            quiet = BottomRule.quiet(currentInterruptionFilter)
            activeNotifications?.forEach(::note)
        } catch (error: RuntimeException) {
            Log.w("RateCal", "lock screen", error)
        }
        if (!registered) {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screen, filter, RECEIVER_NOT_EXPORTED)
            else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(screen, filter)
            }
            registered = true
        }
        state.value = state.value.copy(connected = true)
        loop?.cancel()
        loop = scope.launch {
            for (signal in signals) {
                settle()
                // A player redraws its notification often; one look for a burst of them is enough.
                delay(100)
            }
        }
        poke()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val before = seen[sbn.key]
        note(sbn)
        if (seen[sbn.key] != before) poke()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && seen.remove(sbn.key) != null) poke()
    }

    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        val now = BottomRule.quiet(interruptionFilter)
        if (now == quiet) return
        quiet = now
        poke()
    }

    override fun onListenerDisconnected() = close()

    override fun onDestroy() {
        close()
        super.onDestroy()
    }

    private fun note(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val ongoing = notification.flags and Notification.FLAG_ONGOING_EVENT != 0
        val kind = BottomRule.kind(
            app = sbn.packageName,
            ongoing = ongoing,
            media = notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION),
            promoted = Build.VERSION.SDK_INT >= 36 && notification.flags and Notification.FLAG_PROMOTED_ONGOING != 0,
            samsungLive = notification.extras.containsKey(BottomRule.SAMSUNG_LIVE),
            call = notification.category == Notification.CATEGORY_CALL,
        )
        val summary = notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        if (kind == null && (!ongoing || summary)) seen.remove(sbn.key)
        else seen[sbn.key] = BottomItem(kind, sbn.packageName)
    }

    private fun bottom(): List<BottomItem> =
        if (quiet) seen.values + BottomItem(BottomKind.MODE, "«Не беспокоить»") else seen.values.toList()

    private fun awake() = getSystemService(PowerManager::class.java).isInteractive

    private fun locked(): Boolean {
        return !awake() || (!present && getSystemService(KeyguardManager::class.java).isKeyguardLocked)
    }

    private suspend fun settle() {
        val prefs = try {
            SettingsStore(this).readSnapshot().yielding
        } catch (error: java.io.IOException) {
            Log.w("RateCal", "lock screen", error)
            YieldPrefs()
        }
        fun target() = prefs.visible(locked(), bottom().mapNotNull { it.kind })
        var next = target()
        // A player that changes the song may take its notification away for a moment.
        if (next > WidgetVeil.percent && locked()) {
            delay(400)
            next = target()
        }
        val changed = next != WidgetVeil.percent
        if (changed) {
            when {
                // Nobody sees the change on a dark screen, and it has to be ready before the screen lights up.
                !awake() -> WidgetRenderer.veil(this, next)
                // Home is already open: the widget comes back sooner.
                !locked() -> WidgetRenderer.fade(this, next, 175)
                else -> WidgetRenderer.fade(this, next, 350)
            }
            Log.i("RateCal", "widgets on the lock screen: $next%")
        }
        state.value = LockStatus(
            connected = true,
            items = bottom().distinct().sortedBy { it.kind?.ordinal ?: BottomKind.entries.size },
            changedAt = if (changed) System.currentTimeMillis() else state.value.changedAt,
            percent = next,
        )
    }

    /** Access was taken away or the service stops: nothing would bring the widgets back later. */
    private fun close() {
        loop?.cancel()
        loop = null
        if (registered) unregisterReceiver(screen)
        registered = false
        seen.clear()
        quiet = false
        state.value = LockStatus()
        val app = applicationContext
        scope.launch { WidgetRenderer.veil(app, 100) }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, error -> Log.w("RateCal", "lock screen", error) })
        private val signals = Channel<Unit>(Channel.CONFLATED)
        private val state = MutableStateFlow(LockStatus())
        val status: StateFlow<LockStatus> = state

        /** Something may have changed: the settings, the screen or a notification. */
        fun poke() {
            signals.trySend(Unit)
        }

        fun component(context: Context) = ComponentName(context, LockWatch::class.java)

        fun granted(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}
