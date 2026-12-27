package app.ratecal.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.ratecal.RateCalApp
import app.ratecal.data.RefreshPolicy
import app.ratecal.data.RetryPause
import app.ratecal.data.Route
import app.ratecal.data.Snapshot
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime

object AutoRefresh {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal", error) })
    private val wake = Latest()
    private var networkWatching = false

    fun watch(context: Context) {
        val app = context.applicationContext
        if (networkWatching) return
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            manager.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        // A new network becomes the active one a moment after this call.
                        delay(1_500)
                        onWake(app)
                    }
                }
            })
            networkWatching = true
        }
    }

    /**
     * Shows local data at once and hands the download over to WorkManager, which outlives a broadcast receiver.
     * Signals that come together share one run.
     */
    suspend fun onWake(context: Context, newDay: Boolean = false) {
        val app = context.applicationContext as RateCalApp
        wake.run { app.repository.refreshEvents() }
        val snapshot = app.repository.peek()
        if (shouldFetchRates(snapshot, newDay) && Route.choose(app, snapshot.refresh) != null) {
            RefreshScheduler.runNow(app, newDay)
        }
    }

    fun shouldFetchRates(snapshot: Snapshot, newDay: Boolean = false): Boolean {
        val policy = snapshot.refresh.normalized()
        if (policy.intervalMinutes <= 0) return false
        // The upper bound covers a clock that was moved back.
        val pause = (snapshot.retryAtMillis ?: 0L) - System.currentTimeMillis()
        if (pause in 1..RetryPause.LONGEST) return false
        // With nothing to show yet, the night pause would only leave dashes until the morning.
        val updated = snapshot.updatedAtMillis ?: return true
        if (night(policy)) return false
        if (newDay) return true
        return System.currentTimeMillis() - updated !in 0 until policy.intervalMinutes * 60_000L
    }

    private fun night(policy: RefreshPolicy): Boolean {
        if (!policy.skipNight) return false
        return policy.quietAt(LocalTime.now().toSecondOfDay() / 60)
    }
}
