package app.ratecal.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.ratecal.RateCalApp
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class UnlockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_USER_PRESENT) return
        val pending = goAsync()
        val app = context.applicationContext as RateCalApp
        CoroutineScope(Dispatchers.IO + CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal", "unlock", error) }).launch {
            try {
                val snapshot = app.repository.peek()
                if (!snapshot.refresh.onUnlock) {
                    return@launch
                }
                AutoRefresh.onWake(app)
            } finally {
                pending.finish()
            }
        }
    }
}
