package app.ratecal

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import app.ratecal.ui.RateCalScreen
import app.ratecal.ui.RateCalTheme

class MainActivity : ComponentActivity() {
    private val openRates = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val request = openRates.intValue
            RateCalTheme {
                RateCalScreen(openRates = request)
            }
        }
        deliver(intent)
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
