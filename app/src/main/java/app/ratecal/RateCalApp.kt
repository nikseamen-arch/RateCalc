package app.ratecal

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import app.ratecal.data.RatesRepository
import app.ratecal.work.AutoRefresh
import app.ratecal.work.CalendarSync
import app.ratecal.work.MidnightScheduler
import app.ratecal.work.MorningScheduler
import app.ratecal.work.RefreshScheduler
import app.ratecal.work.UnlockReceiver
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class RateCalApp : Application() {
    lateinit var repository: RatesRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = RatesRepository(this)
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(UnlockReceiver(), filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(UnlockReceiver(), filter)
        }
        CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal",error.javaClass.simpleName) }).launch {
            app.ratecal.data.SettingsStore(this@RateCalApp).mergeWidgetStyles()
            RefreshScheduler.apply(this@RateCalApp, repository.peek().refresh)
            MorningScheduler.apply(this@RateCalApp, repository.peek().events)
            MidnightScheduler.apply(this@RateCalApp)
            CalendarSync.start(this@RateCalApp)
            AutoRefresh.watch(this@RateCalApp)
            AutoRefresh.onWake(this@RateCalApp)
        }

    }
}
