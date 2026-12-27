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
import android.os.SystemClock
import android.provider.CalendarContract
import app.ratecal.RateCalApp
import app.ratecal.data.EventsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object CalendarSync {
    // Far from the ids WorkManager hands out, which count up from zero.
    private const val JOB_ID = 1_900_077
    private const val HANDLED_FOR = 10_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO +
        CoroutineExceptionHandler { _, error -> android.util.Log.w("RateCal", "calendar change", error) })
    @Volatile private var refresh: Job? = null
    @Volatile private var refreshedAt = 0L
    @Volatile private var observer: ContentObserver? = null

    /**
     * Brings the observer and the background job in line with calendar access. Safe to call repeatedly.
     * Returns true when watching has just begun, so the events need a first read.
     */
    @Synchronized
    fun start(context: Context): Boolean {
        val app = context.applicationContext
        if (!EventsRepository.granted(app)) {
            stop(app)
            return false
        }
        val begun = watch(app)
        // Scheduling the same id again would stop a job that is already running.
        if (!scheduled(app)) schedule(app)
        return begun
    }

    private fun stop(context: Context) {
        observer?.let { old -> runCatching { context.contentResolver.unregisterContentObserver(old) } }
        observer = null
        runCatching { context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID) }
    }

    private fun scheduled(context: Context): Boolean =
        runCatching { context.getSystemService(JobScheduler::class.java)?.getPendingJob(JOB_ID) != null }.getOrDefault(false)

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
        } catch (error: Exception) {
            android.util.Log.w("RateCal", "calendar job", error)
        }
    }

    fun nudge(context: Context) {
        val app = context.applicationContext
        refresh?.cancel()
        refresh = scope.launch {
            delay(600)
            (app as RateCalApp).repository.refreshEvents()
            refreshedAt = SystemClock.elapsedRealtime()
        }
    }

    /** In a running app the observer reacts to the same change first; the job then has nothing to add. */
    internal suspend fun handled(): Boolean {
        if (observer == null) return false
        refresh?.join()
        return refreshedAt > 0 && SystemClock.elapsedRealtime() - refreshedAt < HANDLED_FOR
    }

    private fun watch(context: Context): Boolean {
        if (observer != null) return false
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                nudge(context)
            }
        }
        val resolver = context.contentResolver
        return try {
            resolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, obs)
            resolver.registerContentObserver(CalendarContract.Calendars.CONTENT_URI, true, obs)
            observer = obs
            true
        } catch (error: Exception) {
            // The first of the two may already be registered.
            runCatching { resolver.unregisterContentObserver(obs) }
            android.util.Log.w("RateCal", "calendar observer", error)
            false
        }
    }
}

class CalendarSyncJob : JobService() {
    // The system calls both methods on the main thread, and the end of the work is handled there too.
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work?.cancel()
        work = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (!CalendarSync.handled()) (applicationContext as RateCalApp).repository.refreshEvents()
                }
            } catch (cancelled: CancellationException) {
                // Stopped by the system, which starts the job again by itself.
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("RateCal", "calendar job", error)
            }
            jobFinished(params, false)
            CalendarSync.schedule(applicationContext)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        work = null
        return true
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
