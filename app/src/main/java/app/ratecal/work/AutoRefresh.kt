package app.ratecal.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import app.ratecal.RateCalApp
import app.ratecal.data.RefreshPolicy
import app.ratecal.data.Snapshot
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime

object AutoRefresh {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal", error) })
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
                    scope.launch { onWake(app) }
                }
            })
            networkWatching = true
        }
    }

    /**
     * Redraws the widgets at once and downloads rates if it is time.
     * Broadcast receivers have only a few seconds, so the download is not waited for longer than that.
     */
    suspend fun onWake(context: Context, newDay: Boolean = false) {
        val repository = (context.applicationContext as RateCalApp).repository
        repository.refreshEvents()
        if (!shouldFetchRates(repository.peek(), newDay)) return
        val download = scope.launch { repository.refresh(automatic = true, newDay = newDay) }
        withTimeoutOrNull(7_000) { download.join() }
    }

    fun networkAllowed(context: Context, policy: RefreshPolicy): Boolean {
        if (!policy.wifiOnly) return true
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = manager.activeNetwork ?: return false
        return manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    fun shouldFetchRates(snapshot: Snapshot, newDay: Boolean = false): Boolean {
        val policy = snapshot.refresh.normalized()
        if (policy.intervalMinutes <= 0) return false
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
