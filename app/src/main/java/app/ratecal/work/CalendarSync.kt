package app.ratecal.work

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import app.ratecal.RateCalApp
import app.ratecal.data.EventsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object CalendarSync {
    // Far from the ids WorkManager hands out, which count up from zero.
    private const val JOB_ID = 1_900_077
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var refresh: Job? = null
    private var observer: ContentObserver? = null

    fun start(context: Context) {
        val app = context.applicationContext
        watch(app)
        schedule(app)
    }

    fun schedule(context: Context) {
        if (!EventsRepository.granted(context)) return
        try {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, CalendarSyncJob::class.java))
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(
                        CalendarContract.Events.CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS,
                    ),
                )
                .setTriggerContentUpdateDelay(800)
                .setTriggerContentMaxDelay(4_000)
                .build()
            scheduler.schedule(job)
        } catch (_: Exception) {
        }
    }

    fun nudge(context: Context) {
        val app = context.applicationContext
        refresh?.cancel()
        refresh = scope.launch {
            delay(600)
            (app as RateCalApp).repository.refreshEvents()
        }
    }

    private fun watch(context: Context) {
        if (observer != null) return
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                nudge(context)
            }
        }
        observer = obs
        try {
            val resolver = context.contentResolver
            resolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, obs)
            resolver.registerContentObserver(CalendarContract.Calendars.CONTENT_URI, true, obs)
        } catch (_: Exception) {
            observer = null
        }
    }
}

class CalendarSyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                (applicationContext as RateCalApp).repository.refreshEvents()
            } finally {
                jobFinished(params, false)
                CalendarSync.schedule(applicationContext)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
