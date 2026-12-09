package com.example.service

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import com.example.data.local.ParsaDatabase
import com.example.data.local.SubtitleJobRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object SubtitleAutoResumeScheduler {
    private const val JOB_ID_AUTO_RESUME = 7401

    fun scheduleRetry(
        context: Context,
        delayMs: Long = 12_000L,
        requireNetwork: Boolean = true
    ) {
        runCatching {
            val appContext = context.applicationContext
            val scheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
                ?: return
            val component = ComponentName(appContext, SubtitleAutoResumeJobService::class.java)
            val builder = JobInfo.Builder(JOB_ID_AUTO_RESUME, component)
                .setRequiredNetworkType(
                    if (requireNetwork) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_NONE
                )
                .setMinimumLatency(delayMs.coerceIn(1_500L, 120_000L))
                .setBackoffCriteria(15_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
            scheduler.schedule(builder.build())
        }
    }

    fun cancel(context: Context) {
        runCatching {
            val scheduler = context.applicationContext
                .getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            scheduler.cancel(JOB_ID_AUTO_RESUME)
        }
    }

    suspend fun scheduleIfPendingJobsExist(context: Context, delayMs: Long = 3_000L) {
        withContext(Dispatchers.IO) {
            val db = ParsaDatabase.getInstance(context.applicationContext)
            val pending = SubtitleJobRepository(db.subtitleJobDao()).getPendingAutoResumeJobs()
            if (pending.isNotEmpty()) {
                scheduleRetry(context, delayMs = delayMs, requireNetwork = true)
            } else {
                cancel(context)
            }
        }
    }
}
