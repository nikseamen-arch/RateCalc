package app.ratecal.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** "Wi-Fi only" is on and the Wi-Fi has gone. */
class WifiLostException : IOException("Wi-Fi lost")

/** How a download opens its connections. All requests of one refresh use the same route. */
fun interface Route {
    fun open(url: String): HttpURLConnection

    companion object {
        val Any = Route { URL(it).openConnection() as HttpURLConnection }

        /** Null when the policy does not allow a download now. */
        fun choose(context: Context, policy: RefreshPolicy): Route? {
            if (!policy.wifiOnly) return Any
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val network = manager.activeNetwork?.takeIf { manager.isWifi(it) } ?: return null
            // Bound to this very network: when it disappears, the request fails instead of moving to mobile data.
            return Route { url ->
                if (!manager.isWifi(network)) throw WifiLostException()
                network.openConnection(URL(url)) as HttpURLConnection
            }
        }

        private fun ConnectivityManager.isWifi(network: Network): Boolean =
            getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }
}
