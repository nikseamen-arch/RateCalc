package app.ratecal

import android.content.Intent
import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import app.ratecal.ui.RateCalScreen
import app.ratecal.ui.RateCalTheme
import app.ratecal.work.CalendarSync
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val openRates = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the status bar icons must stay light in the light system theme too.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            val request = openRates.intValue
            RateCalTheme {
                RateCalScreen(openRates = request)
            }
        }
        deliver(intent)
    }

    /** Calendar access can also be granted in the system settings, outside the app. */
    override fun onResume() {
        super.onResume()
        val app = application as RateCalApp
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (CalendarSync.start(app)) app.repository.refreshEvents()
            } catch (error: java.io.IOException) {
                android.util.Log.w("RateCal", "calendar", error)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deliver(intent)
    }

    private fun deliver(intent: Intent?) {
        if (intent?.getStringExtra(EXTRA_PAGE) == PAGE_RATES) {
            openRates.intValue += 1
        }
    }

    companion object {
        const val EXTRA_PAGE = "app.ratecal.page"
        const val PAGE_RATES = "rates"
    }
}
