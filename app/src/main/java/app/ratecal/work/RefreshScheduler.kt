package app.ratecal.work

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.ratecal.data.RefreshPolicy
import java.util.concurrent.TimeUnit

object RefreshScheduler {
    private const val PERIODIC = "ratecal-periodic"
    /** Left by old versions, only cancelled now. */
    private const val ONCE = "ratecal-once"
    private const val NOW = "ratecal-now"
    internal const val NEW_DAY = "new_day"
    internal const val SINGLE = "single"

    fun apply(context: Context, policy: RefreshPolicy) {
        val manager = WorkManager.getInstance(context)
        val clean = policy.normalized()
        manager.cancelUniqueWork(ONCE)
        if (clean.intervalMinutes <= 0) {
            manager.cancelUniqueWork(PERIODIC)
            manager.cancelUniqueWork(NOW)
            return
        }
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(clean.intervalMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        manager.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /** One download as soon as there is a network; a second request while it waits or runs changes nothing. */
    fun runNow(context: Context, newDay: Boolean) {
        val builder = OneTimeWorkRequestBuilder<RefreshWorker>()
            .setInputData(workDataOf(SINGLE to true, NEW_DAY to newDay))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        // Before Android 12 expedited work needs a notification.
        if (Build.VERSION.SDK_INT >= 31) builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, builder.build())
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

}
