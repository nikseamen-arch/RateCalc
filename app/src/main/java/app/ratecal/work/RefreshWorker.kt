package app.ratecal.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.ratecal.RateCalApp
import app.ratecal.data.SettingsStore
import java.time.LocalTime

class RefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val repository = (applicationContext as RateCalApp).repository
        return when (repository.refresh(automatic = true, newDay = inputData.getBoolean(RefreshScheduler.NEW_DAY, false))) {
            app.ratecal.data.RefreshResult.RETRY ->
                // A single download is asked for again by the next signal once the pause is over.
                if (!inputData.getBoolean(RefreshScheduler.SINGLE, false) && runAttemptCount < 2) Result.retry() else Result.failure()
            app.ratecal.data.RefreshResult.ERROR -> Result.failure()
            else -> Result.success()
        }
    }
}
